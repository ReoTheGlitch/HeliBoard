// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** pin, tags and last use of the cards, and how the cards tab sorts and filters them */
@RunWith(RobolectricTestRunner::class)
class CardsOrganiseTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun roundTrip() {
        val mia = Card(kind = CardKind.CHARACTER, title = "Mia", pinned = true, tags = listOf("Sara's story", "group chat"), lastUsed = 1234)
        Cards.save(context, mia)
        Cards.save(context, Card(kind = CardKind.SNIPPET, title = "Intro"))
        // read from the file again, not from the cache
        val text = File(File(context.filesDir, "writing"), "cards.json").readText()
        File(File(context.filesDir, "writing"), "cards.json").writeText(text + " ")
        val loaded = Cards.load(context)
        assertEquals(mia, loaded.first { it.id == mia.id })
        val intro = loaded.first { it.title == "Intro" }
        assertEquals(false, intro.pinned)
        assertEquals(emptyList(), intro.tags)
        assertEquals(0L, intro.lastUsed)

        Cards.markUsed(context, intro.id, 5000)
        Cards.setPinned(context, intro.id, true)
        Cards.setPinned(context, mia.id, false)
        assertEquals(5000L, Cards.get(context, intro.id)?.lastUsed)
        assertEquals(true, Cards.get(context, intro.id)?.pinned)
        assertEquals(false, Cards.get(context, mia.id)?.pinned)
        assertEquals(listOf("Sara's story", "group chat"), Cards.get(context, mia.id)?.tags)

