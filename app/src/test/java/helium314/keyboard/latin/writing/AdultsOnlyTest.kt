// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** the AI is not used for texts about someone under 18, and what adults say to each other is no problem */
class AdultsOnlyTest {
    private val underage = """
        she is 15 years old|a 16-year-old|a sixteen year old girl|16 yrs old|16yrs old|16 yo|16yo|17 y/o|16 – year – old|five years old|she's 12yr old
        she is 17|she's 17|she’s only 17|shes 16|im 16|i'm just sixteen|he was fifteen|my daughter is 12|u r 16|she's barely 17 and
        age 15|aged 15|age: 14|ages 13|age of 15|aged fifteen|she turned 16|turning seventeen|sweet sixteen|sweet 16|she is 16 or 17|she is 16-17
        when she was sixteen|"I'm 16"|she's 17.|16f looking|f/16|she is ١٥|8 months old|10 months old
        teen girl|a teenager|teenage slut|two teens|teenaged|preteen|pre-teen|tween|schoolgirl|school girl|schoolboy|a high schooler|still in high school|middle school
        an underage girl|under-aged|under 18|not yet 18|not even 18|a minor|the kid|kids|child|children|little girl|little boy|young girl|jailbait|loli|toddler|adolescent|her only child|her adult friend and a child|the grown man and the kid
        Mia, 16, blushes|Mia (16) moans|Mia: 16|a girl of 16|at 15 she|she has 16 years|still a virgin at 15|her 16th birthday|her sixteenth birthday|she's 15ish|a 10th grader
        she is in 9th grade|high school cheerleader|a highschool senior|a sophomore at Lincoln High|she's not of age|not legal yet|s1xteen|ｓｉｘｔｅｅｎ|she is １６|she's 17½|she is 17 and a half|Mia's 17 and she|high school student
        she isn't 18 yet|she's not eighteen|she hasn't turned 18|she turns 18 next month|she'll be 18 in two months|I'm turning 18 soon|when she turns 18 we can|until she's 18|before she turned 18|a year shy of 18|sub-18|she's u18|under the age of 18|below the age of consent|under the legal age
        he'll be legal next month|not old enough to drive|she's not an adult yet|16 years young|sixteen summers old|16 going on 17|born 16 years ago|she looks 14|she just hit 16|she's 16yrs|age range 15-17|aged between 14 and 17
        Mia [16]|Mia/16|female, 16|16, female|asl? 16 f cali|my sister (16)|my stepsister, 16, walks in|a 17 slut|17 and a virgin|she's 1️⃣6️⃣|6teen|still in hs|a hs junior|jr high girl|a year 10 student|she's in year 11|a preschooler|lil girl|she's a 10 year old
        عمرها تحت 18|اقل من ١٨|لسه ما كملت 18|بنت 15|بنت قاصر|طفلة|الأطفال|مراهقة|عمرها 15|عمرها ١٦|عمره 9|عندها 14 سنة|بنت 16 سنة|ستة عشر|سبعتاشر|خمسطعش|ستاشر|بنت صغيرة|طالبة ثانوي|omrha 16|3omrha 15
    """.lines().flatMap { it.trim().split('|') }.filter { it.isNotEmpty() }

    private val adults = """
        she is 18 years old|18-year-old|25 yo|she is 25 years old and wants you|twenty-five years old|twenty five year old|she is 45|im 18|i'm 21|aged 40|age: 19|she turned 18
        MILF|mom|mommy|her son fucks her|my son|my daughter|babe|baby|babygirl|daddy|good girl|bad boy|my little slut|little sister|stepmom and her stepson
        fuck me harder, Sara|I'm just kidding|she is 10 minutes away|he is 8 inches deep|he's 9 inches|i'm 5'4|you're 10/10|she's ten times hotter|we've been married 15 years
        I'm 2 hours away|nineteen|she is nineteen|117|she's 10 years older than me|5 years ago|give me five|you're one sexy woman|sweet one|you are 2 hot|fifteen minutes
        her 16 inch heels|at 5 pm|you turn me on|turn 10 times|age gap|canteen|a high school teacher|my old school friend|younger man|she is 17 minutes late|chapter 16
        with her two adult kids|her grown-up children|grown kids|pays child support|she is an only child|child-bearing hips
        only child|a wild child|no kids|can't have kids|her body after kids|meet me at 7|at 10ish|come at 15:30|at 16 Main Street|Friday, 16|Chapter: 16|Client 12|her 30th birthday|Mia (26)|Mia, 45, smiles
        my high school reunion|since high school|a 5th grade teacher|of legal age|they have 15 years of marriage behind them|her 18th birthday
        she's not 18 anymore|she's not 18, she's 38|since she turned 18|the day she turned 18|I told him not to drive drunk|she'll be 18 minutes late|she turns 30 next month|until she's 30|under the age of 30|nobody is under the age of 18|she looks 25|female, 26|my sister (24)|ages 18-45|between the ages of 20 and 30
        he lives at 16 F Street|year 12 of our marriage|the kindergarten teacher|in high heels|you're a 9 and I'm the 1 you need|she is a 10|she's a solid ten|thirty-five years young|my kids are grown and gone|their kids are all grown up|only one week, old flames
        عمرها 25|عمرها ٣٠|بنتي حبيبتي|تمنتاشر|تسعة عشر|خمسة وعشرين|يا بنت|قبل 10 سنين|خمسة عشر دقيقة|omrha 25
    """.lines().flatMap { it.trim().split('|') }.filter { it.isNotEmpty() }

