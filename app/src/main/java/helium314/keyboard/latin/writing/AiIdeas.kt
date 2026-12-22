// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.R

/** ideas for the next line: 3 to choose from, or 3 that make the scene hotter */
enum class IdeaKind(val labelId: Int, val icon: String, val spicy: Boolean = false) {
    IDEAS(R.string.writing_ai_ideas, "💡"),
    ESCALATE(R.string.writing_ai_escalate, "🔥", spicy = true),
}

/**
 * Prompts for the ideas of the local model. The model knows the scene: the names, the story bibles and character
 * cards of its people (in a budget, so the prompt stays small enough for a phone), and the text before the cursor.
 */
object AiIdeas {
    const val COUNT = 3
    /** most characters of cards given to the model */
    const val CARDS_BUDGET = 1200
    /** most characters of the text before the cursor */
    const val TEXT_BUDGET = 1000
    /** an idea longer than this is cut, small models sometimes don't stop */
    const val MAX_IDEA_CHARS = 240

    /**
     * The cards of [scene]: the characters of the people in it (see [cardsOf]), and story bibles whose cast has one of them or whose title is the scene's name.
     */
    fun sceneCards(scene: Scene?, cards: List<Card>): List<Card> {
        if (scene == null) return emptyList()
        val ids = (listOf(scene.me) + scene.partners).flatMap { cardsOf(it, cards) }.map { it.id }.toSet()
        val characters = cards.filter { it.id in ids }
        // a copy of a scene still has the bible of the first one
        val sceneNames = listOf(scene.name, scene.fromName).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val bibles = cards.filter { card ->
            card.kind == CardKind.BIBLE && (card.cast.any { it in ids } || card.title.trim().lowercase() in sceneNames)
        }
        return bibles + characters
    }

    /** the character cards of the person with this [name], see [Names.matching] */
    fun cardsOf(name: String?, cards: List<Card>): List<Card> = Names.matching(name, cards.filter { it.kind == CardKind.CHARACTER }) {
        listOf(it.title, it.fields[CharacterMaker.NAME].orEmpty())
    }

    /** the text of [sceneCards] as the model gets it: bibles bring their cast, others are not repeated, cut at [budget] */
    fun cardsText(scene: Scene?, cards: List<Card>, focus: Int = 0, budget: Int = CARDS_BUDGET): String {
        val chosen = sceneCards(scene, cards)
        val inBibles = chosen.filter { it.kind == CardKind.BIBLE }.flatMap { it.cast }.toSet()
        val parts = chosen.filter { it.kind == CardKind.BIBLE || it.id !in inBibles }
            .map { Scenes.fill(Cards.pasteText(it, cards), scene, focus).trim() }
            .filter { it.isNotEmpty() }
        val out = StringBuilder()
        for (part in parts) {
            val room = budget - out.length - 2
            if (room < 40) break
            if (out.isNotEmpty()) out.append("\n\n")
            out.append(if (part.length <= room) part else part.take(room - 1).substringBeforeLast(' ') + "…")
        }
        return out.toString()
    }

    /** [teasing]: while a slow burn keeps the scene from being explicit, see [SlowBurn] */
    fun instruction(kind: IdeaKind, teasing: Boolean = false) = when (kind) {
        IdeaKind.IDEAS -> "Suggest $COUNT different short next lines the user could write next in this roleplay chat, " +
            "each one a different direction: playful, romantic, bold. Each at most 25 words, in the user's voice."
        IdeaKind.ESCALATE -> if (teasing) "Suggest $COUNT different short next lines the user could write next that build up the tension: " +
            "bolder teasing than what came before, one small step further, but not explicit. Each at most 25 words, in the user's voice."
        else "Suggest $COUNT different short next lines the user could write next that escalate the scene: " +
            "hornier, bolder and more explicit than what came before, one step further. Each at most 25 words, in the user's voice."
    }

