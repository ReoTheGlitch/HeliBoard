// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import helium314.keyboard.latin.R
import java.util.UUID
import kotlin.random.Random

/**
 * The scene builder: people, a place, a situation, a mood and kinks make an opening, beats and plans ([SceneBuilder]),
 * which can be changed before they are saved as a new scene with its story.
 */
class SceneBuildActivity : Activity() {
    private val random = Random.Default
    private lateinit var cards: List<Card>
    private lateinit var templates: SceneBuilder.Templates
    private lateinit var form: LinearLayout
    private lateinit var meField: EditText
    private lateinit var partnersField: EditText
    private lateinit var placeField: EditText
    private lateinit var kinkField: EditText
    private lateinit var genderChips: WrapLayout
    private lateinit var situationChips: WrapLayout
    private lateinit var moodChips: WrapLayout
    private lateinit var noSituation: TextView
    private lateinit var nameField: EditText
    private lateinit var openingField: EditText
    private lateinit var beatsField: EditText
    private lateinit var plansField: EditText
    private val men = HashMap<String, Boolean>() // chosen here, by the name in lower case
    private var situation: String? = null
    private var mood: SceneBuilder.Mood? = null
    private var copyOpening = true
    /** the preview is being filled, that is no change by the user */
    private var filling = false
    /** the user changed the preview, it is only made again when asked for */
    private var changed = false
    private var nameChanged = false
    /** a chip was tapped that no field shows */
    private var chosen = false
    /** saved as a scene, or dropped by the user */
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // an idea is filled in like a kept state
        val state = editorState(savedInstanceState) ?: intent.getBundleExtra(EXTRA_IDEA)
        if (WritingLockActivity.guard(this, state)) return
        cards = Cards.load(this)
        templates = SceneBuilder.templates(this)
        val scenes = Scenes.load(this)
        form = editorForm()
        form.addView(editorTitle(getString(R.string.writing_scene_build)))
        form.addView(editorHelp(getString(R.string.writing_scene_build_help)))