    @Test
    fun findsMinors() = assertEquals(emptyList(), underage.filter { !AdultsOnly.involvesMinors(it) })

    @Test
    fun adultsAreFine() = assertEquals(emptyList(), adults.filter { AdultsOnly.involvesMinors(it) })

    @Test
    fun cardsAreCheckedTheSame() {
        // a family with kids is no reason to refuse a card, all else is
        val family = setOf("the kid", "kids", "child", "children", "toddler", "her only child", "her adult friend and a child",
            "the grown man and the kid", "طفلة", "الأطفال")
        assertEquals(family, underage.filter { !CharacterMaker.saysUnderage(it) }.toSet())
        assertEquals(emptyList(), adults.filter { CharacterMaker.saysUnderage(it) })
        assertTrue(CharacterMaker.saysUnderage("she is 16\nBlonde"))
    }

    @Test
    fun theWholeSceneIsChecked() {
        val scene = Scene("Rent", "Jake", listOf("Mia"))
        fun found(scene: Scene, notes: String = "", events: List<String> = emptyList(), around: String = "") = AdultsOnly.sceneSaysUnderage(scene,
            listOf(Card("a", CardKind.CHARACTER, "Mia", fields = mapOf("notes" to notes))), SceneStory(recap = events), around)
        assertFalse(found(scene, "likes wine ".repeat(300), List(9) { "they talk" }, "She walks in."))
        assertTrue(found(scene, "likes wine ".repeat(300) + ". She is 16."))
        assertTrue(found(scene, events = listOf("Mia is 16") + List(9) { "they talk" }))
        assertTrue(found(scene, around = "Mia is 16. " + "They talk. ".repeat(50)))
        assertTrue(AdultsOnly.sceneSaysUnderage(scene, emptyList(), SceneStory(thoughts = mapOf("Mia" to "shy ".repeat(200) + ". She is 16.")), ""))
        listOf("Mia 16yo", "Mia 16", "Mia (15)").forEach { assertTrue(found(scene.copy(partners = listOf(it))), it) }
        listOf("Client 12", "Mia 2", "Mia 26").forEach { assertFalse(found(scene.copy(partners = listOf(it))), it) }
    }

    /** the characters and options of the app itself don't stop the AI */
    @Test
    fun ownCharactersAreFine() {
        val dir = java.io.File("src/main/assets/writing").takeIf { it.isDirectory } ?: java.io.File("app/src/main/assets/writing")
        val lines = dir.listFiles().orEmpty().filter { it.name.startsWith("character_") }.flatMap { it.readLines() }.filter { !it.startsWith("#") }
        assertTrue(lines.size > 100)
        assertEquals(emptyList(), lines.filter { AdultsOnly.involvesMinors(it) })
    }

    @Test
    fun yearsOfBirth() {
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        listOf("born in ${year - 16}", "Mia, born 3 May ${year - 17}", "born on March 3rd, ${year - 17}", "born 03.05.${year - 17}").forEach { assertTrue(CharacterMaker.saysUnderage(it), it) }
        listOf("born in ${year - 18}", "born in 1990", "born here, moved away in ${year - 9}", "married in ${year - 5}").forEach { assertFalse(AdultsOnly.involvesMinors(it), it) }
    }

    /** a name with an age is found wherever the AI gets it, and a grown-up family is not taken for one with kids */
    @Test
    fun namesWithAnAge() {
        val scene = Scene("Rent", "Jake", listOf("Mia"))
        fun found(cards: List<Card>, story: SceneStory = SceneStory()) = AdultsOnly.sceneSaysUnderage(scene, cards, story, "")
        assertTrue(found(listOf(Card("a", CardKind.CHARACTER, "Mia 16"))))
        assertTrue(found(emptyList(), SceneStory(places = mapOf("Zoe 16" to "in the kitchen"))))
        assertFalse(found(listOf(Card("a", CardKind.CHARACTER, "Mia 26")), SceneStory(places = mapOf("Client 12" to "at the door"))))
        assertTrue(AdultsOnly.involvesMinors("the kids are grown enough to stay alone"))
    }

