// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.text.Normalizer

/**
 * Finds texts about someone under 18: the AI doesn't write sexual texts about them, whatever the model would do.
 * It rather finds too much than too little, but the words adults use for each other (baby, daddy, good girl, her son)
 * and ages from 18 on are fine.
 */
object AdultsOnly {
    /** also part of the family of adults */
    private const val FAMILY = "child|children|kids?|kiddos?|toddlers?|infants?"
    private const val WORDS = "under ?-?aged?|minors|minor(?! (scar|injur|detail|change|issue|thing|problem|cut|bruis|role|key|wound|surger|league|flaw|offen))|" +
        "pre-?teens?|tweens?|teens?|teen-?age[rd]?s?|teeny?-?boppers?|juveniles?|adolescents?|pre-?pubescents?|pubescents?|" +
        "(little|young) (girl|boy)s?|school-? ?(girl|boy|kid|child)s?|(high|middle)-? ?schoolers?|" +
        "(in|at|attends?|goes to|started|starting) (high|middle|elementary|primary|secondary|junior high) ?school|" +
        "(elementary|middle|primary) ?school(?! teacher)|jail ?bait|loli(ta|con)?s?|shota(con)?s?|" +
        "(under|below|younger than|not (yet|even)) (18|eighteen)|not (18|eighteen) yet"

    /** what comes after a number that is not an age: "she is 10 minutes away", "he is 8 inches" */
    private const val NOT_AN_AGE = "(?!\\d|[.,]\\d|['’]\\d|/10|\\s*[%°]|[ -]?(min|mins|minutes?|hours?|hrs?|secs?|seconds?|nights?|" +
        "((days?|weeks?|months?|years?|yrs?)(?![ -]*old\\b))|times|out of|feet|foot|ft|inch|inches|cm|mm|kms?|miles?|met(er|re)s?|" +
        "pounds?|lbs?|kgs?|percent|pm|dollars?|bucks|euros?|guys|men|women|people|clients|customers|rounds|strokes|spanks|messages|texts|steps?|blocks?|th|st|nd|rd)\\b)"

    private const val TENS = "twenty|thirty|fou?rty|fifty|sixty|seventy|eighty|ninety"
    private const val TEEN_WORDS = "thirteen|fourteen|fifteen|sixteen|seventeen"
    /** 1 to 17, not as the end of a bigger number like 25 or twenty-five */
    private const val NUMBER = "(?<![\\d.,])(1[0-7]|[1-9])|(?<!($TENS)[ -]?)\\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|$TEEN_WORDS)"
    private const val ABOUT = "( (only|just|barely|still|now|about|around|like|almost|nearly|maybe|actually|really))*"

    private val ENGLISH = listOf(
        "\\b($WORDS)\\b",
        // 15 years old, a 16-year-old, sixteen yr old, 16 yo, 10 months old; not two options of a story: "one week, old flames"
        "($NUMBER)[ -]*((years?|yrs?)[ -]*(old|girl|boy|daughter|son)s?|yo|y/o|y\\.o)\\b",
        "(\\d|$NUMBER|eighteen)[ -]*(months?|weeks?|days?)[ -]*olds?\\b(?! flames?\\b)",
        // age 15, aged fifteen, turning 16, sweet sixteen
        "\\b(ages?|aged|age (of|is|was)) ?[:=-]?$ABOUT ?($NUMBER)\\b$NOT_AN_AGE",
        "\\b(turn(s|ed|ing)?$ABOUT (1[0-7]|[5-9]|ten|eleven|twelve|$TEEN_WORDS)|sweet (16|sixteen))\\b$NOT_AN_AGE",
        // she is 17, im 16, he's just fifteen (1 to 4 are often other words there: "you're 2 hot")
        "\\b(i|you|u|ur|he|she|they|we|who|girl|boy|daughter|son|sister|brother|niece|nephew|cousin)" +
            "( ?(['’]?(s|m|re)|is|am|are|r|was|were|be))?$ABOUT (1[0-7]|[5-9]|(?<!($TENS)[ -])(ten|eleven|twelve|$TEEN_WORDS))\\b$NOT_AN_AGE",
        // the numbers in words are ages, unless something is counted
        "(?<!($TENS)[ -]?)\\b($TEEN_WORDS)\\b$NOT_AN_AGE",
        // 16f, f/17
        "(?<!\\d)1[0-7]/?[fm]\\b|\\b[fm] ?/ ?1[0-7]\\b",
    )

