// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TextingStyleTest {
    @Test
    fun lowerAndNoPunctuation() {
        assertEquals("i want you so bad", TextingStyle.lowercase("I want You so BAD"))
        assertEquals("Dont stop please Im close", TextingStyle.noPunctuation("Don't stop, please! I'm close..."))
        assertEquals("omg\nyes", TextingStyle.noPunctuation("omg!!\nyes."))
        // emoticons, emoji, numbers and the space after the word stay
        assertEquals("hi :) come here <3 ", TextingStyle.noPunctuation("hi :) come here, <3 "))
        assertEquals("its 3.5 inches 😏", TextingStyle.noPunctuation("it's 3.5 inches? 😏"))
        assertEquals("*kisses you*", TextingStyle.noPunctuation("*kisses you.*"))
        assertEquals("client at 8:30 bring $1,200", TextingStyle.noPunctuation("client at 8:30: bring $1,200."))
    }

    @Test
    fun stretch() {
        assertEquals("pleaseee", TextingStyle.stretchWord("please"))
        assertEquals("yesss", TextingStyle.stretchWord("yes"))
        assertEquals("goood", TextingStyle.stretchWord("god"))
        assertEquals("fuuuck", TextingStyle.stretchWord("fuck"))
        assertEquals("omggg", TextingStyle.stretchWord("omg"))
        // again: one more letter
        assertEquals("pleaseeee", TextingStyle.stretchWord("pleaseee"))
        assertEquals("yesss pleaseee i neeed you sooo bad babyyy", TextingStyle.stretched("yes please i need you so bad baby"))
        // the last word always
        assertEquals("touch meee", TextingStyle.stretched("touch me"))
        assertEquals("i waaant it", TextingStyle.stretched("i want it"))
        assertEquals("Yesss, pleaseee!", TextingStyle.stretched("Yes, please!"))
        assertEquals("yessss, pleaseeee!", TextingStyle.stretched("yesss, pleaseee!"))
    }

    @Test
    fun typosAreTheSameEachTime() {
        val text = "i have been thinking about your hands all morning and i really want them everywhere tonight"
        val once = TextingStyle.typos(text)
        assertEquals(once, TextingStyle.typos(text))
        assertNotEquals(text, once)
        // a typo or two, not a different text
        val words = text.split(" ")
        val changed = words.zip(once.split(" ")).count { (a, b) -> a != b }
        assertTrue(changed in 1..4, once)
        assertEquals(words.size, once.split(" ").size)
    }

    @Test
    fun crudeWordsStayReadable() {
        val text = "fuck, cock, pussy, wet daddy please"
        assertEquals(text, TextingStyle.typos(text))
        // names (upper case) and short words too
        assertEquals("Mia and Jake hi", TextingStyle.typos("Mia and Jake hi"))
        val mixed = "fuck me harder until everything shakes, your cock feels amazing"
        val out = TextingStyle.typos(mixed)
        assertTrue(out.startsWith("fuck me") && "your cock" in out, out)
    }

    @Test
    fun emoji() {
        assertEquals("i'm so wet 💦 for you baby 😘", TextingStyle.emojiHeavy("i'm so wet for you baby"))
        assertEquals("kissing 💋 and licking 👅 your cock 🍆", TextingStyle.emojiHeavy("kissing and licking your cock"))
        assertEquals("so wet! 💦 ", TextingStyle.emojiHeavy("so wet! "))
        // again: nothing more
        val once = TextingStyle.emojiHeavy("please, i need you so bad")
        assertEquals(once, TextingStyle.emojiHeavy(once))
        assertEquals("please 🥺, i need 🥺 you so bad 😈", once)
        assertEquals("teasing 😜", TextingStyle.emojiHeavy("teasing"))
        assertEquals("hello there", TextingStyle.emojiHeavy("hello there"))
    }

    @Test
    fun breathless() {
        assertEquals("p-please… don't s-stop… I-I'm close…", TextingStyle.breathless("please, don't stop. I'm close"))
        val long = TextingStyle.breathless("i want you to fuck me so hard right now")
        assertTrue(long.count { it == '…' } >= 3, long)
        assertTrue("f-fuck" in long, long)
        // a stuttered word is not stuttered again
        assertFalse("p-p-please" in TextingStyle.breathless("p-please… don't stop…"))
        assertEquals("o-oh…  ", TextingStyle.breathless("oh  "))
    }

    @Test
    fun capsMoans() {
        assertEquals("OHHH GOOOD YESSS", TextingStyle.capsMoans("oh god yes"))
        assertEquals("MMMM I want it, FUUUCK!", TextingStyle.capsMoans("mmm I want it, fuck!"))
        assertEquals("AHHHH YESSS", TextingStyle.capsMoans("ahh yes"))
        // without a moan the whole text
        assertEquals("I WANT YOU", TextingStyle.capsMoans("I want you"))
    }
}
