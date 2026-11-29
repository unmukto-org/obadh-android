// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The one speech model this build accepts, compiled in. It is the same release, byte
 * for byte, that obadh-ios downloads and obadh-macos bundles
 * (github.com/unmukto-org/obadh-speech, docs/clients.md): a manifest downloaded next to
 * the files is never trusted, and a new release cannot change what this version loads.
 */
object VoiceModel {
    data class Entry(val name: String, val size: Long, val sha256: String)

    /** alphacep/vosk-model-small-streaming-bn 0.60, int8, Zipformer2 transducer. Apache-2.0. */
    const val RELEASE = "bn-streaming-int8-1"
    const val ENCODER = "encoder.int8.onnx"
    const val DECODER = "decoder.onnx"
    const val JOINER = "joiner.int8.onnx"
    const val TOKENS = "tokens.txt"

    val FILES = listOf(
        Entry(ENCODER, 26_214_060, "8457d3a60b2baf0cf98079f3480ef7f192f62b0f7c6312dd181f9cf36869449a"),
        Entry(DECODER, 2_093_080, "fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4"),
        Entry(JOINER, 259_417, "2b2a22fbe5b79b0c900541f10cff1ac5518bd210e4c127cd647a31d8b286e25d"),
        Entry(TOKENS, 6_252, "6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1"),
    )
    val TOTAL_BYTES = FILES.sumOf { it.size }
}

/**
 * The model's files in app-private storage. A file reaches [directory] only by an atomic
 * rename after its size and SHA-256 matched [VoiceModel.FILES]; downloads in progress
 * live beside it under `.part` names and are never opened by the recognizer.
 */
class VoiceModelStore(filesDir: File, val files: List<VoiceModel.Entry> = VoiceModel.FILES) {
    private val root = File(filesDir, "voice")
    val directory = File(root, VoiceModel.RELEASE)

    fun file(name: String) = File(directory, name)
    fun part(name: String) = File(directory, "$name.part")

    /** Cheap enough for every microphone tap: all files present with their exact sizes. */
    val installed get() = files.all { file(it.name).let { f -> f.isFile && f.length() == it.size } }

    /** Bytes already on disk, verified or partial: where a resumed download continues from. */
    val downloadedBytes get() = files.sumOf { entry ->
        val done = file(entry.name)
        if (done.isFile && done.length() == entry.size) entry.size else part(entry.name).length().coerceAtMost(entry.size)
    }

    /** Re-reads every installed file; true only if each still matches its pinned hash. */
    fun verifyInstalled() = files.all { matches(file(it.name), it) }

    /** Removes the model, partial downloads and any older release. */
    fun delete() { root.deleteRecursively() }

    companion object {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun matches(file: File, entry: VoiceModel.Entry) =
            file.isFile && file.length() == entry.size && sha256(file) == entry.sha256
    }
}

class VoiceModelException(val reason: Reason) : IOException(reason.name) {
    enum class Reason {
        /** No connection, a timeout or a dropped transfer. The partial file is kept. */
        NETWORK,
        /** The server answered with something other than the file. */
        SERVER,
        /** The bytes do not match the pinned size or SHA-256. They were deleted. */
        VERIFICATION,
        STORAGE,
        CANCELLED,
    }
}

/**
 * Downloads the pinned model. Resumable: an interrupted file continues from its `.part`
 * with an HTTP Range request. Cancellable between any two reads. Verified: a file is
 * renamed into place only after its size and SHA-256 match the compiled-in manifest,
 * and a mismatch deletes it. No Android types, so it runs in JVM tests.
 */
class VoiceModelDownloader(
    private val store: VoiceModelStore,
    baseUrl: String,
    private val requireHttps: Boolean = true,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val base = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"

    /** [progress] receives the bytes on disk so far, of the model's total. */
    fun download(cancelled: () -> Boolean = { false }, progress: (Long) -> Unit = {}) {
        if (!store.directory.isDirectory && !store.directory.mkdirs()) throw VoiceModelException(VoiceModelException.Reason.STORAGE)
        for (entry in store.files) {
            if (cancelled()) throw VoiceModelException(VoiceModelException.Reason.CANCELLED)
            val target = store.file(entry.name)
            if (target.isFile) {
                if (VoiceModelStore.matches(target, entry)) continue
                target.delete() // Never keep a file under a trusted name that is not the pinned one.
            }
            fetch(entry, cancelled) { progress(store.downloadedBytes) }
            val part = store.part(entry.name)
            if (!VoiceModelStore.matches(part, entry)) {
                part.delete()
                throw VoiceModelException(VoiceModelException.Reason.VERIFICATION)
            }
            if (!part.renameTo(target)) {
                part.delete()
                throw VoiceModelException(VoiceModelException.Reason.STORAGE)
            }
            progress(store.downloadedBytes)
        }
    }

    private fun fetch(entry: VoiceModel.Entry, cancelled: () -> Boolean, wrote: () -> Unit) {
        val part = store.part(entry.name)
        if (part.length() > entry.size) part.delete()
        if (part.length() == entry.size) return // Complete from an earlier attempt; the caller verifies it.
        val url = URL(base + entry.name)
        if (requireHttps && url.protocol != "https") throw VoiceModelException(VoiceModelException.Reason.SERVER)
        var connection: HttpURLConnection? = null
        try {
            connection = open(url)
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.useCaches = false
            // Compression would make Range offsets meaningless.
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("User-Agent", "Obadh-Android")
            val have = part.length()
            if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
            val code = try { connection.responseCode } catch (_: IOException) { throw VoiceModelException(VoiceModelException.Reason.NETWORK) }
            if (requireHttps && connection.url.protocol != "https") throw VoiceModelException(VoiceModelException.Reason.SERVER)
            val append = when {
                code == HttpURLConnection.HTTP_PARTIAL && have > 0 &&
                    connection.getHeaderField("Content-Range")?.startsWith("bytes $have-") == true -> true
                code == HttpURLConnection.HTTP_OK -> false // The server ignored the range: start over.
                else -> {
                    part.delete()
                    throw VoiceModelException(VoiceModelException.Reason.SERVER)
                }
            }
            val input: InputStream = try { connection.inputStream } catch (_: IOException) { throw VoiceModelException(VoiceModelException.Reason.NETWORK) }
            input.use { stream ->
                java.io.FileOutputStream(part, append).use { output ->
                    var total = if (append) have else 0L
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        if (cancelled()) throw VoiceModelException(VoiceModelException.Reason.CANCELLED)
                        val n = try { stream.read(buffer) } catch (_: IOException) { throw VoiceModelException(VoiceModelException.Reason.NETWORK) }
                        if (n < 0) break
                        total += n
                        // Never store more than the pinned size, whatever the server sends.
                        if (total > entry.size) {
                            output.close()
                            part.delete()
                            throw VoiceModelException(VoiceModelException.Reason.VERIFICATION)
                        }
                        try { output.write(buffer, 0, n) } catch (_: IOException) { throw VoiceModelException(VoiceModelException.Reason.STORAGE) }
                        wrote()
                    }
                    if (total < entry.size) throw VoiceModelException(VoiceModelException.Reason.NETWORK) // Dropped: resume later.
                }
            }
        } finally { connection?.disconnect() }
    }
}
