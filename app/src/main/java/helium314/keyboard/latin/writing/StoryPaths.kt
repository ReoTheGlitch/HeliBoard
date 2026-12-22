// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R

/**
 * The scenes, their chapters and the scenes that were made from them as a tree, only for looking at it: it is made from
 * what the scenes ([Scene.from], [Scene.fromChapter]) and the chapters say of themselves, nothing is saved for it. What is
 * missing, deleted or wrong there only makes the tree flatter: everything is in it once.
 */
object StoryPaths {
    /**
     * a line of the tree: a [chapter], or a scene, which is [gone] when it was deleted; [index] is its place in the scenes.
     * [from] is the name of the chapter or scene it was made from.
     */
    data class Row(val depth: Int, val name: String, val scene: Scene? = null, val index: Int = -1, val chapter: ChapterInfo? = null,
                   val current: Boolean = false, val from: String = "") {
        val gone get() = chapter == null && scene == null
    }

    /** a scene, [origin] is one that says where it is from, also when it was deleted */
    private class Node(val name: String, val origin: Scene?, val scene: Scene? = null, val index: Int = -1) {
        /** the oldest first */
        val chapters = mutableListOf<ChapterInfo>()
        var parent: Node? = null
        /** the chapter of the [parent] it goes on from */
        var parentChapter: ChapterInfo? = null
        val branches = mutableListOf<Node>()
    }

    /** the tree of [scenes] and [chapters] (newest first, like [Diary.list]) from top to bottom; [active] is the scene used now */
    fun rows(scenes: List<Scene>, active: Int, chapters: List<ChapterInfo>): List<Row> {
        val nodes = scenes.mapIndexedTo(mutableListOf()) { i, scene -> Node(scene.name, scene, scene, i) }
        val byId = HashMap<String, Node>()
        nodes.forEach { node -> node.scene!!.id.let { if (it.isNotEmpty() && it !in byId) byId[it] = node } }
        val owners = HashMap<String, Node>()
        val chaptersById = chapters.associateBy { it.id }
        chapters.groupBy { it.scene.id.ifEmpty { "\n" + it.scene.name } }.forEach { (id, own) ->
            // of a deleted scene there is still what its last chapter says
            val node = byId.getOrPut(id) { Node(own.first().scene.name, own.first().scene).also { nodes.add(it) } }
            node.chapters.addAll(own.asReversed())
            own.forEach { owners[it.id] = node }
        }
        nodes.toList().forEach { node ->
            val origin = node.origin ?: return@forEach
            val owner = owners[origin.fromChapter]
            node.parentChapter = if (owner == null) null else chaptersById[origin.fromChapter]
            node.parent = owner ?: origin.from.takeIf { it.isNotEmpty() }
                // deleted without a chapter: the copies still know that they belong together, and a name
                ?.let { from -> byId.getOrPut(from) { Node(origin.fromName, null).also { nodes.add(it) } } }
        }
        cutCircles(nodes)
        nodes.forEach { it.parent?.branches?.add(it) }

        // in the order of the scenes, a deleted one is where the first scene made from it is
        val roots = LinkedHashSet<Node>()
        val seen = HashSet<Node>()
        nodes.forEach { node ->
            var root = node
            while (seen.add(root)) root = root.parent ?: break
            if (root.parent == null) roots.add(root)
        }

        val rows = mutableListOf<Row>()
        // not with calls in calls: copies of copies can go deep
        val stack = ArrayDeque<Pair<Int, Any>>()
        roots.reversed().forEach { stack.addLast(0 to it) }
        while (true) {
            val (depth, item) = stack.removeLastOrNull() ?: break
            if (item is ChapterInfo) {
                rows.add(Row(depth, item.title, chapter = item))
                continue
            }
            val node = item as Node
            rows.add(Row(depth, node.name, node.scene, node.index, current = node.scene != null && node.index == active,
                from = node.parentChapter?.title ?: node.parent?.name.orEmpty()))
            val below = mutableListOf<Pair<Int, Any>>()
            val ofChapters = node.branches.filter { it.parentChapter != null }.groupBy { it.parentChapter!!.id }
            node.chapters.forEach { chapter ->
                below.add(depth + 1 to chapter)
                ofChapters[chapter.id]?.forEach { below.add(depth + 2 to it) }
            }
            node.branches.filter { it.parentChapter == null }.forEach { below.add(depth + 1 to it) }
            below.asReversed().forEach { stack.addLast(it) }
        }
        return rows
    }

