// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.widget.LinearLayout
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

/**
 * Her phone: a message the partner in focus could send now. The lines of assets/writing/her_texts.txt have tags for what
 * must be so ([Situation]), so nothing is offered that is not so in the story. What she thinks (see [HerThoughts]) and
 * secrets he does not know are never used. The message stays until the story, the partner or the part of the day changes.
 */
object HerPhone {
    private const val FILE = "writing/her_texts.txt"
    /** the message shown for each partner: which story it was for, and the line of the file */
    private const val PREF = "writing_her_phone"
    private const val KEPT = 12
    private const val SEEN = 80
    private const val HOUR = 60 * 60 * 1000L
    private const val DAY = 24 * HOUR
    /** a longer plan is not put into a message */
    private const val MAX_PLAN = 90

    enum class DayPart { MORNING, DAY, EVENING, NIGHT }

    /** a part of the file: its [lines] fit when one of the [times], one of the [relations] and all of the [tags] do */
    data class Part(val name: String, val times: Set<DayPart>, val relations: Set<String>, val tags: Set<String>, val kinks: List<String>,
        val nsfw: Boolean, val heat: IntRange, val lines: List<String>)

    /** something that is due, coming up or owed, with the [values] for the lines about it */
    data class Item(val tags: Set<String>, val values: Map<String, String> = emptyMap())

    /** what is so in the story now, for the partner [her]; [heat] is a range when the story does not use it */
    class Situation(val her: String, val time: DayPart, val relations: Set<String>, val tags: Set<String>, val values: Map<String, String>,
        val items: List<Item>, val heat: IntRange, val limits: List<Partner>, val spicy: Boolean, val meWoman: Boolean)

    /** a [line] of the file and the [text] with everything filled in, without her texting style */
    data class Text(val line: String, val text: String, val hot: Boolean)

    // ---------- the file ----------
    @Volatile private var parts: List<Part>? = null

    fun parts(context: Context): List<Part> = parts
        ?: parse(context.assets.open(FILE).bufferedReader().readText()).also { parts = it }

    val RELATIONS = setOf("mom", "stepmom", "sister", "aunt", "girlfriend", "wife", "ex", "friend", "neighbor", "boss", "coworker", "landlady",
        "roommate", "friendsmom", "momsfriend", "paid")
    /** what the lines about something due can ask for */
    val NOW = setOf("home", "client", "plan", "rent", "debt")
    val SOON = setOf("homesoon", "clientsoon", "plansoon", "rentsoon", "debtsoon")
    private val EVENTS = setOf("kissed", "sex", "fight", "caught")
    private val MONEY = setOf("owed", "goal", "short", "covered", "dad")
    val TAGS = NOW + SOON + EVENTS + MONEY + setOf("happened", "gotpaid", "hepaid", "away", "awaylong", "apart", "together", "placed", "wearing",
        "undressed", "secret", "earner", "hotwife", "other", "woman")

