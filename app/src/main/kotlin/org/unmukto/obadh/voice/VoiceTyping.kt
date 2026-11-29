// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.obadh.ObadhVoiceUi
import helium314.keyboard.latin.settings.Settings
import org.unmukto.obadh.keyboard.NativeObadhFeatures
import org.unmukto.obadh.keyboard.ObadhInputMethodService
import java.util.UUID
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Voice typing in the input method: the keyboard records, recognizes and writes the text
 * itself. One session at a time; main thread only, except the audio and recognition
 * callbacks, which hop to it.
 *
 * Privacy: audio lives in [VoiceAudioRing] in memory for the length of a dictation and
 * is zeroed when it ends. Nothing here opens a file or a socket. The log carries
 * durations and failures, never text or audio.
 */
object VoiceTyping : VoiceRecognitionPipeline.Listener {
    private const val TAG = "ObadhVoice"
    /** A dictation ends by itself after this long without a voice. */
    private const val SILENCE_MS = 8_000L
    /** The longest a stop waits for the last audio before settling for the text shown. */
    private const val FINISH_TIMEOUT_MS = 4_000L
    private const val POST_ROLL_MS = 450L
    private const val NOTICE_MS = 2_500L
    private const val METER_MS = 66L

    /** Keys that change what the keyboard shows and type nothing: a dictation goes on. */
    private val layoutKeys = setOf(KeyCode.SHIFT, KeyCode.CAPS_LOCK, KeyCode.ALPHA, KeyCode.SYMBOL,
        KeyCode.SYMBOL_ALPHA, KeyCode.CTRL, KeyCode.ALT, KeyCode.FN, KeyCode.META)

    /** Debug builds replace this to feed a recording; release builds never write it. */
    var captureFactory: (Context) -> VoiceCapture = { MicrophoneCapture(it) }

    /** The build carries the speech runtime. Without it there is no microphone key. */
    val available get() = org.unmukto.obadh.BuildConfig.VOICE_TYPING
    var phase = VoicePhase.IDLE
        private set

    /** Figures of the last session, for the log and the emulator test. No text. */
    data class Metrics(val loadSeconds: Double = -1.0, val firstTextMs: Long = -1, val finishMs: Long = -1,
                       val audioSeconds: Double = 0.0, val realTimeFactor: Double = -1.0)
    @Volatile var lastMetrics = Metrics()
        private set

    private val main = Handler(Looper.getMainLooper())
    private var pipeline: VoiceRecognitionPipeline? = null
    private var capture: VoiceCapture? = null
    private var dictation: VoiceDictation? = null
    private var focus: AudioFocusRequest? = null
    private var lastVoiceAt = 0L
    private var startedAt = 0L
    private var stopRequestedAt = 0L
    private var metrics = Metrics()
    @Volatile private var level = 0f
    @Volatile private var samplesHeard = 0L

    private val ime: ObadhInputMethodService? get() = NativeObadhFeatures.activeIme
    private val audio get() = ime?.getSystemService(AudioManager::class.java)

    // MARK: Events from the keyboard

    fun pressed() = dispatch(VoiceEvent.MicPressed(preconditions()))
    fun cancelled() = dispatch(VoiceEvent.CancelPressed)
    /** The cursor moved, a hardware key was pressed, text arrived from elsewhere. */
    fun editorTouched() = dispatch(VoiceEvent.EditorTouched)
    /** The field is no longer ours to write to. */
    fun editorGone() = dispatch(VoiceEvent.EditorGone)

    /**
     * A key on the keyboard while dictating. Punctuation is placed after the words spoken
     * so far and the key is consumed (true). Shift and the symbol pages pass through.
     * Any other key ends the dictation, keeping what was heard, and then does its work.
     */
    fun key(event: Event): Boolean {
        if (phase == VoicePhase.IDLE) return false
        val current = dictation
        if (current != null && (phase == VoicePhase.STARTING || phase == VoicePhase.LISTENING) && event.codePoint > 0) {
            val mark = VoicePunctuation.markForKey(event.codePoint, current.placedMarks)
            if (mark != null) {
                val (id, write) = current.addMark(mark)
                apply(write)
                pipeline?.anchorMark(id)
                lastVoiceAt = SystemClock.elapsedRealtime()
                return true
            }
        }
        if (event.codePoint <= 0 && event.keyCode in layoutKeys) return false
        editorTouched()
        return false
    }

