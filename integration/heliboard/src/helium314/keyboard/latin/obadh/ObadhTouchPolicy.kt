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
     * Leftward travel, in 10 dp slide steps, before a backspace press becomes a delete slide.
     * Gboard still deletes exactly one character after a 24 dp drift at any speed.
     */
    const val DELETE_SLIDE_START_STEPS = 3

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

    /** A sideways drift on backspace is a delete slide only once it has gone this far left. */
    @JvmStatic
    fun deleteSlideStarts(dx: Int, step: Int): Boolean = step > 0 && dx <= -DELETE_SLIDE_START_STEPS * step

    /**
     * Where the slide is counted from once it starts, so the travel that started it selects
     * exactly one character and each further step one more.
     */
    @JvmStatic
    fun deleteSlideOrigin(startX: Int, step: Int): Int = startX - (DELETE_SLIDE_START_STEPS - 1) * step

    /**
     * Sliding off a held X or C selects text only when the slide cannot be the start of a glide:
     * with swipe typing on, a slide from a letter belongs to the word decoder, as on Gboard.
     */
    @JvmStatic
    fun clipboardSlideAllowed(armed: Boolean, inGesture: Boolean, detectingGesture: Boolean): Boolean =
        armed && !inGesture && !detectingGesture
}
