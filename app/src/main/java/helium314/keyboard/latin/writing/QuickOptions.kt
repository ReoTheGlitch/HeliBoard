// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

/** which quick options of a field are shown below it, for fields with up to hundreds of options (values separated by commas) */
internal object QuickOptions {
    /** the options shown before a tap on "more" */
    const val FIRST = 14
    /** options found for a typed word */
    private const val MAX_FOUND = 24

    /** [chosen] in lower case; [hidden] options are not shown; [search] is the typed word the options were searched for */
    data class Shown(val options: List<String>, val chosen: Set<String>, val hidden: Int, val search: String? = null)

    fun shown(all: List<String>, text: String, expanded: Boolean): Shown {
        val chosen = items(text).map { it.lowercase() }.toSet()
        // the word being typed, when it is not an option already
        val typed = text.substringAfterLast(',').trim()
        if (all.size > FIRST && typed.length >= 2 && all.none { it.equals(typed, true) }) {
            val found = all.filter { it.contains(typed, true) }
                .sortedBy { o -> if (o.startsWith(typed, true)) 0 else if (o.contains(" $typed", true)) 1 else 2 }
            if (found.isNotEmpty()) return Shown(found.take(MAX_FOUND), chosen, 0, typed)
        }
        // "3 more" would take the place of the 3
        if (expanded || all.size <= FIRST + 3) return Shown(all, chosen, 0)
        val first = all.take(FIRST) + all.drop(FIRST).filter { it.lowercase() in chosen }
        return Shown(first, chosen, all.size - first.size)
    }

    /** [text] with [option] added, or without it if it was in; it replaces the typed word it was found with ([search]) */
    fun toggled(text: String, option: String, single: Boolean, search: String? = null): String {
        val items = items(text).toMutableList()
        if (search != null && items.lastOrNull().equals(search, true)) items.removeAt(items.lastIndex)
        val had = items.removeAll { it.equals(option, true) }
        if (single) items.clear()
        if (!had) items.add(option)
        return items.joinToString(", ")
    }

    private fun items(text: String) = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}
