// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import java.util.concurrent.Executor

/** Where a dictation's audio comes from: the microphone, or a file in debug tests. */
interface VoiceCapture {
    /**
     * Starts delivering 16 kHz mono samples to [sink] on a thread of its own. False when
     * it could not start. [failed] is called at most once if it stops by itself.
     */
    fun start(sink: (FloatArray, Int) -> Unit, failed: () -> Unit): Boolean
    /** Stops and releases the source. Safe to call twice. */
    fun stop()
}

/**
 * The microphone, opened by the input method itself for the length of one dictation.
 * Samples go straight to the caller's ring in memory: nothing is written or sent.
 */
class MicrophoneCapture(private val context: Context) : VoiceCapture {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private var silenced: AudioManager.AudioRecordingCallback? = null

    @SuppressLint("MissingPermission") // The controller checks RECORD_AUDIO before every start.
    override fun start(sink: (FloatArray, Int) -> Unit, failed: () -> Unit): Boolean {
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        // 16-bit PCM is the one encoding every device must record; float is optional.
        val recorder = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, RATE * 2 / 2)) // at least half a second
        }.getOrNull() ?: return false
        if (recorder.state != AudioRecord.STATE_INITIALIZED) { recorder.release(); return false }
        runCatching { recorder.startRecording() }
        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) { recorder.release(); return false }
        record = recorder
        running = true
        if (Build.VERSION.SDK_INT >= 29) {
            // Android silences a keyboard's recording when a call or the assistant takes the
            // microphone. Zeros would read as endless silence, so stop instead.
            val callback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    if (running && configs.any { it.clientAudioSessionId == recorder.audioSessionId && it.isClientSilenced }) {
                        running = false
                        failed()
                    }
                }
            }
            silenced = callback
            recorder.registerAudioRecordingCallback(Executor(Runnable::run), callback)
        }
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val pcm = ShortArray(CHUNK)
            val samples = FloatArray(CHUNK)
            while (running) {
                val n = recorder.read(pcm, 0, CHUNK)
                if (n < 0) {
                    if (running) { running = false; failed() }
                    break
                }
                for (i in 0 until n) samples[i] = pcm[i] / 32768f
                if (n > 0 && running) sink(samples, n)
            }
        }, "Obadh microphone").also { it.start() }
        return true
    }

    override fun stop() {
        running = false
        val recorder = record ?: return
        record = null
        if (Build.VERSION.SDK_INT >= 29) silenced?.let { runCatching { recorder.unregisterAudioRecordingCallback(it) } }
        silenced = null
        runCatching { recorder.stop() }
        // The reader leaves its blocking read once recording stops; then the device is freed.
        val reader = thread
        thread = null
        Thread({ runCatching { reader?.join(500) }; recorder.release() }, "Obadh microphone release").start()
    }

    private companion object {
        const val RATE = 16_000
        /** 50 ms: frequent enough for a smooth level meter. */
        const val CHUNK = 800
    }
}
