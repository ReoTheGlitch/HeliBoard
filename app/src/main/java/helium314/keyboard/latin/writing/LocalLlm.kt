// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.os.Build
import helium314.keyboard.latin.utils.Log
import java.io.File

/** the native local language model (llama.cpp), see llm-android/ */
internal object LocalLlm {
    private const val TAG = "LocalLlm"
    @Volatile private var loaded: Boolean? = null

    /** gets the text as it is written, in whole UTF-8 characters; false stops the writing */
    fun interface TokenListener {
        fun onText(bytes: ByteArray): Boolean
    }

    /** false where the library is not in the app, or would crash on this processor */
    fun load(): Boolean = loaded ?: synchronized(this) {
        loaded ?: (canRunHere == true && runCatching { System.loadLibrary("winter_llm") }
            .onFailure { Log.w(TAG, "local model not available", it) }.isSuccess).also { loaded = it }
    }

    /** true only when this phone surely can't run the models, so they are not offered */
    val isUnsupported get() = loaded != true && (canRunHere == false || Build.VERSION.SDK_INT < Build.VERSION_CODES.N)

    private val canRunHere by lazy { canRun(runCatching { File("/proc/cpuinfo").readLines() }.getOrDefault(emptyList())) }

    /**
     * The library is built with dot product and half precision instructions, a processor without them stops the whole
     * keyboard at the first use, which can't be caught. Null when [cpuInfo] does not list the features of an ARM processor.
     */
    @androidx.annotation.VisibleForTesting
    fun canRun(cpuInfo: List<String>): Boolean? {
        val cores = cpuInfo.filter { it.startsWith("Features") }.map { it.substringAfter(':').trim().split(' ') }
        if (cores.isEmpty()) return null
        return cores.all { "asimdhp" in it && "asimddp" in it }
    }

    /** for tests, which load the library built for the computer */
    @androidx.annotation.VisibleForTesting
    fun loadFrom(path: String) = synchronized(this) {
        System.load(path)
        loaded = true
    }

    @JvmStatic external fun nativeLoad(path: String, contextSize: Int, threads: Int): Long
    @JvmStatic external fun nativeGenerate(handle: Long, prompt: ByteArray, maxTokens: Int, temperature: Float, topP: Float,
        repeatPenalty: Float, seed: Int, listener: TokenListener?): ByteArray?
    /** the number of the [StopReason] of the last reply */
    @JvmStatic external fun nativeStopReason(handle: Long): Int
    @JvmStatic external fun nativeCancel(handle: Long)
    @JvmStatic external fun nativeFree(handle: Long)
}

/** how the model writes: [maxTokens] at most, [temperature] 0 always takes the likeliest word */
data class LlmParams(
    val maxTokens: Int,
    val temperature: Float,
    val topP: Float = 0.95f,
    val repeatPenalty: Float = 1.0f,
    val seed: Int = 0,
)

/** why a reply ended, in the order of the numbers in winter_llm.cpp */
enum class StopReason {
    /** the model was done */
    END,
    /** it was cut off at the longest reply */
    LIMIT,
    /** it was stopped, by the user or because the memory was needed */
    CANCELLED,
    /** nothing was written, the prompt is longer than the model can read */
    TOO_LONG,
}

/** writes text for a prompt; the real one is [LlmEngine], tests use their own */
interface TextGenerator : AutoCloseable {
    /** the reply to [prompt], given as it is written to [onText] (false there stops it); null on an error */
    fun generate(prompt: String, params: LlmParams, onText: (String) -> Boolean): String?
    /** why the last reply ended */
    val stopReason: StopReason get() = StopReason.END
    /** stops a running [generate] soon, from any thread */
    fun cancel()
}

/** a loaded model file; [close] frees its memory */
class LlmEngine private constructor(private var handle: Long) : TextGenerator {
    override var stopReason = StopReason.END
        private set

    override fun generate(prompt: String, params: LlmParams, onText: (String) -> Boolean): String? {
        val h = handle
        if (h == 0L) return null
        val bytes = LocalLlm.nativeGenerate(h, prompt.toByteArray(), params.maxTokens, params.temperature, params.topP, params.repeatPenalty,
            params.seed) { onText(String(it, Charsets.UTF_8)) }
        stopReason = StopReason.entries.getOrElse(LocalLlm.nativeStopReason(h)) { StopReason.END }
        return bytes?.let { String(it, Charsets.UTF_8) }
    }

    // only one of them at a time: cancel comes from another thread and must not use a model that is being freed
    @Synchronized
    override fun cancel() {
        if (handle != 0L) LocalLlm.nativeCancel(handle)
    }

    @Synchronized
    override fun close() {
        val h = handle
        handle = 0
        if (h != 0L) LocalLlm.nativeFree(h)
    }

    companion object {
        const val CONTEXT_SIZE = 2048

        /** null when the library or the model can't be loaded */
        fun open(path: String, threads: Int = defaultThreads()): LlmEngine? {
            if (!LocalLlm.load()) return null
            val handle = LocalLlm.nativeLoad(path, CONTEXT_SIZE, threads)
            return if (handle == 0L) null else LlmEngine(handle)
        }

        /** the big cores of most phones; more threads only wait for memory */
        fun defaultThreads() = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    }
}
