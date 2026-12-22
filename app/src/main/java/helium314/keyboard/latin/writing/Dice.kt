// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.SharedPreferences
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.writing.SceneBuilder.Person
import kotlin.random.Random

/**
 * Truth or dare for the people of the scene, and what happens next, from the files in assets/writing. {one} and {two} are
 * who it is about, never two men, {other} is somebody else of the scene.
 */
internal object Dice {
    enum class Kind(val file: String, val list: String, val labelId: Int) {
        TRUTH("truths.txt", "truth", R.string.writing_dice_truth), DARE("dares.txt", "dare", R.string.writing_dice_dare),
        TWIST("twists.txt", "twist", R.string.writing_dice_twist)
    }

    /** who asks ([one]) whom ([two]) */
    data class Pair(val one: Person, val two: Person)

    /** what was rolled, with the names filled in; [added] to the story of the scene [sceneId] as an event, or as a [plan] */
    data class Roll(val sceneId: String?, val kind: Kind, val pair: Pair, val text: String, val heat: Int, val added: Boolean = false, val plan: Boolean = false)

    fun lines(context: Context, kind: Kind) = PlayLines.load(context, kind.file)[kind.list].orEmpty()

    /** all who can ask each other, the user's character and the partner in focus first; without a pair of two men */
    fun pairs(cast: PlayCast, focus: Int): List<Pair> {
        val partners = cast.partners.getOrNull(focus)?.let { listOf(it) + (cast.partners - it) } ?: cast.partners
        val people = listOf(cast.me) + partners
        return people.flatMapIndexed { i, a -> people.drop(i + 1).flatMap { b -> listOf(Pair(a, b), Pair(b, a)) } }.filter { !(it.one.man && it.two.man) }
    }

    /** the people who can be {other} in [line]; nobody (null) where it is for two */
    private fun others(line: PlayLine, cast: PlayCast, pair: Pair): List<Person?> {
        fun isFor(who: String, person: Person) = !("$who man" in line.tags && !person.man || "$who woman" in line.tags && person.man)
        if (!isFor("one", pair.one) || !isFor("two", pair.two)) return emptyList()
        if ("{other}" !in line.text) return listOf(null).filter { cast.fits(line, listOf(pair.one, pair.two)) }
        return cast.people.filter { other -> other != pair.one && other != pair.two && isFor("other", other) && !(other.man && pair.two.man)
            && cast.fits(line, listOf(pair.one, pair.two, other)) }
    }

    fun fitting(lines: List<PlayLine>, cast: PlayCast, pairs: List<Pair>): List<PlayLine> =
        lines.filter { line -> pairs.any { others(line, cast, it).isNotEmpty() } }

    /** for one of the [pairs]; null when nothing fits */
    fun roll(kind: Kind, lines: List<PlayLine>, cast: PlayCast, pairs: List<Pair>, sceneId: String?, him: String, her: String, prefs: SharedPreferences,
             random: Random = Random): Roll? {
        val line = PlayLines.pick(prefs, kind.list, fitting(lines, cast, pairs), random) ?: return null
        val pair = pairs.filter { others(line, cast, it).isNotEmpty() }.random(random)
        val other = others(line, cast, pair).random(random)
        fun name(person: Person?) = person?.name?.trim().orEmpty().ifEmpty { if (person?.man == true) him else her }
        val text = line.text.replace("{one}", name(pair.one)).replace("{two}", name(pair.two)).replace("{other}", name(other))
        return Roll(sceneId, kind, pair, text, line.heat)
    }

    fun added(story: SceneStory, roll: Roll, plan: Boolean): SceneStory =
        if (plan) story.copy(timeline = story.timeline + Plan("", roll.text)) else story.copy(recap = story.recap + roll.text)

    /** whether it can be taken back: an event only while nothing happened after it, that is what is waited for counts */
    fun canUndo(story: SceneStory, roll: Roll) = roll.added && if (roll.plan) Plan("", roll.text) in story.timeline else story.recap.lastOrNull() == roll.text

