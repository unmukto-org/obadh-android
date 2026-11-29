package org.unmukto.obadh.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceSessionMachineTest {
    private val ready = VoicePreconditions(sensitiveField = false, modelInstalled = true, microphoneGranted = true, inCall = false)
    private fun step(phase: VoicePhase, event: VoiceEvent) = VoiceSessionMachine.reduce(phase, event)
    private fun press(now: VoicePreconditions, phase: VoicePhase = VoicePhase.IDLE) = step(phase, VoiceEvent.MicPressed(now))

    @Test fun theMicrophoneStartsOnlyWhenEverythingIsInPlace() {
        assertEquals(VoiceSessionMachine.Step(VoicePhase.STARTING, listOf(VoiceEffect.Start)), press(ready))
    }

    @Test fun aPasswordFieldNeverRecordsAndNeverAsksForAnything() {
        // Nothing installed, nothing granted: still only the refusal, no setup, no dialog.
        val step = press(VoicePreconditions(sensitiveField = true, modelInstalled = false, microphoneGranted = false, inCall = true))
        assertEquals(VoicePhase.IDLE, step.phase)
        assertEquals(listOf(VoiceEffect.Notify(VoiceNotice.SENSITIVE_FIELD)), step.effects)
    }

    @Test fun aMissingModelOpensSetupBeforeThePermissionIsAsked() {
        assertEquals(listOf(VoiceEffect.OpenSetup), press(ready.copy(modelInstalled = false, microphoneGranted = false)).effects)
        assertEquals(listOf(VoiceEffect.RequestMicrophone), press(ready.copy(microphoneGranted = false)).effects)
        assertEquals(VoicePhase.IDLE, press(ready.copy(microphoneGranted = false)).phase)
    }

    @Test fun aCallRefusesWithAMessage() {
        assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE, listOf(VoiceEffect.Notify(VoiceNotice.IN_CALL))), press(ready.copy(inCall = true)))
    }

    @Test fun theModelLoadingMovesStartingToListening() {
        assertEquals(VoiceSessionMachine.Step(VoicePhase.LISTENING), step(VoicePhase.STARTING, VoiceEvent.RecognizerLoaded(true)))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE, listOf(VoiceEffect.Release(), VoiceEffect.Notify(VoiceNotice.MODEL_FAILED))),
            step(VoicePhase.STARTING, VoiceEvent.RecognizerLoaded(false)))
        // A late answer after a stop or a cancel changes nothing.
        assertEquals(VoiceSessionMachine.Step(VoicePhase.FINISHING), step(VoicePhase.FINISHING, VoiceEvent.RecognizerLoaded(true)))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE), step(VoicePhase.IDLE, VoiceEvent.RecognizerLoaded(true)))
    }

    @Test fun theSameKeyStopsAndTheLastWordsAreRecognizedFirst() {
        for (phase in listOf(VoicePhase.STARTING, VoicePhase.LISTENING))
            assertEquals(VoiceSessionMachine.Step(VoicePhase.FINISHING, listOf(VoiceEffect.Finish)), press(ready, phase))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.FINISHING), press(ready, VoicePhase.FINISHING))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE, listOf(VoiceEffect.Release())), step(VoicePhase.FINISHING, VoiceEvent.RecognitionFinished))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE, listOf(VoiceEffect.Release())), step(VoicePhase.FINISHING, VoiceEvent.FinishTimedOut))
        // Neither can end a dictation that was not stopped.
        assertEquals(VoiceSessionMachine.Step(VoicePhase.LISTENING), step(VoicePhase.LISTENING, VoiceEvent.RecognitionFinished))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.LISTENING), step(VoicePhase.LISTENING, VoiceEvent.FinishTimedOut))
    }

    @Test fun cancelDropsTheTentativeWordInEveryActivePhase() {
        for (phase in listOf(VoicePhase.STARTING, VoicePhase.LISTENING, VoicePhase.FINISHING))
            assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE, listOf(VoiceEffect.Release(dropTentative = true))), step(phase, VoiceEvent.CancelPressed))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE), step(VoicePhase.IDLE, VoiceEvent.CancelPressed))
    }

    @Test fun typingKeepsTheTextAndALostFieldIsNeverWrittenTo() {
        for (phase in listOf(VoicePhase.STARTING, VoicePhase.LISTENING, VoicePhase.FINISHING)) {
            assertEquals(listOf(VoiceEffect.Release()), step(phase, VoiceEvent.EditorTouched).effects)
            assertEquals(listOf(VoiceEffect.Release(editorGone = true)), step(phase, VoiceEvent.EditorGone).effects)
            assertEquals(VoicePhase.IDLE, step(phase, VoiceEvent.EditorGone).phase)
        }
        assertTrue(step(VoicePhase.IDLE, VoiceEvent.EditorTouched).effects.isEmpty())
        assertTrue(step(VoicePhase.IDLE, VoiceEvent.EditorGone).effects.isEmpty())
    }

    @Test fun silenceFinishesAListeningDictationOnly() {
        assertEquals(VoiceSessionMachine.Step(VoicePhase.FINISHING, listOf(VoiceEffect.Finish, VoiceEffect.Notify(VoiceNotice.STOPPED_FOR_SILENCE))),
            step(VoicePhase.LISTENING, VoiceEvent.SilenceTimedOut))
        assertEquals(VoiceSessionMachine.Step(VoicePhase.STARTING), step(VoicePhase.STARTING, VoiceEvent.SilenceTimedOut))
        assertFalse(VoiceNotice.STOPPED_FOR_SILENCE.problem)
    }

    @Test fun everyAudioFailureReleasesTheMicrophoneAndSaysWhy() {
        val failures = mapOf(VoiceEvent.AudioFocusLost to VoiceNotice.MICROPHONE_TAKEN,
            VoiceEvent.CaptureFailed to VoiceNotice.MICROPHONE_FAILED, VoiceEvent.AudioOverflowed to VoiceNotice.FELL_BEHIND)
        for ((event, notice) in failures) {
            for (phase in listOf(VoicePhase.STARTING, VoicePhase.LISTENING, VoicePhase.FINISHING))
                assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE, listOf(VoiceEffect.Release(), VoiceEffect.Notify(notice))), step(phase, event))
            assertEquals(VoiceSessionMachine.Step(VoicePhase.IDLE), step(VoicePhase.IDLE, event))
        }
    }

    /** Whatever happens, a session that is not idle can always be brought back to idle, with the microphone released. */
    @Test fun noPhaseIsATrap() {
        val events = listOf(VoiceEvent.CancelPressed, VoiceEvent.EditorTouched, VoiceEvent.EditorGone,
            VoiceEvent.AudioFocusLost, VoiceEvent.CaptureFailed, VoiceEvent.AudioOverflowed)
        for (phase in VoicePhase.entries) for (event in events) {
            val step = step(phase, event)
            assertEquals(VoicePhase.IDLE, step.phase)
            assertEquals(phase != VoicePhase.IDLE, step.effects.any { it is VoiceEffect.Release })
        }
    }
}
