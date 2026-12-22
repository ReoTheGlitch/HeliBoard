// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.util.Locale
import kotlin.random.Random

/**
 * Her texting style: changes of the selection or paragraph that make a text look typed fast and excited on a phone.
 * All are the same for the same text (typos too), so undo and doing it again give the same result.
 */
object TextingStyle {
    private val WORD = Regex("[\\p{L}][\\p{L}'’]*")
    /** :) ;P <3 =D and the like stay as they are */
    private val EMOTICON = Regex("(?<!\\S)([:;=8][-'^]?[)(DPpOo3*/\\\\|\\]\\[]+|<3+|xD+|XD+)(?!\\S)")

    // ---------- lower case and no punctuation ----------
    fun lowercase(text: String, locale: Locale = Locale.ROOT) = text.lowercase(locale)

    /** "Don't stop, please!!" → "dont stop please"; emoticons, emoji and numbers like 3.5 or 8:30 stay */
    fun noPunctuation(text: String): String {
        val kept = mutableListOf<String>()
        val masked = EMOTICON.replace(text) { kept.add(it.value); "\u0000${kept.size - 1}\u0000" }
        val out = StringBuilder()
        for ((i, c) in masked.withIndex()) {
            val digits = c in ".,:" && masked.getOrNull(i - 1)?.isDigit() == true && masked.getOrNull(i + 1)?.isDigit() == true
            if (!digits && c in PUNCTUATION) continue
            out.append(c)
        }
        // no double spaces where marks were, and no space before the end of a line
        val cleaned = out.toString().replace(Regex("[ \\t]{2,}"), " ").replace(Regex("[ \\t]+(\\n|$)"), "$1")
        val restored = Regex("\u0000(\\d+)\u0000").replace(cleaned) { kept[it.groupValues[1].toInt()] }
        // the space after the word stays, so the next word is not glued to it
        return restored.trimEnd() + text.substring(text.trimEnd().length)
    }
    private const val PUNCTUATION = ".,;:!?¿¡\"“”'’…"

    // ---------- stretched words ----------
    /** words that are stretched in texting; the last word of the text is stretched too */
    private val STRETCHY = setOf("please", "yes", "yeah", "god", "omg", "more", "so", "baby", "babe", "daddy", "fuck", "harder",
        "now", "need", "want", "mine", "good", "hard", "deep", "there", "close", "cum", "cumming", "ok", "okay", "no", "oh", "ah",
        "mm", "mmm", "hey", "hi", "love", "miss", "why", "what", "yours", "sir", "stop", "fuck", "wet", "soo", "sooo", "ugh", "hmm")
    private const val END_STRETCH = "aeiouyshmrwz"

    /** "please" → "pleaseee", "yes" → "yesss", "god" → "goood"; a stretched word gets one more letter */
    fun stretchWord(word: String): String {
        if (Regex("(\\p{L})\\1{2,}").containsMatchIn(word)) return WritingText.stretch(word)
        val last = word.indexOfLast { it.isLetter() }
        if (last < 0) return word
        val c = word[last]
        val end = c.lowercaseChar() in END_STRETCH || c.lowercaseChar() == 'g' && word.getOrNull(last - 1)?.lowercaseChar() == 'm' // omggg
        return if (end) word.substring(0, last + 1) + c.toString().repeat(2) + word.substring(last + 1)
            else WritingText.stretch(word)
    }

    /** stretches the words that are said longer in texts, and the last word if it ends in a sound that can be held */
    fun stretched(text: String): String {
        val words = WORD.findAll(text).toList()
        if (words.isEmpty()) return text
        return replaceWords(text) { i, w ->
            val last = i == words.lastIndex && w.last().lowercaseChar() in END_STRETCH
            if (last || base(w) in STRETCHY) stretchWord(w) else w
        }
    }

    /** the word lower case and without stretching: "Pleaseee" → "please" */
    private fun base(word: String) = word.lowercase().replace('’', '\'').replace(Regex("(\\p{L})\\1{2,}"), "$1")

