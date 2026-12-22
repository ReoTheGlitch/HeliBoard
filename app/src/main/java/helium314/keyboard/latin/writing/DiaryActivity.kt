// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import helium314.keyboard.latin.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** all chapters by scene, with a search, or the story paths ([StoryPaths]), and one of the chapters to read */
class DiaryActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loading: Job? = null
    private var searchField: EditText? = null
    private var query = ""
    /** the chapter that is read, null for the list */
    private var openId: String? = null
    /** where the list was, for coming back from a chapter */
    private var listPosition = 0
    /** the story paths instead of the list, and where they were; -1 to start at the scene that is used now */
    private var paths = false
    private var pathsPosition = -1
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = editorState(savedInstanceState)
        if (WritingLockActivity.guard(this, state)) return
        ready = true
        query = state?.getString(STATE_QUERY).orEmpty()
        openId = if (state != null) state.getString(EXTRA_ID) else intent.getStringExtra(EXTRA_ID)
        paths = (state?.getBoolean(EXTRA_PATHS) ?: intent.getBooleanExtra(EXTRA_PATHS, false))
        pathsPosition = state?.getInt(STATE_PATHS_POSITION, -1) ?: -1
        title = getString(R.string.writing_diary)
        onEditorBack { leave() }
    }

    // also after a chapter was changed in its editor
    override fun onStart() {
        super.onStart()
        if (ready) show()
    }

    private fun show() {
        loading?.cancel()
        openId?.let { read(it) } ?: if (paths) showPaths() else showList()
    }

    // ---------- the list ----------
    private fun showList() {
        val list = ListView(this).apply {
            divider = null
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
        }
        val empty = editorHelp("").apply { setPadding(dp(16), dp(24), dp(16), 0) }
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            isSaveEnabled = false // see onSaveInstanceState
            hint = getString(R.string.writing_diary_search)
            setText(query)
        }
        searchField = field
        setEditorContent(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(4))
                addView(switchTitle(getString(R.string.writing_diary), getString(R.string.writing_paths)) { paths = true; show() })
                addView(field)
            })
            addView(empty)
            addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        val rows = Rows()
        list.adapter = rows
        list.setOnItemClickListener { _, _, i, _ -> rows.chapter(i)?.let { listPosition = list.firstVisiblePosition; open(it.id) } }
        list.setOnItemLongClickListener { _, _, i, _ -> rows.chapter(i)?.let { listPosition = list.firstVisiblePosition; edit(it.id); true } ?: false }
        var position = listPosition
        fun load(wait: Long) {
            loading?.cancel()
            loading = scope.launch {
                delay(wait) // until the word is typed
                val query = query
                val found = withContext(Diary.io) { Diary.search(applicationContext, Diary.list(applicationContext), query) { ensureActive() } }
                rows.show(Diary.byScene(found, Scenes.load(this@DiaryActivity).scenes))
                empty.text = getString(if (query.isBlank()) R.string.writing_diary_none else R.string.writing_diary_not_found)
                empty.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
                list.setSelection(position)
                position = 0
            }
        }
        empty.visibility = View.GONE
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) { query = s.toString(); load(250) }
        })
        load(0)
    }

    // ---------- the story paths ----------
    private fun showPaths() {
        searchField = null
        val rows = StoryPathsAdapter(this)
        val list = ListView(this).apply {
            divider = null
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
            adapter = rows
            setOnItemClickListener { _, _, i, _ ->
                pathsPosition = firstVisiblePosition
                rows.getItem(i).let { row -> row.chapter?.let { open(it.id) } ?: useScene(row) }
            }
            setOnItemLongClickListener { _, _, i, _ ->
                pathsPosition = firstVisiblePosition
                rows.getItem(i).chapter?.let { edit(it.id); true } ?: false
            }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView, state: Int) { pathsPosition = view.firstVisiblePosition }
                override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {}
            })
        }
        val help = editorHelp(getString(R.string.writing_paths_help))
        setEditorContent(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(4))
                addView(switchTitle(getString(R.string.writing_paths), getString(R.string.writing_diary)) { paths = false; show() })
                addView(help)
            })
            addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        })
        loading = scope.launch {
            val chapters = withContext(Diary.io) { Diary.list(applicationContext) }
            val state = Scenes.load(this@DiaryActivity)
            val shown = StoryPaths.rows(state.scenes, state.active, chapters)
            rows.show(shown)
            if (shown.isEmpty()) help.setText(R.string.writing_paths_none)
            // a bit of what is before the current one
            list.setSelection(if (pathsPosition >= 0) pathsPosition else maxOf(0, shown.indexOfFirst { it.current } - 2))
        }
    }

    /** goes on in the scene of [row], in the app the panel was open in */
    private fun useScene(row: StoryPaths.Row) {
        val state = Scenes.load(this)
        val index = StoryPaths.index(state.scenes, row) ?: return show() // gone meanwhile
        if (index != state.active && !WritingFiles.saved { Scenes.save(this, state.copy(active = index, focus = 0)) }) return
        SceneCopy.remember(this, intent.getStringExtra(EXTRA_APP))
        Toast.makeText(this, getString(R.string.writing_paths_now, row.name.ifBlank { getString(R.string.writing_scene_default) }), Toast.LENGTH_SHORT).show()
        finish()
    }

    /** the title with a button to the [other] view of the chapters */
    private fun switchTitle(text: String, other: String, onClick: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(editorTitle(text).apply { setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(editorButton(EditorAction(other, false, onClick)))
    }

    /** a name of a scene, then its chapters */
    private inner class Rows : BaseAdapter() {
        private var items = listOf<Any>()

        fun show(scenes: List<Pair<String, List<ChapterInfo>>>) {
            items = scenes.flatMap { (name, chapters) -> listOf(name.ifBlank { getString(R.string.writing_scene_default) }) + chapters }
            notifyDataSetChanged()
        }

        fun chapter(i: Int) = items.getOrNull(i) as? ChapterInfo
        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (items[i] is ChapterInfo) 1 else 0
        override fun areAllItemsEnabled() = false
        override fun isEnabled(i: Int) = items[i] is ChapterInfo

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val info = items[i] as? ChapterInfo ?: return ((old ?: editorLabel("").apply { setPadding(dp(16), dp(16), dp(16), dp(4)) }) as TextView)
                .apply { text = "👥 " + items[i] }
            val row = (old ?: LinearLayout(this@DiaryActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(8), dp(16), dp(8))
                addView(TextView(context).apply { setTextColor(editorTextColor()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) })
                addView(TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) })
                for (j in 0..1) (getChildAt(j) as TextView).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            }) as LinearLayout
            (row.getChildAt(0) as TextView).text = info.title
            (row.getChildAt(1) as TextView).text = about(info)
            return row
        }
    }

    private fun about(info: ChapterInfo) = (listOf(chapterDate(info.date)) + info.people.joinToString(", ")).filter { it.isNotEmpty() }.joinToString(" · ")

    // ---------- reading ----------
    private fun open(id: String) {
        openId = id
        currentFocus?.let { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0) }
        show()
    }

    private fun read(id: String) {
        searchField = null
        setEditorContent(View(this)) // until it is loaded
        loading = scope.launch {
            val chapter = withContext(Diary.io) { Diary.load(applicationContext, id) }
            if (chapter != null) return@launch showChapter(chapter)
            // deleted in its editor, or broken
            Toast.makeText(this@DiaryActivity, R.string.writing_diary_unreadable, Toast.LENGTH_SHORT).show()
            leave()
        }
    }

    private fun showChapter(chapter: Chapter) {
        val info = chapter.info
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(12))
            addView(editorTitle(info.title))
            addView(editorHelp("👥 " + listOf(info.scene.name, about(info)).filter { it.isNotBlank() }.joinToString(" · ")))
            // where they were at the end, in clothes or not
            Story.recapText(info.scene, chapter.story, 0).takeIf { it.isNotEmpty() }?.let { addView(editorHelp("📍 $it")) }
            addView(editorFormButton(getString(R.string.writing_diary_continue)) { continueFrom(chapter) })
            val story = Story.loadAll(context)[info.scene.id]
            if (story != null && Diary.canStartNext(story, chapter.story) && Scenes.load(context).scenes.any { it.id == info.scene.id })
                addView(editorFormButton(getString(R.string.writing_diary_next)) {
                    startActivity(Intent(context, ChapterEditActivity::class.java).putExtra(ChapterEditActivity.EXTRA_ID, info.id)
                        .putExtra(ChapterEditActivity.EXTRA_NEXT, true))
                })
        }
        val paragraphs = Diary.paragraphs(chapter.text.trim().ifEmpty { getString(R.string.writing_diary_no_text) })
        setEditorContent(ListView(this).apply {
            divider = null
            clipToPadding = false
            setPadding(dp(16), dp(16), dp(16), dp(24))
            addHeaderView(head, null, false)
            adapter = object : BaseAdapter() {
                override fun getCount() = paragraphs.size
                override fun getItem(i: Int) = paragraphs[i]
                override fun getItemId(i: Int) = i.toLong()
                override fun areAllItemsEnabled() = false
                override fun isEnabled(i: Int) = false
                override fun getView(i: Int, old: View?, parent: ViewGroup) = ((old ?: TextView(context).apply {
                    setTextColor(editorTextColor())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setLineSpacing(0f, 1.25f)
                    setPadding(0, dp(3), 0, dp(3))
                }) as TextView).apply { text = paragraphs[i] }
            }
        },
            EditorAction(getString(R.string.writing_card_delete)) { confirmDelete(info) },
            EditorAction(getString(R.string.writing_diary_copy)) { copyChapter(this, chapter.text.trim()) },
            EditorAction(getString(R.string.writing_diary_edit)) { edit(info.id) })
    }

    private fun edit(id: String) = startActivity(Intent(this, ChapterEditActivity::class.java).putExtra(ChapterEditActivity.EXTRA_ID, id))

    private fun continueFrom(chapter: Chapter) {
        lateinit var scene: Scene
        if (!WritingFiles.saved { scene = Diary.continueFrom(this, chapter, intent.getStringExtra(EXTRA_APP)) }) return
        Toast.makeText(this, getString(R.string.writing_diary_continued, scene.name), Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun confirmDelete(info: ChapterInfo) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_card_delete_confirm, info.title))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_card_delete) { _, _ ->
                scope.launch {
                    withContext(Diary.io) { Diary.remove(applicationContext, info.id) }
                    leave()
                }
            }
            .show()
    }

    /** from a chapter to the list, unless the chapter was opened alone */
    private fun leave() {
        if (openId == null || openId == intent.getStringExtra(EXTRA_ID)) return finish()
        openId = null
        show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!ready) return // locked
        outState.putBundle(EDITOR_STATE, Bundle().apply {
            putString(STATE_QUERY, query)
            putString(EXTRA_ID, openId)
            putBoolean(EXTRA_PATHS, paths)
            putInt(STATE_PATHS_POSITION, pathsPosition)
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    companion object {
        /** the chapter to read, without it the list is shown */
        const val EXTRA_ID = "id"
        /** the app the panel was open in, where a scene that is continued is used */
        const val EXTRA_APP = "app"
        /** whether the story paths are shown first instead of the list */
        const val EXTRA_PATHS = "paths"
        private const val STATE_QUERY = "query"
        private const val STATE_PATHS_POSITION = "paths_position"
    }
}
