// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.app.Application
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ScreenshotWatcherTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun onlyWithSettingAndPermission() {
        assertFalse(ScreenshotWatcher.isEnabled(app), "off by default")
        app.prefs().edit { putBoolean(Settings.PREF_CLIPBOARD_SCREENSHOTS, true) }
        assertFalse(ScreenshotWatcher.isEnabled(app), "not without permission")
        shadowOf(app).grantPermissions(ScreenshotWatcher.permission)
        assertTrue(ScreenshotWatcher.isEnabled(app))
        app.prefs().edit { putBoolean(Settings.PREF_CLIPBOARD_USE_FILES, false) }
        assertFalse(ScreenshotWatcher.isEnabled(app), "not without files in the history")
        app.prefs().edit { putBoolean(Settings.PREF_CLIPBOARD_USE_FILES, true) }
        app.prefs().edit { putBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, false) }
        assertFalse(ScreenshotWatcher.isEnabled(app), "not without clipboard history")
        // watching and stopping does not fail
        ScreenshotWatcher(app).apply { app.prefs().edit { putBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, true) }; update(); stop() }
    }
}
