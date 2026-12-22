// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

/**
 * Turns text into "big letters": regional indicator symbols (🇷 🇪 🇴) and keycap digits (1\uFE0F\u20E3).
 * Two regional indicators next to each other are shown as a flag, so a zero-width space is put between letters.
 */
object BigLetters {
    private const val ZERO_WIDTH_SPACE = '\u200B'
    private const val REGIONAL_INDICATOR_A = 0x1F1E6

    @JvmStatic
    fun convert(text: CharSequence): String {
        val sb = StringBuilder()
        var previousWasLetter = false
        for (c in text) {
            val letter = when (c) {
                in 'a'..'z' -> c - 'a'
                in 'A'..'Z' -> c - 'A'
                else -> -1
            }
            if (letter >= 0) {
                if (previousWasLetter) sb.append(ZERO_WIDTH_SPACE)
                sb.appendCodePoint(REGIONAL_INDICATOR_A + letter)
                previousWasLetter = true
                continue
            }
            previousWasLetter = false
            if (c in '0'..'9' || c == '#' || c == '*') sb.append(c).append('\uFE0F').append('\u20E3')
            else sb.append(c)
        }
        return sb.toString()
    }
}
