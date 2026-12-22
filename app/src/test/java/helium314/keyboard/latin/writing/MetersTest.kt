// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** trust, jealousy and guilt: by hand, by themselves, for the AI, and the lines */
@RunWith(RobolectricTestRunner::class)
class MetersTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val scene = Scene("Rent", "Jake", listOf("Mia Rossi", "Dana"), "r")
    private val one = scene.copy(partners = listOf("Mia"))
    private val words = Meters.parseWords(context.assets.open("writing/meter_events.txt").bufferedReader().readText())
    private var now = 10_000_000_000L

    @After fun auto() { context.prefs().edit().remove(Meters.PREF_AUTO).commit() }

    private fun follow(old: SceneStory, scene: Scene = this.scene, focus: Int = 0, change: (SceneStory) -> SceneStory) =
        Meters.follow(scene, focus, old, change(old), now) { words }
    private fun SceneStory.of(name: String) = Meters.of(this, name).let { listOf(it.trust, it.jealousy, it.guilt) }
    private fun event(text: String, scene: Scene = this.scene, focus: Int = 0) = Meters.find(text, scene, scene.partners[focus], words)
        .mapValues { (_, moves) -> moves.entries.joinToString { it.key.key + if (it.value > 0) "+" else "-" } }

    @Test fun secrets() {
        // told Mia, kept from Dana; the name is written another way
        var story = follow(SceneStory()) { it.copy(secrets = listOf(Secret("he lost his job", listOf("Jake", "Mia")))) }
        assertEquals(listOf(4, 0, 0), story.of("Mia Rossi"))
        assertEquals(listOf(2, 0, 0), story.of("Dana"))
        assertEquals(listOf(MeterReason.TOLD, MeterReason.KEPT), story.feelings.steps.map { it.reason })
        // later Dana is told too, and that was a wrong tap
        val told = follow(story) { it.copy(secrets = listOf(Secret("he lost his job", listOf("Jake", "Mia", "Dana")))) }
        assertEquals(listOf(3, 0, 0), told.of("Dana"))
        assertEquals(listOf(2, 0, 0), follow(told) { it.copy(secrets = story.secrets) }.of("Dana"))
        // her own, and that she shares it with him; nobody knowing says nothing
        story = follow(SceneStory(), one) { it.copy(secrets = listOf(Secret("x", listOf("Mia")))) }
        assertEquals(listOf(3, 0, 1), story.of("Mia"))
        assertEquals(listOf(3, 0, 0), follow(story, one) { it.copy(secrets = listOf(Secret("x", listOf("Mia", "Jake")))) }.of("Mia"))
        assertEquals(Feelings(), follow(SceneStory()) { it.copy(secrets = listOf(Secret("x"))) }.feelings)
    }

    @Test fun money() {
        val open = SceneStory(debts = listOf(Debt("rent", 800.0)))
        // he pays
        val paid = follow(open) { Ledger.withPaid(it, 0, true) }
        assertEquals(listOf(4, 0, 0), paid.of("Mia Rossi"))
        assertEquals(listOf(3, 0, 0), paid.of("Dana"))
        assertEquals(listOf(3, 0, 0), follow(paid) { Ledger.withPaid(it, 0, false) }.of("Mia Rossi"))
        // she earned it herself, or he gave it to her before
        fun from(who: String) = follow(open.copy(payments = listOf(Payment(who, 900.0, "x")))) { Ledger.payFromCash(it, 0) }
        assertEquals(Feelings(), from("Tom").feelings)
        assertEquals(listOf(4, 0, 0), from("Jake").of("Mia Rossi"))
        // clients: not more than an everyday thing brings, and the one in focus
        var story = SceneStory()
        repeat(5) { i -> story = follow(story, focus = 1) { it.copy(payments = it.payments + Payment("Tom", 10.0 + i, "")) } }
        assertEquals(listOf(3, 0, Meters.EVERYDAY), story.of("Dana"))
        listOf("", "Jake", "Dana").forEach { who -> assertEquals(Feelings(), follow(SceneStory()) { it.copy(payments = listOf(Payment(who, 5.0, ""))) }.feelings, who) }
        // the wrong client was tapped
        val payment = Payment("Tom", 10.0, "")
        story = follow(SceneStory()) { it.copy(payments = listOf(payment)) }
        assertEquals(listOf(3, 0, 1), story.of("Mia Rossi"))
        assertEquals(listOf(3, 0, 0), follow(story) { Clients.withoutPayment(it, payment) }.of("Mia Rossi"))
    }

    @Test fun turns() {
        var story = SceneStory()
        fun take(name: String, s: Scene = scene) { story = follow(story, s) { Turns.take(it, name) } }
        repeat(Meters.AGAIN) { take("Dana") }
        assertEquals(listOf(3, 0, 0), story.of("Mia Rossi"))
        take("Dana")
        assertEquals(listOf(3, 1, 0), story.of("Mia Rossi"))
        assertEquals(listOf(3, 0, 0), story.of("Dana"))
        take("Mia Rossi")
        assertEquals(listOf(3, 0, 0), story.of("Mia Rossi"))
        // one after the other makes nobody jealous
        story = SceneStory()
        repeat(12) { take(scene.partners[it % 2]) }
        assertEquals(Feelings(), story.feelings)
        // left out in a group of three
        val three = scene.copy(partners = listOf("Mia", "Dana", "Eve"))
        story = SceneStory()
        repeat(8) { take(three.partners[it % 2], three) }
        assertEquals(listOf(3, 1, 0), story.of("Eve"))
        take("Eve", three)
        assertEquals(listOf(3, 0, 0), story.of("Eve"))
    }

    @Test fun events() {
        assertEquals(mapOf("Dana" to "jealousy+"), event("Jake kissed Mia on the balcony"))
        assertEquals(mapOf("Mia Rossi" to "jealousy+"), event("he slowly kissed Dana"))
        assertEquals(emptyMap(), event("Jake didn't kiss anyone, he never flirted with Dana"))
        assertEquals(mapOf("Mia Rossi" to "trust-"), event("Jake lied"))
        assertEquals(mapOf("Dana" to "trust-"), event("Jake lied", focus = 1))
        assertEquals(mapOf("Dana" to "guilt+"), event("Dana lied to Jake"))
        assertEquals(mapOf("Dana" to "guilt+"), event("he said dana lied"))
        assertEquals(mapOf("Mia Rossi" to "trust+"), event("Jake apologized"))
        assertEquals(mapOf("Mia Rossi" to "guilt-"), event("Mia apologized"))
        assertEquals(mapOf("Mia" to "guilt-"), event("she told him everything", one))
        assertEquals(mapOf("Mia" to "trust-"), event("He didn’t come home", one))
        // both ways: nothing
        assertEquals(emptyMap(), event("Jake lied, then he told the truth", one))
        assertEquals(emptyMap(), event("they had dinner. slied (x", one))
        assertEquals(emptyMap(), event("", one.copy(me = "", partners = listOf("A", "*("))))
        // undone when the event is removed, not when it is changed or many come at once
        val story = follow(SceneStory(recap = listOf("a"))) { it.copy(recap = it.recap + "Jake lied") }
        assertEquals(listOf(2, 0, 0), story.of("Mia Rossi"))
        assertEquals(listOf(2, 0, 0), follow(story) { it.copy(recap = listOf("a", "Jake lied a lot")) }.of("Mia Rossi"))
        assertEquals(listOf(3, 0, 0), follow(story) { it.copy(recap = listOf("a")) }.of("Mia Rossi"))
        assertEquals(Feelings(), follow(SceneStory()) { it.copy(recap = listOf("Jake lied", "Jake lied")) }.feelings)
    }

    @Test fun byHand() {
        val kind = MeterKind.TRUST
        var story = Meters.changed(SceneStory(), "Mia", kind, -1, now)
        fun lie() = follow(story, one) { it.copy(recap = it.recap + "Jake lied") }
        // not in the same moment
        now += Meters.HAND_MILLIS - 1
        assertEquals(2, lie().of("Mia")[0])
        now += 1
        story = lie()
        assertEquals(1, story.of("Mia")[0])
        val step = Meters.shown(story, now).single()
        assertEquals(emptyList(), Meters.shown(story, now + Meters.SHOWN_MILLIS))
        assertEquals(2, Meters.undone(story, step, now).of("Mia")[0])
        assertEquals(emptyList(), Meters.shown(Meters.undone(story, step, now), now))
        // a value of the user is not taken back
        story = Meters.changed(story, "Mia", kind, 2, now)
        assertEquals(story, Meters.undone(story, step, now))
        assertEquals(3, follow(story, one) { it.copy(recap = emptyList()) }.of("Mia")[0])
        repeat(9) { story = Meters.changed(story, "Mia", kind, 1, now) }
        assertEquals(Meters.MAX, story.of("Mia")[0])
    }

    /** in the files, with copies, and switched off */
    @Test fun saved() {
        Scenes.save(context, Scenes.State(listOf(one), 0, 0))
        Story.change(context) { it.copy(recap = listOf("Jake lied")) }
        val story = Story.of(context, one)
        assertEquals(listOf(2, 0, 0), story.of("Mia"))
        assertEquals(mapOf("r" to story), Story.fromJson(JSONObject(Story.toJson(mapOf("r" to story)).toString())) { error("broken") })
        // the copy starts with the same feelings and goes its own way; making it is nothing that happens
        val copy = SceneCopy.whatIf(context, null)
        assertEquals(story.feelings, Story.of(context, copy).feelings)
        Story.change(context) { it.copy(recap = it.recap + "Jake said sorry") }
        assertEquals(listOf(3, 0, 0), Story.of(context, copy).of("Mia"))
        assertEquals(story, Story.of(context, one))
        context.prefs().edit().putBoolean(Meters.PREF_AUTO, false).commit()
        Story.change(context) { it.copy(recap = it.recap + "Jake lied") }
        assertEquals(listOf(3, 0, 0), Story.of(context, copy).of("Mia"))
        // a new name
        val renamed = Story.withNames(story.copy(feelings = story.feelings.copy(meters = story.feelings.meters + ("Lea" to Meter(0)))), mapOf("Mia" to "Lea"))
        assertEquals(mapOf("Lea" to Meter(2)), renamed.feelings.meters)
        assertEquals("Lea", renamed.feelings.steps.single().name)
        // the feelings alone are no story, and never in what is pasted
        assertFalse(WhereWereWe.hasStory(one, SceneStory(feelings = story.feelings)))
        assertEquals("", Story.recapText(one, SceneStory(feelings = story.feelings)))
    }

    @Test fun oddFiles() {
        fun read(feelings: String, broken: () -> Unit = {}) = Story.fromJson(JSONObject("""{"scenes":{"r":{"heat":1$feelings}}}"""), broken)["r"]!!.feelings
        assertEquals(Feelings(), read("") { error("old files are fine") })
        assertEquals(Feelings(), read(""","feelings":null"""))
        var broken = false
        assertEquals(Feelings(), read(""","feelings":[1]""") { broken = true })
        assertTrue(broken)
        assertEquals(Feelings(mapOf("Mia" to Meter(5, 0, 0))), read(""","feelings":{"meters":{"Mia":{"trust":99,"guilt":-3,"jealousy":"x"},"Zoe":4},"steps":[3,{"name":"Mia","kind":"love"}],"turnRun":-2}"""))
    }

    @Test fun forTheAi() {
        Scenes.save(context, Scenes.State(listOf(scene), 0, 1))
        fun notes(state: Scenes.State = Scenes.load(context)) = AiNotes.of(context, state, null, true)
        assertEquals("", notes().text)
        Story.update(context, "r", count = false) { it.copy(feelings = Feelings(mapOf("Mia Rossi" to Meter(1, 4, 0), "Dana" to Meter(3, 0, 1), "Zoe" to Meter(0)))) }
        assertEquals("How they feel now, let it show in what they say:\nDana: feels a little guilty.\nMia Rossi: barely trusts Jake, very jealous.", notes().text)
        assertFalse(notes().involvesMinors)
        assertTrue(notes().text in AiIdeas.build(IdeaKind.IDEAS, "hi", scene, "", "", notes()))
        val full = scene.copy(partners = List(5) { "Annabella Rosalinda $it" })
        val text = Meters.forAi(Scenes.State(listOf(full), 0, 4), SceneStory(feelings = Feelings(full.partners.associateWith { Meter(0, 5, 5) })))
        assertTrue(text.startsWith("How they feel now, let it show in what they say:\nAnnabella Rosalinda 4") && text.length < Meters.BUDGET + 60, text)
        // a name with an age is found, also of one who did not fit
        val young = full.copy(partners = full.partners.dropLast(1) + "Mia 16")
        assertTrue(AdultsOnly.sceneSaysUnderage(young, emptyList(), SceneStory(), ""))
        for (a in 0..Meters.MAX) for (b in 0..Meters.MAX) {
            val story = SceneStory(feelings = Feelings(mapOf("Dana" to Meter(a, b, b))))
            assertFalse(LlmPrompts.involvesMinors(Meters.forAi(Scenes.load(context), story)))
        }
    }

    @Test fun lines() {
        val all = Meters.parseLines(context.assets.open("writing/meter_lines.txt").bufferedReader().readText())
        assertEquals(MeterKind.entries.size * (Meters.MAX + 1), all.size)
        val texts = all.values.flatten()
        assertTrue(texts.size >= 200, "${texts.size}")
        assertEquals(texts.size, texts.map { it.text.lowercase() }.distinct().size)
        all.forEach { (key, lines) -> assertTrue(lines.count { !it.nsfw } >= 7 && lines.count { it.nsfw } >= 4, "$key") }
        assertEquals(emptyList(), texts.filter { AdultsOnly.involvesMinors(it.text) }.map { it.text })
        assertEquals(emptyList(), texts.filter { !it.nsfw && SlowBurn.isExplicit(it.text) }.map { it.text })
        assertEquals(emptyList(), texts.filter { Regex("[{}]").containsMatchIn(it.text.replace("{me}", "").replace("{other}", "")) }.map { it.text })
        assertTrue(words.sumOf { it.phrases.size } > 100)
        assertEquals(6, words.map { it.kind to it.by }.distinct().size)

        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        val state = Scenes.load(context)
        val jealous = SceneStory(feelings = Feelings(mapOf("Dana" to Meter(3, 3, 0))))
        fun lines(story: SceneStory = jealous, spicy: Boolean = true, name: String = "Dana") = Meters.lines(context, state, story, name, MeterKind.JEALOUSY, spicy)
        val own = all[MeterKind.JEALOUSY to 3]!!
        assertEquals(own.map { it.text }, lines())
        val clean = own.filter { !it.nsfw }.map { it.text }
        assertEquals(clean, lines(spicy = false))
        // the slow burn goes by her own heat, and a hot one has the spicy ones first
        assertEquals(clean, lines(jealous.copy(slowBurn = true, heat = 5, partnerHeat = mapOf("Dana" to 1))))
        assertEquals(own.first { it.nsfw }.text, lines(jealous.copy(slowBurn = true, partnerHeat = mapOf("Dana" to 4))).first())
        // her limits, and nothing for a man
        Partners.save(context, Partner(name = "Dana", limits = "no biting, no visible marks"))
        assertTrue(own.any { "leave a mark" in it.text })
        assertFalse(lines().any { "leave a mark" in it })
        Cards.save(context, Card("d", CardKind.CHARACTER, "Dana", fields = mapOf(CharacterMaker.GENDER to "male")))
        assertEquals(emptyList(), lines())
        assertEquals(emptyList(), lines(name = "Zoe"))
        // the other one is a man now: nothing about him as about a woman
        val mia = lines(SceneStory(feelings = Feelings(mapOf("Mia Rossi" to Meter(3, 3, 0)))), name = "Mia Rossi")
        assertTrue(mia.isNotEmpty() && mia.none { "{other}" in it || " her" in it || "she" in it }, mia.toString())
    }

    /** with one partner "{other}" is a woman without a name: "she is wearing", "had time for her" */
    @Test fun onlyOnePartner() {
        val state = Scenes.State(listOf(Scene("s", "Jake", listOf("Mia"))), 0, 0)
        val said = (0..Meters.MAX).flatMap { level -> MeterKind.entries.flatMap { kind ->
            Meters.lines(context, state, SceneStory(feelings = Feelings(mapOf("Mia" to Meter().with(kind, level)))), "Mia", kind, true) } }
            .map { Scenes.fill(it, state.scene, 0) }
        assertTrue("she is wearing that dress on purpose, right?" in said && "what does she have that I don't? careful" in said)
        assertEquals(emptyList(), said.filter { Regex("\\bher (is|would|can|texts|tasted|kiss|have|worth)\\b").containsMatchIn(it) })
    }

    // ---------- as the user does it, with the cards ----------
    private val saved get() = Story.of(context, Scenes.load(context).scene)
    private fun start(scene: Scene, vararg cards: Pair<String, String>, focus: Int = 0) {
        cards.forEach { (name, gender) -> Cards.save(context, Card(name, CardKind.CHARACTER, name, fields = mapOf(CharacterMaker.GENDER to gender))) }
        Scenes.save(context, Scenes.State(listOf(scene), 0, focus))
        Story.update(context, scene.id) { SceneStory() }
    }
    /** what [text] moved, "Mia trust-" */
    private fun moved(text: String): List<String> {
        Story.update(context, Scenes.load(context).scene!!.id) { SceneStory() }
        Story.change(context) { it.copy(recap = listOf(text)) }
        return saved.feelings.steps.filter { it.to != it.from }.map { "${it.name} ${it.kind.key}" + if (it.to > it.from) "+" else "-" }
    }

    @Test fun onlyItsOwnStepIsTakenBack() {
        start(one)
        fun pay(amount: Double) = Story.change(context) { it.copy(payments = it.payments + Payment("Mike", amount, "sex")) }
        fun back() = Story.change(context) { it.copy(payments = it.payments.dropLast(1)) }
        repeat(Meters.EVERYDAY + 1) { pay(10.0 + it) }
        assertEquals(3, saved.of("Mia")[2])
        // the last one did not bring her higher
        back()
        assertEquals(3, saved.of("Mia")[2])
        back()
        assertEquals(2, saved.of("Mia")[2])
        // taken back at the meter, then the payment too: only once
        Story.change(context) { Meters.undone(it, Meters.shown(it, System.currentTimeMillis()).first(), System.currentTimeMillis()) }
        assertEquals(1, saved.of("Mia")[2])
        back()
        assertEquals(1, saved.of("Mia")[2])
        assertTrue(Meters.shown(saved, System.currentTimeMillis()).all { it.to != it.from })
    }

    @Test fun theRightClientAfterTheWrongOne() {
        start(one)
        Story.change(context) { it.copy(payments = listOf(Payment("Mike", 10.0, ""))) }
        Story.change(context) { it.copy(payments = emptyList()) }
        assertEquals(0, saved.of("Mia")[2])
        Story.change(context) { it.copy(payments = listOf(Payment("Tom", 10.0, ""))) }
        assertEquals(1, saved.of("Mia")[2])
    }

    @Test fun whoWasPaid() {
        fun request(her: String) {
            Story.change(context) { it.copy(request = ClientRequest(Client("Mike"), her, "x", "sex", 80.0, 100.0)) }
            Story.change(context) { it.copy(payments = listOf(Payment("Mike", 80.0, "sex")), request = null) }
        }
        // the woman he asked, not the man who is chosen, and also when another one is chosen by now
        start(scene.copy(partners = listOf("Bob", "Mia")), "Bob" to "male")
        request("Mia")
        assertEquals(listOf(0, 1), listOf(saved.of("Bob")[2], saved.of("Mia")[2]))
        start(scene)
        request("Dana")
        assertEquals(listOf(0, 1), listOf(saved.of("Mia Rossi")[2], saved.of("Dana")[2]))
        Story.change(context) { it.copy(payments = emptyList(), request = ClientRequest(Client("Mike"), "Dana", "x", "sex", 80.0, 100.0)) }
        assertEquals(0, saved.of("Dana")[2])
        // the user's character is the one who was paid
        start(Scene("s", "Anna", listOf("Bob"), "a"), "Anna" to "female", "Bob" to "male")
        request("Anna")
        assertEquals(0, saved.of("Bob")[2])
        Story.change(context) { it.copy(payments = it.payments + Payment("Tom", 5.0, "")) }
        assertEquals(0, saved.of("Bob")[2])
    }

    @Test fun aWomanPlaysWithAMan() {
        start(Scene("s", "Anna", listOf("Bob"), "a"), "Anna" to "female", "Bob" to "male")
        assertEquals(listOf("Bob guilt+"), moved("he lied to me"))
        assertEquals(listOf("Bob trust-"), moved("she lied"))
        assertEquals(listOf("Bob trust-"), moved("Anna lied to him"))
        // he forgot it, not she
        assertEquals(emptyList(), moved("he forgot her birthday"))
        // a man beside the woman he plays with: "she" is not him
        start(scene.copy(partners = listOf("Bob", "Mia")), "Bob" to "male")
        assertEquals(emptyList(), moved("she lied"))
    }

    @Test fun namesInEvents() {
        start(scene.copy(partners = listOf("Mia Rossi", "Mia Stone")))
        assertEquals(listOf("Mia Stone jealousy+"), moved("Jake kissed Mia Rossi"))
        assertEquals(emptyList(), moved("Jake kissed Mia"))
        start(scene.copy(partners = listOf("Mia", "Will", "Hope")))
        assertEquals(listOf("Mia trust-"), moved("Jake lied, and he will never tell"))
        assertEquals(listOf("Mia trust-"), moved("Jake lied, let's hope for the best"))
        assertEquals(listOf("Hope trust-"), moved("Jake lied to Hope"))
        start(scene.copy(partners = listOf("Mia", "The Boss")))
        assertEquals(listOf("Mia trust+"), moved("Jake covered the rent"))
    }

    @Test fun whatDidNotHappen() {
        start(one)
        listOf("Jake hasn't lied", "Jake hadn't lied", "Jake didnt fuck her, he never lied", "her ex lied", "her sister cheated").forEach { assertEquals(emptyList(), moved(it), it) }
        assertEquals(listOf("Mia trust-"), moved("she said no. Jake lied"))
        assertEquals(listOf("Mia trust-"), moved("he didn't show up"))
        assertEquals(listOf("Mia guilt+"), moved("she lied"))
    }

    @Test fun limitsOfTheCardAndWhoPlaysHer() {
        start(Scene("Rent", "Jake", listOf("Mia"), "r"))
        val story = SceneStory(heat = 5, feelings = Feelings(mapOf("Mia" to Meter(4, 0, 0))))
        fun lines() = Meters.lines(context, Scenes.load(context), story, "Mia", MeterKind.TRUST, true)
        assertTrue(lines().any { "tie me up" in it })
        Partners.save(context, Partner(name = "Sara", scenes = listOf("Rent"), limits = "no bondage"))
        assertFalse(lines().any { "tie me up" in it })
        Partners.save(context, Partners.load(context).single().copy(scenes = emptyList()))
        assertTrue(lines().any { "tie me up" in it })
        Cards.save(context, Card("m", CardKind.CHARACTER, "Mia", fields = mapOf("limits" to "no bondage")))
        assertFalse(lines().any { "tie me up" in it })
    }

    @Test fun damagedMetersAreKeptInACopy() {
        var broken = 0
        assertEquals(Feelings(), Meters.fromJson(JSONObject("""{"meters":[1],"steps":[]}""")) { broken++ })
        assertEquals(1, broken)
    }

    /** the turn went to another one meanwhile: it is taken back from her who was meant then */
    @Test fun takenBackAfterTheTurnMoved() {
        start(scene)
        Story.change(context) { it.copy(payments = listOf(Payment("Mike", 10.0, ""))) }
        Story.change(context) { it.copy(recap = listOf("Jake lied")) }
        assertEquals(listOf(2, 0, 1), saved.of("Mia Rossi"))
        Scenes.save(context, Scenes.load(context).copy(focus = 1))
        Story.change(context) { it.copy(payments = emptyList()) }
        Story.change(context) { it.copy(recap = emptyList()) }
        assertEquals(listOf(3, 0, 0), saved.of("Mia Rossi"))
        assertEquals(listOf(3, 0, 0), saved.of("Dana"))
    }
}
