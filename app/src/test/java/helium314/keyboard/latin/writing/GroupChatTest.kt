// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.utils.prefs
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class GroupChatTest {
    private val context = RuntimeEnvironment.getApplication()
    private val names = listOf("Mia", "Mia Rossi", "Dana")
    private val scene = Scene("Party", "Jake", listOf("Mia", "Dana"), id = "p")

    @Before
    fun clean() {
        context.prefs().edit().clear().commit()
        java.io.File(context.filesDir, "writing").deleteRecursively()
    }

    private fun start(vararg cards: Card) {
        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        cards.forEach { Cards.save(context, it) }
        Story.change(context) { it.copy(groupChat = true) }
    }

    @Test
    fun nameInFront() {
        fun put(text: String, before: String, speaker: String? = "Mia", format: NameFormat = NameFormat.COLON) = GroupChat.compose(text, speaker, names, format, before)
        assertEquals("Mia: hey", put("hey", ""))
        assertEquals("*Mia* hey", put("hey", "hi all\n", format = NameFormat.STARS))
        assertEquals("[Mia] hey", put("hey", "", format = NameFormat.BRACKETS))
        assertEquals("hey", put("hey", "", format = NameFormat.NONE))
        // never twice: on her line, from the AI, or in the line itself
        listOf("Mia: hi", "*Mia* hi", "[Mia] hi", "mia: hi", "**Mia:** hi").forEach { assertEquals("hey", put("hey", it), it) }
        assertEquals("Mia: hey", put("*Mia:* hey", ""))
        assertEquals("[Mia] hey", put("Mia: hey", "", format = NameFormat.BRACKETS))
        assertEquals("*Mia bites her lip*", put("*Mia bites her lip*", ""))
        assertEquals("Mia: *Miami shakes*", put("*Miami shakes*", ""))
        // after someone else on a new line, also the user's character
        assertEquals("\nMia: hey", put("hey", "Dana: hi"))
        assertEquals("\nMia: hey", put("hey", "Mia Rossi: hi"))
        assertEquals("\nhey", put("hey", "Dana: hi", speaker = null))
        assertEquals("hey", put("hey", "", speaker = null))
        // a line without a name goes on
        assertEquals("*smiles*", put("*smiles*", "\"hello there\" "))
        assertEquals("a (b): x", GroupChat.compose("x", "a (b)", listOf("a (b)"), NameFormat.COLON, ""))
        assertNull(GroupChat.speakerOf("Miami: hot", names))
        assertNull(GroupChat.speakerOf("*Mia smiles*", names))
        assertEquals("Mia Rossi", GroupChat.speakerOf("[mia rossi] hi", names))
        assertEquals("no\nyes\n*Dana smiles*", GroupChat.withoutNames("Mia: no\n*Dana* yes\n*Dana smiles*", names))
    }

    @Test
    fun onlyInAGroup() {
        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        assertNull(GroupChat.of(context))
        start()
        assertEquals("Mia", GroupChat.of(context)!!.speaker)
        // the story keeps it, an old file has it off
        val json = Story.toJson(Story.loadAll(context))
        assertTrue(Story.fromJson(json).getValue("p").groupChat)
        json.getJSONObject("scenes").getJSONObject("p").remove("groupChat")
        assertFalse(Story.fromJson(json).getValue("p").groupChat)
        Scenes.save(context, Scenes.State(listOf(scene.copy(partners = listOf("Mia"))), 0, 0))
        assertNull(GroupChat.of(context))
    }

    @Test
    fun herVoice() {
        start(Card("m", CardKind.CHARACTER, "Mia", fields = mapOf("pet_names" to "daddy", "texting" to "in lowercase")))
        val mia = GroupChat.of(context)!!
        fun fill(line: String) = mia.fill(line, null, true, Locale.US)
        assertEquals("oh, daddy~", fill("Oh, {me}~"))
        // what she does is about him by his name
        assertEquals("*Looks at Jake* come here, daddy", fill("*Looks at {me}* Come here, {me}"))
        Scenes.save(context, Scenes.load(context).copy(focus = 1))
        val dana = GroupChat.of(context)!!
        assertEquals("Oh, Jake~", dana.fill("Oh, {me}~", null, true, Locale.US))
        // the lists for him are lines of the user's character
        val lists = WritingLists.load(context)
        val his = lists.first { it.voice == Voice.HIM }.entries.first { line -> line.length > 8 && lists.none { it.voice != Voice.HIM && line in it.entries } }
        assertFalse(dana.says(his))
        assertFalse(dana.says("*grins* $his"))
        assertTrue(dana.says(lists.first { it.voice == Voice.HER }.entries.first()))
        assertTrue(dana.says("my own line"))
        Cards.save(context, Card("d", CardKind.CHARACTER, "Dana", fields = mapOf("gender" to "Male")))
        assertTrue(GroupChat.of(context)!!.says(his))
        // the beats of the strip are those of who talks, and are her turn
        Scenes.save(context, Scenes.load(context).copy(focus = 0))
        val beats = BeatSuggestions.beats(context, null)
        assertTrue(beats.isNotEmpty())
        BeatSuggestions.picked(context, beats.first())
        assertEquals(listOf("Mia"), Story.of(context, Scenes.load(context).scene).turns)
    }

    @Test
    fun nextSpeaker() {
        start()
        assertFalse(GroupChat.said(context, "Mia"))
        assertEquals(0, Scenes.load(context).focus)
        GroupChat.setGoesOn(context, true)
        assertTrue(GroupChat.said(context, "Mia"))
        assertEquals(1, Scenes.load(context).focus)
        assertTrue(GroupChat.said(context, "Dana"))
        assertEquals(0, Scenes.load(context).focus)
    }

    /** the names in front don't confuse what looks at the text */
    @Test
    fun snippetsLimitsAndAges() {
        start(Card("s", CardKind.SNIPPET, "Intro", text = "She walks in.", trigger = ";intro"))
        listOf("Mia: ;intro", "[Mia] ;intro", "*Mia* ;intro", "Dana: hi\nMia: ;intro").forEach {
            assertEquals(";intro" to "She walks in.", SnippetTriggers.find(context, it), it)
        }
        val partner = Partner(name = "Master", limits = "no master, no anal")
        fun limits(text: String) = Limits.find(GroupChat.withoutNames(text, listOf("Master", "Mia")), listOf(partner)).map { it.label }
        assertEquals(emptyList(), limits("Master: hello\n[Master] hi"))
        assertEquals(listOf("no anal"), limits("Master: no\nMia: anal then"))
        // an age is found with a name in front
        fun young(text: String) = AdultsOnly.sceneSaysUnderage(scene, emptyList(), SceneStory(), text)
        listOf("Mia: 16", "*Mia* is 16", "[Mia] is 16 now", "Mia: 18 next month", "[Dana] only 17 last week", "Dana: she is *16*", "Jake: legal soon").forEach { assertTrue(young(it), it) }
        listOf("Mia: hey you", "*Mia* is 26", "[Mia] 18 inches", "Dana: 38 next month", "Mia: come here in 10 minutes").forEach { assertFalse(young(it), it) }
    }

    @Test
    fun textToolsKeepNames() {
        assertEquals("mia hi", GroupChat.keepingNames(context, "Mia: Hi.") { TextingStyle.noPunctuation(it.lowercase()) })
        start()
        assertEquals("Mia: hi\n[Dana] yes", GroupChat.keepingNames(context, "Mia: Hi.\n[Dana] Yes!") { TextingStyle.noPunctuation(it.lowercase()) })
        assertEquals("hi", GroupChat.keepingNames(context, "Hi.") { TextingStyle.noPunctuation(it.lowercase()) })
    }

    @Test
    fun ideasAndReplies() {
        start(Card("m", CardKind.CHARACTER, "Mia", fields = mapOf("pet_names" to "daddy", "texting" to "in lowercase")))
        Partners.save(context, Partner(name = "Mia", style = setOf(WriteStyle.ROMANTIC, WriteStyle.NO_PUNCTUATION)))
        val state = Scenes.load(context)
        val group = assertNotNull(GroupChat.of(context))
        val notes = AiNotes.of(context, state, null, true, group)
        // it's hers, not how the user writes to her
        assertFalse("How Jake writes" in notes.text)
        assertEquals("come here.", notes.styled("Come here.", Locale.US))
        val prompt = AiIdeas.build(IdeaKind.IDEAS, "", state.scene, "", "", notes, group.speaker)
        assertTrue("Mia could write next" in prompt && "in the voice of Mia" in prompt && "Write only what Mia says" in prompt && "The user writes as" !in prompt, prompt)
        // who talks answers the others, her own message is answered by the user's character
        val story = Story.change(context) { it.copy(turns = listOf("Mia", "Dana"), partnerHeat = mapOf("Mia" to 4)) }.let { Story.of(context, state.scene) }
        assertEquals("Dana", ReplyIdeas.writer(state.scene, story, "Mia"))
        assertEquals("Jake", ReplyIdeas.writer(state.scene, SceneStory(), "Mia"))
        val toDana = ReplyIdeas.forScene(ReplyIdeas.Message("hi", "Dana"), state, story)
        assertEquals("Mia", toDana.by)
        val setting = ReplyIdeas.setting(context, toDana, true)
        val reply = ReplyIdeas.build("hi", toDana.from, setting, true)
        assertTrue("written by Mia to Dana" in reply && "The message of Dana:" in reply && "How far Mia is: 4 of 5" in reply && "How Jake writes" !in reply, reply)
        val toJake = ReplyIdeas.forScene(ReplyIdeas.Message("hi", "Jake"), state, story)
        assertEquals("Jake" to "Mia", toJake.from to toJake.by)
        val toMia = ReplyIdeas.forScene(ReplyIdeas.Message("hi", "Mia"), state, story)
        assertNull(toMia.by)
        assertTrue("written by Jake to Mia" in ReplyIdeas.build("hi", "Mia", ReplyIdeas.setting(context, toMia, true), true))
        // another one talks now, and the group chat turned off
        assertEquals("Dana", ReplyIdeas.forScene(toMia, state.copy(focus = 1), story).by)
        assertNull(ReplyIdeas.forScene(toDana, state, story.copy(groupChat = false)).by)
    }

    /** "*Mia bites her lip*" has no name in front, it is hers all the same */
    @Test
    fun afterWhatSomeoneDid() {
        fun put(text: String, before: String, speaker: String?) = GroupChat.compose(text, speaker, names, NameFormat.COLON, before)
        assertEquals("\nDana: mmh", put("mmh", "*Mia bites her lip*", "Dana"))
        assertEquals("\nMia: mmh", put("mmh", "*Mia Rossi bites her lip*", "Mia"))
        assertEquals("\nMia: mmh", put("mmh", "hi\nDana wants you ", "Mia"))
        assertEquals("\nmmh", put("mmh", "*Mia bites her lip*", null))
        assertEquals("mmh", put("mmh", "*Mia bites her lip*", "Mia"))
        // the user's character talks to her
        assertEquals("come", put("come", "Mia, please", null))
        // a beat from the strip after someone else's words, and after her own
        Scenes.save(context, Scenes.State(listOf(Scene("Party", "Jake", listOf("Mia", "Dana"), id = "strip")), 0, 1))
        Story.change(context) { it.copy(groupChat = true) }
        GroupChat.setFormat(context, NameFormat.COLON)
        assertEquals("\nDana: *nods* ", BeatSuggestions.textToInsert(context, "*nods*", "Mia: \"hi\""))
        assertEquals(" *nods* ", BeatSuggestions.textToInsert(context, "*nods*", "Dana: \"hi\""))
        assertEquals("*nods* ", BeatSuggestions.textToInsert(context, "*nods*", "\"hi\" "))
    }

    /** "hope you like it" is no line that starts with Hope's name */
    @Test
    fun namesThatAreWords() {
        val names = listOf("Hope", "Will Smith", "Will", "Mia")
        fun put(text: String, speaker: String?, before: String = "") = GroupChat.compose(text, speaker, names, NameFormat.COLON, before)
        assertEquals("Hope: hope you like it", put("hope you like it", "Hope"))
        assertEquals("Hope: Hope you like it", put("Hope you like it", "Hope"))
        assertEquals("Will: *will he?*", put("*will he?*", "Will"))
        assertEquals("*Hope smiles*", put("*Hope smiles*", "Hope"))
        assertEquals("\nMia: hi", put("hi", "Mia", "*Hope smiles*"))
        // typed by the user, it goes on
        assertEquals("hi", put("hi", "Mia", "will you come"))
        assertEquals("Hope: yes", put("hope: yes", "Hope"))
    }
}
