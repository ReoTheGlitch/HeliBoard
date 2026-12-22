// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.widget.LinearLayout
import helium314.keyboard.latin.R

/** who had the attention in a scene with several partners, so nobody is forgotten. See [SceneStory.turns] */
object Turns {
    private const val KEPT = 60

    fun partners(scene: Scene?): List<String> = scene?.partners.orEmpty().filter { it.isNotBlank() }.distinct()

    /** turns only matter with two or more partners */
    fun isGroup(scene: Scene?) = partners(scene).size > 1

    /** [name] has the attention now */
    fun take(story: SceneStory, name: String): SceneStory =
        if (story.turns.lastOrNull() == name) story.copy(feelings = story.feelings.copy(turnRun = story.feelings.turnRun + 1))
        else story.copy(turns = (story.turns + name).takeLast(KEPT), feelings = story.feelings.copy(turnRun = 0))

    /** how many turns ago [name] had hers, 0 is now; null when she had none */
    fun ago(story: SceneStory, name: String): Int? = story.turns.lastIndexOf(name).takeIf { it >= 0 }?.let { story.turns.lastIndex - it }

    /** who waits longest: without a turn yet, in the order of the scene, else the oldest turn */
    fun next(scene: Scene?, story: SceneStory): String? =
        partners(scene).maxByOrNull { ago(story, it) ?: Int.MAX_VALUE }?.takeIf { ago(story, it) != 0 }

    /** whether [name] was left out: the others had more turns since than it takes to go around once */
    fun isWaiting(scene: Scene?, story: SceneStory, name: String): Boolean {
        val partners = partners(scene)
        if (partners.size < 2 || name !in partners) return false
        return (ago(story, name) ?: story.turns.size) > partners.size
    }
}

/** the partners with how long ago each had her turn, a tap gives it to her and points {her} to her */
internal fun WritingToolsView.showTurns(state: Scenes.State, story: SceneStory) {
    val scene = state.scene
    if (!Turns.isGroup(scene)) return
    fun take(name: String) {
        Story.change(context) { Turns.take(it, name) }
        val now = Scenes.load(context) // the scene got an id if it had none
        val focus = now.scene?.partners?.indexOf(name) ?: -1
        if (focus >= 0 && focus != now.focus) Scenes.save(context, now.copy(focus = focus))
        showTab(WritingToolsView.Tab.STORY)
    }
    heading(R.string.writing_turns)
    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    Turns.partners(scene).forEach { name ->
        val label = when (val ago = Turns.ago(story, name)) {
            null -> context.getString(R.string.writing_turns_none, name)
            0 -> context.getString(R.string.writing_turns_now, name)
            else -> context.getString(R.string.writing_turns_ago, name, ago)
        }
        row.addView(chip((if (Turns.isWaiting(scene, story, name)) "⏳ " else "") + label, story.turns.lastOrNull() == name) { take(name) }, rowParams())
    }
    Turns.next(scene, story)?.let { next -> row.addView(chip(context.getString(R.string.writing_turns_next), false) { take(next) }, rowParams()) }
    if (story.turns.isNotEmpty()) row.addView(chip(context.getString(R.string.writing_turns_reset), false) {
        Story.change(context) { it.copy(turns = emptyList(), feelings = it.feelings.copy(turnRun = 0)) }
        showTab(WritingToolsView.Tab.STORY)
    }, rowParams())
    addRow(row)
}
