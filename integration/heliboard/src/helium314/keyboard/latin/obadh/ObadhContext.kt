// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

/**
 * The committed text before the cursor that the engine reads as context: at most [CHARS]
 * characters, read from the input connection's cache, never starting inside a word.
 */
object ObadhContext {
    /** UTF-16 characters of context; well inside the engine's 4096-byte window. */
    const val CHARS = 512

    /** Debug builds: how many times Obadh read the text before the cursor for context or a shortcut, for the probe. */
    @JvmStatic var reads = 0L
        private set

    @JvmStatic fun countRead() { reads++ }

    /** How much to ask the editor for: one more than [CHARS], to tell a cut text from a whole one. */
    @JvmStatic fun request(suffixLength: Int) = CHARS + 1 + suffixLength

    /** [text] before the cursor without [suffix] (the open word, or the word just committed). */
    @JvmStatic fun before(text: CharSequence?, suffix: String): String {
        if (text == null) return ""
        var s = text.toString()
        if (suffix.isNotEmpty() && s.endsWith(suffix)) s = s.substring(0, s.length - suffix.length)
        if (s.length <= CHARS) return s
        var start = s.length - CHARS
        if (Character.isLowSurrogate(s[start])) start++
        // The cut keeps a word that starts right at it; otherwise the partial first word goes.
        if (!s[start - 1].isWhitespace()) {
            while (start < s.length && !s[start].isWhitespace()) start++
            if (start == s.length) return ""
            start++
        }
        return s.substring(start)
    }
}
