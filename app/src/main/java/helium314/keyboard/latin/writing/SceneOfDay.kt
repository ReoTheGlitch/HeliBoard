// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.Intent
import android.widget.LinearLayout
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import java.util.Calendar
import kotlin.math.pow
import kotlin.random.Random

/**
 * One idea for a scene each day, made by the [SceneBuilder] from the user's own characters, their kinks and what the
 * partners like. It is the same the whole day; nothing is saved before the user does it in the scene builder.
 */
object SceneOfDay {
    const val PREF = "writing_scene_of_day"
    /** "day:n", how often another idea was asked for on that day */
    private const val PREF_AGAIN = "writing_scene_of_day_again"
    private const val MAX_KINKS = 2

    /** [men] are the names of the men in it */
    data class Idea(val name: String, val me: String, val partners: List<String>, val men: Set<String>, val place: String,
        val mood: SceneBuilder.Mood, val kinks: List<String>, val draft: SceneBuilder.Draft)

    fun today(now: Calendar = Calendar.getInstance()): Int = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)

    private fun again(context: Context, day: Int): Int =
        context.prefs().getString(PREF_AGAIN, null)?.split(':')?.takeIf { it.first() == day.toString() }?.getOrNull(1)?.toIntOrNull() ?: 0

    /** another idea for the rest of the day */
    fun another(context: Context, day: Int = today()) =
        context.prefs().edit().putString(PREF_AGAIN, "$day:${again(context, day) + 1}").apply()

    fun of(context: Context, day: Int = today()): Idea? {
        val prefs = context.prefs()
        if (!prefs.getBoolean(PREF, true) || WritingLock.isLocked(prefs) || WritingLock.isPanic(prefs)) return null
        val fields = runCatching { CharacterMaker.fields(context) }.getOrDefault(emptyList())
        return make(SceneBuilder.templates(context), Cards.load(context), Scenes.load(context), Partners.load(context),
            fields.filter { "kink" in it.tags }.map { it.key }, Random(day * 100L + again(context, day)))
    }

    /** null when there is no woman to write with, or nothing fits the limits */
    fun make(templates: SceneBuilder.Templates, cards: List<Card>, scenes: Scenes.State, notes: List<Partner>,
             kinkKeys: List<String>, random: Random): Idea? {
        // a character without an age, or not an adult, is never picked
        val characters = cards.filter { it.kind == CardKind.CHARACTER && it.title.isNotBlank() && ',' !in it.title
            && CharacterMaker.adultAge(it.fields[CharacterMaker.AGE]) != null }
            .sortedBy { it.id } // not by the last use, that would change the idea
        fun names(man: Boolean) = characters.filter { SceneBuilder.manFromCards(it.title, listOf(it)) == man }.map { it.title.trim() }
        // each name has its own number: the choice stays when the scenes, their order or the user's character change
        val seed = random.nextLong()
        fun pick(names: List<String>) = names.maxByOrNull { Random(seed + it.lowercase().hashCode()).nextLong() }
        val me = scenes.scene?.me?.trim().orEmpty().ifEmpty { pick(names(true)).orEmpty() }
        val iAmMan = SceneBuilder.manFromCards(me, cards) ?: true
        // those of the scenes that have no card are women, as in the scene builder
        val inScenes = scenes.scenes.flatMap { it.partners }.map { it.trim() }
            .filter { it.isNotEmpty() && ',' !in it && AiIdeas.cardsOf(it, cards).isEmpty() }
        val women = (names(false) + inScenes).distinctBy { it.lowercase() }
            .filter { !Names.isSame(it, me) && !CharacterMaker.saysUnderage(it) }
        val her = pick(women) ?: return null
        val otherWoman = pick(women.filter { !Names.isSame(it, her) })
        val otherMan = pick(names(true).filter { !Names.isSame(it, me) && !Names.isSame(it, her) })
        val dice = random.nextInt(10)
        val people = listOf(SceneBuilder.Person(her, false)) + listOfNotNull(when {
            dice < 3 && otherWoman != null -> SceneBuilder.Person(otherWoman, false)
            dice in 3..4 && otherMan != null -> SceneBuilder.Person(otherMan, true)
            else -> null
        })
        val limits = people.flatMap { limitsOf(it.name, cards, notes) }
        val roles = roles(HerVoice.card(her, cards)?.let { c -> ROLE_KEYS.joinToString("\n") { c.fields[it].orEmpty() } }.orEmpty())
        val template = SceneBuilder.fitting(templates.situations, SceneBuilder.Person(me, iAmMan), people)
            .map { t -> t to weight(roles(t.name + "\n" + t.openings.joinToString("\n")), roles) }.filter { it.second > 0 }
            .sortedByDescending { (_, weight) -> random.nextDouble().pow(1.0 / weight) }
            // looked at one after the other, the limits are many patterns
            .firstOrNull { (t, _) -> Limits.find((listOf(t.name) + t.openings + t.beats).joinToString("\n"), limits).isEmpty() }
            ?.first ?: return null
        val place = templates.places.randomOrNull(random).orEmpty()
        val mood = templates.moods.randomOrNull(random) ?: SceneBuilder.Mood("", "")
        val liked = people.filter { !it.man }.flatMap { p ->
            AiIdeas.cardsOf(p.name, cards).flatMap { card -> kinkKeys.flatMap { HerVoice.items(card, it) } } +
                Names.matching(p.name, notes) { listOf(it.name) }.flatMap { it.kinksWith(KinkAnswer.YES) }
        }.distinctBy { it.lowercase() }.filter { ',' !in it && !CharacterMaker.saysUnderage(it) }
        val kinks = Limits.allowed(liked, limits).shuffled(random).take(MAX_KINKS)
        val draft = SceneBuilder.make(template, SceneBuilder.Person(me, iAmMan), people, place, mood, kinks, random)
        return Idea(template.name, me, people.map { it.name }, people.filter { it.man }.map { it.name }.toSet() + if (iAmMan) setOf(me) else emptySet(),
            place, mood, kinks, draft)
    }

    /** the notes about the partner, and the limits on the character's card */
    internal fun limitsOf(name: String, cards: List<Card>, notes: List<Partner>): List<Partner> =
        Names.matching(name, notes) { listOf(it.name) } + AiIdeas.cardsOf(name, cards).filter { !it.fields["limits"].isNullOrBlank() }
            .map { Partner(id = "card:" + it.id, name = it.title, limits = it.fields["limits"].orEmpty()) }

    private val ROLE_KEYS = listOf("relationship", "archetype", "occupation", "financial")
    private val FAMILY = mapOf("mom" to "(?<!'s )(?:mom|mother|mommy)", "stepmom" to "step-?(?:mom|mother)", "sister" to "(?<!'s )(?:step-?|half-)?sister", "aunt" to "aunt")
    private val ROLES = (FAMILY + mapOf("neighbor" to "neighbou?r|next door", "boss" to "boss|manager|secretary", "paid" to "clients?|escort|paid|pays?|rent|broke",
        "wife" to "wife|hotwife|husband", "date" to "date|girlfriend|crush|online match")).mapValues { Regex("\\b(?:${it.value})\\b", RegexOption.IGNORE_CASE) }

    private fun roles(text: String) = ROLES.filterValues { it.containsMatchIn(text) }.keys

    /** a mom gets the scenes of moms more often; who is something else (or nobody said what) isn't made the user's family */
    private fun weight(situation: Set<String>, her: Set<String>): Int {
        val family = situation intersect FAMILY.keys
        return when {
            family.isNotEmpty() && (family intersect her).isEmpty() -> 0
            (situation intersect her).isNotEmpty() -> 4
            else -> 1
        }
    }
}

/** the name of the idea, null when there is none */
internal fun WritingToolsView.sceneOfDaySummary(): String? = if (spicyAllowed()) SceneOfDay.of(context)?.let { "🎬 " + it.name } else null

/** the idea of the day in the story tab: a tap opens it in the scene builder, 🎲 gives another one */
internal fun WritingToolsView.addSceneOfDay() {
    if (!spicyAllowed()) return
    val idea = SceneOfDay.of(context) ?: return
    heading(R.string.writing_day_scene)
    val flow = FlowLayout(context)
    val label = listOf("🎬 " + idea.name, idea.partners.joinToString(" + "), idea.place, idea.mood.label, idea.kinks.joinToString(", "))
    flow.addView(chip(label.filter { it.isNotBlank() }.joinToString(" · "), false, wrap = true) {
        context.startActivity(Intent(context, SceneBuildActivity::class.java).putExtra(SceneBuildActivity.EXTRA_IDEA, SceneBuildActivity.state(idea))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }, flowParams())
    flow.addView(chip("🎲", false) { SceneOfDay.another(context); showTab(tab) }
        .apply { contentDescription = context.getString(R.string.writing_day_scene_another) }, flowParams())
    content.addView(flow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
}
