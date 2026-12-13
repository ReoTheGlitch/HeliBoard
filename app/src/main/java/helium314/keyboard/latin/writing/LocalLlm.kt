// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.utils.Log

/** the native local language model (llama.cpp), see llm-android/ */
internal object LocalLlm {
    private const val TAG = "LocalLlm"
    @Volatile private var loaded: Boolean? = null

    /** gets the text as it is written, in whole UTF-8 characters; false stops the writing */
    fun interface TokenListener {
        fun onText(bytes: ByteArray): Boolean
    }

    /** false where the library is not in the app */
    fun load(): Boolean = loaded ?: synchronized(this) {
        loaded ?: runCatching { System.loadLibrary("winter_llm") }
            .onFailure { Log.w(TAG, "local model not available", it) }.isSuccess.also { loaded = it }
    }

    /** for tests, which load the library built for the computer */
    @androidx.annotation.VisibleForTesting
    fun loadFrom(path: String) = synchronized(this) {
        System.load(path)
        loaded = true
    }

    @JvmStatic external fun nativeLoad(path: String, contextSize: Int, threads: Int): Long
    @JvmStatic external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int, temperature: Float, topP: Float,
        repeatPenalty: Float, seed: Int, listener: TokenListener?): ByteArray?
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

/** writes text for a prompt; the real one is [LlmEngine], tests use their own */
interface TextGenerator : AutoCloseable {
    /** the reply to [prompt], given as it is written to [onText] (false there stops it); null on an error */
    fun generate(prompt: String, params: LlmParams, onText: (String) -> Boolean): String?
    /** stops a running [generate] soon, from any thread */
    fun cancel()
}

/** a loaded model file; [close] frees its memory */
class LlmEngine private constructor(private var handle: Long) : TextGenerator {
    override fun generate(prompt: String, params: LlmParams, onText: (String) -> Boolean): String? {
        val h = handle
        if (h == 0L) return null
        val bytes = LocalLlm.nativeGenerate(h, prompt, params.maxTokens, params.temperature, params.topP, params.repeatPenalty,
            params.seed) { onText(String(it, Charsets.UTF_8)) }
        return bytes?.let { String(it, Charsets.UTF_8) }
    }

    override fun cancel() {
        val h = handle
        if (h != 0L) LocalLlm.nativeCancel(h)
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
