package org.unmukto.obadh

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.unmukto.obadh.engine.*
import java.io.File

/**
 * The engine's shared typing cases (src/test/resources/typing-cases, from obadh_engine v1.0.0)
 * run through Android's own policies: the auto-insert gate ([AutoInsertGate.resolve]), the
 * learning events ([LearningPolicy]) and undo, with the stub engine each case carries. Android's
 * composer is HeliBoard's, so this runner models only what the policies decide: the open word's
 * literal, replacement and protection, what commits, and which learn and unlearn calls follow.
 * Cases outside that (smileys, word emoji, field kinds, cursor moves, punctuation commits, an
 * answer still pending at the commit) are counted as not applicable, each with its reason.
 */
class TypingCasesTest {
    private val cases = JSONArray(File("src/test/resources/typing-cases/cases.json").readText())

    private class NotApplicable(reason: String) : Exception(reason)

    private class Learned(val label: String, val event: Int, val committed: String, val word: String)

    private class Run(val case: JSONObject) {
        val engine: JSONObject = case.getJSONObject("engine")
        val slots = case.getJSONObject("settings").optInt("slots", 3)
        val autoReplace = case.getJSONObject("settings").optBoolean("autoReplace", true)
        val protected = engine.getJSONArray("protected").let { a -> (0 until a.length()).map(a::getString).toMutableSet() }
        var text = case.getJSONObject("start").getString("text")
        var keys = ""
        var target: String? = null
        val learned = ArrayList<Learned>()
        val unlearned = ArrayList<String>()
        var undo: Triple<String, String, String>? = null // literal, inserted, receipt label

        init {
            if ("ios" !in case.getJSONArray("appliesTo").let { a -> (0 until a.length()).map(a::getString) })
                throw NotApplicable("not an iOS case")
            if (case.getString("category") in setOf("smiley", "emoji", "field", "literalMode"))
                throw NotApplicable("category ${case.getString("category")}")
            if (case.getString("field") != "text" || case.getJSONObject("start").getInt("cursor") != text.length)
                throw NotApplicable("field or start cursor")
            if (case.getJSONObject("fieldOptions").length() > 0) throw NotApplicable("iOS host field options")
        }

        fun literal(k: String) = engine.getJSONObject("literals").getString(k)

        fun gate(k: String): List<DetailedCorrection> {
            val answer = engine.getJSONObject("answers").optJSONObject(k) ?: return emptyList()
            val list = answer.getJSONArray("gate")
            return (0 until list.length()).map { i ->
                val r = list.getJSONObject(i)
                DetailedCorrection(r.getString("text"), r.getInt("source"), r.getInt("editCost"),
                    if (r.isNull("romanRepairCost")) null else r.getInt("romanRepairCost"),
                    r.getString("frequency").toLong(), if (r.isNull("confidence")) null else r.getInt("confidence"))
            }
        }

        fun literalFrequency(k: String) = engine.getJSONObject("answers").optJSONObject(k)?.getString("literalFrequency")?.toLong() ?: 0L

        /**
         * The bar per gate.json: the literal, then the gate texts in order, cut to the slots; a
         * case's `display` list (the learned order on Android) replaces the gate texts there.
         */
        fun offered(k: String): List<String> {
            val display = engine.getJSONObject("answers").optJSONObject(k)?.optJSONArray("display")
            val texts = display?.let { a -> (0 until a.length()).map(a::getString) } ?: gate(k).map { it.text }
            return (listOf(literal(k)) + texts).filter { it.isNotEmpty() }.distinct().take(slots)
        }

        fun isProtected(word: String) = word in protected

        fun learn(event: ObadhPersonal.Event, committed: String, word: String): String {
            val label = "r${learned.size + 1}"
            learned += Learned(label, event.code, committed, word)
            if (event == ObadhPersonal.Event.EXPLICIT_KEEP || event == ObadhPersonal.Event.UNDO) protected += word
            return label
        }

        fun answer() {
            target = AutoInsertGate.resolve(keys, literal(keys), gate(keys), offered(keys), autoReplace, literalFrequency(keys),
                isProtected = ::isProtected)
        }

        fun commit(chosen: String, type: Int) {
            val lit = literal(keys)
            val event = LearningPolicy.event(lit, keys, chosen, type, gesture = false, resumed = false, fragment = false)
            val receipt = event?.let { learn(it, text, chosen) }
            undo = if (type != LearningPolicy.COMMIT_MANUAL_PICK && chosen != lit && receipt != null) Triple(lit, "$chosen ", receipt) else null
            text += "$chosen "
            keys = ""
            target = null
        }

