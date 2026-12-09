// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.graphics.Paint
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** emojis are drawn with the bundled Noto Color Emoji font, so new emojis show even if the phone's font lacks them */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BundledEmojiFontTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @Test
    fun bundledFontIsUsedByDefault() {
        KeyboardTypeface.clearCache()
        val typeface = assertNotNull(KeyboardTypeface.emojiTypeface())
        val paint = Paint().apply { setTypeface(typeface) }
        assertTrue(paint.hasGlyph("🫩"), "face with bags under eyes (emoji 16.0)")
        SupportedEmojis.load(latinIME)
        assertFalse(SupportedEmojis.isUnsupported("🫩"))

        latinIME.prefs().edit { putBoolean(Settings.PREF_BUNDLED_EMOJI_FONT, false) }
        KeyboardTypeface.clearCache()
        assertNull(KeyboardTypeface.emojiTypeface(), "the phone's font is used")
    }
}
