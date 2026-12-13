package org.unmukto.obadh

import helium314.keyboard.latin.obadh.ObadhContext
import org.junit.Assert.*
import org.junit.Test
import org.unmukto.obadh.engine.*
import org.unmukto.obadh.engine.ObadhPersonal.Event
import org.unmukto.obadh.settings.PersonalFiles
import java.nio.file.Files

/** The bridge, the models and the app's policies together, on the real engine. */
class EngineIntegrationTest {
    private val now = 1_765_000_000L

    @Test fun everyPartOpensAndBindsTheRanker() {
        val model = RealEngine.requireModel()
        assertTrue(model.parts.toString(), model.parts.complete)
        assertEquals(ObadhStatus.OK, model.parts.rankerOutcome)
        for (part in 0..4) assertEquals(ObadhStatus.OK, model.partStatus(part))
        assertNotEquals(0L, model.fingerprint)
        assertEquals("1.1.0", EngineInfo.version())
    }

    /** The iOS real-data cases at space, on exactly the files models.lock pins. */
    @Test fun theCalibrationCasesHoldOnThePinnedModels() {
        val model = RealEngine.requireModel()
        assertEquals("2bd835227b391cb1".toULong(16).toLong(), model.fingerprint)
        ObadhSession(model, null).use { session ->
            fun space(keys: String): String? {
                val literal = ObadhKeys.literal(keys)
                val ranking = session.rank("", keys, now, ObadhSession.MAX_LIST)
                val shown = ObadhBar.shown(literal, ranking.items.map { it.text })
                return AutoInsertGate.resolve(keys, literal, ranking.gate!!, shown, true, model.frequency(literal)) { false }
            }
            mapOf("valo" to "ভালো", "plz" to "প্লিজ", "jonno" to "জন্য", "bondu" to "বন্ধু", "banhla" to "বাংলা", "manus" to "মানুষ")
                .forEach { (keys, word) -> assertEquals(keys, word, space(keys)) }
            listOf("amar", "tumi", "kemon", "bangla", "korchi", "ami").forEach { assertNull(it, space(it)) }
            listOf("TrYak", "kSh", "praNer", "12").forEach { keys ->
                assertTrue(keys, model.detailed(keys, ObadhSession.MAX_LIST).none { it.source == DetailedCorrection.Source.TRANSLITERATION })
            }
        }
    }

    @Test fun theBarAndTheGateReadOneAnswer() {
        val model = RealEngine.requireModel()
        ObadhSession(model, null).use { session ->
            val ranking = session.rank("আমি ", "valo", now, ObadhSession.MAX_LIST)
            val literal = ObadhKeys.literal("valo")
            assertEquals("ভাল", literal)
            assertEquals(literal, ranking.literal?.text)
            assertTrue(ranking.probabilities)
            val gate = checkNotNull(ranking.gate)
            assertEquals(model.detailed("valo", ObadhSession.MAX_LIST), gate)
            // Every generator item of the learned order points back at its gate record.
            for (item in ranking.items) item.generatorIndex?.let { assertEquals(gate[it].text, item.text) }
            val shown = ObadhBar.shown(literal, ranking.items.map { it.text })
            assertEquals("ভালো", AutoInsertGate.resolve("valo", literal, gate, shown, true, model.frequency(literal)) { false })
            assertEquals(Ranking.EMPTY.items, session.rank("", "", now).items)
        }
    }

    /** Exact loanwords are on the bar once it shows the answer, and apply at a commit that comes before it. */
    @Test fun exactLoanwordsAreOnTheBarTheyCommitFrom() {
        val model = RealEngine.requireModel()
        ObadhSession(model, null).use { session ->
            mapOf("bus" to "বাস", "computer" to "কম্পিউটার", "office" to "অফিস", "okay" to "ওকে", "amazon" to "অ্যামাজন",
                "widget" to "উইজেট", "workflow" to "ওয়ার্কফ্লো").forEach { (keys, word) ->
                val literal = ObadhKeys.literal(keys)
                val ranking = session.rank("", keys, now, ObadhSession.MAX_LIST)
                val shown = ObadhBar.shown(literal, ranking.items.map { it.text })
                assertTrue("$keys $shown", word in shown)
                for (beforeAnswer in listOf(false, true)) {
                    val target = AutoInsertGate.resolve(keys, literal, ranking.gate!!, shown, false, model.frequency(literal), beforeAnswer) { false }
                    assertEquals("$keys $beforeAnswer", word, target)
                    assertEquals(word, ObadhBar.typing(shown, target)[1])
                }
            }
        }
    }

    @Test fun nextWordsFollowContextAndPersonalLearning() {
        val model = RealEngine.requireModel()
        ObadhPersonal().use { personal ->
            ObadhSession(model, personal).use { session ->
                ObadhSession(model, null).use { plain ->
                    assertTrue(session.nextWords("আমি ", 6, now).isNotEmpty())
                    val word = "অবাধপরীক্ষাশব্দ"
                    repeat(8) { assertNotEquals(0L, personal.learn(model, "আমার ", word, Event.TYPED, now).receipt) }
                    assertTrue(word in session.nextWords("আমার ", 6, now).map { it.text })
                    assertFalse(word in plain.nextWords("আমার ", 6, now).map { it.text })
                    assertEquals(ObadhStatus.OK, session.sync("আমার "))
                }
            }
        }
    }

