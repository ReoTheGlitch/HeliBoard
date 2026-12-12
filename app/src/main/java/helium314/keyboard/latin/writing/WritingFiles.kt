// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.io.File
import java.io.FileOutputStream

/** safe saving of the files of the writing tools: the user's data is never lost to a crash or a file that can't be read */
internal object WritingFiles {
    /** writes to a temporary file first, so a crash while writing leaves the old file */
    fun write(target: File, text: String) {
        val temp = File(target.parentFile, "${target.name}.part")
        FileOutputStream(temp).use { out ->
            out.write(text.toByteArray())
            out.fd.sync()
        }
        if (!temp.renameTo(target)) { target.writeText(text); temp.delete() }
    }

    /**
     * Keeps a copy of a file that could not be read (completely), next to it as name.broken-…, before it is
     * replaced by the next save. The same content is only copied once.
     */
    fun keepBroken(file: File) {
        runCatching {
            val copy = File(file.parentFile, "${file.name}.broken-${file.readText().hashCode().toUInt()}")
            if (!copy.exists()) file.copyTo(copy)
        }
    }
}