    fun undone(story: SceneStory, roll: Roll): SceneStory = when {
        !canUndo(story, roll) -> story
        roll.plan -> story.timeline.lastIndexOf(Plan("", roll.text)).let { index -> story.copy(timeline = story.timeline.filterIndexed { i, _ -> i != index }) }
        else -> story.copy(recap = story.recap.dropLast(1))
    }
}

/** null when there is nobody to ask, then there is no dice */
internal fun WritingToolsView.diceSummary(state: Scenes.State, story: SceneStory): String? =
    if (Dice.pairs(PlayCast.of(state, story, Cards.load(context), emptyList(), null, true, true), state.focus).isEmpty()) null
    else context.getString(R.string.writing_dice_summary)

/** truth, dare or what happens next, for two people of the scene; a tap on what was rolled puts it into the text */
internal fun WritingToolsView.showDice(state: Scenes.State, story: SceneStory) {
    val pairs = Dice.pairs(PlayCast.of(state, story, Cards.load(context), emptyList(), null, true, true), state.focus)
    if (pairs.isEmpty()) return
    val him = context.getString(R.string.writing_dice_him)
    val her = context.getString(R.string.writing_dice_her)
    fun name(person: Person) = person.name.ifBlank { if (person.man) him else her }
    val roll = diceRoll?.takeIf { it.sceneId == state.scene?.id && it.pair in pairs && (it.heat <= PlayLines.CLEAN || spicyAllowed()) }
    // the last one asked, when both are still there
    val pair = dicePair?.takeIf { it in pairs } ?: pairs.first()
    fun again() = showTab(WritingToolsView.Tab.STORY)
    fun roll(kind: Dice.Kind) {
        val new = Dice.roll(kind, Dice.lines(context, kind), PlayCast.of(context, packageName(), spicyAllowed()),
            if (kind == Dice.Kind.TWIST) pairs else listOf(pair), state.scene?.id, him, her, context.prefs())
        if (new == null) return toast(context.getString(R.string.writing_play_nothing))
        diceRoll = new
        again()
    }
    heading(R.string.writing_dice)
    val row = FlowLayout(context)
    fun add(kind: Dice.Kind) = row.addView(chip(context.getString(kind.labelId), false) { roll(kind) }, flowParams())
    add(Dice.Kind.TRUTH)
    add(Dice.Kind.DARE)
    row.addView(chip(context.getString(R.string.writing_dice_who, name(pair.one), name(pair.two)), false) {
        dicePair = pairs[(pairs.indexOf(pair) + 1) % pairs.size]
        diceRoll = null
        again()
    }, flowParams())
    // for any two, so it is after who asks whom
    add(Dice.Kind.TWIST)
    content.addView(row)
    if (roll == null) return

    val flow = FlowLayout(context)
    val text = when (roll.kind) {
        Dice.Kind.TRUTH -> context.getString(R.string.writing_dice_truth_text, name(roll.pair.two), roll.text)
        Dice.Kind.DARE -> context.getString(R.string.writing_dice_dare_text, name(roll.pair.two), roll.text)
        Dice.Kind.TWIST -> "*${roll.text}*"
    }
    flow.addView(chip(if (roll.kind == Dice.Kind.TWIST) roll.text else text, false, wrap = true) { insertSaid(text, hers = false) }.apply { maxLines = 5 }, flowParams())
    flow.addView(chip("🎲", false) { roll(roll.kind) }.apply { contentDescription = context.getString(R.string.writing_play_another) }, flowParams())
    if (roll.kind == Dice.Kind.TWIST) {
        if (Dice.canUndo(story, roll)) flow.addView(chip(context.getString(if (roll.plan) R.string.writing_dice_undo_plan else R.string.writing_dice_undo_event), true) {
            Story.change(context) { Dice.undone(it, roll) }
            diceRoll = roll.copy(added = false)
            again()
        }, flowParams())
        else if (!roll.added) listOf(false to R.string.writing_dice_event, true to R.string.writing_dice_plan).forEach { (plan, label) ->
            flow.addView(chip(context.getString(label), false) {
                Story.change(context) { Dice.added(it, roll, plan) }
                // the scene may have got its id only now
                diceRoll = roll.copy(sceneId = Scenes.load(context).scene?.id, added = true, plan = plan)
                again()
            }, flowParams())
        }
    }
    content.addView(flow)
}
