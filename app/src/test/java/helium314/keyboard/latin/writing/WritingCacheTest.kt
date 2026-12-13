// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

/** the files of the writing tools are read once, and again after every change */
@RunWith(RobolectricTestRunner::class)
class WritingCacheTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val dir get() = File(context.filesDir, "writing").apply { mkdirs() }

    @Test
    fun unchangedFileIsReadOnce() {
        val file = File(dir, "test.txt").apply { writeText("one") }
        val cache = FileCache<String>()
        var reads = 0
        assertEquals("one", cache.get(file) { reads++; file.readText() })
        assertEquals("one", cache.get(file) { reads++; file.readText() })
        assertEquals(1, reads)
    }

    @Test
    fun changedFileIsReadAgain() {
        val file = File(dir, "test.txt").apply { writeText("one") }
        val cache = FileCache<String>()
        cache.get(file) { file.readText() }
        // changed by something else, e.g. a restored backup: other size
        file.writeText("three")
        assertEquals("three", cache.get(file) { file.readText() })
        // same size, other time
        file.writeText("seven")
        file.setLastModified(file.lastModified() - 5000)
        assertEquals("seven", cache.get(file) { file.readText() })
        // same size and time, but saved by the app
        val time = file.lastModified()
        WritingFiles.write(file, "eight")
        file.setLastModified(time)
        assertEquals("eight", cache.get(file) { file.readText() })
        // removed
        file.delete()
        assertEquals("gone", cache.get(file) { if (file.exists()) file.readText() else "gone" })
    }

    @Test
    fun savesAreLoaded() {
        val first = Cards.load(context)
        assertSame(first, Cards.load(context))
        val card = Card(kind = CardKind.SNIPPET, title = "One", text = "text")
        Cards.save(context, card)
        assertEquals(listOf("One"), Cards.load(context).map { it.title })
        Cards.save(context, card.copy(title = "Two"))
        assertEquals(listOf("Two"), Cards.load(context).map { it.title })
        Cards.remove(context, card.id)
        assertEquals(emptyList(), Cards.load(context))

        Scenes.load(context)
        Scenes.save(context, Scenes.State(listOf(Scene("a", "Jake")), 0, 0))
        assertEquals("Jake", Scenes.load(context).scene?.me)
        Scenes.save(context, Scenes.State(listOf(Scene("a", "Sam")), 0, 0))
        assertEquals("Sam", Scenes.load(context).scene?.me)

        Drafts.load(context)
        Drafts.keep(context, "chat", "A message that is long enough to keep")
        assertEquals(listOf("A message that is long enough to keep"), Drafts.load(context).map { it.text })
        Drafts.clear(context)
        assertEquals(emptyList(), Drafts.load(context))

        val defaults = WritingLists.load(context)
        assertSame(defaults, WritingLists.load(context))
        WritingLists.save(context, "## Mine\nhehe")
        assertEquals(listOf("Mine"), WritingLists.load(context).map { it.name })
        WritingLists.file(context).delete() // the defaults again
        assertEquals(defaults.map { it.name }, WritingLists.load(context).map { it.name })

        WritingLists.addRecent(context, "first")
        WritingLists.addRecent(context, "second")
        assertEquals(listOf("second", "first"), WritingLists.recent(context))
    }

    @Test
    fun restoredFileIsLoaded() {
        Cards.save(context, Card("a", CardKind.SNIPPET, "Old", "text"))
        assertEquals(listOf("Old"), Cards.load(context).map { it.title })
        val previous = Cards.load(context)
        File(dir, "cards.json").writeText("""[{"id":"b","kind":"SNIPPET","title":"Restored","text":"t"}]""")
        val restored = Cards.load(context)
        assertNotSame(previous, restored)
        assertEquals(listOf("Restored"), restored.map { it.title })
    }

    @Test
    fun triggersFollowTheCards() {
        val card = Card(kind = CardKind.SNIPPET, title = "Intro", text = "hello", trigger = ";hi")
        Cards.save(context, card)
        assertEquals(true, SnippetTriggers.hasAny(context))
        assertEquals(";hi" to "hello", SnippetTriggers.find(context, "say ;hi"))
        Cards.save(context, card.copy(text = "hello there", trigger = ";yo"))
        assertNull(SnippetTriggers.find(context, "say ;hi"))
        assertEquals(";yo" to "hello there", SnippetTriggers.find(context, "say ;yo"))
        Cards.remove(context, card.id)
        assertEquals(false, SnippetTriggers.hasAny(context))
        assertNull(SnippetTriggers.find(context, "say ;yo"))

        // a restored file is noticed a moment later
        File(dir, "cards.json").writeText("""[{"id":"b","kind":"SNIPPET","title":"R","text":"restored","trigger":";r"}]""")
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3))
        assertEquals(";r" to "restored", SnippetTriggers.find(context, ";r"))
    }
}