    /** a scene that is made from itself, over others or not, is made from none; only a changed file can say that */
    private fun cutCircles(nodes: List<Node>) {
        val done = HashSet<Node>()
        nodes.forEach { start ->
            val path = LinkedHashSet<Node>()
            var node: Node? = start
            while (node != null && node !in done && path.add(node)) node = node.parent
            if (node != null && node in path) {
                node.parent = null
                node.parentChapter = null
            }
            done.addAll(path)
        }
    }

    /** where the scene of [row] is in [scenes] now, null when it was deleted meanwhile */
    fun index(scenes: List<Scene>, row: Row): Int? {
        val scene = row.scene ?: return null
        if (scene.id.isEmpty()) return row.index.takeIf { scenes.getOrNull(it) == scene }
        // two with the same id are only in a changed file
        return row.index.takeIf { scenes.getOrNull(it)?.id == scene.id } ?: scenes.indexOfFirst { it.id == scene.id }.takeIf { it >= 0 }
    }
}

/** the rows of the [StoryPaths], indented with a line for each level */
internal class StoryPathsAdapter(private val context: Context) : BaseAdapter() {
    private var rows = emptyList<StoryPaths.Row>()

    fun show(new: List<StoryPaths.Row>) {
        rows = new
        notifyDataSetChanged()
    }

    override fun getCount() = rows.size
    override fun getItem(i: Int) = rows[i]
    override fun getItemId(i: Int) = i.toLong()
    override fun areAllItemsEnabled() = false
    // a deleted scene can't be opened, its chapters can
    override fun isEnabled(i: Int) = !rows[i].gone

    override fun getView(i: Int, old: View?, parent: ViewGroup): View = (old as? PathRow ?: PathRow(context)).apply { show(rows[i]) }

    private class PathRow(context: Context) : LinearLayout(context) {
        private val name = TextView(context).apply { setTextColor(context.editorTextColor()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) }
        private val about = TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) }
        private val line = Paint().apply { color = ColorUtils.setAlphaComponent(context.editorTextColor(), 60); strokeWidth = maxOf(1f, context.dp(1).toFloat()) }
        private val here = ColorUtils.setAlphaComponent(context.editorAccentColor(), 50)
        private var level = 0

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(48)
            setWillNotDraw(false)
            listOf(name, about).forEach {
                it.maxLines = 2
                it.ellipsize = TextUtils.TruncateAt.END
                // next to the lines of the levels, also a Latin name on a phone from right to left
                it.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                addView(it)
            }
        }

        fun show(row: StoryPaths.Row) {
            // deeper ones stay readable on a small phone, they say where they are from
            level = minOf(row.depth, MAX_LEVEL)
            setPaddingRelative(context.dp(16 + INDENT * level), context.dp(6), context.dp(16), context.dp(6))
            val title = row.name.ifBlank { context.getString(if (row.gone) R.string.writing_paths_gone_scene else R.string.writing_scene_default) }
            name.text = (if (row.chapter != null) "📖 " else "👥 ") + title
            name.typeface = if (row.chapter == null && !row.gone) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            name.alpha = if (row.gone) 0.6f else 1f
            about.text = listOfNotNull(
                row.chapter?.let { chapterDate(it.date) },
                if (row.current) "✓ " + context.getString(R.string.writing_paths_here) else null,
                if (row.gone && row.name.isNotBlank()) context.getString(R.string.writing_paths_gone) else null,
                row.from.takeIf { it.isNotBlank() }?.let { context.getString(R.string.writing_paths_from, it) },
            ).joinToString(" · ")
            about.visibility = if (about.text.isEmpty()) GONE else VISIBLE
            setBackgroundColor(if (row.current) here else 0)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            for (i in 0 until level) {
                val x = context.dp(16 + INDENT * i + INDENT / 2).toFloat()
                (if (layoutDirection == LAYOUT_DIRECTION_RTL) width - x else x).let { canvas.drawLine(it, 0f, it, height.toFloat(), line) }
            }
        }
    }

    private companion object {
        const val INDENT = 18
        const val MAX_LEVEL = 5
    }
}
