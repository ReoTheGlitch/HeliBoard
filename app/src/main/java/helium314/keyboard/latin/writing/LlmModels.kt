// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import androidx.core.content.edit
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** a model for the AI writing, downloaded from [url] when the user wants it; [ramMb] is about what it needs to run */
data class LlmModel(
    val id: String,
    val name: String,
    val url: String,
    val file: String,
    val size: Long,
    val sha256: String,
    val ramMb: Int,
    val licence: String,
    /** whether its refusals were taken out (abliterated) */
    val uncensored: Boolean,
)

/** the models that can be downloaded (only with open licences), and the ones that are */
object LlmModels {
    const val PREF_ENABLED = "writing_ai"
    const val PREF_MODEL = "writing_ai_model"
    const val PREF_MAX_TOKENS = "writing_ai_max_tokens"
    const val DEFAULT_MAX_TOKENS = 160

    private const val HF = "https://huggingface.co"
    val ALL = listOf(
        LlmModel("qwen2.5-0.5b-abliterated", "Qwen2.5 0.5B Instruct, uncensored (fast)",
            "$HF/mradermacher/Qwen2.5-0.5B-Instruct-abliterated-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-abliterated.Q4_K_M.gguf",
            "qwen2.5-0.5b-instruct-abliterated-q4_k_m.gguf", 397_808_512,
            "eddb18fbeee320a9eca35cefc88efdb938d9ebe106922f3d91e261f3cbc1c9f6", 700, "Apache-2.0", true),
        LlmModel("qwen2.5-1.5b", "Qwen2.5 1.5B Instruct (recommended)",
            "$HF/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            "qwen2.5-1.5b-instruct-q4_k_m.gguf", 1_117_320_736,
            "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e", 1500, "Apache-2.0", false),
        LlmModel("qwen2.5-1.5b-abliterated", "Qwen2.5 1.5B Instruct, uncensored",
            "$HF/mradermacher/Qwen2.5-1.5B-Instruct-abliterated-GGUF/resolve/main/Qwen2.5-1.5B-Instruct-abliterated.Q4_K_M.gguf",
            "qwen2.5-1.5b-instruct-abliterated-q4_k_m.gguf", 986_049_088,
            "59aa9f44bde5349dbe292d7024d197db605f422b8baf65f3246a59abbde4e8e9", 1400, "Apache-2.0", true),
        LlmModel("qwen3-4b-2507", "Qwen3 4B Instruct 2507 (best, slow)",
            "$HF/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/main/Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
            "qwen3-4b-instruct-2507-q4_k_m.gguf", 2_497_281_120,
            "3605803b982cb64aead44f6c1b2ae36e3acdb41d8e46c8a94c6533bc4c67e597", 3200, "Apache-2.0", false),
    )

    /** not in the app's backup (which takes the files folder), the files are big and can be downloaded again */
    fun dir(context: Context) = File(context.noBackupFilesDir, "llm")

    fun file(dir: File, model: LlmModel) = File(dir, model.file)
    fun partFile(dir: File, model: LlmModel) = File(dir, model.file + ".part")

    fun isDownloaded(dir: File, model: LlmModel) = file(dir, model).length() == model.size

    fun downloaded(dir: File) = ALL.filter { isDownloaded(dir, it) }

    /** only by the user: the model and a part of it that was downloaded */
    fun delete(dir: File, model: LlmModel) {
        file(dir, model).delete()
        partFile(dir, model).delete()
    }

    /** the chosen model if it is there, else the first one that is */
    fun selected(context: Context, dir: File = dir(context)): LlmModel? {
        val id = context.prefs().getString(PREF_MODEL, null)
        return ALL.firstOrNull { it.id == id && isDownloaded(dir, it) } ?: downloaded(dir).firstOrNull()
    }

    fun select(context: Context, model: LlmModel) = context.prefs().edit { putString(PREF_MODEL, model.id) }

    fun enabled(context: Context) = context.prefs().getBoolean(PREF_ENABLED, false)

    /** whether [model] needs so much of the phone's memory that Android may stop the keyboard */
    fun needsMuchMemory(context: Context, model: LlmModel): Boolean {
        val info = android.app.ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.getMemoryInfo(info) ?: return false
        return info.totalMem > 0 && model.ramMb * 1_000_000L > info.totalMem * 45 / 100
    }

    /** bytes that are missing to download the rest of [model], 0 if there is enough room */
    fun missingSpace(dir: File, model: LlmModel): Long {
        val existing = generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() } ?: return 0
        return maxOf(0, model.size - partFile(dir, model).length() + 100_000_000L - existing.usableSpace)
    }

    fun maxTokens(context: Context) = context.prefs().getInt(PREF_MAX_TOKENS, DEFAULT_MAX_TOKENS)
}

