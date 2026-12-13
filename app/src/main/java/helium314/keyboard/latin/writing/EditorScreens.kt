// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * The content of an editor of the writing tools: below the status bar, above the navigation bar and the keyboard
 * (on Android 15 apps are drawn behind them), on the background of the theme.
 */
internal fun Activity.setEditorContent(content: View) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val root = FrameLayout(this).apply {
        val attrs = obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground))
        setBackgroundColor(attrs.getColor(0, Color.BLACK))
        attrs.recycle()
        addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            or WindowInsetsCompat.Type.displayCutout())
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
    setContentView(root)
}

/** the title on top of an editor */
internal fun Activity.editorTitle(text: CharSequence) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
    val padding = (8 * resources.displayMetrics.density).toInt()
    setPadding(0, 0, 0, padding)
}
