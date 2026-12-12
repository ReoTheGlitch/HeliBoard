// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.provider.UserDictionary
import kotlin.concurrent.thread

/** names of characters and scenes go to the personal dictionary, so they are suggested and never autocorrected */
object Names {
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
