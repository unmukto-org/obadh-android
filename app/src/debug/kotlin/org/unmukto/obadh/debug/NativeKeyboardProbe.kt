package org.unmukto.obadh.debug

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.view.inputmethod.InputMethodManager
import helium314.keyboard.event.Event
import helium314.keyboard.latin.utils.SubtypeSettings
import org.unmukto.obadh.keyboard.NativeObadhFeatures
import org.unmukto.obadh.settings.NativePreferences

/** Real framework editor + native IME commands, excluded from release. No fake InputConnection. */
class NativeKeyboardProbeActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val field = object : EditText(this) {
            override fun onCreateInputConnection(info: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
                val connection=super.onCreateInputConnection(info) ?: return null
                val mode=intent.getStringExtra("field")
                if(mode !in listOf("sticker","media","reject_media","gif_only","webp_only")) return connection
                info.contentMimeTypes=when(mode) {
                    "gif_only" -> arrayOf("image/gif")
                    "webp_only" -> arrayOf("image/webp")
                    "sticker" -> arrayOf("image/png")
                    else -> arrayOf("image/gif","image/webp")
                }
                return object : android.view.inputmethod.InputConnectionWrapper(connection,false) {
                    override fun commitContent(content: android.view.inputmethod.InputContentInfo,flags: Int,options: Bundle?): Boolean {
                        if(mode=="reject_media") { android.util.Log.i("ObadhMediaReceipt","rejected");return false }
                        return runCatching {
                            content.requestPermission()
                            val bytes=contentResolver.openInputStream(content.contentUri)!!.use { it.readBytes() }
                            val mime=contentResolver.getType(content.contentUri)!!
                            val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
                            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
                            val file=org.unmukto.obadh.media.MediaFile("https://static.klipy.com/probe",mime,bounds.outWidth,bounds.outHeight,bytes.size)
                            check(content.description.hasMimeType(mime) && org.unmukto.obadh.media.MediaSafety.valid(bytes,file))
                            android.util.Log.i("ObadhMediaReceipt",org.json.JSONObject().put("bytes",bytes.size).put("mime",mime).put("flags",flags).put("uri",content.contentUri.toString()).put("hash",org.unmukto.obadh.media.MediaSafety.digest(bytes)).toString())
                            content.releasePermission();true
                        }.getOrElse { android.util.Log.e("ObadhMediaReceipt","failed",it);false }
                    }
                }
            }
        }.apply {
            id = android.R.id.edit
            inputType = when (intent.getStringExtra("field")) {
                "password" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                "email" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                // As Chrome's address bar, which is also its search box, describes itself.
                "address_bar" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                "number" -> InputType.TYPE_CLASS_NUMBER
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            }
            setText(intent.getStringExtra("initial").orEmpty())
            setSelection(text.length)
            setSingleLine(intent.getStringExtra("field") in listOf("email", "password", "number", "search"))
            if (intent.getStringExtra("field") == "search") imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, _ -> android.util.Log.i("ObadhEditorAction", action.toString()); true }
            hint = "Native integration test"
            textSize = 24f
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 96, 24, 24)
            addView(field, LinearLayout.LayoutParams(-1, 420))
        })
        field.requestFocus()
        field.postDelayed({ getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }, 200)
    }
}

class NativeKeyboardProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ime = NativeObadhFeatures.activeIme ?: return
        if (ime.currentInputEditorInfo == null) return
        val handler = Handler(Looper.getMainLooper())
        when (intent.getStringExtra("command")) {
            "skip_space_prefetch" -> NativeObadhFeatures.debugSkipSpacePrefetch = intent.getBooleanExtra("skip", false)
            "engine_release_probe" -> {
                val expectedVersion = intent.getStringExtra("version")
                Thread({
                    val result = runCatching {
                        val version = org.unmukto.obadh.engine.EngineInfo.version()
                        check(version == expectedVersion) { "Expected $expectedVersion, installed $version" }
                        check(org.unmukto.obadh.engine.EngineInfo.abiVersion() == org.unmukto.obadh.engine.EngineInfo.ABI_VERSION) { "Unexpected C ABI" }
                        val opened = org.unmukto.obadh.engine.ObadhModel.open(org.unmukto.obadh.settings.ModelInstaller.ensureInstalled(context))
                        check(opened is org.unmukto.obadh.engine.ObadhModel.Opened.Ready) { "Model unavailable: $opened" }
                        opened.model.use { model ->
                            check(model.parts.complete) { "Model parts missing: ${model.parts}" }
                            learnedChannelReport(model)
                                .put("model_fingerprint", model.fingerprint.toULong().toString())
                                .put("parts", model.parts.mask)
                        }.put("version", version).put("abi", org.unmukto.obadh.engine.EngineInfo.abiVersion())
                    }.getOrElse { org.json.JSONObject().put("error", it.toString()) }
                    android.util.Log.i("ObadhEngineReleaseProbe", result.toString())
                }, "Obadh engine release check").start()
            }
            "gesture_dictionary" -> {
                Thread({
                    val directory=java.io.File(context.filesDir,"ObadhGesture")
                    val file=directory.listFiles()?.firstOrNull { it.extension=="dict" } ?: return@Thread
                    val dictionary=helium314.keyboard.latin.dictionary.ReadOnlyBinaryDictionary(file.absolutePath,0,file.length(),false,java.util.Locale.US,"main")
                    try {
                        val result=org.json.JSONObject().put("valid",dictionary.isValidDictionary)
                        for(word in listOf("ami","tumi","bhalo","valo","kemon"))result.put(word,org.json.JSONObject().put("frequency",dictionary.getFrequency(word)).put("targets",org.json.JSONArray(dictionary.getWordProperty(word,false)?.mShortcutTargets?.map { it.mWord }.orEmpty())))
                        android.util.Log.i("ObadhGestureProbe",result.toString())
                    } finally { dictionary.close() }
                },"Obadh gesture check").start()
            }
            "toolbar_coordinates" -> {
                val main=helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().mainKeyboardView ?: return
                val root=main.rootView
                val strip=root.findViewById<helium314.keyboard.latin.suggestions.SuggestionStripView>(helium314.keyboard.latin.R.id.suggestion_strip_view) ?: return
                android.util.Log.i("ObadhProbeToolbar",strip.obadhToolbarCoordinatesForTests().toString())
            }
            "coordinates" -> {
                val codes = intent.getStringExtra("codes")?.split(',')?.map(String::toInt)?.toIntArray()
                    ?: intent.getStringExtra("text").orEmpty().codePoints().toArray()
                val main=helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().mainKeyboardView
                val view=if(intent.getStringExtra("surface")=="emoji") main.rootView.findViewById<helium314.keyboard.keyboard.MainKeyboardView>(helium314.keyboard.latin.R.id.bottom_row_keyboard) else main
                val coordinates = requireNotNull(view.keyboard).getCoordinates(codes)
                val origin = IntArray(2)
                view.getLocationOnScreen(origin)
                android.util.Log.i("ObadhProbeCoordinates", org.json.JSONObject()
                    .put("codes", org.json.JSONArray(codes.toList()))
                    .put("coordinates", org.json.JSONArray(coordinates.toList()))
                    .put("origin", org.json.JSONArray(origin.toList())).toString())
            }
            "personalization_probe" -> {
                // A store of its own on the keyboard's model: the user's learning is never touched.
                Thread({
                    val result = runCatching {
                        // Right after an install the keyboard may still be copying and opening its models.
                        val deadline = android.os.SystemClock.elapsedRealtime() + 20_000
                        while (NativeObadhFeatures.model == null && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
                        val model = checkNotNull(NativeObadhFeatures.model) { "Model not open" }
                        val personal = org.unmukto.obadh.engine.ObadhPersonal()
                        val session = org.unmukto.obadh.engine.ObadhSession(model, personal)
                        val plain = org.unmukto.obadh.engine.ObadhSession(model, null)
                        try {
                            val now = System.currentTimeMillis() / 1000
                            val context = "আমার "
                            val name = "অবাধনামোপরীক্ষা"
                            fun offered(s: org.unmukto.obadh.engine.ObadhSession) = s.nextWords(context, 6, now).map { it.text }
                            check(name !in offered(session)) { "Offered before learning" }
                            val receipts = (1..8).map { personal.learn(model, context, name, org.unmukto.obadh.engine.ObadhPersonal.Event.TYPED, now).receipt }
                            check(receipts.all { it != 0L }) { "Nothing learned" }
                            check(name in offered(session)) { "Learned word not offered" }
                            check(name !in offered(plain)) { "Learning reached a session without the store" }
                            val bytes = personal.export()
                            val generation = personal.generation
                            personal.clear(generation + 1)
                            check(name !in offered(session)) { "Clear kept the word" }
                            check(personal.import(bytes, generation + 1, now) == org.unmukto.obadh.engine.ObadhStatus.OK)
                            check(name !in offered(session)) { "A snapshot from before the clear came back" }
                            check(personal.import(bytes, generation, now) == org.unmukto.obadh.engine.ObadhStatus.OK)
                            check(name in offered(session)) { "Export and import lost the word" }
                            org.json.JSONObject().put("personal_predictions_work", true).put("plain_session_excludes_personal", true)
                                .put("clear_works", true).put("clear_marker_holds", true).put("export_import_works", true)
                        } finally {
                            plain.close(); session.close(); personal.close()
                        }
                    }.getOrElse { org.json.JSONObject().put("error", it.toString()) }
                    android.util.Log.i("ObadhPersonalizationProbe", result.toString())
                }, "Obadh personal store check").start()
            }
            "language" -> {
                val locale = intent.getStringExtra("language") ?: "bn"
                SubtypeSettings.getEnabledSubtypes().firstOrNull { it.languageTag.startsWith(locale) || it.locale.startsWith(locale) }
                    ?.let { ime.onCurrentInputMethodSubtypeChanged(it) }
            }
            "configure" -> {
                val values = NativePreferences.snapshot(context)
                intent.extras?.keySet()?.filter { (it.startsWith("obadh.") || it.startsWith("native.")) }?.forEach { key ->
                    val value = intent.extras?.get(key)
                    when (value) { is Boolean -> values.putBoolean(key, value); is String -> values.putString(key, value) }
                }
                intent.extras?.keySet()?.filter { it.startsWith("native.") }?.forEach { key ->
                    val target = key.removePrefix("native.")
                    @Suppress("DEPRECATION")
                    when (val value = intent.extras?.get(key)) {
                        is Boolean -> values.putBoolean(target, value)
                        is String -> values.putString(target, value)
                    }
                }
                NativePreferences.apply(context, values)
            }
            "inspect" -> {
                val words = ime.obadhSuggestionsForTests
                val settings = helium314.keyboard.latin.settings.Settings.getValues()
                val controls = org.json.JSONObject()
                    .put("locale", settings.mLocale.language)
                    .put("gesture", settings.mGestureInputEnabled)
                    .put("bangla_gesture", NativeObadhFeatures.banglaGestureAllowed(settings))
                    .put("emoji_panel", helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().isShowingEmojiPalettes)
                    .put("clipboard_panel", helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().isShowingClipboardHistory)
                    .put("night", ime.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    .put("smallest_width", ime.resources.configuration.smallestScreenWidthDp)
                    .put("split", settings.mIsSplitKeyboardEnabled)
                    .put("floating", settings.mIsFloatingKeyboard)
                    .put("one_handed", settings.mOneHandedModeEnabled)
                    .put("theme_background", settings.mColors.get(helium314.keyboard.latin.common.ColorType.MAIN_BACKGROUND))
                    .put("theme_keys", settings.mColors.get(helium314.keyboard.latin.common.ColorType.KEY_BACKGROUND))
                    .put("borders", settings.mColors.hasKeyBorders)
                    .put("incognito", settings.mIncognitoModeEnabled)
                    .put("learning", settings.mUsePersonalizedDicts)
                    .put("suggestions", settings.mSuggestionsEnabled)
                    .put("autocorrect", settings.mAutoCorrectEnabled)
                    .put("preview", settings.mKeyPreviewPopupOn)
                    .put("hints", settings.mShowsHints)
                    .put("sound", settings.mSoundOn)
                    .put("vibration", settings.mVibrateOn)
                    .put("double_space", settings.mUseDoubleSpacePeriod)
                    .put("delete_swipe", settings.mDeleteSwipeEnabled)
                    .put("space_horizontal", settings.mSpaceSwipeHorizontal.name)
                    .put("space_vertical", settings.mSpaceSwipeVertical.name)
                    .put("clipboard", settings.mClipboardHistoryEnabled)
                val json = org.json.JSONObject().put("auto", words.mWillAutoCorrect)
                    .put("models", NativeObadhFeatures.model != null)
                    .put("synced", NativeObadhFeatures.lastSynced ?: org.json.JSONObject.NULL)
                    .put("ranked", NativeObadhFeatures.lastRanked ?: org.json.JSONObject.NULL)
                    .put("commit_context", NativeObadhFeatures.lastCommitContext ?: org.json.JSONObject.NULL)
                    .put("context_reads", helium314.keyboard.latin.obadh.ObadhContext.reads)
                    .put("timings", org.json.JSONObject()
                        .put("open_ms", NativeObadhFeatures.Timings.openMillis)
                        .put("install_ms", org.unmukto.obadh.settings.ModelInstaller.lastInstallMillis ?: -1)
                        .put("parts", NativeObadhFeatures.Timings.parts.mask))
                    .put("editor", ime.currentInputConnection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString().orEmpty())
                    .put("controls", controls)
                    .put("labels", org.json.JSONArray((0 until words.size()).map { words.getLabel(it) }))
                    .put("clips", helium314.keyboard.latin.database.ClipboardDao.getInstance(context)?.count() ?: -1)
                    .put("clip_hashes", org.json.JSONArray(helium314.keyboard.latin.database.ClipboardDao.getInstance(context)?.getAll().orEmpty().map { clip ->
                        java.security.MessageDigest.getInstance("SHA-256").digest(clip.text.orEmpty().toByteArray()).joinToString("") { "%02x".format(it) }
                    }))
                    .put("words", org.json.JSONArray((0 until words.size()).map { words.getWord(it) }))
                    .put("emojis", org.json.JSONArray((0 until words.size()).filter { words.getInfo(it).isEmoji }.map { words.getWord(it) }))
                android.util.Log.i("ObadhProbeState", json.toString())
            }
            // Voice typing: drive the session and read its state. "audio" names a WAV in
            // filesDir/voice-test to dictate from in place of the microphone; "mic" restores it.
            "voice" -> {
                intent.getStringExtra("audio")?.let { name ->
                    org.unmukto.obadh.voice.VoiceTyping.captureFactory = if (name == "mic") { c -> org.unmukto.obadh.voice.MicrophoneCapture(c) }
                        else { c -> VoiceFileCapture(java.io.File(java.io.File(c.filesDir, "voice-test"), name)) }
                }
                when (intent.getStringExtra("action")) {
                    "press" -> org.unmukto.obadh.voice.VoiceTyping.pressed()
                    "cancel" -> org.unmukto.obadh.voice.VoiceTyping.cancelled()
                }
                val voice = org.unmukto.obadh.voice.VoiceTyping
                val status = helium314.keyboard.latin.obadh.ObadhVoiceUi.status
                val memory = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
                android.util.Log.i("ObadhProbeVoice", org.json.JSONObject()
                    .put("phase", voice.phase.name).put("label", status?.label ?: "").put("active", status?.active == true)
                    .put("available", voice.available)
                    .put("model", org.unmukto.obadh.voice.VoiceModelStore(context.filesDir).installed)
                    .put("permission", context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    .put("load_seconds", voice.lastMetrics.loadSeconds).put("first_text_ms", voice.lastMetrics.firstTextMs)
                    .put("finish_ms", voice.lastMetrics.finishMs).put("audio_seconds", voice.lastMetrics.audioSeconds)
                    .put("rtf", voice.lastMetrics.realTimeFactor)
                    .put("pss_kb", memory.totalPss).put("native_heap_kb", android.os.Debug.getNativeHeapAllocatedSize() / 1024).toString())
            }
            // Test isolation: forget everything learned, as the settings app's clear does.
            "reset_learning" -> {
                org.unmukto.obadh.settings.PersonalFiles(context.filesDir).raiseMarker()
                NativeObadhFeatures.clearLearned { android.util.Log.i("ObadhProbe", "reset_learning $it") }
            }
            // The restart that loads swipe typing (KeyboardReloadReceiver): learning waiting to be saved is kept.
            "restart" -> NativeObadhFeatures.restartProcess()
            "pick" -> {
                val words = ime.obadhSuggestionsForTests
                val index = intent.getIntExtra("index", 0)
                if (index in 0 until words.size()) ime.pickSuggestionManually(words.getInfo(index))
            }
            "clipboard" -> {
                val clip = android.content.ClipData.newPlainText("Integration test", intent.getStringExtra("text").orEmpty())
                if (intent.getBooleanExtra("sensitive", false)) clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
                context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
            }
            "selection" -> {
                val start = intent.getIntExtra("position", 0)
                ime.currentInputConnection?.setSelection(start, start)
            }
            "emoji" -> {
                val results = NativeObadhFeatures.emojiSearch(intent.getStringExtra("query").orEmpty())
                android.util.Log.i("ObadhProbeEmoji", org.json.JSONArray(results).toString())
            }
            "touch" -> {
                // Replays timed, possibly overlapping, pointers as real MotionEvents on the key view:
                // "ms,action,pointer,x,y;..." with action d/m/u/c and key-view coordinates. When it is
                // done, ObadhProbeTouchTimes logs how long the main thread took over each event, in
                // microseconds (scripts/measure-commit-latency.py).
                val view = helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().mainKeyboardView ?: return
                val steps = intent.getStringExtra("script").orEmpty().split(';').filter(String::isNotBlank).map { it.trim().split(',') }
                val pending = goAsync()
                val pointers = LinkedHashMap<Int, FloatArray>()
                val start = android.os.SystemClock.uptimeMillis() + 50
                var downTime = start
                val micros = LongArray(steps.size)
                fun play(index: Int) {
                    if (index == steps.size) {
                        android.util.Log.i("ObadhProbeTouchTimes", org.json.JSONObject().put("tag", intent.getStringExtra("tag").orEmpty())
                            .put("micros", org.json.JSONArray(micros.toList())).toString())
                        android.util.Log.i("ObadhProbeTouch", "done ${intent.getStringExtra("tag").orEmpty()}")
                        pending.finish()
                        return
                    }
                    val (_, kind, pointer, x, y) = steps[index]
                    val id = pointer.toInt()
                    val now = android.os.SystemClock.uptimeMillis()
                    if (kind == "d" && pointers.isEmpty()) downTime = now
                    pointers[id] = floatArrayOf(x.toFloat(), y.toFloat())
                    val ids = pointers.keys.toList()
                    val position = ids.indexOf(id)
                    val action = when (kind) {
                        "d" -> if (ids.size == 1) android.view.MotionEvent.ACTION_DOWN
                            else android.view.MotionEvent.ACTION_POINTER_DOWN or (position shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                        "u" -> if (ids.size == 1) android.view.MotionEvent.ACTION_UP
                            else android.view.MotionEvent.ACTION_POINTER_UP or (position shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                        "c" -> android.view.MotionEvent.ACTION_CANCEL
                        else -> android.view.MotionEvent.ACTION_MOVE
                    }
                    val properties = ids.map { android.view.MotionEvent.PointerProperties().apply { this.id = it; toolType = android.view.MotionEvent.TOOL_TYPE_FINGER } }
                    val coordinates = ids.map { android.view.MotionEvent.PointerCoords().apply { this.x = pointers.getValue(it)[0]; this.y = pointers.getValue(it)[1]; pressure = 1f; size = 1f } }
                    val event = android.view.MotionEvent.obtain(downTime, now, action, ids.size, properties.toTypedArray(), coordinates.toTypedArray(),
                        0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
                    val dispatched = System.nanoTime()
                    view.dispatchTouchEvent(event)
                    micros[index] = (System.nanoTime() - dispatched) / 1000
                    event.recycle()
                    if (kind == "u") pointers.remove(id)
                    if (kind == "c") pointers.clear()
                    if (index + 1 < steps.size) handler.postAtTime({ play(index + 1) }, start + steps[index + 1][0].toLong())
                    else handler.post { play(index + 1) }
                }
                if (steps.isEmpty()) pending.finish() else handler.postAtTime({ play(0) }, start + steps[0][0].toLong())
            }
            "key" -> ime.onEvent(Event.createSoftwareKeypressEvent(intent.getIntExtra("code", 0), 0, -1, -1, false))
            "type" -> {
                val text = intent.getStringExtra("text").orEmpty()
                val interval = intent.getLongExtra("interval", 70)
                val pending = goAsync()
                val durations = mutableListOf<Long>()
                fun type(index: Int) {
                    if (index == text.length) {
                        durations.sort()
                        if (durations.isNotEmpty()) android.util.Log.i("ObadhProbe", "${durations.size} editor events p50=${durations[durations.size/2]}us p95=${durations[(durations.size*95/100).coerceAtMost(durations.lastIndex)]}us max=${durations.last()}us models=${NativeObadhFeatures.model != null}")
                        pending.finish()
                        return
                    }
                    val started = System.nanoTime()
                    ime.onEvent(Event.createSoftwareKeypressEvent(text[index].code, 0, -1, -1, false))
                    durations += (System.nanoTime() - started) / 1000
                    handler.postDelayed({ type(index + 1) }, interval)
                }
                type(0)
            }
        }
    }
}

/**
 * Real-engine checks against the installed models: casual spellings the learned channel
 * (source 12) fixes, common words it must never override, and deliberate spellings it must
 * never reach. The gate reads the generator's own order, as the keyboard does.
 */
private fun learnedChannelReport(model: org.unmukto.obadh.engine.ObadhModel): org.json.JSONObject {
    val source = org.unmukto.obadh.engine.DetailedCorrection.Source.TRANSLITERATION
    fun describe(list: List<org.unmukto.obadh.engine.DetailedCorrection>) =
        org.json.JSONArray(list.map { "${it.text}/${it.source}/${it.confidence ?: "-"}" })
    val corrected = org.json.JSONObject()
    for (roman in listOf("valo", "plz", "jonno", "bondu", "banhla", "manus")) {
        val baseline = org.unmukto.obadh.engine.ObadhKeys.literal(roman)
        val detailed = model.detailed(roman, 8)
        val top = detailed.firstOrNull { it.text != baseline }
        corrected.put(roman, org.json.JSONObject()
            .put("top", top?.text.orEmpty())
            .put("source", top?.source ?: -1)
            .put("fires", top != null && org.unmukto.obadh.engine.AutoInsertGate.shouldAutoInsert(model.frequency(baseline), top, false))
            .put("candidates", describe(detailed)))
    }
    val common = org.json.JSONObject()
    for (roman in listOf("amar", "tumi", "kemon", "bangla", "korchi", "ami")) {
        val baseline = org.unmukto.obadh.engine.ObadhKeys.literal(roman)
        val frequency = model.frequency(baseline)
        val overriding = model.detailed(roman, 5).filter {
            it.text != baseline && org.unmukto.obadh.engine.AutoInsertGate.shouldAutoInsert(frequency, it, false)
        }
        common.put(roman, org.json.JSONObject().put("baseline_frequency", frequency).put("overriding", describe(overriding)))
    }
    val deliberate = org.json.JSONObject()
    for (roman in listOf("TrYak", "kSh", "praNer", "12", ",")) {
        deliberate.put(roman, describe(model.detailed(roman, 8).filter { it.source == source }))
    }
    return org.json.JSONObject().put("corrected", corrected).put("common", common).put("deliberate", deliberate)
}
