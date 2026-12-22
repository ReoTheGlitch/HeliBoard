// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** how many chapters the panel shows, the others are on the page */
private const val PANEL_CHAPTERS = 20
/** how much of a text the panel shows, it is about to choose; the page is for reading */
private const val PANEL_TEXT = 1500
/** more in one step is too much for apps and Android */
private const val MAX_SHARED = 100_000

internal fun chapterDate(date: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(date))

/** copies the text of a chapter and says so, or that it is too long */
internal fun copyChapter(context: Context, text: String) {
    val copied = text.length <= MAX_SHARED && runCatching {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(null, text))
    }.isSuccess
    Toast.makeText(context, if (copied) R.string.writing_diary_copied else R.string.writing_diary_too_long, Toast.LENGTH_SHORT).show()
}

/** in the story tab: save the scene as a chapter, the chapters, and "What if?" */
internal fun WritingToolsView.addDiaryRow(state: Scenes.State) {
    val row = FlowLayout(context) // all of it is seen on a narrow screen too
    if (state.scene != null) {
        lateinit var save: View
        save = chip(context.getString(R.string.writing_diary_save), false) {
            save.isEnabled = false // once
            saveChapter { save.isEnabled = true }
        }
        row.addView(save, flowParams())
    }
    row.addView(chip(context.getString(R.string.writing_diary), false) { showDiary() }, flowParams())
    addWhatIfChips(row, state)
    row.addView(chip(context.getString(R.string.writing_paths), false) { openDiary(paths = true) }, flowParams())
    content.addView(row)
}

/** saves the active scene as a chapter and opens it to change what was filled in */
private fun WritingToolsView.saveChapter(done: () -> Unit) {
    val id = Story.sceneId(context, Scenes.load(context).active)
    val scene = Scenes.load(context).scenes.first { it.id == id }
    val story = Story.of(context, scene)
    val app = context.applicationContext
    scope.launch {
        val result = withContext(Diary.io) { runCatching { Diary.create(app, scene, story) } }
        done()
        val chapter = result.getOrElse { return@launch toast(context.getString(R.string.writing_diary_not_saved)) }
            ?: return@launch toast(context.getString(R.string.writing_card_adults))
        editChapter(chapter, isNew = true)
    }
}

private fun WritingToolsView.editChapter(id: String, isNew: Boolean = false) = context.startActivity(
    Intent(context, ChapterEditActivity::class.java)
        .putExtra(ChapterEditActivity.EXTRA_ID, id)
        .putExtra(ChapterEditActivity.EXTRA_NEW, isNew)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

private fun WritingToolsView.openDiary(id: String? = null, paths: Boolean = false) = context.startActivity(
    Intent(context, DiaryActivity::class.java)
        .putExtra(DiaryActivity.EXTRA_ID, id)
        .putExtra(DiaryActivity.EXTRA_PATHS, paths)
        .putExtra(DiaryActivity.EXTRA_APP, packageName())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** shows [back] and [more] instead of the tab, and what [show] adds when [load] is done, unless something else is shown by then */
private fun <T> WritingToolsView.showLoaded(back: () -> Unit, more: Pair<String, () -> Unit>, load: (Context) -> T, show: (T) -> Unit) {
    if (WritingLock.isLocked(context.prefs()) || WritingLock.isPanic(context.prefs())) return showTab(tab)
    content.removeAllViews()
    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    row.addView(chip(context.getString(R.string.writing_diary_back), false) { back() }, rowParams())
    row.addView(chip(more.first, false) { more.second() }, rowParams())
    addRow(row)
    val shown = content.getChildAt(0)
    val app = context.applicationContext
    scope.launch {
        val loaded = withContext(Diary.io) { load(app) }
        if (content.getChildAt(0) === shown) show(loaded)
    }
}

/** the chapters of the active scene: a tap shows one, to insert or copy it, holding changes it */
internal fun WritingToolsView.showDiary() {
    val scene = Scenes.load(context).scene
    showLoaded({ showStoryTop() }, context.getString(R.string.writing_diary_all) to { openDiary() },
        { app -> Diary.list(app).filter { scene != null && scene.id.isNotEmpty() && it.scene.id == scene.id } }) { chapters ->
        if (chapters.isEmpty()) {
            content.addView(message(context.getString(R.string.writing_diary_none_here)))
            return@showLoaded
        }
        headingText(scene?.name.orEmpty())
        val flow = FlowLayout(context)
        chapters.take(PANEL_CHAPTERS).forEach { info ->
            flow.addView(chip("📖 ${info.title} · ${chapterDate(info.date)}", false, wrap = true) { showChapter(info.id) }.apply {
                setOnLongClickListener { editChapter(info.id); true }
            }, flowParams())
        }
        if (chapters.size > PANEL_CHAPTERS)
            flow.addView(chip(context.getString(R.string.writing_diary_more, chapters.size - PANEL_CHAPTERS), false) { openDiary() }, flowParams())
        content.addView(flow)
    }
}

private fun WritingToolsView.showChapter(id: String) {
    showLoaded({ showDiary() }, context.getString(R.string.writing_diary_read) to { openDiary(id) }, { app -> Diary.load(app, id) }) { chapter ->
        if (chapter == null) {
            content.addView(message(context.getString(R.string.writing_diary_unreadable)))
            return@showLoaded
        }
        val text = chapter.text.trim()
        headingText(chapter.info.title)
        val flow = FlowLayout(context)
        flow.addView(chip(context.getString(R.string.writing_diary_insert), true) {
            if (text.length > MAX_SHARED) toast(context.getString(R.string.writing_diary_too_long)) else insert(text)
        }.apply { setEnabledLook(text.isNotEmpty()) }, flowParams())
        flow.addView(chip(context.getString(R.string.writing_diary_copy), false) { copyChapter(context, text) }
            .apply { setEnabledLook(text.isNotEmpty()) }, flowParams())
        flow.addView(chip(context.getString(R.string.writing_diary_edit), false) { editChapter(id) }, flowParams())
        content.addView(flow)
        content.addView(TextView(context).apply {
            this.text = if (text.length > PANEL_TEXT) text.take(PANEL_TEXT) + "…"
                else text.ifEmpty { context.getString(R.string.writing_diary_no_text) }
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(padding, gap, padding, gap)
        })
    }
}
