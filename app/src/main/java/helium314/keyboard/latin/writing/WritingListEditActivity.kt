// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import helium314.keyboard.latin.R

/** edits the lists of the sounds tab as text: "## Name" starts a list, one entry per line */
class WritingListEditActivity : Activity() {
    private lateinit var field: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (16 * resources.displayMetrics.density).toInt()
        field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            if (savedInstanceState == null) setText(WritingLists.text(this@WritingListEditActivity))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            addView(TextView(this@WritingListEditActivity).apply {
                setText(R.string.writing_edit_lists_help)
                setPadding(0, 0, 0, padding / 2)
            })
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(Button(this@WritingListEditActivity).apply {
                setText(R.string.writing_add_defaults)
                setOnClickListener {
                    val merged = WritingLists.mergeDefaults(field.text.toString(), WritingLists.defaults(this@WritingListEditActivity))
                    val added = merged.lines().count { it.isNotBlank() } - field.text.toString().lines().count { it.isNotBlank() }
                    field.setText(merged)
                    Toast.makeText(this@WritingListEditActivity, getString(R.string.writing_added_defaults, added), Toast.LENGTH_SHORT).show()
                }
            })
            addView(Button(this@WritingListEditActivity).apply {
                setText(R.string.writing_save)
                setOnClickListener {
                    Toast.makeText(this@WritingListEditActivity, R.string.writing_saved, Toast.LENGTH_SHORT).show()
                    finish()
                }
            })
        })
        title = getString(R.string.writing_edit_lists)
    }

    // leaving also keeps the changes
    override fun onPause() {
        super.onPause()
        val text = field.text.toString()
        if (text != WritingLists.text(this)) WritingLists.save(this, text)
    }
}
