package org.unmukto.obadh.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.unmukto.obadh.voice.VoiceModel
import org.unmukto.obadh.voice.VoiceModelDownloads
import org.unmukto.obadh.voice.VoiceModelPhase
import org.unmukto.obadh.voice.VoiceModelStatus

private fun megabytes(bytes: Long) = "%.1f MB".format(bytes / 1_000_000.0)

/** Everything voice typing needs before the keyboard's microphone works: the model and the permission. */
@Composable
fun VoiceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val downloads = remember(app) { VoiceModelDownloads(app) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(VoiceModelStatus(VoiceModelPhase.NOT_DOWNLOADED)) }
    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(downloads, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                status = withContext(Dispatchers.IO) { downloads.status() }
                granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                delay(if (status.busy) 400L else 1500L)
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        // Android stops showing its dialog after two refusals; only its settings can allow it then.
        blocked = !allowed && (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false
    }
    SettingsScaffold("Voice typing", onBack) {
        PreferenceNote("Speak Bangla and Obadh writes it. Speech is recognized on this device. Audio is never stored and never sent anywhere.")
        if (!org.unmukto.obadh.BuildConfig.VOICE_TYPING) {
            PreferenceNote("This build of Obadh does not include voice typing.")
            return@SettingsScaffold
        }
        PreferenceHeading("Speech model")
        val total = megabytes(VoiceModel.TOTAL_BYTES)
        when (status.phase) {
            VoiceModelPhase.READY -> {
                PreferenceItem(content = { Text("Bangla speech model") }, supportingContent = { Text("Ready · $total on this device") })
                TextButton(onClick = { deleting = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("Delete speech model", color = MaterialTheme.colorScheme.error)
                }
            }
            VoiceModelPhase.WAITING, VoiceModelPhase.DOWNLOADING -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val progress = (status.bytes.toFloat() / VoiceModel.TOTAL_BYTES).coerceIn(0f, 1f)
                if (status.phase == VoiceModelPhase.DOWNLOADING) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(if (status.phase == VoiceModelPhase.DOWNLOADING) "Downloading the speech model · ${(progress * 100).toInt()}%" else status.message,
                    style = MaterialTheme.typography.bodyMedium)
                Text("You can leave this screen. A cancelled download continues from where it stopped.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { scope.launch(Dispatchers.IO) { downloads.cancel() } }) { Text("Cancel download") }
            }
            VoiceModelPhase.NOT_DOWNLOADED, VoiceModelPhase.FAILED -> {
                if (status.phase == VoiceModelPhase.FAILED)
                    PreferenceItem(content = { Text("Couldn't download the speech model", color = MaterialTheme.colorScheme.error) },
                        supportingContent = { Text(status.message) })
                PreferenceItem(content = { Text("Bangla speech model") },
                    supportingContent = { Text("$total, downloaded once from github.com/unmukto-org/obadh-speech. Obadh checks every file before using it." +
                        if (status.bytes > 0) " ${megabytes(status.bytes)} already downloaded." else "") })
                Button(onClick = { scope.launch(Dispatchers.IO) { downloads.start() } }, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(if (status.phase == VoiceModelPhase.FAILED) "Retry download" else if (status.bytes > 0) "Continue download" else "Download")
                }
            }
        }
        PreferenceHeading("Microphone")
        if (granted) PreferenceItem(content = { Text("Microphone") }, supportingContent = { Text("Allowed. Obadh listens only while you dictate.") })
        else {
            PreferenceItem(content = { Text("Microphone") },
                supportingContent = { Text(if (blocked) "Not allowed. Allow the microphone for Obadh in Android settings." else "Not allowed yet. Obadh listens only while you dictate.") })
            Button(onClick = {
                if (blocked) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                else ask.launch(Manifest.permission.RECORD_AUDIO)
            }, modifier = Modifier.padding(horizontal = 16.dp)) { Text(if (blocked) "Open Android settings" else "Allow microphone") }
        }
        PreferenceHeading("Using it")
        PreferenceNote("Tap the microphone on the keyboard and speak. Tap it again to stop. Words appear as you speak; the last one is underlined until it settles. While you dictate, the punctuation keys add marks and the full stop gives the daari (।). Any other key ends the dictation and keeps its text. Voice typing is unavailable in password fields.")
    }
    if (deleting) {
        AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete the speech model?") },
            text = { Text("Voice typing will ask to download it again.") },
            confirmButton = { TextButton(onClick = {
                deleting = false
                scope.launch(Dispatchers.IO) { downloads.delete() }
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } })
    }
}
