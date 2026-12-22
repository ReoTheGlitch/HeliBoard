// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** the quick options of a field, and scenes that are changed in the editor and in the panel */
class EditorLogicTest {
    private val options = (1..30).map { "option $it" } + listOf("long blond hair", "blond", "strawberry blonde")

    @Test
    fun shownOptions() {
        val first = QuickOptions.shown(options, "", false)
        assertEquals(options.take(QuickOptions.FIRST), first.options)
        assertEquals(options.size - QuickOptions.FIRST, first.hidden)
        // a chosen one is always shown
        assertTrue("option 25" in QuickOptions.shown(options, "Option 25, ", false).options)
        assertEquals(options, QuickOptions.shown(options, "", true).options)
        assertEquals(0, QuickOptions.shown(options.take(16), "", false).hidden)
        // while typing: what fits, best first
        val found = QuickOptions.shown(options, "option 2, blo", false)
        assertEquals(listOf("blond", "long blond hair", "strawberry blonde"), found.options)
        assertEquals("blo", found.search)
        assertNull(QuickOptions.shown(options, "my own words", false).search)
    }

    @Test
    fun toggledOptions() {
        assertEquals("a, b", QuickOptions.toggled("a", "b", single = false))
        assertEquals("a", QuickOptions.toggled("a, B", "b", single = false))
        assertEquals("b", QuickOptions.toggled("a", "b", single = true))
        assertEquals("", QuickOptions.toggled("b", "b", single = true))
        assertEquals("a, blond", QuickOptions.toggled("a, blo", "blond", single = false, search = "blo"))
    }

    @Test
    fun scenesOfEditorAndPanel() {
        val a = Scene("Beach", "Jake", listOf("Mia"), "a")
        val b = Scene("Motel", "Jake", listOf("Eve"), "b")
        // Eve got a friend in the panel and a new scene was made there, meanwhile Beach was changed in the editor
        val saved = listOf(a, b.copy(partners = listOf("Eve", "Rosa")), Scene("New", id = "c"))
        assertEquals(listOf("Lake", "Motel", "New"), Scenes.merge(listOf(a, b), listOf(a.copy(name = "Lake"), b), saved).map { it.name })
        assertEquals(listOf("Eve", "Rosa"), Scenes.merge(listOf(a, b), listOf(a, b), saved)[1].partners)
        // changed at both places: what the panel added stays, what was removed in the editor is gone
        val motel = { mine: Scene -> Scenes.merge(listOf(a, b), listOf(a, mine), saved)[1] }
        assertEquals(b.copy(name = "Hotel", partners = listOf("Eve", "Rosa")), motel(b.copy(name = "Hotel")))
        assertEquals(listOf("Eva", "Rosa"), motel(b.copy(partners = listOf("Eva"))).partners)
        assertEquals(listOf("Rosa"), motel(b.copy(partners = emptyList())).partners)
        // a scene deleted in the editor doesn't come back
        assertEquals(listOf("b", "c"), Scenes.merge(listOf(a, b), listOf(b), saved).map { it.id })
        // making the scene of a story bible again keeps its story
        val state = Scenes.withScene(Scenes.State(listOf(a, b), 1, 0), Scene("Beach", partners = listOf("Mia", "Dana")))
        assertEquals(Scene("Beach", "Jake", listOf("Mia", "Dana"), "a"), state.scene)
    }

    @Test
    fun renamedPeople() {
        assertEquals(mapOf("Mia" to "Maya"), Scenes.renamed(listOf("Mia", "Eve"), listOf("Maya", "Eve")))
        assertEquals(emptyMap(), Scenes.renamed(listOf("Mia", "Eve"), listOf("Eve", "Mia")))
        assertEquals(emptyMap(), Scenes.renamed(listOf("Mia", ""), listOf("", "Eve")))
        val story = SceneStory(wearing = mapOf("Mia" to listOf(Clothing("robe"))), places = mapOf("Mia" to "kitchen"),
            partnerHeat = mapOf("Mia" to 3), secrets = listOf(Secret("x", listOf("Mia", "Eve"))))
        val new = Story.withNames(story, mapOf("Mia" to "Maya"))
        assertEquals(setOf("Maya"), new.wearing.keys + new.places.keys + new.partnerHeat.keys)
        assertEquals(listOf("Maya", "Eve"), new.secrets[0].knownBy)
        // nothing left on is not a person of the story any more
        assertEquals(emptyList(), Story.people(null, SceneStory(wearing = mapOf("Ghost" to emptyList()))))
    }

    @Test
    fun focusStaysOnHer() {
        assertEquals(0, Scenes.movedFocus(listOf("Mia", "Dana"), listOf("Dana"), 1))
        assertEquals(0, Scenes.movedFocus(listOf("Mia", "Dana"), listOf("Dana", "Mia"), 1))
        assertEquals(1, Scenes.movedFocus(listOf("Mia", "Dana"), listOf("Mia", "Diana"), 1))
        assertEquals(0, Scenes.movedFocus(listOf("Mia", "Dana"), listOf("Mia"), 1))
        val state = Scenes.State(listOf(Scene("Rent", "Jake", listOf("", "Mia", "Dana"), "a")), 5, 2)
        assertEquals(Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia", "Dana"), "a")), 0, 0), Scenes.cleaned(state).copy(focus = 0))
        assertEquals(1, Scenes.cleaned(state).focus)
        assertEquals(Scenes.State(emptyList(), 0, 0), Scenes.cleaned(Scenes.State(emptyList(), 3, 3)))
    }

    @Test
    fun onlyOneSceneIsReplaced() {
        val scenes = listOf(Scene("Beach", "Jake", listOf("Mia"), "1"), Scene("Beach", "Jake", listOf("Eve"), "2"))
        val state = Scenes.withScene(Scenes.State(scenes, 0, 0), Scene("Beach", partners = listOf("Dana")))
        assertEquals(listOf(scenes[1], Scene("Beach", "Jake", listOf("Dana"), "1")), state.scenes)
    }
}
