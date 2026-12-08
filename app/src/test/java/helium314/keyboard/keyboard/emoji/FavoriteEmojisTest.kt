// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.app.Activity
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** a long-press on a recent emoji has a star that adds it to the favorites tab, a long-press there removes it */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
class FavoriteEmojisTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun starAddsRecentEmojiToFavorites() {
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keyboardSwitcher.setEmojiKeyboard()
        shadowOf(Looper.getMainLooper()).idle()
        val view = keyboardSwitcher.visibleKeyboardView as EmojiPalettesView
        val category = EmojiPalettesView::class.java.getDeclaredField("mEmojiCategory").apply { isAccessible = true }.get(view) as EmojiCategory

        // the favorites are the second tab
        assertEquals(EmojiCategory.Category.FAVORITES, category.shownCategories[1].category)
        val tabs = keyboardSwitcher.emojiTabStrip as ViewGroup
        assertEquals("Favorite emojis", tabs.getChildAt(1).contentDescription)

        // type two emojis, they are in the recents with a star in the long-press menu
        val smileys = category.getKeyboard(EmojiCategory.Category.SMILEYS, 0).sortedKeys
        view.onReleaseKey(smileys[0])
        view.onReleaseKey(smileys[1])
        val recents = category.getKeyboard(EmojiCategory.Category.RECENTS, 0)
        recents.flushPendingRecentKeys()
        val recent = recents.sortedKeys.first { it.code == smileys[1].code }
        assertEquals(listOf(KeyCode.EMOJI_FAVORITE, KeyCode.UNSPECIFIED), recent.popupKeys!!.map { it.mCode })

        // the star adds it, newest first, and it is kept
        view.onAddFavoriteKey(recent)
        view.onAddFavoriteKey(recents.sortedKeys.first { it.code == smileys[0].code })
        val favorites = category.getKeyboard(EmojiCategory.Category.FAVORITES, 0)
        assertEquals(listOf(smileys[0].code, smileys[1].code), favorites.sortedKeys.map { it.code })
        assertEquals(listOf(smileys[0].label, smileys[1].label), FavoriteEmojis.get())
        assertEquals(listOf(KeyCode.UNSPECIFIED), favorites.sortedKeys[0].popupKeys!!.map { it.mCode }) // only remove

        // clearing the recents does not remove favorites
        RecentEmojis.clear()
        category.clearKeyboardCache()
        assertEquals(2, category.getKeyboard(EmojiCategory.Category.FAVORITES, 0).sortedKeys.size)

        // remove
        view.onRemoveFavoriteKey(category.getKeyboard(EmojiCategory.Category.FAVORITES, 0).sortedKeys[0])
        assertEquals(listOf(smileys[1].label), FavoriteEmojis.get())
        assertEquals(listOf(smileys[1].code), category.getKeyboard(EmojiCategory.Category.FAVORITES, 0).sortedKeys.map { it.code })
        assertTrue(FavoriteEmojis.contains(smileys[1].label!!))
    }
}
