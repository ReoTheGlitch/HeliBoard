// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.view.View
import helium314.keyboard.latin.R

/**
 * Her side of the story: what each partner really thinks or wants now ([SceneStory.thoughts]). Only the user sees it, and
 * the AI, to colour how she acts; it is in no recap and in nothing else that goes into the chat.
 */
object HerThoughts {
    /** most characters the AI gets */
    const val BUDGET = 300

    /** what is thought in the scene of [state] as the AI gets it, the partner in focus first; empty without thoughts */
    fun forAi(state: Scenes.State, story: SceneStory, budget: Int = BUDGET): String {
        val partners = state.scene?.partners.orEmpty().filter { it.isNotBlank() }
        val her = state.scene?.partners?.getOrNull(state.focus)
        val out = StringBuilder()
        (listOfNotNull(her) + partners).distinct().forEach { name ->
            val thought = story.thoughts[name]?.trim()?.ifEmpty { null } ?: return@forEach
            val room = budget - out.length - name.length - 3
            if (room < 40) return@forEach
            if (out.isNotEmpty()) out.append('\n')
            out.append(name).append(": ").append(if (thought.length <= room) thought else thought.take(room - 1).substringBeforeLast(' ') + "…")
        }
        if (out.isEmpty()) return ""
        val me = state.scene?.me?.trim().orEmpty().ifEmpty { "The user" }
        return "What they secretly think. $me does not know it: nobody says or mentions it, it only colours how they act:\n$out"
    }

    /** all thoughts of the story, for the check of what the AI must not get */
    fun all(story: SceneStory) = story.thoughts.entries.joinToString("\n") { (name, thought) -> "$name: $thought" }
}

/** what [name] really thinks, or to add it; a tap changes it */
internal fun WritingToolsView.thoughtChip(name: String, story: SceneStory): View {
    val thought = story.thoughts[name]?.takeIf { it.isNotBlank() }
    return chip(if (thought == null) "+ 💭" else "💭 $thought", false, wrap = true) {
        editStory(StoryEditActivity.Kind.THOUGHT, person = name)
    }.apply { if (thought == null) contentDescription = context.getString(R.string.writing_thought_add, name) }
}
