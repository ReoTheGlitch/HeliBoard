// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class BeatSuggestionsTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun closingQuote() {
        assertTrue(BeatSuggestions.afterClosingQuote("\"Come here\""))
        assertTrue(BeatSuggestions.afterClosingQuote("She said \"come here\" "))
        assertTrue(BeatSuggestions.afterClosingQuote("“come here”"))
        assertTrue(BeatSuggestions.afterClosingQuote("first line\n\"hi\""))
        // an opening quote, an empty pair, nothing said, no quote
        assertFalse(BeatSuggestions.afterClosingQuote("She said \""))
        assertFalse(BeatSuggestions.afterClosingQuote("\"\""))
        assertFalse(BeatSuggestions.afterClosingQuote("\"hi\"  "))
        assertFalse(BeatSuggestions.afterClosingQuote("come here"))
        assertFalse(BeatSuggestions.afterClosingQuote(""))
        assertFalse(BeatSuggestions.afterClosingQuote(null))
    }

    @Test
    fun beatsFromTheLists() {
        WritingLists.save(context, "## Moves [beat] [nsfw]\n*pulls {her} close*\n*grins*\n\n## Soft [moan]\nmmh\n\n## Hers [beat] [her]\n*bites her lip*\n")
        val beats = BeatSuggestions.beats(context, null)
        // spicy lists first, only beats, the names filled in
        assertEquals(listOf("*pulls baby close*", "*bites her lip*", "*grins*"), beats)
        // the used one comes first, and goes to the recent list as its line
        BeatSuggestions.picked(context, "*pulls baby close*")
        assertEquals("*pulls {her} close*", WritingLists.recent(context).first())
        assertEquals("*pulls baby close*", BeatSuggestions.beats(context, null).first())
        // spicy off in the app
        SpicyApps.set(context.prefs(), "app", false)
        assertEquals(listOf("*bites her lip*"), BeatSuggestions.beats(context, "app"))
        // nothing of the lists when locked or in panic
        val prefs = context.prefs()
        WritingLock.setPin(prefs, "2580")
        assertTrue(BeatSuggestions.beats(context, null).isNotEmpty())
        WritingLock.lock(prefs)
        assertTrue(BeatSuggestions.beats(context, null).isEmpty())
        WritingLock.removePin(prefs)
        WritingLock.panic(prefs)
        assertTrue(BeatSuggestions.beats(context, null).isEmpty())
        WritingLock.endPanic(prefs)
        assertTrue(BeatSuggestions.beats(context, null).isNotEmpty())
        // turned off
        context.prefs().edit().putBoolean(BeatSuggestions.PREF, false).apply()
        assertTrue(BeatSuggestions.beats(context, null).isEmpty())
        context.prefs().edit().remove(BeatSuggestions.PREF).apply() // the preferences stay for the next tests
    }

    @Test
    fun spaces() {
        assertEquals(" *grins* ", BeatSuggestions.textToInsert("*grins*", '"'.code))
        assertEquals("*grins* ", BeatSuggestions.textToInsert("*grins*", ' '.code))
    }
}
