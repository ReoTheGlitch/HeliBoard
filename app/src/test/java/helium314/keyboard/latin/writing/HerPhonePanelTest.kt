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
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.RandomAccessFile
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** her phone in the story tab: the message is put in with a tap, another one, and ideas to answer it */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HerPhonePanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()
    private lateinit var field: EditText
    private val prompts = mutableListOf<String>()

    private inner class FakeModel : TextGenerator {
        override fun generate(prompt: String, params: LlmParams, onText: (String) -> Boolean): String {
            prompts += prompt
            return "1. On my way.\n2. Say please.\n3. Not tonight.".also { onText(it) }
        }
        override var stopReason = StopReason.END
        override fun cancel() {}
        override fun close() {}
    }

    @After
    fun reset() {
        WritingAi.opener = { LlmEngine.open(it) }
        WritingAi.free()
    }

    private fun openPanel(scene: Scene, story: SceneStory = SceneStory()): WritingToolsView {
        Scenes.save(latinIME, Scenes.State(listOf(scene), 0, 0))
        Story.change(latinIME) { story }
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        field = EditText(activity)
        activity.setContentView(FrameLayout(activity).apply {
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
            addView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 200 })
        })
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        val ic = field.onCreateInputConnection(EditorInfo())
        return inputView.findViewById<WritingToolsView>(R.id.writing_tools_view).apply {
            inputConnection = { ic }
            showTab(WritingToolsView.Tab.STORY)
            idle()
        }
    }

    private fun useModel() {
        latinIME.prefs().edit { putBoolean(LlmModels.PREF_ENABLED, true) }
        val model = LlmModels.ALL.first()
        RandomAccessFile(LlmModels.file(LlmModels.dir(latinIME).apply { mkdirs() }, model), "rw").use { it.setLength(model.size) }
        WritingAi.opener = { FakeModel() }
        WritingAi.free()
    }

    @Test
    fun herPhone() {
        val panel = openPanel(Scene("Rent", "Jake", listOf("Mia")))
        assertNotNull(panel.findText("Her phone"))
        val message = panel.message()
        panel.showTab(WritingToolsView.Tab.SOUNDS)
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        assertEquals(message, panel.message())
        assertNull(panel.findText("↩ Reply ideas")) // no AI
        panel.tap("📱 Mia: $message")
        assertEquals(message, field.text.toString())
        assertNotNull(panel.find { it.contentDescription == "Another message" }).performClick()
        idle()
        val other = panel.message()
        assertNotEquals(message, other)
        // with the AI: one tap for ideas to answer her
        useModel()
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        panel.scrollTo("↩ Reply ideas")
        screenshot(panel, "her-phone")
        panel.tap("↩ Reply ideas")
        repeat(500) { idle(); if (panel.findText("Say please.") == null) Thread.sleep(10) }
        assertNotNull(panel.findText("Say please."), panel.allText())
        assertTrue("The message of Mia:\n$other<|im_end|>" in prompts.last() && "written by Jake to Mia" in prompts.last(), prompts.last())
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun narrowAndDark() {
        val panel = openPanel(Scene("Rent", "Jake", listOf("Mia")), SceneStory(debts = listOf(Debt("rent", 800.0, dueWhen = DueWhen(1000)))))
        assertTrue("rent" in panel.message().lowercase() || "$800" in panel.message(), panel.message())
        panel.scrollTo("📱 Mia: ${panel.message()}")
        screenshot(panel, "her-phone-narrow")
    }

    @Test
    fun nothingWithoutAPartner() {
        val panel = openPanel(Scene("Alone", "Jake"))
        assertNull(panel.findText("Her phone"))
    }

    private fun View.message() = assertNotNull(find { it.text.startsWith("📱 ") }, allText()).text.toString().substringAfter(": ")
    private fun View.tap(label: String) { assertNotNull(findText(label), "no $label in ${allText()}").performClick(); idle() }
    private fun View.scrollTo(label: String) {
        val view = findText(label)!!
        view.requestRectangleOnScreen(android.graphics.Rect(0, 0, view.width, view.height * 3), true)
        idle()
    }
    private fun screenshot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun View.findText(text: String) = find { it.text.toString() == text }
    private fun View.find(which: (TextView) -> Boolean): TextView? {
        if (this is TextView && isShown && which(this)) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).find(which)?.let { return it }
        return null
    }
    private fun View.allText(): String = if (this is TextView) "[$text]"
        else if (this is ViewGroup) (0 until childCount).joinToString("") { getChildAt(it).allText() } else ""
}
