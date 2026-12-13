package org.unmukto.obadh.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.unmukto.obadh.R
import org.unmukto.obadh.settings.KeyboardDataCommands
import org.unmukto.obadh.settings.KeyboardPreferences

/** Shared Android toolbar, safe insets, scroll state and readable tablet width. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    contentMaxWidth: Dp = 720.dp,
    contentBehindNavigationBar: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    Scaffold(
        modifier = Modifier.semantics { paneTitle = title }.imePadding().nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = safeInsets,
        topBar = {
            LargeTopAppBar(
                title = { Text(title, Modifier.padding(start = if (scrollBehavior.state.collapsedFraction < .5f) 8.dp else 0.dp).offset(y = 10.dp * (1f - scrollBehavior.state.collapsedFraction))) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) {
                        Symbol(R.drawable.ic_arrow_back, "Back")
                    }
                },
                actions = actions,
                scrollBehavior = scrollBehavior,
                expandedHeight = 152.dp,
                windowInsets = safeInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                colors = TopAppBarDefaults.largeTopAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surface, titleContentColor = MaterialTheme.colorScheme.onSurface, navigationIconContentColor = MaterialTheme.colorScheme.onSurface, actionIconContentColor = MaterialTheme.colorScheme.onSurface),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { insets ->
        val direction = LocalLayoutDirection.current
        val bodyInsets = if (contentBehindNavigationBar) PaddingValues(
            start = insets.calculateStartPadding(direction), top = insets.calculateTopPadding(),
            end = insets.calculateEndPadding(direction),
        ) else insets
        Box(Modifier.fillMaxSize().padding(bodyInsets).consumeWindowInsets(insets), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(bottom = 24.dp + if (contentBehindNavigationBar) insets.calculateBottomPadding() else 0.dp),
                content = content,
            )
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var details by rememberSaveable { mutableStateOf(false) }
    var engineLicenses by rememberSaveable { mutableStateOf(false) }
    var voiceLicenses by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    SettingsScaffold("About", onBack, snackbar = snackbar) {
        Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.brand_icon), null, Modifier.size(64.dp))
            Spacer(Modifier.width(20.dp))
            Column {
                Text("Obadh", style = MaterialTheme.typography.headlineSmall)
                Text("Bangla keyboard", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        PreferenceItem(content = { Text("Version") }, supportingContent = { Text(AppBuildInfo.version) })
        PreferenceItem(content = { Text("Made by Unmukto") }, supportingContent = { Text("Obadh brings fast Bangla phonetic typing, corrections, suggestions and personal vocabulary to Android.") })
        PreferenceItem(content = { Text("Obadh Engine") }, supportingContent = { Text("Our Bangla language engine powers transliteration, autocorrect, suggestions and Bangla emoji search, on your device. Tap for licenses.") }, onClick = { engineLicenses = true })
        PreferenceHeading("Open-source acknowledgments")
        PreferenceItem(content = { Text("Android keyboard foundation") }, supportingContent = { Text("HeliBoard / AOSP (GPLv3), adapted for Obadh's unified Bangla and English keyboard.") })
        PreferenceNote("Optional swipe typing uses a separately downloaded Google decoder. Obadh supplies its own Bangla phonetic vocabulary. The decoder is not part of the open-source app.")
        PreferenceItem(content = { Text("Voice typing") }, supportingContent = { Text("sherpa-onnx and ONNX Runtime recognize speech on your device with the vosk-model-small-streaming-bn model by Alpha Cephei (Apache-2.0), quantized by Obadh. Tap for licenses.") }, onClick = { voiceLicenses = true })
        PreferenceItem(
            content = { Text("Build details") },
            supportingContent = { Text(if (details) "Tap to hide" else "Technical information for support") },
            onClick = { details = !details },
            highlightKey = "Build details",
        )
        PreferenceHeading("Online media")
        // The credit, KLIPY's terms and its privacy policy live on the GIFs & stickers page.
        PreferenceItem(content={ Text("KLIPY") },supportingContent={ Text("Provides the optional GIFs and stickers. ${org.unmukto.obadh.media.MEDIA_INDEPENDENCE}") },onClick={
            context.startActivity(android.content.Intent(context,org.unmukto.obadh.media.MediaSettingsActivity::class.java))
        })
        if (details) {
            ValueRow("Engine", AppBuildInfo.engineVersion)
            ValueRow("Build", AppBuildInfo.build)
            ValueRow("Revision", AppBuildInfo.gitRevision.ifEmpty { "Unavailable" })
            ValueRow("Built", AppBuildInfo.buildTime.ifEmpty { "Unavailable" })
            TextButton(onClick = {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Obadh build", AppBuildInfo.summary))
                scope.launch { snackbar.showSnackbar("Build details copied") }
            }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Copy build details") }
        }
    }
    if (voiceLicenses) {
        // Long (ONNX Runtime's notices alone are 325 KB), so paragraphs are laid out lazily.
        val paragraphs = remember(context) {
            listOf("voice-typing.txt", "onnxruntime-third-party-notices.txt").flatMap { name ->
                context.assets.open("licenses/$name").bufferedReader().use { it.readText() }.split("\n\n")
            }
        }
        AlertDialog(onDismissRequest = { voiceLicenses = false }, title = { Text("Voice typing licenses") },
            text = {
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(paragraphs.size) { Text(paragraphs[it], Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { voiceLicenses = false }) { Text("Close") } })
    }
    if (engineLicenses) {
        val notices = remember(context) {
            fun license(name: String) = context.assets.open("licenses/$name").bufferedReader().use { it.readText() }
            "Obadh Engine (MIT)\n\n" + license("obadh-engine.txt") +
                "\n\nEmoticon mappings: wooorm/emoticon 4.1.0 (MIT)\n\n" + license("emoticons.txt") +
                "\n\nTransliteration model training data (CC BY 4.0, CC0 1.0, MIT)\n\n" +
                "The transliteration model was trained by Obadh on AI4Bharat Aksharantar " +
                "(https://huggingface.co/datasets/ai4bharat/Aksharantar; ben, CC BY 4.0 manual data, CC0 mined data; " +
                "rows sourced from Dakshina excluded) and BanglaTLit (MIT, Copyright (c) 2024 Aplycaebous). " +
                "Changes: word pairs aligned and counted into a graphone model." +
                "\n\nobadh-lm (MIT)\n\n" +
                "Obadh Engine (MIT) uses obadh-lm (MIT) to rank Bangla corrections and suggest the next word. " +
                "Obadh trained it on private Bangla literature, news articles whose licence is unrecorded, " +
                "Bangla Wikipedia (CC BY-SA 4.0), BanglaTLit (MIT), Bengali YouTube drama comments (CC BY 4.0) " +
                "and Tatoeba sentences (CC BY 2.0 FR). See the model card for sources and credits " +
                "(https://huggingface.co/unmukto/obadh-lm).\n\n" + license("obadh-lm.txt") +
                "\n\nCorrection ranker training data\n\n" +
                "ranker.obrank was trained by Obadh on romanized Bangla from BanglaTLit (MIT, Copyright (c) 2024 Aplycaebous) " +
                "and the Dakshina dataset’s romanized Wikipedia sentences (CC BY-SA 4.0, Roark et al., 2020). No text is included." +
                "\n\nSuggestion safety list (MIT, Apache-2.0, CC BY 4.0, CC0 1.0)\n\n" +
                "Words never offered as suggestions, built into the engine " +
                "(https://github.com/unmukto-org/obadh_engine/tree/main/data/safety). Derived in part from the " +
                "Bengali Hate Speech Dataset (Md. Rezaul Karim et al., MIT), the Vulgar Lexicon of Chittagonian " +
                "Dialect of Bangla (T. Mahmud, M. Ptaszynski, F. Masui, Apache-2.0), deshi-slang (amirulsizan, " +
                "CC BY 4.0), ToxLex_bn (Mamun Or Rashid, CC BY 4.0, doi:10.17632/9pz8ssmc49.2) and Bengali " +
                "Abusive Language Based on Feminism (Rahman, Hosen, Sajid, Sifat, CC0). Changes: extracted, " +
                "normalized, filtered by hand, tiered and inflected." +
                "\n\nBanglaTLit (MIT)\n\n" + license("banglatlit.txt") +
                "\n\nBengali Hate Speech Dataset (MIT)\n\n" + license("bengali-hate-speech.txt") +
                "\n\nVulgar Lexicon of Chittagonian Dialect of Bangla (Apache-2.0)\n\n" + license("apache-2.0.txt") +
                "\n\nCreative Commons Attribution 4.0 International (Aksharantar, Bengali YouTube drama comments, deshi-slang, ToxLex_bn)\n\n" + license("cc-by-4.0.txt") +
                "\n\nCreative Commons Attribution-ShareAlike 4.0 International (Bangla Wikipedia, Dakshina)\n\n" + license("cc-by-sa-4.0.txt") +
                "\n\nCreative Commons Attribution 2.0 France (Tatoeba)\n\n" + license("cc-by-2.0-fr.txt") +
                "\n\nCC0 1.0 Universal (Aksharantar mined data, Bengali Abusive Language Based on Feminism)\n\n" + license("cc0-1.0.txt")
        }
        AlertDialog(onDismissRequest = { engineLicenses = false }, title = { Text("Engine licenses") },
            text = { Text(notices, Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { engineLicenses = false }) { Text("Close") } })
    }
}

@Composable
private fun ValueRow(title: String, value: String) {
    PreferenceItem(content = { Text(title) }, supportingContent = { Text(value) })
}

/** The policy Google Play links to; the store listing and this screen must name the same page. */
const val PRIVACY_POLICY_URL = "https://obadh.unmukto.org/privacy/"

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var confirming by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    SettingsScaffold("Privacy", onBack, snackbar = snackbar) {
        PreferenceHeading("On-device processing")
        PreferenceNote("Transliteration, autocorrect, suggestions and emoji search work on your device. Ordinary typing, surrounding editor text and clipboard data are never sent to KLIPY. Optional online GIF/sticker searches and accepted shares go to KLIPY only after you enable the feature, using a random identifier for this installation. Online media is unavailable in password and incognito fields. Voice typing uses the microphone only while you dictate and recognizes speech on your device: audio is never stored or sent. Its speech model is downloaded once, when you ask for it." +
            if (helium314.keyboard.latin.obadh.ObadhSwipeCompatibility.downloadsAllowed()) " Swipe-typing downloads use the network only when requested." else "")
        PreferenceHeading("Stored data")
        PreferenceNote("Obadh stores learned words, recent emoji, text shortcuts, clipboard history and an optional resized keyboard photo in private storage. GIF/sticker recents retain references and a bounded thumbnail cache; original animations are fetched for each send and are never written to disk. Clear local media recents from GIFs & stickers settings. Clipboard collection excludes password fields, incognito mode and items marked sensitive.")
        PreferenceHeading("Keyboard access")
        PreferenceNote("Android warns that any keyboard can read what you type. Obadh uses this access to enter and correct text, with all processing on your device.")
        PreferenceItem(
            content = { Text("Privacy policy") },
            supportingContent = { Text("obadh.unmukto.org/privacy") },
            onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(PRIVACY_POLICY_URL))) },
            highlightKey = "Privacy policy",
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        PreferenceItem(
            content = { Text("Delete learned words", color = MaterialTheme.colorScheme.error) },
            supportingContent = { Text("Reset personal suggestions. Built-in suggestions stay available.") },
            onClick = { confirming = true },
            highlightKey = "Delete learned words",
        )
    }
    if (confirming) {
        ConfirmDeletion("Delete learned words?", "Your personal typing history will be removed. This can't be undone.",
            onDismiss = { confirming = false }, onConfirm = {
                confirming = false
                scope.launch {
                    val done = KeyboardDataCommands.clear(context, clipboard = false)
                    snackbar.showSnackbar(if (done) "Learned words deleted" else "Couldn't clear learned words. Try again.")
                }
            })
    }
}

