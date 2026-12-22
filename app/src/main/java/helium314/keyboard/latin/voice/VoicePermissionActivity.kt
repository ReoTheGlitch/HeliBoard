// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import helium314.keyboard.latin.R

/** asks for the microphone, which a keyboard can't do itself; opened from the voice panel */
class VoicePermissionActivity : Activity() {
    private var askedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (Build.VERSION.SDK_INT < 23 || VoiceRecorder.hasPermission(this)) finish()
        else {
            askedAt = SystemClock.elapsedRealtime()
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // after it was denied for good Android answers at once without asking, then only its settings can allow it
        if (Build.VERSION.SDK_INT >= 23 && !VoiceRecorder.hasPermission(this) && SystemClock.elapsedRealtime() - askedAt < NOT_ASKED_MILLIS
            && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) openAppSettings()
        finish()
    }

    private fun openAppSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            Toast.makeText(applicationContext, R.string.voice_microphone_settings, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val REQUEST = 1
        private const val NOT_ASKED_MILLIS = 500L

        fun start(context: Context) = context.startActivity(
            Intent(context, VoicePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
