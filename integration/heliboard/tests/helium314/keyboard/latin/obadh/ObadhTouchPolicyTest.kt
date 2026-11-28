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
}