/** the answer to a request of [HttpFetcher] */
class HttpReply(val code: Int, val length: Long, val body: InputStream) : Closeable {
    override fun close() = body.close()
}

/** gets [url] from byte [from] on (a range request when it is above 0) */
fun interface HttpFetcher {
    fun open(url: String, from: Long): HttpReply
}

object UrlFetcher : HttpFetcher {
    override fun open(url: String, from: Long): HttpReply {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        val code = connection.responseCode
        val body = if (code in 200..299) connection.inputStream else (connection.errorStream ?: java.io.ByteArrayInputStream(ByteArray(0)))
        return HttpReply(code, connection.contentLength.toLong(), body)
    }
}

/** downloads a model into a .part file, goes on where it stopped, and checks it before it is used */
class LlmDownloader(private val fetcher: HttpFetcher) {
    enum class Result { DONE, CANCELLED, FAILED, BAD_FILE }

    fun download(model: LlmModel, dir: File, onProgress: (done: Long, total: Long) -> Unit, isCancelled: () -> Boolean): Result {
        dir.mkdirs()
        if (LlmModels.isDownloaded(dir, model)) return Result.DONE
        val part = LlmModels.partFile(dir, model)
        if (part.length() > model.size) part.delete()
        var from = part.length()
        try {
            if (from < model.size) fetcher.open(model.url, from).use { reply ->
                when {
                    reply.code == 206 && from > 0 -> Unit
                    reply.code == 200 -> from = 0 // the server sends all of it
                    // the part does not fit to the file there, start again; the body is only an error page
                    reply.code == 416 && from > 0 -> {
                        part.delete()
                        return Result.FAILED
                    }
                    else -> {
                        Log.w(TAG, "download of ${model.id}: HTTP ${reply.code}")
                        return Result.FAILED
                    }
                }
                java.io.FileOutputStream(part, from > 0).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = from
                    var lastReport = 0L
                    onProgress(done, model.size)
                    while (true) {
                        if (isCancelled()) return Result.CANCELLED
                        val n = reply.body.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done > model.size) break
                        if (done - lastReport > 512 * 1024) {
                            lastReport = done
                            onProgress(done, model.size)
                        }
                    }
                    onProgress(done, model.size)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "download of ${model.id} stopped", e)
            return if (isCancelled()) Result.CANCELLED else Result.FAILED
        }
        if (part.length() < model.size) return if (isCancelled()) Result.CANCELLED else Result.FAILED
        if (part.length() != model.size || sha256(part) != model.sha256) {
            part.delete()
            return Result.BAD_FILE
        }
        return if (part.renameTo(LlmModels.file(dir, model))) Result.DONE else Result.FAILED
    }

    companion object {
        private const val TAG = "LlmDownloader"

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/** the downloads running in the app, for the settings to show; they go on when the settings are left */
object LlmDownloads {
    /** a running download, or the result of the last one */
    data class State(val done: Long, val total: Long, val result: LlmDownloader.Result? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** the last job of each model; a cancelled one may still wait for the server for some seconds */
    private val jobs = HashMap<String, Job>()
    /** held while a model is downloaded, two downloads must not write to the same file */
    private val writing = HashMap<String, Mutex>()
    private val _states = MutableStateFlow<Map<String, State>>(emptyMap())
    val states: StateFlow<Map<String, State>> = _states
    var fetcher: HttpFetcher = UrlFetcher

    fun isRunning(model: LlmModel) = synchronized(jobs) { jobs[model.id]?.isActive == true }

    fun start(context: Context, model: LlmModel) = synchronized(jobs) {
        if (jobs[model.id]?.isActive == true) return
        val dir = LlmModels.dir(context.applicationContext)
        val app = context.applicationContext
        val part = LlmModels.partFile(dir, model).length()
        _states.update { it + (model.id to State(part, model.size)) }
        val mutex = writing.getOrPut(model.id) { Mutex() }
        jobs[model.id] = scope.launch {
            val result = mutex.withLock {
                LlmDownloader(fetcher).download(model, dir, { done, total ->
                    if (isActive) _states.update { it + (model.id to State(done, total)) }
                }, { !isActive })
            }
            if (!isActive) return@launch // the state is from cancel, or of the next download
            _states.update { it + (model.id to State(model.size, model.size, result)) }
            // the first model is the one used
            if (result == LlmDownloader.Result.DONE && LlmModels.selected(app, dir) == model) LlmModels.select(app, model)
        }
    }

    fun cancel(model: LlmModel) = synchronized(jobs) {
        val job = jobs[model.id]?.takeIf { it.isActive } ?: return
        job.cancel()
        _states.update { it + (model.id to State(it[model.id]?.done ?: 0, model.size, LlmDownloader.Result.CANCELLED)) }
    }

    fun forget(model: LlmModel) = _states.update { it - model.id }
}
