// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

/**
 * The committed text before the cursor that the engine reads as context, for rank, sync, next
 * words and learning alike. The engine reads the last [ENGINE_BYTES] of it, never a word its
 * window cuts, and tells a whole text from a cut one by its length (a cut one never reads as the
 * start of a sentence). The keyboard therefore passes the text itself, up to [CHARS] UTF-16 units:
 * any [CHARS] units are more than [ENGINE_BYTES] bytes, so for every field the engine reads
 * exactly what it would read from the whole text. Reads come from the input connection's cache,
 * which holds [CACHE] units ([helium314.keyboard.latin.common.Constants.EDITOR_CONTENTS_CACHE_SIZE]).
 */
object ObadhContext {
    /** The engine's window, in UTF-8 bytes (obadh_engine's MAX_COMMITTED_BYTES). */
    const val ENGINE_BYTES = 4096

    /** UTF-16 units passed at most: one more than the engine's window has bytes. */
    const val CHARS = ENGINE_BYTES + 1

    /** The connection's text cache: the context and an open word up to 128 units, with no editor round trip. */
    const val CACHE = CHARS + 128

    /** Debug builds: how many times Obadh read the text before the cursor for context or a shortcut, for the probe. */
    @JvmStatic var reads = 0L
        private set

    @JvmStatic fun countRead() { reads++ }

    /** How much to ask the editor for, with [suffixLength] units of the open or just committed word. */
    @JvmStatic fun request(suffixLength: Int) = CHARS + suffixLength

    /** [text] before the cursor without [suffix] (the open word, or the word just committed). */
    @JvmStatic fun before(text: CharSequence?, suffix: String): String {
        if (text == null) return ""
        var s = text.toString()
        if (suffix.isNotEmpty() && s.endsWith(suffix)) s = s.substring(0, s.length - suffix.length)
        if (s.length <= CHARS) return s
        // Keep a surrogate pair whole: one unit more keeps the text longer than the window.
        var start = s.length - CHARS
        if (Character.isLowSurrogate(s[start])) start--
        return s.substring(start)
    }
}
