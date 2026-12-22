// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.utils.prefs
import java.util.Locale

/**
 * After a closing quote the suggestion strip shows beats (what she or he does, like *bites her lip*) from the [beat]
 * lists of the sounds tab, with the voice filter, spicy per app, the slow burn and the names of the scene, like in the panel.
 */
object BeatSuggestions {
    const val PREF = "writing_beat_suggestions"
    private const val MAX = 15
    private const val MAX_MOANS = 3

    /** where the beats come from, so picking one inserts it as it is */
    @JvmField
    val DICTIONARY = Dictionary.PhonyDictionary("writing_beat")

    // the shown beat (with the names) to the line in the list, for the recent list
    private val lines = HashMap<String, String>()

    /** whether [before] (the text before the cursor) ends with a quote that closes something said, and at most one space */
    @JvmStatic
    fun afterClosingQuote(before: CharSequence?): Boolean {
        if (before.isNullOrEmpty()) return false
        val text = if (before.last() == ' ') before.subSequence(0, before.length - 1) else before
        val last = text.lastOrNull() ?: return false
        if (last == '”') return true
        if (last != '"') return false
        val line = text.substring(text.lastIndexOf('\n') + 1)
        // the quote before it opened what's said: an even number of quotes on the line, and something in between
        return line.count { it == '"' } % 2 == 0 && line.length > 2 && line[line.length - 2] != '"'
    }

    @JvmStatic
    fun enabled(context: Context) = context.prefs().getBoolean(PREF, true)

    /** the beats to show, filled with the names of the scene */
    @JvmStatic
    fun beats(context: Context, packageName: String?): List<String> {
        val prefs = context.prefs()
        if (!enabled(context)) return emptyList()
        // the lists and the names of the scene are private, like in the panel
        if (WritingLock.isLocked(prefs) || WritingLock.isPanic(prefs)) return emptyList()
        val state = Scenes.load(context)
        // in a group chat those of who talks
        val group = GroupChat.of(context)
        val voice = group?.voice ?: prefs.getString(WritingToolsView.PREF_VOICE, null)?.let { v -> Voice.entries.firstOrNull { it.name == v } }
        val spicy = SpicyApps.allowed(prefs, packageName)
        val lists = WritingLists.load(context)
            .filter { it.kind == Kind.BEAT && (!it.nsfw || spicy) && (voice == null || it.voice == null || it.voice == voice) }
            .sortedByDescending { it.nsfw && spicy }
            .let { SlowBurn.of(context)?.shown(it) ?: it }
        // her own moans, or his with the filter for his lines
        val card = if (group != null) group.card else HerVoice.speaker(state, Cards.load(context), voice)?.card
        val moans = if (!spicy) emptyList() else card?.let { HerVoice.items(it, HerVoice.MOANS).take(MAX_MOANS) }.orEmpty()
        val all = lists.flatMapTo(LinkedHashSet()) { it.entries }
        all.addAll(moans)
        if (all.isEmpty()) return emptyList()
        // the one used last and the moans of the character first, then the others used before and a few of each list in turn
        val ordered = LinkedHashSet<String>()
        val recent = WritingLists.recent(context).filter { it in all }
        ordered.addAll(recent.take(1) + moans + recent)
        val longest = lists.maxOfOrNull { it.entries.size } ?: 0
        for (i in 0 until longest) {
            if (ordered.size >= MAX) break
            lists.forEach { it.entries.getOrNull(i)?.let { e -> ordered.add(e) } }
        }
        val money = Ledger.amounts(context, state.scene)
        lines.clear()
        return ordered.take(MAX).map { line ->
            (group?.fill(line, money, spicy, Locale.getDefault()) ?: Scenes.fill(line, state.scene, state.focus, money)).also { lines[it] = line }
        }
    }

    @JvmStatic
    fun suggestions(beats: List<String>): ArrayList<SuggestedWordInfo> =
        beats.mapIndexedTo(ArrayList(beats.size)) { i, beat ->
            SuggestedWordInfo(beat, "", SuggestedWordInfo.MAX_SCORE - i, SuggestedWordInfo.KIND_PREDICTION, DICTIONARY,
                SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE)
        }

    @JvmStatic
    fun isBeat(info: SuggestedWordInfo) = info.sourceDict === DICTIONARY

    /** the text to put in the editor for [beat]: a space before it if needed, and one after */
    @JvmStatic
    fun textToInsert(beat: String, charBefore: Int): String =
        (if (charBefore == ' '.code || charBefore == '\n'.code || charBefore < 0) "" else " ") + beat + " "

    /** the same after the text [before]: in a group chat with the name of who talks, on her own line */
    @JvmStatic
    fun textToInsert(context: Context, beat: String, before: CharSequence?): String {
        val text = before?.toString().orEmpty()
        val line = GroupChat.of(context)?.let { GroupChat.compose(beat, it.speaker, it.scene.partners, GroupChat.format(context), text) } ?: beat
        return if (line.startsWith("\n")) "$line " else textToInsert(line, text.lastOrNull()?.code ?: -1)
    }

    /** the beat goes to the recent list, as its line (with the placeholders) */
    @JvmStatic
    fun picked(context: Context, beat: String) {
        WritingLists.addRecent(context, lines[beat] ?: beat)
        GroupChat.of(context)?.let { GroupChat.said(context, it.speaker) }
    }
}
