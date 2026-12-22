// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.provider.UserDictionary
import kotlin.concurrent.thread

/** names of characters and scenes go to the personal dictionary, so they are suggested and never autocorrected */
object Names {
    /** whether [a] and [b] can be the same person: the same name, or one is only the start of the other ("Mia" and "Mia Rossi") */
    fun isSame(a: String, b: String): Boolean {
        val x = a.trim().lowercase()
        val y = b.trim().lowercase()
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || x.startsWith("$y ") || y.startsWith("$x "))
    }

    /** the [items] of the person with this [name]: with the same name ([names] of each), else the ones where [isSame] */
    fun <T> matching(name: String?, items: List<T>, names: (T) -> List<String>): List<T> {
        val n = name?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyList()
        return items.filter { item -> names(item).any { it.trim().equals(n, true) } }
            .ifEmpty { items.filter { item -> names(item).any { isSame(it, n) } } }
    }

    /** the words of [names] that look like names: letters (and ' or -), at least 2 */
    fun words(names: Collection<String>): Set<String> = names.flatMap { it.split(' ', ',', '&', '/') }
        .map { it.trim().trim('\'', '-', '.') }
        .filter { it.length >= 2 && it.all { c -> c.isLetter() || c == '\'' || c == '-' } && it.first().isUpperCase() }
        .toSet()

    fun learn(context: Context, names: Collection<String>) {
        val words = words(names)
        if (words.isEmpty()) return
        val app = context.applicationContext
        thread {
            runCatching {
                val known = HashSet<String>()
                app.contentResolver.query(UserDictionary.Words.CONTENT_URI, arrayOf(UserDictionary.Words.WORD), null, null, null)
                    ?.use { while (it.moveToNext()) known.add(it.getString(0)) }
                // null locale: for all languages
                words.filter { it !in known }.forEach { UserDictionary.Words.addWord(app, it, 250, null, null) }
            }
        }
    }
}
