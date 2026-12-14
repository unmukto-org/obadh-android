package org.unmukto.obadh.app

import android.view.SoundEffectConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import org.unmukto.obadh.R
import org.unmukto.obadh.settings.Haptics
import org.unmukto.obadh.settings.KeyboardPreferences
import org.unmukto.obadh.settings.KeyboardState

internal enum class AppScreen(val title: String) {
    Settings("Obadh settings"), Preferences("Preferences"), Appearance("Theme"), Languages("Languages"), Correction("Corrections & suggestions"),
    Gestures(if (helium314.keyboard.latin.obadh.ObadhSwipeCompatibility.downloadsAllowed()) "Glide typing" else "Gestures"), Clipboard("Clipboard"), Emoji("Emoji"),
    Shortcuts("Text shortcuts"), Voice("Voice typing"), Privacy("Privacy"), About("About"), Advanced("Advanced"), Learn("Learn to type"),
}

/** A Gboard-style category index. Power-user controls are in the overflow menu. */
@Composable
internal fun SettingsScreen(state: KeyboardState, onOpen: (AppScreen) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val closeSearch = { searching = false; query = "" }
    BackHandler(enabled = searching, onBack = closeSearch)
    SettingsScaffold(if (searching) "Search settings" else "Obadh settings",
        onBack = { if (searching) closeSearch() else (context as? android.app.Activity)?.finish() }, actions = {
        if (!searching) IconButton(onClick = { searching = true }) {
            Symbol(helium314.keyboard.latin.R.drawable.obadh_ic_search, "Search settings")
        }
        Box {
            IconButton(onClick = { menu = true }) { Symbol(R.drawable.ic_more_vert, "More options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Advanced settings") }, onClick = {
                    menu = false
                    onOpen(AppScreen.Advanced)
                })
            }
        }
    }) {
        if (searching) {
            SettingsSearchPane(query, { query = it }) { entry ->
                if (entry.screen != null) {
                    SettingHighlight.target = entry.title
                    onOpen(entry.screen)
                } else context.startActivity(android.content.Intent(context, org.unmukto.obadh.media.MediaSettingsActivity::class.java)
                    .putExtra("highlight", entry.title))
            }
            return@SettingsScaffold
        }
        if (!state.ready) {
            PreferenceItem(
                content = { Text(if (!state.enabled) "Enable Obadh" else "Choose Obadh") },
                supportingContent = { Text(if (!state.enabled) "Turn on in Android settings" else "Switch to Obadh") },
                leadingContent = { Symbol(R.drawable.ic_keyboard) },
                onClick = {
                    if (!state.enabled) openKeyboardSettings(context) else showKeyboardPicker(context)
                },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                supportingColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.height(12.dp))
        }
        CategoryRow("Languages", "বাংলা, English (US)", helium314.keyboard.latin.R.drawable.obadh_ic_translate) { onOpen(AppScreen.Languages) }
        CategoryRow("Learn to type", "Writing guide and practice", helium314.keyboard.latin.R.drawable.obadh_ic_book) { onOpen(AppScreen.Learn) }
        CategoryRow("Preferences", null, helium314.keyboard.latin.R.drawable.obadh_ic_tune) { onOpen(AppScreen.Preferences) }
        CategoryRow("Theme", null, helium314.keyboard.latin.R.drawable.obadh_ic_palette) { onOpen(AppScreen.Appearance) }
        CategoryRow("Corrections & suggestions", null, helium314.keyboard.latin.R.drawable.obadh_ic_spellcheck) { onOpen(AppScreen.Correction) }
        CategoryRow(AppScreen.Gestures.title, null, helium314.keyboard.latin.R.drawable.obadh_ic_swipe) { onOpen(AppScreen.Gestures) }
        CategoryRow("Clipboard", null, helium314.keyboard.latin.R.drawable.obadh_ic_content_paste) { onOpen(AppScreen.Clipboard) }
        CategoryRow("Text shortcuts", null, helium314.keyboard.latin.R.drawable.obadh_ic_book) { onOpen(AppScreen.Shortcuts) }
        if (org.unmukto.obadh.BuildConfig.VOICE_TYPING)
            CategoryRow("Voice typing", null, helium314.keyboard.latin.R.drawable.obadh_ic_mic) { onOpen(AppScreen.Voice) }
        CategoryRow("GIFs & stickers", null, helium314.keyboard.latin.R.drawable.obadh_ic_sticker) {
            context.startActivity(android.content.Intent(context,org.unmukto.obadh.media.MediaSettingsActivity::class.java))
        }
        CategoryRow("Emoji", null, helium314.keyboard.latin.R.drawable.obadh_ic_sentiment_satisfied) { onOpen(AppScreen.Emoji) }
        CategoryRow("Privacy", null, helium314.keyboard.latin.R.drawable.obadh_ic_shield) { onOpen(AppScreen.Privacy) }
        CategoryRow("About", "Obadh ${AppBuildInfo.version}", helium314.keyboard.latin.R.drawable.obadh_ic_info) { onOpen(AppScreen.About) }
    }
}