    private fun preconditions(): VoicePreconditions {
        val service = ime
        return VoicePreconditions(
            sensitiveField = service == null || Settings.getValues().mInputAttributes.mIsPasswordField,
            modelInstalled = service != null && VoiceModelStore(service.filesDir).installed,
            microphoneGranted = service?.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            inCall = audio?.mode.let { it == AudioManager.MODE_IN_CALL || it == AudioManager.MODE_IN_COMMUNICATION || it == AudioManager.MODE_RINGTONE },
        )
    }

    // MARK: The machine

    private fun dispatch(event: VoiceEvent) {
        val step = VoiceSessionMachine.reduce(phase, event)
        if (step.phase == phase && step.effects.isEmpty()) return
        phase = step.phase
        publish()
        step.effects.forEach(::perform)
    }

    private fun perform(effect: VoiceEffect) {
        when (effect) {
            VoiceEffect.Start -> start()
            VoiceEffect.Finish -> finish()
            is VoiceEffect.Release -> release(effect)
            is VoiceEffect.Notify -> notify(effect.notice)
            VoiceEffect.OpenSetup -> ime?.let {
                it.startActivity(Intent(ACTION_SETUP).setClassName(it, "org.unmukto.obadh.app.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            }
            VoiceEffect.RequestMicrophone -> ime?.let {
                it.startActivity(Intent(it, VoicePermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            }
        }
    }

    private fun start() {
        val service = ime ?: return dispatch(VoiceEvent.EditorGone)
        // Whatever was being typed is committed first; the dictation starts after it.
        val before = service.obadhVoiceBegin()?.toString()
        val session = VoiceDictation(UUID.randomUUID().toString(), before)
        dictation = session
        metrics = Metrics()
        startedAt = SystemClock.elapsedRealtime()
        lastVoiceAt = startedAt
        samplesHeard = 0
        level = 0f
        val directory = VoiceModelStore(service.filesDir).directory
        val recognition = VoiceRecognitionPipeline(this)
        pipeline = recognition
        recognition.load { SherpaStreamingRecognizer(directory) }
        recognition.begin(session.id)
        requestFocus()
        val source = captureFactory(service)
        capture = source
        val started = source.start(sink = { samples, count ->
            recognition.append(samples, count)
            var sum = 0f
            for (i in 0 until count) sum += samples[i] * samples[i]
            // -50 dBFS and below reads as nothing, -10 dBFS as full.
            level = ((20 * log10(sqrt(sum / count) + 1e-7f) + 50) / 40).coerceIn(0f, 1f)
            samplesHeard += count
        }, failed = { main.post { if (capture === source) dispatch(VoiceEvent.CaptureFailed) } })
        if (!started) return dispatch(VoiceEvent.CaptureFailed)
        main.postDelayed(meter, METER_MS)
        main.postDelayed(silence, 1_000)
    }

    private fun finish() {
        stopRequestedAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(silence)
        // The microphone runs for the post-roll, so the last word is whole.
        pipeline?.finish(postRoll = true)
        val source = capture
        main.postDelayed({ if (capture === source) { source?.stop(); capture = null } }, POST_ROLL_MS + 50)
        main.postDelayed(finishTimeout, POST_ROLL_MS + FINISH_TIMEOUT_MS)
    }

    private fun release(effect: VoiceEffect.Release) {
        main.removeCallbacks(meter)
        main.removeCallbacks(silence)
        main.removeCallbacks(finishTimeout)
        capture?.stop()
        capture = null
        pipeline?.let { if (it.recognizedSamples > 0) metrics = metrics.copy(realTimeFactor = it.recognizerNanos / 1e9 / (it.recognizedSamples / 16_000.0)) }
        pipeline?.close() // Frees the model and zeroes the audio.
        pipeline = null
        abandonFocus()
        val session = dictation
        dictation = null
        if (session != null && !effect.editorGone) {
            // Without its tentative word, a dictation that committed nothing left no text.
            val keeps = session.hasText && !(effect.dropTentative && !session.hasCommitted)
            runCatching { ime?.obadhVoiceEnd(effect.dropTentative, keeps) }
        }
        lastMetrics = metrics.copy(audioSeconds = samplesHeard / 16_000.0)
        Log.i(TAG, "session ended: load ${"%.2f".format(lastMetrics.loadSeconds)} s, first text ${lastMetrics.firstTextMs} ms, " +
            "finish ${lastMetrics.finishMs} ms, audio ${"%.1f".format(lastMetrics.audioSeconds)} s, real-time factor ${"%.3f".format(lastMetrics.realTimeFactor)}")
        ObadhVoiceUi.level(0f)
        afterRelease?.let { afterRelease = null; notify(it) }
    }

    // MARK: Editor writes

    private fun apply(write: VoiceWrite?) {
        write ?: return
        runCatching { ime?.obadhVoiceWrite(write.commit, write.composing) }
        if (metrics.firstTextMs < 0 && (write.commit.isNotEmpty() || write.composing.isNotEmpty()))
            metrics = metrics.copy(firstTextMs = SystemClock.elapsedRealtime() - startedAt)
    }

    // MARK: Recognition callbacks (worker thread)

    override fun onTranscript(dictationId: String, transcript: VoiceTranscript) {
        main.post { dictation?.takeIf { it.id == dictationId }?.let { apply(it.onTranscript(transcript)) } }
    }

    override fun onReady(loaded: Boolean, seconds: Double) {
        main.post {
            metrics = metrics.copy(loadSeconds = seconds)
            dispatch(VoiceEvent.RecognizerLoaded(loaded))
        }
    }

    override fun onFinished(dictationId: String) {
        main.post {
            if (dictation?.id != dictationId) return@post
            metrics = metrics.copy(finishMs = SystemClock.elapsedRealtime() - stopRequestedAt)
            dispatch(VoiceEvent.RecognitionFinished)
        }
    }

    override fun onVoiceActivity() { main.post { lastVoiceAt = SystemClock.elapsedRealtime() } }

    override fun onFailure(dictationId: String, failure: VoiceFailure) {
        main.post { if (dictation?.id == dictationId) dispatch(VoiceEvent.AudioOverflowed) }
    }

    override fun onMarkAnchored(dictationId: String, markId: Int, afterWord: Int) {
        main.post { dictation?.takeIf { it.id == dictationId }?.let { apply(it.markAnchored(markId, afterWord)) } }
    }

    // MARK: Timers

    private val meter = object : Runnable {
        override fun run() {
            ObadhVoiceUi.level(if (phase == VoicePhase.LISTENING) level else 0f)
            main.postDelayed(this, METER_MS)
        }
    }
    private val silence = object : Runnable {
        override fun run() {
            if (phase == VoicePhase.LISTENING && SystemClock.elapsedRealtime() - lastVoiceAt >= SILENCE_MS)
                dispatch(VoiceEvent.SilenceTimedOut)
            else main.postDelayed(this, 500)
        }
    }
    private val finishTimeout = Runnable { dispatch(VoiceEvent.FinishTimedOut) }

    // MARK: Audio focus

    /** Other apps pause their sound while the user speaks; a call or alarm ends the dictation. */
    private fun requestFocus() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener({ change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                    dispatch(VoiceEvent.AudioFocusLost)
            }, main).build()
        focus = request
        audio?.requestAudioFocus(request)
    }

    private fun abandonFocus() {
        focus?.let { audio?.abandonAudioFocusRequest(it) }
        focus = null
    }

    // MARK: The listening bar

    private val clearNotice = Runnable { if (phase == VoicePhase.IDLE) ObadhVoiceUi.publish(null) }

    private fun publish() {
        main.removeCallbacks(clearNotice)
        ObadhVoiceUi.publish(when (phase) {
            VoicePhase.IDLE -> null
            VoicePhase.STARTING -> ObadhVoiceUi.Status("Starting…", active = true)
            VoicePhase.LISTENING -> ObadhVoiceUi.Status("Listening", active = true, listening = true)
            VoicePhase.FINISHING -> ObadhVoiceUi.Status("Finishing…", active = true)
        })
    }

    /** A message that belongs to a dictation still finishing is shown once it has ended. */
    private var afterRelease: VoiceNotice? = null

    private fun notify(notice: VoiceNotice) {
        if (phase != VoicePhase.IDLE) { afterRelease = notice; return }
        main.removeCallbacks(clearNotice)
        ObadhVoiceUi.publish(ObadhVoiceUi.Status(notice.text, active = false, problem = notice.problem))
        main.postDelayed(clearNotice, NOTICE_MS)
    }

    const val ACTION_SETUP = "org.unmukto.obadh.action.VOICE_TYPING"
}
