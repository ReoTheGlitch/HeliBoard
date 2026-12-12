// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class DraftsTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun drafts() {
        var drafts = Drafts.with(emptyList(), "chat", "She leans in and whispers something", 1)
        // the same message that grew is updated, not added again
        drafts = Drafts.with(drafts, "chat", "She leans in and whispers something filthy in your ear", 2)
        assertEquals(listOf("She leans in and whispers something filthy in your ear"), drafts.map { it.text })
        // a new message is added on top, the old one stays
        drafts = Drafts.with(drafts, "chat", "A different message that is long enough", 3)
        assertEquals(2, drafts.size)
        // the same text again moves to the top
        drafts = Drafts.with(drafts, "mail", "She leans in and whispers something filthy in your ear", 4)
        assertEquals(listOf(4L, 3L), drafts.map { it.time })
        Drafts.keep(context, "chat", "One more message that is long enough")
        Drafts.keep(context, "mail", "Another app's message that is long enough")
        assertEquals(2, Drafts.load(context).size)
        Drafts.remove(context, Drafts.load(context).first())
        assertEquals(listOf("One more message that is long enough"), Drafts.load(context).map { it.text })
    }

    @Test
    fun names() {
        assertEquals(setOf("Mia", "Rose", "Sara", "O'Neil"), Names.words(listOf("Mia Rose", "Sara & O'Neil", "the club", "X", "R2D2")))
    }

    @Test
    fun triggers() {
        Cards.save(context, Card(kind = CardKind.SNIPPET, title = "Intro", text = "(( I play {me} ))", trigger = ";intro"))
        Scenes.save(context, Scenes.State(listOf(Scene("s", "Jake")), 0, 0))
        assertEquals(";intro" to "(( I play Jake ))", SnippetTriggers.find(context, "hey ;intro"))
        assertEquals(";intro" to "(( I play Jake ))", SnippetTriggers.find(context, ";intro"))
        assertNull(SnippetTriggers.find(context, "hey;intro"))
        assertNull(SnippetTriggers.find(context, "intro"))
    }

    @Test
    fun thesaurus() {
        assertEquals(true, Thesaurus.synonyms(context, "said").contains("whispered"))
        assertEquals(true, Thesaurus.synonyms(context, "Said").contains("Whispered"))
        assertEquals(emptyList(), Thesaurus.synonyms(context, "qwxz"))
        assertEquals(listOf("look" to 3), Thesaurus.repeats("I look. You look. They look at that, and that, and that."))
    }
}
