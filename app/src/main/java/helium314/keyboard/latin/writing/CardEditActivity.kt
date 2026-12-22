// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R
import kotlin.random.Random

/**
 * Makes and edits a card: the character maker (fields with quick options, four text formats), a story bible (fields with
 * quick options, its characters, its chapters and subplots) or a snippet. Both makers have starters, dice and foldable
 * sections. Leaving keeps the changes; only the delete button removes a card.
 */
class CardEditActivity : Activity() {
    private lateinit var kind: CardKind
    private var id: String? = null
    private var deleted = false
    private val fieldViews = linkedMapOf<String, EditText>()
    private val fieldRows = mutableMapOf<String, View>()
    private val chipRows = mutableMapOf<String, WrapLayout>()
    private val sections = mutableListOf<Section>()
    private var makerFields = emptyList<CharacterMaker.Field>()
    /** the gender the quick options were made for */
    private var chipsGender: String? = null
    /** the bible of a chapter or subplot */
    private var parentId: String? = null
    private var partOrder: String? = null
    private var partsList: LinearLayout? = null
    private var format = CharacterMaker.Format.LIST
    private val cast = mutableListOf<String>()
    private lateinit var titleField: EditText
    private lateinit var tagsField: EditText
    private var textField: EditText? = null
    private var triggerField: EditText? = null
    private var preview: TextView? = null
    private var formatRow: LinearLayout? = null
    private lateinit var form: LinearLayout
    /** mark the chosen quick options (of the story bible's cast too) */
    private val optionMarkers = mutableListOf<() -> Unit>()

