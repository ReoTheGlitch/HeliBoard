// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import java.util.UUID

/**
 * Cards as plain text, to give to an AI such as ChatGPT and to read back what it wrote: a blank template, the cards
 * themselves, and a forgiving reader for the AI's reply. A block starts with "=== CHARACTER ===" (or BIBLE,
 * SNIPPET), then "key: value" lines; lines starting with # are hints.
 */
object CardsText {
    const val IMPORTED_TAG = "imported"
    private const val TAGS = "tags"
    private const val TITLE = "title"
    private const val CAST = "cast"
    private const val TEXT = "text"
    private const val TRIGGER = "trigger"
    private const val MAX_HINTS = 14

    /** a field of a block: its key and label; [multiLine] takes the lines after it too */
    private data class Key(val key: String, val label: String, val multiLine: Boolean = false)

    private fun characterKeys(fields: List<CharacterMaker.Field>) = listOf(Key(CharacterMaker.NAME, "Name")) +
        fields.map { Key(it.key, it.label, it.key == "backstory") } + Key(CharacterMaker.NOTES, "More", true) + Key(TAGS, "Tags")

    // the story bible's fields: the ones of the bible maker, or the old ones without it
    private fun bibleKeys(bible: List<CharacterMaker.Field>) = listOf(Key(TITLE, "Title")) +
        (if (bible.isEmpty()) CardEditActivity.BIBLE_FIELDS.map { (key, label) -> Key(key, label, key != "me") }
            else bible.map { Key(it.key, it.label, it.options.isEmpty() && it.key != BibleMaker.ME) }) +
        Key(CAST, "Characters") + Key(TAGS, "Tags")

    private val snippetKeys = listOf(Key(TITLE, "Title"), Key(TRIGGER, "Short word"), Key(TAGS, "Tags"), Key(TEXT, "Text", true))

    private fun header(kind: CardKind) = "=== ${kind.name} ==="

    fun template(context: Context) = template(CharacterMaker.fields(context), BibleMaker.fields(context))

    /** instructions for the AI, a blank character and a blank story bible */
    fun template(fields: List<CharacterMaker.Field>, bible: List<CharacterMaker.Field> = emptyList()): String = buildString {
        append("# Instructions for the AI: fill in one block per character (copy the CHARACTER block for more), and a BIBLE block\n")
        append("# for the story if wanted. Keep the keys before the colons and the === lines. All characters are adults: 18 or\n")
        append("# older, write the age as a number. Use the options listed or write your own; leave a key empty if not needed.\n")
        append("# Lines starting with # are hints and can stay. Reply with the filled blocks only.\n\n")
        append(header(CardKind.CHARACTER)).append('\n')
        val byKey = fields.associateBy { it.key }
        characterKeys(fields).forEach { k ->
            val field = byKey[k.key]
            val hint = when {
                k.key == CharacterMaker.AGE -> "a number, ${CharacterMaker.MIN_AGE} or older"
                k.key == CharacterMaker.NOTES -> "anything else, added at the end"
                k.key == TAGS -> "optional, comma between them"
                field == null || field.options.isEmpty() -> null
                else -> field.options.take(MAX_HINTS).joinToString(", ") { it.text.replace(TAG, "").trim() } +
                    (if (field.options.size > MAX_HINTS) ", …" else "")
            }
            val gender = when (field?.gender) { "female" -> " (women only)"; "male" -> " (men only)"; else -> "" }
            append("# ").append(k.label).append(gender).append(if (hint != null) ": $hint" else "").append('\n')
            append(k.key).append(": \n")
        }
        append('\n').append(header(CardKind.BIBLE)).append('\n')
        val bibleByKey = bible.associateBy { it.key }
        bibleKeys(bible).forEach { k ->
            append("# ").append(k.label)
            if (k.key == CAST) append(": the names of the characters above, comma between them")
            val options = bibleByKey[k.key]?.options?.map { it.text.replace(TAG, "").trim() } ?: CardEditActivity.BIBLE_OPTIONS[k.key]
            options?.takeIf { it.isNotEmpty() }?.let { append(": ").append(it.take(MAX_HINTS).joinToString(", ")).append(if (it.size > MAX_HINTS) ", …" else "") }
            append('\n').append(k.key).append(": \n")
        }
    }

