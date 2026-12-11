package org.unmukto.obadh.engine

/**
 * One correction from the candidate generator, with the provenance an auto-insert gate reads.
 * Mirrors the engine's packed record exactly (`obadh_model_detailed`, and the gate section of
 * `obadh_session_rank`).
 */
data class DetailedCorrection(
    val text: String,
    val source: Int,
    val editCost: Int,
    /** null when the engine reports no roman-side repair (wire value 0xFFFF). */
    val romanRepairCost: Int?,
    val frequency: Long,
    /**
     * Calibrated posterior in thousandths (0..1000) from channels that report one;
     * null on the wire value 0xFFFF.
     */
    val confidence: Int? = null,
) {
    /** Frozen, append-only source codes. 11 is not assigned; an unknown code never auto-replaces. */
    object Source {
        const val EXACT = 0
        const val EDIT_DISTANCE = 1
        const val DIACRITIC_EDIT = 2
        const val ORTHOGRAPHIC_VOWEL_LENGTH = 3
        const val PREFIX_COMPLETION = 4
        const val STEM_SUFFIX_COMPLETION = 5
        const val SKELETON_VOWEL_DROP = 6
        const val CONSONANT_CONFUSION = 7
        const val ROMAN_REPAIR_EXACT = 8
        const val ENGLISH_LOANWORD_EXACT = 9
        const val ENGLISH_LOANWORD_FUZZY = 10
        /** The learned roman-to-Bangla channel; carries a calibrated confidence. */
        const val TRANSLITERATION = 12
    }
}
