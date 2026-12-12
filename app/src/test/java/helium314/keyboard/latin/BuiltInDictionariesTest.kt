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

/** Arabic, Egyptian and other dialects, Arabizi, English, Arabic and Arabizi slang and emoji dictionaries are in the app */
@RunWith(RobolectricTestRunner::class)
class BuiltInDictionariesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun builtIn(locale: String, emoji: Boolean) =
        DictionaryFactory.getAvailableDictsForLocale(locale.constructLocale(), context, emoji).second

    @Test
    fun arabicHasMainDialectsAndEmoji() {
        assertEquals(listOf("arabizi_en.dict", "arabizislang_en.dict", "emoji_en.dict", "main_en-US.dict", "slang_en.dict").sorted(), builtIn("en-US", true).sorted())
        assertEquals(listOf("dialects_ar.dict", "emoji_ar.dict", "main_ar.dict", "slang_ar.dict").sorted(), builtIn("ar", true).sorted())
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
    fun arabicAndArabiziSlangDictionaries() {
        listOf("slang_ar.dict" to "slang:ar", "arabizislang_en.dict" to "arabizislang:en").forEach { (asset, id) ->
            val bytes = context.assets.open("dicts/$asset").use { it.readBytes() }
            assertEquals("9bc13afe00ca", bytes.take(6).joinToString("") { "%02x".format(it) })
            val header = String(bytes, 0, 200, Charsets.ISO_8859_1).split('\u001f')
            assertEquals(id, header[header.indexOf("dictionary") + 1])
        }
        // Arabizi slang loads wherever Arabizi loads
        listOf("en-US", "en-GB", "en").forEach {
            val dicts = builtIn(it, false)
            assertTrue("arabizi_en.dict" in dicts && "arabizislang_en.dict" in dicts, dicts.toString())
        }
        assertTrue("slang_ar.dict" in builtIn("ar", false))
    }

    private fun readSource(name: String) = helium314.keyboard.latin.makedict.DictIO.readCombinedDictionary(
        listOf("../dictionaries/$name", "dictionaries/$name").first { java.io.File(it).exists() })

    @Test
    fun arabicSlangDictionaryPredictsTheNextWord() {
        // the binary dictionary can only be read by native code, so read its source (dictionaries/slang_ar.combined)
        val dict = readSource("slang_ar.combined")
        fun word(w: String) = assertNotNull(helium314.keyboard.latin.makedict.FusionDictionary.findWordInTree(dict.mRootNodeArray, w), w)
        fun next(w: String) = word(w).bigrams.orEmpty().map { it.mWord }
        assertTrue("زبي" in next("مص"), next("مص").toString()) // suck my dick
        listOf("كسك", "طيزك").forEach { assertTrue(it in next("انيك"), next("انيك").toString()) }
        assertTrue("شرموطة" in next("يا"), next("يا").toString())
        assertTrue(word("شرموطة").isPossiblyOffensive)
        assertTrue(word("شرموطه").isPossiblyOffensive) // also with ه for ة
        assertTrue(!word("حبيبتي").isPossiblyOffensive)
        assertEquals("🍆", word("زب").shortcutTargets.orEmpty().firstOrNull()?.mWord)
    }

    @Test
    fun arabiziSlangDictionaryPredictsTheNextWord() {
        val dict = readSource("arabizislang_en.combined")
        fun word(w: String) = assertNotNull(helium314.keyboard.latin.makedict.FusionDictionary.findWordInTree(dict.mRootNodeArray, w), w)
        fun next(w: String) = word(w).bigrams.orEmpty().map { it.mWord }
        assertTrue("zebi" in next("mosi"), next("mosi").toString())
        assertTrue("aneekek" in next("3ayez"), next("3ayez").toString())
        assertTrue("sharmota" in next("ya"), next("ya").toString())
        assertTrue(word("sharmota").isPossiblyOffensive)
        assertTrue(!word("7abibti").isPossiblyOffensive)
        assertEquals("🍑", word("teez").shortcutTargets.orEmpty().firstOrNull()?.mWord)
    }

    @Test
    fun slangBigramsCanBeStored() {
        // the binary format stores a bigram as 4 bits between the unigram f of the target and 255, and only
        // for a target in the same dictionary; shortcut f 15 would let autocorrect replace the word with the emoji
        listOf("slang_en.combined", "slang_ar.combined", "arabizislang_en.combined").forEach { name ->
            val dict = readSource(name)
            dict.forEach { word ->
                word.mShortcutTargets.orEmpty().forEach { assertTrue(it.probability in 12..14, "$name ${word.mWord} ${it.mWord}") }
                word.mNgrams.orEmpty().forEach { ngram ->
                    val target = assertNotNull(helium314.keyboard.latin.makedict.FusionDictionary.findWordInTree(dict.mRootNodeArray, ngram.mTargetWord.mWord), "$name ${ngram.mTargetWord.mWord}")
                    assertTrue(ngram.mTargetWord.probability >= target.probability + 10, "$name ${word.mWord} -> ${ngram.mTargetWord.mWord}")
                }
            }
        }
    }

    @Test
    fun builtInAddOnDictionariesCanBeTurnedOff() {
        val en = "en-US".constructLocale()
        assertEquals(listOf("arabizi", "arabizislang", "slang"), DictionaryFactory.getBuiltInAddOnTypes(context, en))
        assertEquals(listOf("dialects", "slang"), DictionaryFactory.getBuiltInAddOnTypes(context, "ar".constructLocale()))
        assertTrue(DictionaryFactory.isBuiltInDictionaryEnabled(context, "slang", en), "on by default")

        // an extracted built-in dictionary and one added by the user
        val extracted = assertNotNull(DictionaryInfoUtils.extractAssetsDictionary("slang_en.dict", en, context))
        val userDict = java.io.File(extracted.parentFile, "slang_user.dict").apply { writeBytes(extracted.readBytes()) }
        fun cached() = DictionaryFactory.getAvailableDictsForLocale(en, context, true).first.map { it.name }
        assertTrue("slang.dict" in cached() && "slang_user.dict" in cached(), cached().toString())

        // off for English: not loaded from the assets or the cache folder, for every English locale
        DictionaryFactory.setBuiltInDictionaryEnabled(context, "slang", en, false)
        assertTrue("slang.dict" !in cached(), cached().toString())
        assertTrue("slang_user.dict" in cached(), "added dictionaries are not affected")
        extracted.delete()
        listOf("en-US", "en-GB").forEach { assertTrue("slang_en.dict" !in builtIn(it, true), builtIn(it, true).toString()) }
        assertTrue("arabizislang_en.dict" in builtIn("en-US", true), "other types stay on")
        assertTrue("slang_ar.dict" in builtIn("ar", true), "other languages stay on")
        assertTrue(DictionaryFactory.isBuiltInDictionaryEnabled(context, "main", en), "main can't be turned off here")

        // on again
        DictionaryFactory.setBuiltInDictionaryEnabled(context, "slang", en, true)
        assertTrue("slang_en.dict" in builtIn("en-US", true))
        userDict.delete()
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
