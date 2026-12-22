// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import helium314.keyboard.latin.R

/** a button in the bar at the bottom of an editor; [primary] is the filled one, e.g. save */
internal class EditorAction(val label: String, val primary: Boolean = false, val onClick: () -> Unit)

/**
 * The content of an editor of the writing tools: below the status bar, above the navigation bar and the keyboard
 * (on Android 15 apps are drawn behind them), on the background of the theme. The [actions] stay visible below it.
 */
internal fun Activity.setEditorContent(content: View, vararg actions: EditorAction) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(themeColor(android.R.attr.colorBackground, Color.BLACK))
        addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        if (actions.isNotEmpty()) {
            addView(View(context).apply { setBackgroundColor(ColorUtils.setAlphaComponent(editorTextColor(), 30)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, dp(1))))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(12), dp(6))
                actions.forEach { addView(editorButton(it), if (it.primary) LinearLayout.LayoutParams(0, dp(48), 1.4f)
                    else LinearLayout.LayoutParams(0, dp(48), 1f)) }
            })
        }
    }
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            or WindowInsetsCompat.Type.displayCutout())
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
    setContentView(root)
}

/** where an editor keeps what was typed when it is made again, in its saved state or, after the PIN, in its intent */
internal const val EDITOR_STATE = "editor_state"
internal fun Activity.editorState(saved: Bundle?): Bundle? = saved?.getBundle(EDITOR_STATE) ?: intent.getBundleExtra(EDITOR_STATE)

/** calls [leave] when going back, from Android 13 on; before, onBackPressed is needed */
internal fun Activity.onEditorBack(leave: () -> Unit) {
    if (Build.VERSION.SDK_INT >= 33)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { leave() }
}

/** asks before what was typed is lost */
internal fun Activity.confirmDiscard(discard: () -> Unit) {
    AlertDialog.Builder(this)
        .setMessage(R.string.clipboard_edit_discard_question)
        .setNegativeButton(R.string.clipboard_edit_keep, null)
        .setPositiveButton(R.string.clipboard_edit_discard) { _, _ -> discard() }
        .show()
}

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

internal fun Context.themeColor(attr: Int, default: Int): Int {
    val attrs = obtainStyledAttributes(intArrayOf(attr))
    return attrs.getColor(0, default).also { attrs.recycle() }
}

internal fun Context.editorTextColor() = themeColor(android.R.attr.textColorPrimary, Color.GRAY)
internal fun Context.editorAccentColor() = themeColor(android.R.attr.colorAccent, Color.GRAY)

/** black or white, what is easier to read on [color] */
internal fun readableOn(color: Int) = (color or 0xff000000.toInt()).let {
    if (ColorUtils.calculateContrast(Color.WHITE, it) >= ColorUtils.calculateContrast(Color.BLACK, it)) Color.WHITE else Color.BLACK
}

/** a button in the look of the editors: filled when it is the main one, else only text */
internal fun Context.editorButton(action: EditorAction) = TextView(this).apply {
    val accent = editorAccentColor()
    text = action.label
    gravity = Gravity.CENTER
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    minHeight = dp(48)
    setPadding(dp(6), 0, dp(6), 0)
    setTextColor(if (action.primary) readableOn(accent) else accent)
    background = rippled(rounded(if (action.primary) accent else Color.TRANSPARENT, 24, 0), 24)
    accessibilityDelegate = ButtonRole
    setOnClickListener { action.onClick() }
}

/** screen readers call it a button */
private object ButtonRole : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = android.widget.Button::class.java.name
    }
}

/** a button in the form, over the whole width, with an outline */
internal fun Context.editorFormButton(label: String, onClick: () -> Unit) = editorButton(EditorAction(label, false, onClick)).apply {
    background = rippled(rounded(Color.TRANSPARENT, 12, ColorUtils.setAlphaComponent(editorTextColor(), 70)), 12)
    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { setMargins(0, dp(10), 0, 0) }
}

private fun Context.rounded(color: Int, radiusDp: Int, stroke: Int) = GradientDrawable().apply {
    cornerRadius = dp(radiusDp).toFloat()
    setColor(color)
    if (stroke != 0) setStroke(maxOf(1, dp(1)), stroke)
}

private fun Context.rippled(content: Drawable, radiusDp: Int) = RippleDrawable(
    ColorStateList.valueOf(ColorUtils.setAlphaComponent(editorTextColor(), 40)), content, rounded(Color.WHITE, radiusDp, 0))

