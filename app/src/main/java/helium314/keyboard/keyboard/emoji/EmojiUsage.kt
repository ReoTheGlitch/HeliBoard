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

    @JvmStatic
    fun getCounts(): MutableMap<String, Int> {
        val pref = prefs.getString(Settings.PREF_EMOJI_USAGE_COUNTS, Defaults.PREF_EMOJI_USAGE_COUNTS)
        if (pref.isNullOrEmpty()) return mutableMapOf()
        return runCatching { Json.decodeFromString<MutableMap<String, Int>>(pref) }.getOrNull() ?: mutableMapOf()
    }

    private fun setCounts(counts: Map<String, Int>) {
        prefs.edit { putString(Settings.PREF_EMOJI_USAGE_COUNTS, Json.encodeToString(counts)) }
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

    /** the [count] most used emojis, most used first. Ties go to the emoji that reached the count first. */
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
