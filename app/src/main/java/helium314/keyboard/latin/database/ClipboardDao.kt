// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.database

import android.content.ClipDescription
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.MimeTypeMap
import androidx.annotation.VisibleForTesting
import androidx.core.content.FileProvider
import androidx.core.database.getLongOrNull
import androidx.core.database.getStringOrNull
import androidx.core.database.sqlite.transaction
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.common.FileUtils
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ChecksumCalculator
import helium314.keyboard.latin.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.collections.joinToString

class ClipboardFolder(val id: Long, var name: String)

/** fails when there are more than [left] bytes */
private class LimitedInput(input: InputStream, private var left: Long) : FilterInputStream(input) {
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
        if (it > left) throw IOException("the file is too large")
        if (it > 0) left -= it
    }
}

/** Class providing cached access to the clipboard table */
// changes are synchronized, because files are added and clips are imported or restored on background threads
// the database is always changed first: with a full storage that throws, and the cache must not show what is not saved
class ClipboardDao private constructor(private val db: Database) {
    interface Listener {
        fun onClipInserted(position: Int)
        fun onClipsRemoved(position: Int, count: Int)
        fun onClipMoved(oldPosition: Int, newPosition: Int)
    }

    var listener: Listener? = null

    // we clean up old clips when a new clip is added, but not too frequently
    private var lastClearOldClips = 0L

    // folders are cached as well, they are few
    private val folders = readFolders().toMutableList()

    private fun readFolders() = buildList {
        db.readableDatabase.query(FOLDER_TABLE, arrayOf(COLUMN_ID, COLUMN_NAME), null, null, null, null, "$COLUMN_ID ASC").use {
            while (it.moveToNext()) add(ClipboardFolder(it.getLong(0), it.getString(1)))
        }
    }

    // cache is loaded at start and never dropped
    private val cache = readClips().toMutableList()

    /** what is in the database, after a transaction with changes to it failed */
    fun reload() = synchronized(this) {
        val savedFolders = readFolders()
        val savedClips = readClips()
        folders.clear()
        folders.addAll(savedFolders)
        cache.clear()
        cache.addAll(savedClips)
        Handler(Looper.getMainLooper()).post { listener?.onClipInserted(0) }
    }

    private fun readClips() = mutableListOf<ClipboardHistoryEntry>().apply {
        db.readableDatabase.query(
            TABLE,
            arrayOf(COLUMN_ID, COLUMN_TIMESTAMP, COLUMN_PINNED, SHORT_TEXT, COLUMN_FILE, COLUMN_MIME_TYPE, COLUMN_FOLDER_ID, LONG_TEXT_SIZE),
            null,
            null,
            null,
            null,
            "$COLUMN_PINNED, $COLUMN_TIMESTAMP DESC" // was only relevant in the initial approach of using a cursor instead of a cache
        ).use {
            while (it.moveToNext()) {
                add(ClipboardHistoryEntry(
                    it.getLong(0),
                    it.getLong(1),
                    it.getInt(2) != 0,
                    if (it.isNull(7)) it.getStringOrNull(3) else readLongText(db.readableDatabase, it.getLong(0), it.getInt(7)),
                    it.getStringOrNull(4),
                    it.getStringOrNull(5)?.split('§')?.filter { it.isNotEmpty() },
                    it.getLongOrNull(6),
                ))
            }
        }
        sort()
    }

    fun addClip(timestamp: Long, pinned: Boolean, text: String) = synchronized(this) {
        clearOldClips()
        // the text of a file is only its label
        val existingIndex = cache.indexOfFirst { it.filename == null && it.text == text }
        if (existingIndex >= 0 && cache[existingIndex].timeStamp == timestamp)
            return@synchronized // nothing to do
        if (existingIndex >= 0) {
            updateTimestampAt(existingIndex, timestamp)
            return@synchronized
        }
        insertNewEntry(timestamp, pinned, text, null, null, null)
    }