    /**
     * The keyboard passes the text before a word through ObadhContext. For any field the engine
     * reads from it exactly what it reads from the whole text: what a commit learns (a glide's
     * included), the next words and the ranking.
     */
    @Test fun thePassedContextReadsAsTheWholeText() {
        val model = RealEngine.requireModel()
        val word = "ভাত"
        val texts = listOf(
            "আমি ",
            "আমি " + "hello ".repeat(100), // the previous Bangla word 600 units back, same sentence
            "x".repeat(600) + " ", // one long token: what follows it does not start a sentence
            "আমি তুমি সে ".repeat(400), // past the engine's window
            "শুভ " + "😀".repeat(2100) + " আমার ", // a surrogate pair at the cut
        )
        for (text in texts) {
            val passed = ObadhContext.before(text + word, word)
            assertTrue(text.endsWith(passed))
            fun learned(committed: String) = ObadhPersonal().use { personal ->
                personal.learn(model, committed, word, Event.TYPED, now)
                personal.export()
            }
            assertArrayEquals(text.take(24), learned(text), learned(passed))
            ObadhSession(model, null).use { whole ->
                ObadhSession(model, null).use { session ->
                    assertEquals(text.take(24), whole.nextWords(text, 6, now), session.nextWords(passed, 6, now))
                    assertEquals(text.take(24), whole.rank(text, "valo", now, ObadhSession.MAX_LIST),
                        session.rank(passed, "valo", now, ObadhSession.MAX_LIST))
                }
            }
        }
    }

    @Test fun undoUnlearnsOnceAndProtectsTheLiteral() {
        val model = RealEngine.requireModel()
        ObadhPersonal().use { personal ->
            val kept = personal.learn(model, "", "ভালো", Event.AUTO_KEPT, now)
            assertNotEquals(0L, kept.receipt)
            assertTrue(personal.unlearn(kept.receipt))
            assertFalse(personal.unlearn(kept.receipt))
            personal.learn(model, "", "ভাল", Event.UNDO, now)
            assertTrue(personal.isProtected("ভাল", now))
            ObadhSession(model, personal).use { session ->
                val ranking = session.rank("", "valo", now, ObadhSession.MAX_LIST)
                val shown = ObadhBar.shown("ভাল", ranking.items.map { it.text })
                assertNull(AutoInsertGate.resolve("valo", "ভাল", ranking.gate!!, shown, true, model.frequency("ভাল")) { personal.isProtected(it, now) })
            }
        }
    }

    @Test fun aClearMarkerKeepsOlderSnapshotsOut() {
        val model = RealEngine.requireModel()
        val dir = Files.createTempDirectory("obadh-personal").toFile()
        try {
            val files = PersonalFiles(dir)
            ObadhPersonal().use { personal ->
                personal.learn(model, "আমার ", "নাম", Event.TYPED, now)
                files.write(personal.export())
                assertEquals(0L, files.readMarker())
                val marker = files.raiseMarker()
                assertEquals(1L, marker)
                personal.clear(marker)
                assertEquals(marker, personal.generation)
            }
            ObadhPersonal().use { fresh ->
                val stored = checkNotNull(files.read())
                assertTrue(files.isPersonalStore(stored))
                // The snapshot predates the marker: it imports as an empty store at the marker.
                assertEquals(ObadhStatus.OK, fresh.import(stored, files.readMarker(), now))
                assertEquals(files.readMarker(), fresh.generation)
                assertTrue(fresh.export().size < stored.size)
                // A store saved after a clear the marker does not know of is refused (kept apart).
                fresh.clear(5)
                assertEquals(ObadhStatus.PERSONAL_STORE_BEFORE_CLEAR, ObadhPersonal().use { it.import(fresh.export(), 1, now) })
            }
            // An empty store still exports as a store, so a save never refuses it.
            assertTrue(files.isPersonalStore(ObadhPersonal().use { it.export() }))
            assertTrue(files.keepAside(files.readMarker(), now))
            assertNull(files.read())
            assertFalse(files.isPersonalStore("OBPERSONAL".toByteArray()))
            assertTrue(files.deleteAll())
            assertTrue(dir.listFiles { f -> f.name.contains("unreadable") }.isNullOrEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun wordEmojiTellsAWordFromAPhrase() {
        val model = RealEngine.requireModel()
        val word = model.wordEmoji("জন্মদিন")
        assertEquals(1, word.words)
        assertTrue("🎂" in word.emoji)
        val phrase = model.wordEmoji("শুভ জন্মদিন")
        assertEquals(2, phrase.words)
        assertTrue(phrase.emoji.isNotEmpty())
        assertEquals(WordEmojiPolicy.Pick.FOLLOW_PHRASE, WordEmojiPolicy.pick(phrase.words, wordOpen = true))
        assertEquals(WordEmojiPolicy.Pick.REPLACE_WORD, WordEmojiPolicy.pick(word.words, wordOpen = true))
        assertTrue(model.wordEmoji("ভালোবাসা").emoji.first() == "❤️")
        // Trailing space after a commit still finds the words; a sentence end does not.
        assertEquals(2, model.wordEmoji("শুভ জন্মদিন ").words)
        assertEquals(WordEmoji.NONE, model.wordEmoji("জন্মদিন।"))
        assertEquals(WordEmoji.NONE, model.wordEmoji("এইটাশব্দনা"))
        for (w in listOf("ভালোবাসা", "হাসি", "হাত", "মানুষ", "ফুল")) {
            val e = model.wordEmoji(w).emoji
            assertTrue("$w exceeded 3", e.size <= 3)
            assertTrue(e.none { x -> x.codePoints().anyMatch { it in 0x1F3FB..0x1F3FF } })
        }
    }

    @Test fun keysLiteralNeedsNoModel() {
        RealEngine.requireLibrary()
        assertEquals("সৎ", ObadhKeys.literal("sotq"))
        assertEquals("", ObadhKeys.literal(""))
    }
}
