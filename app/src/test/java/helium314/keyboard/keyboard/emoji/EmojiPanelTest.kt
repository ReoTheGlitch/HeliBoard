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
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.StringUtils
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** the text styles tab (big letters, Elder Futhark runes, Galactic letters), kaomoji and the most used emoji row */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmojiPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun textStylesKaomojiAndMostUsedRow() {
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keyboardSwitcher.setEmojiKeyboard()
        shadowOf(Looper.getMainLooper()).idle()
        val tabs = keyboardSwitcher.emojiTabStrip as ViewGroup
        val tabNames = (0 until tabs.childCount).map { tabs.getChildAt(it).contentDescription.toString() }
        // runes and Galactic letters are styles of the one text converter tab, they have no tabs of their own
        assertTrue("Elder Futhark runes" !in tabNames && "Standard Galactic Alphabet" !in tabNames, tabNames.toString())
        // the panels come last, the pages that can be swiped through end before them
        assertEquals(listOf("Kaomoji", "Text styles", "GIFs and stickers"), tabNames.takeLast(3))
        val pager = keyboardSwitcher.visibleKeyboardView!!.findViewById<androidx.viewpager2.widget.ViewPager2>(helium314.keyboard.latin.R.id.emoji_pager)
        assertEquals(tabNames.size - 2, pager.adapter!!.itemCount)
        // tabs are wide enough to touch, the strip scrolls
        val minWidth = 44 * latinIME.resources.displayMetrics.density
        assertTrue((0 until tabs.childCount).all { tabs.getChildAt(it).layoutParams.width >= minWidth - 1 })
        assertTrue(tabs.parent is android.widget.HorizontalScrollView)

        val view = keyboardSwitcher.visibleKeyboardView as EmojiPalettesView
        val category = EmojiPalettesView::class.java.getDeclaredField("mEmojiCategory")
            .apply { isAccessible = true }.get(view) as EmojiCategory

        fun showTab(description: String, name: String) {
            val t = (0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.contentDescription == description }
            assertTrue(t.performClick())
            shadowOf(Looper.getMainLooper()).idle()
            screenshot(inputView, name)
        }
        showTab("Kaomoji", "kaomoji-tab")
        showTab("Text styles", "text-styles-tab")
        assertTrue(category.getKeyboard(EmojiCategory.Category.LETTERS, 0).sortedKeys.isEmpty(), "the converter has no emoji page")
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

        // runes and Galactic letters are chosen in the same tab; the typed text stays when the style changes
        "Steve".forEach { panel.inputKeyboard.onCodeInput(it.code, -1, -1, false) }
        panel.findViewWithContentDescription("ᚠ Runes").performClick()
        assertEquals(TextStyle.RUNES, panel.style)
        assertEquals("Steve", panel.currentText)
        panel.findViewWithContentDescription("⍑ Galactic").performClick()
        assertEquals(TextStyle.GALACTIC, TextStyle.saved(), "the chosen style is remembered")
        screenshot(inputView, "converter-galactic")
        assertEquals("ᓭℸ̣ᒷ⍊ᒷ ", TextStyle.GALACTIC.textToType("Steve"), "runes and Galactic letters get a space after them")
        assertEquals("ᚦᛁᛊ ᚱᛟᚲᛊ ", TextStyle.RUNES.textToType("This rocks"))
        assertEquals("ᚱᛟᚲ ", TextStyle.RUNES.textToType("rock "), "no second space")
        assertEquals(BigLetters.convert("reo"), TextStyle.BIG_LETTERS.textToType("reo"))
        panel.insert()
        assertEquals(listOf("Steve"), TextStyle.GALACTIC.recents.get(), "each style keeps its own recents")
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
        assertEquals(View.VISIBLE, panel.visibility, "still in the text converter tab")
        assertEquals(TextStyle.GALACTIC, panel.style)
        assertEquals("", panel.currentText, "text that was not inserted is not kept, it could show in another app")
        clickTabOf(tabs, EmojiCategory.Category.LETTERS)
        val kaomoji = category.getKeyboard(EmojiCategory.Category.KAOMOJI, 0).sortedKeys
        val smiley = category.getKeyboard(EmojiCategory.Category.SMILEYS, 0).sortedKeys.first()
        assertTrue(kaomoji[0].width > 2 * smiley.width, "kaomoji keys are wide")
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
        val clear = EmojiPalettesView::class.java.getDeclaredMethod("clearRecentKeys").apply { isAccessible = true }
        clear.invoke(view)
        assertTrue(EmojiUsage.getCounts().isNotEmpty(), "it only asks the first time")
        clear.invoke(view)
        assertTrue(EmojiUsage.getCounts().isEmpty())
        assertEquals(View.GONE, row.visibility)

        // emoticons are shrunk to fit their key, in their tab and in the most used row
        showTab("Emoticons", "emoticons-tab")
        val emoticons = category.getKeyboard(EmojiCategory.Category.EMOTICONS, 0).sortedKeys
        assertTrue(emoticons.all { it.needsAutoScale() })
        assertTrue(emoticons.none { it.label == "(╯°" }, "no broken pieces of kaomoji")
        assertTrue(emoticons.none { it.label!!.contains("\\'") }, "no escaped quotes")
        EmojiUsage.add("(╯°□°)╯︵ ┻━┻") // e.g. from an older version, the key is not in any loaded tab
        EmojiUsage.add(smileys[5].label!!)
        category.reloadMostUsed()
        val mostUsed = category.getMostUsedKeyboard().sortedKeys
        assertTrue(mostUsed.first { it.label == "(╯°□°)╯︵ ┻━┻" }.needsAutoScale())
        assertTrue(!mostUsed.first { it.label == smileys[5].label }.needsAutoScale(), "emojis keep their size")
        // the flags tab has no single regional indicator letters, they are in the text styles tab
        val flags = category.getKeyboard(EmojiCategory.Category.FLAGS, 0).sortedKeys
        assertTrue(flags.none { StringUtils.codePointCount(it.label) == 1 && Character.codePointAt(it.label, 0) in 0x1F1E6..0x1F1FF })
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
