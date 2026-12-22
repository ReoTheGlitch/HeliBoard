// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class StoryTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val dir get() = File(context.filesDir, "writing")

    private val full = SceneStory(
        recap = listOf("she let him in", "they kissed"),
        wearing = mapOf("Mia" to listOf(Clothing("robe"), Clothing("bra", on = false))),
        places = mapOf("Mia" to "in the kitchen", "Jake" to "on the couch"),
        secrets = listOf(Secret("dad is away all week", listOf("Mia"))),
        prices = listOf(Price("an hour", 200.0)),
        payments = listOf(Payment("Mike", 200.0, "an hour", "Fri 21:00"), Payment("Tom", 50.5, "a dance")),
        debts = listOf(Debt("rent", 800.0, "Friday"), Debt("phone", 40.0, paid = true)),
        heat = 2,
        partnerHeat = mapOf("Sara" to 4),
        timeline = listOf(Plan("Friday", "rent due", done = true), Plan("Sunday", "dad back"), Plan("at 9", "client")),
        thoughts = mapOf("Mia" to "acts shy, but wants him badly"),
        slowBurn = true,
    )

    @Test
    fun roundTrip() {
        val all = mapOf("a" to full, "b" to SceneStory())
        assertEquals(all, Story.fromJson(JSONObject(Story.toJson(all).toString())))
        Story.update(context, "a") { full }
        assertEquals(full, Story.loadAll(context)["a"])
        Story.update(context, "a") { it.copy(recap = it.recap + "she gave in") }
        assertEquals(listOf("she let him in", "they kissed", "she gave in"), Story.loadAll(context)["a"]!!.recap)
    }

    @Test
    fun oldFilesLoad() {
        // a scenes.json from before the stories: no ids
        dir.mkdirs()
        File(dir, "scenes.json").writeText("""{"active":0,"focus":0,"scenes":[{"name":"Night out","me":"Jake","partners":["Mia"]}]}""")
        val state = Scenes.load(context)
        assertEquals(Scene("Night out", "Jake", listOf("Mia")), state.scene)
        assertEquals(SceneStory(), Story.of(context, state.scene))
        // the id is given once and kept
        val id = Story.sceneId(context, 0)
        assertTrue(id.isNotEmpty())
        assertEquals(id, Scenes.load(context).scene!!.id)
        assertEquals(id, Story.sceneId(context, 0))
        assertEquals(listOf("Mia"), Scenes.load(context).scene!!.partners)
        // a story with only some of the fields
        File(dir, "story.json").writeText("""{"scenes":{"$id":{"recap":["hi"]}}}""")
        assertEquals(SceneStory(recap = listOf("hi")), Story.of(context, Scenes.load(context).scene))
    }

    @Test
    fun noSceneYet() {
        Story.change(context) { it.copy(recap = listOf("first")) }
        val scene = Scenes.load(context).scene!!
        assertEquals(listOf("first"), Story.of(context, scene).recap)
    }

    @Test
    fun recap() {
        val scene = Scene("s", "Jake", listOf("Mia"))
        assertEquals("So far: she let him in → they kissed. Jake: on the couch. Mia: in the kitchen, wearing robe, bra off.",
            Story.recapText(scene, full))
        assertEquals("", Story.recapText(scene, SceneStory()))
        val long = SceneStory(recap = (1..9).map { "e$it." })
        assertEquals("So far: e5 → e6 → e7 → e8 → e9.", Story.recapText(null, long))
    }

    @Test
    fun ledger() {
        assertEquals(250.5, Ledger.total(full))
        assertEquals(800.0, Ledger.owed(full))
        assertEquals(Ledger.Amounts("$50.50", "$250.50", "$800"), Ledger.amounts(full, "$"))
        assertEquals(Ledger.Amounts(null, "€0", "€0"), Ledger.amounts(SceneStory(), "€"))
        assertEquals("-$549.50", Ledger.format(-549.5, "$"))
        assertEquals("$0.30", Ledger.format(0.1 + 0.2, "$"))
        assertEquals("EUR 12", Ledger.format(12.0, "EUR"))
        assertEquals(1200.0, Ledger.parse("$1,200"))
        assertEquals(12.5, Ledger.parse("12,50"))
        assertEquals(1234.5, Ledger.parse("1,234.50"))
        assertEquals(50.0, Ledger.parse(" 50 "))
        assertEquals(null, Ledger.parse("fifty"))
        // the currency setting
        assertEquals("$", Ledger.currency(context))
        context.prefs().edit().putString(Ledger.PREF_CURRENCY, "£").apply()
        assertEquals("£", Ledger.currency(context))
    }

    @Test
    fun fillMoney() {
        val scene = Scene("s", "Jake", listOf("Mia"))
        val money = Ledger.amounts(full, "$")
        assertEquals("he gave me $50.50, $250.50 so far, still $800 for the rent",
            Scenes.fill("he gave me {paid}, {total} so far, still {owed} for the rent", scene, 0, money))
        assertEquals("Mia took the money", Scenes.fill("{her} took {paid}", scene, 0))
        // in the app: the ledger of the active scene
        Scenes.save(context, Scenes.State(listOf(scene), 0, 0))
        Story.change(context) { full }
        assertEquals("$800", Scenes.fill("{owed}", Scenes.load(context).scene, 0, Ledger.amounts(context, Scenes.load(context).scene)))
    }

    @Test
    fun heat() {
        val scene = Scene("s", "Jake", listOf("Mia", "Sara"))
        assertEquals(2, Story.heat(scene, full, 0)) // Mia has the scene's
        assertEquals(4, Story.heat(scene, full, 1))
        assertEquals(0, Story.heat(null, SceneStory(), 0))
        assertEquals(5, Story.withHeat(full, "Sara", 3).partnerHeat["Sara"])
        assertEquals(3, Story.withHeat(full, "Mia", 1).partnerHeat["Mia"])
        assertEquals(0, Story.withHeat(full, null, -9).heat)
        Scenes.save(context, Scenes.State(listOf(scene), 0, 1))
        assertEquals(0, Scenes.heat(context))
        Story.change(context) { full }
        assertEquals(4, Scenes.heat(context))
    }

    @Test
    fun timeline() {
        assertEquals(listOf(1, 2, 0), Story.upcoming(full).map { it.index })
        assertEquals(listOf("dad back", "client", "rent due"), Story.upcoming(full).map { it.value.text })
    }

    @Test
    fun scenePerApp() {
        Scenes.save(context, Scenes.State(listOf(Scene("Mom"), Scene("Club"), Scene("Cuck")), 0, 0))
        assertEquals(null, StoryApps.onOpen(context, "chat.a"))
        StoryApps.onClose(context, "chat.a") // a uses Mom
        assertEquals(null, StoryApps.onOpen(context, "chat.b"))
        Scenes.save(context, Scenes.load(context).copy(active = 1, focus = 1))
        StoryApps.onClose(context, "chat.b") // b uses Club
        // back in a: Mom again
        assertEquals("Mom", StoryApps.onOpen(context, "chat.a")?.name)
        assertEquals(Scenes.State(Scenes.load(context).scenes, 0, 0), Scenes.load(context))
        // a scene picked while away (the scene editor) stays when coming back to the same app
        Scenes.save(context, Scenes.load(context).copy(active = 2))
        assertEquals(null, StoryApps.onOpen(context, "chat.a"))
        assertEquals("Cuck", Scenes.load(context).scene!!.name)
        StoryApps.onClose(context, "chat.a")
        assertEquals("Club", StoryApps.onOpen(context, "chat.b")?.name)
        assertEquals("Cuck", StoryApps.onOpen(context, "chat.a")?.name)
        // the panel was open in an own editor, where a new scene is made: it stays in the app
        assertEquals("Club", StoryApps.onOpen(context, "chat.b")?.name)
        StoryApps.onOpen(context, context.packageName)
        StoryApps.onClose(context, context.packageName)
        Scenes.save(context, Scenes.withScene(Scenes.load(context), Scene("New")))
        assertEquals(null, StoryApps.onOpen(context, "chat.b"))
        assertEquals("New", Scenes.load(context).scene!!.name)
        assertEquals("Cuck", StoryApps.onOpen(context, "chat.a")?.name)
        // off: nothing changes
        context.prefs().edit().putBoolean(StoryApps.PREF, false).apply()
        assertEquals(null, StoryApps.onOpen(context, "chat.b"))
        assertEquals("Cuck", Scenes.load(context).scene!!.name)
        // a removed scene is not chosen, its story stays
        context.prefs().edit().putBoolean(StoryApps.PREF, true).apply()
        Scenes.save(context, Scenes.load(context).let { s -> s.copy(scenes = s.scenes.filter { it.name != "Club" }, active = 1) })
        assertEquals(null, StoryApps.onOpen(context, "chat.b"))
    }

    @Test
    fun lists() {
        with(StoryEditActivity) {
            assertEquals(listOf("a", "x"), listOf("a", "b").with(1, "x"))
            assertEquals(listOf("a", "b", "x"), listOf("a", "b").with(-1, "x"))
            assertEquals(listOf("b"), listOf("a", "b").without(0))
        }
    }

    @Test
    fun moneyGoals() {
        val prices = listOf(Price("handjob", 40.0), Price("all night", 500.0), Price("free", 0.0), Price("sex", 120.0))
        var story = SceneStory(prices = prices, payments = listOf(Payment("Sam", 300.0, "sex")),
            debts = listOf(Debt("rent", 800.0, "Friday"), Debt("car", 1000.0, goal = true)))
        assertEquals(800.0, Ledger.owed(story)) // a goal is not owed
        assertEquals(500.0, Ledger.toEarn(story, story.debts[0]))
        assertEquals(0.375, Ledger.progress(story, story.debts[0]))
        assertEquals(listOf(1 to "all night", 5 to "sex", 13 to "handjob"), Ledger.howMany(prices, 500.0))
        assertEquals(emptyList(), Ledger.howMany(prices, 0.0))
        // a part of the rent, the money is gone then
        story = Ledger.payFromCash(story, 0)
        assertEquals(0.0, Ledger.cash(story))
        assertEquals(500.0, Ledger.owed(story))
        assertEquals(false, story.debts[0].paid)
        assertEquals(0.375, Ledger.progress(story, story.debts[0]))
        // the rest, and some is left
        story = Ledger.payFromCash(story.copy(payments = story.payments + Payment("Bob", 620.0, "all night")), 0)
        assertEquals(true, story.debts[0].paid)
        assertEquals(120.0, Ledger.cash(story))
        assertEquals(story.debts, Story.fromJson(Story.toJson(mapOf("a" to story)))["a"]!!.debts)
        // opened again: the money is back
        assertEquals(920.0, Ledger.cash(Ledger.withPaid(story, 0, false)))
        // paid without having earned it: later money is not eaten by it
        val gift = Ledger.withPaid(SceneStory(debts = listOf(Debt("rent", 800.0))), 0, true)
        assertEquals(50.0, Ledger.cash(gift.copy(payments = listOf(Payment("", 50.0, "")))))
    }

    @Test
    fun progressBars() {
        assertEquals("▱▱▱▱", progressBar(0.0, 4))
        assertEquals("▰▱▱▱", progressBar(0.01, 4))
        assertEquals("▰▰▰▱", progressBar(0.99, 4))
        assertEquals("▰▰▰▰", progressBar(1.0, 4))
    }

    @Test
    fun turns() {
        val scene = Scene("Party", "Jake", listOf("Mia", "Dana", "Eve"))
        var story = SceneStory()
        assertEquals("Mia", Turns.next(scene, story))
        listOf("Mia", "Mia", "Dana").forEach { story = Turns.take(story, it) }
        assertEquals(listOf("Mia", "Dana"), story.turns)
        assertEquals(1, Turns.ago(story, "Mia"))
        assertEquals("Eve", Turns.next(scene, story))
        assertEquals(false, Turns.isWaiting(scene, story, "Eve"))
        listOf("Mia", "Dana").forEach { story = Turns.take(story, it) }
        assertEquals(true, Turns.isWaiting(scene, story, "Eve"))
        assertEquals("Eve", Turns.next(scene, story))
        assertEquals(listOf("Lia", "Dana", "Lia", "Dana"), Story.withNames(story, mapOf("Mia" to "Lia")).turns)
        assertEquals(story.turns, Story.fromJson(Story.toJson(mapOf("a" to story)))["a"]!!.turns)
        assertEquals(false, Turns.isGroup(Scene("Two", "Jake", listOf("Mia", ""))))
    }

    @Test
    fun editedAndRemovedDebts() {
        val rent = Debt("rent", 100.0)
        val open = SceneStory(payments = listOf(Payment("", 500.0, "")), debts = listOf(rent))
        val paid = Ledger.withPaid(open, 0, true)
        assertEquals(400.0, Ledger.cash(paid))
        // a paid one that costs more or less is taken from the cash again
        val more = Ledger.edited(paid, 0, rent.copy(amount = 300.0, due = "Friday"), true)
        assertEquals(200.0, Ledger.cash(more))
        assertEquals(Debt("rent", 300.0, "Friday", true, 300.0), more.debts[0])
        assertEquals(450.0, Ledger.cash(Ledger.edited(paid, 0, rent.copy(amount = 50.0), true)))
        assertEquals(400.0, Ledger.cash(Ledger.edited(paid, 0, rent.copy(what = "the rent"), true)))
        assertEquals(500.0, Ledger.cash(Ledger.edited(paid, 0, rent, false)))
        assertEquals(480.0, Ledger.cash(Ledger.edited(open, -1, Debt("phone", 20.0), true)))
        // what was paid without having it is not taken later
        val gift = Ledger.withPaid(open.copy(payments = emptyList()), 0, true).copy(payments = open.payments)
        assertEquals(400.0, Ledger.cash(Ledger.edited(gift, 0, rent.copy(amount = 200.0), true)))
        // removed: the money stays spent, everywhere
        val removed = Ledger.without(paid, 0)
        assertEquals(emptyList(), removed.debts)
        assertEquals(400.0, Ledger.cash(removed))
        assertEquals(Ledger.Amounts("$500", "$500", "$0", "$400"), Ledger.amounts(removed, "$"))
        assertEquals(removed, Story.fromJson(JSONObject(Story.toJson(mapOf("a" to removed)).toString()))["a"])
        // what was saved for a goal is there again
        val goal = Ledger.payFromCash(open.copy(debts = listOf(Debt("car", 1000.0, goal = true))), 0)
        assertEquals(0.0, Ledger.cash(goal))
        assertEquals(500.0, Ledger.cash(Ledger.without(goal, 0)))
        assertEquals(paid, Ledger.without(paid, -1))
    }

    @Test
    fun oddEntries() {
        dir.mkdirs()
        val file = File(dir, "story.json")
        file.writeText("""{"scenes":{"a":{"recap":["hi",null],"heat":-3,"partnerHeat":{"Mia":99},"places":{"Mia":null},"wearing":{"Mia":"robe"},
            "payments":[{"who":null,"amount":"NaN","what":"x"},"y",{"amount":"20"}],"debts":"none","timeline":[{"text":"dad back"}],"turns":[1]},
            "b":"broken","c":null,"d":{"recap":["there"]}}}""")
        val all = Story.loadAll(context)
        assertEquals(setOf("a", "d"), all.keys)
        assertEquals(SceneStory(recap = listOf("hi"), heat = 0, partnerHeat = mapOf("Mia" to 5), places = mapOf("Mia" to ""),
            payments = listOf(Payment("", 0.0, "x"), Payment("", 20.0, "")), timeline = listOf(Plan("", "dad back")), turns = listOf("1")), all["a"])
        assertEquals(listOf("there"), all["d"]!!.recap)
        // a copy of the odd file stays
        assertEquals(1, dir.listFiles()!!.count { it.name.startsWith("story.json.broken-") && it.readText() == file.readText() })
        Story.update(context, "d") { it.copy(heat = 1) }
        assertEquals(setOf("a", "d"), Story.loadAll(context).keys)
        assertEquals(1, dir.listFiles()!!.count { it.name.startsWith("story.json.broken-") })
        assertEquals(null, Ledger.parse("9".repeat(400)))
        // an amount that is no number is reported, a missing one is not
        var broken = 0
        fun read(price: String) = Story.fromJson(JSONObject("{\"scenes\":{\"a\":{\"prices\":[$price]}}}")) { broken++ }["a"]!!.prices
        assertEquals(listOf(Price("x", 0.0)), read("{\"service\":\"x\"}"))
        assertEquals(0, broken)
        assertEquals(listOf(Price("x", 0.0)), read("{\"service\":\"x\",\"amount\":\"a lot\"}"))
        assertEquals(1, broken)
    }

    @Test
    fun renamedToAFormerName() {
        val story = SceneStory(wearing = mapOf("Mia" to listOf(Clothing("bra"), Clothing("robe")), "Zoe" to listOf(Clothing("robe"), Clothing("heels"))),
            places = mapOf("Mia" to "gone", "Zoe" to "in bed", "Jake" to "here"), partnerHeat = mapOf("Mia" to 1, "Zoe" to 4))
        val renamed = Story.withNames(story, mapOf("Zoe" to "Mia"))
        assertEquals(mapOf("Mia" to listOf(Clothing("robe"), Clothing("heels"), Clothing("bra"))), renamed.wearing)
        assertEquals(mapOf("Mia" to "in bed", "Jake" to "here"), renamed.places)
        assertEquals(mapOf("Mia" to 4), renamed.partnerHeat)
    }
}
