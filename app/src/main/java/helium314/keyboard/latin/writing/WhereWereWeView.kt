// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.text.format.DateUtils
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R

/** in the other tabs: a chip that goes to the box in the story tab */
internal fun WritingToolsView.addWhereWereWeChip() {
    if (WhereWereWe.lastUsed(context) == null) return
    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    row.addView(chip(context.getString(R.string.writing_where), false) { showStoryTop() }, rowParams())
    addRow(row)
}

/** how the story stood, until it is dismissed or the panel is closed */
internal fun WritingToolsView.addWhereWereWeBox() {
    val time = WhereWereWe.lastUsed(context) ?: return
    val state = Scenes.load(context)
    val scene = state.scene
    val story = Story.of(context, scene)
    val summary = WhereWereWe.summary(scene, story, state.focus, QuickSwitch.current(context, packageName())?.recap.orEmpty())
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(ColorUtils.setAlphaComponent(textColor, 18), 12f)
        setPadding(padding, gap, padding, gap)
    }
    fun line(value: String, title: Boolean = false) = box.addView(TextView(context).apply {
        text = value
        setTextColor(if (title) textColor else ColorUtils.setAlphaComponent(textColor, 220))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (title) 15f else 14f)
        setPadding(gap, gap, gap, 0)
    })
    val ago = DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    line(context.getString(R.string.writing_where) + " · " + ago, title = true)
    if (summary.events.isNotEmpty()) line(summary.events.joinToString(" → "))
    if (summary.people.isNotEmpty()) line(summary.people)
    if (summary.heat > 0)
        line("🔥".repeat(summary.heat) + " " + resources.getStringArray(R.array.writing_heat_stages).getOrElse(summary.heat) { "" })
    scene?.partners?.getOrNull(state.focus)?.let { her -> story.feelings.meters[her]?.takeIf { !Meters.isUsual(it) }?.let { line("💞 $her " + Meters.words(context, it)) } }
    summary.plan?.let { p -> line("🕘 " + listOf(p.time, p.text).filter { it.isNotBlank() }.joinToString(" · ") + Consequences.suffix(context, p.dueWhen)) }
    if (summary.owed > 0) line(context.getString(R.string.writing_where_owed, Ledger.format(summary.owed, Ledger.currency(context))))
    if (summary.note.isNotEmpty()) line("📝 " + summary.note)
    val dismiss = {
        WhereWereWe.setUsed(context, listOfNotNull(scene?.id))
        showTab(tab)
    }
    val recap = Story.recapText(scene, story)
    val buttons = FlowLayout(context).apply { setPadding(0, 0, 0, 0) }
    if (recap.isNotEmpty()) buttons.addView(chip(context.getString(R.string.writing_story_paste_recap), false) {
        insertSaid(recap, hers = false)
        dismiss()
    }, flowParams())
    buttons.addView(chip(context.getString(R.string.writing_where_dismiss), false) { dismiss() }, flowParams())
    box.addView(buttons)
    content.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { setMargins(gap, gap, gap, gap) })
}
