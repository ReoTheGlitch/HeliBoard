// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class WritingLineTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val text = "## Soft [her]\nmmh\nah\n\n## Rough [nsfw]\nugh\n"

    @Test
    fun addLine() {
        val added = WritingLists.withLine(text, "Soft", "ahh {me}")
        assertEquals(listOf("mmh", "ah", "ahh {me}"), WritingLists.parse(added).first { it.name == "Soft" }.entries)
        assertEquals(listOf("ugh"), WritingLists.parse(added).first { it.name == "Rough" }.entries)
        // a list that is not there is made
        assertEquals(listOf("hi"), WritingLists.parse(WritingLists.withLine(text, "New", "hi")).first { it.name == "New" }.entries)
    }

    @Test
    fun changeAndRemoveLine() {
        val changed = WritingLists.withChangedLine(text, "Soft", "ah", "aah")
        assertEquals(listOf("mmh", "aah"), WritingLists.parse(changed).first { it.name == "Soft" }.entries)
        val removed = WritingLists.withChangedLine(text, "Rough", "ugh", null)
        assertEquals(listOf("Soft"), WritingLists.parse(removed).map { it.name })
        // only in its own list
        assertEquals(text, WritingLists.withChangedLine(text, "Rough", "mmh", null))
    }

    @Test
    fun favorites() {
        WritingLists.toggleFavorite(context, "mmh")
        WritingLists.toggleFavorite(context, "ugh")
        assertEquals(listOf("ugh", "mmh"), WritingLists.favorites(context))
        WritingLists.toggleFavorite(context, "mmh")
        assertEquals(listOf("ugh"), WritingLists.favorites(context))
    }
}
