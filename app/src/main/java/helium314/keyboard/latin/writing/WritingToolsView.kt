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
import android.view.MotionEvent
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
    enum class Tab(val labelId: Int) { EDIT(R.string.writing_tab_edit), SOUNDS(R.string.writing_tab_sounds), CARDS(R.string.writing_tab_cards), STORY(R.string.writing_tab_story),
        AI(R.string.writing_tab_ai), PARTNERS(R.string.writing_tab_partners), CHECK(R.string.writing_tab_check) }

    internal val density = resources.displayMetrics.density
    internal val gap = (4 * density).toInt()
    internal val padding = (10 * density).toInt()
    // made once, not for each of the many chips
    internal val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var checkJob: Job? = null
    internal var textColor = Color.BLACK
    internal val accentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND)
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
    internal val content = LinearLayout(context).apply { orientation = VERTICAL; setPadding(gap * 2, gap, gap * 2, gap * 3) }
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
    /** the panic button, see [panic] */
    private val panicView by lazy { TextView(context).apply {
        text = "🙈"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setPadding(gap * 3, 0, gap * 3, 0)
        contentDescription = context.getString(R.string.writing_panic)
        setOnClickListener { feedback(it); panic() }
    } }

    init {
        orientation = VERTICAL
        isClickable = true // the keyboard below does not get touches
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isHorizontalFadingEdgeEnabled = true // there are more tabs
                setFadingEdgeLength(padding * 2)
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
            addView(panicView, 2, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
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
        // what the AI wrote is for the app it was asked in
        if (aiApp != packageName()) { aiRun = null; ideasRun = null }
        // another message may be copied by now
        if (ideasRun?.reply == null) reply = null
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
        removeCallbacks(lockCheck)
        // this is also called for each new text field while the panel is closed, that is not using it
        if (visibility == VISIBLE) WritingLock.touch(context.prefs())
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
        if (showLockIfLocked()) return
        if (content.childCount > 0) scrollPositions[tab] = scroll.scrollY
        if (newTab != tab) context.prefs().edit().putString(PREF_TAB, newTab.name).apply()
        tab = newTab
        tabRow.removeAllViews()
        Consequences.check(context)
        val due = Consequences.now(Story.of(context, Scenes.load(context).scene)).isNotEmpty()
        Tab.entries.forEach { t ->
            tabRow.addView(tabView((if (due && t == Tab.STORY) "⏰ " else "") + context.getString(t.labelId), t == tab) { showTab(t) },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        // there are more tabs than fit: the open one is scrolled into view
        tabRow.post {
            val selected = tabRow.getChildAt(Tab.entries.indexOf(tab)) ?: return@post
            (tabRow.parent as? HorizontalScrollView)?.let { sv ->
                if (selected.left < sv.scrollX || selected.right > sv.scrollX + sv.width)
                    sv.smoothScrollTo(maxOf(0, selected.left - (sv.width - selected.width) / 2), 0)
            }
        }
        (counter.parent as? ViewGroup)?.removeView(counter)
        content.removeAllViews()
        Scenes.load(context).scene?.id?.let { scenesUsed.add(it) }
        if (tab != Tab.STORY) addWhereWereWeChip()
        if (tab == Tab.SOUNDS || tab == Tab.AI) showSpeakers()
        when (tab) {
            Tab.EDIT -> showEdit()
            Tab.SOUNDS -> showSounds()
            Tab.CARDS -> showCards()
            Tab.STORY -> showStory()
            Tab.CHECK -> showCheck()
            Tab.AI -> showAi()
            Tab.PARTNERS -> showPartners()
        }
        val y = scrollPositions[tab] ?: 0
        scroll.scrollTo(0, y)
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ---------- PIN lock and panic ----------
    private val pin = StringBuilder()
    private var pinMessage: String? = null

    /** whether the PIN pad (or that it's hidden by panic) is shown instead of the tabs */
    private var lockShown = false
    /** locks the open panel when the time is over, and counts down the wait after wrong PINs */
    private val lockCheck = Runnable { if (visibility == VISIBLE) showLockIfLocked() }

    /** each touch is a use of the panel; when it was locked meanwhile, only the PIN pad gets touches */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !lockShown && showLockIfLocked()) return true
        return super.dispatchTouchEvent(event)
    }

    /** the PIN pad instead of everything when locked, or nothing after panic without a PIN; true if it is shown */
    private fun showLockIfLocked(): Boolean {
        val prefs = context.prefs()
        val locked = WritingLock.isLocked(prefs)
        removeCallbacks(lockCheck)
        lockShown = locked || WritingLock.isPanic(prefs)
        if (!lockShown) {
            WritingLock.touch(prefs)
            if (WritingLock.hasPin(prefs)) postDelayed(lockCheck, WritingLock.lockMinutes(prefs) * 60_000L + 500)
            panicView.visibility = VISIBLE
            return false
        }
        cancelAi()
        scrollPositions.clear()
        tabRow.removeAllViews()
        content.removeAllViews()
        undoView.visibility = GONE
        panicView.visibility = GONE
        if (!locked) {
            content.addView(message(context.getString(R.string.writing_panic_hidden)))
            return true
        }
        val wait = WritingLock.waitSeconds(prefs)
        if (wait > 0) postDelayed(lockCheck, 1000)
        // what to do and the dots in one line, so the pad fits in the height of the keyboard
        val dots = (0 until maxOf(WritingLock.MIN_DIGITS, pin.length)).joinToString(" ") { if (it < pin.length) "●" else "○" }
        content.addView(TextView(context).apply {
            text = (if (wait > 0) context.getString(R.string.writing_lock_wait, wait)
                else pinMessage ?: context.getString(R.string.writing_lock_enter_pin)) + "   " + dots
            gravity = Gravity.CENTER
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(gap * 2, gap * 2, gap * 2, gap)
        })
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
        keys.chunked(3).forEach { row ->
            val line = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
            row.forEach { key ->
                line.addView(chip(key, key == "✓", big = true) { pinKey(key) }.apply { if (key == "✓") setEnabledLook(wait == 0) },
                    LayoutParams((72 * density).toInt(), LayoutParams.WRAP_CONTENT).apply { setMargins(gap, gap, gap, gap) })
            }
            content.addView(line, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        scroll.scrollTo(0, 0)
        return true
    }

    private fun pinKey(key: String) {
        when (key) {
            "⌫" -> if (pin.isNotEmpty()) pin.setLength(pin.length - 1)
            "✓" -> return checkPin()
            else -> if (pin.length < WritingLock.MAX_DIGITS) pin.append(key)
        }
        pinMessage = null
        showTab(tab)
    }

    private fun checkPin() {
        if (!WritingLock.validPin(pin.toString())) return // not finished, no try
        val prefs = context.prefs()
        val wasPanic = WritingLock.isPanic(prefs)
        val result = WritingLock.unlock(prefs, pin.toString())
        pin.setLength(0)
        pinMessage = when (result) {
            WritingLock.Result.Ok -> null
            WritingLock.Result.Wrong -> context.getString(R.string.writing_lock_wrong_pin)
            is WritingLock.Result.Wait -> null // counted down on the pad
        }
        if (result == WritingLock.Result.Ok) {
            // crude suggestions come back
            if (wasPanic) onSettingsChanged()
            openStoryApp()
            showTab(tab)
            updateUndo()
        } else showTab(tab)
    }

    /** closes the panel at once, turns spicy off in all apps and locks (with a PIN); the PIN undoes it */
    fun panic() {
        cancelAi()
        aiRun = null
        ideasRun = null
        reply = null
        lastChange = null
        lineAction = null
        draftToRemove = null
        listsOpen = false
        scenesOpen = false
        pin.setLength(0)
        pinMessage = null
        WritingLock.panic(context.prefs())
        onSettingsChanged()
        onClose()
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

    internal fun toast(text: String) {
        if (!WritingFiles.failedNow()) Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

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
        section(R.string.writing_style, listOfNotNull(partnerStyleButton()) + styleButtons())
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

    /** her texting style, on the selection or the paragraph */
    private fun styleButtons(): List<Pair<String, () -> Unit>> = listOf(
        "lowercase" to { transform(paragraph = true) { TextingStyle.lowercase(it, locale()) } },
        context.getString(R.string.writing_style_no_punctuation) to { transform(paragraph = true) { TextingStyle.noPunctuation(it) } },
        "pleaseee" to { transform(paragraph = true) { TextingStyle.stretched(it) } },
        context.getString(R.string.writing_style_typos) to { transform(paragraph = true) { TextingStyle.typos(it) } },
        context.getString(R.string.writing_style_emoji) to { transform(paragraph = true) { TextingStyle.emojiHeavy(it) } },
        context.getString(R.string.writing_style_breathless) to { transform(paragraph = true) { TextingStyle.breathless(it) } },
        "OHHH CAPS" to { transform(paragraph = true) { TextingStyle.capsMoans(it, locale()) } },
    )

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

    /** [keepNames]: in a group chat the names in front of the lines are not changed */
    internal fun transform(paragraph: Boolean = false, keepNames: Boolean = true, change: (String) -> String) {
        val ic = inputConnection() ?: return
        val editor = EditorText(ic)
        val target = editor.target(paragraph)
        if (target == null) {
            toast(context.getString(R.string.writing_nothing_selected))
            return
        }
        recording { editor.replace(target, if (keepNames) GroupChat.keepingNames(context, target.text, change) else change(target.text)) }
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

    /** puts in [text] at the cursor, and [behind] after the cursor */
    internal fun insert(text: String, space: Boolean = true, behind: String = "") {
        val ic = inputConnection() ?: return
        recording {
            if (space) EditorText(ic).insert(text) else { ic.finishComposingText(); ic.commitText(text, 1) }
            if (behind.isNotEmpty()) ic.commitText(behind, 0) // 0: the cursor stays before it
        }
        post { updateCounter() }
    }

    private fun updateCounter() {
        val text = inputConnection()?.let { EditorText(it).allText()?.first } ?: ""
        counter.text = context.getString(R.string.writing_count, WritingText.wordCount(text), WritingText.charCount(text))
    }

    // ---------- scene ----------
    /** whether the scenes to change to are shown */
    private var scenesOpen = false

    /** the chips for the scene (a tap shows the others) and who {her} is, in [row]; the same in the tabs that fill names */
    internal fun addSceneChips(row: LinearLayout, state: Scenes.State) {
        fun name(i: Int) = "👥 " + state.scenes[i].name.ifBlank { (i + 1).toString() }
        val editScenes = {
            scenesOpen = false
            context.startActivity(Intent(context, SceneEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (state.scene == null) {
            row.addView(chip(context.getString(R.string.writing_scene_names), false) { editScenes() }, rowParams())
            return
        }
        row.addView(chip(name(state.active) + if (scenesOpen) " ▴" else " ▾", scenesOpen) {
            scenesOpen = !scenesOpen
            showTab(tab)
        }, rowParams())
        if (scenesOpen) {
            state.scenes.indices.filter { it != state.active }.forEach { i ->
                row.addView(chip(name(i), false) {
                    scenesOpen = false
                    Scenes.save(context, state.copy(active = i, focus = 0))
                    showTab(tab)
                }, rowParams())
            }
            row.addView(chip(context.getString(R.string.writing_scene_edit), false) { editScenes() }, rowParams())
        }
        val partners = state.scene?.partners.orEmpty()
        val story = Story.of(context, state.scene)
        // in a group chat they are on top of the sounds
        if (partners.size > 1 && !(tab == Tab.SOUNDS && GroupChat.isOn(state.scene, story))) partners.forEachIndexed { i, name ->
            row.addView(chip((if (Turns.isWaiting(state.scene, story, name)) "⏳ " else "") + name, i == state.focus) {
                Scenes.save(context, state.copy(focus = i))
                showTab(tab)
            }, rowParams())
        }
    }

    internal fun sceneRow(state: Scenes.State) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        addSceneChips(row, state)
        addRow(row)
    }

    internal fun addRow(row: View) = content.addView(sideways(row), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

    // ---------- sounds ----------
    /** whether all lists are shown to choose from, instead of the lines of one */
    private var listsOpen = false

    private fun chooseList(name: String, keep: Boolean) {
        soundListName = name
        listsOpen = false
        val prefs = context.prefs()
        val edit = prefs.edit().putString(PREF_LIST, name)
        if (keep) edit.putString(PREF_LISTS_USED, (listOf(name) + usedLists().filter { it != name }).take(MAX_LISTS_USED).joinToString("\n"))
        edit.apply()
        scrollPositions.remove(Tab.SOUNDS)
        showTab(Tab.SOUNDS)
    }

    private fun usedLists() = context.prefs().getString(PREF_LISTS_USED, null).orEmpty().split('\n').filter { it.isNotEmpty() }

    /** all lists in their groups */
    private fun showListChooser(lists: List<WritingList>, current: WritingList?) {
        WritingLists.grouped(context, lists).forEach { (name, group) ->
            headingText(name.ifEmpty { context.getString(R.string.writing_lists_own) })
            val flow = FlowLayout(context)
            group.forEach { l -> flow.addView(chip(l.name, l == current) { chooseList(l.name, true) }, flowParams()) }
            content.addView(flow)
        }
    }

    private fun showSounds() {
        val prefs = context.prefs()
        val voice = prefs.getString(PREF_VOICE, null)?.let { v -> Voice.entries.firstOrNull { it.name == v } }
        val all = WritingLists.load(context).filter { !it.nsfw || spicyAllowed() }
        val burn = SlowBurn.of(context)
        val allowed = burn?.shown(all) ?: all
        val lists = allowed.filter { voice == null || it.voice == null || it.voice == voice }
            .let { l -> if (Scenes.heat(context) >= 3) l.sortedByDescending { it.nsfw } else l } // hot scene: spicy first
        val allowedEntries = allowed.flatMapTo(HashSet()) { it.entries }
        // combos are not in a list, so they are kept as long as their parts could be
        val recent = WritingLists.recent(context).filter { it in allowedEntries || it.contains(' ') && spicyAllowed() && burn?.showsCombo(it) != false }
        val favorites = WritingLists.favorites(context).filter { it in allowedEntries || it.contains(' ') && spicyAllowed() && burn?.showsCombo(it) != false }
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
        val group = GroupChat.of(context)
        val fill = { text: String ->
            if (group != null && group.says(text)) group.fill(text, money, spicyAllowed(), locale()) else Scenes.fill(text, scene, sceneState.focus, money)
        }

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
        addSceneChips(tools, sceneState)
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

        // the list, and the ones used last; all of them are a tap away
        val names = LinearLayout(context).apply { orientation = HORIZONTAL }
        if (list != null) names.addView(chip("📂 ${list.name} " + if (listsOpen) "▴" else "▾", true) {
            listsOpen = !listsOpen
            scrollPositions.remove(Tab.SOUNDS)
            showTab(Tab.SOUNDS)
        }.apply { contentDescription = context.getString(R.string.writing_lists_all) }, rowParams())
        val used = usedLists()
        (made + used.mapNotNull { name -> lists.firstOrNull { it.name == name } } + lists.take(MAX_LISTS_USED))
            .distinct().take(made.size + MAX_LISTS_USED).filter { it != list }
            .forEach { l -> names.addView(chip(l.name, false) { chooseList(l.name, l !in made) }, rowParams()) }
        addRow(names)
        showSlowBurn(burn, burn?.moreFrom(all), R.string.writing_slow_burn_more)
        if (listsOpen) return showListChooser(lists, list)
        addRow(tools)
        showVoice(sceneState, voice, fill)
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

    /** whether all lines of the character are shown, see [showVoice] */
    internal var voiceOpen = false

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

    internal fun sideways(row: View) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true // shows that there is more
        setFadingEdgeLength(padding * 2)
        addView(row)
    }

    internal fun insertEntry(entry: String, fill: (String) -> String) {
        val group = GroupChat.of(context)
        if (group != null) insertSaid(fill(entry), group.says(entry)) else insert(fill(entry))
        WritingLists.addRecent(context, entry)
        if (group != null) return
        // a line about her is her turn
        val state = Scenes.load(context)
        if ("{her}" in entry && Turns.isGroup(state.scene))
            state.scene?.partners?.getOrNull(state.focus)?.takeIf { it.isNotBlank() }?.let { her -> Story.change(context) { Turns.take(it, her) } }
    }

    /** an action, a sound and a line, of her or him (a random one of both without the filter) */
    private fun combo(lists: List<WritingList>, voice: Voice?, fill: (String) -> String) {
        val group = GroupChat.of(context)
        val who = voice ?: group?.voice ?: Voice.entries.random()
        fun pick(kind: Kind): String? {
            // spicy before clean, and hers or his before lists for both
            val candidates = lists.filter { it.kind == kind && (it.voice == null || it.voice == who) }
            val pool = candidates.filter { it.nsfw && it.voice == who }.ifEmpty { candidates.filter { it.nsfw } }.ifEmpty { candidates }
            return pool.randomOrNull()?.entries?.randomOrNull()
        }
        val parts = listOfNotNull(pick(Kind.BEAT), pick(Kind.MOAN), pick(Kind.TALK))
        if (parts.isEmpty()) return
        val entry = parts.joinToString(" ")
        if (group == null) return insertEntry(entry, fill)
        // whose it is can't be seen in a mix of lines
        insertSaid(parts.joinToString(" ", transform = fill), hers = who == group.voice)
        WritingLists.addRecent(context, entry)
    }

    // ---------- cards ----------
    private fun showCards() {
        // who {her} is and the scene, the cards fill the names too
        val sceneState = Scenes.load(context)
        if (sceneState.scene != null) sceneRow(sceneState)
        val cards = Cards.load(context)
        val prefs = context.prefs()
        val sort = if (prefs.getString(PREF_CARD_SORT, null) == CardSort.RECENT.name) CardSort.RECENT else CardSort.NAME
        val tags = Cards.allTags(cards)
        // a tag no card has any more shows all
        val tag = prefs.getString(PREF_CARD_TAG, null)?.let { t -> tags.firstOrNull { it.equals(t, true) } }
        val organise = LinearLayout(context).apply { orientation = HORIZONTAL }
        if (cards.isNotEmpty()) {
            organise.addView(chip(context.getString(R.string.writing_cards_new) + if (newCardOpen) " ▴" else " ▾", newCardOpen) {
                newCardOpen = !newCardOpen
                showTab(Tab.CARDS)
            }, rowParams())
            // how the cards are sorted, and which tag is shown
            organise.addView(chip(context.getString(if (sort == CardSort.RECENT) R.string.writing_cards_sort_recent else R.string.writing_cards_sort_name), false) {
                prefs.edit().putString(PREF_CARD_SORT, (if (sort == CardSort.RECENT) CardSort.NAME else CardSort.RECENT).name).apply()
                showTab(Tab.CARDS)
            }, rowParams())
            // the keyboard is not there to type into a search box, so cards are found by their first letter
            organise.addView(chip("🔍", cardLetters) {
                cardLetters = !cardLetters
                cardLetter = null
                showTab(Tab.CARDS)
            }.apply { contentDescription = context.getString(R.string.writing_cards_find) }, rowParams())
            if (tags.isNotEmpty()) {
                organise.addView(chip(context.getString(R.string.writing_cards_all), tag == null) {
                    prefs.edit().remove(PREF_CARD_TAG).apply()
                    showTab(Tab.CARDS)
                }, rowParams())
                tags.forEach { t ->
                    organise.addView(chip("🏷 $t", t == tag) {
                        if (t == tag) prefs.edit().remove(PREF_CARD_TAG).apply() else prefs.edit().putString(PREF_CARD_TAG, t).apply()
                        scrollPositions.remove(Tab.CARDS)
                        showTab(Tab.CARDS)
                    }, rowParams())
                }
            }
            // the shown cards (of the tag and letter), to give to an AI to change and import again
            organise.addView(chip(context.getString(R.string.writing_cards_share_shown), false) {
                shareCards(Cards.arrange(cards, sort, tag, cardLetter), cards)
            }, rowParams())
        }
        val draftsOn = Drafts.enabled(context)
        organise.addView(chip(context.getString(if (draftsOn) R.string.writing_drafts_on else R.string.writing_drafts_off), draftsOn) {
            prefs.edit().putBoolean(Drafts.PREF, !draftsOn).apply()
            showTab(Tab.CARDS)
        }, rowParams())
        if (cards.isNotEmpty()) addRow(organise)
        if (newCardOpen || cards.isEmpty()) content.addView(newCardChips(tag))
        // the letters of the cards with the tag
        val letters = Cards.arrange(cards, sort, tag).map { Cards.letter(it) }.distinct().sorted()
        if (cardLetter !in letters) cardLetter = null
        if (cardLetters && cards.isNotEmpty()) {
            val row = FlowLayout(context)
            letters.forEach { l ->
                row.addView(chip(l, l == cardLetter) {
                    cardLetter = if (l == cardLetter) null else l
                    showTab(Tab.CARDS)
                }.apply { minWidth = chipHeight }, flowParams())
            }
            content.addView(row)
        }
        if (cards.isEmpty()) content.addView(message(context.getString(R.string.writing_cards_empty)))
        val shown = Cards.arrange(cards, sort, tag, cardLetter)
        if (cards.isNotEmpty() && shown.isEmpty()) content.addView(message(context.getString(R.string.writing_cards_none)))
        // each kind in a group that can be folded, with the number of cards
        val collapsed = prefs.getStringSet(PREF_CARDS_COLLAPSED, null).orEmpty()
        CardKind.entries.forEach { kind ->
            val ofKind = shown.filter { it.kind == kind }
            if (ofKind.isEmpty()) return@forEach
            val folded = kind.name in collapsed
            content.addView(cardGroupHeader(kind, ofKind.size, folded) {
                prefs.edit().putStringSet(PREF_CARDS_COLLAPSED, if (folded) collapsed - kind.name else collapsed + kind.name).apply()
                showTab(Tab.CARDS)
            })
            // a held card: edit, copy, pin, scene or delete it
            ofKind.firstOrNull { it.id == cardAction }?.let { content.addView(cardActions(it, cards, sceneState)) }
            if (folded) return@forEach
            val flow = FlowLayout(context)
            ofKind.forEach { card ->
                val label = (if (card.pinned) "★ " else "") + (if (BibleMaker.isPart(card)) "↳ " else "${kind.icon} ") + card.title +
                    (card.trigger.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                flow.addView(chip(label, card.id == cardAction) {
                    insert(Scenes.fill(Cards.pasteText(card, cards), sceneState.scene, sceneState.focus, Ledger.amounts(context, sceneState.scene)), space = false)
                    Cards.markUsed(context, card.id)
                }.apply {
                    setOnLongClickListener { cardAction = card.id; cardDeletePending = false; showTab(Tab.CARDS); true }
                }, flowParams())
            }
            content.addView(flow)
        }
        if (shown.isNotEmpty()) content.addView(hint(R.string.writing_cards_help))
        showDrafts()
        if (cards.isEmpty()) addRow(organise)
    }

    /** whether the kinds of new cards are shown */
    private var newCardOpen = false

    /** a new card of each kind (it gets the [tag] that is shown), or from an AI: the blank file to give it, and its reply */
    private fun newCardChips(tag: String?): View {
        val flow = FlowLayout(context)
        listOf(CardKind.CHARACTER to R.string.writing_card_character, CardKind.BIBLE to R.string.writing_card_bible,
            CardKind.SNIPPET to R.string.writing_card_snippet).forEach { (kind, label) ->
            flow.addView(chip("+ ${kind.icon} " + context.getString(label), false) {
                newCardOpen = false
                editCard(null, kind, tag)
            }, flowParams())
        }
        flow.addView(sceneBuildChip(), flowParams())
        flow.addView(chip(context.getString(R.string.writing_cards_import_clipboard), false) {
            newCardOpen = false
            importFromClipboard()
        }, flowParams())
        flow.addView(chip(context.getString(R.string.writing_cards_ai_template), false) {
            WritingFileProvider.share(context, context.getString(R.string.writing_cards_ai_template_title), "cards-template.txt",
                CardsText.template(context))
        }, flowParams())
        return flow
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
    /** whether the first letters of the cards are shown, and the one chosen */
    private var cardLetters = false
    private var cardLetter: String? = null

    private var cardAction: String? = null
    private var cardDeletePending = false

    /** the menu of a held card, in a row like the one of a held line (the panel can't show dialogs) */
    private fun cardActions(card: Card, cards: List<Card>, sceneState: Scenes.State): View {
        val row = FlowLayout(context)
        fun done() { cardAction = null; cardDeletePending = false; showTab(Tab.CARDS) }
        // which card the menu is for, the chip can be further down
        row.addView(TextView(context).apply {
            text = "${card.kind.icon} ${card.title}:"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            minHeight = chipHeight
            typeface = mediumTypeface
            setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(gap, 0, gap, 0)
        }, flowParams())
        row.addView(chip("✎ " + context.getString(R.string.writing_card_edit), false) {
            done()
            editCard(card.id, card.kind)
        }, flowParams())
        row.addView(chip("⧉ " + context.getString(R.string.writing_card_duplicate), false) {
            // the copy is held next, to change or pin it
            cardAction = Cards.duplicate(context, card, context.getString(R.string.writing_card_copy_title, card.title)).id
            cardDeletePending = false
            showTab(Tab.CARDS)
        }, flowParams())
        row.addView(chip(context.getString(if (card.pinned) R.string.writing_card_unpin else R.string.writing_card_pin), card.pinned) {
            Cards.setPinned(context, card.id, !card.pinned)
            done()
        }, flowParams())
        row.addView(chip(context.getString(R.string.writing_card_share_text), false) {
            shareCards(listOf(card), cards)
            done()
        }, flowParams())
        if (card.kind == CardKind.CHARACTER) {
            row.addView(chip(context.getString(R.string.writing_card_add_to_scene), false) {
                val newState = Scenes.addPartner(sceneState, card.title, context.getString(R.string.writing_scene_default))
                val scene = sceneState.scene
                when {
                    newState != null -> {
                        Scenes.save(context, newState)
                        toast(context.getString(R.string.writing_card_added_to_scene, card.title, newState.scene?.name.orEmpty()))
                    }
                    scene != null && scene.partners.any { it.equals(card.title, true) } ->
                        toast(context.getString(R.string.writing_card_in_scene, card.title, scene.name))
                    else -> toast(context.getString(R.string.writing_card_scene_full, Scene.MAX_PARTNERS))
                }
                done()
            }, flowParams())
            // you stay yourself in the new scene
            row.addView(chip(context.getString(R.string.writing_card_new_scene), false) {
                val scene = Scene(Scenes.uniqueName(sceneState, card.title), sceneState.scene?.me.orEmpty(), listOf(card.title))
                Scenes.save(context, Scenes.withScene(sceneState, scene))
                toast(context.getString(R.string.writing_card_scene_made, scene.name))
                done()
            }, flowParams())
        }
        if (card.kind == CardKind.BIBLE && card.cast.isNotEmpty()) {
            row.addView(chip(context.getString(R.string.writing_card_bible_scene), false) {
                val scene = Scenes.fromBible(card, cards, Scenes.uniqueName(sceneState, context.getString(R.string.writing_scene_default)))
                Scenes.save(context, Scenes.withScene(sceneState, scene))
                toast(context.getString(R.string.writing_card_scene_made, scene.name))
                done()
            }, flowParams())
        }
        row.addView(chip(if (cardDeletePending) context.getString(R.string.writing_card_delete_sure)
                else "🗑 " + context.getString(R.string.writing_card_delete), cardDeletePending) {
            if (!cardDeletePending) {
                cardDeletePending = true
                showTab(Tab.CARDS)
            } else {
                // the chapters stay, on their own; the editor of the story bible can delete them too
                if (card.kind == CardKind.BIBLE) Cards.removeBible(context, card.id, withParts = false) else Cards.remove(context, card.id)
                toast(context.getString(R.string.writing_card_deleted, card.title))
                done()
            }
        }, flowParams())
        row.addView(chip(context.getString(R.string.writing_cancel), false) { done() }, flowParams())
        return row
    }

    private fun shareCards(shown: List<Card>, all: List<Card>) {
        if (shown.isEmpty()) return
        val title = if (shown.size == 1) shown[0].title else context.getString(R.string.writing_cards_export_title, shown.size)
        WritingFileProvider.share(context, title, "cards.txt", CardsText.export(shown, all, CharacterMaker.fields(context), BibleMaker.fields(context)))
    }

    /** reads cards an AI wrote from the clipboard, as new cards */
    private fun importFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val text = runCatching { clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull().orEmpty()
        val result = CardsText.parse(text, CharacterMaker.fields(context), Cards.load(context), BibleMaker.fields(context))
        Cards.addAll(context, result.cards)
        Names.learn(context, result.cards.filter { it.kind == CardKind.CHARACTER }.map { it.title })
        toast(if (result.cards.isEmpty() && result.skipped == 0) context.getString(R.string.writing_cards_import_nothing)
            else context.getString(R.string.writing_cards_imported, result.cards.size, result.skipped))
        showTab(Tab.CARDS)
    }

    /** the name of a group of cards with their number, a tap folds or unfolds it */
    private fun cardGroupHeader(kind: CardKind, count: Int, folded: Boolean, onClick: () -> Unit) = TextView(context).apply {
        val name = context.getString(when (kind) {
            CardKind.CHARACTER -> R.string.writing_cards_characters
            CardKind.BIBLE -> R.string.writing_cards_bibles
            CardKind.SNIPPET -> R.string.writing_cards_snippets
        })
        text = "${kind.icon} $name $count ${if (folded) "▸" else "▾"}"
        setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = mediumTypeface
        gravity = Gravity.CENTER_VERTICAL
        minHeight = chipHeight
        setPadding(gap * 2, gap, gap * 2, 0)
        setOnClickListener { feedback(it); onClick() }
    }

    internal fun editCard(id: String?, kind: CardKind, tag: String? = null) {
        context.startActivity(Intent(context, CardEditActivity::class.java)
            .putExtra(CardEditActivity.EXTRA_ID, id)
            .putExtra(CardEditActivity.EXTRA_KIND, kind.name)
            .putExtra(CardEditActivity.EXTRA_TAG, tag)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------- partners ----------
    /** the partners, the ones in this app first; a tap switches to her and shows her notes at a glance, a long press edits her */
    private fun showPartners() {
        val app = packageName()
        val partners = Partners.ordered(Partners.load(context), app)
        val shown = QuickSwitch.current(context, app) ?: partners.firstOrNull()
        addQuickSwitch(shown)
        val tools = LinearLayout(context).apply { orientation = HORIZONTAL }
        tools.addView(chip(context.getString(R.string.writing_partner_add), false) { editPartner(null) }, rowParams())
        if (shown != null) tools.addView(chip(context.getString(R.string.writing_partner_edit), false) { editPartner(shown.id) }, rowParams())
        content.addView(sideways(tools), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (shown == null) {
            content.addView(message(context.getString(R.string.writing_partner_none)))
            return
        }
        content.addView(partnerNotes(shown))
        content.addView(hint(R.string.writing_partner_panel_help))
    }

    /** her yes, maybe and no, limits and last recap; her pet names are chips to type them */
    private fun partnerNotes(p: Partner): View {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padding, gap, padding, gap)
        }
        fun line(label: String?, value: String, strong: Boolean = false) {
            if (value.isBlank()) return
            box.addView(TextView(context).apply {
                text = if (label == null) value else "$label: $value"
                setTextColor(if (strong) textColor else ColorUtils.setAlphaComponent(textColor, 210))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (strong) 15f else 14f)
                if (strong) typeface = mediumTypeface
                setPadding(0, gap, 0, 0)
            })
        }
        line(null, context.getString(R.string.writing_partner_counts,
            p.count(KinkAnswer.YES), p.count(KinkAnswer.MAYBE), p.count(KinkAnswer.NO)), strong = true)
        line(context.getString(R.string.writing_partner_yes), p.kinksWith(KinkAnswer.YES).joinToString(", "))
        line(context.getString(R.string.writing_partner_maybe), p.kinksWith(KinkAnswer.MAYBE).joinToString(", "))
        line(context.getString(R.string.writing_partner_no), p.kinksWith(KinkAnswer.NO).joinToString(", "))
        line(context.getString(R.string.writing_partner_limits), p.limits, strong = true)
        line(context.getString(R.string.writing_write_style), styleText(p))
        line(context.getString(R.string.writing_partner_likes), p.likes)
        line(context.getString(R.string.writing_partner_calls_me), p.callsMe)
        line(context.getString(R.string.writing_partner_scenes), p.scenes.joinToString(", "))
        line(context.getString(R.string.writing_partner_recap), p.recap)
        line(context.getString(R.string.writing_partner_notes), p.notes)
        val petNames = p.petNames.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (petNames.isNotEmpty()) {
            box.addView(TextView(context).apply {
                text = context.getString(R.string.writing_partner_pet_names)
                setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, gap * 2, 0, 0)
            })
            val flow = FlowLayout(context).apply { setPadding(0, 0, 0, 0) }
            petNames.forEach { name -> flow.addView(chip(name, false) { insert(name) }, flowParams()) }
            box.addView(flow)
        }
        return box
    }

    internal fun editPartner(id: String?) {
        context.startActivity(Intent(context, PartnerEditActivity::class.java)
            .putExtra(PartnerEditActivity.EXTRA_ID, id)
            .putExtra(PartnerEditActivity.EXTRA_APP, if (id == null) packageName() else null)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------- story ----------
    /** whether all events of the recap are shown, not only the last ones */
    private var storyAllEvents = false
    private var storyHeatEach = false
    /** whether all that is due is shown, see [showConsequences] */
    internal var allDue = false

    /** how the scene stands: what happened, who is where wearing what, secrets */
    private fun showStory() {
        val state = Scenes.load(context)
        val scene = state.scene
        val story = Story.of(context, scene)
        addQuickSwitch()
        showConsequences(story)
        addWhereWereWeBox()
        sceneRow(state)
        // first where nothing happened yet
        val isNew = story == SceneStory()
        val builder = StorySection("builder", R.string.writing_scene_build) { addSceneBuilder() }
        // a new section is one line here: id (never changed, it is saved), title, summary for when it is folded, content.
        // The user can fold (when it starts with a heading), hide and move it; until then it is shown at its place here
        showSections(listOfNotNull(
            StorySection("turns", R.string.writing_section_turns, { StorySections.turns(context, scene, story) }) { showTurns(state, story); showGroupChat(state, story) },
            StorySection("phone", R.string.writing_her_phone, { herPhoneText(state, story)?.let { (her, message) -> "$her: ${message.text}" } }) { showHerPhone(state, story) },
            builder.takeIf { isNew },
            StorySection("heat", R.string.writing_story_heat, { StorySections.heat(context, story) }) { showStoryHeat(scene, story) },
            StorySection("meters", R.string.writing_meter, { meterSummary(state, story) }, folded = true) { showMeters(state, story) },
            StorySection("recap", R.string.writing_story_recap, { StorySections.recap(story) }) { showStoryRecap(scene, story) },
            StorySection("diary", R.string.writing_section_diary) { addDiaryRow(state) },
            StorySection("timeline", R.string.writing_story_plan_title, { StorySections.timeline(story) }, folded = true) { showStoryTimeline(story) },
            StorySection("dice", R.string.writing_dice, { diceSummary(state, story) }, folded = true) { showDice(state, story) },
            StorySection("people", R.string.writing_section_people, { StorySections.people(context, scene, story) }, folded = true) { showStoryPeople(scene, story) },
            StorySection("secrets", R.string.writing_section_secrets, { StorySections.secrets(story) }, folded = true) { showStorySecrets(story) },
            StorySection("money", R.string.writing_story_money, { StorySections.money(context, if (story.request?.let { isHidden(it) } == true) story.copy(request = null) else story) }, folded = true) { showStoryMoney(story) },
            builder.takeIf { !isNew },
            StorySection("day_scene", R.string.writing_day_scene, { sceneOfDaySummary() }, folded = true) { addSceneOfDay() },
        ))
    }

    /** the heat of the scene and of each partner, − and + change it */
    private fun showStoryHeat(scene: Scene?, story: SceneStory) {
        heading(R.string.writing_story_heat)
        val stages = resources.getStringArray(R.array.writing_heat_stages)
        val partners = scene?.partners.orEmpty().filter { it.isNotBlank() }
        // the partners have the heat of the scene until one is different
        val each = storyHeatEach || partners.any { it in story.partnerHeat }
        val rows = listOf<String?>(null) + if (each) partners else emptyList()
        rows.forEach { partner ->
            val heat = if (partner == null) story.heat else story.partnerHeat[partner] ?: story.heat
            val row = FlowLayout(context) // on a narrow screen the last ones go to the next line
            row.addView(chip("−", false) { Story.change(context) { Story.withHeat(it, partner, -1) }; showTab(Tab.STORY) }
                .apply { setEnabledLook(heat > 0) }, flowParams())
            val name = partner ?: context.getString(R.string.writing_story_heat_scene)
            row.addView(chip("$name · ${"🔥".repeat(heat).ifEmpty { "❄" }} ${stages.getOrElse(heat) { "" }}", heat >= 3) {
                Story.change(context) { Story.withHeat(it, partner, 1) }
                showTab(Tab.STORY)
            }, flowParams())
            row.addView(chip("+", false) { Story.change(context) { Story.withHeat(it, partner, 1) }; showTab(Tab.STORY) }
                .apply { setEnabledLook(heat < Story.MAX_HEAT) }, flowParams())
            if (partner == null) row.addView(slowBurnChip(story), flowParams())
            if (partner == null && !each && partners.isNotEmpty())
                row.addView(chip(context.getString(R.string.writing_story_heat_each), false) { storyHeatEach = true; showTab(Tab.STORY) }, flowParams())
            content.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        if (story.slowBurn) content.addView(hint(R.string.writing_slow_burn_help))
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
            else insertSaid(recap, hers = false)
        }.apply { setEnabledLook(recap.isNotEmpty()) }, flowParams())
        content.addView(flow)
    }

    /** what will happen, the upcoming first; a tap marks it done (or not), holding changes it */
    private fun showStoryTimeline(story: SceneStory) {
        heading(R.string.writing_story_timeline)
        val flow = FlowLayout(context)
        Story.upcoming(story).forEach { (i, plan) ->
            val label = (if (plan.done) "✓ " else "🕘 ") + listOf(plan.time, plan.text).filter { it.isNotBlank() }.joinToString(" · ") +
                if (plan.done) "" else Consequences.suffix(context, plan.dueWhen)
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
            if (name != scene?.me) flow.addView(thoughtChip(name, story), flowParams())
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

    /** what is open of the meters, see [showMeters] */
    internal val meterPanel = MeterPanel()

    /** the app the panel was opened in, its scene is remembered when the panel closes */
    private var storyApp: String? = null

    /** the scene and the payment of the client tapped last, to undo it, see [showStoryClients] */
    internal var clientPaid: Pair<String, Payment>? = null
    /** what was answered last to a client, see [showClientRequest] */
    internal var requestAnswer: RequestAnswer? = null
    /** what was rolled last, and who asks whom, see [showDice] */
    internal var diceRoll: Dice.Roll? = null
    internal var dicePair: Dice.Pair? = null

    /** goes back to the scene last used in this app, see [StoryApps] */
    private fun openStoryApp() {
        // locked or hidden by panic: no names on the screen, and the scene stays until the PIN was entered
        if (WritingLock.isLocked(context.prefs()) || WritingLock.isPanic(context.prefs())) return
        storyApp = packageName()
        StoryApps.onOpen(context, storyApp)?.let { scene ->
            toast("👥 " + scene.name.ifBlank { context.getString(R.string.writing_scene_default) })
        }
    }

    /** the scenes shown since the panel was opened, see [WhereWereWe] */
    private val scenesUsed = HashSet<String>()

    /** the story tab from its top */
    internal fun showStoryTop() {
        showTab(Tab.STORY)
        scrollToTop()
    }

    internal fun scrollToTop() {
        scroll.scrollTo(0, 0)
        scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun closeStoryApp() {
        storyApp?.let { app ->
            StoryApps.onClose(context, app)
            QuickSwitch.onClose(context, app)
        }
        storyApp = null
        clientPaid = null
        requestAnswer = null
        // empty when it was locked or not open; the active scene may have got its id only now
        if (scenesUsed.isNotEmpty()) WhereWereWe.setUsed(context, scenesUsed + listOfNotNull(Scenes.load(context).scene?.id))
        scenesUsed.clear()
    }

    internal fun timeNow() = java.text.SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(java.util.Date())

    internal fun editStory(kind: StoryEditActivity.Kind, index: Int = -1, person: String? = null, text: String? = null) {
        context.startActivity(Intent(context, StoryEditActivity::class.java)
            .putExtra(StoryEditActivity.EXTRA_SCENE, Story.sceneId(context, Scenes.load(context).active))
            .putExtra(StoryEditActivity.EXTRA_KIND, kind.name)
            .putExtra(StoryEditActivity.EXTRA_INDEX, index)
            .putExtra(StoryEditActivity.EXTRA_PERSON, person)
            .putExtra(StoryEditActivity.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** a small title over a part of a tab */
    internal fun heading(titleId: Int) = headingText(context.getString(titleId))

    internal fun headingText(title: String) {
        content.addView(TextView(context).apply {
            text = title
            setTextColor(ColorUtils.setAlphaComponent(textColor, 160))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = mediumTypeface
            letterSpacing = 0.06f
            isAllCaps = true
            setPadding(gap * 2, gap * 3, 0, gap)
            tag = HEADING
        })
    }

    internal fun hint(textId: Int) = TextView(context).apply {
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
            if (tab != Tab.CHECK || lockShown) return@launch // locked meanwhile: the PIN pad stays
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
    /** the app the AI was asked in */
    private var aiApp: String? = null
    private var aiProgress: TextView? = null
    private var aiPreview: TextView? = null

    private fun showAi() {
        aiProgress = null
        aiPreview = null
        if (!LlmModels.enabled(context)) {
            content.addView(message(context.getString(R.string.writing_ai_off)))
            return
        }
        if (LocalLlm.isUnsupported) {
            content.addView(message(context.getString(R.string.writing_ai_unsupported)))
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
        addIdeaChips(actions)
        content.addView(actions)
        showSlowBurn(SlowBurn.of(context), SlowBurn.OPEN.takeIf { Scenes.heat(context) < it }, R.string.writing_slow_burn_ai)
        showReply()
        showIdeas()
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
        if (LlmPrompts.isTooLong(action, source)) {
            toast(context.getString(R.string.writing_ai_too_long, source.trim().length, LlmPrompts.MAX_INPUT_CHARS))
            return
        }
        val sceneState = Scenes.load(context)
        val scene = sceneState.scene
        val notes = AiNotes.of(context, sceneState, packageName(), spicyAllowed(), GroupChat.of(context))
        val voices = if (LlmPrompts.usesVoices(action)) HerVoice.forAi(scene, Cards.load(context), sceneState.focus, spicyAllowed() && !notes.teasing) else ""
        // the whole text, the paragraph may not say how old someone in it is
        val around = inputConnection()?.let { "${it.getTextBeforeCursor(GUARD_CHARS, 0) ?: ""}${it.getTextAfterCursor(GUARD_CHARS, 0) ?: ""}" }.orEmpty()
        if (LlmPrompts.involvesMinors(voices) || LlmPrompts.usesVoices(action) && notes.involvesMinors || AdultsOnly.sceneSaysUnderage(scene, Cards.load(context), Story.of(context, scene), around + "\n" + source)) {
            toast(context.getString(R.string.writing_ai_adults_only))
            return
        }
        cancelAi()
        if (ideasRun?.reply != null) ideasRun = null
        reply = null
        val run = AiRun(action, source)
        aiRun = run
        aiApp = packageName()
        val path = LlmModels.file(LlmModels.dir(context), model).path
        val prompt = LlmPrompts.build(action, source, scene?.let { listOf(it.me) + it.partners }.orEmpty(), voices, notes)
        val params = LlmPrompts.params(action, source, LlmModels.maxTokens(context))
        showTab(Tab.AI)
        // the text is checked while it is written, to stop at once
        val watcher = AdultsOnly.Watcher()
        scope.launch {
            val reply = withContext(WritingAi.dispatcher) {
                if (run.cancelled) return@withContext null
                WritingAi.generate(path, prompt, params, onLoading = { post { run.loading = true; updateAi(run) } }) { piece ->
                    val fine = watcher.add(piece)
                    post {
                        run.loading = false
                        if (fine) run.written.append(piece) else run.written.setLength(0)
                        updateAi(run)
                    }
                    fine && !run.cancelled
                }
            }
            if (run.cancelled || reply == null) return@launch
            run.running = false
            run.loading = false
            val output = reply.text
            val text = output?.let { LlmPrompts.clean(action, source, it) }
            when {
                watcher.found || output != null && LlmPrompts.involvesMinors(output) -> run.error = R.string.writing_ai_adults_only
                output == null -> run.error = aiError(reply)
                // only a part of it: it must not take the place of the whole text
                action != AiAction.CONTINUE && reply.stop == StopReason.LIMIT -> run.error = R.string.writing_ai_cut_off
                reply.stop == StopReason.CANCELLED -> run.error = R.string.writing_ai_stopped
                text.isNullOrBlank() -> run.error = R.string.writing_ai_empty
                LlmPrompts.isRefusal(text) -> run.error = R.string.writing_ai_refused
                else -> run.result = text
            }
            // nothing of it stays on the screen; pieces that are still on their way are not shown either
            if (run.error == R.string.writing_ai_adults_only) run.written.setLength(0)
            if (tab == Tab.AI && run == aiRun) showTab(Tab.AI)
        }
    }

    /** why the model wrote nothing at all */
    private fun aiError(reply: WritingAi.Reply) = when {
        !reply.loaded -> R.string.writing_ai_not_loaded
        reply.stop == StopReason.TOO_LONG -> R.string.writing_ai_prompt_too_long
        reply.stop == StopReason.CANCELLED -> R.string.writing_ai_stopped
        else -> R.string.writing_ai_failed
    }

    private fun cancelAi() {
        cancelIdeas()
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
        transform(paragraph = true, keepNames = false) { current ->
            AiResult.replacement(run.action, run.source, current, result) ?: current.also { changed = true }
        }
        if (changed) {
            toast(context.getString(R.string.writing_text_changed))
            return
        }
        aiRun = null
        post { showTab(Tab.AI) }
    }

    // ---------- AI ideas ----------
    /** 3 next lines the model is asked for, or replies to a message ([reply]), tapped to put in */
    internal class IdeasRun(val kind: IdeaKind?, val reply: ReplyIdeas.Message? = null, val her: Pair<String?, String?>? = null) {
        @Volatile var cancelled = false
        var running = true
        var loading = false
        var ideas: List<String> = emptyList()
        var error: Int? = null
    }
    private var ideasRun: IdeasRun? = null

    /** the message to answer, see [showReply] */
    internal var reply: ReplyIdeas.Message? = null
    internal val isWritingReplies get() = ideasRun?.let { it.reply != null && it.running } == true
    internal val hasReplies get() = ideasRun?.reply != null

    /** stops the AI and removes what it wrote */
    internal fun clearAi() {
        cancelAi()
        aiRun = null
        ideasRun = null
    }

    private fun addIdeaChips(flow: FlowLayout) {
        IdeaKind.entries.filter { !it.spicy || spicyAllowed() }.forEach { kind ->
            flow.addView(chip("${kind.icon} " + context.getString(kind.labelId), ideasRun?.kind == kind) { startIdeas(kind) }, flowParams())
        }
        flow.addView(replyChip(), flowParams())
    }

    private fun showIdeas() {
        val run = ideasRun ?: return
        // ideas for another scene or partner
        if (run.kind != null && run.her != ideasFor(Scenes.load(context))) return clearIdeas(run)
        content.addView(TextView(context).apply {
            text = when {
                run.loading -> context.getString(R.string.writing_ai_loading)
                run.running -> context.getString(R.string.writing_ai_thinking)
                run.error != null -> context.getString(run.error!!)
                else -> context.getString(R.string.writing_ai_ideas_help)
            }
            setTextColor(ColorUtils.setAlphaComponent(textColor, 170))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(gap * 3, gap * 2, gap * 3, gap)
        })
        val flow = FlowLayout(context)
        run.ideas.forEach { idea ->
            flow.addView(chip(idea, false, wrap = true) {
                insertSaid(idea, hers = run.reply == null || run.reply.by != null)
                ideasRun = null
                reply = null
                post { showTab(Tab.AI) }
            }, flowParams())
        }
        if (run.running) flow.addView(chip(context.getString(R.string.writing_cancel), false) { cancelIdeas(); showTab(Tab.AI) }, flowParams())
        else {
            flow.addView(chip("↻ " + context.getString(R.string.writing_ai_again), false) { if (run.reply != null) startReply(run.reply) else run.kind?.let { startIdeas(it) } }, flowParams())
            flow.addView(chip(context.getString(R.string.writing_ai_discard), false) { ideasRun = null; reply = null; showTab(Tab.AI) }, flowParams())
        }
        content.addView(flow)
    }

    /** the scene and the partner that ideas are for */
    private fun ideasFor(state: Scenes.State) = state.scene?.name to state.scene?.partners?.getOrNull(state.focus)

    private fun clearIdeas(run: IdeasRun) {
        if (run.running) cancelIdeas()
        ideasRun = null
    }

    /** asks the model for ideas, with the scene, its cards and the text before the cursor */
    private fun startIdeas(kind: IdeaKind) {
        val before = inputConnection()?.getTextBeforeCursor(AiIdeas.TEXT_BUDGET * 2, 0)?.toString().orEmpty()
        val sceneState = Scenes.load(context)
        val scene = sceneState.scene
        val allCards = Cards.load(context)
        val group = GroupChat.of(context)
        val notes = AiNotes.of(context, sceneState, packageName(), spicyAllowed(), group)
        val voices = HerVoice.forAi(scene, allCards, sceneState.focus, spicyAllowed() && !notes.teasing)
        val cards = AiIdeas.cardsText(scene, allCards, sceneState.focus, AiNotes.room(AiIdeas.CARDS_BUDGET, voices, notes))
        val around = inputConnection()?.getTextBeforeCursor(GUARD_CHARS, 0)?.toString().orEmpty()
        if (listOf(before, cards, voices).any { LlmPrompts.involvesMinors(it) } || notes.involvesMinors ||
            AdultsOnly.sceneSaysUnderage(scene, allCards, Story.of(context, scene), around)) {
            toast(context.getString(R.string.writing_ai_adults_only))
            return
        }
        reply = null
        askIdeas(IdeasRun(kind, her = ideasFor(sceneState)), AiIdeas.build(kind, before, scene, cards, voices, notes, group?.speaker)) { AiIdeas.parse(it).map { line -> notes.styled(line, locale()) } }
    }

    /** gives [prompt] to the model and shows what [parse] finds in its reply */
    internal fun askIdeas(run: IdeasRun, prompt: String, parse: (String) -> List<String>) {
        val model = LlmModels.selected(context) ?: return
        clearAi()
        ideasRun = run
        aiApp = packageName()
        val path = LlmModels.file(LlmModels.dir(context), model).path
        val params = AiIdeas.params(LlmModels.maxTokens(context))
        showTab(Tab.AI)
        val watcher = AdultsOnly.Watcher()
        scope.launch {
            val reply = withContext(WritingAi.dispatcher) {
                if (run.cancelled) return@withContext null
                WritingAi.generate(path, prompt, params, onLoading = { post { run.loading = true; if (tab == Tab.AI && run == ideasRun) showTab(Tab.AI) } }) { piece ->
                    if (run.loading) post { run.loading = false; if (tab == Tab.AI && run == ideasRun) showTab(Tab.AI) }
                    watcher.add(piece) && !run.cancelled
                }
            }
            if (run.cancelled || reply == null) return@launch
            run.running = false
            run.loading = false
            val output = reply.text
            val ideas = output?.let { parse(it) }.orEmpty()
            when {
                output == null -> run.error = aiError(reply)
                watcher.found || LlmPrompts.involvesMinors(output) -> run.error = R.string.writing_ai_adults_only
                ideas.isEmpty() && LlmPrompts.isRefusal(output) -> run.error = R.string.writing_ai_refused
                ideas.isEmpty() -> run.error = R.string.writing_ai_empty
                else -> run.ideas = ideas
            }
            if (tab == Tab.AI && run == ideasRun) showTab(Tab.AI)
        }
    }

    private fun cancelIdeas() {
        val run = ideasRun ?: return
        if (!run.running) return
        run.cancelled = true
        WritingAi.cancel()
        ideasRun = null
    }

    // ---------- views ----------
    internal fun section(titleId: Int, buttons: List<Pair<String, () -> Unit>>) {
        heading(titleId)
        val flow = FlowLayout(context)
        buttons.forEach { (label, action) -> flow.addView(chip(label, false) { action() }, flowParams()) }
        content.addView(flow)
    }

    internal fun message(text: String) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(ColorUtils.setAlphaComponent(textColor, 200))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(padding * 2, padding * 2, padding * 2, padding * 2)
    }

    internal fun rowParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { setMargins(gap, gap, gap, gap) }
    internal fun flowParams() = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private val chipHeight = (36 * density).toInt()

    /** a chip that can not be used now looks faded (and does nothing) */
    internal fun View.setEnabledLook(enabled: Boolean) {
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
    }

    /** [wrap]: long text gets up to 3 lines, for lines to insert that should be read before */
    internal fun chip(label: String, selected: Boolean, big: Boolean = false, wrap: Boolean = false, onClick: () -> Unit) = TextView(context).apply {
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

    internal fun rounded(color: Int, radiusDp: Float, stroke: Int = 0): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp * density
        setColor(color)
        if (stroke != 0) setStroke(maxOf(1, density.toInt()), stroke)
    }

    /** a tab: its name, with a line under it when it is the shown one */
    private fun tabView(label: String, selected: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setPadding(gap * 5 / 2, 0, gap * 5 / 2, 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = mediumTypeface
        setTextColor(if (selected) textColor else ColorUtils.setAlphaComponent(textColor, 150))
        if (selected) background = object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            override fun draw(canvas: Canvas) {
                val b = bounds
                val h = 3 * density
                val inset = gap * 2f
                canvas.drawRoundRect(b.left + inset, b.bottom - h, b.right - inset, b.bottom + h, h, h, paint)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        setOnClickListener { feedback(it); onClick() }
    }

    internal fun feedback(view: View) = AudioAndHapticFeedbackManager.getInstance()
        .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)

    /** puts the children in rows, a new row when one is full */
    internal inner class FlowLayout(context: Context) : ViewGroup(context) {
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
        /** how much text around the cursor is looked at for ages under 18 */
        private const val GUARD_CHARS = 10_000
        private const val PREF_TAB = "writing_tab"
        private const val PREF_LIST = "writing_list"
        /** the names of the lists used last, newest first */
        private const val PREF_LISTS_USED = "writing_lists_used"
        private const val MAX_LISTS_USED = 6
        private const val PREF_CARD_SORT = "writing_card_sort"
        private const val PREF_CARDS_COLLAPSED = "writing_cards_collapsed"
        private const val PREF_CARD_TAG = "writing_card_tag"
        private const val MAX_DRAFTS = 30
        private const val MAX_REPEATS = 6
        internal const val STORY_EVENTS = 6
        /** the tag of the titles in a tab, those of the story tab fold their section */
        internal const val HEADING = "writing_heading"
        val WRAPS = listOf("*" to "*", "((" to "))", "\"" to "\"", "_" to "_", "**" to "**", "~~" to "~~", "(" to ")", "[" to "]")
        val PUNCTUATION = listOf("—", "–", "…", "“", "”", "‘", "’", "~", "♡", "❤")
    }
}
