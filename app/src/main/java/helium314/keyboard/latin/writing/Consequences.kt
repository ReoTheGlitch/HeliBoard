// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.text.format.DateUtils
import helium314.keyboard.latin.R
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * When a plan or a debt comes due by itself: after so many more [events] of the story (none left: now), or at the time
 * [at]. That is a moment ("in 1 hour"), or with [wall] what the clock shows wherever the phone is then ("tomorrow at 9").
 * [set] is when it was chosen, to notice a changed clock.
 */
data class DueWhen(val at: Long = 0, val wall: Boolean = false, val set: Long = 0, val events: Int? = null)

/** the plans and debts that come due by themselves; nothing runs for it, it is looked at when the panel shows something */
object Consequences {
    const val LATER_EVENTS = 3
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
    /** 2024, a phone that shows less does not know the time yet */
    private const val CLOCK_WORKS = 1_704_067_200_000L
    /** clocks are corrected by a bit all the time */
    private const val CLOCK_JUMP = 5 * MINUTE
    /** in the prompt of the AI */
    private const val MOST = 3
    private const val BUDGET = 120

    /** something that is due: the [plan] or [debt] at [index] of its list */
    data class Now(val index: Int, val plan: Plan? = null, val debt: Debt? = null) {
        fun text(money: (Double) -> String): String = plan?.let { it.text.ifBlank { it.time }.trim() }
            ?: debt!!.let { d -> listOf(d.what.trim(), Ledger.remaining(d).let { if (it > 0) money(it) else "" }).filter { it.isNotEmpty() }.joinToString(" ") }
        val dueWhen get() = plan?.dueWhen ?: debt?.dueWhen
    }

