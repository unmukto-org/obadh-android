package org.unmukto.obadh.voice

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The pipeline with a scripted recognizer: no model, no microphone, real threads. */
class VoicePipelineTest {
    /** "Recognizes" one word per [samplesPerWord] of audio that is not silence. */
    private class ScriptedRecognizer(private val words: List<String>, private val samplesPerWord: Int = 4_800) : VoiceStreamingRecognizer {
        var heard = 0
        var quiet = 0
        var resets = 0
        var closed = false
        override val text get() = words.take(heard / samplesPerWord).joinToString(" ")
        override val isEndpoint get() = heard > 0 && quiet >= 16_000
        override fun accept(samples: FloatArray, count: Int) {
            val loud = (0 until count).count { samples[it] != 0f }
            heard += loud
            quiet = if (loud > 0) 0 else quiet + count
        }
        override fun reset() { resets++ }
        override fun finishPhrase(): String { accept(FloatArray(8_000), 8_000); return text }
        override fun close() { closed = true }
    }

    private class Recorder : VoiceRecognitionPipeline.Listener {
        val transcripts = ArrayList<VoiceTranscript>()
        val anchors = ArrayList<Pair<Int, Int>>()
        val finished = CountDownLatch(1)
        val ready = CountDownLatch(1)
        val failed = CountDownLatch(1)
        var failure: VoiceFailure? = null
        var loaded: Boolean? = null
        @Volatile var voice = 0
        override fun onTranscript(dictationId: String, transcript: VoiceTranscript) { synchronized(transcripts) { transcripts += transcript } }
        override fun onReady(loaded: Boolean, seconds: Double) { this.loaded = loaded; ready.countDown() }
        override fun onFinished(dictationId: String) { finished.countDown() }
        override fun onVoiceActivity() { voice++ }
        override fun onFailure(dictationId: String, failure: VoiceFailure) { this.failure = failure; failed.countDown() }
        override fun onMarkAnchored(dictationId: String, markId: Int, afterWord: Int) { synchronized(anchors) { anchors += markId to afterWord } }
        val last get() = synchronized(transcripts) { transcripts.last() }
    }

    /** Runs each task where it is submitted, so a test can say exactly what the worker had seen when. */
    private class Inline : java.util.concurrent.AbstractExecutorService() {
        private var down = false
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() { down = true }
        override fun shutdownNow(): MutableList<Runnable> { down = true; return ArrayList() }
        override fun isShutdown() = down
        override fun isTerminated() = down
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private fun speech(samples: Int) = FloatArray(samples) { if (it % 2 == 0) 0.2f else -0.2f }
    private fun silence(samples: Int) = FloatArray(samples)
    private fun await(latch: CountDownLatch) = assertTrue("timed out", latch.await(5, TimeUnit.SECONDS))

    @Test fun aDictationEndsWithEveryWordCommitted() {
        val recorder = Recorder()
        val recognizer = ScriptedRecognizer(listOf("আমি", "ভাত", "খাই"))
        val pipeline = VoiceRecognitionPipeline(recorder)
        pipeline.load { recognizer }
        pipeline.begin("d")
        pipeline.append(speech(4_800 * 3))
        pipeline.finish(postRoll = true)
        // Stop waits for the post-roll: nothing is final until that audio has arrived.
        assertFalse(recorder.finished.await(200, TimeUnit.MILLISECONDS))
        pipeline.append(silence(VoiceRecognitionPipeline.POST_ROLL.toInt()))
        await(recorder.finished)
        assertEquals(VoiceTranscript("আমি ভাত খাই", 11, true), recorder.last)
        // Committed text only ever grew.
        var previous = ""
        for (transcript in recorder.transcripts) {
            assertTrue(transcript.stableText.startsWith(previous))
            previous = transcript.stableText
        }
        assertTrue(recorder.voice > 0)
        pipeline.close()
    }

    @Test fun audioSpokenWhileTheModelLoadsIsNotLost() {
        val recorder = Recorder()
        val pipeline = VoiceRecognitionPipeline(recorder)
        val release = CountDownLatch(1)
        pipeline.begin("d") // queued behind nothing; the recognizer is not there yet
        pipeline.append(speech(4_800 * 2))
        pipeline.load { release.await(); ScriptedRecognizer(listOf("আমি", "ভাত")) }
        pipeline.append(speech(0))
        release.countDown()
        await(recorder.ready)
        assertEquals(true, recorder.loaded)
        pipeline.finish(postRoll = false)
        await(recorder.finished)
        assertEquals("আমি ভাত", recorder.last.text)
        pipeline.close()
    }

    @Test fun aModelThatCannotLoadIsReported() {
        val recorder = Recorder()
        val pipeline = VoiceRecognitionPipeline(recorder)
        pipeline.load { error("no model") }
        await(recorder.ready)
        assertEquals(false, recorder.loaded)
        pipeline.close()
    }

