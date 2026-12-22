// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import helium314.keyboard.latin.utils.Log
import java.io.File

/** whisper.cpp, offline speech recognition, see whisper-android/ */
internal object WhisperNative {
    private const val TAG = "WhisperNative"
    @Volatile private var loaded: Boolean? = null

    /** the faster library where the phone has half floats and dot product, else the one for every 64-bit ARM phone */
    fun load(): Boolean = loaded ?: synchronized(this) {
        loaded ?: run {
            val names = if (hasFastArm()) listOf("whisper_jni_fp16", "whisper_jni") else listOf("whisper_jni")
            names.any { name ->
                runCatching { System.loadLibrary(name) }.onFailure { Log.w(TAG, "can't load $name", it) }.isSuccess
            }.also { loaded = it }
        }
    }

    /** for tests, which load the library built for the computer */
    @androidx.annotation.VisibleForTesting
    fun loadFrom(path: String) = synchronized(this) {
        System.load(path)
        loaded = true
    }

    private fun hasFastArm(): Boolean = runCatching {
        val features = File("/proc/cpuinfo").readLines().firstOrNull { it.startsWith("Features") }.orEmpty()
            .substringAfter(':').split(' ').toSet()
        "asimdhp" in features && "asimddp" in features
    }.getOrDefault(false)

    /** 0 when the file is not a whisper model */
    @JvmStatic external fun nativeInit(modelPath: String): Long
    /** [samples] 16 kHz mono in -1..1, [language] "auto", "en", "ar"...; null when aborted or failed; UTF-8 */
    @JvmStatic external fun nativeTranscribe(handle: Long, samples: FloatArray, language: String, prompt: String, threads: Int): ByteArray?
    @JvmStatic external fun nativeAbort(handle: Long)
    @JvmStatic external fun nativeFree(handle: Long)
}

/** a loaded model; not thread safe, one transcription at a time */
class WhisperEngine private constructor(@Volatile private var handle: Long) : AutoCloseable {
    fun transcribe(samples: FloatArray, language: String, prompt: String, threads: Int = defaultThreads()): String? {
        check(handle != 0L) { "closed" }
        return WhisperNative.nativeTranscribe(handle, samples, language, prompt, threads)?.toString(Charsets.UTF_8)
    }

    /** stops a transcription running on another thread, it then returns null */
    @Synchronized fun abort() { if (handle != 0L) WhisperNative.nativeAbort(handle) }

    /** not while [transcribe] runs; abort it first and close on the same thread */
    @Synchronized override fun close() {
        if (handle != 0L) WhisperNative.nativeFree(handle)
        handle = 0
    }

    companion object {
        /** null when the library or the model can't be loaded */
        fun open(model: File): WhisperEngine? {
            if (!WhisperNative.load() || !model.isFile) return null
            val handle = WhisperNative.nativeInit(model.absolutePath)
            return if (handle == 0L) null else WhisperEngine(handle)
        }

        /** the big cores; more threads are slower on phones */
        fun defaultThreads() = Runtime.getRuntime().availableProcessors().coerceIn(1, 8).let { if (it >= 8) 4 else (it / 2).coerceAtLeast(2) }
    }
}