    /** a foldable part of a maker; the header shows how many options are chosen in it */
    private class Section(val name: String, val header: TextView, val body: LinearLayout, val keys: MutableList<String>, var open: Boolean)
    private val density get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = editorState(savedInstanceState)
        if (WritingLockActivity.guard(this, state)) return
        // after a restart, the card saved when leaving
        val card = (state?.getString(EXTRA_ID) ?: intent.getStringExtra(EXTRA_ID))?.let { Cards.get(this, it) }
        id = card?.id
        shown = card
        parentId = card?.fields?.get(BibleMaker.PARENT)?.takeIf { it.isNotEmpty() } ?: intent.getStringExtra(EXTRA_PARENT)
        partOrder = card?.fields?.get(BibleMaker.ORDER)
        kind = card?.kind ?: CardKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: CardKind.SNIPPET
        form = editorForm()
        form.addView(editorTitle(kind.icon + " " + getString(when {
            kind == CardKind.CHARACTER -> R.string.writing_card_character
            kind == CardKind.BIBLE && parentId != null -> R.string.writing_card_part
            kind == CardKind.BIBLE -> R.string.writing_card_bible
            else -> R.string.writing_card_snippet
        })))
        when (kind) {
            CardKind.CHARACTER -> characterForm(card)
            CardKind.BIBLE -> bibleForm(card)
            CardKind.SNIPPET -> snippetForm(card)
        }
        // tags for every kind, to find the card in the cards tab; the tags of the other cards to tap
        tagsField = field(getString(R.string.writing_card_tags), card?.tags?.joinToString(", ") ?: intent.getStringExtra(EXTRA_TAG), 0)
        Cards.allTags(Cards.load(this)).takeIf { it.isNotEmpty() }?.let { form.addView(options(it, tagsField, single = false)) }
        // always visible, the form is long
        setEditorContent(ScrollView(this).apply { addView(form) },
            EditorAction(getString(R.string.writing_card_delete)) { confirmDelete() },
            EditorAction(getString(R.string.writing_card_duplicate)) { duplicate() },
            EditorAction(getString(R.string.writing_card_share)) { share() },
            EditorAction(getString(R.string.writing_save), primary = true) { if (save(fromButton = true)) finish() })
        refresh()
        clean = content()
        state?.getBundle(STATE_UNSAVED)?.let { restore(it) }
        onEditorBack { leave() }
    }

    /** going back keeps the changes; asks when they can't be saved */
    private fun leave() {
        if (save(fromButton = false)) finish() else confirmDiscard { deleted = true; finish() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    /** what is in the form; when it is still [clean], nothing is saved, so changes made elsewhere stay */
    private fun content(): Any = listOf(values(), textField?.text?.toString(), triggerField?.text?.toString(), cast.toList(), tagsField.text.toString())
    private var clean: Any? = null

    // the card may have been changed in the panel meanwhile
    override fun onRestart() {
        super.onRestart()
        val card = id?.let { Cards.get(this, it) }
        if (id == null || content() != clean) return
        if (card == null) { deleted = true; finish() }
        else if (card.copy(lastUsed = 0) != shown?.copy(lastUsed = 0)) { ageReplaced = false; recreate() }
    }
    /** the card as it was opened or saved last */
    private var shown: Card? = null

    // ---------- forms ----------
    private fun characterForm(card: Card?) {
        makerFields = CharacterMaker.fields(this)
        val values = card?.fields.orEmpty()
        format = CharacterMaker.Format.entries.firstOrNull { it.name == values[CharacterMaker.FORMAT] } ?: CharacterMaker.Format.LIST
        titleField = field(getString(R.string.writing_card_name), values[CharacterMaker.NAME] ?: card?.title, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        makerForm(values, CharacterMaker.presets(this), roster = true)
        fieldViews[CharacterMaker.NOTES] = field(getString(R.string.writing_card_notes), values[CharacterMaker.NOTES], InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        form.addView(label(getString(R.string.writing_card_format)))
        formatRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        form.addView(HorizontalScrollView(this).apply { addView(formatRow) })
        preview = TextView(this).apply {
            setTextIsSelectable(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding((12 * density).toInt(), (12 * density).toInt(), (12 * density).toInt(), (12 * density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(ColorUtils.setAlphaComponent(currentTextColor, 20))
            }
        }
        form.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = (8 * density).toInt() })
    }

    private fun bibleForm(card: Card?) {
        val values = card?.fields.orEmpty()
        val part = parentId != null
        val parent = parentId?.let { Cards.get(this, it) }
        makerFields = if (!part) BibleMaker.fields(this) else BibleMaker.partFields(this).map { f ->
            // who's involved: the characters of the bible first
            if (f.key != "involved") f else f.copy(options = parent?.cast.orEmpty().mapNotNull { id -> Cards.get(this, id)?.title }
                .map { CharacterMaker.Option(it.replace(",", "")) } + f.options)
        }
        titleField = field(getString(R.string.writing_card_title), card?.title, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        if (part) parent?.let { p -> form.addView(TextView(this).apply { text = getString(R.string.writing_card_part_of, p.title); alpha = 0.75f }) }
        makerForm(values, if (part) emptyList() else BibleMaker.presets(this), roster = false)
        if (part) return
        cast.addAll(card?.cast.orEmpty())
        form.addView(label(getString(R.string.writing_card_cast)))
        val characters = Cards.load(this).filter { it.kind == CardKind.CHARACTER }
        if (characters.isEmpty()) form.addView(TextView(this).apply { setText(R.string.writing_card_no_characters) })
        val castRow = WrapLayout(this)
        fun showCast() {
            castRow.removeAllViews()
            characters.forEach { c ->
                castRow.addView(chip(c.title, c.id in cast) {
                    if (!cast.remove(c.id)) cast.add(c.id)
                    showCast()
                })
            }
        }
        showCast()
        form.addView(castRow)
        if (characters.isNotEmpty()) form.addView(editorFormButton(getString(R.string.writing_card_make_scene)) { makeScene(characters) })
        form.addView(label(getString(R.string.writing_card_parts)))
        partsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        form.addView(partsList)
        form.addView(WrapLayout(this).apply { addView(chip(getString(R.string.writing_card_add_part), false) { addPart() }) })
        showParts()
    }

    /** starters, dice, then the fields in their foldable sections */
    private fun makerForm(values: Map<String, String>, presets: List<CharacterMaker.Preset>, roster: Boolean) {
        if (presets.isNotEmpty() || roster) {
            form.addView(label(getString(R.string.writing_card_start_from)))
            form.addView(WrapLayout(this).apply {
                undoChip = chip(getString(R.string.writing_card_undo_fill), false) { undoFill() }.apply { visibility = View.GONE }
                addView(undoChip)
                presets.forEach { p -> addView(chip(p.name, false) { applyValues(p.values, overwrite = true) }) }
                if (roster) addView(chip(getString(R.string.writing_card_roster), false) { pickFromRoster() })
            })
        }
        form.addView(editorFormButton(getString(R.string.writing_card_random_all)) { randomAll() })
        var parent: LinearLayout = form
        var sectionName = ""
        makerFields.forEach { f ->
            if (f.section != sectionName) {
                sectionName = f.section
                parent = if (f.section.isEmpty()) form else addSection(f.section)
            }
            sections.lastOrNull()?.takeIf { it.name == f.section }?.keys?.add(f.key)
            val age = kind == CardKind.CHARACTER && f.key == CharacterMaker.AGE
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(label(if (age) getString(R.string.writing_card_age) else f.label))
            val multiLine = !age && f.key != BibleMaker.ME && (f.options.isEmpty() || kind == CardKind.BIBLE && "one" !in f.tags)
            val edit = edit(values[f.key], if (age) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine) { fieldChanged(f) }
            if (age) edit.hint = "${CharacterMaker.MIN_AGE}+"
            row.addView(edit)
            if (f.options.isNotEmpty() || age) WrapLayout(this).also { chipRows[f.key] = it; row.addView(it) }
            parent.addView(row)
            fieldViews[f.key] = edit
            fieldRows[f.key] = row
        }
    }

    private fun addSection(name: String): LinearLayout {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val header = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(editorTextColor())
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(52)
        }
        val section = Section(name, header, body, mutableListOf(), false)
        header.setOnClickListener {
            section.open = !section.open
            body.visibility = if (section.open) View.VISIBLE else View.GONE
            // the quick options of a section are made when it is opened, there are thousands
            if (section.open) makerFields.filter { it.key in section.keys }.forEach { fillChips(it) }
            refresh()
        }
        sections.add(section)
        form.addView(header)
        form.addView(body)
        return body
    }

    private fun gender() = if (kind == CardKind.CHARACTER) fieldViews[CharacterMaker.GENDER]?.text?.toString()?.trim().orEmpty() else ""

    /** fields of which all quick options are shown, not only the first ones */
    private val expanded = mutableSetOf<String>()

    private fun isOpen(f: CharacterMaker.Field) = sections.firstOrNull { f.key in it.keys }?.open ?: true

    /** after typing in a field: its options show what is chosen, or what fits the word being typed */
    private fun fieldChanged(f: CharacterMaker.Field) {
        if (busy) return
        if (f.key != CharacterMaker.GENDER || kind != CardKind.CHARACTER) fillChips(f) // else refresh fills all
        refresh()
    }

    /**
     * the dice and the quick options for the gender: the first ones and the chosen ones, all after a tap on "more", or
     * those with the word that is being typed
     */
    private fun fillChips(f: CharacterMaker.Field) {
        val chips = chipRows[f.key] ?: return
        val edit = fieldViews[f.key] ?: return
        if (!isOpen(f)) return
        val dice = chip(getString(R.string.writing_card_random), false) {
            edit.setText(if (f.key == CharacterMaker.AGE && kind == CardKind.CHARACTER)
                (CharacterMaker.MIN_AGE..CharacterMaker.MAX_RANDOM_AGE).random().toString()
                else CharacterMaker.randomValue(f, gender(), Random.Default))
        }.apply { contentDescription = getString(R.string.writing_card_random_field, f.label) }
        fillOptionChips(chips, edit, CharacterMaker.options(f, gender()), "one" in f.tags, f.key in expanded, listOf(dice)) { all ->
            if (all) expanded.add(f.key) else expanded.remove(f.key)
            fillChips(f)
        }
    }

    /** while many fields are filled at once, the form is refreshed once after it */
    private var busy = false

    /** puts values in the fields: a starter replaces, the dice only fill empty ones */
    private fun applyValues(values: Map<String, String>, overwrite: Boolean) {
        busy = true
        beforeFill = fieldViews.mapValues { it.value.text.toString() } + (CharacterMaker.NAME to titleField.text.toString())
        undoChip?.visibility = View.VISIBLE
        if (overwrite) { // what is left of the starter before it doesn't mix with this one
            lastStarter.forEach { (key, value) -> fieldViews[key]?.takeIf { it.text.toString() == value }?.setText("") }
            lastStarter = values
        }
        values.forEach { (key, value) ->
            if (key == CharacterMaker.NAME) { if (titleField.text.isBlank()) titleField.setText(value); return@forEach }
            val edit = fieldViews[key] ?: return@forEach
            if (overwrite || edit.text.isBlank()) edit.setText(value)
        }
        busy = false
        chipsGender = null // all options again
        refresh()
    }

    /** the fields before a starter or the dice filled them */
    private var beforeFill: Map<String, String>? = null
    private var lastStarter = emptyMap<String, String>()
    private var undoChip: TextView? = null

    private fun undoFill() {
        val before = beforeFill ?: return
        busy = true
        before.forEach { (key, value) ->
            val edit = if (key == CharacterMaker.NAME) titleField else fieldViews[key]
            if (edit?.text?.toString() != value) edit?.setText(value)
        }
        busy = false
        beforeFill = null
        lastStarter = emptyMap()
        undoChip?.visibility = View.GONE
        chipsGender = null
        refresh()
    }

    private fun randomAll() {
        val values = values()
        applyValues(if (kind == CardKind.CHARACTER) CharacterMaker.randomCharacter(makerFields, values, Random.Default)
            else BibleMaker.random(makerFields, values, Random.Default), overwrite = false)
    }

    /** copies a ready-made character into the cards and opens it */
    private fun pickFromRoster() {
        val roster = CharacterMaker.roster(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.writing_card_roster_title)
            .setItems(roster.map { it.name }.toTypedArray()) { _, i ->
                val values = roster[i].values + (CharacterMaker.FORMAT to CharacterMaker.Format.LIST.name)
                val card = Card(kind = CardKind.CHARACTER, title = values[CharacterMaker.NAME] ?: roster[i].name,
                    text = CharacterMaker.render(values, makerFields, CharacterMaker.Format.LIST), fields = values)
                if (!WritingFiles.saved { Cards.save(this, card) }) return@setItems
                Toast.makeText(this, getString(R.string.writing_card_roster_added, card.title), Toast.LENGTH_SHORT).show()
                startActivity(Intent(this, CardEditActivity::class.java).putExtra(EXTRA_ID, card.id))
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- chapters and subplots ----------
    private fun showParts() {
        val list = partsList ?: return
        val bible = id?.let { Cards.get(this, it) }
        list.removeAllViews()
        val parts = bible?.let { BibleMaker.parts(it, Cards.load(this)) }.orEmpty()
        parts.forEachIndexed { i, part ->
            val done = part.fields[BibleMaker.STATUS]?.trim()?.lowercase() == BibleMaker.DONE
            list.addView(WrapLayout(this).apply {
                addView(chip((if (done) "✓ " else "") + part.title, false) { openCard(part) }.apply { alpha = if (done) 0.6f else 1f })
                if (i > 0) addView(chip("↑", false) { movePart(parts, i, -1) })
                if (i < parts.lastIndex) addView(chip("↓", false) { movePart(parts, i, 1) })
                addView(chip(getString(if (done) R.string.writing_card_part_reopen else R.string.writing_card_part_done), done) {
                    val fields = part.fields + (BibleMaker.STATUS to if (done) "ongoing" else BibleMaker.DONE)
                    val text = BibleMaker.renderPart(part.title, fields, BibleMaker.partFields(this@CardEditActivity))
                    Cards.save(this@CardEditActivity, part.copy(fields = fields, text = text))
                    showParts()
                })
            })
        }
    }

    private fun movePart(parts: List<Card>, i: Int, step: Int) {
        val order = parts.toMutableList()
        order.add(i + step, order.removeAt(i))
        order.forEachIndexed { n, card -> Cards.save(this, card.copy(fields = card.fields + (BibleMaker.ORDER to n.toString()))) }
        showParts()
    }

    private fun addPart() {
        if (!save(fromButton = true)) return
        if (id == null) { // an empty bible is saved to hold its parts
            val card = Card(kind = CardKind.BIBLE, title = getString(R.string.writing_card_untitled), text = "")
            if (!WritingFiles.saved { Cards.save(this, card) }) return
            id = card.id
        }
        val bible = id ?: return
        val order = Cards.get(this, bible)?.let { b -> BibleMaker.nextOrder(BibleMaker.parts(b, Cards.load(this))) } ?: 0
        startActivity(Intent(this, CardEditActivity::class.java).putExtra(EXTRA_KIND, CardKind.BIBLE.name)
            .putExtra(EXTRA_PARENT, bible).putExtra(EXTRA_ORDER, order.toString()))
    }

    private fun openCard(card: Card) {
        save(fromButton = false)
        startActivity(Intent(this, CardEditActivity::class.java).putExtra(EXTRA_ID, card.id).putExtra(EXTRA_KIND, card.kind.name))
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing) showParts()
    }

    private fun snippetForm(card: Card?) {
        titleField = field(getString(R.string.writing_card_title), card?.title, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        textField = field(getString(R.string.writing_card_text), card?.text, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        triggerField = field(getString(R.string.writing_card_trigger), card?.trigger, 0)
    }

    // ---------- views ----------
    private fun label(text: String) = editorLabel(text)

    private fun edit(value: String?, type: Int, multiLine: Boolean = false, changed: () -> Unit = { if (!busy) refresh() }) = EditText(this).apply {
        inputType = (if (type == InputType.TYPE_CLASS_NUMBER) type else InputType.TYPE_CLASS_TEXT or type) or
            (if (multiLine) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        if (!multiLine) isSingleLine = true else minLines = 2
        setText(value.orEmpty())
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = changed()
        })
    }

    private fun field(labelText: String, value: String?, type: Int, multiLine: Boolean = false): EditText {
        form.addView(label(labelText))
        return edit(value, type, multiLine).also { form.addView(it) }
    }

    /** quick options that wrap: a tap adds the option to the field or takes it out again */
    private fun options(options: List<String>, edit: EditText, single: Boolean): View {
        val row = WrapLayout(this)
        optionMarkers.add {
            val chosen = edit.text.split(',').map { it.trim().lowercase() }.toSet()
            for (i in 0 until row.childCount) (row.getChildAt(i) as TextView).let { markChip(it, it.text.toString().lowercase() in chosen) }
        }
        options.forEach { option ->
            row.addView(chip(option, false) {
                val items = edit.text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                if (single) { items.clear(); items.add(option) }
                else if (!items.removeAll { it.equals(option, true) }) items.add(option)
                edit.setText(items.joinToString(", "))
                edit.setSelection(edit.text.length)
            })
        }
        return row
    }

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit) = editorChip(text, selected) { onClick() }

    // ---------- content ----------
    private fun values(): Map<String, String> = fieldViews.mapValues { it.value.text.toString().trim() } +
        (CharacterMaker.NAME to titleField.text.toString().trim()) + (CharacterMaker.FORMAT to format.name) +
        (parentId?.let { mapOf(BibleMaker.PARENT to it, BibleMaker.ORDER to (partOrder ?: intent.getStringExtra(EXTRA_ORDER) ?: "0")) } ?: emptyMap())

    private fun refresh() {
        if (makerFields.isNotEmpty()) {
            val gender = gender()
            if (chipsGender != gender.lowercase()) {
                chipsGender = gender.lowercase()
                makerFields.forEach { fillChips(it) }
            }
            makerFields.forEach { f -> fieldRows[f.key]?.visibility = if (CharacterMaker.shows(f, gender)) View.VISIBLE else View.GONE }
            sections.forEach { s ->
                val count = makerFields.filter { it.key in s.keys && CharacterMaker.shows(it, gender) }
                    .sumOf { f -> fieldViews[f.key]?.text.toString().split(',').count { it.isNotBlank() } }
                s.header.text = (if (s.open) "▾ " else "▸ ") + getString(R.string.writing_card_section, s.name, count)
            }
        }
        optionMarkers.forEach { it() }
        if (kind != CardKind.CHARACTER || preview == null) return
        val values = values()
        val ageText = values[CharacterMaker.AGE].orEmpty()
        fieldViews[CharacterMaker.AGE]?.error =
            if (ageText.isNotEmpty() && CharacterMaker.adultAge(ageText) == null) getString(R.string.writing_card_adults) else null
        formatRow?.let { row ->
            row.removeAllViews()
            CharacterMaker.Format.entries.forEach { f -> row.addView(chip(f.label, f == format) { format = f; refresh() }) }
        }
        preview?.text = CharacterMaker.render(values, makerFields, format)
    }

    private fun text(values: Map<String, String>): String = when (kind) {
        CardKind.CHARACTER -> CharacterMaker.render(values, makerFields, format)
        CardKind.BIBLE -> if (parentId != null) BibleMaker.renderPart(titleField.text.toString().trim(), values, makerFields)
            else BibleMaker.render(titleField.text.toString().trim(), values, makerFields)
        CardKind.SNIPPET -> textField?.text.toString()
    }

    /** saves the card, returns false if it can't be saved like this */
    private fun save(fromButton: Boolean): Boolean {
        if (deleted || !::tagsField.isInitialized) return true // or locked, nothing was shown
        if (id != null && content() == clean) return true
        var values = values()
        val title = titleField.text.toString().trim()
        val empty = title.isEmpty() && values.filterKeys { it !in setOf(CharacterMaker.FORMAT, CharacterMaker.NAME, BibleMaker.PARENT, BibleMaker.ORDER) }
            .values.all { it.isEmpty() } &&
            (kind != CardKind.SNIPPET || textField?.text.isNullOrBlank())
        if (empty && id == null) return true
        val old = id?.let { Cards.get(this, it) } // pin, tags and last use are kept
        // and nothing in the card may say otherwise; leaving then keeps the card as it was
        if (kind != CardKind.SNIPPET && (kind == CardKind.CHARACTER && listOf(title, values[CharacterMaker.NAME].orEmpty()).any { AgeCheck.nameSaysUnderage(it) } ||
                CharacterMaker.saysUnderage((listOf(title) + values.values + Cards.parseTags(tagsField.text.toString())).joinToString("\n")))) {
            Toast.makeText(this, R.string.writing_card_adults, Toast.LENGTH_LONG).show()
            return false
        }
        if (kind == CardKind.CHARACTER && CharacterMaker.adultAge(values[CharacterMaker.AGE].orEmpty()) == null) {
            Toast.makeText(this, R.string.writing_card_adults, Toast.LENGTH_LONG).show()
            if (fromButton) {
                fieldViews[CharacterMaker.AGE]?.requestFocus()
                return false
            }
            // everyone is an adult: the age it had, or the lowest there is, so leaving doesn't lose the card
            val age = old?.fields?.get(CharacterMaker.AGE)?.takeIf { CharacterMaker.adultAge(it) != null } ?: CharacterMaker.MIN_AGE.toString()
            values = values + (CharacterMaker.AGE to age)
            ageReplaced = true
        } else ageReplaced = false
        val trigger = triggerField?.text?.toString()?.trim().orEmpty()
        if (fromButton && trigger.isNotEmpty()) {
            val other = Cards.load(this).firstOrNull { it.id != id && it.trigger.equals(trigger, true) }
            val problem = if (trigger.any { it.isWhitespace() }) getString(R.string.writing_card_trigger_space)
                else other?.let { getString(R.string.writing_card_trigger_used, it.title) }
            if (problem != null) {
                triggerField?.error = problem
                triggerField?.requestFocus()
                return false
            }
        }
        val text = text(values)
        val card = Card(
            id = id ?: java.util.UUID.randomUUID().toString(),
            kind = kind,
            title = title.ifEmpty { getString(R.string.writing_card_untitled) },
            text = text,
            fields = if (kind == CardKind.SNIPPET) emptyMap() else old?.fields.orEmpty() + values,
            cast = cast.toList(),
            trigger = trigger,
            pinned = old?.pinned ?: false,
            tags = Cards.parseTags(tagsField.text.toString()),
            lastUsed = old?.lastUsed ?: 0,
        )
        if (!WritingFiles.saved { Cards.save(this, card) }) return false
        id = card.id
        shown = card
        clean = content()
        when (kind) {
            CardKind.CHARACTER -> Names.learn(this, listOf(card.title))
            CardKind.BIBLE -> Names.learn(this, listOfNotNull(values["me"]))
            CardKind.SNIPPET -> Unit
        }
        return true
    }

    /** a copy to start a new card from this one */
    private fun duplicate() {
        if (!save(fromButton = true)) return
        val card = id?.let { Cards.get(this, it) } ?: return
        lateinit var copy: Card
        if (!WritingFiles.saved { copy = Cards.duplicate(this, card, getString(R.string.writing_card_copy_title, card.title)) }) return
        startActivity(Intent(this, CardEditActivity::class.java).putExtra(EXTRA_ID, copy.id).putExtra(EXTRA_KIND, kind.name))
        finish()
    }

    /** the text of the card to another app (a story bible with its characters) */
    private fun share() {
        if (!save(fromButton = true)) return
        val card = id?.let { Cards.get(this, it) } ?: return
        val text = Cards.pasteText(card, Cards.load(this))
        // Android closes the app when the intent is too large
        if (text.length > WritingFileProvider.MAX_EXTRA) return WritingFileProvider.share(this, card.title, "card.txt", text)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, card.title)
            .putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, card.title))
    }

    private fun makeScene(characters: List<Card>) {
        val names = cast.mapNotNull { id -> characters.firstOrNull { it.id == id }?.title }.take(Scene.MAX_PARTNERS)
        val state = Scenes.load(this)
        val scene = Scene(titleField.text.toString().trim().ifEmpty { Scenes.uniqueName(state, getString(R.string.writing_scene_default)) },
            fieldViews["me"]?.text?.toString()?.trim().orEmpty(), names)
        if (!WritingFiles.saved { Scenes.save(this, Scenes.withScene(state, scene)) }) return
        Toast.makeText(this, getString(R.string.writing_card_scene_made, scene.name), Toast.LENGTH_SHORT).show()
    }

    private fun confirmDelete() {
        val parts = id?.let { Cards.get(this, it) }?.takeIf { it.kind == CardKind.BIBLE }?.let { BibleMaker.parts(it, Cards.load(this)).size } ?: 0
        fun delete(withParts: Boolean) {
            id?.let { if (kind == CardKind.BIBLE) Cards.removeBible(this, it, withParts) else Cards.remove(this, it) }
            deleted = true
            finish()
        }
        val question = getString(R.string.writing_card_delete_confirm, titleField.text.toString().ifBlank { getString(R.string.writing_card_untitled) })
        val dialog = AlertDialog.Builder(this).setNegativeButton(android.R.string.cancel, null)
        if (parts == 0) dialog.setMessage(question).setPositiveButton(R.string.writing_card_delete) { _, _ -> delete(false) }
        else dialog.setMessage(question + "\n" + getString(R.string.writing_card_delete_parts, parts))
            .setPositiveButton(R.string.writing_card_delete_with_parts) { _, _ -> delete(true) }
            .setNeutralButton(R.string.writing_card_delete_keep_parts) { _, _ -> delete(false) }
        dialog.show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::tagsField.isInitialized) return // locked
        save(fromButton = false)
        outState.putBundle(EDITOR_STATE, Bundle().apply {
            putString(EXTRA_ID, id)
            if (!deleted && (content() != clean || ageReplaced)) putBundle(STATE_UNSAVED, unsaved())
        })
    }

    /** an age that is none was typed, the card has another one */
    private var ageReplaced = false

    /** all fields that are typed in */
    private fun allFields() = listOfNotNull(titleField, tagsField, textField, triggerField) + fieldViews.values

    /** what could not be saved, e.g. refused by the under-18 check; it goes to no file, as far as Android takes it */
    private fun unsaved(): Bundle? = Bundle().apply {
        putStringArrayList("texts", ArrayList(allFields().map { it.text.toString() }))
        putStringArrayList("cast", ArrayList(cast))
        putString("format", format.name)
    }.takeIf { allFields().sumOf { it.length() } < MAX_STATE }

    private fun restore(state: Bundle) {
        busy = true
        allFields().zip(state.getStringArrayList("texts").orEmpty()).forEach { (field, text) -> field.setText(text) }
        busy = false
        cast.clear()
        cast.addAll(state.getStringArrayList("cast").orEmpty())
        format = CharacterMaker.Format.entries.firstOrNull { it.name == state.getString("format") } ?: format
        chipsGender = null // all options again
        refresh()
    }

    // leaving keeps the changes
    override fun onPause() {
        super.onPause()
        save(fromButton = false)
    }

    companion object {
        private const val STATE_UNSAVED = "unsaved"
        /** Android closes apps that keep more than about 500000 characters */
        private const val MAX_STATE = 100_000
        const val EXTRA_ID = "card_id"
        const val EXTRA_KIND = "card_kind"
        /** a tag for a new card */
        const val EXTRA_TAG = "card_tag"

        const val EXTRA_PARENT = "card_parent"
        const val EXTRA_ORDER = "card_order"

        /** the fields of old story bibles (BibleMaker.fields has these and more) */
        val BIBLE_FIELDS = listOf(
            "setting" to "Setting and world",
            "place" to "Time and place",
            "tone" to "Genre and tone",
            "pov" to "POV and tense",
            "me" to "Your character",
            "relationships" to "Relationships",
            "rules" to "Rules and limits",
            "plot" to "Plot so far",
            "opening" to "Opening scenario",
            "notes" to "Notes",
        )
        val BIBLE_OPTIONS = mapOf(
            "tone" to listOf("romance", "smut", "slow burn", "fast burn", "dark", "fluff", "comedy", "drama", "fantasy", "sci-fi",
                "modern", "slice of life", "horror", "mystery", "college", "office"),
            "pov" to listOf("first person", "second person", "third person", "past tense", "present tense", "one paragraph replies",
                "long replies", "short replies"),
            "rules" to listOf("all characters are adults", "no godmodding", "don't speak for my character", "OOC in (( ))",
                "actions in *asterisks*", "consent is checked", "no limits", "fade to black"),
        )
    }
}
