// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

/**
 * Touch decisions that differ from the upstream pointer tracker, kept free of Android types so
 * plain JVM tests cover the rules that ship. Distances are pixels unless a name says otherwise.
 * The reference values were measured on Gboard 18.4.1 with real touches on the QA emulator.
 */
object ObadhTouchPolicy {
    /** Gboard answers a touch 7 dp above its top row (phone and tablet), and not 12 dp above. */
    const val EDGE_SLOP_TOP_DP = 7

    /** Gboard's outer keys answer 10 dp beyond their drawn edge, and not 15 dp beyond. */
    const val EDGE_SLOP_SIDE_DP = 10

    /**
     * The padding strip just outside the keys belongs to the nearest edge key: a touch within
     * [slop] of the drawn keys ([first] inclusive to [end] exclusive) is moved onto them.
     * Anything farther out, or outside the keyboard (0 until [limit]), is left alone.
     */
    @JvmStatic
    fun snapToKeys(value: Int, first: Int, end: Int, slop: Int, limit: Int): Int = when {
        end <= first || value < 0 || value >= limit -> value
        value < first && value >= first - slop -> first
        value >= end && value < end + slop -> end - 1
        else -> value
    }

    /**
     * Lifting from the space bar or backspace after a slide: when the slide never switched the
     * language, moved the cursor or selected text, the press is still a tap and types its key.
     */
    @JvmStatic
    fun slideLiftTypesKey(slideActed: Boolean): Boolean = !slideActed
}
