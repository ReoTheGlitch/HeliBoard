// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** text of the card editor that can't be saved: it is still there when the editor is made again, but in no file */
@RunWith(RobolectricTestRunner::class)
class CardStateTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val dir = File(context.filesDir, "writing")

    @Before fun noCards() { Cards.load(context).forEach { Cards.remove(context, it.id) } }
    @After fun noPin() = WritingLock.removePin(context.prefs())

    private fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private val Activity.texts get() = views(window.decorView).filterIsInstance<EditText>()
    private fun Activity.tap(id: Int) = views(window.decorView).filterIsInstance<TextView>().last { it !is EditText && it.text.toString() == getString(id) }.performClick()
    private fun open(kind: CardKind, id: String? = null) = Robolectric.buildActivity(CardEditActivity::class.java,
        Intent(context, CardEditActivity::class.java).putExtra(CardEditActivity.EXTRA_KIND, kind.name).putExtra(CardEditActivity.EXTRA_ID, id)).setup()
    private fun again(old: ActivityController<CardEditActivity>): ActivityController<CardEditActivity> {
        val state = Bundle()
        old.pause().stop().saveInstanceState(state).destroy()
        return Robolectric.buildActivity(CardEditActivity::class.java, old.get().intent).create(state).start().restoreInstanceState(state).resume().visible()
    }
    private fun inFiles(text: String) = dir.walk().filter { it.isFile }.any { text in it.readText() }

    /** Android closes the app when an intent is larger than about 1 MB: the text is in a file then */
    @Suppress("DEPRECATION")
    @Test fun aVeryLongCardIsShared() {
        val card = Card(kind = CardKind.SNIPPET, title = "Long", text = "word ".repeat(100_000))
        Cards.save(context, card)
        val editor = open(CardKind.SNIPPET, card.id).get()
        editor.tap(R.string.writing_card_share)
        val send = shadowOf(context as android.app.Application).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(null, send.getStringExtra(Intent.EXTRA_TEXT)?.length)
        assertNotNull(send.clipData)
    }

    @Test fun refusedTextStays() {
        val card = Card(kind = CardKind.CHARACTER, title = "Mia", text = "x", fields = mapOf("name" to "Mia", "age" to "23", "gender" to "Female", "notes" to "old"))
        Cards.save(context, card)
        var editor = open(CardKind.CHARACTER, card.id)
        fun notes() = editor.get().texts.single { it.text.contains("sixteen") }
        editor.get().texts.single { it.text.toString() == "old" }.setText("Mia is sixteen years old, a long text")
        val shown = editor.get().texts.map { it.text.toString() }
        repeat(2) { editor = again(editor) }
        assertEquals(shown, editor.get().texts.map { it.text.toString() })
        assertFalse(inFiles("sixteen"))
        assertEquals("old", Cards.get(context, card.id)!!.fields["notes"])
        // still refused by the button, and saved when it is about adults
        editor.get().tap(R.string.writing_save)
        assertFalse(editor.get().isFinishing || inFiles("sixteen"))
        notes().setText("Mia is sixty years old, a long text")
        editor.get().tap(R.string.writing_save)
        assertTrue(editor.get().isFinishing)
        assertEquals("Mia is sixty years old, a long text", Cards.get(context, card.id)!!.fields["notes"])
    }

    @Test fun tagsAreCheckedToo() {
        val card = Card(kind = CardKind.CHARACTER, title = "Mia", text = "x", fields = mapOf("name" to "Mia", "age" to "23", "gender" to "Female"), tags = listOf("old tag"))
        Cards.save(context, card)
        val editor = open(CardKind.CHARACTER, card.id)
        val tags = editor.get().texts.single { it.text.toString() == "old tag" }
        tags.setText("16 years old")
        editor.get().tap(R.string.writing_save)
        assertFalse(editor.get().isFinishing || inFiles("16 years old"))
        tags.setText("60 years old")
        val name = editor.get().texts.first { it.text.toString() == "Mia" }
        name.setText("Mia 16")
        editor.get().tap(R.string.writing_save)
        assertFalse(editor.get().isFinishing || inFiles("Mia 16"))
        name.setText("Mia")
        editor.get().tap(R.string.writing_save)
        assertEquals(listOf("60 years old"), Cards.get(context, card.id)!!.tags)
    }

    @Test fun newCardWithAnAgeThatIsNone() {
        var editor = open(CardKind.CHARACTER)
        editor.get().texts[0].setText("Lea")
        val age = editor.get().texts.indexOfFirst { it.hint == "18+" }
        editor.get().texts[age].setText("16")
        editor = again(editor)
        assertEquals(listOf("Lea", "16"), listOf(0, age).map { editor.get().texts[it].text.toString() })
        // the card is an adult, as before
        assertEquals("18", Cards.load(context).single().fields["age"])
        editor.get().texts[age].setText("30")
        editor.get().tap(R.string.writing_save)
        assertEquals("30", Cards.load(context).single().fields["age"])
    }

    @Test fun refusedTextStaysAfterThePin() {
        val bible = open(CardKind.BIBLE)
        bible.get().texts[0].setText("she is 16")
        WritingLock.setPin(context.prefs(), "1234")
        WritingLock.lock(context.prefs())
        shadowOf(RuntimeEnvironment.getApplication()).clearNextStartedActivities()
        again(bible)
        val lock = assertNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
        @Suppress("DEPRECATION") val next = lock.getParcelableExtra<Intent>("next")!!
        WritingLock.unlock(context.prefs(), "1234")
        val opened = Robolectric.buildActivity(CardEditActivity::class.java, next).setup()
        assertTrue(opened.get().texts.any { it.text.toString() == "she is 16" })
        assertFalse(inFiles("she is 16"))
    }

    @Test fun savedCardIsReadFromItsFile() {
        val card = Card(kind = CardKind.SNIPPET, title = "Rules", text = "one")
        Cards.save(context, card)
        val editor = open(CardKind.SNIPPET, card.id)
        editor.get().texts.single { it.text.toString() == "one" }.setText("two")
        val state = Bundle()
        editor.pause().stop().saveInstanceState(state).destroy()
        Cards.save(context, Cards.get(context, card.id)!!.copy(text = "changed elsewhere"))
        val back = Robolectric.buildActivity(CardEditActivity::class.java, editor.get().intent).create(state).start().restoreInstanceState(state).resume().visible()
        assertTrue(back.get().texts.any { it.text.toString() == "changed elsewhere" })
    }

    @Suppress("DEPRECATION")
    @Test fun goingBackAsks() {
        val editor = open(CardKind.BIBLE)
        editor.get().texts[0].setText("she is 16")
        editor.get().onBackPressed()
        assertFalse(editor.get().isFinishing)
        ShadowAlertDialog.getLatestAlertDialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(editor.get().isFinishing)
        assertEquals(emptyList(), Cards.load(context))
    }
}
