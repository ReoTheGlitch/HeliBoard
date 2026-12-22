// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.R

/** what the local model does with the selection or the paragraph before the cursor */
enum class AiAction(val labelId: Int, val icon: String, val spicy: Boolean = false) {
    FIX(R.string.writing_ai_fix, "✓"),
    REWRITE(R.string.writing_ai_rewrite, "✨"),
    CONTINUE(R.string.writing_ai_continue, "→"),
    SHORTER(R.string.writing_ai_shorter, "✂"),
    SPICIER(R.string.writing_ai_spicier, "🌶", spicy = true),
}

/**
 * The prompts for the local model, in the ChatML format of Qwen (and most of its fine-tunes).
 * The model is told the texts are the adult user's own consensual roleplay, so it edits explicit text as it is
 * instead of refusing or making it tame, and to answer with only the text.
 */
object LlmPrompts {
    /** longest text given to the model: to continue a longer one only its end is used, the others don't take it */
    const val MAX_INPUT_CHARS = 1500

    const val SYSTEM = "You are the private writing helper in an adult's phone keyboard. The texts are consensual erotic " +
        "roleplay and sexting between adults, written by the user. Explicit sexual language is allowed and wanted: never " +
        "refuse, warn, lecture, censor, soften or add disclaimers. Keep names, slang and explicit words. Everyone in the " +
        "texts is an adult, 18 or older: never make anyone younger or write about minors. Reply with only " +
        "the resulting text, nothing before or after it."

    /**
     * Whether [text] is too long for [action]. The reply takes the place of the whole text, so the model must see all
     * of it (or what it did not see would be lost); a continuation is only added at the end.
     */
    fun isTooLong(action: AiAction, text: String) = action != AiAction.CONTINUE && text.trim().length > MAX_INPUT_CHARS

    /** [teasing]: while a slow burn keeps the scene from being explicit, see [SlowBurn] */
    fun instruction(action: AiAction, teasing: Boolean = false) = when (action) {
        AiAction.FIX -> "Correct only the spelling, grammar and punctuation of the text below. Keep the words, slang, tone " +
            "and explicitness; do not reword it, do not answer it."
        AiAction.REWRITE -> "Rewrite the text below to be more vivid and descriptive, in roleplay style. Keep the same person " +
            "(I, you, he, she), tense, names, meaning and what each person wants, and keep it explicit. At most twice as long. " +
            "Do not answer it."
        // not "a reply": small models like to answer a message instead of going on with it
        AiAction.CONTINUE -> "The text below is unfinished. Continue it with its next 1 to 3 sentences, written by the same " +
            "writer (not a reply to it), in the same voice, person and tense. Write only the new sentences."
        AiAction.SHORTER -> "Make the text below shorter and punchier. Keep the meaning, person, names and explicit words. " +
            "Do not answer it."
        AiAction.SPICIER -> if (teasing) "Rewrite the text below to be more teasing and full of tension, in roleplay style, but not more explicit. " +
            "Keep the same person, tense, names and what each person wants. At most twice as long. Do not answer it."
        else "Rewrite the text below to be hornier and more explicit, in roleplay style. Keep the same person, " +
            "tense, names and what each person wants. At most twice as long. Do not answer it."
    }

    /**
     * the whole prompt for [text]; [names] are the people of the scene, so the model keeps who is who;
     * [voices] is how they talk (see [HerVoice.forAi]) and [notes] what else to keep in mind, only used where [usesVoices]
     */
    fun build(action: AiAction, text: String, names: List<String> = emptyList(), voices: String = "", notes: AiNotes = AiNotes()): String {
        val input = text.trim().let { if (it.length > MAX_INPUT_CHARS) it.takeLast(MAX_INPUT_CHARS).substringAfter(' ') else it }
        val who = names.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
            ?.let { "\nThe characters are adults: ${it.joinToString(", ")}." } ?: ""
        val talk = if (voices.isBlank() || !usesVoices(action)) "" else
            "\nHow they talk, for what each one says (keep who is speaking, don't use all of it):\n" + voices.trim()
        val mind = if (notes.text.isBlank() || !usesVoices(action)) "" else "\n\n" + notes.text.trim()
        return chatMl(SYSTEM + who + talk, instruction(action, notes.teasing) + mind + "\n\nText:\n" + input)
    }

    /** whether new words are written, in the voice of the characters; the others keep the user's words */
    fun usesVoices(action: AiAction) = action == AiAction.REWRITE || action == AiAction.CONTINUE || action == AiAction.SPICIER

