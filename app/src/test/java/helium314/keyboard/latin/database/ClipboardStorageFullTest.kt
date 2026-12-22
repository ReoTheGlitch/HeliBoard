// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.database

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.ClipboardHistoryManager
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowToast
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** nothing can be written to the database: the history shows what is saved, and says that the rest is not */
@RunWith(RobolectricTestRunner::class)
class ClipboardStorageFullTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var dao: ClipboardDao
    private val db get() = Database.getInstance(context).writableDatabase

    @Before
    fun emptyHistory() {
        listOf(ClipboardDao::class.java, Database::class.java).forEach {
            it.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        }
        dao = assertNotNull(ClipboardDao.getInstance(context))
    }

    @After
    fun writable() { db.execSQL("PRAGMA query_only = 0") }

    private fun full() { db.execSQL("PRAGMA query_only = 1") }

    private fun state() = dao.snapshot().map { listOf(it.id, it.text, it.timeStamp, it.isPinned, it.folderId) }

    /** what is shown is what is there after a restart */
    private fun assertUnchanged(before: List<Any>) {
        assertEquals(before, state())
        dao.reload()
        assertEquals(before, state())
    }

    @Test
    fun aCopiedTextThatCanNotBeSavedIsReported() {
        dao.addClip(1000, false, "old")
        val before = state()
        full()
        ClipboardHistoryManager.addItems(dao, ClipData.newPlainText("", "new"), 2000, context)
        assertUnchanged(before)
        assertEquals("Not saved: the storage is full", ShadowToast.getTextOfLatestToast())
        ClipboardHistoryManager.addItems(dao, ClipData.newPlainText("", "old"), 3000, context) // only its date changes
        assertUnchanged(before)
    }

    @Test
    fun changesThatFailAreNotShown() {
        val folder = assertNotNull(dao.createFolder("Mine"))
        dao.insertNewEntry(1000, false, "a", null, null, null)
        dao.insertNewEntry(2000, false, "b", null, null, null, folder.id)
        val before = state()
        val id = dao.snapshot().first { it.text == "a" }.id
        full()
        listOf<() -> Unit>(
            { dao.togglePinned(id) },
            { dao.setPinned(listOf(id), true) },
            { dao.moveClipsToFolder(listOf(id), folder.id) },
            { dao.deleteClipById(id) },
            { dao.clearNonPinned() },
            { dao.deleteFolder(folder.id) },
            { dao.renameFolder(folder.id, "Other") },
            { dao.createFolder("New") },
            { dao.saveEditedClip(id, "changed", folder.id, asNew = false) },
            { dao.saveEditedClip(id, "changed", folder.id, asNew = true) },
        ).forEach {
            assertFailsWith<SQLiteException> { it() }
            assertEquals(listOf("Mine"), dao.getFolders().map { it.name })
            assertUnchanged(before)
        }
    }

    @Test
    fun theFileOfAClipThatIsNotSavedDoesNotStay() {
        full()
        val temp = File(context.cacheDir, "temp").apply { writeText("picture") }
        assertFailsWith<SQLiteException> { dao.addFile(1000, false, temp, "sum.png", ClipDescription("", arrayOf("image/png"))) }
        assertEquals(0, dao.count())
        assertTrue(!File(ClipboardDao.clipFilesDir, "sum.png").exists())
    }

    @Test
    fun anImportThatFailsSaysSoAndAddsNothing() {
        full()
        val export = ClipboardExport(folders = listOf("New"), clips = listOf(ExportedClip(text = "a", timestamp = 1000, folder = "New")))
        assertFailsWith<SQLiteException> { dao.importClips(export) }
        assertEquals(0, dao.count())
        assertEquals(0, dao.getFolders().size)
    }

    @Test
    fun aRestoreThatFailsSaysSo() {
        val backup = context.getDatabasePath(Database.NAME + "_restored")
        backup.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(backup, null).use { old ->
            old.execSQL(ClipboardDao.CREATE_TABLE)
            old.execSQL("INSERT INTO CLIPBOARD (TIMESTAMP, PINNED, TEXT) VALUES (1000, 1, 'a')")
            old.version = 1
        }
        // room for some changes, but not for a clip
        db.execSQL("CREATE TRIGGER full BEFORE INSERT ON CLIPBOARD BEGIN SELECT RAISE(ABORT, 'full'); END")
        try {
            assertFailsWith<SQLiteException> { Database.copyFromDb(backup, context) }
            assertEquals(0, dao.count())
        } finally {
            db.execSQL("DROP TRIGGER full")
        }
    }
}