    /**
     * Adds a file. It can be large, so it is copied and its checksum is calculated in the background,
     * the clip is added on the main thread after that. Nothing is added if it has more than [maxSize] bytes.
     */
    fun addClipUri(timestamp: Long, pinned: Boolean, uri: Uri, description: ClipDescription, context: Context, maxSize: Long = Long.MAX_VALUE): Job =
        CoroutineScope(Dispatchers.IO).launch {
            val extension = if (description.mimeTypeCount == 0) ""
                else ".${MimeTypeMap.getSingleton().getExtensionFromMimeType(description.getMimeType(0))}"
            var tempFile: File? = null // several files can be copied at the same time
            try {
                tempFile = File.createTempFile("clip", null, context.cacheDir)
                context.contentResolver.openInputStream(uri)!!.use { FileUtils.copyStreamToNewFile(LimitedInput(it, maxSize), tempFile) }
                if (tempFile.length() == 0L) throw IOException("nothing was given")
                // we set the file name to the sha256 of the content to have virtually unique names and an easy way to find duplicates
                val fileName = ChecksumCalculator.checksum(tempFile)!! + extension
                withContext(Dispatchers.Main) { addFile(timestamp, pinned, tempFile, fileName, description) }
            } catch (e: Exception) {
                // e.g. no space left, or the app does not give access to the file any more
                Log.w(TAG, "could not add file to the clipboard history", e)
            } finally {
                tempFile?.delete()
            }
        }

    /** moves [tempFile] to the files of the history and adds a clip for it, or only updates the date if there is one already */
    @VisibleForTesting
    internal fun addFile(timestamp: Long, pinned: Boolean, tempFile: File, fileName: String, description: ClipDescription) = synchronized(this) {
        clearOldClips()
        val file = File(clipFilesDir, fileName)
        var isNew = false
        if (!file.exists()) {
            clipFilesDir.mkdirs()
            if (!tempFile.renameTo(file)) throw IOException("could not move the file")
            isNew = true
        }
        val existingIndex = cache.indexOfFirst { it.filename == fileName }
        if (existingIndex >= 0) {
            if (cache[existingIndex].timeStamp != timestamp)
                updateTimestampAt(existingIndex, timestamp)
            return@synchronized
        }
        // we could try getting a thumbnail using context.contentResolver.loadThumbnail(uri, Size(a, b), null)
        // but currently we don't cache them anyway, so no use for that
        try {
            insertNewEntry(timestamp, pinned, description.label?.toString(), fileName, description.getMimeTypes(), null)
        } catch (e: SQLiteException) {
            if (isNew) file.delete() // no clip shows it
            throw e
        }
    }

    /** only public for restoring backups */
    fun insertNewEntry(timestamp: Long, pinned: Boolean, text: String?, filename: String?, mimeTypes: List<String>?, context: Context?, folderId: Long? = null) = synchronized(this) {
        changed()
        val cv = ContentValues(6)
        cv.put(COLUMN_TIMESTAMP, timestamp)
        cv.put(COLUMN_PINNED, pinned)
        cv.put(COLUMN_TEXT, text)
        cv.put(COLUMN_FILE, filename)
        // § should be a safe separator, not allowed in mime types: https://datatracker.ietf.org/doc/html/rfc6838#section-4.2
        cv.put(COLUMN_MIME_TYPE, mimeTypes?.joinToString("§"))
        cv.put(COLUMN_FOLDER_ID, folderId)
        val rowId = db.writableDatabase.insertOrThrow(TABLE, null, cv)

        val entry = ClipboardHistoryEntry(rowId, timestamp, pinned, text, filename, mimeTypes, folderId)
        cache.add(entry)
        cache.sort()
        listener?.onClipInserted(cache.indexOf(entry))
    }

    private fun updateTimestampAt(index: Int, timestamp: Long) {
        changed()
        val entry = cache[index]
        val cv = ContentValues(1)
        cv.put(COLUMN_TIMESTAMP, timestamp)
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = ${entry.id}", null)
        entry.timeStamp = timestamp
        cache.sort()
        listener?.onClipMoved(index, cache.indexOf(entry))
    }

    fun isPinned(index: Int) = cache[index].isPinned

    fun getAt(index: Int) = cache[index]

    fun get(id: Long) = synchronized(this) { cache.firstOrNull { it.id == id } }

    fun getAll(): List<ClipboardHistoryEntry> = cache

    /** copy of the list, safe to use from a background thread */
    fun snapshot(): List<ClipboardHistoryEntry> = synchronized(this) { cache.toList() }

    fun count() = cache.size

    fun sort() = synchronized(this) { cache.sort() }