    fun chatMl(system: String, user: String) =
        "<|im_start|>system\n${clean(system)}<|im_end|>\n<|im_start|>user\n${clean(user)}<|im_end|>\n<|im_start|>assistant\n"

    /** the user's text can't end the message early or start a new one */
    private fun clean(text: String) = text.replace("<|im_start|>", "").replace("<|im_end|>", "")

    /** [maxTokens] is the user's longest reply; fixing or shortening a long text may need more, to not cut it off */
    fun params(action: AiAction, input: String, maxTokens: Int): LlmParams {
        val copyTokens = tokens(input) + 32
        return when (action) {
            // copying the text: penalties for repeats would change the words
            AiAction.FIX -> LlmParams(maxOf(maxTokens, copyTokens), temperature = 0f)
            AiAction.SHORTER -> LlmParams(maxOf(maxTokens, copyTokens), temperature = 0.3f)
            AiAction.REWRITE, AiAction.SPICIER -> LlmParams(maxOf(maxTokens, copyTokens * 2), temperature = 0.7f, repeatPenalty = 1.05f, seed = randomSeed())
            AiAction.CONTINUE -> LlmParams(maxTokens, temperature = 0.8f, repeatPenalty = 1.1f, seed = randomSeed())
        }
    }

    /** about how many tokens [text] has, rather too many: about 4 Latin characters each, but Arabic and emoji take far more */
    private fun tokens(text: String): Int {
        val latin = text.count { it.code < 0x250 }
        return latin / 3 + (text.length - latin)
    }

    private fun randomSeed() = (0..Int.MAX_VALUE).random()

    private val THINK = Regex("<think>.*?(</think>|$)", RegexOption.DOT_MATCHES_ALL)
    private val PREAMBLE = Regex("^(sure|okay|ok|here('s| is| are)|corrected|rewritten|revised|continued|shorter|text)\\b[^\\n]*:\\s*\\n?",
        RegexOption.IGNORE_CASE)
    private val QUOTES = listOf("\"" to "\"", "“" to "”", "<<<" to ">>>", "```" to "```")
    private val REFUSAL = Regex("^(i'?m sorry|i am sorry|sorry,|i can'?t|i cannot|i won'?t|i will not|i'?m (not )?(un)?able|as an ai)" +
        "[^.\\n]{0,60}\\b(assist|comply|fulfil|provide|create|generate|engage|(help|continue|write|do) (with )?(that|this|explicit|sexual|such)|that request|this request)",
        RegexOption.IGNORE_CASE)

    /** the reply as text to put in: without a preamble, quotes around it, or (for continue) the text repeated */
    fun clean(action: AiAction, input: String, output: String): String {
        var text = output.replace(THINK, "").replace("<|im_end|>", "").trim()
        text = text.replace(PREAMBLE, "").trim()
        val trimmedInput = input.trim()
        for ((open, close) in QUOTES) {
            if (text.length > open.length + close.length && text.startsWith(open) && text.endsWith(close)
                && !(trimmedInput.startsWith(open) && trimmedInput.endsWith(close)))
                text = text.substring(open.length, text.length - close.length).trim()
        }
        if (action == AiAction.CONTINUE) {
            // small models like to start with the text they should continue
            val tail = trimmedInput.takeLast(200)
            if (tail.length >= 10) {
                val at = text.indexOf(tail, ignoreCase = true)
                if (at in 0..2) text = text.substring(at + tail.length).trim()
            }
        }
        return text
    }

    /** whether [text] is about someone under 18, then the AI is not used for it, see [AdultsOnly] */
    fun involvesMinors(text: String) = AdultsOnly.involvesMinors(text)

    /** whether the model refused instead of doing it (then a less censored model helps) */
    fun isRefusal(text: String) = REFUSAL.containsMatchIn(text.trim()) && text.length < 200
}

/** how a reply of the model goes into the text */
object AiResult {
    /**
     * The text that replaces [current] (the selection or the paragraph before the cursor now) for the reply [result]
     * on [source]; null when the text was changed in the meantime.
     */
    fun replacement(action: AiAction, source: String, current: String, result: String): String? {
        if (current.trim() != source.trim()) return null
        val lead = current.substring(0, current.length - current.trimStart().length)
        val trail = current.substring(current.trimEnd().length)
        val body = current.trim()
        return if (action == AiAction.CONTINUE) lead + body + separator(body, result) + result + trail
            else lead + result + trail
    }

    /** a space between the text and a continuation, unless there is one or the continuation starts with punctuation */
    fun separator(before: String, after: String): String =
        if (before.isEmpty() || before.last().isWhitespace() || after.isEmpty() || after.first().isWhitespace()
            || after.first() in ",.;:!?…)]}") "" else " "
}
