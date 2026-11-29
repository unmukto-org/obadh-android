package org.unmukto.obadh.voice

import org.junit.Assert.*
import org.junit.Test
import java.util.Random

/** The transcript builder, the punctuation merge and the editor reconciler. No device, no model. */
class VoiceTextTest {
    /** The editor as an input method sees it: text committed for good, then a composing tail. */
    private class Editor(var committed: String = "") {
        var composing = ""
        val text get() = committed + composing
        fun apply(write: VoiceWrite?) {
            write ?: return
            committed += write.commit
            composing = write.composing
        }
    }

    @Test fun lastWordIsHeldBackUntilTwoHypothesesAgree() {
        val builder = VoiceTranscriptBuilder()
        builder.setOpenPhrase("আমি")
        assertEquals(VoiceTranscript("আমি", 0, false), builder.transcript)
        builder.setOpenPhrase("আমি ভাত")
        // "আমি" was in both readings and is no longer last: committed. "ভাত" may still change.
        assertEquals("আমি", builder.transcript.stableText)
        builder.setOpenPhrase("আমি ভাল খাই")
        assertEquals("আমি", builder.transcript.stableText) // "ভাত" became "ভাল": never committed
        builder.setOpenPhrase("আমি ভাল খাই না")
        assertEquals("আমি ভাল খাই", builder.transcript.stableText)
        assertEquals("আমি ভাল খাই না", builder.transcript.text)
    }

    @Test fun aPauseCommitsEverythingAndFinishIsFinal() {
        val builder = VoiceTranscriptBuilder()
        builder.setOpenPhrase("আমি ভাত")
        builder.commitAll()
        assertEquals("আমি ভাত", builder.transcript.stableText)
        assertEquals(2, builder.wordCount)
        // The recognizer keeps its context after a pause and may revise; frozen words win.
        builder.setOpenPhrase("আমরা ভাত খাই")
        assertEquals("আমি ভাত খাই", builder.transcript.text)
        builder.closeOpenPhrase("আমরা ভাত খাই")
        builder.finish()
        assertEquals(VoiceTranscript("আমি ভাত খাই", "আমি ভাত খাই".length, true), builder.transcript)
    }

    @Test fun committedTextNeverChangesWhateverTheRecognizerSays() {
        val random = Random(7)
        val vocabulary = listOf("আমি", "তুমি", "ভাত", "খাই", "না", "বাংলা", "গান", "ভালো")
        repeat(200) {
            val builder = VoiceTranscriptBuilder()
            val editor = Editor("আগে")
            val dictation = VoiceDictation("d", editor.committed)
            var previousStable = ""
            repeat(30) {
                when (random.nextInt(10)) {
                    0 -> builder.commitAll()
                    1 -> builder.closeOpenPhrase(List(random.nextInt(4)) { vocabulary[random.nextInt(vocabulary.size)] }.joinToString(" "))
                    else -> builder.setOpenPhrase(List(random.nextInt(6)) { vocabulary[random.nextInt(vocabulary.size)] }.joinToString(" "))
                }
                val transcript = builder.transcript
                assertTrue(transcript.stableText.startsWith(previousStable))
                previousStable = transcript.stableText
                val before = editor.committed
                editor.apply(dictation.onTranscript(transcript))
                assertTrue("committed text was rewritten", editor.committed.startsWith(before))
            }
            builder.finish()
            editor.apply(dictation.onTranscript(builder.transcript))
            assertEquals("", editor.composing)
            val heard = builder.transcript.text
            assertEquals(if (heard.isEmpty()) "আগে" else "আগে $heard", editor.text)
        }
    }

    @Test fun wordsAreNormalizedToNfc() {
        // The letter YYA has two spellings; NFC keeps the two-code-point one, so both read as one word.
        assertEquals(VoiceTranscriptBuilder.words("\u09af\u09bc"), VoiceTranscriptBuilder.words("\u09df"))
        // The vowel sign O typed as its two halves is the one sign.
        assertEquals(listOf("\u0995\u09cb"), VoiceTranscriptBuilder.words("\u0995\u09c7\u09be"))
        assertEquals(listOf("ক", "খ"), VoiceTranscriptBuilder.words("  ক \n খ "))
    }

    @Test fun aSpaceLeadsTheDictationOnlyAfterAWord() {
        assertEquals(" ", VoiceDraftReconciler("আমি").leadingSeparator)
        assertEquals("", VoiceDraftReconciler("আমি ").leadingSeparator)
        assertEquals("", VoiceDraftReconciler("").leadingSeparator)
        assertEquals("", VoiceDraftReconciler(null).leadingSeparator)
        assertEquals("", VoiceDraftReconciler("আমি\n").leadingSeparator)
    }

