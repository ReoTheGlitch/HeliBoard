// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.utils.prefs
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

/** the story tab in the panel: it shows the story of the scene and changes it with taps */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoryPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java).also { StorySections.reset(it) } // the settings are kept between tests
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun storyTab() {
        val scene = Scene("Rent", "Jake", listOf("Mia"))
        Scenes.save(latinIME, Scenes.State(listOf(scene), 0, 0))
        Story.change(latinIME) {
            SceneStory(recap = listOf("she let him in"), wearing = mapOf("Mia" to listOf(Clothing("robe"))),
                debts = listOf(Debt("rent", 800.0, "Friday")), timeline = listOf(Plan("Sunday", "dad back")))
        }
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val field = EditText(activity)
        activity.setContentView(FrameLayout(activity).apply {
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
            addView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 200 })
        })
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        val panel = inputView.findViewById<WritingToolsView>(helium314.keyboard.latin.R.id.writing_tools_view)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); idle() }

        tap("Story")
        // heat: + raises the scene, the partner follows it
        tap("+")
        assertEquals(1, Story.of(latinIME, Scenes.load(latinIME).scene).heat)
        tap("🐢 Slow burn")
        assertEquals(true, Story.of(latinIME, Scenes.load(latinIME).scene).slowBurn)
        tap("Sounds")
        tap("🐢 slow burn: more from 🔥🔥 · show all")
        tap("🐢 slow burn off for now · back on")
        assertNotNull(panel.findText("🐢 slow burn: more from 🔥🔥 · show all"))
        tap("Story")
        // a tap takes the robe off
        tap("▸ PEOPLE AND CLOTHES   2 people")
        tap("robe")
        assertEquals(false, Story.of(latinIME, Scenes.load(latinIME).scene).wearing["Mia"]!![0].on)
        assertNotNull(panel.findText("✕ robe"))
        // her thoughts are there, and not in the recap (below)
        Story.change(latinIME) { it.copy(thoughts = mapOf("Mia" to "wants him badly")) }
        panel.showTab(WritingToolsView.Tab.STORY)
        tap("💭 wants him badly")
        assertEquals("THOUGHT", shadowOf(latinIME.application).nextStartedActivity.getStringExtra(StoryEditActivity.EXTRA_KIND))
        // the rent is paid, dad is back
        tap("▸ MONEY   owed $800 · Friday")
        tap("⏰ rent $800 · Friday")
        assertEquals(true, Story.of(latinIME, Scenes.load(latinIME).scene).debts[0].paid)
        tap("▸ COMING UP   Sunday · dad back")
        tap("🕘 Sunday · dad back")
        assertEquals(true, Story.of(latinIME, Scenes.load(latinIME).scene).timeline[0].done)
        assertNotNull(panel.findText("Earned $0 · in hand $0 · owed $0"))
        // the rent comes back, and is worked off
        tap("↻ rent again")
        tap("🧾 Example prices")
        assertNotNull(panel.findText("▱▱▱▱▱▱▱▱▱▱  $0 of $800 · $800 to go\n≈ 2 × all night or 3 × with a girlfriend or 4 × anal"), panel.allText().toString())
        tap("💵 all night · $500")
        tap("💸 Pay rent: $500")
        assertNotNull(panel.findText("Earned $500 · in hand $0 · owed $300"))
        tap("📋 Paste recap")
        assertEquals("So far: she let him in. Mia: robe off.", field.text.toString().trim())
    }

    @Test
    fun turnsInAGroup() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Party", "Jake", listOf("Mia", "Dana"))), 0, 0))
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(inputView)
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        val panel = inputView.findViewById<WritingToolsView>(helium314.keyboard.latin.R.id.writing_tools_view)
        panel.showTab(WritingToolsView.Tab.STORY)
        assertNotNull(panel.findText("Dana · not yet")).performClick()
        idle()
        assertNotNull(panel.findText("Dana · now"))
        assertEquals(1, Scenes.load(latinIME).focus)
        assertNotNull(panel.findText("🎲 Next")).performClick()
        idle()
        assertEquals(listOf("Dana", "Mia"), Story.of(latinIME, Scenes.load(latinIME).scene).turns)
        assertEquals(0, Scenes.load(latinIME).focus)
    }

    @Test
    fun whatIfAndBack() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"))), 0, 0))
        Story.change(latinIME) { SceneStory(recap = listOf("she let him in")) }
        val panel = openPanel()
        panel.showTab(WritingToolsView.Tab.STORY)
        assertNotNull(panel.findText("🔀 What if?")).performClick()
        idle()
        assertNotNull(panel.findText("👥 Rent (what if) ▾"))
        assertNotNull(panel.findText("she let him in"))
        assertNotNull(panel.findText("↩ Rent")).performClick()
        idle()
        assertNotNull(panel.findText("👥 Rent ▾"))
        assertEquals(null, panel.findText("↩ Rent"))
        assertNotNull(panel.findText("🌳 Story paths")).performClick()
        val opened = shadowOf(org.robolectric.RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(DiaryActivity::class.java.name, opened.component?.className)
        assertEquals(true, opened.getBooleanExtra(DiaryActivity.EXTRA_PATHS, false))
    }

    @Test
    fun chapters() {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"))), 0, 0))
        Story.change(latinIME) { SceneStory(recap = listOf("she let him in", "they kissed")) }
        val panel = openPanel()
        val field = EditText(latinIME)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }
        panel.showTab(WritingToolsView.Tab.STORY)
        fun settle() = repeat(3) { idle(); Diary.executor.submit {}.get(); idle() }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); settle() }
        tap("📖 Save chapter")
        val info = Diary.list(latinIME).single()
        val opened = shadowOf(org.robolectric.RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(ChapterEditActivity::class.java.name, opened.component?.className)
        assertEquals(info.id, opened.getStringExtra(ChapterEditActivity.EXTRA_ID))
        tap("📚 Diary")
        tap("📖 Chapter 1 · " + chapterDate(info.date))
        assertNotNull(panel.findText("she let him in\nthey kissed"))
        tap("Insert")
        assertEquals("she let him in\nthey kissed", field.text.toString().trim())
        tap("← Back")
        tap("← Back")
        assertNotNull(panel.findText("📖 Save chapter"))
        // locked while it loads: nothing is shown
        panel.findText("📚 Diary")!!.performClick()
        WritingLock.panic(latinIME.prefs())
        panel.showTab(WritingToolsView.Tab.STORY)
        settle()
        assertEquals(null, panel.findText("RENT"))
        assertEquals(null, panel.findText("🔍 All chapters"))
        latinIME.prefs().edit().remove(WritingLock.PREF_PANIC).commit()
    }

    private fun openPanel(): WritingToolsView {
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(inputView)
        idle()
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        return inputView.findViewById(helium314.keyboard.latin.R.id.writing_tools_view)
    }

    private fun openStory(story: SceneStory): WritingToolsView {
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Rent", "Jake", listOf("Mia"))), 0, 0))
        Story.change(latinIME) { story }
        listOf("timeline", "people", "secrets", "money", "dice").forEach { StorySections.setFolded(latinIME, it, false) }
        return openPanel()
            .apply { showTab(WritingToolsView.Tab.STORY); idle() }
    }
    private fun View.scrollTo(label: String) {
        val view = findText(label)!!
        view.requestRectangleOnScreen(android.graphics.Rect(0, 0, view.width, view.height * 4), true)
        idle()
    }
    private val story get() = Story.of(latinIME, Scenes.load(latinIME).scene)
    private fun View.tap(label: String) { assertNotNull(findText(label), "no $label in ${allText()}").performClick(); idle() }

    @Test
    fun clients() {
        val panel = openStory(SceneStory(clients = listOf(Client("Mike", service = "all night", amount = 500.0)),
            payments = listOf(Payment("Tom", 40.0, "pics", "Fri 21:00"))))
        panel.tap("👤 Mike · $500")
        panel.scrollTo("↩ Undo +$500")
        screenshot(panel, "clients")
        assertEquals(listOf("Tom" to 40.0, "Mike" to 500.0), story.payments.map { it.who to it.amount })
        assertNotNull(panel.findText("👤 Mike · $500 · ${story.payments[1].time}"))
        panel.tap("↩ Undo +$500")
        assertEquals(listOf("Tom"), story.payments.map { it.who })
        assertEquals(null, panel.findText("↩ Undo +$500"))
        // who paid before
        panel.tap("+ Tom as client")
        assertEquals(Client("Tom", service = "pics", amount = 40.0), story.clients[1])
        assertNotNull(panel.findText("👤 Tom · $40 · Fri 21:00"))
        assertEquals(null, panel.findText("+ Tom as client"))
    }

    @Test
    fun clientRequests() {
        val panel = openStory(SceneStory())
        panel.tap("📩 Request")
        assertNotNull(story.request)
        assertEquals(null, panel.findText("📩 Request"))
        // one that is agreed for later
        Story.change(latinIME) { it.copy(request = ClientRequest(Client("Mike", notes = "a shy accountant"), "Mia", "have dinner with me", "dinner date", 150.0, 200.0, "Friday")) }
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        assertNotNull(panel.findText("📩 Mike, a shy accountant · dinner date · Friday · $150\n“have dinner with me”"), panel.allText())
        assertNotNull(panel.findText("💰 Haggle"))
        panel.scrollTo("✗ No")
        screenshot(panel, "request")
        panel.tap("✓ Yes · Friday · $150")
        assertEquals(listOf(Plan("Friday", "Mike: dinner date, $150")), story.timeline)
        assertEquals(emptyList(), story.payments)
        panel.tap("+ Mike as client")
        assertEquals(Client("Mike", service = "dinner date", amount = 150.0, notes = "a shy accountant"), story.clients.single())
        assertEquals(null, panel.findText("+ Mike as client"))
        panel.tap("↩ Undo 🕘 Friday")
        assertEquals(emptyList(), story.timeline)
        panel.tap("✗ No")
        assertEquals(null, story.request)
        panel.scrollTo("↩ Undo ✗ No")
        screenshot(panel, "request-no")
        panel.tap("↩ Undo ✗ No")
        // he pays at once, he is offered only once
        Story.change(latinIME) { it.copy(clients = emptyList(), request = it.request!!.copy(plan = "", said = "okay, {price}")) }
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        panel.tap("✓ Yes · $150")
        assertEquals("Mike" to 150.0, story.payments.single().let { it.who to it.amount })
        assertEquals(2, panel.allText().split("+ Mike as client").size)
        panel.tap("↩ Undo +$150")
        assertEquals(emptyList(), story.payments)
        // haggle till he has said his last word or is gone
        repeat(4) { panel.findText("💰 Haggle")?.performClick(); idle() }
        assertEquals(null, panel.findText("💰 Haggle"))
        story.request?.let { assertEquals(ClientRequests.ROUNDS, it.rounds) } ?: assertNotNull(panel.findText("📩 Request"))
        // explicit ones are not shown where spicy is off
        Story.change(latinIME) { it.copy(request = ClientRequest(Client("Mike"), "Mia", "suck my cock", "blowjob", 60.0, 90.0, heat = 3)) }
        panel.spicyAllowed = { false }
        panel.showTab(WritingToolsView.Tab.STORY)
        assertEquals(1, panel.allText().split("suck my cock").size)
    }

    private fun View.findStart(text: String): TextView? {
        if (this is TextView && this.text.startsWith(text) && isShown) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findStart(text)?.let { return it }
        return null
    }

    @Test
    fun dice() {
        val panel = openStory(SceneStory())
        val field = EditText(latinIME)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }
        panel.tap("Jake → Mia ⇄")
        panel.tap("🎲 Truth")
        val truth = assertNotNull(panel.findStart("Truth for Jake: ")).text.toString()
        panel.tap(truth)
        assertEquals(truth, field.text.toString().trim())
        panel.tap("Mia → Jake ⇄")
        assertEquals(null, panel.findStart("Truth for"))
        panel.tap("🎲 Dare")
        assertNotNull(panel.findStart("Dare for Mia: "))
        panel.tap("🎲 What next")
        panel.tap("+ It happens")
        val event = story.recap.single()
        panel.scrollTo("🎲 Dare")
        screenshot(panel, "dice")
        assertEquals(null, panel.findText("+ Plan"))
        panel.tap("↩ Undo event")
        assertEquals(emptyList(), story.recap)
        panel.tap("+ Plan")
        assertEquals(listOf(Plan("", event)), story.timeline)
        panel.tap("↩ Undo plan")
        assertEquals(emptyList(), story.timeline)
        panel.tap("🎲")
        assertNotNull(panel.findText("+ It happens"))
    }

    /** no scene yet, only men, and a narrow dark screen */
    @Test
    @Config(qualifiers = "w320dp-h600dp-night-xhdpi")
    fun requestAndDiceOnASmallScreen() {
        listOf("money", "dice").forEach { StorySections.setFolded(latinIME, it, false) }
        val panel = openPanel()
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        panel.tap("the man → the woman ⇄")
        panel.tap("🎲 What next")
        panel.tap("+ Plan")
        assertEquals(1, story.timeline.size)
        assertNotNull(panel.findText("↩ Undo plan"))
        Story.change(latinIME) { it.copy(request = ClientRequest(Client("Mike", notes = "a politician under a wrong name"), "",
            "my mother thinks I have a girlfriend. can you be her for one lunch?", "fake girlfriend", 150.0, 200.0, "Sunday")) }
        panel.showTab(WritingToolsView.Tab.STORY)
        idle()
        panel.scrollTo("🎲 Dare")
        screenshot(panel, "dice-small")
        panel.scrollTo("✗ No")
        screenshot(panel, "request-small")
        fun bounds(view: View, check: (View) -> Unit) { check(view); if (view is ViewGroup) for (i in 0 until view.childCount) bounds(view.getChildAt(i), check) }
        bounds(panel) { if (it is WritingToolsView.FlowLayout) for (i in 0 until it.childCount) assertEquals(true, it.getChildAt(i).right <= it.width) }
        // two men don't ask each other
        Cards.save(latinIME, Card(kind = CardKind.CHARACTER, title = "Bob", fields = mapOf("name" to "Bob", "gender" to "Male")))
        Scenes.save(latinIME, Scenes.State(listOf(Scene("Men", "Jake", listOf("Bob"))), 0, 0))
        panel.showTab(WritingToolsView.Tab.STORY)
        assertEquals(null, panel.findText("🎲 Dare"))
        assertEquals(null, panel.findText("📩 Request"))
    }

    @Test
    fun consequences() {
        val panel = openStory(SceneStory(timeline = listOf(Plan("Friday", "dad comes home", dueWhen = DueWhen(1000)), Plan("", "client rings", dueWhen = DueWhen(events = 1))),
            debts = listOf(Debt("rent", 800.0, "Friday", dueWhen = DueWhen(1000)), Debt("phone", 40.0, dueWhen = DueWhen(events = 2)))))
        assertNotNull(panel.findText("⏰ Story"))
        assertNotNull(panel.findText("⏰ now: dad comes home"))
        assertNotNull(panel.findText("⏰ now: rent $800"))
        assertNotNull(panel.findText("🕘 client rings · ⏳ after 1 more event"))
        screenshot(panel, "consequences")
        panel.tap("✓ It happened")
        assertEquals(listOf("dad comes home"), story.recap)
        assertEquals(true, story.timeline[0].done)
        // that was an event, the next one comes
        assertNotNull(panel.findText("⏰ now: client rings"))
        panel.tap("Later: after 3 events")
        assertEquals(null, panel.findText("⏰ now: client rings"))
        panel.tap("✗ Not paid")
        assertEquals("rent $800 was not paid", story.recap.last())
        assertEquals(840.0, Ledger.owed(story))
        assertNotNull(panel.findText("⏰ now: phone $40"))
        panel.tap("✓ Paid off")
        assertEquals(true, story.debts[1].paid)
        assertNotNull(panel.findText("Story"))
        // paid ones that come again don't come at once
        panel.tap("↻ phone again")
        assertEquals(null, panel.findText("⏰ now: phone $40"))
    }

    private fun screenshot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun View.findText(text: String): View? {
        if (this is TextView && this.text.toString() == text && isShown) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findText(text)?.let { return it }
        return null
    }

    private fun View.allText(): String = if (this is TextView) "[$text]"
        else if (this is ViewGroup) (0 until childCount).joinToString("") { getChildAt(it).allText() } else ""
}
