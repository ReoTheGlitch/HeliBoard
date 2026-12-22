// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** safe saving of the files of the writing tools: the user's data is never lost to a crash or a file that can't be read */
internal object WritingFiles {
    /** how often each file was written by [write], a change makes the [FileCache]s read it again */
    private val writeCounts = ConcurrentHashMap<String, Int>()
    private val allWrites = AtomicInteger()

    /** changes with every [write] of any file */
    val writes get() = allWrites.get()

    fun writeCount(file: File) = writeCounts[file.path] ?: 0

    /** writes to a temporary file first, so a crash while writing leaves the old file */
    fun write(target: File, text: String) {
        try {
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "${target.name}.part")
            FileOutputStream(temp).use { out ->
                out.write(text.toByteArray())
                out.fd.sync()
            }
            if (!temp.renameTo(target)) { target.writeText(text); temp.delete() }
        } finally {
            // not merge, Android has it since 7
            synchronized(writeCounts) { writeCounts[target.path] = writeCount(target) + 1 }
            allWrites.incrementAndGet()
        }
    }

    /** [write] for what the user does: when it's not possible, e.g. without space, it says so and the old file stays, see [saved] */
    fun save(context: Context, target: File, text: String) {
        try {
            write(target, text)
        } catch (e: IOException) {
            Log.w("WritingFiles", "could not write ${target.name}", e)
            failures.incrementAndGet()
            if (!failedNow()) { // several files can be written at once
                val app = context.applicationContext
                val show = { Toast.makeText(app, R.string.writing_not_saved, Toast.LENGTH_LONG).show() }
                if (Looper.myLooper() == Looper.getMainLooper()) show() else Handler(Looper.getMainLooper()).post(show)
            }
            failedAt = SystemClock.elapsedRealtime()
        }
    }
    private val failures = AtomicInteger()
    @Volatile private var failedAt: Long? = null
    private const val MESSAGE_MILLIS = 1000

    /** whether all that [action] did with [save] is in the files; if not, an editor stays open */
    inline fun saved(action: () -> Unit): Boolean {
        val before = failureCount()
        action()
        return failureCount() == before
    }
    fun failureCount() = failures.get()

    /** the message of [save] was shown just now, one that says that something was done would be wrong */
    fun failedNow() = failedAt?.let { SystemClock.elapsedRealtime() - it in 0..MESSAGE_MILLIS } == true

    /**
     * Keeps a copy of a file that could not be read (completely), next to it as name.broken-…, before it is
     * replaced by the next save. The same content is only copied once.
     */
    fun keepBroken(file: File) = keepCopy(file, "broken")

    fun copyName(name: String, text: String, reason: String) = "$name.$reason-${text.hashCode().toUInt()}"

    /** a copy of [file] next to it as name.[reason]-… */
    fun keepCopy(file: File, reason: String) {
        runCatching {
            val copy = File(file.parentFile, copyName(file.name, file.readText(), reason))
            if (!copy.exists()) file.copyTo(copy)
        }
    }
}

/**
 * What was read from a file, kept until the file changes: its time or size (e.g. a restored backup), or a
 * [WritingFiles.write]. The value must not be changed by the users of the cache.
 */
internal class FileCache<T> {
    private var path: String? = null
    private var modified = 0L
    private var length = 0L
    private var writeCount = 0
    private var value: T? = null
    private var hasValue = false

    @Synchronized
    fun get(file: File, read: () -> T): T {
        // looked at before reading, so a change while reading is noticed next time
        val newModified = file.lastModified()
        val newLength = file.length()
        val newWriteCount = WritingFiles.writeCount(file)
        @Suppress("UNCHECKED_CAST")
        if (hasValue && file.path == path && newModified == modified && newLength == length && newWriteCount == writeCount)
            return value as T
        val read = read()
        path = file.path
        modified = newModified
        length = newLength
        writeCount = newWriteCount
        value = read
        hasValue = true
        return read
    }
}
