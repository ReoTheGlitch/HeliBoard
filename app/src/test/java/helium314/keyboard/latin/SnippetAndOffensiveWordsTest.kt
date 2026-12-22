// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.dictionary.DictionaryCollection
import helium314.keyboard.latin.makedict.ProbabilityInfo
import helium314.keyboard.latin.makedict.WordProperty
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.InputStyle
import helium314.keyboard.latin.writing.Card
import helium314.keyboard.latin.writing.CardKind
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.writing.Cards
import helium314.keyboard.latin.writing.WritingLists
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class SnippetAndOffensiveWordsTest {
    @Test
    fun snippetKeepsTheCursorPosition() {
        val latinIME = Robolectric.setupService(LatinIME::class.java)
        ShadowInputMethodService.reset()
        ShadowInputMethodService.text = "say ;hi"
        ShadowInputMethodService.selectionStart = 7
        ShadowInputMethodService.selectionEnd = 7
        val connection = latinIME.mInputLogic.mConnection
        connection.resetCachesUponCursorMoveAndReturnSuccess(7, 7, false)
        latinIME.mInputLogic.replaceTextBeforeCursor(3, "hello there ")
        assertEquals("say hello there ", ShadowInputMethodService.text)
        assertEquals(16, ShadowInputMethodService.cursor)
        // so the keyboard does not take it for a cursor that was moved by the app
        assertEquals(16, connection.expectedSelectionStart)
        assertEquals("say hello there ", connection.getTextBeforeCursor(50, 0).toString())
        latinIME.mInputLogic.replaceTextBeforeCursor(12, ";hi")
        assertEquals("say ;hi", ShadowInputMethodService.text)
        assertEquals(7, connection.expectedSelectionStart)
        ShadowInputMethodService.reset()
    }

    @Test
    fun nothingPrivateOnTheLockScreen() {
        val latinIME = Robolectric.setupService(LatinIME::class.java)
        ShadowInputMethodService.reset()
        val keyguard = shadowOf(latinIME.getSystemService(android.app.KeyguardManager::class.java))
        Cards.save(latinIME, Card(kind = CardKind.SNIPPET, title = "Intro", text = "private", trigger = ";hi"))
        ShadowInputMethodService.text = "say ;hi"
        ShadowInputMethodService.selectionStart = 7
        ShadowInputMethodService.selectionEnd = 7
        latinIME.mInputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(7, 7, false)
        keyguard.setIsDeviceLocked(true)
        latinIME.reloadSettings()
        assertTrue(Settings.getValues().mIsLocked)
        assertFalse(latinIME.expandSnippet())
        assertTrue(KeyCode.isIsBlockedWhenLocked(KeyCode.WRITING_TOOLS))
        assertFalse(KeyCode.isIsBlockedWhenLocked(KeyCode.WRITING_PANIC))
        keyguard.setIsDeviceLocked(false)
        latinIME.reloadSettings()
        assertTrue(latinIME.expandSnippet())
        assertEquals("say private ", ShadowInputMethodService.text)
        ShadowInputMethodService.reset()
    }

    @Test
    fun beatsWithoutNextWordSuggestions() {
        val latinIME = Robolectric.setupService(LatinIME::class.java)
        latinIME.prefs().edit().putBoolean(Settings.PREF_BIGRAM_PREDICTIONS, false).commit()
        KeyboardSwitcher.getInstance().onCreateInputView(latinIME, false)
        KeyboardSwitcher.getInstance().reloadMainKeyboard()
        latinIME.reloadSettings()
        assertFalse(Settings.getValues().mBigramPredictionEnabled)
        WritingLists.save(latinIME, "## Moves [beat]\n*grins*\n")
        fun shown(text: String): List<String> {
            ShadowInputMethodService.reset()
            ShadowInputMethodService.text = text
            ShadowInputMethodService.selectionStart = text.length
            ShadowInputMethodService.selectionEnd = text.length
            latinIME.mInputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(text.length, text.length, false)
            latinIME.mInputLogic.performUpdateSuggestionStripSync(Settings.getValues(), InputStyle.PREDICTION)
            val words = latinIME.mInputLogic.mSuggestedWords
            return (0 until words.size).map { words.getWord(it) }
        }
        assertEquals(listOf("*grins*"), shown("\"hi\""))
        assertFalse("*grins*" in shown("hi "))
        // no beats to show: also no next words
        WritingLists.save(latinIME, "## Soft [moan]\nmmh\n")
        assertEquals(emptyList(), shown("\"hi\""))
        ShadowInputMethodService.reset()
    }

    /** a dictionary with some words, and which of them are offensive */
    private class Words(private val words: Map<String, Boolean>) : Dictionary(TYPE_MAIN, Locale.ENGLISH) {
        override fun getSuggestions(composedData: helium314.keyboard.latin.common.ComposedData?, ngramContext: NgramContext?,
            proximityInfoHandle: Long, settingsValuesForSuggestion: helium314.keyboard.latin.settings.SettingsValuesForSuggestion?,
            sessionId: Int, weightForLocale: Float, inOutWeightOfLangModelVsSpatialModel: FloatArray?
        ) = null
        override fun isInDictionary(word: String) = word in words
        override fun getWordProperty(word: String, isBeginningOfSentence: Boolean) =
            WordProperty(word, ProbabilityInfo(100), null, null, false, words[word] == true)
    }

    @Test
    fun offensiveInAnyDictionary() {
        val main = DictionaryCollection(Dictionary.TYPE_MAIN, Locale.ENGLISH,
            listOf(Words(mapOf("hello" to false, "cock" to false)), Words(mapOf("cock" to true, "bae" to false))), floatArrayOf(1f, 1f))
        assertTrue(main.isPossiblyOffensive("cock"))
        assertFalse(main.isPossiblyOffensive("hello") || main.isPossiblyOffensive("bae") || main.isPossiblyOffensive("unknown"))
    }
}
