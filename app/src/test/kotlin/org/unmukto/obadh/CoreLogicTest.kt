package org.unmukto.obadh

import org.junit.Assert.*
import org.junit.Test
import org.unmukto.obadh.engine.*

private class FakeEngine : BanglaTypingEngine {
    override fun transliterate(input: String) = "<$input>"
    override fun compositionSuggestions(romanInput: String, limit: Int) = emptyList<String>()
    override fun autosuggestSuggestions(context: String, limit: Int) = emptyList<String>()
}

private class FakeDocument(var text: String = "") : TextDocumentEditing {
    override val contextBeforeInput get() = text
    override fun insertText(text: String) { this.text += text }
    override fun deleteBackward() { text = text.dropLast(1) }
    override fun deleteBeforeCursor(charCount: Int) { text = text.dropLast(charCount) }
}

/** A host whose key-event deletes land late: deleteBackward is a no-op until later. */
private class LaggyKeyEventDocument(var text: String) : TextDocumentEditing {
    override val contextBeforeInput get() = text
    override fun insertText(text: String) { this.text += text }
    override fun deleteBackward() { /* applied after our next read */ }
    override fun deleteBeforeCursor(charCount: Int) { text = text.dropLast(charCount) }
}

class CoreLogicTest {
    @Test fun khandaTaShortcutOnlyForSingleQ() {
        assertEquals("sot``", KeyboardComposer.engineInput("sotq"))
        assertEquals("tqq", KeyboardComposer.engineInput("tqq"))
        assertEquals("Ut``", KeyboardComposer.engineInput("Utq"))
    }

    @Test fun backspaceRemovesQQAsOneUnit() {
        val c = KeyboardComposer(FakeEngine())
        "baqq".forEach { c.append(it.toString()) }
        c.deleteBackward()
        assertEquals("ba", c.romanBuffer)
        val d = KeyboardComposer(FakeEngine())
        "qqq".forEach { d.append(it.toString()) }
        d.deleteBackward()
        assertEquals("qq", d.romanBuffer)
    }

    @Test fun staleAutocorrectResultIsDropped() {
        val c = KeyboardComposer(FakeEngine())
        c.append("a")
        val stale = c.generation
        c.append("b")
        c.mergeAutocorrectCandidates(listOf("x"), stale)
        assertEquals(1, c.activeSuggestions.size)
    }

    @Test fun gateRejectsUnknownAndCompletionChannels() {
        fun cand(src: Int, edit: Int = 1, freq: Long = 1000) = DetailedCorrection("w", src, edit, null, freq)
        assertFalse(AutoInsertGate.shouldAutoInsert(0, cand(99), false))
        assertFalse(AutoInsertGate.shouldAutoInsert(0, cand(DetailedCorrection.Source.PREFIX_COMPLETION), false))
        assertTrue(AutoInsertGate.shouldAutoInsert(0, cand(DetailedCorrection.Source.EDIT_DISTANCE), false))
        assertFalse(AutoInsertGate.shouldAutoInsert(0, cand(DetailedCorrection.Source.EDIT_DISTANCE), true))
        assertFalse(AutoInsertGate.shouldAutoInsert(0, cand(DetailedCorrection.Source.EDIT_DISTANCE, freq = 39), false))
    }

    @Test fun gateRatioRuleMatchesManusCase() {
        val c = DetailedCorrection("মানুষ", DetailedCorrection.Source.CONSONANT_CONFUSION, 3, null, 95_278)
        assertTrue(AutoInsertGate.shouldAutoInsert(49, c, false))
        assertFalse(AutoInsertGate.shouldAutoInsert(5_000, c, false))
    }

    @Test fun emoticonAlternativesNeverReplaceLiteralAutomatically() {
        val emoji = DetailedCorrection("😃", DetailedCorrection.Source.EMOTICON_EXACT, 0, 0, Long.MAX_VALUE)
        assertFalse(AutoInsertGate.shouldAutoInsert(0, emoji, false))
        val composer = KeyboardComposer(FakeEngine())
        composer.append(":)")
        composer.mergeAutocorrectCandidates(listOf(emoji.text), composer.generation)
        composer.resolveAutocorrectTarget(true, 0, listOf(emoji)) { false }
        assertEquals("<:)>", composer.commitText)
        assertEquals(listOf("<:)>", "😃"), composer.activeSuggestions.map { it.text })
    }

    @Test fun appendOnlyRenderingInsertsTailWithoutDeleting() {
        val doc = FakeDocument()
        val ctl = TextCompositionController()
        ctl.setComposition("বা", doc)
        ctl.setComposition("বাং", doc)
        assertEquals("বাং", doc.text)
        assertEquals("বাং", ctl.composedText)
    }

    @Test fun reshapeReplacesOnlyChangedSuffix() {
        val doc = FakeDocument("hello ")
        val ctl = TextCompositionController()
        ctl.setComposition("কি", doc)
        ctl.setComposition("কো", doc)
        assertEquals("hello কো", doc.text)
    }