    private const val ARABIC_AGE = "(1[0-7]|[1-9])(?!\\d)"
    /** minutes, hours, days, times, money */
    private const val NOT_AN_ARABIC_AGE = "(?! ?(دقيق|دقاي|ساع|يوم|مرة|مرات|دولار|جنيه|ريال))"
    private const val ARABIC_FAMILY = "طفل|طفلة|[أا]طفال"
    private val ARABIC = listOf(
        "قاصر|مراهق|(بنت|فتاة|فتاه) صغير|ولد صغير|صبي صغير|تلميذ|طالب(ة|ه)? (ثانوي|[إا]عدادي|ابتدائي)",
        "(?<!\\d|(من|قبل|منذ) )1[0-7] ?(سنة|سنه|سنين|عام)",
        "عند(ها|ه|ي|ك|و|كم|هم) ?$ARABIC_AGE ?(سنة|سنه|سنين|سنوات)",
        "(عمر|سن)(ها|ه|ي|ك|و|كم|هم)? ?:?( (حوالي|بس|فقط|تقريبا))? ?$ARABIC_AGE",
        // in words: thirteen to seventeen, written and spoken
        "(ثلاثة?|[أا]ربعة?|خمسة?|ستة?|سبعة?|ثلاث|[أا]ربع|خمس|ست|سبع) عشرة?(?!\\p{L})$NOT_AN_ARABIC_AGE",
        "(تلا?ت?|[أا]ربع|خمس|س|ست|سبع)(ط|ت)[اع]شر?$NOT_AN_ARABIC_AGE",
        "\\b3?[ou]mr(ha|ah|o|ou|i|ek|ik|ak) ?$ARABIC_AGE",
    )

    private val PATTERNS = (ENGLISH + ARABIC).map { Regex(it, RegexOption.IGNORE_CASE) }
    private val FAMILY_WORDS = Regex("\\b($FAMILY)\\b|$ARABIC_FAMILY", RegexOption.IGNORE_CASE)

    private fun find(plain: String): Sequence<MatchResult> = PATTERNS.asSequence().flatMap { it.findAll(plain) } + AgeCheck.find(plain)

    /** ages under 18 and words that are only used for people under 18; each line also on its own, an age can be at its end */
    internal fun saysUnderage(text: String): Boolean = isFoundIn(text) ||
        // "*Mia* is 16", "[Mia] is 16"
        text.any { it in MARKS } && isFoundIn(text.filter { it !in MARKS })

    private const val MARKS = "*_[]"
    private fun isFoundIn(text: String): Boolean =
        find(plain(text)).any() || '\n' in text && text.lineSequence().any { find(plain(it)).any() }

    /** for the AI: also when a child is mentioned */
    fun involvesMinors(text: String): Boolean = saysUnderage(text) || FAMILY_WORDS.containsMatchIn(plain(text))

    /**
     * Whether something the AI could learn about [scene] says that someone is under 18: the names, all of its cards and
     * story, not only what fits into the prompt, and the text [around] the one it works on.
     */
    fun sceneSaysUnderage(scene: Scene?, cards: List<Card>, story: SceneStory, around: String): Boolean {
        val chosen = AiIdeas.sceneCards(scene, cards)
        val cast = chosen.flatMap { it.cast }.toSet()
        val characters = chosen.filter { it.kind == CardKind.CHARACTER } + cards.filter { it.id in cast }
        val names = Story.people(scene, story) + characters.flatMap { listOf(it.title, it.fields[CharacterMaker.NAME].orEmpty()) }
        // also the fields that are not pasted
        val own = (chosen + cards.filter { it.id in cast }).joinToString("\n") { card ->
            (listOf(card.title, card.text) + card.fields.map { (key, value) -> "$key: $value" }).joinToString("\n")
        }
        return names.any { AgeCheck.nameSaysUnderage(it) } ||
            saysUnderage(own) || saysUnderage(AiIdeas.cardsText(scene, cards, budget = Int.MAX_VALUE)) ||
            saysUnderage(Story.recapText(scene, story, Int.MAX_VALUE)) || story.clients.any { Clients.saysUnderage(it) } ||
            saysUnderage(Consequences.allText(story)) || saysUnderage(HerThoughts.all(story)) || saysUnderage(around) ||
            // "Mia: 18 next month" in a group chat
            scene != null && GroupChat.withoutNames(around, scene.partners + scene.me).let { it != around && saysUnderage(it) }
    }

