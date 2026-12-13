// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * the names in a roleplay: [me] is the user's character, [partners] the others (up to [MAX_PARTNERS]); [id] links the
 * scene to its story (see [Story]), it is given when the story is first used
 */
data class Scene(val name: String, val me: String = "", val partners: List<String> = emptyList(), val id: String = "") {
    companion object {
        const val MAX_PARTNERS = 5
    }
}

/**
 * The scenes, saved in files/writing/scenes.json; only the user removes them. The chosen scene fills the names in the
 * sounds: {me}, {her} (the chosen partner), {other} (the next partner), {her1}…{her5} and {them} (all partners).
 */
object Scenes {
    private const val FILE = "scenes.json"

    data class State(val scenes: List<Scene>, val active: Int, val focus: Int) {
        val scene: Scene? get() = scenes.getOrNull(active)
    }

    private val cache = FileCache<State>()

    // the folder is made when a file is written
    private fun file(context: Context) = File(File(context.filesDir, "writing"), FILE)

    /** read again only when the file changed */
    fun load(context: Context): State = file(context).let { f -> cache.get(f) { read(f) } }

    private fun read(f: File): State {
        if (!f.isFile) return State(emptyList(), 0, 0)
        return try {
            val json = JSONObject(f.readText())
            val array = json.optJSONArray("scenes") ?: JSONArray()
            val scenes = (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                val partners = o.optJSONArray("partners") ?: JSONArray()
                Scene(o.optString("name"), o.optString("me"), (0 until partners.length()).map { partners.getString(it) }, o.optString("id"))
            }
            State(scenes, json.optInt("active"), json.optInt("focus"))
        } catch (e: Exception) {
            WritingFiles.keepBroken(f) // a copy stays, the next save would replace the file
            State(emptyList(), 0, 0)
        }
    }

    fun save(context: Context, state: State) {
        val json = JSONObject()
            .put("active", state.active)
            .put("focus", state.focus)
            .put("scenes", JSONArray(state.scenes.map { scene ->
                JSONObject().put("name", scene.name).put("me", scene.me).put("partners", JSONArray(scene.partners))
                    .apply { if (scene.id.isNotEmpty()) put("id", scene.id) }
            }))
        WritingFiles.write(file(context), json.toString(2))
    }

    /** how hot the active scene is for the chosen partner: 0 to [Story.MAX_HEAT], see [SceneStory.heat] */
    fun heat(context: Context): Int {
        val state = load(context)
        return Story.heat(state.scene, Story.of(context, state.scene), state.focus)
    }

    private val PLACEHOLDER = Regex("\\{(me|her|other|them|her[1-5]|paid|total|owed)\\}")

    /**
     * puts the names of the scene into [text]; without a name, a word that fits in its place. [money] fills {paid}
     * (the last payment), {total} (all paid) and {owed} (debts not paid), see [Ledger]
     */
    fun fill(text: String, scene: Scene?, focus: Int, money: Ledger.Amounts? = null): String {
        if (!text.contains('{')) return text
        val partners = scene?.partners.orEmpty().filter { it.isNotBlank() }
        val her = partners.getOrNull(focus.coerceIn(0, maxOf(0, partners.lastIndex)))
        val other = if (partners.size > 1) partners[(partners.indexOf(her) + 1) % partners.size] else null
        return PLACEHOLDER.replace(text) { match ->
            when (val key = match.groupValues[1]) {
                "paid" -> money?.paid ?: "the money"
                "total" -> money?.total ?: "all the money"
                "owed" -> money?.owed ?: "the rent"
                "me" -> scene?.me?.takeIf { it.isNotBlank() } ?: "baby"
                "her" -> her ?: "baby"
                "other" -> other ?: "her"
                "them" -> when (partners.size) {
                    0 -> "you two"
                    1 -> partners[0]
                    else -> partners.dropLast(1).joinToString(", ") + " and " + partners.last()
                }
                else -> partners.getOrNull(key.removePrefix("her").toInt() - 1) ?: "baby"
            }
        }
    }
}
