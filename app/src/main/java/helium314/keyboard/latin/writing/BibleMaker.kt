// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import kotlin.random.Random

/**
 * The story bible maker: fields with quick options (assets/writing/bible_options.txt, the format of the character maker)
 * and presets. A bible can have chapters, arcs and subplots: bible cards whose fields keep the id of their bible in
 * [PARENT], their place in [ORDER] and their [STATUS].
 */
object BibleMaker {
    const val PARENT = "parent"
    const val ORDER = "order"
    const val STATUS = "status"
    const val PART_KIND = "part_kind"
    const val DONE = "done"
    const val ME = "me"

    private const val FILE = "writing/bible_options.txt"
    private const val ADULTS = "all characters are adults"

    private fun asset(context: Context) = context.assets.open(FILE).bufferedReader().readText()

    @Volatile private var allFields: List<CharacterMaker.Field>? = null

    private fun allFields(context: Context) = allFields ?: CharacterMaker.parse(asset(context)).also { allFields = it }

    /** the fields of a bible */
    fun fields(context: Context): List<CharacterMaker.Field> = allFields(context).filter { "part" !in it.tags }

    /** the fields of a chapter or subplot, its own ones first */
    fun partFields(context: Context): List<CharacterMaker.Field> = allFields(context)
        .filter { "part" in it.tags || "both" in it.tags }.sortedBy { if ("part" in it.tags) 0 else 1 }

    fun presets(context: Context): List<CharacterMaker.Preset> = CharacterMaker.parsePresets(asset(context))

    fun isPart(card: Card) = card.kind == CardKind.BIBLE && !card.fields[PARENT].isNullOrEmpty()

    /** "Story: title", then a line per field */
    fun render(title: String, values: Map<String, String>, fields: List<CharacterMaker.Field>): String = buildString {
        append("Story: ").append(title)
        lines(this, values, fields)
    }

    /** "Chapter: title", then a line per field */
    fun renderPart(title: String, values: Map<String, String>, fields: List<CharacterMaker.Field>): String = buildString {
        append(values[PART_KIND]?.trim().orEmpty().ifEmpty { "Part" }).append(": ").append(title)
        lines(this, values, fields.filter { it.key != PART_KIND })
    }

    private fun lines(sb: StringBuilder, values: Map<String, String>, fields: List<CharacterMaker.Field>) = fields.forEach { f ->
        values[f.key]?.trim()?.takeIf { it.isNotEmpty() }?.let { sb.append("\n").append(f.label).append(": ").append(it) }
    }

    /** the order of chapters and subplots: by their place, the ones without last */
    val inOrder = compareBy<Card>({ it.fields[ORDER]?.toIntOrNull() ?: Int.MAX_VALUE }, { it.updated })

    /** the place of a new chapter: after all [parts], also when some before were removed */
    fun nextOrder(parts: List<Card>): Int = (parts.mapNotNull { it.fields[ORDER]?.toIntOrNull() }.maxOrNull() ?: -1) + 1

    /** the chapters and subplots of a bible, in their order */
    fun parts(bible: Card, all: List<Card>) = all.filter { it.kind == CardKind.BIBLE && it.fields[PARENT] == bible.id }
        .sortedWith(inOrder)

    /** the text of a bible with the chapters and subplots that are not done */
    fun withParts(text: String, card: Card, all: List<Card>): String {
        if (card.kind != CardKind.BIBLE || isPart(card)) return text
        val active = parts(card, all).filter { it.fields[STATUS]?.trim()?.lowercase() != DONE }
        if (active.isEmpty()) return text
        return text.trimEnd() + "\n\nChapters and subplots:\n" + active.joinToString("\n\n") { it.text.trim() }
    }

    /** fills the empty fields at random, the characters are always adults */
    fun random(fields: List<CharacterMaker.Field>, values: Map<String, String>, random: Random): Map<String, String> {
        val result = values.toMutableMap()
        fields.filter { it.options.isNotEmpty() && result[it.key].isNullOrBlank() && it.key != STATUS }
            .forEach { result[it.key] = CharacterMaker.randomValue(it, null, random) }
        if (fields.any { it.key == "rules" }) {
            val rules = result["rules"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (rules.none { it.equals(ADULTS, true) }) result["rules"] = (listOf(ADULTS) + rules).joinToString(", ")
        }
        return result.filterValues { it.isNotEmpty() }
    }
}
