// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

enum class VoicePhase {
    IDLE,
    /** The microphone is open and the model is loading. Audio waits in the ring. */
    STARTING,
    LISTENING,
    /** Stopped by the user; the last words are still being recognized. */
    FINISHING,
}

/** What the listening bar can say besides its phase. Plain English, like the other controls. */
enum class VoiceNotice(val text: String, val problem: Boolean = true) {
    SENSITIVE_FIELD("Voice typing is off in password fields"),
    IN_CALL("Voice typing is unavailable during a call"),
    MICROPHONE_FAILED("The microphone could not be opened"),
    MICROPHONE_TAKEN("Another app took the microphone"),
    MODEL_FAILED("The speech model could not be loaded"),
    FELL_BEHIND("Voice typing fell behind and stopped"),
    STOPPED_FOR_SILENCE("Stopped listening", problem = false),
}

/** What the world looked like when the microphone key was pressed. */
data class VoicePreconditions(
    val sensitiveField: Boolean,
    val modelInstalled: Boolean,
    val microphoneGranted: Boolean,
    val inCall: Boolean,
)

sealed interface VoiceEvent {
    data class MicPressed(val now: VoicePreconditions) : VoiceEvent
    /** The X on the listening bar: stop and drop the tentative word. */
    data object CancelPressed : VoiceEvent
    data class RecognizerLoaded(val loaded: Boolean) : VoiceEvent
    /** The recognizer has read the last audio of a stopped dictation. */
    data object RecognitionFinished : VoiceEvent
    /** A stop did not finish in time; settle for the text already shown. */
    data object FinishTimedOut : VoiceEvent
    /** A key that types or edits, a cursor move, or a commit from somewhere else. */
    data object EditorTouched : VoiceEvent
    /** The field went away: the keyboard hid, the editor changed or became sensitive. */
    data object EditorGone : VoiceEvent
    data object SilenceTimedOut : VoiceEvent
    data object AudioFocusLost : VoiceEvent
    data object CaptureFailed : VoiceEvent
    data object AudioOverflowed : VoiceEvent
}

sealed interface VoiceEffect {
    /** Open the microphone, load the recognizer, begin a dictation. */
    data object Start : VoiceEffect
    /** Close the microphone after the post-roll and recognize to the end. */
    data object Finish : VoiceEffect
    /**
     * Close the microphone now and free the recognizer. The words on screen stay; the
     * tentative word stays too unless [dropTentative]. With [editorGone] the field is
     * not written to at all: Android has already closed its composing text.
     */
    data class Release(val dropTentative: Boolean = false, val editorGone: Boolean = false) : VoiceEffect
    data class Notify(val notice: VoiceNotice) : VoiceEffect
    /** The model is not on the device: open the app's voice typing screen. */
    data object OpenSetup : VoiceEffect
    /** Ask for the microphone from a small activity; an IME cannot show the dialog. */
    data object RequestMicrophone : VoiceEffect
}

/**
 * Every decision of a voice session, with no Android in it: given a phase and an event,
 * the next phase and what to do. The controller only carries out effects.
 */
object VoiceSessionMachine {
    data class Step(val phase: VoicePhase, val effects: List<VoiceEffect> = emptyList())

    fun reduce(phase: VoicePhase, event: VoiceEvent): Step = when (event) {
        is VoiceEvent.MicPressed -> when (phase) {
            VoicePhase.IDLE -> start(event.now)
            // The key that started it stops it; the last word is recognized to its end.
            VoicePhase.STARTING, VoicePhase.LISTENING -> Step(VoicePhase.FINISHING, listOf(VoiceEffect.Finish))
            VoicePhase.FINISHING -> Step(phase)
        }
        VoiceEvent.CancelPressed -> release(phase, dropTentative = true)
        is VoiceEvent.RecognizerLoaded -> when {
            phase != VoicePhase.STARTING -> Step(phase)
            event.loaded -> Step(VoicePhase.LISTENING)
            else -> release(phase, notice = VoiceNotice.MODEL_FAILED)
        }
        VoiceEvent.RecognitionFinished, VoiceEvent.FinishTimedOut ->
            if (phase == VoicePhase.FINISHING) release(phase) else Step(phase)
        VoiceEvent.EditorTouched -> release(phase)
        VoiceEvent.EditorGone -> release(phase, editorGone = true)
        VoiceEvent.SilenceTimedOut ->
            if (phase == VoicePhase.LISTENING) Step(VoicePhase.FINISHING, listOf(VoiceEffect.Finish, VoiceEffect.Notify(VoiceNotice.STOPPED_FOR_SILENCE)))
            else Step(phase)
        VoiceEvent.AudioFocusLost -> release(phase, notice = VoiceNotice.MICROPHONE_TAKEN)
        VoiceEvent.CaptureFailed -> release(phase, notice = VoiceNotice.MICROPHONE_FAILED)
        VoiceEvent.AudioOverflowed -> release(phase, notice = VoiceNotice.FELL_BEHIND)
    }

    /** Checked in this order: a sensitive field refuses before anything is asked or opened. */
    private fun start(now: VoicePreconditions) = when {
        now.sensitiveField -> Step(VoicePhase.IDLE, listOf(VoiceEffect.Notify(VoiceNotice.SENSITIVE_FIELD)))
        !now.modelInstalled -> Step(VoicePhase.IDLE, listOf(VoiceEffect.OpenSetup))
        !now.microphoneGranted -> Step(VoicePhase.IDLE, listOf(VoiceEffect.RequestMicrophone))
        now.inCall -> Step(VoicePhase.IDLE, listOf(VoiceEffect.Notify(VoiceNotice.IN_CALL)))
        else -> Step(VoicePhase.STARTING, listOf(VoiceEffect.Start))
    }

    private fun release(phase: VoicePhase, dropTentative: Boolean = false, editorGone: Boolean = false,
                        notice: VoiceNotice? = null): Step =
        if (phase == VoicePhase.IDLE) Step(phase)
        else Step(VoicePhase.IDLE, listOfNotNull(VoiceEffect.Release(dropTentative, editorGone), notice?.let { VoiceEffect.Notify(it) }))
}
