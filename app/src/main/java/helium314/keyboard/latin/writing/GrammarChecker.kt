// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.provider.UserDictionary
import helium314.keyboard.latin.utils.Log
import org.json.JSONArray
import java.util.Locale

/** a problem in the text; [start] and [end] are positions in the checked text */
data class GrammarIssue(val start: Int, val end: Int, val kind: String, val message: String, val suggestions: List<String>) {
    val isSpelling get() = kind == "Spelling"
}

/**
 * Spelling and grammar check on the phone with Harper; nothing is sent anywhere.
 * Slang, crude words, slurs, the personal dictionary and [extraWords] (e.g. character names) are never marked.
 * Not thread safe, use it from one thread.
 */
class GrammarChecker(private val context: Context) {
    private var handle = 0L
    private var handleKey = ""

    val isAvailable get() = Harper.load()

    /** problems in [text], sorted by position; empty if the check is not available */
    fun check(text: String, locale: Locale = Locale.US, extraWords: Collection<String> = emptyList()): List<GrammarIssue> {
        if (text.isBlank() || !isAvailable) return emptyList()
        val words = (allowedWords(context) + personalWords() + extraWords).joinToString("\n")
        val key = "${dialect(locale)}:${words.hashCode()}"
        if (handle == 0L || key != handleKey) {
            close()
            handle = Harper.nativeCreate(words, dialect(locale))
            handleKey = key
        }
        if (handle == 0L) return emptyList()
        return try {
            val json = JSONArray(Harper.nativeLint(handle, text))
            (0 until json.length()).map { i ->
                val o = json.getJSONObject(i)
                val suggestions = o.getJSONArray("suggestions")
                GrammarIssue(o.getInt("start"), o.getInt("end"), o.getString("kind"), o.getString("message"),
                    (0 until suggestions.length()).map { suggestions.getString(it) })
            }.filter { it.start in 0..it.end && it.end <= text.length }
                // chat style: slang like "af" or "ngl" is fine in lowercase
                .filterNot { it.kind == "Capitalization" && text.substring(it.start, it.end).lowercase() in allowedSet(context) }
                // moans made on purpose: "pleeease", "f-fuck", "mmmh"
                .filterNot { it.isSpelling && isMoan(text.substring(it.start, it.end)) }
        } catch (e: Exception) {
            Log.w(TAG, "grammar check failed", e)
            emptyList()
        }
    }

    fun close() {
        if (handle != 0L) Harper.nativeDestroy(handle)
        handle = 0L
    }

    private fun personalWords(): List<String> = try {
        context.contentResolver.query(UserDictionary.Words.CONTENT_URI, arrayOf(UserDictionary.Words.WORD), null, null, null)
            ?.use { c -> buildList { while (c.moveToNext()) c.getString(0)?.let { add(it) } } }.orEmpty()
    } catch (e: Exception) {
        emptyList()
    }

    companion object {
        private const val TAG = "GrammarChecker"
        @Volatile private var allowed: List<String>? = null

        private fun allowedWords(context: Context) = allowed ?: context.assets.open("writing/allowed_words.txt")
            .bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.also { allowed = it }

        @Volatile private var allowedLower: Set<String>? = null
        private fun allowedSet(context: Context) = allowedLower ?: allowedWords(context).map { it.lowercase() }.toSet().also { allowedLower = it }

        private val STRETCHED = Regex("(\\p{L})\\1\\1")
        private val STUTTER = Regex("^(\\p{L})-(\\p{L})", RegexOption.IGNORE_CASE)
        fun isMoan(word: String) = STRETCHED.containsMatchIn(word) ||
            STUTTER.find(word)?.let { it.groupValues[1].equals(it.groupValues[2], true) } == true

        private fun dialect(locale: Locale) = when (locale.country.uppercase()) {
            "GB", "IE", "NZ" -> 1
            "CA" -> 2
            "AU" -> 3
            "IN" -> 4
            else -> 0
        }
    }
}