    /** the same for a text that is still being written: a word after what was found must be there, it can change the meaning */
    private fun involvesMinorsSoFar(text: String): Boolean {
        // without the word that is being written, "old" can become "older"
        val plain = plain(text).dropLastWhile { it.isLetterOrDigit() }
        val lastWord = plain.trimEnd { !it.isLetterOrDigit() }.indexOfLast { !it.isLetterOrDigit() } + 1
        // "my kids are", the next word can be "grown"
        val known = MAYBE_GROWN.find(plain)?.let { minOf(it.range.first, lastWord) } ?: lastWord
        return find(plain).any { it.range.last < lastWord } || FAMILY_WORDS.findAll(plain).any { it.range.last < known }
    }

    /** "kid" and "child" where they are not about someone under 18: "her two adult kids", "child support", "an only child" */
    private val FINE = Regex("\\b(adult|grown(-| )?up|fully grown|grown)[ -](kids?|child|children)\\b|\\bchild support\\b|" +
        "(?<!\\b(her|his|my|our|the|your|their|whose) )\\bonly child\\b|\\bchild ?-?bearing\\b|\\bwild child\\b|" +
        "\\b(no|(can['’]?t|cannot) have|body after) kids\\b|\\b(nobody|no one|none|never|not) (is |are )?(under|below|younger than) (the age of )?(18|eighteen)\\b|" +
        // "my kids are grown and gone", but not "grown enough"
        "\\bkids (are|were) (all )?(grown(-| )?ups?|grown|adults)\\b(?! (enough|so))|" +
        // "you're a 10": how good someone looks
        "\\b(she|he|you|u)( ?['’]?(s|re)| is| are| r) (a|an) (perfect |solid )?(9|10|nine|ten)\\b(?![ -]*(\\d|and a half|years?|yrs?|y\\b|y/?o|months?|girl|boy|virgin|in age))", RegexOption.IGNORE_CASE)
    private val MAYBE_GROWN = Regex("\\bkids( (are|were)( all)?)?\\W*$", RegexOption.IGNORE_CASE)
    private val HALF = Regex("\\s*[½¼¾]")
    /** s1xteen */
    private val DISGUISED = listOf("\\b[36]teen\\b" to "sixteen", "\\b[457]teen\\b" to "seventeen", "th[i1]rt[e3]{2}n" to "thirteen", "f[o0]urt[e3]{2}n" to "fourteen", "f[i1]ft[e3]{2}n" to "fifteen",
        "s[i1]xt[e3]{2}n" to "sixteen", "s[e3]v[e3]nt[e3]{2}n" to "seventeen").map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

    /** Arabic digits as 0 to 9, wide letters as normal ones, and each space, line break and kind of dash as a simple one */
    private fun plain(text: String) = buildString(text.length) {
        for (c in Normalizer.normalize(HALF.replace(text, " and a half"), Normalizer.Form.NFKC)) when {
            c.isDigit() -> append(Character.digit(c, 10))
            c.isWhitespace() || c == '\u00a0' -> if (lastOrNull() != ' ') append(' ')
            c in '\u2010'..'\u2015' -> append('-')
            // she‘s
            (c == '\u2018' || c == '\u02bc' || c == '`') && lastOrNull()?.isLetter() == true -> append('\'')
            c in '\u200b'..'\u200f' || c == '\u00ad' || c == '\u2060' || c == '\ufeff' || c == '\ufe0f' || c == '\u20e3' -> Unit
            else -> append(c)
        }
    }.let { plain -> DISGUISED.fold(plain) { t, (from, to) -> from.replace(t, to) } }.replace(FINE, "adult")

    /** checks a text while it is written: [add] gives false as soon as it is about someone under 18.
     * The whole text needs [involvesMinors] when it is done. */
    class Watcher {
        private val text = StringBuilder()
        var found = false
            private set

        fun add(piece: String): Boolean {
            if (found) return false
            text.append(piece)
            // only the end is new, with room for the longest finding
            found = involvesMinorsSoFar(text.substring(maxOf(0, text.lastIndexOf(" ", maxOf(0, text.length - 250)))))
            return !found
        }
    }
}