        fun apply(event: JSONObject) {
            val before = learned.size to unlearned.size
            when (event.getString("type")) {
                "insert" -> {
                    if (event.optString("answer") == "pending") throw NotApplicable("commit before the answer (Android ranks synchronously at the commit)")
                    val typed = event.getString("text")
                    if (typed.any { it !in 'a'..'z' && it !in 'A'..'Z' }) throw NotApplicable("non-letter keys")
                    undo = null
                    keys += typed
                    answer()
                }
                "space" -> {
                    if (keys.isEmpty()) throw NotApplicable("space without an open word")
                    val chosen = target ?: literal(keys)
                    commit(chosen, if (chosen == literal(keys)) LearningPolicy.COMMIT_TYPED else LearningPolicy.COMMIT_DECIDED)
                }
                "tap" -> {
                    if (keys.isEmpty()) throw NotApplicable("next-word tap")
                    // Bar layouts differ by platform: the tap names the entry the case's bar showed there.
                    commit(shownBefore.getString(event.getInt("index")), LearningPolicy.COMMIT_MANUAL_PICK)
                }
                "deleteBackward" -> {
                    val (lit, inserted, receipt) = undo ?: throw NotApplicable("delete other than undo")
                    check(text.endsWith(inserted))
                    text = text.dropLast(inserted.length)
                    learn(ObadhPersonal.Event.UNDO, text, lit)
                    unlearned += receipt
                    text += lit
                    undo = null
                }
                else -> throw NotApplicable("event ${event.getString("type")}")
            }
            lastLearned = learned.subList(before.first, learned.size).toList()
            lastUnlearned = unlearned.subList(before.second, unlearned.size).toList()
        }

        var shownBefore = JSONArray()
        var lastLearned: List<Learned> = emptyList()
        var lastUnlearned: List<String> = emptyList()

        fun check(step: Int, expect: JSONObject) {
            val id = "${case.getString("id")} step $step"
            shownBefore = expect.getJSONArray("offered")
            assertEquals("$id text", expect.getString("text"), text + (if (keys.isEmpty()) "" else literal(keys)))
            val open = expect.optJSONObject("open")
            if (open == null) assertEquals("$id open", "", keys) else {
                assertEquals("$id keys", open.getString("keys"), keys)
                assertEquals("$id literal", open.getString("literal"), literal(keys))
                assertEquals("$id replacement", if (open.isNull("replacement")) null else open.getString("replacement"), target)
                open.optJSONObject("protection")?.let { p ->
                    assertEquals("$id literal protection", p.getBoolean("literal"), isProtected(literal(keys)))
                    val top = gate(keys).firstOrNull { it.text != literal(keys) }
                    assertEquals("$id top protection", if (p.isNull("top")) null else p.getBoolean("top"), top?.let { isProtected(it.text) })
                }
            }
            val committed = expect.optJSONObject("committed")
            if (committed != null) assertTrue("$id committed", text.endsWith(committed.getString("word") + " "))
            val learn = expect.getJSONArray("learn")
            assertEquals("$id learn", (0 until learn.length()).map { learn.getJSONObject(it) }.map {
                listOf(it.getString("receipt"), it.getInt("event"), it.getString("committed"), it.getString("word"))
            }, lastLearned.map { listOf(it.label, it.event, it.committed, it.word) })
            val unlearn = expect.getJSONArray("unlearn")
            assertEquals("$id unlearn", (0 until unlearn.length()).map(unlearn::getString), lastUnlearned)
        }
    }

    @Test fun androidPoliciesMatchTheSharedCases() {
        val skipped = sortedMapOf<String, Int>()
        var passed = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            try {
                val run = Run(case)
                // Every step is checked only after the whole case is known to apply.
                val steps = case.getJSONArray("steps")
                val runs = (0 until steps.length()).map { s -> steps.getJSONObject(s) }
                val trial = Run(case)
                runs.forEach { trial.apply(it.getJSONObject("event")); trial.shownBefore = it.getJSONObject("expect").getJSONArray("offered") }
                runs.forEachIndexed { s, step -> run.apply(step.getJSONObject("event")); run.check(s, step.getJSONObject("expect")) }
                passed++
            } catch (e: NotApplicable) {
                skipped.merge(e.message!!, 1, Int::plus)
            }
        }
        println("typing cases: $passed passed, ${cases.length() - passed} not applicable $skipped")
        assertTrue("too few cases apply: $passed", passed >= 58)
    }

    /** Every literal the cases give is what the bridge's keys path returns. */
    @Test fun literalsMatchTheEngine() {
        RealEngine.requireLibrary()
        var checked = 0
        for (i in 0 until cases.length()) {
            val literals = cases.getJSONObject(i).getJSONObject("engine").getJSONObject("literals")
            for (keys in literals.keys()) {
                assertEquals(keys, literals.getString(keys), ObadhKeys.literal(keys))
                checked++
            }
        }
        assertTrue(checked > 500)
    }

    /** The answers recorded from the real engine are what this build's bridge and models give. */
    @Test fun recordedAnswersMatchTheModels() {
        val model = RealEngine.requireModel()
        var checked = 0
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val engine = case.getJSONObject("engine")
            if (engine.getString("answersFrom") != "engine") continue
            val slots = case.getJSONObject("settings").optInt("slots", 3)
            val answers = engine.getJSONObject("answers")
            for (keys in answers.keys()) {
                val recorded = answers.getJSONObject(keys)
                val gate = recorded.getJSONArray("gate")
                val live = model.detailed(keys, slots + 1)
                assertEquals("$keys gate", (0 until gate.length()).map { gate.getJSONObject(it).getString("text") }, live.map { it.text })
                assertEquals("$keys frequency", recorded.getString("literalFrequency").toLong(), model.frequency(ObadhKeys.literal(keys)))
                checked++
            }
        }
        assertTrue(checked > 50)
    }
}
