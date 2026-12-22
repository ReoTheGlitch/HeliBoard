// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.random.Random

enum class CardKind(val icon: String) { CHARACTER("👤"), BIBLE("📖"), SNIPPET("✂") }

/**
 * A card to paste: a character, a story bible or any snippet. [fields] keep the character maker's and the story bible's
 * fields for editing again, [cast] the ids of the characters of a story bible, [trigger] a short word for snippets.
 * [pinned] cards are shown first, [tags] group them in the cards tab, [lastUsed] is when it was last pasted (0: never).
 */
data class Card(
    val id: String = UUID.randomUUID().toString(),
    val kind: CardKind,
    val title: String,
    val text: String = "",
    val fields: Map<String, String> = emptyMap(),
    val cast: List<String> = emptyList(),
    val trigger: String = "",
    val updated: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
    val tags: List<String> = emptyList(),
    val lastUsed: Long = 0,
)

/** how the cards tab orders the cards */
enum class CardSort { NAME, RECENT }

/** the cards, saved in files/writing/cards.json; only the user removes them */
object Cards {
    private const val FILE = "cards.json"
    private val cache = FileCache<List<Card>>()

    // the folder is made when a file is written
    private fun file(context: Context) = File(File(context.filesDir, "writing"), FILE)

    /** read again only when the file changed */
    fun load(context: Context): List<Card> = file(context).let { f -> cache.get(f) { read(f) } }

    private fun read(f: File): List<Card> {
        if (!f.isFile) return emptyList()
        return try {
            val array = JSONArray(f.readText())
            val cards = (0 until array.length()).mapNotNull { i -> runCatching { fromJson(array.getJSONObject(i)) }.getOrNull() }
            if (cards.size < array.length()) WritingFiles.keepBroken(f)
            cards
        } catch (e: Exception) {
            WritingFiles.keepBroken(f) // a copy stays, the next save would replace the file
            emptyList()
        }
    }

    fun get(context: Context, id: String) = load(context).firstOrNull { it.id == id }

    /** adds or replaces the card with the same id */
    fun save(context: Context, card: Card) {
        val cards = load(context).toMutableList()
        val i = cards.indexOfFirst { it.id == card.id }
        if (i >= 0) cards[i] = card else cards.add(card)
        write(context, cards)
    }

    /** adds new cards, in one write */
    fun addAll(context: Context, new: List<Card>) {
        if (new.isNotEmpty()) write(context, load(context) + new)
    }

    fun remove(context: Context, id: String) = write(context, load(context).filter { it.id != id })

    /** removes a story bible, and its chapters and subplots too ([withParts]) or they stay as stories of their own */
    fun removeBible(context: Context, id: String, withParts: Boolean) {
        fun isPartOfIt(card: Card) = card.kind == CardKind.BIBLE && card.fields[BibleMaker.PARENT] == id
        val rest = load(context).filter { it.id != id && !(withParts && isPartOfIt(it)) }
        write(context, rest.map { if (isPartOfIt(it)) it.copy(fields = it.fields - BibleMaker.PARENT - BibleMaker.ORDER) else it })
    }

    /** remembers that the card was pasted now, for sorting by recent use */
    fun markUsed(context: Context, id: String, time: Long = System.currentTimeMillis()) {
        get(context, id)?.let { save(context, it.copy(lastUsed = time)) }
    }

    fun setPinned(context: Context, id: String, pinned: Boolean) {
        get(context, id)?.let { save(context, it.copy(pinned = pinned)) }
    }

    /** a copy to start a new card from (without the short word, it would expand twice), and saves it */
    fun duplicate(context: Context, card: Card, title: String): Card {
        // the name of a character is also in its fields and its text
        val named = if (card.kind != CardKind.CHARACTER || card.fields.isEmpty()) card
            else (card.fields + (CharacterMaker.NAME to title)).let { fields ->
                card.copy(fields = fields, text = CharacterMaker.render(fields, CharacterMaker.fields(context), CharacterMaker.format(fields)))
            }
        val copy = named.copy(id = UUID.randomUUID().toString(), title = title, trigger = "", pinned = false, lastUsed = 0,
            updated = System.currentTimeMillis())
        save(context, copy)
        return copy
    }

