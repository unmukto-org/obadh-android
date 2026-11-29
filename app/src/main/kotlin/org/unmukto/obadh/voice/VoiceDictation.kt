// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

/**
 * One editor write: text committed for good, then the tentative tail to leave as the
 * composing region. An input method owns its composing region, so unlike the iOS
 * keyboard nothing has to be found or verified in the document before rewriting it.
 */
data class VoiceWrite(val commit: String, val composing: String, val completes: Boolean)

/**
 * Turns transcript snapshots into editor writes. Committed text only grows; each
 * snapshot replaces only the tentative tail with whatever became committed plus the new
 * tail. Ported from obadh-ios `VoiceDraftReconciler.swift` (the pure part).
 */
class VoiceDraftReconciler(contextBefore: String?) {
    /** A space when the cursor follows a word; nothing at the start or after whitespace. */
    val leadingSeparator = separatorAfter(contextBefore.orEmpty())
    /** Characters of the rendered dictation already committed into the editor. */
    var committed = 0
        private set
    /** The tentative text currently in the editor after the committed text. */
    var composing = ""
        private set

    fun write(transcript: VoiceTranscript): VoiceWrite? {
        val rendered = render(transcript.text)
        val stable = if (transcript.stableLength > 0) render(transcript.stableText).length else 0
        // Committed text only grows; a snapshot that claims less is out of date.
        val committedAfter = maxOf(stable, committed).coerceAtMost(rendered.length)
        if (rendered.length < committed) return null
        val commit = rendered.substring(committed, committedAfter)
        val tail = rendered.substring(committedAfter)
        if (commit.isEmpty() && tail == composing && !transcript.isFinal) return null
        committed = committedAfter
        composing = tail
        return VoiceWrite(commit, tail, transcript.isFinal)
    }

    private fun render(text: String): String = when {
        text.isEmpty() -> ""
        // A mark placed before any word closes what was already in the field.
        VoicePunctuation.startsAttachedLeft(text) -> text
        else -> leadingSeparator + text
    }

    companion object {
        fun separatorAfter(context: String): String {
            val last = context.lastOrNull() ?: return ""
            return if (last.isWhitespace()) "" else " "
        }
    }
}

/**
 * A dictation as the editor sees it: the recognizer's transcript, the marks the user
 * typed, and the writes that keep the editor in step. Main thread only.
 */
class VoiceDictation(val id: String, contextBefore: String?) {
    private val reconciler = VoiceDraftReconciler(contextBefore)
    private var transcript = VoiceTranscript.EMPTY
    private val marks = ArrayList<VoicePunctuation.Placed>()
    private var nextMark = 1

    val placedMarks get() = marks.map { it.mark }
    /** Whether anything was heard or typed into this dictation. */
    val hasText get() = reconciler.committed > 0 || reconciler.composing.isNotEmpty()
    val hasCommitted get() = reconciler.committed > 0
    val composing get() = reconciler.composing

    fun onTranscript(update: VoiceTranscript): VoiceWrite? {
        transcript = update
        return reconciler.write(VoicePunctuation.merge(transcript, marks))
    }

    /** A punctuation key: shown at the end at once, pinned when the recognizer catches up. */
    fun addMark(mark: String): Pair<Int, VoiceWrite?> {
        val id = nextMark++
        marks += VoicePunctuation.Placed(id, mark)
        return id to reconciler.write(VoicePunctuation.merge(transcript, marks))
    }

    fun markAnchored(markId: Int, afterWord: Int): VoiceWrite? {
        val index = marks.indexOfFirst { it.id == markId }
        if (index < 0) return null
        marks[index] = marks[index].copy(afterWord = afterWord)
        return reconciler.write(VoicePunctuation.merge(transcript, marks))
    }
}
