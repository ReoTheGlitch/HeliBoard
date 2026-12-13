// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiIdeasTest {
    private val mia = Card(id = "mia", kind = CardKind.CHARACTER, title = "Mia Rossi", text = "Mia is a 28-year-old nurse who loves {me}.")
    private val jake = Card(id = "jake", kind = CardKind.CHARACTER, title = "Jake", text = "Jake is a 30-year-old firefighter.")
    private val other = Card(id = "zoe", kind = CardKind.CHARACTER, title = "Zoe", text = "Zoe is someone else.")
    private val bible = Card(id = "b", kind = CardKind.BIBLE, title = "Night shift", text = "A hospital at night.", cast = listOf("mia"))
    private val otherBible = Card(id = "b2", kind = CardKind.BIBLE, title = "Beach", text = "A beach.", cast = listOf("zoe"))
    private val snippet = Card(id = "s", kind = CardKind.SNIPPET, title = "Mia", text = "hello")
    private val all = listOf(mia, jake, other, bible, otherBible, snippet)
    private val scene = Scene("Night shift", me = "Jake", partners = listOf("Mia"))

    @Test
    fun cardsOfTheScene() {
        val chosen = AiIdeas.sceneCards(scene, all)
        assertEquals(setOf("b", "mia", "jake"), chosen.map { it.id }.toSet())
        assertEquals(emptyList(), AiIdeas.sceneCards(null, all))
        // a bible by the scene's name, without its people
        val byName = AiIdeas.sceneCards(Scene("Beach"), all)
        assertEquals(listOf("b2"), byName.map { it.id })
    }

    @Test
    fun cardsTextHasTheCastOnceAndFitsTheBudget() {
        val text = AiIdeas.cardsText(scene, all)
        assertTrue(text.startsWith("A hospital at night."), text)
        // Mia comes with the bible and not again; the names are filled in
        assertEquals(1, Regex("Mia is").findAll(text).count(), text)
        assertTrue("loves Jake" in text, text)
        assertTrue("Jake is a 30-year-old firefighter." in text, text)
        assertFalse("Zoe" in text)
        val small = AiIdeas.cardsText(scene, all, budget = 60)
        assertTrue(small.length <= 60, small)
    }

    @Test
    fun prompt() {
        val prompt = AiIdeas.build(IdeaKind.IDEAS, "she pulls you closer", scene, "Mia is a nurse.")
        assertTrue(prompt.startsWith("<|im_start|>system\n"), prompt)
        assertTrue("18 or older" in prompt)
        assertTrue("numbered 1. 2. 3." in prompt)
        assertTrue("The user writes as Jake." in prompt && "The partners: Mia." in prompt, prompt)
        assertTrue("Characters and story:\nMia is a nurse." in prompt)
        assertTrue(prompt.endsWith("The chat so far:\nshe pulls you closer<|im_end|>\n<|im_start|>assistant\n"), prompt)
        assertTrue("explicit" in AiIdeas.build(IdeaKind.ESCALATE, "", null, ""))
        assertTrue("nothing yet" in AiIdeas.build(IdeaKind.IDEAS, "  ", null, ""))
        // long text: only its end
        val long = "word ".repeat(1000) + "the end"
        assertTrue(AiIdeas.build(IdeaKind.IDEAS, long, null, "").length < 2500)
    }

    @Test
    fun parseNumbered() {
        assertEquals(listOf("Come here.", "Kiss me.", "Don't stop."), AiIdeas.parse("1. Come here.\n2. Kiss me.\n3. Don't stop."))
        assertEquals(listOf("Come here.", "Kiss me.", "Don't stop."),
            AiIdeas.parse("Here are 3 ideas:\n\n1) \"Come here.\"\n2) “Kiss me.”\n3) **Don't stop.**\n\nEnjoy!"))
        assertEquals(listOf("a", "b", "c"), AiIdeas.parse("1. a 2. b 3. c"))
        assertEquals(listOf("pull me closer", "bite my lip", "take it off"),
            AiIdeas.parse("Idea 1: Playful: pull me closer\nIdea 2: Romantic - bite my lip\nIdea 3: Bold: take it off\n4. too many"))
        assertEquals(listOf("only one"), AiIdeas.parse("<think>hmm</think>1. only one<|im_end|>"))
    }

    @Test
    fun parseOtherFormats() {
        assertEquals(listOf("one", "two", "three"), AiIdeas.parse("- one\n* two\n• three"))
        assertEquals(listOf("one", "two", "three"), AiIdeas.parse("Sure, here you go:\none\ntwo\nthree\nfour"))
        assertEquals(listOf("same", "other"), AiIdeas.parse("1. same\n2. Same\n3. other"))
        assertEquals(emptyList(), AiIdeas.parse("I'm sorry, but I can't help with that request."))
        assertEquals(emptyList(), AiIdeas.parse("   "))
        val long = AiIdeas.parse("1. " + "very ".repeat(100))
        assertTrue(long[0].length <= AiIdeas.MAX_IDEA_CHARS + 1)
    }
}
