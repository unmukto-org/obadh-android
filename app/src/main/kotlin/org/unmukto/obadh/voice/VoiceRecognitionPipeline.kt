// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** The recognizer boundary, so the pipeline runs in JVM tests without a model. */
interface VoiceStreamingRecognizer {
    val text: String
    val isEndpoint: Boolean
    fun accept(samples: FloatArray, count: Int)
    fun reset()
    /** Flush the tail so the last word is whole, and return the final text. */
    fun finishPhrase(): String
    fun close()
}

enum class VoiceFailure { NO_MODEL, MODEL_FAILED, MICROPHONE_FAILED, AUDIO_OVERFLOW, FINISH_TIMED_OUT }

/**
 * Recognition for one voice session.
 *
 *     microphone -> VoiceAudioRing -> worker (own cursor) -> streaming recognizer
 *                                                         -> VoiceTranscriptBuilder
 *
 * The microphone only writes into the ring. The worker reads at its own pace, so audio
 * that arrives while the model is still loading is read once it has loaded. A dictation
 * ends `POST_ROLL` after Stop so the last syllable is not chopped. The recognizer runs
 * through a dictation without a reset; a pause only commits the words so far.
 *
 * Threading: all recognition state lives on [worker]. [append] may be called from the
 * audio thread; it writes to the ring and schedules a pump. Listener calls arrive on
 * the worker. Ported from obadh-ios `VoiceRecognitionPipeline.swift`.
 */
