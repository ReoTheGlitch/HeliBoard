// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** the counts are decoded once, and again when the setting was changed elsewhere (e.g. a restored backup) */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class EmojiUsageTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @Test
    fun countsFollowTheSetting() {
        EmojiUsage.clear()
        EmojiUsage.add("😀")
        EmojiUsage.add("😂")
        EmojiUsage.add("😂")
        assertEquals(listOf("😀" to 1, "😂" to 2), EmojiUsage.getCounts().toList())
        assertEquals(listOf("😂", "😀"), EmojiUsage.getTop(2))

        // a changed copy does not change the counts
        EmojiUsage.getCounts().clear()
        assertEquals(listOf("😀" to 1, "😂" to 2), EmojiUsage.getCounts().toList())

        // changed elsewhere
        latinIME.prefs().edit().putString(Settings.PREF_EMOJI_USAGE_COUNTS, """{"🙂":5,"😀":7}""").commit()
        assertEquals(listOf("🙂" to 5, "😀" to 7), EmojiUsage.getCounts().toList())
        EmojiUsage.add("🙂")
        assertEquals(listOf("🙂" to 6, "😀" to 7), EmojiUsage.getCounts().toList())

        EmojiUsage.remove("😀")
        assertEquals(listOf("🙂" to 6), EmojiUsage.getCounts().toList())
        EmojiUsage.clear()
        assertEquals(emptyList(), EmojiUsage.getCounts().toList())
    }
}