@Composable
private fun SettingsSearchPane(query: String, onQuery: (String) -> Unit, onOpen: (SettingEntry) -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = query, onValueChange = onQuery, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
        placeholder = { Text("Search settings") },
        leadingIcon = { Symbol(helium314.keyboard.latin.R.drawable.obadh_ic_search) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = { onQuery("") }) { Symbol(helium314.keyboard.latin.R.drawable.obadh_ic_close, "Clear search") }
        }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, capitalization = KeyboardCapitalization.None),
    )
    val results = remember(query) { searchSettings(query) }
    when {
        query.isBlank() -> PreferenceNote("Try “vibration” or “clipboard”.")
        results.isEmpty() -> PreferenceNote("No settings match \u201C${query.trim()}\u201D.")
        else -> results.forEach { e ->
            PreferenceItem(
                content = { Text(e.title) },
                supportingContent = { Text("${e.path}\n${e.summary}") },
                onClick = { onOpen(e) },
            )
        }
    }
}

@Composable
fun Symbol(@DrawableRes resource: Int, description: String? = null) {
    Icon(painterResource(resource), description, Modifier.size(24.dp))
}

@Composable
private fun CategoryRow(title: String, summary: String?, @DrawableRes icon: Int, onClick: () -> Unit) {
    PreferenceItem(
        content = { Text(title, fontSize = 20.sp) }, supportingContent = summary?.let { { Text(it) } },
        leadingContent = { Symbol(icon) }, onClick = onClick,
        modifier = Modifier.padding(horizontal = 8.dp), minHeight = 80.dp,
    )
}

