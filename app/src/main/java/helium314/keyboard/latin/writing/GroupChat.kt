// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import java.util.Locale

/** how the name of who talks is put in front of a line, %s is the name */
enum class NameFormat(val pattern: String) { COLON("%s: "), STARS("*%s* "), BRACKETS("[%s] "), NONE("") }

/**
 * Group chat, turned on for a scene with several partners ([SceneStory.groupChat]): the partner in focus
 * ([Scenes.State.focus], as everywhere) is the one who talks. What is put in is hers, in her texting style and with her
 * pet name for the user's character, and can start with her name. The order of the speakers is that of [Turns].
 */
object GroupChat {
    private const val PREF_FORMAT = "writing_group_name_format"
    private const val PREF_NEXT = "writing_group_next"

    fun isOn(scene: Scene?, story: SceneStory) = story.groupChat && Turns.isGroup(scene)

    fun format(context: Context): NameFormat =
        context.prefs().getString(PREF_FORMAT, null)?.let { f -> NameFormat.entries.firstOrNull { it.name == f } } ?: NameFormat.COLON

    fun setFormat(context: Context, format: NameFormat) = context.prefs().edit().putString(PREF_FORMAT, format.name).apply()

    /** whether the next one talks after each line that is put in */
    fun goesOn(context: Context) = context.prefs().getBoolean(PREF_NEXT, false)

    fun setGoesOn(context: Context, on: Boolean) = context.prefs().edit().putBoolean(PREF_NEXT, on).apply()

    /** who talks now ([speaker]) and how */
    class Now internal constructor(val scene: Scene, private val focus: Int, val speaker: String, val card: Card?, val hot: Boolean,
                                   lists: () -> List<WritingList>) {
        /** the lists for the lines of the speaker: his when it is a man */
        val voice = if (card?.let { SceneBuilder.manFromCards(speaker, listOf(it)) } == true) Voice.HIM else Voice.HER

        /** the lines that are only in lists of the other voice, the user's character says or does them */
        private val others by lazy {
            val (own, other) = lists().partition { it.voice == null || it.voice == voice }
            other.flatMapTo(HashSet()) { it.entries }.apply { own.forEach { list -> list.entries.forEach { remove(it) } } }
        }
        private val known by lazy { lists().flatMapTo(HashSet()) { it.entries } }

        /** whether [line] of the lists is one for the speaker; a combo of lines is as its parts are */
        fun says(line: String): Boolean = line !in others && (line in known || '*' !in line || others.none { it.length >= 8 && it in line })

        /** [line] as the speaker says it: with a pet name in place of {me} where it is spoken, and in the texting style */
        fun fill(line: String, money: Ledger.Amounts?, spicy: Boolean, locale: Locale): String {
            val pets = card?.let { HerVoice.items(it, HerVoice.PET_NAMES) }.orEmpty().filter { spicy || !HerVoice.CRUDE.containsMatchIn(it) }
            val parts = line.split('*')
            val said = if (pets.isEmpty() || parts.size % 2 == 0) line
                else parts.mapIndexed { i, part -> if (i % 2 == 0) part.replace("{me}", pets[Math.floorMod(line.hashCode(), pets.size)]) else part }.joinToString("*")
            return HerTexting.apply(card, Scenes.fill(said, scene, focus, money), locale, hot, spicy)
        }
    }

    /** who talks in the active scene, null when it is no group chat */
    fun of(context: Context): Now? = Scenes.load(context).let { of(context, it, Story.of(context, it.scene)) }

    fun of(context: Context, state: Scenes.State, story: SceneStory): Now? {
        val scene = state.scene?.takeIf { isOn(it, story) } ?: return null
        val speaker = scene.partners.getOrNull(state.focus)?.takeIf { it.isNotBlank() } ?: return null
        return Now(scene, state.focus, speaker, HerVoice.card(speaker, Cards.load(context)), Story.heat(scene, story, state.focus) >= SlowBurn.OPEN) { WritingLists.load(context) }
    }

