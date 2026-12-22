// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.SharedPreferences
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WritingLockTest {
    private val prefs = MemoryPrefs()
    private val minute = 60_000L

    @Test
    fun pinIsKeptAsSaltedHash() {
        assertTrue(WritingLock.validPin("1234") && WritingLock.validPin("12345678"))
        assertFalse(WritingLock.validPin("123") || WritingLock.validPin("123456789") || WritingLock.validPin("12a4"))
        val a = WritingLock.encode("1234")
        val b = WritingLock.encode("1234")
        assertNotEquals(a, b) // another salt each time
        assertFalse("1234" in a.substringAfter("pbkdf2:"))
        assertTrue(WritingLock.matches(a, "1234") && WritingLock.matches(b, "1234"))
        assertFalse(WritingLock.matches(a, "1235"))
        assertFalse(WritingLock.matches("broken", "1234"))
        WritingLock.setPin(prefs, "4321", now = 0)
        assertFalse(prefs.all.values.any { it.toString() == "4321" })
    }

    /** Android before 8 can't make this hash by itself; a PIN of a restored backup opens there too */
    @Test
    fun pinOnOldAndroid() {
        val salt = ByteArray(16) { it.toByte() }
        val sdk = android.os.Build.VERSION.SDK_INT
        val pin = WritingLock.encode("1234", salt)
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.VERSION::class.java, "SDK_INT", 25)
        val algorithm = java.security.Security.getProviders("SecretKeyFactory.PBKDF2WithHmacSHA256").orEmpty()
        try {
            algorithm.forEach { java.security.Security.removeProvider(it.name) }
            assertEquals(pin, WritingLock.encode("1234", salt))
            assertTrue(WritingLock.matches(pin, "1234"))
            assertFalse(WritingLock.matches(pin, "1235"))
        } finally {
            algorithm.forEach { java.security.Security.addProvider(it) }
            org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.VERSION::class.java, "SDK_INT", sdk)
        }
    }

    @Test
    fun locksAfterTheTimeAndOpensWithThePin() {
        assertFalse(WritingLock.isLocked(prefs, 0)) // no PIN, no lock
        WritingLock.setPin(prefs, "2580", now = 0)
        prefs.edit().putInt(WritingLock.PREF_LOCK_MINUTES, 5).apply()
        assertFalse(WritingLock.isLocked(prefs, 4 * minute))
        WritingLock.touch(prefs, 4 * minute)
        assertFalse(WritingLock.isLocked(prefs, 8 * minute))
        assertTrue(WritingLock.isLocked(prefs, 9 * minute))
        // the clock set back
        assertTrue(WritingLock.isLocked(prefs, 1 * minute))
        assertEquals(WritingLock.Result.Wrong, WritingLock.unlock(prefs, "0000", 10 * minute))
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(prefs, "2580", 10 * minute))
        assertFalse(WritingLock.isLocked(prefs, 11 * minute))
        WritingLock.lock(prefs)
        assertTrue(WritingLock.isLocked(prefs, 11 * minute))
        WritingLock.removePin(prefs)
        assertFalse(WritingLock.isLocked(prefs, 11 * minute))
    }

    @Test
    fun wrongPinsWait() {
        WritingLock.setPin(prefs, "1111", now = 0)
        fun unlock(pin: String, uptime: Long) = WritingLock.unlock(prefs, pin, 0, uptime)
        repeat(WritingLock.FREE_TRIES - 1) { assertEquals(WritingLock.Result.Wrong, unlock("2222", 0)) }
        assertEquals(WritingLock.Result.Wait(30), unlock("2222", 0))
        // even the right PIN waits
        assertEquals(WritingLock.Result.Wait(20), unlock("1111", 10_000))
        assertEquals(WritingLock.Result.Wait(60), unlock("2222", 30_000))
        assertEquals(WritingLock.Result.Ok, unlock("1111", 90_000))
        assertEquals(WritingLock.Result.Wrong, unlock("2222", 90_000))
    }

    @Test
    fun otherDateDoesNotEndTheWait() {
        val year = 365L * 24 * 60 * minute
        WritingLock.setPin(prefs, "1111", now = year)
        repeat(WritingLock.FREE_TRIES) { WritingLock.unlock(prefs, "2222", year, 1000) }
        assertEquals(WritingLock.Result.Wait(30), WritingLock.unlock(prefs, "1111", 2 * year, 1000))
        assertEquals(WritingLock.Result.Wait(30), WritingLock.unlock(prefs, "1111", 0, 1000))
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(prefs, "1111", 0, 31_000))
    }

    @Test
    fun waitAfterAReboot() {
        val uptime = 90L * 24 * 60 * minute
        WritingLock.setPin(prefs, "1111", now = 0)
        repeat(WritingLock.FREE_TRIES) { WritingLock.unlock(prefs, "2222", 0, uptime) }
        // the wait starts again, it does not last for months
        assertEquals(30, WritingLock.waitSeconds(prefs, 0))
        assertEquals(WritingLock.Result.Wait(10), WritingLock.unlock(prefs, "1111", 0, 20_000))
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(prefs, "1111", 0, 30_000))
        assertEquals(0, WritingLock.waitSeconds(prefs, 30_000))
    }

    @Test
    fun unfinishedPinIsNoTry() {
        WritingLock.setPin(prefs, "1111", now = 0)
        repeat(3 * WritingLock.FREE_TRIES) { assertEquals(WritingLock.Result.Wrong, WritingLock.unlock(prefs, "11".take(it % 3), 0, 0)) }
        assertEquals(WritingLock.Result.Wrong, WritingLock.unlock(prefs, "2222", 0, 0))
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(prefs, "1111", 0, 0))
    }

    @Test
    fun longUseOfAnEditor() {
        WritingLock.setPin(prefs, "1111", now = 0)
        // open for longer than the lock time
        WritingLock.usedUntilNow(prefs, 20 * minute)
        assertFalse(WritingLock.isLocked(prefs, 21 * minute))
        assertTrue(WritingLock.isLocked(prefs, 25 * minute))
        // but not after it was locked
        WritingLock.lock(prefs)
        WritingLock.usedUntilNow(prefs, 26 * minute)
        assertTrue(WritingLock.isLocked(prefs, 26 * minute))
    }

    @Test
    fun oldBackupDoesNotOpenIt() {
        WritingLock.setPin(prefs, "2580", now = 0)
        WritingLock.panic(prefs)
        val before = prefs.all.toMap()
        // a backup without a PIN
        prefs.edit().clear().apply()
        WritingLock.keepAfterRestore(before, prefs)
        assertTrue(WritingLock.isLocked(prefs, minute) && WritingLock.isPanic(prefs))
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(prefs, "2580", minute))
        // a backup with another PIN
        val other = MemoryPrefs().also { WritingLock.setPin(it, "9999", now = 0) }
        WritingLock.keepAfterRestore(before, other)
        assertEquals(WritingLock.Result.Wrong, WritingLock.unlock(other, "9999", minute))
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(other, "2580", minute))
        // on a new phone the PIN of the backup is used
        val new = MemoryPrefs().also { WritingLock.setPin(it, "9999", now = 0) }
        WritingLock.keepAfterRestore(emptyMap<String, Any>(), new)
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(new, "9999", minute))
    }

    @Test
    fun panicTurnsSpicyOffEverywhere() {
        assertTrue(SpicyApps.allowed(prefs, "com.chat"))
        WritingLock.panic(prefs)
        assertTrue(WritingLock.isPanic(prefs))
        assertFalse(SpicyApps.allowed(prefs, "com.chat"))
        assertFalse(SpicyApps.allowed(prefs, null))
        // without a PIN: not locked, turned off in the settings
        assertFalse(WritingLock.isLocked(prefs))
        WritingLock.endPanic(prefs)
        assertTrue(SpicyApps.allowed(prefs, "com.chat"))
        // with a PIN: locked, the PIN ends it
        WritingLock.setPin(prefs, "123456", now = System.currentTimeMillis())
        WritingLock.panic(prefs)
        assertTrue(WritingLock.isLocked(prefs))
        assertEquals(WritingLock.Result.Ok, WritingLock.unlock(prefs, "123456"))
        assertFalse(WritingLock.isPanic(prefs))
        assertTrue(SpicyApps.allowed(prefs, "com.chat"))
    }
}

/** SharedPreferences in memory, for tests without Android */
class MemoryPrefs : SharedPreferences {
    private val map = HashMap<String, Any?>()
    override fun getAll(): Map<String, *> = HashMap(map)
    override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?) = map[key] as Set<String>? ?: defValues
    override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue
    override fun contains(key: String) = key in map
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = HashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var clear = false
        override fun putString(key: String, value: String?) = also { changes[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = also { changes[key] = values?.toSet() }
        override fun putInt(key: String, value: Int) = also { changes[key] = value }
        override fun putLong(key: String, value: Long) = also { changes[key] = value }
        override fun putFloat(key: String, value: Float) = also { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = also { changes[key] = value }
        override fun remove(key: String) = also { removed.add(key) }
        override fun clear() = also { clear = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clear) map.clear()
            removed.forEach { map.remove(it) }
            map.putAll(changes)
        }
    }
}
