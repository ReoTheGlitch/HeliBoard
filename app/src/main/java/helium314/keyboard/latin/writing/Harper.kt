// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.utils.Log

/** the native Harper grammar checker, see harper-android/ */
internal object Harper {
    private const val TAG = "Harper"
    @Volatile private var loaded: Boolean? = null

    /** false where the library is not in the app (e.g. 32 bit x86) */
    fun load(): Boolean = loaded ?: synchronized(this) {
        loaded ?: runCatching { System.loadLibrary("harper_android") }
            .onFailure { Log.w(TAG, "grammar check not available", it) }.isSuccess.also { loaded = it }
    }

    /** for tests, which load the library built for the computer */
    @androidx.annotation.VisibleForTesting
    fun loadFrom(path: String) = synchronized(this) {
        System.load(path)
        loaded = true
    }

    @JvmStatic external fun nativeCreate(words: String, dialect: Int): Long
    @JvmStatic external fun nativeLint(handle: Long, text: String): String
    @JvmStatic external fun nativeDestroy(handle: Long)
}
