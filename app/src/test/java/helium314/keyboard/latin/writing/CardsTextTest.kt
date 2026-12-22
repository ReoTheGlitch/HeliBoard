// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** the AI template, cards as text and reading back what an AI wrote */
@RunWith(RobolectricTestRunner::class)
class CardsTextTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val fields by lazy { CharacterMaker.fields(context) }

    @Test
    fun template() {
        val template = CardsText.template(context)
        assertTrue(template.startsWith("# Instructions for the AI"), template)
        assertTrue(template.contains("18"), template)
        assertTrue(template.contains("=== CHARACTER ===\n"), template)
        assertTrue(template.contains("=== BIBLE ===\n"), template)
        // every field of the maker, with options as hints
        fields.forEach { assertTrue(template.contains("\n${it.key}: \n"), it.key) }
        assertTrue(template.contains("# Gender: Female, Male"), template)
        assertTrue(template.contains("\nsetting: \n") && template.contains("\ncast: \n"), template)
        // the blank template has nothing to import
        assertEquals(CardsText.Result(emptyList(), 2), CardsText.parse(template, fields))
    }

    @Test
    fun wordsOfAnAi() {
        fun card(text: String) = CardsText.parse("=== CHARACTER ===\nName: Mia\nAge: 25\n$text", fields).cards.single()
        assertEquals("daddy", card("Calls you: daddy").fields["pet_names"])
        assertEquals("fuck yeah", card("Favorite words: fuck yeah").fields["slang"])
        // without a known gender the options of both are shown, and the prose says "they"
        listOf("Male (he/him)", "M", "Cis male").forEach { assertEquals("Male", card("Gender: $it").fields["gender"], it) }
        listOf("Female, she/her", "F", "Cis woman").forEach { assertEquals("Female", card("Gender: $it").fields["gender"], it) }
        assertEquals("Vampire", card("Gender: Vampire").fields["gender"])
    }

    @Test
    fun looseAiReply() {
        val reply = """
            Sure! Here are your characters:

            ### Character 1
            - **Name:** Mia Rose
            - **Gender:** female
            - **AGE:** 23 years old
            - **Body Type:** hourglass figure, thick thighs
            * Hair: long copper curls
            1. Personality: bratty, flirty
            Favorite food: sushi
            Backstory: Grew up in Miami.
            Moved to the city for college.

            ---

            **CHARACTER**
            name: Lexi
            age: 17
            hair: short

            === character ===
            Name: Sara
            Age: 26
            Tags: Night out, beach

            === STORY BIBLE ===
            Title: Night out
            Setting and world: a club in Miami
            Your character: Jake
            Characters: Mia Rose, sara, Nobody
            Mood: sweaty

            Let me know if you want any changes!
        """.trimIndent()
        val result = CardsText.parse(reply, fields)
        assertEquals(1, result.skipped, "Lexi is 17")
        assertEquals(listOf("Mia Rose", "Sara", "Night out"), result.cards.map { it.title })
        val mia = result.cards[0]
        assertEquals("23", mia.fields["age"])
        assertEquals("female", mia.fields["gender"])
        assertEquals("hourglass figure, thick thighs", mia.fields["body"])
        assertEquals("long copper curls", mia.fields["hair"])
        assertEquals("bratty, flirty", mia.fields["personality"])
        assertEquals("Grew up in Miami.\nMoved to the city for college.", mia.fields["backstory"])
        // an unknown key goes into the notes
        assertEquals("Favorite food: sushi", mia.fields["notes"])
        assertTrue(mia.text.startsWith("Mia Rose — female, 23, long copper curls, hourglass figure, thick thighs"), mia.text)
        assertTrue(mia.text.contains("Favorite food: sushi"), mia.text)
        assertEquals(listOf("imported"), mia.tags)
        assertEquals(listOf("Night out", "beach", "imported"), result.cards[1].tags)
        val bible = result.cards[2]
        assertEquals(CardKind.BIBLE, bible.kind)
        assertEquals("a club in Miami", bible.fields["setting"])
        assertEquals("Jake", bible.fields["me"])
        assertEquals("Mood: sweaty", bible.fields["notes"])
        assertEquals(listOf(mia.id, result.cards[1].id), bible.cast)
        assertTrue(bible.text.startsWith("Story: Night out\nSetting and world: a club in Miami\nYour character: Jake"), bible.text)
    }

    @Test
    fun ages() {
        // no age, or no adult age: left out
        val text = "=== CHARACTER ===\nname: A\n\n=== CHARACTER ===\nname: B\nage: sixteen\n\n=== CHARACTER ===\nname: C\nage: 15\n" +
            "=== CHARACTER ===\nname: D\nage: 18+\n"
        val result = CardsText.parse(text, fields)
        assertEquals(listOf("D"), result.cards.map { it.title })
        assertEquals("18", result.cards[0].fields["age"])
        assertEquals(3, result.skipped)
    }

    @Test
    fun exportAndBack() {
        val mia = Card(kind = CardKind.CHARACTER, title = "Mia", text = "x", tags = listOf("beach"),
            fields = mapOf("name" to "Mia", "age" to "23", "hair" to "long blond hair", "backstory" to "line one\nline two",
                "notes" to "likes rain", "format" to "PROSE", "old field" to "kept"))
        val bible = Card(kind = CardKind.BIBLE, title = "Night out", text = "Story: Night out", cast = listOf(mia.id),
            fields = mapOf("setting" to "a club", "me" to "Jake"))
        val intro = Card(kind = CardKind.SNIPPET, title = "Intro", text = "(( Hi! ))\n\nNote: I play {me}.", trigger = ";hi")
        val all = listOf(mia, bible, intro)
        val text = CardsText.export(all, all, fields)
        assertTrue(text.startsWith("=== CHARACTER ===\nname: Mia\nage: 23\nhair: long blond hair\n"), text)
        val back = CardsText.parse(text, fields, emptyList())
        assertEquals(0, back.skipped)
        assertEquals(listOf("Mia", "Night out", "Intro"), back.cards.map { it.title })
        // new cards, never the old ones
        assertTrue(back.cards.none { card -> all.any { it.id == card.id } })
        val mia2 = back.cards[0]
        assertEquals("line one\nline two", mia2.fields["backstory"])
        assertEquals("likes rain\nold field: kept", mia2.fields["notes"])
        assertEquals(listOf("beach", "imported"), mia2.tags)
        assertEquals(listOf(mia2.id), back.cards[1].cast)
        assertEquals("a club", back.cards[1].fields["setting"])
        assertEquals("(( Hi! ))\n\nNote: I play {me}.", back.cards[2].text)
        assertEquals(";hi", back.cards[2].trigger)
    }
}
