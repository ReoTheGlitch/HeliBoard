// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R

/** Prompts for replies to a message of a partner, written as the user's character. */
object ReplyIdeas {
    /** longest message that is answered, a longer one would not leave room for the scene */
    const val MAX_MESSAGE = 1000
    private const val CARDS_BUDGET = 1000
    private const val STORY_BUDGET = 400
    private const val STORY_EVENTS = 4
    /** as set by password managers, ClipDescription.EXTRA_IS_SENSITIVE needs Android 13 */
    private const val SENSITIVE = "android.content.extra.IS_SENSITIVE"

    /**
     * the message to answer ([text], null when there is none) and who wrote it, null without a scene; [scene] is its name;
     * [by] is the partner who answers in a [GroupChat], null for the user's character
     */
    class Message(val text: String?, val from: String?, val sensitive: Boolean = false, val scene: String? = null, val by: String? = null)

    /** what the model is told, all from the scene of the message */
    class Setting(val me: String, val cards: String, val voices: String, val story: String, val heat: String?,
        /** who of them is a client */
        val clients: String = "",
        /** what is due now, see [Consequences] */
        val now: String = "",
        val notes: AiNotes = AiNotes(),
        /** whose [heat] it is, null for who wrote the message */
        val heatOf: String? = null)

    /** the text in the clipboard as a message, without text if there is none or it is sensitive like a password */
    fun fromClipboard(context: Context, from: String?): Message {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = runCatching { clipboard.primaryClip }.getOrNull()?.takeIf { it.itemCount > 0 } ?: return Message(null, from)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && clip.description?.extras?.getBoolean(SENSITIVE) == true)
            return Message(null, from, sensitive = true)
        return Message(clip.getItemAt(0).text?.toString()?.trim()?.ifEmpty { null }, from)
    }

    /** [message], or the one for the scene of [state] when another was chosen since: from {her} when who wrote it is not in it */
    fun forScene(message: Message, state: Scenes.State, story: SceneStory = SceneStory()): Message {
        val partners = state.scene?.partners.orEmpty().filter { it.isNotBlank() }
        if (GroupChat.isOn(state.scene, story)) {
            // who talks answers, and the user's character when the message is her own
            val speaker = partners.getOrNull(state.focus) ?: partners.first()
            val writer = message.from?.takeIf { it in writers(state.scene) } ?: speaker
            val by = speaker.takeIf { it != writer }
            return if (writer == message.from && by == message.by && state.scene?.name == message.scene) message
                else Message(message.text, writer, message.sensitive, state.scene?.name, by)
        }
        val from = message.from?.takeIf { it in partners }
            ?: state.scene?.partners?.getOrNull(state.focus)?.takeIf { it.isNotBlank() } ?: partners.firstOrNull()
        if (from == message.from && state.scene?.name == message.scene && message.by == null) return message
        return Message(message.text, from, message.sensitive, state.scene?.name)
    }

    /** who can have written a message in a group chat: the partners and the user's character */
    fun writers(scene: Scene?): List<String> = (Turns.partners(scene) + scene?.me.orEmpty().trim()).filter { it.isNotEmpty() }.distinct()

    /** who most likely wrote the message that [speaker] answers: who had the last turn before, else the user's character */
    fun writer(scene: Scene?, story: SceneStory, speaker: String): String {
        val others = writers(scene).filter { it != speaker }
        return story.turns.lastOrNull { it in others } ?: others.lastOrNull() ?: speaker
    }

    fun setting(context: Context, message: Message, spicy: Boolean, app: String? = null): Setting {
        val state = Scenes.load(context)
        val scene = state.scene
        val focus = scene?.partners?.indexOf(message.by ?: message.from)?.takeIf { it >= 0 } ?: state.focus
        val cards = Cards.load(context)
        val story = Story.of(context, scene)
        val group = if (message.by == null) null else GroupChat.of(context, state.copy(focus = focus), story)
        val notes = AiNotes.of(context, state.copy(focus = focus), app, spicy, group)
        val voices = HerVoice.forAi(scene, cards, focus, spicy && !notes.teasing)
        // the clients come on their own, so they are not cut
        val recap = Story.recapText(scene, story.copy(clients = emptyList()), STORY_EVENTS)
        val now = Consequences.forAi(story, Ledger.currency(context))
        val clients = Clients.forAi(story, listOfNotNull(message.from) + Story.people(scene, story),
            message.text.orEmpty() + "\n" + now + "\n" + story.recap.takeLast(STORY_EVENTS).joinToString("\n"), Ledger.currency(context))
        val heat = Story.heat(scene, story, focus)
        return Setting(
            message.by ?: scene?.me?.trim().orEmpty(),
            AiIdeas.cardsText(scene, cards, focus, AiNotes.room(CARDS_BUDGET, voices, notes)),
            voices,
            if (recap.length <= STORY_BUDGET) recap else recap.take(STORY_BUDGET - 1).substringBeforeLast(' ') + "…",
            // 0 is also what a story has that does not use it
            if (heat == 0) null else "$heat of ${Story.MAX_HEAT}" +
                context.resources.getStringArray(R.array.writing_heat_stages).getOrNull(heat)?.let { " ($it)" }.orEmpty(),
            clients,
            now,
            notes,
            message.by,
        )
    }

    fun build(message: String, from: String?, setting: Setting, spicy: Boolean): String {
        val her = from?.trim()?.ifEmpty { null } ?: "the partner"
        val me = setting.me.ifEmpty { "the user" }
        val system = LlmPrompts.SYSTEM.substringBefore(" Reply with only") +
            " Reply with only the ${AiIdeas.COUNT} replies, numbered 1. 2. 3., one per line, nothing before or after them."
        val user = buildString {
            append("Write ${AiIdeas.COUNT} different short replies to the message of $her below, as $me would write them: ")
            append(if (spicy && !setting.notes.teasing) "one playful and teasing, one romantic, one bold and explicit. " else "one playful, one romantic, one bold but not explicit. ")
            append("Each at most 30 words, written by $me to $her. Answer what the message says, do not repeat it, and do not write for $her.")
            append("\n$me and $her are adults, 18 or older.")
            if (setting.cards.isNotBlank()) append("\n\nCharacters and story:\n").append(setting.cards.trim())
            if (setting.voices.isNotBlank()) append("\n\nHow they talk:\n").append(setting.voices.trim())
            if (setting.notes.text.isNotBlank()) append("\n\n").append(setting.notes.text.trim())
            if (setting.story.isNotBlank()) append("\n\nWhat happened: ").append(setting.story.trim())
            if (setting.now.isNotBlank()) append("\n").append(setting.now.trim())
            if (setting.clients.isNotBlank()) append("\n").append(setting.clients.trim())
            setting.heat?.let { append("\nHow far ${setting.heatOf ?: her} is: ").append(it) }
            append("\n\nThe message of $her:\n").append(message.trim())
        }
        return LlmPrompts.chatMl(system, user)
    }

    /** the replies, without "Jake:" before them */
    fun parse(output: String, me: String): List<String> {
        val name = if (me.isBlank()) "me" else Regex.escape(me.trim())
        val label = Regex("^\\*{0,2}(?:$name)\\*{0,2}\\s*:\\s*\\*{0,2}\\s*", RegexOption.IGNORE_CASE)
        return AiIdeas.parse(output).map { it.replaceFirst(label, "").trim() }.filter { it.isNotEmpty() }
    }
}

