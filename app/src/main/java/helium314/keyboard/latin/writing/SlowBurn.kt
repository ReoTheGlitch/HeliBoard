// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.widget.LinearLayout
import helium314.keyboard.latin.R

/**
 * Slow burn, turned on for a scene ([SceneStory.slowBurn]): while the heat of the partner in focus is low, the sounds, the
 * beats and the AI stay teasing. Only lines of the app itself are left out, in the lists as they come with it; what the
 * user wrote or typed is never touched.
 */
object SlowBurn {
    /** from this heat on the AI writes as always */
    const val OPEN = 3

    /** the spicy lists that are not just for from [OPEN] on; explicit lines in the early ones wait until then too */
    private val LISTS = mapOf(
        0 to listOf("Teasing", "Teasing check-ins (her)", "Teasing check-ins (him)", "Pet names", "Bratty (her)",
            "Scene starters (her)", "Scene starters (him)"),
        2 to listOf("Needy", "Sexting", "Possessive", "Praise (her)", "Praise (him)", "Brat taming (him)", "Edging and denial",
            "Rent and money (her)", "Rent and money (him)", "Lonely MILF (her)", "Tomboy (her)", "Neighbor (her)", "Mom's guilt (taboo, her)",
            "Trying to stay quiet", "Breathless words", "Undressing beats", "Phone and distance beats", "The morning after",
            "Kissing and foreplay (her)", "Kissing and foreplay (him)", "Lingerie and clothes", "Phone and voice (her)",
            "Phone and voice (him)", "Shower and bath", "Feet, legs and heels", "Rules and tasks (him)", "Rules and tasks (her)",
            "Almost caught (her)", "Almost caught (him)", "Hiding it (her)", "Hiding it (him)", "Morning after (taboo, her)",
            "Morning after (taboo, him)", "Client (him)", "Working for it (her)", "Mom's best friend (her)", "Girl talk (her)",
            "First time with a woman (her)", "Girlfriend (her)", "Wife (her)", "Ex (her)", "Best friend (her)",
            "Goth girl (her)", "Nerdy girl (her)", "Gamer girl (her)", "Gym girl (her)", "Shy girl (her)", "Party girl (her)",
            "Cougar (her)", "Widow (her)", "Boss (her)", "Landlady (her)", "Nurse (her)", "Maid (her)", "Waitress (her)",
            "Stripper (her)", "Cam girl (her)", "Country girl (her)", "Church lady (her)", "Rich girl (her)",
            "Crazy about you (her)"),
        4 to listOf("Rough", "Loud", "Rough (her)", "Rough (him)", "Filthy (her)", "Slutty (her)", "Degradation (him)", "Humiliation (her)",
            "Breeding (her)", "Breeding (him)", "Group (her)", "Group (him)", "Threesome (her)", "Threesome (him)", "Free use (her)",
            "Free use (him)", "Anal (her)", "Anal (him)", "Choking (her)", "Choking (him)", "Spanking (her)", "Spanking (him)",
            "Toys and bondage (her)", "Toys and bondage (him)", "CNC (her)", "CNC (him)", "Orgasm (her)", "Orgasm (him)",
            "Group beats", "Kink beats (her)", "Kink beats (him)",
            "Muffled and gagged", "Cumming sounds (her)", "Close and cumming (him)", "Cum play (her)", "Cum play (him)",
            "Squirting and overstimulation", "Strap-on and pegging (her)", "Strap-on and pegging (him)",
            "Milk and pregnant (her)", "Milk and pregnant (him)", "Primal and chase (her)", "Primal and chase (him)",
            "Pet play (her)", "Pet play (him)", "Chastity (her)", "Chastity (him)", "Facesitting and queening (her)",
            "Small cock teasing (her)", "Small cock teasing (him)", "Used and paid (her)", "Used and paid (him)",
            "Bimbo talk (her)", "Bimbo talk (him)", "Body writing and marks", "Mom and adult daughter (her)",
            "Couples night (her)", "After the threesome (her)"),
    )
    internal val HEAT_OF_LIST = LISTS.flatMap { (heat, names) -> names.map { it.lowercase() to heat } }.toMap()

    private val EXPLICIT = Regex("\\b(wet|hard|naked|nude|clit|nipples?|erect\\w*|moan\\w*|throat|inside (me|you|her)|touch(ing)? (myself|yourself)|" +
        "rid(e|ing) (me|you|him|her)|suck\\w*|thrust\\w*|orgasm\\w*|came|squirt\\w*|\\w*cum\\w*|\\w*sluts?|\\w*sleeve|fucked)\\b", RegexOption.IGNORE_CASE)

