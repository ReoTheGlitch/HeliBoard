// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import java.io.File

/**
 * A list of the sounds tab: sounds, dirty talk, beats. [nsfw] lists are spicy, [her] and [him] lists are what she or he
 * says or does, for the filter; [beat], [moan] and [talk] lists make the combos.
 */
data class WritingList(val name: String, val nsfw: Boolean, val entries: List<String>, val voice: Voice? = null, val kind: Kind? = null)

enum class Voice { HER, HIM }
enum class Kind { BEAT, MOAN, TALK }

/**
 * The lists of the sounds tab. The defaults are in assets/writing/sounds.txt; once edited, the user's copy in
 * files/writing/sounds.txt is used, it's never replaced or removed by the app.
 */
object WritingLists {
    private const val FILE = "sounds.txt"
    private const val RECENT = "recent.txt"
    private const val MAX_RECENT = 30
    private const val FAVORITES = "favorites.txt"

    private val listsCache = FileCache<List<WritingList>>()
    private val recentCache = FileCache<List<String>>()
    private val favoritesCache = FileCache<List<String>>()

    // the folder is made when a file is written
    fun file(context: Context) = File(File(context.filesDir, "writing"), FILE)

    /** the text to edit: the user's lists, or the defaults */
    fun text(context: Context): String = file(context).takeIf { it.isFile }?.readText()
        ?: context.assets.open("writing/$FILE").bufferedReader().readText()

    fun defaults(context: Context): String = context.assets.open("writing/$FILE").bufferedReader().readText()

    /** saves the lists; the ones before stay in sounds.txt.bak, to get them back */
    fun save(context: Context, text: String) {
        val f = file(context)
        if (f.isFile) runCatching { WritingFiles.write(backup(context), f.readText()) }
        WritingFiles.save(context, f, text)
    }

    fun backup(context: Context) = File(file(context).parentFile, "$FILE.bak")

