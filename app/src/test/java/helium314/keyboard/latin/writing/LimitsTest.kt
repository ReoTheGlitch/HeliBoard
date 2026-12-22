// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class LimitsTest {
    private fun found(text: String, limits: String = "", vararg no: String) = Limits.find(text,
        listOf(Partner(name = "Mia", limits = limits, kinks = no.associate { it.lowercase() to KinkAnswer.NO }))).map { it.label }

    private fun check(limits: String, label: String, hits: String, fine: String) {
        hits.split('|').forEach { assertEquals(listOf(label), found(it, limits), it) }
        fine.split('|').forEach { assertEquals(emptyList(), found(it, limits), it) }
    }

    @Test fun findsWhatIsMeant() {
        check("no anal", "no anal", "want some anal tonight?|I'm gonna fuck your tight ass|let me cum in your ass|Anal",
            "no anal, promise|we don't have to do anal|I won't fuck your ass|anal is off limits I know|I love your ass|analysis|get your ass over here|sit on her ass|cum on your ass|no anal")
        check("no choking", "no choking", "I choke you|choking her gently|my hand around your throat|don't stop, choke me|No, I want to choke you",
            "never choking you|he's choking on his drink|kissing your neck|artichoke|I got choked up")
        check("no \"daddy\"", "no \"daddy\"", "call me daddy", "your dad is here")
        check("no breeding", "no breeding", "I want to breed you|gonna knock you up", "that bread is good|good breeze")
        check("no rough sex", "no rough sex", "fuck you rough|pounding you", "I had a rough day|rough idea")
        check("no facials", "no facials", "cum all over your pretty face", "nice facial hair|smile on your face|come see my face")
        check("no bondage", "no bondage", "I tie you to the bed|tied up and waiting", "tied up at work|nice tie")
        check("no biting", "no biting", "bites your neck", "*bites her lip*|a bit later|just a bite to eat")
    }

    @Test fun textOfLimits() {
        assertEquals(listOf("no scat", "no watersports"), Limits.fromText("no scat or watersports").map { it.label })
        assertEquals(listOf("no anal", "no spitting"), Limits.fromText("Anal, spitting\nsoft only, always use a safeword, no pressure").map { it.label })
        assertEquals(listOf("no anal"), Limits.fromText("no anal unless I ask").map { it.label })
        assertEquals(listOf("no real names"), Limits.fromText("no real names").map { it.label })
        assertEquals(listOf("no choking", "no slapping"), Limits.fromText("doesn’t like being choked, no slapping").map { it.label })
    }

    @Test fun answersOfTheChecklist() {
        assertEquals(listOf("no choking"), found("let me choke you", "", "being choked"))
        assertEquals(listOf("no choking"), found("let me choke you", "no choking", "being choked"))
        assertEquals(listOf("no wax play"), found("some wax play tonight", "", "wax play"))
        assertEquals(emptyList(), found("wax on the car", "", "wax play"))
        assertEquals(listOf("no edging"), found("I'll edge you for hours", "", "edging"))
        assertEquals(emptyList(), found("I'm on the train watching the sea", "", "train", "watching"))
        // maybe and yes are no limits
        assertEquals(emptyList(), Limits.find("anal", listOf(Partner(name = "Mia", kinks = mapOf("anal" to KinkAnswer.MAYBE)))))
    }

    /** a chat without kinks, against all kinks and limits there are */
    @Test fun normalChatIsFine() {
        val context = RuntimeEnvironment.getApplication()
        val fields = CharacterMaker.fields(context)
        val all = Partner(name = "Mia", limits = fields.first { it.key == "limits" }.options.joinToString(", ") { it.text },
            kinks = Kinks.groups(context).flatMap { it.kinks }.filter { it !in setOf("kissing", "cuddling") }.associate { it.lowercase() to KinkAnswer.NO })
        val chat = """
            hey how was your day?|I'm on the train, home in 10 minutes|can you pick up some milk and bread|I had a rough night, no sleep
            what are you watching?|the dog can't stop barking|see you at the gym later|she sits down and smiles at him|he pours her a glass of wine
            I can bring the chairs|let's meet at the office|I miss you so much|good morning beautiful|I need a massage after work today
            *bites her lip* I was thinking about you|come over tonight, I'll cook|my mom is visiting this weekend|send me the address
            that was a good idea|I'm so tired of the rules at work|call me when you're free|the kids' toys are everywhere|is that a new dress?
            I ordered it on amazon|I have a surprise for you|don't ignore me|we won, can you believe it|I filled the tank|a family friend is here|it was a long drive
        """.lines().flatMap { it.trim().split('|') }.filter { it.isNotEmpty() }
        assertEquals(emptyList(), chat.flatMap { t -> Limits.find(t, listOf(all)).map { "$t: ${it.label}" } })
    }

    @Test fun whoseLimits() {
        val mia = Partner(name = "Mia", apps = listOf("chat"))
        val dana = Partner(name = "Dana", apps = listOf("chat"))
        val eve = Partner(name = "Eve", apps = listOf("other"))
        val all = listOf(mia, dana, eve)
        assertEquals(listOf(mia), Limits.partnersFor(all, "chat", "mia"))
        assertEquals(listOf(mia, dana), Limits.partnersFor(all, "chat", "Eve"))
        assertEquals(listOf(mia, dana), Limits.partnersFor(all, "chat", null))
        assertEquals(listOf(mia), Limits.partnersFor(all, "chat", "Mia Rossi"))
        assertEquals(emptyList(), Limits.partnersFor(all, "mail", "Mia"))
        assertEquals(emptyList(), Limits.partnersFor(all, null, "Mia"))
    }

    @Test fun kinksForAScene() {
        val mia = Partner(name = "Mia", limits = "no choking", kinks = mapOf("anal" to KinkAnswer.NO, "edging" to KinkAnswer.YES))
        assertEquals(listOf("edging", "praise"), Limits.allowed(listOf("anal", "edging", "choking", "praise"), listOf(mia)))
        assertEquals(listOf("anal"), Limits.allowed(listOf("anal"), emptyList()))
    }
}
