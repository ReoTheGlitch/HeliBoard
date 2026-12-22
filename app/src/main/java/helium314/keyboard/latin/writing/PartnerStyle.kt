// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.widget.LinearLayout
import helium314.keyboard.latin.R
import java.util.Locale

/** one part of how the user writes to a partner; only one of each [group] is chosen, [prompt] tells it to the AI */
enum class WriteStyle(val labelId: Int, val prompt: String, val group: String? = null) {
    SHORT(R.string.writing_write_short, "short messages, a few words each", "length"),
    LONG(R.string.writing_write_long, "longer messages, 30 to 35 words each", "length"),
    LOWERCASE(R.string.writing_write_lowercase, "all in lowercase"),
    NO_PUNCTUATION(R.string.writing_write_no_punctuation, "without punctuation"),
    EMOJI(R.string.writing_write_emoji, "with a few emoji", "emoji"),
    NO_EMOJI(R.string.writing_write_no_emoji, "never with emoji", "emoji"),
    ROMANTIC(R.string.writing_write_romantic, "romantic"),
    SWEET(R.string.writing_write_sweet, "sweet and caring"),
    PLAYFUL(R.string.writing_write_playful, "playful and teasing"),
    DIRTY(R.string.writing_write_dirty, "dirty and explicit"),
    DOMINANT(R.string.writing_write_dominant, "confident and in charge"),
}

/** How the user writes to each partner ([Partner.style]); without one nothing is said about it and nothing changed. */
object PartnerStyle {
    /** [style] with [part] added or removed */
    fun toggle(style: Set<WriteStyle>, part: WriteStyle): Set<WriteStyle> =
        if (part in style) style - part
        else style.filterTo(LinkedHashSet()) { part.group == null || it.group != part.group } + part

    /** the style with its parts that change a text itself, see [TextingStyle]; they can be left to no AI model */
    fun apply(style: Set<WriteStyle>, text: String, locale: Locale): String {
        var out = text
        if (WriteStyle.LOWERCASE in style) out = TextingStyle.lowercase(out, locale)
        if (WriteStyle.NO_PUNCTUATION in style) out = TextingStyle.noPunctuation(out)
        return out
    }

    /** whether [write] would do something to a text */
    fun canWrite(style: Set<WriteStyle>) = style.any { it == WriteStyle.LOWERCASE || it == WriteStyle.NO_PUNCTUATION || it == WriteStyle.EMOJI }

    /** [apply] on a text of the user, and emoji */
    fun write(style: Set<WriteStyle>, text: String, locale: Locale): String =
        apply(style, text, locale).let { if (WriteStyle.EMOJI in style) TextingStyle.emojiHeavy(it) else it }

    /** "How Jake writes to Mia: …", empty without a style; without [spicy] nothing dirty */
    fun forAi(style: Set<WriteStyle>, me: String, her: String, spicy: Boolean): String {
        val parts = style.sorted().filter { spicy || it != WriteStyle.DIRTY }
        if (parts.isEmpty()) return ""
        return "How ${me.trim().ifEmpty { "the user" }} writes to ${her.trim().ifEmpty { "her" }}, more important than the style and length named above: " +
            parts.joinToString(", ") { it.prompt } + "."
    }

    /**
     * the real partner who is written with in [app], when {her} of [state] is someone else (another one of a group was
     * asked for) the partner with her name
     */
    fun partner(context: Context, state: Scenes.State, app: String?): Partner? {
        val current = QuickSwitch.current(context, app)
        val her = state.scene?.partners?.getOrNull(state.focus)?.takeIf { it.isNotBlank() } ?: return current
        // a partner whose scene has another name for her
        if (current != null && (Names.isSame(current.name, her) || QuickSwitch.indexOf(state.scene, current.name) < 0)) return current
        return Names.matching(her, Partners.load(context)) { listOf(it.name) }.firstOrNull()
    }
}

/** the chips to choose the style in the editor of a partner */
internal fun PartnerEditActivity.addStyleChips(form: LinearLayout, style: () -> Set<WriteStyle>, onChange: (Set<WriteStyle>) -> Unit) {
    form.addView(editorLabel(getString(R.string.writing_write_style)))
    val flow = WrapLayout(this)
    WriteStyle.entries.forEach { part ->
        flow.addView(editorChip(getString(part.labelId), part in style()) {
            onChange(PartnerStyle.toggle(style(), part))
            // short is off when long is chosen
            WriteStyle.entries.forEachIndexed { i, other -> markChip(flow.getChildAt(i) as android.widget.TextView, other in style()) }
        })
    }
    form.addView(flow)
}

/** the button that writes the text in the style for the partner now, null when there is none */
internal fun WritingToolsView.partnerStyleButton(): Pair<String, () -> Unit>? {
    val partner = QuickSwitch.current(context, packageName())?.takeIf { PartnerStyle.canWrite(it.style) } ?: return null
    return "💬 " + context.getString(R.string.writing_write_for, partner.name) to {
        transform(paragraph = true) { PartnerStyle.write(partner.style, it, locale()) }
    }
}

/** "short · all lowercase", for the notes of a partner */
internal fun WritingToolsView.styleText(partner: Partner) = partner.style.sorted().joinToString(" · ") { context.getString(it.labelId) }
