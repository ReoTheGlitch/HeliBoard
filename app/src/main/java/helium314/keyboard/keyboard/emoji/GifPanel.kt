// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.TextUtils
import android.util.AttributeSet
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.clipboard.ClipboardInputKeyboard
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * The GIF and sticker tab: saved ones work offline, GIFs and stickers are searched online with the KLIPY or GIPHY key
 * the user added in the settings. Tapping the search field shows the normal keyboard to type the search.
 * Tap sends a GIF to the app, long-press saves it; long-press removes a saved one.
 */
internal class GifPanel(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    enum class Tab(val labelId: Int, val descriptionId: Int, val weight: Float, val kind: GifKind?) {
        RECENT(R.string.gif_tab_recent, R.string.gif_tab_recent_description, 0.7f, null),
        SAVED(R.string.gif_tab_saved, R.string.gif_tab_saved_description, 0.7f, null),
        LIBRARY(R.string.gif_tab_library, R.string.gif_tab_library_description, 0.7f, null),
        GIFS(R.string.gif_tab_gifs, R.string.gif_tab_gifs, 1f, GifKind.GIFS),
        STICKERS(R.string.gif_tab_stickers, R.string.gif_tab_stickers, 1.2f, GifKind.STICKERS),
        CLIPS(R.string.gif_tab_clips, R.string.gif_tab_clips_description, 1f, GifKind.CLIPS),
        MEMES(R.string.gif_tab_memes, R.string.gif_tab_memes, 1.1f, GifKind.MEMES),
        EMOJI(R.string.gif_tab_emoji, R.string.gif_tab_emoji, 1f, GifKind.EMOJI);
        val isLocal get() = kind == null

        /** the local tabs, and the kinds the service has */
        fun isShown(provider: GifProvider?) = kind == null || kind == GifKind.GIFS || kind == GifKind.STICKERS || provider?.kinds?.contains(kind) == true
    }

    private val density = resources.displayMetrics.density
    private val gap = (4 * density).toInt()
    private val padding = (12 * density).toInt()
    private val prefs = context.prefs()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loadJob: Job? = null
    private var listener: KeyboardActionListener = KeyboardActionListener.EMPTY_LISTENER
    private var textColor = Color.BLACK
    private val accentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND)
    private val onAccentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_ICON)

    var tab = Tab.GIFS
        private set
    var provider: GifProvider? = null
        private set
    private val query = StringBuilder()
    /** the search that the shown results are for */
    private var shownQuery = ""
    var typing = false
        private set
    private var page = 0
    private var shownTab: Tab? = null
    private var shownProvider: GifProvider? = null
    private var trendingLoadedAt = 0L
    private val imageJobs = HashMap<ImageView, Job>()
    private var hasMore = false
    private var loading = false
    private var termsJob: Job? = null
    private var headerTerms = emptyList<String>()
    private var headerNote: String? = null
    private var autocompleteJob: Job? = null
    /** the type of content the app takes, to send a clip as GIF to an app that does not take videos */
    var acceptedMimeTypes: () -> Array<String> = { emptyArray() }

    private val field = TextView(context).apply {
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.START // the end is where the user types
        gravity = Gravity.CENTER_VERTICAL
        setPadding(padding, 0, padding, 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setOnClickListener { feedback(it); setTyping(true) }
    }
    private val searchButton = iconButton(R.drawable.sym_keyboard_search_lxx, R.string.gif_search) { search() }
    private val closeButton = iconButton(R.drawable.ic_close, R.string.big_letters_close) {
        listener.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }
    private val tabRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    // more tabs than fit on a small phone: the row scrolls
    private val tabScroller = android.widget.HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(tabRow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private val grid = RecyclerView(context)
    private val status = TextView(context).apply {
        gravity = Gravity.CENTER
        setPadding(padding * 2, padding, padding * 2, padding)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    }
    private val items = mutableListOf<Any>() // GifResult, File, StickerPack (its title above its stickers), Terms, or ADD
    private var packToRemove: StickerPack? = null
    /** a saved GIF or sticker held once: holding it again removes it */
    private var fileToRemove: File? = null
    private val adapter = GifAdapter()
    lateinit var inputKeyboard: ClipboardInputKeyboard
        private set

    init {
        orientation = VERTICAL
        isClickable = true // the emoji pages below should not get touches
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(gap, gap, gap, gap)
            addView(field, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = gap })
            addView(searchButton, LayoutParams((44 * density).toInt(), LayoutParams.MATCH_PARENT))
            addView(closeButton, LayoutParams((44 * density).toInt(), LayoutParams.MATCH_PARENT))
        }
        addView(header, 0, LayoutParams(LayoutParams.MATCH_PARENT, (52 * density).toInt()))
        addView(tabScroller, 1, LayoutParams(LayoutParams.MATCH_PARENT, (40 * density).toInt()).apply { marginStart = gap; marginEnd = gap })
        val content = findViewById<FrameLayout>(R.id.gif_content)
        // the grid takes the place of the keyboard, the hidden keyboard keeps the height the same when typing
        content.addView(grid, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        content.addView(status, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        grid.adapter = adapter
        grid.layoutManager = GridLayoutManager(context, 3).apply {
            // the title of a sticker pack takes the whole row
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = items.getOrNull(position).let { if (it is StickerPack || it is Terms) spanCount else 1 }
            }
        }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                // more are loaded when scrolling down, or when the first ones don't fill the grid
                if (dy <= 0 && recyclerView.canScrollVertically(1)) return
                if (dy <= 0 && items.size > GifProvider.PAGE_SIZE * 2) return
                val last = (grid.layoutManager as GridLayoutManager).findLastVisibleItemPosition()
                if (hasMore && !loading && last >= items.size - 6) loadPage(page + 1)
            }
        })
        inputKeyboard = ClipboardInputKeyboard(context, findViewById<MainKeyboardView>(R.id.gif_keyboard)).apply {
            onText = { query.append(it); showQuery(); autocomplete() }
            onDelete = {
                if (query.isNotEmpty()) query.setLength(query.length - Character.charCount(Character.codePointBefore(query, query.length)))
                showQuery()
                autocomplete()
            }
            onEnter = { search() }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val layoutManager = grid.layoutManager as GridLayoutManager
        val span = max(3, (w / density / 110).toInt())
        if (span != layoutManager.spanCount) {
            layoutManager.spanCount = span
            adapter.notifyDataSetChanged() // the cells get their new size
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        scope.coroutineContext.cancelChildren() // e.g. the keyboard is recreated after a theme change
        loading = false
    }

    fun start(listener: KeyboardActionListener) {
        this.listener = listener
        textColor = Settings.getValues().mColors.get(ColorType.KEY_TEXT)
        field.setTextColor(textColor)
        field.setHintTextColor(ColorUtils.setAlphaComponent(textColor, 120))
        field.background = pill(ColorUtils.setAlphaComponent(textColor, 26))
        status.setTextColor(ColorUtils.setAlphaComponent(textColor, 200))
        searchButton.setColorFilter(onAccentColor)
        searchButton.background = pill(accentColor)
        closeButton.setColorFilter(textColor)
        val available = GifProvider.available(prefs)
        val savedProvider = prefs.getString(Settings.PREF_GIF_PROVIDER, Defaults.PREF_GIF_PROVIDER)
        provider = available.firstOrNull { it.name == savedProvider } ?: available.firstOrNull()
        tab = runCatching { Tab.valueOf(prefs.getString(Settings.PREF_GIF_TAB, Defaults.PREF_GIF_TAB)!!) }.getOrDefault(Tab.GIFS)
        if (!tab.isShown(provider)) tab = Tab.GIFS
        inputKeyboard.feedbackListener = listener
        inputKeyboard.start(shift = false) // also when not typing, the keyboard gives the height
        query.setLength(0)
        setTyping(false)
        showTabs()
        showQuery()
        // trending ones that were loaded a short time ago are shown again right away
        val keepShown = !tab.isLocal && shownQuery.isEmpty() && shownTab == tab && shownProvider == provider
            && items.isNotEmpty() && System.currentTimeMillis() - trendingLoadedAt < TRENDING_KEEP_MILLIS
        if (keepShown) {
            setStatus("")
            adapter.notifyDataSetChanged() // pictures that were still loading when the panel was closed
            val p = provider
            if (headerTerms.isEmpty() && p != null) loadTerms(p, p.key(prefs), tab.kind!!, "")
        } else reload()
        isVisible = true
        GifDownloader.start(context) // what was not downloaded last time
    }

    /** hides the panel, the search is dropped so it doesn't show up in another app */
    fun stop() {
        isVisible = false
        scope.coroutineContext.cancelChildren()
        loading = false
        query.setLength(0)
        if (shownQuery.isNotEmpty() || tab.isLocal) { // trending ones are kept for a quick start next time
            shownQuery = ""
            trendingLoadedAt = 0
            items.clear()
            adapter.notifyDataSetChanged()
            previews.evictAll()
        }
    }

    fun selectTab(newTab: Tab) {
        if (newTab == tab && !typing) return
        tab = newTab
        prefs.edit { putString(Settings.PREF_GIF_TAB, newTab.name) }
        setTyping(false)
        showTabs()
        showQuery()
        reload()
    }

    /** the next service with a key */
    fun switchProvider() {
        val available = GifProvider.available(prefs)
        if (available.size < 2) return
        provider = available[(available.indexOf(provider) + 1) % available.size]
        prefs.edit { putString(Settings.PREF_GIF_PROVIDER, provider!!.name) }
        if (!tab.isShown(provider)) tab = Tab.GIFS
        showTabs()
        showQuery()
        if (!tab.isLocal || tab == Tab.LIBRARY) reload()
    }

    fun setTyping(on: Boolean) {
        val wasTyping = typing
        typing = on
        inputKeyboard.view.visibility = if (on) View.VISIBLE else View.INVISIBLE
        grid.isVisible = !on
        status.isVisible = !on && status.text.isNotEmpty()
        if (on && !searchable()) { // saved and recent ones are not searched, emoji can't be searched
            tab = Tab.GIFS
            showTabs()
            showQuery()
        }
        if (wasTyping && !on) {
            autocompleteJob?.cancel()
            showTabs()
        }
    }

    private fun searchable() = tab == Tab.LIBRARY || !tab.isLocal && (provider?.canSearch(tab.kind!!) ?: true)

    /** searches what was typed, or shows the trending ones for an empty search */
    fun search() {
        if (!searchable()) tab = Tab.GIFS
        setTyping(false)
        showTabs()
        reload()
    }

    /** searches [term], e.g. a tapped suggestion */
    fun searchFor(term: String) {
        query.setLength(0)
        query.append(term)
        showQuery()
        search()
    }

    val currentQuery: String get() = query.toString()

    private fun showQuery() {
        field.text = query
        field.hint = when {
            tab == Tab.LIBRARY -> context.getString(R.string.gif_search_library)
            tab.isLocal -> context.getString(provider?.searchHintId ?: R.string.gif_search)
            provider != null -> context.getString(provider!!.searchHintId)
            else -> context.getString(R.string.gif_search)
        }
    }

    private fun showTabs() {
        tabRow.removeAllViews()
        Tab.entries.filter { it.isShown(provider) }.forEach { t ->
            tabRow.addView(chip(context.getString(t.labelId), t == tab) { selectTab(t) }
                .apply { contentDescription = context.getString(t.descriptionId) }, chipParams(t.weight))
        }
        val p = provider ?: return
        // GIPHY results must say where they come from, KLIPY says it in the search field
        val label = if (p == GifProvider.GIPHY) context.getString(R.string.gif_powered_by_giphy) else p.label
        val switchable = GifProvider.available(prefs).size > 1
        tabRow.addView(chip(label + if (switchable) " ⇄" else "", false) { switchProvider() }, chipParams(1.4f))
    }

    private fun reload() {
        loadJob?.cancel()
        termsJob?.cancel()
        headerTerms = emptyList()
        headerNote = null
        loading = false
        packToRemove = null
        fileToRemove = null // held in another tab or before the panel was closed: it has to be held twice again
        items.clear()
        page = 0
        hasMore = false
        shownQuery = query.toString()
        shownTab = tab
        shownProvider = provider
        trendingLoadedAt = 0
        grid.scrollToPosition(0)
        if (tab == Tab.SAVED) {
            items.add(ADD)
            items.addAll(SavedGifs.list(context))
            StickerPacks.list(context).forEach { pack ->
                val stickers = pack.stickers
                if (stickers.isEmpty()) return@forEach
                items.add(pack)
                items.addAll(stickers)
            }
            adapter.notifyDataSetChanged()
            setStatus(if (items.size == 1) context.getString(R.string.gif_saved_empty) else "")
            return
        }
        if (tab == Tab.RECENT) {
            items.addAll(RecentGifs.list(context))
            adapter.notifyDataSetChanged()
            setStatus(if (items.isEmpty()) context.getString(R.string.gif_recent_empty) else "")
            return
        }
        adapter.notifyDataSetChanged()
        if (provider == null) {
            setStatus(context.getString(R.string.gif_no_key), openSettings = true)
            return
        }
        loadPage(0)
    }

    /** everything the service of the tab returned before, found by the words of the search; works without internet */
    private fun loadLibraryPage(p: GifProvider, newPage: Int) {
        val q = shownQuery
        loading = true
        loadJob = scope.launch {
            try {
                val found = withContext(Dispatchers.IO) {
                    runCatching { GifLibrary.get(context).search(p, null, q, false, LIBRARY_PAGE_SIZE, newPage * LIBRARY_PAGE_SIZE) }
                        .getOrDefault(emptyList())
                }
                page = newPage
                hasMore = found.size == LIBRARY_PAGE_SIZE
                val start = items.size
                items.addAll(found.map { it.result })
                adapter.notifyItemRangeInserted(start, found.size)
                setStatus(when {
                    items.isNotEmpty() -> ""
                    q.isNotEmpty() -> context.getString(R.string.gif_no_results)
                    else -> context.getString(R.string.gif_library_empty)
                })
            } finally {
                loading = false
            }
        }
    }

    private fun loadPage(newPage: Int) {
        val p = provider ?: return
        if (tab == Tab.LIBRARY) return loadLibraryPage(p, newPage)
        val key = p.key(prefs)
        val q = shownQuery
        val kind = tab.kind ?: return
        loading = true
        if (newPage == 0) {
            setStatus("…")
            loadTerms(p, key, kind, q)
        }
        loadJob = scope.launch {
            try {
                // a search that was made before is shown from the library, the service is asked only when it is old
                val loaded = withContext(Dispatchers.IO) {
                    GifSource.load(context, p, key, kind, q, newPage, GifProvider.customerId(prefs), remember = !incognito())
                }
                // everything the service returns is kept, the files are downloaded in the background
                if (loaded.origin == GifSource.Origin.LIVE) GifDownloader.start(context)
                val result = loaded.page
                if (newPage == 0) {
                    // the service could not be asked, the results are older ones from the library
                    headerNote = when {
                        loaded.origin != GifSource.Origin.STALE && loaded.origin != GifSource.Origin.OFFLINE -> null
                        loaded.error is GifRateLimitException -> context.getString(R.string.gif_saved_results_limit, p.label)
                        else -> context.getString(R.string.gif_saved_results_offline)
                    }
                    updateHeader()
                }
                page = newPage
                // a later page can have some of the earlier ones again
                val shown = if (newPage == 0) emptySet() else items.mapNotNullTo(HashSet()) { (it as? GifResult)?.id }
                val new = result.results.filter { shown.isEmpty() || it.id !in shown }
                hasMore = result.hasMore && new.isNotEmpty()
                val start = items.size
                items.addAll(new)
                adapter.notifyItemRangeInserted(start, new.size)
                if (newPage == 0 && q.isEmpty()) trendingLoadedAt = System.currentTimeMillis()
                setStatus(if (items.none { it is GifResult }) context.getString(R.string.gif_no_results) else "")
            } catch (e: GifKeyException) {
                // GIPHY gives clips only to keys it approved
                val message = if (kind == GifKind.CLIPS && p == GifProvider.GIPHY) context.getString(R.string.gif_clips_not_approved)
                    else context.getString(R.string.gif_key_rejected, p.label)
                // the shown ones stay, the message would cover them
                if (items.none { it is GifResult }) setStatus(message) else toast(message)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "loading GIFs failed", e)
                if (items.none { it is GifResult }) setStatus(context.getString(R.string.gif_no_connection))
            } finally {
                loading = false
            }
        }
    }

    private fun incognito() = runCatching { Settings.getValues().mIncognitoModeEnabled }.getOrDefault(false)

    /** chips above the results: trending searches and categories, or searches related to the one shown */
    private fun loadTerms(p: GifProvider, key: String, kind: GifKind, q: String) {
        termsJob?.cancel()
        val remember = !incognito()
        termsJob = scope.launch {
            val terms = withContext(Dispatchers.IO) {
                fun terms(which: GifSource.Terms) = GifSource.terms(context, p, key, which, kind, q, remember)
                if (q.isEmpty()) (terms(GifSource.Terms.TRENDING) + terms(GifSource.Terms.CATEGORIES)).distinctBy { it.lowercase() }
                else terms(GifSource.Terms.RELATED).filter { !it.equals(q, true) }
            }
            if (shownQuery != q || shownProvider != p || shownTab?.kind != kind) return@launch
            headerTerms = terms
            updateHeader()
        }
    }

    /** the row above the results: search terms to tap, and a note when the results are older ones */
    private fun updateHeader() {
        val hasHeader = items.firstOrNull() is Terms
        if (headerTerms.isEmpty() && headerNote == null) {
            if (hasHeader) {
                items.removeAt(0)
                adapter.notifyItemRemoved(0)
            }
            return
        }
        val terms = Terms(headerTerms, headerNote)
        if (hasHeader) {
            items[0] = terms
            adapter.notifyItemChanged(0)
        } else {
            items.add(0, terms)
            adapter.notifyItemInserted(0)
            grid.scrollToPosition(0)
        }
    }

    /** while typing, the row of tabs shows completions of what is typed */
    private fun autocomplete() {
        autocompleteJob?.cancel()
        val p = provider ?: return
        val q = query.toString().trim()
        if (!typing || tab.isLocal || q.length < 2) {
            if (typing) showTabs()
            return
        }
        val key = p.key(prefs)
        autocompleteJob = scope.launch {
            kotlinx.coroutines.delay(AUTOCOMPLETE_DELAY) // not for each letter when typing fast
            val remember = !incognito()
            val terms = withContext(Dispatchers.IO) { GifSource.terms(context, p, key, GifSource.Terms.AUTOCOMPLETE, tab.kind!!, q, remember) }
            if (!typing || query.toString().trim() != q) return@launch
            if (terms.isEmpty()) return@launch showTabs()
            tabRow.removeAllViews()
            terms.forEach { term -> tabRow.addView(chip(term, false) { searchFor(term) }, chipParams(1f)) }
        }
    }

    /** [openSettings]: a tap on the text opens the settings, to add a key */
    private fun setStatus(text: String, openSettings: Boolean = false) {
        status.text = text
        status.isVisible = text.isNotEmpty() && !typing
        if (openSettings) {
            status.setOnClickListener {
                feedback(it)
                context.startActivity(Intent(context, helium314.keyboard.settings.SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } else {
            status.setOnClickListener(null)
            status.isClickable = false
        }
    }

    private fun send(result: GifResult, view: View) {
        val p = provider ?: return
        val key = p.key(prefs)
        val q = shownQuery
        // e.g. a clip is sent as video, or as GIF to an app that takes no videos
        val (url, mimeType) = result.format(acceptedMimeTypes())
        val extension = SavedGifs.extension(mimeType) ?: "gif"
        view.alpha = 0.4f
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    if (Settings.getValues().mIncognitoModeEnabled) {
                        // not kept in the recents; only the last few stay in the cache, apps may read them a bit later
                        val dir = File(context.cacheDir, "gifs").apply { mkdirs() }
                        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
                        File(dir, "${System.currentTimeMillis()}.$extension").apply { writeBytes(GifHttp.get(url)) }
                    } else {
                        // kept in the recents, a GIF that was sent before is not loaded again
                        val recent = RecentGifs.fileFor(context, p, result.id, result.kind, extension)
                        if (recent.length() > 0) recent.setLastModified(System.currentTimeMillis())
                        else writeAtomically(recent, libraryFile(p, result, url) ?: GifHttp.get(url))
                        recent
                    }
                }
                sendFile(file, mimeType, result.pageUrl)
                launch(Dispatchers.IO) { GifSource.onSent(context, p, key, result, q, GifProvider.customerId(prefs)) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "sending GIF failed", e)
                toast(context.getString(R.string.gif_no_connection))
            } finally {
                view.alpha = 1f
            }
        }
    }

    private fun sendFile(file: File, mimeType: String, link: String?) {
        val uri = FileProvider.getUriForFile(context, context.getString(R.string.clipboard_provider_authority), file)
        listener.onContent(InputContentInfoCompat(uri, ClipDescription(if (mimeType.startsWith("video")) "Clip" else "GIF", arrayOf(mimeType)), link?.toUri()))
    }

    private fun save(result: GifResult) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val extension = SavedGifs.extension(result.sendMimeType) ?: "gif"
                    val recent = provider?.let { RecentGifs.fileFor(context, it, result.id, result.kind, extension) }
                    val bytes = recent?.takeIf { it.length() > 0 }?.readBytes()
                        ?: provider?.let { libraryFile(it, result, result.sendUrl) } ?: GifHttp.get(result.sendUrl)
                    SavedGifs.add(context, bytes, extension)
                }
                toast(context.getString(R.string.gif_saved))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                toast(context.getString(R.string.gif_no_connection))
            }
        }
    }

    private fun writeAtomically(file: File, bytes: ByteArray) = GifDownloader.writeAtomically(file, bytes)

    /**
     * the file to send from the library, without loading it again; if it is not there yet it is loaded and kept in the
     * library; null for another format than the library keeps, and in incognito mode
     */
    private fun libraryFile(p: GifProvider, result: GifResult, url: String): ByteArray? {
        if (url != result.sendUrl || Settings.getValues().mIncognitoModeEnabled) return null
        return runCatching {
            val library = GifLibrary.get(context)
            val file = library.sendFile(p, result)
            if (file.length() > 0) return file.readBytes()
            if (!GifLibrary.enabled(context) || library.entry(p, result.kind, result.id) == null) return null
            GifHttp.get(url).also { writeAtomically(file, it); library.setFile(p, result.kind, result.id, false, file) }
        }.getOrNull()
    }

    /** the preview from the library, or loaded and kept there */
    private fun previewBytes(result: GifResult): ByteArray {
        val p = shownProvider
        if (p == null || Settings.getValues().mIncognitoModeEnabled) return GifHttp.get(result.previewUrl)
        val library = runCatching { GifLibrary.get(context) }.getOrNull() ?: return GifHttp.get(result.previewUrl)
        val file = library.previewFile(p, result.kind, result.id, result.previewUrl)
        if (file.length() > 0) return runCatching { file.readBytes() }.getOrNull() ?: GifHttp.get(result.previewUrl)
        val bytes = GifHttp.get(result.previewUrl)
        if (GifLibrary.enabled(context)) runCatching {
            if (library.entry(p, result.kind, result.id) != null) {
                writeAtomically(file, bytes)
                library.setFile(p, result.kind, result.id, true, file)
            }
        }
        return bytes
    }

    private fun removeSaved(file: File) {
        if (fileToRemove != file) {
            val before = fileToRemove?.let { items.indexOf(it) } ?: -1
            fileToRemove = file
            if (before >= 0) adapter.notifyItemChanged(before)
            adapter.notifyItemChanged(items.indexOf(file))
            toast(context.getString(R.string.gif_remove_confirm))
            return
        }
        fileToRemove = null
        file.delete()
        val i = items.indexOf(file)
        if (i >= 0) {
            items.removeAt(i)
            adapter.notifyItemRemoved(i)
        }
        if (tab == Tab.SAVED && items.size == 1) setStatus(context.getString(R.string.gif_saved_empty))
        if (tab == Tab.RECENT && items.isEmpty()) setStatus(context.getString(R.string.gif_recent_empty))
        toast(context.getString(R.string.gif_removed))
    }

    /** the first tap asks, the second removes the whole pack */
    private fun removePack(pack: StickerPack) {
        if (packToRemove !== pack) {
            packToRemove = pack
            adapter.notifyItemChanged(items.indexOf(pack))
            toast(context.getString(R.string.sticker_pack_remove_confirm))
            return
        }
        StickerPacks.remove(pack)
        packToRemove = null
        reload()
        toast(context.getString(R.string.gif_removed))
    }

    /** a saved sticker that is sent also shows up in the recent ones */
    private fun addToRecents(file: File) {
        if (Settings.getValues().mIncognitoModeEnabled) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val recent = File(RecentGifs.dir(context), "saved-${file.parentFile?.name}-${file.name}")
                if (recent.length() > 0) recent.setLastModified(System.currentTimeMillis())
                else writeAtomically(recent, file.readBytes())
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    // previews are kept in memory while the panel is open; the library keeps them as files if the user wants that
    private val previews = object : LruCache<String, ByteArray>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    private fun loadImage(image: ImageView, item: Any, size: Int) {
        imageJobs.remove(image)?.cancel()
        image.setImageDrawable(null)
        image.tag = item
        imageJobs[image] = scope.launch {
            val drawable = withContext(Dispatchers.IO) {
                try {
                    if (item is File && item.extension.equals("mp4", true)) return@withContext videoFrame(item, size)
                    val bytes = when (item) {
                        is File -> item.readBytes()
                        is GifResult -> previews.get(item.previewUrl) ?: previewBytes(item).also { previews.put(item.previewUrl, it) }
                        else -> null
                    }
                    bytes?.let { decode(it, size) }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    null
                }
            }
            imageJobs.remove(image)
            if (image.tag !== item || drawable == null) return@launch
            image.setImageDrawable(drawable)
            (drawable as? Animatable)?.start()
            image.alpha = 0f
            image.animate().alpha(1f).setDuration(120).start()
        }
    }

    /** a clip shows its first picture */
    private fun videoFrame(file: File, size: Int): Drawable? = try {
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.path)
            val frame = retriever.frameAtTime ?: return null
            val scale = if (size > 0) size.toFloat() / max(frame.width, frame.height) else 1f
            val scaled = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(frame, max(1, (frame.width * scale).toInt()),
                max(1, (frame.height * scale).toInt()), true) else frame
            BitmapDrawable(resources, scaled)
        } finally {
            retriever.release()
        }
    } catch (e: Exception) {
        null
    }

    private fun decode(bytes: ByteArray, size: Int): Drawable? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                val largest = max(info.size.width, info.size.height)
                if (size > 0 && largest > size * 2) decoder.setTargetSampleSize(largest / size)
            }
        } else {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inSampleSize = if (size > 0) max(1, max(options.outWidth, options.outHeight) / size) else 1
            options.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.let { BitmapDrawable(resources, it) }
        }
    } catch (e: Exception) {
        null
    }

    private inner class GifAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size

        override fun getItemViewType(position: Int) = when (items[position]) {
            is StickerPack -> TYPE_PACK
            is Terms -> TYPE_TERMS
            else -> TYPE_IMAGE
        }

        /** a row of chips to tap, and a note above them */
        private fun termsRow(): View {
            val note = TextView(context).apply {
                setPadding(padding, gap, padding, 0)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            }
            val chips = LinearLayout(context).apply { orientation = HORIZONTAL }
            val scroller = android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (40 * density).toInt()))
            }
            return LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                addView(note, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
        }

        private fun bindTerms(view: LinearLayout, terms: Terms) {
            val note = view.getChildAt(0) as TextView
            note.text = terms.note.orEmpty()
            note.isVisible = !terms.note.isNullOrEmpty()
            note.setTextColor(ColorUtils.setAlphaComponent(textColor, 180))
            val scroller = view.getChildAt(1)
            scroller.isVisible = terms.terms.isNotEmpty()
            val chips = (scroller as ViewGroup).getChildAt(0) as LinearLayout
            chips.removeAllViews()
            terms.terms.forEach { term ->
                chips.addView(chip(term, false) { searchFor(term) },
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { setMargins(gap, gap, gap, gap) })
            }
        }

        private fun packHeader(): View {
            val title = TextView(context).apply {
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }
            val remove = TextView(context).apply {
                gravity = Gravity.CENTER
                setPadding(padding, 0, padding, 0)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            }
            return LinearLayout(context).apply {
                orientation = HORIZONTAL
                setPadding(padding, gap * 2, gap, 0)
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (44 * density).toInt())
                addView(title, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
                addView(remove, LayoutParams(LayoutParams.WRAP_CONTENT, (32 * density).toInt()).apply { gravity = Gravity.CENTER_VERTICAL })
            }
        }

        private fun bindPackHeader(view: LinearLayout, pack: StickerPack) {
            val title = view.getChildAt(0) as TextView
            val remove = view.getChildAt(1) as TextView
            title.text = if (pack.author.isBlank()) pack.title else "${pack.title}  ·  ${pack.author}"
            title.setTextColor(ColorUtils.setAlphaComponent(textColor, 200))
            val confirming = packToRemove === pack
            remove.text = context.getString(R.string.sticker_pack_remove) + if (confirming) "?" else ""
            remove.setTextColor(if (confirming) onAccentColor else ColorUtils.setAlphaComponent(textColor, 200))
            remove.background = pill(if (confirming) accentColor else ColorUtils.setAlphaComponent(textColor, 20))
            remove.contentDescription = context.getString(R.string.sticker_pack_remove) + " " + pack.title
            remove.setOnClickListener { feedback(it); removePack(pack) }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == TYPE_PACK) return object : RecyclerView.ViewHolder(packHeader()) {}
            if (viewType == TYPE_TERMS) return object : RecyclerView.ViewHolder(termsRow()) {}
            val image = ImageView(context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellSize())
                // a soft tile for each cell, seen while it loads and around GIFs that are not square; darker when pressed
                setPadding(gap * 2, gap * 2, gap * 2, gap * 2)
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), tile(ColorUtils.setAlphaComponent(textColor, 60)))
                    addState(intArrayOf(), tile(ColorUtils.setAlphaComponent(textColor, 16)))
                }
            }
            return object : RecyclerView.ViewHolder(image) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            if (item is StickerPack) {
                bindPackHeader(holder.itemView as LinearLayout, item)
                return
            }
            if (item is Terms) {
                bindTerms(holder.itemView as LinearLayout, item)
                return
            }
            val image = holder.itemView as ImageView
            image.animate().cancel()
            image.alpha = if (item is File && item == fileToRemove) 0.35f else 1f
            val size = cellSize()
            if (image.layoutParams.height != size) image.layoutParams = image.layoutParams.apply { height = size }
            if (item === ADD) {
                image.tag = item
                image.scaleType = ImageView.ScaleType.CENTER
                image.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_plus))
                image.setColorFilter(textColor)
                image.contentDescription = context.getString(R.string.gif_add_images)
            } else {
                image.scaleType = ImageView.ScaleType.FIT_CENTER
                image.clearColorFilter()
                image.contentDescription = if (item is File) item.name else (item as GifResult).let { it.title.ifEmpty { it.id } }
                loadImage(image, item, image.layoutParams.height)
            }
            image.setOnClickListener {
                feedback(it)
                fileToRemove?.let { held -> // a tap anywhere keeps the held one, a tap on it only does that
                    fileToRemove = null
                    items.indexOf(held).takeIf { i -> i >= 0 }?.let { i -> adapter.notifyItemChanged(i) }
                    if (held == item) return@setOnClickListener
                }
                when (item) {
                    ADD -> context.startActivity(Intent(context, StickerImportActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    is File -> SavedGifs.mimeType(item)?.let { mime ->
                        sendFile(item, mime, null)
                        if (tab == Tab.RECENT && !Settings.getValues().mIncognitoModeEnabled) item.setLastModified(System.currentTimeMillis())
                        else if (tab == Tab.SAVED) addToRecents(item)
                    }
                    is GifResult -> send(item, it)
                }
            }
            image.setOnLongClickListener {
                feedback(it, HapticEvent.KEY_LONG_PRESS)
                when (item) {
                    is File -> removeSaved(item)
                    is GifResult -> save(item)
                }
                true
            }
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            val image = holder.itemView as? ImageView ?: return
            imageJobs.remove(image)?.cancel() // scrolled away before it was loaded
            (image.drawable as? Animatable)?.stop()
            image.setImageDrawable(null)
            image.tag = null
        }
    }

    // as wide as the text, the extra space when they don't fill the row is shared by the weights
    private fun chipParams(weight: Float = 1f) = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, weight).apply { setMargins(gap, gap, gap, gap) }

    private fun chip(label: String, selected: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        contentDescription = label
        setPadding(padding, 0, padding, 0)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        setTextColor(if (selected) onAccentColor else textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pill(ColorUtils.setAlphaComponent(textColor, 64)))
            addState(intArrayOf(), pill(if (selected) accentColor else ColorUtils.setAlphaComponent(textColor, 26)))
        }
        isSelected = selected
        setOnClickListener { feedback(it); onClick() }
    }

    // sound and vibration like a key
    private fun feedback(view: View, event: HapticEvent = HapticEvent.KEY_PRESS) =
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, event)

    private fun pill(color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 100 * density
        setColor(color)
    }

    /** a rounded tile with some space around it */
    private fun tile(color: Int): Drawable = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 12 * density
        setColor(color)
    }, gap)

    private fun cellSize(): Int {
        val span = (grid.layoutManager as GridLayoutManager).spanCount
        return max(grid.width / span, (80 * density).toInt())
    }

    private fun iconButton(iconId: Int, descriptionId: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, iconId))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(gap * 2, gap * 2, gap * 2, gap * 2)
        contentDescription = context.getString(descriptionId)
        setOnClickListener { feedback(it); onClick() }
    }

    companion object {
        private const val TAG = "GifPanel"
        private const val TRENDING_KEEP_MILLIS = 20 * 60 * 1000L
        private val ADD = Any()
        private const val TYPE_IMAGE = 0
        private const val TYPE_PACK = 1
        private const val TYPE_TERMS = 2
        private const val AUTOCOMPLETE_DELAY = 400L
        private const val LIBRARY_PAGE_SIZE = 150
    }

    /** search terms to tap, and a [note] about the results */
    private class Terms(val terms: List<String>, val note: String? = null)
}
