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
    /** in the text, a chapter names its story; in the fields it has the id */
    private const val PART_OF = "part_of"
    private const val MAX_HINTS = 14

    /** a field of a block: its key and label; [multiLine] takes the lines after it too */
    private data class Key(val key: String, val label: String, val multiLine: Boolean = false)

    private fun characterKeys(fields: List<CharacterMaker.Field>) = listOf(Key(CharacterMaker.NAME, "Name")) +
        fields.map { Key(it.key, it.label, it.key == "backstory") } + Key(CharacterMaker.NOTES, "More", true) + Key(TAGS, "Tags")

    private val formatKey = Key(CharacterMaker.FORMAT, "Format")

    // the story bible's fields: the ones of the bible maker, or the old ones without it
    private fun bibleKeys(bible: List<CharacterMaker.Field>) = listOf(Key(TITLE, "Title")) +
        (if (bible.isEmpty()) CardEditActivity.BIBLE_FIELDS.map { (key, label) -> Key(key, label, key != "me") }
            else bible.map { Key(it.key, it.label, it.options.isEmpty() && it.key != BibleMaker.ME) }) +
        Key(CAST, "Characters") + Key(TAGS, "Tags")

    /** what only chapters and subplots have, see [BibleMaker.partFields] */
    private val partFields = listOf(BibleMaker.PART_KIND to "Part", BibleMaker.STATUS to "Status", "involved" to "Who's involved")
        .map { (key, label) -> CharacterMaker.Field(key, label, emptyList(), null, false, tags = setOf("part")) }
    private val partKeys = listOf(Key(PART_OF, "Part of"), Key(BibleMaker.ORDER, "Order")) + partFields.map { Key(it.key, it.label) }

    private val snippetKeys = listOf(Key(TITLE, "Title"), Key(TRIGGER, "Short word"), Key(TAGS, "Tags"), Key(TEXT, "Text", true))

    private fun header(kind: CardKind) = "=== ${kind.name} ==="

    fun template(context: Context) = template(CharacterMaker.fields(context), BibleMaker.fields(context))

    /** instructions for the AI, a blank character and a blank story bible */
    fun template(fields: List<CharacterMaker.Field>, bible: List<CharacterMaker.Field> = emptyList()): String = buildString {
        append("# Instructions for the AI: fill in one block per character (copy the CHARACTER block for more), and a BIBLE block\n")
        append("# for the story if wanted. Keep the keys before the colons and the === lines. All characters are adults: 18 or\n")
        append("# older, write the age as a number. Use the options listed or write your own; leave a key empty if not needed.\n")
        append("# Lines starting with # are hints and can stay. Reply with the filled blocks only.\n")
        append("# A chapter or subplot is a BIBLE block of its own with the line \"$PART_OF: title of its story\" and, if wanted,\n")
        append("# \"part_kind: Chapter\" and \"status: ongoing\" (or planned, done).\n\n")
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
            } + (CharacterMaker.FORMAT to card.fields[CharacterMaker.FORMAT].orEmpty()) +
                card.fields.filterKeys { key -> key != CharacterMaker.FORMAT && characterKeys(fields).none { it.key == key } }.toList()
            CardKind.BIBLE -> (bibleKeys(bible) + if (BibleMaker.isPart(card)) partKeys else emptyList()).map { k ->
                k.key to when (k.key) {
                    TITLE -> card.title
                    PART_OF -> all.firstOrNull { it.id == card.fields[BibleMaker.PARENT] }?.title.orEmpty()
                    CAST -> card.cast.mapNotNull { id -> all.firstOrNull { it.id == id }?.title }.joinToString(", ")
                    TAGS -> card.tags.joinToString(", ")
                    else -> card.fields[k.key].orEmpty()
                }
            }
            CardKind.SNIPPET -> listOf(TITLE to card.title, TRIGGER to card.trigger, TAGS to card.tags.joinToString(", "), TEXT to card.text)
        }
        header(card.kind) + "\n" + values.filter { it.second.isNotBlank() }.joinToString("") { (key, value) ->
            // more lines are indented, so they are not taken for keys, hints or blocks
            "$key: ${value.trim().lines().joinToString("\n") { it.ifBlank { "" }.let { l -> if (l.isEmpty()) l else INDENT + l } }.removePrefix(INDENT)}\n"
        }
    }

    /** what was read: new cards, and how many blocks were left out (no adult age, nothing in them) */
    data class Result(val cards: List<Card>, val skipped: Int)

    /**
     * Reads blocks of cards from text an AI wrote: labels instead of keys, any case, bullets, markdown and text around
     * the blocks are fine. Unknown keys go to the notes. A character without an age of 18 or more is left out, and so is
     * any block that says someone is under 18 (see [CharacterMaker.saysUnderage]). The cards
     * are new (new ids) and get the tag [IMPORTED_TAG]; story bibles find their characters by name in [existing] and
     * in the read cards.
     */
    fun parse(text: String, fields: List<CharacterMaker.Field>, existing: List<Card> = emptyList(),
              bible: List<CharacterMaker.Field> = emptyList()): Result {
        val blocks = blocks(text, fields, bible)
        val cards = mutableListOf<Card>()
        var skipped = 0
        val bibles = mutableListOf<BibleBlock>()
        blocks.forEach { (kind, values) ->
            val card = if (values.any { isUnderage(it) }) null else when (kind) {
                CardKind.CHARACTER -> character(values, fields)
                CardKind.BIBLE -> bible(values, bible)?.let { block -> bibles.add(block); block.card }
                CardKind.SNIPPET -> snippet(values)
            }
            if (card == null) skipped++ else cards.add(card)
        }
        return Result(linked(cards, bibles, existing, bible), skipped)
    }

    /** the lines of the blocks as keys and values */
    private fun blocks(text: String, fields: List<CharacterMaker.Field>, bible: List<CharacterMaker.Field>): List<Pair<CardKind, List<Pair<String, String>>>> {
        val blocks = mutableListOf<Pair<CardKind, MutableList<Pair<String, String>>>>()
        var current: MutableList<Pair<String, String>>? = null
        var keys = emptyList<Key>()
        var key: Key? = null // the last one, null if it is not one of ours
        var keyIndent = 0
        var blanks = 0
        for (raw in text.lines()) {
            val line = clean(raw)
            val indent = raw.length - raw.trimStart().length
            val values = current
            val last = values?.lastOrNull()
            // further lines of a text, as we write them
            val inside = last != null && key?.multiLine == true && indent > keyIndent && line.isNotEmpty()
            val kind = if (inside) null else blockKind(raw)
            if (kind != null) {
                current = mutableListOf<Pair<String, String>>().also { blocks.add(kind to it) }
                keys = when (kind) {
                    CardKind.CHARACTER -> characterKeys(fields) + formatKey
                    CardKind.BIBLE -> bibleKeys(bible) + partKeys
                    CardKind.SNIPPET -> snippetKeys
                }
                key = null
                blanks = 0
                continue
            }
            if (values == null) continue
            // the text of a snippet takes all lines to the next block
            if (last != null && key?.key == TEXT) {
                values[values.lastIndex] = TEXT to last.second + "\n" + raw.trimEnd()
                continue
            }
            fun more(separator: String, text: String) {
                values[values.lastIndex] = last!!.first to (if (last.second.isEmpty()) text else last.second + separator + text)
                blanks = 0
            }
            if (inside) { more("\n".repeat(blanks + 1), raw.trim()); continue }
            if (raw.trim().startsWith("```") || raw.trim().matches(Regex("[-_*=]{3,}"))) { current = null; continue }
            if (raw.trim().startsWith("#")) continue // hints of the template
            if (line.isEmpty()) { blanks++; continue }
            val colon = line.indexOf(':')
            val label = if (colon > 0) line.substring(0, colon).trim() else ""
            val found = if (label.isNotEmpty() && label.length <= 40) find(label, keys)?.let { k -> keys.first { it.key == k } } else null
            val bullet = BULLET.containsMatchIn(raw.trim())
            when {
                found != null || label.isNotEmpty() && label.length <= 40 && label.split(' ').size <= 5 && !(key != null && indent > keyIndent) -> {
                    values.add((found?.key ?: label) to line.substring(colon + 1).trim())
                    key = found
                    keyIndent = indent
                    blanks = 0
                }
                last == null -> blanks = 0
                // a list of options below its key
                key != null && !key.multiLine -> if (bullet || last.second.isEmpty() && blanks == 0) more(", ", line.trim(',', ' '))
                key != null -> if (blanks == 0 || !CHATTER.containsMatchIn(line)) more("\n".repeat(blanks + 1), line) else current = null
                // an unknown key ends at an empty line, what comes then may be the AI talking
                blanks == 0 || bullet -> more("\n", line)
            }
        }
        return blocks
    }

    /** the values by key; what is there twice is put together, or goes to the [rest] when there can be only one */
    private fun merged(list: List<Pair<String, String>>, keys: List<Key>, single: Set<String>, rest: MutableList<String>): Map<String, String> {
        val byKey = keys.associateBy { it.key }
        val values = linkedMapOf<String, String>()
        list.filter { it.second.isNotBlank() }.forEach { (key, value) ->
            val known = byKey[key]
            val old = values[key]
            when {
                known == null -> rest.add("$key: $value")
                old == null -> values[key] = value
                old.equals(value, true) -> Unit
                key in single -> rest.add("${known.label}: $value")
                known.multiLine -> values[key] = old + "\n" + value
                else -> values[key] = "$old, $value"
            }
        }
        return values
    }

    /** a value that says someone is under 18, or an age under 18 in any key with an age ("Real age: 16") */
    private fun isUnderage(value: Pair<String, String>): Boolean {
        val (key, text) = value
        val label = key.lowercase()
        val isAge = Regex("\\bage\\b").containsMatchIn(label) && "gap" !in label && "difference" !in label
        return isAge && (AgeCheck.hasYoungNumber(text) || CharacterMaker.saysUnderage("age: $text")) ||
            label in setOf(CharacterMaker.NAME, "title") && AgeCheck.nameSaysUnderage(text) || CharacterMaker.saysUnderage(text) || CharacterMaker.saysUnderage("$key: $text")
    }

    /** a read story bible, with the names of its characters and the story it is a part of */
    private class BibleBlock(val card: Card, val names: String, val partOf: String)

    /** the cards with the ids of the characters and the stories, found by name in the read cards, then in the [existing] ones */
    private fun linked(cards: List<Card>, bibles: List<BibleBlock>, existing: List<Card>, bible: List<CharacterMaker.Field>): List<Card> {
        val characters = (cards + existing).filter { it.kind == CardKind.CHARACTER }
        val partIds = bibles.filter { it.partOf.isNotEmpty() }.map { it.card.id }.toSet()
        val stories = (cards.filter { it.id !in partIds } + existing.filter { !BibleMaker.isPart(it) }).filter { it.kind == CardKind.BIBLE }
        val nextOrder = HashMap<String, Int>()
        return cards.map { card ->
            val block = bibles.firstOrNull { it.card === card } ?: return@map card
            val cast = named(block.names, characters.map { it.title }).mapNotNull { name -> characters.firstOrNull { it.title.equals(name, true) }?.id }
            var linked = card.copy(cast = cast.distinct())
            if (block.partOf.isNotEmpty()) {
                val story = stories.firstOrNull { it.title.equals(block.partOf, true) }
                linked = if (story != null) {
                    val order = card.fields[BibleMaker.ORDER]?.trim()?.toIntOrNull()
                        ?: nextOrder[story.id] ?: BibleMaker.nextOrder(BibleMaker.parts(story, existing))
                    nextOrder[story.id] = maxOf(order + 1, nextOrder[story.id] ?: 0)
                    linked.copy(fields = card.fields + (BibleMaker.PARENT to story.id) + (BibleMaker.ORDER to order.toString()))
                } else {
                    // its story is not here: a story of its own, that still says where it belongs
                    val notes = listOf(card.fields["notes"].orEmpty(), "Part of: ${block.partOf}").filter { it.isNotEmpty() }.joinToString("\n")
                    linked.copy(fields = card.fields - BibleMaker.ORDER + ("notes" to notes))
                }
                linked = linked.copy(text = BibleMaker.renderPart(card.title, linked.fields, partFields + bible))
            }
            linked
        }
    }

    /** the names in a list with commas between them, where a name can have a comma too when it is one of [titles] */
    fun named(list: String, titles: List<String>): List<String> {
        val items = list.split(',').map { it.trim() }
        val names = mutableListOf<String>()
        var i = 0
        while (i < items.size) {
            val end = (items.size downTo i + 2).firstOrNull { e ->
                val joined = items.subList(i, e)
                titles.any { t -> t.split(',').map { it.trim() }.let { it.size == joined.size && it.zip(joined).all { (a, b) -> a.equals(b, true) } } }
            }
            if (end != null) {
                val joined = items.subList(i, end)
                names.add(titles.first { t -> t.split(',').map { it.trim() }.let { it.size == joined.size && it.zip(joined).all { (a, b) -> a.equals(b, true) } } })
                i = end
            } else {
                if (items[i].isNotEmpty()) names.add(items[i])
                i++
            }
        }
        return names
    }

    private fun tags(values: Map<String, String>) =
        Cards.parseTags(values[TAGS].orEmpty() + "," + IMPORTED_TAG)

    /** "Male (he/him)" as the maker knows it, else it would show the options of both; other genders stay as they are */
    private fun gender(text: String): String {
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() && it != "cis" }.toSet()
        return when {
            words.isEmpty() || text.trim().lowercase() in setOf("male", "man", "female", "woman") -> text
            words.all { it in setOf("male", "man", "m", "he", "him", "his") } -> "Male"
            words.all { it in setOf("female", "woman", "f", "she", "her", "hers") } -> "Female"
            else -> text
        }
    }

    private fun character(list: List<Pair<String, String>>, fields: List<CharacterMaker.Field>): Card? {
        val rest = mutableListOf<String>()
        val single = fields.filter { "one" in it.tags }.map { it.key }.toSet() + setOf(CharacterMaker.NAME, CharacterMaker.AGE, CharacterMaker.FORMAT)
        val values = merged(list, characterKeys(fields) + formatKey, single, rest)
        val age = CharacterMaker.adultAge(values[CharacterMaker.AGE]?.let { Regex("\\d+").find(it)?.value }) ?: return null
        val format = CharacterMaker.format(values[CharacterMaker.FORMAT])
        if (format == null) values[CharacterMaker.FORMAT]?.let { rest.add("Format: $it") }
        val notes = (listOfNotNull(values[CharacterMaker.NOTES]) + rest).joinToString("\n")
        val name = values[CharacterMaker.NAME].orEmpty().ifEmpty { "Character" }
        val gender = values[CharacterMaker.GENDER]?.let { mapOf(CharacterMaker.GENDER to gender(it)) }.orEmpty()
        val maker = values + gender - TAGS - CharacterMaker.NOTES + (CharacterMaker.NAME to name) + (CharacterMaker.AGE to age.toString()) +
            (CharacterMaker.FORMAT to (format ?: CharacterMaker.Format.LIST).name) +
            (if (notes.isNotEmpty()) mapOf(CharacterMaker.NOTES to notes) else emptyMap())
        return Card(id = UUID.randomUUID().toString(), kind = CardKind.CHARACTER, title = name,
            text = CharacterMaker.render(maker, fields, format ?: CharacterMaker.Format.LIST), fields = maker, tags = tags(values))
    }

    private fun bible(list: List<Pair<String, String>>, bible: List<CharacterMaker.Field>): BibleBlock? {
        val rest = mutableListOf<String>()
        val single = setOf(TITLE, PART_OF, BibleMaker.ORDER, BibleMaker.PART_KIND, BibleMaker.STATUS)
        val values = merged(list, bibleKeys(bible) + partKeys, single, rest)
        val partOf = values[PART_OF].orEmpty()
        // without a story to belong to, these are only notes
        val partOnly = if (partOf.isEmpty()) values.filterKeys { k -> partKeys.any { it.key == k } } else emptyMap()
        partOnly.forEach { (key, value) -> rest.add(partKeys.first { it.key == key }.label + ": " + value) }
        val notes = (listOfNotNull(values["notes"]) + rest).joinToString("\n")
        val fields = (values - TITLE - CAST - TAGS - PART_OF - "notes" - partOnly.keys) + (if (notes.isNotEmpty()) mapOf("notes" to notes) else emptyMap())
        val title = values[TITLE].orEmpty()
        if (title.isEmpty() && fields.isEmpty()) return null
        val card = Card(id = UUID.randomUUID().toString(), kind = CardKind.BIBLE, title = title.ifEmpty { "Story" },
            text = if (bible.isEmpty()) bibleText(title, fields) else BibleMaker.render(title.ifEmpty { "Story" }, fields, bible),
            fields = fields, tags = tags(values))
        return BibleBlock(card, values[CAST].orEmpty(), partOf)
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
        var lines = values[TEXT].orEmpty().trimEnd().lines()
        // the end of a code block around the whole reply
        if (lines.last().trim() == "```" && lines.count { it.trim().startsWith("```") } % 2 == 1) lines = lines.dropLast(1)
        val more = lines.drop(1).filter { it.isNotBlank() }
        if (more.isNotEmpty() && more.all { it.startsWith(INDENT) }) lines = lines.take(1) + lines.drop(1).map { it.removePrefix(INDENT) }
        val text = lines.joinToString("\n").trim()
        if (text.isEmpty()) return null
        return Card(id = UUID.randomUUID().toString(), kind = CardKind.SNIPPET, title = values[TITLE].orEmpty().ifEmpty { text.take(30) },
            text = text, trigger = values[TRIGGER].orEmpty(), tags = tags(values))
    }

    private const val INDENT = "  "
    private val BULLET = Regex("^([-*•+]|\\d+[.)])\\s+")
    /** what an AI says after the last block */
    private val CHATTER = Regex("^(let me know|i hope|hope (you|this)|feel free|would you like|do you want|want me to|if you('d| would| want| need)|" +
        "enjoy|these (characters|are)|this (character|is) |i can )", RegexOption.IGNORE_CASE)
    private val TAG = Regex("\\s*\\[[a-z]+]")
    private val BLOCK = Regex("^[\\s#=*_>\\[(-]*(character|story bible|bible|snippet)(\\s*(card|block))?(\\s*\\d+)?[\\s=*_:\\])-]*$", RegexOption.IGNORE_CASE)

    private fun blockKind(line: String): CardKind? = BLOCK.find(line.trim())?.groupValues?.get(1)?.lowercase()?.let {
        when (it) { "character" -> CardKind.CHARACTER; "snippet" -> CardKind.SNIPPET; else -> CardKind.BIBLE }
    }

    /** without bullets, numbers and markdown: "- **Hair:** long" -> "Hair: long" */
    private fun clean(line: String) = line.trim()
        .replace(BULLET, "")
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
        "kinks" to "likes", "likes" to "likes", "clothes" to "outfit", "clothing" to "outfit", "voice" to "speech", "nicknames" to "pet_names", "callsyou" to "pet_names", "callshim" to "pet_names",
        "catchphrases" to "slang", "favoritewords" to "slang", "sounds" to "moans", "texts" to "texting",
        "relationship" to "relationship", "background" to "backstory", "history" to "backstory", "tag" to TAGS,
        "story" to TITLE, "name" to TITLE, "characters" to CAST, "cast" to CAST, "content" to TEXT, "snippet" to TEXT,
        "shortword" to TRIGGER, "trigger" to TRIGGER,
    )
}