    // ---------- choosing ----------
    fun inOneHour(now: Long) = DueWhen(now + HOUR, set = now)
    fun afterEvents(count: Int, now: Long) = DueWhen(set = now, events = count)
    fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, now: Long): DueWhen {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(year, month, day, hour, minute) }
        return DueWhen(utc.timeInMillis, wall = true, set = now)
    }

    /** 21:00, or 23:00 when it is evening already; then it is only later */
    fun tonight(now: Long): DueWhen {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        val minutes = c[Calendar.HOUR_OF_DAY] * 60 + c[Calendar.MINUTE]
        if (minutes >= 22 * 60 + 30) return inOneHour(now)
        return at(c[Calendar.YEAR], c[Calendar.MONTH], c[Calendar.DAY_OF_MONTH], if (minutes >= 20 * 60 + 30) 23 else 21, 0, now)
    }

    /** 9:00 on the next day, for someone who is still up that is after sleeping */
    fun tomorrow(now: Long): DueWhen {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        if (c[Calendar.HOUR_OF_DAY] >= 4) c.add(Calendar.DAY_OF_MONTH, 1)
        return at(c[Calendar.YEAR], c[Calendar.MONTH], c[Calendar.DAY_OF_MONTH], 9, 0, now)
    }

    /** later again, by what it waited for: some events, an hour for what happens, a day for money */
    fun later(item: Now, now: Long): DueWhen = when {
        item.dueWhen?.events != null -> afterEvents(LATER_EVENTS, now)
        item.debt != null -> tomorrow(now)
        else -> inOneHour(now)
    }

    // ---------- checking ----------
    /** the moment of [due] in the time zone the phone is in now */
    fun moment(due: DueWhen): Long {
        if (!due.wall) return due.at
        val zone = TimeZone.getDefault()
        return due.at - zone.getOffset(due.at - zone.rawOffset)
    }

    fun isDue(due: DueWhen?, now: Long = System.currentTimeMillis()): Boolean =
        due != null && if (due.events != null) due.events <= 0 else now >= moment(due)

    /** what is due now, the plans first */
    fun now(story: SceneStory, now: Long = System.currentTimeMillis()): List<Now> =
        story.timeline.withIndex().filter { (_, plan) -> !plan.done && isDue(plan.dueWhen, now) }.map { (i, plan) -> Now(i, plan = plan) } +
            story.debts.withIndex().filter { (_, debt) -> !debt.paid && isDue(debt.dueWhen, now) }.map { (i, debt) -> Now(i, debt = debt) }

    /** the story after a change from [old]: each new event brings what waits for events closer, a last one that is removed puts it back */
    fun counted(old: SceneStory, new: SceneStory): SceneStory {
        val step = new.recap.size - old.recap.size
        if (step == 0 || step < 0 && new.recap != old.recap.dropLast(-step)) return new
        // what is only chosen in this change starts to wait after it
        val waited = (old.timeline.map { it.dueWhen } + old.debts.map { it.dueWhen }).toSet()
        return withDue(new) { due -> if (due.events != null && due in waited) due.copy(events = due.events - step) else due }
    }

    /**
     * After the clock was set back (or was not set when something was chosen) it comes after the time it had left when it
     * was chosen, not in a year; a day and time of the clock stays that time of the day.
     */
    fun withClock(story: SceneStory, now: Long): SceneStory = withDue(story) { due ->
        val shift = now - due.set
        if (due.events != null || due.set <= 0 || now < CLOCK_WORKS || due.set >= CLOCK_WORKS && shift >= -CLOCK_JUMP) due
        else due.copy(set = now, at = due.at + if (due.wall) (shift.toDouble() / DAY).roundToLong() * DAY else shift)
    }

    /** looks at the clock for the active scene, before what is due is shown */
    fun check(context: Context) {
        val scene = Scenes.load(context).scene ?: return
        val story = Story.of(context, scene)
        if (scene.id.isNotEmpty() && withClock(story, System.currentTimeMillis()) != story)
            Story.update(context, scene.id) { withClock(it, System.currentTimeMillis()) }
    }

    private fun withDue(story: SceneStory, change: (DueWhen) -> DueWhen) = story.copy(
        timeline = story.timeline.map { plan -> plan.dueWhen?.let { plan.copy(dueWhen = change(it)) } ?: plan },
        debts = story.debts.map { debt -> debt.dueWhen?.let { debt.copy(dueWhen = change(it)) } ?: debt },
    )

    // ---------- what happens ----------
    /** the plan at [index] is done and is what happened last */
    fun happened(story: SceneStory, index: Int): SceneStory {
        val plan = story.timeline.getOrNull(index) ?: return story
        return story.copy(recap = story.recap + Now(index, plan).text { "" },
            timeline = story.timeline.mapIndexed { i, p -> if (i == index) p.copy(done = true) else p })
    }

    /** the debt at [index] stays open, but [event] happened */
    fun notPaid(story: SceneStory, index: Int, event: String): SceneStory = story.copy(recap = story.recap + event,
        debts = story.debts.mapIndexed { i, d -> if (i == index) d.copy(dueWhen = null) else d })

    fun postponed(story: SceneStory, item: Now, due: DueWhen): SceneStory =
        if (item.plan != null) story.copy(timeline = story.timeline.mapIndexed { i, p -> if (i == item.index) p.copy(dueWhen = due) else p })
        else story.copy(debts = story.debts.mapIndexed { i, d -> if (i == item.index) d.copy(dueWhen = due) else d })

    // ---------- texts ----------
    /** "21:00", "Wed, Dec 23, 9:00 AM", "after 3 more events" or "now" */
    fun label(context: Context, due: DueWhen, now: Long = System.currentTimeMillis()): String = when {
        isDue(due, now) -> context.getString(R.string.writing_due_now_short)
        due.events != null -> context.resources.getQuantityString(R.plurals.writing_due_events, due.events, due.events)
        else -> moment(due).let { moment ->
            DateUtils.formatDateTime(context, moment, DateUtils.FORMAT_SHOW_TIME or if (DateUtils.isToday(moment)) 0
                else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
        }
    }

    /** " · ⏳ 21:00" after a plan or debt, nothing when it does not come by itself */
    fun suffix(context: Context, due: DueWhen?) = due?.let { " · ⏳ " + label(context, it) }.orEmpty()

    /** for the AI: "Happening right now: dad comes home." and "Due now and not paid: rent $800." */
    fun forAi(story: SceneStory, currency: String, now: Long = System.currentTimeMillis()): String =
        now(story, now).take(MOST).joinToString("\n") { item ->
            val text = item.text { Ledger.format(it, currency) }.trimEnd('.')
            (if (item.plan != null) "Happening right now: " else "Due now and not paid: ") +
                (if (text.length <= BUDGET) text else text.take(BUDGET - 1).substringBeforeLast(' ') + "…") + "."
        }

    /** all that [forAi] could say at some time, to look for someone under 18 */
    fun allText(story: SceneStory): String = (story.timeline.filter { it.dueWhen != null }.flatMap { listOf(it.time, it.text) } +
        story.debts.filter { it.dueWhen != null }.map { it.what }).joinToString("\n")
}