    /** "Sara's story, group chat , ,sara's story" -> the tags, each once */
    fun parseTags(text: String): List<String> =
        text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /** the tags of all cards, each once, by name */
    fun allTags(cards: List<Card>): List<String> =
        cards.flatMap { it.tags }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    /** the letter a card is found under: the first letter or digit of its title, else "#" */
    fun letter(card: Card): String = card.title.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"

    /**
     * The cards to show: only those with [tag] and starting with [letter] (null: all), the pinned ones first, then by
     * name or by the last paste (never pasted ones last, by name).
     */
    fun arrange(cards: List<Card>, sort: CardSort, tag: String? = null, letter: String? = null): List<Card> {
        val byName = compareBy<Card> { it.title.lowercase() }
        val order = when (sort) {
            CardSort.NAME -> byName
            CardSort.RECENT -> compareByDescending<Card> { it.lastUsed }.then(byName)
        }
        val sorted = cards.filter { card -> (tag == null || card.tags.any { it.equals(tag, true) }) && (letter == null || letter(card) == letter) }
            .sortedWith(compareByDescending<Card> { it.pinned }.then(order))
        // chapters and subplots come right after their story, in their order
        val parts = sorted.filter { BibleMaker.isPart(it) }.groupBy { it.fields[BibleMaker.PARENT] }
        val shownIds = sorted.mapTo(HashSet()) { it.id }
        return sorted.filter { !BibleMaker.isPart(it) }.flatMap { card ->
            listOf(card) + parts[card.id].orEmpty().sortedWith(BibleMaker.inOrder)
        } + sorted.filter { BibleMaker.isPart(it) && it.fields[BibleMaker.PARENT] !in shownIds }
    }

    private fun write(context: Context, cards: List<Card>) {
        WritingFiles.save(context, file(context), JSONArray(cards.map { toJson(it) }).toString(1))
    }

    /** the text to paste; a story bible brings the text of its characters and its open chapters and subplots */
    fun pasteText(card: Card, all: List<Card>): String = BibleMaker.withParts(castText(card, all), card, all)

    private fun castText(card: Card, all: List<Card>): String {
        if (card.kind != CardKind.BIBLE || card.cast.isEmpty()) return card.text
        val characters = card.cast.mapNotNull { id -> all.firstOrNull { it.id == id } }
        if (characters.isEmpty()) return card.text
        return card.text.trimEnd() + "\n\nCharacters:\n" + characters.joinToString("\n\n") { it.text.trim() }
    }

    private fun toJson(card: Card) = JSONObject()
        .put("id", card.id)
        .put("kind", card.kind.name)
        .put("title", card.title)
        .put("text", card.text)
        .put("fields", JSONObject(card.fields))
        .put("cast", JSONArray(card.cast))
        .put("trigger", card.trigger)
        .put("updated", card.updated)
        .put("pinned", card.pinned)
        .put("tags", JSONArray(card.tags))
        .put("lastUsed", card.lastUsed)

    private fun fromJson(o: JSONObject): Card? {
        val kind = CardKind.entries.firstOrNull { it.name == o.optString("kind") } ?: return null
        val fields = o.optJSONObject("fields")?.let { f -> f.keys().asSequence().associateWith { f.getString(it) } } ?: emptyMap()
        val cast = o.optJSONArray("cast")?.let { c -> (0 until c.length()).map { c.getString(it) } } ?: emptyList()
        val tags = o.optJSONArray("tags")?.let { t -> (0 until t.length()).map { t.getString(it) } } ?: emptyList()
        return Card(o.getString("id"), kind, o.optString("title"), o.optString("text"), fields, cast, o.optString("trigger"), o.optLong("updated"),
            o.optBoolean("pinned"), tags, o.optLong("lastUsed"))
    }
}

/** makes the text of a character from the fields of the maker */
object CharacterMaker {
    enum class Format(val label: String) { LIST("List"), PROSE("Prose"), WPP("W++"), PLIST("PList") }

    /** a quick option; [gender] shows it only for female or male characters */
    data class Option(val text: String, val gender: String? = null)

