// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** the editors of the lists of the sounds tab: no line is lost, also with odd lists and when the editor is made again */
@RunWith(RobolectricTestRunner::class)
class WritingListEditTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private fun views(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private val Activity.field get() = views(window.decorView).filterIsInstance<EditText>().single()
    private fun Activity.tap(id: Int) = views(window.decorView).filterIsInstance<TextView>().last { it.text.toString() == getString(id) }.performClick()
    private fun left(editor: ActivityController<*>) = Bundle().also { editor.pause().stop().saveInstanceState(it).destroy() }
    private fun open(state: Bundle? = null) = Robolectric.buildActivity(WritingListEditActivity::class.java).create(state).start()
        .apply { if (state != null) restoreInstanceState(state) }.resume().visible()

    @Test fun stateIsSmall() {
        val editor = open()
        assertTrue(editor.get().field.length() > 300_000)
        editor.get().field.setSelection(1000)
        val state = left(editor)
        val parcel = Parcel.obtain()
        parcel.writeBundle(state)
        val size = parcel.dataSize()
        parcel.recycle()
        assertTrue(size < 50_000, "$size bytes, Android closes the app from about 1000000 for everything together")
        assertEquals(1000, open(state).get().field.selectionStart)
    }

    @Test fun linesAddedWhileItWasClosedStay() {
        WritingLists.save(context, "## Mine\none\n")
        val editor = open()
        editor.get().field.append("two\n")
        val state = left(editor)
        assertEquals("## Mine\none\ntwo\n", WritingLists.text(context))
        // added in the panel, or a restored backup, while Android had closed the editor
        WritingLists.save(context, WritingLists.withLine(WritingLists.text(context), "Mine", "three"))
        left(open(state))
        assertEquals(listOf("one", "two", "three"), WritingLists.load(context).single().entries)
    }

    @Test fun changedLineIsNotLost() {
        // two lists with the same name are shown both
        val twice = "## Mine\none\n\n## Other\nx\n\n## mine\ntwo\n"
        assertEquals("## Mine\none\n\n## Other\nx\n\n## mine\n2\n", WritingLists.withChangedLine(twice, "Mine", "two", "2"))
        assertEquals("## Mine\none\n\n## Other\nx\n\n## mine\n", WritingLists.withChangedLine(twice, "mine", "two", null))

        // the line went away while it was edited, e.g. with a restored backup
        WritingLists.save(context, "## Mine\none\ntwo\n")
        val editor = Robolectric.buildActivity(WritingLineEditActivity::class.java, Intent(context, WritingLineEditActivity::class.java)
            .putExtra(WritingLineEditActivity.EXTRA_LIST, "Mine").putExtra(WritingLineEditActivity.EXTRA_LINE, "two")).setup()
        WritingLists.save(context, "## Mine\none\n")
        editor.get().field.setText("2")
        editor.get().tap(helium314.keyboard.latin.R.string.writing_save)
        assertEquals(listOf("one", "2"), WritingLists.load(context).single().entries)
        // nothing to remove, and nothing twice
        assertEquals("## Mine\none\n", WritingLists.withChangedLine("## Mine\none\n", "Mine", "two", null))
        assertEquals("## Mine\none\n", WritingLists.withChangedLine("## Mine\none\n", "Mine", "two", "one"))
    }

    @Test fun addMissingWithOddLists() {
        val defaults = "## Moans [nsfw]\na\nb\nc\n\n## Kisses\nk\n"
        // one list in two parts: only what is in neither is added, once
        assertEquals("## Moans\na\nc\n\n## Kisses\nk\n\n## moans\nb\n", WritingLists.mergeDefaults("## Moans\na\n\n## Kisses\nk\n\n## moans\nb\n", defaults))
        // a list that was emptied is filled again, not added a second time
        assertEquals("## Moans\na\nb\nc\n\n## Kisses\nk\n", WritingLists.mergeDefaults("## Moans\n\n## Kisses\nk\n", defaults))
        // a renamed list stays as it is
        assertEquals("## My moans\na\nx\n\n## Kisses\nk\n\n## Moans [nsfw]\na\nb\nc\n", WritingLists.mergeDefaults("## My moans\na\nx\n\n## Kisses\nk\n", defaults))
    }

    @Test fun addMissingWithOddFiles() {
        val defaults = "# help\nlost\n## Moans [nsfw]\na\n\n## Kisses\nk\n"
        listOf("", "\n", "line before\n", "##", "##\nx", "## \nx", "## [nsfw]\nx\n## [her]\ny", "[nsfw]\n[her]", "##Moans\na", "### Moans\na", "  ## MOANS  \n b ",
            "## Moans [HIM]\r\na\r\n", "## [nsfw] Moans", "x\n## Moans\n## Kisses\n## moans\n#a", "\u00a0## Moans\na", "\uFEFF## Moans\nz", "## \u0130\nz").forEach { odd ->
            val merged = WritingLists.mergeDefaults(odd, defaults)
            // nothing of the user is gone, all of the defaults is there, and a second time adds nothing
            assertTrue(merged.lines().map { it.trim() }.containsAll(odd.lines().map { it.trim() }.filter { it.isNotEmpty() }), odd)
            val lines = WritingLists.parse(merged).flatMap { l -> l.entries.map { l.name.lowercase() to it } }
            assertTrue(lines.containsAll(listOf("moans" to "a", "kisses" to "k")), merged)
            assertEquals(merged.trim(), WritingLists.mergeDefaults(merged, defaults).trim(), odd)
        }
    }
}
