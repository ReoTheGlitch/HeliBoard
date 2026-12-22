// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** what clients ask for, see [ClientRequests] */
@RunWith(RobolectricTestRunner::class)
class ClientRequestsTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val prefs = context.prefs()
    private val lists = PlayLines.load(context, ClientRequests.FILE)
    private val scene = Scene("Rent", "Jake", listOf("Mia", "Dana"), "r")

    private fun cast(story: SceneStory = SceneStory(), scene: Scene = this.scene, cards: List<Card> = emptyList(), notes: List<Partner> = emptyList(),
                     burn: Boolean = false, spicy: Boolean = true) = PlayCast.of(Scenes.State(listOf(scene), 0, 0), story, cards, notes, null, !burn, spicy)
    private fun card(name: String, gender: String, limits: String = "") =
        Card(id = name, kind = CardKind.CHARACTER, title = name, fields = mapOf("name" to name, "gender" to gender, "limits" to limits))
    private fun texts(cast: PlayCast) = ClientRequests.fitting(lists.getValue("request"), cast, cast.woman!!)
    private fun make(cast: PlayCast, story: SceneStory = SceneStory(), seed: Int = 1, cards: List<Card> = emptyList()) =
        ClientRequests.make(lists, cast, story, cards, prefs, Random(seed))

    @Test
    fun theFile() {
        assertEquals(setOf("request", "man", "who", "raise", "last", "walk", "yes", "no", "haggle", "gone"), lists.keys)
        val requests = lists.getValue("request")
        assertTrue(requests.size >= 150)
        assertEquals((0..5).toSet(), requests.map { it.heat }.toSet())
        requests.forEach { line ->
            val offer = assertNotNull(ClientRequests.offer(line), line.text)
            assertTrue(offer.low >= 20 && offer.high >= offer.low * 1.5 && offer.ask.isNotEmpty() && offer.service.isNotEmpty(), line.text)
            assertEquals("{other}" in line.text, "women" in line.tags, line.text)
        }
        PlayLinesTest.check(lists)
        // what goes into the story and to the AI, with each price
        requests.forEach { line ->
            val offer = ClientRequests.offer(line)!!
            lists.getValue("who").zip(lists.getValue("man")).random(Random(line.id.hashCode())).let { (who, man) ->
                val request = ClientRequest(Client(man.text, notes = who.text), "Mia", offer.ask, offer.service, offer.low, offer.high, offer.plan)
                val client = ClientRequests.newClient(request, SceneStory())!!
                val story = SceneStory(clients = listOf(client))
                assertFalse(LlmPrompts.involvesMinors(Clients.about(story, client, "$") + "\n" + ClientRequests.plan(request, "$").text), line.text)
            }
        }
        lists.getValue("man").forEach { m -> lists.getValue("who").forEach { assertFalse(Clients.saysUnderage(Client(m.text, notes = it.text)), m.text + it.text) } }
    }

    @Test
    fun onlyWhatSheIsOkayWith() {
        val all = texts(cast())
        assertTrue(all.any { "anal" in it.kinks })
        assertTrue(all.none { it.kinks.any { k -> k in PlayCast.HARD } }) // nobody said yes
        val mia = Partner(name = "Mia", kinks = mapOf("hard anal" to KinkAnswer.NO, "being choked" to KinkAnswer.YES), limits = "no filming")
        val okay = texts(cast(notes = listOf(mia)))
        assertTrue(okay.none { "anal" in it.kinks || "filming" in it.kinks || " ass " in it.text && "pay for every inch" in it.text })
        assertTrue(okay.any { "choking" in it.kinks })
        // the limits of the card, and of the partner who plays her
        assertTrue(texts(cast(cards = listOf(card("Mia", "Female", "no oral")))).none { "oral" in it.kinks })
        assertTrue(texts(cast(notes = listOf(Partner(name = "Sara", scenes = listOf("rent"), limits = "no feet")))).none { "feet" in it.kinks })
        // two women: both are asked, and there must be two
        assertTrue(all.any { "women" in it.tags })
        assertTrue(texts(cast(notes = listOf(Partner(name = "Dana", limits = "no threesomes")))).none { "women" in it.tags && it.heat > 2 })
        assertTrue(texts(cast(scene = scene.copy(partners = listOf("Mia")))).none { "women" in it.tags })
    }

    @Test
    fun heatAndSpicy() {
        assertEquals(1, texts(cast(SceneStory(heat = 1, slowBurn = true), burn = true)).maxOf { it.heat })
        assertEquals(3, texts(cast(SceneStory(partnerHeat = mapOf("Mia" to 3, "Dana" to 5)), burn = true)).maxOf { it.heat })
        assertEquals(PlayLines.CLEAN, texts(cast(spicy = false)).maxOf { it.heat })
    }

    @Test
    fun aManAsksAWoman() {
        // she is the woman, also when the user plays her
        assertEquals("Dana", make(cast(cards = listOf(card("Mia", "Male"))))!!.her)
        val me = cast(scene = Scene("s", "Anna", listOf("Bob")), cards = listOf(card("Anna", "Female"), card("Bob", "Male")))
        assertEquals("Anna", make(me)!!.her)
        assertNull(make(cast(scene = Scene("s", "Jake", listOf("Bob")), cards = listOf(card("Bob", "Male")))))
        // a woman in the client book does not ask, and no name is there twice
        val story = SceneStory(clients = listOf(Client("Eve"), Client("Mike Rossi")), payments = listOf(Payment("frank", 50.0, "")))
        repeat(60) { seed ->
            val request = make(cast(story), story, seed, listOf(card("Eve", "Female"), card("Tony", "Male")))!!
            assertTrue(request.client.name !in listOf("Eve", "Frank", "Mike", "Tony"), request.client.name)
            assertTrue(request.price > 0 && request.most >= request.price)
            assertFalse("{" in request.ask)
        }
    }

    @Test
    fun pricesAndLikes() {
        val offer = ClientRequests.Offer("suck my cock", "blowjob", 60.0, 160.0, "")
        val story = SceneStory(prices = listOf(Price("Blowjob", 75.0)))
        assertEquals(75.0 to 105.0, ClientRequests.price(offer, story, null, Random(1)))
        assertEquals(200.0 to 280.0, ClientRequests.price(offer, story, Client("Mike", service = "blowjob", amount = 200.0), Random(1)))
        repeat(20) {
            val (price, most) = ClientRequests.price(offer, SceneStory(), Client("Mike", service = "sex", amount = 500.0), Random(it))
            assertTrue(price in 60.0..110.0 && price % 5 == 0.0 && most == 160.0)
        }
        assertTrue(ClientRequests.likes(Client("M", service = "Blowjob"), offer, story))
        assertTrue(ClientRequests.likes(Client("M", likes = "stockings"), ClientRequests.Offer("wear your stocking", "x", 1.0, 2.0, ""), story))
        assertFalse(ClientRequests.likes(Client("M", likes = "stockings", amount = 80.0), offer, story))
        assertTrue(ClientRequests.likes(Client("M", amount = 80.0), offer, story))
        // mostly what he likes
        val feet = SceneStory(clients = listOf(Client("Mike", likes = "stockings and heels")))
        val asked = (1..40).map { make(cast(feet), feet, it)!! }.filter { it.client.name == "Mike" }
        assertTrue(asked.size > 5 && asked.any { "stocking" in it.ask || "heels" in it.ask })
    }

    @Test
    fun haggling() {
        val request = make(cast())!!
        var walks = 0
        repeat(200) { seed ->
            val random = Random(seed)
            var now = request
            var rounds = 0
            while (ClientRequests.canHaggle(now)) {
                val next = ClientRequests.haggle(now, lists, random)
                if (next == null) { walks++; return@repeat }
                assertTrue(next.price >= now.price && next.price <= next.most && next.said.isNotEmpty())
                now = next
                rounds++
            }
            assertTrue(rounds in 1..ClientRequests.ROUNDS)
            assertTrue(lists.getValue("last").any { it.text == now.said })
        }
        assertTrue(walks in 40..160)
        listOf("yes", "no", "haggle", "gone").forEach { kind ->
            val line = ClientRequests.line(kind, request.copy(heat = 0), lists, cast(), prefs)
            assertEquals(0, lists.getValue(kind).first { it.text == line }.heat)
            assertFalse("{" in ClientRequests.fill(line, request, "$"))
        }
    }

    /** a call or a picture is not answered with "close the door behind you" */
    @Test
    fun answersWithoutHimThere() {
        val there = listOf("yes", "haggle").flatMap { lists.getValue(it) }.filter { "there" in it.tags }.map { it.text }.toSet()
        val call = ClientRequest(Client("Mike"), "Mia", "phone sex", "phone sex", 60.0, 90.0, heat = 3)
        fun said(request: ClientRequest) = (1..80).flatMap { listOf("yes", "haggle").map { kind -> ClientRequests.line(kind, request, lists, cast(), prefs, Random(it)) } }
        assertTrue(there.size > 10 && said(call).none { it in there || it.isEmpty() })
        assertTrue(said(call.copy(service = "sex")).any { it in there })
    }

    @Test
    fun answeredAndUndone() {
        val request = ClientRequest(Client("Mike", notes = "a shy one"), "Mia", "dinner?", "dinner date", 150.0, 200.0, "Friday")
        val open = SceneStory(payments = listOf(Payment("Tom", 40.0, "pics")), request = request)
        val plan = ClientRequests.plan(request, "$")
        assertEquals(Plan("Friday", "Mike: dinner date, $150"), plan)
        val planned = open.copy(timeline = listOf(plan), request = null)
        val later = RequestAnswer("r", request, "yes", "", plan = plan)
        assertEquals(open, later.undone(planned))
        assertEquals(Client("Mike", service = "dinner date", amount = 150.0, notes = "a shy one"), later.offered(planned))
        assertNull(later.offered(planned.copy(clients = listOf(Client("Mike")))))
        assertFalse(later.canUndo(planned.copy(timeline = emptyList())))
        assertFalse(later.canUndo(planned.copy(request = request))) // another one came
        val payment = ClientRequests.payment(request, "Fri 21:00")
        val paid = open.copy(payments = open.payments + payment, request = null)
        assertEquals(open, RequestAnswer("r", request, "yes", "", payment = payment).undone(paid))
    }

    @Test
    fun savedRenamedAndCopied() {
        val request = ClientRequest(Client("Mike", "it slow", "sex", 120.0, "tips"), "Mia", "ask", "sex", 120.0, 170.0, "Friday", 3, "said", 2)
        val story = SceneStory(clients = listOf(Client("Mike")), request = request)
        assertEquals(story, Story.fromJson(JSONObject(Story.toJson(mapOf("a" to story)).toString()))["a"])
        var broken = 0
        val odd = Story.fromJson(JSONObject("""{"scenes":{"a":{"request":{"her":"x"}},"b":{"heat":1},"c":{"request":null}}}""")) { broken++ }
        assertEquals(listOf(null, null, null), odd.values.map { it.request })
        assertEquals(1, broken)
        val renamed = Story.withNames(story, mapOf("Mia" to "Maya", "Mike" to "Mick")).request!!
        assertEquals("Maya" to "Mick", renamed.her to renamed.client.name)
        assertEquals("Mick", Clients.edited(story, 0, Client("Mick")).request!!.client.name)
        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        Story.update(context, "r") { story }
        val copy = SceneCopy.whatIf(context, null)
        assertEquals(request, Story.of(context, copy).request)
        assertNotEquals("r", copy.id)
        assertNull(Diary.next(story, SceneStory(), emptyList()).request)
        assertEquals(request, Diary.next(story, SceneStory(), listOf(Diary.Keep.MONEY)).request)
    }

    /** also one without a card is a woman when she is in the scene, a client is a man */
    @Test
    fun noWomanOfTheSceneAsks() {
        val story = SceneStory(clients = listOf(Client("Dana")))
        repeat(30) { assertNotEquals("Dana", make(cast(story), story, it)!!.client.name) }
    }
}
