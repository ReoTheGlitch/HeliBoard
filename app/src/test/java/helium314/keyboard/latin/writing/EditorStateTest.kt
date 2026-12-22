// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** going back in the editors of the story and the scene builder, and what is there after they were made again */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class EditorStateTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    /** the preferences stay for the next tests */
    @After fun noPin() = WritingLock.removePin(context.prefs())

    private fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private val Activity.views get() = views(window.decorView)
    private val Activity.texts get() = views.filterIsInstance<EditText>()
    /** all that is shown, and which chips are marked */
    private val Activity.shown get() = views.filterIsInstance<TextView>().map { "${it.text} ${it.isSelected}" }
    private fun Activity.tap(label: String) = views.filterIsInstance<TextView>().last { it !is EditText && it.text.toString() == label }.performClick()
    @Suppress("DEPRECATION") private fun Activity.back() { onBackPressed(); shadowOf(Looper.getMainLooper()).idle() }
    private fun discard() {
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private inline fun <reified T : Activity> again(old: ActivityController<T>, intent: Intent? = null): ActivityController<T> {
        val state = Bundle()
        old.pause().stop().saveInstanceState(state).destroy()
        return Robolectric.buildActivity(T::class.java, intent ?: old.get().intent).create(state).start().restoreInstanceState(state).resume().visible()
    }

    private fun edit(kind: StoryEditActivity.Kind, index: Int = -1, person: String? = null) = Robolectric.buildActivity(StoryEditActivity::class.java,
        Intent(context, StoryEditActivity::class.java).putExtra(StoryEditActivity.EXTRA_SCENE, "s").putExtra(StoryEditActivity.EXTRA_KIND, kind.name)
            .putExtra(StoryEditActivity.EXTRA_INDEX, index).putExtra(StoryEditActivity.EXTRA_PERSON, person)).setup()
    private val story get() = Story.loadAll(context)["s"]!!

    @Test fun builderComesBack() {
        Scenes.save(context, Scenes.State(listOf(Scene("Old", "Jake", listOf("Mia"))), 0, 0))
        var builder = Robolectric.buildActivity(SceneBuildActivity::class.java).setup()
        builder.get().apply {
            texts[1].setText("Linda, Marcus")
            tap("♀ Marcus: woman")
            tap("teasing")
            tap("Her bull comes over")
            tap("in the kitchen")
        }
        // a preview that was not changed is not another one
        var shown = builder.get().shown
        builder = again(builder)
        assertEquals(shown, builder.get().shown)
        assertTrue(builder.get().texts[5].text.isNotEmpty())
        // it still follows what is chosen
        builder.get().tap("on the couch")
        assertTrue(shown != builder.get().shown)
        builder.get().texts[5].setText("she is 16")
        builder.get().texts[4].setText("Mine")
        shown = builder.get().shown
        builder = again(builder)
        assertEquals(shown, builder.get().shown)
        // and is not changed any more when the user changed it
        builder.get().tap("in the kitchen")
        assertEquals("she is 16", builder.get().texts[5].text.toString())
        // the age is still checked
        builder.get().tap("Save")
        assertFalse(builder.get().isFinishing)
        assertEquals(1, Scenes.load(context).scenes.size)
        builder.get().texts[5].setText("she is 36")
        builder.get().tap("Save")
        assertTrue(builder.get().isFinishing)
        assertEquals("Mine" to listOf("Linda", "Marcus"), Scenes.load(context).scene!!.let { it.name to it.partners })
        assertEquals("she is 36", Story.of(context, Scenes.load(context).scene).recap[0])
    }

    @Test fun builderAsksBeforeLeaving() {
        val untouched = Robolectric.buildActivity(SceneBuildActivity::class.java).setup().get()
        untouched.back()
        assertTrue(untouched.isFinishing)
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        val builder = Robolectric.buildActivity(SceneBuildActivity::class.java).setup().get()
        builder.texts[1].setText("Linda")
        builder.back()
        assertFalse(builder.isFinishing)
        discard()
        assertTrue(builder.isFinishing)
        assertTrue(Scenes.load(context).scenes.isEmpty())
    }

    @Test fun builderComesBackAfterThePin() {
        val builder = Robolectric.buildActivity(SceneBuildActivity::class.java).setup()
        builder.get().texts[1].setText("Linda")
        builder.get().texts[5].setText("typed")
        WritingLock.setPin(context.prefs(), "1234")
        WritingLock.lock(context.prefs())
        val state = Bundle()
        builder.pause().stop().saveInstanceState(state).destroy()
        val locked = Robolectric.buildActivity(SceneBuildActivity::class.java).create(state).get()
        assertTrue(locked.isFinishing)
        val lock = Robolectric.buildActivity(WritingLockActivity::class.java, shadowOf(locked).nextStartedActivity).setup().get()
        lock.texts[0].setText("1234")
        lock.tap("OK")
        val next = assertNotNull(shadowOf(lock).nextStartedActivity)
        val back = Robolectric.buildActivity(SceneBuildActivity::class.java, next).setup().get()
        assertEquals(listOf("Linda", "typed"), listOf(1, 5).map { back.texts[it].text.toString() })
    }

    @Test fun howToWriteToHer() {
        var editor = Robolectric.buildActivity(PartnerEditActivity::class.java).setup()
        editor.get().apply { texts[0].setText("Mia"); tap("Short"); tap("Dirty"); tap("Long") }
        editor = again(editor)
        val chips = editor.get().views.filterIsInstance<TextView>().filter { it.isSelected }.map { it.text.toString() }
        assertEquals(listOf("Long", "Dirty"), chips)
        editor.get().finish()
        editor.pause()
        assertEquals(setOf(WriteStyle.LONG, WriteStyle.DIRTY), Partners.load(context).single { it.name == "Mia" }.style)
    }

    @Test fun herThoughts() {
        val shy = edit(StoryEditActivity.Kind.THOUGHT, person = "Mia")
        shy.get().apply { texts[0].setText("acts shy") }
        again(shy).get().apply { assertEquals("acts shy", texts[0].text.toString()); back(); assertTrue(isFinishing) }
        assertEquals(mapOf("Mia" to "acts shy"), story.thoughts)
        // everyone is an adult: it is not saved
        edit(StoryEditActivity.Kind.THOUGHT, person = "Mia").get().apply { texts[0].setText("she is 16"); back(); assertFalse(isFinishing) }
        assertEquals(mapOf("Mia" to "acts shy"), story.thoughts)
        edit(StoryEditActivity.Kind.THOUGHT, person = "Mia").get().apply { texts[0].setText(""); back(); assertTrue(isFinishing) }
        assertEquals(emptyMap(), story.thoughts)
    }

    @Test fun backInTheStory() {
        Story.update(context, "s") { SceneStory(places = mapOf("Mia" to "in bed"), recap = listOf("one")) }
        // an emptied place is gone
        edit(StoryEditActivity.Kind.PLACE, person = "Mia").get().apply { texts[0].setText(""); back(); assertTrue(isFinishing) }
        assertEquals(emptyMap(), story.places)
        edit(StoryEditActivity.Kind.EVENT, 0).get().apply { texts[0].setText("two"); back(); assertTrue(isFinishing) }
        assertEquals(listOf("two"), story.recap)
        // a payment without an amount can't be saved: it stays open, or is dropped
        val payment = edit(StoryEditActivity.Kind.PAYMENT)
        payment.get().texts[0].setText("Tom")
        payment.get().back()
        assertFalse(payment.get().isFinishing)
        payment.get().texts[1].setText("20")
        payment.get().back()
        assertTrue(payment.get().isFinishing)
        payment.pause()
        assertEquals(listOf("Tom" to 20.0), story.payments.map { it.who to it.amount })
        val dropped = edit(StoryEditActivity.Kind.PAYMENT)
        dropped.get().texts[0].setText("Bob")
        dropped.get().back()
        discard()
        assertTrue(dropped.get().isFinishing)
        dropped.pause()
        assertEquals(1, story.payments.size)
    }

    @Test fun storyEditorFindsItsItemAgain() {
        Story.update(context, "s") { SceneStory(recap = listOf("one", "two", "three"), debts = listOf(Debt("rent", 5.0))) }
        // nothing typed: nothing is written
        var editor = edit(StoryEditActivity.Kind.EVENT, 1)
        Story.update(context, "s") { it.copy(recap = listOf("two", "three")) }
        editor = again(editor)
        assertEquals("two", editor.get().texts[0].text.toString())
        editor.get().back()
        editor.pause()
        assertEquals(listOf("two", "three"), story.recap)
        // changed: her own item, not the one in its place
        editor = edit(StoryEditActivity.Kind.EVENT, 1)
        editor.get().texts[0].setText("3!")
        Story.update(context, "s") { it.copy(recap = listOf("zero", "two", "three")) }
        editor = again(editor)
        editor.get().tap("Save")
        assertEquals(listOf("zero", "two", "3!"), story.recap)
        // the item was removed: it is a new one, nothing is replaced
        editor = edit(StoryEditActivity.Kind.EVENT, 0)
        editor.get().texts[0].setText("first")
        Story.update(context, "s") { it.copy(recap = listOf("two", "3!")) }
        editor = again(editor)
        editor.get().tap("Save")
        assertEquals(listOf("two", "3!", "first"), story.recap)
        // who knows a secret, also when there are other people now
        Scenes.save(context, Scenes.State(listOf(Scene("S", "Jake", listOf("Mia"), "s")), 0, 0))
        editor = edit(StoryEditActivity.Kind.SECRET)
        editor.get().texts[0].setText("they kissed")
        editor.get().views.filterIsInstance<CheckBox>().first { it.text.toString() == "Mia" }.isChecked = true
        Scenes.save(context, Scenes.State(listOf(Scene("S", "Jake", listOf("Zoe", "Mia"), "s")), 0, 0))
        editor = again(editor)
        editor.get().tap("Save")
        assertEquals(listOf(Secret("they kissed", listOf("Mia"))), story.secrets)
        // check boxes too
        editor = edit(StoryEditActivity.Kind.DEBT, 0)
        editor.get().views.filterIsInstance<CheckBox>()[0].isChecked = true
        editor = again(editor)
        editor.get().tap("Save")
        assertTrue(story.debts[0].paid)
    }

    /** the panel can be open in the editor: what was paid or happened there is still the same thing */
    @Test fun doneBehindTheEditor() {
        Story.update(context, "s") { SceneStory(payments = listOf(Payment("Tom", 300.0, "")), debts = listOf(Debt("rent", 800.0), Debt("phone", 50.0)),
            timeline = listOf(Plan("", "dad back"), Plan("", "client rings"))) }
        val rent = edit(StoryEditActivity.Kind.DEBT, 0)
        rent.get().texts[2].setText("Friday")
        Story.update(context, "s") { Ledger.payFromCash(it, 0) }
        rent.get().tap("Save")
        assertEquals(listOf(Debt("rent", 800.0, "Friday", part = 300.0), Debt("phone", 50.0)), story.debts)
        val phone = edit(StoryEditActivity.Kind.DEBT, 1)
        phone.get().texts[2].setText("Monday")
        Story.update(context, "s") { Ledger.withPaid(it, 1, true) }
        phone.get().tap("Save")
        assertEquals(Debt("phone", 50.0, "Monday", paid = true), story.debts[1])
        val dad = edit(StoryEditActivity.Kind.PLAN, 0)
        dad.get().texts[1].setText("dad comes home")
        Story.update(context, "s") { Consequences.happened(it, 0) }
        dad.get().tap("Save")
        assertEquals(listOf(Plan("", "dad comes home", done = true), Plan("", "client rings")), story.timeline)
        // and it can be removed
        val client = edit(StoryEditActivity.Kind.PLAN, 1)
        Story.update(context, "s") { Consequences.happened(it, 1) }
        client.get().tap("Delete")
        discard()
        assertEquals(1, story.timeline.size)
        // the box is still for changing it
        val again = edit(StoryEditActivity.Kind.PLAN, 0)
        again.get().views.filterIsInstance<CheckBox>()[0].isChecked = false
        again.get().tap("Save")
        assertFalse(story.timeline[0].done)
    }

    @Test fun clientEditor() {
        Story.update(context, "s") { SceneStory(clients = listOf(Client("Mike", "it slow", "sex", 120.0)), payments = listOf(Payment("Mike", 100.0, "sex", "Fri"))) }
        var editor = edit(StoryEditActivity.Kind.CLIENT, 0)
        assertTrue(editor.get().shown.any { it.startsWith("Paid $100 so far, 1 × · Fri") })
        editor.get().texts[0].setText("Mick")
        editor.get().texts[3].setText("")
        editor = again(editor)
        editor.get().tap("Save")
        assertEquals(listOf(Client("Mick", "it slow", "sex")), story.clients)
        assertEquals("Mick", story.payments[0].who)
        // not the same name twice, and only adults
        val new = edit(StoryEditActivity.Kind.CLIENT).get()
        new.texts[0].setText("mick")
        new.tap("Save")
        assertFalse(new.isFinishing)
        new.texts[0].setText("Bob")
        new.texts[4].setText("he is 16")
        new.tap("Save")
        assertFalse(new.isFinishing)
        new.texts[4].setText("he is 46")
        new.tap("Save")
        assertTrue(new.isFinishing)
        assertEquals(listOf("Mick", "Bob"), story.clients.map { it.name })
        // a payment starts with who pays
        assertEquals("Bob", edit(StoryEditActivity.Kind.PAYMENT, person = "Bob").get().texts[0].text.toString())
    }

    @Test fun whenItComesDue() {
        Story.update(context, "s") { SceneStory(timeline = listOf(Plan("Friday", "dad back"))) }
        // only when it comes was changed
        var editor = edit(StoryEditActivity.Kind.PLAN, 0)
        editor.get().tap("in 1 hour")
        editor = again(editor)
        editor.get().back()
        val due = assertNotNull(story.timeline[0].dueWhen)
        assertTrue(due.at - System.currentTimeMillis() in 1..3_600_000L)
        assertEquals(Plan("Friday", "dad back", dueWhen = due), story.timeline[0])
        // an event while the editor is open brings it closer: still the same plan
        Story.update(context, "s") { it.copy(timeline = listOf(it.timeline[0].copy(dueWhen = DueWhen(events = 3)))) }
        editor = edit(StoryEditActivity.Kind.PLAN, 0)
        editor.get().texts[1].setText("dad comes home")
        Story.update(context, "s") { it.copy(recap = it.recap + "x") }
        editor = again(editor)
        editor.get().tap("Save")
        assertEquals(listOf(Plan("Friday", "dad comes home", dueWhen = DueWhen(events = 2))), story.timeline)
        // and not by itself any more
        editor = edit(StoryEditActivity.Kind.PLAN, 0)
        editor.get().tap("no")
        editor = again(editor)
        editor.get().tap("Save")
        assertNull(story.timeline[0].dueWhen)
        editor = edit(StoryEditActivity.Kind.DEBT)
        editor.get().texts[1].setText("800")
        editor.get().tap("after events…")
        shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(2)
        editor.get().tap("Save")
        assertEquals(3, story.debts[0].dueWhen!!.events)
    }
}
