package org.unmukto.obadh.keyboard

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.SuggestedWords
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo as Info
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.obadh.ObadhExtension
import helium314.keyboard.latin.obadh.ObadhExtensions
import helium314.keyboard.latin.settings.SettingsValues
import org.json.JSONArray
import org.unmukto.obadh.emoji.*
import org.unmukto.obadh.engine.*
import org.unmukto.obadh.settings.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The engine in the keyboard process. Typing-path queries (rank, next words, word emoji) run on
 * the host's suggestion thread; opening the model, learning and every disk write run on one
 * worker. Each feature waits only for what it reads: the model, the emoji catalog, or the
 * personal store. This process is the personal store's one writer.
 */
object NativeObadhFeatures : ObadhExtension {
    private val worker = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "Obadh models and learning").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private var initialized = false
    @Volatile var model: ObadhModel? = null
        private set
    private val personal by lazy { ObadhPersonal() }
    /** Reads personal evidence; rank and learning share its lock. */
    @Volatile private var session: ObadhSession? = null
    /** No personal evidence: rank, sync and next words where nothing is learned. Created on first use. */
    @Volatile private var plainSession: ObadhSession? = null
    @Volatile private var personalLoaded = false
    private lateinit var files: PersonalFiles
    private var canSave = true
    @Volatile private var catalog = EmojiDataStore.EMPTY
    @Volatile private var search = BanglaEmojiSearchStore.EMPTY
    @Volatile private var options = Options()
    private lateinit var variants: EmojiVariantPreferenceStore
    @Volatile private var variantPreferences: Map<String, String> = emptyMap()
    private val rankings = object : LinkedHashMap<String, Ranking>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ranking>?) = size > 32
    }
    private var pendingSave: ScheduledFuture<*>? = null
    /** The text a burst of cursor moves left before the cursor, and whether the field learns. */
    private val pendingSync = AtomicReference<Pair<String, Boolean>?>(null)
    /**
     * Debug builds, for the probe: the text the last sync read, the context and keys last ranked,
     * and the text before the word last committed, as learning would read it.
     */
    @Volatile var lastSynced: String? = null
        private set
    @Volatile var lastRanked: String? = null
        private set
    @Volatile var lastCommitContext: String? = null
        private set
    @Volatile var debugSkipSpacePrefetch = false

    /** The last learned commit, for undoing it once if backspace restores the literal. Worker only. */
    private data class Commit(val before: String, val typed: String, val chosen: String, val receipt: Long)
    private var lastCommit: Commit? = null

    /**
     * How the model opened, for the debug probe, and the typing path's durations for
     * scripts/measure-engine-latency.py: `adb shell setprop log.tag.ObadhTimings D` logs each one
     * in microseconds, in any build; off, the cost is one property read per field.
     */
    object Timings {
        const val TAG = "ObadhTimings"
        @Volatile var openMillis = -1L
        @Volatile var parts = ModelParts(0)
        @Volatile private var logging = false

        fun refresh() { logging = android.util.Log.isLoggable(TAG, android.util.Log.DEBUG) }

        /** [what] took since [startedNanos] (SystemClock.elapsedRealtimeNanos). */
        fun record(what: String, startedNanos: Long) = value(what, (SystemClock.elapsedRealtimeNanos() - startedNanos) / 1000)

        fun value(what: String, micros: Long) {
            if (logging) android.util.Log.d(TAG, "$what $micros")
        }
    }

    private var imeReference = java.lang.ref.WeakReference<ObadhInputMethodService>(null)
    val activeIme get() = imeReference.get()
    fun attach(ime: ObadhInputMethodService) { imeReference = java.lang.ref.WeakReference(ime) }
    fun refreshSettings(appearanceChanged: Boolean = false) {
        activeIme?.let {
            if (appearanceChanged) helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().setThemeNeedsReload()
            it.reloadObadhSettings()
        }
    }

    private data class Options(
        val autoInsert: Boolean = KeyboardPreferences.AUTO_INSERT_DEFAULT, val pairs: Boolean = true,
        val shortcutsEnabled: Boolean = true, val smartFields: Boolean = true,
        val clipboardKeys: Boolean = true, val returnActions: Boolean = true,
        val volumeCursor: Boolean = false, val emojiBangla: Boolean = false,
        val shortcuts: Map<String, String> = emptyMap(), val spaceCursor: Boolean = true,
    )

    fun configure(values: Bundle) {
        val shortcuts = runCatching {
            val json = JSONArray(values.getString("obadh.shortcuts", "[]"))
            buildMap { for (i in 0 until json.length()) json.getJSONObject(i).let { put(it.getString("t"), it.getString("e")) } }
        }.getOrDefault(emptyMap())
        options = Options(values.getBoolean("obadh.auto_insert", KeyboardPreferences.AUTO_INSERT_DEFAULT), values.getBoolean("obadh.pairs", true),
            values.getBoolean("obadh.shortcuts_enabled", true), values.getBoolean("obadh.smart_fields", true),
            values.getBoolean("obadh.clipboard_keys", true), values.getBoolean("obadh.return_actions", true),
            values.getBoolean("obadh.volume_cursor"), values.getBoolean("obadh.emoji_bangla"), shortcuts,
            values.getBoolean("obadh.space_cursor", true))
    }

    private fun now() = System.currentTimeMillis() / 1000

    @Synchronized fun initialize(context: Context) {
        ObadhExtensions.current = this
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        files = PersonalFiles(app.filesDir)
        worker.execute {
            val directory = runCatching { ModelInstaller.ensureInstalled(app) }
                .onFailure { android.util.Log.e("ObadhModels", "Models not installed; deterministic typing remains", it) }
                .getOrNull() ?: return@execute
            // Each part on its own: the emoji panel never waits for, or depends on, the model.
            runCatching {
                catalog = EmojiModels.dataStore(directory)
                search = EmojiModels.banglaSearchStore(directory)
                variants = EmojiVariantPreferenceStore(PrefsEmojiKeyValueStore(app))
                variantPreferences = variants.load()
            }.onFailure { android.util.Log.e("ObadhModels", "Emoji catalog unavailable", it) }
            openModel(directory)
            runCatching { loadPersonal(app) }.onFailure { android.util.Log.e("ObadhLearning", "Personal store unavailable", it) }
            Handler(Looper.getMainLooper()).post { activeIme?.requestObadhSuggestions() }
        }
    }

    private fun openModel(directory: File) {
        val started = SystemClock.elapsedRealtime()
        when (val opened = ObadhModel.open(directory)) {
            is ObadhModel.Opened.Ready -> {
                session = ObadhSession(opened.model, personal)
                model = opened.model
                Timings.parts = opened.model.parts
                if (!opened.model.parts.complete) android.util.Log.w("ObadhModels", "Model opened without every part: ${opened.model.parts}")
            }
            is ObadhModel.Opened.Failed -> {
                android.util.Log.e("ObadhModels", "Model unavailable (status ${opened.status}); deterministic typing remains")
            }
        }
        Timings.openMillis = SystemClock.elapsedRealtime() - started
        Timings.refresh()
        Timings.value("open", Timings.openMillis * 1000)
        ModelInstaller.lastInstallMillis?.let { Timings.value("install", it * 1000) }
    }

    /**
     * Read the stored snapshot against the clear marker. Learning saved in earlier formats is
     * deleted once. A marker that does not read stops the load: nothing imports, and nothing is
     * learned or saved in this process, so learning cleared before it cannot come back.
     */
    private fun loadPersonal(context: Context) {
        dropPreviousFormats(context)
        val marker = files.readMarker()
        // A clear raised while the keyboard was not running also removes what was kept apart before it.
        files.dropKeptAside(marker)
        val bytes = files.read()
        when {
            bytes == null -> Unit
            !files.isPersonalStore(bytes) -> files.store.delete()
            else -> {
                val status = personal.import(bytes, marker, now())
                if (status != ObadhStatus.OK) {
                    android.util.Log.w("ObadhLearning", "Stored learning did not import (status $status); kept apart")
                    if (!files.keepAside(marker, System.currentTimeMillis())) canSave = false
                }
            }
        }
        if (marker > personal.generation) personal.clear(marker)
        personalLoaded = true
        // A store saved before a clear the keyboard never applied imports as empty, but its bytes
        // are still on disk: write the store again so the cleared learning leaves storage too.
        if (marker > 0 && bytes != null) scheduleSave()
    }

    /** The earlier learning formats do not import into the engine's store: deleted, once. */
    private fun dropPreviousFormats(context: Context) {
        files.dropPreviousFormat()
        context.deleteSharedPreferences("obadh_learned")
    }

    private fun scheduleSave() {
        if (pendingSave?.isDone == false) return
        pendingSave = worker.schedule(::save, 1, TimeUnit.SECONDS)
    }

    /**
     * Write learning whose save is still waiting, after everything already handed to the worker,
     * then run [then] there. The next process loads only what is on disk, so this goes first
     * wherever the process may end: the service going away, or a restart to load swipe typing.
     */
    fun saveNow(then: () -> Unit = {}) {
        worker.execute {
            if (pendingSave?.cancel(false) == true) save()
            then()
        }
    }

    /** Restart the keyboard process (Android binds it again), with nothing learned left unsaved. */
    fun restartProcess() = saveNow { android.os.Process.killProcess(android.os.Process.myPid()) }

    /**
     * Worker only. A clear asked for since the last save wins over the save; while the clear
     * marker does not read, nothing is written, since a clear may have been asked for.
     */
    private fun save() {
        if (!canSave || !personalLoaded) return
        val started = SystemClock.elapsedRealtimeNanos()
        val marker = runCatching { files.readMarker() }.getOrElse {
            android.util.Log.e("ObadhLearning", "Learning not saved", it)
            return
        }
        if (marker > personal.generation) {
            applyClear(marker)
            return
        }
        // An export the bridge could not make comes back empty: PersonalFiles refuses it, so the
        // saved learning is kept rather than replaced by nothing.
        runCatching { files.write(personal.export()) }
            .onSuccess { Timings.record("save", started) }
            .onFailure { android.util.Log.e("ObadhLearning", "Could not save learning", it) }
    }

    /** Worker only: forget everything up to [marker] and delete what is stored. */
    private fun applyClear(marker: Long): Boolean {
        pendingSave?.cancel(false)
        lastCommit = null
        synchronized(rankings) { rankings.clear() }
        personal.clear(maxOf(marker, personal.generation + 1))
        return files.deleteAll()
    }

    private fun literal(settings: SettingsValues) = FieldKind.literal(settings.mInputAttributes.mInputType, options.smartFields)

    fun isBanglaLexiconWord(word: String) = (model?.frequency(word) ?: 0L) > 0L
    fun banglaGestureAllowed(settings: SettingsValues) = settings.mGestureInputEnabled &&
        settings.mLocale.language == "bn" && !literal(settings)
    override fun mainDictionary(context: Context, locale: java.util.Locale) =
        org.unmukto.obadh.swipe.BanglaGestureDictionary.load(context, locale)

    override fun combiningSpec(spec: String?, settings: SettingsValues) = if (literal(settings)) "" else spec.orEmpty()
    override fun pairsEnabled(settings: SettingsValues) = options.pairs && !literal(settings)
    override val clipboardKeys get() = options.clipboardKeys
    override val spaceCursor get() = options.spaceCursor
    override val returnActions get() = options.returnActions
    override val emojiSearchBangla get() = options.emojiBangla
    val volumeCursor get() = options.volumeCursor

    override fun transformCodePoint(codePoint: Int, settings: SettingsValues): Int {
        if (settings.mLocale.language != "bn" || literal(settings)) return codePoint
        // Symbol pages type what their keys show; only the letter pages localize digits and the full stop.
        val page = helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().keyboard?.mId?.element
        if (page != null && !page.isAlphabet) return codePoint
        return when (codePoint) {
            in '0'.code..'9'.code -> codePoint + ('০'.code - '0'.code)
            '.'.code -> '।'.code
            '$'.code -> '৳'.code
            else -> codePoint
        }
    }

    override fun shortcutsApply(settings: SettingsValues) = options.shortcutsEnabled && options.shortcuts.isNotEmpty() && !literal(settings)
    override fun shortcut(trigger: String, settings: SettingsValues): String? =
        if (shortcutsApply(settings)) options.shortcuts[trigger] else null

    override val onlineMediaAvailable get() = org.unmukto.obadh.media.KlipyClient.configured
    override val onlineMediaAllowed get() = org.unmukto.obadh.media.MediaController.allowed()
    override val onlineMediaSupported get() = activeIme?.currentInputEditorInfo?.let {
        org.unmukto.obadh.media.MediaSafety.canAnimate(androidx.core.view.inputmethod.EditorInfoCompat.getContentMimeTypes(it).toList())
    } == true
    override fun openOnlineMedia(gifs: Boolean) = org.unmukto.obadh.media.MediaController.open(
        if(gifs)org.unmukto.obadh.media.MediaKind.GIFS else org.unmukto.obadh.media.MediaKind.STICKERS)

    override val voiceAvailable get() = org.unmukto.obadh.voice.VoiceTyping.available
    override fun voicePressed() = org.unmukto.obadh.voice.VoiceTyping.pressed()
    override fun voiceCancelled() = org.unmukto.obadh.voice.VoiceTyping.cancelled()
    override fun voiceCursorMoved() = org.unmukto.obadh.voice.VoiceTyping.editorTouched()

    override fun inputViewStarted() { activeIme?.let(org.unmukto.obadh.media.MediaController::returned) }
    override fun startInput() {
        Timings.refresh()
        worker.execute { lastCommit = null }
    }

    /** Bangla in a field that is not literal: passwords, numbers and phones are never read. */
    override fun readsContext(settings: SettingsValues) = FieldKind.readsContext(settings.mLocale.language,
        settings.mInputAttributes.mInputType, options.smartFields)

    /** Bring the field's session to the text before the cursor; a burst of moves syncs once. */
    override fun textBeforeCursorChanged(before: String, settings: SettingsValues) {
        if (!readsContext(settings)) return
        if (pendingSync.getAndSet(before to learns(settings)) != null) return
        worker.execute {
            val (text, learning) = pendingSync.getAndSet(null) ?: return@execute
            val started = SystemClock.elapsedRealtimeNanos()
            sessionFor(learning)?.sync(text)
            Timings.record("sync", started)
            if (org.unmukto.obadh.BuildConfig.DEBUG) lastSynced = text
        }
    }

    /** Learning is on: not incognito, personalized suggestions on, and an ordinary Bangla field. */
    private fun learns(settings: SettingsValues) = FieldKind.learns(settings.mLocale.language,
        settings.mInputAttributes.mInputType, options.smartFields, settings.mIncognitoModeEnabled, settings.mUsePersonalizedDicts)

    override fun prefetchNextWords(committed: String, settings: SettingsValues) {
        if (org.unmukto.obadh.BuildConfig.DEBUG && debugSkipSpacePrefetch) return
        if (!readsContext(settings)) return
        val started = SystemClock.elapsedRealtimeNanos()
        sessionFor(learns(settings))?.nextWords(committed, ObadhBar.NEXT_WORDS, now())
        Timings.record("space_prefetch", started)
    }

    override fun spaceSuggestionsShown(pressedAt: Long, releasedAt: Long) {
        Timings.record("space_down_to_bar", pressedAt)
        Timings.record("space_up_to_bar", releasedAt)
    }

    private fun isProtected(word: String) = personalLoaded && personal.isProtected(word, now())

    /**
     * The session for a field: the one that reads personal evidence where learning is on, else a
     * plain one, so an incognito field or one with personalized suggestions off is ranked, synced
     * and predicted without the personal store.
     */
    private fun sessionFor(learning: Boolean): ObadhSession? {
        if (learning) return session
        plainSession?.let { return it }
        val model = model ?: return null
        return synchronized(this) { plainSession ?: ObadhSession(model, null).also { plainSession = it } }
    }

    private fun rank(session: ObadhSession, before: String, keys: String): Ranking {
        val key = (if (session === plainSession) "plain\u0000" else "") + before + '\u0000' + keys
        if (org.unmukto.obadh.BuildConfig.DEBUG) lastRanked = before + keys
        synchronized(rankings) { rankings[key] }?.let { return it }
        return session.rank(before, keys, now(), ObadhSession.MAX_LIST).also { synchronized(rankings) { rankings[key] = it } }
    }

    override fun suggestions(composer: WordComposer, context: NgramContext, settings: SettingsValues,
                             inputStyle: Int, sequence: Int): SuggestedWords? {
        if (!readsContext(settings) || composer.isBatchMode) return null
        val started = SystemClock.elapsedRealtimeNanos()
        val typed = composer.typedWord
        val keys = composer.obadhRoman
        val before = composer.obadhCommitted
        val model = model
        val session = sessionFor(learns(settings))
        val typedInfo = typed.takeIf { it.isNotEmpty() }?.let { info(it, Info.KIND_TYPED) }
        val entries = ArrayList<Info>()
        var target: String? = null
        if (typedInfo != null) {
            entries += typedInfo
            val open = keys.isNotEmpty() && !composer.isResumed && !composer.isObadhEditingFragment
            val composing = open && ObadhKeys.withinBound(keys)
            if (model != null && session != null) {
                if (composer.isObadhEditingFragment) {
                    // Mid-word phonetic edits own only their inserted fragment; never replace the surrounding word.
                } else if (open && !composing) {
                    // Past the engine's bound the word keeps its literal (ObadhKeys.literal) and gets no
                    // rank, correction or emoji: the bar shows what was typed and space commits it.
                } else if (composing) {
                    val ranking = rank(session, before, keys)
                    val shown = ObadhBar.shown(typed, ranking.items.map { it.text })
                    val literalFrequency = model.frequency(typed)
                    if (!composer.isCursorFrontOrMiddleOfComposingWord) {
                        target = AutoInsertGate.resolve(keys, typed, ranking.gate.orEmpty(), shown,
                            options.autoInsert, literalFrequency, composer.isObadhBeforeAnswer, ::isProtected)
                    }
                    typedInfo.mObadhLiteral = target != null || literalFrequency == 0L
                    ObadhBar.typing(shown, target).drop(1).forEach { entries += info(it, Info.KIND_CORRECTION) }
                } else {
                    // A committed word reopened by the cursor: other spellings of that word.
                    model.alternatives(typed, ObadhBar.TYPING_SLOTS).filter { it != typed }.forEach { entries += info(it, Info.KIND_CORRECTION) }
                }
            }
            if (composing && !composer.isCursorFrontOrMiddleOfComposingWord) {
                val emoji = wordEmoji(before + typed, wordOpen = true)
                entries.addAll(minOf(2, entries.size), emoji)
            }
        } else if (before.isNotBlank()) {
            sessionFor(learns(settings))?.nextWords(before, ObadhBar.NEXT_WORDS, now())
                ?.forEach { entries += info(it.text, Info.KIND_PREDICTION) }
            entries += wordEmoji(before, wordOpen = false)
        }
        Timings.record(if (typed.isEmpty()) "next" else "typing", started)
        // Space commits the entry beside the literal: only ever the gate's target.
        val autoCorrects = target != null && entries.getOrNull(1)?.mWord == target
        return SuggestedWords(entries, null, typedInfo, !autoCorrects, autoCorrects, false,
            if (typed.isEmpty()) SuggestedWords.INPUT_STYLE_PREDICTION else inputStyle, sequence).apply {
                mObadhGeneration = composer.obadhGeneration
            }
    }

    /** The word emoji for the words that end [text], marked with what a tap does ([WordEmojiPolicy]). */
    private fun wordEmoji(text: String, wordOpen: Boolean): List<Info> {
        val match = model?.wordEmoji(text) ?: return emptyList()
        val follows = WordEmojiPolicy.pick(match.words, wordOpen) == WordEmojiPolicy.Pick.FOLLOW_PHRASE
        return match.emoji.map { info(it, Info.KIND_PREDICTION).apply { mObadhFollowsPhrase = follows } }
    }

    override fun committed(composer: WordComposer, chosen: String, commitType: Int, settings: SettingsValues, before: String) {
        if (org.unmukto.obadh.BuildConfig.DEBUG) lastCommitContext = before
        recordEmoji(chosen)
        if (!learns(settings)) return
        val typed = composer.typedWord
        val event = LearningPolicy.event(typed, composer.obadhRoman, chosen, commitType,
            gesture = composer.isBatchMode, resumed = composer.isResumed, fragment = composer.isObadhEditingFragment) ?: return
        worker.execute {
            if (!personalLoaded) return@execute
            val started = SystemClock.elapsedRealtimeNanos()
            val learned = personal.learn(model, before, chosen, event, now())
            lastCommit = Commit(before, typed, chosen, learned.receipt)
            if (learned.receipt != 0L) scheduleSave()
            Timings.record("learn", started)
        }
    }

    /** Backspace undid an automatic substitution: unlearn it once and learn the restored literal. */
    override fun reverted(typed: String, committed: String, settings: SettingsValues) {
        if (!learns(settings) || !LearningPolicy.isBangla(typed)) return
        worker.execute {
            val last = lastCommit?.takeIf { it.chosen == committed && it.typed == typed } ?: return@execute
            lastCommit = null
            personal.unlearn(last.receipt)
            personal.learn(model, last.before, typed, ObadhPersonal.Event.UNDO, now())
            scheduleSave()
        }
    }

    override fun emojiSearch(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        if (query.any { it in '\u0980'..'\u09ff' }) return search.search(query, 32)
        val english = catalog.search(query, 32).map { it.emoji }
        if (english.isNotEmpty()) return english
        // Roman Bangla also works without forcing a search-language setting.
        val romanBangla = query.split(' ').joinToString(" ") { ObadhKeys.literal(it) }
        return search.search(romanBangla, 32)
    }

    /**
     * Forget all learning, from a request the settings app made through [KeyboardDataReceiver]:
     * the marker it raised (or one raised here) is applied before anything else is learned or saved.
     */
    fun clearLearned(onComplete: (Boolean) -> Unit) {
        worker.execute {
            val success = runCatching {
                if (!personalLoaded) error("Personal store not loaded")
                val marker = files.readMarker().takeIf { it > personal.generation } ?: files.raiseMarker(personal.generation)
                applyClear(marker)
            }.getOrDefault(false)
            Handler(Looper.getMainLooper()).post { onComplete(success) }
        }
    }

    override fun decorate(composer: WordComposer, words: SuggestedWords, settings: SettingsValues): SuggestedWords {
        if (catalog === EmojiDataStore.EMPTY || settings.mLocale.language != "en" || literal(settings) || composer.isBatchMode || !settings.mSuggestEmojis) return words
        val query = composer.typedWord.lowercase(java.util.Locale.ROOT)
        if (query.length < 3) return words
        val emojis = catalog.search(query, 12).filter { it.normalizedName == query || query in it.normalizedKeywords }
            .map { it.emoji }.distinct().take(3)
        if (emojis.isEmpty()) return words
        val entries = ArrayList((0 until words.size()).map { words.getInfo(it) })
        entries.addAll(minOf(2, entries.size), emojis.filter { e -> entries.none { it.mWord == e } }.map { info(it, Info.KIND_PREDICTION) })
        return SuggestedWords(entries, words.mRawSuggestions, words.mTypedWordInfo, words.mTypedWordValid,
            words.mWillAutoCorrect, words.mIsObsoleteSuggestions, words.mInputStyle, words.mSequenceNumber)
    }

    override fun preferredEmoji(emoji: String): String? = variantPreferences[emoji]
    override fun emojiVariants(emoji: String): List<String> = catalog.item(emoji)?.let { catalog.variantOptions(it).map { it.emoji } }.orEmpty()

    fun recordEmoji(emoji: String) {
        if (catalog === EmojiDataStore.EMPTY) return
        val item = catalog.item(emoji) ?: return
        val choices = catalog.variantOptions(item)
        val base = choices.firstOrNull()?.emoji ?: return
        variantPreferences = if (base == emoji) variantPreferences - base else variantPreferences + (base to emoji)
        worker.execute { variants.record(base, emoji) }
    }

    private fun info(text: String, kind: Int): Info {
        val entry = Info(preferredEmoji(text) ?: text, "", Info.MAX_SCORE, kind,
            Dictionary.DICTIONARY_USER_TYPED, Info.NOT_AN_INDEX, Info.NOT_A_CONFIDENCE)
        return helium314.keyboard.latin.Suggest.useDefaultEmojiSkinTone(entry)
    }
}
