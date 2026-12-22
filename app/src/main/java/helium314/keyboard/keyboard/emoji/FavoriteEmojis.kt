// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import androidx.core.content.edit
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlinx.serialization.json.Json

/** the emojis the user marked with a star, newest first. They are only removed by the user. */
object FavoriteEmojis {
    const val MAX_COUNT = 500

    private val prefs get() = Settings.getCurrentContext().prefs()

    @JvmStatic
    fun get(): MutableList<String> {
        val pref = prefs.getString(Settings.PREF_FAVORITE_EMOJIS, Defaults.PREF_FAVORITE_EMOJIS)
        if (pref.isNullOrEmpty()) return mutableListOf()
        return runCatching { Json.decodeFromString<MutableList<String>>(pref) }.getOrNull() ?: mutableListOf()
    }

    private fun set(emojis: List<String>) {
        prefs.edit { putString(Settings.PREF_FAVORITE_EMOJIS, Json.encodeToString(emojis)) }
    }

    /** returns false if there are too many favorites already */
    @JvmStatic
    fun add(emoji: String): Boolean {
        if (emoji.isEmpty()) return false
        val favorites = get()
        if (emoji in favorites) return true
        if (favorites.size >= MAX_COUNT) return false
        favorites.add(0, emoji)
        set(favorites)
        return true
    }

    @JvmStatic
    fun remove(emoji: String) {
        val favorites = get()
        if (favorites.removeAll { it == emoji }) set(favorites)
    }

    @JvmStatic
    fun contains(emoji: String) = emoji in get()
}
