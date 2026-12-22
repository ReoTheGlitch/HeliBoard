// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.utils.prefs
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

/** coming back to a scene after a while shows how its story stood */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhereWereWeTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val hour = 60 * 60 * 1000L
    private val scene = Scene("Rent", "Jake", listOf("Mia"), "r")
    private val story = SceneStory(recap = listOf("a", "she let him in", " ", "they had wine", "they kissed"), heat = 2,
        wearing = mapOf("Mia" to listOf(Clothing("robe"))), places = mapOf("Mia" to "kitchen"),
        debts = listOf(Debt("rent", 800.0), Debt("car", 50.0, paid = true)), timeline = listOf(Plan("", "wine", true), Plan("Sunday", "dad back")))

    private fun save() {
        Scenes.save(latinIME, Scenes.State(listOf(scene, Scene("Empty", "Jake", listOf("Dana"), "e")), 0, 0))
        Story.update(latinIME, "r") { story }
    }

    @Test
    fun summary() {
        assertEquals(WhereWereWe.Summary(listOf("she let him in", "they had wine", "they kissed"), 2, "Mia: kitchen, wearing robe.",
            Plan("Sunday", "dad back"), 800.0, "note"), WhereWereWe.summary(scene, story, 0, " note "))
        assertFalse(WhereWereWe.hasStory(scene, SceneStory(heat = 3, timeline = listOf(Plan("", "x", true)))))
        assertTrue(WhereWereWe.hasStory(scene, SceneStory(debts = listOf(Debt("rent", 5.0)))))
    }

    @Test
    fun onlyAfterAWhile() {
        save()
        val now = 1_000_000_000_000L
        assertNull(WhereWereWe.lastUsed(latinIME, now)) // not known when
        WhereWereWe.setUsed(latinIME, listOf("r", "e", "gone"), now)
        assertNull(WhereWereWe.lastUsed(latinIME, now + 2 * hour))
        assertEquals(now, WhereWereWe.lastUsed(latinIME, now + 3 * hour))
        // locked, hidden or turned off
        val prefs = latinIME.prefs()
        prefs.edit().putBoolean(WritingLock.PREF_PANIC, true).apply()
        assertNull(WhereWereWe.lastUsed(latinIME, now + 3 * hour))
        prefs.edit().putBoolean(WritingLock.PREF_PANIC, false).putBoolean(WhereWereWe.PREF, false).apply()
        assertNull(WhereWereWe.lastUsed(latinIME, now + 3 * hour))
        prefs.edit().putBoolean(WhereWereWe.PREF, true).apply()
        // a scene without a story
        Scenes.save(latinIME, Scenes.load(latinIME).copy(active = 1))
        assertNull(WhereWereWe.lastUsed(latinIME, now + 3 * hour))
    }

    @Test
    fun panel() {
        save()
        Partners.save(latinIME, Partner(name = "Mia", recap = "likes it slow"))
        Partners.save(latinIME, Partner(name = "Dana"))
        WhereWereWe.setUsed(latinIME, listOf("r", "e"), System.currentTimeMillis() - 5 * hour)
        val inputView = KeyboardSwitcher.getInstance().onCreateInputView(latinIME, false)
        KeyboardSwitcher.getInstance().reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val field = EditText(activity)
        activity.setContentView(FrameLayout(activity).apply {
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
            addView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 200 })
        })
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        val panel = inputView.findViewById<WritingToolsView>(helium314.keyboard.latin.R.id.writing_tools_view)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); idle() }

        panel.showTab(WritingToolsView.Tab.EDIT)
        idle()
        tap("📍 Where were we?")
        assertEquals(WritingToolsView.Tab.STORY, panel.tab)
        for (line in listOf("she let him in → they had wine → they kissed", "Mia: kitchen, wearing robe.", "🔥🔥 tempted",
            "🕘 Sunday · dad back", "⏰ Still owed: $800", "📝 likes it slow")) assertNotNull(panel.findText(line), "$line: ${panel.allText()}")
        screenshot(panel, "where-were-we")
        // the other partner's scene has no story, and back it is still there
        tap("💬 Dana")
        assertEquals("Empty", Scenes.load(latinIME).scene!!.name)
        assertNull(panel.findText("✓ Got it"))
        tap("💬 Mia")
        tap("✓ Got it")
        assertNull(panel.findText("✓ Got it"))
        panel.showTab(WritingToolsView.Tab.EDIT)
        assertNull(panel.findText("📍 Where were we?"))
        // closing without dismissing: it was seen
        WhereWereWe.setUsed(latinIME, listOf("r"), System.currentTimeMillis() - 5 * hour)
        panel.start()
        assertNotNull(panel.findText("📍 Where were we?"))
        panel.stop()
        assertNull(WhereWereWe.lastUsed(latinIME))
        // a new text field while the panel is closed is no use of it
        WhereWereWe.setUsed(latinIME, listOf("r"), System.currentTimeMillis() - 5 * hour)
        panel.stop()
        assertNotNull(WhereWereWe.lastUsed(latinIME))
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun View.findText(text: String): TextView? {
        if (this is TextView && this.text.toString() == text && isShown) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findText(text)?.let { return it }
        return null
    }

    private fun View.allText(): String = if (this is TextView) "[$text]"
        else if (this is ViewGroup) (0 until childCount).joinToString("") { getChildAt(it).allText() } else ""

    private fun screenshot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
