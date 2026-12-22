// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import helium314.keyboard.latin.R
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** nothing can be written: the writing tools say so, stay open and keep what was typed, and all files stay as they were */
@RunWith(RobolectricTestRunner::class)
class StorageFullTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val dir = File(context.filesDir, "writing")
    private val names = listOf("cards.json", "partners.json", "scenes.json", "story.json", "sounds.txt", "sounds.txt.bak", "favorites.txt", "recent.txt", "drafts.json")

    /** a folder is in the way of the temporary file, writing fails like without space */
    private fun full(on: Boolean) = names.forEach { File(dir, "$it.part").run { if (on) mkdirs() else delete() } }
    /** the message is shown only once for what is written at the same time */
    private fun later() = ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
    private fun files() = dir.walk().filter { it.isFile }.associate { it.name to it.readText() }

    private val card = Card(kind = CardKind.SNIPPET, title = "Rules", text = "one")
    private val partner = Partner(name = "Mia", likes = "tea")
    private lateinit var before: Map<String, String>
    @Before fun data() {
        dir.deleteRecursively()
        WritingFiles::class.java.getDeclaredField("failedAt").apply { isAccessible = true }.set(null, null) // the clock starts again
        Cards.save(context, card)
        Partners.save(context, partner)
        Scenes.save(context, Scenes.State(listOf(Scene("Kitchen", "Jake", listOf("Mia"), "s")), 0, 0))
        Story.update(context, "s") { it.copy(recap = listOf("they met")) }
        repeat(2) { WritingLists.save(context, "## Mine\none\ntwo\n") }
        Drafts.keep(context, "app", "a draft that is long enough")
        before = files()
        full(true)
    }
    @After fun space() { full(false) }

    private fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private val Activity.texts get() = views(window.decorView).filterIsInstance<EditText>()
    private fun Activity.tap(text: String) = views(window.decorView).filterIsInstance<TextView>().last { it !is EditText && it.text.toString() == text }.performClick()
    private fun Activity.field(old: String) = texts.first { it.text.toString() == old }

    /** neither the button nor going back closes it; what was typed is saved when there is space again */
    @Suppress("DEPRECATION")
    private fun <T : Activity> staysOpen(controller: ActivityController<T>, old: String, new: String) {
        val editor = controller.get()
        val field = editor.field(old)
        field.setText(new)
        ShadowToast.reset()
        later()
        editor.tap(editor.getString(R.string.writing_save))
        assertFalse(editor.isFinishing)
        assertEquals(editor.getString(R.string.writing_not_saved), ShadowToast.getTextOfLatestToast())
        editor.onBackPressed()
        assertFalse(editor.isFinishing)
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop() // another app
        assertEquals(before, files())
        controller.restart().start().resume()
        assertEquals(new, field.text.toString())
        full(false)
        editor.tap(editor.getString(R.string.writing_save))
        assertTrue(editor.isFinishing)
        controller.pause().stop().destroy()
    }

    @Test fun card() {
        staysOpen(Robolectric.buildActivity(CardEditActivity::class.java, Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_ID, card.id)).setup(), "one", "two")
        assertEquals("two", Cards.load(context).single().text)
    }

    @Test fun partner() {
        staysOpen(Robolectric.buildActivity(PartnerEditActivity::class.java, Intent(context, PartnerEditActivity::class.java).putExtra(PartnerEditActivity.EXTRA_ID, partner.id)).setup(), "tea", "coffee")
        assertEquals("coffee", Partners.load(context).single().likes)
    }

    @Test fun scene() {
        full(false)
        Partners.save(context, partner.copy(scenes = listOf("Kitchen")))
        before = files()
        full(true)
        staysOpen(Robolectric.buildActivity(SceneEditActivity::class.java).setup(), "Kitchen", "Bedroom")
        assertEquals("Bedroom", Scenes.load(context).scene!!.name)
        assertEquals(listOf("Bedroom"), Partners.load(context).single().scenes)
    }

    @Test fun event() {
        staysOpen(Robolectric.buildActivity(StoryEditActivity::class.java, Intent(context, StoryEditActivity::class.java).putExtra(StoryEditActivity.EXTRA_SCENE, "s")
            .putExtra(StoryEditActivity.EXTRA_KIND, "EVENT").putExtra(StoryEditActivity.EXTRA_INDEX, 0)).setup(), "they met", "they kissed")
        assertEquals(listOf("they kissed"), Story.loadAll(context)["s"]!!.recap)
    }

    @Test fun lists() {
        staysOpen(Robolectric.buildActivity(WritingListEditActivity::class.java).setup(), "## Mine\none\ntwo\n", "## Mine\nthree\n")
        assertEquals(listOf("three"), WritingLists.load(context).single().entries)
    }

    @Test fun line() {
        staysOpen(Robolectric.buildActivity(WritingLineEditActivity::class.java, Intent(context, WritingLineEditActivity::class.java)
            .putExtra(WritingLineEditActivity.EXTRA_LIST, "Mine").putExtra(WritingLineEditActivity.EXTRA_LINE, "two")).setup(), "two", "2")
        assertEquals(listOf("one", "2"), WritingLists.load(context).single().entries)
    }

    @Test fun builder() {
        val editor = Robolectric.buildActivity(SceneBuildActivity::class.java).setup().get()
        editor.texts[1].setText("Linda")
        later()
        editor.tap(editor.getString(R.string.writing_save))
        assertFalse(editor.isFinishing)
        assertEquals(editor.getString(R.string.writing_not_saved), ShadowToast.getTextOfLatestToast())
        full(false)
        // a scene is not saved without its story
        File(dir, "story.json.part").mkdirs()
        editor.tap(editor.getString(R.string.writing_save))
        assertEquals(before, files())
        full(false)
        editor.tap(editor.getString(R.string.writing_save))
        assertTrue(editor.isFinishing)
        assertEquals(2, Scenes.load(context).scenes.size)
    }

    /** what the panel does with a tap */
    @Test fun panel() {
        listOf<() -> Unit>({ Story.change(context) { it.copy(heat = 3) } }, { Cards.remove(context, card.id) }, { Cards.addAll(context, listOf(card.copy(id = "new"))) },
            { Partners.remove(context, partner.id) }, { WritingLists.toggleFavorite(context, "one") }, { Drafts.remove(context, Drafts.load(context).single()) },
            { Drafts.clear(context) }, { SceneCopy.whatIf(context, null) }, { Scenes.save(context, Scenes.State(emptyList(), 0, 0)) }).forEachIndexed { i, tap ->
            ShadowToast.reset()
            later()
            tap()
            assertEquals(context.getString(R.string.writing_not_saved), ShadowToast.getTextOfLatestToast(), "$i")
        }
        // only for the recent ones, that is not worth a message
        ShadowToast.reset()
        WritingLists.addRecent(context, "one")
        assertEquals(0, ShadowToast.shownToastCount())
        assertEquals(before, files())
    }
}
