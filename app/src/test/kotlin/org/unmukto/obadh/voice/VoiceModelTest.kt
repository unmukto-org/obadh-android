package org.unmukto.obadh.voice

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest

/** The pinned manifest and the downloader, against a local server. Nothing leaves the machine. */
class VoiceModelTest {
    private lateinit var root: File
    private lateinit var server: HttpServer
    private val served = HashMap<String, ByteArray>()
    private val ranges = ArrayList<String?>()
    private var honourRanges = true
    /** Stop the response after this many body bytes, as a dropped connection does. */
    private var dropAfter = -1

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val alpha = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val beta = ByteArray(1_000) { (it % 7).toByte() }
    private val files get() = listOf(VoiceModel.Entry("alpha.onnx", alpha.size.toLong(), sha(alpha)),
        VoiceModel.Entry("beta.txt", beta.size.toLong(), sha(beta)))
    private val store get() = VoiceModelStore(root, files)
    private val base get() = "http://127.0.0.1:${server.address.port}/model/"
    private fun downloader() = VoiceModelDownloader(store, base, requireHttps = false)

    @Before fun start() {
        root = Files.createTempDirectory("obadh-voice-model").toFile()
        served["alpha.onnx"] = alpha
        served["beta.txt"] = beta
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/model/") { exchange ->
            val body = served[exchange.requestURI.path.substringAfterLast('/')]
            val range = exchange.requestHeaders.getFirst("Range")
            synchronized(ranges) { ranges += range }
            if (body == null) { exchange.sendResponseHeaders(404, -1); exchange.close(); return@createContext }
            val from = if (honourRanges && range != null) range.removePrefix("bytes=").removeSuffix("-").toInt() else 0
            if (from > 0) exchange.responseHeaders.add("Content-Range", "bytes $from-${body.size - 1}/${body.size}")
            exchange.sendResponseHeaders(if (from > 0) 206 else 200, (body.size - from).toLong())
            val end = if (dropAfter >= 0) minOf(body.size, from + dropAfter) else body.size
            runCatching { exchange.responseBody.write(body, from, end - from); exchange.responseBody.flush() }
            exchange.close()
        }
        server.start()
    }

    @After fun stop() {
        server.stop(0)
        root.deleteRecursively()
    }

    private fun failure(block: () -> Unit): VoiceModelException.Reason =
        try { block(); fail("expected a VoiceModelException"); throw AssertionError() } catch (e: VoiceModelException) { e.reason }

    @Test fun thePinnedManifestIsTheSharedRelease() {
        // The same four files, sizes and hashes obadh-ios and obadh-macos pin.
        assertEquals("bn-streaming-int8-1", VoiceModel.RELEASE)
        assertEquals(listOf("encoder.int8.onnx", "decoder.onnx", "joiner.int8.onnx", "tokens.txt"), VoiceModel.FILES.map { it.name })
        assertEquals(28_572_809L, VoiceModel.TOTAL_BYTES)
        assertEquals("8457d3a60b2baf0cf98079f3480ef7f192f62b0f7c6312dd181f9cf36869449a", VoiceModel.FILES[0].sha256)
        assertTrue(VoiceModel.FILES.all { it.sha256.matches(Regex("[0-9a-f]{64}")) && it.size > 0 })
    }

    /** Against the real files, when this machine has them (the other platforms' local copy). */
    @Test fun theRealModelFilesMatchThePinnedHashes() {
        val local = File(System.getProperty("user.home"), "Dev/obadh-voice-models/int8")
        val paths = mapOf(VoiceModel.ENCODER to "am-onnx", VoiceModel.DECODER to "am-onnx", VoiceModel.JOINER to "am-onnx", VoiceModel.TOKENS to "lang")
        assumeTrue(paths.all { File(File(local, it.value), it.key).isFile })
        for (entry in VoiceModel.FILES) assertTrue(entry.name, VoiceModelStore.matches(File(File(local, paths.getValue(entry.name)), entry.name), entry))
    }

    @Test fun aDownloadIsVerifiedThenMovedIntoPlace() {
        val progress = ArrayList<Long>()
        assertFalse(store.installed)
        downloader().download { progress += it }
        assertTrue(store.installed)
        assertTrue(store.verifyInstalled())
        assertArrayEquals(alpha, store.file("alpha.onnx").readBytes())
        assertFalse(store.part("alpha.onnx").exists())
        assertEquals((alpha.size + beta.size).toLong(), progress.last())
        assertEquals(progress.sorted(), progress)
        // A second run finds everything in place and asks the server for nothing.
        val requests = ranges.size
        downloader().download()
        assertEquals(requests, ranges.size)
    }

    @Test fun aTamperedFileIsDeletedAndNeverGetsATrustedName() {
        served["alpha.onnx"] = alpha.copyOf().also { it[1234] = (it[1234] + 1).toByte() } // same size, one byte off
        assertEquals(VoiceModelException.Reason.VERIFICATION, failure { downloader().download() })
        assertFalse(store.file("alpha.onnx").exists())
        assertFalse(store.part("alpha.onnx").exists())
        assertFalse(store.installed)
        // The honest file afterwards installs normally.
        served["alpha.onnx"] = alpha
        downloader().download()
        assertTrue(store.installed)
    }

    @Test fun aFileOfTheWrongSizeIsRejected() {
        served["beta.txt"] = beta + byteArrayOf(1, 2, 3) // longer: cut off at the pinned size, then refused
        assertEquals(VoiceModelException.Reason.VERIFICATION, failure { downloader().download() })
        assertFalse(store.file("beta.txt").exists())
        assertFalse(store.part("beta.txt").exists())
        served["beta.txt"] = beta.copyOf(beta.size - 10) // shorter: reads as an interrupted transfer
        assertEquals(VoiceModelException.Reason.NETWORK, failure { downloader().download() })
        assertFalse(store.installed)
    }

    @Test fun aFileAlteredAfterInstallIsNoLongerInstalledOrTrusted() {
        downloader().download()
        store.file("beta.txt").writeBytes(beta.copyOf().also { it[0] = 99 })
        assertTrue("same size: the cheap check still passes", store.installed)
        assertFalse(store.verifyInstalled())
        // The next download replaces it rather than keep a wrong file under a trusted name.
        downloader().download()
        assertTrue(store.verifyInstalled())
        store.file("beta.txt").writeBytes(ByteArray(3))
        assertFalse(store.installed)
    }

    @Test fun anInterruptedDownloadResumesWithARangeRequest() {
        dropAfter = 100_000
        assertEquals(VoiceModelException.Reason.NETWORK, failure { downloader().download() })
        assertEquals(100_000L, store.part("alpha.onnx").length())
        assertEquals(100_000L, store.downloadedBytes)
        dropAfter = -1
        ranges.clear()
        downloader().download()
        assertEquals("bytes=100000-", ranges.first())
        assertTrue(store.verifyInstalled())
    }

    @Test fun aServerThatIgnoresRangesStartsTheFileOver() {
        dropAfter = 50_000
        failure { downloader().download() }
        dropAfter = -1
        honourRanges = false
        downloader().download()
        assertTrue(store.verifyInstalled())
    }

    @Test fun aPartialFileThatDoesNotBelongIsCaughtByTheHash() {
        store.directory.mkdirs()
        store.part("alpha.onnx").writeBytes(ByteArray(1_000) { 42 }) // not the start of the real file
        assertEquals(VoiceModelException.Reason.VERIFICATION, failure { downloader().download() })
        assertFalse(store.part("alpha.onnx").exists())
        downloader().download() // starts clean
        assertTrue(store.verifyInstalled())
    }

    @Test fun cancellingKeepsThePartialFileForLater() {
        var seen = 0L
        assertEquals(VoiceModelException.Reason.CANCELLED, failure { downloader().download(cancelled = { seen >= 65_536 }) { seen = it } })
        assertFalse(store.installed)
        assertTrue(store.part("alpha.onnx").length() in 65_536 until alpha.size)
        downloader().download()
        assertTrue(store.verifyInstalled())
    }

    @Test fun aMissingFileIsAServerErrorAndPlainHttpIsRefused() {
        served.remove("beta.txt")
        assertEquals(VoiceModelException.Reason.SERVER, failure { downloader().download() })
        // Production never fetches over plain HTTP, whatever the address says.
        assertEquals(VoiceModelException.Reason.SERVER, failure { VoiceModelDownloader(store, base).download() })
        server.stop(0)
        assertEquals(VoiceModelException.Reason.NETWORK, failure { VoiceModelDownloader(VoiceModelStore(File(root, "other"), files), base, requireHttps = false).download() })
    }

    @Test fun deletingRemovesTheModelAndPartialDownloads() {
        downloader().download()
        store.part("alpha.onnx").writeBytes(ByteArray(5))
        store.delete()
        assertFalse(store.installed)
        assertEquals(0L, store.downloadedBytes)
        assertFalse(store.directory.exists())
    }
}
