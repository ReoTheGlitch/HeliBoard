// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** the client book of a story, see [Clients] */
@RunWith(RobolectricTestRunner::class)
class ClientsTest {
    private val mike = Client("Mike", "it slow.", "all night", 500.0, "Tips well")
    private val tom = Client("Tom Baker", service = "sex")
    private val story = SceneStory(clients = listOf(mike, tom), prices = listOf(Price("Sex", 120.0)), payments = listOf(
        Payment("Mike", 500.0, "all night", "Fri 21:00"), Payment("tom", 120.0, "sex", "Sat 20:00"), Payment("Bob", 40.0, "a dance"),
        Payment("mike", 200.0, "", "Sun 22:00"), Payment("", 60.0, "x"), Payment("Eve's boss", 30.0, "pics"), Payment("Bob", 50.0, "a show")))

    @Test
    fun visitsComeFromThePayments() {
        assertEquals(listOf(500.0, 200.0), Clients.payments(story, mike).map { it.amount })
        assertEquals(700.0, Clients.total(story, mike))
        assertEquals("Sat 20:00", Clients.payments(story, tom).last().time)
        // the price list has what he does not say
        assertEquals(120.0, Clients.price(story, tom))
        assertEquals(500.0, Clients.price(story, mike))
        assertEquals(0.0, Clients.price(story, Client("X", service = "hugs")))
        // "Tom" can be both: nobody gets it, and he is not offered as another one
        val two = story.copy(clients = story.clients + Client("Tom Reed"))
        assertEquals(0.0, Clients.total(two, tom))
        assertEquals(listOf("Bob", "Eve's boss"), Clients.payers(two).map { it.name })
        assertEquals(Client("Bob", service = "a show", amount = 50.0), Clients.payers(story)[0])
        assertEquals(emptyList(), Clients.payers(SceneStory()))
    }

    @Test
    fun editedAndUndone() {
        assertEquals(story.clients + Client("Bob"), Clients.edited(story, -1, Client("Bob")).clients)
        // another name: his payments go along, the others stay
        val renamed = Clients.edited(story, 0, mike.copy(name = "Mick"))
        assertEquals(700.0, Clients.total(renamed, renamed.clients[0]))
        assertEquals(listOf("Mick", "tom", "Bob", "Mick", "", "Eve's boss", "Bob"), renamed.payments.map { it.who })
        // still the same person: nothing in the payments changes
        assertEquals(story.payments, Clients.edited(story, 0, mike.copy(name = "Mike Rossi")).payments)
        val twice = story.copy(payments = story.payments + story.payments[0])
        assertEquals(story, Clients.withoutPayment(twice, story.payments[0]))
        assertEquals(story, Clients.withoutPayment(story, Payment("gone", 1.0, "")))
    }

    @Test
    fun savedAndRenamed() {
        assertEquals(story, Story.fromJson(JSONObject(Story.toJson(mapOf("a" to story)).toString()))["a"])
        var broken = 0
        val odd = Story.fromJson(JSONObject("""{"scenes":{"a":{"clients":[{"name":"Mike","amount":-5},"x"]},"b":{"recap":["old"]}}}""")) { broken++ }
        assertEquals(listOf(Client("Mike")), odd["a"]!!.clients)
        assertEquals(1, broken)
        assertEquals(emptyList(), odd["b"]!!.clients)
        val renamed = Story.withNames(story, mapOf("Mike" to "Mick"))
        assertEquals("Mick", renamed.clients[0].name)
        assertEquals(700.0, Clients.total(renamed, renamed.clients[0])) // also as "mike"
        val other = Story.withNames(story, mapOf("Tom Baker" to "Tim Baker"))
        assertEquals(120.0, Clients.total(other, other.clients[1])) // paid as "tom"
    }

    @Test
    fun onlyWhereUseful() {
        val scene = Scene("s", "Jake", listOf("Mia"))
        assertEquals("", Story.recapText(scene, story))
        assertEquals("So far: Mike rang. Mike is a client, likes it slow, usually all night.", Story.recapText(scene, story.copy(recap = listOf("Mike rang"))))
        assertEquals("Mike is a client, likes it slow, usually all night.", Story.recapText(Scene("s", "Mia", listOf("Mike")), story))
        assertEquals("Mike is a client, likes it slow, usually all night ($500), paid $700 so far. Tips well", Clients.forAi(story, listOf("Mike"), "", "$"))
        assertEquals("", Clients.forAi(story, listOf("Jake", "Mia"), "Mikey came", "$"))
        // a name that is a word too, and one that is only words
        val words = SceneStory(clients = listOf(Client("Will"), Client("The plumber"), Client("")))
        assertEquals(emptyList(), Clients.relevant(words, listOf(""), "he will come"))
        assertEquals(listOf("Will", "The plumber"), Clients.relevant(words, emptyList(), "Will and the plumber are here").map { it.name })
        val long = SceneStory(clients = listOf(Client("Al", "x ".repeat(500))))
        assertTrue(Clients.forAi(long, listOf("Al"), "", "$").length <= 200)
    }

    @Test
    fun adultsOnly() {
        assertTrue(Clients.saysUnderage(Client("Mike 16")))
        assertTrue(Clients.saysUnderage(Client("Mike", notes = "he is 17")))
        assertFalse(Clients.saysUnderage(Client("Mike", "it slow", "an hour", 16.0, "comes at 9, he is 45")))
        // also when nothing else would tell it to the AI
        val scene = Scene("s", "Jake", listOf("Mia"))
        assertFalse(AdultsOnly.sceneSaysUnderage(scene, emptyList(), story, ""))
        assertTrue(AdultsOnly.sceneSaysUnderage(scene, emptyList(), story.copy(clients = listOf(Client("Bob", "a 16 year old"))), ""))
        // small amounts are no ages
        for (amount in 1..20) for (currency in listOf("$", "€", "EUR", "AED")) {
            val small = SceneStory(clients = listOf(Client("Mike", "it", "pics", amount.toDouble()), Client("Tom", amount = amount.toDouble())),
                payments = listOf(Payment("Mike", amount.toDouble(), "")))
            val text = Clients.forAi(small, listOf("Mike", "Tom"), "", currency)
            assertTrue("Tom is a client, usually pays" in text)
            assertFalse(LlmPrompts.involvesMinors(text), text)
        }
    }
}
