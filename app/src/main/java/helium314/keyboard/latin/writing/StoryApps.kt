// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject

/**
 * The scene last used in each app: when the writing tools open in another app than last time, its scene is chosen
 * again. Kept in the preferences as app → scene id. The own editors are no app: a scene made or chosen there is for the
 * app they were opened from.
 */
object StoryApps {
    const val PREF = "writing_story_per_app"
    private const val PREF_SCENES = "writing_story_app_scenes"
    private const val PREF_LAST_APP = "writing_story_last_app"

    fun enabled(context: Context) = context.prefs().getBoolean(PREF, true)

    /** when the panel opens in [app]: back to the scene last used there; the new scene, or null when it stays */
    fun onOpen(context: Context, app: String?): Scene? {
        if (app == null || app == context.packageName || !enabled(context)) return null
        val prefs = context.prefs()
        val lastApp = prefs.getString(PREF_LAST_APP, null)
        prefs.edit().putString(PREF_LAST_APP, app).apply()
        // the same app as last time: a scene picked in between (like in the scene editor) stays
        if (lastApp == app) return null
        val old = Scenes.load(context)
        val index = scenes(prefs)[app]?.let { id -> old.scenes.indexOfFirst { it.id == id } } ?: -1
        val changed = index >= 0 && index != old.active
        val state = if (changed) old.copy(active = index, focus = 0) else old
        // and to the partner last chosen there
        val new = state.copy(focus = QuickSwitch.focusIn(context, app, state) ?: state.focus)
        if (new != old) Scenes.save(context, new)
        return if (changed) new.scene else null
    }

    /** when the panel closes in [app]: remembers the scene used there */
    fun onClose(context: Context, app: String?) = remember(context, app)

    /** the active scene is the one of [app] from now on */
    fun remember(context: Context, app: String?) {
        if (app == null || app == context.packageName || !enabled(context) || Scenes.load(context).scenes.isEmpty()) return
        val id = Story.sceneId(context, Scenes.load(context).active)
        val prefs = context.prefs()
        val scenes = scenes(prefs)
        if (scenes[app] == id) return
        prefs.edit().putString(PREF_SCENES, JSONObject((scenes + (app to id)) as Map<*, *>).toString()).apply()
    }

    private fun scenes(prefs: SharedPreferences): Map<String, String> = try {
        val json = JSONObject(prefs.getString(PREF_SCENES, null) ?: "{}")
        json.keys().asSequence().associateWith { json.getString(it) }
    } catch (e: Exception) {
        emptyMap()
    }
}
