// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.SharedPreferences

/**
 * Spicy is on everywhere, except in the apps where the user turned it off: there the spicy lists of the writing tools
 * are hidden and crude words are not suggested.
 */
object SpicyApps {
    const val PREF = "writing_spicy_off_apps"

    @JvmStatic
    fun allowed(prefs: SharedPreferences, packageName: String?): Boolean =
        packageName.isNullOrEmpty() || packageName !in prefs.getStringSet(PREF, emptySet()).orEmpty()

    fun set(prefs: SharedPreferences, packageName: String?, allowed: Boolean) {
        if (packageName.isNullOrEmpty()) return
        val off = prefs.getStringSet(PREF, emptySet()).orEmpty().toMutableSet()
        if (allowed) off.remove(packageName) else off.add(packageName)
        prefs.edit().putStringSet(PREF, off).apply()
    }
}
