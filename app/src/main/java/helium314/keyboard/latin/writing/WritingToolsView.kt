// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The writing tools, opened with a toolbar key over the keyboard: case, wrapping, moan tools, point of view and
 * counting for the selection or the word before the cursor, lists of sounds and beats to insert, and a grammar check
 * that runs on the phone.
 */
class WritingToolsView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    enum class Tab(val labelId: Int) { EDIT(R.string.writing_tab_edit), SOUNDS(R.string.writing_tab_sounds), CARDS(R.string.writing_tab_cards), CHECK(R.string.writing_tab_check) }

    private val density = resources.displayMetrics.density
    private val gap = (4 * density).toInt()
    private val padding = (10 * density).toInt()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var checkJob: Job? = null
    private var textColor = Color.BLACK
    private val accentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND)
    /** the text on the accent color: the theme's, or black or white when that is hard to read */
    private val onAccentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_ICON).let { color ->
        val accent = accentColor or 0xff000000.toInt()
        if (ColorUtils.calculateContrast(color or 0xff000000.toInt(), accent) >= 3) color
        else if (ColorUtils.calculateContrast(Color.BLACK, accent) > ColorUtils.calculateContrast(Color.WHITE, accent)) Color.BLACK
        else Color.WHITE
    }

    /** the app's text; null when the keyboard is not connected */
    var inputConnection: () -> InputConnection? = { null }
    var onClose: () -> Unit = {}
    /** whether spicy lists are shown in the current app */
    var spicyAllowed: () -> Boolean = { true }
    var locale: () -> Locale = { Locale.US }
    /** the app the keyboard types into */
    var packageName: () -> String? = { null }
    /** the height of the keyboard below, the panel takes its place */
    var keyboardHeight: () -> Int = { 0 }

    var tab = Tab.EDIT
        private set
    private var soundListName: String? = null
    private val tabRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val counter = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(padding, 0, padding, 0)
    }
    private val content = LinearLayout(context).apply { orientation = VERTICAL; setPadding(gap * 2, gap, gap * 2, gap * 3) }
    private val scroll = ScrollView(context).apply { isFillViewport = true; addView(content) }
    private var checker: GrammarChecker? = null
    private val divider = View(context)

    init {
        orientation = VERTICAL
        isClickable = true // the keyboard below does not get touches
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(tabRow)
            }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_close))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(gap * 2, gap * 2, gap * 2, gap * 2)
                contentDescription = context.getString(R.string.big_letters_close)
                setOnClickListener { feedback(it); onClose() }
                tag = "close"
            }, LayoutParams((44 * density).toInt(), LayoutParams.MATCH_PARENT))
        }
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, (44 * density).toInt()))
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, maxOf(1, density.toInt())))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = keyboardHeight()
        super.onMeasure(widthMeasureSpec, if (height > 0) MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY) else heightMeasureSpec)
    }

    fun start() {
        val colors = Settings.getValues().mColors
        textColor = colors.get(ColorType.KEY_TEXT)
        colors.setBackground(this, ColorType.MAIN_BACKGROUND)
        counter.setTextColor(ColorUtils.setAlphaComponent(textColor, 170))
        divider.setBackgroundColor(ColorUtils.setAlphaComponent(textColor, 30))
        (findViewWithTag<ImageView>("close"))?.setColorFilter(textColor)
        showTab(tab)
        updateCounter()
    }

    fun stop() {
        scope.coroutineContext.cancelChildren()
        checker?.close()
        checker = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    fun showTab(newTab: Tab) {
        tab = newTab
        tabRow.removeAllViews()
        Tab.entries.forEach { t ->
            tabRow.addView(tabView(context.getString(t.labelId), t == tab) { showTab(t) },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        (counter.parent as? ViewGroup)?.removeView(counter)
        content.removeAllViews()
        scroll.scrollTo(0, 0)
        when (tab) {
            Tab.EDIT -> showEdit()
            Tab.SOUNDS -> showSounds()
            Tab.CARDS -> showCards()
            Tab.CHECK -> showCheck()
        }
    }

    // ---------- edit ----------
    private fun showEdit() {
        content.addView(counter, LayoutParams(LayoutParams.MATCH_PARENT, (24 * density).toInt()))
        section(R.string.writing_case, listOf(
            "Aa ⇄" to { transform { WritingText.cycleCase(it) } },
            "ABC" to { transform { WritingText.upper(it) } },
            "abc" to { transform { WritingText.lower(it) } },
            "Sentence" to { transform { WritingText.sentence(it) } },
            "Title" to { transform { WritingText.title(it) } },
            "aLtErNaTe" to { transform { WritingText.alternating(it) } },
            "s p a c e" to { transform { WritingText.spaced(it) } },
        ))
        section(R.string.writing_wrap, WRAPS.map { (open, close) ->
            "$open…$close" to { wrap(open, close) }
        })
        section(R.string.writing_moan, listOf(
            context.getString(R.string.writing_stretch) to { transform { WritingText.stretch(it) } },
            context.getString(R.string.writing_stutter) to { transform { WritingText.stutter(it) } },
            context.getString(R.string.writing_trail) to { transform { WritingText.trail(it) } },
            context.getString(R.string.writing_intensity) to { transform { WritingText.intensity(it) } },
            context.getString(R.string.writing_broken) to { transform(paragraph = true) { WritingText.broken(it) } },
        ))
        section(R.string.writing_pov, WritingText.Person.entries.map { p ->
            "→ ${p.subject}" to { transform(paragraph = true) { text ->
                val from = WritingText.detectPerson(text) ?: return@transform text
                WritingText.changePerson(text, from, p)
            } }
        })
        section(R.string.writing_punctuation, PUNCTUATION.map { it to { insert(it, space = false) } })
        section(R.string.writing_synonyms, listOf(context.getString(R.string.writing_show_synonyms) to { showSynonyms() }))
        content.addView(synonymFlow)
        synonymFlow.removeAllViews()
    }

    private val synonymFlow by lazy { FlowLayout(context) }

    /** synonyms of the selection or the word before the cursor; a tap replaces the word */
    private fun showSynonyms() {
        synonymFlow.removeAllViews()
        val ic = inputConnection() ?: return
        val word = EditorText(ic).target(false)?.text?.trim() ?: return
        val synonyms = Thesaurus.synonyms(context, word)
        if (synonyms.isEmpty()) {
            synonymFlow.addView(chip(context.getString(R.string.writing_no_synonyms, word), false) { }.apply { isEnabled = false }, flowParams())
            return
        }
        synonyms.forEach { synonym ->
            synonymFlow.addView(chip(synonym, false) {
                transform { old -> synonym + old.substring(old.trimEnd().length) }
                showSynonyms()
            }, flowParams())
        }
    }

    private fun transform(paragraph: Boolean = false, change: (String) -> String) {
        val ic = inputConnection() ?: return
        val editor = EditorText(ic)
        val target = editor.target(paragraph) ?: return
        editor.replace(target, change(target.text))
        post { updateCounter() }
    }

    /** wraps the selection or the word before the cursor; without either an empty pair is started */
    private fun wrap(open: String, close: String) {
        val ic = inputConnection() ?: return
        val editor = EditorText(ic)
        val selected = ic.getSelectedText(0)
        if (selected.isNullOrEmpty()) {
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            if (before.isEmpty() || before.last().isWhitespace()) {
                editor.insertPair(open, close)
                return
            }
        }
        transform { WritingText.wrap(it.trimEnd(), open, close) + it.substring(it.trimEnd().length) }
    }

    private fun insert(text: String, space: Boolean = true) {
        val ic = inputConnection() ?: return
        if (space) EditorText(ic).insert(text) else { ic.finishComposingText(); ic.commitText(text, 1) }
        post { updateCounter() }
    }

    private fun updateCounter() {
        val text = inputConnection()?.let { EditorText(it).allText()?.first } ?: ""
        counter.text = context.getString(R.string.writing_count, WritingText.wordCount(text), WritingText.charCount(text))
    }

    // ---------- sounds ----------
    private fun showSounds() {
        val prefs = context.prefs()
        val voice = prefs.getString(PREF_VOICE, null)?.let { v -> Voice.entries.firstOrNull { it.name == v } }
        val allowed = WritingLists.load(context).filter { !it.nsfw || spicyAllowed() }
        val lists = allowed.filter { voice == null || it.voice == null || it.voice == voice }
        val allowedEntries = allowed.flatMapTo(HashSet()) { it.entries }
        // combos are not in a list, so they are kept as long as their parts could be
        val recent = WritingLists.recent(context).filter { it in allowedEntries || it.contains(' ') && spicyAllowed() }
        val shown = (if (recent.isEmpty()) emptyList() else listOf(WritingList(context.getString(R.string.writing_recent), false, recent))) + lists
        val list = shown.firstOrNull { it.name == soundListName } ?: lists.firstOrNull() ?: shown.firstOrNull()
        val sceneState = Scenes.load(context)
        val scene = sceneState.scene
        val fill = { text: String -> Scenes.fill(text, scene, sceneState.focus) }

        // tools: filter, random, combo, who {her} is, names, lists
        val tools = LinearLayout(context).apply { orientation = HORIZONTAL }
        val voiceLabel = when (voice) { Voice.HER -> R.string.writing_voice_her; Voice.HIM -> R.string.writing_voice_him; null -> R.string.writing_voice_all }
        val spicy = spicyAllowed()
        tools.addView(chip(context.getString(if (spicy) R.string.writing_spicy_on else R.string.writing_spicy_off), spicy) {
            SpicyApps.set(prefs, packageName(), !spicy)
            showTab(Tab.SOUNDS)
        }.apply { isEnabled = packageName() != null || !spicy }, rowParams())
        tools.addView(chip(context.getString(voiceLabel), voice != null) {
            val next = when (voice) { null -> Voice.HER; Voice.HER -> Voice.HIM; Voice.HIM -> null }
            prefs.edit().putString(PREF_VOICE, next?.name).apply()
            showTab(Tab.SOUNDS)
        }, rowParams())
        if (list != null) tools.addView(chip(context.getString(R.string.writing_random), false) {
            insertEntry(list.entries.random(), fill)
        }, rowParams())
        tools.addView(chip(context.getString(R.string.writing_combo), false) { combo(allowed, voice, fill) }, rowParams())
        val partners = scene?.partners.orEmpty()
        if (partners.size > 1) partners.forEachIndexed { i, name ->
            tools.addView(chip(name, i == sceneState.focus) {
                Scenes.save(context, sceneState.copy(focus = i))
                showTab(Tab.SOUNDS)
            }, rowParams())
        }
        tools.addView(chip(scene?.name?.takeIf { it.isNotBlank() }?.let { "👥 $it" } ?: context.getString(R.string.writing_scene_names), false) {
            context.startActivity(Intent(context, SceneEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, rowParams())
        tools.addView(chip("✎ " + context.getString(R.string.writing_edit_lists), false) {
            context.startActivity(Intent(context, WritingListEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, rowParams())
        content.addView(sideways(tools), LayoutParams(LayoutParams.MATCH_PARENT, chipHeight + gap * 2))

        // the lists in one row that scrolls sideways, so the sounds show right away
        val names = LinearLayout(context).apply { orientation = HORIZONTAL }
        shown.forEach { l ->
            names.addView(chip(l.name, l == list) { soundListName = l.name; showTab(Tab.SOUNDS) }, rowParams())
        }
        val namesScroll = sideways(names)
        content.addView(namesScroll, LayoutParams(LayoutParams.MATCH_PARENT, chipHeight + gap * 2))
        val selected = shown.indexOf(list)
        namesScroll.post { names.getChildAt(selected)?.let { namesScroll.scrollTo(maxOf(0, it.left - padding * 3), 0) } }
        if (list == null) return
        val entries = FlowLayout(context)
        list.entries.forEach { entry -> entries.addView(chip(fill(entry), false) { insertEntry(entry, fill) }, flowParams()) }
        content.addView(entries)
    }

    private fun sideways(row: View) = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) }

    private fun insertEntry(entry: String, fill: (String) -> String) {
        insert(fill(entry))
        WritingLists.addRecent(context, entry)
    }

    /** an action, a sound and a line, of her or him (a random one of both without the filter) */
    private fun combo(lists: List<WritingList>, voice: Voice?, fill: (String) -> String) {
        val who = voice ?: Voice.entries.random()
        fun pick(kind: Kind): String? {
            // spicy before clean, and hers or his before lists for both
            val candidates = lists.filter { it.kind == kind && (it.voice == null || it.voice == who) }
            val pool = candidates.filter { it.nsfw && it.voice == who }.ifEmpty { candidates.filter { it.nsfw } }.ifEmpty { candidates }
            return pool.randomOrNull()?.entries?.randomOrNull()
        }
        val parts = listOfNotNull(pick(Kind.BEAT), pick(Kind.MOAN), pick(Kind.TALK))
        if (parts.isNotEmpty()) insertEntry(parts.joinToString(" "), fill)
    }

    // ---------- cards ----------
    private fun showCards() {
        val tools = LinearLayout(context).apply { orientation = HORIZONTAL }
        listOf(CardKind.CHARACTER to R.string.writing_card_character, CardKind.BIBLE to R.string.writing_card_bible,
            CardKind.SNIPPET to R.string.writing_card_snippet).forEach { (kind, label) ->
            tools.addView(chip("+ ${kind.icon} " + context.getString(label), false) { editCard(null, kind) }, rowParams())
        }
        val draftsOn = Drafts.enabled(context)
        tools.addView(chip(context.getString(if (draftsOn) R.string.writing_drafts_on else R.string.writing_drafts_off), draftsOn) {
            context.prefs().edit().putBoolean(Drafts.PREF, !draftsOn).apply()
            showTab(Tab.CARDS)
        }, rowParams())
        content.addView(sideways(tools), LayoutParams(LayoutParams.MATCH_PARENT, chipHeight + gap * 2))
        showDrafts()
        val cards = Cards.load(context)
        if (cards.isEmpty()) {
            content.addView(message(context.getString(R.string.writing_cards_empty)))
            return
        }
        val sceneState = Scenes.load(context)
        CardKind.entries.forEach { kind ->
            val ofKind = cards.filter { it.kind == kind }.sortedBy { it.title.lowercase() }
            if (ofKind.isEmpty()) return@forEach
            val flow = FlowLayout(context)
            ofKind.forEach { card ->
                flow.addView(chip("${kind.icon} ${card.title}", false) {
                    insert(Scenes.fill(Cards.pasteText(card, cards), sceneState.scene, sceneState.focus), space = false)
                }.apply { setOnLongClickListener { editCard(card.id, kind); true } }, flowParams())
            }
            content.addView(flow)
        }
        content.addView(TextView(context).apply {
            setText(R.string.writing_cards_help)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 140))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(gap * 2, gap * 2, gap * 2, 0)
        })
    }

    /** the saved texts of fields, the ones of this app first; a long press asks to delete */
    private fun showDrafts() {
        val app = packageName()
        val drafts = Drafts.load(context).sortedByDescending { it.app == app }.take(MAX_DRAFTS)
        if (drafts.isEmpty()) return
        content.addView(TextView(context).apply {
            setText(R.string.writing_drafts)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isAllCaps = true
            letterSpacing = 0.06f
            setPadding(gap * 2, gap * 3, 0, gap)
        })
        val flow = FlowLayout(context)
        drafts.forEach { draft ->
            val deleting = draft == draftToRemove
            val label = if (deleting) context.getString(R.string.writing_draft_delete)
                else "📝 " + draft.text.replace('\n', ' ').let { if (it.length > 40) it.take(40) + "…" else it }
            flow.addView(chip(label, deleting) {
                if (deleting) Drafts.remove(context, draft) else insert(draft.text, space = false)
                draftToRemove = null
                showTab(Tab.CARDS)
            }.apply {
                setOnLongClickListener { draftToRemove = draft; showTab(Tab.CARDS); true }
            }, flowParams())
        }
        content.addView(flow)
    }
    private var draftToRemove: Draft? = null

    private fun editCard(id: String?, kind: CardKind) {
        context.startActivity(Intent(context, CardEditActivity::class.java)
            .putExtra(CardEditActivity.EXTRA_ID, id)
            .putExtra(CardEditActivity.EXTRA_KIND, kind.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------- grammar check ----------
    private fun showCheck() {
        val engine = checker ?: GrammarChecker(context).also { checker = it }
        if (!engine.isAvailable) {
            content.addView(message(context.getString(R.string.writing_check_unavailable)))
            return
        }
        content.addView(message(context.getString(R.string.writing_checking)))
        val ic = inputConnection() ?: return
        val (text, offset) = EditorText(ic).allText() ?: return
        checkJob?.cancel()
        checkJob = scope.launch {
            val issues = withContext(Dispatchers.Default) { synchronized(engine) { engine.check(text, locale()) } }
            val repeats = Thesaurus.repeats(text).take(MAX_REPEATS)
            if (tab != Tab.CHECK) return@launch
            content.removeAllViews()
            if (issues.isEmpty() && repeats.isEmpty()) {
                content.addView(message(context.getString(R.string.writing_check_fine)))
                return@launch
            }
            val canFix = offset >= 0
            repeats.forEach { (word, count) -> content.addView(repeatView(text, offset, word, count, canFix)) }
            if (canFix && issues.any { it.isSpelling && it.suggestions.isNotEmpty() }) {
                content.addView(FlowLayout(context).apply {
                    addView(chip(context.getString(R.string.writing_fix_spelling), true) {
                        // from the end, so earlier positions stay right
                        issues.filter { it.isSpelling && it.suggestions.isNotEmpty() }.sortedByDescending { it.start }
                            .forEach { EditorText(ic).replaceRange(offset + it.start, offset + it.end, it.suggestions[0]) }
                        post { showTab(Tab.CHECK) }
                    }, flowParams())
                })
            }
            issues.forEach { issue -> content.addView(issueView(text, offset, issue, canFix)) }
        }
    }

    /** a word used often, with synonyms: a tap replaces its last use */
    private fun repeatView(text: String, offset: Int, word: String, count: Int, canFix: Boolean): View {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padding, gap * 2, padding, gap * 2)
            background = rounded(ColorUtils.setAlphaComponent(textColor, 14), 12f, ColorUtils.setAlphaComponent(textColor, 30))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(gap, gap, gap, gap) }
        }
        box.addView(TextView(context).apply {
            this.text = context.getString(R.string.writing_repeated, word, count)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        })
        val last = Regex("(?<![\\p{L}'’])" + Regex.escape(word) + "(?![\\p{L}'’])", RegexOption.IGNORE_CASE).findAll(text).lastOrNull()
        val fixes = FlowLayout(context)
        Thesaurus.synonyms(context, word).forEach { synonym ->
            fixes.addView(chip(synonym, false) {
                if (!canFix || last == null) return@chip
                val fix = WritingText.matchCase(last.value, synonym)
                inputConnection()?.let { EditorText(it).replaceRange(offset + last.range.first, offset + last.range.last + 1, fix) }
                post { showTab(Tab.CHECK) }
            }, flowParams())
        }
        box.addView(fixes)
        return box
    }

    private fun issueView(text: String, offset: Int, issue: GrammarIssue, canFix: Boolean): View {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padding, gap * 2, padding, gap * 2)
            background = rounded(ColorUtils.setAlphaComponent(textColor, 14), 12f, ColorUtils.setAlphaComponent(textColor, 30))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(gap, gap, gap, gap) }
        }
        val marked = text.substring(issue.start, issue.end)
        box.addView(TextView(context).apply {
            this.text = if (marked.isBlank()) issue.message else "“${marked.take(40)}” · ${issue.message}"
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        })
        if (issue.suggestions.isNotEmpty()) {
            val fixes = FlowLayout(context)
            issue.suggestions.forEach { fix ->
                fixes.addView(chip(fix.ifEmpty { context.getString(R.string.writing_remove) }, false) {
                    if (!canFix) return@chip
                    inputConnection()?.let { EditorText(it).replaceRange(offset + issue.start, offset + issue.end, fix) }
                    post { showTab(Tab.CHECK) }
                }, flowParams())
            }
            box.addView(fixes)
        }
        return box
    }

    // ---------- views ----------
    private fun section(titleId: Int, buttons: List<Pair<String, () -> Unit>>) {
        content.addView(TextView(context).apply {
            text = context.getString(titleId)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.06f
            isAllCaps = true
            setPadding(gap * 2, gap * 3, 0, gap)
        })
        val flow = FlowLayout(context)
        buttons.forEach { (label, action) -> flow.addView(chip(label, false) { action() }, flowParams()) }
        content.addView(flow)
    }

    private fun message(text: String) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(ColorUtils.setAlphaComponent(textColor, 200))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(padding * 2, padding * 2, padding * 2, padding * 2)
    }

    private fun rowParams() = LayoutParams(LayoutParams.WRAP_CONTENT, chipHeight).apply { setMargins(gap, gap, gap, gap) }
    private fun flowParams() = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, chipHeight)
    private val chipHeight = (36 * density).toInt()

    private fun chip(label: String, selected: Boolean, big: Boolean = false, onClick: () -> Unit) = TextView(context).apply {
        text = label
        contentDescription = label
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        minWidth = (48 * density).toInt()
        setPadding(gap * 3, 0, gap * 3, 0)
        setTextColor(if (selected) onAccentColor else textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (big) 16f else 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val outline = ColorUtils.setAlphaComponent(textColor, 50)
        val fill = if (selected) accentColor else Color.TRANSPARENT
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed),
                rounded(ColorUtils.compositeColors(ColorUtils.setAlphaComponent(textColor, 40), fill), 8f, if (selected) 0 else outline))
            addState(intArrayOf(), rounded(fill, 8f, if (selected) 0 else outline))
        }
        setOnClickListener { feedback(it); onClick() }
    }

    private fun rounded(color: Int, radiusDp: Float, stroke: Int = 0): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp * density
        setColor(color)
        if (stroke != 0) setStroke(maxOf(1, density.toInt()), stroke)
    }

    /** a tab: its name, with a line under it when it is the shown one */
    private fun tabView(label: String, selected: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setPadding(gap * 4, 0, gap * 4, 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (selected) textColor else ColorUtils.setAlphaComponent(textColor, 150))
        if (selected) background = object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            override fun draw(canvas: Canvas) {
                val b = bounds
                val h = 3 * density
                val inset = gap * 3f
                canvas.drawRoundRect(b.left + inset, b.bottom - h, b.right - inset, b.bottom + h, h, h, paint)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        setOnClickListener { feedback(it); onClick() }
    }

    private fun feedback(view: View) = AudioAndHapticFeedbackManager.getInstance()
        .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)

    /** puts the children in rows, a new row when one is full */
    private inner class FlowLayout(context: Context) : ViewGroup(context) {
        init { setPadding(gap, 0, gap, 0) }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            var x = 0
            var y = 0
            var rowHeight = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val lp = child.layoutParams as MarginLayoutParams
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY))
                val w = child.measuredWidth + gap * 2
                if (x > 0 && x + w > width) { x = 0; y += rowHeight; rowHeight = 0 }
                x += w
                rowHeight = maxOf(rowHeight, child.measuredHeight + gap * 2)
            }
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), y + rowHeight + paddingTop + paddingBottom)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l - paddingLeft - paddingRight
            var x = 0
            var y = paddingTop
            var rowHeight = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val w = child.measuredWidth + gap * 2
                if (x > 0 && x + w > width) { x = 0; y += rowHeight; rowHeight = 0 }
                child.layout(paddingLeft + x + gap, y + gap, paddingLeft + x + gap + child.measuredWidth, y + gap + child.measuredHeight)
                x += w
                rowHeight = maxOf(rowHeight, child.measuredHeight + gap * 2)
            }
        }
    }

    companion object {
        private const val PREF_VOICE = "writing_voice"
        private const val MAX_DRAFTS = 30
        private const val MAX_REPEATS = 6
        val WRAPS = listOf("*" to "*", "((" to "))", "\"" to "\"", "_" to "_", "**" to "**", "~~" to "~~", "(" to ")", "[" to "]")
        val PUNCTUATION = listOf("—", "–", "…", "“", "”", "‘", "’", "~", "♡", "❤")
    }
}
