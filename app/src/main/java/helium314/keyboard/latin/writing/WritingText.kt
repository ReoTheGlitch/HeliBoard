// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.util.Locale

/** text changes of the writing tools; they work on a word or a selection and can be applied again for more */
object WritingText {
    // ---------- case ----------
    /** in the language of the keyboard ([Locale.ROOT] if not known), not of the phone: "i" is "I" in English on a Turkish phone */
    fun upper(text: String, locale: Locale = Locale.ROOT) = text.uppercase(locale)
    fun lower(text: String, locale: Locale = Locale.ROOT) = text.lowercase(locale)

    /** first letter of each word upper case */
    fun title(text: String) = lower(text).replace(Regex("(^|[\\s\"(*_~\\-])(\\p{L})")) { it.groupValues[1] + it.groupValues[2].uppercase() }

    /** first letter of each sentence upper case, the rest lower case; "I" stays upper case */
    fun sentence(text: String): String {
        val lower = lower(text).replace(Regex("\\bi\\b")) { "I" }.replace(Regex("\\bi'")) { "I'" }
        return lower.replace(Regex("(^\\W*|[.!?…]\\s+\\W*)(\\p{L})")) { it.groupValues[1] + it.groupValues[2].uppercase() }
    }

    fun alternating(text: String): String {
        var upper = false
        return buildString {
            text.forEach { c ->
                if (c.isLetter()) {
                    append(if (upper) c.uppercaseChar() else c.lowercaseChar())
                    upper = !upper
                } else append(c)
            }
        }
    }

    /** s p a c e d  o u t, applied again it's undone */
    fun spaced(text: String): String {
        // by what is seen as one character, an emoji can have several
        fun characters(word: String) = Regex("\\X").findAll(word).map { it.value }
        val lines = text.lines()
        val isSpaced = lines.any { " " in it } && lines.filter { it.isNotEmpty() }
            .all { line -> line.split("  ").all { word -> word.split(" ").all { it.isNotEmpty() && characters(it).count() == 1 } } }
        return lines.joinToString("\n") { line ->
            if (isSpaced) line.split("  ").joinToString(" ") { it.replace(" ", "") }
            else line.split(" ").joinToString("  ") { characters(it).joinToString(" ") }
        }
    }

    /** lower → Title → UPPER → lower */
    fun cycleCase(text: String) = when {
        text == lower(text) -> title(text).takeIf { it != text } ?: upper(text)
        text == upper(text) -> lower(text)
        text == title(text) -> upper(text)
        else -> upper(text)
    }

    // ---------- wrapping ----------
    /** wraps the text, or unwraps it if it's already wrapped like this */
    fun wrap(text: String, open: String, close: String): String {
        val trimmed = text.trim()
        val start = text.length - text.trimStart().length
        val end = text.trimEnd().length
        if (isWrapped(trimmed, open, close))
            return text.substring(0, start) + trimmed.substring(open.length, trimmed.length - close.length) + text.substring(end)
        return text.substring(0, start) + open + text.substring(start, end) + close + text.substring(end)
    }

    /** wrapped as a whole, not like *smiles* hi *waves* */
    private fun isWrapped(text: String, open: String, close: String): Boolean {
        if (text.length < open.length + close.length || !text.startsWith(open) || !text.endsWith(close)) return false
        val inside = text.substring(open.length, text.length - close.length)
        return open !in inside && close !in inside || isWrapped(inside, open, close)
    }

    // ---------- moans and sounds ----------
    private const val VOWELS = "aeiouyAEIOUY"
    private const val END_STRETCH = "hmnoaiuyrsHMNOAIUYRS"

