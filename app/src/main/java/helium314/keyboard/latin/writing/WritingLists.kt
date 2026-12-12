// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import java.io.File

/** a list of the sounds tab: sounds, dirty talk, beats; [nsfw] lists are spicy */
data class WritingList(val name: String, val nsfw: Boolean, val entries: List<String>)

/**
 * The lists of the sounds tab. The defaults are in assets/writing/sounds.txt; once edited, the user's copy in
 * files/writing/sounds.txt is used, it's never replaced or removed by the app.
 */
object WritingLists {
    private const val FILE = "sounds.txt"

    fun file(context: Context) = File(File(context.filesDir, "writing").apply { mkdirs() }, FILE)

    /** the text to edit: the user's lists, or the defaults */
    fun text(context: Context): String = file(context).takeIf { it.isFile }?.readText()
        ?: context.assets.open("writing/$FILE").bufferedReader().readText()

    fun save(context: Context, text: String) {
        val target = file(context)
        val temp = File(target.parentFile, "$FILE.part")
        temp.writeText(text)
        if (!temp.renameTo(target)) { target.writeText(text); temp.delete() }
    }

    fun load(context: Context): List<WritingList> = parse(text(context))

    fun parse(text: String): List<WritingList> {
        val lists = mutableListOf<WritingList>()
        var name: String? = null
        var nsfw = false
        val entries = mutableListOf<String>()
        fun finish() {
            name?.let { if (entries.isNotEmpty()) lists.add(WritingList(it, nsfw, entries.toList())) }
            entries.clear()
        }
        text.lines().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("## ") -> {
                    finish()
                    nsfw = trimmed.contains("[nsfw]", true)
                    name = trimmed.removePrefix("## ").replace("[nsfw]", "", true).trim()
                }
                trimmed.isEmpty() || trimmed.startsWith("#") -> Unit
                name != null -> entries.add(trimmed)
            }
        }
        finish()
        return lists
    }
}