class VoiceRecognitionPipeline(
    private val listener: Listener,
    val ring: VoiceAudioRing = VoiceAudioRing(),
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Obadh voice recognition")
    },
) {
    interface Listener {
        fun onTranscript(dictationId: String, transcript: VoiceTranscript)
        /** The model loaded (true) or could not be (false). [seconds] is the load time. */
        fun onReady(loaded: Boolean, seconds: Double) {}
        /** A finished dictation's last audio has been recognized. */
        fun onFinished(dictationId: String) {}
        /** At most four times a second while the audio holds voice. */
        fun onVoiceActivity() {}
        fun onFailure(dictationId: String, failure: VoiceFailure) {}
        /** A typed mark is pinned after [afterWord] words; before the transcript that commits them. */
        fun onMarkAnchored(dictationId: String, markId: Int, afterWord: Int) {}
    }

    private val pumpPending = AtomicBoolean()
    /** Time spent inside the recognizer and the audio it covered: their ratio is the real-time factor. */
    @Volatile var recognizerNanos = 0L
        private set
    @Volatile var recognizedSamples = 0L
        private set
    @Volatile private var cancelled = false

    // worker state
    private var recognizer: VoiceStreamingRecognizer? = null
    private var dictationId: String? = null
    private var cursor = 0L
    private var stopAt: Long? = null
    private var builder = VoiceTranscriptBuilder()
    private var lastHypothesis = ""
    private var lastPublished = VoiceTranscript.EMPTY
    private class PendingAnchor(val id: Int, val tappedAt: Long, var quietFrom: Long? = null)
    private val pendingAnchors = ArrayList<PendingAnchor>()
    private var voiceOnsetAt = -1L
    private var noiseFloor = 0.004f
    private var lastVoiceReport = -1L
    private var inVoice = false
    private var belowOffsetSince = -1L

    /** Loads the model on the worker. Audio appended meanwhile waits in the ring. */
    fun load(make: () -> VoiceStreamingRecognizer) {
        worker.execute {
            if (cancelled) return@execute
            val start = System.nanoTime()
            val loaded = runCatching(make).getOrNull()
            if (cancelled) { loaded?.close(); return@execute }
            recognizer = loaded
            listener.onReady(loaded != null, (System.nanoTime() - start) / 1e9)
            if (loaded != null) pump()
        }
    }

    /** Audio thread: store, then let the worker catch up. Never blocks on recognition. */
    fun append(samples: FloatArray, count: Int = samples.size) {
        ring.write(samples, count)
        if (pumpPending.compareAndSet(false, true)) worker.execute { pumpPending.set(false); pump() }
    }

    fun begin(dictationId: String) {
        val start = ring.writeIndex
        worker.execute {
            if (cancelled) return@execute
            this.dictationId = dictationId
            cursor = start
            stopAt = null
            builder = VoiceTranscriptBuilder()
            lastHypothesis = ""
            lastPublished = VoiceTranscript.EMPTY
            pendingAnchors.clear()
            voiceOnsetAt = -1
            recognizer?.reset()
            publish(force = true)
            pump()
        }
    }

    /** Take [POST_ROLL] more audio, recognize everything up to there, then finish. */
    fun finish(postRoll: Boolean = true) {
        val end = ring.writeIndex + if (postRoll) POST_ROLL else 0
        worker.execute {
            if (dictationId == null) return@execute
            stopAt = minOf(stopAt ?: end, end)
            pump()
        }
    }

    /** A punctuation key. Its position is decided from the audio; see [isSettled]. */
    fun anchorMark(id: Int) {
        val tappedAt = ring.writeIndex
        worker.execute {
            if (dictationId == null) return@execute
            pendingAnchors += PendingAnchor(id, tappedAt)
            resolveAnchors(endpoint = false)
        }
    }

    /** Ends the session: frees the model, zeroes the audio and stops the worker. */
    fun close() {
        cancelled = true
        worker.execute {
            dictationId = null
            stopAt = null
            pendingAnchors.clear()
            recognizer?.close()
            recognizer = null
            ring.reset()
        }
        worker.shutdown()
    }

    /** Recognize everything between the cursor and what the ring holds, in 100 ms steps. */
    private fun pump() {
        val id = dictationId ?: return
        val recognizer = recognizer ?: return // still loading: the ring holds the audio
        val limit = minOf(stopAt ?: Long.MAX_VALUE, ring.writeIndex)
        while (cursor < limit) {
            if (cancelled) return
            val read = ring.read(cursor, minOf(STEP.toLong(), limit - cursor).toInt())
            if (read.start != cursor) {
                // Never splice the end of the ring onto an earlier sentence.
                dictationId = null
                stopAt = null
                listener.onFailure(id, VoiceFailure.AUDIO_OVERFLOW)
                return
            }
            if (read.samples.isEmpty()) break
            cursor = read.next
            val before = System.nanoTime()
            recognizer.accept(read.samples, read.samples.size)
            val hypothesis = recognizer.text
            recognizerNanos += System.nanoTime() - before
            recognizedSamples += read.samples.size
            detectVoice(read.samples)
            if (hypothesis != lastHypothesis) {
                lastHypothesis = hypothesis
                builder.setOpenPhrase(hypothesis)
            }
            val endpoint = recognizer.isEndpoint
            if (endpoint) {
                // A pause: commit everything so far; the stream keeps its context.
                builder.commitAll()
                if (hypothesis.length > RESET_AFTER_CHARACTERS) closePhrase(recognizer)
            }
            resolveAnchors(endpoint)
            publish(force = false)
        }
        val stop = stopAt
        if (stop != null && cursor >= stop) {
            builder.closeOpenPhrase(recognizer.finishPhrase())
            builder.finish()
            resolveAnchors(endpoint = true, finishing = true)
            publish(force = true)
            dictationId = null
            stopAt = null
            recognizer.reset()
            listener.onFinished(id)
        }
    }

    /** A very long dictation is reset at a pause, primed with the audio just before. */
    private fun closePhrase(recognizer: VoiceStreamingRecognizer) {
        builder.closeOpenPhrase(recognizer.finishPhrase())
        lastHypothesis = ""
        recognizer.reset()
        val primer = ring.read(cursor - 4_000, 4_000)
        recognizer.accept(primer.samples, primer.samples.size)
        publish(force = true)
    }

    private fun publish(force: Boolean) {
        val id = dictationId ?: return
        val transcript = builder.transcript
        if (!force && transcript == lastPublished) return
        lastPublished = transcript
        listener.onTranscript(id, transcript)
    }

    private fun resolveAnchors(endpoint: Boolean, finishing: Boolean = false) {
        val id = dictationId ?: return
        val each = pendingAnchors.iterator()
        while (each.hasNext()) {
            val anchor = each.next()
            if (finishing || isSettled(anchor, endpoint)) {
                builder.commitAll()
                each.remove()
                listener.onMarkAnchored(id, anchor.id, builder.wordCount)
            }
        }
    }

    /**
     * A mark belongs after the words spoken before its key, but the recognizer emits a
     * word a moment after it is said. So it is pinned once the speech the key followed
     * has ended and the recognizer has caught up: a pause, new speech starting, or
     * [ANCHOR_SETTLE] of quiet. Continuous speech pins it after [ANCHOR_GIVE_UP].
     */
    private fun isSettled(anchor: PendingAnchor, endpoint: Boolean): Boolean {
        if (cursor < anchor.tappedAt) return false
        if (cursor - anchor.tappedAt >= ANCHOR_GIVE_UP) return true
        if (anchor.quietFrom == null) {
            if (inVoice) return false
            anchor.quietFrom = cursor
        }
        val quietFrom = anchor.quietFrom ?: cursor
        return endpoint || voiceOnsetAt > quietFrom || cursor - quietFrom >= ANCHOR_SETTLE
    }

    /**
     * Energy against an adaptive noise floor, with separate onset and offset thresholds
     * and a hangover, so a word's quiet ending is not cut off. Time is counted in
     * samples, not wall time, so it does not depend on how fast the worker runs.
     */
    private fun detectVoice(samples: FloatArray) {
        var sum = 0f
        for (sample in samples) sum += sample * sample
        val rms = kotlin.math.sqrt(sum / maxOf(samples.size, 1))
        // The floor falls quickly toward quiet and rises slowly, so speech never becomes it.
        if (!inVoice || rms < noiseFloor) noiseFloor += (rms - noiseFloor) * (if (rms < noiseFloor) 0.25f else 0.003f)
        if (rms > maxOf(noiseFloor * ONSET_FACTOR, 0.006f)) {
            if (!inVoice) voiceOnsetAt = cursor
            inVoice = true
            belowOffsetSince = -1
        } else if (inVoice && rms < noiseFloor * OFFSET_FACTOR) {
            if (belowOffsetSince < 0) belowOffsetSince = cursor
            if (cursor - belowOffsetSince > HANGOVER) inVoice = false
        }
        if (!inVoice || (lastVoiceReport >= 0 && cursor - lastVoiceReport < SAMPLE_RATE / 4)) return
        lastVoiceReport = cursor
        listener.onVoiceActivity()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        /** One recognition step: 100 ms. */
        const val STEP = 1_600
        /** Audio still taken after Stop: the last syllable often ends after it. */
        const val POST_ROLL = SAMPLE_RATE * 45L / 100
        const val ANCHOR_SETTLE = SAMPLE_RATE * 8L / 10
        const val ANCHOR_GIVE_UP = SAMPLE_RATE * 4L
        /** Past this much text a pause also resets the stream; dictations rarely get here. */
        const val RESET_AFTER_CHARACTERS = 600
        private const val ONSET_FACTOR = 3.2f
        private const val OFFSET_FACTOR = 1.8f
        private const val HANGOVER = SAMPLE_RATE * 3L / 10
    }
}
