// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** a piece of clothing someone in the scene has [on], or took off */
data class Clothing(val item: String, val on: Boolean = true)

/** a secret and who knows it */
data class Secret(val text: String, val knownBy: List<String> = emptyList())

/** how a scene stands: what happened so far and how things are now */
data class SceneStory(
    /** what happened, newest last */
    val recap: List<String> = emptyList(),
    /** what each person wears now, by name */
    val wearing: Map<String, List<Clothing>> = emptyMap(),
    /** where each person is, by name */
    val places: Map<String, String> = emptyMap(),
    val secrets: List<Secret> = emptyList(),
)

/**
 * The story of each scene, saved in files/writing/story.json by the id of the scene. A deleted scene's story stays in
 * the file, only the user removes things.
 */
object Story {
    private const val FILE = "story.json"
    private val cache = FileCache<Map<String, SceneStory>>()

    private fun file(context: Context) = File(File(context.filesDir, "writing"), FILE)

    fun loadAll(context: Context): Map<String, SceneStory> = file(context).let { f -> cache.get(f) { read(f) } }

    /** the story of [scene], empty when it has none yet */
    fun of(context: Context, scene: Scene?): SceneStory =
        scene?.id?.takeIf { it.isNotEmpty() }?.let { loadAll(context)[it] } ?: SceneStory()

    /** changes the story of the scene with [id] */
    fun update(context: Context, id: String, change: (SceneStory) -> SceneStory) {
        val all = loadAll(context)
        WritingFiles.write(file(context), toJson(all + (id to change(all[id] ?: SceneStory()))).toString(2))
    }

    /** changes the story of the active scene */
    fun change(context: Context, change: (SceneStory) -> SceneStory) {
        update(context, sceneId(context, Scenes.load(context).active), change)
    }

    /** the id of the scene at [index] (or the active one), given and saved when it has none; makes a scene when there is none */
    fun sceneId(context: Context, index: Int): String {
        var state = Scenes.load(context)
        if (state.scenes.isEmpty()) state = Scenes.State(listOf(Scene(context.getString(R.string.writing_scene_default))), 0, 0)
        val i = if (index in state.scenes.indices) index else state.active.coerceIn(0, state.scenes.lastIndex)
        val scene = state.scenes[i]
        if (scene.id.isNotEmpty()) return scene.id
        val id = UUID.randomUUID().toString()
        Scenes.save(context, state.copy(scenes = state.scenes.toMutableList().also { it[i] = scene.copy(id = id) }))
        return id
    }

    /** the people of the scene, and others the story still has something of (e.g. after a name was changed) */
    fun people(scene: Scene?, story: SceneStory): List<String> =
        (listOfNotNull(scene?.me) + scene?.partners.orEmpty() + story.wearing.keys + story.places.keys)
            .filter { it.isNotBlank() }.distinct()

    /**
     * a short recap to paste, e.g. "So far: she let him in → they kissed. Mia: in the kitchen, wearing robe, bra off."
     * with the [last] events and where the people are and what they wear
     */
    fun recapText(scene: Scene?, story: SceneStory, last: Int = 5): String {
        val parts = mutableListOf<String>()
        val events = story.recap.filter { it.isNotBlank() }.takeLast(last)
        if (events.isNotEmpty()) parts.add("So far: " + events.joinToString(" → ") { it.trim().trimEnd('.') } + ".")
        people(scene, story).forEach { name ->
            val about = mutableListOf<String>()
            story.places[name]?.takeIf { it.isNotBlank() }?.let { about.add(it.trim()) }
            val clothes = story.wearing[name].orEmpty()
            clothes.filter { it.on }.takeIf { it.isNotEmpty() }?.let { on -> about.add("wearing " + on.joinToString(", ") { it.item }) }
            clothes.filter { !it.on }.takeIf { it.isNotEmpty() }?.let { off -> about.add(off.joinToString(", ") { it.item } + " off") }
            if (about.isNotEmpty()) parts.add("$name: " + about.joinToString(", ") + ".")
        }
        return parts.joinToString(" ")
    }

    private fun read(f: File): Map<String, SceneStory> {
        if (!f.isFile) return emptyMap()
        return try {
            fromJson(JSONObject(f.readText()))
        } catch (e: Exception) {
            WritingFiles.keepBroken(f) // a copy stays, the next save would replace the file
            emptyMap()
        }
    }

    fun toJson(all: Map<String, SceneStory>): JSONObject {
        val scenes = JSONObject()
        all.forEach { (id, story) -> scenes.put(id, storyJson(story)) }
        return JSONObject().put("scenes", scenes)
    }

    fun fromJson(json: JSONObject): Map<String, SceneStory> {
        val scenes = json.optJSONObject("scenes") ?: return emptyMap()
        return scenes.keys().asSequence().associateWith { id -> story(scenes.getJSONObject(id)) }
    }

    private fun storyJson(story: SceneStory) = JSONObject()
        .put("recap", JSONArray(story.recap))
        .put("wearing", JSONObject().apply {
            story.wearing.forEach { (name, clothes) ->
                put(name, JSONArray(clothes.map { JSONObject().put("item", it.item).put("on", it.on) }))
            }
        })
        .put("places", JSONObject(story.places as Map<*, *>))
        .put("secrets", JSONArray(story.secrets.map { JSONObject().put("text", it.text).put("knownBy", JSONArray(it.knownBy)) }))

    // every field may be missing: older files, or one changed by hand
    private fun story(o: JSONObject) = SceneStory(
        recap = strings(o.optJSONArray("recap")),
        wearing = o.optJSONObject("wearing")?.let { w ->
            w.keys().asSequence().associateWith { name ->
                objects(w.optJSONArray(name)).map { Clothing(it.optString("item"), it.optBoolean("on", true)) }
            }
        }.orEmpty(),
        places = o.optJSONObject("places")?.let { p -> p.keys().asSequence().associateWith { p.optString(it) } }.orEmpty(),
        secrets = objects(o.optJSONArray("secrets")).map { Secret(it.optString("text"), strings(it.optJSONArray("knownBy"))) },
    )

    private fun strings(array: JSONArray?) = array?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    private fun objects(array: JSONArray?) = array?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
}
