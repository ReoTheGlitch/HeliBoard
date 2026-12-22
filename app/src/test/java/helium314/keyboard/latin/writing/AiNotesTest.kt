// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** what the AI keeps in mind for a scene */
@RunWith(RobolectricTestRunner::class)
class AiNotesTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val scene = Scene("Rent", "Jake", listOf("Mia", "Dana"), "r")
    private fun state(focus: Int = 0) = Scenes.State(listOf(scene), 0, focus)

    @Test
    fun thoughts() {
        val story = SceneStory(recap = listOf("they kissed"), thoughts = mapOf("Mia" to "acts shy, but wants him badly", "Dana" to "is jealous", "Zoe" to "is gone"))
        val text = HerThoughts.forAi(state(1), story)
        assertTrue(text.endsWith(":\nDana: is jealous\nMia: acts shy, but wants him badly"), text)
        assertTrue("Jake does not know it" in text)
        assertEquals("", HerThoughts.forAi(state(), SceneStory()))
        assertEquals("", HerThoughts.forAi(Scenes.State(emptyList(), 0, 0), story))
        val long = HerThoughts.forAi(state(), SceneStory(thoughts = mapOf("Mia" to "wants him ".repeat(100), "Dana" to "too")))
        assertTrue(long.substringAfter(":\n").length <= HerThoughts.BUDGET && long.endsWith("…"), long)
        // never in what is pasted
        assertEquals("So far: they kissed.", Story.recapText(scene, story))
        assertEquals("So far: they kissed.", Story.recapText(null, story))
        assertFalse(WhereWereWe.hasStory(scene, SceneStory(thoughts = story.thoughts)))
        // a renamed partner keeps them
        assertEquals(mapOf("Lea" to "x", "Dana" to "y"),
            Story.withNames(SceneStory(thoughts = mapOf("Mia" to "x", "Dana" to "y")), mapOf("Mia" to "Lea")).thoughts)
    }

    @Test
    fun inThePrompts() {
        Scenes.save(context, state())
        Story.update(context, "r") { it.copy(thoughts = mapOf("Mia" to "wants him badly")) }
        val notes = AiNotes.of(context, state(), null, true)
        assertFalse(LlmPrompts.involvesMinors(notes.text), notes.text)
        assertTrue("wants him badly" in AiIdeas.build(IdeaKind.IDEAS, "hi", scene, "", "", notes))
        assertTrue("wants him badly" in LlmPrompts.build(AiAction.REWRITE, "she nods", emptyList(), "", notes))
        // fixing keeps the user's words
        assertFalse("wants him badly" in LlmPrompts.build(AiAction.FIX, "she nods", emptyList(), "", notes))
        val setting = ReplyIdeas.setting(context, ReplyIdeas.Message("hey", "Mia"), true)
        assertTrue("wants him badly" in ReplyIdeas.build("hey", "Mia", setting, true))
        // the cards keep half of the room
        assertEquals(500, AiNotes.room(1000, "x".repeat(400), AiNotes("y".repeat(700))))
        assertEquals(1000, AiNotes.room(1000, "", AiNotes()))
    }

    /** the name of a partner who is in no scene reaches the prompt too */
    @Test
    fun nameWithAnAge() {
        fun found(name: String): Boolean {
            val mia = Partner(id = "m", name = name, apps = listOf("app"), style = setOf(WriteStyle.SHORT))
            Partners.save(context, mia)
            Scenes.save(context, Scenes.State(listOf(Scene("Rent", "Jake", emptyList(), "r")), 0, 0))
            QuickSwitch.switchTo(context, "app", mia)
            val notes = AiNotes.of(context, Scenes.load(context), "app", true)
            assertTrue("to $name, " in notes.text, notes.text)
            return notes.involvesMinors
        }
        assertTrue(found("Mia 16"))
        assertFalse(found("Mia 26"))
    }

    @Test
    fun howTheUserWritesToHer() {
        val short = PartnerStyle.toggle(PartnerStyle.toggle(emptySet(), WriteStyle.SHORT), WriteStyle.DIRTY)
        assertEquals(setOf(WriteStyle.SHORT, WriteStyle.DIRTY), short)
        // long instead of short, and off again
        assertEquals(setOf(WriteStyle.DIRTY, WriteStyle.LONG), PartnerStyle.toggle(short, WriteStyle.LONG))
        assertEquals(setOf(WriteStyle.DIRTY), PartnerStyle.toggle(short, WriteStyle.SHORT))
        val typed = setOf(WriteStyle.LOWERCASE, WriteStyle.NO_PUNCTUATION, WriteStyle.EMOJI)
        assertEquals("i miss you", PartnerStyle.apply(typed, "I miss you.", Locale.ENGLISH))
        assertEquals("i miss 🥺 you", PartnerStyle.write(typed, "I miss you.", Locale.ENGLISH))
        assertFalse(PartnerStyle.canWrite(short))

        val mia = Partner(name = "Mia Rossi", apps = listOf("app"), style = short + WriteStyle.LOWERCASE)
        Partners.save(context, mia)
        Partners.save(context, Partner(name = "Dana"))
        Scenes.save(context, state())
        fun notes(focus: Int, spicy: Boolean = true) = AiNotes.of(context, state(focus), "app", spicy)
        assertTrue("How Jake writes to Mia, " in notes(0).text && notes(0).text.endsWith(": short messages, a few words each, all in lowercase, dirty and explicit."), notes(0).text)
        assertFalse("dirty" in notes(0, spicy = false).text)
        assertEquals("come here", notes(0).styled("Come here", Locale.ENGLISH))
        // Dana has none, also when Mia is the one now
        assertEquals("", notes(1).text)
        assertEquals("Come here", notes(1).styled("Come here", Locale.ENGLISH))
        assertFalse(WriteStyle.entries.any { LlmPrompts.involvesMinors(it.prompt) })
        // saved, and an older file or an unknown part
        assertEquals(mia, Partners.get(context, mia.id))
        val file = File(context.filesDir, "writing/partners.json")
        file.writeText("""{"partners":[{"id":"1","name":"Old"},{"id":"2","name":"New","style":["SHORT","SOMETHING"]}]}""")
        assertEquals(listOf(emptySet(), setOf(WriteStyle.SHORT)), Partners.load(context).map { it.style })
    }
}