    @Test fun eachWriteCommitsTheSettledWordsAndLeavesTheTailComposing() {
        val editor = Editor("আমি")
        val dictation = VoiceDictation("d", editor.committed)
        assertNull(dictation.onTranscript(VoiceTranscript.EMPTY))
        assertEquals(VoiceWrite("", " ভাত", false), dictation.onTranscript(VoiceTranscript("ভাত", 0, false)))
        editor.apply(VoiceWrite("", " ভাত", false))
        val next = dictation.onTranscript(VoiceTranscript("ভাত খাই", 3, false))
        assertEquals(VoiceWrite(" ভাত", " খাই", false), next)
        editor.apply(next)
        assertNull("the same snapshot writes nothing", dictation.onTranscript(VoiceTranscript("ভাত খাই", 3, false)))
        editor.apply(dictation.onTranscript(VoiceTranscript("ভাত খাই", 7, true)))
        assertEquals("আমি ভাত খাই", editor.committed)
        assertEquals("", editor.composing)
        assertTrue(dictation.hasText)
    }

    @Test fun aStaleSnapshotCannotTakeBackCommittedText() {
        val dictation = VoiceDictation("d", "")
        dictation.onTranscript(VoiceTranscript("ভাত খাই", 7, false))
        // Shorter than what is committed: out of date, ignored.
        assertNull(dictation.onTranscript(VoiceTranscript("ভাত", 0, false)))
        assertEquals(VoiceWrite("", " না", false), dictation.onTranscript(VoiceTranscript("ভাত খাই না", 3, false)))
    }

    @Test fun theFullStopKeyGivesTheDaariAndPairsOpenThenClose() {
        assertEquals("।", VoicePunctuation.markForKey('.'.code, emptyList()))
        assertEquals("।", VoicePunctuation.markForKey('।'.code, emptyList()))
        assertEquals(",", VoicePunctuation.markForKey(','.code, emptyList()))
        assertEquals("?", VoicePunctuation.markForKey('?'.code, emptyList()))
        assertEquals("“", VoicePunctuation.markForKey('"'.code, emptyList()))
        assertEquals("”", VoicePunctuation.markForKey('"'.code, listOf("“")))
        assertEquals("“", VoicePunctuation.markForKey('"'.code, listOf("“", "”")))
        assertNull(VoicePunctuation.markForKey('a'.code, emptyList()))
        assertNull(VoicePunctuation.markForKey(' '.code, emptyList()))
        assertNull(VoicePunctuation.markForKey('1'.code, emptyList()))
    }

    @Test fun marksAttachToTheirNeighboursWithBanglaSpacing() {
        assertEquals("আমি, তুমি। (সে) “না” ভাল-মন্দ",
            VoicePunctuation.join(listOf("আমি", ",", "তুমি", "।", "(", "সে", ")", "“", "না", "”", "ভাল", "-", "মন্দ")))
    }

    @Test fun aPendingMarkFollowsTheWordsAndAPinnedOneStaysPut() {
        val transcript = VoiceTranscript("আমি ভাত খাই", 3, false)
        val pending = VoicePunctuation.merge(transcript, listOf(VoicePunctuation.Placed(1, "।")))
        assertEquals("আমি ভাত খাই।", pending.text)
        assertEquals("আমি", pending.stableText) // a pending mark is never committed
        val pinned = VoicePunctuation.merge(VoiceTranscript("আমি ভাত খাই", 7, false), listOf(VoicePunctuation.Placed(1, "।", afterWord = 2)))
        assertEquals("আমি ভাত। খাই", pinned.text)
        assertEquals("আমি ভাত।", pinned.stableText)
        // The phrase was revised to fewer words than the mark's position: the mark is kept, at the end.
        assertEquals("আমি।", VoicePunctuation.merge(VoiceTranscript("আমি", 0, false), listOf(VoicePunctuation.Placed(1, "।", afterWord = 2))).text)
    }

    @Test fun aMarkTypedWhileSpeakingLandsAfterTheWordsSpokenBeforeIt() {
        val editor = Editor()
        val dictation = VoiceDictation("d", "")
        editor.apply(dictation.onTranscript(VoiceTranscript("আমি ভাত", 3, false)))
        val (id, write) = dictation.addMark("।")
        editor.apply(write)
        assertEquals("আমি ভাত।", editor.text)
        assertEquals(listOf("।"), dictation.placedMarks)
        // The recognizer catches up: the words before the key are committed, then the mark is pinned.
        editor.apply(dictation.markAnchored(id, 2))
        editor.apply(dictation.onTranscript(VoiceTranscript("আমি ভাত", 7, false)))
        assertEquals("আমি ভাত।", editor.committed)
        editor.apply(dictation.onTranscript(VoiceTranscript("আমি ভাত তুমি", 7, false)))
        assertEquals("আমি ভাত। তুমি", editor.text)
        editor.apply(dictation.onTranscript(VoiceTranscript("আমি ভাত তুমি", 12, true)))
        assertEquals("আমি ভাত। তুমি", editor.committed)
    }

    @Test fun aMarkBeforeAnyWordClosesWhatWasAlreadyInTheField() {
        val editor = Editor("আমি")
        val dictation = VoiceDictation("d", editor.committed)
        editor.apply(dictation.addMark("।").second)
        assertEquals("আমি।", editor.text) // no space before a closing mark
    }
}