    /**
     * A field of the maker; [gender] shows it only for female or male characters, [look] puts it in the looks, [section] is
     * the foldable part of the form. [tags]: "one" (a single choice), "is" (a look said as "she is …"), "wear", "kink",
     * "adult" (relationships said as adults). [say] is the sentence of the prose ("she is %"), [join] the noun that the
     * looks of a group share ("hair"), [joinOrder] their order before it, [also] words that make an option a look of its own.
     */
    data class Field(
        val key: String,
        val label: String,
        val options: List<Option>,
        val gender: String?,
        val look: Boolean,
        val section: String = "",
        val tags: Set<String> = emptySet(),
        val say: String? = null,
        val join: String? = null,
        val joinOrder: Int = 0,
        val also: Set<String> = emptySet(),
    )

    /** a starter: fills these fields */
    data class Preset(val name: String, val values: Map<String, String>)

    const val NAME = "name"
    const val GENDER = "gender"
    const val AGE = "age"
    const val NOTES = "notes"
    const val FORMAT = "format"
    const val MIN_AGE = 18
    const val MAX_RANDOM_AGE = 50

    private const val FILE = "writing/character_options.txt"

    @Volatile private var fields: List<Field>? = null

    /** the fields with their thousands of options are read once */
    fun fields(context: Context): List<Field> = fields ?: parse(asset(context)).also { fields = it }

    fun presets(context: Context): List<Preset> = parsePresets(asset(context))

    /** ready-made characters to copy into the cards */
    fun roster(context: Context): List<Preset> =
        parsePresets(context.assets.open("writing/character_roster.txt").bufferedReader().readText())

    private fun asset(context: Context) = context.assets.open(FILE).bufferedReader().readText()

    private fun tags(header: String) = Regex("\\[([^\\]]+)\\]").findAll(header).map { it.groupValues[1].trim() }.toList()

    private fun untagged(text: String) = text.replace(Regex("\\[[^\\]]*\\]"), "").trim()

