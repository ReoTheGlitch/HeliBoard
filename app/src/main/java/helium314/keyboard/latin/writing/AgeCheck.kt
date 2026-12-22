// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

/**
 * Finds text that says someone is under 18, so such characters and stories are never taken over. It looks for ages
 * ("16-year-old", "she's sixteen", "age: 15", "16f") and words like "underage", not for other numbers of years
 * ("married 12 years", "10 years ago"). When it is not clear, it counts as an age.
 */
internal object AgeCheck {
    private const val WORDS = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen"
    /** 0 to 17 in digits or words, but not the end of a longer number */
    private const val N = "(?:(?<![\\d.,])(?:1[0-7]|0?\\d)(?!\\d)|" +
        "(?<!(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)[-\\s])\\b(?:$WORDS)\\b)"
    /** what can follow an age that has no "years old": the end, punctuation or some words, but no unit ("8 inches") */
    private const val END = "(?=\\s*(?:$|[.,;!?)\\]\"”…/]|[-–](?![a-z])|(?:and(?! a half)|but|now|when|years? old|today|soon|yet|with|who|or)\\b))"
    private const val BE = "(?:\\s+(?:is|was|are|were|am|be|turns?|turned|turning)|['’](?:s|m|re))"
    private const val ONLY = "(?:(?:only|just|barely|still|about|almost|nearly|now|like|not|even|actually|really|secretly|a|an)\\s+)*"
    private const val PERSON = "\\b(?:she|he|they|i|you|girl|boy|daughter|son|sister|brother|niece|nephew|cousin|student|kid)"

    private val AGES = listOf(
        // 16 years old, 16-year-old, 16yo, 16 y/o, 16 years of age
        "$N[-\\s]*(?:years?|yrs?|y)[-\\s.]*(?:olds?\\b|o\\b|of age)",
        "$N\\s*(?:yo|y/o|y\\.o)\\b",
        // age: 16, aged 16, at the age of 16
        "\\bage[ds]?\\s*(?:is|was|of|:|=|-|–)?\\s*$ONLY$N(?!\\s*(?:years?|months?|weeks?|days?)\\s+(?!old))(?!['’]\\d)",
        // turned 16
        "\\bturn(?:s|ed|ing)?\\s+$ONLY$N$END",
        // she is 16, he's only sixteen
        "$PERSON$BE\\s+$ONLY(?!one\\b)$N$END",
        // 16f, f16
        "\\b1[0-7]/?[fm]\\b",
        "\\b[fm]/?1[0-7]\\b",
        "\\bunder[-\\s]?aged?\\b",
        "(?<!nobody |no one |none |never |not |anyone |anybody )\\b(?:under|below|younger than|not yet|not even|almost|nearly)\\s+(?:18|eighteen)\\b(?!\\s*(?:years|months|inch))",
        "\\b(?:is|are|a|still|both)\\s+minors?\\b(?!\\s+[a-z])",
        "\\bpre-?teens?\\b",
        "\\b(?:is|are|am|still|only|just)\\s+(?:(?:a|an|only|just|still|young)\\s+)*teen(?:ager)?s?\\b",
        "(?:\\b(?:is|are|am|still)|['’](?:s|m|re))\\s+(?:(?:only|just|still)\\s+)*in\\s+(?:middle|elementary|primary|high|junior high)\\s+school\\b",
        "\\b(?:middle|elementary|primary|high)[-\\s]school(?:ers?|\\s+(?:students?|girls?|boys?|freshman|sophomore|junior|senior))\\b",
        // Arabic: her age is 16, a minor
        "عمر\\p{L}*\\s*:?\\s*(?:هو\\s+)?(?<!\\d)(?:1[0-7]|\\d)(?!\\d)",
        "قاصر",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** "Mia is 16.", with a name (or another word that starts a sentence) as the one with the age */
    private val NAMED = Regex("\\b([A-Z][a-z]+)(?:\\s+(?:is|was|turned|turns)|['’]s)\\s+$ONLY(?!one\\b)$N$END")
    private val NOT_A_NAME = setOf("It", "Height", "Size", "Rent", "Weight", "Cock", "Dick", "Length", "Girth", "Number", "Price", "Room",
        "Cup", "Chapter", "There", "This", "That", "Score", "Level", "Time", "Today", "Shoe", "Apartment", "Floor", "Bra")

    fun saysUnderage(text: String): Boolean {
        val t = asciiDigits(text)
        return AGES.any { it.containsMatchIn(t) } || NAMED.findAll(t).any { it.groupValues[1] !in NOT_A_NAME }
    }

    /** whether one of the numbers in an age is under 18: "20 (actually 16)" */
    fun hasYoungNumber(age: String): Boolean =
        Regex("\\d+").findAll(asciiDigits(age)).any { (it.value.toLongOrNull() ?: 0) < CharacterMaker.MIN_AGE }

    private fun asciiDigits(text: String) =
        if (text.none { it.isDigit() && it > '9' }) text
        else text.map { if (it.isDigit()) it.digitToInt().digitToChar() else it }.joinToString("")
}
