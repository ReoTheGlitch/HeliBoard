// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.database

import android.app.Application
import android.content.ClipDescription
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.clipboard.ClipboardListFilter
import helium314.keyboard.settings.preferences.moveMissingFiles
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** clips that are files, and what is kept when the history is cleared */
@RunWith(RobolectricTestRunner::class)
class ClipboardFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var dao: ClipboardDao

    @Before
    fun emptyHistory() {
        listOf(ClipboardDao::class.java, Database::class.java).forEach {
            it.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        }
        dao = assertNotNull(ClipboardDao.getInstance(context))
        dao.snapshot().forEach { if (it.isPinned) dao.togglePinned(it.id); dao.deleteClipById(it.id) }
    }

    private fun addImage(name: String, content: String, time: Long) {
        val uri = Uri.parse("content://test/$name")
        shadowOf(context.contentResolver).registerInputStream(uri, content.byteInputStream())
        val job = dao.addClipUri(time, false, uri, ClipDescription("Screenshot", arrayOf("image/png")), context)
        val end = System.currentTimeMillis() + 10_000
        while (!job.isCompleted && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertTrue(job.isCompleted)
    }

    @Test
    fun filesAndTextAreNotMixedUp() {
        addImage("a", "one", 1000)
        addImage("b", "two", 2000)
        addImage("c", "one", 3000) // the same picture again
        assertEquals(2, dao.count())
        assertEquals(setOf("one", "two"), dao.snapshot().map { File(ClipboardDao.clipFilesDir, it.filename!!).readText() }.toSet())
        assertEquals("one", File(ClipboardDao.clipFilesDir, dao.getAt(0).filename!!).readText(), "it moved to the top")

        dao.addClip(4000, false, "Screenshot") // the label of the pictures as text
        assertEquals(3, dao.count())
        dao.addClip(5000, false, "other")
        val other = dao.snapshot().single { it.text == "other" }
        dao.deleteClipById(dao.snapshot().single { it.text == "Screenshot" && it.filename == null }.id)
        assertEquals(ClipboardDao.EditResult.SAVED, dao.saveEditedClip(other.id, "Screenshot", null, asNew = false))
        assertEquals("Screenshot", ClipboardListFilter.textToCopy(dao.snapshot()))
    }

    @Test
    fun clearingKeepsPinnedAndFiledClips() {
        val folder = assertNotNull(dao.getOrCreateFolder("Keep"))
        dao.insertNewEntry(1000, true, "pinned", null, null, null)
        dao.insertNewEntry(1000, false, "filed", null, null, null, folder.id)
        dao.insertNewEntry(1000, false, "loose", null, null, null)
        assertEquals(1, dao.clearableCount())
        dao.clearNonPinned()
        assertEquals(setOf("pinned", "filed"), dao.snapshot().map { it.text }.toSet())
    }

    @Test
    fun missingFilesAreMovedBack() {
        val old = File(context.cacheDir, "old").apply { deleteRecursively(); File(this, "sub").mkdirs() }
        val new = File(context.cacheDir, "new").apply { deleteRecursively(); mkdirs() }
        File(old, "sub/kept").writeText("old")
        File(old, "both").writeText("old")
        File(new, "both").writeText("new")
        val moved = mutableListOf<Pair<File, File>>()
        moveMissingFiles(old, new, moved)
        assertEquals("old", File(new, "sub/kept").readText())
        assertEquals("new", File(new, "both").readText())
        assertFalse(File(old, "sub/kept").exists())
        assertEquals(1, moved.size)
    }

    /** Android reads at most 2 MB of a row at once, one longer text made the whole history unreadable */
    @Test
    fun veryLongText() {
        val long = "long ä€😀 ".repeat(400_000)
        dao.addClip(1000, false, long)
        dao.addClip(2000, false, "short")
        dao.reload()
        assertEquals(listOf("short", long), dao.snapshot().map { it.text })

        // also from the database and the automatic copy of a backup
        val copy = context.getDatabasePath(Database.NAME + "_restored")
        Database.getInstance(context).writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        context.getDatabasePath(Database.NAME).copyTo(copy, overwrite = true)
        val export = ClipboardExport(clips = listOf(ExportedClip(text = long + "2", timestamp = 3000)))
        dao.snapshot().forEach { dao.deleteClipById(it.id) }
        Database.copyFromDb(copy, context)
        assertEquals(setOf("short", long), dao.snapshot().map { it.text }.toSet())
        assertEquals(1, dao.importClips(export).added)
        dao.reload()
        assertEquals(long + "2", dao.getAt(0).text)
    }
}