    // ---------- typos ----------
    /** crude words and names are not changed: they must stay readable */
    private val KEEP = setOf("fuck", "fucking", "fucked", "cock", "dick", "pussy", "cunt", "tits", "titties", "boobs", "ass",
        "clit", "cum", "cumming", "wet", "hard", "horny", "slut", "whore", "nipples", "nipple", "balls", "shaft", "throat",
        "suck", "sucking", "lick", "licking", "daddy", "baby", "babe", "please")
    private val NEIGHBOURS = mapOf(
        'q' to "wa", 'w' to "qes", 'e' to "wrd", 'r' to "etf", 't' to "ryg", 'y' to "tuh", 'u' to "yij", 'i' to "uok", 'o' to "ipl",
        'p' to "ol", 'a' to "qsz", 's' to "adw", 'd' to "sfe", 'f' to "dgr", 'g' to "fht", 'h' to "gjy", 'j' to "hku", 'k' to "jli",
        'l' to "ko", 'z' to "xa", 'x' to "zcs", 'c' to "xvd", 'v' to "cbf", 'b' to "vng", 'n' to "bmh", 'm' to "nj")

    /**
     * Some typos of fast typing: swapped, doubled, missed or next-key letters, in about one word of five (at least one).
     * The same text always gets the same typos; crude words, short words and names are left alone.
     */
    fun typos(text: String): String {
        val words = WORD.findAll(text).toList()
        val random = Random(text.hashCode())
        val candidates = words.indices.filter { i ->
            val w = words[i].value
            w.length >= 4 && w.all { it.isLetter() } && w == w.lowercase() && base(w) !in KEEP
        }
        if (candidates.isEmpty()) return text
        val count = maxOf(1, candidates.size / 5)
        val chosen = candidates.shuffled(random).take(count).toSet()
        return replaceWords(text) { i, w -> if (i in chosen) typo(w, random) else w }
    }

    private fun typo(word: String, random: Random): String {
        // not the first letter: the word stays easy to read
        val i = 1 + random.nextInt(word.length - 1)
        return when (random.nextInt(4)) {
            0 -> if (i < word.length - 1 && word[i] != word[i + 1]) word.substring(0, i) + word[i + 1] + word[i] + word.substring(i + 2)
                else word.substring(0, i) + word[i] + word.substring(i)
            1 -> word.substring(0, i) + word[i] + word.substring(i)
            2 -> if (word.length > 4) word.removeRange(i, i + 1) else word.substring(0, i) + word[i] + word.substring(i)
            else -> NEIGHBOURS[word[i]]?.let { n -> word.substring(0, i) + n[random.nextInt(n.length)] + word.substring(i + 1) }
                ?: (word.substring(0, i) + word[i] + word.substring(i))
        }
    }

    // ---------- emoji ----------
    /** an emoji that fits a word; looked up without endings like -ing, -ed, -s and -y */
    private val EMOJI = mapOf(
        "wet" to "💦", "cum" to "💦", "came" to "💦", "drip" to "💦", "squirt" to "💦", "soak" to "💦",
        "hard" to "🍆", "cock" to "🍆", "dick" to "🍆",
        "ass" to "🍑", "booty" to "🍑", "butt" to "🍑", "spank" to "🍑",
        "tits" to "🍒", "titty" to "🍒", "boob" to "🍒",
        "kiss" to "💋", "lip" to "💋",
        "lick" to "👅", "tongue" to "👅", "taste" to "😋", "eat" to "😋", "suck" to "😋",
        "hot" to "🥵", "fuck" to "🥵", "horny" to "🥵", "moan" to "😩", "god" to "😩", "mmm" to "😩", "mm" to "😩",
        "naughty" to "😈", "bad" to "😈", "daddy" to "😈", "bite" to "😈", "dirty" to "😈", "slut" to "😈",
        "please" to "🥺", "need" to "🥺", "beg" to "🥺", "miss" to "🥺",
        "want" to "😏", "tease" to "😜", "ready" to "😏",
        "love" to "❤️", "baby" to "😘", "babe" to "😘",
        "sexy" to "😍", "pretty" to "😍", "beautiful" to "😍", "cute" to "🥰", "happy" to "😊", "smile" to "😊",
        "shy" to "🙈", "blush" to "😳", "sad" to "😢", "cry" to "😭", "haha" to "😂", "lol" to "😂", "lmao" to "😂",
        "fire" to "🔥", "spicy" to "🌶️", "touch" to "🤤", "drool" to "🤤", "tie" to "⛓️", "rope" to "⛓️",
    )

