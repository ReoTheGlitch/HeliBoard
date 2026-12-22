// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** what the slow burn leaves out while the heat is low */
@RunWith(RobolectricTestRunner::class)
class SlowBurnTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val scene = Scene("Rent", "Jake", listOf("Mia", "Dana"), "r")

    private fun heat(heat: Int, on: Boolean = true) {
        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        Story.update(context, "r") { it.copy(partnerHeat = mapOf("Mia" to heat), slowBurn = on) }
    }
    private fun now() = assertNotNull(SlowBurn.of(context))

    /** what was lifted stays for the next tests */
    @After fun notLifted() { heat(0); now().lifted = false }

    @Test
    fun opensWithTheHeat() {
        val lists = WritingLists.load(context)
        assertEquals(emptySet(), SlowBurn.HEAT_OF_LIST.keys - lists.map { it.name.lowercase() }.toSet())
        heat(0, on = false)
        assertNull(SlowBurn.of(context))
        var last = 0
        for (heat in 0..Story.MAX_HEAT) {
            heat(heat)
            val shown = now().shown(lists).sumOf { it.entries.size }
            assertTrue(shown >= last, "$heat")
            last = shown
            val more = now().moreFrom(lists)
            if (heat < 2) assertEquals(2, more) else if (heat < 4) assertEquals(heat + 1, more) else assertNull(more)
        }
        assertEquals(lists, now().shown(lists))
        heat(0)
        val low = now().shown(lists)
        assertEquals(lists.filter { !it.nsfw }, low.filter { !it.nsfw })
        assertEquals(emptyList(), low.filter { it.nsfw }.flatMap { it.entries }.filter { SlowBurn.isExplicit(it) })
        assertTrue(low.any { it.name == "Teasing" && "not so fast" in it.entries })
        // the heat of the partner in focus
        Scenes.save(context, Scenes.State(listOf(scene), 0, 1))
        Story.update(context, "r") { it.copy(heat = 5) }
        assertNull(now().moreFrom(lists))
    }

    @Test
    fun ownLinesAndShowAll() {
        WritingLists.save(context, "## Rough [nsfw]\nmy own fuck\n${WritingLists.load(context).first { it.name == "Rough" }.entries[0]}\n\n## Mine [nsfw]\ncock\n")
        val lists = WritingLists.load(context)
        heat(0)
        assertEquals(listOf(listOf("my own fuck"), listOf("cock")), now().shown(lists).map { it.entries })
        assertEquals(4, now().moreFrom(lists))
        assertFalse(now().showsCombo("*grins* fuck me"))
        assertTrue(now().showsCombo("*grins* come here"))
        now().lifted = true
        assertEquals(lists, now().shown(lists))
        assertEquals(4, now().moreFrom(lists)) // so it can be taken back
        // over when the heat changes
        heat(1)
        assertFalse(now().lifted)
        heat(0)
        now().lifted = false
        assertEquals(1, now().shown(lists)[0].entries.size)
    }

    /** a favourite that is in no list any more still comes with its heat */
    @Test
    fun favouriteOfARemovedLine() {
        val all = WritingLists.parse(WritingLists.defaults(context))
        val rough = all.first { it.name == "Rough" }.entries.first { line -> all.count { line in it.entries } == 1 }
        WritingLists.save(context, "## Mine [nsfw]\ncock\n")
        heat(3)
        assertFalse(now().showsCombo(rough))
        heat(4)
        assertTrue(now().showsCombo(rough))
        heat(5)
        assertTrue(now().showsCombo(rough))
    }

    @Test
    fun beatsAndAi() {
        fun beats() = BeatSuggestions.beats(context, null)
        heat(0)
        assertTrue(beats().isNotEmpty())
        assertEquals(emptyList(), beats().filter { SlowBurn.isExplicit(it) && it != "*swallows hard*" })
        assertFalse("*grinds against you*" in beats())
        fun notes() = AiNotes.of(context, Scenes.load(context), null, true)
        assertTrue(notes().teasing && "slow burn" in notes().text)
        assertFalse("more explicit than" in AiIdeas.build(IdeaKind.ESCALATE, "hi", scene, "", "", notes()))
        assertTrue("but not explicit" in ReplyIdeas.build("hi", "Mia", ReplyIdeas.setting(context, ReplyIdeas.Message("hi", "Mia"), true), true))
        (0..2).forEach { assertFalse(LlmPrompts.involvesMinors(SlowBurn.forAi(it))) }
        now().lifted = true
        assertTrue("*grinds against you*" in beats())
        assertFalse(notes().teasing)
        heat(3)
        assertTrue("*grinds against you*" in beats())
        assertEquals("", notes().text)
    }
}
