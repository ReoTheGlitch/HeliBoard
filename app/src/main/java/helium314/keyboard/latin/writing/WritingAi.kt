// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.ComponentCallbacks2
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Keeps the local model loaded while it is used, on one thread of its own, and frees it when the keyboard was hidden
 * for a while or memory is low. All native calls but [cancel] run on [dispatcher].
 */
object WritingAi {
    const val FREE_AFTER_HIDDEN_MS = 2 * 60_000L

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "writing-ai").apply { isDaemon = true } }
    val dispatcher = executor.asCoroutineDispatcher()
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val freeLater = Runnable { free() }

    @Volatile private var engine: TextGenerator? = null
    private var enginePath: String? = null

    /** opens a model file, null if it can't; tests set their own */
    @VisibleForTesting
    var opener: (String) -> TextGenerator? = { LlmEngine.open(it) }

    val isLoaded get() = engine != null

    /** what the model wrote ([text], null on an error) and why it stopped; [loaded] false when it could not be loaded */
    class Reply(val text: String?, val stop: StopReason, val loaded: Boolean = true)

    /**
     * The reply of the model at [path] to [prompt], given to [onText] as it is written. [onLoading] is called before a model is loaded, which takes some seconds. Call on [dispatcher].
     */
    fun generate(path: String, prompt: String, params: LlmParams, onLoading: () -> Unit, onText: (String) -> Boolean): Reply {
        val generator = if (enginePath == path) engine else {
            close()
            onLoading()
            opener(path)?.also { engine = it; enginePath = path }
        } ?: return Reply(null, StopReason.END, loaded = false)
        val text = generator.generate(prompt, params, onText)
        return Reply(text, generator.stopReason)
    }

    /** stops what is written now, from any thread */
    fun cancel() {
        engine?.cancel()
    }

    /** frees the model (after what is running now was stopped) */
    fun free() {
        cancel()
        executor.execute { close() }
    }

    private fun close() {
        engine?.close()
        engine = null
        enginePath = null
    }

    fun onKeyboardHidden() {
        handler.removeCallbacks(freeLater)
        handler.postDelayed(freeLater, FREE_AFTER_HIDDEN_MS)
    }

    fun onKeyboardShown() {
        handler.removeCallbacks(freeLater)
    }

    /** hiding the keyboard is handled in [onKeyboardHidden], low memory frees at once */
    fun onTrimMemory(level: Int) {
        if (level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && engine != null)
            free()
    }
}
