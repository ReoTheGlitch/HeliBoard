// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.utils.prefs

/**
 * After a closing quote the suggestion strip shows beats (what she or he does, like *bites her lip*) from the [beat]
 * lists of the sounds tab, with the voice filter, spicy per app and the names of the scene, like in the panel.
 */
object BeatSuggestions {
    const val PREF = "writing_beat_suggestions"
    private const val MAX = 15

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

    /** the beats to show, filled with the names of the scene */
    @JvmStatic
    fun beats(context: Context, packageName: String?): List<String> {
        val prefs = context.prefs()
        if (!prefs.getBoolean(PREF, true)) return emptyList()
        // the lists and the names of the scene are private, like in the panel
        if (WritingLock.isLocked(prefs) || WritingLock.isPanic(prefs)) return emptyList()
        val voice = prefs.getString(WritingToolsView.PREF_VOICE, null)?.let { v -> Voice.entries.firstOrNull { it.name == v } }
        val spicy = SpicyApps.allowed(prefs, packageName)
        val lists = WritingLists.load(context)
            .filter { it.kind == Kind.BEAT && (!it.nsfw || spicy) && (voice == null || it.voice == null || it.voice == voice) }
            .sortedByDescending { it.nsfw && spicy }
        val all = lists.flatMapTo(LinkedHashSet()) { it.entries }
        if (all.isEmpty()) return emptyList()
        // the ones used last first, then a few of each list in turn
        val ordered = LinkedHashSet<String>()
        WritingLists.recent(context).filterTo(ordered) { it in all }
        val longest = lists.maxOf { it.entries.size }
        for (i in 0 until longest) {
            if (ordered.size >= MAX) break
            lists.forEach { it.entries.getOrNull(i)?.let { e -> ordered.add(e) } }
        }
        val scenes = Scenes.load(context)
        val money = Ledger.amounts(context, scenes.scene)
        lines.clear()
        return ordered.take(MAX).map { line ->
            Scenes.fill(line, scenes.scene, scenes.focus, money).also { lines[it] = line }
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

    /** the beat goes to the recent list, as its line (with the placeholders) */
    @JvmStatic
    fun picked(context: Context, beat: String) = WritingLists.addRecent(context, lines[beat] ?: beat)
}
