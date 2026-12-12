package org.unmukto.obadh.keyboard

import org.unmukto.obadh.voice.VoiceTyping

/** Stable IME component identity; upstream owns Android input/editing behavior. */
class ObadhInputMethodService : helium314.keyboard.latin.LatinIME() {
    override fun onCreate() {
        org.unmukto.obadh.settings.NativePreferences.apply(this,
            org.unmukto.obadh.settings.NativePreferences.snapshot(this))
        helium314.keyboard.latin.utils.DeviceProtectedUtils.getSharedPreferences(this).edit()
            .putBoolean(helium314.keyboard.latin.settings.Settings.PREF_GESTURE_INPUT,
                getSharedPreferences("swipe_download", MODE_PRIVATE).getBoolean("enabled", false)
                    && helium314.keyboard.latin.obadh.ObadhSwipeCompatibility.supportsDownloadedLibrary()).apply()
        NativeObadhFeatures.initialize(this)
        super.onCreate()
        NativeObadhFeatures.attach(this)
        NativeDataMigration.run(this)
        org.unmukto.obadh.media.LegacyStickerCleanup.start(this,cancelDownloads=false)
    }
    override fun onStartInput(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        // Android has closed the old field's composing text; a dictation never follows the
        // user into another field, and never continues over a restarted one.
        VoiceTyping.editorGone()
        super.onStartInput(info, restarting)
        org.unmukto.obadh.media.MediaController.startInput(this,info)
    }
    override fun onWindowShown() {
        super.onWindowShown()
        org.unmukto.obadh.media.MediaController.returned(this)
    }
    override fun onFinishInputView(finishingInput: Boolean) {
        VoiceTyping.editorTouched() // The keyboard is going away: stop listening, keep the text.
        super.onFinishInputView(finishingInput)
    }
    override fun onWindowHidden() {
        VoiceTyping.editorTouched()
        super.onWindowHidden()
    }
    override fun onDestroy() {
        VoiceTyping.editorGone()
        // Android may end the process once the service is gone: learning waiting to be saved goes now.
        NativeObadhFeatures.saveNow()
        super.onDestroy()
    }
    /** Every on-screen key comes through here. While dictating, punctuation places a mark. */
    override fun onEvent(event: helium314.keyboard.event.Event) {
        if (VoiceTyping.key(event)) return
        super.onEvent(event)
    }
    override fun onStartBatchInput() {
        VoiceTyping.editorTouched()
        super.onStartBatchInput()
    }
    override fun onTextInput(rawText: String?) {
        VoiceTyping.editorTouched()
        rawText?.let(NativeObadhFeatures::recordEmoji)
        super.onTextInput(rawText)
    }

    private fun capturesVolume(keyCode: Int) = isInputViewShown && NativeObadhFeatures.volumeCursor &&
        (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        // A hardware key would type over the word still forming; end the dictation first.
        if (!android.view.KeyEvent.isModifierKey(keyCode) && keyCode != android.view.KeyEvent.KEYCODE_VOLUME_DOWN &&
            keyCode != android.view.KeyEvent.KEYCODE_VOLUME_UP) VoiceTyping.editorTouched()
        if (!capturesVolume(keyCode)) return super.onKeyDown(keyCode, event)
        // Native key handling commits/resets composing state and respects editor cursor updates.
        val direction = if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
            helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.ARROW_LEFT
        else helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.ARROW_RIGHT
        onEvent(helium314.keyboard.event.Event.createSoftwareKeypressEvent(direction, 0, -1, -1, false))
        return true
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean =
        if (capturesVolume(keyCode)) true else super.onKeyUp(keyCode, event)
}
