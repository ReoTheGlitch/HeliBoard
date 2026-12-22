// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.os.Looper
import android.widget.Toast
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import org.json.JSONArray
import org.json.JSONObject

/** what is measured of how a partner stands to the user's character; [levelsId] says it in words, [key] is for the files */
enum class MeterKind(val key: String, val icon: String, val labelId: Int, val levelsId: Int) {
    TRUST("trust", "🤝", R.string.writing_meter_trust, R.array.writing_meter_trust_levels),
    JEALOUSY("jealousy", "💚", R.string.writing_meter_jealousy, R.array.writing_meter_jealousy_levels),
    GUILT("guilt", "😔", R.string.writing_meter_guilt, R.array.writing_meter_guilt_levels);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key }
    }
}

/** how one partner feels, each from 0 to [Meters.MAX]; [hand] is when the user set one, it does not move by itself right after */
data class Meter(val trust: Int = Meters.USUAL_TRUST, val jealousy: Int = 0, val guilt: Int = 0, val hand: Map<MeterKind, Long> = emptyMap()) {
    operator fun get(kind: MeterKind) = when (kind) {
        MeterKind.TRUST -> trust
        MeterKind.JEALOUSY -> jealousy
        MeterKind.GUILT -> guilt
    }

    fun with(kind: MeterKind, value: Int): Meter = value.coerceIn(0, Meters.MAX).let {
        when (kind) {
            MeterKind.TRUST -> copy(trust = it)
            MeterKind.JEALOUSY -> copy(jealousy = it)
            MeterKind.GUILT -> copy(guilt = it)
        }
    }
}

/** why a meter moved by itself; the reason is shown with the text of the step */
enum class MeterReason(val labelId: Int) {
    TOLD(R.string.writing_meter_told), KEPT(R.string.writing_meter_kept), OWN_SECRET(R.string.writing_meter_own_secret),
    TOLD_HIM(R.string.writing_meter_told_him), AGAIN(R.string.writing_meter_again), WAITING(R.string.writing_meter_waiting),
    HER_TURN(R.string.writing_meter_her_turn), CLIENT(R.string.writing_meter_client), DEBT(R.string.writing_meter_debt),
    EVENT(R.string.writing_meter_event)
}

/** a step a meter made by itself, to show and undo it; [to] is [from] when what happened did not move it (or no longer), then it is not shown */
data class MeterStep(val name: String, val kind: MeterKind, val from: Int, val to: Int, val reason: MeterReason, val text: String, val at: Long)

/** the meters of a scene by partner, the last [steps] they made by themselves, and how often in a row the same partner had the turn */
data class Feelings(val meters: Map<String, Meter> = emptyMap(), val steps: List<MeterStep> = emptyList(), val turnRun: Int = 0)

/**
 * Trust, jealousy and guilt of each partner. They are moved by hand, or by one step with what happens: [follow] looks at
 * each change of the story. They colour what she says and never what is allowed, that is the heat.
 */
object Meters {
    /** whether the meters also move by themselves */
    const val PREF_AUTO = "writing_meter_auto"
    const val MAX = 5
    /** neither special nor worth a word */
    const val USUAL_TRUST = 3
    /** what the user set by hand stays at least this long */
    const val HAND_MILLIS = 2 * 60 * 1000L
    /** how long a step is shown */
    const val SHOWN_MILLIS = 5 * 60 * 1000L
    private const val KEPT_STEPS = 12
    private const val SHOWN_STEPS = 6
    /** so many more turns in a row for the same partner make the others jealous */
    const val AGAIN = 4
    /** clients and turns are everyday things, they don't bring a meter higher; only what the user writes does */
    const val EVERYDAY = 3
    /** most characters the AI gets */
    const val BUDGET = 260
    private const val MAX_LINE_TEXT = 60
    private const val EVENTS = "writing/meter_events.txt"
    private const val LINES = "writing/meter_lines.txt"

    fun isAuto(context: Context) = context.prefs().getBoolean(PREF_AUTO, true)

    fun of(story: SceneStory, name: String): Meter = story.feelings.meters[name] ?: Meter()

