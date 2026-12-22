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
        assertNotNull(panel.findText("Paid $0 · owed $0 · left after debts $0"))
        tap("📋 Paste recap")
        assertEquals("So far: she let him in. Mia: robe off.", field.text.toString().trim())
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
