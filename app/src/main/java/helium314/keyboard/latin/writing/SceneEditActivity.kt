// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.ScrollView
import helium314.keyboard.latin.R
import java.util.UUID

/** edits the scenes: the names that fill {me}, {her}, {other} and {them} in the sounds. Leaving keeps the changes. */
class SceneEditActivity : Activity() {
    /** the scenes as they were read or saved last, to see what was changed here and what elsewhere */
    private var base = listOf<Scene>()
    private var scenes = mutableListOf<Scene>()
    private var active = 0
    private var focus = 0
    private lateinit var sceneChips: WrapLayout
    private lateinit var nameField: EditText
    private lateinit var meField: EditText
    private val partnerFields = mutableListOf<EditText>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (WritingLockActivity.guard(this)) return
        val form = editorForm()
        form.addView(editorTitle("👥 " + getString(R.string.writing_scenes)))
        form.addView(editorHelp(getString(R.string.writing_scene_help)))
        sceneChips = WrapLayout(this).also { form.addView(it) }
        fun field(label: String, capitalize: Int): EditText {
            form.addView(editorLabel(label))
            return EditText(this).apply {
                inputType = InputType.TYPE_CLASS_TEXT or capitalize
                isSingleLine = true
                isSaveEnabled = false // the scenes are saved when leaving
            }.also { form.addView(it) }
        }
        nameField = field(getString(R.string.writing_scene_name), InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        meField = field(getString(R.string.writing_scene_me), InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        repeat(Scene.MAX_PARTNERS) {
            partnerFields.add(field(getString(R.string.writing_scene_partner, it + 1), InputType.TYPE_TEXT_FLAG_CAP_WORDS))
        }
        setEditorContent(ScrollView(this).apply { addView(form) },
            EditorAction(getString(R.string.writing_scene_delete)) { confirmDelete() },
            EditorAction(getString(R.string.writing_save), primary = true) { leave() })
        onEditorBack { leave() }
        title = getString(R.string.writing_scenes)
        read()
    }

    /** the saved scenes; all get an id, which links them to their story and tells them apart here */
    private fun read() {
        val state = Scenes.load(this)
        scenes = state.scenes.ifEmpty { listOf(Scene(getString(R.string.writing_scene_default))) }.map { withId(it) }.toMutableList()
        active = state.active.coerceIn(0, scenes.lastIndex)
        focus = state.focus
        base = scenes.toList()
        if (scenes != state.scenes) Scenes.save(this, Scenes.State(scenes, active, focus))
        show()
    }

    // changed elsewhere while this was in the background
    override fun onRestart() {
        super.onRestart()
        if (!unsaved) read()
    }

    private fun withId(scene: Scene) = if (scene.id.isEmpty()) scene.copy(id = UUID.randomUUID().toString()) else scene

    private fun show() {
        sceneChips.removeAllViews()
        scenes.forEachIndexed { i, scene ->
            sceneChips.addView(editorChip(scene.name.ifBlank { getString(R.string.writing_scene_default) }, i == active) {
                keep(); active = i; focus = 0; show()
            })
        }
        sceneChips.addView(editorChip(getString(R.string.writing_scene_new), false) {
            keep()
            val name = Scenes.uniqueName(Scenes.State(scenes, active, focus), getString(R.string.writing_scene_default))
            scenes.add(withId(Scene(name, scenes[active].me)))
            active = scenes.lastIndex
            focus = 0
            show()
        })
        val scene = scenes[active]
        nameField.setText(scene.name)
        meField.setText(scene.me)
        partnerFields.forEachIndexed { i, f -> f.setText(scene.partners.getOrElse(i) { "" }) }
    }

    /** takes the fields into the scene; its story gets the new names */
    private fun keep() {
        val old = scenes[active]
        val me = meField.text.toString().trim()
        val partners = partnerFields.map { it.text.toString().trim() }
        // copy, so the id that links the story stays
        scenes[active] = old.copy(name = nameField.text.toString().trim(), me = me, partners = partners.filter { it.isNotEmpty() }.distinct())
        focus = Scenes.movedFocus(old.partners, scenes[active].partners, focus)
        val names = Scenes.renamed(listOf(old.me) + List(Scene.MAX_PARTNERS) { old.partners.getOrElse(it) { "" } }, listOf(me) + partners)
        // the partners of the partners tab know their scenes by name
        val name = scenes[active].name
        if (name != old.name && name.isNotEmpty() && old.name.isNotEmpty() && scenes.none { it.name == old.name })
            renames.add {
                Partners.load(this).filter { old.name in it.scenes }.forEach { p ->
                    Partners.save(this, p.copy(scenes = p.scenes.map { if (it == old.name) name else it }.distinct()))
                }
            }
        if (names.isNotEmpty() && old.id in Story.loadAll(this)) renames.add { Story.update(this, old.id, count = false) { Story.withNames(it, names) } }
        // in their order, the rest is tried again when there is space
        while (renames.isNotEmpty() && WritingFiles.saved(renames[0])) renames.removeAt(0)
    }

    /** the new names that the partners and stories don't have yet */
    private val renames = mutableListOf<() -> Unit>()

    /** going back keeps the changes; asks when they can't be saved */
    private fun leave() {
        keep()
        if (save()) finish() else confirmDiscard { discarded = true; finish() }
    }
    private var discarded = false
    private var unsaved = false

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    /** false when there is no space for it */
    private fun save(): Boolean {
        unsaved = true
        val id = scenes[active].id
        val merged = Scenes.merge(base, scenes, Scenes.load(this).scenes.map { withId(it) })
        val index = merged.indexOfFirst { it.id == id }.coerceAtLeast(0)
        if (!WritingFiles.saved { Scenes.save(this, Scenes.State(merged, index, focus.coerceIn(0, maxOf(0, merged[index].partners.lastIndex)))) }) return false
        scenes = merged.toMutableList()
        base = merged
        active = index
        unsaved = renames.isNotEmpty()
        return !unsaved
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_scene_delete_confirm, scenes[active].name))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_scene_delete) { _, _ ->
                scenes.removeAt(active)
                if (scenes.isEmpty()) scenes.add(withId(Scene(getString(R.string.writing_scene_default))))
                active = active.coerceAtMost(scenes.lastIndex)
                focus = 0
                save()
                show()
            }
            .show()
    }

    override fun onPause() {
        super.onPause()
        if (scenes.isEmpty() || discarded) return // or locked, nothing was shown
        keep()
        save()
        Names.learn(this, scenes[active].partners + scenes[active].me)
    }
}
