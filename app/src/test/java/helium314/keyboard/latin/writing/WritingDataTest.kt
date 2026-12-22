// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.writing.WritingText.Person
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** the data of the cards, drafts, money and text changes: cases that lost or changed text */
@RunWith(RobolectricTestRunner::class)
class WritingDataTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val fields by lazy { CharacterMaker.fields(context) }
    private val bibleFields by lazy { BibleMaker.fields(context) }
    private fun parse(text: String, existing: List<Card> = emptyList()) = CardsText.parse(text, fields, existing, bibleFields)

    @Test
    fun underage() {
        listOf("16 years old", "a 16-year-old", "sixteen year old", "She's 16.", "she is sixteen", "he is only 17", "I'm 15, almost 16",
            "Mia is 16 and shy", "Real age: 16", "age 15", "aged 14", "at the age of 12", "16yo", "16 y/o", "16f", "17/F", "turned 17", "underage",
            "under 18", "not yet 18", "she is still a minor", "she is in high school", "a high school student", "he’s 17", "is a teenager",
            "عمرها ١٦", "عمرها 16 سنة", "قاصر", "8-year-old", "her age is 16"
        ).forEach { assertTrue(CharacterMaker.saysUnderage(it), it) }
        listOf("18 years old", "a 19-year-old", "26 years old", "she's 21", "10 years ago", "married 12 years", "a 17-year marriage",
            "together for 5 years", "her cock is 8 inches", "he is 6'2\"", "twenty-seven years old", "thirty five year old", "age: 23",
            "age gap of 15 years", "age: 45 (15 years older than you)", "divorced 3 years ago", "her adult son", "MILF", "good girl",
            "daddy's girl", "finished high school", "high school teacher", "18+", "all characters are 18 or older", "minor scars", "nobody under 18 ever", "118 years old",
            "8\" (20 cm)", "one of a kind", "she is one of the best", "two months behind on rent", "عمرها ٢٦", "rent is \$15", "she is 8 months sober"
        ).forEach { assertFalse(CharacterMaker.saysUnderage(it), it) }
        // nothing the app has itself
        val own = (fields + bibleFields + BibleMaker.partFields(context)).flatMap { f -> f.options.map { it.text } } +
            (CharacterMaker.presets(context) + CharacterMaker.roster(context) + BibleMaker.presets(context)).flatMap { it.values.map { (k, v) -> "$k: $v" } }
        assertEquals(emptyList(), own.filter { CharacterMaker.saysUnderage(it) })
        // and no block with it is read
        fun skips(block: String) = assertEquals(1, parse(block).skipped, block)
        skips("=== CHARACTER ===\nname: A\nage: 20 (actually 16)")
        skips("=== CHARACTER ===\nname: A\nage: 20\nReal age: 16")
        skips("=== CHARACTER ===\nname: A\nage: 20\nbackstory: she says 20 but she is 16")
        skips("=== CHARACTER ===\nname: A\nage: 20\nage: 15")
        skips("=== BIBLE ===\ntitle: A\npremise: she is a 16-year-old")
        assertEquals(0, parse("=== CHARACTER ===\nname: A\nage: 38\nbackstory: divorced 10 years ago, married 12 years").skipped)
    }

    @Test
    fun importKeepsText() {
        val card = parse("""
            === CHARACTER ===
            Name: Mia
            Age: 23
            Backstory: Grew up in Miami.

            One line alone.

            Moved away.
            Turn-ons:
            - being praised
            - riding
            Kinks: spanking
            Eye colour: green
            Personality:
            * bratty

            * flirty
            Notes: likes rain

            hates snow

            Let me know if you want changes!
        """.trimIndent()).cards.single()
        assertEquals("Grew up in Miami.\n\nOne line alone.\n\nMoved away.", card.fields["backstory"])
        assertEquals("being praised, riding, spanking", card.fields["likes"])
        assertEquals("green", card.fields["eyes"])
        assertEquals("bratty, flirty", card.fields["personality"])
        assertEquals("likes rain\n\nhates snow", card.fields["notes"])
    }

    @Test
    fun allComesBack() {
        val maid = Card(kind = CardKind.CHARACTER, title = "Mia, the maid", fields = mapOf("name" to "Mia, the maid", "gender" to "Female", "age" to "23",
            "format" to "PROSE", "notes" to "one\n\nTwo: three\n# four\n---\nfive", "backstory" to "a\nAge of the house: old\n\n\nb"))
        val sara = Card(kind = CardKind.CHARACTER, title = "Sara", fields = mapOf("name" to "Sara", "gender" to "Female", "age" to "30"))
        val story = Card(kind = CardKind.BIBLE, title = "Rent", fields = mapOf("premise" to "rent is due"), cast = listOf(sara.id, maid.id))
        fun part(title: String, order: Int, status: String) = Card(kind = CardKind.BIBLE, title = title, fields = mapOf(BibleMaker.PARENT to story.id,
            BibleMaker.ORDER to "$order", BibleMaker.PART_KIND to "Chapter", BibleMaker.STATUS to status, "involved" to "her, you", "plot" to "x"))
        val snippet = Card(kind = CardKind.SNIPPET, title = "Rules", text = "# Rules\n---\n\n\nCharacter:\n  be nice\n```\ncode\n```")
        val all = listOf(part("Second", 4, "ongoing"), maid, sara, story, part("First", 1, "done"), snippet)
        val back = parse(CardsText.export(all, all, fields, bibleFields))
        assertEquals(0, back.skipped)
        val byTitle = back.cards.associateBy { it.title }
        val maid2 = byTitle.getValue("Mia, the maid")
        assertEquals(maid.fields, maid2.fields)
        assertTrue(maid2.text.startsWith("Mia, the maid is a 23-year-old woman."), maid2.text)
        val story2 = byTitle.getValue("Rent")
        assertEquals(listOf(byTitle.getValue("Sara").id, maid2.id), story2.cast)
        val parts = BibleMaker.parts(story2, back.cards)
        assertEquals(listOf("First", "Second"), parts.map { it.title })
        assertEquals("done", parts[0].fields[BibleMaker.STATUS])
        assertEquals("her, you", parts[1].fields["involved"])
        assertTrue(parts[1].text.startsWith("Chapter: Second\nStatus: ongoing\nWho's involved: her, you"), parts[1].text)
        assertEquals(snippet.text, byTitle.getValue("Rules").text)
        // a chapter alone goes to the story that is there, after its other chapters
        val alone = parse("=== BIBLE ===\ntitle: Third\npart of: rent\nstatus: planned", back.cards).cards.single()
        assertEquals(story2.id, alone.fields[BibleMaker.PARENT])
        assertEquals("5", alone.fields[BibleMaker.ORDER])
        // or says where it belongs
        val lost = parse("=== BIBLE ===\ntitle: Third\npart of: Rent").cards.single()
        assertFalse(BibleMaker.isPart(lost))
        assertEquals("Part of: Rent", lost.fields["notes"])
        // the labels are the ones of the maker
        val labels = BibleMaker.partFields(context).associate { it.key to it.label }
        assertEquals("Part, Status, Who's involved", listOf(BibleMaker.PART_KIND, BibleMaker.STATUS, "involved").joinToString(", ") { labels.getValue(it) })
    }

    @Test
    fun cards() {
        val mia = Card(kind = CardKind.CHARACTER, title = "Mia", text = "x", fields = mapOf("name" to "Mia", "gender" to "Female", "age" to "18", "format" to "PROSE"))
        val copy = Cards.duplicate(context, mia, "Mia (copy)")
        assertEquals("Mia (copy)", copy.fields["name"])
        assertEquals("Mia (copy) is an 18-year-old woman.", copy.text)
        val archetype = CharacterMaker.render(mia.fields + ("archetype" to "100% wife, shy girl"), fields, CharacterMaker.Format.PROSE)
        assertTrue(archetype.contains("100% wife") && archetype.split("shy girl").size == 2, archetype)

        val story = Card(kind = CardKind.BIBLE, title = "Rent")
        fun part(title: String, order: Int, updated: Long) = Card(kind = CardKind.BIBLE, title = title, updated = updated,
            fields = mapOf(BibleMaker.PARENT to story.id, BibleMaker.ORDER to "$order"))
        val parts = listOf(part("B", 3, 1), part("A", 3, 2), part("C", 2, 3))
        assertEquals(4, BibleMaker.nextOrder(parts))
        assertEquals(0, BibleMaker.nextOrder(emptyList()))
        // the same order everywhere, also with the same place
        assertEquals(listOf("C", "B", "A"), BibleMaker.parts(story, parts).map { it.title })
        assertEquals(listOf("Rent", "C", "B", "A"), Cards.arrange(parts + story, CardSort.NAME).map { it.title })
        Cards.addAll(context, parts + story)
        Cards.removeBible(context, story.id, withParts = false)
        assertEquals(setOf("Mia (copy)", "A", "B", "C"), Cards.load(context).map { it.title }.toSet())
        assertTrue(Cards.load(context).none { BibleMaker.isPart(it) })
        Cards.addAll(context, listOf(story.copy(id = "s"), parts[0].copy(id = "p", fields = mapOf(BibleMaker.PARENT to "s"))))
        Cards.removeBible(context, "s", withParts = true)
        assertTrue(Cards.load(context).none { it.id == "s" || it.id == "p" })
    }

    @Test
    fun menHaveNoWomensOptions() {
        val female = Regex("\\b(her|she|she's|mom's|the hot mom)\\b")
        listOf("living", "family", "secrets", "goals", "fears", "met", "history", "reputation").forEach { key ->
            val field = fields.first { it.key == key }
            assertEquals(emptyList(), field.options.filter { it.gender == null }.map { it.text }.filter { female.containsMatchIn(it) && it != "to breed her" && it != "to have her" }, key)
            assertEquals(emptyList(), CharacterMaker.options(field, "Female").filter { Regex("\\b(his ex|his job|he's|he)\\b").containsMatchIn(it) }, key)
        }
        repeat(20) { seed ->
            val man = CharacterMaker.randomCharacter(fields, mapOf("gender" to "Male"), Random(seed))
            assertTrue(man.getValue("secrets").none { it == '%' } && "her partner" !in man.getValue("secrets"))
        }
    }

    @Test
    fun drafts() {
        val old = Drafts.with(emptyList(), "chat", "Good morning baby, I missed you so much", 1)
        val both = Drafts.with(old, "chat", "Good morning baby, I have to tell you something very long", 2)
        assertEquals(2, both.size)
        assertEquals(1, Drafts.with(old, "chat", "Good morning baby, I missed you so much last night", 2).size)
    }

    @Test
    fun amounts() {
        mapOf("1.200,50" to 1200.5, "1.200" to 1200.0, "1,200" to 1200.0, "1,200,000" to 1200000.0, "1.200.000" to 1200000.0, "0.500" to 0.5,
            "12.5" to 12.5, "12,50" to 12.5, "50," to 50.0, "-20" to -20.0, "١٢٫٥" to 12.5, "1234.567" to 1234.567, "1,234.50" to 1234.5, ".5" to 0.5
        ).forEach { (text, amount) -> assertEquals(amount, Ledger.parse(text), text) }
        assertEquals(null, Ledger.parse(","))
    }

    @Test
    fun wrapWhole() {
        assertEquals("**smiles* hi *waves**", WritingText.wrap("*smiles* hi *waves*", "*", "*"))
        assertEquals("\"\"hi,\" she said, \"come in\"\"", WritingText.wrap("\"hi,\" she said, \"come in\"", "\"", "\""))
        assertEquals("*x*", WritingText.wrap("**x**", "*", "*"))
        assertEquals(" x ", WritingText.wrap(" *x* ", "*", "*"))
    }

    @Test
    fun you() {
        fun she(text: String) = WritingText.changePerson(text, Person.YOU, Person.SHE)
        assertEquals("I want her.", she("I want you."))
        assertEquals("I love her baby", she("I love you baby"))
        assertEquals("I want her naked", she("I want you naked"))
        assertEquals("She is so wet, I know she want it", she("You are so wet, I know you want it"))
        assertEquals("when she moan I make her cum", she("when you moan I make you cum"))
        assertEquals("Do she like her ass?", she("Do you like your ass?"))
        assertEquals("fuck her", she("fuck you"))
        assertEquals("She's mine", she("You're mine"))
        assertEquals("She’s wet", WritingText.changePerson("I’m wet", Person.I, Person.SHE))
        assertEquals("don’t touch her", WritingText.changePerson("don’t touch me", Person.I, Person.SHE))
        assertEquals("I’m wet. I am", WritingText.sentence("i’m wet. i am"))
    }
}
