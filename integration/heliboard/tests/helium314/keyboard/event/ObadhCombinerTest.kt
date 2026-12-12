// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.event

import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.unmukto.obadh.engine.EngineInfo
import org.unmukto.obadh.engine.ObadhKeys

class ObadhCombinerTest {
    private fun key(code: Int) = Event.createSoftwareKeypressEvent(code, 0, 0, 0, false)
    private fun type(combiner: ObadhCombiner, text: String) = text.forEach {
        assertTrue(combiner.processEvent(arrayListOf(), key(it.code)).isConsumed)
    }

    @Test fun boundaryCommitsBanglaAndPreservesOriginalEvent() {
        val combiner = ObadhCombiner { if (it == "bangla") "বাংলা" else it }
        type(combiner, "bangla")
        assertEquals("বাংলা", combiner.combiningStateFeedback)
        val punctuation = key('.'.code)
        val result = combiner.processEvent(arrayListOf(), punctuation)
        assertEquals("বাংলা", result.textToCommit)
        assertSame(punctuation, result.nextEvent)
        assertEquals("", combiner.combiningStateFeedback)
        assertEquals("bangla", combiner.romanInput)
        combiner.reset()
        assertEquals("", combiner.romanInput)
    }

    @Test fun escapeDeletionIsAtomicAndDoesNotDeleteCommittedText() {
        val combiner = ObadhCombiner { it }
        type(combiner, "aqq")
        assertTrue(combiner.processEvent(arrayListOf(), key(KeyCode.DELETE)).isConsumed)
        assertEquals("a", combiner.combiningStateFeedback)
        val delete = key(KeyCode.DELETE)
        val clearLast = combiner.processEvent(arrayListOf(), delete)
        assertEquals(' '.code, clearLast.codePoint)
        assertSame(delete, clearLast.nextEvent)
        assertSame(delete, combiner.processEvent(arrayListOf(), delete))
    }

    @Test fun resetAndShiftDoNotLeakCompositionAcrossLanguages() {
        val combiner = ObadhCombiner { it }
        type(combiner, "ami")
        val shift = key(KeyCode.SHIFT)
        assertSame(shift, combiner.processEvent(arrayListOf(), shift))
        assertEquals("ami", combiner.combiningStateFeedback)
        combiner.reset()
        val digit = key('1'.code)
        assertSame(digit, combiner.processEvent(arrayListOf(), digit))
        assertEquals("", combiner.combiningStateFeedback)
    }

    @Test fun feedbackReadsDoNotRepeatNativeConversion() {
        var calls = 0
        val combiner = ObadhCombiner { calls++; it }
        type(combiner, "ami")
        repeat(20) { assertEquals("ami", combiner.combiningStateFeedback) }
        assertEquals(3, calls)
        combiner.processEvent(arrayListOf(), key(' '.code))
        assertEquals(3, calls)
    }

    @Test fun newWordAndDeletionDoNotReuseBoundaryRomanSnapshot() {
        val combiner = ObadhCombiner { it }
        type(combiner, "hello")
        combiner.processEvent(arrayListOf(), key(' '.code))
        type(combiner, "a")
        assertEquals("a", combiner.romanInput)
        combiner.processEvent(arrayListOf(), key(KeyCode.DELETE))
        assertEquals("", combiner.romanInput)
    }

    @Test fun oddTrailingQAndKhandaTaMatchObadhInputRules() {
        // The engine applies the khanda-ta escape itself: the converter sees the keys as typed.
        val combiner = ObadhCombiner { it }
        type(combiner, "tq")
        assertEquals("tq", combiner.combiningStateFeedback)
        type(combiner, "q")
        assertEquals("tqq", combiner.combiningStateFeedback)
        type(combiner, "q")
        combiner.processEvent(arrayListOf(), key(KeyCode.DELETE))
        assertEquals("tqq", combiner.combiningStateFeedback)
        combiner.processEvent(arrayListOf(), key(KeyCode.DELETE))
        assertEquals("t", combiner.combiningStateFeedback)
    }

    @Test fun backtickAndCaretStayInTheWord() {
        val combiner = ObadhCombiner { it }
        type(combiner, "t``")
        assertEquals("t``", combiner.combiningStateFeedback)
        combiner.processEvent(arrayListOf(), key(' '.code))
        type(combiner, "cA^d")
        assertEquals("cA^d", combiner.combiningStateFeedback)
    }

    @Test fun backtickAloneIsNotAWord() {
        val combiner = ObadhCombiner { it }
        val event = key('`'.code)
        assertSame(event, combiner.processEvent(arrayListOf(), event))
    }

    /** On the host build of the bridge: a word past the engine's key bound keeps growing and commits. */
    @Test fun aWordPastTheEngineBoundIsNeverLost() {
        val loaded = runCatching { EngineInfo.abiVersion() == EngineInfo.ABI_VERSION }.getOrDefault(false)
        if (!loaded && System.getenv("OBADH_REQUIRE_ENGINE") == "1") fail("The host bridge library is required (OBADH_REQUIRE_ENGINE=1)")
        assumeTrue("The host bridge library absent", loaded)
        for (letters in listOf(65, 100, 300)) {
            val keys = "ha".repeat(letters / 2) + "h".repeat(letters % 2)
            val combiner = ObadhCombiner()
            type(combiner, keys)
            val preview = combiner.combiningStateFeedback.toString()
            assertEquals(letters.toString(), ObadhKeys.literal(keys), preview)
            assertTrue(preview.length > ObadhKeys.literal(keys.take(64)).length)
            val space = key(' '.code)
            assertEquals(preview, combiner.processEvent(arrayListOf(), space).textToCommit.toString())
        }
        // Backspace back under the bound: the preview is the shorter word's literal again.
        val combiner = ObadhCombiner()
        type(combiner, "ha".repeat(33))
        repeat(3) { assertTrue(combiner.processEvent(arrayListOf(), key(KeyCode.DELETE)).isConsumed) }
        assertEquals(63, combiner.romanInput.length)
        assertTrue(ObadhKeys.withinBound(combiner.romanInput))
        assertEquals(ObadhKeys.literal(combiner.romanInput), combiner.combiningStateFeedback.toString())
        assertEquals("হা".repeat(31) + ObadhKeys.literal("h"), combiner.combiningStateFeedback.toString())
    }
}
