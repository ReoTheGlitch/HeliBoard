// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import helium314.keyboard.latin.R

/** edits the scenes: the names that fill {me}, {her}, {other} and {them} in the sounds */
class SceneEditActivity : Activity() {
    private var scenes = mutableListOf<Scene>()
    private var active = 0
    private var focus = 0
    private lateinit var sceneRow: LinearLayout
    private lateinit var nameField: EditText
    private lateinit var meField: EditText
    private val partnerFields = mutableListOf<EditText>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (WritingLockActivity.guard(this)) return
        val state = Scenes.load(this)
        scenes = state.scenes.toMutableList()
        if (scenes.isEmpty()) scenes.add(Scene(getString(R.string.writing_scene_default)))
        active = state.active.coerceIn(0, scenes.lastIndex)
        focus = state.focus
        val padding = (16 * resources.displayMetrics.density).toInt()

        sceneRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        nameField = field(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        meField = field(InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        repeat(Scene.MAX_PARTNERS) { partnerFields.add(field(InputType.TYPE_TEXT_FLAG_CAP_WORDS)) }

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            addView(editorTitle("👥 " + getString(R.string.writing_scenes)))
            addView(TextView(this@SceneEditActivity).apply {
                setText(R.string.writing_scene_help)
                setPadding(0, 0, 0, padding / 2)
            })
            addView(HorizontalScrollView(this@SceneEditActivity).apply { addView(sceneRow) })
            addView(label(R.string.writing_scene_name)); addView(nameField)
            addView(label(R.string.writing_scene_me)); addView(meField)
            partnerFields.forEachIndexed { i, f ->
                addView(label(getString(R.string.writing_scene_partner, i + 1))); addView(f)
            }
            addView(Button(this@SceneEditActivity).apply {
                setText(R.string.writing_scene_delete)
                setOnClickListener { confirmDelete() }
            })
            addView(Button(this@SceneEditActivity).apply {
                setText(R.string.writing_save)
                setOnClickListener {
                    Toast.makeText(this@SceneEditActivity, R.string.writing_saved, Toast.LENGTH_SHORT).show()
                    finish()
                }
            })
        }
        setEditorContent(ScrollView(this).apply { addView(form) })
        title = getString(R.string.writing_scenes)
        show()
    }

    private fun field(capitalize: Int) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or capitalize
        isSingleLine = true
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
    }

    private fun label(id: Int) = label(getString(id))

    private fun show() {
        sceneRow.removeAllViews()
        scenes.forEachIndexed { i, scene ->
            sceneRow.addView(Button(this).apply {
                text = scene.name.ifBlank { getString(R.string.writing_scene_default) }
                isEnabled = i != active
                setOnClickListener { keep(); active = i; show() }
            })
        }
        sceneRow.addView(Button(this).apply {
            text = getString(R.string.writing_scene_new)
            setOnClickListener {
                keep()
                scenes.add(Scene(getString(R.string.writing_scene_default) + " " + (scenes.size + 1), scenes[active].me))
                active = scenes.lastIndex
                show()
            }
        })
        val scene = scenes[active]
        nameField.setText(scene.name)
        meField.setText(scene.me)
        partnerFields.forEachIndexed { i, f -> f.setText(scene.partners.getOrElse(i) { "" }) }
    }

    /** takes the fields into the scene */
    private fun keep() {
        // copy, so the id that links the story stays
        scenes[active] = scenes[active].copy(
            name = nameField.text.toString().trim(),
            me = meField.text.toString().trim(),
            partners = partnerFields.map { it.text.toString().trim() }.filter { it.isNotEmpty() }
        )
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_scene_delete_confirm, scenes[active].name))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_scene_delete) { _, _ ->
                scenes.removeAt(active)
                if (scenes.isEmpty()) scenes.add(Scene(getString(R.string.writing_scene_default)))
                active = active.coerceAtMost(scenes.lastIndex)
                show()
                Scenes.save(this, Scenes.State(scenes, active, 0))
            }
            .show()
    }

    override fun onPause() {
        super.onPause()
        keep()
        Scenes.save(this, Scenes.State(scenes, active, focus.coerceIn(0, maxOf(0, scenes[active].partners.lastIndex))))
        Names.learn(this, scenes[active].partners + scenes[active].me)
    }
}
