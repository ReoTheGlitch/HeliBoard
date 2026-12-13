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
        /** shares [text] as the file [fileName] and as text, so an AI chat, a file manager or a notes app can take it */
        fun share(context: Context, title: String, fileName: String, text: String) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, title)
                .putExtra(Intent.EXTRA_TEXT, text)
            runCatching {
                val dir = File(context.cacheDir, "writing_share").apply { mkdirs() }
                val file = File(dir, fileName).apply { writeText(text) }
                val uri = getUriForFile(context, context.packageName + ".writing", file)
                send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newUri(context.contentResolver, fileName, uri)
            }
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
