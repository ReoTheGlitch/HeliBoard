// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.writing.Dice.Kind
import helium314.keyboard.latin.writing.SceneBuilder.Person
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** truth or dare, and what happens next */
@RunWith(RobolectricTestRunner::class)
class DiceTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val group = Scene("Party", "Jake", listOf("Mia", "Dana", "Bob"), "r")
    private fun card(name: String, gender: String) = Card(id = name, kind = CardKind.CHARACTER, title = name, fields = mapOf("name" to name, "gender" to gender))
    private val cards = listOf(card("Bob", "Male"))

    private fun cast(scene: Scene = group, story: SceneStory = SceneStory(), notes: List<Partner> = emptyList(), burn: Boolean = false, spicy: Boolean = true,
                     app: String? = null) = PlayCast.of(Scenes.State(listOf(scene), 0, 0), story, cards, notes, app, !burn, spicy)
    private fun pair(cast: PlayCast, one: String, two: String) = Dice.pairs(cast, 0).first { it.one.name == one && it.two.name == two }
    private fun fitting(cast: PlayCast, one: String, two: String, kind: Kind = Kind.DARE) = Dice.fitting(Dice.lines(context, kind), cast, listOf(pair(cast, one, two)))
    private fun List<PlayLine>.kinks() = flatMap { it.kinks }.toSet()

    @Test
    fun theFiles() {
        val tags = listOf("one", "two", "other").flatMap { listOf("$it man", "$it woman") }.toSet()
        mapOf(Kind.TRUTH to 150, Kind.DARE to 200, Kind.TWIST to 100).forEach { (kind, count) ->
            val lines = Dice.lines(context, kind)
            assertTrue(lines.size >= count, "$kind ${lines.size}")
            assertEquals((0..5).toSet(), lines.map { it.heat }.toSet())
            assertEquals(lines.map { it.heat }.sorted(), lines.map { it.heat })
            lines.forEach { line ->
                assertEquals(emptySet(), line.tags - tags, line.text)
                assertFalse("one man" in line.tags && "two man" in line.tags, line.text)
                assertTrue("{other}" in line.text || line.tags.none { it.startsWith("other") }, line.text)
                assertFalse(Regex("\\{(?!one\\}|two\\}|other\\})").containsMatchIn(line.text), line.text)
            }
            PlayLinesTest.check(PlayLines.load(context, kind.file))
        }
    }

    @Test
    fun whoAsksWhom() {
        val pairs = Dice.pairs(cast(), 1)
        assertEquals("Jake" to "Dana", pairs[0].let { it.one.name to it.two.name })
        assertEquals("Dana" to "Jake", pairs[1].let { it.one.name to it.two.name })
        assertEquals(10, pairs.size) // 12 without Jake and Bob
        assertTrue(pairs.none { it.one.man && it.two.man })
        assertEquals(emptyList(), Dice.pairs(cast(Scene("s", "Jake", listOf("Bob"))), 0))
        // no scene yet
        assertEquals(listOf(Dice.Pair(Person("", true), Person("", false)), Dice.Pair(Person("", false), Person("", true))),
            Dice.pairs(PlayCast.of(Scenes.State(emptyList(), 0, 0), SceneStory(), cards, emptyList(), null, true, true), 0))
    }

    @Test
    fun rightPeople() {
        val cast = cast()
        fitting(cast, "Mia", "Jake").forEach { assertTrue("two woman" !in it.tags && "one man" !in it.tags, it.text) }
        assertTrue(fitting(cast, "Mia", "Dana").any { "one woman" in it.tags && "two woman" in it.tags })
        // two people: nobody else is in it
        assertTrue(fitting(cast(group.copy(partners = listOf("Mia"))), "Jake", "Mia").none { "{other}" in it.text })
        // never two men with each other: Bob is not the other one of Jake
        val prefs = context.prefs()
        Kind.entries.forEach { kind ->
            repeat(150) { seed ->
                val roll = assertNotNull(Dice.roll(kind, Dice.lines(context, kind), cast, Dice.pairs(cast, 0), "r", "the man", "the woman", prefs, Random(seed)))
                assertFalse(roll.pair.one.man && roll.pair.two.man)
                assertFalse("{" in roll.text, roll.text)
                if (roll.pair.two.name == "Jake") assertFalse("Bob" in roll.text, roll.text)
                if (roll.pair.two.name == "Bob") assertFalse("Jake" in roll.text && roll.pair.one.name != "Jake", roll.text)
            }
        }
    }

    @Test
    fun okayWithAll() {
        val all = fitting(cast(), "Jake", "Mia")
        assertTrue("anal" in all.kinks() && all.kinks().none { it in PlayCast.HARD })
        val mia = Partner(name = "Mia", kinks = mapOf("anal" to KinkAnswer.NO, "choking" to KinkAnswer.YES, "cnc" to KinkAnswer.MAYBE))
        val dana = Partner(name = "Dana", limits = "no toys", kinks = mapOf("group" to KinkAnswer.NO))
        val cast = cast(notes = listOf(mia, dana))
        val okay = fitting(cast, "Jake", "Mia")
        assertTrue("choking" in okay.kinks() && "toys" in okay.kinks())
        assertTrue("anal" !in okay.kinks() && "cnc" !in okay.kinks()) // a maybe is no yes
        // Dana is not in a dare for Mia, but the ones with her are out where she said no
        assertTrue(okay.none { "threesome" in it.kinks && "other woman" in it.tags })
        assertTrue("toys" !in fitting(cast, "Mia", "Dana").kinks())
        assertTrue("choking" !in fitting(cast, "Jake", "Dana").kinks())
        // she is played by somebody with another name, in this app
        val app = cast(notes = listOf(Partner(name = "Sara", apps = listOf("chat"), limits = "no oral", kinks = mapOf("choking" to KinkAnswer.YES))), app = "chat")
        assertTrue(fitting(app, "Jake", "Mia").kinks().let { "oral" !in it && "choking" in it })
    }

    @Test
    fun heatAndSpicy() {
        val story = SceneStory(heat = 1, partnerHeat = mapOf("Mia" to 4), slowBurn = true)
        val cast = cast(story = story, burn = true)
        assertEquals(4, fitting(cast, "Jake", "Mia").filter { "{other}" !in it.text }.maxOf { it.heat })
        assertEquals(1, fitting(cast, "Mia", "Dana").maxOf { it.heat })
        assertEquals(PlayLines.CLEAN, fitting(cast(spicy = false), "Jake", "Mia").maxOf { it.heat })
    }

    @Test
    fun noRepeats() {
        val cast = cast(group.copy(partners = listOf("Mia")), SceneStory(slowBurn = true), burn = true)
        val pairs = listOf(pair(cast, "Jake", "Mia"))
        val lines = Dice.lines(context, Kind.TRUTH)
        context.prefs().edit().clear().commit()
        val count = Dice.fitting(lines, cast, pairs).size
        val rolls = (1..count).map { Dice.roll(Kind.TRUTH, lines, cast, pairs, "r", "", "", context.prefs())!!.text }
        assertEquals(count, rolls.toSet().size)
    }

    @Test
    fun addedAndUndone() {
        val roll = Dice.Roll("r", Kind.TWIST, Dice.Pair(Person("Jake", true), Person("Mia", false)), "the lights go off", 0)
        val story = SceneStory(recap = listOf("they kissed"), timeline = listOf(Plan("Friday", "dinner"), Plan("", "rain", dueWhen = DueWhen(events = 1))))
        val event = Dice.added(story, roll, false)
        assertEquals(listOf("they kissed", "the lights go off"), event.recap)
        assertEquals(story, Dice.undone(event, roll.copy(added = true)))
        val later = event.copy(recap = event.recap + "more")
        assertEquals(later, Dice.undone(later, roll.copy(added = true)))
        val plan = Dice.added(story, roll, true)
        assertEquals(Plan("", "the lights go off"), plan.timeline.last())
        assertEquals(story, Dice.undone(plan, roll.copy(added = true, plan = true)))
        assertFalse(Dice.canUndo(story, roll.copy(added = true, plan = true)))
    }

    /** a scene that says someone is under 18 gets nothing at all */
    @Test fun nothingForUnderage() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        fun any(her: String): Boolean {
            Scenes.save(context, Scenes.State(listOf(Scene("s", "Jake", listOf(her))), 0, 0))
            val cast = PlayCast.of(context, null, true)
            return Dice.Kind.entries.any { Dice.fitting(Dice.lines(context, it), cast, Dice.pairs(cast, 0)).isNotEmpty() } ||
                ClientRequests.fitting(PlayLines.load(context, ClientRequests.FILE).getValue("request"), cast, cast.woman!!).isNotEmpty()
        }
        assertTrue(any("Mia"))
        assertTrue(!any("Mia 16"))
    }
}
