// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject

/**
 * How the story stood, shown when the panel opens and its scene was not used for a while. When each scene was used last
 * is kept in the preferences by its id.
 */
object WhereWereWe {
    const val PREF = "writing_where_were_we"
    private const val PREF_USED = "writing_scenes_used"
    const val AFTER_MILLIS = 3 * 60 * 60 * 1000L
    private const val EVENTS = 3

    /** the parts of the box, empty or null when there is nothing */
    data class Summary(val events: List<String>, val heat: Int, val people: String, val plan: Plan?, val owed: Double, val note: String)

    /** when the active scene was used last, if that is long enough ago and there is a story to come back to; else null */
    fun lastUsed(context: Context, now: Long = System.currentTimeMillis()): Long? {
        val prefs = context.prefs()
        if (!prefs.getBoolean(PREF, true) || WritingLock.isLocked(prefs) || WritingLock.isPanic(prefs)) return null
        val scene = Scenes.load(context).scene?.takeIf { it.id.isNotEmpty() } ?: return null
        val used = used(prefs)[scene.id] ?: return null
        return used.takeIf { now - it >= AFTER_MILLIS && hasStory(scene, Story.of(context, scene)) }
    }

    /** when the scene with [id] was used last before the panel was opened, null when it never was */
    fun usedAt(context: Context, id: String): Long? = used(context.prefs())[id]

    /** the scenes with [ids] are used now */
    fun setUsed(context: Context, ids: Collection<String>, now: Long = System.currentTimeMillis()) {
        val prefs = context.prefs()
        // not of scenes that are gone
        val known = Scenes.load(context).scenes.mapTo(HashSet()) { it.id }
        val times = (used(prefs) + ids.filter { it.isNotEmpty() }.associateWith { now }).filterKeys { it in known }
        prefs.edit().putString(PREF_USED, JSONObject(times as Map<*, *>).toString()).apply()
    }

    /** the heat alone is no story */
    fun hasStory(scene: Scene?, story: SceneStory): Boolean = Story.recapText(scene, story).isNotEmpty() ||
        story.timeline.any { !it.done } || Ledger.owed(story) > 0 || Consequences.now(story).isNotEmpty()

    /** [note] is the recap in the notes of the partner */
    fun summary(scene: Scene?, story: SceneStory, focus: Int, note: String, now: Long = System.currentTimeMillis()): Summary = Summary(
        events = story.recap.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(EVENTS),
        heat = Story.heat(scene, story, focus),
        people = Story.recapText(scene, story.copy(recap = emptyList())),
        plan = story.timeline.firstOrNull { !it.done && !Consequences.isDue(it.dueWhen, now) },
        owed = Ledger.owed(story),
        note = note.trim(),
    )

    private fun used(prefs: SharedPreferences): Map<String, Long> = try {
        val json = JSONObject(prefs.getString(PREF_USED, null) ?: "{}")
        json.keys().asSequence().associateWith { json.getLong(it) }
    } catch (e: Exception) {
        emptyMap()
    }
}
