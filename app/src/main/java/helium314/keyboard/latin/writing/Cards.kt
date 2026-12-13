// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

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

    /** remembers that the card was pasted now, for sorting by recent use */
    fun markUsed(context: Context, id: String, time: Long = System.currentTimeMillis()) {
        get(context, id)?.let { save(context, it.copy(lastUsed = time)) }
    }

    fun setPinned(context: Context, id: String, pinned: Boolean) {
        get(context, id)?.let { save(context, it.copy(pinned = pinned)) }
    }

    /** a copy to start a new card from (without the short word, it would expand twice), and saves it */
    fun duplicate(context: Context, card: Card, title: String): Card {
        val copy = card.copy(id = UUID.randomUUID().toString(), title = title, trigger = "", pinned = false, lastUsed = 0,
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
        return cards.filter { card -> (tag == null || card.tags.any { it.equals(tag, true) }) && (letter == null || letter(card) == letter) }
            .sortedWith(compareByDescending<Card> { it.pinned }.then(order))
    }

    private fun write(context: Context, cards: List<Card>) {
        WritingFiles.write(file(context), JSONArray(cards.map { toJson(it) }).toString(1))
    }

    /** the text to paste; a story bible brings the text of its characters */
    fun pasteText(card: Card, all: List<Card>): String {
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

    /** a field of the maker; [gender] shows it only for female or male characters, [look] puts it in the looks */
    data class Field(val key: String, val label: String, val options: List<String>, val gender: String?, val look: Boolean)

    const val NAME = "name"
    const val GENDER = "gender"
    const val AGE = "age"
    const val NOTES = "notes"
    const val FORMAT = "format"
    const val MIN_AGE = 18

    fun fields(context: Context): List<Field> =
        parse(context.assets.open("writing/character_options.txt").bufferedReader().readText())

    fun parse(text: String): List<Field> {
        val fields = mutableListOf<Field>()
        text.split(Regex("(?m)^(?=## )")).filter { it.startsWith("## ") }.forEach { part ->
            val lines = part.lines()
            val header = lines.first().removePrefix("## ")
            val key = header.substringBefore(':').trim()
            var label = header.substringAfter(':', key).trim()
            val gender = when {
                label.contains("[female]") -> "female"
                label.contains("[male]") -> "male"
                else -> null
            }
            val look = label.contains("[look]")
            label = label.replace(Regex("\\[[a-z]+]"), "").trim()
            val options = lines.drop(1).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            fields.add(Field(key, label, options, gender, look))
        }
        return fields
    }

    /** the age if it's a number of an adult, else null: no younger characters */
    fun adultAge(text: String?): Int? = text?.trim()?.toIntOrNull()?.takeIf { it >= MIN_AGE }

    /** whether the field is shown for the gender of the character */
    fun shows(field: Field, gender: String?): Boolean {
        val g = gender?.trim()?.lowercase().orEmpty()
        return when (field.gender) {
            null -> true
            "female" -> g.isEmpty() || g in setOf("female", "futa", "trans woman", "woman") || g !in setOf("male", "man")
            else -> g.isEmpty() || g in setOf("male", "man", "futa") || g !in setOf("female", "woman", "trans woman")
        }
    }

    fun render(values: Map<String, String>, fields: List<Field>, format: Format): String {
        val v = { key: String -> values[key]?.trim().orEmpty() }
        val name = v(NAME).ifEmpty { "Character" }
        val gender = v(GENDER)
        val age = adultAge(v(AGE))
        val shown = fields.filter { it.key != GENDER && it.key != AGE && shows(it, gender) && v(it.key).isNotEmpty() }
        val looks = shown.filter { it.look }
        val others = shown.filter { !it.look }
        val notes = v(NOTES)
        val text = when (format) {
            Format.LIST -> buildString {
                append(name).append(" — ")
                append((listOf(gender, age?.toString().orEmpty()) + looks.map { v(it.key) }).filter { it.isNotEmpty() }.joinToString(", "))
                others.forEach { append("\n").append(it.label).append(": ").append(v(it.key)) }
            }
            Format.PROSE -> prose(name, gender, age, looks.flatMap { items(v(it.key)) }, others.associate { it.key to v(it.key) })
            Format.WPP -> buildString {
                append("[character(\"").append(name).append("\")\n{\n")
                if (gender.isNotEmpty()) append("Gender(\"").append(gender).append("\")\n")
                age?.let { append("Age(\"").append(it).append("\")\n") }
                shown.forEach { field ->
                    append(wppKey(field.label)).append("(").append(items(v(field.key)).joinToString(" + ") { "\"$it\"" }).append(")\n")
                }
                append("}]")
            }
            Format.PLIST -> buildString {
                append("[").append(name).append(": ")
                append((listOf(gender.lowercase(), age?.toString().orEmpty()) + looks.map { v(it.key) }).filter { it.isNotEmpty() }.joinToString(", "))
                others.forEach { append("; ").append(it.label).append(": ").append(v(it.key)) }
                append("]")
            }
        }
        return if (notes.isEmpty()) text else "$text\n$notes"
    }

    private fun items(value: String) = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun wppKey(label: String) = label.split(' ', '/').filter { it.isNotEmpty() && it != "and" && it != "to" }
        .joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }

    private fun prose(name: String, gender: String, age: Int?, looks: List<String>, others: Map<String, String>): String {
        val g = gender.lowercase()
        val (she, her, noun) = when {
            g == "male" || g == "man" -> Triple("He", "His", "man")
            g.isEmpty() || g == "female" || g == "woman" -> Triple("She", "Her", "woman")
            g == "trans woman" -> Triple("She", "Her", "trans woman")
            g == "futa" -> Triple("She", "Her", "futa")
            else -> Triple("They", "Their", "person")
        }
        val sb = StringBuilder(name).append(" is ")
        sb.append(if (age != null) "a $age-year-old $noun" else article(noun) + " " + noun)
        if (looks.isNotEmpty()) sb.append(" with ").append(join(looks.map { withArticle(it) }))
        sb.append('.')
        others["outfit"]?.let { sb.append(" $she is wearing ").append(join(items(it).map { o -> withArticle(o) })).append('.') }
        others["personality"]?.let { sb.append(" $she is ").append(join(items(it))).append('.') }
        others["relationship"]?.let { sb.append(" ").append(if (she == "They") "They are" else "$she is").append(" your ").append(join(items(it))).append('.') }
        others["likes"]?.let { sb.append(" $she likes ").append(join(items(it))).append('.') }
        others["limits"]?.let { sb.append(" $her limits: ").append(join(items(it))).append('.') }
        others["speech"]?.let { sb.append(" $her voice: ").append(join(items(it))).append('.') }
        others.filterKeys { it !in setOf("outfit", "personality", "relationship", "likes", "limits", "speech") }.values.forEach {
            sb.append(" ").append(it.trim().removeSuffix(".")).append('.')
        }
        return sb.toString()
    }

    private fun join(items: List<String>) = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }

    private val MASS = setOf("hair", "skin", "lingerie", "clothes", "heterochromia", "stubble")
    private val PLURAL = setOf("glasses")
    private val NO_ARTICLE = setOf("a", "an", "the", "no", "always", "gets", "cut", "uncut", "shaved", "trimmed")

    /** "big ass" -> "a big ass", "thick thighs" and "long hair" stay */
    private fun withArticle(phrase: String): String {
        val last = phrase.substringAfterLast(' ').lowercase()
        val first = phrase.substringBefore(' ').lowercase()
        val plural = last in PLURAL || last.endsWith("s") && !last.endsWith("ss")
        return if (first in NO_ARTICLE || phrase.any { it.isDigit() || it == '(' } || " and " in phrase || last in MASS || plural) phrase
            else article(phrase) + " " + phrase
    }

    private fun article(word: String) = word.lowercase().let { w ->
        if (w.isNotEmpty() && w[0] in "aeiou" || w.startsWith("hour") || w.startsWith("honest")) "an" else "a"
    }
}
