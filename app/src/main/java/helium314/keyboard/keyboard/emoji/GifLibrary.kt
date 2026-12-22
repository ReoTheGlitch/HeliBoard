// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.ConnectivityManager
import androidx.annotation.VisibleForTesting
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Every GIF, sticker, clip and meme the services returned: an index with the searches each was found for, and the
 * files, which [GifDownloader] fetches in the background. Kept in the app's files, nothing is removed automatically:
 * only [clear], when the user deletes the library in the settings. The saved and recent ones are in other folders and
 * are never touched by it.
 */
internal class GifLibrary private constructor(context: Context, val dbFile: File) :
    SQLiteOpenHelper(context, dbFile.path, null, VERSION) {

    /** the files are next to the index */
    val filesDir = File(dbFile.parentFile, "files")

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE items (provider TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, title TEXT NOT NULL DEFAULT '',
            preview_url TEXT NOT NULL, send_url TEXT NOT NULL, send_mime TEXT NOT NULL, alt_url TEXT, alt_mime TEXT, page_url TEXT,
            onsent_url TEXT, preview_file TEXT, send_file TEXT, tries INTEGER NOT NULL DEFAULT 0, added INTEGER NOT NULL,
            seen INTEGER NOT NULL, PRIMARY KEY (provider, kind, id))""")
        db.execSQL("CREATE INDEX items_seen ON items (seen)")
        db.execSQL("""CREATE TABLE queries (provider TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, query TEXT NOT NULL,
            PRIMARY KEY (provider, kind, id, query))""")
        // the answers of the services, see GifSource
        db.execSQL("CREATE TABLE responses (key TEXT PRIMARY KEY NOT NULL, body TEXT NOT NULL, has_more INTEGER NOT NULL, fetched INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE calls (provider TEXT NOT NULL, day TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY (provider, day))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { }

    /** adds what a service returned for [query] (empty for trending), the same one is only added once */
    fun add(provider: GifProvider, results: List<GifResult>, query: String) {
        if (results.isEmpty()) return
        val now = now()
        val q = normalize(query)
        val db = writableDatabase
        db.beginTransaction()
        try {
            results.forEach { r ->
                val values = ContentValues().apply {
                    put("title", r.title)
                    put("preview_url", r.previewUrl)
                    put("send_url", r.sendUrl)
                    put("send_mime", r.sendMimeType)
                    put("alt_url", r.altUrl)
                    put("alt_mime", r.altMimeType)
                    put("page_url", r.pageUrl)
                    put("onsent_url", r.onSentUrl)
                    put("seen", now)
                }
                val where = "provider = ? AND kind = ? AND id = ?"
                val args = arrayOf(provider.name, r.kind.name, r.id)
                // the urls can change, the files stay the same
                if (db.update("items", values, where, args) == 0) {
                    values.put("provider", provider.name)
                    values.put("kind", r.kind.name)
                    values.put("id", r.id)
                    values.put("added", now)
                    db.insertWithOnConflict("items", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                }
                if (q.isNotEmpty()) db.insertWithOnConflict("queries", null, ContentValues().apply {
                    put("provider", provider.name)
                    put("kind", r.kind.name)
                    put("id", r.id)
                    put("query", q)
                }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** the ones whose files are not all downloaded yet, newest first; ones that failed often are left */
    fun pending(limit: Int): List<Entry> = query(
        "(preview_file IS NULL OR send_file IS NULL) AND tries < $MAX_TRIES", emptyArray(), "tries ASC, seen DESC, rowid DESC", limit.toString())

    fun entry(provider: GifProvider, kind: GifKind, id: String): Entry? =
        query("provider = ? AND kind = ? AND id = ?", arrayOf(provider.name, kind.name, id), null, "1").firstOrNull()

    fun entries(provider: GifProvider, kind: GifKind, ids: List<String>): List<Entry> {
        if (ids.isEmpty()) return emptyList()
        val found = ids.chunked(500).flatMap { chunk ->
            query("provider = ? AND kind = ? AND id IN (${chunk.joinToString(",") { "?" }})",
                arrayOf(provider.name, kind.name) + chunk, null, null)
        }.associateBy { it.result.id }
        return ids.mapNotNull { found[it] }
    }

    /**
     * the ones of [provider] that were found for searches with all the words of [query], or have them in the title,
     * newest first; all when [query] is empty; only of [kind] when it is not null
     */
    fun search(provider: GifProvider, kind: GifKind?, query: String, onlyDownloaded: Boolean, limit: Int = 500, offset: Int = 0): List<Entry> {
        val where = StringBuilder("provider = ?")
        val args = mutableListOf(provider.name)
        if (kind != null) {
            where.append(" AND kind = ?")
            args.add(kind.name)
        }
        if (onlyDownloaded) where.append(" AND preview_file IS NOT NULL")
        normalize(query).split(' ').filter { it.isNotEmpty() }.forEach { word ->
            val like = "%" + word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            where.append(""" AND (lower(title) LIKE ? ESCAPE '\' OR EXISTS (SELECT 1 FROM queries q WHERE q.provider = items.provider
                AND q.kind = items.kind AND q.id = items.id AND q.query LIKE ? ESCAPE '\'))""")
            args.add(like)
            args.add(like)
        }
        return query(where.toString(), args.toTypedArray(), "seen DESC, rowid DESC", if (offset > 0) "$offset,$limit" else limit.toString())
    }

    fun queries(provider: GifProvider, kind: GifKind, id: String): List<String> = readableDatabase.query("queries", arrayOf("query"),
        "provider = ? AND kind = ? AND id = ?", arrayOf(provider.name, kind.name, id), null, null, "query").use { c ->
        List(c.count) { c.moveToNext(); c.getString(0) }
    }

    /** where the preview is kept; the same one always gets the same file */
    fun previewFile(provider: GifProvider, kind: GifKind, id: String, url: String) = file(provider, kind, id, "preview", url, null)

    /** where the file that is sent is kept */
    fun sendFile(provider: GifProvider, result: GifResult) =
        file(provider, result.kind, result.id, "send", result.sendUrl, result.sendMimeType)

    private fun file(provider: GifProvider, kind: GifKind, id: String, part: String, url: String, mimeType: String?): File {
        val extension = extension(url) ?: SavedGifs.extension(mimeType) ?: "gif"
        val name = id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80) + "-" + Integer.toHexString(id.hashCode()) + ".$part.$extension"
        return File(File(filesDir, provider.name.lowercase() + "/" + kind.name.lowercase()), name)
    }

    fun setFile(provider: GifProvider, kind: GifKind, id: String, preview: Boolean, file: File) {
        writableDatabase.update("items", ContentValues().apply { put(if (preview) "preview_file" else "send_file", file.path) },
            "provider = ? AND kind = ? AND id = ?", arrayOf(provider.name, kind.name, id))
    }

    fun failed(provider: GifProvider, kind: GifKind, id: String) {
        writableDatabase.execSQL("UPDATE items SET tries = tries + 1 WHERE provider = ? AND kind = ? AND id = ?",
            arrayOf(provider.name, kind.name, id))
    }

    class Stats(val items: Int, val files: Int, val bytes: Long)

    fun stats(): Stats {
        val items = readableDatabase.rawQuery("SELECT count(*) FROM items", null).use { it.moveToFirst(); it.getInt(0) }
        val files = filesDir.walkTopDown().filter { it.isFile }.toList()
        return Stats(items, files.size, files.sumOf { it.length() })
    }

    /** deletes everything of the library; only when the user asks for it */
    fun clear() {
        GifDownloader.stop()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("items", null, null)
            db.delete("queries", null, null)
            onClear(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        filesDir.deleteRecursively()
    }

    /** the saved answers go with the library, the counted calls stay */
    private fun onClear(db: SQLiteDatabase) {
        db.delete("responses", null, null)
    }

    class Response(val body: String, val hasMore: Boolean, val fetched: Long)

    fun response(key: String): Response? = readableDatabase.query("responses", arrayOf("body", "has_more", "fetched"), "key = ?",
        arrayOf(key), null, null, null).use { c -> if (c.moveToFirst()) Response(c.getString(0), c.getInt(1) != 0, c.getLong(2)) else null }

    fun putResponse(key: String, body: String, hasMore: Boolean) {
        writableDatabase.insertWithOnConflict("responses", null, ContentValues().apply {
            put("key", key)
            put("body", body)
            put("has_more", if (hasMore) 1 else 0)
            put("fetched", now())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** counts a request to the API of [provider], for the settings */
    fun countCall(provider: GifProvider) {
        // no upsert, older Android versions have an older SQLite
        val db = writableDatabase
        val args = arrayOf(provider.name, today())
        val updated = db.compileStatement("UPDATE calls SET count = count + 1 WHERE provider = ? AND day = ?").use {
            it.bindAllArgsAsStrings(args)
            it.executeUpdateDelete()
        }
        if (updated == 0) db.insert("calls", null, ContentValues().apply { put("provider", args[0]); put("day", args[1]); put("count", 1) })
    }

    /** the requests made today to each API */
    fun callsToday(): Map<GifProvider, Int> = readableDatabase.query("calls", arrayOf("provider", "count"), "day = ?", arrayOf(today()),
        null, null, null).use { c ->
        buildMap { while (c.moveToNext()) runCatching { GifProvider.valueOf(c.getString(0)) }.getOrNull()?.let { put(it, c.getInt(1)) } }
    }

    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(java.util.Date(now()))

    private fun query(where: String, args: Array<String>, order: String?, limit: String?): List<Entry> =
        readableDatabase.query("items", COLUMNS, where, args, null, null, order, limit).use { c ->
            val list = ArrayList<Entry>(c.count)
            while (c.moveToNext()) {
                val provider = runCatching { GifProvider.valueOf(c.getString(0)) }.getOrNull() ?: continue
                val kind = runCatching { GifKind.valueOf(c.getString(1)) }.getOrNull() ?: continue
                val result = GifResult(c.getString(2), c.getString(4), c.getString(5), c.getString(9), c.getString(10), kind,
                    c.getString(6), c.getString(7), c.getString(8), c.getString(3))
                list.add(Entry(provider, result, c.getString(11)?.let { File(it) }, c.getString(12)?.let { File(it) }, c.getLong(13)))
            }
            list
        }

    /** a GIF of the library, with its files if they are downloaded */
    class Entry(val provider: GifProvider, val result: GifResult, val previewFile: File?, val sendFile: File?, val added: Long)

    companion object {
        private const val TAG = "GifLibrary"
        private const val VERSION = 1
        /** a failed download is tried again in later runs (the ones that never failed first), it's only given up when it's surely gone */
        const val MAX_TRIES = 10
        private val COLUMNS = arrayOf("provider", "kind", "id", "title", "preview_url", "send_url", "send_mime", "alt_url",
            "alt_mime", "page_url", "onsent_url", "preview_file", "send_file", "added")
        private var instance: GifLibrary? = null

        /** the time, can be changed for tests */
        @VisibleForTesting
        var now: () -> Long = { System.currentTimeMillis() }

        @Synchronized
        fun get(context: Context): GifLibrary {
            val file = File(File(context.filesDir, "gif_library"), "index.db")
            instance?.let { if (it.dbFile == file) return it else it.close() }
            file.parentFile?.mkdirs()
            return GifLibrary(context.applicationContext ?: context, file).also { instance = it }
        }

        /** searches are found again whatever the case and spaces */
        fun normalize(query: String) = query.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

        fun extension(url: String): String? {
            val path = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            return path.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf { it in listOf("gif", "webp", "mp4", "png", "jpg", "jpeg") }
        }

        /** whether everything from searches is kept: the user setting, and never in incognito mode */
        fun enabled(context: Context): Boolean {
            if (!context.prefs().getBoolean(Settings.PREF_GIF_LIBRARY_SAVE, Defaults.PREF_GIF_LIBRARY_SAVE)) return false
            return runCatching { !Settings.getValues().mIncognitoModeEnabled }.getOrDefault(true)
        }

        internal fun log(message: String, e: Throwable? = null) = Log.w(TAG, message, e)
    }
}

/**
 * Downloads the files of the [GifLibrary] in the background: one at a time with a pause between, only what is not
 * there yet, and silently, a failed one is tried again later. What is left is continued the next time the GIF panel
 * opens, the index knows what is missing.
 */
internal object GifDownloader {
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "gif-library").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
        .asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var job: Job? = null

    /** the pause between two downloads */
    @VisibleForTesting
    var pause = 300L

    /** what failed since the app was started, tried after all others so it can't keep them from being loaded */
    private val failedBefore = java.util.Collections.synchronizedSet(HashSet<String>())

    val running get() = job?.isActive == true

    /** starts downloading what is missing, if it is not already running */
    @Synchronized
    fun start(context: Context) {
        if (running) return
        val app = context.applicationContext ?: context
        if (!GifLibrary.enabled(app) || !networkAllowed(app)) return
        job = scope.launch {
            try {
                run(app)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                GifLibrary.log("downloading the GIF library stopped", e)
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }

    /** downloads until nothing is missing, or until it is not allowed anymore */
    @VisibleForTesting
    suspend fun run(context: Context) {
        val library = GifLibrary.get(context)
        var failedInARow = 0
        val tried = HashSet<String>() // a failed one is tried again in the next run, not right away
        while (true) {
            val pending = library.pending(tried.size + failedBefore.size + 20).filter { key(it) !in tried }
            val batch = pending.filter { key(it) !in failedBefore }.ifEmpty { pending }
            if (batch.isEmpty()) return
            for (entry in batch) {
                if (!GifLibrary.enabled(context) || !networkAllowed(context)) return
                tried.add(key(entry))
                val ok = download(library, entry)
                if (ok) failedBefore.remove(key(entry)) else failedBefore.add(key(entry))
                failedInARow = if (ok) 0 else failedInARow + 1
                // probably no connection: stop, it's continued the next time
                if (failedInARow >= 5) return
                if (pause > 0) delay(pause)
            }
        }
    }

    private fun key(entry: GifLibrary.Entry) = entry.provider.name + entry.result.kind + entry.result.id

    /** the preview and the file to send, if they are not there yet */
    fun download(library: GifLibrary, entry: GifLibrary.Entry): Boolean {
        val r = entry.result
        return try {
            if (entry.previewFile?.takeIf { it.length() > 0 } == null) {
                val file = library.previewFile(entry.provider, r.kind, r.id, r.previewUrl)
                if (file.length() == 0L) writeAtomically(file, GifHttp.get(r.previewUrl))
                library.setFile(entry.provider, r.kind, r.id, true, file)
            }
            if (entry.sendFile?.takeIf { it.length() > 0 } == null) {
                val file = library.sendFile(entry.provider, r)
                if (file.length() == 0L) writeAtomically(file, GifHttp.get(r.sendUrl))
                library.setFile(entry.provider, r.kind, r.id, false, file)
            }
            true
        } catch (e: Exception) {
            // without a connection nothing is known about the file, it's tried again as often as needed
            if (e is GifHttpException || e is GifKeyException) library.failed(entry.provider, r.kind, r.id)
            false
        }
    }

    /** when connected; on Wi-Fi only if the user wants that, a network that is not metered counts as Wi-Fi */
    fun networkAllowed(context: Context): Boolean {
        val wifiOnly = context.prefs().getBoolean(Settings.PREF_GIF_LIBRARY_WIFI_ONLY, Defaults.PREF_GIF_LIBRARY_WIFI_ONLY)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return runCatching { cm.activeNetworkInfo?.isConnected == true && !(wifiOnly && cm.isActiveNetworkMetered) }.getOrDefault(false)
    }

    /** a file that is only partly written would be shown as broken, so it is written next to it and then renamed */
    fun writeAtomically(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File.createTempFile(file.name, ".part", file.parentFile) // the panel and the downloader can load the same one
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(file)) throw java.io.IOException("could not rename $temp")
        } finally {
            temp.delete() // a part of it, with a full storage
        }
    }
}