    /** ah → ahhh → ahhhh, fuck → fuuuck, please → pleeease; a run of 3 or more letters gets one more */
    fun stretch(word: String): String {
        if (word.isEmpty()) return word
        // the place that was stretched before
        Regex("(\\p{L})\\1{2,}").findAll(word).lastOrNull()?.let { return word.substring(0, it.range.last + 1) + it.groupValues[1] + word.substring(it.range.last + 1) }
        val letters = word.indices.filter { word[it].isLetter() }
        if (letters.isEmpty()) return word
        val last = letters.last()
        val lastChar = word[last]
        val index = if (lastChar in END_STRETCH && (letters.size <= 4 || lastChar in "hmHM" || word.getOrNull(last - 1) == lastChar)) last
            else {
                // the last vowel group, but not a silent e at the end
                val candidates = letters.filter { word[it] in VOWELS && !(it == last && word[it] in "eE" && letters.size > 3) }
                val v = candidates.lastOrNull() ?: last
                // first vowel of that group: pl[e]ase
                var i = v
                while (i - 1 >= 0 && word[i - 1] in VOWELS && word[i - 1] != 'y') i--
                i
            }
        val c = word[index]
        // a letter that is already doubled gets one more, others two more
        val add = if (word.getOrNull(index + 1) == c || word.getOrNull(index - 1) == c) 1 else 2
        return word.substring(0, index + 1) + c.toString().repeat(add) + word.substring(index + 1)
    }

    /** please → p-please → p-p-please */
    fun stutter(word: String): String {
        val start = word.indexOfFirst { it.isLetter() }
        if (start < 0) return word
        val prefix = word.substring(0, start)
        val rest = word.substring(start)
        val first = rest[0]
        val repeated = Regex("^((\\p{L})-)+").find(rest)
        val head = repeated?.value ?: ""
        val body = rest.substring(head.length)
        val letter = if (head.isEmpty()) first.toString() else head[0].toString()
        val bodyStart = if (head.isEmpty() && body.length > 1 && !(body.length > 1 && body[1].isUpperCase())) body[0].lowercase() + body.substring(1) else body
        return prefix + letter + "-" + head + bodyStart
    }

    private val TRAILS = listOf("~", "…", "–", "—")

    /** adds ~, then … – — and none again */
    fun trail(text: String): String {
        val trimmed = text.trimEnd()
        val space = text.substring(trimmed.length)
        val current = TRAILS.indexOfFirst { trimmed.endsWith(it) }
        val base = if (current >= 0) trimmed.removeSuffix(TRAILS[current]) else trimmed
        val next = if (current == TRAILS.lastIndex) "" else TRAILS[current + 1]
        return base + next + space
    }

    /** mm → mmmm! → MMMMM!! → mm again */
    fun intensity(text: String): String {
        val trimmed = text.trimEnd()
        val space = text.substring(trimmed.length)
        val marks = trimmed.takeLastWhile { it == '!' }.length
        val base = trimmed.dropLast(marks)
        return when {
            marks == 0 -> stretchLastWord(base) + "!" + space
            marks == 1 -> upper(stretchLastWord(base)) + "!!" + space
            else -> lower(Regex("(\\p{L})\\1{2,}").replace(base) { it.groupValues[1].repeat(2) }) + space
        }
    }

    private fun stretchLastWord(text: String): String {
        val m = Regex("\\p{L}[\\p{L}']*").findAll(text).lastOrNull() ?: return text
        return text.substring(0, m.range.first) + stretch(m.value) + text.substring(m.range.last + 1)
    }

    /** "don't stop please" → "don't… s-stop… please…" */
    fun broken(text: String): String {
        val trimmed = text.trimEnd()
        val space = text.substring(trimmed.length)
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return trail(text)
        return words.mapIndexed { i, w ->
            val word = if (i % 2 == 1 && w.firstOrNull()?.isLetter() == true) stutter(w) else w
            word.trimEnd('.', ',', '…') + "…"
        }.joinToString(" ") + space
    }

    // ---------- point of view ----------
    enum class Person(val subject: String, val obj: String, val possessive: String, val possessivePronoun: String, val reflexive: String, val be: String, val bePast: String, val have: String) {
        I("I", "me", "my", "mine", "myself", "am", "was", "have"),
        YOU("you", "you", "your", "yours", "yourself", "are", "were", "have"),
        SHE("she", "her", "her", "hers", "herself", "is", "was", "has"),
        HE("he", "him", "his", "his", "himself", "is", "was", "has"),
        THEY("they", "them", "their", "theirs", "themself", "are", "were", "have");
    }

