// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import helium314.keyboard.latin.R

/** edits the lists of the sounds tab as text: "## Name" starts a list, one entry per line */
class WritingListEditActivity : Activity() {
    private lateinit var field: EditText
    /** the text as it was opened or saved last */
    private var opened = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (WritingLockActivity.guard(this)) return
        val padding = (16 * resources.displayMetrics.density).toInt()
        field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            id = android.R.id.edit
            // the text is too long for the saved state, and is in the file whenever this was left
            isSaveEnabled = false
            opened = WritingLists.text(this@WritingListEditActivity)
            setText(opened)
            savedInstanceState?.getInt(STATE_CURSOR)?.let { setSelection(it.coerceIn(0, text.length)) }
        }
        setEditorContent(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            addView(editorTitle("✎ " + getString(R.string.writing_edit_lists)))
            addView(editorHelp(getString(R.string.writing_edit_lists_help)))
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }, *listOfNotNull(
            EditorAction(getString(R.string.writing_add_defaults)) { addDefaults() },
            EditorAction(getString(R.string.writing_restore_previous)) { restorePrevious() }
                .takeIf { WritingLists.backup(this).isFile },
            EditorAction(getString(R.string.writing_save), primary = true) { leave() },
        ).toTypedArray())
        onEditorBack { leave() }
        title = getString(R.string.writing_edit_lists)
    }

    private fun addDefaults() {
        val merged = WritingLists.mergeDefaults(field.text.toString(), WritingLists.defaults(this))
        val added = merged.lines().count { it.isNotBlank() } - field.text.toString().lines().count { it.isNotBlank() }
        field.setText(merged)
        Toast.makeText(this, getString(R.string.writing_added_defaults, added), Toast.LENGTH_SHORT).show()
    }

    private fun restorePrevious() {
        field.setText(runCatching { WritingLists.backup(this).readText() }.getOrNull() ?: return)
        Toast.makeText(this, R.string.writing_restored_previous, Toast.LENGTH_SHORT).show()
    }

    /** leaving also keeps the changes; asks when they can't be saved */
    private fun leave() {
        if (save()) finish() else confirmDiscard { discarded = true; finish() }
    }
    private var discarded = false

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    override fun onPause() {
        super.onPause()
        if (::field.isInitialized && !discarded) save() // else locked
    }

    /** false when there is no space for it */
    private fun save(): Boolean {
        val text = field.text.toString()
        if (text == opened) return true // changes made elsewhere stay
        val saved = WritingLists.text(this)
        // an empty field never replaces the lists (e.g. if the text got lost)
        if (text.isBlank() && saved.isNotBlank()) return true
        if (text != saved) {
            // lines added in the panel while this was open
            val merged = WritingLists.withAdded(text, opened, saved)
            if (!WritingFiles.saved { WritingLists.save(this, merged) }) return false
            if (merged != text) field.setText(merged)
        }
        opened = field.text.toString()
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::field.isInitialized) outState.putInt(STATE_CURSOR, field.selectionStart)
    }

    override fun onRestart() {
        super.onRestart()
        if (field.text.toString() != opened) return
        val saved = WritingLists.text(this)
        if (saved != opened) { opened = saved; field.setText(saved) }
    }

    private companion object {
        const val STATE_CURSOR = "cursor"
    }
}
