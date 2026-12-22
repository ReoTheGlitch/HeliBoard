// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs

/** what is open in the panel: whose lines for which meter */
internal class MeterPanel {
    var lines: Pair<String, MeterKind>? = null
}

/** what just moved by itself, else how the partner in focus feels; null without partners */
internal fun WritingToolsView.meterSummary(state: Scenes.State, story: SceneStory): String? {
    val partners = Turns.partners(state.scene)
    val name = state.scene?.partners?.getOrNull(state.focus)?.takeIf { it in partners } ?: partners.firstOrNull() ?: return null
    return Meters.shown(story, System.currentTimeMillis()).firstOrNull { it.name in partners }?.let { Meters.label(context, it) }
        ?: ("$name " + Meters.words(context, Meters.of(story, name)))
}

/** trust, jealousy and guilt of each partner with − and +, the last steps they made by themselves, and what she could say then */
internal fun WritingToolsView.showMeters(state: Scenes.State, story: SceneStory) {
    val partners = Turns.partners(state.scene)
    if (partners.isEmpty()) return
    fun show() = showTab(WritingToolsView.Tab.STORY)
    heading(R.string.writing_meter)
    val steps = FlowLayout(context)
    // of a partner who is not in the scene any more there is nothing to see
    Meters.shown(story, System.currentTimeMillis()).filter { it.name in partners }.forEach { step ->
        steps.addView(chip(context.getString(R.string.writing_meter_undo, Meters.label(context, step)), true, wrap = true) {
            Story.change(context) { Meters.undone(it, step, System.currentTimeMillis()) }
            show()
        }, flowParams())
    }
    if (steps.childCount > 0) content.addView(steps)
    partners.forEach { name ->
        content.addView(meterRow(name, story))
        meterPanel.lines?.takeIf { it.first == name }?.let { showMeterLines(state, story, name, it.second) }
    }
    val auto = Meters.isAuto(context)
    val more = FlowLayout(context)
    more.addView(chip(context.getString(if (auto) R.string.writing_meter_auto_on else R.string.writing_meter_auto_off), auto) {
        context.prefs().edit { putBoolean(Meters.PREF_AUTO, !auto) }
        show()
    }, flowParams())
    content.addView(more)
    if (meterPanel.lines == null) content.addView(hint(R.string.writing_meter_help))
}

/** the name with how she feels in words, and under it − value + for each meter, over the whole width */
private fun WritingToolsView.meterRow(name: String, story: SceneStory): View {
    val meter = Meters.of(story, name)
    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    MeterKind.entries.forEach { kind ->
        val label = context.getString(kind.labelId)
        val value = meter[kind]
        val open = meterPanel.lines == name to kind
        fun change(by: Int) {
            Story.change(context) { Meters.changed(it, name, kind, by, System.currentTimeMillis()) }
            showTab(WritingToolsView.Tab.STORY)
        }
        fun cell(text: String, description: String, width: Float, enabled: Boolean = true, onClick: () -> Unit) = TextView(context).apply {
            this.text = text
            contentDescription = description
            gravity = Gravity.CENTER
            maxLines = 1
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            minHeight = (40 * density).toInt()
            setEnabledLook(enabled)
            setOnClickListener { feedback(it); onClick() }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, width)
        }
        row.addView(LinearLayout(context).apply {
            background = rounded(ColorUtils.setAlphaComponent(textColor, if (open) 40 else 0), 8f, ColorUtils.setAlphaComponent(textColor, 50))
            addView(cell("−", context.getString(R.string.writing_meter_less, name, label), 1f, value > 0) { change(-1) })
            addView(cell("${kind.icon} $value", context.getString(R.string.writing_meter_value, name, label, value), 1.2f) {
                meterPanel.lines = if (open) null else name to kind
                showTab(WritingToolsView.Tab.STORY)
            })
            addView(cell("+", context.getString(R.string.writing_meter_more, name, label), 1f, value < Meters.MAX) { change(1) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(gap / 2, 0, gap / 2, 0) })
    }
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(gap, 0, gap, gap)
        addView(TextView(context).apply {
            text = "$name · " + Meters.words(context, meter)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ColorUtils.setAlphaComponent(textColor, 200))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(gap, gap / 2, gap, gap / 2)
        })
        addView(row)
    }
}

/** what [name] could say with her [kind] as it is now, a tap puts it in */
private fun WritingToolsView.showMeterLines(state: Scenes.State, story: SceneStory, name: String, kind: MeterKind) {
    val lines = Meters.lines(context, state, story, name, kind, spicyAllowed())
    if (lines.isEmpty()) {
        content.addView(hint(R.string.writing_meter_no_lines))
        return
    }
    val money = Ledger.amounts(context, state.scene)
    val focus = state.scene?.partners?.indexOf(name) ?: 0
    val flow = FlowLayout(context)
    lines.forEach { line ->
        val text = Scenes.fill(line, state.scene, focus, money)
        flow.addView(chip(text, false, wrap = true) {
            insertSaidBy(name, text)
            // a line of hers is her turn, a group chat knows that already
            if (!GroupChat.isOn(state.scene, story) && Turns.isGroup(state.scene)) Story.change(context) { Turns.take(it, name) }
        }, flowParams())
    }
    content.addView(flow)
}
