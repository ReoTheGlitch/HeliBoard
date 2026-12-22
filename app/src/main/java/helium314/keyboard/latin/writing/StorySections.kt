// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs

/**
 * A part of the story tab. When what [content] adds starts with a heading, a tap on it folds the section to one row with
 * its title and [summary]; without a heading it is always shown as it is. [folded] is how it is until the user taps.
 * A [summary] of null: there is nothing to show at all now.
 */
internal class StorySection(val id: String, val titleId: Int, val summary: () -> String? = { "" }, val folded: Boolean = false,
                            val content: () -> Unit)

/** which sections of the story tab are folded or hidden and their order, by their ids; one that is not known yet is shown */
object StorySections {
    /** "id=1" folded or "id=0" not, only of those the user tapped */
    private const val PREF_FOLDED = "writing_story_folded"
    private const val PREF_HIDDEN = "writing_story_hidden"
    private const val PREF_ORDER = "writing_story_order"

    private fun list(context: Context, pref: String) =
        context.prefs().getString(pref, null).orEmpty().split(',').filter { it.isNotEmpty() }

    private fun save(context: Context, pref: String, list: List<String>) = context.prefs().edit { putString(pref, list.joinToString(",")) }

    fun isFolded(context: Context, id: String, default: Boolean): Boolean = when {
        "$id=1" in list(context, PREF_FOLDED) -> true
        "$id=0" in list(context, PREF_FOLDED) -> false
        else -> default
    }

    fun setFolded(context: Context, id: String, folded: Boolean) =
        save(context, PREF_FOLDED, list(context, PREF_FOLDED).filter { it.substringBefore('=') != id } + (id + if (folded) "=1" else "=0"))

    fun hidden(context: Context): Set<String> = list(context, PREF_HIDDEN).toSet()

    fun setHidden(context: Context, id: String, hidden: Boolean) =
        save(context, PREF_HIDDEN, list(context, PREF_HIDDEN).filter { it != id } + if (hidden) listOf(id) else emptyList())

    /** [ids] in the user's order */
    fun ordered(context: Context, ids: List<String>): List<String> = merged(list(context, PREF_ORDER), ids).filter { it in ids }

    /** moves [id] before the section shown above it ([up]) or after the one below */
    fun move(context: Context, ids: List<String>, id: String, up: Boolean) {
        val shown = ordered(context, ids)
        val other = shown.getOrNull(shown.indexOf(id) + if (up) -1 else 1) ?: return
        val all = merged(list(context, PREF_ORDER), ids).toMutableList()
        val from = all.indexOf(id)
        val to = all.indexOf(other)
        all.removeAt(from)
        all.add(to, id)
        save(context, PREF_ORDER, all)
    }

    /** the [saved] order with those of [ids] that are new in it after the one they come after in [ids] */
    internal fun merged(saved: List<String>, ids: List<String>): List<String> {
        if (saved.isEmpty()) return ids
        val all = saved.distinct().toMutableList() // also those of another version of the app
        ids.forEachIndexed { i, id ->
            if (id !in all) all.add(ids.take(i).lastOrNull()?.let { all.indexOf(it) + 1 } ?: 0, id)
        }
        return all
    }

    fun isChanged(context: Context) = listOf(PREF_FOLDED, PREF_HIDDEN, PREF_ORDER).any { list(context, it).isNotEmpty() }

    /** as in the beginning: all shown, in the first order */
    fun reset(context: Context) = context.prefs().edit { remove(PREF_FOLDED); remove(PREF_HIDDEN); remove(PREF_ORDER) }

    // ---------- summaries ----------
    /** "the first · +2" */
    private fun first(texts: List<String>) = texts.firstOrNull().orEmpty() + if (texts.size > 1) " · +${texts.size - 1}" else ""

    fun heat(context: Context, story: SceneStory): String {
        val heat = story.heat.coerceIn(0, Story.MAX_HEAT)
        return "🔥".repeat(heat).ifEmpty { "❄" } + " " + context.resources.getStringArray(R.array.writing_heat_stages).getOrElse(heat) { "" }
    }

    /** who has the attention and who was left out; null when there is only one partner */
    fun turns(context: Context, scene: Scene?, story: SceneStory): String? {
        if (!Turns.isGroup(scene)) return null
        val now = story.turns.lastOrNull()?.let { context.getString(R.string.writing_turns_now, it) }
        return (listOfNotNull(now) + Turns.partners(scene).filter { Turns.isWaiting(scene, story, it) }.map { "⏳ $it" }).joinToString(" · ")
    }

    fun recap(story: SceneStory): String = story.recap.lastOrNull().orEmpty()

    fun timeline(story: SceneStory): String =
        first(story.timeline.filter { !it.done }.map { p -> listOf(p.time, p.text).filter { it.isNotBlank() }.joinToString(" · ") })

    fun people(context: Context, scene: Scene?, story: SceneStory): String = Story.people(scene, story).size
        .let { if (it == 0) "" else context.resources.getQuantityString(R.plurals.writing_section_people_count, it, it) }

    fun secrets(story: SceneStory): String = first(story.secrets.map { it.text })

