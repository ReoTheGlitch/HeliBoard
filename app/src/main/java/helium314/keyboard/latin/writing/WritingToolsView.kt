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
import android.provider.UserDictionary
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
import android.widget.Toast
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
 * that runs on the phone, and an optional local AI model that fixes, rewrites or continues the text.
 */
class WritingToolsView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    enum class Tab(val labelId: Int) { EDIT(R.string.writing_tab_edit), SOUNDS(R.string.writing_tab_sounds), CARDS(R.string.writing_tab_cards), STORY(R.string.writing_tab_story), CHECK(R.string.writing_tab_check), AI(R.string.writing_tab_ai) }

    private val density = resources.displayMetrics.density
    private val gap = (4 * density).toInt()
    private val padding = (10 * density).toInt()
    // made once, not for each of the many chips
    private val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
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
    /** after a change of the settings in the panel (spicy here), so the suggestions follow at once */
    var onSettingsChanged: () -> Unit = {}
    /** whether spicy lists are shown in the current app */
    var spicyAllowed: () -> Boolean = { true }
    var locale: () -> Locale = { Locale.US }
    /** the app the keyboard types into */
    var packageName: () -> String? = { null }
    /** the height of the keyboard below, the panel takes its place */
    var keyboardHeight: () -> Int = { 0 }

    var tab = context.prefs().getString(PREF_TAB, null)?.let { t -> Tab.entries.firstOrNull { it.name == t } } ?: Tab.EDIT
        private set
    private var soundListName: String? = context.prefs().getString(PREF_LIST, null)
    /** where each tab was scrolled to, so coming back (or a change in the tab) does not jump to the top */
    private val scrollPositions = HashMap<Tab, Int>()
    private val tabRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val counter = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(padding, gap, padding, gap)
        minHeight = (24 * density).toInt()
    }
    private val content = LinearLayout(context).apply { orientation = VERTICAL; setPadding(gap * 2, gap, gap * 2, gap * 3) }
    private val scroll = ScrollView(context).apply { isFillViewport = true; addView(content) }
    private var checker: GrammarChecker? = null
    private val divider = View(context)

    /** the last change of the tools: [old] was replaced by [new] at [start] (absolute) in [app] */
    private class Change(val app: String?, val start: Int, val old: String, val new: String)
    private var lastChange: Change? = null
    private val undoView by lazy { TextView(context).apply {
        text = "↶"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        setPadding(gap * 3, 0, gap * 3, 0)
        contentDescription = context.getString(R.string.writing_undo)
        setOnClickListener { feedback(it); undo() }
    } }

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
            addView(undoView, 1, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            minimumHeight = (44 * density).toInt()
        }
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, maxOf(1, density.toInt())))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = keyboardHeight()
        super.onMeasure(widthMeasureSpec, if (height > 0) MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY) else heightMeasureSpec)
    }

    fun start() {
        if (lastChange?.app != packageName()) lastChange = null
        openStoryApp()
        updateUndo()
        val colors = Settings.getValues().mColors
        textColor = colors.get(ColorType.KEY_TEXT)
        colors.setBackground(this, ColorType.MAIN_BACKGROUND)
        counter.setTextColor(ColorUtils.setAlphaComponent(textColor, 170))
        divider.setBackgroundColor(ColorUtils.setAlphaComponent(textColor, 30))
        (findViewWithTag<ImageView>("close"))?.setColorFilter(textColor)
        showTab(tab)
        updateCounter()
        if (!Thesaurus.isLoaded) scope.launch {
            withContext(Dispatchers.IO) { Thesaurus.preload(context.applicationContext) }
            if (tab == Tab.EDIT && synonymFlow.parent != null) showSynonyms(quiet = true)
        }
    }

    fun stop() {
        closeStoryApp()
        scope.coroutineContext.cancelChildren()
        cancelAi()
        // a check may still run in native code: close when it is done, not under it
        checker?.let { engine -> kotlin.concurrent.thread { synchronized(engine) { engine.close() } } }
        checker = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    fun showTab(newTab: Tab) {
        if (content.childCount > 0) scrollPositions[tab] = scroll.scrollY
        if (newTab != tab) context.prefs().edit().putString(PREF_TAB, newTab.name).apply()
        tab = newTab
        tabRow.removeAllViews()
        Tab.entries.forEach { t ->
            tabRow.addView(tabView(context.getString(t.labelId), t == tab) { showTab(t) },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        (counter.parent as? ViewGroup)?.removeView(counter)
        content.removeAllViews()
        when (tab) {
            Tab.EDIT -> showEdit()
            Tab.SOUNDS -> showSounds()
            Tab.CARDS -> showCards()
            Tab.STORY -> showStory()
            Tab.CHECK -> showCheck()
            Tab.AI -> showAi()
        }
        val y = scrollPositions[tab] ?: 0
        scroll.scrollTo(0, y)
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ---------- undo ----------
    private fun updateUndo() {
        undoView.setTextColor(textColor)
        undoView.visibility = if (lastChange == null) GONE else VISIBLE
    }

    /** runs [action] and remembers what it changed in the text, so it can be undone */
    private fun recording(action: () -> Unit) {
        val ic = inputConnection()
        val before = ic?.let { EditorText(it).allText() }
        action()
        val after = ic?.let { EditorText(it).allText() }
        if (before != null && after != null && before.second >= 0 && before.second == after.second && before.first != after.first) {
            val a = before.first
            val b = after.first
            var prefix = 0
            while (prefix < a.length && prefix < b.length && a[prefix] == b[prefix]) prefix++
            var suffix = 0
            while (suffix < a.length - prefix && suffix < b.length - prefix && a[a.length - 1 - suffix] == b[b.length - 1 - suffix]) suffix++
            lastChange = Change(packageName(), before.second + prefix, a.substring(prefix, a.length - suffix), b.substring(prefix, b.length - suffix))
        } else if (before != null && after != null && before.first != after.first) {
            lastChange = null // the app does not tell positions, undo could change the wrong text
        }
        updateUndo()
    }

    private fun undo() {
        val change = lastChange ?: return
        lastChange = null
        updateUndo()
        val ic = inputConnection() ?: return
        val (text, offset) = EditorText(ic).allText() ?: return
        val at = change.start - offset
        if (offset < 0 || at < 0 || !text.startsWith(change.new, at)) {
            toast(context.getString(R.string.writing_undo_gone))
            return
        }
        EditorText(ic).replaceRange(change.start, change.start + change.new.length, change.old)
        post { showTab(tab) }
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    // ---------- edit ----------
    private fun showEdit() {
        content.addView(counter, LayoutParams(LayoutParams.MATCH_PARENT, (24 * density).toInt()))
        section(R.string.writing_case, listOf(
            "Aa ⇄" to { transform { WritingText.cycleCase(it) } },
            "ABC" to { transform { WritingText.upper(it, locale()) } },
            "abc" to { transform { WritingText.lower(it, locale()) } },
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
                val from = WritingText.detectPerson(text)
                if (from == null) { post { toast(context.getString(R.string.writing_no_person)) }; text }
                else WritingText.changePerson(text, from, p)
            } }
        })
        section(R.string.writing_punctuation, PUNCTUATION.map { it to { insert(it, space = false) } })
        section(R.string.writing_synonyms, listOf(context.getString(R.string.writing_show_synonyms) to { showSynonyms() }))
        (synonymFlow.parent as? ViewGroup)?.removeView(synonymFlow)
        content.addView(synonymFlow)
        synonymFlow.removeAllViews()
        if (Thesaurus.isLoaded) showSynonyms(quiet = true)
    }

    private val synonymFlow by lazy { FlowLayout(context) }

    /** synonyms of the selection or the word before the cursor; a tap replaces the word */
    private fun showSynonyms(quiet: Boolean = false) {
        synonymFlow.removeAllViews()
        val ic = inputConnection() ?: return
        val word = EditorText(ic).target(false)?.text?.trim()
        if (word.isNullOrEmpty()) {
            if (!quiet) toast(context.getString(R.string.writing_nothing_selected))
            return
        }
        val synonyms = Thesaurus.synonyms(context, word)
        if (synonyms.isEmpty()) {
            if (quiet) return
            synonymFlow.addView(chip(context.getString(R.string.writing_no_synonyms, word), false) { }.apply { isEnabled = false }, flowParams())
            return
        }
        synonyms.forEach { synonym ->
            synonymFlow.addView(chip(synonym, false, wrap = true) {
                transform { old -> synonym + old.substring(old.trimEnd().length) }
                showSynonyms()
            }, flowParams())
        }
    }

    private fun transform(paragraph: Boolean = false, change: (String) -> String) {
        val ic = inputConnection() ?: return
        val editor = EditorText(ic)
        val target = editor.target(paragraph)
        if (target == null) {
            toast(context.getString(R.string.writing_nothing_selected))
            return
        }
        recording { editor.replace(target, change(target.text)) }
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
                recording { editor.insertPair(open, close) }
                return
            }
        }
        transform { WritingText.wrap(it.trimEnd(), open, close) + it.substring(it.trimEnd().length) }
    }

    private fun insert(text: String, space: Boolean = true) {
        val ic = inputConnection() ?: return
        recording { if (space) EditorText(ic).insert(text) else { ic.finishComposingText(); ic.commitText(text, 1) } }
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
            .let { l -> if (Scenes.heat(context) >= 3) l.sortedByDescending { it.nsfw } else l } // hot scene: spicy first
        val allowedEntries = allowed.flatMapTo(HashSet()) { it.entries }
        // combos are not in a list, so they are kept as long as their parts could be
        val recent = WritingLists.recent(context).filter { it in allowedEntries || it.contains(' ') && spicyAllowed() }
        val favorites = WritingLists.favorites(context).filter { it in allowedEntries || it.contains(' ') && spicyAllowed() }
        // lists that are not in the file: they can't be added to, their lines are changed in their own lists
        val made = listOfNotNull(
            recent.takeIf { it.isNotEmpty() }?.let { WritingList(context.getString(R.string.writing_recent), false, it) },
            favorites.takeIf { it.isNotEmpty() }?.let { WritingList(context.getString(R.string.writing_favorites), false, it) },
        )
        val shown = made + lists
        val list = shown.firstOrNull { it.name == soundListName } ?: lists.firstOrNull() ?: shown.firstOrNull()
        val sceneState = Scenes.load(context)
        val scene = sceneState.scene
        val money = Ledger.amounts(context, scene)
        val fill = { text: String -> Scenes.fill(text, scene, sceneState.focus, money) }

        // tools: filter, random, combo, who {her} is, names, lists
        val tools = LinearLayout(context).apply { orientation = HORIZONTAL }
        val voiceLabel = when (voice) { Voice.HER -> R.string.writing_voice_her; Voice.HIM -> R.string.writing_voice_him; null -> R.string.writing_voice_all }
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
        // last, so it is not hit by mistake: it also changes the suggestions in this app
        val spicy = spicyAllowed()
        tools.addView(chip(context.getString(if (spicy) R.string.writing_spicy_on else R.string.writing_spicy_off), spicy) {
            SpicyApps.set(prefs, packageName(), !spicy)
            onSettingsChanged()
            toast(context.getString(if (spicy) R.string.writing_spicy_now_off else R.string.writing_spicy_now_on))
            showTab(Tab.SOUNDS)
        }.apply { setEnabledLook(packageName() != null || !spicy) }, rowParams())
        content.addView(sideways(tools), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // the scenes, to change between roleplays without leaving the chat
        if (sceneState.scenes.size > 1) {
            val scenes = LinearLayout(context).apply { orientation = HORIZONTAL }
            sceneState.scenes.forEachIndexed { i, s ->
                scenes.addView(chip("👥 " + s.name.ifBlank { (i + 1).toString() }, i == sceneState.active) {
                    Scenes.save(context, sceneState.copy(active = i, focus = 0))
                    showTab(Tab.SOUNDS)
                }, rowParams())
            }
            content.addView(sideways(scenes), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        // the lists in one row that scrolls sideways, so the sounds show right away
        val names = LinearLayout(context).apply { orientation = HORIZONTAL }
        shown.forEach { l ->
            names.addView(chip(l.name, l == list) {
                soundListName = l.name
                context.prefs().edit().putString(PREF_LIST, l.name).apply()
                scrollPositions.remove(Tab.SOUNDS)
                showTab(Tab.SOUNDS)
            }, rowParams())
        }
        val namesScroll = sideways(names)
        content.addView(namesScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val selected = shown.indexOf(list)
        namesScroll.post { names.getChildAt(selected)?.let { namesScroll.scrollTo(maxOf(0, it.left - padding * 3), 0) } }
        if (list == null) return
        val inFile = list !in made
        val favoriteSet = favorites.toSet()
        // a held line: star, change or remove it
        lineAction?.takeIf { it in list.entries }?.let { entry -> content.addView(lineActions(entry, list, inFile, entry in favoriteSet)) }
        val entries = FlowLayout(context)
        list.entries.forEach { entry ->
            val label = (if (entry in favoriteSet) "★ " else "") + fill(entry)
            entries.addView(chip(label, entry == lineAction, wrap = true) {
                lineAction = null
                insertEntry(entry, fill)
            }.apply {
                setOnLongClickListener { lineAction = entry; deletePending = false; showTab(Tab.SOUNDS); true }
            }, flowParams())
        }
        if (inFile) entries.addView(chip("+ " + context.getString(R.string.writing_line_new), false) { editLine(list.name, null) }, flowParams())
        content.addView(entries)
        content.addView(TextView(context).apply {
            setText(R.string.writing_sounds_help)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 140))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(gap * 2, gap, gap * 2, gap)
        })
    }

    private var lineAction: String? = null
    private var deletePending = false

    private fun lineActions(entry: String, list: WritingList, inFile: Boolean, favorite: Boolean): View {
        val row = FlowLayout(context)
        row.addView(chip(context.getString(if (favorite) R.string.writing_line_unstar else R.string.writing_line_star), favorite) {
            WritingLists.toggleFavorite(context, entry)
            lineAction = null
            showTab(Tab.SOUNDS)
        }, flowParams())
        // lines of Recent and Favourites are changed in the list they are from
        val home = if (inFile) list.name else WritingLists.load(context).firstOrNull { entry in it.entries }?.name
        if (home != null) {
            row.addView(chip("✎ " + context.getString(R.string.writing_line_change), false) {
                lineAction = null
                editLine(home, entry)
            }, flowParams())
            row.addView(chip(context.getString(if (deletePending) R.string.writing_line_delete_sure else R.string.writing_line_delete), deletePending) {
                if (!deletePending) {
                    deletePending = true
                } else {
                    WritingLists.save(context, WritingLists.withChangedLine(WritingLists.text(context), home, entry, null))
                    if (entry in WritingLists.favorites(context)) WritingLists.toggleFavorite(context, entry)
                    toast(context.getString(R.string.writing_line_deleted))
                    lineAction = null
                    deletePending = false
                }
                showTab(Tab.SOUNDS)
            }, flowParams())
        }
        row.addView(chip(context.getString(R.string.writing_cancel), false) {
            lineAction = null
            deletePending = false
            showTab(Tab.SOUNDS)
        }, flowParams())
        return row
    }

    private fun editLine(list: String, line: String?) {
        context.startActivity(Intent(context, WritingLineEditActivity::class.java)
            .putExtra(WritingLineEditActivity.EXTRA_LIST, list)
            .putExtra(WritingLineEditActivity.EXTRA_LINE, line)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
        content.addView(sideways(tools), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        // who {her} is and the scene, the cards fill the names too
        val sceneState = Scenes.load(context)
        val who = LinearLayout(context).apply { orientation = HORIZONTAL }
        if (sceneState.scenes.size > 1) sceneState.scenes.forEachIndexed { i, s ->
            who.addView(chip("👥 " + s.name.ifBlank { (i + 1).toString() }, i == sceneState.active) {
                Scenes.save(context, sceneState.copy(active = i, focus = 0))
                showTab(Tab.CARDS)
            }, rowParams())
        }
        sceneState.scene?.partners.orEmpty().takeIf { it.size > 1 }?.forEachIndexed { i, name ->
            who.addView(chip(name, i == sceneState.focus) {
                Scenes.save(context, sceneState.copy(focus = i))
                showTab(Tab.CARDS)
            }, rowParams())
        }
        if (who.childCount > 0) content.addView(sideways(who), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val cards = Cards.load(context)
        if (cards.isEmpty()) content.addView(message(context.getString(R.string.writing_cards_empty)))
        else content.addView(TextView(context).apply {
            setText(R.string.writing_cards_help)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 140))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(gap * 2, gap, gap * 2, 0)
        })
        CardKind.entries.forEach { kind ->
            val ofKind = cards.filter { it.kind == kind }.sortedBy { it.title.lowercase() }
            if (ofKind.isEmpty()) return@forEach
            val flow = FlowLayout(context)
            ofKind.forEach { card ->
                val label = "${kind.icon} ${card.title}" + (card.trigger.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                flow.addView(chip(label, false) {
                    insert(Scenes.fill(Cards.pasteText(card, cards), sceneState.scene, sceneState.focus, Ledger.amounts(context, sceneState.scene)), space = false)
                }.apply { setOnLongClickListener { editCard(card.id, kind); true } }, flowParams())
            }
            content.addView(flow)
        }
        showDrafts()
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
            typeface = mediumTypeface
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
            if (deleting) flow.addView(chip(context.getString(R.string.writing_cancel), false) {
                draftToRemove = null
                showTab(Tab.CARDS)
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

    // ---------- story ----------
    /** whether all events of the recap are shown, not only the last ones */
    private var storyAllEvents = false

    /** how the scene stands: what happened, who is where wearing what, secrets */
    private fun showStory() {
        val state = Scenes.load(context)
        val scene = state.scene
        val story = Story.of(context, scene)
        // the scenes and who {her} is, like in the sounds
        val who = LinearLayout(context).apply { orientation = HORIZONTAL }
        if (state.scenes.size > 1) state.scenes.forEachIndexed { i, s ->
            who.addView(chip("👥 " + s.name.ifBlank { (i + 1).toString() }, i == state.active) {
                Scenes.save(context, state.copy(active = i, focus = 0))
                showTab(Tab.STORY)
            }, rowParams())
        }
        scene?.partners.orEmpty().takeIf { it.size > 1 }?.forEachIndexed { i, name ->
            who.addView(chip(name, i == state.focus) {
                Scenes.save(context, state.copy(focus = i))
                showTab(Tab.STORY)
            }, rowParams())
        }
        who.addView(chip(context.getString(R.string.writing_scene_names), false) {
            context.startActivity(Intent(context, SceneEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, rowParams())
        content.addView(sideways(who), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        showStoryHeat(scene, story)
        showStoryRecap(scene, story)
        showStoryTimeline(story)
        showStoryPeople(scene, story)
        showStorySecrets(story)
        showStoryMoney(story)
    }

    /** the heat of the scene and of each partner, − and + change it */
    private fun showStoryHeat(scene: Scene?, story: SceneStory) {
        heading(R.string.writing_story_heat)
        val stages = resources.getStringArray(R.array.writing_heat_stages)
        val rows = listOf<String?>(null) + scene?.partners.orEmpty().filter { it.isNotBlank() }
        rows.forEach { partner ->
            val heat = if (partner == null) story.heat else story.partnerHeat[partner] ?: story.heat
            val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(chip("−", false) { Story.change(context) { Story.withHeat(it, partner, -1) }; showTab(Tab.STORY) }
                .apply { setEnabledLook(heat > 0) }, rowParams())
            val name = partner ?: context.getString(R.string.writing_story_heat_scene)
            row.addView(chip("$name · ${"🔥".repeat(heat).ifEmpty { "❄" }} ${stages.getOrElse(heat) { "" }}", heat >= 3) {
                Story.change(context) { Story.withHeat(it, partner, 1) }
                showTab(Tab.STORY)
            }, rowParams())
            row.addView(chip("+", false) { Story.change(context) { Story.withHeat(it, partner, 1) }; showTab(Tab.STORY) }
                .apply { setEnabledLook(heat < Story.MAX_HEAT) }, rowParams())
            content.addView(sideways(row), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun showStoryRecap(scene: Scene?, story: SceneStory) {
        heading(R.string.writing_story_recap)
        val flow = FlowLayout(context)
        val shown = if (storyAllEvents) story.recap.size else STORY_EVENTS
        if (story.recap.size > shown) flow.addView(chip(context.getString(R.string.writing_story_earlier, story.recap.size - shown), false) {
            storyAllEvents = true
            showTab(Tab.STORY)
        }, flowParams())
        story.recap.withIndex().toList().takeLast(shown).forEach { (i, event) ->
            flow.addView(chip(event, false, wrap = true) { editStory(StoryEditActivity.Kind.EVENT, i) }, flowParams())
        }
        flow.addView(chip("+ " + context.getString(R.string.writing_story_event_add), false) { editStory(StoryEditActivity.Kind.EVENT) }, flowParams())
        val recap = Story.recapText(scene, story)
        flow.addView(chip(context.getString(R.string.writing_story_paste_recap), false) {
            if (recap.isEmpty()) toast(context.getString(R.string.writing_story_nothing_yet))
            else insert(recap)
        }.apply { setEnabledLook(recap.isNotEmpty()) }, flowParams())
        content.addView(flow)
    }

    /** what will happen, the upcoming first; a tap marks it done (or not), holding changes it */
    private fun showStoryTimeline(story: SceneStory) {
        heading(R.string.writing_story_timeline)
        val flow = FlowLayout(context)
        Story.upcoming(story).forEach { (i, plan) ->
            val label = (if (plan.done) "✓ " else "🕘 ") + listOf(plan.time, plan.text).filter { it.isNotBlank() }.joinToString(" · ")
            flow.addView(chip(label, false, wrap = true) {
                Story.change(context) { s -> s.copy(timeline = s.timeline.mapIndexed { j, p -> if (j == i) p.copy(done = !p.done) else p }) }
                showTab(Tab.STORY)
            }.apply {
                if (plan.done) alpha = 0.5f
                setOnLongClickListener { editStory(StoryEditActivity.Kind.PLAN, i); true }
            }, flowParams())
        }
        flow.addView(chip("+ " + context.getString(R.string.writing_story_plan_add), false) { editStory(StoryEditActivity.Kind.PLAN) }, flowParams())
        content.addView(flow)
    }

    /** for each person: where, and the clothes; a tap takes a piece off or puts it on, holding changes it */
    private fun showStoryPeople(scene: Scene?, story: SceneStory) {
        heading(R.string.writing_story_people)
        val people = Story.people(scene, story)
        if (people.isEmpty()) {
            content.addView(message(context.getString(R.string.writing_story_no_names)))
            return
        }
        people.forEach { name ->
            val flow = FlowLayout(context)
            flow.addView(chip("📍 $name: " + (story.places[name]?.takeIf { it.isNotBlank() } ?: "?"), false) {
                editStory(StoryEditActivity.Kind.PLACE, person = name)
            }, flowParams())
            story.wearing[name].orEmpty().forEachIndexed { i, piece ->
                flow.addView(chip(if (piece.on) piece.item else "✕ " + piece.item, piece.on) {
                    Story.change(context) { s ->
                        s.copy(wearing = s.wearing + (name to s.wearing[name].orEmpty().mapIndexed { j, c -> if (j == i) c.copy(on = !c.on) else c }))
                    }
                    showTab(Tab.STORY)
                }.apply { setOnLongClickListener { editStory(StoryEditActivity.Kind.CLOTHING, i, name); true } }, flowParams())
            }
            flow.addView(chip("+ 👗", false) { editStory(StoryEditActivity.Kind.CLOTHING, person = name) }, flowParams())
            content.addView(flow)
        }
        content.addView(hint(R.string.writing_story_people_help))
    }

    private fun showStorySecrets(story: SceneStory) {
        heading(R.string.writing_story_secrets)
        val flow = FlowLayout(context)
        story.secrets.forEachIndexed { i, secret ->
            val known = secret.knownBy.takeIf { it.isNotEmpty() }?.joinToString(", ")
                ?: context.getString(R.string.writing_story_nobody)
            flow.addView(chip("🤫 ${secret.text} · $known", false, wrap = true) { editStory(StoryEditActivity.Kind.SECRET, i) }, flowParams())
        }
        flow.addView(chip("+ " + context.getString(R.string.writing_story_secret_add), false) { editStory(StoryEditActivity.Kind.SECRET) }, flowParams())
        content.addView(flow)
    }

    /** the app the panel was opened in, its scene is remembered when the panel closes */
    private var storyApp: String? = null

    /** goes back to the scene last used in this app, see [StoryApps] */
    private fun openStoryApp() {
        storyApp = packageName()
        StoryApps.onOpen(context, storyApp)?.let { scene ->
            toast("👥 " + scene.name.ifBlank { context.getString(R.string.writing_scene_default) })
        }
    }

    private fun closeStoryApp() {
        StoryApps.onClose(context, storyApp ?: return)
        storyApp = null
    }

    /** the price list, payments and debts; a price taps in a payment at once */
    private fun showStoryMoney(story: SceneStory) {
        heading(R.string.writing_story_money)
        val currency = Ledger.currency(context)
        fun money(amount: Double) = Ledger.format(amount, currency)
        content.addView(message(context.getString(R.string.writing_story_money_sum, money(Ledger.total(story)),
            money(Ledger.owed(story)), money(Ledger.balance(story)))).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setPadding(gap * 2, gap, gap * 2, gap) })
        val quick = FlowLayout(context)
        quick.addView(chip(context.getString(R.string.writing_story_client_paid), false) { editStory(StoryEditActivity.Kind.PAYMENT) }, flowParams())
        quick.addView(chip(context.getString(R.string.writing_story_rent_due), false) {
            editStory(StoryEditActivity.Kind.DEBT, text = context.getString(R.string.writing_story_rent))
        }, flowParams())
        quick.addView(chip(context.getString(R.string.writing_story_price_add), false) { editStory(StoryEditActivity.Kind.PRICE) }, flowParams())
        content.addView(quick)
        if (story.prices.isNotEmpty()) {
            val prices = FlowLayout(context)
            story.prices.forEachIndexed { i, price ->
                prices.addView(chip("💵 ${price.service} · ${money(price.amount)}", false) {
                    Story.change(context) { it.copy(payments = it.payments + Payment("", price.amount, price.service, timeNow())) }
                    toast(context.getString(R.string.writing_story_paid_added, money(price.amount), price.service))
                    showTab(Tab.STORY)
                }.apply { setOnLongClickListener { editStory(StoryEditActivity.Kind.PRICE, i); true } }, flowParams())
            }
            content.addView(prices)
        }
        // what is owed, a tap marks it paid (or not)
        if (story.debts.isNotEmpty()) {
            val debts = FlowLayout(context)
            story.debts.forEachIndexed { i, debt ->
                val due = debt.due.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                debts.addView(chip((if (debt.paid) "✓ " else "⏰ ") + "${debt.what} ${money(debt.amount)}$due", !debt.paid) {
                    Story.change(context) { s -> s.copy(debts = s.debts.mapIndexed { j, d -> if (j == i) d.copy(paid = !d.paid) else d }) }
                    showTab(Tab.STORY)
                }.apply { setOnLongClickListener { editStory(StoryEditActivity.Kind.DEBT, i); true } }, flowParams())
            }
            content.addView(debts)
        }
        if (story.payments.isNotEmpty()) {
            val payments = FlowLayout(context)
            story.payments.withIndex().toList().takeLast(STORY_EVENTS).reversed().forEach { (i, p) ->
                val label = listOf("+" + money(p.amount), p.who, p.what, p.time).filter { it.isNotBlank() }.joinToString(" · ")
                payments.addView(chip(label, false) { editStory(StoryEditActivity.Kind.PAYMENT, i) }, flowParams())
            }
            content.addView(payments)
        }
        content.addView(hint(R.string.writing_story_money_help))
    }

    private fun timeNow() = java.text.SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(java.util.Date())

    private fun editStory(kind: StoryEditActivity.Kind, index: Int = -1, person: String? = null, text: String? = null) {
        context.startActivity(Intent(context, StoryEditActivity::class.java)
            .putExtra(StoryEditActivity.EXTRA_SCENE, Story.sceneId(context, Scenes.load(context).active))
            .putExtra(StoryEditActivity.EXTRA_KIND, kind.name)
            .putExtra(StoryEditActivity.EXTRA_INDEX, index)
            .putExtra(StoryEditActivity.EXTRA_PERSON, person)
            .putExtra(StoryEditActivity.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** a small title over a part of a tab */
    private fun heading(titleId: Int) {
        content.addView(TextView(context).apply {
            text = context.getString(titleId)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = mediumTypeface
            letterSpacing = 0.06f
            isAllCaps = true
            setPadding(gap * 2, gap * 3, 0, gap)
        })
    }

    private fun hint(textId: Int) = TextView(context).apply {
        setText(textId)
        setTextColor(ColorUtils.setAlphaComponent(textColor, 140))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(gap * 2, gap, gap * 2, gap)
    }

    // ---------- grammar check ----------
    private fun showCheck() {
        val engine = checker ?: GrammarChecker(context).also { checker = it }
        if (!engine.isAvailable) {
            content.addView(message(context.getString(R.string.writing_check_unavailable)))
            return
        }
        val ic = inputConnection()
        val (text, offset) = ic?.let { EditorText(it).allText() } ?: run {
            content.addView(message(context.getString(R.string.writing_check_no_text)))
            return
        }
        content.addView(message(context.getString(R.string.writing_checking)))
        checkJob?.cancel()
        checkJob = scope.launch {
            val issues = withContext(Dispatchers.Default) { synchronized(engine) { engine.check(text, locale()) } }
            val repeats = withContext(Dispatchers.Default) {
                Thesaurus.repeats(text).take(MAX_REPEATS).map { (word, count) -> Triple(word, count, Thesaurus.synonyms(context, word)) }
            }
            if (tab != Tab.CHECK) return@launch
            content.removeAllViews()
            if (issues.isEmpty() && repeats.isEmpty()) {
                content.addView(message(context.getString(R.string.writing_check_fine)))
                return@launch
            }
            val canFix = offset >= 0
            repeats.forEach { (word, count, synonyms) -> content.addView(repeatView(text, offset, word, count, synonyms, canFix)) }
            if (!canFix) content.addView(message(context.getString(R.string.writing_check_cannot_fix)))
            val spelling = issues.filter { it.isSpelling && it.suggestions.isNotEmpty() }
            if (canFix && spelling.isNotEmpty()) {
                content.addView(FlowLayout(context).apply {
                    addView(chip(context.getString(R.string.writing_fix_spelling, spelling.size), true) {
                        // from the end, so earlier positions stay right; ↶ takes all back
                        val now = inputConnection()
                        if (now == null || now.let { EditorText(it).allText() } != text to offset) {
                            textChanged()
                            return@chip
                        }
                        recording {
                            spelling.sortedByDescending { it.start }
                                .forEach { EditorText(now).replaceRange(offset + it.start, offset + it.end, it.suggestions[0]) }
                        }
                        post { showTab(Tab.CHECK) }
                    }, flowParams())
                })
            }
            issues.forEach { issue -> content.addView(issueView(text, offset, issue, canFix)) }
        }
    }

    /** a word used often, with synonyms: a tap replaces its last use */
    private fun repeatView(text: String, offset: Int, word: String, count: Int, synonyms: List<String>, canFix: Boolean): View {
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
        synonyms.forEach { synonym ->
            fixes.addView(chip(synonym, false) {
                if (!canFix || last == null) return@chip
                val fix = WritingText.matchCase(last.value, synonym)
                replaceChecked(offset, last.range.first, last.range.last + 1, last.value, fix)
            }.apply { setEnabledLook(canFix && last != null) }, flowParams())
        }
        box.addView(fixes)
        return box
    }

    /** replaces [start, end) of the checked text, if it is still [expected] there (the app may have changed it) */
    private fun replaceChecked(offset: Int, start: Int, end: Int, expected: String, replacement: String) {
        val ic = inputConnection() ?: return
        val (now, nowOffset) = EditorText(ic).allText() ?: return
        if (nowOffset != offset || end > now.length || now.substring(start, end) != expected) {
            textChanged()
            return
        }
        recording { EditorText(ic).replaceRange(offset + start, offset + end, replacement) }
        post { showTab(Tab.CHECK) }
    }

    private fun textChanged() {
        toast(context.getString(R.string.writing_text_changed))
        post { showTab(Tab.CHECK) }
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
                    replaceChecked(offset, issue.start, issue.end, marked, fix)
                }.apply { setEnabledLook(canFix) }, flowParams())
            }
            box.addView(fixes)
        }
        if (issue.isSpelling && marked.isNotBlank()) {
            // a word of the user: never marked again
            box.addView(FlowLayout(context).apply {
                addView(chip("+ " + context.getString(R.string.writing_add_word), false) {
                    val app = context.applicationContext
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { UserDictionary.Words.addWord(app, marked.trim(), 250, null, null) } }
                        toast(context.getString(R.string.writing_word_added, marked.trim()))
                        if (tab == Tab.CHECK) showTab(Tab.CHECK)
                    }
                }, flowParams())
            })
        }
        return box
    }

    // ---------- AI ----------
    /** what the model was asked: [action] on [source], and what it wrote */
    private class AiRun(val action: AiAction, val source: String) {
        val written = StringBuilder()
        @Volatile var cancelled = false
        var loading = false
        var running = true
        var result: String? = null
        var error: Int? = null
    }
    private var aiRun: AiRun? = null
    private var aiProgress: TextView? = null
    private var aiPreview: TextView? = null

    private fun showAi() {
        aiProgress = null
        aiPreview = null
        if (!LlmModels.enabled(context)) {
            content.addView(message(context.getString(R.string.writing_ai_off)))
            return
        }
        val model = LlmModels.selected(context) ?: run {
            content.addView(message(context.getString(R.string.writing_ai_no_model)))
            return
        }
        content.addView(TextView(context).apply {
            text = context.getString(R.string.writing_ai_help, model.name)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 140))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(gap * 2, gap, gap * 2, gap)
        })
        val actions = FlowLayout(context)
        AiAction.entries.filter { !it.spicy || spicyAllowed() }.forEach { action ->
            actions.addView(chip("${action.icon} " + context.getString(action.labelId), aiRun?.action == action) { startAi(action) }, flowParams())
        }
        content.addView(actions)
        val run = aiRun ?: return
        val progress = TextView(context).apply {
            setTextColor(ColorUtils.setAlphaComponent(textColor, 170))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(gap * 3, gap * 2, gap * 3, gap)
        }
        content.addView(progress)
        aiProgress = progress
        val preview = TextView(context).apply {
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(padding, gap * 2, padding, gap * 2)
            background = rounded(ColorUtils.setAlphaComponent(textColor, 14), 12f, ColorUtils.setAlphaComponent(textColor, 50))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { setMargins(gap * 2, gap, gap * 2, gap) }
            setOnClickListener { feedback(it); applyAi(run) }
        }
        content.addView(preview)
        aiPreview = preview
        val buttons = FlowLayout(context)
        if (run.running) {
            buttons.addView(chip(context.getString(R.string.writing_cancel), false) { cancelAi(); aiRun = null; showTab(Tab.AI) }, flowParams())
        } else {
            if (run.result != null)
                buttons.addView(chip(context.getString(R.string.writing_ai_put_in), true) { applyAi(run) }, flowParams())
            buttons.addView(chip("↻ " + context.getString(R.string.writing_ai_again), false) { startAi(run.action, run.source) }, flowParams())
            buttons.addView(chip(context.getString(R.string.writing_ai_discard), false) { aiRun = null; showTab(Tab.AI) }, flowParams())
        }
        content.addView(buttons)
        updateAi(run)
    }

    /** the progress line and the text, while the model writes */
    private fun updateAi(run: AiRun) {
        if (run != aiRun) return
        aiProgress?.text = when {
            run.loading -> context.getString(R.string.writing_ai_loading)
            run.running -> context.getString(R.string.writing_ai_writing, WritingText.wordCount(run.written.toString()))
            run.error != null -> context.getString(run.error!!)
            else -> context.getString(R.string.writing_ai_done)
        }
        aiPreview?.text = run.result ?: run.written.toString().trim().ifEmpty { "…" }
        aiPreview?.isEnabled = run.result != null
        aiPreview?.visibility = if (run.error != null && run.written.isBlank()) GONE else VISIBLE
    }

    /** asks the model, on the selection or the paragraph before the cursor ([again]: the same text again) */
    private fun startAi(action: AiAction, again: String? = null) {
        val model = LlmModels.selected(context) ?: return
        val source = again ?: run {
            val ic = inputConnection() ?: return
            EditorText(ic).target(paragraph = true)?.text
        }
        if (source.isNullOrBlank()) {
            toast(context.getString(R.string.writing_nothing_selected))
            return
        }
        if (LlmPrompts.involvesMinors(source)) {
            toast(context.getString(R.string.writing_ai_adults_only))
            return
        }
        cancelAi()
        val run = AiRun(action, source)
        aiRun = run
        val path = LlmModels.file(LlmModels.dir(context), model).path
        val scene = Scenes.load(context).scene
        val prompt = LlmPrompts.build(action, source, scene?.let { listOf(it.me) + it.partners }.orEmpty())
        val params = LlmPrompts.params(action, source, LlmModels.maxTokens(context))
        showTab(Tab.AI)
        scope.launch {
            val output = withContext(WritingAi.dispatcher) {
                if (run.cancelled) return@withContext null
                WritingAi.generate(path, prompt, params, onLoading = { post { run.loading = true; updateAi(run) } }) { piece ->
                    post {
                        run.loading = false
                        run.written.append(piece)
                        updateAi(run)
                    }
                    !run.cancelled
                }
            }
            if (run.cancelled) return@launch
            run.running = false
            run.loading = false
            val text = output?.let { LlmPrompts.clean(action, source, it) }
            when {
                output == null -> run.error = R.string.writing_ai_failed
                text.isNullOrBlank() -> run.error = R.string.writing_ai_empty
                LlmPrompts.isRefusal(text) -> run.error = R.string.writing_ai_refused
                LlmPrompts.involvesMinors(text) -> run.error = R.string.writing_ai_adults_only
                else -> run.result = text
            }
            if (tab == Tab.AI && run == aiRun) showTab(Tab.AI)
        }
    }

    private fun cancelAi() {
        val run = aiRun ?: return
        if (!run.running) return
        run.cancelled = true
        WritingAi.cancel()
        aiRun = null
    }

    /** puts the reply in for the text it was written for, ↶ takes it back */
    private fun applyAi(run: AiRun) {
        val result = run.result ?: return
        var changed = false
        transform(paragraph = true) { current ->
            AiResult.replacement(run.action, run.source, current, result) ?: current.also { changed = true }
        }
        if (changed) {
            toast(context.getString(R.string.writing_text_changed))
            return
        }
        aiRun = null
        post { showTab(Tab.AI) }
    }

    // ---------- views ----------
    private fun section(titleId: Int, buttons: List<Pair<String, () -> Unit>>) {
        content.addView(TextView(context).apply {
            text = context.getString(titleId)
            setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = mediumTypeface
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

    private fun rowParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { setMargins(gap, gap, gap, gap) }
    private fun flowParams() = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private val chipHeight = (36 * density).toInt()

    /** a chip that can not be used now looks faded (and does nothing) */
    private fun View.setEnabledLook(enabled: Boolean) {
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
    }

    /** [wrap]: long text gets up to 3 lines, for lines to insert that should be read before */
    private fun chip(label: String, selected: Boolean, big: Boolean = false, wrap: Boolean = false, onClick: () -> Unit) = TextView(context).apply {
        text = label
        contentDescription = label
        maxLines = if (wrap) 3 else 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        minWidth = (48 * density).toInt()
        minHeight = chipHeight
        setPadding(gap * 3, gap * 3 / 2, gap * 3, gap * 3 / 2)
        setTextColor(if (selected) onAccentColor else textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (big) 16f else 14f)
        typeface = mediumTypeface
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
        typeface = mediumTypeface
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
                val height = if (lp.height >= 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                    else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                child.measure(MeasureSpec.makeMeasureSpec(width - gap * 2, MeasureSpec.AT_MOST), height)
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
        const val PREF_VOICE = "writing_voice"
        private const val PREF_TAB = "writing_tab"
        private const val PREF_LIST = "writing_list"
        private const val MAX_DRAFTS = 30
        private const val MAX_REPEATS = 6
        private const val STORY_EVENTS = 6
        val WRAPS = listOf("*" to "*", "((" to "))", "\"" to "\"", "_" to "_", "**" to "**", "~~" to "~~", "(" to ")", "[" to "]")
        val PUNCTUATION = listOf("—", "–", "…", "“", "”", "‘", "’", "~", "♡", "❤")
    }
}