/** the button that takes the selected text or the clipboard as the message to answer */
internal fun WritingToolsView.replyChip() = chip(context.getString(R.string.writing_reply), reply != null) { takeMessage() }

private fun WritingToolsView.takeMessage() {
    val state = Scenes.load(context)
    val partners = state.scene?.partners.orEmpty()
    val story = Story.of(context, state.scene)
    val from = (partners.getOrNull(state.focus)?.takeIf { it.isNotBlank() } ?: partners.firstOrNull { it.isNotBlank() })
        ?.let { her -> if (GroupChat.isOn(state.scene, story)) ReplyIdeas.writer(state.scene, story, her) else her }
    val selected = inputConnection()?.getSelectedText(0)?.toString()?.trim()?.ifEmpty { null }
    val message = if (selected != null) ReplyIdeas.Message(selected, from) else ReplyIdeas.fromClipboard(context, from)
    message.text?.let { text ->
        if (LlmPrompts.involvesMinors(text)) return toast(context.getString(R.string.writing_ai_adults_only))
        if (text.length > ReplyIdeas.MAX_MESSAGE)
            return toast(context.getString(R.string.writing_ai_too_long, text.length, ReplyIdeas.MAX_MESSAGE))
    }
    clearAi()
    reply = ReplyIdeas.forScene(message, state, story)
    showTab(WritingToolsView.Tab.AI)
}