    fun parse(text: String): List<Field> {
        val fields = mutableListOf<Field>()
        var section = ""
        var field: Field? = null
        val options = mutableListOf<Option>()
        fun done() {
            field?.let { fields.add(it.copy(options = options.toList())) }
            field = null
            options.clear()
        }
        text.lines().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("### ") -> { done(); section = line.removePrefix("### ").trim() }
                line.startsWith("## ") -> {
                    done()
                    val header = line.removePrefix("## ")
                    val key = header.substringBefore(':').trim()
                    val label = header.substringAfter(':', key)
                    val tags = tags(label)
                    fun value(name: String) = tags.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.trim()
                    val join = value("join")
                    field = Field(
                        key, untagged(label), emptyList(),
                        gender = tags.firstOrNull { it == "female" || it == "male" },
                        look = "look" in tags,
                        section = section,
                        tags = tags.filter { '=' !in it }.toSet(),
                        say = value("say"),
                        join = join?.substringBefore(' '),
                        joinOrder = join?.substringAfter(' ', "")?.toIntOrNull() ?: 0,
                        also = value("also")?.split(' ')?.filter { it.isNotEmpty() }?.toSet().orEmpty(),
                    )
                }
                line.startsWith("@ ") -> done()
                line.isEmpty() || line.startsWith("#") -> Unit
                field != null -> {
                    val gender = tags(line).firstOrNull { it == "female" || it == "male" }
                    options.add(Option(untagged(line), gender))
                }
            }
        }
        done()
        return fields
    }

    /** "@ Name" starts a preset, then "key: value" lines */
    fun parsePresets(text: String): List<Preset> {
        val presets = mutableListOf<Preset>()
        var name: String? = null
        val values = linkedMapOf<String, String>()
        fun done() {
            name?.let { presets.add(Preset(it, values.toMap())) }
            name = null
            values.clear()
        }
        text.lines().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("@ ") -> { done(); name = line.removePrefix("@ ").trim() }
                line.startsWith("#") -> done()
                name != null && ':' in line -> values[line.substringBefore(':').trim()] = line.substringAfter(':').trim()
            }
        }
        done()
        return presets
    }

    /** the age if it's a number of an adult, else null: no younger characters */
    fun adultAge(text: String?): Int? = text?.trim()?.toIntOrNull()?.takeIf { it >= MIN_AGE }

    /** whether [text] says that someone is under 18, see [AgeCheck] */
    fun saysUnderage(text: String): Boolean = AgeCheck.saysUnderage(text)

    /** the format kept in the fields of a character */
    fun format(values: Map<String, String>): Format = format(values[FORMAT]) ?: Format.LIST

    /** the format by its name or label, null if it is none */
    fun format(text: String?): Format? =
        Format.entries.firstOrNull { it.name.equals(text?.trim(), true) || it.label.equals(text?.trim(), true) }

    private val MEN = setOf("male", "man")
    private val WOMEN = setOf("female", "woman")

    /** a female sees the female things, a male the male ones; no gender (or one of old cards) sees all */
    fun fits(tag: String?, gender: String?): Boolean {
        val g = gender?.trim()?.lowercase().orEmpty()
        return when (tag) {
            "female" -> g !in MEN
            "male" -> g !in WOMEN
            else -> true
        }
    }

    /** whether the field is shown for the gender of the character */
    fun shows(field: Field, gender: String?) = fits(field.gender, gender)

    /** the quick options of the field for the gender */
    fun options(field: Field, gender: String?) = field.options.filter { fits(it.gender, gender) }.map { it.text }

    /** some options of the field picked at random, for the gender */
    fun randomValue(field: Field, gender: String?, random: Random): String {
        val options = options(field, gender)
        if (options.isEmpty()) return ""
        val count = if ("one" in field.tags || field.look || "wear" in field.tags) 1 else 1 + random.nextInt(2)
        return options.shuffled(random).take(count).joinToString(", ")
    }

    /** fills the empty fields at random: female if no gender, an adult age, one outfit, a few kinks */
    fun randomCharacter(fields: List<Field>, values: Map<String, String>, random: Random): Map<String, String> {
        val result = values.toMutableMap()
        if (result[GENDER].isNullOrBlank()) result[GENDER] = "Female"
        if (adultAge(result[AGE]) == null) result[AGE] = (MIN_AGE + random.nextInt(MAX_RANDOM_AGE - MIN_AGE + 1)).toString()
        val gender = result[GENDER]
        val shown = fields.filter { shows(it, gender) && it.options.isNotEmpty() && it.key != GENDER && it.key != AGE }
        fun empty(key: String) = result[key].isNullOrBlank()
        // clothes: an outfit, a dress or a top with bottoms, then underwear and shoes
        val wear = shown.filter { "wear" in it.tags }
        if (wear.all { empty(it.key) }) {
            val keys = listOf(listOf("outfit"), listOf("dresses"), listOf("tops", "bottoms")).filter { k ->
                k.all { key -> wear.any { it.key == key && options(it, gender).isNotEmpty() } }
            }.let { if (it.isEmpty()) emptyList() else it[random.nextInt(it.size)] } + listOf("underwear", "shoes")
            wear.filter { it.key in keys }.forEach { result[it.key] = randomValue(it, gender, random) }
        }
        // kinks: two or three of the groups
        val kinks = shown.filter { "kink" in it.tags }
        if (kinks.all { empty(it.key) }) kinks.shuffled(random).take(2 + random.nextInt(2)).forEach { result[it.key] = randomValue(it, gender, random) }
        shown.filter { "wear" !in it.tags && "kink" !in it.tags && it.key != "limits" && empty(it.key) }
            .forEach { result[it.key] = randomValue(it, gender, random) }
        return result.filterValues { it.isNotEmpty() }
    }

    /** a look as said in a list and in prose ([sentence]: "she is …" instead of "with …") */
    private data class Look(val text: String, val prose: String, val sentence: Boolean = false)

    fun render(values: Map<String, String>, fields: List<Field>, format: Format): String {
        val v = { key: String -> values[key]?.trim().orEmpty() }
        val name = v(NAME).ifEmpty { "Character" }
        val gender = v(GENDER)
        val age = adultAge(v(AGE))
        val shown = fields.filter { it.key != GENDER && it.key != AGE && shows(it, gender) && v(it.key).isNotEmpty() }
        val value = { f: Field -> items(f, v(f.key)).joinToString(", ") }
        val looks = shown.filter { it.look }
        val others = shown.filter { !it.look }
        val lookList = looks(looks, v)
        val notes = v(NOTES)
        val text = when (format) {
            Format.LIST -> buildString {
                append(name).append(" — ")
                append((listOf(gender, age?.toString().orEmpty()) + lookList.map { it.text }).filter { it.isNotEmpty() }.joinToString(", "))
                others.forEach { append("\n").append(it.label).append(": ").append(value(it)) }
            }
            Format.PROSE -> prose(name, gender, age, lookList, others.map { it to items(it, v(it.key)) })
            Format.WPP -> buildString {
                append("[character(\"").append(name).append("\")\n{\n")
                if (gender.isNotEmpty()) append("Gender(\"").append(gender).append("\")\n")
                age?.let { append("Age(\"").append(it).append("\")\n") }
                shown.forEach { field ->
                    append(wppKey(field.label)).append("(").append(items(field, v(field.key)).joinToString(" + ") { "\"$it\"" }).append(")\n")
                }
                append("}]")
            }
            Format.PLIST -> buildString {
                append("[").append(name).append(": ")
                append((listOf(gender.lowercase(), age?.toString().orEmpty()) + lookList.map { it.text }).filter { it.isNotEmpty() }.joinToString(", "))
                others.forEach { append("; ").append(it.label).append(": ").append(value(it)) }
                append("]")
            }
        }
        return if (notes.isEmpty()) text else "$text\n$notes"
    }

    private fun items(value: String) = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** the items of a field; relatives that could be read as young are said as adults */
    private fun items(field: Field, value: String) = items(value).map { item ->
        if ("adult" in field.tags && item.lowercase() in YOUNG_RELATIVES) "adult $item" else item
    }

    private val YOUNG_RELATIVES = setOf("son", "daughter", "niece", "nephew", "stepson", "stepdaughter", "step-son", "step-daughter",
        "cousin", "little sister", "little brother", "younger sister", "younger brother")

    // an option that starts like this goes after the noun: "hair in a ponytail", "a cock bigger than yours"
    private val AFTER = listOf("in ", "with ", "pulled ", "slicked ", "tied ", "worn ", "swept ", "leaking ", "dripping ")

    /** the looks; the fields of a group make one look ("long wavy copper hair in a ponytail") */
    private fun looks(fields: List<Field>, v: (String) -> String): List<Look> {
        val looks = mutableListOf<Look>()
        val joined = mutableSetOf<String>()
        fields.forEach { field ->
            val join = field.join
            when {
                join != null -> if (joined.add(join)) looks.addAll(joinLooks(join, fields.filter { it.join == join }.sortedBy { it.joinOrder }, v))
                "is" in field.tags -> items(v(field.key)).forEach { looks.add(Look(it, it, sentence = true)) }
                else -> items(v(field.key)).forEach { looks.add(Look(it, withArticle(it))) }
            }
        }
        return looks
    }

    private fun joinLooks(noun: String, group: List<Field>, v: (String) -> String): List<Look> {
        val before = mutableListOf<String>()
        val measures = mutableListOf<String>()
        val after = mutableListOf<String>()
        val alone = mutableListOf<Look>()
        val nouns = group.flatMap { it.also } + noun
        group.forEach { field ->
            items(v(field.key)).forEach { item ->
                val lower = item.lowercase()
                val words = lower.split(' ', '-', '/', '(', ')').filter { it.isNotEmpty() }
                when {
                    AFTER.any { lower.startsWith(it) } || " than " in lower -> after.add(item)
                    words.any { it in nouns } -> alone.add(Look(item, withArticle(item)))
                    item.any { it.isDigit() } || lower.endsWith("-cup") -> measures.add(item)
                    else -> before.add(item)
                }
            }
        }
        if (before.isEmpty() && measures.isEmpty() && after.isEmpty()) return alone
        val text = (before + measures + noun + after).joinToString(" ")
        val plain = noun in MASS || noun.endsWith("s") && !noun.endsWith("ss")
        return listOf(Look(text, if (plain) text else article(text) + " " + text)) + alone
    }

    private fun wppKey(label: String) = label.split(' ', '/', ',').filter { it.isNotEmpty() && it != "and" && it != "to" }
        .joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }

    private fun prose(name: String, gender: String, age: Int?, looks: List<Look>, others: List<Pair<Field, List<String>>>): String {
        val g = gender.lowercase()
        val (she, her, noun) = when {
            g == "male" || g == "man" -> Triple("He", "His", "man")
            g.isEmpty() || g == "female" || g == "woman" -> Triple("She", "Her", "woman")
            g == "trans woman" -> Triple("She", "Her", "trans woman")
            g == "futa" -> Triple("She", "Her", "futa")
            else -> Triple("They", "Their", "person")
        }
        val sb = StringBuilder(name).append(" is ")
        sb.append(if (age != null) article(age.toString()) + " $age-year-old $noun" else article(noun) + " " + noun)
        val with = looks.filter { !it.sentence }
        if (with.isNotEmpty()) sb.append(" with ").append(join(with.map { it.prose }))
        sb.append('.')
        looks.filter { it.sentence }.takeIf { it.isNotEmpty() }?.let { sb.append(" ").append(say("she is %", she, her, it.map { l -> l.text })) }
        others.filter { "wear" in it.first.tags }.flatMap { it.second }.takeIf { it.isNotEmpty() }
            ?.let { sb.append(" ").append(say("she is wearing %a", she, her, it)) }
        others.filter { "kink" in it.first.tags }.flatMap { it.second }.takeIf { it.isNotEmpty() }
            ?.let { sb.append(" ").append(say("her kinks: %", she, her, it)) }
        others.filter { "wear" !in it.first.tags && "kink" !in it.first.tags }.forEach { (field, items) ->
            val text = when {
                field.say != null -> say(field.say, she, her, items)
                field.options.isEmpty() -> items.joinToString(", ").removeSuffix(".") + "."
                else -> field.label + ": " + join(items) + "."
            }
            sb.append(" ").append(text)
        }
        return sb.toString()
    }

    /** "she is %" with the pronoun of the character; "%a" puts articles before the items */
    private fun say(pattern: String, she: String, her: String, items: List<String>): String {
        var text = pattern.trim()
        if (she == "They") text = text.replace("she is", "they are").replace("she likes", "they like").replace("she wants", "they want")
            .replace("she works", "they work").replace("she lives", "they live")
        text = text.split(' ').joinToString(" ") { word ->
            when (word) {
                "she", "they" -> she.lowercase()
                "her" -> her.lowercase()
                else -> word
            }
        }
        // one of them: an item can have a % too ("100% wife")
        text = if ("%a" in text) text.replace("%a", join(items.map { withArticle(it) })) else text.replace("%", join(items))
        return text.replaceFirstChar(Char::uppercaseChar).removeSuffix(".") + "."
    }

    private fun join(items: List<String>) = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }

    private val MASS = setOf("hair", "skin", "lingerie", "clothes", "heterochromia", "stubble", "makeup", "eyeliner", "lipstick",
        "mascara", "blush", "glitter", "eyeshadow", "gloss", "fuzz", "jewelry", "underwear", "sleepwear", "swimwear", "nothing",
        "hair", "beard", "scruff", "money")
    private val PLURAL = setOf("glasses", "abs")
    private val NO_ARTICLE = setOf("a", "an", "the", "no", "always", "gets", "cut", "uncut", "shaved", "trimmed", "nothing", "lots",
        "her", "his", "your", "barely", "only", "just", "bare", "two", "three", "matching")

    /** "big ass" -> "a big ass", "thick thighs" and "long hair" stay */
    private fun withArticle(phrase: String): String {
        val last = phrase.substringAfterLast(' ').lowercase()
        val first = phrase.substringBefore(' ').lowercase()
        val plural = last in PLURAL || last.endsWith("s") && !last.endsWith("ss")
        return if (first in NO_ARTICLE || phrase.any { it.isDigit() || it == '(' } || " and " in phrase || last in MASS || plural) phrase
            else article(phrase) + " " + phrase
    }

    private fun article(word: String) = word.lowercase().let { w ->
        when {
            w.firstOrNull()?.isDigit() == true -> if (w.startsWith("8") || w.startsWith("11") || w.startsWith("18")) "an" else "a"
            w.startsWith("one") || w.startsWith("eu") || w.startsWith("uni") || w.startsWith("use") -> "a"
            w.isNotEmpty() && w[0] in "aeiou" || w.startsWith("hour") || w.startsWith("honest") -> "an"
            else -> "a"
        }
    }
}
