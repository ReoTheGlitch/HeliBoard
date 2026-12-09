// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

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
