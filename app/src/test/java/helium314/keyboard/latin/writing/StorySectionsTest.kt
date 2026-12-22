// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** folding, hiding and moving the sections of the story tab */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StorySectionsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    // the settings are kept between tests
    @Before fun first() = StorySections.reset(latinIME)
    @After fun last() { StorySections.reset(latinIME); WritingLock.endPanic(latinIME.prefs()) }

    @Test fun orderWithNewOnes() {
        val ids = listOf("a", "b", "c")
        assertEquals(ids, StorySections.merged(emptyList(), ids))
        StorySections.move(latinIME, ids, "c", up = true)
        assertEquals(listOf("a", "c", "b"), StorySections.ordered(latinIME, ids))
        // a new one comes after the one it follows, or first; one that is gone keeps its place
        assertEquals(listOf("n", "a", "c", "b", "m"), StorySections.ordered(latinIME, listOf("n", "a", "b", "m", "c")))
        assertEquals(listOf("a", "b"), StorySections.ordered(latinIME, listOf("a", "b")))
        StorySections.move(latinIME, listOf("a", "b"), "b", up = true)
        assertEquals(listOf("b", "a", "c"), StorySections.ordered(latinIME, ids))
        // nowhere to go
        StorySections.move(latinIME, ids, "b", up = true)
        StorySections.move(latinIME, ids, "c", up = false)
        assertEquals(listOf("b", "a", "c"), StorySections.ordered(latinIME, ids))
        // one that is not known is neither hidden nor folded
        StorySections.setHidden(latinIME, "a", true)
        assertFalse("new" in StorySections.hidden(latinIME))
        assertFalse(StorySections.isFolded(latinIME, "new", false))
    }

    @Test fun summaries() {
        fun money(story: SceneStory) = StorySections.money(latinIME, story)
        assertEquals("", money(SceneStory()))
        assertEquals("owed $840 · Friday", money(SceneStory(debts = listOf(Debt("phone", 40.0), Debt("rent", 800.0, "Friday"), Debt("car", 9.0, goal = true)),
            payments = listOf(Payment("Tom", 5.0, "")))))
        assertEquals("in hand $5", money(SceneStory(payments = listOf(Payment("Tom", 5.0, "")))))
        assertEquals("🎯 car $900", money(SceneStory(debts = listOf(Debt("car", 900.0, goal = true)))))
        assertEquals("👤 Tom · +1", money(SceneStory(clients = listOf(Client("Tom"), Client("Mike")))))
        assertEquals("Sunday · dad back · +1", StorySections.timeline(SceneStory(timeline = listOf(Plan("Friday", "rent", done = true), Plan("Sunday", "dad back"), Plan("", "client")))))
        val group = Scene("S", "Jake", listOf("Mia", "Dana"))
        assertEquals("", StorySections.turns(latinIME, group, SceneStory()))
        assertEquals("Mia · now", StorySections.turns(latinIME, group, SceneStory(turns = listOf("Mia"))))
        assertNull(StorySections.turns(latinIME, Scene("S", "Jake", listOf("Mia")), SceneStory()))
        assertEquals("🔥🔥 tempted", StorySections.heat(latinIME, SceneStory(heat = 2)))
    }

    private val story = SceneStory(recap = listOf("she let him in", "they kissed"), wearing = mapOf("Mia" to listOf(Clothing("robe"))), secrets = listOf(Secret("she kept the key")),
        debts = listOf(Debt("rent", 800.0, "Friday", dueWhen = DueWhen(1000)), Debt("phone", 40.0, dueWhen = DueWhen(1000)), Debt("car", 90.0, dueWhen = DueWhen(1000))),
        timeline = listOf(Plan("Sunday", "dad back")))

    @Test fun foldHideAndMove() {
        val panel = openPanel(story)
        screenshot(panel, "story-sections")
        // short at first, but everything is there
        listOf("▾ What happened", "▸ COMING UP   Sunday · dad back", "▸ PEOPLE AND CLOTHES   2 people", "▸ SECRETS   she kept the key", "▸ MONEY   owed $930 · Friday")
            .forEach { assertNotNull(panel.findText(it), "no $it in ${panel.allText()}") }
        assertNull(panel.findText("🤫 she kept the key · nobody knows"))
        panel.tap("▸ SECRETS   she kept the key")
        assertNotNull(panel.findText("🤫 she kept the key · nobody knows"))
        panel.tap("▾ Secrets (who knows)")
        assertNull(panel.findText("🤫 she kept the key · nobody knows"))
        panel.tap("▾ What happened")
        assertNotNull(panel.findText("▸ WHAT HAPPENED   they kissed"))
        // what is due shows on top all the same, all of it after a tap
        panel.tap("☰ Sections")
        screenshot(panel, "story-sections-edit")
        panel.tap("✓ Money")
        assertNotNull(panel.findText("Money"))
        // the arrows of the secrets
        panel.described("Move Secrets up").performClick()
        idle()
        panel.tap("← Back")
        assertNotNull(panel.findText("⏰ now: rent $800"))
        panel.tap("and 1 more")
        assertNotNull(panel.findText("⏰ now: car $90"))
        assertFalse("MONEY" in panel.allText())
        assertTrue(panel.allText().let { it.indexOf("SECRETS") < it.indexOf("PEOPLE") })
        assertEquals(story.debts, Story.of(latinIME, Scenes.load(latinIME).scene).debts)
        // and back
        panel.tap("☰ Sections · 1 hidden")
        panel.tap("Money")
        panel.tap("← Back")
        assertNotNull(panel.findText("▸ MONEY   owed $930 · Friday"))
        panel.tap("☰ Sections")
        panel.tap("↺ As at first")
        assertNull(panel.findText("↺ As at first"))
        panel.tap("← Back")
        assertNotNull(panel.findText("▾ What happened"))
        assertTrue(panel.allText().let { it.indexOf("SECRETS") > it.indexOf("PEOPLE") })
        // nothing of it after panic
        WritingLock.panic(latinIME.prefs())
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        assertFalse("SECRETS" in panel.allText())
    }

    @Test fun emptyStory() {
        val panel = openPanel(SceneStory())
        screenshot(panel, "story-sections-empty")
        listOf("▸ COMING UP", "▸ SECRETS", "▸ MONEY").forEach { assertNotNull(panel.findText(it), "no $it in ${panel.allText()}") }
        assertFalse("WHOSE TURN" in panel.allText())
        assertTrue(panel.allText().let { it.indexOf("🎬 Build a scene") in 0 until it.indexOf("Heat") })
    }

    @Test @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun dark() = screenshot(openPanel(story), "story-sections-dark")

    /** what others add: a row without a heading can't be folded, one that is new shows */
    @Test fun otherSections() {
        val panel = openPanel(SceneStory())
        fun show() {
            panel.content.removeAllViews()
            panel.showSections(listOf(
                StorySection("row", R.string.writing_diary) { panel.content.addView(panel.message("just a row")) },
                StorySection("nothing", R.string.writing_diary) { },
                StorySection("new", R.string.writing_story_heat, { "short" }) { panel.heading(R.string.writing_story_heat); panel.content.addView(panel.message("inside")) },
            ))
            idle()
        }
        show()
        assertNotNull(panel.findText("just a row"))
        assertNotNull(panel.findText("inside"))
        panel.findText("▾ Heat")!!.performClick()
        show()
        assertNull(panel.findText("inside"))
        assertNotNull(panel.findText("▸ HEAT   short"))
    }

    private fun openPanel(story: SceneStory): WritingToolsView {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"))), 0, 0))
        Story.change(latinIME) { story }
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(inputView)
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        return inputView.findViewById<WritingToolsView>(R.id.writing_tools_view).apply { showTab(WritingToolsView.Tab.STORY); idle() }
    }

    /** all of the tab, also what has to be scrolled to */
    private fun screenshot(panel: WritingToolsView, name: String) {
        val bitmap = Bitmap.createBitmap(panel.content.width.coerceAtLeast(1), panel.content.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(if (android.graphics.Color.luminance(panel.textColor) > 0.5) 0xff202020.toInt() else 0xffeeeeee.toInt()); panel.content.draw(this) }
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } }.orEmpty())
    private fun View.findText(text: String) = all().firstOrNull { it is TextView && it.text.toString() == text && it.isShown }
    private fun View.described(text: String) = all().first { it.contentDescription?.toString() == text }
    private fun View.tap(label: String) { assertNotNull(findText(label), "no $label in ${allText()}").performClick(); idle() }
    private fun View.allText() = all().filterIsInstance<TextView>().joinToString("") { "[${it.text}]" }
}
