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
import android.widget.ScrollView
import android.widget.TextView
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
import org.robolectric.shadows.ShadowToast
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** the meters in the story tab */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeterPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @After fun reset() { latinIME.prefs().edit().remove(Meters.PREF_AUTO).remove("writing_story_folded").commit() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private val story get() = Story.of(latinIME, Scenes.load(latinIME).scene)

    private fun openPanel(): WritingToolsView {
        val inputView = KeyboardSwitcher.getInstance().onCreateInputView(latinIME, false)
        KeyboardSwitcher.getInstance().reloadMainKeyboard()
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(inputView)
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        return inputView.findViewById<WritingToolsView>(R.id.writing_tools_view).apply { showTab(WritingToolsView.Tab.STORY); idle() }
    }

    private fun views(view: View): List<TextView> = if (view is TextView) listOf(view)
        else (view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty()
    private fun View.find(label: String) = views(this).firstOrNull { it.text.toString() == label || it.contentDescription == label }
    private fun View.tap(label: String) {
        assertNotNull(find(label), "no $label in ${views(this).map { it.text }}").performClick()
        idle()
    }
    private fun screenshot(panel: View, label: String, name: String) {
        idle()
        var scroll = panel.find(label)!! as View
        val at = IntArray(2).also { scroll.getLocationInWindow(it) }[1]
        while (scroll !is ScrollView) scroll = scroll.parent as View
        scroll.scrollBy(0, at - IntArray(2).also { scroll.getLocationInWindow(it) }[1] - 40)
        val bitmap = Bitmap.createBitmap(panel.width, panel.height, Bitmap.Config.ARGB_8888)
        panel.draw(Canvas(bitmap))
        File("build/reports/clipboard-ui").apply { mkdirs() }.let { File(it, "$name.png").outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } }
    }

    private fun byTaps(name: String) {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia", "Dana"))), 0, 0))
        // one row until it is unfolded
        assertNull(openPanel().find("Mia, Trust: more"))
        StorySections.setFolded(latinIME, "meters", false)
        val panel = openPanel()
        assertNotNull(panel.find("Dana · trusts you"))
        repeat(2) { panel.tap("Mia, Jealousy: more") }
        assertEquals(listOf(3, 2, 0), Meters.of(story, "Mia").let { listOf(it.trust, it.jealousy, it.guilt) })
        assertEquals(0, story.heat)
        assertNotNull(panel.find("Mia · trusts you · keeps an eye on you"))
        assertTrue(!panel.find("Mia, Guilt: less")!!.isEnabled)
        // everything is wide enough to read and tap
        listOf("Mia, Trust: less", "Mia, Trust 3 of 5: what she could say", "Dana, Guilt: more").forEach {
            val view = panel.find(it)!!
            assertTrue(view.width >= 24 * panel.density && view.layout.getEllipsisCount(0) == 0 && view.lineCount == 1, "$it ${view.width}")
        }

        // by itself, with the reason, and back
        Story.change(latinIME) { it.copy(recap = listOf("Jake kissed Mia")) }
        assertEquals("💚 Dana 0 → 1: Jake kissed Mia", ShadowToast.getTextOfLatestToast())
        panel.showTab(WritingToolsView.Tab.STORY)
        screenshot(panel, "↩ 💚 Dana 0 → 1: Jake kissed Mia", name)
        panel.tap("↩ 💚 Dana 0 → 1: Jake kissed Mia")
        assertEquals(0, Meters.of(story, "Dana").jealousy)
        assertNull(panel.find("↩ 💚 Dana 0 → 1: Jake kissed Mia"))

        // what she could say
        val field = EditText(latinIME)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }
        panel.tap("Mia, Jealousy 2 of 5: what she could say")
        screenshot(panel, "three times. you've said her name three times", name + "_lines")
        panel.tap("what does Dana have that I don't? careful")
        assertEquals("what does Dana have that I don't? careful", field.text.toString().trim())
        assertEquals("Mia", story.turns.last())
        panel.tap("Moves by itself: on")
        assertEquals(false, Meters.isAuto(latinIME))
        assertNotNull(panel.find("Moves by itself: off"))
    }

    @Test fun meters() = byTaps("meters")

    @Test @Config(qualifiers = "w320dp-h560dp-night-xhdpi") fun metersSmall() = byTaps("meters_small")

    @Test fun nobodyThere() {
        Scenes.save(latinIME, Scenes.State(emptyList(), 0, 0))
        val panel = openPanel()
        assertNull(views(panel).firstOrNull { "Trust, jealousy" in it.text })
        assertNull(panel.meterSummary(Scenes.load(latinIME), story))
    }

    /** the folded row says how she feels, and first what just moved */
    @Test fun summary() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia", "Dana"))), 0, 0))
        val panel = openPanel()
        fun summary() = panel.meterSummary(Scenes.load(latinIME), story)
        assertEquals("Mia trusts you", summary())
        Story.change(latinIME) { it.copy(recap = listOf("Jake kissed Mia")) }
        assertEquals("💚 Dana 0 → 1: Jake kissed Mia", summary())
        assertEquals(0, Meters.of(story, "Mia").jealousy)
    }

    /** a client who asked and pays makes her feel guilty, taken back with the answer */
    @Test fun clientRequest() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"))), 0, 0))
        val payment = Payment("Mike", 80.0, "dinner date", "20:00")
        Story.change(latinIME) { it.copy(request = ClientRequest(Client("Mike"), "Mia", "have dinner with me", "dinner date", 80.0, 100.0)) }
        assertEquals(0, Meters.of(story, "Mia").guilt)
        val request = story.request!!
        Story.change(latinIME) { it.copy(payments = it.payments + payment, request = null) }
        assertEquals(1, Meters.of(story, "Mia").guilt)
        Story.change(latinIME) { RequestAnswer("s", request, "yes", "", payment).undone(it) }
        assertEquals(0, Meters.of(story, "Mia").guilt)
        assertEquals(request, story.request)
    }

    /** a copy of the scene has the payment too, but the answer is not shown there: he is offered as everybody who paid */
    @Test fun answerOfAnotherScene() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"), "r")), 0, 0))
        StorySections.setFolded(latinIME, "money", false)
        val panel = openPanel()
        val request = ClientRequest(Client("Mike"), "Mia", "have dinner with me", "dinner date", 80.0, 100.0)
        val payment = Payment("Mike", 80.0, "dinner date", "20:00")
        Story.change(latinIME) { it.copy(payments = listOf(payment)) }
        panel.requestAnswer = RequestAnswer("r", request, "yes", "", payment)
        val offer = latinIME.getString(R.string.writing_client_from_payment, "Mike")
        panel.showTab(WritingToolsView.Tab.STORY)
        assertEquals(1, views(panel).count { it.text.toString() == offer })
        SceneCopy.whatIf(latinIME, null)
        panel.showTab(WritingToolsView.Tab.STORY)
        assertEquals(1, views(panel).count { it.text.toString() == offer })
    }

    /** where spicy is off the folded money does not point to a request that is not shown there */
    @Test fun hotRequestWaits() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"), "r")), 0, 0))
        val panel = openPanel()
        Story.change(latinIME) { it.copy(request = ClientRequest(Client("Mike"), "Mia", "suck it", "blowjob", 80.0, 100.0, heat = 4)) }
        panel.spicyAllowed = { true }
        panel.showTab(WritingToolsView.Tab.STORY)
        assertTrue(views(panel).any { "📩 Mike" in it.text })
        panel.spicyAllowed = { false }
        panel.showTab(WritingToolsView.Tab.STORY)
        assertTrue(views(panel).none { "📩 Mike" in it.text })
        assertNotNull(story.request)
    }
}
