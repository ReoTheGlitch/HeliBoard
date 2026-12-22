// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.json.JSONObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.Calendar
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** plans and debts that come due by themselves, see [Consequences] */
@RunWith(RobolectricTestRunner::class)
class ConsequencesTest {
    private val context = RuntimeEnvironment.getApplication()
    private val hour = 60 * 60 * 1000L
    private val day = 24 * hour
    private val zone = TimeZone.getDefault()
    @After fun zoneBack() = TimeZone.setDefault(zone)

    /** the moment the clock shows this, in the zone of the phone */
    private fun time(day: Int, hour: Int, minute: Int = 0, month: Int = Calendar.DECEMBER) =
        Calendar.getInstance().apply { clear(); set(2026, month, day, hour, minute) }.timeInMillis

    private fun plan(due: DueWhen?) = SceneStory(timeline = listOf(Plan("Friday", "dad comes home", dueWhen = due)))

    @Test
    fun times() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val now = time(22, 14)
        assertFalse(Consequences.isDue(null, now))
        assertTrue(Consequences.now(plan(null), Long.MAX_VALUE).isEmpty()) // a text alone never comes by itself
        assertFalse(Consequences.isDue(Consequences.inOneHour(now), now + hour - 1))
        assertTrue(Consequences.isDue(Consequences.inOneHour(now), now + hour))
        assertEquals(time(22, 21), Consequences.moment(Consequences.tonight(now)))
        assertEquals(time(22, 23), Consequences.moment(Consequences.tonight(time(22, 20, 45))))
        assertEquals(time(23, 0), Consequences.moment(Consequences.tonight(time(22, 23))))
        assertEquals(time(23, 9), Consequences.moment(Consequences.tomorrow(now)))
        assertEquals(time(23, 9), Consequences.moment(Consequences.tomorrow(time(23, 1)))) // still up
        // over the change to summer time (Mar 29) it is 9:00 too
        assertEquals(time(29, 9, month = Calendar.MARCH), Consequences.moment(Consequences.tomorrow(time(28, 14, month = Calendar.MARCH))))
    }

    @Test
    fun anotherTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val now = time(22, 14)
        val tomorrow = Consequences.tomorrow(now)
        val soon = Consequences.inOneHour(now)
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        // tomorrow at 9 is what the clock shows there, an hour is an hour
        assertEquals(time(23, 9), Consequences.moment(tomorrow))
        assertTrue(Consequences.isDue(soon, now + hour))
        assertEquals(plan(tomorrow), Consequences.withClock(plan(tomorrow), now + hour))
    }

    @Test
    fun changedClock() {
        val now = time(22, 14)
        fun corrected(due: DueWhen, to: Long) = Consequences.withClock(plan(due), to).timeline[0].dueWhen!!
        // chosen while the clock was a year ahead
        val ahead = now + 365 * day
        assertEquals(DueWhen(now + hour, set = now), corrected(Consequences.inOneHour(ahead), now))
        val tomorrow = corrected(Consequences.tomorrow(ahead), now)
        assertEquals(time(23, 9), Consequences.moment(tomorrow))
        // a small correction, or time that passed, changes nothing
        for (to in listOf(now - 60_000, now, now + 40 * day))
            assertEquals(Consequences.inOneHour(now), corrected(Consequences.inOneHour(now), to))
        // the clock of a phone that was empty: waits for the real time
        assertEquals(Consequences.inOneHour(now), corrected(Consequences.inOneHour(now), 5 * hour))
        assertFalse(Consequences.isDue(Consequences.inOneHour(now), 5 * hour))
        assertEquals(DueWhen(now + hour, set = now), corrected(Consequences.inOneHour(5 * hour), now))
        // a clock that jumps ahead and back: it was only shown early
        assertTrue(Consequences.isDue(Consequences.inOneHour(now), ahead))
        assertFalse(Consequences.isDue(Consequences.inOneHour(now), now))
        assertEquals(DueWhen(events = 2, set = ahead), corrected(DueWhen(events = 2, set = ahead), now))
    }

    @Test
    fun afterEvents() {
        val waiting = DueWhen(events = 2)
        Story.update(context, "e") { SceneStory(recap = listOf("a"), timeline = listOf(Plan("", "dad", dueWhen = waiting)), debts = listOf(Debt("rent", 5.0, dueWhen = waiting))) }
        val story = { Story.loadAll(context)["e"]!! }
        Story.update(context, "e") { it.copy(recap = it.recap + "b") }
        Story.update(context, "e") { it.copy(heat = 2) }
        Story.update(context, "e") { it.copy(recap = listOf("A", "b")) } // changed, not new
        assertEquals(1, story().timeline[0].dueWhen!!.events)
        assertTrue(Consequences.now(story()).isEmpty())
        // one that did not happen after all
        Story.update(context, "e") { it.copy(recap = it.recap + "c") }
        assertEquals(2, Consequences.now(story()).size)
        Story.update(context, "e") { it.copy(recap = it.recap.dropLast(1)) }
        assertTrue(Consequences.now(story()).isEmpty())
        // old ones that are removed don't move it away
        Story.update(context, "e") { it.copy(recap = it.recap.drop(1)) }
        assertEquals(1, story().debts[0].dueWhen!!.events)
    }

    @Test
    fun happenedOrNot() {
        val now = time(22, 14)
        val due = Consequences.inOneHour(now - hour)
        val story = SceneStory(recap = listOf("a"), timeline = listOf(Plan("", "x"), Plan("Friday", "", dueWhen = due), Plan("", "done", true, due)),
            debts = listOf(Debt("rent", 800.0, "Friday", part = 100.0, dueWhen = due), Debt("old", 5.0, paid = true, dueWhen = due)))
        val items = Consequences.now(story, now)
        assertEquals(listOf(1, 0), items.map { it.index })
        assertEquals(listOf("Friday", "rent $700"), items.map { i -> i.text { Ledger.format(it, "$") } })
        val happened = Consequences.happened(story, 1)
        assertEquals(listOf("a", "Friday"), happened.recap)
        assertTrue(happened.timeline[1].done)
        val notPaid = Consequences.notPaid(story, 0, "no rent")
        assertEquals(listOf("a", "no rent"), notPaid.recap)
        assertEquals(700.0, Ledger.owed(notPaid))
        assertEquals(1, Consequences.now(notPaid, now).size)
        assertTrue(items.none { Consequences.now(Consequences.postponed(story, it, Consequences.later(it, now)), now).contains(it) })
        assertEquals(3, Consequences.later(Consequences.Now(0, Plan("", "x", dueWhen = DueWhen(events = 0))), now).events)
        // editing keeps it
        assertEquals(due, Ledger.edited(story, 0, story.debts[0].copy(amount = 900.0), false).debts[0].dueWhen)
    }

    @Test
    fun saved() {
        val story = SceneStory(timeline = listOf(Plan("Friday", "dad", dueWhen = DueWhen(5, true, 3)), Plan("", "x", dueWhen = DueWhen(events = -1)), Plan("at 9", "y")),
            debts = listOf(Debt("rent", 1.0, "Friday", dueWhen = DueWhen(7, set = 1))))
        assertEquals(story, Story.fromJson(JSONObject(Story.toJson(mapOf("a" to story)).toString()))["a"])
        var broken = 0
        val odd = Story.fromJson(JSONObject("""{"scenes":{"a":{"timeline":[{"text":"a","dueWhen":"soon"},{"text":"b","dueWhen":{}},{"text":"c","dueWhen":null},{"text":"d"}]}}}""")) { broken++ }
        assertEquals(listOf("a", "b", "c", "d").map { Plan("", it) }, odd["a"]!!.timeline)
        assertEquals(2, broken)
    }

    @Test
    fun recapAndAi() {
        val scene = Scene("s", "Jake", listOf("Mia"))
        val due = DueWhen(events = 0)
        val story = SceneStory(timeline = listOf(Plan("", "dad comes home.", dueWhen = due), Plan("Sunday", "party")), debts = listOf(Debt("rent", 800.0, dueWhen = due)))
        val summary = WhereWereWe.summary(scene, story, 0, "")
        assertEquals(listOf(0, 0), summary.now.map { it.index })
        assertEquals("party", summary.plan!!.text) // not the one that is on top already
        assertEquals("Happening right now: dad comes home.\nDue now and not paid: rent $800.", Consequences.forAi(story, "$"))
        assertEquals("", Consequences.forAi(plan(null), "$"))
        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        Story.change(context) { story }
        val setting = ReplyIdeas.setting(context, ReplyIdeas.Message("hi", "Mia"), true)
        assertTrue("Happening right now: dad comes home." in ReplyIdeas.build("hi", "Mia", setting, true))
        // someone under 18 in it is found, also where the prompt would be cut
        assertFalse(AdultsOnly.sceneSaysUnderage(scene, emptyList(), story, ""))
        val young = plan(DueWhen(events = 3)).let { s -> s.copy(timeline = s.timeline.map { it.copy(text = "x ".repeat(200) + "she is 16") }) }
        assertTrue(AdultsOnly.sceneSaysUnderage(scene, emptyList(), young, ""))
        for (amount in 1..20) for (currency in listOf("$", "EUR")) {
            val text = Consequences.forAi(SceneStory(debts = listOf(Debt("Rent", amount.toDouble(), dueWhen = due))), currency)
            assertFalse(LlmPrompts.involvesMinors(text), text)
        }
        assertNull(plan(null).timeline[0].dueWhen)
    }
}
