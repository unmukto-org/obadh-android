// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import java.text.Normalizer

/**
 * A dictation's text so far: the first [stableLength] characters are committed and never
 * change, the rest (usually the last word) may still be revised by the recognizer.
 * Ported from obadh-ios `VoiceTranscript.swift`; lengths are UTF-16 units here.
 */
data class VoiceTranscript(val text: String, val stableLength: Int, val isFinal: Boolean) {
    val stableText get() = text.substring(0, stableLength)

    companion object { val EMPTY = VoiceTranscript("", 0, false) }
}

/**
 * Builds transcripts from the streaming recognizer's hypotheses with the standard
 * stable-prefix scheme: hold back the last word of the open phrase, commit a word only
 * once two consecutive hypotheses agree on it (LA-2), and commit everything at a pause
 * or at the end. Committed words are frozen, so no later revision can change them.
 */
class VoiceTranscriptBuilder {
    private val frozen = ArrayList<String>()
    private val closed = ArrayList<String>()
    private var open: List<String> = emptyList()
    private var previousOpen: List<String> = emptyList()
    private var isFinal = false

    /** The recognizer's current reading of the phrase being spoken. */
    fun setOpenPhrase(hypothesis: String) {
        previousOpen = open
        open = words(hypothesis)
        refreeze(everything = false)
    }

    /** The phrase ended: its final reading is committed in full. */
    fun closeOpenPhrase(final: String) {
        closed += words(final)
        open = emptyList()
        previousOpen = emptyList()
        refreeze(everything = true)
    }

    /** A pause: every word so far is committed while the recognizer keeps running. */
    fun commitAll() = refreeze(everything = true)

    /** The dictation ended: everything is committed. */
    fun finish() {
        closed += open
        open = emptyList()
        refreeze(everything = true)
        isFinal = true
    }

    /** Words in [transcript]; after [commitAll] a stable position to pin a mark at. */
    val wordCount get() = maxOf(frozen.size, closed.size + open.size)

    val transcript: VoiceTranscript
        get() {
            val current = closed + open
            val tail = if (current.size > frozen.size) current.subList(frozen.size, current.size) else emptyList()
            val stable = frozen.joinToString(" ")
            return VoiceTranscript((frozen + tail).joinToString(" "), stable.length, isFinal)
        }

    private fun refreeze(everything: Boolean) {
        val current = closed + open
        val target = if (everything) current.size else {
            var agreed = 0
            while (agreed < minOf(open.size - 1, previousOpen.size) && open[agreed] == previousOpen[agreed]) agreed++
            closed.size + maxOf(0, agreed)
        }
        if (target > frozen.size) frozen += current.subList(frozen.size, target)
    }

    companion object {
        /** NFC, split on whitespace. */
        fun words(text: String): List<String> =
            Normalizer.normalize(text, Normalizer.Form.NFC).split(Regex("\\s+")).filter { it.isNotEmpty() }
    }
}
