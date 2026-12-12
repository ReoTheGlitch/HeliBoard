// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import androidx.core.content.edit
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.json.Json

/**
 * counts how often each emoji was typed from the emoji keyboard, for the most-used row.
 * There are only a few thousand emojis, so nothing is ever dropped automatically.
 */
object EmojiUsage {
    private val prefs get() = Settings.getCurrentContext().prefs()

    // the decoded counts of the last read or written setting, so typing an emoji does not decode them every time
    private var cachedPref: String? = null
    private var cachedCounts: Map<String, Int> = emptyMap()

    @JvmStatic
    @Synchronized
    fun getCounts(): MutableMap<String, Int> {
        val pref = prefs.getString(Settings.PREF_EMOJI_USAGE_COUNTS, Defaults.PREF_EMOJI_USAGE_COUNTS)
        if (pref.isNullOrEmpty()) return mutableMapOf()
        // the same string object while the setting is unchanged; a copy, so the cached counts are never changed
        if (pref === cachedPref) return LinkedHashMap(cachedCounts)
        val counts = runCatching { Json.decodeFromString<MutableMap<String, Int>>(pref) }.getOrNull() ?: return mutableMapOf()
        cachedPref = pref
        cachedCounts = LinkedHashMap(counts)
        return counts
    }

    @Synchronized
    private fun setCounts(counts: Map<String, Int>) {
        val pref = Json.encodeToString(counts)
        prefs.edit { putString(Settings.PREF_EMOJI_USAGE_COUNTS, pref) }
        cachedPref = pref
        cachedCounts = LinkedHashMap(counts)
    }

    @JvmStatic
    fun add(emoji: String) {
        if (emoji.isEmpty()) return
        val counts = getCounts()
        counts[emoji] = (counts[emoji] ?: 0) + 1
        setCounts(counts)
    }

    @JvmStatic
    fun addCodepoint(emoji: Int) {
        if (emoji > 0) add(StringUtils.newSingleCodePointString(emoji))
    }

    /** the [count] most used emojis, most used first. Ties go to the emoji that was typed first ever. */
    @JvmStatic
    fun getTop(count: Int): List<String> =
        getCounts().entries.sortedByDescending { it.value }.take(count).map { it.key }

    @JvmStatic
    fun clear() {
        setCounts(emptyMap())
    }

    @JvmStatic
    fun remove(emoji: String) {
        val counts = getCounts()
        if (counts.remove(emoji) != null) setCounts(counts)
    }

    @JvmStatic
    fun removeCodepoint(emoji: Int) {
        if (emoji > 0) remove(StringUtils.newSingleCodePointString(emoji))
    }
}
