// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.Context
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.json.Json

/**
 * the styles of the text converter tab: big letters, Elder Futhark runes and the Standard Galactic Alphabet.
 * [addsSpace]: a space is typed after the converted text, so the next word doesn't stick to it.
 */
internal enum class TextStyle(val recentsPref: String, val hintId: Int, val labelId: Int, val addsSpace: Boolean) {
    BIG_LETTERS(Settings.PREF_BIG_LETTERS_RECENTS, R.string.big_letters_hint, R.string.text_style_big_letters, false),
    RUNES(Settings.PREF_RUNES_TEXT_RECENTS, R.string.runes_text_hint, R.string.text_style_runes, true),
    GALACTIC(Settings.PREF_GALACTIC_TEXT_RECENTS, R.string.galactic_text_hint, R.string.text_style_galactic, true);

    fun convert(text: CharSequence): String = when (this) {
        BIG_LETTERS -> BigLetters.convert(text)
        RUNES -> AlphabetConverter.convert(text, AlphabetConverter.runes)
        GALACTIC -> AlphabetConverter.convert(text, AlphabetConverter.galactic)
    }

    val recents get() = TextRecents(recentsPref)

    /** the converted text as it is typed in the app */
    fun textToType(text: CharSequence): String {
        val converted = convert(text)
        return if (addsSpace && !converted.endsWith(" ")) "$converted " else converted
    }

    companion object {
        /** the style chosen last time */
        fun saved(): TextStyle {
            val name = Settings.getCurrentContext().prefs().getString(Settings.PREF_TEXT_STYLE, null)
            return entries.firstOrNull { it.name == name } ?: BIG_LETTERS
        }

        fun save(style: TextStyle) {
            Settings.getCurrentContext().prefs().edit { putString(Settings.PREF_TEXT_STYLE, style.name) }
        }
    }
}

/** letters to the symbols of the rune and Galactic tabs, from the same files as the tabs (symbol and latin letters per line) */
object AlphabetConverter {
    // runes for letters without their own rune, as usually done when writing English in runes
    private val extraRunes = mapOf("ck" to "ᚲ", "c" to "ᚲ", "q" to "ᚲ", "v" to "ᚹ", "x" to "ᚲᛊ", "y" to "ᛃ")

    val runes by lazy { load("emoji/RUNES.txt") - "ei" + extraRunes } // ᛇ (ei) is rare, "ei" in English words is not that sound
    val galactic by lazy { load("emoji/GALACTIC.txt") }

    private fun load(file: String): Map<String, String> = load(Settings.getCurrentContext(), file)

    fun load(context: Context, file: String): Map<String, String> =
        context.assets.open(file).reader().readLines().mapNotNull { line ->
            val space = line.lastIndexOf(' ')
            if (space <= 0) null else line.substring(space + 1) to line.substring(0, space)
        }.toMap()

    /** two-letter sounds (th, ng, ck) come first, other characters are kept */
    fun convert(text: CharSequence, map: Map<String, String>): String {
        // lower case per character: lowercase() of a whole string can change its length (İ becomes i and a dot)
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i].lowercaseChar()
            if (i + 1 < text.length) {
                val pair = map["$c${text[i + 1].lowercaseChar()}"]
                if (pair != null) { sb.append(pair); i += 2; continue }
            }
            sb.append(map[c.toString()] ?: text[i])
            i++
        }
        return sb.toString()
    }
}

/** the texts that were converted in one tab, newest first. The plain text is stored, it is converted when shown. */
class TextRecents(private val prefKey: String) {
    private val prefs get() = Settings.getCurrentContext().prefs()

    fun get(): MutableList<String> {
        val pref = prefs.getString(prefKey, "")
        if (pref.isNullOrEmpty()) return mutableListOf()
        return runCatching { Json.decodeFromString<MutableList<String>>(pref) }.getOrNull() ?: mutableListOf()
    }

    private fun set(texts: List<String>) {
        prefs.edit { putString(prefKey, Json.encodeToString(texts)) }
    }

    fun add(text: String) {
        if (text.isBlank()) return
        val recents = get()
        recents.removeAll { it == text }
        recents.add(0, text)
        set(recents.take(MAX_COUNT))
    }

    fun remove(text: String) {
        val recents = get()
        if (recents.removeAll { it == text }) set(recents)
    }

    companion object {
        const val MAX_COUNT = 30
    }
}
