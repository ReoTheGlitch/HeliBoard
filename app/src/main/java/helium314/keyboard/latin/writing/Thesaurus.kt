// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context

/** synonyms from assets/writing/thesaurus.txt ("word|synonym,synonym"), see dictionaries/thesaurus-SOURCES.md */
object Thesaurus {
    @Volatile private var map: Map<String, List<String>>? = null

    val isLoaded get() = map != null

    /** reads the file (about 1 MB), call it away from the main thread before the synonyms are needed */
    fun preload(context: Context) { load(context) }

    private fun load(context: Context): Map<String, List<String>> = map ?: synchronized(this) {
        map ?: runCatching {
            // about 100k synonyms, but only 29k different words: each word is kept once in memory
            val words = HashMap<String, String>()
            context.assets.open("writing/thesaurus.txt").bufferedReader().useLines { lines ->
                lines.filter { '|' in it }.associate { line ->
                    line.substringBefore('|').let { words.getOrPut(it) { it } } to line.substringAfter('|').split(',')
                        .filter { it.isNotBlank() }.map { words.getOrPut(it) { it } }
                }
            }
        }.getOrDefault(emptyMap()).also { map = it }
    }

    /** the synonyms of [word], in the case of the word (Word -> Synonym, WORD -> SYNONYM) */
    fun synonyms(context: Context, word: String): List<String> {
        val clean = word.trim().trim('*', '"', '“', '”', '(', ')', '.', ',', '!', '?', '~', '…')
        if (clean.isEmpty()) return emptyList()
        val list = load(context)[clean.lowercase()] ?: return emptyList()
        return list.map { WritingText.matchCase(clean, it) }
    }

    /** words used [min] times or more, longest-used first, without the small ones like "the" or "and" */
    fun repeats(text: String, min: Int = 3): List<Pair<String, Int>> =
        Regex("[\\p{L}][\\p{L}'’]*").findAll(text).map { it.value.lowercase() }
            .filter { it.length >= 4 && it !in COMMON }
            .groupingBy { it }.eachCount()
            .filter { it.value >= min }
            .entries.sortedByDescending { it.value }.map { it.key to it.value }

    private val COMMON = setOf(
        "that", "this", "with", "have", "from", "they", "them", "their", "there", "then", "than", "were", "what", "when",
        "your", "yours", "will", "would", "could", "should", "just", "into", "about", "been", "also", "some", "only",
        "more", "very", "like", "it's", "i'm", "don't", "can't", "she's", "he's", "you're", "it’s", "i’m", "don’t",
        "her", "him", "his", "hers", "himself", "herself", "myself", "yourself", "because", "while", "where", "which",
        "who", "whom", "each", "other", "over", "under", "again", "still", "even", "back", "here", "after", "before",
    )
}