/** the title on top of an editor */
internal fun Activity.editorTitle(text: CharSequence) = TextView(this).apply {
    this.text = text
    setTextColor(editorTextColor())
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
    setPadding(0, 0, 0, dp(8))
}

/** the name of a field, over it */
internal fun Context.editorLabel(text: CharSequence) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    setPadding(0, dp(14), 0, 0)
}

/** a quick option or choice: filled with the accent color when it is chosen, see [markChip] */
internal fun Context.editorChip(text: String, selected: Boolean, onClick: (TextView) -> Unit) = TextView(this).apply {
    this.text = text
    gravity = Gravity.CENTER
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    minWidth = dp(44)
    setPadding(dp(12), 0, dp(12), 0)
    markChip(this, selected)
    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38))
        .apply { setMargins(dp(3), dp(4), dp(3), dp(3)) }
    setOnClickListener { onClick(this) }
}

internal fun markChip(chip: TextView, selected: Boolean) {
    val context = chip.context
    val accent = context.editorAccentColor()
    val text = context.editorTextColor()
    chip.isSelected = selected
    chip.setTextColor(if (selected) readableOn(accent) else text)
    chip.background = context.rippled(context.rounded(if (selected) accent else Color.TRANSPARENT, 8,
        if (selected) 0 else ColorUtils.setAlphaComponent(text, 70)), 8)
}

/** the form of an editor, to be put in a ScrollView */
internal fun Context.editorForm() = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(16), dp(16), dp(16), dp(24))
}

/** a text about the editor or a part of it */
internal fun Context.editorHelp(text: CharSequence) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    setPadding(0, 0, 0, dp(4))
}

/**
 * The quick options [all] of the field [edit] in [flow], after the [leading] chips: the first ones and the chosen ones,
 * all of them after a tap on "more" ([expanded], [onExpand]), or those with the word being typed; see [QuickOptions].
 * Call it again when the text of the field changed.
 */
internal fun fillOptionChips(flow: WrapLayout, edit: EditText, all: List<String>, single: Boolean, expanded: Boolean,
    leading: List<View> = emptyList(), onExpand: (Boolean) -> Unit) {
    val context = flow.context
    flow.removeAllViews()
    leading.forEach { flow.addView(it) }
    val shown = QuickOptions.shown(all, edit.text.toString(), expanded)
    shown.options.forEach { option ->
        flow.addView(context.editorChip(option, option.lowercase() in shown.chosen) {
            edit.setText(QuickOptions.toggled(edit.text.toString(), option, single, shown.search))
            edit.setSelection(edit.text.length)
        })
    }
    if (shown.hidden > 0) flow.addView(context.editorChip(context.getString(R.string.writing_card_more_options, shown.hidden), false) { onExpand(true) })
    else if (expanded && shown.search == null && all.size > QuickOptions.FIRST + 3)
        flow.addView(context.editorChip(context.getString(R.string.writing_card_less_options), false) { onExpand(false) })
}

/** puts the children in rows, a new row when one is full */
internal class WrapLayout(context: Context) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            val lp = child.layoutParams as MarginLayoutParams
            val height = if (lp.height >= 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            child.measure(MeasureSpec.makeMeasureSpec(maxOf(0, width - lp.leftMargin - lp.rightMargin), MeasureSpec.AT_MOST), height)
            val w = child.measuredWidth + lp.leftMargin + lp.rightMargin
            if (x > 0 && x + w > width) { x = 0; y += rowHeight; rowHeight = 0 }
            x += w
            rowHeight = maxOf(rowHeight, child.measuredHeight + lp.topMargin + lp.bottomMargin)
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), y + rowHeight + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l - paddingLeft - paddingRight
        var x = 0
        var y = paddingTop
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            val lp = child.layoutParams as MarginLayoutParams
            val w = child.measuredWidth + lp.leftMargin + lp.rightMargin
            if (x > 0 && x + w > width) { x = 0; y += rowHeight; rowHeight = 0 }
            val left = paddingLeft + x + lp.leftMargin
            child.layout(left, y + lp.topMargin, left + child.measuredWidth, y + lp.topMargin + child.measuredHeight)
            x += w
            rowHeight = maxOf(rowHeight, child.measuredHeight + lp.topMargin + lp.bottomMargin)
        }
    }

    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
    override fun generateDefaultLayoutParams() = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(p: LayoutParams?) = MarginLayoutParams(p)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?) = MarginLayoutParams(context, attrs)
}
