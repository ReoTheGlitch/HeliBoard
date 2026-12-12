// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.latin.LatinIME
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class TextStyleTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @Test
    fun runes() {
        assertEquals("ᚠᚢᚦᚨᚱᚲ", TextStyle.RUNES.convert("futhark"))
        assertEquals("ᚱᛟᚲ", TextStyle.RUNES.convert("rock"), "ck is one sound")
        assertEquals("ᚲᛁᛜ", TextStyle.RUNES.convert("King"), "ng has its own rune, upper case is the same")
        assertEquals("ᚦᛖᛁᚱ", TextStyle.RUNES.convert("their"), "no ei rune in English words")
        assertEquals("ᚲᚹᛃᚲᛊ", TextStyle.RUNES.convert("cvyx"), "letters without a rune")
        assertEquals("ᚺᛁ, 2!", TextStyle.RUNES.convert("hi, 2!"))
        assertEquals("ᛁᛊᛏ", TextStyle.RUNES.convert("İST"), "Turkish dotted capital I lower cases to two characters")
        assertEquals("╎ᓭℸ̣", TextStyle.GALACTIC.convert("İST"))
    }

    @Test
    fun galactic() {
        assertEquals("ᔑʖᓵ↸ᒷ⎓⊣⍑╎⋮ꖌꖎᒲリ𝙹!¡ᑑ∷ᓭℸ̣⚍⍊∴/̇||⨅", TextStyle.GALACTIC.convert("abcdefghijklmnopqrstuvwxyz"))
        assertEquals("⍑╎ 1", TextStyle.GALACTIC.convert("Hi 1"))
    }
}