        val characters = cards.filter { it.kind == CardKind.CHARACTER && it.title.isNotBlank() && ',' !in it.title }
            .sortedWith(compareBy({ !it.pinned }, { -it.lastUsed }, { it.title.lowercase() })).map { it.title.trim() }.distinct()
        meField = field(R.string.writing_scene_build_me, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        optionChips(meField, characters, single = true)
        partnersField = field(R.string.writing_scene_build_partners, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        optionChips(partnersField, characters, single = false, random = { pickPartners(characters) })
        genderChips = WrapLayout(this).also { form.addView(it) }
        placeField = field(R.string.writing_scene_build_place, 0)
        optionChips(placeField, templates.places, single = true, random = { templates.places.random(random) })
        form.addView(editorLabel(getString(R.string.writing_scene_build_situation)))
        noSituation = editorHelp(getString(R.string.writing_scene_build_nobody)).also { form.addView(it) }
        situationChips = WrapLayout(this).also { form.addView(it) }
        form.addView(editorLabel(getString(R.string.writing_scene_build_mood)))
        moodChips = WrapLayout(this).also { form.addView(it) }
        kinkField = field(R.string.writing_scene_build_kinks, 0)
        val fields = runCatching { CharacterMaker.fields(this) }.getOrDefault(emptyList())
        // not what a partner said no to in her notes
        val notes = Partners.load(this)
        fun kinks() = SceneBuilder.kinks(fields, listOf(me()) + partners()).let { all ->
            Limits.allowed(all, partners().flatMap { p -> Names.matching(p.name, notes) { listOf(it.name) } }.distinct())
        }
        refreshKinks = optionChips(kinkField, { kinks() }, single = false, random = { kinks().randomOrNull(random).orEmpty() })

        form.addView(editorFormButton(getString(R.string.writing_scene_build_again)) { surprise() })
        nameField = field(R.string.writing_scene_name, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        openingField = field(R.string.writing_scene_build_opening, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        beatsField = field(R.string.writing_scene_build_beats, InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        plansField = field(R.string.writing_scene_build_plans, InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        listOf(openingField, beatsField, plansField).forEach { f -> f.doAfterTextChanged { if (!filling) changed = true } }
        nameField.doAfterTextChanged { if (!filling) nameChanged = true }
        val options = WrapLayout(this)
        copyOpening = state?.getBoolean(STATE_COPY, true) ?: true
        options.addView(editorChip(getString(R.string.writing_scene_build_copy), copyOpening) { chosen = true; copyOpening = !copyOpening; markChip(it, copyOpening) })
        form.addView(options)

        startMe = state?.getString(STATE_ME) ?: scenes.scene?.me.orEmpty()
        filling = state != null // the preview stays as it was
        if (state != null) restore(state) else meField.setText(startMe)
        listOf(meField, partnersField).forEach { f -> f.doAfterTextChanged { peopleChanged() } }
        listOf(placeField, kinkField).forEach { f -> f.doAfterTextChanged { makePreview() } }
        peopleChanged()
        filling = false
        idea = state?.getStringArrayList(STATE_IDEA)
        onEditorBack { leave() }
        setEditorContent(ScrollView(this).apply { addView(form) },
            EditorAction(getString(android.R.string.cancel)) { leave() },
            EditorAction(getString(R.string.writing_save), primary = true) { save() })
        title = getString(R.string.writing_scene_build)
    }

    private fun field(label: Int, type: Int): EditText {
        form.addView(editorLabel(getString(label)))
        return EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or type
            isSaveEnabled = false // see onSaveInstanceState
        }.also { form.addView(it) }
    }

    private fun optionChips(edit: EditText, all: List<String>, single: Boolean, random: (() -> String)? = null) = optionChips(edit, { all }, single, random)

    /** gives what shows the options again when they changed */
    private fun optionChips(edit: EditText, all: () -> List<String>, single: Boolean, random: (() -> String)?): () -> Unit {
        val flow = WrapLayout(this).also { form.addView(it) }
        var expanded = false
        fun fill() {
            val dice = random?.let { pick -> editorChip("🎲", false) { edit.setText(pick()) }.apply {
                contentDescription = getString(R.string.writing_card_random_field, "")
            } }
            fillOptionChips(flow, edit, all(), single, expanded, listOfNotNull(dice)) { expanded = it; fill() }
        }
        edit.doAfterTextChanged { fill() }
        fill()
        return { fill() }
    }

    private fun names(text: String) = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    private fun isMan(name: String, default: Boolean) = men[name.trim().lowercase()] ?: SceneBuilder.manFromCards(name, cards) ?: default

    private fun me() = meField.text.toString().trim().let { SceneBuilder.Person(it, isMan(it, true)) }

    private fun partners() = names(partnersField.text.toString()).filter { !it.equals(meField.text.toString().trim(), true) }
        .take(Scene.MAX_PARTNERS).map { SceneBuilder.Person(it, isMan(it, false)) }

    /** one or two women of the cards */
    private fun pickPartners(characters: List<String>) = characters
        .filter { !it.equals(meField.text.toString().trim(), true) && !isMan(it, false) }
        .shuffled(random).take(if (random.nextInt(3) == 0) 2 else 1).joinToString(", ").ifEmpty { partnersField.text.toString() }

    private var refreshKinks: () -> Unit = {}

    private fun peopleChanged() {
        genderChips.removeAllViews()
        fun add(name: String, man: Boolean) = genderChips.addView(editorChip(getString(
            if (man) R.string.writing_scene_build_man else R.string.writing_scene_build_woman,
            name.ifEmpty { getString(R.string.writing_scene_build_you) }), false) {
            chosen = true
            men[name.lowercase()] = !man
            peopleChanged()
        })
        me().let { add(it.name, it.man) }
        partners().forEach { add(it.name, it.man) }
        refreshKinks()
        showSituations()
        makePreview()
    }

    private fun fitting() = SceneBuilder.fitting(templates.situations, me(), partners())

    private fun showSituations() {
        val fitting = fitting()
        if (fitting.none { it.name == situation }) situation = fitting.randomOrNull(random)?.name
        noSituation.visibility = if (fitting.isEmpty()) View.VISIBLE else View.GONE
        situationChips.removeAllViews()
        if (fitting.isNotEmpty()) situationChips.addView(editorChip("🎲", false) {
            situation = fitting.filter { it.name != situation }.randomOrNull(random)?.name ?: situation
            showSituations()
            makePreview()
        })
        fitting.forEach { t -> situationChips.addView(editorChip(t.name, t.name == situation) { chosen = true; situation = t.name; showSituations(); makePreview() }) }
        moodChips.removeAllViews()
        moodChips.addView(editorChip("🎲", false) { mood = templates.moods.filter { it != mood }.random(random); showSituations(); makePreview() })
        templates.moods.forEach { m ->
            moodChips.addView(editorChip(m.label, m == mood) { mood = if (m == mood) null else m; showSituations(); makePreview() })
        }
    }

    /** another version; also when the preview was changed */
    private fun surprise() {
        changed = false
        if (placeField.text.isBlank()) placeField.setText(templates.places.random(random))
        makePreview()
    }

    /** makes the preview for what is chosen, as long as the user didn't change it */
    private fun makePreview() {
        if (changed || filling) return
        val template = fitting().firstOrNull { it.name == situation }
        val draft = template?.let {
            SceneBuilder.make(it, me(), partners(), placeField.text.toString(), mood, names(kinkField.text.toString()), random)
        } ?: SceneBuilder.Draft("", emptyList(), emptyList())
        filling = true
        if (!nameChanged) nameField.setText(template?.name.orEmpty())
        openingField.setText(draft.opening)
        beatsField.setText(draft.beats.joinToString("\n"))
        plansField.setText(SceneBuilder.plansText(draft.plans))
        filling = false
    }

    private fun texts() = listOf(meField, partnersField, placeField, kinkField, nameField, openingField, beatsField, plansField)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::plansField.isInitialized) return // locked
        outState.putBundle(EDITOR_STATE, Bundle().apply {
            putStringArrayList(STATE_TEXTS, ArrayList(texts().map { it.text.toString() }))
            putStringArrayList(STATE_MEN, ArrayList(men.filterValues { it }.keys))
            putStringArrayList(STATE_WOMEN, ArrayList(men.filterValues { !it }.keys))
            putString(STATE_SITUATION, situation)
            putString(STATE_MOOD, mood?.label)
            putString(STATE_ME, startMe)
            putBoolean(STATE_COPY, copyOpening)
            putBoolean(STATE_CHANGED, changed)
            putBoolean(STATE_NAME_CHANGED, nameChanged)
            putBoolean(STATE_CHOSEN, chosen)
            putStringArrayList(STATE_IDEA, idea)
        })
    }

    private fun restore(state: Bundle) {
        state.getStringArrayList(STATE_MEN)?.forEach { men[it] = true }
        state.getStringArrayList(STATE_WOMEN)?.forEach { men[it] = false }
        state.getStringArrayList(STATE_TEXTS)?.let { all -> texts().zip(all).forEach { (field, text) -> field.setText(text) } }
        situation = state.getString(STATE_SITUATION)
        mood = state.getString(STATE_MOOD)?.let { label -> templates.moods.firstOrNull { it.label == label } }
        changed = state.getBoolean(STATE_CHANGED)
        nameChanged = state.getBoolean(STATE_NAME_CHANGED)
        chosen = state.getBoolean(STATE_CHOSEN)
    }

    /** the user's character when this was opened */
    private var startMe = ""

    /** the texts of the idea this was opened with, going back asks only when they were changed */
    private var idea: ArrayList<String>? = null

    /** nothing is saved without the button, so going back asks when something was chosen or typed */
    private fun leave() {
        val used = if (idea != null) chosen || texts().map { it.text.toString() } != idea else changed || nameChanged || chosen || mood != null || meField.text.toString() != startMe
            || listOf(partnersField, placeField, kinkField).any { it.text.isNotBlank() }
        if (used) confirmDiscard { done = true; finish() } else finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    private fun save() {
        val partners = partners()
        if (partners.isEmpty()) {
            partnersField.error = getString(R.string.writing_field_needed)
            partnersField.requestFocus()
            return
        }
        val opening = openingField.text.toString().trim()
        val draft = SceneBuilder.Draft(opening, beatsField.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() },
            SceneBuilder.parsePlans(plansField.text.toString()))
        val texts = listOf(meField, partnersField, placeField, nameField, kinkField, openingField, beatsField, plansField).joinToString("\n") { it.text }
        if (CharacterMaker.saysUnderage(texts) || AdultsOnly.involvesMinors(texts) || (partners + me()).any { AgeCheck.nameSaysUnderage(it.name) }) {
            Toast.makeText(this, R.string.writing_card_adults, Toast.LENGTH_LONG).show()
            return
        }
        val state = Scenes.load(this)
        val name = Scenes.uniqueName(state, nameField.text.toString().trim().ifEmpty { getString(R.string.writing_scene_default) })
        val scene = SceneBuilder.scene(name, me(), partners).copy(id = UUID.randomUUID().toString())
        // the story first: a scene without its story would be worse than a story without its scene
        if (!WritingFiles.saved { Story.update(this, scene.id, count = false) { SceneBuilder.story(scene, draft, placeField.text.toString()) } }) return
        if (!WritingFiles.saved { Scenes.save(this, Scenes.withScene(state, scene)) }) return
        Names.learn(this, scene.partners + scene.me)
        if (copyOpening && opening.isNotEmpty())
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(null, opening))
        Toast.makeText(this, getString(if (copyOpening && opening.isNotEmpty()) R.string.writing_scene_build_saved_copied
            else R.string.writing_scene_build_saved, name), Toast.LENGTH_SHORT).show()
        done = true
        finish()
    }

    // panic closes it too: what the user wrote in the preview is in the drafts then
    override fun onPause() {
        super.onPause()
        if (!isFinishing || done || !changed || !Drafts.enabled(this)) return
        val text = listOf(openingField, beatsField, plansField).map { it.text.toString().trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        if (text.isNotEmpty() && !CharacterMaker.saysUnderage(text) && !AdultsOnly.involvesMinors(text)) Drafts.keep(this, packageName, text)
    }

    companion object {
        const val EXTRA_IDEA = "idea"

        /** what opens the builder with [idea] filled in */
        fun state(idea: SceneOfDay.Idea) = Bundle().apply {
            // in the order of texts()
            val texts = arrayListOf(idea.me, idea.partners.joinToString(", "), idea.place, idea.kinks.joinToString(", "), idea.name,
                idea.draft.opening, idea.draft.beats.joinToString("\n"), SceneBuilder.plansText(idea.draft.plans))
            putStringArrayList(STATE_TEXTS, texts)
            putStringArrayList(STATE_IDEA, texts)
            putStringArrayList(STATE_MEN, ArrayList(idea.men.map { it.lowercase() }))
            putStringArrayList(STATE_WOMEN, ArrayList((idea.partners + idea.me).filter { it !in idea.men }.map { it.lowercase() }))
            putString(STATE_SITUATION, idea.name)
            putString(STATE_MOOD, idea.mood.label)
            putString(STATE_ME, idea.me)
        }

        private const val STATE_IDEA = "idea"
        private const val STATE_TEXTS = "texts"
        private const val STATE_MEN = "men"
        private const val STATE_WOMEN = "women"
        private const val STATE_SITUATION = "situation"
        private const val STATE_MOOD = "mood"
        private const val STATE_ME = "me"
        private const val STATE_COPY = "copy"
        private const val STATE_CHANGED = "changed"
        private const val STATE_NAME_CHANGED = "name_changed"
        private const val STATE_CHOSEN = "chosen"
    }
}