    private enum class Form { SUBJECT, OBJECT, POSSESSIVE, POSSESSIVE_PRONOUN, REFLEXIVE }

    private fun Person.form(f: Form) = when (f) {
        Form.SUBJECT -> subject
        Form.OBJECT -> obj
        Form.POSSESSIVE -> possessive
        Form.POSSESSIVE_PRONOUN -> possessivePronoun
        Form.REFLEXIVE -> reflexive
    }

    private val CONTRACTIONS = mapOf("'m" to "be", "'s" to "be", "'re" to "be", "'ve" to "have", "'ll" to "'ll", "'d" to "'d")

    /**
     * Changes the pronouns of [from] to [to], e.g. I/me/my to she/her/her, with "am/is/are" and contractions after them.
     * Other verbs are not changed (I want → she want).
     */
    fun changePerson(text: String, from: Person, to: Person): String {
        if (from == to) return text
        val word = Regex("\\p{L}+(?:['’]\\p{L}+)*")
        val out = StringBuilder()
        var pos = 0
        var lastSubject = false
        val matches = word.findAll(text).toList()
        for ((i, m) in matches.withIndex()) {
            out.append(text, pos, m.range.first)
            pos = m.range.last + 1
            val curly = '’' in m.value
            val w = m.value.replace('’', '\'')
            val lowerW = w.lowercase()
            // the next word, if only spaces are between: "her hand", not "her. Hand"
            val next = matches.getOrNull(i + 1)?.takeIf { text.substring(pos, it.range.first).isBlank() }?.value?.lowercase()?.replace('’', '\'')
            val before = matches.getOrNull(i - 1)?.takeIf { text.substring(it.range.last + 1, m.range.first).isBlank() }?.value
                ?.lowercase()?.replace('’', '\'')
            // contraction like I'm or she's
            val apostrophe = lowerW.indexOf('\'')
            val base = if (apostrophe > 0) lowerW.substring(0, apostrophe) else lowerW
            val suffix = if (apostrophe > 0) lowerW.substring(apostrophe) else ""
            val form = if (from == Person.YOU && base == "you")
                    (if (suffix.isNotEmpty() || isSubject(before, next)) Form.SUBJECT else Form.OBJECT)
                else formOf(base, from, next)
            if (form == null) {
                // the verb after a replaced subject
                out.append(if (lastSubject) verb(m.value, from, to) else m.value)
                lastSubject = false
                continue
            }
            var replacement = to.form(form)
            if (suffix.isNotEmpty() && form == Form.SUBJECT) {
                replacement += when (CONTRACTIONS[suffix]) {
                    "be" -> when (to.be) { "am" -> "'m"; "is" -> "'s"; else -> "'re" }
                    "have" -> if (to.have == "has") "'s" else "'ve"
                    else -> suffix
                }
            } else replacement += suffix
            replacement = matchCase(w, replacement, m.range.first == 0 || text.substring(0, m.range.first).trimEnd().let { it.isEmpty() || it.last() in ".!?\"*(" })
            out.append(if (curly) replacement.replace('\'', '’') else replacement)
            lastSubject = form == Form.SUBJECT && suffix.isEmpty()
        }
        out.append(text.substring(pos))
        return out.toString()
    }

    // before "you" as the one who does it: a new part of the sentence, or a question
    private val CLAUSE_START = setOf("and", "but", "or", "if", "when", "whenever", "while", "because", "that", "so", "then", "as", "since",
        "until", "before", "what", "where", "how", "why", "who", "though", "once", "now", "yes", "no", "hey", "oh", "maybe", "every", "time",
        "way", "everything", "anything", "all", "thing")
    private val QUESTION = setOf("are", "were", "did", "don't", "didn't", "aren't", "weren't", "can", "could", "will", "would", "should",
        "can't", "couldn't", "won't", "wouldn't", "shouldn't", "shall", "may", "might")
    private val HELPING_VERBS = QUESTION + setOf("have", "had", "haven't", "hadn't", "do", "must", "always", "never")
    private val THINKING = setOf("know", "think", "thought", "said", "say", "bet", "hope", "wish", "guess", "believe", "sure", "swear",
        "see", "knew", "told")
    private val AFTER_THINKING = setOf("want", "wanted", "like", "liked", "love", "loved", "need", "needed", "feel", "felt", "look", "looked",
        "know", "knew", "taste", "get", "got", "make", "made", "go", "went", "come", "came", "take", "took", "think", "thought", "said", "miss",
        "missed")
    // "make you", "let you" are followed by a verb too, but you are not the one who does it
    private val CAUSING = setOf("make", "makes", "making", "made", "let", "lets", "letting", "help", "helping", "watch", "watching", "to",
        "for", "with", "of", "on", "at", "in", "inside", "behind", "over", "under", "from", "about", "around", "want", "need", "love")

