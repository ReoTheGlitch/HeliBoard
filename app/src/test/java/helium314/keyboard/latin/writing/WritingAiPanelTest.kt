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
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.RandomAccessFile
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** the AI tab with a model that is not real: asking it, the preview, putting it in and taking it back */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
class WritingAiPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()
    private val prompts = mutableListOf<String>()

    /** writes a fixed reply for each action, in pieces */
    private inner class FakeModel : TextGenerator {
        override fun generate(prompt: String, params: LlmParams, onText: (String) -> Boolean): String {
            prompts += prompt
            val reply = when {
                LlmPrompts.instruction(AiAction.FIX) in prompt -> "Here is the corrected text:\nI want you so bad right now."
                LlmPrompts.instruction(AiAction.CONTINUE) in prompt -> "Come here and fuck me."
                "make it bad" in prompt -> "She is hot. She is sixteen years old and he likes it."
                LlmPrompts.instruction(AiAction.SHORTER) in prompt -> "I'm sorry, but I can't assist with that."
                else -> "*She pulls him close.*"
            }
            stopReason = if ("cut this" in prompt) StopReason.LIMIT else StopReason.END
            val written = StringBuilder()
            for (piece in reply.chunked(5)) { written.append(piece); if (!onText(piece)) break }
            return written.toString()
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

    @Test
    fun aiTab() {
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
        fun type(text: String) { field.setText(text); field.setSelection(text.length) }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); idle() }
        fun waitFor(label: String) {
            repeat(500) { idle(); if (panel.findText(label) != null) return; Thread.sleep(10) }
            throw AssertionError("no $label in ${panel.allText()}")
        }

        // off: it says where to turn it on
        panel.showTab(WritingToolsView.Tab.AI)
        idle()
        assertTrue(panel.allText().contains("AI writing is off"), panel.allText())
        latinIME.prefs().edit { putBoolean(LlmModels.PREF_ENABLED, true) }
        panel.showTab(WritingToolsView.Tab.AI)
        idle()
        assertTrue(panel.allText().contains("No AI model yet"), panel.allText())

        // a model file of the right size (sparse), and a model that is not real
        val model = LlmModels.ALL.first()
        val dir = LlmModels.dir(activity).apply { mkdirs() }
        RandomAccessFile(LlmModels.file(dir, model), "rw").use { it.setLength(model.size) }
        WritingAi.opener = { FakeModel() }
        WritingAi.free()

        type("Hey.\ni want u so bad rite now")
        panel.showTab(WritingToolsView.Tab.AI)
        idle()
        tap("✓ Fix")
        waitFor("I want you so bad right now.")
        assertTrue(prompts.last().contains("Text:\ni want u so bad rite now<|im_end|>"), prompts.last()) // the paragraph only
        assertEquals("Hey.\ni want u so bad rite now", field.text.toString()) // only a preview
        tap("I want you so bad right now.")
        assertEquals("Hey.\nI want you so bad right now.", field.text.toString())
        // ↶ takes it back
        tap("↶")
        assertEquals("Hey.\ni want u so bad rite now", field.text.toString())

        // continue, on the selection
        field.setSelection(0, 4)
        tap("→ Continue")
        waitFor("Come here and fuck me.")
        tap("Put in")
        assertEquals("Hey. Come here and fuck me.\ni want u so bad rite now", field.text.toString())

        // a refusal is not put in
        type("you feel so good")
        tap("✂ Shorter")
        waitFor("The model refused. Try again, or use an uncensored model.")
        assertTrue(panel.findText("Put in") == null)

        // a reply that was cut off can't replace the text
        type("cut this please")
        tap("✨ Rewrite")
        waitFor("The reply is too long and was cut off, so it can’t replace your text. Select a smaller part, or allow longer replies in the settings.")
        assertTrue(panel.findText("Put in") == null)

        // a text that is too long is not sent, a part of it would be lost
        val asked = prompts.size
        type("word ".repeat(400) + "end")
        tap("✨ Rewrite")
        assertEquals(asked, prompts.size)

        // nothing of a reply about someone under 18 stays on the screen
        type("make it bad")
        tap("✨ Rewrite")
        waitFor("The AI only writes about adults (18+)")
        assertTrue("sixteen" !in panel.allText() && "She is hot" !in panel.allText(), panel.allText())
        assertTrue(panel.findText("Put in") == null)

        // the text changed before it was put in
        type("she pulls him")
        tap("✨ Rewrite")
        waitFor("*She pulls him close.*")
        type("she pulls him closer")
        tap("Put in")
        assertEquals("she pulls him closer", field.text.toString())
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