    // ---------- by hand ----------
    /** the meter of [name] changed by the user; what was moved by itself before can't be undone any more, it is the user's value now */
    fun changed(story: SceneStory, name: String, kind: MeterKind, by: Int, now: Long): SceneStory {
        val old = of(story, name)
        val meter = old.with(kind, old[kind] + by).copy(hand = old.hand + (kind to now))
        return story.copy(feelings = story.feelings.copy(meters = story.feelings.meters + (name to meter),
            steps = story.feelings.steps.filter { it.name != name || it.kind != kind }))
    }

    /** the user takes [step] back, also when the meter moved on since */
    fun undone(story: SceneStory, step: MeterStep, now: Long): SceneStory {
        val index = story.feelings.steps.lastIndexOf(step)
        if (index < 0) return story
        val old = of(story, step.name)
        val meter = old.with(step.kind, old[step.kind] - (step.to - step.from)).copy(hand = old.hand + (step.kind to now))
        // what happened stays, and has nothing to take back when it is removed too
        return story.copy(feelings = story.feelings.copy(meters = story.feelings.meters + (step.name to meter),
            steps = story.feelings.steps.mapIndexed { i, s -> if (i == index) s.copy(to = s.from) else s }))
    }

    /** without [step], because what made it is removed: the meter is as if it never happened, so it can move again at once */
    private fun without(story: SceneStory, step: MeterStep): SceneStory {
        val index = story.feelings.steps.lastIndexOf(step)
        val old = of(story, step.name)
        val meters = if (step.to == step.from) story.feelings.meters
            else story.feelings.meters + (step.name to old.with(step.kind, old[step.kind] - (step.to - step.from)))
        return story.copy(feelings = story.feelings.copy(meters = meters, steps = story.feelings.steps.filterIndexed { i, _ -> i != index }))
    }

    /** the steps to show now, the newest first */
    fun shown(story: SceneStory, now: Long): List<MeterStep> =
        story.feelings.steps.filter { it.to != it.from && now - it.at in 0 until SHOWN_MILLIS }.takeLast(SHOWN_STEPS).asReversed()

    // ---------- by itself ----------
    /** something that moves a meter, not higher than [most] */
    private data class Cause(val name: String, val kind: MeterKind, val by: Int, val reason: MeterReason, val text: String = "", val most: Int = MAX) {
        fun made(step: MeterStep) = step.name == name && step.kind == kind && step.reason == reason && step.text == text
    }

    /** [new] with the steps for what happened since [old] in the scene with [id], when they are not switched off */
    fun follow(context: Context, id: String, old: SceneStory, new: SceneStory, now: Long = System.currentTimeMillis()): SceneStory {
        if (!isAuto(context)) return new
        val state = Scenes.load(context)
        val index = state.scenes.indexOfFirst { it.id == id }
        val scene = state.scenes.getOrNull(index) ?: return new
        val cards = Cards.load(context)
        return follow(scene, if (index == state.active) state.focus else 0, old, new, now, { SceneBuilder.manFromCards(it, cards) }) { words(context) }
    }

    /** [focus] is who is meant when it is not clear; [man] whether someone is one, null when it is not known */
    fun follow(scene: Scene, focus: Int, old: SceneStory, new: SceneStory, now: Long, man: (String) -> Boolean? = { null }, words: () -> List<Words>): SceneStory {
        // the user set a meter, or everything is new (e.g. a restored story)
        if (new.feelings.meters != old.feelings.meters) return new
        val partners = Turns.partners(scene)
        val her = scene.partners.getOrNull(focus)?.takeIf { it.isNotBlank() } ?: partners.firstOrNull() ?: return new
        // what is removed again (a wrong tap) takes back what it did, last and to whom: another one can be chosen by now
        val back = (listOf(her) + partners).distinct().map { causes(scene, it, partners, new, old, man, words, back = true).distinctBy { c -> c.name to c.kind } }
            .maxBy { causes -> new.feelings.steps.indexOfLast { step -> causes.any { it.made(step) } } }
        val wrong = new.feelings.steps.filter { step -> back.any { it.made(step) } }
        if (wrong.isNotEmpty()) return back.fold(new) { story, cause ->
            story.feelings.steps.lastOrNull { cause.made(it) }?.let { without(story, it) } ?: story
        }
        return causes(scene, her, partners, old, new, man, words, back = false).distinctBy { it.name to it.kind }.fold(new) { story, cause ->
            val meter = of(story, cause.name)
            val from = meter[cause.kind]
            val to = if (cause.by > 0) maxOf(from, minOf(from + 1, cause.most)) else maxOf(from - 1, 0)
            val byHand = meter.hand[cause.kind]?.let { now - it in 0 until HAND_MILLIS } == true
            val steps = (story.feelings.steps + MeterStep(cause.name, cause.kind, from, if (byHand) from else to, cause.reason, cause.text, now)).takeLast(KEPT_STEPS)
            when {
                to != from && !byHand -> story.copy(feelings = story.feelings.copy(steps = steps,
                    meters = story.feelings.meters + (cause.name to meter.with(cause.kind, to))))
                // so removing it again does not take back the step of one like it before
                cause.reason !in TURNS -> story.copy(feelings = story.feelings.copy(steps = steps))
                else -> story
            }
        }
    }

