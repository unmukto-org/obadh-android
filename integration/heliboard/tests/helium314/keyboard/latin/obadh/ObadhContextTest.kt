// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObadhContextTest {
    @Test fun dropsTheOpenWordAndKeepsTheTextBeforeIt() {
        assertEquals("আমি ", ObadhContext.before("আমি ভাল", "ভাল"))
        assertEquals("", ObadhContext.before(null, ""))
        assertEquals("আমি ভাল", ObadhContext.before("আমি ভাল", "অন্য"))
        assertEquals(ObadhContext.CHARS + 4, ObadhContext.request(4))
    }

    /** The engine windows the text itself: the keyboard passes it uncut up to one unit past the window. */
    @Test fun aLongTextIsPassedLongerThanTheEnginesWindow() {
        val text = "আমি তুমি সে ".repeat(800)
        val passed = ObadhContext.before(text + "ভাত", "ভাত")
        assertEquals(ObadhContext.CHARS, passed.length)
        assertTrue(text.endsWith(passed))
        assertTrue(passed.toByteArray().size > ObadhContext.ENGINE_BYTES)
        // Text that fits is passed whole, whatever it ends with.
        val whole = "ক".repeat(ObadhContext.CHARS)
        assertEquals(whole, ObadhContext.before(whole, ""))
        // A cut never splits a surrogate pair; the pair it keeps makes the text one unit longer.
        val emoji = "😀".repeat(ObadhContext.CHARS) + "ab" // the cut lands on the second half of a pair
        val cut = ObadhContext.before(emoji, "")
        assertEquals(ObadhContext.CHARS + 1, cut.length)
        assertTrue(Character.isHighSurrogate(cut[0]))
        assertTrue(emoji.endsWith(cut))
        // The connection's cache holds the context and an open word, so neither waits on the editor.
        assertTrue(ObadhContext.CACHE >= ObadhContext.request(64))
    }
}
