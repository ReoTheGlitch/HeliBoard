// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Toast
import helium314.keyboard.latin.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Edits a chapter of the [Diary]: leaving keeps the changes. After a new one was saved it asks whether the next chapter
 * starts, which clears what happened in the scene.
 */
class ChapterEditActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var id: String
    /** null until it is loaded */
    private var chapter: Chapter? = null
    private var restored: Bundle? = null
    private lateinit var titleField: EditText
    private lateinit var peopleField: EditText
    private lateinit var textField: EditText
    private var saving = false
    /** the fields as they are in the file */
    private var saved = emptyList<String>()
    private var discarded = false
    /** the choices of the next chapter, when that page is shown */
    private var keep: Map<Diary.Keep, CheckBox>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = editorState(savedInstanceState)
        if (WritingLockActivity.guard(this, state)) return
        id = intent.getStringExtra(EXTRA_ID) ?: return finish()
        restored = state
        setEditorContent(View(this)) // until it is loaded
        onEditorBack { leave() }
        scope.launch {
            val loaded = withContext(Diary.io) { Diary.load(applicationContext, id) }
            if (loaded == null) {
                Toast.makeText(this@ChapterEditActivity, R.string.writing_diary_unreadable, Toast.LENGTH_SHORT).show()
                return@launch finish()
            }
            chapter = loaded
            val next = state?.getBoolean(STATE_NEXT) ?: intent.getBooleanExtra(EXTRA_NEXT, false)
            if (!next || !showNext()) showForm(loaded)
            restored = null
        }
    }

    private fun showForm(chapter: Chapter) {
        val form = editorForm()
        form.addView(editorTitle("📖 " + chapter.info.scene.name.ifBlank { getString(R.string.writing_scene_default) }))
        form.addView(editorHelp(chapterDate(chapter.info.date)))
        fun field(labelId: Int, value: String, type: Int) = EditText(this).apply {
            form.addView(editorLabel(getString(labelId)))
            inputType = InputType.TYPE_CLASS_TEXT or type
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isSaveEnabled = false // see onSaveInstanceState
            setText(value)
            form.addView(this)
        }
        titleField = field(R.string.writing_diary_title, chapter.info.title, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        peopleField = field(R.string.writing_diary_people, chapter.info.people.joinToString(", "), InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        textField = field(R.string.writing_diary_text, chapter.text, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply {
            gravity = Gravity.TOP
            minLines = 6
        }
        form.addView(editorFormButton(getString(R.string.writing_diary_paste)) { paste() })
        saved = content()
        restored?.getStringArrayList(STATE_CONTENT)?.let { fields().zip(it).forEach { (field, text) -> field.setText(text) } }
        setEditorContent(ScrollView(this).apply { addView(form) },
            EditorAction(getString(R.string.writing_card_delete)) { confirmDelete() },
            EditorAction(getString(R.string.writing_save), primary = true) { save(true) })
    }

    private fun fields() = listOf(titleField, peopleField, textField)
    private fun content() = fields().map { it.text.toString() }

    private fun hasChanges() = ::textField.isInitialized && !discarded && content() != saved

    /** adds what is in the clipboard at the end, like the chat */
    private fun paste() {
        val clip = runCatching { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(this) }
            .getOrNull()?.toString()?.trim().orEmpty()
        if (clip.isEmpty()) return Toast.makeText(this, R.string.writing_diary_paste_empty, Toast.LENGTH_SHORT).show()
        val text = textField.text
        val end = text.trimEnd().length
        text.replace(end, text.length, if (end == 0) clip else "\n\n" + clip)
        textField.requestFocus()
        textField.setSelection(textField.text.length)
    }

    /** saves what was changed and closes this; with the button ([next]) of a new chapter asks for the next one before */
    private fun save(next: Boolean) {
        val done = { if (!next || !intent.getBooleanExtra(EXTRA_NEW, false) || !showNext()) finish() }
        if (!hasChanges()) return done()
        if (saving) return // tapped again
        saving = true
        val content = content()
        val edit = edit(content)
        scope.launch {
            val result = withContext(Diary.io) { edit() }
            saving = false
            if (result == Diary.Saved.OK) {
                saved = content
                return@launch done()
            }
            Toast.makeText(this@ChapterEditActivity, if (result == Diary.Saved.UNDERAGE) R.string.writing_card_adults
                else R.string.writing_diary_not_saved, Toast.LENGTH_LONG).show()
            if (!next) confirmDiscard { discarded = true; finish() }
        }
    }

    /** writes what is different in [content]: another editor may have changed the rest of the chapter meanwhile */
    private fun edit(content: List<String>): () -> Diary.Saved {
        val app = applicationContext
        val (title, people, text) = content.zip(saved) { new, old -> new.takeIf { it != old } }
        return { Diary.edit(app, id, title?.trim(), people?.let { names(it) }, text) }
    }

    private fun names(text: String) = text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun leave() = if (keep != null) finish() else save(false)

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    // the text can be too long for the saved state, so it goes to the file whenever this is left
    override fun onPause() {
        super.onPause()
        if (keep != null || !hasChanges()) return
        val content = content()
        val edit = edit(content)
        // then going back to how it was before is a change again
        Diary.executor.execute { if (edit() == Diary.Saved.OK) runOnUiThread { saved = content } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::id.isInitialized) return // locked
        if (chapter == null) return outState.putBundle(EDITOR_STATE, restored) // still loading
        outState.putBundle(EDITOR_STATE, Bundle().apply {
            putBoolean(STATE_NEXT, keep != null)
            keep?.let { all -> putStringArrayList(STATE_CLEARED, ArrayList(all.filterValues { !it.isChecked }.keys.map { it.name })) }
            // also what can't be saved, as far as Android takes it
            if (keep == null && hasChanges() && content().sumOf { it.length } < MAX_STATE) putStringArrayList(STATE_CONTENT, ArrayList(content()))
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_card_delete_confirm, titleField.text))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_card_delete) { _, _ ->
                discarded = true
                scope.launch {
                    withContext(Diary.io) { Diary.remove(applicationContext, id) }
                    finish()
                }
            }
            .show()
    }

    // ---------- the next chapter ----------
    /** asks what stays in the scene for the next chapter; false when there is nothing of this one to clear */
    private fun showNext(): Boolean {
        val chapter = chapter ?: return false
        val sceneId = chapter.info.scene.id
        val story = Story.loadAll(this)[sceneId] ?: return false
        if (Scenes.load(this).scenes.none { it.id == sceneId } || !Diary.canStartNext(story, chapter.story)) return false
        currentFocus?.let { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0) }
        val form = editorForm()
        form.addView(editorTitle(getString(R.string.writing_diary_next_title)))
        form.addView(editorHelp(getString(R.string.writing_diary_next_help)))
        val choices = Diary.choices(story)
        if (choices.isNotEmpty()) form.addView(editorLabel(getString(R.string.writing_diary_keep)))
        val cleared = restored?.getStringArrayList(STATE_CLEARED).orEmpty()
        val checks = choices.associateWith { choice ->
            CheckBox(this).apply {
                setText(choice.labelId)
                isChecked = choice.name !in cleared
                isSaveEnabled = false
                form.addView(this)
            }
        }
        keep = checks
        setEditorContent(ScrollView(this).apply { addView(form) },
            EditorAction(getString(R.string.writing_diary_not_now)) { finish() },
            EditorAction(getString(R.string.writing_diary_next_start), primary = true) {
                // what is not asked about has nothing to clear, or came in only now
                val kept = Diary.Keep.entries.filter { checks[it]?.isChecked != false }
                // what happened is only moved to the chapter, so the plans that wait for events don't wait longer
                if (!WritingFiles.saved { Story.update(this, sceneId, count = false) { Diary.next(it, chapter.story, kept) } }) return@EditorAction
                Toast.makeText(this, R.string.writing_diary_next_started, Toast.LENGTH_SHORT).show()
                finish()
            })
        return true
    }

    companion object {
        const val EXTRA_ID = "id"
        /** saved just now: asks for the next chapter after the button */
        const val EXTRA_NEW = "new"
        /** only asks for the next chapter */
        const val EXTRA_NEXT = "next_chapter"
        private const val STATE_CONTENT = "content"
        private const val STATE_NEXT = "next"
        private const val STATE_CLEARED = "cleared"
        /** Android closes apps that keep more than about 500000 characters */
        private const val MAX_STATE = 100_000
    }
}
