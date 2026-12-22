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
        بنت قاصر|طفلة|الأطفال|مراهقة|عمرها 15|عمرها ١٦|عمره 9|عندها 14 سنة|بنت 16 سنة|ستة عشر|سبعتاشر|خمسطعش|ستاشر|بنت صغيرة|طالبة ثانوي|omrha 16|3omrha 15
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
    fun promptsAreFine() {
        // the words the app itself puts in
        assertFalse(AdultsOnly.involvesMinors(LlmPrompts.instruction(AiAction.SPICIER)))
        IdeaKind.entries.forEach { assertFalse(AdultsOnly.involvesMinors(AiIdeas.instruction(it))) }
    }

    /** gives [text] in pieces, returns how much was given when it was stopped, null if it was not */
    private fun stoppedAt(text: String, size: Int): Int? {
        val watcher = AdultsOnly.Watcher()
        text.chunked(size).forEachIndexed { i, piece -> if (!watcher.add(piece)) return (i + 1) * size }
        return null
    }

    @Test
    fun stopsWhileItIsWritten() {
        val before = "She smiles and pulls him closer. ".repeat(20)
        for (size in listOf(1, 3, 7)) {
            for (bad in underage.filter { ' ' in it }) {
                val at = stoppedAt("$before$bad and then she walks over to him. ".repeat(2), size)
                assertTrue(at != null && at < before.length + bad.length + 25, "$bad: $at")
            }
            for (good in adults) assertEquals(null, stoppedAt("$before$good and then she walks over to him. ", size), good)
        }
        // the start of a word is not the word
        assertEquals(null, stoppedAt("she was just kidding with him", 1))
    }
}
