package org.unmukto.obadh

import org.junit.Assert.*
import org.junit.Test
import org.unmukto.obadh.engine.*
import org.unmukto.obadh.engine.ObadhPersonal.Event

class CoreLogicTest {
    private fun correction(text: String, source: Int, edit: Int = 0, frequency: Long = 50_000, confidence: Int? = null, repair: Int? = null) =
        DetailedCorrection(text, source, edit, repair, frequency, confidence)

    @Test fun backspaceRemovesQQAsOneUnit() {
        assertEquals(2, RomanInputRules.deleteCount("baqq"))
        assertEquals(1, RomanInputRules.deleteCount("qqq"))
        assertEquals(1, RomanInputRules.deleteCount("ba"))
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
        val gate = listOf(correction("সঠিক", DetailedCorrection.Source.TRANSLITERATION, confidence = 990))
        for ((roman, fires) in listOf("a" to false, "ab" to false, "abr" to true, "Nar" to false)) {
            val target = AutoInsertGate.resolve(roman, "লিটারাল", gate, listOf("লিটারাল", "সঠিক"), true, 0) { false }
            assertEquals(roman, if (fires) "সঠিক" else null, target)
        }
    }

    @Test fun gateReadsGeneratorOrderAndNeedsTheTargetShown() {
        val gate = listOf(
            correction("ভালো", DetailedCorrection.Source.TRANSLITERATION, confidence = 944),
            correction("ভলো", DetailedCorrection.Source.TRANSLITERATION, confidence = 0),
        )
        assertEquals("ভালো", AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভলো", "ভালো"), true, 7005) { false })
        // Only the first record that differs from the literal is judged; a shown list without it refuses.
        assertNull(AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভলো"), true, 7005) { false })
        assertNull(AutoInsertGate.resolve("valo", "ভাল", gate.reversed(), listOf("ভাল", "ভলো", "ভালো"), true, 7005) { false })
        // Off, or a protected literal or top: the literal stays.
        assertNull(AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভালো"), false, 7005) { false })
        assertNull(AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভালো"), true, 7005) { it == "ভাল" })
        assertNull(AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভালো"), true, 7005) { it == "ভালো" })
    }

    @Test fun exactLoanwordsReplaceEvenWithAutoInsertOff() {
        val gate = listOf(
            correction("কম্পিউটার", DetailedCorrection.Source.ENGLISH_LOANWORD_EXACT, repair = 0),
            correction("কম্পুটের", DetailedCorrection.Source.EDIT_DISTANCE, edit = 1),
        )
        val shown = listOf("কম্পুটের", "কম্পিউটার")
        assertEquals("কম্পিউটার", AutoInsertGate.resolve("computer", "কম্পুটের", gate, shown, false, 0) { true })
        assertNull(AutoInsertGate.resolve("computer", "কম্পিউটার", gate, shown, true, 0) { false })
    }

    @Test fun onceTheBarShowsTheAnswerATargetItDoesNotShowIsNeverApplied() {
        val loanword = listOf(correction("বাস", DetailedCorrection.Source.ENGLISH_LOANWORD_EXACT, repair = 0))
        val shown = listOf("বুস", "বুঝ", "বস")
        assertNull(AutoInsertGate.resolve("bus", "বুস", loanword, shown, true, 15) { false })
        assertEquals("বাস", AutoInsertGate.resolve("bus", "বুস", loanword, shown + "বাস", true, 15) { false })
        val gate = listOf(correction("ভালো", DetailedCorrection.Source.TRANSLITERATION, confidence = 944))
        assertNull(AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভলো"), true, 7005) { false })
        // Space commits the entry beside the literal, and that is only ever the target.
        assertEquals(shown, ObadhBar.typing(shown, null))
    }

    @Test fun aLoanwordCommittedBeforeTheAnswerStillApplies() {
        // No bar has shown the answer for the open word: the exact loanword is not checked against one.
        val loanword = listOf(correction("বাস", DetailedCorrection.Source.ENGLISH_LOANWORD_EXACT, repair = 0))
        val shown = listOf("বুস", "বুঝ", "বস", "বুশ", "বসু", "বুসে")
        assertEquals("বাস", AutoInsertGate.resolve("bus", "বুস", loanword, shown, true, 15, beforeAnswer = true) { false })
        assertEquals("বাস", AutoInsertGate.resolve("bus", "বুস", loanword, shown, false, 15, beforeAnswer = true) { true })
        // The bar puts it where space commits, six entries still.
        assertEquals(listOf("বুস", "বাস", "বুঝ", "বস", "বুশ", "বসু"), ObadhBar.typing(shown, "বাস"))
        // The ordinary gate keeps its rule before the answer: its target must be on the bar computed at the commit.
        val gate = listOf(correction("ভালো", DetailedCorrection.Source.TRANSLITERATION, confidence = 944))
        assertNull(AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভলো"), true, 7005, beforeAnswer = true) { false })
        assertEquals("ভালো", AutoInsertGate.resolve("valo", "ভাল", gate, listOf("ভাল", "ভালো"), true, 7005, beforeAnswer = true) { false })
    }

    @Test fun barShowsLiteralThenLearnedOrderWithTheTargetBesideIt() {
        val shown = ObadhBar.shown("ভাল", listOf("ভালো", "ভাল", "", "বলো", "ভলো", "ভালোই", "ভালই", "ভালে"))
        assertEquals(listOf("ভাল", "ভালো", "বলো", "ভলো", "ভালোই", "ভালই"), shown)
        assertEquals(listOf("ভাল", "ভলো", "ভালো", "বলো", "ভালোই", "ভালই"), ObadhBar.typing(shown, "ভলো"))
        assertEquals(shown, ObadhBar.typing(shown, null))
    }

    @Test fun wordEmojiTapsFollowThePhraseOrReplaceTheWord() {
        assertEquals(WordEmojiPolicy.Pick.REPLACE_WORD, WordEmojiPolicy.pick(1, wordOpen = true))
        assertEquals(WordEmojiPolicy.Pick.FOLLOW_PHRASE, WordEmojiPolicy.pick(2, wordOpen = true))
        assertEquals(WordEmojiPolicy.Pick.FOLLOW_PHRASE, WordEmojiPolicy.pick(3, wordOpen = true))
        assertEquals(WordEmojiPolicy.Pick.AT_CARET, WordEmojiPolicy.pick(2, wordOpen = false))
        assertEquals(WordEmojiPolicy.Pick.AT_CARET, WordEmojiPolicy.pick(1, wordOpen = false))
    }

    @Test fun commitsMapToLearningEvents() {
        val typed = LearningPolicy.COMMIT_TYPED
        val manual = LearningPolicy.COMMIT_MANUAL_PICK
        val decided = LearningPolicy.COMMIT_DECIDED
        fun event(typedWord: String, keys: String, chosen: String, type: Int, gesture: Boolean = false, resumed: Boolean = false, fragment: Boolean = false) =
            LearningPolicy.event(typedWord, keys, chosen, type, gesture, resumed, fragment)
        assertEquals(Event.TYPED, event("ভাল", "val", "ভাল", typed))
        assertEquals(Event.AUTO_KEPT, event("ভাল", "valo", "ভালো", decided))
        assertEquals(Event.EXPLICIT_KEEP, event("ভাল", "valo", "ভাল", manual))
        assertEquals(Event.TAPPED, event("ভাল", "valo", "ভালো", manual))
        assertEquals(Event.TAPPED, event("", "", "ভালো", manual)) // a next word
        assertEquals(Event.TAPPED, event("ভাল", "", "ভালো", manual, resumed = true))
        assertNull(event("ভালো", "", "ভালো", manual, resumed = true))
        assertNull(event("ভালো", "", "ভালো", typed, resumed = true))
        assertEquals(Event.AUTO_KEPT, event("বাংলা", "", "বাংলা", typed, gesture = true))
        assertEquals(Event.TAPPED, event("বাংলা", "", "বাঙলা", manual, gesture = true))
        assertNull(event("ভাল", "valo", "ভাল", typed, fragment = true))
        assertNull(event("ভাল", "valo", "❤️", manual)) // emoji teach nothing
        assertNull(event("১২৩", "", "১২৩", typed)) // nor digits
    }
}
