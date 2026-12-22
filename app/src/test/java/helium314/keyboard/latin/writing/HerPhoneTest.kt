// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class HerPhoneTest {
    private val context = RuntimeEnvironment.getApplication()
    private val parts = HerPhone.parse(File("src/main/assets/writing/her_texts.txt").readText())
    private val hour = 60 * 60 * 1000L

    /** 2030-03-06, a Wednesday */
    private fun at(hour: Int, day: Int = 6) = Calendar.getInstance().apply { clear(); set(2030, 2, day, hour, 0) }.timeInMillis
    private fun mia(vararg fields: Pair<String, String>) = Card("m", CardKind.CHARACTER, "Mia", fields = mapOf("gender" to "Female") + fields)
    private val scene = Scene("Rent", "Jake", listOf("Mia"), id = "s")

    private fun situation(story: SceneStory = SceneStory(), vararg fields: Pair<String, String>, scene: Scene = this.scene, now: Long = at(20), away: Long? = null,
                          spicy: Boolean = true, teasing: Boolean = false, partners: List<Partner> = emptyList(), others: List<Card> = emptyList()) =
        HerPhone.situation(Scenes.State(listOf(scene), 0, 0), story, listOf(mia(*fields)) + others, partners, null, away, spicy, teasing, "$", now)
    private fun texts(s: HerPhone.Situation?) = HerPhone.fitting(parts, s!!).flatMap { (part, item) -> part.lines.mapNotNull { HerPhone.text(it, part, s, item)?.text } }
    private fun names(s: HerPhone.Situation?) = HerPhone.fitting(parts, s!!).map { it.first.name }.toSet()

    @Test
    fun file() {
        val lines = parts.flatMap { it.lines }
        assertTrue(lines.size >= 200, "${lines.size}")
        assertEquals(lines.size, lines.map { it.lowercase().filter { c -> c.isLetter() } }.toSet().size)
        parts.forEach { part ->
            assertEquals(emptySet(), part.tags - HerPhone.TAGS, part.name)
            assertTrue(part.lines.isNotEmpty(), part.name)
            part.lines.forEach { line ->
                // each value is one that this part has
                val known = setOf("me", "pet") + part.tags.flatMap { tag -> when (tag) {
                    "home", "client", "plan" -> listOf("plan")
                    "homesoon", "clientsoon", "plansoon" -> listOf("plan", "when")
                    "rent", "debt", "owed", "goal" -> listOf("debt", "amount", "short")
                    "rentsoon", "debtsoon" -> listOf("debt", "amount", "short", "when")
                    "gotpaid", "hepaid" -> listOf("paid", "client", "cash", "total")
                    "away", "awaylong" -> listOf("ago")
                    "placed" -> listOf("place")
                    "wearing" -> listOf("wear")
                    "undressed" -> listOf("off")
                    "other" -> listOf("other")
                    else -> emptyList()
                } }
                Regex("\\{(\\w+)\\}").findAll(line).forEach { assertTrue(it.groupValues[1] in known, "${part.name}: $line") }
                assertFalse("short" !in part.tags && "{short}" in line, line)
                // crude words only in the spicy parts, and nothing about someone young
                if (!part.nsfw) assertFalse(HerVoice.CRUDE.containsMatchIn(line), "${part.name}: $line")
                assertFalse(AdultsOnly.involvesMinors(line), line)
                // a time of the day only when it is
                if (HerPhone.DayPart.MORNING !in part.times) assertFalse(Regex("^(good )?morning\\b", RegexOption.IGNORE_CASE).containsMatchIn(line), line)
                if (HerPhone.DayPart.NIGHT !in part.times) assertFalse(Regex("^good night|can't sleep|middle of the night", RegexOption.IGNORE_CASE).containsMatchIn(line), line)
            }
        }
        // each tag is used, so none is written wrong
        assertEquals(HerPhone.TAGS - "dad", parts.flatMap { it.tags }.toSet() - "dad")
        assertEquals(HerPhone.RELATIONS, parts.flatMap { it.relations }.toSet())
    }

    @Test
    fun timeAndRelation() {
        val mom = situation(fields = arrayOf("relationship" to "mom"), now = at(8))
        assertTrue(names(mom).containsAll(listOf("Morning", "Mom", "Mom, morning", "Always")))
        assertFalse(names(mom).any { it.startsWith("Evening") || it.startsWith("Sister") || it.startsWith("Wife") || it.startsWith("Stepmom") })
        assertTrue(texts(mom).any { "sweetheart" in it || "honey" in it })
        assertEquals(setOf("Night"), names(situation(now = at(2))).filter { it == "Night" || it == "Evening" || it == "Morning" }.toSet())
        fun relation(text: String) = HerPhone.relations("Mia", mia("relationship" to text))
        assertEquals(setOf("neighbor"), relation("neighbor's wife"))
        assertEquals(setOf("friendsmom"), relation("best friend's mom"))
        assertEquals(setOf("momsfriend"), relation("mom's best friend"))
        assertEquals(emptySet(), relation("ex's mom"))
        assertEquals(emptySet(), relation("sister's best friend"))
        assertEquals(setOf("sister"), relation("older sister"))
        assertEquals(setOf("mom"), HerPhone.relations("Mom", null))
        assertEquals(setOf("aunt"), HerPhone.relations("Aunt Lisa", null))
        assertEquals(emptySet(), HerPhone.relations("Mia", null))
        assertEquals(setOf("sister"), HerPhone.relations("Big sister", null))
        // without a card nothing says that she is grown up
        assertEquals(emptySet(), HerPhone.relations("Little sister", null))
        // a man has no phone here
        assertNull(situation(fields = arrayOf("gender" to "Male")))
    }

    @Test
    fun whatIsDue() {
        val dad = SceneStory(timeline = listOf(Plan("", "dad comes home", dueWhen = DueWhen(1000))))
        assertTrue(names(situation(dad, "relationship" to "mom")).containsAll(listOf("He comes home now", "Dad comes home now")))
        assertFalse("Dad comes home now" in names(situation(dad, "relationship" to "neighbor")))
        assertTrue(HerPhone.pick(parts, situation(dad)!!, emptyList(), Random(1))!!.line in parts.filter { "home" in it.tags }.flatMap { it.lines })
        // he does not come
        listOf("dad leaves for work", "dad isn't home", "before dad is home", "call dad back when he left").forEach { plan ->
            assertFalse(names(situation(SceneStory(timeline = listOf(Plan("", plan, dueWhen = DueWhen(1000)))))).any { "He comes home" in it }, plan)
        }
        // her husband is the user
        assertFalse(names(situation(SceneStory(timeline = listOf(Plan("", "husband comes home", dueWhen = DueWhen(1000)))), "relationship" to "wife")).any { "He comes home" in it })
        val later = situation(SceneStory(timeline = listOf(Plan("", "client at the hotel", dueWhen = Consequences.at(2030, 2, 7, 21, 0, 0)))))
        assertTrue(texts(later).contains("Tomorrow: client at the hotel. Just so you know when I can't text."), texts(later).toString())
        assertFalse(names(later).contains("A client now"))
        // the beats of a scene have no time, and what is done is over
        assertFalse(names(situation(SceneStory(timeline = listOf(Plan("", "they kiss"), Plan("Friday", "party", done = true))))).any { it.startsWith("Something is coming") || it.startsWith("Something happens") })
        // the client is the user
        assertFalse(names(situation(SceneStory(clients = listOf(Client("Jake")), timeline = listOf(Plan("Friday", "Jake at the hotel"))))).any { it.startsWith("A client") })
    }

    @Test
    fun money() {
        val rent = situation(SceneStory(debts = listOf(Debt("rent", 800.0, dueWhen = DueWhen(1000))), payments = listOf(Payment("Mike", 300.0, "all night"))))
        val texts = texts(rent)
        assertTrue("We're {short} short for the rent.".replace("{short}", "$500") in texts.joinToString(), texts.toString())
        assertTrue(texts.contains("Mike paid me $300. Not bad, right?"))
        assertFalse(names(rent).contains("The rent is due, enough"))
        val enough = names(situation(SceneStory(debts = listOf(Debt("rent", 200.0, dueWhen = DueWhen(1000))), payments = listOf(Payment("Mike", 300.0, "all night")))))
        assertTrue("The rent is due, enough" in enough && "The rent is due, not enough" !in enough)
        // paid: nothing is due
        assertFalse(names(situation(SceneStory(debts = listOf(Debt("rent", 200.0, paid = true, dueWhen = DueWhen(1000)))))).any { "rent" in it })
        assertTrue("He paid" in names(situation(SceneStory(payments = listOf(Payment("Jake", 50.0, ""))))))
    }

    @Test
    fun whatHappenedLast() {
        fun last(event: String) = HerPhone.lastEvent(event, "Jake", "Mia")
        assertEquals("kissed", last("they kissed"))
        assertEquals("kissed", last("Jake kissed Mia in the kitchen"))
        assertEquals("sex", last("they had sex on the couch"))
        assertEquals("fight", last("they had a big fight"))
        assertEquals("caught", last("they got caught"))
        listOf("they almost kissed", "she didn't kiss him", "Mia kissed Dana", "she kissed his neck", "Mike fucked her", "she dreamed they had sex", "her husband kissed her", "he fucked her friend")
            .forEach { assertNull(last(it), it) }
        // in a group it must be hers
        val group = scene.copy(partners = listOf("Mia", "Dana"))
        fun names(event: String) = names(situation(SceneStory(recap = listOf("start", event)), scene = group))
        assertTrue("A kiss" in names("Jake kissed Mia"))
        assertFalse(names("they kissed").any { it == "A kiss" || it == "Something happened" })
        assertFalse(names("Jake kissed Dana").any { it == "A kiss" || it == "Something happened" })
    }

    @Test
    fun heatSpicyAndLimits() {
        fun hot(s: HerPhone.Situation?) = texts(s).any { HerVoice.CRUDE.containsMatchIn(it) }
        assertTrue(hot(situation()))
        assertFalse(hot(situation(spicy = false)))
        assertFalse(hot(situation(SceneStory(heat = 2))))
        assertTrue(hot(situation(SceneStory(heat = 3))))
        assertFalse(hot(situation(SceneStory(heat = 1, partnerHeat = mapOf("Dana" to 5)))))
        assertFalse(hot(situation(SceneStory(slowBurn = true, heat = 2), teasing = true)))
        assertTrue("Flustered" in names(situation(SceneStory(heat = 1))) && "Wants him" !in names(situation(SceneStory(heat = 1))))
        // no taboo: the family stays a family
        val mom = arrayOf("relationship" to "mom")
        assertTrue("Mom, explicit" in names(situation(SceneStory(heat = 4), *mom)))
        val names = names(situation(SceneStory(heat = 4), *mom, partners = listOf(Partner(name = "Mia", limits = "no incest"))))
        assertTrue("Mom" in names && "Mom, explicit" !in names && "Mom, gives in" !in names)
        val group = scene.copy(partners = listOf("Mia", "Dana"))
        assertTrue("Another woman, hot" in names(situation(SceneStory(heat = 4), scene = group)))
        assertFalse("Another woman, hot" in names(situation(SceneStory(heat = 4), scene = group, partners = listOf(Partner(name = "Dana", limits = "no threesomes")))))
        // with a man there is no other woman
        assertFalse(names(situation(SceneStory(heat = 4), scene = group, others = listOf(Card("d", CardKind.CHARACTER, "Dana", fields = mapOf("gender" to "Male"))))).any { it.startsWith("Another woman") })
        // two women
        val women = texts(situation(SceneStory(heat = 4), others = listOf(Card("j", CardKind.CHARACTER, "Jake", fields = mapOf("gender" to "Female")))))
        assertTrue(women.any { "Women like us" in it })
        assertEquals(emptyList(), women.filter { Regex("\\b(your cock|husband|get hard)\\b").containsMatchIn(it) })
    }

    @Test
    fun placesClothesAndSecrets() {
        fun story(her: String, his: String) = SceneStory(places = mapOf("Mia" to her, "Jake" to his), wearing = mapOf("Mia" to listOf(Clothing("a red robe"), Clothing("bra", on = false))),
            secrets = listOf(Secret("they kissed", listOf("Mia", "Jake")), Secret("she is broke", listOf("Mia"))), thoughts = mapOf("Mia" to "wants to leave him"))
        val apart = situation(story("kitchen", "at work"))
        assertTrue(texts(apart).contains("I'm in the kitchen. You could be too."))
        assertTrue(texts(apart).contains("No bra right now. I thought you should know."))
        assertTrue(texts(apart).any { "my red robe" in it.lowercase() })
        assertTrue("A secret of the two" in names(apart))
        assertFalse(names(apart).any { it.startsWith("In the same") })
        val together = names(situation(story("in bed", "in bed")))
        assertTrue("In the same place" in together && together.none { it.startsWith("Somewhere else") })
        assertTrue(names(situation(story("bedroom", "in bed"))).none { it.startsWith("Somewhere else") || it.startsWith("In the same") })
        // what only she knows or thinks is never said
        assertFalse(texts(apart).any { "broke" in it || "leave him" in it })
        assertFalse("A secret of the two" in names(situation(SceneStory(secrets = listOf(Secret("x", listOf("Mia")))))))
    }

    /** every line that can come out, in many situations: everything is filled in */
    @Test
    fun allTexts() {
        val story = SceneStory(recap = listOf("a", "they kissed"), heat = 5, debts = listOf(Debt("rent", 800.0, dueWhen = DueWhen(1000)), Debt("phone", 40.0, dueWhen = DueWhen(events = 1)), Debt("new car", 400.0, goal = true), Debt("gas", 20.0)),
            payments = listOf(Payment("Mike", 300.0, "all night")), timeline = listOf(Plan("Friday", "party at Tom's"), Plan("", "client rings", dueWhen = DueWhen(1000))),
            clients = listOf(Client("Mike")), wearing = mapOf("Mia" to listOf(Clothing("robe"))))
        val texts = HerPhone.RELATIONS.flatMap { r -> listOf(8, 14, 20, 2).flatMap { texts(situation(story, "relationship" to r, now = at(it), away = 50 * hour)) } }.toSet()
        assertTrue(texts.size > 300, "${texts.size}")
        texts.forEach {
            assertFalse(Regex("[{}\\[\\]]|  |\\.\\.(?!\\.)").containsMatchIn(it), it)
            assertTrue(it.first().isUpperCase() || !it.first().isLetter(), it)
            assertFalse(AdultsOnly.involvesMinors(it), it)
        }
        assertTrue(texts.contains("It's been 2 days, Jake. I'd like to be missed a little, please."))
    }

    @Test
    fun staysAndAnother() {
        context.prefs().edit().clear().commit()
        Scenes.save(context, Scenes.State(listOf(scene.copy(partners = listOf("Mia", "Dana"))), 0, 0))
        fun message(another: Boolean = false, now: Long = at(20), focus: Int = 0) =
            HerPhone.message(context, Scenes.load(context).copy(focus = focus), Story.of(context, Scenes.load(context).scene), null, true, another, now)?.second?.line
        WhereWereWe.setUsed(context, listOf("s"), at(20) - 5 * hour)
        val first = assertNotNull(message())
        repeat(5) { assertEquals(first, message()) }
        // the panel was open since, and someone had a turn
        WhereWereWe.setUsed(context, listOf("s"), at(20))
        Story.change(context) { Turns.take(it, "Dana") }
        assertEquals(first, message(now = at(21)))
        val dana = message(focus = 1)
        assertEquals(first, message())
        assertEquals(dana, message(focus = 1))
        val seen = mutableSetOf(first)
        repeat(20) { assertTrue(seen.add(message(another = true)!!)) }
        val last = message()
        assertTrue(last in seen && last != first)
        // another part of the day, and another story
        assertNotEquals(last, message(now = at(9, day = 7)))
        val kept = message()
        Story.change(context) { it.copy(debts = listOf(Debt("rent", 800.0, dueWhen = DueWhen(1000)))) }
        assertNotEquals(kept, message())
        assertTrue(message() in parts.filter { "rent" in it.tags }.flatMap { it.lines })
        // nothing for someone who is not an adult, and nothing when it is hidden
        Story.change(context) { it.copy(recap = listOf("Mia is 16")) }
        assertNull(message())
        Story.change(context) { it.copy(recap = emptyList()) }
        assertNotNull(message())
        context.prefs().edit().putBoolean(WritingLock.PREF_PANIC, true).commit()
        assertNull(message())
        context.prefs().edit().clear().commit()
    }

    @Test
    fun textingStyle() {
        fun text(style: String, line: String = "You're late, {pet}. Hurry.", hot: Boolean = false) = HerTexting.apply(mia("texting" to style), line, Locale.US, hot)
        assertEquals("youre late {pet} hurry", text("in lowercase, without punctuation"))
        assertEquals("ur late, {pet}. Hurry.", text("with \"u\" and \"ur\""))
        assertEquals("You're late, {pet}. Hurry!!!", text("with lots of !!!"))
        assertEquals("You're late, {pet}. Hurry. 🖤", text("with 🖤 only"))
        assertEquals("You're late, {pet}. Hurry.", text("without emojis, with perfect grammar"))
        assertEquals("You're late, {pet}. Hurry.", text("with typos when horny"))
        // actions stay
        assertEquals("*Bites her lip.* hey you *Smiles, slowly.*", text("in lowercase, without punctuation", "*Bites her lip.* Hey, you. *Smiles, slowly.*"))
        assertEquals("Hi.", HerTexting.apply(null, "Hi.", Locale.US))
    }

    /** what is not so for a woman, a girlfriend, a fiancée or an ex-wife */
    @Test
    fun trueForHer() {
        val jane = Card("j", CardKind.CHARACTER, "Jake", fields = mapOf("gender" to "Female"))
        val women = HerPhone.RELATIONS.flatMap { r -> listOf(8, 14, 20, 2).flatMap { texts(situation(SceneStory(heat = 5, timeline = listOf(Plan("", "husband comes home", dueWhen = DueWhen(1000)))),
            "relationship" to r, now = at(it), others = listOf(jane))) } }.toSet()
        assertTrue(women.size > 200, "${women.size}")
        assertEquals(emptyList(), women.filter { Regex("\\b(your cum|cum in|full of you|you hard|grown men|your cock)\\b").containsMatchIn(it) })
        // a girlfriend is shared too, but nobody is married
        val shared = texts(situation(SceneStory(heat = 5), "relationship" to "girlfriend", "kinks" to "hotwife"))
        assertTrue(shared.any { "Imagine me on my knees for him" in it })
        assertEquals(emptyList(), shared.filter { Regex("\\b(wife|husband)\\b").containsMatchIn(it) })
        assertTrue(texts(situation(SceneStory(heat = 5), "relationship" to "wife", "kinks" to "hotwife")).any { "fuck your wife" in it })
        assertEquals(setOf("girlfriend"), HerPhone.relations("Mia", mia("relationship" to "fiancée")))
        assertEquals(emptyList(), texts(situation(fields = arrayOf("relationship" to "ex-wife"))).filter { "boyfriend" in it })
    }

    /** what the user wrote about them, or crude things, are not in her words; more than one piece of clothing */
    @Test
    fun oddValues() {
        fun debts(what: String, spicy: Boolean = true) = texts(situation(SceneStory(debts = listOf(Debt(what, 40.0, dueWhen = DueWhen(1000)), Debt(what, 40.0))), spicy = spicy))
        assertTrue(debts("car repair.").any { "$40 for car repair. It's" in it }, debts("car repair.").toString())
        assertEquals(emptyList(), debts("what she owes Mike").filter { "she owes" in it })
        assertEquals(emptyList(), debts("Jake's loan").filter { "Jake's" in it })
        assertEquals(emptyList(), debts("slutty dress", spicy = false).filter { "slutty" in it })
        val boss = texts(situation(SceneStory(payments = listOf(Payment("her boss", 300.0, "")))))
        assertEquals(emptyList(), boss.filter { "her boss" in it.lowercase() })
        assertTrue(boss.any { "$300" in it })
        fun soon(time: String) = texts(situation(SceneStory(timeline = listOf(Plan(time, "party at Tom's")))))
        assertTrue("Still on for Friday? You know what I mean. Party at Tom's." in soon("On friday"), soon("On friday").toString())
        assertTrue("I keep thinking about tonight. Party at Tom's. Are you nervous too?" in soon("Tonight"))
        val clothes = texts(situation(SceneStory(heat = 5, wearing = mapOf("Mia" to listOf(Clothing("stockings"), Clothing("panties", on = false))))))
        assertTrue(clothes.any { "my stockings" in it.lowercase() } && clothes.any { "my panties" in it.lowercase() })
        assertEquals(emptyList(), clothes.filter { Regex("(stockings|panties)\\b.*\\bit\\b").containsMatchIn(it) })
        // a pet name with the name in it
        val pets = texts(situation(SceneStory(), "pet_names" to "my {me}"))
        assertTrue(pets.any { "my Jake" in it } && pets.none { '{' in it })
    }

    /** where spicy is off her emoji are clean too */
    @Test
    fun cleanEmoji() {
        fun text(style: String, line: String = "It was so hard today.") = HerTexting.apply(mia("texting" to style), line, Locale.US, spicy = false)
        assertEquals("It was so hard today.", text("with 💦 and 🍆"))
        assertEquals("It was so hard today. 😏", text("with 😏 and 🍆"))
        assertEquals("It was so hard today.", text("with lots of emojis"))
        assertEquals("Miss 🥺 you", text("with lots of emojis", "Miss you"))
    }

    /** "will" and "hope" are not Will and Hope */
    @Test
    fun namesThatAreWords() {
        fun soon(text: String, me: String, vararg partners: String) = texts(situation(SceneStory(timeline = listOf(Plan("Friday", text))), scene = Scene("Rent", me, partners.toList(), id = "s")))
        assertTrue(soon("the party will be loud", "Will", "Mia").any { "The party will be loud" in it })
        assertEquals(emptyList(), soon("party with Will", "Will", "Mia").filter { "with Will" in it })
        assertTrue(soon("a day full of hope", "Jake", "Hope").any { "full of hope" in it.lowercase() })
        assertEquals(emptyList(), soon("dinner with Hope", "Jake", "Hope").filter { "with Hope" in it })
        // other names in any case
        assertEquals(emptyList(), soon("dinner with dana", "Jake", "Dana").filter { "dana" in it })
    }
}
