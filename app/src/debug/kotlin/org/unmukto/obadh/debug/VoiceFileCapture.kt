package org.unmukto.obadh.debug

import org.unmukto.obadh.voice.VoiceCapture
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Debug builds only: feeds a 16 kHz mono 16-bit WAV to a dictation in place of the
 * microphone, at the speed of speech, then silence until stopped. It lets the emulator
 * suite check the committed Bangla for a known recording. Not compiled into release.
 */
class VoiceFileCapture(private val wav: File) : VoiceCapture {
    @Volatile private var running = false

    override fun start(sink: (FloatArray, Int) -> Unit, failed: () -> Unit): Boolean {
        val bytes = runCatching { wav.readBytes() }.getOrNull() ?: return false
        if (bytes.size < 44 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return false
        // Find the data chunk; a recording may carry a LIST chunk before it.
        var at = 12
        while (at + 8 <= bytes.size && String(bytes, at, 4, Charsets.US_ASCII) != "data")
            at += 8 + ByteBuffer.wrap(bytes, at + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (at + 8 > bytes.size) return false
        val pcm = ByteBuffer.wrap(bytes, at + 8, bytes.size - at - 8).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        running = true
        Thread({
            val chunk = FloatArray(800)
            var next = System.nanoTime()
            while (running) {
                val n = minOf(chunk.size, pcm.remaining())
                for (i in 0 until n) chunk[i] = pcm.get() / 32768f
                chunk.fill(0f, n, chunk.size) // Past the end: the quiet after a sentence.
                sink(chunk, chunk.size)
                next += 50_000_000
                val wait = (next - System.nanoTime()) / 1_000_000
                if (wait > 0) Thread.sleep(wait)
            }
        }, "Obadh voice file capture").start()
        return true
    }

    override fun stop() { running = false }
}
