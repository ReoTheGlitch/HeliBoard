// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.util.Calendar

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

    private const val CHILD_AGE = "(?:1[0-7]|$TEENS)"
    /** 18 itself, not as a count of something or a part of another number */
    private const val EIGHTEEN = "(?:18|eighteen)\\b(?!\\s*(?:[.,:]?\\d|%|(?:years?|yrs?)\\s+(?!olds?\\b)|months?|weeks?|days?|nights?|hours?|hrs?|h\\b|minutes?|mins?|" +
        "inch|cm|mm|km|miles?|dollars?|bucks|euros?|pounds?|kg|percent|times|guys|men|women|people|clients|customers))"
    private const val WHO = "(?:she|he|they|i|you|we)"

    private val AGES = listOf(
        // she isn't 18 yet, he hasn't turned 18; but "not 18 anymore" and "not 18, she's 38" are adults
        "(?:\\bnot|n['’]?t)\\s+(?:(?:yet|even|quite|actually|really)\\s+)*(?:(?:turned|turn|been|be)\\s+)?$EIGHTEEN" +
            "(?!\\s*(?:any\\s?more|any longer|no more|again)\\b|[^.!?\\n]{0,20}\\b(?:19|[2-9]\\d)\\b)" +
            // the next words belong to it: while the AI writes it is not found before they are there
            "(?:[^\\w.!?\\n]*\\w+){0,3}",
        // she turns 18 next month, she'll be 18 in june, until she's 18, before she turned 18, a year shy of 18
        "\\bturn(?:s|ing)?\\s+$ONLY$EIGHTEEN\\s+(?:next|in|soon|tomorrow|this|later)\\b",
        "(?:['’]?ll|\\bwill|\\bgonna|\\bgoing to|\\babout to|\\bsoon(?: to)?)\\s+(?:be|turn|hit)\\s+$ONLY$EIGHTEEN",
        "\\b(?:before|until|till|when|once)\\s+$WHO\\s+(?:will be|turns?|hits?|becomes?|reach(?:es)?)\\s+$ONLY$EIGHTEEN",
        "\\b(?:before|until|till)\\s+$WHO\\s*(?:['’]?(?:s|re|m)|is|are|am|was|were|turned|became|hit|reached)\\s+$ONLY$EIGHTEEN",
        "\\b(?:years?|months?|weeks?|days?)\\s+(?:shy of|short of|away from|until|till|before)\\s+(?:(?:being|turning|her|his)\\s+)?$EIGHTEEN",
        "\\b(?:u[-/ ]?|under|sub[- ])$EIGHTEEN",
        "<\\s?18\\b(?!\\s*[a-z])",
        "\\b(?=[ub])(?<!nobody |no one |none |never |not |anyone |anybody )(?:under|below)\\s+the\\s+(?:legal\\s+age\\b|age\\s+of\\s+(?:$EIGHTEEN|consent\\b))",
        "(?:^|[.,;!?(]\\s*|\\b$WHO(?:['’]?(?:s|m|re|ll)| is| am| are| will)?(?: \\w+)?\\s+)legal\\s+(?:in\\s+(?:an?|one|two|three|\\d+|a few|some)\\s+(?:days?|weeks?|months?|years?)|next\\s+(?:week|month|year)|soon)\\b",
        "(?:(?:\\bnot|n['’]?t)\\s+old enough|\\btoo young)\\s+to\\s+(?:be legal|drive|vote|consent)\\b",
        "(?:\\bnot|n['’]?t)\\s+(?:(?:yet|even|quite|really)\\s+)*an?\\s+adult\\b(?!\\s+[a-z]*(?:film|movie|site|toy|store|shop|game|content))",
        "(?:^|[.,;!?(]\\s*)$EIGHTEEN\\s+(?:next\\s+(?:week|month|year)|in\\s+(?:an?|one|two|three|a few|january|february|march|april|may|june|july|august|september|october|november|december)\\b)",
        "(?:^|[.;!?(]\\s*)(?:1[3-7]|$TEENS)\\s+(?:next\\s+month|in\\s+(?:january|february|march|april|may|june|july|august|september|october|november|december)\\b)",
        // her 18th birthday is next week, she hasn't had it yet, before it
        "\\b(?:18|eighteen)th\\s+b(?:irth|-)?day\\s+(?:(?:party\\s+)?is\\s+)?(?:next|soon|tomorrow|coming|this\\s+(?:week|month|year)|in\\s+(?:an?|one|two|three|\\d+|a few)\\s+(?:days?|weeks?|months?))\\b",
        "(?:(?:\\bnot|n['’]?t)\\s+(?:(?:yet|even)\\s+)*(?:had|celebrated|reached)|\\b(?:before|until|till))\\s+(?:her|his|my|your|their)\\s+(?:18|eighteen)th\\s+b(?:irth|-)?day\\b",
        // she will be 17 soon, she'd be 17; not "I'll be 15, 20 minutes late"
        "\\b(?:she|he|they|i|you)(?:\\s+(?:will|would)|['’](?:ll|d))\\s+be\\s+$ONLY$CHILD_AGE$END(?!\\s*(?:,|-|or)\\s*\\d)",
        "\\b(?=l)(?<!no |not |never )less\\s+than\\s+(?:18|eighteen)\\s+(?:years?|yrs?)\\s+(?:olds?|of age)\\b",
        "$PERSON(?:$BE\\s+not|\\s+(?:is|are|was|were)n['’]?t)\\s+(?:(?:yet|quite)\\s+)+legal(?=\\s*(?:$|[.,;!?)]|and\\b|but\\b))",
        // she's 17 years and 11 months
        "$PERSON$BE\\s+$ONLY$CHILD_AGE\\s+years?(?=\\s*(?:$|[.;!?)]|(?:,|and)\\s+(?:\\d+|$WORDS)\\s+months?\\b))",
        "\\bpretend(?:s|ing)?\\s+to\\s+be\\s+$ONLY$CHILD_AGE$END",
        "\\bhow\\s+old(?:\\s+(?:is|are|r|was|were)\\s+(?:you|u|she|he|they))?\\s*\\?[\\s\"“”]*$ONLY$CHILD_AGE(?=\\s*(?:$|[.,;!?)\"“”]))",
        // she's in 8 grade, in grade 10
        "\\b(?=i)(?<!teach |teaches |teacher |teaching )in\\s+(?:(?:[1-9]|1[0-2])\\s+grade|grade\\s+(?:[1-9]|1[0-2]))\\b(?!\\s+(?:steel|teacher))",
        "(?:\\b(?:is|still|now)|['’]s)\\s+in\\s+(?:her|his)\\s+(?:freshman|sophomore|junior|senior)\\s+year\\s+(?:of|in|at)\\s+high\\b",
        // a 17 slut, 17 and a virgin
        "(?<!\\d)(?<!\\d[.,:])1[0-7]\\s+(?:girl|boy|slut|virgin|babe|bitch|whore|cutie|and\\s+(?:(?:still|already|so)\\s+)?(?:a\\s+virgin|horny|innocent|curious))\\b",
        // 16 years young, 16 going on 17, born 16 years ago
        "\\b(?<!ty[-\\s])(?:1[0-7]|[1-9]|$WORDS)[-\\s]+(?:years?\\s+young|(?:summers|winters|springs)\\s+(?:old|young))\\b",
        "\\b$CHILD_AGE\\s+going\\s+on\\b",
        "\\bborn\\s+$ONLY$N\\s+(?:years?|yrs?)\\s+ago\\b",
        // s i x t e e n; somewhere between 15 and 17; (I was) 17 last week
        "\\b(?:t[ .-]h[ .-]i[ .-]r|f[ .-]o[ .-]u[ .-]r|f[ .-]i[ .-]f|s[ .-]i[ .-]x|s[ .-]e[ .-]v[ .-]e[ .-]n)[ .-]?t[ .-]e[ .-]e[ .-]n\\b",
        "\\bbetween\\s+(?:1[3-7]|$TEENS)\\s+and\\s+(?:1[4-8]|$TEENS|eighteen)(?=\\s*(?:$|[.;!?)]))",
        "(?:^|[.,;!?(]\\s*|\\bwas\\s+)$ONLY(?:1[3-7]|$TEENS)\\s+(?:until\\s+|till\\s+)?last\\s+(?:week|month)\\b",
        // she looks 14, she just hit 16, she's 16yrs
        "$PERSON\\s+looks?\\s+(?:like\\s+)?$ONLY(?:1[1-7]|eleven|twelve|$TEENS)$END",
        "$PERSON(?:\\s+has|['’]s)?\\s+(?:(?:just|only|finally|now)\\s+)*(?:hit|became|becomes?|reached)\\s+$ONLY$CHILD_AGE$END",
        "$PERSON$BE\\s+$ONLY\\d{1,2}(?<!\\d\\d\\d)(?<!1[89]|[2-9]\\d)\\s*(?:yrs?|y)(?=\\s*(?:$|[.,;!?)]|and\\b))",
        // ages 13 to 17, age range 15-17, aged between 14 and 17
        "\\b(?:ages?|aged)\\s+(?:range\\s*|group\\s*)?(?::|of|from|between)?\\s*$N(?=\\s*(?:-|to\\b|and\\b|$|[.,;!?)]))",
        // 16, female; female, 16; my sister (16); a 16 f in a chat
        "(?<!\\d)(?<!\\d[.,:])1[0-7]\\s*[,/|]?\\s*(?:female|male)\\b(?!\\s+(?!(?:and|but|with|from|who|here|looking)\\b)[a-z])",
        "(?<!\\d)(?<!\\d[.,:])1[3-7]\\s+f\\b(?!['’]|\\s+(?:st|street)\\b)",
        "\\b(?:female|male)\\s+$CHILD_AGE(?=\\s*(?:$|[.,;!?)]|and\\b))",
        "\\b(?:female|male|girl|boy|daughter|son|(?:step-?|half-?)?(?:sister|brother)|niece|nephew|cousin|student|virgin)\\s*[,(\\[|:/]\\s*$ONLY$CHILD_AGE(?=\\s*(?:$|[),;.!?|\\]](?!\\d)|and\\b))",
        // still in hs, a jr high girl, a year 10 student
        "\\b(?:in|at)\\s+hs\\b|\\bhs\\s+(?:girl|boy|kid|freshm[ae]n|sophomore|junior|senior|student|cheerleader)s?\\b",
        "\\b(?:junior|jr\\.?)[-\\s]+high\\b(?!\\s+(?:school\\s+)?teacher)",
        "\\byear\\s+(?:[1-9]|1[0-3])\\s+(?:student|pupil|girl|boy|kid|class)s?\\b",
        "$PERSON$BE\\s+$ONLY(?:in\\s+)year\\s+(?:[1-9]|1[0-3])\\b(?!\\s+of\\b)",
        "\\b(?:pre-?schoolers?|kindergart(?:e?n)ers?)\\b",
        "\\blil\\s+(?:girl|boy)s?\\b",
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
        "\\b(?=[ubyna])(?<!nobody |no one |none |never |not |anyone |anybody )(?:under|below|younger than|not yet|not even|almost|nearly)\\s+(?:18|eighteen)\\b(?!\\s*(?:years|months|inch))",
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
        "(?:تحت|[أا]قل من|دون)\\s*(?:سن\\s*)?(?:ال)?\\s*18(?!\\d)(?!\\s*(?:دقيق|دقاي|ساع|يوم|مرة|مرات|دولار|جنيه|ريال|شهر))",
        "(?:ما|لم|لسه|مش)\\s+(?:كمل|تكمل|يكمل|بلغ|تبلغ|يبلغ)\\p{L}*\\s*(?:ال)?\\s*18(?!\\d)",
        "(?:بنت|فتاة|ولد|صبي)\\s+1[0-7](?!\\d)(?!\\s*(?:دقيق|دقاي|ساع|يوم|مرة|مرات|دولار|جنيه|ريال))",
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
    private val BESIDE_NAME = Regex("\\b([A-Z][a-z]+)\\s*(?:[,(\\[|:/]|[-–](?=\\s))\\s*$ONLY$CHILD_AGE\\b(?=\\s*(?:$|[),;.!?|\\]](?!\\d)|and\\b))")
    private val BORN = Regex("\\bborn\\s+(?:(?:in|on|around|the|of|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*|\\d{1,2}(?:st|nd|rd|th)?)[.,]?\\s+){0,5}" +
        "(?:\\d{1,2}[./-]){0,2}(20\\d\\d)(?!\\d)", RegexOption.IGNORE_CASE)
    /** a name in a scene that ends with an age: "Mia 16" */
    private val NAME_WITH_AGE = Regex("^(\\p{L}+)\\W*1[0-7]\\W*$")

    /** what says in the [text], cleaned by [AdultsOnly.plain], that someone is under 18 */
    fun find(text: String): Sequence<MatchResult> = AGES.asSequence().flatMap { it.findAll(text) } +
        sequenceOf(NAMED, BESIDE_NAME).flatMap { it.findAll(text) }.filter { it.groupValues[1] !in NOT_A_NAME } +
        BORN.findAll(text).filter { it.groupValues[1].toInt() > Calendar.getInstance().get(Calendar.YEAR) - CharacterMaker.MIN_AGE }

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
