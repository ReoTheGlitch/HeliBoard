// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

/**
 * Where the letters of the alphabet tabs (runes, Standard Galactic Alphabet, letter emojis) are:
 * at the place of their latin letter on a qwerty keyboard, so they are found like on the normal keyboard.
 */
object AlphabetLayout {
    const val COLUMNS = 10f
    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val rowOffsets = listOf(0f, 0.5f, 1.5f)

    // runes for sounds without their own latin letter go to free places of the runes
    private val extraPlaces = mapOf("th" to "q", "ei" to "y", "ng" to "x")
    // keys without latin letter (the rune punctuation) go to the other free places, then after the last row
    private val freePlaces = listOf("c", "v")

    /** row and column for a key with the latin letter [hint]. [otherIndex] counts the keys without latin letter */
    fun position(hint: String?, otherIndex: Int): Pair<Int, Float> {
        val letter = if (hint == null) freePlaces.getOrNull(otherIndex) else extraPlaces[hint] ?: hint
        rows.forEachIndexed { row, letters ->
            val column = if (letter?.length == 1) letters.indexOf(letter) else -1
            if (column >= 0) return row to rowOffsets[row] + column
        }
        // after the last letter of the last row
        val after = if (hint == null) otherIndex - freePlaces.size else 0
        return rows.lastIndex to rowOffsets.last() + rows.last().length + after
    }
}
