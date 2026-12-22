// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Toast
import helium314.keyboard.latin.R

/** adds a line to a list of the sounds tab, or changes one ([EXTRA_LINE]) */
class WritingLineEditActivity : Activity() {
    private lateinit var field: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (WritingLockActivity.guard(this)) return
        val list = intent.getStringExtra(EXTRA_LIST) ?: return finish()
        val old = intent.getStringExtra(EXTRA_LINE)
        field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            id = android.R.id.edit // kept when the screen turns
            if (savedInstanceState == null && old != null) setText(old)
            setSelection(text.length)
        }
        val form = editorForm()
        form.addView(editorTitle(getString(if (old == null) R.string.writing_line_add else R.string.writing_line_edit, list)))
        form.addView(editorHelp(getString(R.string.writing_line_help)))
        form.addView(field)
        setEditorContent(ScrollView(this).apply { addView(form) },
            EditorAction(getString(android.R.string.cancel)) { done = true; finish() },
            EditorAction(getString(R.string.writing_save), primary = true) { save(list, old) })
        onEditorBack { leave() }
        field.requestFocus()
    }

    private fun save(list: String, old: String?) {
        val line = field.text.toString().replace('\n', ' ').trim()
        if (line.isEmpty() || line.startsWith("#")) { // lines with # are not shown, and headers
            field.error = getString(if (line.isEmpty()) R.string.writing_field_needed else R.string.writing_line_no_hash)
            return
        }
        val text = WritingLists.text(this)
        val saved = WritingFiles.saved {
            if (old == null) WritingLists.save(this, WritingLists.withLine(text, list, line))
            else if (old != line) WritingLists.save(this, WritingLists.withChangedLine(text, list, old, line))
        }
        if (!saved) return
        if (old != null && old != line) WritingLists.lineChanged(this, old, line)
        done = true
        Toast.makeText(this, R.string.writing_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    private var done = false

    // going back keeps the line, like in the other editors
    private fun saveChanged() {
        val old = intent.getStringExtra(EXTRA_LINE)
        val text = field.text.toString().trim()
        if (text.isNotEmpty() && text != old.orEmpty()) save(intent.getStringExtra(EXTRA_LIST) ?: return, old)
        else done = true
    }

    /** asks when the line can't be saved */
    private fun leave() {
        saveChanged()
        if (done) finish() else confirmDiscard { done = true; finish() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    override fun onPause() {
        super.onPause()
        if (isFinishing && !done && ::field.isInitialized) saveChanged()
    }

    companion object {
        const val EXTRA_LIST = "list"
        const val EXTRA_LINE = "line"
    }
}