    /** pins or unpins the given clips, they keep their date. Only these rows are written. */
    fun setPinned(ids: Collection<Long>, pinned: Boolean) = synchronized(this) {
        changed()
        val idSet = ids.toHashSet()
        val entries = cache.filter { it.id in idSet && it.isPinned != pinned }
        if (entries.isEmpty()) return@synchronized
        val cv = ContentValues(1).apply { put(COLUMN_PINNED, pinned) }
        updateRows(entries, cv)
        entries.forEach { it.isPinned = pinned }
        cache.sort()
    }

    fun togglePinned(id: Long) = synchronized(this) {
        changed()
        val entry = cache.firstOrNull { it.id == id } ?: return@synchronized
        val cv = ContentValues(1)
        cv.put(COLUMN_PINNED, !entry.isPinned)
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = ${entry.id}", null)
        // the date is kept, it shows when the clip was copied
        entry.isPinned = !entry.isPinned
        if (listener != null) {
            val oldPos = cache.indexOf(entry)
            cache.sort()
            val newPos = cache.indexOf(entry)
            listener?.onClipMoved(oldPos, newPos)
        } else {
            cache.sort()
        }
    }

    // RecyclerView initiates this, so we don't call listener (or we'll get an IndexOutOfRangeException from RecyclerView)
    // pinned clips are not deleted this way
    fun deleteClipById(id: Long) = synchronized(this) {
        val entry = cache.firstOrNull { it.id == id } ?: return@synchronized
        if (entry.isPinned) return@synchronized
        delete(listOf(entry))
    }

    fun getFolders(): List<ClipboardFolder> = folders.toList()

    /** returns the created folder, or null if the name is empty or already used (names are compared ignoring case) */
    fun createFolder(name: String): ClipboardFolder? = synchronized(this) {
        changed()
        val cleanName = cleanFolderName(name) ?: return@synchronized null
        if (folders.any { it.name.equals(cleanName, ignoreCase = true) }) return@synchronized null
        val cv = ContentValues(1).apply { put(COLUMN_NAME, cleanName) }
        val id = db.writableDatabase.insertOrThrow(FOLDER_TABLE, null, cv)
        ClipboardFolder(id, cleanName).also { folders.add(it) }
    }

    /** returns false if the name is empty or already used by another folder */
    fun renameFolder(id: Long, name: String): Boolean = synchronized(this) {
        changed()
        val cleanName = cleanFolderName(name) ?: return@synchronized false
        val folder = folders.firstOrNull { it.id == id } ?: return@synchronized false
        if (folders.any { it.id != id && it.name.equals(cleanName, ignoreCase = true) }) return@synchronized false
        val cv = ContentValues(1).apply { put(COLUMN_NAME, cleanName) }
        db.writableDatabase.update(FOLDER_TABLE, cv, "$COLUMN_ID = $id", null)
        folder.name = cleanName
        true
    }

    /** only changes the clips given, folderId null means no folder */
    fun moveClipsToFolder(ids: Collection<Long>, folderId: Long?) = synchronized(this) {
        changed()
        if (folderId != null && folders.none { it.id == folderId }) return@synchronized
        val idSet = ids.toHashSet()
        val entries = cache.filter { it.id in idSet }
        if (entries.isEmpty()) return@synchronized
        val cv = ContentValues(1).apply { put(COLUMN_FOLDER_ID, folderId) }
        updateRows(entries, cv)
        entries.forEach { it.folderId = folderId }
    }