    /** these are never taken back */
    private val TURNS = setOf(MeterReason.AGAIN, MeterReason.WAITING, MeterReason.HER_TURN)

    /** the one thing [new] has more than [old]; null when it is none or several, then it did not just happen */
    private fun <T> added(old: List<T>, new: List<T>): T? {
        if (new.size != old.size + 1) return null
        val i = old.indices.firstOrNull { old[it] != new[it] } ?: old.size
        return new[i].takeIf { new.subList(i + 1, new.size) == old.subList(i, old.size) }
    }

    private fun causes(scene: Scene, her: String, partners: List<String>, old: SceneStory, new: SceneStory, man: (String) -> Boolean?,
                       words: () -> List<Words>, back: Boolean): List<Cause> {
        // what is put in all at once did not just happen
        if (listOf(old.recap != new.recap, old.secrets != new.secrets, old.payments != new.payments).count { it } > 1) return emptyList()
        val me = scene.me.trim()
        fun isMe(name: String) = me.isNotEmpty() && Names.isSame(name, me)
        val causes = mutableListOf<Cause>()

        // a secret, a new one or one that more people know
        val changed = if (new.secrets.size == old.secrets.size) new.secrets.indices.filter { new.secrets[it] != old.secrets[it] }.singleOrNull() else null
        val secret = added(old.secrets, new.secrets) ?: changed?.let { new.secrets[it] }
        if (secret != null) {
            val before = changed?.let { old.secrets[it].knownBy }
            fun List<String>.has(name: String) = any { Names.isSame(it, name) }
            partners.forEach { name ->
                val knows = secret.knownBy.has(name)
                val onlyHers = knows && secret.knownBy.all { Names.isSame(it, name) }
                when {
                    before == null && onlyHers -> causes.add(Cause(name, MeterKind.GUILT, 1, MeterReason.OWN_SECRET, short(secret.text)))
                    knows && before?.has(name) != true -> causes.add(Cause(name, MeterKind.TRUST, 1, MeterReason.TOLD, short(secret.text)))
                    before == null && !knows && secret.knownBy.isNotEmpty() -> causes.add(Cause(name, MeterKind.TRUST, -1, MeterReason.KEPT, short(secret.text)))
                    knows && before != null && !before.any(::isMe) && secret.knownBy.any(::isMe) ->
                        causes.add(Cause(name, MeterKind.GUILT, -1, MeterReason.TOLD_HIM, short(secret.text)))
                }
            }
        }

        // someone pays her
        added(old.payments, new.payments)?.let { payment ->
            val who = payment.who.trim()
            // the one he asked, else a woman; it can be the user's character, who has no meters
            val request = old.request?.takeIf { new.request == null && Names.isSame(it.client.name, who) }
            val earner = if (request != null) request.her.takeIf { it in partners }
                else (listOf(her) + partners).firstOrNull { man(it) != true }
            if (earner != null && who.isNotEmpty() && !isMe(who) && partners.none { Names.isSame(it, who) })
                causes.add(Cause(earner, MeterKind.GUILT, 1, MeterReason.CLIENT, who, EVERYDAY))
        }

        // the user's character pays what she owes; what she earned herself is her own doing
        if (new.debts.size == old.debts.size) new.debts.indices.filter { new.debts[it].paid && !old.debts[it].paid }.singleOrNull()?.let { new.debts[it] }?.let { debt ->
            val his = new.payments.filter { isMe(it.who) }.sumOf { it.amount }
            if (!debt.goal && debt.amount > 0 && (debt.amount - debt.part > 0.005 || his > 0 && his + 0.005 >= debt.part))
                causes.add(Cause(her, MeterKind.TRUST, 1, MeterReason.DEBT, short(debt.what)))
        }

        // starting the turns over is no turn
        if (!back && partners.size > 1) causes.addAll(turns(scene, partners, old, new))

        added(old.recap, new.recap)?.takeIf { it.isNotBlank() }?.let { event ->
            find(event, scene, her, words(), man).forEach { (name, moves) ->
                moves.forEach { (kind, by) -> causes.add(Cause(name, kind, by, MeterReason.EVENT, short(event))) }
            }
        }
        return causes
    }

