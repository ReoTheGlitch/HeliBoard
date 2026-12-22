// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.content.Context
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.writing.Cards
import helium314.keyboard.latin.writing.Drafts
import helium314.keyboard.latin.writing.Partners
import helium314.keyboard.latin.writing.WritingFiles
import java.io.File
import java.io.IOException

// The files side of restoring a backup. The backup is unpacked next to the files folder, which stays in use meanwhile,
// and only then put into place. That is only renaming, so it takes a moment.

/** only one backup, restore or recovery at a time */
internal val restoreLock = Any()

/** where the backup is unpacked */
internal fun unpackedDir(filesDir: File) = File(filesDir.absolutePath + "_restored")

/** where the files are that the backup replaces, until the restore is done */
internal fun asideDir(filesDir: File) = File(filesDir.absolutePath + "2")

private const val WRITING_DIR = "writing"

/** puts the files of [unpacked] into [filesDir], the ones they replace go to [aside], so it can be undone */
internal class RestoredFiles(private val unpacked: File, private val filesDir: File, private val aside: File) {
    private val placed = mutableListOf<String>()
    private val replaced = mutableListOf<String>()

    /** the path of a file in [unpacked] is in the backup */
    fun has(path: String) = File(unpacked, path).isFile

    /** only the paths for which [which] is true */
    fun place(which: (String) -> Boolean = { true }) {
        unpacked.walk().filter { it.isFile }.toList().forEach {
            val path = it.relativeTo(unpacked).path
            if (!which(path)) return@forEach
            val target = File(filesDir, path)
            if (target.exists()) {
                move(target, File(aside, path))
                replaced.add(path)
            }
            move(it, target)
            placed.add(path)
        }
    }

    fun undo() {
        placed.forEach { File(filesDir, it).delete() }
        replaced.forEach { move(File(aside, it), File(filesDir, it)) }
    }

    private fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (from.renameTo(to)) return
        from.copyTo(to, overwrite = true)
        from.delete()
    }
}

internal fun isWritingFile(path: String) = path.startsWith(WRITING_DIR + File.separator)

/** what the user changes in the writing tools while a backup is unpacked is not lost, created when the restore starts */
internal class WritingChanges(private val context: Context) {
    private val start = System.currentTimeMillis()
    private val dir = File(context.filesDir, WRITING_DIR)
    private val counts = files().associate { it.name to WritingFiles.writeCount(it) }

    private fun files() = dir.listFiles()?.filter { it.isFile }.orEmpty()

    /**
     * Puts the writing files of the backup into place. Changed cards and partners are added to the restored ones, of
     * the other changed files a copy stays next to them. On the main thread, where they are changed.
     */
    fun place(restored: RestoredFiles) = synchronized(Drafts.lock) {
        val cards = Cards.load(context).filter { it.updated >= start }
        val partners = Partners.load(context).filter { it.updated >= start }
        files().filter { restored.has(WRITING_DIR + File.separator + it.name) && WritingFiles.writeCount(it) != (counts[it.name] ?: 0) }
            .forEach { WritingFiles.keepCopy(it, "before-restore") }
        restored.place(::isWritingFile)
        val saved = WritingFiles.saved {
            cards.forEach { Cards.save(context, it) }
            partners.forEach { Partners.save(context, it) }
        }
        if (!saved) throw IOException("no space") // everything is put back then
    }
}

/**
 * After a restore that was interrupted, e.g. by an empty battery: brings back the files that were set aside. For the
 * start of the app, before anything reads the folders; without such a restore it only looks for the folders.
 */
fun recoverInterruptedRestore(context: Context) = synchronized(restoreLock) {
    // before the first unlock only the protected folder is there, the app starts again after it
    listOf(context.filesDir, DeviceProtectedUtils.getFilesDir(context)).forEach { dir ->
        if (dir == null) return@forEach
        try {
            recoverFiles(asideDir(dir), dir)
            unpackedDir(dir).let { if (it.exists()) it.deleteRecursively() }
        } catch (e: Exception) {
            Log.w("RestoreFiles", "could not recover ${dir.name}, trying again at the next start", e)
        }
    }
}

/** the files that are in [filesDir] now are newer and stay */
internal fun recoverFiles(aside: File, filesDir: File) {
    if (!aside.exists()) return
    moveMissingFiles(aside, filesDir)
    // the user's own texts are never deleted, also not an older version
    File(aside, WRITING_DIR).listFiles()?.filter { it.isFile }?.forEach { old ->
        val text = old.readText()
        val now = File(File(filesDir, WRITING_DIR), old.name)
        if (now.readText() == text) return@forEach
        val copy = File(now.parentFile, WritingFiles.copyName(old.name, text, "before-restore"))
        if (!copy.exists() && !old.renameTo(copy)) old.copyTo(copy)
    }
    aside.deleteRecursively()
}

/**
 * Moves the files of [from] that are not in [to]. The files are on the same storage, so this is fast and needs no space.
 * What was moved is added to [moved] (from, to), so it can be moved back.
 */
internal fun moveMissingFiles(from: File, to: File, moved: MutableList<Pair<File, File>> = mutableListOf()) {
    from.walk().filter { it.isFile }.toList().forEach {
        val target = File(to, it.relativeTo(from).path)
        if (target.exists()) return@forEach
        target.parentFile?.mkdirs()
        if (it.renameTo(target)) moved.add(it to target)
        else it.copyTo(target)
    }
}
