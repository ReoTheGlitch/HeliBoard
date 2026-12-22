// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

/** what goes into the text field, as whisper heard it: nothing is masked or left out */
object VoiceText {
    /**
     * The text to commit after [before] (the text before the cursor, null when unknown): trimmed, with one space
     * in front when it follows a word or a sentence. Empty when whisper heard nothing.
     */
    fun prepare(raw: String, before: CharSequence?): String {
        val text = raw.replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty() || isOnlyNoise(text)) return ""
        val last = before?.lastOrNull() ?: return text
        if (last.isWhitespace()) return text
        val first = text.first()
        // no space before a comma or full stop, nor after an opening bracket or quote
        if (first in ",.!?;:)]}…،؛؟" || last in "([{\"'«“‘/@#" ) return text
        return " $text"
    }

    /** whisper writes these for silence or noise when nothing was said */
    private fun isOnlyNoise(text: String) =
        text.all { !it.isLetterOrDigit() } || noise.matches(text)

    private val noise = Regex("^[\\[(*][^\\])*]*[\\])*]$")

    /**
     * Whether [raw] is only what whisper was told to expect ([prompt]): it repeats that when nothing was said.
     * The words can also be said, so in a recording that is not [quiet] it must be several phrases in the same order.
     */
    fun isPromptEcho(raw: String, prompt: String, quiet: Boolean): Boolean {
        val said = phrases(raw)
        if (said.isEmpty() || prompt.isEmpty()) return false
        val expected = phrases(prompt)
        if (quiet) return expected.containsAll(said)
        return said.size >= ECHO_PHRASES && expected.windowed(said.size).any { it == said }
    }

    private fun phrases(text: String) = text.lowercase().split(Regex("[.,!?;:،؛؟\\n]+")).map { it.trim() }.filter { it.isNotEmpty() }

    private const val ECHO_PHRASES = 3

    /**
     * Words whisper should expect: it then writes the casual and explicit words of chats as said, spelled out,
     * instead of guessing a more common word.
     */
    fun prompt(language: String): String = when (language) {
        "en" -> ENGLISH
        "ar" -> ARABIC
        else -> "$ENGLISH $ARABIC"
    }

    private const val ENGLISH = "Hey babe, fuck yeah, that's so fucking hot. Damn, shit, I want your cock and your pussy, " +
            "suck it, cum for me, you're such a slut. lol omg wanna gonna."
    private const val ARABIC = "حبيبي، يلا، والله، نيك، كس، زب، طيز، شرموطة، منيوك، أحبك."
}
