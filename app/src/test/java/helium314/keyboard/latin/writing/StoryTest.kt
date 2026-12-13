// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class StoryTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val dir get() = File(context.filesDir, "writing")

    private val full = SceneStory(
        recap = listOf("she let him in", "they kissed"),
        wearing = mapOf("Mia" to listOf(Clothing("robe"), Clothing("bra", on = false))),
        places = mapOf("Mia" to "in the kitchen", "Jake" to "on the couch"),
        secrets = listOf(Secret("dad is away all week", listOf("Mia"))),
    )

    @Test
    fun roundTrip() {
        val all = mapOf("a" to full, "b" to SceneStory())
        assertEquals(all, Story.fromJson(JSONObject(Story.toJson(all).toString())))
        Story.update(context, "a") { full }
        assertEquals(full, Story.loadAll(context)["a"])
        Story.update(context, "a") { it.copy(recap = it.recap + "she gave in") }
        assertEquals(listOf("she let him in", "they kissed", "she gave in"), Story.loadAll(context)["a"]!!.recap)
    }

    @Test
    fun oldFilesLoad() {
        // a scenes.json from before the stories: no ids
        dir.mkdirs()
        File(dir, "scenes.json").writeText("""{"active":0,"focus":0,"scenes":[{"name":"Night out","me":"Jake","partners":["Mia"]}]}""")
        val state = Scenes.load(context)
        assertEquals(Scene("Night out", "Jake", listOf("Mia")), state.scene)
        assertEquals(SceneStory(), Story.of(context, state.scene))
        // the id is given once and kept
        val id = Story.sceneId(context, 0)
        assertTrue(id.isNotEmpty())
        assertEquals(id, Scenes.load(context).scene!!.id)
        assertEquals(id, Story.sceneId(context, 0))
        assertEquals(listOf("Mia"), Scenes.load(context).scene!!.partners)
        // a story with only some of the fields
        File(dir, "story.json").writeText("""{"scenes":{"$id":{"recap":["hi"]}}}""")
        assertEquals(SceneStory(recap = listOf("hi")), Story.of(context, Scenes.load(context).scene))
    }

    @Test
    fun noSceneYet() {
        Story.change(context) { it.copy(recap = listOf("first")) }
        val scene = Scenes.load(context).scene!!
        assertEquals(listOf("first"), Story.of(context, scene).recap)
    }

    @Test
    fun recap() {
        val scene = Scene("s", "Jake", listOf("Mia"))
        assertEquals("So far: she let him in → they kissed. Jake: on the couch. Mia: in the kitchen, wearing robe, bra off.",
            Story.recapText(scene, full))
        assertEquals("", Story.recapText(scene, SceneStory()))
        val long = SceneStory(recap = (1..9).map { "e$it." })
        assertEquals("So far: e5 → e6 → e7 → e8 → e9.", Story.recapText(null, long))
    }

    @Test
    fun lists() {
        with(StoryEditActivity) {
            assertEquals(listOf("a", "x"), listOf("a", "b").with(1, "x"))
            assertEquals(listOf("a", "b", "x"), listOf("a", "b").with(-1, "x"))
            assertEquals(listOf("b"), listOf("a", "b").without(0))
        }
    }
}
