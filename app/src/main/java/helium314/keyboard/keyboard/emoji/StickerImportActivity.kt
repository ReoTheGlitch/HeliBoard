// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Log

/** picks images (GIF, PNG, WebP, JPEG) and copies them to the saved GIFs and stickers, opened from the GIF tab */
class StickerImportActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/gif", "image/png", "image/webp", "image/jpeg"))
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(intent, REQUEST)
        } catch (e: Exception) {
            Log.w(TAG, "no file picker", e)
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST && resultCode == RESULT_OK && data != null) {
            val uris = mutableListOf<Uri>()
            data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
            if (uris.isEmpty()) data.data?.let { uris.add(it) }
            // files can be large, they are copied away from the main thread
            Thread {
                val added = copy(uris)
                runOnUiThread {
                    Toast.makeText(this, getString(R.string.gif_imported, added), Toast.LENGTH_SHORT).show()
                    finish()
                }
            }.start()
            return
        }
        finish()
    }

    private fun copy(uris: List<Uri>): Int {
        var added = 0
        uris.forEach { uri ->
            try {
                val extension = SavedGifs.extension(contentResolver.getType(uri)) ?: return@forEach
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@forEach
                if (bytes.size > MAX_SIZE) return@forEach
                SavedGifs.add(this, bytes, extension)
                added++
            } catch (e: Exception) {
                Log.w(TAG, "could not add $uri", e)
            }
        }
        return added
    }

    companion object {
        private const val TAG = "StickerImport"
        private const val REQUEST = 1
        private const val MAX_SIZE = 15 * 1024 * 1024
    }
}
