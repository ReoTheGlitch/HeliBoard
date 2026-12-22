// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.writing.Card
import helium314.keyboard.latin.writing.CardKind
import helium314.keyboard.latin.writing.Cards
import helium314.keyboard.latin.writing.WritingLists
import helium314.keyboard.latin.writing.WritingLock
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** making and restoring a backup, also when it is interrupted */
@RunWith(RobolectricTestRunner::class)
class RestoreFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val uri = Uri.parse("content://test/backup.zip")
    private val filesDir = context.filesDir
    private val protectedDir = DeviceProtectedUtils.getFilesDir(context)
    private fun file(path: String, dir: File = filesDir) = File(dir, path).apply { parentFile?.mkdirs() }
    private fun card(title: String, id: String = title, updated: Long = 1) =
        Card(id = id, kind = CardKind.SNIPPET, title = title, text = "text of $title", updated = updated)
    private fun titles() = Cards.load(context).map { it.title }.toSet()

    private fun backup(): ByteArray {
        val out = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStream(uri, out)
        writeBackup(context, uri)
        return out.toByteArray()
    }

    private fun restore(input: InputStream) {
        shadowOf(context.contentResolver).registerInputStream(uri, input)
        restoreBackup(context, uri)
    }

    /** runs [action] when everything was read, before it is put into place */
    private fun whileUnpacking(bytes: ByteArray, action: () -> Unit) = object : FilterInputStream(ByteArrayInputStream(bytes)) {
        private var closed = false
        override fun close() { if (!closed) { closed = true; action() }; super.close() }
    }

    private fun nothingLeft() = listOf(filesDir, protectedDir).forEach {
        assertFalse(asideDir(it).exists() || unpackedDir(it).exists())
    }

    /** a new backup over an older, larger one: nothing of that stays behind the new one */
    @Test
    fun backupReplacesTheOldFile() {
        val modes = mutableListOf<String>()
        val provider = object : android.content.ContentProvider() {
            override fun onCreate() = true
            override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor {
                modes.add(mode)
                return android.os.ParcelFileDescriptor.open(File(filesDir.parentFile, "over.zip"), android.os.ParcelFileDescriptor.parseMode(mode))
            }
            override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
            override fun getType(uri: Uri) = null
            override fun insert(uri: Uri, v: android.content.ContentValues?) = null
            override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
            override fun update(uri: Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
        }
        provider.attachInfo(context, android.content.pm.ProviderInfo().apply { authority = "over" })
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("over", provider)
        writeBackup(context, Uri.parse("content://over/over.zip"))
        assertEquals(listOf("wt"), modes) // "w" alone does not cut the old file since Android 10
    }

    /** a card made while the backup was read can't be added to the restored ones: all is as before */
    @Test
    fun noSpaceWhileRestoring() {
        Cards.load(context).forEach { Cards.remove(context, it.id) }
        Cards.save(context, card("from the backup"))
        val zip = backup()
        val inTheWay = File(filesDir, "writing/cards.json.part")
        try {
            assertFailsWith<Exception> {
                restore(whileUnpacking(zip) {
                    Cards.save(context, card("made meanwhile", updated = System.currentTimeMillis()))
                    inTheWay.mkdirs()
                })
            }
            assertEquals(setOf("from the backup", "made meanwhile"), titles())
        } finally { inTheWay.deleteRecursively() }
    }

    @Test
    fun backupAndRestore() {
        Cards.save(context, card("old"))
        file("blacklists/en.txt").writeText("old")
        file("layouts/main/custom.a.txt", protectedDir).writeText("old layout")
        context.prefs().edit().putString("some_setting", "old").commit()
        val zip = backup()
        Cards.save(context, card("not in the backup"))
        file("blacklists/en.txt").writeText("new")
        file("blacklists/de.txt").writeText("not in the backup")
        file("layouts/main/custom.a.txt", protectedDir).writeText("new layout")
        context.prefs().edit().putString("some_setting", "new").commit()
        restore(ByteArrayInputStream(zip))
        assertEquals(setOf("old"), titles())
        assertEquals("old", file("blacklists/en.txt").readText())
        assertEquals("not in the backup", file("blacklists/de.txt").readText())
        assertEquals("old layout", file("layouts/main/custom.a.txt", protectedDir).readText())
        assertEquals("old", context.prefs().getString("some_setting", null))
        nothingLeft()
    }

    @Test
    fun backupThatCanNotBeWritten() {
        assertFailsWith<Exception> { writeBackup(context, Uri.parse("file:///no/such/folder/backup.zip")) }
    }

    @Test
    fun changesWhileUnpackingAreKept() {
        Cards.save(context, card("from the backup"))
        WritingLists.save(context, "## One\nfirst")
        val zip = backup()
        restore(whileUnpacking(zip) {
            // the files stay in use
            assertEquals(setOf("from the backup"), titles())
            Cards.save(context, card("made meanwhile", updated = System.currentTimeMillis()))
            WritingLists.save(context, "## One\nmeanwhile")
            WritingLock.panic(context.prefs())
        })
        assertEquals(setOf("from the backup", "made meanwhile"), titles())
        assertEquals("## One\nfirst", WritingLists.text(context))
        assertTrue(File(filesDir, "writing").listFiles()!!.any { it.name.startsWith("sounds.txt.before-restore-") && "meanwhile" in it.readText() })
        assertTrue(WritingLock.isPanic(context.prefs()))
        WritingLock.endPanic(context.prefs())
        nothingLeft()
    }

    @Test
    fun brokenBackupChangesNothing() {
        Cards.save(context, card("mine"))
        file("blacklists/en.txt").writeText("mine")
        fun zip(write: (ZipOutputStream) -> Unit) = ByteArrayOutputStream().also { ZipOutputStream(it).use(write) }.toByteArray()
        val noBackup = zip { it.putNextEntry(ZipEntry("photo.jpg")); it.write(1) }
        assertFailsWith<Exception> { restore(ByteArrayInputStream(noBackup)) }
        // the database is of a newer version, it can't be read: that is after the files were put into place
        val db = File(context.cacheDir, "newer.db")
        SQLiteDatabase.openOrCreateDatabase(db, null).use { it.version = 99; it.execSQL("CREATE TABLE a (b TEXT)") }
        val broken = zip {
            it.putNextEntry(ZipEntry("blacklists/en.txt")); it.write("backup".toByteArray())
            it.putNextEntry(ZipEntry("blacklists/de.txt")); it.write("backup".toByteArray())
            it.putNextEntry(ZipEntry("writing/cards.json")); it.write("[]".toByteArray())
            it.putNextEntry(ZipEntry("heliboard.db")); it.write(db.readBytes())
        }
        assertFailsWith<Throwable> { restore(ByteArrayInputStream(broken)) }
        assertEquals(setOf("mine"), titles())
        assertEquals("mine", file("blacklists/en.txt").readText())
        assertFalse(file("blacklists/de.txt").exists())
        // settings that can't be read
        context.prefs().edit().putString("some_setting", "mine").commit()
        val badSettings = zip {
            it.putNextEntry(ZipEntry("blacklists/en.txt")); it.write("backup".toByteArray())
            it.putNextEntry(ZipEntry("preferences.json")); it.write("boolean settings\nnot json".toByteArray())
        }
        assertFailsWith<Exception> { restore(ByteArrayInputStream(badSettings)) }
        assertEquals("mine", context.prefs().getString("some_setting", null))
        assertEquals("mine", file("blacklists/en.txt").readText())
    }

    @Test
    fun interruptedRestoreIsRecovered() {
        val aside = asideDir(filesDir)
        file("writing/partners.json", aside).writeText("old partners")
        file("writing/cards.json", aside).writeText("old cards")
        file("writing/cards.json").writeText("newer cards")
        file("blacklists/en.txt", aside).writeText("old")
        file("blacklists/en.txt").writeText("newer")
        file("layouts/main/custom.a.txt", asideDir(protectedDir)).writeText("old layout")
        file("writing/cards.json", unpackedDir(filesDir)).writeText("half")
        recoverInterruptedRestore(context)
        assertEquals("old partners", file("writing/partners.json").readText())
        assertEquals("newer cards", file("writing/cards.json").readText())
        assertEquals("newer", file("blacklists/en.txt").readText())
        assertEquals("old layout", file("layouts/main/custom.a.txt", protectedDir).readText())
        // an older version of the user's texts is kept too
        assertTrue(File(filesDir, "writing").listFiles()!!.any { it.name.startsWith("cards.json.before-restore-") && it.readText() == "old cards" })
        nothingLeft()
    }
}