    fun parse(text: String): List<Part> {
        val parts = mutableListOf<Part>()
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            if (line.startsWith("## ")) {
                val tags = Regex("\\[([^\\]]+)\\]").findAll(line).map { it.groupValues[1].trim().lowercase() }.toList()
                val nsfw = "nsfw" in tags
                val heat = tags.firstOrNull { it.startsWith("heat=") }?.removePrefix("heat=")?.let { range ->
                    val from = range.trimEnd('+').substringBefore('-').trim().toIntOrNull() ?: 0
                    from..(if (range.endsWith('+')) Story.MAX_HEAT else range.substringAfter('-').trim().toIntOrNull() ?: from)
                } ?: (if (nsfw) SlowBurn.OPEN else 0)..Story.MAX_HEAT
                val times = DayPart.entries.filter { it.name.lowercase() in tags }.toSet()
                val others = tags.filter { '=' !in it && it != "nsfw" }.toSet() - times.map { it.name.lowercase() }.toSet()
                parts.add(Part(line.removePrefix("## ").substringBefore('[').trim(), times, others intersect RELATIONS, others - RELATIONS,
                    tags.filter { it.startsWith("kink=") }.map { it.removePrefix("kink=").trim() }, nsfw, heat, emptyList()))
            } else if (!line.startsWith("#") && parts.isNotEmpty())
                parts.add(parts.removeAt(parts.lastIndex).let { it.copy(lines = it.lines + line) })
        }
        return parts
    }

    // ---------- what is so ----------
    fun dayPart(now: Long): DayPart = when (Calendar.getInstance().apply { timeInMillis = now }[Calendar.HOUR_OF_DAY]) {
        in 5..11 -> DayPart.MORNING
        in 12..17 -> DayPart.DAY
        in 18..22 -> DayPart.EVENING
        else -> DayPart.NIGHT
    }

    private val RELATION_WORDS = mapOf(
        "mom" to "((single|divorced|widowed|hot|own|adoptive|real) )*(mom|mommy|mother|mum|mama)", "stepmom" to "((new|hot) )?step-?(mom|mother)",
        "sister" to "((older|big|twin|adopted|step|half|younger|little)[- ]?)*sister|sis", "aunt" to "(step-?)?(aunt|auntie)( by marriage)?",
        "girlfriend" to "((second|new|secret) )?(girlfriend|gf)|lover|fianc[ée]e", "wife" to "((hot|new|contract|arranged) ?)?wife",
        "ex" to "ex([- ](wife|girlfriend))?", "friend" to "((best|old|good|close|childhood) )?friend|bestie|drinking buddy|gamer friend",
        "neighbor" to "(hot )?neighbou?r( across the street| next door)?|neighbou?r's (wife|mom)|(woman|girl) next door", "boss" to "(female )?(boss|manager)",
        "coworker" to "co-?worker|colleague|secretary", "landlady" to "(female )?(landlady|landlord)", "roommate" to "roommate|flatmate|housemate",
        "friendsmom" to "(best )?friend's mom", "momsfriend" to "mom's (best )?friend",
        "paid" to "escort|paid companion|call girl|hooker|prostitute|sugar baby|favou?rite (escort|hooker)",
    ).mapValues { Regex("(my |your )?(${it.value})( \\(adult\\))?", RegexOption.IGNORE_CASE) }

    /** what [name] is to the user's character: from her card, else from a name like "Mom" or "Aunt Lisa" */
    fun relations(name: String, card: Card?): Set<String> {
        fun of(text: String) = RELATION_WORDS.filterValues { it.matches(text.trim().replace('’', '\'')) }.keys
        val said = card?.let { HerVoice.items(it, "relationship") }.orEmpty()
        return if (said.isNotEmpty()) said.flatMapTo(LinkedHashSet()) { of(it) }
            // a name alone does not say that a younger one is grown up, a card does
            else if (YOUNGER.containsMatchIn(name)) emptySet()
            else of(name).ifEmpty { of(name.trim().substringBefore(' ')) }.filterTo(LinkedHashSet()) { it in FAMILY }
    }
    private val YOUNGER = Regex("\\b(younger|little|baby|kid)\\b", RegexOption.IGNORE_CASE)
    private val FAMILY = setOf("mom", "stepmom", "sister", "aunt")

    private val SHARED = Regex("\\bhot-?wif\\w*|\\bcuck\\w*|\\b(shared|sharing)\\b|\\bbull\\b", RegexOption.IGNORE_CASE)
    private val PAID_JOB = Regex("\\b(escort|prostitut\\w*|hooker|call girl|stripper|cam ?girl|paid companion|sugar baby|sells? (herself|her body|sex)|clients)\\b", RegexOption.IGNORE_CASE)
    private val HUSBAND = Regex("\\b(husband|hubby)\\b", RegexOption.IGNORE_CASE)
    private val DAD = Regex("\\b(step-?)?(dad|father)\\b", RegexOption.IGNORE_CASE)
    private val COMES = Regex("\\b(home|back|returns?|returning|arrives?|walks in|at the door)\\b", RegexOption.IGNORE_CASE)
    private val DOES_NOT = Regex("\\b(no|not|never|cancel\\w*|leaves?|leaving|left|goes|going|gone|away|without|before|until|till|after|calls?|if|unless)\\b|n['’]t\\b", RegexOption.IGNORE_CASE)
    private val CLIENT = Regex("\\b(clients?|customers?)\\b", RegexOption.IGNORE_CASE)
    /** what is written about them, not what she would write */
    private val ABOUT_THEM = Regex("\\b(she|her|hers|herself|him|his|himself|they|them|their)\\b|[\\{\\}]", RegexOption.IGNORE_CASE)
    private val RENT = Regex("\\brent\\b", RegexOption.IGNORE_CASE)
    private val WHEN = Regex("(today|tonight|tomorrow( night| morning| evening)?|(on )?((next )?(mon|tues|wednes|thurs|fri|satur|sun)day)( night| morning| evening)?|next week|the weekend)", RegexOption.IGNORE_CASE)

    private val WEEKDAY = Regex("\\b(mon|tues|wednes|thurs|fri|satur|sun)day")

    /** names that are words too, "will" is not Will: only found as they are written */
    private val WORD_NAMES = setOf("will", "hope", "joy", "grace", "faith", "mark", "rose", "may", "dawn", "sue", "drew", "chase", "frank", "rich", "grant",
        "bill", "pat", "rob", "guy", "art", "angel", "honey", "candy", "star", "summer")
    internal fun isWord(name: String) = name.trim().lowercase() in WORD_NAMES

    private fun names(name: String, text: String) = name.isNotBlank() &&
        Regex("(?<![\\p{L}\\d])" + Regex.escape(name.trim()) + "(?![\\p{L}\\d])", if (isWord(name)) emptySet() else setOf(RegexOption.IGNORE_CASE)).containsMatchIn(text)

    /** "tonight", "tomorrow" or "Friday" in the next days, null for what can't be said like that */
    private fun day(due: DueWhen?, said: String, now: Long): String? {
        if (due == null) return said.trim().takeIf { WHEN.matches(it) }?.lowercase()?.removePrefix("on ")
            ?.replace(WEEKDAY) { it.value.replaceFirstChar { c -> c.uppercaseChar() } }
        if (due.events != null) return null
        val at = Calendar.getInstance().apply { timeInMillis = Consequences.moment(due) }
        val day = Calendar.getInstance().apply { timeInMillis = now }
        fun same() = at[Calendar.YEAR] == day[Calendar.YEAR] && at[Calendar.DAY_OF_YEAR] == day[Calendar.DAY_OF_YEAR]
        if (same()) return if (at[Calendar.HOUR_OF_DAY] >= 18) "tonight" else "today"
        day.add(Calendar.DAY_OF_YEAR, 1)
        if (same()) return "tomorrow"
        repeat(5) {
            day.add(Calendar.DAY_OF_YEAR, 1)
            if (same()) return java.text.SimpleDateFormat("EEEE", Locale.ENGLISH).format(at.time)
        }
        return null
    }

    private val ADVERB = "(?=\\s*(?:$|[.,;!?…]|(?:and|again|back|hard|softly|deeply|slowly|for|like|in the|at the|on the (?:lips|mouth|couch|bed|floor))\\b))"
    private const val BOTH = "\\b(?:they|we)(?: (?:both|finally|just|then))?"
    /** an event that only says that it nearly happened, or that is about it */
    private val NOT_REALLY = Regex("\\b(no|not|never|almost|nearly|wants?|wanted|wish\\w*|dream\\w*|imagin\\w*|fantas\\w*|refus\\w*|stop\\w*|about to|would|could|should|might|asks?|asked|if|" +
        "until|before|tr(y|ies|ied)|pretend\\w*|watch\\w*|says|said|tells?|told|talk\\w*|promis\\w*|begs?|begged|another|other|someone|stranger|husband|boyfriend|wife|dad|clients?|friend)\\b|n['’]t\\b", RegexOption.IGNORE_CASE)
    private val FINE_WORDS = setOf("They", "We", "She", "He", "Then", "After", "Finally", "The", "In", "On", "At", "And", "It", "So", "Now", "Her", "His")

    /** what the last event was, only when it is clear that it was between [me] and [her] */
    fun lastEvent(event: String, me: String, her: String): String? {
        if (NOT_REALLY.containsMatchIn(event)) return null
        val own = (me.split(' ') + her.split(' ')).filter { it.isNotEmpty() }
        if (Regex("\\b\\p{Lu}\\p{Ll}+").findAll(event).any { it.value !in FINE_WORDS && it.value !in own }) return null
        val who = (listOf("him", "her", "me", "you", "each other") + listOf(me, her).filter { it.isNotBlank() }.map { Regex.escape(it.trim()) }).joinToString("|")
        fun found(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(event)
        return when {
            found("$BOTH (?:get|got|are|were) caught\\b|\\bcaught (?:them|us)\\b") -> "caught"
            found("$BOTH (?:argued?|fought|(?:had|have) (?:a|their) (?:\\w+ )?(?:fight|argument))$ADVERB") -> "fight"
            found("$BOTH (?:fuck|fucked|had sex|have sex|made love|make love|slept together|sleep together)$ADVERB|" +
                "\\b(?:fucks|fucked|made love to|slept with|sleeps with) (?:$who)$ADVERB") -> "sex"
            found("$BOTH (?:kiss|kissed|share a kiss|shared a kiss)$ADVERB|\\bkiss(?:ed|es) (?:$who)$ADVERB|\\btheir first kiss\\b") -> "kissed"
            else -> null
        }
    }

    private fun place(place: String, me: String, her: String): String? {
        val p = place.trim().trimEnd('.')
        if (p.isEmpty() || p.length > 40 || ABOUT_THEM.containsMatchIn(p) || names(me, p) || names(her, p) || NOT_A_PLACE.containsMatchIn(p)) return null
        return when (val low = p.lowercase()) {
            "home", "work" -> "at $low"
            "bed" -> "in bed"
            // "Paris" is not "in the Paris"
            else -> SceneBuilder.placePhrase(low).takeIf { p.first().isLowerCase() || it == low && p.drop(1).none { c -> c.isUpperCase() } }
        }
    }
    private val NOT_A_PLACE = Regex("[?,;]|\\b(with|and|not|unknown|same|my|your|you|me)\\b", RegexOption.IGNORE_CASE)

    /** whether "kitchen" and "the kitchen counter" can be the same place */
    private fun samePlace(a: String, b: String): Boolean {
        fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 3 && it !in setOf("the", "her", "his", "with", "near", "next", "room") }.map { it.take(3) }
        return a.trim().equals(b.trim(), true) || words(a).any { it in words(b) }
    }

    private val HARD_TO_WEAR = Regex("\\b(naked|nude|nothing|no|not|and|her|his|open|half)\\b|[,?(\\{]", RegexOption.IGNORE_CASE)
    private fun piece(item: String): String? = item.trim().replace(Regex("^(a|an|the|her) ", RegexOption.IGNORE_CASE), "")
        .takeIf { it.isNotEmpty() && it.length <= 30 && !HARD_TO_WEAR.containsMatchIn(it) }

    /** "5 hours", "a day", "2 weeks" */
    fun ago(millis: Long): String {
        val hours = millis / HOUR
        val days = millis / DAY
        return when {
            hours < 24 -> "$hours hours"
            days == 1L -> "a day"
            days < 14 -> "$days days"
            days < 60 -> "${days / 7} weeks"
            else -> "${days / 30} months"
        }
    }

    /**
     * What is so for the partner in focus of [state], null when there is none or it is a man; [away] is how long the scene
     * was not used, null when that is not known. [partner] is the real one who is written with, her limits count too.
     */
    fun situation(state: Scenes.State, story: SceneStory, cards: List<Card>, partners: List<Partner>, partner: Partner?, away: Long?,
                  spicy: Boolean, teasing: Boolean, currency: String, now: Long): Situation? {
        val scene = state.scene ?: return null
        val all = scene.partners.filter { it.isNotBlank() }
        val her = scene.partners.getOrNull(state.focus)?.takeIf { it.isNotBlank() } ?: all.firstOrNull() ?: return null
        if (SceneBuilder.manFromCards(her, cards) == true) return null
        val me = scene.me.trim()
        val group = all.distinct().size > 1
        val others = all.filter { it != her }
        val card = HerVoice.card(her, cards)
        val relations = relations(her, card)
        val tags = HashSet<String>()
        val values = HashMap<String, String>()
        val items = mutableListOf<Item>()
        /** said about someone else of the scene */
        fun notHers(text: String) = others.any { names(it, text) } && !names(her, text)

        /** what the user wrote in a list, when she could say it like that */
        fun inHerWords(text: String) = text.trim().trimEnd('.').takeIf { it.isNotEmpty() && it.length <= MAX_PLAN && '\n' !in it && !ABOUT_THEM.containsMatchIn(it) &&
            !names(me, it) && !names(her, it) && (spicy || !HerVoice.CRUDE.containsMatchIn(it)) }

        // ---------- plans and money
        fun planItem(plan: Plan, soon: Boolean) {
            val text = plan.text.trim().trimEnd('.')
            val clear = text.isNotEmpty() && !notHers(text) && !DOES_NOT.containsMatchIn(text)
            val dad = DAD.containsMatchIn(text) && !Names.isSame(me, "dad")
            val husband = HUSBAND.containsMatchIn(text) && "wife" !in relations && "girlfriend" !in relations
            val clients = story.clients.filter { it.name.isNotBlank() && !Names.isSame(it.name, me) }
            val kind = when {
                clear && COMES.containsMatchIn(text) && (dad || husband) -> "home"
                // whose client it is must be clear
                clear && (!group || names(her, text)) && (CLIENT.containsMatchIn(text) && !names(me, text) || clients.any { names(it.name, text) }) -> "client"
                else -> "plan"
            }
            val said = inHerWords(text)
            items.add(Item(setOfNotNull(if (soon) kind + "soon" else kind, if (dad) "dad" else null),
                listOfNotNull(said?.let { "plan" to it }, if (soon) day(plan.dueWhen, plan.time, now)?.let { "when" to it } else null).toMap()))
        }
        story.timeline.filter { !it.done }.forEach { plan ->
            if (Consequences.isDue(plan.dueWhen, now)) planItem(plan, soon = false)
            // the beats of the scene builder have no time, they are no plans of hers
            else if (plan.dueWhen != null || plan.time.isNotBlank()) planItem(plan, soon = true)
        }
        story.debts.filter { !it.paid && it.what.isNotBlank() && Ledger.remaining(it) > 0 && !notHers(it.what) }.forEach { debt ->
            val rent = RENT.containsMatchIn(debt.what)
            val missing = Ledger.toEarn(story, debt)
            val kind = when {
                debt.goal -> "goal"
                debt.dueWhen == null -> "owed"
                else -> (if (rent) "rent" else "debt") + if (Consequences.isDue(debt.dueWhen, now)) "" else "soon"
            }
            items.add(Item(setOf(kind, if (missing > 0) "short" else "covered"), listOfNotNull(
                (if (rent) "the rent" else inHerWords(debt.what))?.let { "debt" to it }, "amount" to Ledger.format(Ledger.remaining(debt), currency),
                "short" to Ledger.format(missing, currency), day(debt.dueWhen, "", now)?.let { "when" to it }).toMap()))
        }
        // who earned it is not clear in a group
        val payment = story.payments.lastOrNull()?.takeIf { it.amount > 0 && it.who.isNotBlank() && !group && !Names.isSame(it.who, her) }
        if (payment != null) {
            tags.add(if (Names.isSame(payment.who, me)) "hepaid" else "gotpaid")
            values["paid"] = Ledger.format(payment.amount, currency)
            inHerWords(payment.who)?.let { values["client"] = it }
            values["total"] = Ledger.format(Ledger.total(story), currency)
            Ledger.cash(story).takeIf { it > 0 }?.let { values["cash"] = Ledger.format(it, currency) }
        }
        if ("gotpaid" in tags || !group && story.clients.any { !Names.isSame(it.name, me) } ||
            card != null && listOf("occupation", "financial", "archetype").any { PAID_JOB.containsMatchIn(card.fields[it].orEmpty()) }) tags.add("earner")

        // ---------- what happened
        val events = story.recap.map { it.trim() }.filter { it.isNotEmpty() }
        val event = events.lastOrNull()?.takeIf { !group || names(her, it) && !notHers(it) && others.none { o -> names(o, it) } }
        if (event != null) {
            // the first one is how the scene starts
            if (events.size > 1) tags.add("happened")
            lastEvent(event, me, her)?.let { tags.add(it) }
        }
        if (away != null && away >= WhereWereWe.AFTER_MILLIS) {
            tags.add("away")
            if (away >= 2 * DAY) tags.add("awaylong")
            values["ago"] = ago(away)
        }

        // ---------- where and how they are
        val hers = story.places[her].orEmpty()
        val his = story.places[me].orEmpty()
        if (hers.isNotBlank() && his.isNotBlank() && '?' !in hers + his) {
            if (hers.trim().equals(his.trim(), true)) tags.add("together") else if (!samePlace(hers, his)) tags.add("apart")
        }
        place(hers, me, her)?.let { tags.add("placed"); values["place"] = it }
        story.wearing[her].orEmpty().let { clothes ->
            clothes.filter { it.on }.firstNotNullOfOrNull { piece(it.item) }?.let { tags.add("wearing"); values["wear"] = it }
            clothes.filter { !it.on }.firstNotNullOfOrNull { piece(it.item) }?.let { tags.add("undressed"); values["off"] = it }
        }
        if (me.isNotEmpty() && story.secrets.any { it.text.isNotBlank() && it.knownBy.map { n -> n.trim() }.toSet() == setOf(me, her.trim()) }) tags.add("secret")
        val other = (scene.partners.drop(scene.partners.indexOf(her) + 1) + scene.partners).firstOrNull { it.isNotBlank() && it != her && SceneBuilder.manFromCards(it, cards) != true }
        if (other != null) { tags.add("other"); values["other"] = other.trim() }
        if (("wife" in relations || "girlfriend" in relations) && card != null && card.fields.any { (key, value) -> key != "limits" && SHARED.containsMatchIn(value) }) tags.add("hotwife")
        val meWoman = SceneBuilder.manFromCards(me, cards) == false
        if (meWoman) tags.add("woman")

        // ---------- how she talks
        val pets = card?.let { HerVoice.items(it, HerVoice.PET_NAMES) }.orEmpty() +
            Names.matching(her, partners) { listOf(it.name) }.flatMap { it.callsMe.split(',', '\n') }
        val limits = (SceneOfDay.limitsOf(her, cards, partners) + listOfNotNull(partner) + other?.let { SceneOfDay.limitsOf(it, cards, partners) }.orEmpty()).distinctBy { it.id }
        pets.map { it.trim().replace("{me}", me) }.filter { it.isNotEmpty() && '{' !in it && (spicy || !HerVoice.CRUDE.containsMatchIn(it)) && Limits.find(it, limits).isEmpty() }.distinct()
            .ifEmpty { if (relations.any { it == "mom" || it == "stepmom" || it == "aunt" }) listOf("sweetheart", "honey", "darling") else emptyList() }
            .ifEmpty { listOf(me.ifEmpty { "you" }) }
            .let { values["pet"] = it.joinToString("\n") }
        values["me"] = me.ifEmpty { "you" }

        val heat = Story.heat(scene, story, scene.partners.indexOf(her))
        val usesHeat = story.heat > 0 || story.partnerHeat.isNotEmpty() || story.slowBurn
        return Situation(her, dayPart(now), relations, tags, values, items,
            // without a heat she flirts, and more where spicy is on
            when { !usesHeat -> 2..(if (teasing) 2 else SlowBurn.OPEN); teasing -> minOf(heat, SlowBurn.OPEN - 1).let { it..it }; else -> heat..heat },
            limits, spicy, meWoman)
    }

    // ---------- the message ----------
    private val PLACEHOLDER = Regex("\\{(\\w+)\\}")
    /** a place where a sentence starts */
    private val STARTS = Regex("(^|[.!?…]\\s+)[\"“]?$")
    /** not for a woman */
    private val FOR_A_MAN = Regex("\\b(cocks?|balls|husband|boyfriend|son|brother|nephew|man|gentleman|handsome|boy|blowjobs?|siblings|pull out|get hard|make you hard|twitch|suck you|come inside|inside me|" +
        "how deep|so deep|in me|loosen|empty|morning wood|your cum|full of you|you hard|grown men)\\b", RegexOption.IGNORE_CASE)

    private val MARRIED = Regex("\\b(husband|wife)\\b", RegexOption.IGNORE_CASE)

    /** [line] with the values of [situation] and [item], null when one is missing or it does not fit her, her limits or the settings */
    fun text(line: String, part: Part, situation: Situation, item: Item?): Text? {
        val explicit = part.nsfw || SlowBurn.isExplicit(line)
        if (explicit && (!situation.spicy || situation.heat.last < (if (part.nsfw) part.heat.first else SlowBurn.OPEN))) return null
        if (situation.meWoman && "woman" !in part.tags && FOR_A_MAN.containsMatchIn(line)) return null
        // she can be shared as a girlfriend too
        if ("hotwife" in part.tags && "wife" !in situation.relations && MARRIED.containsMatchIn(line)) return null
        var missing = false
        val text = PLACEHOLDER.replace(line) { match ->
            val value = (item?.values?.get(match.groupValues[1]) ?: situation.values[match.groupValues[1]])
                ?.split('\n')?.let { it[Math.floorMod(line.hashCode(), it.size)] }
            if (value == null) { missing = true; "" }
            else if (STARTS.containsMatchIn(line.substring(0, match.range.first))) value.replaceFirstChar { it.uppercaseChar() } else value
        }
        if (missing || AdultsOnly.involvesMinors(text) || Limits.find(text, situation.limits).isNotEmpty()) return null
        return Text(line, text, situation.heat.first >= SlowBurn.OPEN || part.nsfw)
    }

    private fun fits(part: Part, situation: Situation): Boolean =
        (part.times.isEmpty() || situation.time in part.times) && (part.relations.isEmpty() || part.relations.any { it in situation.relations }) &&
            (!part.nsfw || situation.spicy) && part.heat.first <= situation.heat.last && situation.heat.first <= part.heat.last &&
            // a word like "threesome" also finds her own words for it
            (part.kinks.isEmpty() || Limits.allowed(part.kinks, situation.limits).size == part.kinks.size)

    /** the parts of the file that fit now, each with what it is about (null when it's about nothing that is due or owed) */
    fun fitting(parts: List<Part>, situation: Situation): List<Pair<Part, Item?>> = parts.filter { fits(it, situation) }.flatMap { part ->
        val open = part.tags - situation.tags
        if (open.isEmpty()) listOf(part to null) else situation.items.filter { it.tags.containsAll(open) }.map { part to it }
    }

    private fun weight(part: Part): Int = when {
        part.tags.any { it in NOW } -> 40
        part.tags.any { it in SOON || it in EVENTS || it == "awaylong" } -> 10
        part.tags.any { it == "away" } -> 8
        part.relations.isNotEmpty() || part.times.isNotEmpty() -> 4
        part.tags.isNotEmpty() -> 3
        else -> 2
    }

    /** a message for [situation], what is due comes first; not one of [seen] (hashes of lines) as long as there is another one */
    fun pick(parts: List<Part>, situation: Situation, seen: List<Int>, random: Random): Text? {
        val fitting = fitting(parts, situation)
        val due = fitting.filter { (part, _) -> part.tags.any { it in NOW } }
        fun from(choices: List<Pair<Part, Item?>>, skip: Collection<Int>): Text? {
            val left = choices.map { (part, item) -> Triple(part, item, part.lines.filter { it.hashCode() !in skip }.shuffled(random).toMutableList()) }
                .filter { it.third.isNotEmpty() }.toMutableList()
            while (left.isNotEmpty()) {
                var at = random.nextInt(left.sumOf { weight(it.first) })
                val chosen = left.first { at -= weight(it.first); at < 0 }
                text(chosen.third.removeAt(0), chosen.first, situation, chosen.second)?.let { return it }
                if (chosen.third.isEmpty()) left.remove(chosen)
            }
            return null
        }
        return (if (seen.isEmpty()) from(due, emptySet()) else null) ?: from(fitting, seen.toSet()) ?: from(fitting, setOfNotNull(seen.lastOrNull())) ?: from(fitting, emptySet())
    }

    /** the message of [line] as it is now, null when it does not fit any more */
    fun again(parts: List<Part>, situation: Situation, line: String): Text? =
        fitting(parts, situation).filter { line in it.first.lines }.firstNotNullOfOrNull { (part, item) -> text(line, part, situation, item) }

    // ---------- what is kept ----------
    private class Kept(val state: String, val line: String, val seen: List<Int>, val away: Long?)

    private fun load(context: Context): LinkedHashMap<String, Kept> {
        val kept = LinkedHashMap<String, Kept>()
        runCatching {
            val array = JSONArray(context.prefs().getString(PREF, null) ?: "[]")
            for (i in 0 until array.length()) array.getJSONObject(i).let { o ->
                val seen = o.getJSONArray("seen")
                kept[o.getString("who")] = Kept(o.getString("state"), o.getString("line"), (0 until seen.length()).map { seen.getInt(it) },
                    if (o.has("away")) o.getLong("away") else null)
            }
        }
        return kept
    }

    private fun save(context: Context, who: String, new: Kept) {
        val all = load(context)
        all.remove(who)
        all[who] = new
        context.prefs().edit().putString(PREF, JSONArray(all.entries.toList().takeLast(KEPT).map { (name, k) ->
            JSONObject().put("who", name).put("state", k.state).put("line", k.line).put("seen", JSONArray(k.seen)).apply { if (k.away != null) put("away", k.away) }
        }).toString()).apply()
    }

    /** the story, what of it is due and the part of the day (a night belongs to the day before) */
    private fun stateOf(story: SceneStory, now: Long): String {
        // whose turn it is (and with it the meters) changes with each line in a group, the message can stay
        val hash = Story.toJson(mapOf("" to story.copy(turns = emptyList(), groupChat = false, feelings = Feelings(), request = null))).toString().hashCode()
        val day = Calendar.getInstance().apply { timeInMillis = now - 5 * HOUR }
        return "$hash|${Consequences.now(story, now).map { (if (it.plan != null) "p" else "d") + it.index }}|${day[Calendar.YEAR]}-${day[Calendar.DAY_OF_YEAR]}|${dayPart(now)}"
    }

    // the check goes through all cards: once for the same story
    private var checked: Triple<List<Card>, SceneStory, Scene>? = null
    private var checkedUnderage = false
    private fun saysUnderage(scene: Scene, cards: List<Card>, story: SceneStory): Boolean {
        checked?.let { (c, s, sc) -> if (c === cards && s === story && sc == scene) return checkedUnderage }
        return AdultsOnly.sceneSaysUnderage(scene, cards, story, "").also { checked = Triple(cards, story, scene); checkedUnderage = it }
    }

    /** the message of the partner in focus in [app] and who it is from, null when there is none; [another]: not the one shown before */
    fun message(context: Context, state: Scenes.State, story: SceneStory, app: String?, spicy: Boolean, another: Boolean = false,
                now: Long = System.currentTimeMillis(), random: Random = Random.Default): Pair<String, Text>? {
        val prefs = context.prefs()
        if (WritingLock.isLocked(prefs) || WritingLock.isPanic(prefs)) return null
        val scene = state.scene ?: return null
        val cards = Cards.load(context)
        if (saysUnderage(scene, cards, story)) return null
        val who = scene.id.ifEmpty { scene.name } + "|" + scene.partners.getOrNull(state.focus).orEmpty()
        val stateNow = stateOf(story, now)
        val kept = load(context)[who]?.takeIf { it.state == stateNow }
        // how long he was away stays with the message, he is back when the panel was open once
        val away = if (kept != null) kept.away else scene.id.takeIf { it.isNotEmpty() }?.let { WhereWereWe.usedAt(context, it) }?.let { now - it }
        val situation = situation(state, story, cards, Partners.load(context), PartnerStyle.partner(context, state, app), away, spicy,
            SlowBurn.of(context, state, story)?.teasing == true, Ledger.currency(context), now) ?: return null
        val parts = parts(context)
        val text = kept?.takeIf { !another }?.let { again(parts, situation, it.line) } ?: pick(parts, situation, kept?.seen.orEmpty(), random)?.also {
            save(context, who, Kept(stateNow, it.line, (kept?.seen.orEmpty() - it.line.hashCode() + it.line.hashCode()).takeLast(SEEN), away))
        } ?: return null
        return situation.her to text
    }
}

