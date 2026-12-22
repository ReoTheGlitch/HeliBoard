// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.widget.LinearLayout
import helium314.keyboard.latin.R

/** How a character talks: the voice fields of the character cards, for the sounds, the suggestions and the AI. */
object HerVoice {
    const val PET_NAMES = "pet_names"
    const val SLANG = "slang"
    const val MOANS = "moans"
    const val DIRTY_TALK = "dirty_talk"
    const val TEXTING = "texting"
    private const val SPEECH = "speech"

    /** most characters the AI gets about how the people talk */
    const val BUDGET = 400
    private const val MAX_ITEMS = 4

    /** words that are only shown where spicy is on, moans and dirty talk are never shown there */
    internal val CRUDE = Regex("\\b(\\w*fuck\\w*|cocks?|dicks?|cum\\w*|cunts?|puss(y|ies)|tits?|ass|slut\\w*|whores?|bitch\\w*|slave|horny|filthy|explicit|breed)\\b|[💦🍆🥵]",
        RegexOption.IGNORE_CASE)

    /** someone of the scene with a card that has a voice */
    class Speaker(val name: String, val card: Card)

    /** the character card of [name] */
    fun card(name: String?, cards: List<Card>): Card? = AiIdeas.cardsOf(name, cards).let { found ->
        found.firstOrNull { it.title.trim().equals(name?.trim(), true) } ?: found.firstOrNull()
    }

    fun items(card: Card, key: String): List<String> =
        card.fields[key].orEmpty().split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** what the character says, to put in: pet names, moans, dirty talk and slang; without [spicy] only what is clean */
    fun lines(card: Card, spicy: Boolean): List<String> {
        val keys = if (spicy) listOf(PET_NAMES, MOANS, DIRTY_TALK, SLANG) else listOf(PET_NAMES, SLANG)
        return keys.flatMap { items(card, it) }.filter { spicy || !CRUDE.containsMatchIn(it) }.distinct()
    }

    /**
     * Who talks: the partner in focus, or the user's character with the filter for his lines; without a filter the
     * user's character if the partner has no card.
     */
    fun speaker(state: Scenes.State, cards: List<Card>, voice: Voice?): Speaker? {
        val scene = state.scene ?: return null
        val partners = scene.partners.filter { it.isNotBlank() }
        val her = scene.partners.getOrNull(state.focus)?.takeIf { it.isNotBlank() } ?: partners.firstOrNull()
        fun speaker(name: String?) = card(name, cards)?.let { Speaker(name!!.trim(), it) }
        return when (voice) {
            Voice.HER -> speaker(her)
            Voice.HIM -> speaker(scene.me)
            null -> speaker(her) ?: speaker(scene.me)
        }
    }

    /** "Mia calls Jake daddy; often says omg; moans mmh; texts in lowercase.", or null without a voice */
    fun describe(name: String, card: Card, to: String, spicy: Boolean): String? {
        fun say(key: String, start: String) = items(card, key).filter { spicy || !CRUDE.containsMatchIn(it) }.take(MAX_ITEMS)
            .takeIf { it.isNotEmpty() }?.let { start + it.joinToString(", ") }
        val parts = listOfNotNull(
            say(PET_NAMES, "calls $to "),
            say(SLANG, "often says "),
            if (spicy) say(MOANS, "moans ") else null,
            if (spicy) say(DIRTY_TALK, "talks dirty like: ") else null,
            say(TEXTING, "texts "),
            say(SPEECH, "voice: "),
        )
        return if (parts.isEmpty()) null else "$name " + parts.joinToString("; ") + "."
    }

    /** how the people of the scene talk, the user's character first and then the partner in focus, in [budget] */
    fun forAi(scene: Scene?, cards: List<Card>, focus: Int, spicy: Boolean, budget: Int = BUDGET): String {
        if (scene == null) return ""
        val me = scene.me.trim()
        val partners = scene.partners.map { it.trim() }
        val her = partners.getOrNull(focus)?.takeIf { it.isNotEmpty() } ?: partners.firstOrNull { it.isNotEmpty() }
        val people = (listOfNotNull(me, her) + partners).filter { it.isNotEmpty() }.distinct()
        val out = StringBuilder()
        people.forEach { name ->
            val to = if (name == me) her ?: "her" else me.ifEmpty { "the user" }
            val text = card(name, cards)?.let { describe(name, it, to, spicy) } ?: return@forEach
            val room = budget - out.length - 1
            if (room < 40) return@forEach
            if (out.isNotEmpty()) out.append('\n')
            // cut between two parts
            out.append(if (text.length <= room) text else text.take(room - 1).let { if (';' in it) it.substringBeforeLast(';') + "." else return@forEach })
        }
        return Scenes.fill(out.toString(), scene, focus)
    }
}

/** the lines of the character in focus on top of the sounds: a row, or all of them after a tap on the name */
internal fun WritingToolsView.showVoice(state: Scenes.State, voice: Voice?, fill: (String) -> String) {
    val speaker = HerVoice.speaker(state, Cards.load(context), voice) ?: return
    val lines = HerVoice.lines(speaker.card, spicyAllowed())
    if (lines.isEmpty()) {
        // only when nothing is there: with spicy off here it may just be hidden
        if (HerVoice.lines(speaker.card, true).isNotEmpty()) return
        val row = LinearLayout(context)
        row.addView(chip(context.getString(R.string.writing_voice_add, speaker.name), false) { editCard(speaker.card.id, CardKind.CHARACTER) }, rowParams())
        return addRow(row)
    }
    // in a group chat the user's character can be the one with a card
    val group = GroupChat.of(context)
    val hers = group == null || speaker.name == group.speaker.trim()
    fun filled(text: String) = if (hers) fill(text) else Scenes.fill(text, state.scene, state.focus)
    val title = chip("🎙 ${speaker.name} " + if (voiceOpen) "▴" else "▾", voiceOpen) {
        voiceOpen = !voiceOpen
        showTab(WritingToolsView.Tab.SOUNDS)
    }.apply { contentDescription = context.getString(R.string.writing_voice_of, speaker.name) }
    fun line(text: String) = chip(filled(text), false, wrap = voiceOpen) {
        if (group != null) return@chip insertSaid(filled(text), hers)
        insert(fill(text))
        // a line of hers is her turn
        if (Turns.isGroup(state.scene) && speaker.name in Turns.partners(state.scene)) Story.change(context) { Turns.take(it, speaker.name) }
    }
    if (voiceOpen) {
        val flow = FlowLayout(context)
        flow.addView(title, flowParams())
        lines.forEach { flow.addView(line(it), flowParams()) }
        content.addView(flow)
    } else {
        val row = LinearLayout(context)
        row.addView(title, rowParams())
        lines.forEach { row.addView(line(it), rowParams()) }
        addRow(row)
    }
}
