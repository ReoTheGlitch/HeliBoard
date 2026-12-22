// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

/**
 * Finds what a partner said no to in a text: the kinks marked ✗ and her limits ("no anal, no choking"). Known kinks are
 * found by the words that are used for them ([CONCEPTS]), others by their own words. A text that says no itself
 * ("no anal, promise") is not a hit.
 */
object Limits {
    /** something she doesn't want: [label] like "no anal" and the words it is found by */
    class Ban(val label: String, val pattern: Regex)

    data class Hit(val partnerId: String, val name: String, val label: String)

    /** a [hit] to warn about, and the [phrase] it was found in with the words next to it, to say that it is fine */
    data class Warning(val hit: Hit, val phrase: String)

    /** [names]: how the kink is called in lists and limits, [words]: what is written when it happens */
    private class Concept(val label: String, names: String, words: String) {
        val names = names.split('|').toSet()
        val pattern = words(words)
    }

    private fun words(words: String) = Regex("(?<![\\p{L}\\d'])(?:$words)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)

    private const val HER = "(?:your|her|my|his|the|that|this)(?: (?:tight|little|pretty|sweet|perfect|big|fat|cute|slutty|virgin))*"
    private const val WHO = "(?:you|her|me|him|us)"
    private const val RELATIVE = "(?:mom|mommy|mother|son|daughter|sister|brother|dad|daddy|father|aunt|uncle)"

    private val CONCEPTS = listOf(
        Concept("anal", "anal|ass|ass play|fucked in the ass|fucking her ass|hard anal|rough anal|slow anal|anal only|butt",
            "anal|sodom(?:y|i[sz]e[sd]?)|(?:ass|butt)[- ]?fuck\\w*|butt ?sex|fuck\\w* $HER (?:ass|asshole|butt)(?! off)|" +
                "(?:in|inside|up|into) $HER (?:ass|asshole|butt)(?! (?:cheeks|crack|pocket))|takes? it up the ass"),
        Concept("choking", "choking|choked|choking her|breath play|throat grabbing|choke and kiss",
            "chok(?:e|es|ed|ing)(?! (?:on|up|back)\\b)|strangl(?:e|es|ed|ing)|hands? (?:around|on|over|to) $HER (?:throat|neck)|" +
                "(?:squeez|grab|grip)\\w* (?:$HER throat|$HER neck|$WHO by the (?:throat|neck))"),
        Concept("face slapping", "face slapping|slapped in the face", "slap\\w* (?:$HER (?:face|cheek)|$WHO (?:across|in) the face)"),
        Concept("slapping", "slapping|slapped|slapping her|ass slapping|hitting", "slap(?:s|ped|ping)?|smack(?:s|ed|ing)? (?:$WHO|$HER (?:ass|face|tits?))"),
        Concept("spanking", "spanking|spanked|belt spanking", "spank(?:s|ed|ing|ings)?"),
        Concept("pain", "pain|hurting", "spank\\w*|slap(?:s|ped|ping)?|whip(?:s|ped|ping)? $WHO|hurt(?:s|ing)? (?:you|her) (?:a little|a bit|so good|until)|make it hurt"),
        Concept("blood", "blood|blood play", "blood ?play|bleed(?:s|ing)?|(?:draw|taste|lick|drink)\\w* (?:\\w+ )?blood"),
        Concept("scat", "scat", "scat|poop(?:s|ing)?|shit(?:s|ting)? (?:on|in) $WHO"),
        Concept("watersports", "watersports|piss|pee|golden showers", "watersports?|golden showers?|(?:piss|pee)(?:es|ing|s)? (?:on|in|all over) (?:$WHO|$HER)"),
        Concept("CNC", "cnc|non-consent|noncon|force|forced", "cnc|non-?con(?:sent)?|rap(?:e|es|ed|ing)|forc(?:e|es|ed|ing) (?:$WHO (?:to|down|onto|into)|myself on|himself on)|against (?:your|her) will|(?:want|like)s? it or not"),
        Concept("incest", "incest|taboo|taboo dirty talk", "incest(?:uous)?|step-?$RELATIVE|fuck\\w* (?:\\w+ )?(?:own )?$RELATIVE|(?:for|inside) mommy"),
        Concept("step roleplay", "step", "step-?$RELATIVE"),
        Concept("\"daddy\"", "daddy|dad", "dadd(?:y|ies)"),
        Concept("\"mommy\"", "mommy|mom|mommy issues", "momm(?:y|ies)"),
        Concept("family words", "family words|family", "momm(?:y|ies)|dadd(?:y|ies)|step-?$RELATIVE"),
        Concept("group", "group|threesome|threesomes|foursome|orgy|gangbang|gang bang|spitroast|threesome with two girls|threesome with another man",
            "(?:three|four)somes?|org(?:y|ies)|gang ?bang\\w*|group sex|spit ?roast\\w*|(?:all )?(?:three|four) of us (?:together|at once|at the same time|naked|fuck\\w*|in (?:the|one|my|your|her|his) bed)"),
        Concept("cheating", "cheating", "cheat(?:s|ed|ing)? on(?! (?:my|your|the|a|an) (?:diet|exam|test|homework|taxes))|behind (?:his|her|your|my) (?:husband|wife|boyfriend|girlfriend|back)(?:'s back)?"),
        Concept("sharing", "sharing|shared|sharing her|cuckold|cuckolding|cuckolding you|hotwifing|having a bull|other men|other women",
            "cuck(?:s|old|olds|olded|olding|ed)?|hot ?wif(?:e|es|ing)|(?:your|her|a|the) bull|shar(?:e|es|ed|ing) (?:you|her) with|(?:an|the)?other (?:men|man|man's|guys?|guy's|cocks?)(?! (?:at|from) (?:the |my |your |his |her )?(?:work|office|bar|gym|club|team|party|table|shop|store))"),
        Concept("public", "public|public sex|outdoor sex", "in public(?! (?:transport|transit|schools?|office|library))|public sex|where (?:any|every)(?:one|body) (?:can|could|might) (?:see|hear)|in front of (?:every(?:one|body)|strangers)"),
        Concept("filming", "filming|filmed|making a sex tape|recording", "(?:film|record|tap)(?:s|ed|ing)? (?:you|us|her|this|it while)|sex ?tapes?|on camera"),
        Concept("photos", "photos|pictures|pics|nudes|sending nudes|sexting pictures", "nudes?|(?:send|show|take)\\w* (?:me )?(?:a |an |some |your |more )*(?:\\w+ )?(?:pics?|photos?|pictures?|selfies?)(?! of (?:the|a|an)\\b)"),
        Concept("spitting", "spitting|spit", "spit(?:s|ting)? (?:on|in|into|at)|spat (?:on|in|into)"),
        Concept("feet", "feet|foot worship|foot jobs|footjob|toe sucking|sole licking", "foot ?jobs?|(?:lick|suck|kiss|worship)\\w* $HER (?:feet|foot|toes|soles)|toe ?suck\\w*"),
        Concept("ass to mouth", "ass to mouth", "ass to mouth"),
        Concept("cum in mouth", "cum in mouth|cum in her mouth|swallowing|cum swallowing|cum on the tongue|throatpie",
            "(?:cum|cumming|come|coming|finish\\w*|explod\\w*) (?:in|down|into) $HER (?:mouth|throat)|(?:swallow|drink)\\w* (?:it all|my cum|his cum|your cum|my load|every drop)|cum in mouth"),
        Concept("facials", "facials|facial|cum on her face", "facials?(?! (?:hair|expression|expressions|features))|(?:cum|cumming|come|coming|finish\\w*) (?:on|over|all over) $HER face"),
        Concept("creampies", "creampies|creampie|cumming inside|cumming inside her|risky creampie",
            "creampie\\w*|(?:cum|cumming|come|coming|finish\\w*) (?:deep )?(?:inside|in) (?:of )?(?:you|her|me|$HER (?:pussy|cunt|womb))|fill\\w* (?:you|her|me|$HER (?:pussy|cunt|womb)) (?:up )?(?:with (?:my|his|your) |full of (?:my|his|your )?)(?:\\w+ )?(?:cum|seed|load)"),
        Concept("breeding", "breeding|breeding kink|pregnancy|pregnancy talk|pregnancy risk|pregnant|getting pregnant|getting her pregnant|impregnation fantasy|trying for a baby",
            "breed(?:s|ing)?|bred|knock\\w* (?:you|her|me) up|pregnan(?:t|cy)|impregnat\\w*|(?:put|give) (?:a baby|(?:you|her|me) a baby)"),
        Concept("degradation", "degradation|degraded|degrading her|degrading|hard degradation|name calling|slurs|slut shaming|called names",
            "degrad(?:e|es|ed|ing)|(?:you|dirty|dumb|stupid|worthless|filthy|little|fucking|my|cheap|a) (?:sluts?|whores?|bitch|cunt|cumdump|skank)|worthless|pathetic"),
        Concept("being called a slut", "called a slut|calling her a slut|slut", "sluts?"),
        Concept("being called a whore", "called a whore|calling her a whore|whore", "whores?"),
        Concept("humiliation", "humiliation|humiliating|humiliated|verbal humiliation|public humiliation", "humiliat(?:e|es|ed|ing|ion)|pathetic|worthless|laugh(?:s|ing)? at (?:you|her)"),
        Concept("blackmail", "blackmail", "blackmail(?:s|ed|ing)?|(?:or|and) i(?:'ll| will) tell (?:your|every)"),
        Concept("crying", "crying|tears", "(?:make|making|till|until) (?:you|she|her) cr(?:y|ies)|cry for me|(?:your|her) tears"),
        Concept("bondage", "bondage|rope bondage|tied to the bed|tied up|handcuffs|ropes|restraints|shibari|hogtie",
            "bondage|(?:tie|ties|tied|tying) (?:(?:you|her|me)(?! (?:hair|shoes?|laces|robe|scarf|apron|dress|top|bikini|tie)\\b)|$HER (?:wrists|hands|legs|ankles))|tied (?:up(?! (?:at|in|with)\\b)|to the bed|down)|hand ?cuff\\w*|cuffs|restraints?|shibari|hog ?tie\\w*"),
        Concept("gags", "gags|gag|ball gag|ring gag|mouth gag", "gagged|gag (?:you|her|me|in $HER mouth)|(?:ball|ring|mouth)[- ]?gags?"),
        Concept("toys", "toys|sex toys|vibrators|dildos", "vibrators?|dildos?|(?:butt|anal) ?plugs?|strap-?ons?|hitachi|sex toys?|(?:a|the|your|her|my) toys?(?= (?:in|inside|on|against)\\b)"),
        Concept("pegging", "pegging|pegging you", "peg(?:s|ged|ging) (?:you|me|him)|strap-?ons?"),
        Concept("rough sex", "rough|rough sex|hard fucking|pounding|rough handling",
            "rough(?:er|ly)?(?! (?:day|night|week|month|year|time|morning|start|idea|guess|draft|estimate|patch))|(?:pound|wreck|destroy|ruin)\\w* (?:you|her|me|$HER (?:pussy|cunt|ass|hole))"),
        Concept("knives", "knives|knife|knife play", "knife|knives"),
        Concept("needles", "needles", "needles?"),
        Concept("marks", "marks|visible marks|bruises|hickeys|hickeys and marks|marking and hickeys|bite marks",
            "bruis(?:e|es|ed|ing)|hickeys?|mark(?:s|ed|ing)? (?:you|her) (?:up|as)|leav\\w* (?:\\w+ )?marks?|bite marks?"),
        Concept("biting", "biting", "bit(?:e|es|ing)? (?:down on )?$HER (?:neck|nipples?|thighs?|shoulder|ass|tits?|skin)"),
        Concept("hair pulling", "hair pulling|grabbing by the hair|dragging by the hair", "(?:pull|yank|tug|grab|fist|drag)\\w* (?:on )?(?:$HER hair(?! (?:up|back|out of|into|aside|off)\\b)|$WHO by the hair)|hair[- ]pulling"),
        Concept("oral", "oral|blowjobs|blowjob|giving head|getting head|sucking your cock", "blow ?jobs?|suck\\w* $HER (?:cock|dick|balls)|(?:give|gives|giving) (?:\\w+ )?head|oral(?! (?:exam|hygiene|report|surgery|surgeon|history|presentation|test|medicine))"),
        Concept("sir / master", "sir / master|master|sir or master", "masters?(?!(?:'s)? (?:bed|bath|suite|degree|plan|class|key|copy|thesis|program))"),
        Concept("queening", "queening", "queening|queen(?:s|ed)? (?:me|you|him)"),
        Concept("being collared", "being collared|collared|collar", "collar(?:s|ed|ing)?(?! of)"),
        Concept("fingering", "fingering|fingered|fingering her",
            "fingering|finger(?:s|ed)? (?:$WHO|herself|myself|yourself|$HER (?:pussy|cunt|clit|ass|asshole))(?! (?:out|and point))|" +
                "fingers? (?:deep )?(?:in|inside|into) (?:$WHO|$HER (?:pussy|cunt|ass|asshole))"),
        Concept("deepthroat", "deepthroat|gagging|throat fucking|face fucking", "deep ?throat\\w*|(?:throat|face)[- ]?fuck\\w*|gag(?:s|ging)? on"),
        Concept("rimming", "rimming|rimmed|ass licking|licking her ass", "rim(?:ming|med| ?jobs?)|(?:lick|eat)\\w* $HER (?:ass|asshole)"),
    )

    /** no kinks, only what is said: "no pressure" */
    private val NOTHING = setOf("limits", "limit", "pressure", "problem", "problems", "idea", "strings", "strings attached", "rush", "hurry", "worries", "thanks", "")
    /** a kink of one word that is said about other things too, so it is not looked for */
    private val COMMON = ("train|watching|watched|suspension|measuring|protocols|rewards|discipline|canes|crops|paddles|wax|swinging|scratching|" +
        "stretching|teasing|riding|praised|held|held down|compliments|gifts|spoiled|candles|wine|weed|money|paid|needed|massages|romance|roleplay|" +
        "lingerie|forearms|beards|chased|orders|taking orders|giving orders|obedience|owned|ownership|worshipped|carried|exposed|caught|smothered|" +
        "bulge|cousins|peeping|underneath|on top|picked up|stretched out|tossed around|used|punishments|begging|quickies|head|open curtains|missed|secrets|surprises|winning|" +
        "long drives|filled|rated|ignored|inspection|shown off|clean hands|amazon|unicorn|family friend|hall pass|massage table|shower head|" +
        "clothes pins|noise-cancelling headphones|told no").split('|').toSet()

    private val SAYS_NO = Regex("^(?:absolutely |definitely |please )*(?:no|not|never|don'?t|doesn'?t|won'?t|hates?|nothing|without|zero)\\b(?: (?:any|do|does|want|wants|like|likes|into|to|with|being|a|more|kind of)\\b)*\\s*")
    private val NOT_A_BAN = Regex("\\b(?:only|always|ok|okay|fine|allowed|first|loves?|yes)\\b")
    private val LEADING = Regex("^(?:being|getting|giving|having a|having|be|get) ")
    private val TRAILING = Regex(" (?:play|kink|sex|roleplay|rp|stuff|talk|things)$")

    /** the kinks marked ✗ and the limits of [partner] */
    fun bans(partner: Partner): List<Ban> = (partner.kinksWith(KinkAnswer.NO).mapNotNull { ban(it) } + fromText(partner.limits))
        .distinctBy { it.label }

    /** "no anal, no scat or watersports, soft only": parts that say no, and parts that only name a known kink */
    fun fromText(limits: String): List<Ban> = limits.replace('’', '\'').lowercase().split(',', ';', '\n', '.', '!').flatMap { part ->
        val text = part.trim().substringBefore(" unless ").substringBefore(" without asking").substringBefore(" except ")
            .substringBefore(" until ").substringBefore(" if ")
        val no = SAYS_NO.find(text)
        // "no biting and slapping" is about both
        val things = text.removeRange(0, no?.value?.length ?: 0).split(" or ", " and ", " & ", "/", " nor ").map { it.trim() }
        if (NOT_A_BAN.containsMatchIn(text)) emptyList()
        else if (no != null) things.mapNotNull { ban(it) }
        else things.mapNotNull { concept(it) }.map { Ban("no " + it.label, it.pattern) }
    }

    private fun normal(kink: String) = kink.replace('’', '\'').lowercase().replace(Regex("\\([^)]*\\)"), " ").replace(Regex("[\"“”]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun concept(kink: String): Concept? {
        val name = normal(kink)
        val short = name.replace(LEADING, "")
        return listOf(name, short, short.replace(TRAILING, "")).firstNotNullOfOrNull { n -> CONCEPTS.firstOrNull { n in it.names } }
    }

    private fun ban(kink: String): Ban? {
        concept(kink)?.let { return Ban("no " + it.label, it.pattern) }
        val name = normal(kink).replace(LEADING, "")
        // "no foreplay" is a kink too, a no to it is no limit
        if (name in NOTHING || name in COMMON || SAYS_NO.containsMatchIn(name) || NOT_A_BAN.containsMatchIn(name)) return null
        val patterns = name.split(" / ").mapNotNull { phrase(it.trim()) }
        return if (patterns.isEmpty()) null else Ban("no $name", words(patterns.joinToString("|")))
    }

    private val PRONOUNS = setOf("her", "his", "your", "my", "you", "me", "him", "she", "he")

    /** the words of [name] one after the other, in simple forms (choke, chokes, choking) */
    private fun phrase(name: String): String? {
        val words = name.split(' ', '-').filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        if (words.size == 1) return words[0].takeIf { it.length >= 4 }?.let { forms(it, 4) }
        return words.joinToString("[ -]") { if (it in PRONOUNS) "(?:her|his|your|my|you|me|him|she|he)" else forms(it, 3) }
    }

    /** the word with other endings, if what stays without its ending has [least] letters (else it's another word: caning, can) */
    private fun forms(word: String, least: Int): String {
        val ending = listOf("ing", "ed", "es", "s", "e").firstOrNull { word.endsWith(it) && !word.endsWith("ss") }.orEmpty()
        var root = word.removeSuffix(ending)
        // edging: edge, but caning is not "can"
        if (word.length >= 6 && root.length == 3 && least > 3 && ending == "ing") return "$root(?:e|es|ed|ing)"
        if (word.length < 4 || root.length < least || !root.all { it.isLetter() }) return Regex.escape(word)
        // kissing → kiss, spitting → spit
        if (ending == "ing" || ending == "ed") if (root.length > least && root.last() == root[root.length - 2] && root.last() !in "slfz") root = root.dropLast(1)
        return "$root${root.last()}?(?:e|es|ed|ing|s)?"
    }

    private val NEGATED = Regex("(?:\\b(?:no|not|never|without|won'?t|don'?t|doesn'?t|can'?t|isn'?t|nothing|hate|avoid|skip)(?: (?!stop\\b|wait\\b)[\\p{L}']+){0,3} |\\bno[- ])$", RegexOption.IGNORE_CASE)
    private val OFF_LIMITS = Regex("^,? (?:is|are|isn'?t|aren'?t) (?:off|a no|not|a limit|a hard|on the table)", RegexOption.IGNORE_CASE)

    /** the first place where [ban] is written in [text] and it isn't said that it won't happen */
    fun isIn(text: String, ban: Ban): Boolean = places(text, ban).any()

    private fun places(text: String, ban: Ban): Sequence<MatchResult> = ban.pattern.findAll(text).filter { match ->
        !NEGATED.containsMatchIn(text.substring(maxOf(0, match.range.first - 60), match.range.first))
            && !OFF_LIMITS.containsMatchIn(text.substring(match.range.last + 1))
    }

    /**
     * Whose limits count in [app]: the partner the scene is about ([focused] name) when she is there, else all who are.
     */
    fun partnersFor(partners: List<Partner>, app: String?, focused: String?): List<Partner> {
        val here = partners.filter { app != null && app in it.apps }
        return Names.matching(focused, here) { listOf(it.name) }.ifEmpty { here }
    }

    // parsed once, until the partner is changed
    private val parsed = HashMap<String, Pair<Partner, List<Ban>>>()

    @Synchronized
    private fun parsedBans(partner: Partner): List<Ban> = parsed[partner.id]?.takeIf { it.first === partner }?.second
        ?: bans(partner).also { parsed[partner.id] = partner to it }

    /** [kinks] without what one of [partners] said no to */
    fun allowed(kinks: List<String>, partners: List<Partner>): List<String> =
        if (partners.isEmpty()) kinks
        else kinks.filter { kink -> partners.none { it.answer(kink) == KinkAnswer.NO } && find(kink, partners).isEmpty() }

    private fun plain(text: String) = text.replace('’', '\'').replace(Regex("[ \\t]+"), " ")

    /** what [partners] said no to in [text] and is not one of their fine phrases; only for the warning, all else asks [find] */
    fun warnings(text: String, partners: List<Partner>): List<Warning> {
        if (text.isBlank()) return emptyList()
        val plain = plain(text)
        return partners.flatMap { p ->
            val fine = p.fine.filter { it.isNotBlank() }.flatMap { phrase ->
                words(Regex.escape(plain(phrase.trim()))).findAll(plain).map { it.range }
                    // a word without others next to it is fine when it is alone, not in every text
                    .filter { ' ' in phrase.trim() || phrase(plain, it).trim().equals(phrase.trim(), true) }
            }
            parsedBans(p).mapNotNull { ban ->
                places(plain, ban).firstOrNull { m -> fine.none { m.range.first >= it.first && m.range.last <= it.last } }
                    ?.let { Warning(Hit(p.id, p.name, ban.label), phrase(plain, it.range).lowercase()) }
            }
        }
    }

    private val WORD_AFTER = Regex("^ [\\p{L}\\p{N}'-]+")
    private val WORDS_BEFORE = Regex("(?:[\\p{L}\\p{N}'-]+ ){1,2}$")

    /** what is at [range] of [text]; one word alone says too little ("choke"), so with the next word or the two before it */
    private fun phrase(text: String, range: IntRange): String {
        val found = text.substring(range)
        if (' ' in found) return found
        WORD_AFTER.find(text.substring(range.last + 1))?.let { return found + it.value }
        return WORDS_BEFORE.find(text.substring(0, range.first))?.value.orEmpty() + found
    }

    /** what [partner] said about [kink], also under another name of it; her limits are a no */
    fun answer(partner: Partner, kink: String): KinkAnswer {
        val label = concept(kink)?.label
        if (partner.answer(kink) == KinkAnswer.NO || parsedBans(partner).any { it.label == "no " + (label ?: normal(kink)) || isIn(kink, it) }) return KinkAnswer.NO
        val answers = partner.kinks.filterKeys { it == normal(kink) || label != null && concept(it)?.label == label }.values
        return listOf(KinkAnswer.YES, KinkAnswer.MAYBE).firstOrNull { it in answers } ?: KinkAnswer.UNKNOWN
    }

    /** what [partners] said no to in [text] */
    fun find(text: String, partners: List<Partner>): List<Hit> {
        if (text.isBlank()) return emptyList()
        val plain = plain(text)
        return partners.flatMap { p -> parsedBans(p).filter { isIn(plain, it) }.map { Hit(p.id, p.name, it.label) } }
    }
}