/** the message she could send now, null when there is none */
internal fun WritingToolsView.herPhoneText(state: Scenes.State, story: SceneStory) = HerPhone.message(context, state, story, packageName(), spicyAllowed())
    ?.let { (her, message) -> her to message.copy(text = HerTexting.apply(HerVoice.card(her, Cards.load(context)), message.text, locale(), message.hot, spicyAllowed())) }

/** the message she could send now: a tap puts it in, 🎲 gives another one, and with the AI ideas to answer it */
internal fun WritingToolsView.showHerPhone(state: Scenes.State, story: SceneStory) {
    val (her, message) = herPhoneText(state, story) ?: return
    val text = message.text
    heading(R.string.writing_her_phone)
    val flow = FlowLayout(context)
    flow.addView(chip("📱 $her: $text", false, wrap = true) { insertSaid(text) }, flowParams())
    flow.addView(chip("🎲", false) {
        val now = Scenes.load(context)
        HerPhone.message(context, now, Story.of(context, now.scene), packageName(), spicyAllowed(), another = true)
        showTab(WritingToolsView.Tab.STORY)
    }.apply { contentDescription = context.getString(R.string.writing_her_phone_another) }, flowParams())
    if (LlmModels.enabled(context) && !LocalLlm.isUnsupported && LlmModels.selected(context) != null)
        flow.addView(chip(context.getString(R.string.writing_her_phone_reply), false) {
            startReply(ReplyIdeas.Message(text, her, scene = state.scene?.name))
        }, flowParams())
    content.addView(flow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
}
