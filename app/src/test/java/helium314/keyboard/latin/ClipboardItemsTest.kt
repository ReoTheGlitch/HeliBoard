// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** what an app puts on the clipboard: all of it gets into the history */
@RunWith(RobolectricTestRunner::class)
class ClipboardItemsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var dao: ClipboardDao
    /** what the other app answers when it's asked for the size */
    private var size: (Uri) -> MatrixCursor? = { uri -> MatrixCursor(arrayOf("_size")).apply { addRow(arrayOf(content(uri).length)) } }
    private fun content(uri: Uri) = if (uri.lastPathSegment!!.startsWith("big")) "x".repeat(1_500_000) else "content of ${uri.lastPathSegment}"
    private val tempFiles get() = context.cacheDir.list().orEmpty().filter { it.startsWith("clip") }

    private inner class OtherApp : ContentProvider() {
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(
            File(this@ClipboardItemsTest.context.filesDir, uri.lastPathSegment!!).apply { writeText(content(uri)) }, ParcelFileDescriptor.MODE_READ_ONLY)
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = size(uri)
        override fun getType(uri: Uri) = if (uri.path!!.endsWith("gif")) "image/gif" else if (uri.path!!.endsWith("txt")) "text/plain" else "image/png"
        override fun insert(uri: Uri, v: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    @Before fun start() {
        listOf(ClipboardDao::class.java, Class.forName("helium314.keyboard.latin.database.Database")).forEach {
            it.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        }
        context.prefs().edit().putBoolean(Settings.PREF_CLIPBOARD_USE_FILES, true).apply()
        dao = assertNotNull(ClipboardDao.getInstance(context))
        dao.snapshot().forEach { dao.deleteClipById(it.id) }
        ShadowContentResolver.registerProviderInternal("other", OtherApp().apply { attachInfo(this@ClipboardItemsTest.context, ProviderInfo().apply { authority = "other" }) })
    }
    @After fun reset() = context.prefs().edit().remove(Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT).remove(Settings.PREF_CLIPBOARD_USE_FILES).apply()

    private fun uri(name: String) = Uri.parse("content://other/$name")
    private fun item(name: String) = ClipData.Item(uri(name))
    private fun copied(types: List<String>, vararg items: ClipData.Item, time: Long = 10_000) {
        val clip = ClipData(ClipDescription("label", types.toTypedArray()), items[0])
        items.drop(1).forEach { clip.addItem(it) }
        val jobs = ClipboardHistoryManager.addItems(dao, clip, time, context)
        val end = System.currentTimeMillis() + 10_000
        while (jobs.any { !it.isCompleted } && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
    }
    private val shown get() = dao.snapshot().map { clip -> clip.filename?.let { File(ClipboardDao.clipFilesDir, it).readText() } ?: clip.text }

    @Test fun allPictures() {
        val all = listOf("content of 1.png", "content of 2.gif", "content of 3.png")
        repeat(2) { // Android reports some clips twice
            copied(listOf("image/png", "image/gif"), item("1.png"), item("2.gif"), item("3.png"))
            assertEquals(all, shown)
        }
        // each with its own type, a GIF has to stay one
        assertEquals(listOf("image/png", "image/gif", "image/png"), dao.snapshot().map { it.mimeTypes!!.single() })
        // the first one is found by the time of the clip
        assertEquals(10_000, dao.getAt(0).timeStamp)
    }

    @Test fun textAndPictures() {
        copied(listOf("text/plain", "image/png"), ClipData.Item("hello"), item("1.png"), ClipData.Item("world"), item("note.txt"))
        assertEquals(listOf("hello", "content of 1.png", "world", "content of note.txt"), shown)
        // pictures first, and an item that is both
        dao.snapshot().forEach { dao.deleteClipById(it.id) }
        copied(listOf("image/png", "text/html"), item("1.png"), ClipData.Item("both", null, null, uri("2.png")))
        assertEquals(setOf("content of 1.png", "both", "content of 2.png"), shown.toSet())
        // a text without its type
        dao.snapshot().forEach { dao.deleteClipById(it.id) }
        copied(listOf("image/png"), item("1.png"), ClipData.Item("caption"))
        assertEquals(listOf("content of 1.png", "caption"), shown)
    }

    @Test fun unknownSize() {
        context.prefs().edit().putInt(Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT, 1).apply()
        val answers = listOf<(Uri) -> MatrixCursor?>({ null }, { MatrixCursor(arrayOf("_size")) }, { throw UnsupportedOperationException() },
            { MatrixCursor(arrayOf("_size")).apply { addRow(arrayOf<Any?>(null)) } }, { MatrixCursor(arrayOf("other")).apply { addRow(arrayOf("a")) } })
        answers.forEachIndexed { i, answer ->
            size = answer
            copied(listOf("image/png"), item("$i.png"), time = 1000L + i)
            assertEquals(i + 1, dao.count(), "answer $i")
            // too large is found out while it is copied
            copied(listOf("image/png"), item("big$i.png"), time = 1000L + i)
            assertEquals(i + 1, dao.count(), "answer $i")
        }
        assertEquals(emptyList(), tempFiles)
        assertEquals(answers.size, ClipboardDao.clipFilesDir.list()!!.size)
    }

    @Test fun brokenOff() {
        size = { null }
        val broken = object : java.io.InputStream() {
            private var left = 5000
            override fun read() = if (left-- > 0) 1 else throw java.io.IOException("gone")
        }
        shadowOf(context.contentResolver).registerInputStream(uri("broken.png"), broken)
        shadowOf(context.contentResolver).registerInputStream(uri("empty.png"), java.io.ByteArrayInputStream(ByteArray(0)))
        val before = ClipboardDao.clipFilesDir.list()!!.size
        copied(listOf("image/png"), item("broken.png"), item("empty.png"), item("whole.png"))
        assertEquals(listOf("content of whole.png"), shown)
        assertEquals(emptyList(), tempFiles)
        assertEquals(before + 1, ClipboardDao.clipFilesDir.list()!!.size)
    }
}