    private fun turns(scene: Scene, partners: List<String>, old: SceneStory, new: SceneStory): List<Cause> {
        val now = new.turns.lastOrNull()?.takeIf { it in partners } ?: return emptyList()
        val run = new.feelings.turnRun
        if (now == old.turns.lastOrNull())
            return if (run > old.feelings.turnRun && run % AGAIN == 0) partners.filter { it != now }
                .map { Cause(it, MeterKind.JEALOUSY, 1, MeterReason.AGAIN, now, EVERYDAY) } else emptyList()
        if (new.turns == old.turns || new.turns.size < old.turns.size) return emptyList()
        val missed = old.feelings.turnRun >= AGAIN || Turns.isWaiting(scene, old, now)
        return partners.filter { it != now && Turns.isWaiting(scene, new, it) && !Turns.isWaiting(scene, old, it) }
            .map { Cause(it, MeterKind.JEALOUSY, 1, MeterReason.WAITING, "", EVERYDAY) } +
            if (missed) listOf(Cause(now, MeterKind.JEALOUSY, -1, MeterReason.HER_TURN)) else emptyList()
    }

    private fun short(text: String) = text.trim().let { if (it.length <= MAX_LINE_TEXT) it else it.take(MAX_LINE_TEXT - 1).substringBeforeLast(' ') + "…" }

    // ---------- events ----------
    /** the phrases that move [kind] up or down ([by]) */
    class Words(val kind: MeterKind, val by: Int, val phrases: List<String>)

    @Volatile private var words: List<Words>? = null
    fun words(context: Context): List<Words> = words
        ?: parseWords(context.assets.open(EVENTS).bufferedReader().use { it.readText() }).also { words = it }

    /** the lines of a file by what is after "## " */
    private fun sections(text: String): List<Pair<String, List<String>>> {
        val sections = mutableListOf<Pair<String, MutableList<String>>>()
        text.lines().map { it.trim() }.forEach { line ->
            if (line.startsWith("## ")) sections.add(line.removePrefix("## ").trim().lowercase() to mutableListOf())
            else if (line.isNotEmpty() && !line.startsWith("#")) sections.lastOrNull()?.second?.add(line)
        }
        return sections
    }

    fun parseWords(text: String): List<Words> = sections(text).mapNotNull { (head, lines) ->
        val kind = MeterKind.of(head.substringBefore(' ')) ?: return@mapNotNull null
        Words(kind, if (head.endsWith("-")) -1 else 1, lines)
    }

