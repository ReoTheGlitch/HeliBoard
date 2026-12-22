// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class SceneOfDayTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val templates = SceneBuilder.templates(context)

    private fun card(name: String, gender: String, age: String?, vararg fields: Pair<String, String>) =
        Card(id = name, kind = CardKind.CHARACTER, title = name, fields = mapOf("gender" to gender, "age" to age.orEmpty()) + fields)

    private fun ideas(cards: List<Card>, scenes: Scenes.State = Scenes.State(emptyList(), 0, 0), notes: List<Partner> = emptyList()) =
        (0 until 300).mapNotNull { SceneOfDay.make(templates, cards, scenes, notes, listOf("oral", "rough"), Random(it)) }

    @Test fun people() {
        assertTrue(ideas(emptyList()).isEmpty())
        assertTrue(ideas(listOf(card("Mia", "Female", null), card("Eve", "Female", "17"), card("Jake", "Male", "25"))).isEmpty())
        val all = ideas(listOf(card("Linda", "Female", "44", "relationship" to "mom"), card("Mia", "Female", "25", "relationship" to "neighbor"),
            card("Jake", "Male", "25"), card("Marcus", "Male", "35")))
        assertEquals(300, all.size)
        assertEquals(setOf("Linda", "Mia"), all.map { it.partners.first() }.toSet())
        // two men only with a woman, and nobody is with themselves
        all.forEach { assertFalse(it.me in it.partners); assertTrue(it.partners.any { p -> p !in it.men }) }
        assertTrue(all.any { "Marcus" in it.partners } && all.any { it.partners.size == 1 } && all.any { it.partners.containsAll(listOf("Linda", "Mia")) })
        // only the mom is the mom
        val mom = all.filter { it.name == "Mom's lonely night" }
        assertTrue(mom.isNotEmpty() && mom.all { it.partners.first() == "Linda" })
        assertTrue(all.none { '{' in it.draft.opening + it.draft.beats + it.draft.plans })
        // the names of the scenes, without a card
        val scenes = Scenes.State(listOf(Scene("Rent", "Jake", listOf("Dana"))), 0, 0)
        assertEquals(setOf("Dana"), ideas(emptyList(), scenes).flatMap { it.partners }.toSet())
    }

    @Test fun kinksAndLimits() {
        val linda = card("Linda", "Female", "44", "oral" to "blowjobs, sloppy head", "rough" to "choking", "limits" to "no choking")
        val kinks = ideas(listOf(linda), notes = listOf(Partner(name = "Linda", limits = "no paying for sex").withAnswer("sloppy head", KinkAnswer.NO)
            .withAnswer("spanking", KinkAnswer.YES))).flatMap { it.kinks }.toSet()
        assertEquals(setOf("blowjobs", "spanking"), kinks)
        val shared = ideas(listOf(linda)).filter { Limits.find(it.draft.opening + it.draft.beats, listOf(Partner(name = "Linda", limits = "no choking"))).isNotEmpty() }
        assertEquals(emptyList(), shared)
    }

    @Test fun day() {
        Cards.save(context, card("Linda", "Female", "44"))
        val idea = SceneOfDay.of(context, 2026001)
        assertNotNull(idea)
        assertEquals(idea, SceneOfDay.of(context, 2026001))
        assertTrue((2..9).any { SceneOfDay.of(context, 2026000 + it) != idea })
        SceneOfDay.another(context, 2026001)
        assertNotEquals(idea, SceneOfDay.of(context, 2026001))
        context.prefs().edit().putBoolean(WritingLock.PREF_PANIC, true).apply()
        assertNull(SceneOfDay.of(context, 2026001))
        context.prefs().edit().putBoolean(WritingLock.PREF_PANIC, false).putBoolean(SceneOfDay.PREF, false).apply()
        assertNull(SceneOfDay.of(context, 2026001))
        context.prefs().edit().remove(SceneOfDay.PREF).apply()
    }

    /** two cards of one name, or a longer name of the same person */
    @Test fun nobodyTwice() {
        val cards = listOf(card("Mia", "Female", "25"), card("Mia Rossi", "Female", "25"), card("Mia ", "Male", "30").copy(id = "x"),
            card("Jake Smith", "Male", "25"), card("Anna Bell", "Female", "30"))
        ideas(cards, Scenes.State(listOf(Scene("S", "Jake")), 0, 0)).forEach { idea ->
            val all = idea.partners + idea.me
            assertTrue(all.indices.all { i -> all.indices.none { it != i && Names.isSame(all[i], all[it]) } }, all.toString())
        }
        assertTrue(ideas(cards, Scenes.State(listOf(Scene("S", "Anna")), 0, 0)).none { "Anna Bell" in it.partners })
    }

    /** what is done with the scenes during the day does not make another idea */
    @Test fun staysWhenScenesChange() {
        val cards = listOf(card("Linda", "Female", "44"), card("Eve", "Female", "30"), card("Jake", "Male", "25"), card("Marcus", "Male", "35"))
        val rent = Scene("Rent", "", listOf("Dana"), "r")
        val club = Scene("Club", "", listOf("Zoe"), "c")
        fun idea(seed: Int, vararg scenes: Scene) = SceneOfDay.make(templates, cards, Scenes.State(scenes.toList(), 0, 0), emptyList(), emptyList(), Random(seed))!!
        for (seed in 0 until 50) {
            val idea = idea(seed, rent, club)
            // saved as a scene, which is the active one then
            assertEquals(idea, idea(seed, Scene(idea.name, idea.me, idea.partners, "n"), rent, club))
            assertEquals(idea, idea(seed, club, rent))
        }
    }

    @Test fun opensInTheBuilder() {
        val cards = listOf(card("Linda", "Female", "44"), card("Jake", "Male", "25"))
        cards.forEach { Cards.save(context, it) }
        val idea = ideas(cards).first()
        fun open() = Robolectric.buildActivity(SceneBuildActivity::class.java,
            Intent().putExtra(SceneBuildActivity.EXTRA_IDEA, SceneBuildActivity.state(idea))).setup().get()
        fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
        val activity = open()
        val root = activity.window.decorView
        assertEquals(idea.draft.opening, views(root).filterIsInstance<EditText>()[5].text.toString())
        // unchanged: back doesn't ask
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertTrue(activity.isFinishing)
        val second = open()
        views(second.window.decorView).filterIsInstance<TextView>().last { it !is EditText && it.text.toString() == "Save" }.performClick()
        assertTrue(second.isFinishing)
        val scene = Scenes.load(context).scene!!
        assertEquals(idea.name, scene.name)
        assertEquals(listOf("Linda"), scene.partners)
        assertEquals(listOf(idea.draft.opening), Story.of(context, scene).recap)
    }
}