    /** whether "you" between these words is the one who does something: "you want", "I know you want", not "I want you" */
    private fun isSubject(before: String?, next: String?): Boolean = when {
        before == null -> true
        before in CAUSING -> false
        next == null -> before in QUESTION
        before in CLAUSE_START || before in QUESTION || before == "do" && next !in setOf("so", "right", "good", "hard", "again") -> true
        next in HELPING_VERBS -> true
        else -> before in THINKING && next in AFTER_THINKING
    }

    private fun formOf(word: String, p: Person, next: String?): Form? {
        val isNoun = next != null && next !in setOf("and", "or", "to", "for", "with", "in", "on", "at", "from", "up", "down", "out", "off",
            "back", "so", "too", "again", "the", "a", "an", "that", "this", "but", "as", "like", "into", "over", "while")
        return when (word) {
            p.subject.lowercase() -> Form.SUBJECT // "you" can be the object too, see isSubject
            p.reflexive -> Form.REFLEXIVE
            p.possessivePronoun -> if (p.possessivePronoun == p.possessive) (if (isNoun) Form.POSSESSIVE else Form.POSSESSIVE_PRONOUN) else Form.POSSESSIVE_PRONOUN
            p.possessive -> if (p.possessive == p.obj) (if (isNoun) Form.POSSESSIVE else Form.OBJECT) else Form.POSSESSIVE
            p.obj -> Form.OBJECT
            else -> null
        }
    }

    private fun verb(word: String, from: Person, to: Person): String {
        val lowerW = word.lowercase()
        val replacement = when (lowerW) {
            from.be -> to.be
            from.bePast -> to.bePast
            from.have -> to.have
            "am", "is", "are" -> to.be
            "was", "were" -> to.bePast
            else -> return word
        }
        return matchCase(word, replacement, false)
    }

    /** [replacement] in the case of [original]: Word -> Replacement, WORD -> REPLACEMENT */
    fun matchCase(original: String, replacement: String) = matchCase(original, replacement, false)

    private fun matchCase(original: String, replacement: String, sentenceStart: Boolean): String = when {
        original.length > 1 && original == original.uppercase() && original != "I" -> replacement.uppercase()
        replacement.startsWith("I") && (replacement == "I" || replacement.startsWith("I'")) -> replacement
        // "I" is always upper case, that doesn't say anything about the new word
        original == "I" || original.startsWith("I'") -> if (sentenceStart) replacement.replaceFirstChar { it.uppercase() } else replacement
        original[0].isUpperCase() || sentenceStart -> replacement.replaceFirstChar { it.uppercase() }
        else -> replacement
    }

    /** the person of the first pronoun found in the text, to change from */
    fun detectPerson(text: String): Person? {
        val words = Regex("[\\p{L}]+").findAll(text).map { it.value.lowercase() }
        for (w in words) {
            when (w) {
                "i", "me", "my", "mine", "myself" -> return Person.I
                "she", "her", "hers", "herself" -> return Person.SHE
                "he", "him", "his", "himself" -> return Person.HE
                "they", "them", "their", "theirs", "themself", "themselves" -> return Person.THEY
                "you", "your", "yours", "yourself" -> return Person.YOU
            }
        }
        return null
    }

    // ---------- counting ----------
    fun wordCount(text: String) = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’-]*").findAll(text).count()
    fun charCount(text: String) = text.codePointCount(0, text.length)
}
