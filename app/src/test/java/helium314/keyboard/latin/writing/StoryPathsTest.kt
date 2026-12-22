// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** the scenes, chapters and copies as a tree */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h560dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoryPathsTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @After fun noPin() = WritingLock.removePin(context.prefs())

    private fun chapter(id: String, scene: Scene, date: Long = 0) = ChapterInfo(id, "Ch $id", date, scene)
    /** "-" for each level, "*" for the current one, "?" for a deleted one */
    private fun tree(scenes: List<Scene>, chapters: List<ChapterInfo> = emptyList(), active: Int = 0) =
        StoryPaths.rows(scenes, active, chapters.sortedByDescending { it.date }).map {
            "-".repeat(it.depth) + it.name + (if (it.current) "*" else "") + (if (it.gone) "?" else "") + if (it.from.isEmpty()) "" else " <" + it.from
        }

    private val rent = Scene("Rent", id = "r")

    @Test fun branches() {
        val scenes = listOf(Scene("Party", id = "p"), rent.copy(name = "Rent now"), Scene("Copy", id = "c", from = "r", fromName = "Rent"),
            Scene("On", id = "o", from = "r", fromName = "Rent", fromChapter = "1"), Scene("Copy 2", id = "c2", from = "c", fromName = "Rent"))
        val chapters = listOf(chapter("1", rent, 1), chapter("2", rent, 2), chapter("3", scenes[3], 3))
        assertEquals(listOf("Party", "Rent now", "-Ch 1", "--On* <Ch 1", "---Ch 3", "-Ch 2", "-Copy <Rent now", "--Copy 2 <Copy"), tree(scenes, chapters, 3))
        // the chapter was deleted, or an old file does not know it
        assertEquals(listOf("Party*", "Rent now", "-Ch 2", "-Copy <Rent now", "--Copy 2 <Copy", "-On <Rent now", "--Ch 3"), tree(scenes, chapters.drop(1)))
    }

    @Test fun deleted() {
        val copies = listOf(Scene("A", id = "a", from = "r", fromName = "Rent"), Scene("Other", id = "x"), Scene("B", id = "b", from = "r", fromName = "Rent"))
        // nothing is left of it but the name; without that one it is still the same
        assertEquals(listOf("Rent?", "-A* <Rent", "-B <Rent", "Other"), tree(copies))
        assertEquals(listOf("?", "-A*", "-B", "Other"), tree(copies.map { it.copy(fromName = "") }))
        // its chapters are there, and they know that it was a copy too
        val gone = rent.copy(from = "x", name = "Rent (what if)")
        assertEquals(listOf("Other", "-Rent (what if)? <Other", "--Ch 1", "---A* <Ch 1", "--B <Rent (what if)"),
            tree(listOf(copies[0].copy(fromChapter = "1")) + copies.drop(1), listOf(chapter("1", gone))))
        // only chapters
        assertEquals(listOf("Rent?", "-Ch 1"), tree(emptyList(), listOf(chapter("1", rent))))
        assertEquals(emptyList(), tree(emptyList()))
    }

    @Test fun oddLinks() {
        // no ids in old files, the same id twice, circles, itself
        assertEquals(listOf("Old*", "Old"), tree(listOf(Scene("Old"), Scene("Old"))))
        assertEquals(listOf("One*", "-Ch 1", "Two"), tree(listOf(Scene("One", id = "s"), Scene("Two", id = "s")), listOf(chapter("1", Scene("One", id = "s")))))
        assertEquals(listOf("A*", "-C <A", "--B <C", "Self"), tree(listOf(Scene("A", id = "a", from = "b"), Scene("B", id = "b", from = "c"),
            Scene("C", id = "c", from = "a"), Scene("Self", id = "s", from = "s"))))
        // from its own chapter
        assertEquals(listOf("Rent*", "-Ch 1"), tree(listOf(rent.copy(fromChapter = "1")), listOf(chapter("1", rent))))
        assertEquals(listOf("Other*", "x?", "-Ch 1", "y?", "-Ch 2"),
            tree(listOf(Scene("Other", id = "o")), listOf(chapter("1", Scene("x"), 2), chapter("2", Scene("y"), 1))))
    }

    @Test fun many() {
        // a long chain and a wide one, everything is there once
        val chain = List(2000) { Scene("S$it", id = "$it", from = if (it == 0) "" else "${it - 1}") }
        val chapters = List(500) { chapter("c$it", chain[it % 10], it.toLong()) }
        val rows = StoryPaths.rows(chain, 1999, chapters)
        assertEquals(2500, rows.size)
        assertEquals(2500, rows.map { it.chapter?.id ?: it.name }.distinct().size)
        assertEquals(1999, rows.last { it.current }.depth)
        assertEquals(301, StoryPaths.rows(List(300) { Scene("S", id = "$it", from = "gone") }, 0, emptyList()).size)
    }

    /** the links as they are made and saved */
    @Test fun fromTheScenes() {
        Scenes.save(context, Scenes.State(listOf(rent), 0, 0))
        val story = SceneStory(recap = listOf("a"))
        Story.update(context, "r") { story }
        val first = Diary.create(context, rent, story, 1000)!!
        val on = Diary.continueFrom(context, Diary.load(context, first)!!, null)
        assertEquals(first, Scenes.load(context).scene!!.fromChapter)
        val third = Diary.create(context, on, story, 2000)!!
        assertEquals(on, Diary.load(context, third)!!.info.scene)
        assertEquals(on, Diary.list(context).first().scene)
        // a copy of it is made from the scene, not from the chapter
        assertEquals("", SceneCopy.whatIf(context, null).fromChapter)
        val state = Scenes.load(context)
        assertEquals(listOf("Rent", "-Chapter 1", "--Rent (continued) <Chapter 1", "---Chapter 1", "---Rent (what if)* <Rent (continued)"),
            tree(state.scenes, Diary.list(context), state.active))
        // like it was saved before
        val file = File(context.filesDir, "writing/scenes.json")
        assertFalse("fromChapter" in JSONObject(file.readText()).getJSONArray("scenes").getJSONObject(0).toString())
    }

    // ---------- the page ----------
    private fun settle() = repeat(4) {
        shadowOf(Looper.getMainLooper()).idleFor(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        Diary.executor.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private val Activity.shown get() = views(window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }
    private val Activity.list get() = views(window.decorView).filterIsInstance<ListView>().single()
    private fun Activity.tap(label: String) {
        val i = (0 until list.count).firstOrNull { (list.adapter.getItem(it) as? StoryPaths.Row)?.name == label }
        if (i != null) list.performItemClick(list.adapter.getView(i, null, list), i, i.toLong())
        else assertNotNull(views(window.decorView).firstOrNull { it is TextView && it.text.toString() == label }, "$label in $shown").performClick()
        settle()
    }
    private fun open() = Robolectric.buildActivity(DiaryActivity::class.java, Intent(context, DiaryActivity::class.java)
        .putExtra(DiaryActivity.EXTRA_PATHS, true).putExtra(DiaryActivity.EXTRA_APP, "chat")).setup().also { settle() }

    private fun make() {
        val copy = Scene("Rent (what if)", id = "c", from = "gone", fromName = "First one")
        Scenes.save(context, Scenes.State(listOf(rent, Scene("Party", id = "p"), copy), 0, 0))
        Diary.create(context, rent, SceneStory(recap = listOf("she let him in")), 1000)
        Diary.create(context, copy, SceneStory(recap = listOf("she said no")), 2000)
    }

    private fun page(name: String) {
        make()
        var controller = open()
        val page = controller.get()
        assertTrue(page.shown.containsAll(listOf("👥 Rent", "✓ you are here", "👥 First one", "deleted", "from First one")), page.shown.toString())
        Bitmap.createBitmap(640, 1120, Bitmap.Config.ARGB_8888).let { bitmap ->
            page.window.decorView.draw(Canvas(bitmap))
            File("build/reports/clipboard-ui").apply { mkdirs() }.let { File(it, "$name.png").outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } }
        }
        assertFalse(page.list.adapter.isEnabled((0 until page.list.count).first { (page.list.adapter.getItem(it) as StoryPaths.Row).gone }))
        // read a chapter and come back, also after it was made again; the list is a tap away
        page.tap("Chapter 1")
        assertTrue("▶ Continue from here in a new scene" in page.shown)
        val state = Bundle()
        controller.pause().stop().saveInstanceState(state).destroy()
        controller = Robolectric.buildActivity(DiaryActivity::class.java, controller.get().intent).create(state).start().restoreInstanceState(state).resume().visible()
        settle()
        val again = controller.get()
        assertTrue("▶ Continue from here in a new scene" in again.shown)
        @Suppress("DEPRECATION") again.onBackPressed()
        settle()
        assertFalse(again.isFinishing)
        again.tap("📚 Diary")
        assertTrue("👥 First one" !in again.shown && "Chapter 1" in again.shown)
        again.tap("🌳 Story paths")
        // another scene, in this app
        again.tap("Party")
        assertTrue(again.isFinishing)
        assertEquals("Party", Scenes.load(context).scene?.name)
        Scenes.save(context, Scenes.load(context).copy(active = 0))
        assertEquals("Party", StoryApps.onOpen(context, "chat")?.name)
    }

    @Test fun small() = page("paths")
    @Test @Config(qualifiers = "ar-ldrtl-w320dp-h560dp-night-xhdpi") fun rightToLeft() {
        make()
        val page = open().get()
        Bitmap.createBitmap(640, 1120, Bitmap.Config.ARGB_8888).let { bitmap ->
            page.window.decorView.draw(Canvas(bitmap))
            File("build/reports/clipboard-ui").apply { mkdirs() }.let { File(it, "paths_rtl.png").outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } }
        }
        assertEquals(6, page.list.count)
    }

    @Test fun emptyAndLocked() {
        assertTrue("Nothing yet. Save a chapter or use \"What if?\" in the story tab." in open().get().shown)
        make()
        // deleted while the page is open
        val page = open().get()
        val row = page.list.adapter.getItem(2) as StoryPaths.Row
        assertEquals("Party", row.name)
        assertNull(StoryPaths.index(listOf(rent), row))
        Scenes.save(context, Scenes.State(listOf(rent), 0, 0))
        page.tap("Party")
        assertFalse(page.isFinishing)
        assertTrue("👥 Party" !in page.shown)
        WritingLock.setPin(context.prefs(), "1234")
        WritingLock.lock(context.prefs())
        open().get().let { assertTrue(it.isFinishing && it.shown.isEmpty()) }
    }

    /** made again from its story bible a copy keeps its story, so also where it is from */
    @Test
    fun replacedSceneKeepsItsPlace() {
        val copy = Scene("B", "Jake", listOf("Mia"), "b", "a", "A", "c1")
        val state = Scenes.State(listOf(Scene("A", id = "a"), copy), 0, 0)
        assertEquals(copy.copy(partners = listOf("Mia", "Dana")), Scenes.withScene(state, Scene("B", partners = listOf("Mia", "Dana"))).scene)
        assertEquals("", Scenes.withScene(state, Scene("B", id = "new")).scene!!.from)
    }
}
