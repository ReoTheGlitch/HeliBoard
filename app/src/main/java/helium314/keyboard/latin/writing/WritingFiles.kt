// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.io.File
import java.io.FileOutputStream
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