    fun emojiFor(word: String): String? {
        val w = base(word)
        EMOJI[w]?.let { return it }
        for (ending in listOf("ing", "ed", "es", "s", "y", "ier", "iest")) {
            if (w.length > ending.length + 2 && w.endsWith(ending)) {
                val stem = w.dropLast(ending.length)
                EMOJI[stem]?.let { return it }
                EMOJI[stem + "e"]?.let { return it } // teasing → tease
                if (stem.length > 2 && stem.last() == stem[stem.length - 2]) EMOJI[stem.dropLast(1)]?.let { return it } // wetter → wet
            }
        }
        return null
    }

    /** an emoji after each word that has one; where one is already there nothing is added, so it can be tapped again */
    fun emojiHeavy(text: String, spicy: Boolean = true): String {
        val out = StringBuilder()
        var pos = 0
        for (m in WORD.findAll(text)) {
            out.append(text, pos, m.range.last + 1)
            pos = m.range.last + 1
            val emoji = emojiFor(m.value)?.takeIf { spicy || !HerVoice.CRUDE.containsMatchIn(it) } ?: continue
            // after ! and ?, like "wet! 💦", but before a comma or full stop
            var end = pos
            while (end < text.length && text[end] in "!?~") end++
            val rest = text.substring(end).trimStart(' ')
            if (rest.startsWith(emoji) || rest.firstOrNull()?.let { isEmojiStart(rest) } == true) continue
            out.append(text, pos, end).append(' ').append(emoji)
            pos = end
        }
        out.append(text.substring(pos))
        return out.toString()
    }

    private fun isEmojiStart(text: String): Boolean {
        val cp = text.codePointAt(0)
        return cp >= 0x1F000 || cp in 0x2600..0x27BF
    }

    // ---------- breathless ----------
    private val STUTTER = setOf("please", "yes", "i", "i'm", "more", "harder", "fuck", "god", "need", "want", "stop", "oh",
        "deeper", "faster", "cum", "cumming", "baby", "daddy")

    /** "please don't stop, I'm close" → "p-please… don't stop… I-I'm close…"; the words she would gasp are stuttered */
    fun breathless(text: String): String {
        val trimmed = text.trimEnd()
        val space = text.substring(trimmed.length)
        val parts = trimmed.split(Regex("(?<=[.,;:!?…])\\s+|\\s+(?=—)")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return text
        val clauses = parts.flatMap { part ->
            // long parts get a breath every 3 words
            val words = part.trim().split(Regex("\\s+"))
            if (words.size <= 4) listOf(part.trim()) else words.chunked(3).map { it.joinToString(" ") }
        }
        // one word a clause, three at most
        var stuttered = 0
        val out = clauses.joinToString(" ") { clause ->
            var inClause = false
            val words = clause.split(" ").map { w ->
                val b = base(w.trim('.', ',', ';', ':', '!', '?', '…', '-', '—'))
                if (stuttered < 3 && !inClause && b in STUTTER && !w.contains(Regex("^\\W*\\p{L}-"))) {
                    stuttered++
                    inClause = true
                    // "I'm" → "I-I'm", not "I-i'm"
                    if (w.startsWith("I")) "I-$w" else WritingText.stutter(w)
                } else w
            }
            words.joinToString(" ").trimEnd('.', ',', ';', ':', '…', ' ') + "…"
        }
        return out + space
    }

    // ---------- moans in caps ----------
    private val MOAN = Regex("^(a+h+|o+h+|m{2,}h*|u+g+h+|u+h+|h+n+g+h*|n+g+h+|o+m+g+|y+e+s+|f+u+c+k+|g+o+d+|p+l+e+a+s+e+|" +
        "m+o+r+e+|h+a+r+d+e+r+|d+e+e+p+e+r+|f+a+s+t+e+r+|d+a+d+d+y+|y+e+a+h+)$", RegexOption.IGNORE_CASE)

    /** "oh god yes" → "OHHH GOOOD YESSS": the moans in caps and stretched; without moans the whole text in caps */
    fun capsMoans(text: String, locale: Locale = Locale.ROOT): String {
        var found = false
        val out = replaceWords(text) { _, w ->
            if (MOAN.matches(w)) { found = true; stretchWord(w).uppercase(locale) } else w
        }
        return if (found) out else text.uppercase(locale)
    }

    /** [change] for each word with its number */
    private fun replaceWords(text: String, change: (Int, String) -> String): String {
        val out = StringBuilder()
        var pos = 0
        WORD.findAll(text).forEachIndexed { i, m ->
            out.append(text, pos, m.range.first).append(change(i, m.value))
            pos = m.range.last + 1
        }
        out.append(text.substring(pos))
        return out.toString()
    }
}
