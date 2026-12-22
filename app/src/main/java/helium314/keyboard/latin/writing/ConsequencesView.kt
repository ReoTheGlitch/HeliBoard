// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.R

private const val SHOWN = 2

/** "⏰ now: dad comes home" */
internal fun WritingToolsView.nowText(item: Consequences.Now): String =
    context.getString(R.string.writing_due_now, item.text { Ledger.format(it, Ledger.currency(context)) })

/** on top of the story tab: what came due, each with a tap for that it happened and one for later; holding changes it */
internal fun WritingToolsView.showConsequences(story: SceneStory) {
    val due = Consequences.now(story)
    fun change(change: (SceneStory) -> SceneStory) {
        Story.change(context, change)
        showTab(WritingToolsView.Tab.STORY)
    }
    val shown = if (allDue) due else due.take(SHOWN)
    shown.forEach { item ->
        val edit = { editStory(if (item.plan != null) StoryEditActivity.Kind.PLAN else StoryEditActivity.Kind.DEBT, item.index) }
        val flow = FlowLayout(context)
        flow.addView(message(nowText(item)).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(gap, 0, gap, 0)
            minHeight = (36 * resources.displayMetrics.density).toInt() // in the middle of the chips
            setOnLongClickListener { edit(); true }
        }, flowParams())
        if (item.plan != null) flow.addView(chip(context.getString(R.string.writing_due_happened), true) {
            change { Consequences.happened(it, item.index) }
        }, flowParams())
        else {
            flow.addView(chip("✓ " + context.getString(R.string.writing_story_debt_paid), true) {
                change { Ledger.withPaid(it, item.index, true) }
            }, flowParams())
            flow.addView(chip(context.getString(R.string.writing_due_not_paid), false) {
                change { Consequences.notPaid(it, item.index, context.getString(R.string.writing_due_not_paid_event, item.text { m -> Ledger.format(m, Ledger.currency(context)) })) }
            }, flowParams())
        }
        val later = when {
            item.dueWhen?.events != null -> R.string.writing_due_later_events
            item.debt != null -> R.string.writing_due_later_tomorrow
            else -> R.string.writing_due_later_hour
        }
        flow.addView(chip(context.getString(later, Consequences.LATER_EVENTS), false) {
            change { Consequences.postponed(it, item, Consequences.later(item, System.currentTimeMillis())) }
        }.apply { setOnLongClickListener { edit(); true } }, flowParams())
        content.addView(flow)
    }
    // the section it is in may be folded or hidden
    if (due.size > shown.size) content.addView(message(context.getString(R.string.writing_due_more, due.size - shown.size)).apply {
        setPadding(gap, gap * 2, gap, gap * 2)
        setOnClickListener { feedback(it); allDue = true; showTab(WritingToolsView.Tab.STORY) }
    })
}
