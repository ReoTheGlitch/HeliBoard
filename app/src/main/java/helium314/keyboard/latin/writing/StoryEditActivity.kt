// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import helium314.keyboard.latin.R

/** adds or changes one thing of the story of a scene: an event, a piece of clothing, a place or a secret */
class StoryEditActivity : Activity() {
    enum class Kind { EVENT, CLOTHING, PLACE, SECRET }

    private lateinit var kind: Kind
    private lateinit var sceneId: String
    private var index = -1
    private var person = ""
    private lateinit var form: LinearLayout
    private val fields = mutableListOf<EditText>()
    private val checks = mutableListOf<CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kind = intent.getStringExtra(EXTRA_KIND)?.let { k -> Kind.entries.firstOrNull { it.name == k } } ?: return finish()
        sceneId = intent.getStringExtra(EXTRA_SCENE) ?: return finish()
        index = intent.getIntExtra(EXTRA_INDEX, -1)
        person = intent.getStringExtra(EXTRA_PERSON).orEmpty()
        val story = Story.loadAll(this)[sceneId] ?: SceneStory()
        val scene = Scenes.load(this).scenes.firstOrNull { it.id == sceneId }
        val restore = savedInstanceState == null
        val padding = (16 * resources.displayMetrics.density).toInt()
        form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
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
        }
        form.addView(Button(this).apply {
            setText(R.string.writing_save)
            setOnClickListener { if (save()) {
                Toast.makeText(this@StoryEditActivity, R.string.writing_saved, Toast.LENGTH_SHORT).show()
                finish()
            } }
        })
        if (exists) form.addView(Button(this).apply {
            setText(R.string.writing_card_delete)
            setOnClickListener { confirmDelete() }
        })
        setEditorContent(ScrollView(this).apply { addView(form) })
        fields.firstOrNull()?.requestFocus()
    }

    private fun title(id: Int) {
        form.addView(editorTitle(getString(id)))
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
    }

    private fun field(label: String, value: String?, multiLine: Boolean = false, number: Boolean = false) {
        form.addView(label(label))
        form.addView(EditText(this).apply {
            inputType = if (number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    (if (multiLine) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            isSingleLine = !multiLine
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            id = FIELD_ID + fields.size // kept when the screen turns
            if (value != null) { setText(value); setSelection(text.length) }
            fields.add(this)
        })
    }

    private fun check(label: String, checked: Boolean) {
        form.addView(CheckBox(this).apply {
            text = label
            isChecked = checked
            id = CHECK_ID + checks.size
            checks.add(this)
        })
    }

    private fun text(i: Int) = fields[i].text.toString().replace('\n', ' ').trim()

    /** puts the form into the story; false when something needed is empty */
    private fun save(): Boolean {
        val first = text(0)
        when (kind) {
            Kind.EVENT -> {
                if (first.isEmpty()) return false
                Story.update(this, sceneId) { it.copy(recap = it.recap.with(index, first)) }
            }
            Kind.CLOTHING -> {
                if (first.isEmpty()) return false
                val item = Clothing(first, checks[0].isChecked)
                Story.update(this, sceneId) { s -> s.copy(wearing = s.wearing + (person to s.wearing[person].orEmpty().with(index, item))) }
            }
            Kind.PLACE -> Story.update(this, sceneId) { s ->
                s.copy(places = if (first.isEmpty()) s.places - person else s.places + (person to first))
            }
            Kind.SECRET -> {
                if (first.isEmpty()) return false
                val secret = Secret(first, checks.filter { it.isChecked }.map { it.text.toString() })
                Story.update(this, sceneId) { it.copy(secrets = it.secrets.with(index, secret)) }
            }
        }
        return true
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_card_delete_confirm, text(0)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_card_delete) { _, _ ->
                Story.update(this, sceneId) { s ->
                    when (kind) {
                        Kind.EVENT -> s.copy(recap = s.recap.without(index))
                        Kind.CLOTHING -> s.copy(wearing = s.wearing + (person to s.wearing[person].orEmpty().without(index)))
                        Kind.PLACE -> s
                        Kind.SECRET -> s.copy(secrets = s.secrets.without(index))
                    }
                }
                finish()
            }
            .show()
    }

    companion object {
        const val EXTRA_SCENE = "scene"
        const val EXTRA_KIND = "kind"
        const val EXTRA_INDEX = "index"
        const val EXTRA_PERSON = "person"
        private const val FIELD_ID = 0x5100
        private const val CHECK_ID = 0x5200

        /** the list with [item] at [index], or added at the end for a new one (-1) */
        fun <T> List<T>.with(index: Int, item: T): List<T> =
            if (index in indices) toMutableList().also { it[index] = item } else this + item

        fun <T> List<T>.without(index: Int): List<T> = filterIndexed { i, _ -> i != index }
    }
}
