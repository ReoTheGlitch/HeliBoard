// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** how the characters talk: the options, and what is used of them */
@RunWith(RobolectricTestRunner::class)
class HerVoiceTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val keys = listOf(HerVoice.PET_NAMES, HerVoice.SLANG, HerVoice.MOANS, HerVoice.DIRTY_TALK, HerVoice.TEXTING)
    private val mia = Card(id = "mia", kind = CardKind.CHARACTER, title = "Mia Rossi", fields = mapOf("name" to "Mia Rossi", "gender" to "Female", "age" to "38",
        "pet_names" to "daddy, my slut", "slang" to "omg", "moans" to "mmh, ahh~, oh god, nnh", "dirty_talk" to "fuck me {me}", "texting" to "in lowercase"))
    private val jake = Card(id = "jake", kind = CardKind.CHARACTER, title = "Jake", fields = mapOf("moans" to "grrr", "pet_names" to "mom"))
    private val state = Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia", "Dana"))), 0, 0)

    @Test
    fun options() {
        val fields = CharacterMaker.fields(context)
        keys.forEach { key ->
            val field = fields.first { it.key == key }
            assertEquals("Voice", field.section)
            listOf("Female", "Male").forEach { gender ->
                val options = CharacterMaker.options(field, gender)
                assertTrue(options.size >= 15, "$key $gender ${options.size}")
                assertEquals(emptyList(), options.groupBy { it.lowercase() }.filter { it.value.distinct().size < it.value.size }.keys.toList(), "$key $gender")
            }
            // one entry each, and nothing the AI would refuse
            assertEquals(emptyList(), field.options.map { it.text }.filter { ',' in it || AdultsOnly.involvesMinors(it) })
        }
        val people = CharacterMaker.roster(context) + CharacterMaker.presets(context)
        assertTrue(people.count { it.values.keys.containsAll(keys) } >= 30)
        people.forEach { p ->
            val card = Card(kind = CardKind.CHARACTER, title = "x", fields = p.values)
            HerVoice.describe("x", card, "you", true)?.let { assertFalse(AdultsOnly.involvesMinors(it), it) }
        }
        val template = CardsText.template(context)
        keys.forEach { assertTrue("\n$it: \n" in template, it) }
    }

    @Test
    fun rendered() {
        val fields = CharacterMaker.fields(context)
        fun render(format: CharacterMaker.Format) = CharacterMaker.render(mia.fields, fields, format)
        val prose = render(CharacterMaker.Format.PROSE)
        assertTrue("She calls you daddy and my slut. She often says omg. She moans mmh, ahh~, oh god and nnh." in prose, prose)
        assertTrue("She talks dirty like: fuck me {me}. She texts in lowercase." in prose, prose)
        assertTrue("\nPet names: daddy, my slut\n" in render(CharacterMaker.Format.LIST))
        assertTrue("PetNames(\"daddy\" + \"my slut\")" in render(CharacterMaker.Format.WPP))
        assertTrue("; Moans and sounds: mmh, ahh~, oh god, nnh" in render(CharacterMaker.Format.PLIST))
    }

    @Test
    fun whoTalks() {
        val cards = listOf(mia, jake)
        assertEquals("Mia", HerVoice.speaker(state, cards, null)?.name)
        assertEquals("Jake", HerVoice.speaker(state, cards, Voice.HIM)?.name)
        // Dana has no card
        assertEquals("Jake", HerVoice.speaker(state.copy(focus = 1), cards, null)?.name)
        assertNull(HerVoice.speaker(state.copy(focus = 1), cards, Voice.HER))
        assertEquals(listOf("daddy", "my slut", "mmh", "ahh~", "oh god", "nnh", "fuck me {me}", "omg"), HerVoice.lines(mia, true))
        assertEquals(listOf("daddy", "omg"), HerVoice.lines(mia, false))
    }

    @Test
    fun forTheAi() {
        val cards = listOf(mia, jake)
        val text = HerVoice.forAi(state.scene, cards, 0, true)
        assertEquals("Jake calls Mia mom; moans grrr.\nMia calls Jake daddy, my slut; often says omg; moans mmh, ahh~, oh god, nnh; talks dirty like: fuck me Jake; texts in lowercase.", text)
        assertEquals("Jake calls Mia mom.\nMia calls Jake daddy; often says omg; texts in lowercase.", HerVoice.forAi(state.scene, cards, 0, false))
        val short = HerVoice.forAi(state.scene, cards, 0, true, 90)
        assertTrue(short.length <= 90 && short.endsWith("often says omg."), short)
        assertEquals("", HerVoice.forAi(null, cards, 0, true))
        assertTrue("How they talk" in AiIdeas.build(IdeaKind.IDEAS, "", state.scene, "", text))
        assertTrue("texts in lowercase" in LlmPrompts.build(AiAction.REWRITE, "hi", emptyList(), text))
        assertFalse("texts in lowercase" in LlmPrompts.build(AiAction.FIX, "hi", emptyList(), text))
    }

    @Test
    fun suggestions() {
        WritingLists.save(context, "## Moves [beat]\n*grins*\n*nods*\n")
        Scenes.save(context, state)
        Cards.save(context, mia)
        assertEquals(listOf("mmh", "ahh~", "oh god", "*grins*", "*nods*"), BeatSuggestions.beats(context, null))
        BeatSuggestions.picked(context, "*nods*")
        assertEquals("*nods*", BeatSuggestions.beats(context, null).first())
        SpicyApps.set(context.prefs(), "app", false)
        assertEquals(listOf("*nods*", "*grins*"), BeatSuggestions.beats(context, "app"))
    }

    @Test
    fun cardOfTheRightPerson() {
        fun card(name: String) = Card(id = name, kind = CardKind.CHARACTER, title = name)
        val cards = listOf(card("Mia Lopez"), card("The neighbor"), card("Mia Rossi"))
        assertEquals("Mia Rossi", HerVoice.card("mia rossi", cards)?.id)
        assertEquals("Mia Lopez", HerVoice.card("Mia", cards)?.id)
        assertNull(HerVoice.card("Mia Bianchi", cards))
        assertNull(HerVoice.card("The boss", cards))
        assertEquals(listOf("Mia Rossi"), AiIdeas.sceneCards(Scene("s", "The boss", listOf("Mia Rossi")), cards).map { it.id })
        assertEquals(listOf("Mia"), AiIdeas.sceneCards(Scene("s", "", listOf("Mia")), cards + card("Mia")).map { it.id })
    }

    @Test
    fun replyInAnotherScene() {
        val message = ReplyIdeas.Message("hi", "Dana", scene = state.scene!!.name)
        assertTrue(message === ReplyIdeas.forScene(message, state))
        val other = Scenes.State(listOf(Scene("Club", "Sam", listOf("Zoe", "Eve"))), 0, 1)
        assertEquals("Eve", ReplyIdeas.forScene(message, other).from)
        assertEquals("hi", ReplyIdeas.forScene(message, other).text)
        // the same partner in another scene: still from her, but another message, so the old replies go
        val again = ReplyIdeas.forScene(message, Scenes.State(listOf(Scene("Club", "Sam", listOf("Zoe", "Dana"))), 0, 0))
        assertTrue(again !== message && again.from == "Dana" && again.scene == "Club")
        assertNull(ReplyIdeas.forScene(message, Scenes.State(emptyList(), 0, 0)).from)
        val nobody = ReplyIdeas.Message("hi", null)
        assertTrue(nobody === ReplyIdeas.forScene(nobody, Scenes.State(emptyList(), 0, 0)))
    }
}
