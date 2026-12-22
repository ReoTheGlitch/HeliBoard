// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** copies of a scene: "What if?" */
@RunWith(RobolectricTestRunner::class)
class SceneCopyTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val state get() = Scenes.load(context)

    @Test fun names() {
        val formats = listOf("%s (what if)", "%s (continued)")
        fun name(name: String, vararg taken: String, format: String = formats[0]) = SceneCopy.name(taken.map { Scene(it) }, name, format, formats)
        assertEquals("Rent (what if)", name("Rent", "Rent"))
        assertEquals("Rent (what if) 2", name("Rent", "Rent", "rent (What if)"))
        // a copy of a copy
        assertEquals("Rent (what if) 3", name("Rent (what if) 2", "Rent (what if)", "Rent (what if) 2"))
        assertEquals("Rent (continued)", name("Rent (what if)", "Rent (what if)", format = formats[1]))
        assertEquals("Rent 2 (what if)", name("Rent 2"))
        assertEquals("$1 (a+b) (what if)", name("$1 (a+b)"))
    }

    @Test fun whatIfLeavesTheOriginalAlone() {
        val mia = Partner(name = "Zoe K", scenes = listOf("Rent", "Party"))
        val other = Partner(name = "Dana", scenes = listOf("Party"))
        Partners.save(context, mia)
        Partners.save(context, other)
        // no id yet, like in old files
        Scenes.save(context, Scenes.State(listOf(Scene("Party"), Scene("Rent", "Jake", listOf("Mia", "Dana")), Scene("Last")), 1, 1))
        val story = SceneStory(recap = listOf("she let him in"), secrets = listOf(Secret("x", listOf("Mia"))), heat = 2)
        Story.change(context) { story }
        StoryApps.onOpen(context, "chat")
        StoryApps.remember(context, "chat")
        StoryApps.remember(context, "other")
        assertTrue(QuickSwitch.switchTo(context, "chat", mia))
        Scenes.save(context, state.copy(focus = 1))
        val original = state.scene!!

        val copy = SceneCopy.whatIf(context, "chat")
        assertEquals(listOf("Party", "Rent", "Rent (what if)", "Last"), state.scenes.map { it.name })
        assertEquals(copy, state.scene)
        assertEquals(1, state.focus)
        assertEquals(original.copy(name = copy.name, id = copy.id, from = original.id, fromName = "Rent"), copy)
        assertEquals(story, Story.of(context, copy))
        // changes stay in the one they were made in
        Story.change(context) { it.copy(heat = 5) }
        assertEquals(story, Story.of(context, original))
        Story.update(context, original.id) { it.copy(recap = emptyList()) }
        assertEquals(listOf("she let him in"), Story.of(context, copy).recap)

        // her partner is in it too, choosing her stays there; the others don't change
        assertEquals(listOf("Rent", "Party", "Rent (what if)"), Partners.get(context, mia.id)!!.scenes)
        assertEquals(listOf("Party"), Partners.get(context, other.id)!!.scenes)
        assertEquals("Zoe K", QuickSwitch.current(context, "chat")?.name)
        QuickSwitch.switchTo(context, "chat", Partners.get(context, mia.id)!!)
        assertEquals(copy.id, state.scene?.id)
        // this app comes back to the copy, another one to the original
        assertEquals("Rent", StoryApps.onOpen(context, "other")?.name)
        assertEquals("Rent (what if)", StoryApps.onOpen(context, "chat")?.name)

        // and back
        val back = SceneCopy.original(state)!!
        assertEquals(original.id, back.scene?.id)
        assertNull(SceneCopy.original(back))
        assertEquals("Rent (what if) 2", SceneCopy.whatIf(context, "chat").name)
    }

    /** the bible that goes by the name of the scene */
    @Test fun keepsTheBible() {
        val bible = Card(kind = CardKind.BIBLE, title = "Rent", text = "")
        Scenes.save(context, Scenes.State(listOf(Scene("Rent")), 0, 0))
        SceneCopy.whatIf(context, null)
        val copy = SceneCopy.whatIf(context, null)
        assertEquals("Rent (what if) 2", copy.name)
        assertEquals(listOf(bible), AiIdeas.sceneCards(copy, listOf(bible)))
        assertEquals(emptyList(), AiIdeas.sceneCards(Scene("Other"), listOf(bible)))
    }

    @Test fun oldScenesHaveNoOrigin() {
        Scenes.save(context, Scenes.State(listOf(Scene("Rent", id = "a")), 0, 0))
        assertEquals(Scene("Rent", id = "a"), state.scene)
        assertNull(SceneCopy.original(state))
        // the original was deleted
        assertNull(SceneCopy.original(Scenes.State(listOf(Scene("Copy", id = "b", from = "a")), 0, 0)))
    }
}
