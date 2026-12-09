// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import helium314.keyboard.ShadowInputMethodService

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.KeyboardSwitcher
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

/** the emoji panel has a tab with the runes of the Elder Futhark */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RunesTabTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun runesTabShowsElderFuthark() {
        val runes = KeyboardLayoutSet.Builder.buildEmojiClipBottomRow(latinIME, null).getKeyboard(KeyboardElement.EMOJI_RUNES)
        assertEquals("ᚠᚢᚦᚨᚱᚲᚷᚹᚺᚾᛁᛃᛇᛈᛉᛊᛏᛒᛖᛗᛚᛜᛞᛟ᛫᛬᛭", runes.sortedKeys.joinToString("") { it.label.orEmpty() })
        assertTrue(runes.sortedKeys.all { it.code == it.label!!.codePointAt(0) }, "a tap types the rune")
        assertEquals(listOf("f", "u", "th"), runes.sortedKeys.take(3).map { it.hintLabel }, "the latin letters are shown faintly")
        assertEquals(null, runes.sortedKeys.last().hintLabel)

        // the Standard Galactic Alphabet (enchanting table letters), with the latin letters
        val galactic = KeyboardLayoutSet.Builder.buildEmojiClipBottomRow(latinIME, null).getKeyboard(KeyboardElement.EMOJI_GALACTIC)
        assertEquals(('a'..'z').map { it.toString() }, galactic.sortedKeys.map { it.hintLabel })
        assertEquals("ᔑ", galactic.sortedKeys[0].label)
        val p = galactic.sortedKeys[15]
        assertEquals("!¡", p.label)
        assertEquals("!¡", p.outputText, "letters made of two characters are typed whole")

        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keyboardSwitcher.setEmojiKeyboard()
        shadowOf(Looper.getMainLooper()).idle()
        val tabs = keyboardSwitcher.emojiTabStrip as ViewGroup
        val tab = assertNotNull((0 until tabs.childCount).map { tabs.getChildAt(it) }
            .firstOrNull { it.contentDescription == "Elder Futhark runes" }, "tabs: ${(0 until tabs.childCount).map { tabs.getChildAt(it).contentDescription }}")
        assertNotNull((tab as ImageView).drawable)
        assertEquals("Standard Galactic Alphabet", tabs.getChildAt(tabs.indexOfChild(tab) + 1).contentDescription) // next to the runes
        assertTrue(tab.performClick())
        shadowOf(Looper.getMainLooper()).idle()
        screenshot(inputView, "runes-tab")
        assertTrue(tabs.getChildAt(tabs.indexOfChild(tab) + 1).performClick())
        shadowOf(Looper.getMainLooper()).idle()
        screenshot(inputView, "galactic-tab")

        // the letters are where they are on a qwerty keyboard: q above a, a left of s
        val view = keyboardSwitcher.visibleKeyboardView as EmojiPalettesView
        val category = EmojiPalettesView::class.java.getDeclaredField("mEmojiCategory")
            .apply { isAccessible = true }.get(view) as EmojiCategory
        val sga = category.getKeyboard(EmojiCategory.Category.GALACTIC, 0).sortedKeys.associateBy { it.hintLabel }
        assertTrue(sga["q"]!!.y < sga["a"]!!.y && sga["a"]!!.y < sga["z"]!!.y)
        assertTrue(sga["q"]!!.x < sga["w"]!!.x && sga["q"]!!.x < sga["a"]!!.x && sga["a"]!!.x < sga["z"]!!.x)
        assertEquals(sga["a"]!!.y, sga["l"]!!.y)
        val runeKeys = category.getKeyboard(EmojiCategory.Category.RUNES, 0).sortedKeys
        assertEquals(27, runeKeys.map { it.x to it.y }.toSet().size, "no runes on top of each other")

        // typing a letter does not put it in the recents
        val recentsBefore = RecentEmojis.get()
        view.onReleaseKey(sga["r"]!!)
        assertEquals(recentsBefore, RecentEmojis.get())

        fun showTab(description: String, name: String) {
            val t = (0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.contentDescription == description }
            assertTrue(t.performClick())
            shadowOf(Looper.getMainLooper()).idle()
            screenshot(inputView, name)
        }
        showTab("Kaomoji", "kaomoji-tab")
        showTab("Letter emojis", "letters-tab")
        val letters = category.getKeyboard(EmojiCategory.Category.LETTERS, 0).sortedKeys.associateBy { it.hintLabel }
        assertEquals("\uD83C\uDDF7\u200B", letters["r"]!!.outputText, "a space without width, so two letters don't become a flag")
        // the letter tab converts typed text to big letters
        val panel = view.findViewById<BigLettersPanel>(helium314.keyboard.latin.R.id.big_letters_panel)
        assertEquals(View.VISIBLE, panel.visibility)
        "Reo 1".forEach { panel.inputKeyboard.onCodeInput(it.code, -1, -1, false) }
        assertEquals("Reo 1", panel.currentText)
        screenshot(inputView, "big-letters-typing")
        panel.inputKeyboard.onCodeInput(helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.DELETE, -1, -1, false)
        panel.inputKeyboard.onCodeInput(helium314.keyboard.latin.common.Constants.CODE_ENTER, -1, -1, false) // enter types it in the app
        assertEquals("", panel.currentText)
        assertEquals(listOf("Reo "), TextStyle.BIG_LETTERS.recents.get())
        screenshot(inputView, "big-letters-recents")

        // the rune and Galactic tabs convert the same way, each keeps its own text and recents
        fun typeIn(tabCategory: EmojiCategory.Category, text: String): String {
            assertTrue((0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.tag == tabCategory }.performClick())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.VISIBLE, panel.visibility)
            text.forEach { panel.inputKeyboard.onCodeInput(it.code, -1, -1, false) }
            screenshot(inputView, "converter-${tabCategory.name.lowercase()}")
            panel.insert()
            return TextStyle.of(tabCategory)!!.convert(text)
        }
        assertEquals("ᚦᛁᛊ ᚱᛟᚲᛊ", typeIn(EmojiCategory.Category.RUNES, "This rocks"))
        assertEquals(listOf("This rocks"), TextStyle.RUNES.recents.get())
        assertEquals("ᓭℸ̣ᒷ⍊ᒷ", typeIn(EmojiCategory.Category.GALACTIC, "Steve"))
        assertEquals(listOf("Reo "), TextStyle.BIG_LETTERS.recents.get())

        // ✕ goes back to the normal keyboard, and its keys type in the app again, not in the converter
        val listenerField = helium314.keyboard.keyboard.PointerTracker::class.java.getDeclaredField("sListener").apply { isAccessible = true }
        assertEquals(panel.inputKeyboard, listenerField.get(null))
        "secret".forEach { panel.inputKeyboard.onCodeInput(it.code, -1, -1, false) } // typed, but not inserted
        panel.findViewWithContentDescription("Back to the keyboard").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(keyboardSwitcher.visibleKeyboardView !is EmojiPalettesView)
        assertTrue(listenerField.get(null) != panel.inputKeyboard, "main keyboard still typing into the converter")
        keyboardSwitcher.setEmojiKeyboard()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, panel.visibility, "still in the Galactic tab")
        assertEquals("", panel.currentText, "text that was not inserted is not kept, it could show in another app")
        clickTabOf(tabs, EmojiCategory.Category.LETTERS)
        val kaomoji = category.getKeyboard(EmojiCategory.Category.KAOMOJI, 0).sortedKeys
        assertTrue(kaomoji[0].width > 2 * sga["a"]!!.width, "kaomoji keys are wide")
        assertTrue(EmojiUsage.getCounts().isEmpty(), "letters are not counted as emojis")

        // the most used emojis are shown in a row above every tab, most used first
        val row = view.findViewById<EmojiPageKeyboardView>(helium314.keyboard.latin.R.id.emoji_most_used_row)
        assertEquals(View.GONE, row.visibility, "no row before any emoji was typed")
        fun clickTab(c: EmojiCategory.Category) {
            assertTrue((0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.tag == c }.performClick())
            shadowOf(Looper.getMainLooper()).idle()
        }
        clickTab(EmojiCategory.Category.SMILEYS)
        val smileys = category.getKeyboard(EmojiCategory.Category.SMILEYS, 0).sortedKeys
        repeat(3) { view.onReleaseKey(smileys[5]) }
        view.onReleaseKey(smileys[1])
        clickTab(EmojiCategory.Category.KAOMOJI)
        view.onReleaseKey(kaomoji[0])
        assertEquals(mapOf(smileys[5].label!! to 3, smileys[1].label!! to 1), EmojiUsage.getCounts().toMap())
        keyboardSwitcher.reloadMainKeyboard() // close and reopen the emoji view
        shadowOf(Looper.getMainLooper()).idle()
        keyboardSwitcher.setEmojiKeyboard()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, row.visibility)
        val rowKeys = category.getMostUsedKeyboard().sortedKeys
        assertEquals(listOf(smileys[5].label, smileys[1].label), rowKeys.map { it.label })
        screenshot(inputView, "most-used-row")
        clickTab(EmojiCategory.Category.LETTERS)
        view.onReleaseKey(rowKeys[1]) // typing from the row while in the letters tab still counts
        assertEquals(2, EmojiUsage.getCounts()[smileys[1].label])
        view.onRemoveMostUsedKey(rowKeys[0])
        assertEquals(listOf(smileys[1].label), category.getMostUsedKeyboard().sortedKeys.map { it.label })

        // clearing the recents (long-press on the recents tab) also clears the most used row
        clickTab(EmojiCategory.Category.SMILEYS)
        EmojiPalettesView::class.java.getDeclaredMethod("clearRecentKeys").apply { isAccessible = true }.invoke(view)
        assertTrue(EmojiUsage.getCounts().isEmpty())
        assertEquals(View.GONE, row.visibility)
    }

    private fun clickTabOf(tabs: ViewGroup, c: EmojiCategory.Category) {
        assertTrue((0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.tag == c }.performClick())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun View.findViewWithContentDescription(description: String): View {
        val out = ArrayList<View>()
        findViewsWithText(out, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return out.first()
    }

    private fun screenshot(view: View, name: String) {
        view.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
