// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

/**
 * The only place audio lives: a fixed ring in memory, addressed by absolute sample
 * index. The microphone thread writes and never waits; the recognition worker reads
 * from its own cursor. Nothing is ever written to disk. Ported from obadh-ios.
 */
class VoiceAudioRing(seconds: Int = 60, sampleRate: Int = 16_000) {
    val capacity = seconds * sampleRate
    private val storage = FloatArray(capacity)
    private var end = 0L
    private var retained = 0L
    private val lock = Any()

    val writeIndex: Long get() = synchronized(lock) { end }
    val oldestIndex: Long get() = synchronized(lock) { maxOf(retained, end - capacity) }

    /** Zeroes and forgets everything before [index]. */
    fun discard(before: Long) = synchronized(lock) {
        val oldest = maxOf(retained, end - capacity)
        val upTo = minOf(before, end)
        if (upTo <= oldest) return@synchronized
        var position = (oldest % capacity).toInt()
        var remaining = (upTo - oldest).toInt()
        while (remaining > 0) {
            val run = minOf(remaining, capacity - position)
            storage.fill(0f, position, position + run)
            remaining -= run
            position = (position + run) % capacity
        }
        retained = upTo
    }

    fun write(samples: FloatArray, count: Int = samples.size) {
        if (count <= 0) return
        synchronized(lock) {
            var from = 0
            var length = count
            // More than the whole ring at once: keep the newest.
            if (length > capacity) {
                from = length - capacity
                end += from
                length = capacity
            }
            var position = (end % capacity).toInt()
            var remaining = length
            while (remaining > 0) {
                val run = minOf(remaining, capacity - position)
                System.arraycopy(samples, from, storage, position, run)
                from += run
                remaining -= run
                position = (position + run) % capacity
            }
            end += length
        }
    }

    class Read(val samples: FloatArray, val start: Long, val next: Long)

    fun read(from: Long, maxCount: Int): Read = synchronized(lock) {
        val oldest = maxOf(retained, end - capacity)
        val start = minOf(maxOf(from, oldest), end)
        val count = minOf(maxCount.toLong(), end - start).toInt()
        if (count <= 0) return@synchronized Read(FloatArray(0), start, start)
        val out = FloatArray(count)
        var position = (start % capacity).toInt()
        var filled = 0
        while (filled < count) {
            val run = minOf(count - filled, capacity - position)
            System.arraycopy(storage, position, out, filled, run)
            filled += run
            position = (position + run) % capacity
        }
        Read(out, start, start + count)
    }

    /** Zeroes the audio and starts over. */
    fun reset() = synchronized(lock) {
        storage.fill(0f)
        end = 0
        retained = 0
    }
}
