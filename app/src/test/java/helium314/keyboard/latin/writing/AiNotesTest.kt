// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
        val notes = AiNotes.of(context, state())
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
}
