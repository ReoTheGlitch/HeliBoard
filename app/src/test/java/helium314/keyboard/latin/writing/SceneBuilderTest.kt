// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class SceneBuilderTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val templates = SceneBuilder.templates(context)

    private fun people(vararg men: Boolean) = men.mapIndexed { i, man -> SceneBuilder.Person(listOf("Mia", "Dana", "Eve", "Rosa", "Gina")[i], man) }

    /** each cast with at least one woman has a situation, only men have none */
    @Test fun castsAndSituations() {
        for (meMan in listOf(true, false)) for (count in 1..Scene.MAX_PARTNERS) for (women in 0..count) {
            val partners = people(*BooleanArray(count) { it >= women })
            val fitting = SceneBuilder.fitting(templates.situations, SceneBuilder.Person("Jake", meMan), partners.reversed())
            val label = "me man $meMan, $women women of $count"
            if (meMan && women == 0) assertTrue(fitting.isEmpty(), label) else assertTrue(fitting.isNotEmpty(), label)
            fitting.forEach { t ->
                if (t.women) assertEquals(count, women, "$label ${t.name}")
                if (t.other == null) assertEquals(1, count, "$label ${t.name}")
                val draft = SceneBuilder.make(t, SceneBuilder.Person("Jake", meMan), partners, "kitchen", null, listOf("hair pulling"), Random(1))
                assertTrue(draft.beats.size in SceneBuilder.MIN_BEATS..SceneBuilder.MAX_BEATS, "${t.name}: ${draft.beats.size}")
                assertTrue(draft.beats.any { "hair pulling" in it })
                assertFalse((listOf(draft.opening) + draft.beats + draft.plans.map { it.text }).any { '{' in it }, t.name)
            }
        }
        assertTrue(SceneBuilder.fitting(templates.situations, SceneBuilder.Person("Jake", true), emptyList()).isEmpty())
    }

    @Test fun assetIsForAdults() {
        assertEquals(templates.situations.size, templates.situations.map { it.name }.distinct().size)
        assertTrue(templates.places.size >= 20 && templates.moods.all { it.sentence.isNotEmpty() })
        val other = Regex("futa|trans|non-binary|femboy|shemale|gay|barely legal", RegexOption.IGNORE_CASE)
        // the partners can be men in these, they are only with her (or with me when I'm the woman)
        val menTogether = Regex("\\{me\\}('s)? (and \\{other\\} )?(kiss|suck|touch|fuck|lick|strok)\\w* \\{other\\}|\\{other\\} (kiss|suck|touch|fuck|lick|strok)\\w* \\{me\\}|" +
            "each other's cock|the men (kiss|touch)|suck\\w* (him|\\{other\\}) off", RegexOption.IGNORE_CASE)
        templates.situations.forEach { t ->
            assertTrue(t.openings.isNotEmpty() && t.beats.size >= SceneBuilder.MIN_BEATS && t.plans.isNotEmpty(), t.name)
            assertNotNull(t.me, t.name)
            assertNotNull(t.her, t.name)
            assertFalse(t.me == true && t.her == true, t.name)
            val lines = listOf(t.name) + t.openings + t.beats + t.plans.map { "${it.time} ${it.text}" }
            (lines.map { Scenes.fill(it, Scene("", "Jake", listOf("Mia", "Dana")), 0) } + lines).forEach { line ->
                assertFalse(CharacterMaker.saysUnderage(line), line)
                assertFalse(AdultsOnly.involvesMinors(line), line)
                assertFalse(other.containsMatchIn(line), line)
            }
            if (t.me == true && t.other == true) lines.forEach { assertFalse(menTogether.containsMatchIn(it), it) }
            // sons are said as adults
            t.openings.filter { Regex("\\b(step)?son\\b").containsMatchIn(it) }
                .forEach { assertTrue(Regex("grown|adult").containsMatchIn(it), it) }
            // {other} is only there when there is a second partner
            if (t.other == null) assertFalse(lines.any { "{other}" in it }, t.name)
        }
    }

    @Test fun placesAndPlans() {
        assertEquals("in the kitchen", SceneBuilder.placePhrase("kitchen"))
        assertEquals("in her bed", SceneBuilder.placePhrase("her bed"))
        assertEquals("on the couch", SceneBuilder.placePhrase(" on the couch"))
        assertEquals(listOf(Plan("Friday", "rent"), Plan("", "dad back")), SceneBuilder.parsePlans("Friday | rent\n\ndad back"))
        assertEquals("Friday | rent\ndad back", SceneBuilder.plansText(listOf(Plan("Friday", "rent"), Plan("", "dad back"))))
    }

    @Test fun buildAndSave() {
        Cards.save(context, Card(kind = CardKind.CHARACTER, title = "Linda", fields = mapOf("gender" to "Female", "age" to "44")))
        Cards.save(context, Card(kind = CardKind.CHARACTER, title = "Marcus", fields = mapOf("gender" to "Male", "age" to "35")))
        Scenes.save(context, Scenes.State(listOf(Scene("Mom's lonely night", "Jake", listOf("Mia"))), 0, 0))
        val activity = Robolectric.buildActivity(SceneBuildActivity::class.java).setup().get()
        val root = activity.window.decorView
        fun views(view: View = root): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
        fun labels() = views().filterIsInstance<TextView>().filter { it !is EditText }.map { it.text.toString() }
        fun tap(label: String) = views().filterIsInstance<TextView>().last { it !is EditText && it.text.toString() == label }.performClick()
        fun fields() = views().filterIsInstance<EditText>()
        // only a man: no situation
        assertEquals("Jake", fields()[0].text.toString())
        tap("Marcus")
        assertTrue("♂ Marcus: man" in labels())
        assertFalse("Her bull comes over" in labels())
        tap("Linda")
        assertTrue("Her bull comes over" in labels())
        tap("Marcus")
        tap("Mom's lonely night")
        tap("in the kitchen")
        val opening = fields()[5].text.toString()
        assertTrue("Linda" in opening && "Jake" in opening, opening)
        // a change by hand stays when something else is chosen
        fields()[7].setText("Sunday | dad is back")
        tap("teasing")
        assertEquals(opening, fields()[5].text.toString())
        // no one under 18
        fields()[5].setText("she is 16")
        tap("Save")
        assertEquals(1, Scenes.load(context).scenes.size)
        fields()[5].setText(opening)
        tap("Save")
        assertTrue(activity.isFinishing)
        val scene = Scenes.load(context).scene!!
        assertEquals(Scene("Mom's lonely night 2", "Jake", listOf("Linda"), scene.id), scene)
        val story = Story.of(context, scene)
        assertEquals(listOf(opening), story.recap)
        assertEquals("in the kitchen", story.places["Linda"])
        assertEquals(Plan("Sunday", "dad is back"), story.timeline.last())
        assertTrue(story.timeline.size >= 5)
        val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        assertEquals(opening, clip!!.getItemAt(0).text.toString())
    }
}