    /** [speaker] had her turn; when the next one talks after each line, she is the one now: true */
    fun said(context: Context, speaker: String): Boolean {
        Story.change(context) { Turns.take(it, speaker) }
        if (!goesOn(context)) return false
        val state = Scenes.load(context)
        val focus = Turns.next(state.scene, Story.of(context, state.scene))?.let { state.scene?.partners?.indexOf(it) } ?: -1
        if (focus < 0 || focus == state.focus) return false
        Scenes.save(context, state.copy(focus = focus))
        return true
    }

    // ---------- names in front of lines ----------
    /** a name of [names] in front of a line, in any of the formats; group 1, 2 or 3 is the name */
    private fun label(names: List<String>): Regex? {
        // "Mia Rossi" before "Mia"
        val any = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        if (any.isEmpty()) return null
        return Regex("^[ \\t]*(?:\\*{1,2}($any)(?:\\*{1,2}[ \\t]*:?|:\\*{1,2})|\\[($any)\\][ \\t]*:?|($any)[ \\t]*:)[ \\t]*",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    }

    /** whose name [line] starts with, null without one */
    fun speakerOf(line: String, names: List<String>): String? {
        val found = label(names)?.find(line)?.takeIf { it.range.first == 0 }?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: return null
        return names.firstOrNull { it.trim().equals(found, true) }
    }

    /** [text] without the names in front of its lines, for what looks at the words of a text */
    fun withoutNames(text: String, names: List<String>): String = label(names)?.replace(text, "") ?: text

    /**
     * [text] of [speaker] (null: the user's character) as it is put in after [before]: with the name on a new line, without
     * it where the line has it already, and on its own line after one of someone else
     */
    fun compose(text: String, speaker: String?, names: List<String>, format: NameFormat, before: String): String {
        // the AI writes the name too now and then
        val said = if (speaker == null) text else label(listOf(speaker))?.find(text)?.takeIf { it.range.first == 0 }?.let { text.substring(it.range.last + 1) } ?: text
        if (format == NameFormat.NONE) return said
        val line = before.substringAfterLast('\n')
        val label = if (speaker == null || startsWith(said, speaker)) "" else format.pattern.format(speaker.trim())
        // "*Mia bites her lip*" is hers too; before a line of the user's character only that, "Mia, please" is his own
        val there = speakerOf(line, names) ?: names.filter { it.isNotBlank() && (speaker != null || line.trimStart().startsWith('*')) && startsWith(line, it) }.maxByOrNull { it.length }
        return when {
            line.isBlank() -> label + said
            there != null && there != speaker -> "\n" + label + said
            else -> said
        }
    }

    /**
     * What [composed] of [speaker] needs behind it when there is text [after] the cursor on the same line: that goes to a
     * line of its own, with the name of who said it when her line was cut in two. Empty when nothing has to change.
     */
    fun behind(composed: String, speaker: String?, names: List<String>, format: NameFormat, before: String, after: String): String {
        val rest = after.substringBefore('\n')
        if (format == NameFormat.NONE || rest.isBlank()) return ""
        val line = before.substringAfterLast('\n')
        if (line.isBlank()) return if (speaker == null && speakerOf(rest, names) == null) "" else "\n"
        if (!composed.startsWith("\n")) return ""
        val name = if (speakerOf(line, names) == null) "" else label(names)?.find(line)?.value.orEmpty()
        return "\n" + if (rest.first().isWhitespace()) name.trimEnd() else name
    }

    /** "*Mia bites her lip*" says who it is already; "Hope you like it" does not, only "*Hope smiles*" */
    private fun startsWith(text: String, name: String) = if (HerPhone.isWord(name)) Regex("^\\s*\\*+" + Regex.escape(name.trim()) + "(?![\\p{L}\\p{N}])").containsMatchIn(text) else
        Regex("^[^\\p{L}\\p{N}]*" + Regex.escape(name.trim()) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(text)

    /** [change] for what is said in [text], the names in front of the lines stay as they are in a group chat */
    fun keepingNames(context: Context, text: String, change: (String) -> String): String {
        val label = of(context)?.let { label(it.scene.partners) } ?: return change(text)
        if (!label.containsMatchIn(text)) return change(text)
        return text.split('\n').joinToString("\n") { line ->
            val name = label.find(line)?.value.orEmpty()
            val rest = line.substring(name.length)
            if (rest.isBlank()) line else name + change(rest)
        }
    }
}

/** puts in a line: in a group chat [hers] with the name of who talks in front, and it is her turn; else just the text */
internal fun WritingToolsView.insertSaid(text: String, hers: Boolean = true) {
    val group = GroupChat.of(context) ?: return insert(text)
    val ic = inputConnection() ?: return
    val before = ic.getTextBeforeCursor(1000, 0)?.toString().orEmpty()
    val after = ic.getTextAfterCursor(1000, 0)?.toString().orEmpty()
    val speaker = group.speaker.takeIf { hers }
    val names = group.scene.partners
    val format = GroupChat.format(context)
    val line = GroupChat.compose(text, speaker, names, format, before)
    insert(line, space = !line.startsWith("\n"), behind = GroupChat.behind(line, speaker, names, format, before, after))
    if (hers && GroupChat.said(context, group.speaker)) post { showTab(tab) }
}

/** puts in a line that only [name] can say: in a group chat she is the one who talks then */
internal fun WritingToolsView.insertSaidBy(name: String, text: String) {
    val state = Scenes.load(context)
    val focus = state.scene?.partners?.indexOf(name) ?: -1
    if (!GroupChat.isOn(state.scene, Story.of(context, state.scene))) return insert(text)
    // the user's character, or someone who is not in the scene any more
    if (focus < 0) return insertSaid(text, hers = false)
    if (focus != state.focus) Scenes.save(context, state.copy(focus = focus))
    insertSaid(text)
}

/** who talks, on top of the tabs that put lines in; a tap on another one and all of it is hers */
internal fun WritingToolsView.showSpeakers() {
    val state = Scenes.load(context)
    val story = Story.of(context, state.scene)
    if (!GroupChat.isOn(state.scene, story)) return
    val row = android.widget.LinearLayout(context)
    state.scene?.partners.orEmpty().forEachIndexed { i, name ->
        row.addView(chip((if (Turns.isWaiting(state.scene, story, name)) "⏳ " else "🗣 ") + name, i == state.focus) {
            Scenes.save(context, Scenes.load(context).copy(focus = i))
            showTab(tab)
        }, rowParams())
    }
    addRow(row)
}

/** turns the group chat on for a scene with several partners; then how the names are written, and whether the next one talks after each line */
internal fun WritingToolsView.showGroupChat(state: Scenes.State, story: SceneStory) {
    if (!Turns.isGroup(state.scene)) return
    fun show() = showTab(WritingToolsView.Tab.STORY)
    val on = GroupChat.isOn(state.scene, story)
    val flow = FlowLayout(context)
    flow.addView(chip(context.getString(R.string.writing_group), on) {
        Story.change(context) { it.copy(groupChat = !on) }
        show()
    }, flowParams())
    if (on) {
        val format = GroupChat.format(context)
        val name = state.scene?.partners?.getOrNull(state.focus).orEmpty()
        val sample = if (format == NameFormat.NONE) context.getString(R.string.writing_group_no_name) else format.pattern.format(name) + "…"
        flow.addView(chip(sample, false) {
            GroupChat.setFormat(context, NameFormat.entries[(format.ordinal + 1) % NameFormat.entries.size])
            show()
        }.apply { contentDescription = context.getString(R.string.writing_group_format, sample) }, flowParams())
        val next = GroupChat.goesOn(context)
        flow.addView(chip(context.getString(R.string.writing_group_next), next) {
            GroupChat.setGoesOn(context, !next)
            show()
        }, flowParams())
    }
    content.addView(flow, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
}
