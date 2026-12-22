// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** gives other apps the text files shared by the writing tools (cards, the AI template) */
class WritingFileProvider : FileProvider() {
    companion object {
        private const val MAX_EXTRA = 100_000

        /** shares [text] as the file [fileName] and (if not too long) as text, so an AI chat, a file manager or a notes app can take it */
        fun share(context: Context, title: String, fileName: String, text: String) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, title)
            runCatching {
                val dir = File(context.cacheDir, "writing_share").apply { mkdirs() }
                val file = File(dir, fileName).apply { writeText(text) }
                val uri = getUriForFile(context, context.packageName + ".writing", file)
                send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newUri(context.contentResolver, fileName, uri)
            }
            // Android closes the app when the intent is too large, a long text is only in the file
            if (text.length <= MAX_EXTRA || send.clipData == null) send.putExtra(Intent.EXTRA_TEXT, text.take(MAX_EXTRA))
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
