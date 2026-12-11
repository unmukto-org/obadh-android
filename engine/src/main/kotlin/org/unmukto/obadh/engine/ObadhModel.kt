package org.unmukto.obadh.engine

import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Every model artifact, opened together from one directory (`obadh_model_open`). Immutable and
 * safe to share across threads: queries run concurrently; [close] waits for them.
 */
class ObadhModel private constructor(private var handle: Long, val parts: ModelParts) : AutoCloseable {
    private val lifetime = ReentrantReadWriteLock()

    /** The outcome of [open]: a model, or the status that refused the directory. */
    sealed interface Opened {
        data class Ready(val model: ObadhModel) : Opened
        data class Failed(val status: Int) : Opened
    }

    companion object {
        /** Part indices for [partStatus], as `obadh_model_part_status` numbers them. */
        const val PART_LOANWORDS = 0
        const val PART_TRANSLITERATION = 1
        const val PART_LANGUAGE_MODEL = 2
        const val PART_RANKER = 3
        const val PART_WORD_EMOJI = 4

        /** The fixed file names `obadh_model_open` reads; only [BN_FST] is required. */
        const val BN_FST = "bn.fst"
        const val LOANWORDS = "en_bn_loanwords.fst"
        const val TRANSLITERATION = "translit.bin"
        const val LANGUAGE_MODEL = "obadh-lm.obnlm"
        const val RANKER = "ranker.obrank"
        const val WORD_EMOJI = "bn_emoji.bin"
        val FILES = listOf(BN_FST, LOANWORDS, TRANSLITERATION, LANGUAGE_MODEL, RANKER, WORD_EMOJI)

        fun open(directory: File): Opened {
            EngineInfo.checkAbi()
            val result = IntArray(2)
            val handle = ObadhNative.modelOpen(directory.absolutePath.toByteArray(), result)
            return if (handle == 0L) Opened.Failed(result[0]) else Opened.Ready(ObadhModel(handle, ModelParts(result[1])))
        }
    }

    /** The bound files' identity, for provenance checks and diagnostics. */
    val fingerprint: Long get() = lifetime.read { ObadhNative.modelFingerprint(handle) }

    /** One part's load status ([ObadhStatus]); see the PART_ constants. */
    fun partStatus(part: Int): Int = lifetime.read { ObadhNative.modelPartStatus(handle, part) }

    /** The generator's corrections for raw keys in its own order, at most [limit] (1 to 8). */
    fun detailed(keys: String, limit: Int = 8): List<DetailedCorrection> = lifetime.read {
        PackedRecords.parseDetailedCorrections(ObadhNative.modelDetailed(handle, keys.toByteArray(), limit))
    }

    /** Spellings near a finished Bangla word, for reopening it. */
    fun alternatives(word: String, limit: Int = 8): List<String> = lifetime.read {
        PackedRecords.parseStringList(ObadhNative.modelAlternatives(handle, word.toByteArray(), limit))
    }

    /** The lexicon frequency of a Bangla word, 0 when it is not in the lexicon. */
    fun frequency(word: String): Long = lifetime.read { ObadhNative.modelFrequency(handle, word.toByteArray()) }

    /** Emoji for the words that end [text] (longest key among the last three words). */
    fun wordEmoji(text: String): WordEmoji = lifetime.read {
        if (text.isBlank()) WordEmoji.NONE else PackedRecords.parseWordEmoji(ObadhNative.modelWordEmoji(handle, text.toByteArray()))
    }

    internal fun <T> withHandle(body: (Long) -> T): T = lifetime.read { body(handle) }

    override fun close() = lifetime.write {
        if (handle != 0L) ObadhNative.modelFree(handle)
        handle = 0L
    }
}
