// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.media

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.unmukto.obadh.R
import org.unmukto.obadh.app.*

/** The one sentence pair that says what reaches KLIPY; the opt-in dialog and the settings page share it. */
internal const val MEDIA_PRIVACY_SUMMARY =
    "Your searches and the items you send go to KLIPY with a random ID for this installation. " +
    "Your typing, surrounding text and clipboard stay on this device."

/** KLIPY API Terms §3: say the app is independently developed and not a KLIPY product. */
internal const val MEDIA_INDEPENDENCE = "Obadh is independently developed by Unmukto. It is not a KLIPY product."

class MediaSettingsActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state);enableObadhEdgeToEdge()
        setContent { ObadhTheme { MediaSettings { finish() } } }
    }
}

/** KLIPY's official mark, scaled only: the black file on light backgrounds, the white file on dark ones. */
@Composable
internal fun KlipyMark(background: Color, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    val light = background.luminance() > .4f
    val mark = remember(light, resources) {
        // The source files are 4867 px wide; a quarter is still sharper than any screen needs here.
        BitmapFactory.decodeResource(resources, if (light) R.drawable.klipy_powered_black else R.drawable.klipy_powered_white,
            BitmapFactory.Options().apply { inSampleSize = 4 }).asImageBitmap()
    }
    Image(mark, "Powered by KLIPY", modifier.aspectRatio(mark.width.toFloat() / mark.height))
}

@Composable
private fun ProviderHeader() {
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) { heading() },
        shape = MaterialTheme.shapes.extraLarge, color = container,
    ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 24.dp)) {
            KlipyMark(container, Modifier.height(36.dp))
            Spacer(Modifier.height(16.dp))
            Text(MEDIA_INDEPENDENCE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LinkRow(title: String, onOpen: () -> Unit) {
    PreferenceItem(
        content = { Text(title) },
        trailingContent = { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_open_in_new), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(onClickLabel = "Open in browser", role = Role.Button, onClick = onOpen),
        minHeight = 56.dp,
    )
}

@Composable
private fun MediaSettings(onBack: ()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope();val snackbar=remember { SnackbarHostState() }
    var loaded by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    fun openLink(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }.onFailure {
            scope.launch { snackbar.showSnackbar("No browser is available to open this link.") }
        }
    }
    LaunchedEffect(Unit) { SettingHighlight.target=(context as? android.app.Activity)?.intent?.getStringExtra("highlight") }
    ExpireSettingHighlight()
    LaunchedEffect(Unit) { MediaPreferences.load(context);enabled=MediaPreferences.enabled;loaded=true }
    SettingsScaffold("GIFs & stickers",onBack,snackbar=snackbar) {
        ProviderHeader()
        if(loaded && KlipyClient.configured) {
            ToggleRow("Online GIFs & stickers",enabled,"Search KLIPY from the keyboard") { value -> MediaPreferences.setEnabled(value);enabled=value }
        } else if(!KlipyClient.configured) PreferenceNote("Online media isn't available in this build.")
        PreferenceNote(MEDIA_PRIVACY_SUMMARY)
        PreferenceHeading("On this device")
        PreferenceItem(content={ Text("Clear local recents & thumbnails",color=MaterialTheme.colorScheme.error) },
            supportingContent={ Text("Recent GIFs, stickers and their previews") },
            onClick={ if(loaded)confirm=true },highlightKey="Clear local recents & thumbnails")
        PreferenceHeading("Terms & privacy")
        LinkRow("KLIPY privacy policy") { openLink("https://klipy.com/support/privacy-policy") }
        LinkRow("KLIPY API terms") { openLink("https://klipy.com/support/api-terms") }
        val turn by animateFloatAsState(if(details)180f else 0f,label="details")
        PreferenceItem(
            content={ Text("More details") },
            trailingContent={ Icon(androidx.compose.ui.res.painterResource(helium314.keyboard.latin.R.drawable.obadh_ic_expand_more),null,Modifier.size(24.dp).rotate(turn),tint=MaterialTheme.colorScheme.onSurfaceVariant) },
            modifier=Modifier.semantics { stateDescription=if(details)"Expanded" else "Collapsed" }
                .clickable(onClickLabel=if(details)"Hide details" else "Show details",role=Role.Button) { details=!details },
            minHeight=56.dp,
        )
        AnimatedVisibility(details) {
            Column(Modifier.padding(bottom=8.dp)) {
                for(line in listOf(
                    "Online media is off in password and incognito fields.",
                    "Ads are disabled for Obadh.",
                    "Recents keep small previews on this device, up to 6 MB. Full animations download each time you send one and are never saved.",
                    "KLIPY artwork and trademarks belong to their respective owners.",
                )) Text(line,Modifier.padding(horizontal=16.dp,vertical=6.dp),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if(confirm) AlertDialog(onDismissRequest={ confirm=false },title={ Text("Clear local recents?") },text={ Text("Recent GIFs, stickers and their previews are removed from this device. KLIPY's own records are managed under its privacy policy.") },
        confirmButton={ TextButton(onClick={ confirm=false;scope.launch { MediaPreferences.clear();MediaThumbnails.clear(context);snackbar.showSnackbar("Local recents and thumbnails cleared") } }) { Text("Clear") } },
        dismissButton={ TextButton(onClick={ confirm=false }) { Text("Cancel") } })
}
