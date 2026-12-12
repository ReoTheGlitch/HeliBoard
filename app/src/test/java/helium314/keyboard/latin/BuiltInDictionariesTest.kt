// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.dictionary.DictionaryFactory
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Arabic, Egyptian and other dialects, Arabizi, English slang and emoji dictionaries are in the app */
@RunWith(RobolectricTestRunner::class)
class BuiltInDictionariesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun builtIn(locale: String, emoji: Boolean) =
        DictionaryFactory.getAvailableDictsForLocale(locale.constructLocale(), context, emoji).second

    @Test
    fun arabicHasMainDialectsAndEmoji() {
        assertEquals(listOf("arabizi_en.dict", "emoji_en.dict", "main_en-US.dict", "slang_en.dict").sorted(), builtIn("en-US", true).sorted())
        assertEquals(listOf("dialects_ar.dict", "emoji_ar.dict", "main_ar.dict").sorted(), builtIn("ar", true).sorted())
        assertTrue(builtIn("ar", false).none { it.startsWith("emoji") }, "no emoji suggestions when they are off")
    }

    @Test
    fun englishSlangDictionary() {
        // the header is read by native code, which is not in tests: check the magic number, version 202 and the attributes
        val bytes = context.assets.open("dicts/slang_en.dict").use { it.readBytes() }
        assertEquals("9bc13afe00ca", bytes.take(6).joinToString("") { "%02x".format(it) })
        val header = String(bytes, 0, 200, Charsets.ISO_8859_1).split('\u001f')
        assertEquals("slang:en", header[header.indexOf("dictionary") + 1])
        assertEquals("en", header[header.indexOf("locale") + 1].take(2))
        assertTrue("slang_en.dict" in builtIn("en-GB", false))
    }

    @Test
    fun englishSlangDictionaryPredictsTheNextWord() {
        // the binary dictionary can only be read by native code, so read its source (dictionaries/slang_en.combined)
        val source = listOf("../dictionaries/slang_en.combined", "dictionaries/slang_en.combined").first { java.io.File(it).exists() }
        val dict = helium314.keyboard.latin.makedict.DictIO.readCombinedDictionary(source)
        fun next(word: String) = helium314.keyboard.latin.makedict.FusionDictionary.findWordInTree(dict.mRootNodeArray, word)
            ?.bigrams.orEmpty().map { it.mWord }
        assertTrue("my" in next("suck"), next("suck").toString())
        listOf("dick", "cock", "pussy").forEach { assertTrue(it in next("my"), next("my").toString()) }
        // sexting emoji are suggested after the word
        fun emoji(word: String) = helium314.keyboard.latin.makedict.FusionDictionary.findWordInTree(dict.mRootNodeArray, word)
            ?.shortcutTargets.orEmpty().map { it.mWord }
        assertEquals("🍆", emoji("dick").firstOrNull())
        assertEquals("🍑", emoji("ass").firstOrNull())
        assertTrue("💦" in emoji("cum"))
    }

    @Test
    fun emojiDictionaryIsExtractedForEmojiSearch() {
        listOf("en-US" to "emoji_en.dict", "ar" to "emoji_ar.dict").forEach { (locale, asset) ->
            val file = assertNotNull(DictionaryInfoUtils.getCachedDictForLocaleAndType(locale.constructLocale(), "emoji", context), locale)
            assertEquals("emoji.dict", file.name)
            assertTrue(context.assets.open("dicts/$asset").readBytes().contentEquals(file.readBytes()))
            // found again without extracting
            assertEquals(file, DictionaryInfoUtils.getCachedDictForLocaleAndType(locale.constructLocale(), "emoji", context))
        }
        assertNull(DictionaryInfoUtils.getCachedDictForLocaleAndType("de".constructLocale(), "emoji", context))

        // the extracted emoji dictionary is not used for suggestions when emoji suggestions are off
        val cached = DictionaryFactory.getAvailableDictsForLocale("ar".constructLocale(), context, false).first
        assertTrue(cached.none { it.name == "emoji.dict" }, cached.joinToString { it.name })
        assertTrue(DictionaryFactory.getAvailableDictsForLocale("ar".constructLocale(), context, true).first.any { it.name == "emoji.dict" })
    }
}
