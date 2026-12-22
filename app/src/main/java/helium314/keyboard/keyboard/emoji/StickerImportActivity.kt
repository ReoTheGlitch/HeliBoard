// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.EditText
import android.widget.Toast
import androidx.core.net.toUri
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Log

/**
 * Adds stickers, opened with + in the GIF tab: own images (GIF, PNG, WebP, JPEG), a sticker pack file (zip or
 * .wastickers), or a Signal sticker pack from its link. Signal pack links that are opened (e.g. "Add to Signal" on
 * signalstickers.org) and shared zip files also come here.
 */
class StickerImportActivity : Activity() {
    private var dialog: AlertDialog? = null
    private var picking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the file picker is open, its answer comes to onActivityResult; anything else starts again
        if (savedInstanceState?.getBoolean(STATE_PICKING) == true) return
        val data = intent.data
        val shared = if (intent.action == Intent.ACTION_SEND) intentStream() else null
        when {
            data != null && intent.action == Intent.ACTION_VIEW && data.scheme != "content" && data.scheme != "file" ->
                StickerPacks.parseSignalLink(data.toString())?.let { confirmSignal(it) } ?: finish()
            data != null && intent.action == Intent.ACTION_VIEW -> confirmPack(data)
            shared != null -> confirmPack(shared)
            else -> showChoices()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PICKING, picking)
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    private fun intentStream(): Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)

    private fun dialogBuilder() = AlertDialog.Builder(this,
        if (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)

    private fun show(builder: AlertDialog.Builder) {
        dialog?.dismiss()
        dialog = builder.setOnCancelListener { finish() }.show()
    }

    private fun showChoices() {
        val choices = arrayOf(getString(R.string.sticker_add_pictures), getString(R.string.sticker_add_pack_file),
            getString(R.string.sticker_add_signal_link), getString(R.string.sticker_find_packs))
        show(dialogBuilder().setTitle(R.string.gif_add_images).setItems(choices) { _, which ->
            when (which) {
                0 -> pick(REQUEST_IMAGES, "image/*", arrayOf("image/gif", "image/png", "image/webp", "image/jpeg"), true)
                1 -> pick(REQUEST_PACK, "*/*", null, false)
                2 -> askSignalLink()
                else -> {
                    open(StickerPacks.SIGNAL_CATALOG.toUri())
                    toast(getString(R.string.sticker_find_packs_hint))
                    finish()
                }
            }
        })
    }

    private fun pick(request: Int, type: String, mimeTypes: Array<String>?, multiple: Boolean) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(type)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        if (mimeTypes != null) intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        try {
            startActivityForResult(intent, request)
            picking = true
        } catch (e: Exception) {
            Log.w(TAG, "no file picker", e)
            finish()
        }
    }

    private fun open(uri: Uri) = try {
        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Log.w(TAG, "no browser", e)
    }

    private fun askSignalLink() {
        val field = EditText(this).apply {
            hint = "https://signal.art/addstickers/#pack_id=…"
            // a copied link is filled in
            val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
            val copied = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
            if (StickerPacks.parseSignalLink(copied) != null) setText(copied.trim())
        }
        val padding = (20 * resources.displayMetrics.density).toInt()
        show(dialogBuilder().setTitle(R.string.sticker_add_signal_link)
            .setMessage(R.string.sticker_signal_link_message)
            .setView(android.widget.FrameLayout(this).apply { setPadding(padding, 0, padding, 0); addView(field) })
            .setPositiveButton(R.string.sticker_install) { _, _ ->
                val pack = StickerPacks.parseSignalLink(field.text.toString())
                if (pack == null) {
                    toast(getString(R.string.sticker_bad_link))
                    finish()
                } else installSignal(pack)
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() })
    }

    private fun confirmSignal(pack: Pair<String, String>) {
        show(dialogBuilder().setTitle(R.string.sticker_add_signal_link)
            .setMessage(R.string.sticker_install_question)
            .setPositiveButton(R.string.sticker_install) { _, _ -> installSignal(pack) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() })
    }

    private fun installSignal(pack: Pair<String, String>) {
        val progress = dialogBuilder().setMessage(R.string.sticker_installing).setCancelable(false)
        show(progress)
        inBackground({
            StickerPacks.installSignal(this, pack.first, pack.second) { done, total ->
                runOnUiThread { dialog?.setMessage(getString(R.string.sticker_installing) + " $done / $total") }
            }
        }) { getString(R.string.sticker_pack_added, it.title) }
    }

    /** other apps can open this, so it asks first */
    private fun confirmPack(uri: Uri) {
        show(dialogBuilder().setTitle(StickerPacks.titleFromUri(uri))
            .setMessage(R.string.sticker_install_question)
            .setPositiveButton(R.string.sticker_install) { _, _ -> importPack(uri) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() })
    }

    private fun importPack(uri: Uri) {
        show(dialogBuilder().setMessage(R.string.sticker_installing).setCancelable(false))
        inBackground({
            contentResolver.openInputStream(uri)?.use { StickerPacks.importZip(this, it, StickerPacks.titleFromUri(uri)) }
                ?: throw java.io.IOException("can't read")
        }) { getString(R.string.sticker_pack_added, it.title) }
    }

    /** runs the long part away from the main thread, then shows the result and closes */
    private fun <T> inBackground(work: () -> T, done: (T) -> String) {
        Thread {
            val message = try {
                done(work())
            } catch (e: Exception) {
                Log.w(TAG, "adding stickers failed", e)
                getString(R.string.sticker_pack_failed)
            }
            runOnUiThread {
                toast(message)
                finish()
            }
        }.start()
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        picking = false
        if (resultCode != RESULT_OK || data == null) {
            finish()
            return
        }
        if (requestCode == REQUEST_PACK) {
            data.data?.let { importPack(it) } ?: finish()
            return
        }
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        // files can be large, they are copied away from the main thread
        inBackground({ copy(uris) }) { getString(R.string.gif_imported, it) }
    }

    private fun copy(uris: List<Uri>): Int {
        var added = 0
        uris.forEach { uri ->
            try {
                val extension = SavedGifs.extension(contentResolver.getType(uri)) ?: return@forEach
                val bytes = contentResolver.openInputStream(uri)?.use { readAtMost(it, MAX_SIZE) } ?: return@forEach
                SavedGifs.add(this, bytes, extension)
                added++
            } catch (e: Exception) {
                Log.w(TAG, "could not add $uri", e)
            }
        }
        return added
    }

    /** null for a larger file, which is not read to its end */
    private fun readAtMost(input: java.io.InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
            if (out.size() > max) return null
        }
    }

    companion object {
        private const val TAG = "StickerImport"
        private const val STATE_PICKING = "picking"
        private const val REQUEST_IMAGES = 1
        private const val REQUEST_PACK = 2
        private const val MAX_SIZE = 15 * 1024 * 1024
    }
}
