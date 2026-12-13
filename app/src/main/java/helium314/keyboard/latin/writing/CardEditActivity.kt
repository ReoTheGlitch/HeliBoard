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
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R

/**
 * Makes and edits a card: the character maker (fields with quick options, four text formats), a story bible (with its
 * characters) or a snippet. Leaving keeps the changes; only the delete button removes a card.
 */
class CardEditActivity : Activity() {
    private lateinit var kind: CardKind
    private var id: String? = null
    private var deleted = false
    private val fieldViews = linkedMapOf<String, EditText>()
    private val fieldRows = mutableMapOf<String, View>()
    private var makerFields = emptyList<CharacterMaker.Field>()
    private var format = CharacterMaker.Format.LIST
    private val cast = mutableListOf<String>()
    private lateinit var titleField: EditText
    private lateinit var tagsField: EditText
    private var textField: EditText? = null
    private var triggerField: EditText? = null
    private var preview: TextView? = null
    private var formatRow: LinearLayout? = null
    private lateinit var form: LinearLayout
    /** mark the chosen quick options */
    private val optionMarkers = mutableListOf<() -> Unit>()
    private val density get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // after a restart, the card saved when leaving
        val card = (savedInstanceState?.getString(EXTRA_ID) ?: intent.getStringExtra(EXTRA_ID))?.let { Cards.get(this, it) }
        id = card?.id
        kind = card?.kind ?: CardKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: CardKind.SNIPPET
        val pad = (16 * density).toInt()
        form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad * 2) }
        form.addView(TextView(this).apply {
            text = kind.icon + " " + getString(when (kind) {
                CardKind.CHARACTER -> R.string.writing_card_character
                CardKind.BIBLE -> R.string.writing_card_bible
                CardKind.SNIPPET -> R.string.writing_card_snippet
            })
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(0, 0, 0, pad / 2)
        })
        when (kind) {
            CardKind.CHARACTER -> characterForm(card)
            CardKind.BIBLE -> bibleForm(card)
            CardKind.SNIPPET -> snippetForm(card)
        }
        // tags for every kind, to find the card in the cards tab; the tags of the other cards to tap
        tagsField = field(getString(R.string.writing_card_tags), card?.tags?.joinToString(", ") ?: intent.getStringExtra(EXTRA_TAG), 0)
        Cards.allTags(Cards.load(this)).takeIf { it.isNotEmpty() }?.let { form.addView(options(it, tagsField, single = false)) }
        form.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, pad, 0, 0)
            addView(Button(this@CardEditActivity).apply {
                setText(R.string.writing_save)
                setOnClickListener { if (save(fromButton = true)) finish() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@CardEditActivity).apply {
                setText(R.string.writing_card_delete)
                setOnClickListener { confirmDelete() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        })
        form.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Button(this@CardEditActivity).apply {
                setText(R.string.writing_card_duplicate)
                setOnClickListener { duplicate() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@CardEditActivity).apply {
                setText(R.string.writing_card_share)
                setOnClickListener { share() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        })
        setEditorContent(ScrollView(this).apply { addView(form) })
        refresh()
    }

    // ---------- forms ----------
    private fun characterForm(card: Card?) {
        makerFields = CharacterMaker.fields(this)
        val values = card?.fields.orEmpty()
        format = CharacterMaker.Format.entries.firstOrNull { it.name == values[CharacterMaker.FORMAT] } ?: CharacterMaker.Format.LIST
        titleField = field(getString(R.string.writing_card_name), values[CharacterMaker.NAME] ?: card?.title, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        makerFields.forEach { f ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            row.addView(label(if (f.key == CharacterMaker.AGE) getString(R.string.writing_card_age) else f.label))
            val edit = edit(values[f.key], if (f.key == CharacterMaker.AGE) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                multiLine = f.key == "backstory")
            if (f.key == CharacterMaker.AGE) edit.hint = "${CharacterMaker.MIN_AGE}+"
            row.addView(edit)
            if (f.options.isNotEmpty()) row.addView(options(f.options, edit, single = f.key == CharacterMaker.GENDER))
            form.addView(row)
            fieldViews[f.key] = edit
            fieldRows[f.key] = row
        }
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
        titleField = field(getString(R.string.writing_card_title), card?.title, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        BIBLE_FIELDS.forEach { (key, labelText) ->
            val edit = field(labelText, values[key], InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = key != "me")
            BIBLE_OPTIONS[key]?.let { form.addView(options(it, edit, single = false)) }
            fieldViews[key] = edit
        }
        cast.addAll(card?.cast.orEmpty())
        form.addView(label(getString(R.string.writing_card_cast)))
        val characters = Cards.load(this).filter { it.kind == CardKind.CHARACTER }
        if (characters.isEmpty()) form.addView(TextView(this).apply { setText(R.string.writing_card_no_characters) })
        val castRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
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
        form.addView(HorizontalScrollView(this).apply { addView(castRow) })
        if (characters.isNotEmpty()) form.addView(Button(this).apply {
            setText(R.string.writing_card_make_scene)
            setOnClickListener { makeScene(characters) }
        })
    }

    private fun snippetForm(card: Card?) {
        titleField = field(getString(R.string.writing_card_title), card?.title, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        textField = field(getString(R.string.writing_card_text), card?.text, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        triggerField = field(getString(R.string.writing_card_trigger), card?.trigger, 0)
    }

    // ---------- views ----------
    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        alpha = 0.75f
        setPadding(0, (14 * density).toInt(), 0, 0)
    }

    private fun edit(value: String?, type: Int, multiLine: Boolean = false) = EditText(this).apply {
        inputType = (if (type == InputType.TYPE_CLASS_NUMBER) type else InputType.TYPE_CLASS_TEXT or type) or
            (if (multiLine) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        if (!multiLine) isSingleLine = true else minLines = 2
        setText(value.orEmpty())
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        })
    }

    private fun field(labelText: String, value: String?, type: Int, multiLine: Boolean = false): EditText {
        form.addView(label(labelText))
        return edit(value, type, multiLine).also { form.addView(it) }
    }

    /** quick options: a tap adds the option to the field or takes it out again */
    private fun options(options: List<String>, edit: EditText, single: Boolean): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        optionMarkers.add {
            val chosen = edit.text.split(',').map { it.trim().lowercase() }.toSet()
            for (i in 0 until row.childCount) (row.getChildAt(i) as TextView).let { mark(it, it.text.toString().lowercase() in chosen) }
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
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        val pad = (12 * density).toInt()
        setPadding(pad, 0, pad, 0)
        mark(this, selected)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (36 * density).toInt())
            .apply { setMargins((4 * density).toInt(), (6 * density).toInt(), (4 * density).toInt(), 0) }
        setOnClickListener { onClick() }
    }

    private fun mark(chip: TextView, selected: Boolean) {
        val color = chip.currentTextColor
        chip.background = GradientDrawable().apply {
            cornerRadius = 8 * density
            setColor(if (selected) ColorUtils.setAlphaComponent(color, 60) else Color.TRANSPARENT)
            setStroke(maxOf(1, density.toInt()), ColorUtils.setAlphaComponent(color, if (selected) 160 else 70))
        }
    }

    // ---------- content ----------
    private fun values(): Map<String, String> = fieldViews.mapValues { it.value.text.toString().trim() } +
        (CharacterMaker.NAME to titleField.text.toString().trim()) + (CharacterMaker.FORMAT to format.name)

    private fun refresh() {
        optionMarkers.forEach { it() }
        if (kind != CardKind.CHARACTER || preview == null) return
        val values = values()
        val gender = values[CharacterMaker.GENDER]
        makerFields.forEach { f -> fieldRows[f.key]?.visibility = if (CharacterMaker.shows(f, gender)) View.VISIBLE else View.GONE }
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
        CardKind.BIBLE -> buildString {
            append("Story: ").append(titleField.text.toString().trim())
            BIBLE_FIELDS.forEach { (key, labelText) ->
                values[key]?.takeIf { it.isNotEmpty() }?.let { append("\n").append(labelText).append(": ").append(it) }
            }
        }
        CardKind.SNIPPET -> textField?.text.toString()
    }

    /** saves the card, returns false if it can't be saved like this */
    private fun save(fromButton: Boolean): Boolean {
        if (deleted) return true
        var values = values()
        if (kind == CardKind.CHARACTER) {
            val age = values[CharacterMaker.AGE].orEmpty()
            if (age.isNotEmpty() && CharacterMaker.adultAge(age) == null) {
                if (fromButton) {
                    fieldViews[CharacterMaker.AGE]?.requestFocus()
                    Toast.makeText(this, R.string.writing_card_adults, Toast.LENGTH_LONG).show()
                    return false
                }
                values = values - CharacterMaker.AGE // only adults are kept
            }
        }
        val title = titleField.text.toString().trim()
        val text = text(values)
        val empty = title.isEmpty() && values.filterKeys { it != CharacterMaker.FORMAT && it != CharacterMaker.NAME }.values.all { it.isEmpty() } &&
            (kind != CardKind.SNIPPET || text.isBlank())
        if (empty && id == null) return true
        val old = id?.let { Cards.get(this, it) } // pin, tags and last use are kept
        val card = Card(
            id = id ?: java.util.UUID.randomUUID().toString(),
            kind = kind,
            title = title.ifEmpty { getString(R.string.writing_card_untitled) },
            text = text,
            fields = if (kind == CardKind.SNIPPET) emptyMap() else values,
            cast = cast.toList(),
            trigger = triggerField?.text?.toString()?.trim().orEmpty(),
            pinned = old?.pinned ?: false,
            tags = Cards.parseTags(tagsField.text.toString()),
            lastUsed = old?.lastUsed ?: 0,
        )
        id = card.id
        Cards.save(this, card)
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
        val copy = Cards.duplicate(this, card, getString(R.string.writing_card_copy_title, card.title))
        startActivity(Intent(this, CardEditActivity::class.java).putExtra(EXTRA_ID, copy.id).putExtra(EXTRA_KIND, kind.name))
        finish()
    }

    /** the text of the card to another app (a story bible with its characters) */
    private fun share() {
        if (!save(fromButton = true)) return
        val card = id?.let { Cards.get(this, it) } ?: return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, card.title)
            .putExtra(Intent.EXTRA_TEXT, Cards.pasteText(card, Cards.load(this)))
        startActivity(Intent.createChooser(send, card.title))
    }

    private fun makeScene(characters: List<Card>) {
        val names = cast.mapNotNull { id -> characters.firstOrNull { it.id == id }?.title }.take(Scene.MAX_PARTNERS)
        val state = Scenes.load(this)
        val scene = Scene(titleField.text.toString().trim().ifEmpty { getString(R.string.writing_scene_default) },
            fieldViews["me"]?.text?.toString()?.trim().orEmpty(), names)
        val scenes = state.scenes.filter { it.name != scene.name } + scene
        Scenes.save(this, Scenes.State(scenes, scenes.lastIndex, 0))
        Toast.makeText(this, getString(R.string.writing_card_scene_made, scene.name), Toast.LENGTH_SHORT).show()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_card_delete_confirm, titleField.text.toString().ifBlank { getString(R.string.writing_card_untitled) }))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_card_delete) { _, _ ->
                id?.let { Cards.remove(this, it) }
                deleted = true
                finish()
            }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        save(fromButton = false)
        outState.putString(EXTRA_ID, id)
    }

    // leaving keeps the changes
    override fun onPause() {
        super.onPause()
        save(fromButton = false)
    }

    companion object {
        const val EXTRA_ID = "card_id"
        const val EXTRA_KIND = "card_kind"
        /** a tag for a new card */
        const val EXTRA_TAG = "card_tag"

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
