// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.widget.LinearLayout
import helium314.keyboard.latin.R
import java.util.UUID

/**
 * Makes a new scene with a story that is there already: "What if?" from the current scene, "Continue from here" from a
 * chapter of the [Diary]. The copy has an id of its own, so nothing that is changed in one shows up in the other.
 */
object SceneCopy {
    /** copies the active scene and its story and makes the copy the active one in [app] */
    fun whatIf(context: Context, app: String?): Scene {
        val id = Story.sceneId(context, Scenes.load(context).active) // the copy keeps it to find the way back
        val state = Scenes.load(context)
        val scene = state.scenes.first { it.id == id }
        return add(context, scene, Story.of(context, scene), context.getString(R.string.writing_what_if_name), state.focus, app)
    }

    /**
     * Adds a scene like [original] (which may be gone by now) with [story] and makes it the active one in [app]. The name
     * is the one of the original in [nameFormat].
     */
    fun add(context: Context, original: Scene, story: SceneStory, nameFormat: String, focus: Int, app: String?): Scene {
        val state = Scenes.load(context)
        val index = state.scenes.indexOfFirst { it.id == original.id }
        // the original may have another name than when the chapter was saved
        val current = state.scenes.getOrNull(index)?.name ?: original.name
        val formats = listOf(R.string.writing_what_if_name, R.string.writing_continued_name).map { context.getString(it) }
        val name = name(state.scenes, current.ifBlank { context.getString(R.string.writing_scene_default) }, nameFormat, formats)
        val scene = original.copy(name = name, id = UUID.randomUUID().toString(), from = original.id,
            fromName = original.fromName.ifEmpty { original.name })
        // the story first: a scene without its story would be worse than a story without its scene
        Story.update(context, scene.id) { story }
        // next to the original in the list
        val place = if (index >= 0) index + 1 else state.scenes.size
        Scenes.save(context, Scenes.cleaned(Scenes.State(state.scenes.toMutableList().also { it.add(place, scene) }, place, focus)))
        // whoever is linked to the original by its name also runs in the copy, else choosing her would leave the copy
        if (current.isNotBlank()) Partners.load(context)
            .filter { p -> p.scenes.any { it.trim().equals(current.trim(), true) } && name !in p.scenes }
            .forEach { p -> Partners.save(context, p.copy(scenes = p.scenes + name)) }
        remember(context, app)
        return scene
    }

    /** the active scene is the one of [app] now, and the one last used with the partner written with there */
    fun remember(context: Context, app: String?) {
        StoryApps.remember(context, app)
        QuickSwitch.onClose(context, app)
    }

    /**
     * [name] in [format], with a number when there is one already: "Rent (what if) 2". When [name] is the one of a copy
     * already (made with one of [formats]), what was added to it is not added again.
     */
    fun name(scenes: List<Scene>, name: String, format: String, formats: List<String>): String {
        val plain = formats.fold(name.trim()) { n, f ->
            Regex(f.split("%s").joinToString("(.+)") { if (it.isEmpty()) "" else Regex.escape(it) } + "( \\d+)?").matchEntire(n)?.groupValues?.get(1) ?: n
        }
        // partners are linked to scenes by name, in any case
        val names = scenes.map { it.name.trim().lowercase() }.toSet()
        val new = format.format(plain)
        return generateSequence(1) { it + 1 }.map { if (it == 1) new else "$new $it" }.first { it.lowercase() !in names }
    }

    /** [state] with the scene that the active one is a copy of, and the same partner; null when it is none or that one is gone */
    fun original(state: Scenes.State): Scenes.State? {
        val from = state.scene?.from?.takeIf { it.isNotEmpty() } ?: return null
        val index = state.scenes.indexOfFirst { it.id == from }.takeIf { it >= 0 } ?: return null
        val focus = state.scenes[index].partners.indexOf(state.scene?.partners?.getOrNull(state.focus)).coerceAtLeast(0)
        return state.copy(active = index, focus = focus)
    }
}

/** "What if?", and in a copy the way back to the scene it was made from */
internal fun WritingToolsView.addWhatIfChips(row: LinearLayout, state: Scenes.State) {
    if (state.scene == null) return
    SceneCopy.original(state)?.let { original ->
        row.addView(chip("↩ " + original.scene?.name.orEmpty().ifBlank { context.getString(R.string.writing_scene_default) }, false) {
            Scenes.save(context, original)
            showStoryTop()
        }, rowParams())
    }
    row.addView(chip(context.getString(R.string.writing_what_if), false) {
        val old = Scenes.load(context).scene?.name.orEmpty().ifBlank { context.getString(R.string.writing_scene_default) }
        val copy = SceneCopy.whatIf(context, packageName())
        toast(context.getString(R.string.writing_what_if_made, copy.name, old))
        showStoryTop() // the name of the scene is there
    }, rowParams())
}

internal fun WritingToolsView.addWhatIfRow(state: Scenes.State) {
    if (state.scene == null) return
    addRow(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }.also { addWhatIfChips(it, state) })
}
