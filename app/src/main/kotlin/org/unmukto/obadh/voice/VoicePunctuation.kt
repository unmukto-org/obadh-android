// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

/**
 * Punctuation typed while dictating. The recognizer produces words only, so marks are
 * kept beside the words, each pinned to a word position, and merged into the text.
 * A mark is pinned by word index, not character offset, so a revision of the word being
 * spoken can never swallow or move it. Ported from obadh-ios `VoicePunctuation.swift`.
 */
object VoicePunctuation {
    enum class Attachment { LEFT, RIGHT, BOTH }

    /** A placed mark. [afterWord] is how many words precede it; null while pending. */
    data class Placed(val id: Int, val mark: String, val afterWord: Int? = null)

    private val allMarks = setOf("।", ",", "?", "!", ";", ":", "-", "…", "“", "”", "(", ")", ".")

    fun isMark(token: String) = token in allMarks

    fun attachment(mark: String) = when (mark) {
        "“", "‘", "(" -> Attachment.RIGHT
        "-" -> Attachment.BOTH
        else -> Attachment.LEFT
    }

    /** Whether [text] begins with a mark that belongs to whatever precedes it. */
    fun startsAttachedLeft(text: String): Boolean {
        val first = text.firstOrNull()?.toString() ?: return false
        return isMark(first) && attachment(first) != Attachment.RIGHT
    }

    private fun isOpen(open: String, close: String, placed: List<String>): Boolean {
        var depth = 0
        for (mark in placed) if (mark == open) depth++ else if (mark == close && depth > 0) depth--
        return depth > 0
    }

    /**
     * The mark a keyboard key places while dictating, or null when the key is not
     * punctuation. The full stop gives the daari, as it does when typing Bangla.
     */
    fun markForKey(codePoint: Int, placed: List<String>): String? = when (codePoint) {
        '.'.code, '|'.code, '।'.code -> "।"
        ','.code -> ","
        '?'.code -> "?"
        '!'.code -> "!"
        ';'.code -> ";"
        ':'.code -> ":"
        '-'.code -> "-"
        '('.code -> "("
        ')'.code -> ")"
        '"'.code, '“'.code, '”'.code -> if (isOpen("“", "”", placed)) "”" else "“"
        '…'.code -> "…"
        else -> null
    }

    /**
     * The transcript with the marks merged in. Pending marks follow everything and are
     * never stable; a pinned mark is stable once the words before it are.
     */
    fun merge(transcript: VoiceTranscript, marks: List<Placed>): VoiceTranscript {
        if (marks.isEmpty()) return transcript
        val words = VoiceTranscriptBuilder.words(transcript.text)
        val stableWords = if (transcript.isFinal) words.size else VoiceTranscriptBuilder.words(transcript.stableText).size
        val tokens = ArrayList<String>()
        var stableTokens = 0
        for (index in 0..words.size) {
            for (placed in marks) if (placed.afterWord == index) {
                tokens += placed.mark
                if (index <= stableWords) stableTokens = tokens.size
            }
            if (index < words.size) {
                tokens += words[index]
                if (index < stableWords) stableTokens = tokens.size
            }
        }
        // Pinned past the words we have (a revision shrank the phrase): at the end.
        for (placed in marks) if ((placed.afterWord ?: -1) > words.size) tokens += placed.mark
        for (placed in marks) if (placed.afterWord == null) tokens += placed.mark
        val text = join(tokens)
        val stable = join(tokens.subList(0, stableTokens))
        return VoiceTranscript(text, if (transcript.isFinal) text.length else stable.length, transcript.isFinal)
    }

    /** A space between tokens, except before a mark that closes or joins and after one that opens or joins. */
    fun join(tokens: List<String>): String {
        val text = StringBuilder()
        var previous: String? = null
        for (token in tokens) {
            if (previous != null && needsSpace(previous, token)) text.append(' ')
            text.append(token)
            previous = token
        }
        return text.toString()
    }

    private fun needsSpace(previous: String, next: String): Boolean {
        if (isMark(next) && attachment(next) != Attachment.RIGHT) return false
        if (isMark(previous) && attachment(previous) != Attachment.LEFT) return false
        return true
    }
}
