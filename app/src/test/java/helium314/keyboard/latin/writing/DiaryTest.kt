// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** scenes saved as chapters: the files, the editor with the next chapter, and the page */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class DiaryTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val dir get() = File(context.filesDir, "writing")
    private val scene = Scene("Rent", "Jake", listOf("Mia"), "s")
    private val story = SceneStory(recap = listOf("she let him in", "they kissed"), wearing = mapOf("Mia" to listOf(Clothing("robe", false))),
        places = mapOf("Mia" to "in bed"), secrets = listOf(Secret("x", listOf("Mia"))), prices = listOf(Price("anal", 200.0)),
        payments = listOf(Payment("Tom", 12.5, "x")), debts = listOf(Debt("rent", 800.0, part = 5.0)), heat = 3, partnerHeat = mapOf("Mia" to 4),
        timeline = listOf(Plan("9", "dad"), Plan("", "client rings", dueWhen = DueWhen(events = 1))), turns = listOf("Mia"), spent = 1.0,
        feelings = Feelings(mapOf("Mia" to Meter(4, 1, 2, mapOf(MeterKind.GUILT to 7L))), listOf(MeterStep("Mia", MeterKind.TRUST, 3, 4, MeterReason.EVENT, "x", 9)), 2))

    @After fun noPin() = WritingLock.removePin(context.prefs())

    /** what is done in the diary's thread and what follows on the main thread */
    private fun settle() = repeat(4) {
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        Diary.executor.submit {}.get()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private val Activity.views get() = views(window.decorView)
    private val Activity.fields get() = views.filterIsInstance<EditText>()
    private val Activity.shown get() = views.filterIsInstance<TextView>().filter { it !is EditText && it.isShown }.map { it.text.toString() }
    private fun Activity.tap(label: String) {
        assertNotNull(views.filterIsInstance<TextView>().lastOrNull { it !is EditText && it.text.toString() == label }, "no $label in $shown").performClick()
        settle()
    }
    @Suppress("DEPRECATION") private fun Activity.back() { onBackPressed(); settle() }
    private fun confirm() { ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick(); settle() }

    private fun editor(id: String, vararg extras: String) = Robolectric.buildActivity(ChapterEditActivity::class.java,
        Intent(context, ChapterEditActivity::class.java).putExtra(ChapterEditActivity.EXTRA_ID, id).apply { extras.forEach { putExtra(it, true) } })
        .setup().also { settle() }

    private inline fun <reified T : Activity> again(old: ActivityController<T>): ActivityController<T> {
        val state = Bundle()
        old.pause().stop().saveInstanceState(state).destroy()
        return Robolectric.buildActivity(T::class.java, old.get().intent).create(state).start().restoreInstanceState(state).resume().visible().also { settle() }
    }

    private fun useScene() {
        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        Story.update(context, "s") { story }
    }

    @Test fun savesAllOfTheStory() {
        val id = Diary.create(context, scene, story, 1000)!!
        val chapter = Diary.load(context, id)!!
        assertEquals(Chapter(ChapterInfo(id, "Chapter 1", 1000, scene, listOf("Jake", "Mia")), "she let him in\nthey kissed", story), chapter)
        // tapped twice is one chapter, but one that was edited is another than the next
        assertEquals(id, Diary.create(context, scene, story, 2000))
        assertEquals(Diary.Saved.OK, Diary.edit(context, id, "First night", listOf("Mia"), "the chat"))
        val second = Diary.create(context, scene, story, 2000)!!
        assertEquals(listOf(second to "Chapter 2", id to "First night"), Diary.list(context).map { it.id to it.title })
        assertEquals(story, Diary.load(context, id)!!.story)
        // the list says the same as the files
        assertEquals(Diary.load(context, id)!!.info, Diary.list(context)[1])
        // under 18 is not saved
        assertNull(Diary.create(context, scene, story.copy(recap = listOf("she is 16"))))
        assertEquals(Diary.Saved.UNDERAGE, Diary.edit(context, id, "First night", listOf("Mia"), "ok\nshe is sixteen years old"))
        assertEquals(Diary.Saved.UNDERAGE, Diary.edit(context, id, "First night", listOf("Mia 16"), "ok"))
        assertEquals("the chat", Diary.load(context, id)!!.text)
        // only its own file is removed
        Diary.remove(context, second)
        assertEquals(listOf(id), Diary.list(context).map { it.id })
        assertEquals(Diary.Saved.FAILED, Diary.edit(context, second, "x", emptyList(), "x"))
    }

    @Test fun readsOddFiles() {
        dir.mkdirs()
        File(dir, "chapter-a.json").writeText("""{"text":"hello","scene":{"name":"Old"},"date":5}""")
        File(dir, "chapter-b.json").writeText("""{"title":null,"people":["Mia"],"scene":3,"date":"7","story":[]}""")
        File(dir, "chapter-c.json").writeText("not json")
        assertEquals(listOf("b", "a"), Diary.list(context).map { it.id })
        assertEquals("hello", Diary.load(context, "a")!!.text)
        assertEquals(SceneStory(), Diary.load(context, "b")!!.story)
        assertNull(Diary.load(context, "c"))
        assertEquals("not json", File(dir, "chapter-c.json").readText())
        // changed outside, like by a restored backup
        File(dir, "chapter-a.json").writeText("""{"title":"New one","text":"hello","date":9}""")
        assertEquals("New one", Diary.list(context)[0].title)
    }

    @Test fun searchesAndSorts() {
        val rent = Diary.create(context, scene, story, 1000)!!
        val party = Diary.create(context, Scene("Party", partners = listOf("Dana"), id = "p"), SceneStory(recap = listOf("Dancing in the Kitchen")), 2000)!!
        val rent2 = Diary.create(context, scene, story.copy(recap = listOf("later")), 3000)!!
        val all = Diary.list(context)
        fun find(query: String) = Diary.search(context, all, query).map { it.id }
        assertEquals(listOf(party), find("kitchen"))
        assertEquals(listOf(party), find("dana danc"))
        assertEquals(listOf(rent2, rent), find("MIA"))
        assertEquals(listOf(rent), find("chapter 1 kissed"))
        assertEquals(emptyList(), find("mia kitchen"))
        assertEquals(listOf(rent2, party, rent), find(" "))
        // by the name the scene has now, or had
        assertEquals(listOf("Rent now" to listOf(rent2, rent), "Party" to listOf(party)),
            Diary.byScene(all, listOf(scene.copy(name = "Rent now"))).map { (name, chapters) -> name to chapters.map { it.id } })
    }

    @Test fun nextChapter() {
        val now = story.copy(recap = story.recap + "they kissed" + "new")
        assertTrue(Diary.canStartNext(now, story))
        assertFalse(Diary.canStartNext(story, now))
        assertEquals(now.copy(recap = listOf("they kissed", "new")), Diary.next(now, story, Diary.Keep.entries))
        assertEquals(Diary.Keep.entries, Diary.choices(story))
        assertEquals(listOf(Diary.Keep.HEAT), Diary.choices(SceneStory(heat = 1, prices = story.prices)))
        assertEquals(SceneStory(prices = story.prices, turns = story.turns, feelings = Feelings(turnRun = 2)), Diary.next(story, story, emptyList()))
        assertFalse(Diary.canStartNext(story, SceneStory()))
    }

    @Test fun paragraphsKeepTheText() {
        val long = "word ".repeat(1000) + "x".repeat(4000) + "😀".repeat(2000)
        val parts = Diary.paragraphs("a\n\n$long")
        assertEquals(listOf("a", ""), parts.take(2))
        assertEquals(long, parts.drop(2).joinToString(""))
        assertTrue(parts.all { it.length <= 1501 && it.lastOrNull()?.isHighSurrogate() != true })
    }

    @Test fun continuesFromTheSnapshot() {
        useScene()
        val chapter = Diary.load(context, Diary.create(context, scene, story)!!)!!
        Story.update(context, "s") { SceneStory(recap = listOf("other")) }
        val new = Diary.continueFrom(context, chapter, "chat")
        assertEquals("Rent (continued)", new.name)
        assertEquals(new, Scenes.load(context).scene)
        assertEquals(story, Story.of(context, new))
        assertEquals(listOf("other"), Story.of(context, scene).recap)
        // also when the scene was deleted
        Scenes.save(context, Scenes.State(emptyList(), 0, 0))
        assertEquals("Rent (continued)", Diary.continueFrom(context, chapter, null).name)
    }

    @Test fun editorSavesAndAsksForTheNext() {
        useScene()
        val id = Diary.create(context, scene, story)!!
        var editor = editor(id, ChapterEditActivity.EXTRA_NEW)
        assertEquals(listOf("Chapter 1", "Jake, Mia", "she let him in\nthey kissed"), editor.get().fields.map { it.text.toString() })
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(null, "hey you\n"))
        editor.get().tap("📋 Paste at the end")
        editor.get().fields[0].setText("First night")
        editor = again(editor)
        assertEquals(listOf("First night", "Jake, Mia", "she let him in\nthey kissed\n\nhey you"), editor.get().fields.map { it.text.toString() })
        // the age is checked
        editor.get().fields[2].setText("she is 16")
        editor.get().tap("Save")
        assertFalse(editor.get().isFinishing)
        editor = again(editor)
        assertEquals("she is 16", editor.get().fields[2].text.toString())
        editor.get().fields[2].setText("hey you")
        editor.get().tap("Save")
        assertEquals("hey you", Diary.load(context, id)!!.text)
        // now it asks, nothing changed yet
        assertFalse(editor.get().isFinishing)
        assertEquals(story, Story.of(context, scene))
        val boxes = { editor.get().views.filterIsInstance<CheckBox>() }
        assertEquals(7, boxes().count { it.isChecked })
        boxes().first { it.text.toString() == "Clothes" }.isChecked = false
        editor = again(editor)
        assertEquals(listOf("Clothes"), boxes().filter { !it.isChecked }.map { it.text.toString() })
        editor.get().tap("Next chapter")
        assertTrue(editor.get().isFinishing)
        assertEquals(story.copy(recap = emptyList(), wearing = emptyMap()), Story.of(context, scene))
        assertEquals(story, Diary.load(context, id)!!.story)
    }

    @Test fun editorLeaves() {
        useScene()
        val id = Diary.create(context, scene, story)!!
        // back keeps the changes and asks nothing
        editor(id).get().apply { fields[0].setText("One"); back(); assertTrue(isFinishing) }
        assertEquals("One", Diary.list(context).single().title)
        // closed by panic or the home button
        val closed = editor(id)
        closed.get().fields[2].setText("typed")
        closed.get().finish()
        closed.pause().stop().destroy()
        settle()
        assertEquals("typed", Diary.load(context, id)!!.text)
        // what can't be saved is not lost without asking
        editor(id).get().apply {
            fields[2].setText("she is 16"); back()
            assertFalse(isFinishing)
            confirm()
            assertTrue(isFinishing)
        }
        assertEquals("typed", Diary.load(context, id)!!.text)
        editor(id).get().tap("Delete")
        assertEquals(1, Diary.list(context).size)
        confirm()
        assertTrue(Diary.list(context).isEmpty())
        assertEquals(story, Story.of(context, scene))
    }

    @Test fun editorTakesBackWhatWasSavedInBetween() {
        useScene()
        val id = Diary.create(context, scene, story)!!
        val editor = editor(id)
        val before = editor.get().fields[2].text.toString()
        editor.get().fields[2].setText("wrong")
        editor.pause().stop() // home
        settle()
        assertEquals("wrong", Diary.load(context, id)!!.text)
        editor.restart().start().resume()
        editor.get().fields[2].setText(before)
        editor.get().back()
        assertEquals(before, Diary.load(context, id)!!.text)
    }

    /** the panel in the editor can open the same chapter again */
    @Test fun twoEditorsOfOneChapter() {
        useScene()
        val id = Diary.create(context, scene, story)!!
        val first = editor(id)
        editor(id).get().apply { fields[2].setText("the whole chat"); back() }
        first.get().fields[0].setText("First night")
        first.get().back()
        assertEquals("First night" to "the whole chat", Diary.load(context, id)!!.let { it.info.title to it.text })
    }

    @Test fun page() {
        useScene()
        Diary.create(context, scene, story, 1000)!!
        Diary.create(context, Scene("Party", partners = listOf("Dana"), id = "p"), SceneStory(recap = listOf("dancing")), 2000)!!
        val controller = Robolectric.buildActivity(DiaryActivity::class.java,
            Intent(context, DiaryActivity::class.java).putExtra(DiaryActivity.EXTRA_APP, "chat")).setup()
        settle()
        val page = controller.get()
        assertEquals(listOf("👥 Party", "👥 Rent"), page.shown.filter { it.startsWith("👥") })
        page.fields[0].setText("kissed")
        settle()
        assertEquals(listOf("👥 Rent"), page.shown.filter { it.startsWith("👥") })
        page.fields[0].setText("nothing like that")
        settle()
        assertTrue("Nothing found" in page.shown)
        page.fields[0].setText("mia")
        settle()
        val list = page.views.filterIsInstance<android.widget.ListView>().single()
        list.performItemClick(list.getChildAt(1), 1, 1)
        settle()
        assertTrue(page.shown.containsAll(listOf("Chapter 1", "she let him in", "they kissed", "Start the next chapter…")), page.shown.toString())
        page.back()
        assertFalse(page.isFinishing)
        assertEquals("mia", page.fields[0].text.toString())
        // read again after it was made new
        val list2 = page.views.filterIsInstance<android.widget.ListView>().single()
        list2.performItemClick(list2.getChildAt(1), 1, 1)
        settle()
        val back = again(controller).get()
        back.tap("▶ Continue from here in a new scene")
        assertTrue(back.isFinishing)
        assertEquals("Rent (continued)", Scenes.load(context).scene?.name)
    }

    @Test fun lockedShowsNothing() {
        val id = Diary.create(context, scene, story)!!
        WritingLock.setPin(context.prefs(), "1234")
        WritingLock.lock(context.prefs())
        listOf(editor(id).get(), Robolectric.buildActivity(DiaryActivity::class.java).setup().get()).forEach {
            settle()
            assertTrue(it.isFinishing)
            assertEquals(emptyList(), it.shown)
        }
    }
}
