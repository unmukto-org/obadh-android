// SPDX-License-Identifier: GPL-3.0-only
package org.unmukto.obadh.voice

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast

/**
 * Asks for the microphone on the keyboard's behalf. An input method has no activity, so
 * Android cannot show the permission dialog from it; this one is see-through, shows only
 * that dialog, and finishes, which returns to the app the user was typing in.
 */
class VoicePermissionActivity : Activity() {
    private var askedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { finish(); return }
        if (savedInstanceState != null) return // The system dialog is still up after a rotation.
        askedAt = SystemClock.elapsedRealtime()
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode != REQUEST) return
        when {
            results.firstOrNull() == PackageManager.PERMISSION_GRANTED -> {
                Toast.makeText(this, "Microphone allowed. Tap the microphone to talk.", Toast.LENGTH_SHORT).show()
                finish()
            }
            // Android answers at once, without a dialog, after "Don't allow" twice or when a
            // device policy forbids it. Only Settings can change that. A dismissed dialog
            // also reports no rationale, hence the clock.
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) &&
                SystemClock.elapsedRealtime() - askedAt < ANSWERED_WITHOUT_DIALOG_MS -> explainSettings()
            else -> {
                Toast.makeText(this, "Voice typing needs the microphone.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun explainSettings() {
        val night = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        AlertDialog.Builder(this, if (night) android.R.style.Theme_DeviceDefault_Dialog_Alert
            else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("Obadh cannot use the microphone")
            .setMessage("Voice typing listens only while you dictate. Speech is recognized on this device and is never stored or sent. To use it, allow the microphone for Obadh in Android settings.")
            .setPositiveButton("Open settings") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { finish() }
            .show()
    }

    private companion object {
        const val REQUEST = 1
        const val ANSWERED_WITHOUT_DIALOG_MS = 450L
    }
}
