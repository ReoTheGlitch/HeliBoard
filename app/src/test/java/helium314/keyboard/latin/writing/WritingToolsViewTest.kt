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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WritingToolsViewTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun panel() {
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val field = EditText(activity)
        activity.setContentView(FrameLayout(activity).apply {
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
            addView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 200 })
        })
        idle()

        // the toolbar key opens the panel over the keyboard
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        assertTrue(keyboardSwitcher.isShowingWritingTools)
        val panel = inputView.findViewById<WritingToolsView>(helium314.keyboard.latin.R.id.writing_tools_view)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }

        fun type(text: String) { field.setText(text); field.setSelection(text.length) }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); idle() }

        type("I want it please")
        tap("Stretch")
        assertEquals("I want it pleeease", field.text.toString())
        tap("Stretch")
        assertEquals("I want it pleeeease", field.text.toString())
        tap("S-stutter")
        assertEquals("I want it p-pleeeease", field.text.toString())
        type("ah")
        tap("Trail ~")
        assertEquals("ah~", field.text.toString())
        // a selection stays selected, so the case can be changed again
        type("no way")
        field.setSelection(0, 6)
        tap("Aa ⇄")
        assertEquals("No Way", field.text.toString())
        tap("Aa ⇄")
        assertEquals("NO WAY", field.text.toString())
        type("smiles")
        tap("*…*")
        assertEquals("*smiles*", field.text.toString())
        type("I grab my drink, I'm shaking.")
        tap("→ she")
        assertEquals("She grab her drink, she's shaking.", field.text.toString())
        assertTrue(panel.allText().contains("6 words"), panel.allText())
        screenshot(inputView, "writing-edit")

        // sounds are inserted with a space
        type("hey")
        panel.showTab(WritingToolsView.Tab.SOUNDS)
        idle()
        tap("Rough")
        tap("fuuuck")
        assertEquals("hey fuuuck", field.text.toString())
        screenshot(inputView, "writing-sounds")
        panel.spicyAllowed = { false }
        panel.showTab(WritingToolsView.Tab.SOUNDS)
        assertTrue(panel.findText("Rough") == null, "no spicy lists where they are not wanted")

        // closing gives the keyboard back
        tap("Edit")
        panel.findViewWithTag<View>("close").performClick()
        idle()
        assertTrue(!keyboardSwitcher.isShowingWritingTools)
    }

    @Test
    fun lists() {
        val lists = WritingLists.parse("# comment\n## Soft\nmm\nah\n\n## Rough [nsfw]\nfuck\n## Empty\n")
        assertEquals(listOf("Soft", "Rough"), lists.map { it.name })
        assertEquals(listOf(false, true), lists.map { it.nsfw })
        assertEquals(listOf("mm", "ah"), lists[0].entries)
        // the defaults have spicy lists
        assertTrue(WritingLists.load(latinIME).any { it.nsfw && "Dirty talk" == it.name })
        WritingLists.save(latinIME, "## Mine\nhehe")
        assertEquals(listOf("Mine"), WritingLists.load(latinIME).map { it.name })
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun View.findText(text: String): View? {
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
