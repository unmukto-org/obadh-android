package org.unmukto.obadh.engine

/**
 * Android's composition conventions for the Roman keys of the word being typed. The engine
 * prepares the keys itself (the khanda-ta escape included): every call takes them as typed, and
 * the preview comes from [ObadhKeys.literal], the same path the ranking reads.
 */
object RomanInputRules {
    /** How many keys one backspace removes: a trailing `qq` (the chandrabindu unit) goes together. */
    fun deleteCount(input: CharSequence): Int {
        var qs = 0
        for (i in input.length - 1 downTo 0) {
            if (input[i] != 'q') break
            qs++
        }
        return if (qs > 0 && qs % 2 == 0) 2 else 1
    }
}