    /** the last inserted entries, newest first */
    fun recent(context: Context): List<String> = File(file(context).parentFile, RECENT).let { f ->
        recentCache.get(f) { f.takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() } ?: emptyList() }
    }

    fun addRecent(context: Context, entry: String) {
        val list = (listOf(entry) + recent(context).filter { it != entry }).take(MAX_RECENT)
        // not worth a message when there is no space
        runCatching { WritingFiles.write(File(file(context).parentFile, RECENT), list.joinToString("\n")) }
    }

    /** the lines the user starred, newest first */
    fun favorites(context: Context): List<String> = File(file(context).parentFile, FAVORITES).let { f ->
        favoritesCache.get(f) { f.takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() } ?: emptyList() }
    }

    /** stars or unstars [entry] */
    fun toggleFavorite(context: Context, entry: String) {
        val now = favorites(context)
        val list = if (entry in now) now - entry else listOf(entry) + now
        WritingFiles.save(context, File(file(context).parentFile, FAVORITES), list.joinToString("\n"))
    }

    /** [text] with the lines [saved] has more than [opened], for an editor that was open while lines were added elsewhere */
    fun withAdded(text: String, opened: String, saved: String): String {
        if (saved == opened) return text
        // the user can have a list twice
        val before = parse(opened).groupBy({ it.name.lowercase() }, { it.entries }).mapValues { it.value.flatten().toSet() }
        var result = text
        parse(saved).forEach { list ->
            list.entries.filter { it !in before[list.name.lowercase()].orEmpty() }.forEach { result = withLine(result, list.name, it) }
        }
        return result
    }

    /** after a line was changed in its list: it stays a favorite, and in the recent list */
    fun lineChanged(context: Context, old: String, new: String) {
        fun change(name: String, lines: List<String>) {
            if (old in lines) WritingFiles.save(context, File(file(context).parentFile, name), lines.map { if (it == old) new else it }.distinct().joinToString("\n"))
        }
        change(FAVORITES, favorites(context))
        change(RECENT, recent(context))
    }

    /** [text] with [line] at the end of the list [listName] */
    fun withLine(text: String, listName: String, line: String): String {
        val lines = text.lines().toMutableList()
        val range = sections(lines, listName).firstOrNull() ?: return text.trimEnd() + "\n\n## $listName\n$line\n"
        var last = range.first
        for (i in range) if (lines[i].isNotBlank()) last = i
        lines.add(last + 1, line)
        return lines.joinToString("\n")
    }

    /**
     * [text] with the first [old] in the list [listName] replaced by [new] (removed if [new] is null). When [old] is gone,
     * e.g. with a restored backup, [new] is added.
     */
    fun withChangedLine(text: String, listName: String, old: String, new: String?): String {
        val lines = text.lines().toMutableList()
        val sections = sections(lines, listName)
        fun find(line: String) = sections.firstNotNullOfOrNull { range -> range.firstOrNull { it > range.first && lines[it].trim() == line } }
        val i = find(old) ?: return if (new == null || find(new) != null) text else withLine(text, listName, new)
        if (new == null) lines.removeAt(i) else lines[i] = new
        return lines.joinToString("\n")
    }

    /** the lines of the list [listName], from its header to the line before the next header; the user can have it more than once */
    private fun sections(lines: List<String>, listName: String): List<IntRange> {
        val headers = lines.indices.filter { lines[it].trim().startsWith("## ") } + lines.size
        return headers.zipWithNext { start, next -> start until next }.filter { headerName(lines[it.first].trim()).equals(listName, true) }
    }

    /**
     * Adds the default lists and lines that are missing in [user] (new ones from an update, or removed ones): missing
     * lists at the end, missing lines at the end of their list. Nothing is removed or changed.
     */
    fun mergeDefaults(user: String, defaults: String): String {
        // the user can have a list twice, or an empty one
        val have = HashMap<String, MutableSet<String>>()
        user.lines().map { it.trim() }.filter { it.startsWith("## ") }.forEach { have[headerName(it).lowercase()] = HashSet() }
        parse(user).forEach { have.getValue(it.name.lowercase()).addAll(it.entries) }
        val out = StringBuilder()
        var current: String? = null
        val missingLines = parse(defaults).associate { d -> d.name.lowercase() to d.entries.filter { it !in have[d.name.lowercase()].orEmpty() } }.toMutableMap()
        fun endList() {
            val name = current ?: return
            val lines = missingLines.remove(name).orEmpty()
            if (lines.isNotEmpty()) {
                while (out.endsWith("\n\n")) out.setLength(out.length - 1)
                if (!out.endsWith("\n")) out.append('\n')
                lines.forEach { out.append(it).append('\n') }
                out.append('\n')
            }
        }
        user.lines().forEach { line ->
            if (line.trim().startsWith("## ")) {
                endList()
                current = headerName(line.trim()).lowercase()
            }
            out.append(line).append('\n')
        }
        endList()
        val newLists = defaults.split(Regex("(?m)^(?=## )")).filter { part ->
            part.startsWith("## ") && headerName(part.lineSequence().first().trim()).lowercase() !in have
        }
        if (newLists.isNotEmpty()) {
            while (out.endsWith("\n\n")) out.setLength(out.length - 1)
            out.append('\n')
            newLists.forEach { out.append(it.trimEnd()).append("\n\n") }
        }
        return out.toString().trimEnd() + "\n"
    }

    private fun headerName(header: String) = header.removePrefix("## ").replace(TAG, "").trim()
    private val TAG = Regex("\\[(nsfw|her|him|beat|moan|talk)]", RegexOption.IGNORE_CASE)

    /** the lists in the groups of the chooser (writing/sound_groups.txt); the ones in no group, like the user's own, first as "" */
    fun grouped(context: Context, lists: List<WritingList>): List<Pair<String, List<WritingList>>> {
        val groups = groups ?: context.assets.open("writing/$GROUPS").bufferedReader().useLines { lines ->
            lines.filter { !it.startsWith("#") && ':' in it }.map { line ->
                line.substringBefore(':').trim() to line.substringAfter(':').split(';').map { it.trim().lowercase() }
            }.toList()
        }.also { groups = it }
        val byName = lists.associateBy { it.name.lowercase() }
        val known = groups.flatMapTo(HashSet()) { it.second }
        return (listOf("" to lists.filter { it.name.lowercase() !in known }) + groups.map { (name, names) -> name to names.mapNotNull { byName[it] } })
            .filter { it.second.isNotEmpty() }
    }
    private const val GROUPS = "sound_groups.txt"
    private var groups: List<Pair<String, List<String>>>? = null

    /** read and parsed again only when the user's file changed (or was added) */
    fun load(context: Context): List<WritingList> = listsCache.get(file(context)) { parse(text(context)) }

    fun parse(text: String): List<WritingList> {
        val lists = mutableListOf<WritingList>()
        var name: String? = null
        var nsfw = false
        var voice: Voice? = null
        var kind: Kind? = null
        val entries = mutableListOf<String>()
        fun finish() {
            name?.let { if (entries.isNotEmpty()) lists.add(WritingList(it, nsfw, entries.toList(), voice, kind)) }
            entries.clear()
        }
        text.lines().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("## ") -> {
                    finish()
                    nsfw = trimmed.contains("[nsfw]", true)
                    voice = when {
                        trimmed.contains("[her]", true) -> Voice.HER
                        trimmed.contains("[him]", true) -> Voice.HIM
                        else -> null
                    }
                    kind = Kind.entries.firstOrNull { trimmed.contains("[${it.name}]", true) }
                    name = headerName(trimmed)
                }
                trimmed.isEmpty() || trimmed.startsWith("#") -> Unit
                name != null -> entries.add(trimmed)
            }
        }
        finish()
        return lists
    }
}
