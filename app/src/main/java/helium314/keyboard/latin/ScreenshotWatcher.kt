// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.Manifest
import android.content.ClipDescription
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs

/**
 * Adds new screenshots to the clipboard history, so they can be pasted like copied images.
 * Only when the user turned it on and allowed reading images; nothing is read before a screenshot is taken.
 */
class ScreenshotWatcher(private val context: Context) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var observer: ContentObserver? = null
    private var lastId = -1L

    /** starts or stops watching, depending on the setting and the permission */
    fun update() {
        val wanted = isEnabled(context)
        if (wanted && observer == null) start()
        else if (!wanted && observer != null) stop()
    }

    private fun start() {
        val t = HandlerThread("screenshots").apply { start() }
        val h = Handler(t.looper)
        val o = object : ContentObserver(h) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                // screenshots are written in steps, look once it settled
                h.removeCallbacksAndMessages(CHECK)
                h.postAtTime({ checkNewest() }, CHECK, android.os.SystemClock.uptimeMillis() + 1200)
            }
        }
        try {
            context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, o)
        } catch (e: Exception) {
            Log.w(TAG, "could not watch screenshots", e)
            t.quitSafely()
            return
        }
        thread = t
        handler = h
        observer = o
        lastId = newestScreenshot()?.first ?: -1L // only screenshots taken from now on
    }

    fun stop() {
        observer?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
        observer = null
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private fun checkNewest() {
        if (!isEnabled(context)) return
        val (id, mimeType) = newestScreenshot() ?: return
        if (id == lastId) return
        lastId = id
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val description = ClipDescription(context.getString(R.string.screenshot_clip_label), arrayOf(mimeType))
        // the clipboard view is told about the new clip, that must happen on the main thread
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ClipboardDao.getInstance(context)?.addClipUri(System.currentTimeMillis(), false, uri, description, context)
        }
    }

    /** id and mime type of a screenshot added in the last minute */
    private fun newestScreenshot(): Pair<Long, String>? {
        val projection = mutableListOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.MIME_TYPE, MediaStore.Images.Media.DISPLAY_NAME)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) projection.add(MediaStore.Images.Media.RELATIVE_PATH)
        else @Suppress("DEPRECATION") projection.add(MediaStore.Images.Media.DATA)
        var selection = "${MediaStore.Images.Media.DATE_ADDED} >= ?"
        // a screenshot that is still being written is pending, it is looked at again when it's done
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) selection += " AND ${MediaStore.Images.Media.IS_PENDING} = 0"
        val args = arrayOf((System.currentTimeMillis() / 1000 - 60).toString())
        try {
            context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection.toTypedArray(),
                selection, args, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(2).orEmpty()
                    val path = cursor.getString(3).orEmpty()
                    if (!name.contains("screenshot", true) && !path.contains("screenshot", true)) continue
                    return cursor.getLong(0) to (cursor.getString(1) ?: "image/png")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not read screenshots", e)
        }
        return null
    }

    companion object {
        private const val TAG = "ScreenshotWatcher"
        private val CHECK = Any()

        val permission get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE

        // with "select photos" only (Android 14) new screenshots can't be read, that does not count
        fun hasPermission(context: Context) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

        fun isEnabled(context: Context): Boolean {
            val prefs = context.prefs()
            return prefs.getBoolean(Settings.PREF_CLIPBOARD_SCREENSHOTS, Defaults.PREF_CLIPBOARD_SCREENSHOTS)
                && prefs.getBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, Defaults.PREF_ENABLE_CLIPBOARD_HISTORY)
                && hasPermission(context)
        }
    }
}
