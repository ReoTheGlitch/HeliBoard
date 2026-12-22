// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.text.InputType
import android.text.format.DateFormat
import android.util.TypedValue
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import helium314.keyboard.latin.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** adds or changes one thing of the story of a scene: an event, a piece of clothing, a place, a thought, a secret, money or a client */
class StoryEditActivity : Activity() {
    enum class Kind { EVENT, CLOTHING, PLACE, SECRET, PRICE, PAYMENT, DEBT, GOAL, PLAN, CLIENT, THOUGHT }

    private lateinit var kind: Kind
    private lateinit var sceneId: String
    private var index = -1
    private var person = ""
    private lateinit var form: LinearLayout
    private val fields = mutableListOf<EditText>()
    private val checks = mutableListOf<CheckBox>()
    /** when it comes due by itself, only saved when it was [dueChanged] here */
    private var dueWhen: DueWhen? = null
    private var dueChanged = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = editorState(savedInstanceState)
        if (WritingLockActivity.guard(this, state)) return
        kind = intent.getStringExtra(EXTRA_KIND)?.let { k -> Kind.entries.firstOrNull { it.name == k } } ?: return finish()
        sceneId = intent.getStringExtra(EXTRA_SCENE) ?: return finish()
        index = intent.getIntExtra(EXTRA_INDEX, -1)
        person = intent.getStringExtra(EXTRA_PERSON).orEmpty()
        val prefill = intent.getStringExtra(EXTRA_TEXT)
        val story = Story.loadAll(this)[sceneId] ?: SceneStory()
        val scene = Scenes.load(this).scenes.firstOrNull { it.id == sceneId }
        val restore = state == null
        // the list may have changed since: the same item again, not what is in its place now
        opened = item(story)
        if (state != null) {
            val was = state.getString(STATE_OPENED)
            if (opened?.toString() != was) index = if (was == null) -1 else items.indexOfFirst { it.toString() == was }
            opened = item(story)
        }
        form = editorForm()
        dueChanged = state?.containsKey(STATE_DUE) == true
        val exists: Boolean
        when (kind) {
            Kind.EVENT -> {
                val old = story.recap.getOrNull(index)
                exists = old != null
                title(R.string.writing_story_event_title)
                field(getString(R.string.writing_story_event), old.takeIf { restore }, multiLine = true)
            }
            Kind.CLOTHING -> {
                val old = story.wearing[person]?.getOrNull(index)
                exists = old != null
                title(R.string.writing_story_clothing_title)
                field(getString(R.string.writing_story_clothing, person), old?.item.takeIf { restore })
                check(getString(R.string.writing_story_clothing_on), old?.on ?: true)
            }
            Kind.PLACE -> {
                exists = false // a place is changed, not removed
                title(R.string.writing_story_place_title)
                field(getString(R.string.writing_story_place, person), story.places[person].takeIf { restore })
            }
            Kind.SECRET -> {
                val old = story.secrets.getOrNull(index)
                exists = old != null
                title(R.string.writing_story_secret_title)
                field(getString(R.string.writing_story_secret), old?.text.takeIf { restore }, multiLine = true)
                form.addView(label(getString(R.string.writing_story_secret_known)))
                Story.people(scene, story).plus(old?.knownBy.orEmpty()).distinct().forEach { name ->
                    check(name, old?.knownBy?.contains(name) == true)
                }
            }
            Kind.PRICE -> {
                val old = story.prices.getOrNull(index)
                exists = old != null
                title(R.string.writing_story_price_title)
                field(getString(R.string.writing_story_service), old?.service.takeIf { restore })
                field(getString(R.string.writing_story_amount), old?.amount?.let { amountText(it) }.takeIf { restore }, number = true)
            }
            Kind.PAYMENT -> {
                val old = story.payments.getOrNull(index)
                exists = old != null
                title(R.string.writing_story_payment_title)
                field(getString(R.string.writing_story_who_paid), (old?.who ?: person).takeIf { restore })
                field(getString(R.string.writing_story_amount), old?.amount?.let { amountText(it) }.takeIf { restore }, number = true)
                field(getString(R.string.writing_story_for_what), (old?.what ?: prefill).takeIf { restore })
                field(getString(R.string.writing_story_when), (old?.time ?: now()).takeIf { restore })
            }
            Kind.DEBT, Kind.GOAL -> {
                val old = story.debts.getOrNull(index)
                exists = old != null
                val goal = kind == Kind.GOAL
                title(if (goal) R.string.writing_story_goal_title else R.string.writing_story_debt_title)
                field(getString(if (goal) R.string.writing_story_goal_what else R.string.writing_story_debt_what), (old?.what ?: prefill).takeIf { restore })
                field(getString(R.string.writing_story_amount), old?.amount?.let { amountText(it) }.takeIf { restore }, number = true)
                field(getString(R.string.writing_story_due), old?.due.takeIf { restore })
                if (!goal) dueChooser(old?.dueWhen, state)
                check(getString(if (goal) R.string.writing_story_goal_done else R.string.writing_story_debt_paid), old?.paid ?: false)
            }
            Kind.PLAN -> {
                val old = story.timeline.getOrNull(index)
                exists = old != null
                title(R.string.writing_story_plan_title)
                field(getString(R.string.writing_story_plan_time), old?.time.takeIf { restore })
                field(getString(R.string.writing_story_plan_text), old?.text.takeIf { restore })
                dueChooser(old?.dueWhen, state)
                check(getString(R.string.writing_story_plan_done), old?.done ?: false)
            }
            Kind.CLIENT -> {
                val old = story.clients.getOrNull(index)
                exists = old != null
                title(R.string.writing_client_title)
                old?.let { client ->
                    val payments = Clients.payments(story, client)
                    if (payments.isNotEmpty()) form.addView(editorHelp(listOf(getString(R.string.writing_client_paid_so_far,
                        Ledger.format(Clients.total(story, client), Ledger.currency(this)), payments.size), payments.last().time)
                        .filter { it.isNotBlank() }.joinToString(" · ")))
                }
                field(getString(R.string.writing_client_name), old?.name.takeIf { restore })
                field(getString(R.string.writing_client_likes), old?.likes.takeIf { restore }, multiLine = true)
                field(getString(R.string.writing_client_service), old?.service.takeIf { restore })
                field(getString(R.string.writing_client_amount), old?.amount?.takeIf { it > 0 }?.let { amountText(it) }.takeIf { restore }, number = true)
                field(getString(R.string.writing_client_notes), old?.notes.takeIf { restore }, multiLine = true)
            }
            Kind.THOUGHT -> {
                exists = false // like a place
                title(R.string.writing_thought_title)
                field(getString(R.string.writing_thought, person), story.thoughts[person].takeIf { restore }, multiLine = true)
            }
        }
        val save = EditorAction(getString(R.string.writing_save), primary = true) { if (save()) { cancelled = true; finish() } }
        val scroll = ScrollView(this).apply { addView(form) }
        if (exists) setEditorContent(scroll, EditorAction(getString(R.string.writing_card_delete)) { confirmDelete() }, save)
        else setEditorContent(scroll, EditorAction(getString(android.R.string.cancel)) { cancelled = true; finish() }, save)
        clean = state?.getStringArrayList(STATE_CLEAN) ?: content()
        state?.getStringArrayList(STATE_CONTENT)?.let { content ->
            fields.zip(content).forEach { (field, text) -> field.setText(text); field.setSelection(field.text.length) }
            // by the label, there can be other people now
            val on = state.getStringArrayList(STATE_CHECKED).orEmpty()
            checks.forEach { it.isChecked = it.text.toString() in on }
        }
        onEditorBack { leave() }
        fields.firstOrNull()?.requestFocus()
    }

    private fun title(id: Int) {
        form.addView(editorTitle(getString(id)))
    }

    private fun label(text: String) = editorLabel(text)

    private fun field(label: String, value: String?, multiLine: Boolean = false, number: Boolean = false) {
        form.addView(label(label))
        form.addView(EditText(this).apply {
            inputType = if (number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    (if (multiLine) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            isSingleLine = !multiLine
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isSaveEnabled = false // see onSaveInstanceState
            if (value != null) { setText(value); setSelection(text.length) }
            fields.add(this)
        })
    }

    private fun check(label: String, checked: Boolean) {
        form.addView(CheckBox(this).apply {
            text = label
            isChecked = checked
            isSaveEnabled = false
            checks.add(this)
        })
    }

    /** when it comes due by itself: a line that says it, and chips to choose */
    private fun dueChooser(old: DueWhen?, state: Bundle?) {
        dueWhen = if (dueChanged) state?.getLongArray(STATE_DUE)?.let { DueWhen(it[0], it[1] == 1L, it[2], it.getOrNull(3)?.toInt()) } else old
        val title = label("")
        val flow = WrapLayout(this)
        val never = editorChip(getString(R.string.writing_due_never), false) {}
        fun show() {
            title.text = getString(R.string.writing_due_title) + dueWhen?.let { ": " + Consequences.label(this, it) }.orEmpty()
            markChip(never, dueWhen == null)
        }
        fun choose(due: DueWhen?) { dueWhen = due; dueChanged = true; show() }
        fun chip(id: Int, onClick: () -> Unit) = flow.addView(editorChip(getString(id), false) { onClick() })
        flow.addView(never.apply { setOnClickListener { choose(null) } })
        chip(R.string.writing_due_hour) { choose(Consequences.inOneHour(System.currentTimeMillis())) }
        chip(R.string.writing_due_tonight) { choose(Consequences.tonight(System.currentTimeMillis())) }
        chip(R.string.writing_due_tomorrow) { choose(Consequences.tomorrow(System.currentTimeMillis())) }
        chip(R.string.writing_due_pick) { pickTime { choose(it) } }
        chip(R.string.writing_due_after_events) {
            val counts = intArrayOf(1, 2, 3, 4, 5, 6, 8, 10, 15, 20)
            AlertDialog.Builder(this).setTitle(R.string.writing_due_after_events)
                .setItems(counts.map { it.toString() }.toTypedArray()) { _, i -> choose(Consequences.afterEvents(counts[i], System.currentTimeMillis())) }
                .show()
        }
        show()
        form.addView(title)
        form.addView(flow)
    }

    private fun pickTime(choose: (DueWhen) -> Unit) {
        val c = Calendar.getInstance()
        DatePickerDialog(this, { _, year, month, day ->
            TimePickerDialog(this, { _, hour, minute -> choose(Consequences.at(year, month, day, hour, minute, System.currentTimeMillis())) },
                c[Calendar.HOUR_OF_DAY], c[Calendar.MINUTE], DateFormat.is24HourFormat(this)).show()
        }, c[Calendar.YEAR], c[Calendar.MONTH], c[Calendar.DAY_OF_MONTH]).show()
    }

    private fun text(i: Int) = fields[i].text.toString().replace('\n', ' ').trim()

    /** the amount in field [i]; null with a message when it is not one */
    private fun amount(i: Int): Double? = Ledger.parse(text(i)).also {
        if (it == null) Toast.makeText(this, R.string.writing_story_no_amount, Toast.LENGTH_SHORT).show()
    }

    /** false, and the needed field [i] says that it is empty */
    private fun missing(i: Int): Boolean {
        fields[i].error = getString(R.string.writing_field_needed)
        fields[i].requestFocus()
        return false
    }

    private fun amountText(amount: Double) = Ledger.format(amount, "")

    private fun now() = SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(Date())

    /** puts the form into the story; false when something needed is empty, or without space */
    private fun save(): Boolean {
        val failures = WritingFiles.failureCount()
        findItem()
        val first = text(0)
        when (kind) {
            Kind.EVENT -> {
                if (first.isEmpty()) return missing(0)
                Story.update(this, sceneId) { it.copy(recap = it.recap.with(index, first)) }
            }
            Kind.CLOTHING -> {
                if (first.isEmpty()) return missing(0)
                val item = Clothing(first, checks[0].isChecked)
                Story.update(this, sceneId) { s -> s.copy(wearing = s.wearing + (person to s.wearing[person].orEmpty().with(index, item))) }
            }
            Kind.PLACE -> Story.update(this, sceneId) { s ->
                s.copy(places = if (first.isEmpty()) s.places - person else s.places + (person to first))
            }
            Kind.SECRET -> {
                if (first.isEmpty()) return missing(0)
                val secret = Secret(first, checks.filter { it.isChecked }.map { it.text.toString() })
                Story.update(this, sceneId) { it.copy(secrets = it.secrets.with(index, secret)) }
            }
            Kind.PRICE -> {
                val amount = amount(1) ?: return false
                if (first.isEmpty()) return missing(0)
                Story.update(this, sceneId) { it.copy(prices = it.prices.with(index, Price(first, amount))) }
            }
            Kind.PAYMENT -> {
                val amount = amount(1) ?: return false
                val payment = Payment(first, amount, text(2), text(3))
                Story.update(this, sceneId) { it.copy(payments = it.payments.with(index, payment)) }
            }
            Kind.DEBT, Kind.GOAL -> {
                val amount = amount(1) ?: return false
                val goal = kind == Kind.GOAL
                if (goal && first.isEmpty()) return missing(0)
                val what = first.ifEmpty { getString(R.string.writing_story_rent) }
                Story.update(this, sceneId) { s ->
                    val due = if (dueChanged) dueWhen else s.debts.getOrNull(index)?.dueWhen
                    Ledger.edited(s, index, Debt(what, amount, text(2), goal = goal, dueWhen = due), done(s.debts.getOrNull(index)?.paid))
                }
            }
            Kind.PLAN -> {
                if (first.isEmpty() && text(1).isEmpty()) return missing(1)
                Story.update(this, sceneId) { s ->
                    val old = s.timeline.getOrNull(index)
                    s.copy(timeline = s.timeline.with(index,
                        Plan(first, text(1), done(old?.done), if (dueChanged) dueWhen else old?.dueWhen)))
                }
            }
            Kind.CLIENT -> {
                if (first.isEmpty()) return missing(0)
                val amount = if (text(3).isEmpty()) 0.0 else amount(3) ?: return false
                val client = Client(first, text(1), text(2), maxOf(0.0, amount), text(4))
                if (Clients.saysUnderage(client)) {
                    Toast.makeText(this, R.string.writing_card_adults, Toast.LENGTH_LONG).show()
                    return false
                }
                // the payments are found by the name
                if (items.withIndex().any { (i, c) -> i != index && (c as Client).name.trim().equals(first, true) }) {
                    fields[0].error = getString(R.string.writing_client_exists)
                    fields[0].requestFocus()
                    return false
                }
                Story.update(this, sceneId) { Clients.edited(it, index, client) }
            }
            Kind.THOUGHT -> {
                // the AI gets it
                if (CharacterMaker.saysUnderage("$person\n$first")) {
                    Toast.makeText(this, R.string.writing_card_adults, Toast.LENGTH_LONG).show()
                    return false
                }
                Story.update(this, sceneId) { s ->
                    s.copy(thoughts = if (first.isEmpty()) s.thoughts - person else s.thoughts + (person to first))
                }
            }
        }
        return WritingFiles.failureCount() == failures
    }

    /** the box for done or paid; [now], how it is by now, when it was not changed here */
    private fun done(now: Boolean?) = checks[0].isChecked.let { if (now != null && it.toString() == clean.last()) now else it }

    /** without when it comes due, that changes with each event, and what was done or paid in the panel */
    private fun item(story: SceneStory): Any? = when (kind) {
        Kind.EVENT -> story.recap
        Kind.CLOTHING -> story.wearing[person].orEmpty()
        Kind.PLACE, Kind.THOUGHT -> emptyList()
        Kind.SECRET -> story.secrets
        Kind.PRICE -> story.prices
        Kind.PAYMENT -> story.payments
        Kind.DEBT, Kind.GOAL -> story.debts.map { it.copy(dueWhen = null, part = 0.0, paid = false) }
        Kind.PLAN -> story.timeline.map { it.copy(dueWhen = null, done = false) }
        Kind.CLIENT -> story.clients
    }.also { items = it }.getOrNull(index)
    private var items = emptyList<Any>()

    /** the list may have been changed in the panel meanwhile: the place of the opened item now, -1 when it is gone */
    private fun findItem() {
        val now = item(Story.loadAll(this)[sceneId] ?: SceneStory())
        val opened = opened ?: return
        if (now != opened) index = items.indexOf(opened)
    }
    private var opened: Any? = null

    private fun content() = fields.map { it.text.toString() } + checks.map { it.isChecked.toString() }
    private var clean = emptyList<String>()
    private var cancelled = false

    /** whether there is something to save; an empty place or thought is one too */
    private fun hasChanges() = !cancelled && fields.isNotEmpty() && (dueChanged || content() != clean) && (kind == Kind.PLACE || kind == Kind.THOUGHT || fields.any { it.text.isNotBlank() })

    /** going back keeps the changes, like in the other editors; asks when they can't be saved */
    private fun leave() {
        if (hasChanges() && !save()) return confirmDiscard { cancelled = true; finish() }
        cancelled = true
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    override fun onPause() {
        super.onPause()
        if (isFinishing && hasChanges()) save()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (fields.isEmpty()) return // locked
        outState.putBundle(EDITOR_STATE, Bundle().apply {
            putString(STATE_OPENED, opened?.toString())
            // null when it does not come by itself any more
            if (dueChanged) putLongArray(STATE_DUE, dueWhen?.let { due ->
                (listOf(due.at, if (due.wall) 1L else 0L, due.set) + listOfNotNull(due.events?.toLong())).toLongArray()
            })
            putStringArrayList(STATE_CLEAN, ArrayList(clean))
            putStringArrayList(STATE_CONTENT, ArrayList(fields.map { it.text.toString() }))
            putStringArrayList(STATE_CHECKED, ArrayList(checks.filter { it.isChecked }.map { it.text.toString() }))
        })
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_card_delete_confirm, text(0)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_card_delete) { _, _ ->
                findItem()
                Story.update(this, sceneId) { s ->
                    when (kind) {
                        Kind.EVENT -> s.copy(recap = s.recap.without(index))
                        Kind.CLOTHING -> s.copy(wearing = s.wearing + (person to s.wearing[person].orEmpty().without(index)))
                        Kind.PLACE, Kind.THOUGHT -> s
                        Kind.SECRET -> s.copy(secrets = s.secrets.without(index))
                        Kind.PRICE -> s.copy(prices = s.prices.without(index))
                        Kind.PAYMENT -> s.copy(payments = s.payments.without(index))
                        Kind.DEBT, Kind.GOAL -> Ledger.without(s, index)
                        Kind.PLAN -> s.copy(timeline = s.timeline.without(index))
                        Kind.CLIENT -> s.copy(clients = s.clients.without(index))
                    }
                }
                cancelled = true
                finish()
            }
            .show()
    }

    companion object {
        const val EXTRA_SCENE = "scene"
        const val EXTRA_KIND = "kind"
        const val EXTRA_INDEX = "index"
        const val EXTRA_PERSON = "person"
        /** what a new one starts with, e.g. "rent" */
        const val EXTRA_TEXT = "text"
        private const val STATE_OPENED = "opened"
        private const val STATE_DUE = "due"
        private const val STATE_CLEAN = "clean"
        private const val STATE_CONTENT = "content"
        private const val STATE_CHECKED = "checked"

        /** the list with [item] at [index], or added at the end for a new one (-1) */
        fun <T> List<T>.with(index: Int, item: T): List<T> =
            if (index in indices) toMutableList().also { it[index] = item } else this + item

        fun <T> List<T>.without(index: Int): List<T> = filterIndexed { i, _ -> i != index }
    }
}