@Composable
fun PreferenceHeading(title: String) {
    Text(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

/** One accessible switch target, including the label, summary and full-width touch area. */
@Composable
fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    PreferenceItem(
        content = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        highlightKey = title,
    )
}

@Composable
fun PrefToggle(title: String, subtitle: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    LaunchedEffect(initial) { value = initial }
    ToggleRow(title, value, subtitle) { value = it; onChange(it) }
}

/** Standard single-choice preference dialog, rather than a custom segmented control. */
@Composable
fun ChoiceRow(title: String, options: List<String>, initial: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(initial.coerceIn(options.indices)) }
    LaunchedEffect(initial, options) { selected = initial.coerceIn(options.indices) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    PreferenceItem(
        content = { Text(title) }, supportingContent = { Text(options.getOrNull(selected) ?: options.getOrNull(initial).orEmpty()) },
        onClick = if (enabled) ({ choosing = true }) else null,
        highlightKey = title,
    )
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false }, title = { Text(title) },
            text = {
                Column(Modifier.selectableGroup()) {
                    options.forEachIndexed { index, option ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .selectable(selected = selected == index, role = Role.RadioButton, onClick = {
                                    selected = index
                                    onSelect(index)
                                    choosing = false
                                }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == index, onClick = null)
                            Spacer(Modifier.width(16.dp))
                            Text(option, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun KeyboardOptionsScreen(screen: AppScreen, prefs: KeyboardPreferences, onBack: () -> Unit) {
    val view = LocalView.current
    val preferenceRevision = observePreferences()
    SettingsScaffold(screen.title, onBack) {
        when (screen) {
            AppScreen.Preferences -> {
                PreferenceHeading("Layout")
                PrefToggle("Number row", "Show in both languages", prefs.numberRow) { prefs.numberRow = it }
                PrefToggle("Language switch key", "Show the globe next to the space bar", prefs.languageKey) { prefs.languageKey = it }
                PrefToggle("Emoji switch key", "Show next to the space bar", prefs.emojiKey) { prefs.emojiKey = it }
                ChoiceRow("Keyboard height", listOf("Short", "Default", "Tall"), prefs.keyboardHeight) { prefs.keyboardHeight = it }
                ChoiceRow("Tablet layout", listOf("Automatic", "Full width", "Split"), prefs.tabletLayout) { prefs.tabletLayout = it }
                PreferenceNote("Automatic splits wide tablet layouts. Find one-handed, floating and editing modes in the toolbar.")
                PreferenceHeading("Key press")
                ChoiceRow("Vibration strength", listOf("Off", "Light", "Medium", "Strong"), prefs.hapticStrength) {
                    prefs.hapticStrength = it
                    Haptics.play(view, strength = it)
                }
                PrefToggle("Sound on key press", "Uses Android touch sounds", prefs.keySoundEnabled) {
                    prefs.keySoundEnabled = it
                    if (it) view.playSoundEffect(SoundEffectConstants.CLICK)
                }
                PrefToggle("Pop-up on key press", "Show the letter above your finger", prefs.keyCallout) { prefs.keyCallout = it }
                PrefToggle("Secondary symbols", "Show symbol hints on letter keys", prefs.longPressSymbols) { prefs.longPressSymbols = it }
            }
            AppScreen.Languages -> {
                PreferenceHeading("Your languages")
                PreferenceItem(content = { Text("বাংলা") }, supportingContent = { Text("Obadh phonetic · QWERTY") })
                PreferenceItem(content = { Text("English") }, supportingContent = { Text("English (US) · QWERTY") })
                PreferenceNote("Hold the space bar to choose a language. Switching keeps the current word.")
                PrefToggle("Language switch key", "Show the globe next to the space bar", prefs.languageKey) { prefs.languageKey = it }
                PrefToggle("Swipe to switch language", "Swipe across the space bar", prefs.spaceSwipeLanguage) { prefs.spaceSwipeLanguage = it }
            }
            AppScreen.Correction -> {
                PreferenceHeading("Bangla")
                PrefToggle("Auto-correction", "Apply corrections when you press space", prefs.autoInsertCorrections) { prefs.autoInsertCorrections = it }
                PreferenceNote("Tap the quoted spelling to keep it, or press backspace right after a correction. Known English loanwords use Bangla spelling even with auto-correction off.")
                PreferenceHeading("English")
                PrefToggle("Auto-correction", "Correct English spelling when you press space", prefs.englishAutoCorrection) { prefs.englishAutoCorrection = it }
                PrefToggle("Spelling suggestions", "Use the built-in English dictionary", prefs.englishSpelling) { prefs.englishSpelling = it }
                PrefToggle("Auto-capitalization", "Capitalize the first word of a sentence", prefs.autoCapitalize) { prefs.autoCapitalize = it }
                PreferenceHeading("Personalization")
                PrefToggle("Learn from typing", "Save words on this device. Off in password fields and incognito mode.", prefs.learnWords) { prefs.learnWords = it }
                PreferenceHeading("Punctuation")
                PrefToggle("Double-space full stop", "Insert । in Bangla or a period in English", prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it }
            }
            AppScreen.Gestures -> {
                SwipeTypingPreference()
                PrefToggle("Swipe to switch language", "Swipe across the space bar", prefs.spaceSwipeLanguage) { prefs.spaceSwipeLanguage = it }
                PrefToggle("Gesture cursor control", "Hold and drag the space bar to move the cursor", prefs.spaceTrackpad) { prefs.spaceTrackpad = it }
                PrefToggle("Gesture delete", "Slide left from backspace to select and delete words", prefs.swipeToDelete) { prefs.swipeToDelete = it }
            }
            AppScreen.Emoji -> {
                ChoiceRow("Search language", listOf("English", "বাংলা"), if (prefs.emojiSearchBangla) 1 else 0) { prefs.emojiSearchBangla = it == 1 }
                PreferenceNote("Set the starting language. Swipe the space bar to switch during emoji search.")
            }
            AppScreen.Advanced -> {
                PreferenceHeading("Additional controls")
                PrefToggle("Volume key cursor control", "Use volume buttons to move the cursor while typing", prefs.volumeKeyCursor) { prefs.volumeKeyCursor = it }
                PrefToggle("Cut, copy and paste shortcuts", "Hold X, C or V for Cut, Copy or Paste. Select text with Android or the keyboard toolbar.", prefs.clipboardKeys) { prefs.clipboardKeys = it }
                PrefToggle("Pair brackets and quotes", "Put the cursor between the pair", prefs.autoPairs) { prefs.autoPairs = it }
                PreferenceHeading("Input behavior")
                PrefToggle("Adapt to input fields", "Use English for email and web addresses. Passwords are entered as typed. Android chooses number and phone layouts.", prefs.smartFields) { prefs.smartFields = it }
                PrefToggle("Return key actions", "Show Search, Next or Done when the app requests it", prefs.returnActionKey) { prefs.returnActionKey = it }
                PrefToggle("Space returns to letters", "Leave the symbols page when you press space", prefs.spaceLeavesSymbols) { prefs.spaceLeavesSymbols = it }
            }
            else -> Unit
        }
    }
}

@Composable
fun PreferenceNote(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Material preference row with natural text height, including at accessibility font sizes. */
@Composable
fun PreferenceItem(
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    supportingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    minHeight: Dp = 72.dp,
    highlightKey: String? = null,
) {
    Surface(modifier = modifier.settingHighlight(highlightKey).fillMaxWidth(), color = containerColor, contentColor = contentColor) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingContent != null) {
                leadingContent()
                Spacer(Modifier.width(24.dp))
            }
            Column(Modifier.weight(1f)) {
                ProvideTextStyle(MaterialTheme.typography.bodyLarge, content)
                if (supportingContent != null) {
                    Spacer(Modifier.height(2.dp))
                    CompositionLocalProvider(LocalContentColor provides supportingColor) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium, supportingContent)
                    }
                }
            }
            if (trailingContent != null) {
                Spacer(Modifier.width(16.dp))
                trailingContent()
            }
        }
    }
}

/** A preference can update another row (emoji/globe); re-read the canonical values together. */
@Composable
private fun observePreferences(): Int {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("obadh_prefs", android.content.Context.MODE_PRIVATE) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return revision
}
