// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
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
        val padding = (16 * resources.displayMetrics.density).toInt()
        field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            id = android.R.id.edit // kept when the screen turns
            if (savedInstanceState == null && old != null) setText(old)
            setSelection(text.length)
        }
        setEditorContent(ScrollView(this).apply {
            addView(LinearLayout(this@WritingLineEditActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding, padding, padding)
                addView(editorTitle(getString(if (old == null) R.string.writing_line_add else R.string.writing_line_edit, list)))
                addView(TextView(this@WritingLineEditActivity).apply { setText(R.string.writing_line_help) })
                addView(field)
                addView(Button(this@WritingLineEditActivity).apply {
                    setText(R.string.writing_save)
                    setOnClickListener {
                        val line = field.text.toString().replace('\n', ' ').trim()
                        if (line.isEmpty() || line.startsWith("#")) return@setOnClickListener
                        val text = WritingLists.text(this@WritingLineEditActivity)
                        WritingLists.save(this@WritingLineEditActivity,
                            if (old == null) WritingLists.withLine(text, list, line) else WritingLists.withChangedLine(text, list, old, line))
                        Toast.makeText(this@WritingLineEditActivity, R.string.writing_saved, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                })
            })
        })
        field.requestFocus()
    }

    companion object {
        const val EXTRA_LIST = "list"
        const val EXTRA_LINE = "line"
    }
}
