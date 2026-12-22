// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.writing.SceneBuilder.Person
import kotlin.random.Random

/** a line of the asset files of the client requests and the dice, offered from [heat] on, for whom ([tags]) and with the [kinks] in it */
internal data class PlayLine(val text: String, val heat: Int, val tags: Set<String> = emptySet(), val kinks: List<String> = emptyList()) {
    val id: String get() = text.hashCode().toUInt().toString(36)
}

/** reads those files, and picks lines without repeating one before all others that fit were there */
internal object PlayLines {
    /** up to here a line is shown where spicy is off */
    const val CLEAN = 1
    private const val PREF_USED = "writing_play_used_"
    private val TAG = Regex("\\s*\\[([^\\[\\]]*)\\]\\s*$")
    private val files = HashMap<String, Map<String, List<PlayLine>>>()

    /** the lists of assets/writing/[file] by name, read once */
    @Synchronized
    fun load(context: Context, file: String): Map<String, List<PlayLine>> =
        files.getOrPut(file) { parse(context.assets.open("writing/$file").bufferedReader().readText()) }

    /** "## name heat" starts a list (the same name can come again with another heat), tags are in [] at the end of a line */
    fun parse(text: String): Map<String, List<PlayLine>> {
        val lists = LinkedHashMap<String, MutableList<PlayLine>>()
        var list: MutableList<PlayLine>? = null
        var heat = 0
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            if (line.startsWith("## ")) {
                val name = line.removePrefix("## ").trim()
                heat = name.substringAfterLast(' ', "").toIntOrNull()?.coerceIn(0, Story.MAX_HEAT) ?: 0
                list = lists.getOrPut(name.substringBeforeLast(' ').trim()) { mutableListOf() }
            } else if (!line.startsWith("#")) list?.add(line(line, heat))
        }
        return lists
    }

    private fun line(line: String, heat: Int): PlayLine {
        var text = line
        val tags = mutableSetOf<String>()
        val kinks = mutableListOf<String>()
        while (true) {
            val match = TAG.find(text) ?: break
            val tag = match.groupValues[1].trim()
            if (tag.startsWith("kink ")) kinks.addAll(tag.removePrefix("kink ").split(',').map { it.trim() }.filter { it.isNotEmpty() })
            else tags.add(tag)
            text = text.substring(0, match.range.first)
        }
        return PlayLine(text, heat, tags, kinks)
    }

    /**
     * One of [fitting] that was not there yet; when all were, they start again, but not with the last one. Mostly one that
     * is [preferred], if there is one left. What was there is kept by [key] in the preferences, as numbers.
     */
    fun pick(prefs: SharedPreferences, key: String, fitting: List<PlayLine>, random: Random = Random, preferred: (PlayLine) -> Boolean = { false }): PlayLine? {
        if (fitting.isEmpty()) return null
        var used = prefs.getString(PREF_USED + key, null).orEmpty().split(',').filter { it.isNotEmpty() }
        var left = fitting.filter { it.id !in used }
        if (left.isEmpty()) {
            left = fitting.filter { it.id != used.last() }.ifEmpty { fitting }
            used = used - fitting.map { it.id }.toSet()
        }
        val best = left.filter(preferred)
        val line = (if (best.isNotEmpty() && random.nextInt(5) > 0) best else left).random(random)
        prefs.edit().putString(PREF_USED + key, (used + line.id).joinToString(",")).apply()
        return line
    }
}

/**
 * The people of a scene and what each is okay with: a no of anybody (a kink marked ✗, or a limit) keeps a line out, and a
 * hard kink needs a yes. [own] are the notes and limits on the cards by name, [others] those of the partners who are in it
 * but have another name than their characters.
 */
