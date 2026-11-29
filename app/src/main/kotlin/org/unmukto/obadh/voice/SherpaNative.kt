// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import java.io.File

/** JNI surface of libobadh_voice.so (native/obadh-voice): sherpa-onnx's streaming recognizer. */
object SherpaNative {
    /** Loads the library on first use, on the recognition worker: never at keyboard start. */
    val loaded: Boolean by lazy { runCatching { System.loadLibrary("obadh_voice") }.isSuccess }

    @JvmStatic external fun create(encoder: String, decoder: String, joiner: String, tokens: String,
                                   threads: Int, trailingSilence: Float): Long
    @JvmStatic external fun accept(handle: Long, samples: FloatArray, count: Int)
    @JvmStatic external fun text(handle: Long): ByteArray
    @JvmStatic external fun isEndpoint(handle: Long): Boolean
    @JvmStatic external fun reset(handle: Long)
    @JvmStatic external fun destroy(handle: Long)
}

/**
 * The streaming transducer, as on iOS and macOS: greedy search, two threads, the model's
 * own endpointing. Not thread-safe; created, fed and closed on the pipeline's worker.
 */
class SherpaStreamingRecognizer(directory: File) : VoiceStreamingRecognizer {
    private var handle = if (!SherpaNative.loaded) 0L else SherpaNative.create(
        File(directory, VoiceModel.ENCODER).path, File(directory, VoiceModel.DECODER).path,
        File(directory, VoiceModel.JOINER).path, File(directory, VoiceModel.TOKENS).path,
        THREADS, TRAILING_SILENCE)

    init { check(handle != 0L) { "sherpa-onnx could not load the model" } }

    override fun accept(samples: FloatArray, count: Int) { if (handle != 0L) SherpaNative.accept(handle, samples, count) }
    override val text get() = if (handle == 0L) "" else String(SherpaNative.text(handle), Charsets.UTF_8).trim()
    override val isEndpoint get() = handle != 0L && SherpaNative.isEndpoint(handle)
    override fun reset() { if (handle != 0L) SherpaNative.reset(handle) }

    /** 0.5 s of silence, not less: with 0.3 s the last word of a tightly ended clip lost its end. */
    override fun finishPhrase(): String {
        accept(FloatArray(8_000), 8_000)
        return text
    }

    override fun close() {
        if (handle != 0L) SherpaNative.destroy(handle)
        handle = 0
    }

    companion object {
        const val THREADS = 2
        /** A pause this long after speech closes a phrase. */
        const val TRAILING_SILENCE = 1.2f
    }
}
