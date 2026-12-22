// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import org.junit.Test
import kotlin.test.assertEquals

class BigLettersTest {
    @Test
    fun convertsLettersAndDigits() {
        // a zero-width space between letters, else 🇷🇪 would be the flag of Réunion
        assertEquals("🇷​🇪​🇴", BigLetters.convert("reo"))
        assertEquals(BigLetters.convert("reo"), BigLetters.convert("REO"))
        assertEquals("🇦 🇧", BigLetters.convert("a b"))
        assertEquals("1️⃣!", BigLetters.convert("1!"))
        assertEquals("é", BigLetters.convert("é"))
    }
}