    /** the cards in the same blocks, to give to an AI to change and read back */
    fun export(cards: List<Card>, all: List<Card>, fields: List<CharacterMaker.Field>, bible: List<CharacterMaker.Field> = emptyList()): String = cards.joinToString("\n") { card ->
        val values: List<Pair<String, String>> = when (card.kind) {
            CardKind.CHARACTER -> characterKeys(fields).map { k ->
                k.key to when (k.key) {
                    CharacterMaker.NAME -> card.fields[k.key]?.takeIf { it.isNotBlank() } ?: card.title
                    TAGS -> card.tags.joinToString(", ")
                    else -> card.fields[k.key].orEmpty()
                }
            } + card.fields.filterKeys { key -> key != CharacterMaker.FORMAT && characterKeys(fields).none { it.key == key } }.toList()
            CardKind.BIBLE -> bibleKeys(bible).map { k ->
                k.key to when (k.key) {
                    TITLE -> card.title
                    CAST -> card.cast.mapNotNull { id -> all.firstOrNull { it.id == id }?.title }.joinToString(", ")
                    TAGS -> card.tags.joinToString(", ")
                    else -> card.fields[k.key].orEmpty()
                }
            }
            CardKind.SNIPPET -> listOf(TITLE to card.title, TRIGGER to card.trigger, TAGS to card.tags.joinToString(", "), TEXT to card.text)
        }
        header(card.kind) + "\n" + values.filter { it.second.isNotBlank() }.joinToString("") { (key, value) -> "$key: ${value.trim()}\n" }
    }

    /** what was read: new cards, and how many blocks were left out (no adult age, nothing in them) */
    data class Result(val cards: List<Card>, val skipped: Int)

    /**
     * Reads blocks of cards from text an AI wrote: labels instead of keys, any case, bullets, markdown and text around
     * the blocks are fine. Unknown keys go to the notes. A character without an age of 18 or more is left out. The cards
     * are new (new ids) and get the tag [IMPORTED_TAG]; story bibles find their characters by name in [existing] and
     * in the read cards.
     */
    fun parse(text: String, fields: List<CharacterMaker.Field>, existing: List<Card> = emptyList(),
              bible: List<CharacterMaker.Field> = emptyList()): Result {
        val blocks = mutableListOf<Pair<CardKind, MutableList<Pair<String, String>>>>()
        var current: MutableList<Pair<String, String>>? = null
        var keys = emptyList<Key>()
        var lastMultiLine = false
        var afterBlank = false
        for (raw in text.lines()) {
            val line = clean(raw)
            val kind = blockKind(raw)
            if (kind != null) {
                current = mutableListOf<Pair<String, String>>().also { blocks.add(kind to it) }
                keys = when (kind) { CardKind.CHARACTER -> characterKeys(fields); CardKind.BIBLE -> bibleKeys(bible); CardKind.SNIPPET -> snippetKeys }
                lastMultiLine = false
                continue
            }
            val values = current ?: continue
            if (raw.trim().startsWith("```") || raw.trim().matches(Regex("[-_*=]{3,}"))) { current = null; continue }
            if (raw.trim().startsWith("#")) continue // hints of the template
            if (line.isEmpty()) { afterBlank = true; continue }
            // the text of a snippet takes all lines to the next block
            val last = values.lastOrNull()
            if (last?.first == TEXT && keys === snippetKeys) {
                values[values.lastIndex] = TEXT to (last.second + (if (afterBlank) "\n\n" else "\n") + raw.trimEnd())
                afterBlank = false
                continue
            }
            val colon = line.indexOf(':')
            val label = if (colon > 0) line.substring(0, colon).trim() else ""
            val key = if (label.isNotEmpty() && label.length <= 40 && label.split(' ').size <= 5) find(label, keys) ?: label else null
            if (key != null) {
                values.add(key to line.substring(colon + 1).trim())
                lastMultiLine = keys.firstOrNull { it.key == key }?.multiLine ?: true
            } else if (last != null && lastMultiLine && !afterBlank) {
                values[values.lastIndex] = last.first to (last.second + "\n" + line).trim()
            }
            afterBlank = false
        }
        val cards = mutableListOf<Card>()
        var skipped = 0
        val bibles = mutableListOf<Pair<Card, List<String>>>()
        blocks.forEach { (kind, values) ->
            val card = when (kind) {
                CardKind.CHARACTER -> character(values, fields)
                CardKind.BIBLE -> bible(values, bible)?.let { (card, names) -> card.also { bibles.add(it to names) } }
                CardKind.SNIPPET -> snippet(values)
            }
            if (card == null) skipped++ else cards.add(card)
        }
        // the characters of the story bibles, by name
        val characters = cards.filter { it.kind == CardKind.CHARACTER } + existing.filter { it.kind == CardKind.CHARACTER }
        val withCast = cards.map { card ->
            val names = bibles.firstOrNull { it.first === card }?.second ?: return@map card
            card.copy(cast = names.mapNotNull { name -> characters.firstOrNull { it.title.equals(name, true) }?.id }.distinct())
        }
        return Result(withCast, skipped)
    }

    private fun tags(values: Map<String, String>) =
        Cards.parseTags(values[TAGS].orEmpty() + "," + IMPORTED_TAG)

