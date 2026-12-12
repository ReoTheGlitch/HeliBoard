// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** what whisper heard goes into the text as it is, with a space where needed */
class VoiceTextTest {
    @Test
    fun spaces() {
        assertEquals("Hello there", VoiceText.prepare(" Hello there", null))
        assertEquals("Hello there", VoiceText.prepare(" Hello there", ""))
        assertEquals(" hello", VoiceText.prepare(" hello", "Hey"))
        assertEquals(" hello", VoiceText.prepare("hello", "Hey."))
        assertEquals("hello", VoiceText.prepare(" hello", "Hey "))
        assertEquals("hello", VoiceText.prepare(" hello", "Hey\n"))
        assertEquals(", right?", VoiceText.prepare(" , right?", "ok"))
        assertEquals("hi", VoiceText.prepare("hi", "("))
        assertEquals("two lines", VoiceText.prepare("  two\n lines ", null))
        assertEquals(" مرحبا", VoiceText.prepare(" مرحبا", "هلا"))
        assertEquals("؟ تمام", VoiceText.prepare("؟ تمام", "هلا"))
    }

    @Test
    fun nothingHeard() {
        assertEquals("", VoiceText.prepare("", "x"))
        assertEquals("", VoiceText.prepare("   ", "x"))
        assertEquals("", VoiceText.prepare(" [BLANK_AUDIO]", "x"))
        assertEquals("", VoiceText.prepare("(silence)", "x"))
        assertEquals("", VoiceText.prepare(" ...", "x"))
    }

    @Test
    fun nothingIsCensored() {
        val said = "Fuck, that cock is so hot, you dirty slut"
        assertEquals(said, VoiceText.prepare(" $said", null))
        val arabic = "نيك كس زب"
        assertEquals(arabic, VoiceText.prepare(arabic, null))
        assertEquals("[fuck] yes", VoiceText.prepare("[fuck] yes", null))
    }

    @Test
    fun prompts() {
        assertTrue("fuck" in VoiceText.prompt("en"))
        assertTrue("حبيبي" in VoiceText.prompt("ar"))
        assertTrue("fuck" in VoiceText.prompt("auto") && "حبيبي" in VoiceText.prompt("auto"))
    }
}
