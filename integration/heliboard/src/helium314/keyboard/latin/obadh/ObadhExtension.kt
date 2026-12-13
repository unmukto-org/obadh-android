// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

import helium314.keyboard.latin.*
import helium314.keyboard.latin.settings.SettingsValues

/** Narrow host contract. The app owns Obadh models and policy; the host owns editor transactions. */
interface ObadhExtension {
    /** Called by the foundation dictionary loader, never by the input thread. */
    fun mainDictionary(context: android.content.Context, locale: java.util.Locale): helium314.keyboard.latin.dictionary.Dictionary? = null
    val onlineMediaAvailable: Boolean get() = false
    val onlineMediaAllowed: Boolean get() = false
    val onlineMediaSupported: Boolean get() = false
    fun openOnlineMedia(gifs: Boolean) {}
    /** The build carries Obadh's own speech recognizer. Recording and text are the app's. */
    val voiceAvailable: Boolean get() = false
    /** The microphone key: start, or stop and keep everything heard. */
    fun voicePressed() {}
    /** The X on the listening bar: stop and drop the word still forming. */
    fun voiceCancelled() {}
    /** The editor's cursor went somewhere the keyboard did not put it. */
    fun voiceCursorMoved() {}
    fun suggestions(composer: WordComposer, context: NgramContext, settings: SettingsValues,
                    inputStyle: Int, sequence: Int): SuggestedWords?
    fun decorate(composer: WordComposer, words: SuggestedWords, settings: SettingsValues): SuggestedWords = words
    fun preferredEmoji(emoji: String): String? = null
    fun emojiVariants(emoji: String): List<String> = emptyList()
    /**
     * [chosen] went into the editor for the word [composer] still holds (its typed word, Roman
     * keys, gesture and resumed state). [commitType] is a `LastComposedWord.COMMIT_TYPE_*`;
     * [before] is the committed text before the word ([ObadhContext]).
     */
    fun committed(composer: WordComposer, chosen: String, commitType: Int, settings: SettingsValues, before: String)
    /** Backspace right after a commit put [typed] back in place of [committed]. */
    fun reverted(typed: String, committed: String, settings: SettingsValues) {}
    fun inputViewStarted() {}
    fun startInput()
    /** Obadh reads the text before the cursor in this field (never a password field). */
    fun readsContext(settings: SettingsValues): Boolean = false
    /** The text before the cursor changed other than by typing: a new field, or a cursor move. */
    fun textBeforeCursorChanged(before: String, settings: SettingsValues) {}
    /** Warm the session used by the next-word query, without publishing a bar. */
    fun prefetchNextWords(committed: String, settings: SettingsValues) {}
    fun spaceSuggestionsShown(pressedAt: Long, releasedAt: Long) {}
    /** Text shortcuts can expand in this field: only then is the word before a space read for one. */
    fun shortcutsApply(settings: SettingsValues): Boolean = false
    fun shortcut(trigger: String, settings: SettingsValues): String?
    fun emojiSearch(query: String): List<String>
    fun combiningSpec(spec: String?, settings: SettingsValues): String
    fun pairsEnabled(settings: SettingsValues): Boolean
    fun transformCodePoint(codePoint: Int, settings: SettingsValues): Int
    val clipboardKeys: Boolean
    /** Holding the space bar turns the keys into a cursor trackpad. */
    val spaceCursor: Boolean get() = true
    val returnActions: Boolean
    val emojiSearchBangla: Boolean
}

object ObadhExtensions {
    @Volatile @JvmStatic var current: ObadhExtension? = null
}
