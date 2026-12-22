// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.writing.WritingText.Person
import org.junit.Test
import kotlin.test.assertEquals

class WritingTextTest {
    @Test
    fun case() {
        assertEquals("HELLO THERE", WritingText.upper("hello there"))
        assertEquals("Hello There", WritingText.title("hello there"))
        assertEquals("Hello there. I want it! Oh god", WritingText.sentence("HELLO THERE. i want it! oh GOD"))
        assertEquals("hElLo", WritingText.alternating("hello"))
        assertEquals("h e y  y o u", WritingText.spaced("hey you"))
        assertEquals("hey you", WritingText.spaced("h e y  y o u"))
        // emojis stay whole, also those of several characters
        listOf("so 🥵", "ok ❤️\u200D🔥 👋🏽 🇪🇬", "hey\nyou").forEach { assertEquals(it, WritingText.spaced(WritingText.spaced(it))) }
        assertEquals("s o  🥵", WritingText.spaced("so 🥵"))
        assertEquals("a ".repeat(20_000).trim(), WritingText.spaced("a".repeat(20_000))) // applied again on a long text
        assertEquals("a".repeat(20_000), WritingText.spaced("a ".repeat(20_000).trim()))
        assertEquals("Hello", WritingText.cycleCase("hello"))
        assertEquals("HELLO", WritingText.cycleCase("Hello"))
        assertEquals("hello", WritingText.cycleCase("HELLO"))
        assertEquals("NO", WritingText.cycleCase("No"))
    }

    @Test
    fun wrap() {
        assertEquals("*smiles*", WritingText.wrap("smiles", "*", "*"))
        assertEquals("smiles", WritingText.wrap("*smiles*", "*", "*"))
        assertEquals(" ((brb)) ", WritingText.wrap(" brb ", "((", "))"))
        assertEquals("\"hi\"", WritingText.wrap("hi", "\"", "\""))
    }

    @Test
    fun stretch() {
        assertEquals("ahhh", WritingText.stretch("ah"))
        assertEquals("ahhhh", WritingText.stretch("ahhh"))
        assertEquals("mmm", WritingText.stretch("mm"))
        assertEquals("fuuuck", WritingText.stretch("fuck"))
        assertEquals("fuuuuck", WritingText.stretch("fuuuck"))
        assertEquals("pleeease", WritingText.stretch("please"))
        assertEquals("nooo", WritingText.stretch("no"))
        assertEquals("ohhh", WritingText.stretch("oh"))
        assertEquals("Daddyyy", WritingText.stretch("Daddy"))
        assertEquals("yesss", WritingText.stretch("yes"))
        assertEquals("hmmm", WritingText.stretch("hmm"))
    }

    @Test
    fun stutter() {
        assertEquals("p-please", WritingText.stutter("please"))
        assertEquals("p-p-please", WritingText.stutter("p-please"))
        assertEquals("P-please", WritingText.stutter("Please"))
        assertEquals("I-I", WritingText.stutter("I"))
        assertEquals("*w-wait", WritingText.stutter("*wait"))
    }

    @Test
    fun trailIntensityBroken() {
        assertEquals("ah~", WritingText.trail("ah"))
        assertEquals("ah…", WritingText.trail("ah~"))
        assertEquals("ah–", WritingText.trail("ah…"))
        assertEquals("ah—", WritingText.trail("ah–"))
        assertEquals("ah", WritingText.trail("ah—"))
        assertEquals("mmm!", WritingText.intensity("mm"))
        assertEquals("MMMM!!", WritingText.intensity("mmm!"))
        assertEquals("mm", WritingText.intensity("MMMM!!"))
        assertEquals("ahhh!", WritingText.intensity("ah"))
        assertEquals("don't… s-stop… please…", WritingText.broken("don't stop please"))
    }

    @Test
    fun person() {
        assertEquals("She grabs her wrist and pulls her closer, she's shaking.",
            WritingText.changePerson("I grabs my wrist and pulls me closer, I'm shaking.", Person.I, Person.SHE))
        assertEquals("I am so wet for you, touch me. It's mine.",
            WritingText.changePerson("She is so wet for you, touch her. It's hers.", Person.SHE, Person.I))
        assertEquals("He bit his lip, his hands on him.",
            WritingText.changePerson("She bit her lip, her hands on her.", Person.SHE, Person.HE))
        assertEquals("They were", WritingText.changePerson("I was", Person.I, Person.THEY))
        assertEquals("and they were", WritingText.changePerson("and I was", Person.I, Person.THEY))
        assertEquals(Person.SHE, WritingText.detectPerson("*she smiles* hey"))
    }

    @Test
    fun counting() {
        assertEquals(5, WritingText.wordCount("*she smiles* \"Don't go,\" ok"))
        assertEquals(3, WritingText.charCount("a😈b"))
    }
}
