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
import org.junit.After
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

/** the cards tab of the writing tools: sorting, pins, groups, tags, letters and the menu of a held card */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WritingCardsTabTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    // the prefs are kept for the next tests (DeviceProtectedUtils keeps them), they start on the tab they expect
    @After
    fun reset() {
        latinIME.prefs().edit().remove("writing_tab").remove("writing_card_sort").remove("writing_cards_collapsed")
            .remove("writing_card_tag").commit()
    }

    @Test
    fun cardsTab() {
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
        /** the shown text is in this order */
        fun assertOrder(vararg labels: String) {
            val text = panel.allText()
            val positions = labels.map { text.indexOf("[$it]").also { i -> assertTrue(i >= 0, "no $it in $text") } }
            assertEquals(positions.sorted(), positions, text)
        }

        val mia = Card(kind = CardKind.CHARACTER, title = "Mia", text = "Mia — Female, 23", tags = listOf("Beach"))
        val zoe = Card(kind = CardKind.CHARACTER, title = "Zoe", text = "Zoe — Female, 25")
        val anna = Card(kind = CardKind.CHARACTER, title = "Anna", text = "Anna — Female, 30", pinned = true)
        val intro = Card(kind = CardKind.SNIPPET, title = "Intro", text = "(( Hi! ))", tags = listOf("beach", "Group chat"))
        listOf(mia, zoe, anna, intro).forEach { Cards.save(latinIME, it) }
        panel.showTab(WritingToolsView.Tab.CARDS)
        idle()

        // pinned first, then by name, in groups with their number
        assertOrder("👤 Characters 3 ▾", "★ 👤 Anna", "👤 Mia", "👤 Zoe", "✂ Snippets 1 ▾", "✂ Intro")
        // a paste is remembered: by recent, the last pasted come first (after the pinned)
        type("")
        tap("👤 Zoe")
        assertEquals("Zoe — Female, 25", field.text.toString())
        assertTrue(Cards.get(latinIME, zoe.id)!!.lastUsed > 0)
        tap("⇅ A–Z")
        assertOrder("★ 👤 Anna", "👤 Zoe", "👤 Mia")
        tap("⇅ Recent")
        assertOrder("★ 👤 Anna", "👤 Mia", "👤 Zoe")
        // a group folds
        tap("👤 Characters 3 ▾")
        assertNull(panel.findText("👤 Mia"))
        tap("👤 Characters 3 ▸")
        assertNotNull(panel.findText("👤 Mia"))
        // a tag shows only its cards, any case; the tag is remembered
        tap("🏷 Beach")
        assertNotNull(panel.findText("👤 Mia"))
        assertNotNull(panel.findText("✂ Intro"))
        assertNull(panel.findText("👤 Zoe"))
        assertNotNull(panel.findText("👤 Characters 1 ▾"))
        panel.showTab(WritingToolsView.Tab.CARDS)
        idle()
        assertNull(panel.findText("👤 Zoe"))
        tap("🏷 Group chat")
        assertNull(panel.findText("👤 Mia"))
        tap("All")
        assertNotNull(panel.findText("👤 Zoe"))
        // find by the first letter
        tap("🔍")
        tap("Z")
        assertNotNull(panel.findText("👤 Zoe"))
        assertNull(panel.findText("👤 Mia"))
        assertNull(panel.findText("✂ Intro"))
        tap("Z")
        assertNotNull(panel.findText("👤 Mia"))
        tap("I")
        assertNotNull(panel.findText("✂ Intro"))
        assertNull(panel.findText("👤 Characters 3 ▾"))
        tap("🔍")
        assertNull(panel.findText("I"))
        assertNotNull(panel.findText("👤 Mia"))
        screenshot(inputView, "writing-cards-organised")

        // hold a card for its menu: pin
        panel.findText("👤 Mia")!!.performLongClick()
        idle()
        screenshot(inputView, "writing-cards-menu")
        tap("☆ Pin")
        assertTrue(Cards.get(latinIME, mia.id)!!.pinned)
        assertOrder("★ 👤 Anna", "★ 👤 Mia", "👤 Zoe")
        panel.findText("★ 👤 Mia")!!.performLongClick()
        idle()
        tap("★ Unpin")
        assertTrue(!Cards.get(latinIME, mia.id)!!.pinned)
        // add to the scene, a new one when there is none
        panel.findText("👤 Mia")!!.performLongClick()
        idle()
        tap("+ Add to scene")
        assertEquals(Scene("Scene", partners = listOf("Mia")), Scenes.load(latinIME).scene)
        panel.findText("👤 Zoe")!!.performLongClick()
        idle()
        tap("+ Add to scene")
        assertEquals(listOf("Mia", "Zoe"), Scenes.load(latinIME).scene!!.partners)
        // the partners show to pick {her}
        assertNotNull(panel.findText("Zoe"))
        panel.findText("👤 Zoe")!!.performLongClick()
        idle()
        tap("👥 New scene")
        assertEquals(Scene("Zoe", partners = listOf("Zoe")), Scenes.load(latinIME).scene)
        // a copy is held next
        panel.findText("👤 Zoe")!!.performLongClick()
        idle()
        tap("⧉ Duplicate")
        assertEquals(5, Cards.load(latinIME).size)
        assertNotNull(panel.findText("👤 Zoe (copy)"))
        assertNotNull(panel.findText("☆ Pin"))
        // delete asks twice
        tap("🗑 Delete")
        assertEquals(5, Cards.load(latinIME).size)
        tap("Tap again to delete")
        assertEquals(4, Cards.load(latinIME).size)
        assertNull(panel.findText("👤 Zoe (copy)"))
        assertNull(panel.findText("☆ Pin"))
        // cancel closes the menu
        panel.findText("✂ Intro")!!.performLongClick()
        idle()
        assertNull(panel.findText("+ Add to scene"), "only characters are added to a scene")
        tap("Cancel")
        assertNull(panel.findText("☆ Pin"))

        // cards an AI wrote, from the clipboard: new cards with the tag "imported", a younger one left out
        val clipboard = latinIME.getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ai", "Here you go!\n\n**Character 1**\n- **Name:** Lexi\n" +
            "- **Age:** 25\n- **Hair:** pink bob\n\n**Character 2**\nName: Kim\nAge: 17\n"))
        tap("＋ New ▾")
        tap("📋 Import from clipboard")
        val lexi = Cards.load(latinIME).single { it.title == "Lexi" }
        assertEquals(listOf("imported"), lexi.tags)
        assertTrue(Cards.load(latinIME).none { it.title == "Kim" })
        assertNotNull(panel.findText("🏷 imported"))
        assertNotNull(panel.findText("👤 Lexi"))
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
