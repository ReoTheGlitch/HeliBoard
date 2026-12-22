// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardsTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val mia = mapOf(
        "name" to "Mia", "gender" to "Female", "age" to "23", "body" to "hourglass figure", "thighs" to "thick thighs",
        "ass" to "big ass", "chest" to "round soft tits", "hair" to "long blond hair", "skin" to "snow white skin",
        "eyes" to "sky blue eyes", "pussy" to "tight as hell pussy", "personality" to "bratty, flirty", "likes" to "being praised, riding",
    )

    @Test
    fun formats() {
        val fields = CharacterMaker.fields(context)
        assertEquals(
            "Mia — Female, 23, long blond hair, sky blue eyes, snow white skin, hourglass figure, round soft tits, big ass, thick thighs, " +
                "tight as hell pussy\nPersonality: bratty, flirty\nTurn-ons: being praised, riding",
            CharacterMaker.render(mia, fields, CharacterMaker.Format.LIST)
        )
        assertEquals(
            "Mia is a 23-year-old woman with long blond hair, sky blue eyes, snow white skin, an hourglass figure, round soft tits, " +
                "a big ass, thick thighs and a tight as hell pussy. She is bratty and flirty. She likes being praised and riding.",
            CharacterMaker.render(mia, fields, CharacterMaker.Format.PROSE)
        )
        val wpp = CharacterMaker.render(mia, fields, CharacterMaker.Format.WPP)
        assertTrue(wpp.startsWith("[character(\"Mia\")\n{\nGender(\"Female\")\nAge(\"23\")\n"), wpp)
        assertTrue(wpp.contains("Personality(\"bratty\" + \"flirty\")"), wpp)
        assertTrue(wpp.endsWith("}]"), wpp)
        assertTrue(CharacterMaker.render(mia, fields, CharacterMaker.Format.PLIST)
            .startsWith("[Mia: female, 23, long blond hair, sky blue eyes"))
        // a man has no tits field, but a cock field
        val jake = mapOf("name" to "Jake", "gender" to "Male", "chest" to "big tits", "cock" to "thick cock", "body" to "muscular body")
        assertEquals("Jake — Male, muscular body, thick cock", CharacterMaker.render(jake, fields, CharacterMaker.Format.LIST))
        assertEquals("Jake is a man with a muscular body and a thick cock.", CharacterMaker.render(jake, fields, CharacterMaker.Format.PROSE))
    }

    @Test
    fun splitLooks() {
        val fields = CharacterMaker.fields(context)
        val sara = mapOf("name" to "Sara", "gender" to "Female", "age" to "31", "hair_colour" to "copper", "hair_length" to "long",
            "hair" to "wavy, in a ponytail", "eyes" to "green", "eye_shape" to "almond-shaped", "skin" to "pale, freckled",
            "height" to "petite (5'2\" / 157 cm)", "weight" to "slim", "chest" to "perky, C-cup", "ass" to "round",
            "nails" to "long red", "lips" to "full", "face_shape" to "heart-shaped", "makeup" to "winged eyeliner")
        assertEquals("Sara is a 31-year-old woman with long wavy copper hair in a ponytail, almond-shaped green eyes, pale freckled skin, " +
            "a heart-shaped face, full lips, winged eyeliner, long red nails, perky C-cup tits and a round ass. " +
            "She is petite (5'2\" / 157 cm) and slim.", CharacterMaker.render(sara, fields, CharacterMaker.Format.PROSE))
        assertTrue(CharacterMaker.render(sara, fields, CharacterMaker.Format.LIST)
            .startsWith("Sara — Female, 31, long wavy copper hair in a ponytail, almond-shaped green eyes, pale freckled skin"))
        val marc = mapOf("name" to "Marc", "gender" to "Male", "cock_length" to "8\" (20 cm)", "girth" to "thick", "cock" to "veiny",
            "cut" to "uncut", "beard" to "light stubble")
        assertEquals("Marc is a man with a thick veiny uncut 8\" (20 cm) cock and light stubble.",
            CharacterMaker.render(marc, fields, CharacterMaker.Format.PROSE))
        assertEquals("Marc is a man with an 8\" (20 cm) cock bigger than yours.",
            CharacterMaker.render(mapOf("name" to "Marc", "gender" to "Male", "cock_length" to "8\" (20 cm), bigger than yours"), fields,
                CharacterMaker.Format.PROSE))
    }

    @Test
    fun genders() {
        val fields = CharacterMaker.fields(context)
        assertEquals(listOf("Female", "Male"), CharacterMaker.options(fields.first { it.key == "gender" }, null))
        fun shownOptions(gender: String?) = fields.filter { CharacterMaker.shows(it, gender) }
            .flatMap { f -> CharacterMaker.options(f, gender).map { f.key to it } }.toSet()
        val all = fields.flatMap { f -> f.options.map { f.key to it.text } }.toSet()
        val female = fields.flatMap { f -> f.options.filter { f.gender == "female" || it.gender == "female" }.map { f.key to it.text } }.toSet()
        val male = fields.flatMap { f -> f.options.filter { f.gender == "male" || it.gender == "male" }.map { f.key to it.text } }.toSet()
        assertTrue(female.isNotEmpty() && male.isNotEmpty())
        // a man sees nothing female-only, a woman nothing male-only, no gender sees all
        assertEquals(all - female, shownOptions("Male"))
        assertEquals(all - male, shownOptions("Female"))
        assertEquals(all, shownOptions(""))
        assertTrue(fields.none { f -> f.gender == "female" && CharacterMaker.shows(f, "Male") })
        assertTrue(fields.none { f -> f.gender == "male" && CharacterMaker.shows(f, "Female") })
        // old cards with other genders still render
        assertTrue(CharacterMaker.render(mapOf("name" to "Kim", "gender" to "Futa", "cock" to "thick cock", "chest" to "big tits"), fields,
            CharacterMaker.Format.PROSE).startsWith("Kim is a futa with big tits"))
        // a man is into women only, a woman can be into men, women or both
        assertEquals(listOf("women"), CharacterMaker.options(fields.first { it.key == "into" }, "Male"))
        assertEquals(listOf("men", "women", "both men and women"), CharacterMaker.options(fields.first { it.key == "into" }, "Female"))
        // relatives are said as adults
        assertEquals("Ana is a 19-year-old woman. She is into men. She is your adult daughter and neighbor.", CharacterMaker.render(
            mapOf("name" to "Ana", "gender" to "Female", "age" to "19", "into" to "men", "relationship" to "daughter, neighbor"), fields,
            CharacterMaker.Format.PROSE))
        // kinks: no option in two groups, nothing man with man
        val kinks = fields.filter { "kink" in it.tags }.flatMap { f -> f.options.map { it.text.lowercase() } }
        assertTrue(kinks.size > 150, "${kinks.size}")
        assertEquals(kinks.distinct(), kinks)
        val manToMan = Regex("gay|\\bm/m\\b|with men|other guys|sucking him|his cock in your")
        assertTrue(fields.flatMap { f -> f.options.map { it.text } }.none { manToMan.containsMatchIn(it.lowercase()) })
        // no option twice in a field, no commas
        fields.forEach { f ->
            assertEquals(f.options.map { it.text.lowercase() }.distinct().size, f.options.size, "twice in ${f.key}")
            assertTrue(f.options.none { ',' in it.text }, f.key)
        }
    }

    @Test
    fun adultsOnly() {
        assertNull(CharacterMaker.adultAge("17"))
        assertNull(CharacterMaker.adultAge("twelve"))
        assertEquals(18, CharacterMaker.adultAge("18"))
        // an age under 18 is never in the text
        val text = CharacterMaker.render(mia + ("age" to "16"), CharacterMaker.fields(context), CharacterMaker.Format.LIST)
        assertTrue(!text.contains("16"), text)
    }

    @Test
    fun store() {
        val mia = Card(kind = CardKind.CHARACTER, title = "Mia", text = "Mia — Female, 23")
        val lexi = Card(kind = CardKind.CHARACTER, title = "Lexi", text = "Lexi — Female, 25")
        val bible = Card(kind = CardKind.BIBLE, title = "Night out", text = "Story: Night out", cast = listOf(mia.id, lexi.id))
        listOf(mia, lexi, bible).forEach { Cards.save(context, it) }
        assertEquals(listOf("Mia", "Lexi", "Night out"), Cards.load(context).map { it.title })
        Cards.save(context, mia.copy(title = "Mia Rose"))
        assertEquals("Mia Rose", Cards.get(context, mia.id)?.title)
        assertEquals("Story: Night out\n\nCharacters:\nMia — Female, 23\n\nLexi — Female, 25", Cards.pasteText(bible, Cards.load(context)))
        Cards.remove(context, lexi.id)
        assertEquals("Story: Night out\n\nCharacters:\nMia — Female, 23", Cards.pasteText(bible, Cards.load(context)))
    }

    /** the chip [text]; folded sections and long option lists are opened to find it */
    private fun View.option(text: String): View? {
        fun find(matches: (String) -> Boolean) = all().firstOrNull { it is TextView && it !is EditText && matches(it.text.toString()) }
        while (true) {
            find { it == text }?.let { return it }
            (find { it.startsWith("▸") } ?: find { it.startsWith("⋯") && it.endsWith("more") } ?: return null).performClick()
        }
    }

    @Test
    fun maker() {
        val intent = Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_KIND, CardKind.CHARACTER.name)
        val controller = Robolectric.buildActivity(CardEditActivity::class.java, intent).setup()
        val activity = controller.get()
        val root = activity.window.decorView
        val edits = root.all().filterIsInstance<EditText>()
        edits[0].setText("Mia")
        fun tap(text: String) = assertNotNull(root.option(text), "no $text").performClick()
        tap("Female")
        tap("hourglass figure")
        tap("thick thighs")
        tap("tight as hell pussy")
        tap("bratty")
        val age = edits[2]
        age.setText("17")
        tap("Save")
        assertTrue(Cards.load(context).isEmpty(), "no card with a younger character")
        age.setText("23")
        shadowOf(Looper.getMainLooper()).idle()
        screenshot(root, "card-maker")
        tap("Save")
        val card = Cards.load(context).single()
        assertEquals("Mia", card.title)
        assertEquals("Mia — Female, 23, hourglass figure, thick thighs, tight as hell pussy\nPersonality: bratty", card.text)
        // fields are kept for editing again
        val again = Robolectric.buildActivity(CardEditActivity::class.java,
            Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_ID, card.id)).setup().get()
        assertEquals("23", again.window.decorView.all().filterIsInstance<EditText>()[2].text.toString())
    }

    @Test
    fun bible() {
        val mia = Card(kind = CardKind.CHARACTER, title = "Mia", text = "Mia — Female, 23")
        val sara = Card(kind = CardKind.CHARACTER, title = "Sara", text = "Sara — Female, 26")
        Cards.save(context, mia)
        Cards.save(context, sara)
        val activity = Robolectric.buildActivity(CardEditActivity::class.java,
            Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_KIND, CardKind.BIBLE.name)).setup().get()
        val root = activity.window.decorView
        fun tap(text: String) = assertNotNull(root.option(text), "no $text").performClick()
        root.edit("Title").setText("Night out")
        root.edit("Setting and world").setText("A club in Miami")
        root.edit("Your character").setText("Jake")
        tap("smut")
        tap("Mia")
        tap("Sara")
        tap("Use the names for the sounds")
        assertEquals(Scene("Night out", "Jake", listOf("Mia", "Sara")), Scenes.load(context).scene)
        tap("Save")
        val bible = Cards.load(context).single { it.kind == CardKind.BIBLE }
        assertEquals("Story: Night out\nYour character: Jake\nSetting and world: A club in Miami\nGenre and tone: smut\n\n" +
            "Characters:\nMia — Female, 23\n\nSara — Female, 26", Cards.pasteText(bible, Cards.load(context)))
        // a preset fills the fields, an old bible still loads
        val again = Robolectric.buildActivity(CardEditActivity::class.java,
            Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_ID, bible.id)).setup().get().window.decorView
        assertEquals("A club in Miami", again.edit("Setting and world").text.toString())
        assertNotNull(again.all().firstOrNull { it is TextView && it.text.toString() == "Broke single mom" }).performClick()
        assertEquals("mom and adult son", again.edit("Relationships").text.toString())
        assertTrue(again.edit("Rules and limits").text.contains("all characters are adults"))
    }

    @Test
    fun parts() {
        val fields = BibleMaker.fields(context)
        val partFields = BibleMaker.partFields(context)
        assertEquals("part_kind", partFields.first().key)
        assertTrue(fields.none { it.key == "status" })
        val bible = Card(kind = CardKind.BIBLE, title = "Rent", text = BibleMaker.render("Rent", mapOf("premise" to "rent is due"), fields))
        fun part(title: String, order: Int, status: String): Card {
            val values = mapOf(BibleMaker.PART_KIND to "Chapter", "status" to status, BibleMaker.PARENT to bible.id, BibleMaker.ORDER to "$order")
            return Card(kind = CardKind.BIBLE, title = title, text = BibleMaker.renderPart(title, values, partFields), fields = values)
        }
        listOf(bible, part("Two", 1, "ongoing"), part("One", 0, "ongoing"), part("Old", 2, "done")).forEach { Cards.save(context, it) }
        val all = Cards.load(context)
        assertEquals(listOf("One", "Two", "Old"), BibleMaker.parts(bible, all).map { it.title })
        assertEquals("Story: Rent\nPremise: rent is due\n\nChapters and subplots:\nChapter: One\nStatus: ongoing\n\n" +
            "Chapter: Two\nStatus: ongoing", Cards.pasteText(bible, all))
        // a part alone pastes only itself
        val two = all.first { it.title == "Two" }
        assertEquals("Chapter: Two\nStatus: ongoing", Cards.pasteText(two, all))
    }

    @Test
    fun randomAndStarters() {
        val fields = CharacterMaker.fields(context)
        repeat(30) { seed ->
            val values = CharacterMaker.randomCharacter(fields, emptyMap(), Random(seed))
            val age = assertNotNull(CharacterMaker.adultAge(values["age"]))
            assertTrue(age in 18..50)
            assertEquals("Female", values["gender"])
            val male = fields.flatMap { f -> f.options.filter { f.gender == "male" || it.gender == "male" }.map { f.key to it.text } }.toSet()
            values.forEach { (key, value) -> value.split(", ").forEach { assertTrue((key to it) !in male, "$key: $it") } }
            assertTrue(values.keys.none { it == "limits" })
        }
        val man = CharacterMaker.randomCharacter(fields, mapOf("gender" to "Male", "age" to "30"), Random(1))
        assertEquals("30", man["age"])
        assertEquals("women", man["into"])
        // the relatives and the roles of the other gender
        fun options(key: String, gender: String) = CharacterMaker.options(fields.first { it.key == key }, gender)
        assertTrue("twin sister" in options("relationship", "Female") && "twin sister" !in options("relationship", "Male"))
        assertTrue("bull" in options("archetype", "Male") && "bull" !in options("archetype", "Female"))
        CharacterMaker.roster(context).filter { it.values["gender"] == "Male" }.forEach { assertTrue("her" !in it.values["living"].orEmpty().split(' '), it.name) }
        // presets and the roster are adults and use the fields of the maker
        val keys = fields.map { it.key }.toSet() + "name"
        val presets = CharacterMaker.presets(context)
        val roster = CharacterMaker.roster(context)
        assertTrue(presets.size >= 11 && roster.size >= 12)
        (presets + roster).forEach { p ->
            assertTrue(p.values.keys.all { it in keys }, "${p.name}: ${p.values.keys - keys}")
            assertNotNull(CharacterMaker.adultAge(p.values["age"]), p.name)
            assertTrue(p.values["gender"] in setOf("Female", "Male"), p.name)
        }
        roster.forEach { assertTrue(it.values.size >= 10 && !it.values["name"].isNullOrEmpty(), it.name) }
        val bibleKeys = (BibleMaker.fields(context) + BibleMaker.partFields(context)).map { it.key }.toSet()
        BibleMaker.presets(context).forEach { p -> assertTrue(p.values.keys.all { it in bibleKeys }, p.name) }
        assertTrue(BibleMaker.random(BibleMaker.fields(context), emptyMap(), Random(2))["rules"]!!.contains("all characters are adults"))
    }

    @Test
    fun rosterAdds() {
        val activity = Robolectric.buildActivity(CardEditActivity::class.java,
            Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_KIND, CardKind.CHARACTER.name)).setup().get()
        val root = activity.window.decorView
        // a starter fills the fields, the dice fill only the empty ones
        assertNotNull(root.all().firstOrNull { it is TextView && it.text.toString() == "Bull (male)" }).performClick()
        assertEquals("Male", root.edit("Gender").text.toString())
        assertNotNull(root.all().firstOrNull { it is TextView && it.text.toString().startsWith("🎲 Random") }).performClick()
        assertEquals("34", root.edit("Age (18 or older)").text.toString())
        assertEquals("women", root.edit("Into").text.toString())
        assertTrue(root.all().none { it is TextView && it !is EditText && it.text.toString() == "hourglass figure" }, "no female options for him")
        shadowOf(Looper.getMainLooper()).idle()
        screenshot(root, "card-maker-bull")
    }

    private fun View.edit(label: String): EditText {
        val labelView = assertNotNull(all().firstOrNull { it is TextView && it !is EditText && it.text.toString() == label }, "no $label")
        val parent = labelView.parent as ViewGroup
        return parent.getChildAt(parent.indexOfChild(labelView) + 1) as EditText
    }

    private fun View.all(): List<View> = if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).all() } else listOf(this)

    private fun screenshot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
