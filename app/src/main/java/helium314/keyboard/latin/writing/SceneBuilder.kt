// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import kotlin.random.Random

/**
 * Makes a scene from people, a place, a situation, a mood and kinks: an opening, beats and plans, from the templates in
 * assets/writing/scene_templates.txt. Characters are adults, women and men; men are never with each other.
 */
object SceneBuilder {
    const val MIN_BEATS = 4
    const val MAX_BEATS = 6
    private const val FILE = "writing/scene_templates.txt"

    data class Person(val name: String, val man: Boolean)

    data class Mood(val label: String, val sentence: String)

    /** a situation; [me], [her] and [other] are true for a man, null for anyone (or, [other], nobody) */
    data class Template(val name: String, val me: Boolean?, val her: Boolean?, val other: Boolean?, val more: Boolean, val women: Boolean,
        val openings: List<String>, val beats: List<String>, val plans: List<Plan>)

    data class Templates(val places: List<String>, val moods: List<Mood>, val situations: List<Template>)

    /** what was made, the names are filled in */
    data class Draft(val opening: String, val beats: List<String>, val plans: List<Plan>)

    @Volatile private var templates: Templates? = null

    fun templates(context: Context): Templates = templates
        ?: parse(context.assets.open(FILE).bufferedReader().readText()).also { templates = it }

