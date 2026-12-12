package org.unmukto.obadh.engine

import org.unmukto.obadh.engine.ObadhPersonal.Event

/** The suggestion bar's word entries. */
object ObadhBar {
    /** Entries while a word is typed: its literal and the ranked candidates. */
    const val TYPING_SLOTS = 6
    /** Next words after a committed word. */
    const val NEXT_WORDS = 6

    /** What the bar offers for an open word: the literal, then rank's learned order. */
    fun shown(literal: String, ranked: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        out += literal
        for (text in ranked) {
            if (out.size == TYPING_SLOTS) break
            if (text.isNotEmpty()) out += text
        }
        return out.toList()
    }

    /**
     * [shown] with the auto-insert [target] next to the literal, where space's choice sits. A
     * target the answer did not show (an exact loanword committed before the answer) takes that
     * place too, so space commits what the gate chose.
     */
    fun typing(shown: List<String>, target: String?): List<String> =
        if (target == null) shown
        else (listOf(shown.first(), target) + shown.drop(1).filter { it != target }).take(TYPING_SLOTS)
}

/**
 * What tapping a word emoji does. Before the space, an emoji for the open word alone replaces it
 * and nothing is learned; an emoji for a phrase (শুভ জন্মদিন and 🎂) follows the phrase, whose
 * open word commits as its literal and is learned once as typed. After a commit, a pick goes in
 * at the caret.
 */
object WordEmojiPolicy {
    enum class Pick { REPLACE_WORD, FOLLOW_PHRASE, AT_CARET }

    /** [words] is how many words the matched key covers (`obadh_model_word_emoji`). */
    fun pick(words: Int, wordOpen: Boolean): Pick = when {
        !wordOpen -> Pick.AT_CARET
        words >= 2 -> Pick.FOLLOW_PHRASE
        else -> Pick.REPLACE_WORD
    }
}

/** Which learning event a commit is; protection and the rest are the engine's. */
object LearningPolicy {
    /** `LastComposedWord.COMMIT_TYPE_*`. */
    const val COMMIT_TYPED = 0
    const val COMMIT_MANUAL_PICK = 1
    const val COMMIT_DECIDED = 2

    fun isBangla(text: String) = text.any { it in 'ঀ'..'৿' }

    /**
     * The event committing [chosen] teaches, or null when it teaches nothing. [typed] is the open
     * word's literal (empty for a next word), [keys] its Roman keys (empty for a gesture or a word
     * reopened by the cursor). A gesture's own word counts as an automatic choice the user kept.
     */
    fun event(typed: String, keys: String, chosen: String, commitType: Int,
              gesture: Boolean, resumed: Boolean, fragment: Boolean): Event? {
        if (!isBangla(chosen) || fragment) return null
        if (commitType == COMMIT_MANUAL_PICK) return when {
            typed.isEmpty() || gesture -> Event.TAPPED
            resumed -> Event.TAPPED.takeIf { chosen != typed }
            chosen == typed -> Event.EXPLICIT_KEEP.takeIf { keys.any(Char::isLetter) }
            else -> Event.TAPPED
        }
        if (gesture) return Event.AUTO_KEPT
        if (resumed || keys.none { it in 'a'..'z' || it in 'A'..'Z' }) return null
        return if (chosen == typed) Event.TYPED else Event.AUTO_KEPT
    }
}
