// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The PIN of the writing tools and the panic button. With a PIN, the panel, the writing settings and the editors are
 * locked after some minutes without use and after panic; only the PIN opens them again. Panic also turns spicy off
 * everywhere (see [SpicyApps]) until the PIN is entered, or, without a PIN, until it is turned off in the settings.
 * The PIN is kept as a salted hash in the device protected preferences, never as it is.
 */
object WritingLock {
    const val PREF_PIN = "writing_pin_hash"
    const val PREF_LOCK_MINUTES = "writing_lock_minutes"
    const val DEFAULT_LOCK_MINUTES = 5
    const val PREF_PANIC = "writing_panic"
    private const val PREF_LOCKED = "writing_locked"
    private const val PREF_LAST_USED = "writing_lock_last_used"
    private const val PREF_FAILS = "writing_pin_fails"
    private const val PREF_WAIT_UNTIL = "writing_pin_wait_until"

    const val MIN_DIGITS = 4
    const val MAX_DIGITS = 8
    /** wrong PINs before each further try has to wait */
    const val FREE_TRIES = 5
    private const val ITERATIONS = 20_000

    sealed interface Result {
        data object Ok : Result
        data object Wrong : Result
        data class Wait(val seconds: Int) : Result
    }

    fun validPin(pin: String) = pin.length in MIN_DIGITS..MAX_DIGITS && pin.all { it in '0'..'9' }

    /** "pbkdf2:iterations:salt:hash", salt and hash in hex */
    fun encode(pin: String, salt: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }, iterations: Int = ITERATIONS) =
        "pbkdf2:$iterations:${salt.hex()}:${hash(pin, salt, iterations).hex()}"

    fun matches(stored: String, pin: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val salt = parts[2].unhex() ?: return false
        val expected = parts[3].unhex() ?: return false
        return MessageDigest.isEqual(expected, hash(pin, salt, iterations))
    }

    private fun hash(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun String.unhex(): ByteArray? = if (length % 2 != 0) null
        else runCatching { ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()

    fun hasPin(prefs: SharedPreferences) = !prefs.getString(PREF_PIN, null).isNullOrEmpty()

    /** sets or changes the PIN; the tools stay open until the lock time is over */
    fun setPin(prefs: SharedPreferences, pin: String, now: Long = System.currentTimeMillis()) {
        require(validPin(pin))
        prefs.edit().putString(PREF_PIN, encode(pin)).putBoolean(PREF_LOCKED, false).putLong(PREF_LAST_USED, now)
            .putInt(PREF_FAILS, 0).putLong(PREF_WAIT_UNTIL, 0).apply()
    }

    fun removePin(prefs: SharedPreferences) {
        prefs.edit().remove(PREF_PIN).remove(PREF_LOCKED).remove(PREF_FAILS).remove(PREF_WAIT_UNTIL).apply()
    }

    fun lockMinutes(prefs: SharedPreferences) = prefs.getInt(PREF_LOCK_MINUTES, DEFAULT_LOCK_MINUTES).coerceAtLeast(1)

    /** whether the PIN is needed now: after panic, or when the tools were not used for the lock time */
    fun isLocked(prefs: SharedPreferences, now: Long = System.currentTimeMillis()): Boolean {
        if (!hasPin(prefs)) return false
        if (prefs.getBoolean(PREF_LOCKED, false)) return true
        val last = prefs.getLong(PREF_LAST_USED, 0)
        // a clock set back counts as a long time
        return now < last || now - last >= lockMinutes(prefs) * 60_000L
    }

    /** the tools are used now, the lock time starts again; nothing when locked */
    fun touch(prefs: SharedPreferences, now: Long = System.currentTimeMillis()) {
        if (hasPin(prefs) && !isLocked(prefs, now)) prefs.edit().putLong(PREF_LAST_USED, now).apply()
    }

    fun lock(prefs: SharedPreferences) {
        if (hasPin(prefs)) prefs.edit().putBoolean(PREF_LOCKED, true).apply()
    }

    /** opens with the right [pin], which also ends panic; after [FREE_TRIES] wrong ones each try waits longer */
    fun unlock(prefs: SharedPreferences, pin: String, now: Long = System.currentTimeMillis()): Result {
        val stored = prefs.getString(PREF_PIN, null) ?: return Result.Ok
        val waitUntil = prefs.getLong(PREF_WAIT_UNTIL, 0)
        if (now < waitUntil) return Result.Wait(((waitUntil - now + 999) / 1000).toInt())
        if (matches(stored, pin)) {
            prefs.edit().putBoolean(PREF_LOCKED, false).putBoolean(PREF_PANIC, false).putLong(PREF_LAST_USED, now)
                .putInt(PREF_FAILS, 0).putLong(PREF_WAIT_UNTIL, 0).apply()
            return Result.Ok
        }
        val fails = prefs.getInt(PREF_FAILS, 0) + 1
        val edit = prefs.edit().putInt(PREF_FAILS, fails)
        if (fails >= FREE_TRIES) {
            // 30 s, 1 min, 2 min … up to an hour
            val seconds = minOf(3600L, 30L shl minOf(fails - FREE_TRIES, 7))
            edit.putLong(PREF_WAIT_UNTIL, now + seconds * 1000)
            edit.apply()
            return Result.Wait(seconds.toInt())
        }
        edit.apply()
        return Result.Wrong
    }

    fun isPanic(prefs: SharedPreferences) = prefs.getBoolean(PREF_PANIC, false)

    /** spicy off everywhere and locked (with a PIN) */
    fun panic(prefs: SharedPreferences) {
        prefs.edit().putBoolean(PREF_PANIC, true).putBoolean(PREF_LOCKED, hasPin(prefs)).apply()
    }

    /** for the settings when there is no PIN; with a PIN, unlocking ends panic */
    fun endPanic(prefs: SharedPreferences) {
        prefs.edit().putBoolean(PREF_PANIC, false).apply()
    }
}