/** the message, who wrote it, and the button to ask for replies; the replies are shown like ideas */
internal fun WritingToolsView.showReply() {
    val state = Scenes.load(context)
    val story = Story.of(context, state.scene)
    val message = ReplyIdeas.forScene(reply ?: return, state, story)
    if (message !== reply) {
        clearAi() // the replies were for the other scene
        reply = message
    }
    val text = message.text
    if (text == null) {
        content.addView(message(context.getString(if (message.sensitive) R.string.writing_reply_sensitive else R.string.writing_reply_empty)))
        return
    }
    content.addView(TextView(context).apply {
        this.text = text
        maxLines = 4
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(padding, gap * 2, padding, gap * 2)
        background = rounded(ColorUtils.setAlphaComponent(textColor, 14), 12f, ColorUtils.setAlphaComponent(textColor, 50))
        layoutParams = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(gap * 2, gap, gap * 2, gap) }
    })
    if (isWritingReplies) return
    val flow = FlowLayout(context)
    val group = GroupChat.isOn(state.scene, story)
    val partners = if (group) ReplyIdeas.writers(state.scene) else state.scene?.partners.orEmpty().filter { it.isNotBlank() }.distinct()
    if (partners.size > 1) partners.forEach { name ->
        flow.addView(chip(name, name == message.from) {
            clearAi() // the replies were for someone else
            reply = ReplyIdeas.Message(text, name, scene = message.scene)
            showTab(WritingToolsView.Tab.AI)
        }, flowParams())
    }
    if (!hasReplies) {
        flow.addView(chip(if (group) context.getString(R.string.writing_group_reply, message.by ?: state.scene?.me.orEmpty().trim().ifEmpty { "…" })
            else context.getString(R.string.writing_reply_write), true) { startReply(message) }, flowParams())
        flow.addView(chip(context.getString(R.string.writing_ai_discard), false) { reply = null; showTab(WritingToolsView.Tab.AI) }, flowParams())
    }
    if (flow.childCount > 0) content.addView(flow)
}

/** asks the model for replies to [asked] */
internal fun WritingToolsView.startReply(asked: ReplyIdeas.Message) {
    val message = Scenes.load(context).let { ReplyIdeas.forScene(asked, it, Story.of(context, it.scene)) }
    reply = message
    val text = message.text ?: return
    val spicy = spicyAllowed()
    val setting = ReplyIdeas.setting(context, message, spicy, packageName())
    if (listOf(text, setting.cards, setting.voices, setting.story, setting.clients, setting.now).any { LlmPrompts.involvesMinors(it) } || setting.notes.involvesMinors ||
        Scenes.load(context).scene.let { AdultsOnly.sceneSaysUnderage(it, Cards.load(context), Story.of(context, it), text) })
        return toast(context.getString(R.string.writing_ai_adults_only))
    askIdeas(WritingToolsView.IdeasRun(null, message), ReplyIdeas.build(text, message.from, setting, spicy)) {
        ReplyIdeas.parse(it, setting.me).map { line -> setting.notes.styled(line, locale()) }
    }
}