    private fun character(list: List<Pair<String, String>>, fields: List<CharacterMaker.Field>): Card? {
        val known = characterKeys(fields).map { it.key }.toSet()
        val values = list.filter { it.first in known && it.second.isNotBlank() }.toMap()
        val age = CharacterMaker.adultAge(values[CharacterMaker.AGE]?.let { Regex("\\d+").find(it)?.value }) ?: return null
        val unknown = list.filter { it.first !in known && it.second.isNotBlank() }.map { "${it.first}: ${it.second}" }
        val notes = (listOfNotNull(values[CharacterMaker.NOTES]) + unknown).joinToString("\n")
        val name = values[CharacterMaker.NAME].orEmpty().ifEmpty { "Character" }
        val maker = values - TAGS - CharacterMaker.NOTES + (CharacterMaker.NAME to name) + (CharacterMaker.AGE to age.toString()) +
            (CharacterMaker.FORMAT to CharacterMaker.Format.LIST.name) +
            (if (notes.isNotEmpty()) mapOf(CharacterMaker.NOTES to notes) else emptyMap())
        return Card(id = UUID.randomUUID().toString(), kind = CardKind.CHARACTER, title = name,
            text = CharacterMaker.render(maker, fields, CharacterMaker.Format.LIST), fields = maker, tags = tags(values))
    }

    private fun bible(list: List<Pair<String, String>>, bible: List<CharacterMaker.Field>): Pair<Card, List<String>>? {
        val known = bibleKeys(bible).map { it.key }.toSet()
        val values = list.filter { it.first in known && it.second.isNotBlank() }.toMap()
        val unknown = list.filter { it.first !in known && it.second.isNotBlank() }.map { "${it.first}: ${it.second}" }
        val notes = (listOfNotNull(values["notes"]) + unknown).joinToString("\n")
        val fields = (values - TITLE - CAST - TAGS - "notes") + (if (notes.isNotEmpty()) mapOf("notes" to notes) else emptyMap())
        val title = values[TITLE].orEmpty()
        if (title.isEmpty() && fields.isEmpty()) return null
        val card = Card(id = UUID.randomUUID().toString(), kind = CardKind.BIBLE, title = title.ifEmpty { "Story" },
            text = if (bible.isEmpty()) bibleText(title, fields) else BibleMaker.render(title.ifEmpty { "Story" }, fields, bible),
            fields = fields, tags = tags(values))
        return card to values[CAST].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** the text of a story bible, like the editor makes it */
    fun bibleText(title: String, fields: Map<String, String>): String = buildString {
        append("Story: ").append(title.trim())
        CardEditActivity.BIBLE_FIELDS.forEach { (key, label) ->
            fields[key]?.takeIf { it.isNotEmpty() }?.let { append("\n").append(label).append(": ").append(it) }
        }
    }

    private fun snippet(list: List<Pair<String, String>>): Card? {
        val values = list.toMap()
        val text = values[TEXT].orEmpty().trim()
        if (text.isEmpty()) return null
        return Card(id = UUID.randomUUID().toString(), kind = CardKind.SNIPPET, title = values[TITLE].orEmpty().ifEmpty { text.take(30) },
            text = text, trigger = values[TRIGGER].orEmpty(), tags = tags(values))
    }

    private val TAG = Regex("\\s*\\[[a-z]+]")
    private val BLOCK = Regex("^[\\s#=*_>\\[(-]*(character|story bible|bible|snippet)(\\s*(card|block))?(\\s*\\d+)?[\\s=*_:\\])-]*$", RegexOption.IGNORE_CASE)

    private fun blockKind(line: String): CardKind? = BLOCK.find(line.trim())?.groupValues?.get(1)?.lowercase()?.let {
        when (it) { "character" -> CardKind.CHARACTER; "snippet" -> CardKind.SNIPPET; else -> CardKind.BIBLE }
    }

    /** without bullets, numbers and markdown: "- **Hair:** long" -> "Hair: long" */
    private fun clean(line: String) = line.trim()
        .replace(Regex("^([-*•+]|\\d+[.)])\\s+"), "")
        .replace("**", "").replace("__", "").replace("`", "")
        .trim()

    /** the key for a key or label, in any case and spelling: "Body Type" and "body_type" find "body" */
    private fun find(label: String, keys: List<Key>): String? {
        val l = norm(label)
        return keys.firstOrNull { norm(it.key) == l }?.key
            ?: keys.firstOrNull { norm(it.label) == l }?.key
            ?: ALIASES[l]?.takeIf { alias -> keys.any { it.key == alias } }
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private val ALIASES = mapOf(
        "fullname" to CharacterMaker.NAME, "charactername" to CharacterMaker.NAME, "sex" to CharacterMaker.GENDER,
        "notes" to CharacterMaker.NOTES, "other" to CharacterMaker.NOTES, "extra" to CharacterMaker.NOTES, "more" to CharacterMaker.NOTES,
        "kinks" to "likes", "likes" to "likes", "clothes" to "outfit", "clothing" to "outfit", "voice" to "speech",
        "relationship" to "relationship", "background" to "backstory", "history" to "backstory", "tag" to TAGS,
        "story" to TITLE, "name" to TITLE, "characters" to CAST, "cast" to CAST, "content" to TEXT, "snippet" to TEXT,
        "shortword" to TRIGGER, "trigger" to TRIGGER,
    )
}