    private val NO = Regex("(?<![\\p{L}\\p{N}])(not|never|no|without|almost|nearly|cannot|(?:is|are|was|were|wo|ca|do|did|does|would|could|should|has|have|had|ai)n'?t)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private const val FROM = "(?<![\\p{L}\\p{N}])"
    private const val TO = "(?![\\p{L}\\p{N}])"
    private const val NOBODY = "(?!)"
    /** a first name is not one of these: "The Boss", "Aunt Lisa" */
    private val TITLES = setOf("the", "my", "our", "his", "her", "a", "an", "mr", "mrs", "ms", "miss", "dr", "sir", "lady", "madam", "aunt", "uncle", "big", "old")
    /** names that are words too, only found with a capital */
    private val WORD_NAMES = setOf("will", "hope", "joy", "grace", "faith", "mark", "rose", "may", "dawn", "sue", "drew", "chase", "frank", "rich", "grant",
        "bill", "pat", "rob", "guy", "art", "angel", "honey", "candy", "star", "summer")
    /** in a phrase: made for him and her */
    private val HE_AND_SHE = setOf("he", "him", "his", "she", "her", "she's", "husband", "woman", "waitress")

    /** what [event] does to whom; the partner [her] is meant when none is named, and one step up and one down are none */
    fun find(event: String, scene: Scene, her: String, words: List<Words>, man: (String) -> Boolean? = { null }): Map<String, Map<MeterKind, Int>> {
        val text = event.replace('’', '\'')
        val partners = Turns.partners(scene)
        val firstNames = (partners + scene.me).map { it.trim().substringBefore(' ').lowercase() }
        // the first name alone only when it is clear who that is
        fun names(name: String): List<String> = listOfNotNull(name.trim(), name.trim().substringBefore(' ')
            .takeIf { first -> first.lowercase().let { it.trimEnd('.') !in TITLES && firstNames.count { f -> f == it } == 1 } }).filter { it.length > 1 }.distinct()
        fun pattern(name: String) = Regex.escape(name).let { if (name.lowercase() in WORD_NAMES) "(?-i:$it)" else it }
        fun anyOf(names: List<String>) = if (names.isEmpty()) NOBODY else "(?:" + names.joinToString("|") { pattern(it) } + ")"
        fun named(ignoreCase: Boolean) = partners.filter { name ->
            names(name).isNotEmpty() && Regex(FROM + anyOf(names(name)) + TO, if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()).containsMatchIn(text)
        }
        // "Hope" is a name and "hope" is not, when both can be
        val named = named(false).ifEmpty { named(true) }
        // "he said Mia lied" is not about him
        val between = "(?:\\s+(?!(?:${(listOf("she", "her", "he", "him", "they", "and", "that", "who") + partners.flatMap { names(it) } + names(scene.me)).joinToString("|") { Regex.escape(it) }})$TO)[\\p{L}']+){0,2}?"
        val iAmMan = man(scene.me) ?: true
        // "she" is the user's character only when there is no other woman
        val myPronouns = when { iAmMan -> listOf("he", "him"); partners.all { man(it) == true } -> listOf("she", "her"); else -> emptyList() }
        // who does it is first: "her ex lied" is not about her
        fun me(first: Boolean) = "(?:" + (names(scene.me).map { pattern(it) } + myPronouns.take(if (first) 1 else 2) + if (first) listOf("i", "you") else listOf("i", "me", "you")).joinToString("|") + ")"
        val found = LinkedHashMap<String, Map<MeterKind, Int>>()
        partners.forEach { name ->
            val meant = if (named.isEmpty()) name == her else name in named
            // "she" is only clear when nobody else is named
            val isMan = man(name) == true
            val pronouns = if (!meant || named.size > 1 || isMan && iAmMan) emptyList() else if (isMan) listOf("he", "him") else listOf("she", "her")
            fun she(first: Boolean) = (listOf(anyOf(names(name))) + pronouns.take(if (first) 1 else 2)).joinToString("|", "(?:", ")")
            val other = anyOf(partners.filter { it != name }.flatMap { names(it) })
            val moves = words.groupBy { it.kind }.mapValues { (_, all) ->
                all.filter { group -> group.phrases.any { phrase -> (meant || "{other}" in phrase) &&
                    (iAmMan && !isMan || phrase.split(' ').none { it in HE_AND_SHE }) &&
                    isIn(text, phrase, { me(it) + between }, { she(it) + between }, other) } }.sumOf { it.by }.coerceIn(-1, 1)
            }.filterValues { it != 0 }
            if (moves.isNotEmpty()) found[name] = moves
        }
        return found
    }

    /** [me] and [her] for who is first in the phrase, or not */
    private fun isIn(text: String, phrase: String, me: (Boolean) -> String, her: (Boolean) -> String, other: String): Boolean {
        val pattern = phrase.split(' ').filter { it.isNotEmpty() }.withIndex().joinToString("\\s+") { (i, word) ->
            when {
                word == "{me}" -> me(i == 0)
                word == "{her}" -> her(i == 0)
                word == "{other}" -> other
                word.endsWith("*") -> Regex.escape(word.dropLast(1)) + "[\\p{L}']*"
                else -> Regex.escape(word)
            }
        }
        return Regex(FROM + pattern + TO, RegexOption.IGNORE_CASE).findAll(text).any { match ->
            // the words right before belong to it: "he never lied", but not those of another sentence
            val before = text.substring(text.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), match.range.first) + 1, match.range.first).trimEnd().split(' ').takeLast(2).joinToString(" ")
            NO.containsMatchIn(phrase) || !NO.containsMatchIn(before + " " + match.value)
        }
    }

    // ---------- texts ----------
    /** "💚 Mia 1 → 2: Dana again and again" */
    fun label(context: Context, step: MeterStep): String =
        "${step.kind.icon} ${step.name} ${step.from} → ${step.to}: " + context.getString(step.reason.labelId, step.text)

    /** says the steps that [saved] has more than [before], when they are in the file */
    fun tell(context: Context, before: SceneStory, saved: SceneStory) {
        val steps = saved.feelings.steps.filter { it.to != it.from && it !in before.feelings.steps }
        if (steps.isEmpty() || Looper.myLooper() != Looper.getMainLooper() || WritingFiles.failedNow()) return
        Toast.makeText(context, steps.joinToString("\n") { label(context, it) }, Toast.LENGTH_SHORT).show()
    }

    /** how [name] feels in words, "trusts you · a bit jealous" */
    fun words(context: Context, meter: Meter): String = MeterKind.entries.filter { it == MeterKind.TRUST || meter[it] > 0 }
        .joinToString(" · ") { context.resources.getStringArray(it.levelsId).getOrElse(meter[it]) { "" } }

    /** whether there is something to say about [meter] */
    fun isUsual(meter: Meter) = meter.trust == USUAL_TRUST && meter.jealousy == 0 && meter.guilt == 0

    private val TRUST_AI = listOf("does not trust %s at all", "barely trusts %s", "is not sure about %s", "", "trusts %s a lot", "trusts %s completely")
    private val JEALOUSY_AI = listOf("", "a little jealous", "somewhat jealous", "jealous", "very jealous", "burning with jealousy")
    private val GUILT_AI = listOf("", "feels a little guilty", "feels somewhat guilty", "feels guilty", "feels very guilty", "is eaten up by guilt")

    /** how the partners of the scene feel as the AI gets it, the one in focus first; only what is not as usual, only names and fixed words */
    fun forAi(state: Scenes.State, story: SceneStory, budget: Int = BUDGET): String {
        val scene = state.scene ?: return ""
        val me = scene.me.trim().ifEmpty { "the user" }
        val out = StringBuilder()
        (listOfNotNull(scene.partners.getOrNull(state.focus)) + Turns.partners(scene)).distinct().forEach { name ->
            val meter = story.feelings.meters[name]?.takeIf { !isUsual(it) } ?: return@forEach
            val words = listOf(TRUST_AI[meter.trust].replace("%s", me), JEALOUSY_AI[meter.jealousy], GUILT_AI[meter.guilt]).filter { it.isNotEmpty() }
            val line = "$name: " + words.joinToString(", ") + "."
            if (out.length + line.length + 1 <= budget) out.append('\n').append(line)
        }
        return if (out.isEmpty()) "" else "How they feel now, let it show in what they say:$out"
    }

    // ---------- lines ----------
    /** without another partner {other} is "her", and "she" here */
    private val SHE = Regex("\\{other\\}(?= (is|would|can|texts|tasted|kiss|have|worth)\\b)")
    private val OTHER_WOMAN = Regex("\\bother\\b|\\b(she|her|hers)\\b", RegexOption.IGNORE_CASE)

    /** a line for a meter at a level; [nsfw] from a spicy section */
    data class Line(val text: String, val nsfw: Boolean)

    @Volatile private var lines: Map<Pair<MeterKind, Int>, List<Line>>? = null
    private fun lines(context: Context) = lines
        ?: parseLines(context.assets.open(LINES).bufferedReader().use { it.readText() }).also { lines = it }

    fun parseLines(text: String): Map<Pair<MeterKind, Int>, List<Line>> = sections(text).mapNotNull { (head, lines) ->
        val words = head.split(' ')
        val kind = MeterKind.of(words[0]) ?: return@mapNotNull null
        val level = words.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..MAX } ?: return@mapNotNull null
        (kind to level) to lines.map { Line(it, "[nsfw]" in head) }
    }.groupBy({ it.first }, { it.second }).mapValues { it.value.flatten() }

    /**
     * What [name] could say with her [kind] as it is, for the partner of the scene at her place: only what fits the slow burn
     * with her own heat and what she wants; the spicy ones first when it is hot. None for a man, they are hers.
     */
    fun lines(context: Context, state: Scenes.State, story: SceneStory, name: String, kind: MeterKind, spicy: Boolean): List<String> {
        val scene = state.scene ?: return emptyList()
        val focus = scene.partners.indexOf(name).takeIf { it >= 0 } ?: return emptyList()
        val cards = Cards.load(context)
        if (SceneBuilder.manFromCards(name, cards) == true) return emptyList()
        // the other one she talks about is a woman, or not talked about
        val manThere = SceneBuilder.manFromCards(Scenes.fill("{other}", state.scene, focus), cards) == true
        val own = state.copy(focus = focus)
        val teasing = SlowBurn.of(context, own, story)?.teasing == true
        val hot = Story.heat(state.scene, story, focus) >= SlowBurn.OPEN
        // also those on her card, and of who plays her when that is another name
        val notes = Partners.load(context)
        val her = SceneOfDay.limitsOf(name, cards, notes) + notes.filter { p -> scene.name.isNotBlank() &&
            p.scenes.any { it.trim().equals(scene.name.trim(), true) } && scene.partners.none { Names.isSame(it, p.name) } }
        return lines(context)[kind to of(story, name)[kind]].orEmpty()
            .filter { (!it.nsfw || spicy) && !(teasing && (it.nsfw || SlowBurn.isExplicit(it.text))) && !(manThere && OTHER_WOMAN.containsMatchIn(it.text)) &&
                Limits.find(it.text, her).isEmpty() }
            .sortedBy { it.nsfw != hot }.map { if (Turns.partners(state.scene).size > 1) it.text else it.text.replace(SHE, "she") }
    }

    // ---------- files ----------
    /** after people got other names; [moved] is for what is kept by name */
    fun renamed(feelings: Feelings, name: (String) -> String, moved: (Map<String, Meter>) -> Map<String, Meter>) =
        feelings.copy(meters = moved(feelings.meters), steps = feelings.steps.map {
            it.copy(name = name(it.name), text = if (it.reason == MeterReason.AGAIN) name(it.text) else it.text)
        })

    fun toJson(feelings: Feelings): JSONObject = JSONObject()
        .put("meters", JSONObject().apply {
            feelings.meters.forEach { (name, meter) ->
                put(name, JSONObject().apply { MeterKind.entries.forEach { put(it.key, meter[it]) } }
                    .put("hand", JSONObject().apply { meter.hand.forEach { (kind, at) -> put(kind.key, at) } }))
            }
        })
        .put("steps", JSONArray(feelings.steps.map {
            JSONObject().put("name", it.name).put("kind", it.kind.key).put("from", it.from).put("to", it.to)
                .put("reason", it.reason.name).put("text", it.text).put("at", it.at)
        }))
        .put("turnRun", feelings.turnRun)

    /** [json] is missing in older files; what is odd is left out, then [broken] is called */
    fun fromJson(json: Any?, broken: () -> Unit): Feelings {
        if (json == null || json == JSONObject.NULL) return Feelings()
        val o = json as? JSONObject ?: return Feelings().also { broken() }
        val meters = LinkedHashMap<String, Meter>()
        if (!o.isNull("meters") && o.optJSONObject("meters") == null || !o.isNull("steps") && o.optJSONArray("steps") == null) broken()
        o.optJSONObject("meters")?.let { all ->
            all.keys().forEach { name ->
                val m = all.optJSONObject(name) ?: return@forEach broken()
                val hand = m.optJSONObject("hand")?.let { h -> MeterKind.entries.filter { h.has(it.key) }.associateWith { h.optLong(it.key) } }.orEmpty()
                meters[name] = MeterKind.entries.fold(Meter(hand = hand)) { meter, kind -> meter.with(kind, m.optInt(kind.key, meter[kind])) }
            }
        }
        val steps = o.optJSONArray("steps")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val s = a.optJSONObject(i)
                val kind = s?.optString("kind")?.let { MeterKind.of(it) }
                // one of a newer version is only not shown
                val reason = s?.optString("reason")?.let { r -> MeterReason.entries.firstOrNull { it.name == r } }
                if (kind == null || reason == null) null
                else MeterStep(s.optString("name"), kind, s.optInt("from").coerceIn(0, MAX), s.optInt("to").coerceIn(0, MAX), reason, s.optString("text"), s.optLong("at"))
            }
        }.orEmpty()
        return Feelings(meters, steps, o.optInt("turnRun").coerceAtLeast(0))
    }
}
