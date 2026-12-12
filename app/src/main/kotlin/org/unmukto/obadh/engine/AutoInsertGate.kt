package org.unmukto.obadh.engine

/**
 * Client-owned auto-insert policy over the engine's provenance. Same hurdles and
 * constants as iOS (see obadh-ios docs/autocorrect.md); they are calibrated
 * against the real artifacts, so move them only together with the tests.
 */
object AutoInsertGate {
    val confidentSources = setOf(
        DetailedCorrection.Source.EDIT_DISTANCE,
        DetailedCorrection.Source.DIACRITIC_EDIT,
        DetailedCorrection.Source.ORTHOGRAPHIC_VOWEL_LENGTH,
        DetailedCorrection.Source.CONSONANT_CONFUSION,
        DetailedCorrection.Source.ROMAN_REPAIR_EXACT,
        DetailedCorrection.Source.ENGLISH_LOANWORD_EXACT,
    )

    const val CORRECTION_FREQUENCY_FLOOR = 40L
    const val RARE_BASELINE_RATIO = 50.0

    /**
     * The learned channel fires on its own calibrated confidence instead of edit
     * costs. On the engine's open benchmark (dev split) 900 fixes 37 to 42% of
     * casually typed words for 0.4% wrong changes; 950 would miss ভালো (944) and
     * বন্ধু (891). Deliberate Obadh spellings (capitals, digits, symbols) never
     * reach the channel.
     */
    const val TRANSLITERATION_CONFIDENCE_FLOOR = 900

    /** The learned channel must still prefer the word for the ratio rule to apply. */
    const val TRANSLITERATION_RATIO_FLOOR = 500

    /**
     * One- and two-letter inputs are never auto-corrected: `a`, `o` and `j` are
     * complete words as typed, yet the learned channel rates এ, ও and যে above the
     * confidence floor for them. Exact loanwords keep their own policy.
     */
    const val MINIMUM_TYPED_LENGTH = 3

    /**
     * A capital is always deliberate: Obadh never auto-capitalizes Bangla input,
     * and in Obadh a capital names a different letter (`Na` is ণা, not না).
     */
    fun allowsCorrection(typedRoman: String): Boolean {
        val typed = typedRoman.filterNot { it.isWhitespace() }
        return typed.codePointCount(0, typed.length) >= MINIMUM_TYPED_LENGTH && typed.none { it in 'A'..'Z' }
    }

    /**
     * What space commits for the open word instead of its [literal], or null to keep the
     * literal. [gate] is the generator's own list (rank's gate section, original order), never
     * the learned order; [shown] is what the bar offers, which must include the target. An exact
     * English loanword replaces even with auto-insert off; anything else needs [autoInsert], an
     * unprotected literal and [shouldAutoInsert].
     *
     * [beforeAnswer]: the commit arrived before the bar showed the engine's answer for the open
     * word, so there is no bar to check an exact loanword against and it applies as on iOS. Once
     * the bar shows the answer, no target it does not show is applied.
     */
    fun resolve(
        keys: String,
        literal: String,
        gate: List<DetailedCorrection>,
        shown: Collection<String>,
        autoInsert: Boolean,
        literalFrequency: Long,
        beforeAnswer: Boolean = false,
        isProtected: (String) -> Boolean,
    ): String? {
        val loanword = gate.firstOrNull {
            it.source == DetailedCorrection.Source.ENGLISH_LOANWORD_EXACT && it.romanRepairCost == 0 && it.text.isNotEmpty()
        }
        if (loanword != null) return loanword.text.takeIf { it != literal && (beforeAnswer || it in shown) }
        if (!autoInsert || !allowsCorrection(keys) || isProtected(literal)) return null
        val top = gate.firstOrNull { it.text != literal } ?: return null
        if (!shouldAutoInsert(literalFrequency, top, isProtected(top.text))) return null
        return top.text.takeIf { it in shown }
    }

    fun maxEditCost(source: Int): Int =
        if (source == DetailedCorrection.Source.CONSONANT_CONFUSION) 3 else 1

    fun shouldAutoInsert(
        baselineFrequency: Long,
        correction: DetailedCorrection,
        isProtected: Boolean,
    ): Boolean {
        if (isProtected) return false
        if (correction.source == DetailedCorrection.Source.TRANSLITERATION) {
            val confidence = correction.confidence ?: 0
            if (confidence >= TRANSLITERATION_CONFIDENCE_FLOOR) return true
            // Below the floor the established rare-baseline rule still applies, so
            // bondu (বন্দু 25 → বন্ধু 21081) keeps firing as it did before the channel.
            return confidence >= TRANSLITERATION_RATIO_FLOOR &&
                baselineFrequency > 0 &&
                correction.frequency >= CORRECTION_FREQUENCY_FLOOR &&
                correction.frequency.toDouble() >= RARE_BASELINE_RATIO * baselineFrequency.toDouble()
        }
        if (correction.source !in confidentSources) return false
        if (correction.editCost > maxEditCost(correction.source)) return false
        if ((correction.romanRepairCost ?: 0) > 1) return false
        if (correction.frequency < CORRECTION_FREQUENCY_FLOOR) return false
        if (baselineFrequency == 0L) return true
        return correction.frequency.toDouble() >= RARE_BASELINE_RATIO * baselineFrequency.toDouble()
    }
}