        // a copy keeps the tags, not the pin, the last use or the short word
        val copy = Cards.duplicate(context, Cards.get(context, intro.id)!!.copy(trigger = ";hi", tags = listOf("x")), "Intro (copy)")
        assertEquals(Card(copy.id, CardKind.SNIPPET, "Intro (copy)", tags = listOf("x"), updated = copy.updated), copy)
        assertEquals(3, Cards.load(context).size)
    }

    @Test
    fun oldJson() {
        // cards saved before pin, tags and last use
        val file = File(File(context.filesDir, "writing"), "cards.json")
        file.parentFile!!.mkdirs()
        file.writeText("""[{"id":"a","kind":"CHARACTER","title":"Mia","text":"Mia — Female, 23","fields":{"name":"Mia"},"cast":[],"trigger":"","updated":7}]""")
        val card = Cards.load(context).single()
        assertEquals(Card("a", CardKind.CHARACTER, "Mia", "Mia — Female, 23", mapOf("name" to "Mia"), updated = 7), card)
        assertTrue(file.parentFile!!.listFiles()!!.none { it.name.contains("broken") }, "nothing was broken")
        // saving keeps the old ones and adds the new fields
        Cards.setPinned(context, "a", true)
        assertTrue(file.readText().contains("\"pinned\": true"), file.readText())
        assertEquals("Mia — Female, 23", Cards.get(context, "a")?.text)
    }

    @Test
    fun tags() {
        assertEquals(listOf("Sara's story", "group chat"), Cards.parseTags(" Sara's story, group chat , ,sara's STORY,"))
        assertEquals(emptyList(), Cards.parseTags(" , "))
        val cards = listOf(
            Card(kind = CardKind.CHARACTER, title = "a", tags = listOf("group chat", "Beach")),
            Card(kind = CardKind.CHARACTER, title = "b", tags = listOf("beach")),
            Card(kind = CardKind.CHARACTER, title = "c"),
        )
        assertEquals(listOf("Beach", "group chat"), Cards.allTags(cards))
    }

    @Test
    fun editTags() {
        Cards.save(context, Card(kind = CardKind.CHARACTER, title = "Mia", tags = listOf("Beach")))
        val intent = Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_KIND, CardKind.SNIPPET.name)
        val root = Robolectric.buildActivity(CardEditActivity::class.java, intent).setup().get().window.decorView
        val edits = root.all().filterIsInstance<EditText>()
        edits[0].setText("Intro")
        // the tags of the other cards are there to tap
        root.all().first { it is TextView && it !is EditText && it.text.toString() == "Beach" }.performClick()
        assertEquals("Beach", edits.last().text.toString())
        edits.last().setText(edits.last().text.toString() + ", group chat,")
        root.all().first { it is TextView && it.text.toString() == "Save" }.performClick()
        val intro = Cards.load(context).single { it.title == "Intro" }
        assertEquals(listOf("Beach", "group chat"), intro.tags)
        // saving again keeps the pin and the last use
        Cards.save(context, intro.copy(pinned = true, lastUsed = 99))
        val again = Robolectric.buildActivity(CardEditActivity::class.java,
            Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_ID, intro.id)).setup().get()
        val againEdits = again.window.decorView.all().filterIsInstance<EditText>()
        assertEquals("Beach, group chat", againEdits.last().text.toString())
        againEdits[1].setText("(( Hi! ))")
        again.window.decorView.all().first { it is TextView && it.text.toString() == "Save" }.performClick()
        assertEquals(intro.copy(text = "(( Hi! ))", pinned = true, lastUsed = 99, updated = Cards.get(context, intro.id)!!.updated),
            Cards.get(context, intro.id))
        // a new card can start with a tag
        val tagged = Robolectric.buildActivity(CardEditActivity::class.java, Intent(context, CardEditActivity::class.java)
            .putExtra(CardEditActivity.EXTRA_KIND, CardKind.BIBLE.name).putExtra(CardEditActivity.EXTRA_TAG, "Beach")).setup().get()
        assertEquals("Beach", tagged.window.decorView.all().filterIsInstance<EditText>().last().text.toString())
    }

    @Test
    fun scenes() {
        val empty = Scenes.State(emptyList(), 0, 0)
        // without a scene, a new one
        val one = Scenes.addPartner(empty, "Mia", "Scene")!!
        assertEquals(Scenes.State(listOf(Scene("Scene", partners = listOf("Mia"))), 0, 0), one)
        val night = Scenes.State(listOf(Scene("Beach"), Scene("Night out", "Jake", listOf("Sara", ""))), 1, 1)
        assertEquals(Scene("Night out", "Jake", listOf("Sara", "Mia")), Scenes.addPartner(night, "Mia", "Scene")!!.scene)
        assertEquals(Scene("Beach"), Scenes.addPartner(night, "Mia", "Scene")!!.scenes[0])
        // not twice, and not more than five
        assertNull(Scenes.addPartner(night, "sara", "Scene"))
        val full = Scenes.State(listOf(Scene("Group", partners = listOf("a", "b", "c", "d", "e"))), 0, 0)
        assertNull(Scenes.addPartner(full, "Mia", "Scene"))
        // a scene of the same name is replaced, the new one is chosen
        val replaced = Scenes.withScene(night, Scene("Beach", "Jake", listOf("Mia")))
        assertEquals(listOf("Night out", "Beach"), replaced.scenes.map { it.name })
        assertEquals(Scene("Beach", "Jake", listOf("Mia")), replaced.scene)
        assertEquals("Mia", Scenes.uniqueName(night, "Mia"))
        assertEquals("Beach 2", Scenes.uniqueName(night, "Beach"))
        // a story bible's scene
        val mia = Card(kind = CardKind.CHARACTER, title = "Mia")
        val bible = Card(kind = CardKind.BIBLE, title = "Night out", fields = mapOf("me" to "Jake "), cast = listOf(mia.id, "gone"))
        assertEquals(Scene("Night out", "Jake", listOf("Mia")), Scenes.fromBible(bible, listOf(mia, bible), "Scene"))
    }

    private fun View.all(): List<View> = if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).all() } else listOf(this)

    @Test
    fun arrange() {
        val zoe = Card(kind = CardKind.CHARACTER, title = "Zoe", lastUsed = 300, tags = listOf("Beach"))
        val anna = Card(kind = CardKind.CHARACTER, title = "anna", lastUsed = 100)
        val mia = Card(kind = CardKind.CHARACTER, title = "Mia", tags = listOf("beach"))
        val lexi = Card(kind = CardKind.CHARACTER, title = "Lexi", pinned = true)
        val intro = Card(kind = CardKind.SNIPPET, title = "(( intro ))", lastUsed = 200)
        val cards = listOf(zoe, anna, mia, lexi, intro)
        fun titles(list: List<Card>) = list.map { it.title }
        // pinned first, then by name or by the last paste (never pasted last, by name)
        assertEquals(listOf("Lexi", "(( intro ))", "anna", "Mia", "Zoe"), titles(Cards.arrange(cards, CardSort.NAME)))
        assertEquals(listOf("Lexi", "Zoe", "(( intro ))", "anna", "Mia"), titles(Cards.arrange(cards, CardSort.RECENT)))
        // by tag, any case
        assertEquals(listOf("Mia", "Zoe"), titles(Cards.arrange(cards, CardSort.NAME, tag = "BEACH")))
        // by first letter
        assertEquals("I", Cards.letter(intro))
        assertEquals("A", Cards.letter(anna))
        assertEquals("#", Cards.letter(Card(kind = CardKind.SNIPPET, title = "!!")))
        assertEquals(listOf("anna"), titles(Cards.arrange(cards, CardSort.RECENT, letter = "A")))
        assertEquals(listOf("Zoe"), titles(Cards.arrange(cards, CardSort.NAME, tag = "beach", letter = "Z")))
    }
}
