// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs

/** asks for the PIN of the writing tools, then opens the editor it was asked for */
class WritingLockActivity : Activity() {
    private lateinit var field: EditText
    private lateinit var info: TextView
    private lateinit var ok: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (16 * resources.displayMetrics.density).toInt()
        info = TextView(this).apply { setText(R.string.writing_lock_enter_pin) }
        field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> check(); true }
        }
        setEditorContent(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            addView(editorTitle("🔒 " + getString(R.string.writing_lock_title)))
            addView(info)
            addView(field)
            ok = editorButton(EditorAction(getString(android.R.string.ok), primary = true) { check() })
            addView(ok, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(12) })
        })
        title = getString(R.string.writing_lock_title)
        field.requestFocus()
        if (WritingLock.waitSeconds(prefs()) > 0) countDown()
    }

    private fun check() {
        if (!WritingLock.validPin(field.text.toString())) return // not finished, no try
        val result = WritingLock.unlock(prefs(), field.text.toString())
        field.setText("")
        when (result) {
            WritingLock.Result.Ok -> {
                next()?.let { startActivity(it) }
                finish()
            }
            WritingLock.Result.Wrong -> info.setText(R.string.writing_lock_wrong_pin)
            is WritingLock.Result.Wait -> countDown()
        }
    }

    /** the seconds until the next try */
    private fun countDown() {
        if (isDestroyed) return
        val wait = WritingLock.waitSeconds(prefs())
        ok.isEnabled = wait == 0
        if (wait == 0) return info.setText(R.string.writing_lock_enter_pin)
        info.text = getString(R.string.writing_lock_wait, wait)
        info.postDelayed({ countDown() }, 1000)
    }

    private fun next(): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_NEXT, Intent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_NEXT)

    companion object {
        private const val EXTRA_NEXT = "next"

        /**
         * For the start of the editors: when the writing tools are locked, asks for the PIN first and opens [activity]
         * again after it, with its [state] (see [editorState]); true then, and the editor stops.
         */
        fun guard(activity: Activity, state: Bundle? = null): Boolean {
            val prefs = activity.prefs()
            if (!WritingLock.isLocked(prefs)) {
                WritingLock.touch(prefs)
                return false
            }
            val next = Intent(activity.intent)
            if (state != null) next.putExtra(EDITOR_STATE, state)
            activity.startActivity(Intent(activity, WritingLockActivity::class.java).putExtra(EXTRA_NEXT, next))
            activity.finish()
            return true
        }
    }
}
