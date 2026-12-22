// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.util.Locale

/** Writes a line the way a character texts, by the "Texting style" of her card ([HerVoice.TEXTING]); what can't be done to a text is left out. */
object HerTexting {
    private val NO = Regex("\\b(no|without|never|not)\\b")

    /** [line] as the character of [card] texts it, [hot] when she is excited, with clean emoji when not [spicy]; what is between stars is not said, it stays */
    fun apply(card: Card?, line: String, locale: Locale, hot: Boolean = false, spicy: Boolean = true): String {
        val style = card?.let { HerVoice.items(it, HerVoice.TEXTING) }.orEmpty().map { it.lowercase() }
        if (style.isEmpty()) return line
        val parts = line.split('*')
        // a star that is not closed is just a star
        if (parts.size % 2 == 0) return line
        val last = parts.indices.lastOrNull { it % 2 == 0 && parts[it].any { c -> c.isLetter() } } ?: return line
        return parts.mapIndexed { i, part ->
            if (i % 2 != 0 || part.none { it.isLetter() }) part
            // the spaces around it belong to the stars
            else part.takeWhile { it.isWhitespace() } + say(style, part.trim(), locale, hot, i == last, spicy) + part.takeLastWhile { it.isWhitespace() }
        }.joinToString("*")
    }

    private fun emoji(text: String): List<String> {
        val found = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp >= 0x1F000 || cp in 0x2600..0x27BF) found.add(String(Character.toChars(cp)))
            i += Character.charCount(cp)
        }
        return found
    }

    private fun say(style: List<String>, text: String, locale: Locale, hot: Boolean, atEnd: Boolean, spicy: Boolean): String {
        // what is only so sometimes
        val now = style.filter { ("when horny" !in it && "when excited" !in it || hot) && ("when shy" !in it || !hot) }
        fun has(word: String) = now.any { word in it && !NO.containsMatchIn(it) }
        var out = text
        if (has("\"ur\"")) out = out.replace(Regex("\\byou['’]re\\b", RegexOption.IGNORE_CASE), "ur").replace(Regex("\\byour\\b", RegexOption.IGNORE_CASE), "ur")
            .replace(Regex("\\byou\\b", RegexOption.IGNORE_CASE), "u")
        if (has("typos")) out = TextingStyle.typos(out)
        if (has("stretched")) out = TextingStyle.stretched(out)
        if (has("\"...\"")) out = out.replace(Regex("(?<=[\\p{L}\\d])\\.(?= |$)"), "...")
        if (has("!!!")) out = out.replace(Regex("(?<=[\\p{L}\\d])[.!]$"), "!!!")
        if (has("lowercase") || now.any { "no caps" in it }) out = TextingStyle.lowercase(out, locale)
        if (now.any { "no punctuation" in it || "without punctuation" in it }) out = TextingStyle.noPunctuation(out)
        if (atEnd) {
            if (has("\"lol\"")) out += " lol"
            if (has("~ at the end")) out = out.trimEnd('.') + "~"
        }
        if (has("lots of emoji")) out = TextingStyle.emojiHeavy(out, spicy)
        // "with 😏 and 😈": one of them, the same one for the same text
        else if (atEnd) now.filter { !NO.containsMatchIn(it) }.flatMap { s -> emoji(s) }.filter { spicy || !HerVoice.CRUDE.containsMatchIn(it) }.distinct()
            .takeIf { it.isNotEmpty() }?.let { own -> out += " " + own[Math.floorMod(text.hashCode(), own.size)] }
        return out
    }
}
