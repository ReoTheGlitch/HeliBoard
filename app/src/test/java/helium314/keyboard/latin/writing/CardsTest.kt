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

    @Test
    fun maker() {
        val intent = Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_KIND, CardKind.CHARACTER.name)
        val controller = Robolectric.buildActivity(CardEditActivity::class.java, intent).setup()
        val activity = controller.get()
        val root = activity.window.decorView
        val edits = root.all().filterIsInstance<EditText>()
        edits[0].setText("Mia")
        fun tap(text: String) = assertNotNull(root.all().firstOrNull { it is TextView && it !is EditText && it.text.toString() == text },
            "no $text").performClick()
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
        fun tap(text: String) = assertNotNull(root.all().firstOrNull { it is TextView && it !is EditText && it.text.toString() == text },
            "no $text").performClick()
        val edits = root.all().filterIsInstance<EditText>()
        edits[0].setText("Night out")
        edits[1].setText("A club in Miami")
        edits[5].setText("Jake")
        tap("smut")
        tap("Mia")
        tap("Sara")
        tap("Use the names for the sounds")
        assertEquals(Scene("Night out", "Jake", listOf("Mia", "Sara")), Scenes.load(context).scene)
        tap("Save")
        val bible = Cards.load(context).single { it.kind == CardKind.BIBLE }
        assertEquals("Story: Night out\nSetting and world: A club in Miami\nGenre and tone: smut\nYour character: Jake\n\n" +
            "Characters:\nMia — Female, 23\n\nSara — Female, 26", Cards.pasteText(bible, Cards.load(context)))
    }

    private fun View.all(): List<View> = if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).all() } else listOf(this)

    private fun screenshot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
