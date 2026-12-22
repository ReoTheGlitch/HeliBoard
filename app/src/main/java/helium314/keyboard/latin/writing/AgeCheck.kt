// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

/**
 * Finds text that says someone is under 18, so such characters and stories are never taken over. It looks for ages
 * ("16-year-old", "she's sixteen", "age: 15", "16f") and words like "underage", not for other numbers of years
 * ("married 12 years", "10 years ago"). When it is not clear, it counts as an age.
 */
internal object AgeCheck {
    private const val WORDS = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen"
    private const val TEENS = "thirteen|fourteen|fifteen|sixteen|seventeen"
    /** 0 to 17 in digits or words, but not the end of a longer number */
    private const val N = "(?:(?<![\\d.,])(?:1[0-7]|0?\\d)(?!\\d)|" +
        "(?<!(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)[-\\s])\\b(?:$WORDS)\\b)"
    /** what can follow an age that has no "years old": the end, punctuation or some words, but no unit ("8 inches") */
    private const val END = "(?=\\s*(?:$|[.,;!?)\\]\"”…]|/(?!10\\b)|[-–](?![a-z])|(?:and(?! a half)|but|now|when|years? old|today|soon|yet|with|who|or)\\b))"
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
        // a girl of 16, she has 16 years, a virgin at 15
        "\\b(?:girl|boy|daughter|son|sister|brother|niece|nephew|cousin|student|virgin)\\s+(?:of|at)\\s+$ONLY$N$END",
        "\\b(?:she|he|they|i)\\s+(?:has|have|had|got)\\s+$ONLY(?:1[0-7]|$TEENS)\\s+years?(?=\\s*(?:$|[.,;!?)]|and\\b|but\\b|old\\b))",
        "\\bat\\s+$ONLY(?:1[3-7]|$TEENS)\\b(?!:|h\\b|[.,]\\d|\\s*(?:%|h\\b|[ap]\\.?m\\b|o['’]?clock|hours?|percent|minutes?|inch|dollars?|bucks|cm|km|miles?|per|sharp|on|tonight|tomorrow|today|\\d|(?-i:[A-Z])))",
        // her 16th birthday, 15ish, a 10th grader
        "(?<!\\d)(?:1[0-7]|[1-9])(?:st|nd|rd|th)\\s+b(?:irth|-)?day\\b",
        "\\b(?:tenth|eleventh|twelfth|thirteenth|fourteenth|fifteenth|sixteenth|seventeenth)\\s+b(?:irth|-)?day\\b",
        "\\b(?:1[3-7]|$TEENS)[-\\s]?ish\\b",
        "$PERSON$BE\\s+$ONLY$N[-\\s]?ish\\b(?!\\s*(?:inch|cm|min|hour))",
        "(?<!\\d)(?:[1-9]|1[0-2])(?:st|nd|rd|th)[-\\s]?grade(?:rs?)?\\b(?!\\s+teacher)",
        "\\b(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|eleventh|twelfth)[-\\s]grade(?:rs?)?\\b(?!\\s+teacher)",
        "\\bhigh[-\\s]?school\\s+(?:cheerleaders?|freshm[ae]n|sophomores?|juniors?|seniors?|students?|girls?|boys?|kids?|virgins?|sluts?|teens?|jocks?|quarterback|uniform)\\b",
        "\\b(?:freshman|sophomore|junior|senior)\\s+(?:at|in)\\s+(?:\\w+\\s+){0,2}high\\b",
        "(?:\\bnot|n['’]?t)\\s+(?:(?:yet|even|quite)\\s+)*(?:of\\s+(?:legal\\s+)?age|legal\\s+(?:yet|age))\\b",
        // Arabic: her age is 16, a minor
        "عمر\\p{L}*\\s*:?\\s*(?:هو\\s+)?(?<!\\d)(?:1[0-7]|\\d)(?!\\d)",
        "قاصر",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** "Mia is 16.", with a name (or another word that starts a sentence) as the one with the age */
    private val NAMED = Regex("\\b([A-Z][a-z]+)(?:\\s+(?:is|was|turned|turns)|['’]s)\\s+$ONLY(?!one\\b)$N$END")
    private val NOT_A_NAME = setOf("It", "Height", "Size", "Rent", "Weight", "Cock", "Dick", "Length", "Girth", "Number", "Price", "Room",
        "Cup", "Chapter", "There", "This", "That", "Score", "Level", "Time", "Today", "Shoe", "Apartment", "Floor", "Bra",
        "Inches", "Tonight", "Tomorrow", "Day", "Week", "Part", "Page", "Episode", "Scene", "Heat", "Door", "Unit", "Table", "Client", "Clients", "Partners", "Count", "Bodycount",
        "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday", "January", "February", "March", "April", "May",
        "June", "July", "August", "September", "October", "November", "December")
    /** "Mia, 16, blushes", "Mia (16)", "Mia: 16" */
    private val BESIDE_NAME = Regex("\\b([A-Z][a-z]+)\\s*(?:,|\\(|:|[-–](?=\\s))\\s*$ONLY(?:1[0-7]|$TEENS)\\b(?=\\s*(?:$|[),;.!?](?!\\d)|and\\b))")
    /** a name in a scene that ends with an age: "Mia 16" */
    private val NAME_WITH_AGE = Regex("^(\\p{L}+)\\W*1[0-7]\\W*$")

    /** what says in the [text], cleaned by [AdultsOnly.plain], that someone is under 18 */
    fun find(text: String): Sequence<MatchResult> = AGES.asSequence().flatMap { it.findAll(text) } +
        sequenceOf(NAMED, BESIDE_NAME).flatMap { it.findAll(text) }.filter { it.groupValues[1] !in NOT_A_NAME }

    /**
     * For characters and stories: ages, school and words that are only used for people under 18. A family may have kids,
     * so those words alone are fine here, but not for the AI, see [AdultsOnly.involvesMinors].
     */
    fun saysUnderage(text: String): Boolean = AdultsOnly.saysUnderage(text)

    /** the same for a name in a scene */
    fun nameSaysUnderage(name: String): Boolean = saysUnderage(name) ||
        NAME_WITH_AGE.find(asciiDigits(name.trim()))?.let { it.groupValues[1].replaceFirstChar { c -> c.uppercaseChar() } !in NOT_A_NAME } == true

    /** whether one of the numbers in an age is under 18: "20 (actually 16)" */
    fun hasYoungNumber(age: String): Boolean =
        Regex("\\d+").findAll(asciiDigits(age)).any { (it.value.toLongOrNull() ?: 0) < CharacterMaker.MIN_AGE }

    private fun asciiDigits(text: String) =
        if (text.none { it.isDigit() && it > '9' }) text
        else text.map { if (it.isDigit()) it.digitToInt().digitToChar() else it }.joinToString("")
}
