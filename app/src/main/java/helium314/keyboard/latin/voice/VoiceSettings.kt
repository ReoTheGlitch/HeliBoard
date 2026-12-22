// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.content.SharedPreferences
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings

/** the settings of voice typing, see VoiceScreen */
object VoiceSettings {
    enum class Mode { BUILT_IN, OTHER }
    /** codes for whisper; auto lets whisper find the language */
    enum class Language(val code: String) { AUTO("auto"), ENGLISH("en"), ARABIC("ar") }

    fun mode(prefs: SharedPreferences) =
        Mode.entries.firstOrNull { it.name == prefs.getString(Settings.PREF_VOICE_MODE, Defaults.PREF_VOICE_MODE) } ?: Mode.OTHER

    fun isBuiltIn(prefs: SharedPreferences) = mode(prefs) == Mode.BUILT_IN

    fun language(prefs: SharedPreferences) =
        Language.entries.firstOrNull { it.name == prefs.getString(Settings.PREF_VOICE_LANGUAGE, Defaults.PREF_VOICE_LANGUAGE) } ?: Language.AUTO

    fun setLanguage(prefs: SharedPreferences, language: Language) =
        prefs.edit().putString(Settings.PREF_VOICE_LANGUAGE, language.name).apply()

    fun model(prefs: SharedPreferences) =
        VoiceModel.fromName(prefs.getString(Settings.PREF_VOICE_MODEL, Defaults.PREF_VOICE_MODEL)) ?: VoiceModel.DEFAULT

    fun useChatWords(prefs: SharedPreferences) = prefs.getBoolean(Settings.PREF_VOICE_CHAT_WORDS, Defaults.PREF_VOICE_CHAT_WORDS)

    /** the model to use: the chosen one when it is downloaded, else any downloaded one, else null */
    fun usableModel(prefs: SharedPreferences, store: VoiceModelStore): VoiceModel? {
        val chosen = model(prefs)
        if (store.isInstalled(chosen)) return chosen
        return store.installed().lastOrNull()
    }
}