    internal fun isExplicit(line: String) = EXPLICIT.containsMatchIn(line) || HerVoice.CRUDE.containsMatchIn(line)

    /** from which heat each line of the app is shown, by the name of its list; only what is not always shown */
    private var heats: Map<String, Map<String, Int>>? = null
    /** made once, when it is needed first */
    private fun heats(context: Context) = heats ?: WritingLists.parse(WritingLists.defaults(context)).filter { it.nsfw }.associate { list ->
        val name = list.name.lowercase()
        val heat = HEAT_OF_LIST[name] ?: OPEN
        name to list.entries.associateWith { if (heat < OPEN && isExplicit(it)) OPEN else heat }.filterValues { it > 0 }
    }.also { heats = it }

    /** where everything was asked to be shown: the scene, the partner and the heat, so it ends when one changes */
    private var liftedAt: String? = null

    /** the slow burn of the scene now, [heat] is that of the partner in focus */
    class Now internal constructor(val heat: Int, private val at: String, private val heats: Map<String, Map<String, Int>>) {
        /** everything is shown, until the user takes it back or the heat, the partner or the scene changes */
        var lifted: Boolean
            get() = liftedAt == at
            set(value) { liftedAt = if (value) at else null }

        /** whether the AI stays teasing now */
        val teasing get() = heat < OPEN && !lifted

        private fun heatOf(list: WritingList, line: String) = heats[list.name.lowercase()]?.get(line) ?: 0

        /** [lists] without the lines that wait for more heat, and without lists where none is left */
        fun shown(lists: List<WritingList>): List<WritingList> = if (lifted) lists else lists.mapNotNull { list ->
            if (list.name.lowercase() !in heats) list
            else list.copy(entries = list.entries.filter { heatOf(list, it) <= heat }).takeIf { it.entries.isNotEmpty() }
        }

        /** the heat from which there is more of [lists], null when all is shown; also when [lifted] */
        fun moreFrom(lists: List<WritingList>): Int? =
            lists.minOfOrNull { list -> list.entries.minOfOrNull { line -> heatOf(list, line).takeIf { it > heat } ?: Int.MAX_VALUE } ?: Int.MAX_VALUE }
                ?.takeIf { it <= Story.MAX_HEAT }

        /** whether [line], used before and in no list that is shown (a combo of lines), can be shown */
        fun showsCombo(line: String): Boolean {
            // a line of the app that is in no list of the user any more
            val own = heats.values.mapNotNull { it[line] }.minOrNull()
            return lifted || if (own != null) own <= heat else heat >= OPEN || !isExplicit(line)
        }
    }

    /** null when it is off for the active scene */
    fun of(context: Context): Now? = Scenes.load(context).let { of(context, it, Story.of(context, it.scene)) }

    fun of(context: Context, state: Scenes.State, story: SceneStory): Now? {
        if (!story.slowBurn) return null
        val heat = Story.heat(state.scene, story, state.focus)
        return Now(heat, "${state.scene?.id}|${state.scene?.partners?.getOrNull(state.focus)}|$heat", heats(context))
    }

    /** what the AI is told while it stays teasing */
    fun forAi(heat: Int): String = "This is a slow burn, and this goes before everything said above: " + (
        if (heat < 2) "stay with flirting, looks, hints and tension. " else "stay with tension, closeness, touching over the clothes and kissing. ") +
        "Nothing explicit yet, not even if it is allowed. Do not make the user's own words tamer."
}

private fun flames(heat: Int) = "🔥".repeat(heat)

/** turns it on and off for the scene, next to its heat */
internal fun WritingToolsView.slowBurnChip(story: SceneStory) = chip("🐢 " + context.getString(R.string.writing_slow_burn), story.slowBurn) {
    Story.change(context) { it.copy(slowBurn = !story.slowBurn) }
    showTab(WritingToolsView.Tab.STORY)
}

/** says that not everything is shown, and from which heat ([more]) on it is; a tap shows everything, and another one not */
internal fun WritingToolsView.showSlowBurn(burn: SlowBurn.Now?, more: Int?, textId: Int) {
    if (burn == null || more == null) return
    val label = if (burn.lifted) context.getString(R.string.writing_slow_burn_lifted) else context.getString(textId, flames(more))
    val row = LinearLayout(context)
    row.addView(chip("🐢 $label", burn.lifted) {
        burn.lifted = !burn.lifted
        showTab(tab)
    }, rowParams())
    addRow(row)
}