    @Test fun aPauseCommitsTheWordsSoFarWithoutEndingTheDictation() {
        val recorder = Recorder()
        val pipeline = VoiceRecognitionPipeline(recorder, worker = Inline())
        pipeline.load { ScriptedRecognizer(listOf("আমি", "ভাত", "খাই")) }
        pipeline.begin("d")
        pipeline.append(speech(4_800 * 2))
        pipeline.append(silence(17_600))
        pipeline.append(speech(4_800))
        pipeline.finish(postRoll = false)
        await(recorder.finished)
        assertTrue(recorder.transcripts.any { !it.isFinal && it.stableText == "আমি ভাত" })
        assertEquals("আমি ভাত খাই", recorder.last.text)
        pipeline.close()
    }

    @Test fun aMarkIsPinnedAfterTheWordsSpokenBeforeItsKey() {
        val recorder = Recorder()
        val pipeline = VoiceRecognitionPipeline(recorder, worker = Inline())
        pipeline.load { ScriptedRecognizer(listOf("আমি", "ভাত", "খাই", "না")) }
        pipeline.begin("d")
        pipeline.append(speech(4_800 * 2))
        pipeline.anchorMark(7) // typed right after "ভাত"
        pipeline.append(silence(VoiceRecognitionPipeline.ANCHOR_SETTLE.toInt() + 8_000))
        pipeline.append(speech(4_800 * 2))
        pipeline.finish(postRoll = false)
        await(recorder.finished)
        assertEquals(listOf(7 to 2), recorder.anchors)
        assertEquals("আমি ভাত খাই না", recorder.last.text)
        pipeline.close()
    }

    @Test fun aMarkStillWaitingIsPinnedWhenTheDictationEnds() {
        val recorder = Recorder()
        val pipeline = VoiceRecognitionPipeline(recorder, worker = Inline())
        pipeline.load { ScriptedRecognizer(listOf("আমি", "ভাত")) }
        pipeline.begin("d")
        pipeline.append(speech(4_800 * 2))
        pipeline.anchorMark(1)
        pipeline.finish(postRoll = false)
        await(recorder.finished)
        assertEquals(listOf(1 to 2), recorder.anchors)
        pipeline.close()
    }

    @Test fun audioThatOutrunsTheRingStopsTheDictationInsteadOfSplicing() {
        val recorder = Recorder()
        val ring = VoiceAudioRing(seconds = 1)
        val pipeline = VoiceRecognitionPipeline(recorder, ring)
        pipeline.begin("d")
        // The recognizer is not loaded yet and three seconds arrive: the start is gone.
        repeat(3) { pipeline.append(speech(16_000)) }
        pipeline.load { ScriptedRecognizer(listOf("আমি")) }
        await(recorder.failed)
        assertEquals(VoiceFailure.AUDIO_OVERFLOW, recorder.failure)
        pipeline.close()
    }

    @Test fun closingFreesTheModelAndZeroesTheAudio() {
        val recorder = Recorder()
        val recognizer = ScriptedRecognizer(listOf("আমি"))
        val ring = VoiceAudioRing(seconds = 2)
        val pipeline = VoiceRecognitionPipeline(recorder, ring)
        pipeline.load { recognizer }
        pipeline.begin("d")
        pipeline.append(speech(8_000))
        await(recorder.ready)
        pipeline.close()
        val deadline = System.nanoTime() + 5_000_000_000
        while (!recognizer.closed && System.nanoTime() < deadline) Thread.sleep(10)
        assertTrue(recognizer.closed)
        assertEquals(0, ring.writeIndex)
        assertEquals(0, ring.read(0, 16_000).samples.size)
    }

    @Test fun theRingKeepsTheNewestAudioAndReadsAcrossItsSeam() {
        val ring = VoiceAudioRing(seconds = 1, sampleRate = 10)
        ring.write(FloatArray(7) { it.toFloat() })
        ring.write(FloatArray(7) { 7f + it })
        assertEquals(14, ring.writeIndex)
        assertEquals(4, ring.oldestIndex)
        val read = ring.read(0, 100)
        assertEquals(4, read.start) // asked for 0, the oldest it still has is 4
        assertArrayEquals(FloatArray(10) { 4f + it }, read.samples, 0f)
        ring.discard(before = 10)
        assertEquals(10, ring.oldestIndex)
        assertArrayEquals(floatArrayOf(10f, 11f), ring.read(10, 2).samples, 0f)
        ring.write(FloatArray(25) { 100f + it }) // more than the whole ring at once
        assertArrayEquals(FloatArray(10) { 115f + it }, ring.read(0, 100).samples, 0f)
    }
}