    /** "owed $800 · Friday", else what is in hand, what she saves for or who pays */
    fun money(context: Context, story: SceneStory): String {
        val currency = Ledger.currency(context)
        val owed = Ledger.owed(story)
        val cash = Ledger.cash(story)
        return when {
            // someone waits for an answer
            story.request != null -> "📩 ${story.request.client.name} · ${Ledger.format(story.request.price, currency)}"
            owed > 0 -> {
                val open = story.debts.filter { !it.goal && Ledger.remaining(it) > 0 }
                val due = open.firstNotNullOfOrNull { d -> d.due.trim().ifEmpty { d.dueWhen?.let { Consequences.label(context, it) } } }
                listOfNotNull(context.getString(R.string.writing_section_owed, Ledger.format(owed, currency)), due).joinToString(" · ")
            }
            cash > 0 -> context.getString(R.string.writing_section_cash, Ledger.format(cash, currency))
            else -> story.debts.firstOrNull { it.goal && !it.paid }?.let { "🎯 ${it.what} ${Ledger.format(it.amount, currency)}" }
                ?: first(story.clients.map { "👤 " + it.name })
        }
    }
}

private fun WritingToolsView.foldMark(folded: Boolean) =
    if (!folded) "▾ " else if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "◂ " else "▸ "

/** the sections in the user's order without the hidden ones, and a way to change that */
internal fun WritingToolsView.showSections(sections: List<StorySection>) {
    val hidden = StorySections.hidden(context)
    StorySections.ordered(context, sections.map { it.id }).filter { it !in hidden }.forEach { id -> showSection(sections.first { it.id == id }) }
    val flow = FlowLayout(context)
    // those of another version of the app can't be brought back here
    val count = sections.count { it.id in hidden }
    val label = context.getString(R.string.writing_sections)
    flow.addView(chip(if (count == 0) label else label + " · " + context.getString(R.string.writing_sections_hidden, count), false) {
        editSections(sections)
        scrollToTop()
    }, flowParams())
    content.addView(flow)
}

private fun WritingToolsView.showSection(section: StorySection) {
    fun fold(folded: Boolean) {
        StorySections.setFolded(context, section.id, folded)
        showTab(WritingToolsView.Tab.STORY)
    }
    if (StorySections.isFolded(context, section.id, section.folded)) {
        val summary = section.summary() ?: return
        content.addView(foldedRow(context.getString(section.titleId), summary) { fold(false) })
        return
    }
    val start = content.childCount
    section.content()
    val heading = (content.getChildAt(start) as? TextView)?.takeIf { it.tag == WritingToolsView.HEADING } ?: return
    val title = heading.text
    heading.apply {
        text = foldMark(false) + title
        contentDescription = context.getString(R.string.writing_section_fold, title)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = (36 * density).toInt()
        setOnClickListener { feedback(it); fold(true) }
    }
}

/** "▸ MONEY  owed $800 · Friday" */
private fun WritingToolsView.foldedRow(title: String, summary: String, unfold: () -> Unit) = TextView(context).apply {
    val label = foldMark(true) + title.uppercase()
    text = SpannableString(if (summary.isBlank()) label else "$label   ${summary.replace('\n', ' ')}").apply {
        setSpan(RelativeSizeSpan(0.86f), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(ColorUtils.setAlphaComponent(textColor, 160)), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    contentDescription = context.getString(R.string.writing_section_unfold, title, summary)
    typeface = mediumTypeface
    setTextColor(textColor)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    gravity = Gravity.CENTER_VERTICAL
    minHeight = (36 * density).toInt()
    setPadding(gap * 2, gap, gap * 2, gap)
    setOnClickListener { feedback(it); unfold() }
}

/** all sections: a tap hides or shows one, the arrows move it */
private fun WritingToolsView.editSections(sections: List<StorySection>) {
    if (WritingLock.isLocked(context.prefs()) || WritingLock.isPanic(context.prefs())) return showTab(tab)
    fun change(change: () -> Unit) {
        change()
        editSections(sections)
    }
    content.removeAllViews()
    val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    top.addView(chip(context.getString(R.string.writing_diary_back), true) { showStoryTop() }, rowParams())
    if (StorySections.isChanged(context))
        top.addView(chip(context.getString(R.string.writing_sections_reset), false) { change { StorySections.reset(context) } }, rowParams())
    addRow(top)
    content.addView(hint(R.string.writing_sections_help))
    val hidden = StorySections.hidden(context)
    val ids = sections.map { it.id }
    val ordered = StorySections.ordered(context, ids)
    ordered.forEachIndexed { i, id ->
        val title = context.getString(sections.first { it.id == id }.titleId)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(chip(if (id in hidden) title else "✓ $title", false) { change { StorySections.setHidden(context, id, id !in hidden) } }.apply {
            if (id in hidden) alpha = 0.5f
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            contentDescription = context.getString(if (id in hidden) R.string.writing_sections_show else R.string.writing_sections_hide, title)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(gap, gap, gap, gap) })
        row.addView(chip("↑", false) { change { StorySections.move(context, ids, id, up = true) } }.apply {
            setEnabledLook(i > 0)
            contentDescription = context.getString(R.string.writing_sections_up, title)
        }, rowParams())
        row.addView(chip("↓", false) { change { StorySections.move(context, ids, id, up = false) } }.apply {
            setEnabledLook(i < ordered.lastIndex)
            contentDescription = context.getString(R.string.writing_sections_down, title)
        }, rowParams())
        content.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
}
