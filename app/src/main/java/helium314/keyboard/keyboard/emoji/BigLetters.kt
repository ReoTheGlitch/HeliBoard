// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import androidx.core.content.edit
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.json.Json

/**
 * Turns text into "big letters": regional indicator symbols (🇷 🇪 🇴) and keycap digits (1️⃣).
 * Two regional indicators next to each other are shown as a flag, so a zero-width space is put between letters.
 */
object BigLetters {
    private const val ZERO_WIDTH_SPACE = '​'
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
            if (c in '0'..'9' || c == '#' || c == '*') sb.append(c).append('️').append('⃣')
            else sb.append(c)
        }
        return sb.toString()
    }

    /** the texts that were converted, newest first. The plain text is stored, it is converted when shown. */
    object Recents {
        const val MAX_COUNT = 30
        private val prefs get() = Settings.getCurrentContext().prefs()

        @JvmStatic
        fun get(): MutableList<String> {
            val pref = prefs.getString(Settings.PREF_BIG_LETTERS_RECENTS, Defaults.PREF_BIG_LETTERS_RECENTS)
            if (pref.isNullOrEmpty()) return mutableListOf()
            return runCatching { Json.decodeFromString<MutableList<String>>(pref) }.getOrNull() ?: mutableListOf()
        }

        private fun set(texts: List<String>) {
            prefs.edit { putString(Settings.PREF_BIG_LETTERS_RECENTS, Json.encodeToString(texts)) }
        }

        @JvmStatic
        fun add(text: String) {
            if (text.isBlank()) return
            val recents = get()
            recents.removeAll { it == text }
            recents.add(0, text)
            set(recents.take(MAX_COUNT))
        }

        @JvmStatic
        fun remove(text: String) {
            val recents = get()
            if (recents.removeAll { it == text }) set(recents)
        }
    }
}
