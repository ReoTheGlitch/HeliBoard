// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import helium314.keyboard.latin.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** the model downloads, in the background so they go on when the settings page is left */
object VoiceDownloads {
    private const val TAG = "VoiceDownloads"
    /** [done] of [total] bytes; [error] when the last try failed */
    data class State(val done: Long, val total: Long, val running: Boolean, val error: String? = null) {
        val percent get() = if (total <= 0) 0 else (done * 100 / total).toInt()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<VoiceModel, Job>()
    private val _states = MutableStateFlow<Map<VoiceModel, State>>(emptyMap())
    val states: StateFlow<Map<VoiceModel, State>> = _states

    private fun set(model: VoiceModel, state: State?) {
        _states.update { if (state == null) it - model else it + (model to state) }
    }

    fun isRunning(model: VoiceModel) = synchronized(jobs) { jobs[model]?.isActive == true }

    fun start(store: VoiceModelStore, model: VoiceModel, onDone: (VoiceModel) -> Unit = {}) = synchronized(jobs) {
        if (jobs[model]?.isActive == true) return
        set(model, State(store.partialSize(model), model.size, true))
        // a stopped download can still wait for the server, two must not write into the same file
        val stopped = jobs[model]
        jobs[model] = scope.launch {
            val job = coroutineContext[Job]
            fun setIfCurrent(state: State?) = synchronized(jobs) { if (jobs[model] === job && isActive) set(model, state) }
            var lastPercent = -1L
            try {
                withContext(NonCancellable) { stopped?.join() } // also when this one is stopped meanwhile, the next waits for both
                store.download(model, { done, total ->
                    val percent = done * 1000 / total // updates per 0.1 %, not per buffer
                    if (percent != lastPercent) { lastPercent = percent; setIfCurrent(State(done, total, true)) }
                }, { !isActive })
                setIfCurrent(null)
                onDone(model)
            } catch (e: Exception) {
                if (e !is VoiceDownloadCancelled) Log.w(TAG, "download of $model failed", e)
                setIfCurrent(State(store.partialSize(model), model.size, false, e.message ?: e.javaClass.simpleName))
            } finally {
                synchronized(jobs) { if (jobs[model] === job) jobs.remove(model) }
            }
        }
    }

    /** stops the download, the part stays to be continued */
    fun stop(model: VoiceModel) = synchronized(jobs) {
        jobs[model]?.cancel()
        states.value[model]?.let { set(model, it.copy(running = false)) }
    }

    /** after the user deleted the model */
    fun forget(model: VoiceModel) = set(model, null)
}
