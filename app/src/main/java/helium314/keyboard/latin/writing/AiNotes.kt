// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context

/** what the AI keeps in mind when it writes something new for a scene, besides the cards and how the people talk */
class AiNotes(val text: String = "") {
    companion object {
        /** the notes for the scene and the partner in focus of [state] */
        fun of(context: Context, state: Scenes.State): AiNotes {
            val story = Story.of(context, state.scene)
            return AiNotes(HerThoughts.forAi(state, story))
        }

        /** what is left of [budget] for the cards, at least half of it */
        fun room(budget: Int, voices: String, notes: AiNotes) = maxOf(budget / 2, budget - voices.length - notes.text.length)
    }
}
