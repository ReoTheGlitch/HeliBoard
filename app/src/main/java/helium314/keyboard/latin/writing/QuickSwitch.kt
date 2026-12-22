// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject

/**
 * One tap for a partner chooses her scene and points {her} to her, so the story, sounds, cards and AI follow. The last
 * partner of each app and the last scene with each partner are kept in the preferences, as ids.
 */
object QuickSwitch {
    private const val PREF_APP_PARTNERS = "writing_app_partners"
    private const val PREF_PARTNER_SCENES = "writing_partner_scenes"
    private const val SEPARATOR = '|'

    private fun same(a: String, b: String) = a.trim().equals(b.trim(), true)

    /** where [name] is in the partners of [scene], see [Names.matching]; -1 if not */
    fun indexOf(scene: Scene?, name: String): Int {
        val names = scene?.partners ?: return -1
        return Names.matching(name, names.indices.toList()) { listOf(names[it]) }.firstOrNull() ?: -1
    }

    /** the scenes of [partner], as positions in [scenes]: the ones of her notes, else the ones with her name */
    fun scenesOf(partner: Partner, scenes: List<Scene>): List<Int> {
        val hers = scenes.indices.filter { i -> partner.scenes.any { it.isNotBlank() && same(it, scenes[i].name) } }
        return hers.ifEmpty { scenes.indices.filter { indexOf(scenes[it], partner.name) >= 0 } }
    }

    /**
     * [state] with the scene of [partner] ([lastScene] is the id of the one last used with her, else the current one if
     * it is hers, else the first) and the focus on her; null when she has no scene
     */
    fun switched(state: Scenes.State, partner: Partner, lastScene: String?): Scenes.State? {
        val hers = scenesOf(partner, state.scenes)
        if (hers.isEmpty()) return null
        val scene = hers.firstOrNull { !lastScene.isNullOrEmpty() && state.scenes[it].id == lastScene }
            ?: state.active.takeIf { it in hers } ?: hers.first()
        val focus = indexOf(state.scenes[scene], partner.name)
        return state.copy(active = scene, focus = if (focus >= 0) focus else if (scene == state.active) state.focus else 0)
    }

    /**
     * Who is written with in [app] now: the one chosen last there ([last], an id, with [place] if she has no scene),
     * unless another scene or name was chosen since; then the one {her} is, or whose scene it is, if she can be in this
     * app. Null when it is not clear.
     */
    fun current(state: Scenes.State, partners: List<Partner>, app: String?, last: String?): Partner? {
        partners.firstOrNull { it.id == last?.substringBefore(SEPARATOR) }?.let { p ->
            val hers = scenesOf(p, state.scenes)
            val focus = indexOf(state.scene, p.name)
            if (state.active in hers && (focus < 0 || focus == state.focus)) return p
            // without a scene she is the one as long as the scene and the name stay as they were
            if (hers.isEmpty() && last?.substringAfter(SEPARATOR, "") == place(state)) return p
        }
        val here = Partners.ordered(partners, app).filter { app == null || it.apps.isEmpty() || app in it.apps }
        return here.firstOrNull { indexOf(state.scene, it.name).let { i -> i >= 0 && i == state.focus } }
            ?: here.firstOrNull { app != null && app in it.apps && state.active in scenesOf(it, state.scenes) && indexOf(state.scene, it.name) < 0 }
    }

    /** the active scene and who {her} is there, kept with a partner without a scene */
    private fun place(state: Scenes.State) = state.scene?.id.orEmpty() + SEPARATOR + state.scene?.partners?.getOrNull(state.focus).orEmpty()

    fun current(context: Context, app: String?): Partner? =
        current(Scenes.load(context), Partners.load(context), app, app?.let { map(context.prefs(), PREF_APP_PARTNERS)[it] })

    /** chooses [partner] and her scene in [app]; false when she has no scene, then the scene stays */
    fun switchTo(context: Context, app: String?, partner: Partner): Boolean {
        val prefs = context.prefs()
        val state = switched(Scenes.load(context), partner, map(prefs, PREF_PARTNER_SCENES)[partner.id])
        if (state == null) {
            if (app == null) return false
            val now = Scenes.load(context)
            if (now.scene != null) Story.sceneId(context, now.active) // the place needs the id
            put(prefs, PREF_APP_PARTNERS, app, partner.id + SEPARATOR + place(Scenes.load(context)))
            return false
        }
        if (app != null) put(prefs, PREF_APP_PARTNERS, app, partner.id)
        Scenes.save(context, state)
        put(prefs, PREF_PARTNER_SCENES, partner.id, Story.sceneId(context, state.active))
        StoryApps.remember(context, app)
        return true
    }

    /** the focus on the last partner of [app] in the active scene of [state], null when she is not in it */
    fun focusIn(context: Context, app: String, state: Scenes.State): Int? {
        val last = map(context.prefs(), PREF_APP_PARTNERS)[app] ?: return null
        val partner = Partners.get(context, last.substringBefore(SEPARATOR)) ?: return null
        // she has no scene: who {her} was then
        val name = last.substringAfter(SEPARATOR, "").takeIf { it.substringBefore(SEPARATOR) == state.scene?.id }?.substringAfter(SEPARATOR)
        return indexOf(state.scene, name ?: partner.name).takeIf { it >= 0 }
    }

    /** when the panel closes in [app]: remembers who was written with, and in which scene, also when they were chosen one by one */
    fun onClose(context: Context, app: String?) {
        if (app == null) return
        val partner = current(context, app) ?: return
        val prefs = context.prefs()
        val state = Scenes.load(context)
        val hers = scenesOf(partner, state.scenes)
        if (hers.isEmpty()) return // kept with its place already
        put(prefs, PREF_APP_PARTNERS, app, partner.id)
        if (state.active in hers)
            put(prefs, PREF_PARTNER_SCENES, partner.id, Story.sceneId(context, state.active))
    }

    private fun map(prefs: SharedPreferences, key: String): Map<String, String> = try {
        val json = JSONObject(prefs.getString(key, null) ?: "{}")
        json.keys().asSequence().associateWith { json.getString(it) }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun put(prefs: SharedPreferences, key: String, name: String, value: String) {
        val map = map(prefs, key)
        if (map[name] != value) prefs.edit().putString(key, JSONObject((map + (name to value)) as Map<*, *>).toString()).apply()
    }
}