    // one transaction, so many rows are written at once
    private fun updateRows(entries: List<ClipboardHistoryEntry>, cv: ContentValues) {
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            entries.chunked(500).forEach { chunk ->
                database.update(TABLE, cv, "$COLUMN_ID IN (${chunk.joinToString(",") { it.id.toString() }})", null)
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    /** removes the folder, its clips are kept and are in no folder then */
    fun deleteFolder(id: Long): Boolean = synchronized(this) {
        changed()
        val folder = folders.firstOrNull { it.id == id } ?: return@synchronized false
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val cv = ContentValues(1).apply { putNull(COLUMN_FOLDER_ID) }
            database.update(TABLE, cv, "$COLUMN_FOLDER_ID = $id", null)
            database.delete(FOLDER_TABLE, "$COLUMN_ID = $id", null)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        cache.forEach { if (it.folderId == id) it.folderId = null }
        folders.remove(folder)
        true
    }

    /**
     * changes the text of a text clip, date, pin and folder are kept.
     * Returns false if the text is empty or another clip has this text already.
     */
    fun updateClipText(id: Long, text: String): Boolean = synchronized(this) {
        changed()
        val index = cache.indexOfFirst { it.id == id }
        if (index < 0 || text.isEmpty()) return@synchronized false
        val old = cache[index]
        if (old.filename != null) return@synchronized false
        if (old.text == text) return@synchronized true
        if (cache.any { it.id != id && it.filename == null && it.text == text }) return@synchronized false
        val cv = ContentValues(1).apply { put(COLUMN_TEXT, text) }
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = $id", null)
        // entries are not changed in place because the text of an entry is fixed, the list position stays the same
        cache[index] = ClipboardHistoryEntry(old.id, old.timeStamp, old.isPinned, text, null, null, old.folderId)
        if (Looper.myLooper() == Looper.getMainLooper()) listener?.onClipMoved(index, index)
        else Handler(Looper.getMainLooper()).post { listener?.onClipInserted(0) }
        true
    }

    /** what happened when an edited clip was saved, see [saveEditedClip] */
    enum class EditResult { SAVED, EXISTS, GONE, EMPTY }

    /**
     * Saves the text of an edited clip and puts it in the folder ([folderId] null for no folder).
     * With [asNew] a new clip is added and the edited clip is kept, otherwise its text is replaced.
     * If another clip has this text already, nothing is added and that clip is put in the folder ([EditResult.EXISTS]).
     */
    fun saveEditedClip(id: Long, text: String, folderId: Long?, asNew: Boolean): EditResult = synchronized(this) {
        if (text.isEmpty()) return@synchronized EditResult.EMPTY
        val folder = folderId?.takeIf { folderId -> folders.any { it.id == folderId } }
        val original = cache.firstOrNull { it.id == id }
        if (!asNew && (original == null || original.filename != null)) return@synchronized EditResult.GONE
        val sameText = cache.firstOrNull { it.filename == null && it.text == text && (asNew || it.id != id) }
        if (sameText != null) {
            // another clip stays in its folder if none was chosen, without folder it could be cleared
            if (folder != null || sameText.id == id) moveClipsToFolder(listOf(sameText.id), folder)
            if (asNew || sameText.id != id) return@synchronized EditResult.EXISTS
        }
        if (asNew) {
            insertNewEntry(System.currentTimeMillis(), false, text, null, null, null, folder)
        } else {
            if (!updateClipText(id, text)) return@synchronized EditResult.EXISTS
            moveClipsToFolder(listOf(id), folder)
            // the panel shows the new folder of the clip
            val index = cache.indexOfFirst { it.id == id }
            if (index >= 0 && Looper.myLooper() == Looper.getMainLooper()) listener?.onClipMoved(index, index)
        }
        EditResult.SAVED
    }

    /** returns the folder with this name (ignoring case), or creates it. Used when restoring or importing. */
    fun getOrCreateFolder(name: String): ClipboardFolder? = synchronized(this) {
        val cleanName = cleanFolderName(name) ?: return@synchronized null
        folders.firstOrNull { it.name.equals(cleanName, ignoreCase = true) } ?: createFolder(cleanName)
    }

    /**
     * Adds the folders and clips of an export to the history. Nothing is removed:
     * folders are matched by name, and a clip whose text is in the history already is not added again.
     * Such a clip is moved to the folder it has in the file, so an edited export can organize the history.
     * A clip without folder in the file stays where it is, and with [keepFolders] each clip that is in a folder now.
     */
    fun importClips(export: ClipboardExport, keepFolders: Boolean = false): ClipboardImportResult = synchronized(this) {
        changed()
        export.folders.forEach { getOrCreateFolder(it) }
        val byId = cache.associateBy { it.id }
        val byText = HashMap<String, ClipboardHistoryEntry>()
        cache.forEach { entry -> entry.text?.let { if (entry.filename == null && it !in byText) byText[it] = entry } }
        val added = mutableListOf<ClipboardHistoryEntry>()
        val oldFolders = folders.mapTo(HashSet()) { it.id }
        val moves = HashMap<Long, MutableList<Long>>() // folder id -> ids of the clips to move there
        var unchanged = 0
        val database = db.writableDatabase
        try { database.transaction {
            for (clip in export.clips) {
                if (clip.text.isEmpty()) continue
                val folderId = clip.folder?.let { getOrCreateFolder(it)?.id }
                val existing = clip.id?.let { byId[it] }?.takeIf { it.text == clip.text && it.filename == null } ?: byText[clip.text]
                if (existing != null) {
                    if (folderId != null && existing.folderId != folderId && !(keepFolders && existing.folderId != null)) moves.getOrPut(folderId) { mutableListOf() }.add(existing.id)
                    else unchanged++
                    continue
                }
                val cv = ContentValues(4)
                cv.put(COLUMN_TIMESTAMP, clip.timestamp)
                cv.put(COLUMN_PINNED, clip.pinned)
                cv.put(COLUMN_TEXT, clip.text)
                cv.put(COLUMN_FOLDER_ID, folderId)
                val rowId = database.insertOrThrow(TABLE, null, cv)
                val entry = ClipboardHistoryEntry(rowId, clip.timestamp, clip.pinned, clip.text, null, null, folderId)
                added.add(entry)
                byText[clip.text] = entry
            }
        } } catch (e: SQLiteException) {
            folders.retainAll { it.id in oldFolders } // the new ones are gone with the transaction
            throw e
        }
        if (added.isNotEmpty()) {
            cache.addAll(added)
            cache.sort()
        }
        moves.forEach { (folderId, ids) -> moveClipsToFolder(ids, folderId) }
        if (added.isNotEmpty() || moves.isNotEmpty()) {
            // the clipboard view reloads its list, on the main thread because import runs in the background
            Handler(Looper.getMainLooper()).post { listener?.onClipInserted(0) }
        }
        ClipboardImportResult(added.size, moves.values.sumOf { it.size }, unchanged)
    }

    /** a copy of the history is written to the automatic backup soon */
    private fun changed() {
        backupContext?.let { ClipboardAutoBackup.schedule(it) }
    }

    private fun cleanFolderName(name: String): String? =
        name.trim().replace(Regex("\\s+"), " ").take(MAX_FOLDER_NAME_LENGTH).trim().ifEmpty { null }

    private fun delete(entries: List<ClipboardHistoryEntry>) = synchronized(this) {
        changed()
        if (entries.isEmpty()) return@synchronized
        val ids = entries.mapTo(HashSet()) { it.id }
        db.writableDatabase.delete(TABLE, "$COLUMN_ID IN (${entries.joinToString(",") { it.id.toString() }})", null)
        cache.removeAll { it.id in ids }
        entries.forEach { if (it.filename != null) File(clipFilesDir, it.filename).delete() }
    }

    // pinned clips and clips in a folder are kept: the user sorted them to keep them
    private fun isClearable(entry: ClipboardHistoryEntry) = !entry.isPinned && entry.folderId == null

    /** the number of clips that [clearNonPinned] would remove */
    fun clearableCount(): Int = synchronized(this) { cache.count { isClearable(it) } }

    fun clearOldClips(now: Boolean = false) = synchronized(this) {
        if (listener != null)
            return@synchronized // never clear when clipboard is visible
        if (!now && lastClearOldClips > SystemClock.elapsedRealtime() - 5 * 1000)
            return@synchronized

        lastClearOldClips = SystemClock.elapsedRealtime()
        val retentionTime = Settings.getValues()?.mClipboardHistoryRetentionTime ?: 121L
        if (retentionTime > 120) return@synchronized
        val minTime = System.currentTimeMillis() - retentionTime * 60 * 1000L
        val toRemove = cache.filter { it.timeStamp < minTime && isClearable(it) }
        delete(toRemove)
    }

    /** removes all clips that are not pinned and in no folder */
    fun clearNonPinned() = synchronized(this) {
        val indicesToRemove = mutableListOf<Int>()
        cache.forEachIndexed { idx, clip ->
            if (isClearable(clip))
                indicesToRemove.add(idx)
        }
        if (indicesToRemove.isEmpty())
            return@synchronized // nothing to remove
        delete(cache.filter { isClearable(it) })
        listener?.onClipsRemoved(indicesToRemove[0], indicesToRemove.size)
    }

    companion object {
        private const val TAG = "ClipboardDao"
        private const val TABLE = "CLIPBOARD"
        // it's possible timestamp is not unique, so we use a separate ID
        // ID is generated and returned on insert, see https://sqlite.org/rowidtable.html
        private const val COLUMN_ID = "ID"
        private const val COLUMN_TIMESTAMP = "TIMESTAMP"
        private const val COLUMN_PINNED = "PINNED"
        private const val COLUMN_TEXT = "TEXT" // we could enforce unique text, but that's only necessary if we can drop the cache (later)
        private const val COLUMN_FILE = "FILE" // path relative to files dir
        private const val COLUMN_MIME_TYPE = "MIME_TYPE" // for files, actually a list of mime types according to clipboard description
        private const val COLUMN_FOLDER_ID = "FOLDER_ID" // null if not in a folder
        private const val FOLDER_TABLE = "FOLDER"
        private const val COLUMN_NAME = "NAME"
        const val MAX_FOLDER_NAME_LENGTH = 40

        // Android reads at most 2 MB of a row at once, and fails with more: a longer text (in bytes) is read in parts
        private const val TEXT_PART = 500_000
        const val SHORT_TEXT = "CASE WHEN length(CAST($COLUMN_TEXT AS BLOB)) <= $TEXT_PART THEN $COLUMN_TEXT END"
        const val LONG_TEXT_SIZE = "CASE WHEN length(CAST($COLUMN_TEXT AS BLOB)) > $TEXT_PART THEN length(CAST($COLUMN_TEXT AS BLOB)) END"

        /** the text of the clip [id] that has [size] bytes, see [LONG_TEXT_SIZE] */
        fun readLongText(db: SQLiteDatabase, id: Long, size: Int): String {
            val bytes = ByteArrayOutputStream(size)
            for (start in 1..size step TEXT_PART) {
                db.rawQuery("SELECT substr(CAST($COLUMN_TEXT AS BLOB), $start, $TEXT_PART) FROM $TABLE WHERE $COLUMN_ID = $id", null)
                    .use { if (it.moveToFirst()) bytes.write(it.getBlob(0)) }
            }
            return bytes.toByteArray().decodeToString()
        }

        const val CREATE_TABLE = """
            CREATE TABLE $TABLE (
                $COLUMN_ID INTEGER PRIMARY KEY,
                $COLUMN_TIMESTAMP INTEGER NOT NULL,
                $COLUMN_PINNED TINYINT NOT NULL,
                $COLUMN_TEXT TEXT
            )
        """

        const val ADD_FILE_COLUMN = "ALTER TABLE $TABLE ADD COLUMN $COLUMN_FILE TEXT"
        const val ADD_MIME_TYPE_COLUMN = "ALTER TABLE $TABLE ADD COLUMN $COLUMN_MIME_TYPE TEXT"
        const val CREATE_FOLDER_TABLE = "CREATE TABLE $FOLDER_TABLE ($COLUMN_ID INTEGER PRIMARY KEY, $COLUMN_NAME TEXT NOT NULL)"
        const val ADD_FOLDER_ID_COLUMN = "ALTER TABLE $TABLE ADD COLUMN $COLUMN_FOLDER_ID INTEGER"

        private var instance: ClipboardDao? = null
        private var backupContext: Context? = null
        lateinit var clipFilesDir: File
            private set

        /** Returns the instance or creates a new one. Returns null if instance can't be created (e.g. no access to db due to device being locked) */
        // the keyboard and the import of the settings can ask at the same time, there must be only one cache
        @Synchronized
        fun getInstance(context: Context): ClipboardDao? {
            if (instance == null)
                try {
                    instance = ClipboardDao(Database.getInstance(context))
                    clipFilesDir = File(context.filesDir, "clipboard")
                    clipFilesDir.mkdirs()
                    backupContext = context.applicationContext
                    // also clips from before the automatic backup existed are saved
                    ClipboardAutoBackup.schedule(context)
                } catch (e: Throwable) {
                    Log.e(TAG, "can't create ClipboardDao", e)
                }
            return instance
        }

        private fun ClipDescription.getMimeTypes(): List<String> {
            val types = mutableListOf<String>()
            for (i in 0..<mimeTypeCount) {
                types.add(getMimeType(i))
            }
            if (types.isEmpty())
                types.add("*/*")
            return types
        }
    }
}

class ClipboardContentProvider : FileProvider()
