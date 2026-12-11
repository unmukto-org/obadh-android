// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

import org.junit.Assert.assertEquals
import org.junit.Test

class ObadhContextTest {
    @Test fun dropsTheOpenWordAndKeepsShortTextWhole() {
        assertEquals("আমি ", ObadhContext.before("আমি ভাল", "ভাল"))
        assertEquals("", ObadhContext.before(null, ""))
        assertEquals("আমি ভাল", ObadhContext.before("আমি ভাল", "অন্য"))
    }

    @Test fun aCutTextNeverStartsInsideAWord() {
        val word = "ক".repeat(9)
        val text = (word + " ").repeat(80) // 800 characters
        val cut = ObadhContext.before(text, "")
        assertEquals(true, cut.length <= ObadhContext.CHARS)
        assertEquals(true, cut.startsWith(word))
        assertEquals(true, text.endsWith(cut))
        // A cut right after whitespace keeps the word that starts there.
        val exact = "x".repeat(10) + " " + "ab ".repeat(ObadhContext.CHARS / 3) + "ab"
        assertEquals(exact.substring(exact.length - ObadhContext.CHARS), ObadhContext.before(exact, ""))
        // No whitespace at all after the cut: no context.
        assertEquals("", ObadhContext.before("ক".repeat(ObadhContext.request(0)), ""))
    }
}
