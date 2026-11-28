// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

import org.junit.Assert.assertEquals
import org.junit.Test

class ObadhTouchPolicyTest {
    // The 393 dp phone at 2.75 px/dp: keys drawn from x 11 to 1069 and from y 13, in 1080 x 568.
    private val side = Math.round(ObadhTouchPolicy.EDGE_SLOP_SIDE_DP * 2.75f)
    private val top = Math.round(ObadhTouchPolicy.EDGE_SLOP_TOP_DP * 2.75f)

    @Test fun paddingBesideThePhoneKeysBelongsToTheEdgeKeys() {
        assertEquals(11, ObadhTouchPolicy.snapToKeys(0, 11, 1069, side, 1080))
        assertEquals(11, ObadhTouchPolicy.snapToKeys(4, 11, 1069, side, 1080))
        assertEquals(1068, ObadhTouchPolicy.snapToKeys(1079, 11, 1069, side, 1080))
        assertEquals(13, ObadhTouchPolicy.snapToKeys(0, 13, Int.MAX_VALUE, top, 568))
    }

    @Test fun touchesOnTheKeysAreNotMoved() {
        for (x in listOf(11, 12, 540, 1068)) assertEquals(x, ObadhTouchPolicy.snapToKeys(x, 11, 1069, side, 1080))
        for (y in listOf(13, 300, 567)) assertEquals(y, ObadhTouchPolicy.snapToKeys(y, 13, Int.MAX_VALUE, top, 568))
    }

    @Test fun wideTabletMarginsStayDeadBeyondTheSlop() {
        // 1280 dp landscape tablet at 2 px/dp: 64 dp padding each side, keys drawn from 143 to 2417.
        val slop = ObadhTouchPolicy.EDGE_SLOP_SIDE_DP * 2
        assertEquals(143, ObadhTouchPolicy.snapToKeys(143 - slop, 143, 2417, slop, 2560))
        assertEquals(143 - slop - 1, ObadhTouchPolicy.snapToKeys(143 - slop - 1, 143, 2417, slop, 2560))
        assertEquals(2416, ObadhTouchPolicy.snapToKeys(2417 + slop - 1, 143, 2417, slop, 2560))
        assertEquals(2417 + slop, ObadhTouchPolicy.snapToKeys(2417 + slop, 143, 2417, slop, 2560))
    }

    @Test fun pointsOutsideTheKeyboardAreLeftAlone() {
        // A finger dragged off the view (onto the suggestion strip, or past an edge) must still leave the keys.
        assertEquals(-1, ObadhTouchPolicy.snapToKeys(-1, 13, Int.MAX_VALUE, top, 568))
        assertEquals(-3, ObadhTouchPolicy.snapToKeys(-3, 11, 1069, side, 1080))
        assertEquals(1080, ObadhTouchPolicy.snapToKeys(1080, 11, 1069, side, 1080))
        // A keyboard with no keys has nothing to snap to.
        assertEquals(5, ObadhTouchPolicy.snapToKeys(5, Int.MAX_VALUE, Int.MIN_VALUE, side, 1080))
    }

    @Test fun aSlideThatDidNothingIsStillATap() {
        assertEquals(true, ObadhTouchPolicy.slideLiftTypesKey(slideActed = false))
        assertEquals(false, ObadhTouchPolicy.slideLiftTypesKey(slideActed = true))
    }

    @Test fun backspaceDriftIsNotADeleteSlide() {
        val step = 28 // 10 dp at 2.75 px/dp, as the pointer tracker rounds it
        // Rightward drift never starts the slide; leftward drift only from 30 dp.
        for (dx in listOf(0, step, 2 * step, 10 * step, -step, -2 * step, -3 * step + 1))
            assertEquals("dx $dx", false, ObadhTouchPolicy.deleteSlideStarts(dx, step))
        for (dx in listOf(-3 * step, -4 * step, -20 * step))
            assertEquals("dx $dx", true, ObadhTouchPolicy.deleteSlideStarts(dx, step))
    }

    @Test fun theDeleteSlideSelectsOneCharacterWhenItStarts() {
        val step = 28
        val start = 994
        val origin = ObadhTouchPolicy.deleteSlideOrigin(start, step)
        // The pointer tracker counts whole steps from the origin, toward zero.
        assertEquals(-1, (start - 3 * step - origin) / step)
        assertEquals(-1, (start - 4 * step + 1 - origin) / step)
        assertEquals(-2, (start - 4 * step - origin) / step)
    }

    @Test fun aGlideFromCOrXIsNeverTheClipboardSlide() {
        // Swipe typing off: the held-key slide works as before.
        assertEquals(true, ObadhTouchPolicy.clipboardSlideAllowed(armed = true, inGesture = false, detectingGesture = false))
        // Swipe typing on: this pointer may become a word, whether or not the decoder has started.
        assertEquals(false, ObadhTouchPolicy.clipboardSlideAllowed(armed = true, inGesture = false, detectingGesture = true))
        assertEquals(false, ObadhTouchPolicy.clipboardSlideAllowed(armed = true, inGesture = true, detectingGesture = false))
        assertEquals(false, ObadhTouchPolicy.clipboardSlideAllowed(armed = false, inGesture = false, detectingGesture = false))
    }
}