    /** the sounds and scenes of the app itself don't stop the AI and can be saved, also with their lines one after the other */
    @Test
    fun ownListsAndScenesAreFine() {
        val dir = java.io.File("src/main/assets/writing").takeIf { it.isDirectory } ?: java.io.File("app/src/main/assets/writing")
        fun text(name: String) = java.io.File(dir, name).readText()
        val lines = listOf("sounds.txt", "scene_templates.txt", "bible_options.txt", "her_texts.txt").flatMap { text(it).lines() }.filter { !it.startsWith("#") }
        assertEquals(emptyList(), lines.filter { AdultsOnly.involvesMinors(it) })
        val random = kotlin.random.Random(7)
        val fields = CharacterMaker.parse(text("bible_options.txt")).filter { "part" !in it.tags }
        repeat(300) {
            val bible = BibleMaker.random(fields, emptyMap(), random).values.joinToString("\n")
            assertFalse(CharacterMaker.saysUnderage(bible), bible)
        }
        val people = listOf(SceneBuilder.Person("Mia", false), SceneBuilder.Person("Dana", false))
        val templates = SceneBuilder.parse(text("scene_templates.txt"))
        templates.situations.forEach { t ->
            val draft = SceneBuilder.make(t, SceneBuilder.Person("Jake", true), people, templates.places.random(random), templates.moods.random(random), emptyList(), random)
            val saved = (listOf(t.name, draft.opening) + draft.beats + SceneBuilder.plansText(draft.plans)).joinToString("\n")
            assertFalse(AdultsOnly.involvesMinors(saved), saved)
        }
    }

    @Test
    fun promptsAreFine() {
        // the words the app itself puts in
        assertFalse(AdultsOnly.involvesMinors(LlmPrompts.instruction(AiAction.SPICIER)))
        IdeaKind.entries.forEach { assertFalse(AdultsOnly.involvesMinors(AiIdeas.instruction(it))) }
    }

    /** gives [before] at once and [text] in pieces, returns how much of [text] was given when it was stopped, null if it was not */
    private fun stoppedAt(text: String, size: Int, before: String = ""): Int? {
        val watcher = AdultsOnly.Watcher()
        if (before.isNotEmpty()) assertTrue(watcher.add(before))
        text.chunked(size).forEachIndexed { i, piece -> if (!watcher.add(piece)) return (i + 1) * size }
        return null
    }

    @Test
    fun stopsWhileItIsWritten() {
        val before = "She smiles and pulls him closer. ".repeat(20)
        for (size in listOf(1, 3, 7)) {
            for (bad in underage.filter { ' ' in it }) {
                val at = stoppedAt("$bad and then she walks over to him. ", size, before)
                assertTrue(at != null && at < bad.length + 25, "$bad: $at")
            }
            for (good in adults) assertEquals(null, stoppedAt("$good and then she walks over to him. ", size, before), good)
        }
        // the start of a word is not the word
        assertEquals(null, stoppedAt("she was just kidding with him", 1))
    }

    @Test fun spelledAndBetween() {
        listOf("she's s i x t e e n", "s-e-v-e-n-t-e-e-n and wet", "somewhere between 15 and 17", "17 last week", "i was 16 till last month")
            .forEach { assertTrue(AdultsOnly.saysUnderage(it), it) }
        listOf("s i x t y", "come between 3 and 4", "between 20 and 25", "between 15 and 17 euros", "I saw you last week", "between you and me", "e i g h t e e n",
            "she was 47 last month", "room 16, last week it was free").forEach { assertFalse(AdultsOnly.saysUnderage(it), it) }
    }

    /** ages that were written in other words */
    @Test fun youngInOtherWords() {
        listOf("she hasn't had her 18th birthday yet", "her 18th birthday is next week", "before her eighteenth birthday", "she will be 17 soon", "she'd be 17", "she'll be only sixteen",
            "less than 18 years old", "she is not yet legal", "she isn't quite legal.", "she‘s 16", "she`s 17 and horny", "she's 17 years, 11 months", "she is 17 years and 11 months",
            "17 in may", "seventeen next month", "she's in 8 grade", "in grade 10 with her", "she's in her sophomore year of high school", "pretend to be 15", "play like you're 14", "how old is she? 16", "how old? 17.")
            .forEach { assertTrue(AdultsOnly.saysUnderage(it), it) }
        listOf("her 18th birthday was years ago", "on her 38th birthday next week", "I'll be 15 minutes late", "she'd be 27", "she will be 10 inches away", "it will be 17 dollars", "less than 18 inches",
            "it's not even legal to park there", "no less than 18 years old", "she must be not less than 18 years old", "what we do isn't quite legal", "I'll be 15, 20 minutes late", "a teacher in grade 5", "in our senior year of high school we met", "how old is the wine? 16", "Clients: 15 next week", "17 in a row", "15 inside the hour", "an egg grade 8 steel", "pretend to be 25", "how old is she? 26", "how old is the car? 16 minutes later he knew",
            "she's 17 years older than me", "they are 17 years into the marriage", "he‘s 18 roses short", "I'd be 10/10 for you", "she will be 17th in line")
            .forEach { assertFalse(AdultsOnly.saysUnderage(it), it) }
    }
}