@Composable
fun ClipboardScreen(prefs: KeyboardPreferences, onBack: () -> Unit) {
    val context = LocalContext.current
    var confirming by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    SettingsScaffold("Clipboard", onBack, snackbar = snackbar) {
        PrefToggle("Clipboard history", "Keep copied text in the keyboard's clipboard panel", prefs.clipboardHistoryEnabled) { prefs.clipboardHistoryEnabled = it }
        PreferenceNote("Saved items stay on this device. Turning history off stops collection; use Delete clipboard history to remove existing items.")
        PreferenceItem(
            content = { Text("Delete clipboard history", color = MaterialTheme.colorScheme.error) },
            supportingContent = { Text("Remove all items stored by Obadh") },
            onClick = { confirming = true },
            highlightKey = "Delete clipboard history",
        )
    }
    if (confirming) {
        ConfirmDeletion("Delete clipboard history?", "All clipboard items stored by Obadh will be removed. This can't be undone.",
            onDismiss = { confirming = false }, onConfirm = {
                confirming = false
                scope.launch {
                    val done = KeyboardDataCommands.clear(context, clipboard = true)
                    snackbar.showSnackbar(if (done) "Clipboard history deleted" else "Couldn't delete clipboard history. Try again.")
                }
            })
    }
}

@Composable
fun ConfirmDeletion(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
