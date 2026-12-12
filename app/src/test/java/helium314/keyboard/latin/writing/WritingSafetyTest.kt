// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** the user's writing data is never lost */
@RunWith(RobolectricTestRunner::class)
class WritingSafetyTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val dir get() = File(context.filesDir, "writing").apply { mkdirs() }

    @Test
    fun shorterTextDoesNotReplaceADraft() {
        val story = "She leans in and whispers " + "something filthy ".repeat(100)
        val drafts = Drafts.with(listOf(Draft("chat", story, 1)), "chat", "She leans in and whispers hi", 2)
        assertEquals(2, drafts.size)
        assertTrue(drafts.any { it.text == story })
    }

    @Test
    fun brokenCardsAreKept() {
        val broken = """[{"id":"a","kind":"SNIPPET","title":"ok","text":"t"},{"kind":"SNIPPET","title":"no id"}"""
        File(dir, "cards.json").writeText(broken)
        assertEquals(emptyList(), Cards.load(context).map { it.title }) // the file can't be read at all
        Cards.save(context, Card("b", CardKind.SNIPPET, "new", "text"))
        val copies = dir.listFiles()!!.filter { it.name.startsWith("cards.json.broken-") }
        assertEquals(1, copies.size)
        assertEquals(broken, copies[0].readText())
    }

    @Test
    fun oneBadCardIsSkippedAndKept() {
        File(dir, "cards.json").writeText("""[{"id":"a","kind":"SNIPPET","title":"ok","text":"t"},{"kind":"SNIPPET","title":"no id"}]""")
        assertEquals(listOf("ok"), Cards.load(context).map { it.title })
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("cards.json.broken-") })
    }

    @Test
    fun brokenScenesAndDraftsAreKept() {
        File(dir, "scenes.json").writeText("{not json")
        File(dir, "drafts.json").writeText("[not json")
        Scenes.save(context, Scenes.load(context))
        Drafts.keep(context, "chat", "A message that is long enough to keep")
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("scenes.json.broken-") && it.readText() == "{not json" })
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("drafts.json.broken-") && it.readText() == "[not json" })
    }

    @Test
    fun listsBeforeASaveAreBackedUp() {
        WritingLists.save(context, "## One\nfirst")
        WritingLists.save(context, "## One\nsecond")
        assertEquals("## One\nfirst", WritingLists.backup(context).readText())
        assertFalse(File(dir, "sounds.txt.part").exists())
    }

    @Test
    fun moansAreNotSpellingMistakes() {
        listOf("pleeease", "f-fuck", "Mmmmh", "g-god").forEach { assertTrue(GrammarChecker.isMoan(it), it) }
        listOf("teh", "well-known", "speling").forEach { assertFalse(GrammarChecker.isMoan(it), it) }
    }
}
