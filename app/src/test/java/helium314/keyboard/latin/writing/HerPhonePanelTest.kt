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
        latinIME.prefs().edit(commit = true) { remove("writing_group_name_format").remove("writing_group_next") }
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
        assertNotNull(panel.find { "Her phone" in it.text })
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
    fun groupChat() {
        val panel = openPanel(Scene("Party", "Jake", listOf("Mia", "Dana")))
        // off: only the way in, and lines go in as they are
        assertNull(panel.findText("Mia: …"))
        panel.tap("📱 Mia: ${panel.message()}")
        assertTrue(!field.text.startsWith("Mia"), field.text.toString())
        field.setText("")
        panel.tap("🗣 Group chat")
        val message = panel.message()
        panel.tap("📱 Mia: $message")
        assertEquals("Mia: $message", field.text.toString())
        panel.tap("⏭ Next after each line")
        panel.tap("Mia: …")
        panel.tap("*Mia* …")
        panel.scrollTo("[Mia] …")
        screenshot(panel, "group-chat")
        field.setText("")
        panel.showTab(WritingToolsView.Tab.SOUNDS)
        idle()
        screenshot(panel, "group-chat-sounds")
        assertNotNull(panel.findText("🗣 Mia"))
        assertNull(panel.findText("Mia")) // not twice
        val line = WritingLists.load(latinIME).first { it.voice == Voice.HER }.entries.first { '{' !in it }
        latinIME.prefs().edit { putString("writing_list", WritingLists.load(latinIME).first { it.voice == Voice.HER }.name) }
        panel.insertEntry(line) { it }
        idle()
        // each on her own line, and the next one talks
        assertEquals("[Mia] $line", field.text.toString())
        assertEquals(1, Scenes.load(latinIME).focus)
        panel.insertEntry(line) { it }
        idle()
        assertEquals("[Mia] $line\n[Dana] $line", field.text.toString())
        assertEquals(listOf("Mia", "Dana"), Story.of(latinIME, Scenes.load(latinIME).scene).turns.takeLast(2))
        panel.tap("🗣 Dana")
        assertEquals(1, Scenes.load(latinIME).focus)
        // the names stay when her line is changed
        panel.showTab(WritingToolsView.Tab.EDIT)
        idle()
        panel.tap("OHHH CAPS")
        assertTrue(field.text.toString().substringAfter('\n').startsWith("[Dana] "), field.text.toString())
        // ideas of the AI are hers
        useModel()
        panel.showTab(WritingToolsView.Tab.AI)
        idle()
        field.setText("")
        panel.tap("💡 " + latinIME.getString(R.string.writing_ai_ideas))
        repeat(500) { idle(); if (panel.findText("Say please.") == null) Thread.sleep(10) }
        assertTrue("Dana could write next" in prompts.last(), prompts.last())
        panel.tap("Say please.")
        assertEquals("[Dana] Say please.", field.text.toString())
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun groupChatNarrow() {
        val panel = openPanel(Scene("Party", "Jake", listOf("Mia", "Dana", "Zoe")), SceneStory(groupChat = true))
        panel.scrollTo("🗣 Group chat")
        screenshot(panel, "group-chat-narrow")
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

    /** what the meters and a client's answer offer is said by the one it is for */
    @Test fun otherLinesInAGroup() {
        val request = ClientRequest(Client("Mike"), "Dana", "have dinner with me", "dinner date", 80.0, 100.0)
        val panel = openPanel(Scene("Rent", "Jake", listOf("Mia", "Dana"), "s"), SceneStory(groupChat = true, request = request))
        panel.insertSaidBy("Dana", "okay, Mike")
        idle()
        assertEquals("Dana: okay, Mike", field.text.toString().trim())
        assertEquals(1, Scenes.load(latinIME).focus)
        assertEquals("Dana", Story.of(latinIME, Scenes.load(latinIME).scene).turns.last())
        // nobody of the group: no name, and not on Dana's line
        panel.insertSaidBy("Eve", "hello")
        assertEquals("Dana: okay, Mike\nhello", field.text.toString().trim())
    }

    /** the meters and a request don't bring another message */
    @Test fun messageStays() {
        openPanel(Scene("Rent", "Jake", listOf("Mia", "Dana"), "s"), SceneStory(recap = listOf("Mia moved in")))
        fun text() = Scenes.load(latinIME).let { HerPhone.message(latinIME, it, Story.of(latinIME, it.scene), null, true)!!.second.text }
        val first = text()
        Story.change(latinIME) { Meters.changed(Turns.take(Turns.take(it, "Mia"), "Mia"), "Mia", MeterKind.TRUST, 1, 1000L) }
        assertEquals(first, text())
    }

    /** with the cursor in a text that is there already each one keeps her own words */
    @Test fun inTheMiddleOfAText() {
        val panel = openPanel(Scene("Party", "Jake", listOf("Mia", "Dana"), "s"), SceneStory(groupChat = true))
        fun put(text: String, at: Int, action: () -> Unit): String {
            field.setText(text)
            field.setSelection(at)
            action()
            idle()
            return field.text.toString()
        }
        assertEquals("Mia: hey\nDana: hi", put("Dana: hi", 0) { panel.insertSaid("hey") })
        assertEquals("Dana: hi\nMia: hey\nDana: there", put("Dana: hi there", 8) { panel.insertSaid("hey") }.replace("  ", " "))
        // the cursor stays after her words
        assertEquals("Dana: hi\nMia: hey", field.text.substring(0, field.selectionStart))
        assertEquals("Mia: hey\nI smile", put("I smile", 0) { panel.insertSaid("hey") })
        // her own line goes on
        assertEquals("Mia: hi hey there", put("Mia: hi there", 7) { panel.insertSaid("hey") })
        // ↶ takes all of it back
        put("Dana: hi there", 8) { panel.insertSaid("hey") }
        assertNotNull(panel.findText("↶")).performClick()
        idle()
        assertEquals("Dana: hi there", field.text.toString())
        // instead of the selection
        field.setText("Mia: hi\nDana: old words")
        field.setSelection(14, 23)
        panel.insertSaidBy("Dana", "yes")
        idle()
        assertEquals("Mia: hi\nDana: yes", field.text.toString())
    }

    /** what nobody of the group says is not on her line: the user's character, truth or dare, a client */
    @Test fun notHerWords() {
        val request = ClientRequest(Client("Mike"), "Mia", "have dinner with me", "dinner date", 80.0, 100.0)
        val panel = openPanel(Scene("Rent", "Jake", listOf("Mia", "Dana"), "s"), SceneStory(groupChat = true, request = request, recap = listOf("Mia moved in")))
        field.setText("Mia: hi")
        field.setSelection(7)
        panel.insertSaidBy("Jake", "okay")
        idle()
        assertEquals("Mia: hi\nokay", field.text.toString())
        field.setText("Mia: hi")
        field.setSelection(7)
        latinIME.prefs().edit(commit = true) { putString("writing_story_folded", "money=0,recap=0,dice=0") }
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        assertNotNull(panel.find { it.text.startsWith("📩 Mike") }, panel.allText()).performClick()
        idle()
        assertTrue(field.text.startsWith("Mia: hi\n*Mike"), field.text.toString())
        field.setText("Mia: hi")
        field.setSelection(7)
        panel.tap(latinIME.getString(R.string.writing_dice_truth))
        assertNotNull(panel.find { it.text.startsWith("Truth for ") }, panel.allText()).performClick()
        idle()
        assertTrue(field.text.startsWith("Mia: hi\nTruth for "), field.text.toString())
        field.setText("Mia: hi")
        field.setSelection(7)
        panel.tap(latinIME.getString(R.string.writing_story_paste_recap))
        assertTrue(field.text.startsWith("Mia: hi\nSo far: "), field.text.toString())
        latinIME.prefs().edit(commit = true) { remove("writing_story_folded") }
    }

    /** a space after what is closed, none in what was just opened */
    @Test fun spaces() {
        openPanel(Scene("Rent", "Jake", listOf("Mia")))
        val ic = field.onCreateInputConnection(EditorInfo())
        fun put(before: String): String {
            field.setText(before)
            field.setSelection(before.length)
            EditorText(ic).insert("mmh")
            return field.text.toString()
        }
        listOf("*blushes*", "\"hey\"", "ahh~", "_really_", "**no**", "~~no~~", "hi", "*a* \"b\"").forEach { assertEquals("$it mmh", put(it)) }
        listOf("*", "\"", "hi *", "**", "~~", "(", "*grins* \"", "", "hi ").forEach { assertEquals(it + "mmh", put(it)) }
    }
}