    fun parse(text: String): Templates {
        val places = mutableListOf<String>()
        val moods = mutableListOf<Mood>()
        val situations = mutableListOf<Template>()
        var list = ""
        fun change(change: (Template) -> Template) { situations.add(change(situations.removeAt(situations.lastIndex))) }
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            when {
                line.startsWith("## ") -> list = line.removePrefix("## ").trim()
                line.startsWith("#") -> Unit
                line.startsWith("@ ") -> {
                    list = "@"
                    val tags = Regex("\\[([^\\]]+)\\]").findAll(line).map { it.groupValues[1].trim() }.toSet()
                    fun man(who: String) = if ("$who man" in tags) true else if ("$who woman" in tags) false else null
                    situations.add(Template(line.removePrefix("@ ").substringBefore('[').trim(), man("me"), man("her"), man("other"),
                        "more" in tags, "women" in tags, emptyList(), emptyList(), emptyList()))
                }
                list == "place" -> places.add(line)
                list == "mood" -> moods.add(Mood(line.substringBefore('|').trim(), line.substringAfter('|', "").trim()))
                list == "@" -> {
                    val value = line.substringAfter(':').trim()
                    when (line.substringBefore(':').trim()) {
                        "open" -> change { it.copy(openings = it.openings + value) }
                        "beat" -> change { it.copy(beats = it.beats + value) }
                        "plan" -> change { it.copy(plans = it.plans + Plan(value.substringBefore('|', "").trim(), value.substringAfter('|').trim())) }
                    }
                }
            }
        }
        return Templates(places, moods, situations)
    }

    /** the partners in the order of the templates: the women first, a man is only the first one when there is no woman */
    fun ordered(partners: List<Person>): List<Person> = partners.sortedBy { it.man }

    /** the situations for these people; none when there are only men, or no partner */
    fun fitting(all: List<Template>, me: Person, partners: List<Person>): List<Template> {
        val people = ordered(partners)
        val her = people.firstOrNull() ?: return emptyList()
        if (me.man && her.man) return emptyList()
        val other = people.getOrNull(1)
        return all.filter { t ->
            (t.me == null || t.me == me.man) && (t.her == null || t.her == her.man)
                && (if (other == null) t.other == null && !t.more else t.other == other.man)
                && (people.size <= 2 || t.more) && (!t.women || people.none { it.man })
        }
    }

    /** "kitchen" → "in the kitchen", "her bed" → "in her bed", "on the couch" stays */
    fun placePhrase(place: String): String {
        val p = place.trim()
        val first = p.substringBefore(' ').lowercase()
        return when {
            p.isEmpty() -> ""
            first in PREPOSITIONS -> p
            first in ARTICLES -> "in $p"
            else -> "in the $p"
        }
    }

    private val PREPOSITIONS = setOf("in", "on", "at", "by", "under", "behind", "outside", "inside", "near", "next", "between", "over", "against", "upstairs", "downstairs", "backstage", "during", "after")
    private val ARTICLES = setOf("the", "a", "an", "her", "his", "your", "my", "our", "their", "mom's")

    fun scene(name: String, me: Person, partners: List<Person>) =
        Scene(name, me.name.trim(), ordered(partners).map { it.name.trim() }.filter { it.isNotEmpty() }.distinct().take(Scene.MAX_PARTNERS))

    fun make(template: Template, me: Person, partners: List<Person>, place: String, mood: Mood?, kinks: List<String>, random: Random): Draft {
        val scene = scene("", me, partners)
        val where = placePhrase(place).ifEmpty { "at home" }
        fun fill(text: String) = Scenes.fill(text.replace("{place}", where), scene, 0)
        // some beats are left out, the order stays
        val count = minOf(template.beats.size, MIN_BEATS + random.nextInt(MAX_BEATS - MIN_BEATS + 1) - if (kinks.isEmpty()) 0 else 1)
            .coerceAtLeast(minOf(MIN_BEATS, template.beats.size))
        val picked = template.beats.indices.shuffled(random).take(count).sorted().map { fill(template.beats[it]) }.toMutableList()
        // the kinks when things are going, before the end
        if (kinks.isNotEmpty()) picked.add(picked.size - 1, "now it's about: " + kinks.joinToString(", "))
        val opening = fill(template.openings.random(random)) + mood?.sentence?.takeIf { it.isNotEmpty() }?.let { " *$it*" }.orEmpty()
        return Draft(opening, picked.take(MAX_BEATS), template.plans.map { Plan(it.time, fill(it.text)) })
    }

    /** the story of a new scene: the opening happened, the beats and the plans are to come, all are in the place */
    fun story(scene: Scene, draft: Draft, place: String) = SceneStory(
        recap = listOf(draft.opening.trim()).filter { it.isNotEmpty() },
        places = placePhrase(place).takeIf { it.isNotEmpty() }
            ?.let { where -> (listOf(scene.me) + scene.partners).filter { it.isNotBlank() }.associateWith { where } }.orEmpty(),
        timeline = draft.beats.map { Plan("", it) } + draft.plans,
    )

    /** kinks of the character maker for these people, without what isn't one (limits like "safeword always") */
    fun kinks(fields: List<CharacterMaker.Field>, people: List<Person>): List<String> {
        val gender = when { people.all { !it.man } -> "Female"; else -> null }
        return fields.filter { "kink" in it.tags && CharacterMaker.shows(it, gender) }.flatMap { CharacterMaker.options(it, gender) }.distinct()
    }

    /** "Friday | rent is due" lines, a line without a time is only the plan */
    fun plansText(plans: List<Plan>) = plans.joinToString("\n") { if (it.time.isBlank()) it.text else "${it.time} | ${it.text}" }

    fun parsePlans(text: String): List<Plan> = text.lines().filter { it.isNotBlank() }
        .map { Plan(it.substringBefore('|', "").trim(), it.substringAfter('|').trim()) }.filter { it.text.isNotEmpty() }

    /** the gender of the character card with this [name]: true for a man, null when there is no such card (or no gender) */
    fun manFromCards(name: String, cards: List<Card>): Boolean? = cards
        .firstOrNull { it.kind == CardKind.CHARACTER && it.title.trim().equals(name.trim(), true) }
        ?.fields?.get(CharacterMaker.GENDER)?.trim()?.lowercase()?.let {
            when (it) { "male", "man" -> true; "female", "woman" -> false; else -> null }
        }
}
