// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * A whisper model of whisper.cpp (MIT), from https://huggingface.co/ggerganov/whisper.cpp.
 * All are multilingual, so English and Arabic both work. [size] in bytes, [sha256] of the file.
 */
enum class VoiceModel(override val fileName: String, override val size: Long, override val sha256: String) : VoiceModelFile {
    TINY("ggml-tiny.bin", 77_691_713, "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21"),
    BASE_Q5("ggml-base-q5_1.bin", 59_707_625, "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"),
    BASE("ggml-base.bin", 147_951_465, "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe"),
    SMALL_Q5("ggml-small-q5_1.bin", 190_085_487, "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"),
    SMALL("ggml-small.bin", 487_601_967, "1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b"),
    TURBO_Q5("ggml-large-v3-turbo-q5_0.bin", 574_041_195, "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2");

    override val url get() = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$fileName"

    companion object {
        /** good enough for Arabic and still quick on a phone */
        val DEFAULT = SMALL_Q5

        fun fromName(name: String?) = entries.firstOrNull { it.name == name }

        /** e.g. 190 MB */
        fun formatSize(bytes: Long): String =
            if (bytes >= 1_000_000_000) String.format(Locale.US, "%.1f GB", bytes / 1e9)
            else "${(bytes + 500_000) / 1_000_000} MB"
    }
}

/** a file to download, checked with its size and SHA-256 */
interface VoiceModelFile {
    val fileName: String
    val size: Long
    val sha256: String
    val url: String
}

/** a response of the model server; [length] is what is left to read, -1 when unknown */
class VoiceHttpResponse(val code: Int, val length: Long, val body: InputStream, val close: () -> Unit = { body.close() })

fun interface VoiceHttp {
    /** GET [url], from byte [offset] on when > 0 */
    fun get(url: String, offset: Long): VoiceHttpResponse
}

/** downloads with HttpURLConnection, following the redirect of Hugging Face to its file server */
object UrlVoiceHttp : VoiceHttp {
    override fun get(url: String, offset: Long): VoiceHttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = true
        if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else (connection.errorStream ?: java.io.ByteArrayInputStream(ByteArray(0)))
        return VoiceHttpResponse(code, connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1, stream) { runCatching { stream.close() }; connection.disconnect() }
    }
}

class VoiceDownloadCancelled : IOException("cancelled")

/**
 * The downloaded models, in their own folder. Models are only ever deleted by [delete], which only the user triggers;
 * a download in progress is a .part file next to them, kept for resuming until it is complete and checked.
 */
class VoiceModelStore(val dir: File, private val http: VoiceHttp = UrlVoiceHttp) {
    fun file(model: VoiceModelFile) = File(dir, model.fileName)
    private fun partFile(model: VoiceModelFile) = File(dir, model.fileName + ".part")

    fun isInstalled(model: VoiceModelFile) = file(model).let { it.isFile && it.length() == model.size }

    fun installed(models: List<VoiceModel> = VoiceModel.entries) = models.filter { isInstalled(it) }

    /** bytes of an unfinished download */
    fun partialSize(model: VoiceModelFile) = partFile(model).takeIf { it.isFile }?.length() ?: 0L

    /**
     * Downloads [model], continuing an unfinished download. [onProgress] gets bytes done and total.
     * Throws when it fails or [isCancelled]; the part stays for the next try unless its checksum is wrong.
     */
    fun download(model: VoiceModelFile, onProgress: (Long, Long) -> Unit = { _, _ -> }, isCancelled: () -> Boolean = { false }): File {
        val target = file(model)
        if (isInstalled(model)) return target
        dir.mkdirs()
        val part = partFile(model)
        var offset = part.takeIf { it.isFile }?.length() ?: 0L
        if (offset > model.size) { part.delete(); offset = 0 }
        if (offset < model.size) {
            val response = http.get(model.url, offset)
            try {
                when (response.code) {
                    206 -> {}
                    200 -> offset = 0 // the server sends the whole file
                    416 -> {} // nothing left: the part is complete
                    else -> throw IOException("HTTP ${response.code}")
                }
                if (response.code != 416) RandomAccessFile(part, "rw").use { out ->
                    out.setLength(offset)
                    out.seek(offset)
                    val buffer = ByteArray(64 * 1024)
                    var done = offset
                    onProgress(done, model.size)
                    while (true) {
                        if (isCancelled()) throw VoiceDownloadCancelled()
                        val read = response.body.read(buffer)
                        if (read < 0) break
                        if (done + read > model.size) throw IOException("larger than expected")
                        out.write(buffer, 0, read)
                        done += read
                        onProgress(done, model.size)
                    }
                }
            } finally {
                response.close()
            }
        }
        if (part.length() != model.size) throw IOException("incomplete: ${part.length()} of ${model.size}")
        if (sha256(part) != model.sha256) {
            part.delete() // a broken download, not a model
            throw IOException("checksum mismatch")
        }
        if (!part.renameTo(target)) throw IOException("can't rename")
        return target
    }

    /** removes the model and an unfinished download of it; only when the user asks */
    fun delete(model: VoiceModelFile): Boolean {
        partFile(model).delete()
        val file = file(model)
        return !file.exists() || file.delete()
    }

    companion object {
        /** not in the backup, the models are large and can be downloaded again */
        fun forContext(context: Context) = VoiceModelStore(File(context.noBackupFilesDir, "whisper"))

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
