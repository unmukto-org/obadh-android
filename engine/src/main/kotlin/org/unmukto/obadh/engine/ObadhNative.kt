package org.unmukto.obadh.engine

/**
 * Raw JNI surface over the engine's C ABI (v4, `include/obadh.h`). Mirrors the header one to
 * one: strings are UTF-8 byte arrays, packed records come back as raw bytes, and a call that
 * reports a status writes it to `status[0]`. Decoding is in [PackedRecords]; the handle classes
 * ([ObadhModel], [ObadhPersonal], [ObadhSession]) are the API the app uses.
 */
internal object ObadhNative {
    init {
        System.loadLibrary("obadh_jni")
    }

    external fun abiVersion(): Int
    external fun engineVersion(): ByteArray

    external fun transliterateKeys(keys: ByteArray): ByteArray
    external fun engineNew(): Long
    external fun transliterate(engine: Long, roman: ByteArray): ByteArray

    /** [result] receives `[status, parts]`. */
    external fun modelOpen(directory: ByteArray, result: IntArray): Long
    external fun modelFree(handle: Long)
    external fun modelFingerprint(handle: Long): Long
    external fun modelPartStatus(handle: Long, part: Int): Int
    external fun modelDetailed(handle: Long, keys: ByteArray, limit: Int): ByteArray
    external fun modelAlternatives(handle: Long, word: ByteArray, limit: Int): ByteArray
    external fun modelFrequency(handle: Long, word: ByteArray): Long
    external fun modelWordEmoji(handle: Long, text: ByteArray): ByteArray

    external fun personalNew(): Long
    external fun personalFree(handle: Long)
    external fun personalImport(handle: Long, bytes: ByteArray, marker: Long, now: Long): Int
    external fun personalExport(handle: Long): ByteArray
    external fun personalGeneration(handle: Long): Long
    external fun personalClear(handle: Long, generation: Long)
    external fun personalLearn(
        handle: Long, model: Long, committed: ByteArray, word: ByteArray, event: Int, now: Long, status: IntArray?,
    ): Long
    external fun personalUnlearn(handle: Long, receipt: Long): Int
    external fun personalIsProtected(handle: Long, word: ByteArray, now: Long): Boolean

    external fun sessionNew(model: Long, personal: Long): Long
    external fun sessionFree(handle: Long)
    external fun sessionSync(handle: Long, committed: ByteArray): Int
    external fun sessionSuggest(handle: Long, committed: ByteArray, limit: Int, now: Long, status: IntArray?): ByteArray
    external fun sessionScore(handle: Long, committed: ByteArray, words: ByteArray, status: IntArray?): ByteArray
    external fun sessionRank(
        handle: Long, committed: ByteArray, keys: ByteArray, now: Long, mode: Int, gateLimit: Int, status: IntArray?,
    ): ByteArray
}
