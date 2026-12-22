// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** the story tab in the panel: it shows the story of the scene and changes it with taps */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
class StoryPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun storyTab() {
        val scene = Scene("Rent", "Jake", listOf("Mia"))
        Scenes.save(latinIME, Scenes.State(listOf(scene), 0, 0))
        Story.change(latinIME) {
            SceneStory(recap = listOf("she let him in"), wearing = mapOf("Mia" to listOf(Clothing("robe"))),
                debts = listOf(Debt("rent", 800.0, "Friday")), timeline = listOf(Plan("Sunday", "dad back")))
        }
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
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

        tap("Story")
        // heat: + raises the scene, the partner follows it
        tap("+")
        assertEquals(1, Story.of(latinIME, Scenes.load(latinIME).scene).heat)
        // a tap takes the robe off
        tap("robe")
        assertEquals(false, Story.of(latinIME, Scenes.load(latinIME).scene).wearing["Mia"]!![0].on)
        assertNotNull(panel.findText("✕ robe"))
        // the rent is paid, dad is back
        tap("⏰ rent $800 · Friday")
        assertEquals(true, Story.of(latinIME, Scenes.load(latinIME).scene).debts[0].paid)
        tap("🕘 Sunday · dad back")
        assertEquals(true, Story.of(latinIME, Scenes.load(latinIME).scene).timeline[0].done)
        assertNotNull(panel.findText("Earned $0 · in hand $0 · owed $0"))
        // the rent comes back, and is worked off
        tap("↻ rent again")
        tap("🧾 Example prices")
        assertNotNull(panel.findText("▱▱▱▱▱▱▱▱▱▱  $0 of $800 · $800 to go\n≈ 2 × all night or 3 × with a girlfriend or 4 × anal"), panel.allText().toString())
        tap("💵 all night · $500")
        tap("💸 Pay rent: $500")
        assertNotNull(panel.findText("Earned $500 · in hand $0 · owed $300"))
        tap("📋 Paste recap")
        assertEquals("So far: she let him in. Mia: robe off.", field.text.toString().trim())
    }

    @Test
    fun turnsInAGroup() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Party", "Jake", listOf("Mia", "Dana"))), 0, 0))
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(inputView)
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        val panel = inputView.findViewById<WritingToolsView>(helium314.keyboard.latin.R.id.writing_tools_view)
        panel.showTab(WritingToolsView.Tab.STORY)
        assertNotNull(panel.findText("Dana · not yet")).performClick()
        idle()
        assertNotNull(panel.findText("Dana · now"))
        assertEquals(1, Scenes.load(latinIME).focus)
        assertNotNull(panel.findText("🎲 Next")).performClick()
        idle()
        assertEquals(listOf("Dana", "Mia"), Story.of(latinIME, Scenes.load(latinIME).scene).turns)
        assertEquals(0, Scenes.load(latinIME).focus)
    }

    @Test
    fun whatIfAndBack() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"))), 0, 0))
        Story.change(latinIME) { SceneStory(recap = listOf("she let him in")) }
        val panel = openPanel()
        panel.showTab(WritingToolsView.Tab.STORY)
        assertNotNull(panel.findText("🔀 What if?")).performClick()
        idle()
        assertNotNull(panel.findText("👥 Rent (what if) ▾"))
        assertNotNull(panel.findText("she let him in"))
        assertNotNull(panel.findText("↩ Rent")).performClick()
        idle()
        assertNotNull(panel.findText("👥 Rent ▾"))
        assertEquals(null, panel.findText("↩ Rent"))
    }

    @Test
    fun chapters() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"))), 0, 0))
        Story.change(latinIME) { SceneStory(recap = listOf("she let him in", "they kissed")) }
        val panel = openPanel()
        val field = EditText(latinIME)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }
        panel.showTab(WritingToolsView.Tab.STORY)
        fun settle() = repeat(3) { idle(); Diary.executor.submit {}.get(); idle() }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); settle() }
        tap("📖 Save chapter")
        val info = Diary.list(latinIME).single()
        val opened = shadowOf(org.robolectric.RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(ChapterEditActivity::class.java.name, opened.component?.className)
        assertEquals(info.id, opened.getStringExtra(ChapterEditActivity.EXTRA_ID))
        tap("📚 Diary")
        tap("📖 Chapter 1 · " + chapterDate(info.date))
        assertNotNull(panel.findText("she let him in\nthey kissed"))
        tap("Insert")
        assertEquals("she let him in\nthey kissed", field.text.toString().trim())
        tap("← Back")
        tap("← Back")
        assertNotNull(panel.findText("📖 Save chapter"))
        // locked while it loads: nothing is shown
        panel.findText("📚 Diary")!!.performClick()
        WritingLock.panic(latinIME.prefs())
        panel.showTab(WritingToolsView.Tab.STORY)
        settle()
        assertEquals(null, panel.findText("RENT"))
        assertEquals(null, panel.findText("🔍 All chapters"))
        latinIME.prefs().edit().remove(WritingLock.PREF_PANIC).commit()
    }

    private fun openPanel(): WritingToolsView {
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(inputView)
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        return inputView.findViewById(helium314.keyboard.latin.R.id.writing_tools_view)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun View.findText(text: String): View? {
        if (this is TextView && this.text.toString() == text && isShown) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findText(text)?.let { return it }
        return null
    }

    private fun View.allText(): String = if (this is TextView) "[$text]"
        else if (this is ViewGroup) (0 until childCount).joinToString("") { getChildAt(it).allText() } else ""
}