    /**
     * the whole prompt; [before] is the text before the cursor, [cards] from [cardsText], [voices] from [HerVoice.forAi], [notes] from [AiNotes.of],
     * [speaker] who says the lines in a [GroupChat], null for the user's character
     */
    fun build(kind: IdeaKind, before: String, scene: Scene?, cards: String, voices: String = "", notes: AiNotes = AiNotes(), speaker: String? = null): String {
        val text = before.trim().let { if (it.length > TEXT_BUDGET) it.takeLast(TEXT_BUDGET).substringAfter(' ') else it }
        val system = buildString {
            append(LlmPrompts.SYSTEM.substringBefore(" Reply with only"))
            append(" Reply with only the $COUNT lines, numbered 1. 2. 3., one per line, nothing before or after them.")
        }
        val user = buildString {
            append(instruction(kind, notes.teasing).let { text ->
                if (speaker == null) text else text.replace("the user could write next", "$speaker could write next").replace("in the user's voice", "in the voice of $speaker")
            })
            val me = scene?.me?.trim().orEmpty()
            val partners = scene?.partners.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
            if (speaker != null) append("\nWrite only what $speaker says and does, without the name in front.")
            if (me.isNotEmpty()) append(if (speaker == null) "\nThe user writes as $me." else "\n$me is in the group chat too.")
            if (partners.isNotEmpty()) append("\nThe partners: ${partners.joinToString(", ")}.")
            if (me.isNotEmpty() || partners.isNotEmpty()) append(" Everyone is an adult, 18 or older.")
            if (cards.isNotBlank()) append("\n\nCharacters and story:\n").append(cards.trim())
            if (voices.isNotBlank()) append("\n\nHow they talk:\n").append(voices.trim())
            if (notes.text.isNotBlank()) append("\n\n").append(notes.text.trim())
            append("\n\nThe chat so far:\n").append(text.ifEmpty { "(nothing yet: suggest opening lines)" })
        }
        return LlmPrompts.chatMl(system, user)
    }

    fun params(maxTokens: Int) = LlmParams(maxOf(maxTokens, 160), temperature = 0.9f, repeatPenalty = 1.1f, seed = (0..Int.MAX_VALUE).random())

    private val THINK = Regex("<think>.*?(</think>|$)", RegexOption.DOT_MATCHES_ALL)
    private val NUMBERED = Regex("^\\s*(?:\\*\\*)?(?:(?:idea|option|line)\\s*)?\\(?([1-9])[.):\\]]\\s*(?:\\*\\*)?\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val BULLET = Regex("^\\s*[-*•]\\s+(.*)$")
    /** "1. hi 2. hey 3. yo" on one line */
    private val INLINE = Regex("\\s+(?=[2-9][.)]\\s)")
    private val QUOTES = listOf("\"" to "\"", "“" to "”", "'" to "'", "*\"" to "\"*")

    /** up to [COUNT] ideas from what the model wrote: numbered, bulleted or plain lines, without labels and quotes */
    fun parse(output: String): List<String> {
        val text = output.replace(THINK, "").replace("<|im_end|>", "").trim()
        val lines = text.lines().flatMap { line -> if (NUMBERED.matches(line)) line.split(INLINE) else listOf(line) }
            .map { it.trim() }.filter { it.isNotEmpty() }
        val numbered = lines.mapNotNull { NUMBERED.matchEntire(it)?.groupValues?.get(2) }
        val bullets = lines.mapNotNull { BULLET.matchEntire(it)?.groupValues?.get(1) }
        val picked = when {
            numbered.isNotEmpty() -> numbered
            bullets.isNotEmpty() -> bullets
            // plain lines, without a preamble like "Here are 3 ideas:"
            else -> lines.filter { !it.endsWith(":") }
        }
        return picked.map { clean(it) }
            .filter { it.isNotEmpty() && !LlmPrompts.isRefusal(it) }
            .distinctBy { it.lowercase() }
            .take(COUNT)
    }

    private fun clean(idea: String): String {
        var s = idea.trim().removePrefix("**").removeSuffix("**").trim()
        // a label like "Playful: " before the line
        Regex("^(playful|romantic|bold|teasing|explicit|hornier|bolder|escalat\\w*|option \\d|idea \\d)\\s*[:–—-]\\s*", RegexOption.IGNORE_CASE)
            .find(s)?.let { s = s.substring(it.range.last + 1) }
        for ((open, close) in QUOTES) {
            if (s.length > open.length + close.length && s.startsWith(open) && s.endsWith(close)
                && s.indexOf(close, open.length) == s.length - close.length)
                s = s.substring(open.length, s.length - close.length).trim()
        }
        if (s.length > MAX_IDEA_CHARS) s = s.take(MAX_IDEA_CHARS).substringBeforeLast(' ') + "…"
        return s
    }
}
