// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import helium314.keyboard.latin.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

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
        _states.value = if (state == null) _states.value - model else _states.value + (model to state)
    }

    fun isRunning(model: VoiceModel) = synchronized(jobs) { jobs[model]?.isActive == true }

    fun start(store: VoiceModelStore, model: VoiceModel, onDone: (VoiceModel) -> Unit = {}) = synchronized(jobs) {
        if (jobs[model]?.isActive == true) return
        set(model, State(store.partialSize(model), model.size, true))
        jobs[model] = scope.launch {
            var lastPercent = -1L
            try {
                store.download(model, { done, total ->
                    val percent = done * 1000 / total // updates per 0.1 %, not per buffer
                    if (percent != lastPercent) { lastPercent = percent; set(model, State(done, total, true)) }
                }, { !isActive })
                set(model, null)
                onDone(model)
            } catch (e: Exception) {
                if (e !is VoiceDownloadCancelled) Log.w(TAG, "download of $model failed", e)
                set(model, State(store.partialSize(model), model.size, false, if (e is VoiceDownloadCancelled || !isActive) null else (e.message ?: e.javaClass.simpleName)))
            } finally {
                synchronized(jobs) { jobs.remove(model) }
            }
        }
    }

    /** stops the download, the part stays to be continued */
    fun stop(model: VoiceModel) = synchronized(jobs) { jobs[model]?.cancel() }

    /** after the user deleted the model */
    fun forget(model: VoiceModel) = set(model, null)
}
