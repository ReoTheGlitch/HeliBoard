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
        type("she gives me a look")
        tap("≈ Show synonyms")
        tap("stare")
        assertEquals("she gives me a stare", field.text.toString())
        type("Look")
        tap("≈ Show synonyms")
        assertNotNull(panel.findText("Gaze"))
        screenshot(inputView, "writing-edit")

        // sounds are inserted with a space
        type("hey")
        panel.showTab(WritingToolsView.Tab.SOUNDS)
        idle()
        tap("Rough")
        tap("fuuuck")
        assertEquals("hey fuuuck", field.text.toString())
        screenshot(inputView, "writing-sounds")
        // the last used are on top
        panel.showTab(WritingToolsView.Tab.SOUNDS)
        idle()
        assertNotNull(panel.findText("🕘 Recent"))

        // the filter: her lines, his lines, all
        tap("All lines")
        assertNotNull(panel.findText("Her lines"))
        assertNotNull(panel.findText("Rough"))
        assertTrue(panel.findText("Dom (him)") == null)
        tap("Her lines")
        assertNotNull(panel.findText("Dom (him)"))
        assertTrue(panel.findText("Rough") == null)
        tap("His lines")

        // names of the scene fill the lines, the chosen partner is {her}
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Night out", "Jake", listOf("Mia", "Sara", "Lexi"))), 0, 0))
        soundsTab(panel)
        tap("Group (him)")
        assertNotNull(panel.findText("Mia, kiss Sara"))
        assertNotNull(panel.findText("look at me, Mia, Sara and Lexi"))
        tap("Sara")
        assertNotNull(panel.findText("Sara, kiss Lexi"))
        type("")
        tap("Sara, kiss Lexi")
        assertEquals("Sara, kiss Lexi", field.text.toString())
        assertNotNull(panel.findText("👥 Night out"))
        screenshot(inputView, "writing-scene")

        // a combo is an action, a sound and a line
        type("")
        tap("🔀 Combo")
        assertTrue(field.text.toString().startsWith("*"), field.text.toString())
        type("")
        tap("🎲 Random")
        assertTrue(field.text.isNotEmpty())
        tap("All lines")

        // cards paste with one tap, names of the scene filled
        val card = Card(kind = CardKind.SNIPPET, title = "Intro", text = "(( Hi! I play {me}. ))")
        Cards.save(latinIME, card)
        panel.showTab(WritingToolsView.Tab.CARDS)
        idle()
        type("")
        tap("✂ Intro")
        assertEquals("(( Hi! I play Jake. ))", field.text.toString())
        screenshot(inputView, "writing-cards")

        // spicy is turned off and on again per app
        val prefs = helium314.keyboard.latin.utils.DeviceProtectedUtils.getSharedPreferences(latinIME)
        panel.packageName = { "com.example.work" }
        panel.spicyAllowed = { SpicyApps.allowed(prefs, "com.example.work") }
        soundsTab(panel)
        assertNotNull(panel.findText("Rough"), panel.allText())
        tap("🌶 Spicy here")
        assertTrue(panel.findText("Rough") == null, "no spicy lists where they are not wanted")
        assertTrue(!SpicyApps.allowed(prefs, "com.example.work") && SpicyApps.allowed(prefs, "com.example.chat"))
        tap("🌶 Spicy off here")
        assertNotNull(panel.findText("Rough"))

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
        assertTrue(WritingLists.load(latinIME).any { it.nsfw && "Dirty talk (her)" == it.name && it.voice == Voice.HER && it.kind == Kind.TALK })
        // tags are not part of the name
        val tagged = WritingLists.parse("## Group [nsfw] [him] [talk]\nline\n## Beats [beat]\n*x*")
        assertEquals(listOf("Group", "Beats"), tagged.map { it.name })
        assertEquals(listOf(Voice.HIM, null), tagged.map { it.voice })
        assertEquals(listOf(Kind.TALK, Kind.BEAT), tagged.map { it.kind })
        WritingLists.save(latinIME, "## Mine\nhehe")
        assertEquals(listOf("Mine"), WritingLists.load(latinIME).map { it.name })
    }

    @Test
    fun mergeDefaults() {
        val user = "# mine\n## Soft\nmm\nmy own\n\n## Mine\nhehe\n"
        val defaults = "## Soft [her]\nmm\nah\n\n## Loud [nsfw]\nAH!\n"
        val merged = WritingLists.mergeDefaults(user, defaults)
        assertEquals("# mine\n## Soft\nmm\nmy own\nah\n\n## Mine\nhehe\n\n## Loud [nsfw]\nAH!\n", merged)
        // nothing more to add the second time
        assertEquals(merged, WritingLists.mergeDefaults(merged, defaults))
        // the app's lists have every line
        val all = WritingLists.defaults(latinIME)
        assertEquals(WritingLists.parse(all), WritingLists.parse(WritingLists.mergeDefaults(all, all)))
    }

    @Test
    fun names() {
        val scene = Scene("s", "Jake", listOf("Mia", "Sara"))
        assertEquals("fuck, Jake", Scenes.fill("fuck, {me}", scene, 0))
        assertEquals("Sara, kiss Mia", Scenes.fill("{her}, kiss {other}", scene, 1))
        assertEquals("Mia and Sara", Scenes.fill("{them}", scene, 0))
        assertEquals("Sara", Scenes.fill("{her2}", scene, 0))
        // without names, words that fit
        assertEquals("good girl, baby", Scenes.fill("good girl, {her}", null, 0))
        assertEquals("look at me, you two", Scenes.fill("look at me, {them}", Scene("s"), 0))
        assertEquals("no {braces} changed", Scenes.fill("no {braces} changed", scene, 0))
        Scenes.save(latinIME, Scenes.State(listOf(scene, Scene("t")), 1, 1))
        assertEquals(Scenes.State(listOf(scene, Scene("t")), 1, 1), Scenes.load(latinIME))
        // a line that is never filled: every placeholder of the app's lists is known
        WritingLists.parse(WritingLists.defaults(latinIME)).flatMap { it.entries }.forEach {
            assertTrue(!Scenes.fill(it, scene, 0).contains('{'), it)
        }
    }

    private fun soundsTab(panel: WritingToolsView) {
        panel.showTab(WritingToolsView.Tab.SOUNDS)
        idle()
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
