// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.settings.SettingsValues
import helium314.keyboard.latin.utils.prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** a text that was in a field when the keyboard closed, to get it back if the app lost it */
data class Draft(val app: String, val text: String, val time: Long)

/**
 * Keeps the text of a field when the keyboard closes (not in password fields or incognito), in files/writing/drafts.json.
 * A draft that grows is updated; only the user removes drafts.
 */
object Drafts {
    const val PREF = "writing_drafts"
    const val MIN_LENGTH = 30
    private const val MAX_LENGTH = 20000
    private const val FILE = "drafts.json"
    internal val lock = Any()
    private val cache = FileCache<List<Draft>>()
    // one thread for all saves, not a new one each time the keyboard closes
    private val saver = Executors.newSingleThreadExecutor { Thread(it, "drafts").apply { isDaemon = true } }

    fun enabled(context: Context) = context.prefs().getBoolean(PREF, true)

    // the folder is made when a file is written
    private fun file(context: Context) = File(File(context.filesDir, "writing"), FILE)

    /** read again only when the file changed */
    fun load(context: Context): List<Draft> = synchronized(lock) { file(context).let { f -> cache.get(f) { read(f) } } }

    private fun read(f: File): List<Draft> {
        if (!f.isFile) return emptyList()
        return try {
            val array = JSONArray(f.readText())
            (0 until array.length()).map { i -> array.getJSONObject(i).let { Draft(it.optString("app"), it.optString("text"), it.optLong("time")) } }
        } catch (e: Exception) {
            WritingFiles.keepBroken(f) // a copy stays, the next draft would replace the file
            emptyList()
        }
    }

    private fun toJson(drafts: List<Draft>) =
        JSONArray(drafts.map { JSONObject().put("app", it.app).put("text", it.text).put("time", it.time) }).toString()

    private fun write(context: Context, drafts: List<Draft>) = WritingFiles.save(context, file(context), toJson(drafts))

    /** the drafts with [text]: the same text moves to the top, a draft of the app that grew is updated, else it's added */
    fun with(drafts: List<Draft>, app: String, text: String, time: Long): List<Draft> {
        val same = drafts.indexOfFirst { it.text == text }
        if (same >= 0) return listOf(drafts[same].copy(time = time)) + drafts.filterIndexed { i, _ -> i != same }
        // only a text that has all of the draft replaces it: another one that starts the same must not remove it
        val growing = drafts.indexOfFirst { it.app == app }
            .takeIf { it >= 0 && drafts[it].text in text }
        val rest = if (growing != null) drafts.filterIndexed { i, _ -> i != growing } else drafts
        return listOf(Draft(app, text, time)) + rest
    }

    fun keep(context: Context, app: String, text: String) = synchronized(lock) {
        // by itself, so without a message when there is no space
        runCatching { WritingFiles.write(file(context), toJson(with(load(context), app, text, System.currentTimeMillis()))) }
        Unit
    }

    fun remove(context: Context, draft: Draft) = synchronized(lock) {
        write(context, load(context).filter { it != draft })
    }

    /** removes all drafts, when the user asks for it */
    fun clear(context: Context) = synchronized(lock) { write(context, emptyList()) }

    /** called when the keyboard closes */
    @JvmStatic
    fun capture(context: Context, ic: InputConnection?, editorInfo: EditorInfo?, settings: SettingsValues) {
        val packageName = editorInfo?.packageName
        if (ic == null || packageName == null || settings.mIncognitoModeEnabled) return
        // the settings may still be those of the field before, e.g. when the screen turned
        val field = InputAttributes(editorInfo, false, context.packageName)
        if (field.mIsPasswordField || field.mNoLearning || settings.mInputAttributes.mIsPasswordField) return
        if (!enabled(context)) return
        val text = runCatching { ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = MAX_LENGTH }, 0)?.text?.toString() }
            .getOrNull()?.trim() ?: return
        if (text.length < MIN_LENGTH || text.length > MAX_LENGTH) return
        val app = context.applicationContext
        saver.execute { runCatching { keep(app, packageName, text) } }
    }
}
