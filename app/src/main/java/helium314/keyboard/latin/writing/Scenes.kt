// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * the names in a roleplay: [me] is the user's character, [partners] the others (up to [MAX_PARTNERS]); [id] links the
 * scene to its story (see [Story]), it is given when the story is first used. A copy (see [SceneCopy]) has the id of the
 * scene it was made [from], and the name of the first one ([fromName]), which its story bible can go by; one that goes on
 * from a chapter also has the id of that ([fromChapter], missing in older files).
 */
data class Scene(val name: String, val me: String = "", val partners: List<String> = emptyList(), val id: String = "",
                 val from: String = "", val fromName: String = "", val fromChapter: String = "") {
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
            val scenes = (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val partners = o.optJSONArray("partners") ?: JSONArray()
                Scene(o.optString("name"), o.optString("me"), (0 until partners.length()).map { partners.optString(it) }, o.optString("id"),
                    o.optString("from"), o.optString("fromName"), o.optString("fromChapter"))
            }
            cleaned(State(scenes, json.optInt("active"), json.optInt("focus")))
        } catch (e: Exception) {
            WritingFiles.keepBroken(f) // a copy stays, the next save would replace the file
            State(emptyList(), 0, 0)
        }
    }

    /** [state] without empty names, which {her1} and the focus would count, and with a scene and focus that exist */
    fun cleaned(state: State): State {
        val active = state.active.coerceIn(0, maxOf(0, state.scenes.lastIndex))
        val her = state.scenes.getOrNull(active)?.partners?.getOrNull(state.focus)
        val scenes = state.scenes.map { scene -> scene.copy(partners = scene.partners.filter { it.isNotBlank() }) }
        return State(scenes, active, scenes.getOrNull(active)?.partners.orEmpty().indexOf(her).coerceAtLeast(0))
    }

    /** where the focus goes when the partners change from [old] to [new]: it stays on her, also with a new name in her place */
    fun movedFocus(old: List<String>, new: List<String>, focus: Int): Int {
        val moved = new.indexOf(old.getOrNull(focus))
        if (moved >= 0) return moved
        return if (old.size == new.size && focus in new.indices) focus else 0
    }

    fun save(context: Context, state: State) {
        val json = JSONObject()
            .put("active", state.active)
            .put("focus", state.focus)
            .put("scenes", JSONArray(state.scenes.map { scene ->
                JSONObject().put("name", scene.name).put("me", scene.me).put("partners", JSONArray(scene.partners))
                    .apply {
                        if (scene.id.isNotEmpty()) put("id", scene.id)
                        if (scene.from.isNotEmpty()) put("from", scene.from)
                        if (scene.fromName.isNotEmpty()) put("fromName", scene.fromName)
                        if (scene.fromChapter.isNotEmpty()) put("fromChapter", scene.fromChapter)
                    }
            }))
        WritingFiles.save(context, file(context), json.toString(2))
    }

    /** how hot the active scene is for the chosen partner: 0 to [Story.MAX_HEAT], see [SceneStory.heat] */
    fun heat(context: Context): Int {
        val state = load(context)
        return Story.heat(state.scene, Story.of(context, state.scene), state.focus)
    }

    /**
     * [state] with [name] as a partner of the chosen scene, or a new scene [newScene] with it when there is none;
     * null when the name is in the scene already or the scene is full.
     */
    fun addPartner(state: State, name: String, newScene: String): State? {
        val scene = state.scene ?: return withScene(state, Scene(newScene, partners = listOf(name)))
        val partners = scene.partners.filter { it.isNotBlank() }
        if (partners.any { it.equals(name, true) } || partners.size >= Scene.MAX_PARTNERS) return null
        return state.copy(scenes = state.scenes.toMutableList().also { it[state.active] = scene.copy(partners = partners + name) })
    }

    /** [state] with [scene] added (replacing one of the same name, whose story and place in the [StoryPaths] it keeps) and chosen */
    fun withScene(state: State, scene: Scene): State {
        val index = state.scenes.indexOfFirst { it.name == scene.name }
        val old = state.scenes.getOrNull(index)
        val scenes = state.scenes.filterIndexed { i, _ -> i != index } + // only one, others of this name have stories too
            scene.copy(id = scene.id.ifEmpty { old?.id.orEmpty() }, me = scene.me.ifEmpty { old?.me.orEmpty() }).let {
                if (old == null || it.id != old.id) it else it.copy(from = old.from, fromName = old.fromName, fromChapter = old.fromChapter)
            }
        return State(scenes, scenes.lastIndex, 0)
    }

    /**
     * The scenes of an editor ([mine], opened with [base]) and what else was saved in the meantime ([saved], e.g. a
     * partner added in the panel while the editor was open): what was not changed in the editor is taken as it is saved,
     * an added partner stays, and a new scene is added. All scenes have an id.
     */
    fun merge(base: List<Scene>, mine: List<Scene>, saved: List<Scene>): List<Scene> {
        val before = base.associateBy { it.id }
        val now = saved.associateBy { it.id }
        val merged = mine.map { scene ->
            val old = before[scene.id]
            val other = now[scene.id]
            when {
                old == null || other == null -> scene
                scene == old -> other
                else -> scene.copy(name = if (scene.name == old.name) other.name else scene.name, me = if (scene.me == old.me) other.me else scene.me,
                    partners = if (scene.partners == old.partners) other.partners
                        else (scene.partners + (other.partners - old.partners.toSet())).distinct().take(Scene.MAX_PARTNERS))
            }
        }
        val known = before.keys + mine.map { it.id }
        return merged + saved.filter { it.id !in known }
    }

    /** names changed in a scene, old to new: only where the old name is gone and the new one was not there */
    fun renamed(old: List<String>, new: List<String>): Map<String, String> = old.zip(new)
        .filter { (o, n) -> o.isNotBlank() && n.isNotBlank() && o != n && o !in new && n !in old }.toMap()

    /** [name], or with a number when a scene has that name already: "Mia 2" */
    fun uniqueName(state: State, name: String): String {
        val names = state.scenes.map { it.name }.toSet()
        return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { it !in names }
    }

    /** a scene for a story bible: its title, your character and the names of its characters */
    fun fromBible(bible: Card, all: List<Card>, defaultName: String): Scene = Scene(
        bible.title.trim().ifEmpty { defaultName },
        bible.fields["me"]?.trim().orEmpty(),
        bible.cast.mapNotNull { id -> all.firstOrNull { it.id == id }?.title }.take(Scene.MAX_PARTNERS),
    )

    private val PLACEHOLDER = Regex("\\{(me|her|other|them|her[1-5]|paid|total|owed|cash)\\}")

    /**
     * puts the names of the scene into [text]; without a name, a word that fits in its place. [money] fills {paid}
     * (the last payment), {total} (all paid), {owed} (debts not paid) and {cash} (not spent yet), see [Ledger]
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
                "cash" -> money?.cash ?: "what she has"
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
