package org.unmukto.obadh.engine

/** What `obadh_model_open` loaded: a bit per optional part and the ranker's outcome. */
data class ModelParts(val mask: Int) {
    val loanwords get() = mask and 1 != 0
    val transliteration get() = mask and (1 shl 1) != 0
    val languageModel get() = mask and (1 shl 2) != 0
    val ranker get() = mask and (1 shl 3) != 0
    val wordEmoji get() = mask and (1 shl 4) != 0
    /** The ranker's outcome as an [ObadhStatus]: OK, NOT_SUPPLIED, UNREADABLE_FILE, INVALID_ARTIFACT or BOUND_TO_OTHER_FILES. */
    val rankerOutcome get() = (mask shr 8) and 0xFF

    /** Every optional part loaded and the ranker bound to them. */
    val complete get() = loanwords && transliteration && languageModel && ranker && wordEmoji

    override fun toString() = buildList {
        if (loanwords) add("loanwords")
        if (transliteration) add("transliteration")
        if (languageModel) add("obadh-lm")
        if (ranker) add("ranker")
        if (wordEmoji) add("word emoji")
    }.joinToString(",", "parts(", ")") + if (rankerOutcome != 0) " ranker=$rankerOutcome" else ""
}

/** One candidate of `rank`, best first. */
data class RankedItem(
    val text: String,
    /** The deterministic transliteration of the keys (always present once). */
    val literal: Boolean,
    /** Proposed by obadh-lm rather than the generator. */
    val proposed: Boolean,
    /** Index in the generator's original order, null when the generator did not offer it. */
    val generatorIndex: Int?,
    /** The generator's evidence for it, null when the generator did not offer it. */
    val evidence: DetailedCorrection?,
    /** Calibrated probability that it is the intended word; 0 without [Ranking.probabilities]. */
    val probability: Float,
)

/** `rank`'s answer: the bar's learned order and, when asked, the generator's list for the gate. */
data class Ranking(
    val flags: Int,
    /** Probability of "none of these"; 0 without [probabilities]. */
    val none: Float,
    val items: List<RankedItem>,
    /** The generator's original list at the gate limit, null when not asked for. */
    val gate: List<DetailedCorrection>?,
) {
    val probabilities get() = flags and 1 != 0
    val rankerBoundElsewhere get() = flags and (1 shl 1) != 0
    val noRanker get() = flags and (1 shl 2) != 0
    val noLanguageModel get() = flags and (1 shl 3) != 0
    val literal: RankedItem? get() = items.firstOrNull { it.literal }

    companion object {
        val EMPTY = Ranking(0, 0f, emptyList(), null)
    }
}

/** One next word from `suggest`, best first. */
data class NextWord(
    val text: String,
    /** Personal evidence after the context supplied part of its score. */
    val personal: Boolean,
    /** obadh-lm's own list offered it. */
    val model: Boolean,
    /** Orders the list; not a probability. */
    val score: Float,
)

/** The emoji for the words that end a text: how many words the matched key covers and its emoji. */
data class WordEmoji(val words: Int, val emoji: List<String>) {
    companion object {
        val NONE = WordEmoji(0, emptyList())
    }
}

/** obadh-lm's log-probability of a word after the committed text. */
data class WordScore(val logProbability: Float, val known: Boolean, val hidden: Boolean)