internal class PlayCast(val me: Person, val partners: List<Person>, private val focus: Int, private val own: Map<String, List<Partner>>,
                        private val others: List<Partner>, private val story: SceneStory, private val allHeats: Boolean, private val spicy: Boolean,
                        private val refused: Boolean = false) {
    val people get() = listOf(me) + partners

    /** the woman in focus, else the first one, else the user's character; null when there are only men */
    val woman: Person? get() = partners.getOrNull(focus)?.takeIf { !it.man } ?: partners.firstOrNull { !it.man } ?: me.takeIf { !it.man }

    private val answers = HashMap<Pair<String, String>, KinkAnswer>()
    private fun answer(partner: Partner, kink: String) = answers.getOrPut(partner.id to kink) { Limits.answer(partner, kink) }

    // asked for each pair of a group
    private val limits = HashMap<Pair<String, String>, Boolean>()
    private fun limited(partner: Partner, line: PlayLine) = limits.getOrPut(partner.id to line.id) { Limits.find(line.text, listOf(partner)).isNotEmpty() }

    /** how hot a line for [who] can be: as hot as all of them are, with slow burn */
    fun heat(who: List<Person>): Int {
        val most = if (allHeats) Story.MAX_HEAT else who.filter { it != me }.minOfOrNull { story.partnerHeat[it.name] ?: story.heat } ?: story.heat
        return if (spicy) most else minOf(most, PlayLines.CLEAN)
    }

    /** whether all of [who] are okay with [line] */
    fun fits(line: PlayLine, who: List<Person>): Boolean {
        if (refused || line.heat > heat(who)) return false
        val notes = who.flatMap { own[it.name].orEmpty() } + others
        return line.kinks.all { kink ->
            notes.none { answer(it, kink) == KinkAnswer.NO } && (kink !in HARD || who.filter { it != me }.all { p ->
                own[p.name].orEmpty().ifEmpty { others }.any { answer(it, kink) == KinkAnswer.YES }
            })
        } && notes.none { limited(it, line) }
    }

    companion object {
        /** the kinks nobody gets without having said yes to them */
        val HARD = setOf("face slapping", "slapping", "choking", "pain", "blood", "scat", "watersports", "cnc", "degradation", "humiliation",
            "being called a whore", "blackmail", "crying", "gags", "being collared", "free use", "filming", "breeding", "fisting", "chastity")

        fun of(context: Context, app: String?, spicy: Boolean): PlayCast {
            val state = Scenes.load(context)
            val story = Story.of(context, state.scene)
            val burn = SlowBurn.of(context, state, story)
            return of(state, story, Cards.load(context), Partners.load(context), app, burn == null || burn.lifted, spicy,
                // nothing for a scene that says someone is under 18
                AdultsOnly.sceneSaysUnderage(state.scene, Cards.load(context), story, ""))
        }

        /** who has no card is a man as the user's character, else a woman; without names it is a man and a woman */
        fun of(state: Scenes.State, story: SceneStory, cards: List<Card>, notes: List<Partner>, app: String?, allHeats: Boolean, spicy: Boolean,
               refused: Boolean = false): PlayCast {
            val scene = state.scene
            val myName = scene?.me?.trim().orEmpty()
            val me = Person(myName, SceneBuilder.manFromCards(myName, cards) ?: true)
            val partners = scene?.partners.orEmpty().filter { it.isNotBlank() }.distinct()
                .map { Person(it, SceneBuilder.manFromCards(it, cards) ?: false) }.ifEmpty { listOf(Person("", !me.man)) }
            val names = (listOf(me) + partners).map { it.name }.filter { it.isNotEmpty() }
            val own = names.associateWith { SceneOfDay.limitsOf(it, cards, notes) }
            val known = own.values.flatten().map { it.id }.toSet()
            // the partner may have another name than who she plays
            val sceneName = scene?.name?.trim().orEmpty()
            val others = notes.filter { p -> sceneName.isNotEmpty() && p.scenes.any { it.trim().equals(sceneName, true) } }
                .ifEmpty { Limits.partnersFor(notes, app, scene?.partners?.getOrNull(state.focus)) }.filter { it.id !in known }
            return PlayCast(me, partners, state.focus, own, others, story, allHeats, spicy, refused)
        }
    }
}
