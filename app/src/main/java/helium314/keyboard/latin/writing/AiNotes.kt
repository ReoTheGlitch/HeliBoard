// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import java.util.Locale

/**
 * What the AI keeps in mind when it writes something new for a scene, besides the cards and how the people talk;
 * [style] is how the user writes to the partner, [teasing] is set while a slow burn keeps it from being explicit
 */
class AiNotes(val text: String = "", val style: Set<WriteStyle> = emptySet(), val teasing: Boolean = false,
              private val her: String = "", private val group: GroupChat.Now? = null, private val spicy: Boolean = true) {
    /** whether they say that someone is under 18, also with a name like "Mia 16" */
    val involvesMinors get() = LlmPrompts.involvesMinors(text) || AgeCheck.nameSaysUnderage(her)

    /** an idea or reply of the AI the way the user writes to her; small models don't keep to it */
    fun styled(line: String, locale: Locale) =
        if (group != null) HerTexting.apply(group.card, line, locale, group.hot, spicy) else PartnerStyle.apply(style, line, locale)

    companion object {
        /** the notes for the scene and the partner in focus of [state], written in [app]; with [group] it is she who talks, not the user's character */
        fun of(context: Context, state: Scenes.State, app: String?, spicy: Boolean, group: GroupChat.Now? = null): AiNotes {
            val scene = state.scene
            val story = Story.of(context, scene)
            val partner = PartnerStyle.partner(context, state, app)
            val style = if (group != null) emptySet() else partner?.style.orEmpty()
            val her = scene?.partners?.getOrNull(state.focus)?.takeIf { it.isNotBlank() } ?: partner?.name.orEmpty()
            val burn = SlowBurn.of(context, state, story)?.takeIf { it.teasing }
            val parts = listOf(HerThoughts.forAi(state, story), Meters.forAi(state, story), PartnerStyle.forAi(style, scene?.me.orEmpty(), her, spicy && burn == null),
                burn?.let { SlowBurn.forAi(it.heat) }.orEmpty())
            return AiNotes(parts.filter { it.isNotEmpty() }.joinToString("\n\n"), style, burn != null, her, group, spicy)
        }

        /** what is left of [budget] for the cards, at least half of it */
        fun room(budget: Int, voices: String, notes: AiNotes) = maxOf(budget / 2, budget - voices.length - notes.text.length)
    }
}
