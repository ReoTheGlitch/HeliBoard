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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** the partners tab of the panel: the partner of the app first, her notes at a glance */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PartnersPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun panel() {
        Partners.save(latinIME, Partner(name = "Anna", apps = listOf("com.whatsapp"), recap = "Anna was tied to the bed",
            limits = "no pain").withAnswer("bondage", KinkAnswer.YES))
        Partners.save(latinIME, Partner(name = "Bea", apps = listOf("org.telegram.messenger"), recap = "Bea on the office desk",
            petNames = "kitten, princess", callsMe = "sir", style = setOf(WriteStyle.SHORT, WriteStyle.LOWERCASE))
            .withAnswer("spanking", KinkAnswer.YES).withAnswer("oral", KinkAnswer.YES).withAnswer("anal", KinkAnswer.MAYBE)
            .withAnswer("choking", KinkAnswer.NO))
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
        panel.packageName = { "org.telegram.messenger" }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); idle() }

        // in her app, Bea is shown first
        tap("Partners")
        assertNotNull(panel.findText("2 yes · 1 maybe · 1 no"), panel.allText())
        assertNotNull(panel.findText("✓ Yes: oral, spanking"))
        assertNotNull(panel.findText("Last scene recap: Bea on the office desk"))
        assertNull(panel.findText("Last scene recap: Anna was tied to the bed"))
        screenshot(panel, "partners-panel")
        // her pet names are typed with a tap
        tap("kitten")
        assertEquals("kitten", field.text.toString())
        tap("💬 Anna")
        assertNotNull(panel.findText("Last scene recap: Anna was tied to the bed"))
        assertNotNull(panel.findText("Her limits: no pain"))
        // the text in the style for Bea, only with her
        assertNull(panel.findText("💬 as to Bea"))
        tap("💬 Bea")
        assertNotNull(panel.findText("How you write to her: Short · all lowercase"))
        field.setText("I miss you SO much")
        field.setSelection(field.text.length)
        tap("Edit")
        tap("💬 as to Bea")
        assertEquals("i miss you so much", field.text.toString())
        // in another app, its partner first again
        panel.packageName = { "com.whatsapp" }
        panel.showTab(WritingToolsView.Tab.PARTNERS)
        idle()
        assertTrue(panel.allText().indexOf("[💬 Anna]") < panel.allText().indexOf("[💬 Bea]"))
        assertNotNull(panel.findText("1 yes · 0 maybe · 0 no"))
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