    @Test fun rewriteNeverEatsThePrecedingSpace() {
        // "jukto borrno": a reshape of the second word must leave "যুক্ত " intact,
        // even on a host that applies key-event deletes late.
        val doc = LaggyKeyEventDocument("যুক্ত ")
        val ctl = TextCompositionController()
        listOf("ব", "বর", "বর্", "বর্ন", "বর্ণ").forEach { ctl.setComposition(it, doc) }
        ctl.setComposition("বর্ণ", doc)
        assertEquals("যুক্ত বর্ণ", doc.text)
        ctl.setComposition("বরণ", doc)
        assertEquals("যুক্ত বরণ", doc.text)
    }

    @Test fun movedCursorNeverDeletesForeignText() {
        val doc = FakeDocument()
        val ctl = TextCompositionController()
        ctl.setComposition("আমি", doc)
        doc.text = "other" // host changed text under us
        ctl.setComposition("আমার", doc)
        assertEquals("otherআমার", doc.text)
    }

    @Test fun packedStringListRoundTrips() {
        val a = "আমি".toByteArray(); val b = byteArrayOf()
        fun le(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte())
        val bytes = le(2) + le(a.size) + a + le(b.size) + b
        assertEquals(listOf("আমি", ""), PackedRecords.parseStringList(bytes))
    }

    @Test fun packedDetailedRecordsCarryTheV3Confidence() {
        fun u16(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte())
        fun u32(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte())
        fun u64(n: Long) = ByteArray(8) { (n shr (8 * it)).toByte() }
        fun record(text: String, source: Int, edit: Int, repair: Int, freq: Long, confidence: Int): ByteArray {
            val t = text.toByteArray()
            return u32(t.size) + t + byteArrayOf(source.toByte()) + u16(edit) + u16(repair) + u64(freq) + u16(confidence)
        }
        val bytes = u32(2) +
            record("ভালো", DetailedCorrection.Source.TRANSLITERATION, 2, 0xFFFF, 120_000, 944) +
            record("মানুষ", DetailedCorrection.Source.CONSONANT_CONFUSION, 3, 0, 95_278, 0xFFFF)
        val parsed = PackedRecords.parseDetailedCorrections(bytes)
        assertEquals(
            listOf(
                DetailedCorrection("ভালো", 12, 2, null, 120_000, 944),
                DetailedCorrection("মানুষ", 7, 3, 0, 95_278, null),
            ),
            parsed,
        )
        // A record cut before its trailing confidence is incomplete and dropped.
        assertEquals(parsed.take(1), PackedRecords.parseDetailedCorrections(bytes.copyOf(bytes.size - 1)))
    }

    @Test fun learnedChannelFiresOnConfidence() {
        fun learned(confidence: Int?, freq: Long = 21_081) =
            DetailedCorrection("বন্ধু", DetailedCorrection.Source.TRANSLITERATION, 9, null, freq, confidence)
        // At or above the floor the learned channel fires regardless of cost or baseline.
        assertTrue(AutoInsertGate.shouldAutoInsert(0, learned(900), false))
        assertTrue(AutoInsertGate.shouldAutoInsert(1_000_000, learned(944), false))
        assertFalse(AutoInsertGate.shouldAutoInsert(0, learned(944), true))
        // Below it, only the rare-baseline ratio rule applies: bondu (বন্দু 25 → বন্ধু 21081, 891).
        assertTrue(AutoInsertGate.shouldAutoInsert(25, learned(891), false))
        assertFalse(AutoInsertGate.shouldAutoInsert(0, learned(891), false))
        assertFalse(AutoInsertGate.shouldAutoInsert(5_000, learned(891), false))
        assertFalse(AutoInsertGate.shouldAutoInsert(25, learned(499), false))
        assertFalse(AutoInsertGate.shouldAutoInsert(25, learned(891, freq = 39), false))
        // A missing confidence never fires.
        assertFalse(AutoInsertGate.shouldAutoInsert(25, learned(null), false))
    }

    @Test fun oneAndTwoLetterWordsAreNeverAutoCorrected() {
        for ((roman, fires) in listOf("a" to false, "ab" to false, "abr" to true, "Nar" to false)) {
            val composer = KeyboardComposer(FakeEngine())
            roman.forEach { composer.append(it.toString()) }
            composer.mergeAutocorrectCandidates(listOf("সঠিক"), composer.generation)
            composer.resolveAutocorrectTarget(true, 0, listOf(
                DetailedCorrection("সঠিক", DetailedCorrection.Source.TRANSLITERATION, 0, null, 50_000, 990),
            )) { false }
            assertEquals(roman, if (fires) "সঠিক" else null, composer.autocorrectTarget)
        }
    }

    @Test fun smartPunctuation() {
        assertEquals(SmartPunctuationResult(1, "—"), SmartPunctuation.literalSubstitution("-", "a-"))
        assertEquals(SmartPunctuationResult(2, "…"), SmartPunctuation.literalSubstitution(".", "a.."))
        assertEquals("“", SmartPunctuation.literalSubstitution("\"", "").insertion)
        assertEquals(SmartPunctuationResult(1, "। "), SmartPunctuation.doubleSpaceSubstitution("আমি "))
        assertNull(SmartPunctuation.doubleSpaceSubstitution("আমি"))
    }
}
