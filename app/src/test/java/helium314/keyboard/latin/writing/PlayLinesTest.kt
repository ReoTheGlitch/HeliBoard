// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** the lines of the requests and the dice, and who is okay with them */
@RunWith(RobolectricTestRunner::class)
class PlayLinesTest {
    private val prefs = ApplicationProvider.getApplicationContext<android.app.Application>().prefs()

    @Test
    fun parsing() {
        val lists = PlayLines.parse("# help\n## yes 0\none\n\n## yes 3\ntwo [one man] [kink anal, oral]\n## who\nthree [x] four\n")
        assertEquals(listOf(PlayLine("one", 0), PlayLine("two", 3, setOf("one man"), listOf("anal", "oral"))), lists["yes"])
        assertEquals(listOf("three [x] four"), lists.values.last().map { it.text })
    }

    @Test
    fun noRepeats() {
        val lines = (1..12).map { PlayLine("line $it", 0) }
        var last = ""
        repeat(3) { round ->
            val picked = (1..12).map { PlayLines.pick(prefs, "t", lines, Random(it * 7 + round))!!.text }
            assertEquals(12, picked.toSet().size)
            assertNotEquals(last, picked.first())
            last = picked.last()
        }
        assertNull(PlayLines.pick(prefs, "t", emptyList()))
        assertEquals("line 1", PlayLines.pick(prefs, "one", lines.take(1))!!.text)
        assertEquals("line 1", PlayLines.pick(prefs, "one", lines.take(1))!!.text)
        // the others stay used
        repeat(6) { PlayLines.pick(prefs, "s", lines.take(6)) }
        repeat(6) { assertTrue(PlayLines.pick(prefs, "s", lines)!! in lines.drop(6)) }
        assertTrue((1..50).count { PlayLines.pick(prefs, "p$it", lines, Random(it)) { l -> l.text == "line 9" }!!.text == "line 9" } > 30)
    }

    @Test
    fun answersUnderOtherNames() {
        val mia = Partner(name = "Mia", kinks = mapOf("hard anal" to KinkAnswer.NO, "being degraded" to KinkAnswer.MAYBE, "being choked" to KinkAnswer.YES,
            "free use" to KinkAnswer.YES), limits = "no pain, soft bondage only")
        assertEquals(listOf(KinkAnswer.NO, KinkAnswer.MAYBE, KinkAnswer.YES, KinkAnswer.NO, KinkAnswer.YES, KinkAnswer.UNKNOWN),
            listOf("anal", "degradation", "choking", "pain", "free use", "bondage").map { Limits.answer(mia, it) })
    }

    companion object {
        /** what holds for all lines of the files: adults, no copies, and explicit ones have the heat and the kinks they need */
        internal fun check(lists: Map<String, List<PlayLine>>) {
            val hard = (PlayCast.HARD + listOf("anal", "oral", "bondage", "toys", "spanking", "spitting", "ass to mouth", "threesome", "deepthroat", "rimming",
                "creampies", "facials", "cum in mouth", "marks", "biting", "hair pulling", "photos", "feet", "public", "fingering", "sharing", "cheating", "queening"))
                .associateWith { listOf(Partner(name = it, limits = "no $it")) }
            val bad = mutableListOf<String>()
            lists.forEach { (name, lines) ->
                assertEquals(lines.size, lines.map { it.id }.toSet().size, name)
                lines.forEach { line ->
                    val text = line.text.replace(Regex("\\{\\w+\\}"), "Mia")
                    if (LlmPrompts.involvesMinors(text)) bad.add("minor: $text")
                    if (line.heat < SlowBurn.OPEN && SlowBurn.isExplicit(text)) bad.add("explicit: $text")
                    // found in the text: then it is also a tag, so an unanswered hard one is not offered
                    hard.forEach { (kink, no) ->
                        if (Limits.find(line.text, no).isNotEmpty() && line.kinks.none { Limits.answer(no[0], it) == KinkAnswer.NO }) bad.add("$kink: $text")
                    }
                    // "being watched" is only a kink of the list, as a limit it would be found in too much
                    line.kinks.filter { it != "being watched" && Limits.answer(Partner(name = "x", limits = "no $it"), it) != KinkAnswer.NO }.forEach { bad.add("unknown $it: $text") }
                }
            }
            assertEquals("", bad.joinToString("\n"))
        }
    }
}
