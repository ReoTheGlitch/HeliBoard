// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.view.WindowManager
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsDestination
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** what the PIN protects outside of the panel */
@RunWith(RobolectricTestRunner::class)
class WritingPrivacyTest {
    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.prefs()

    private fun isSecure(activity: android.app.Activity) =
        activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test
    fun editorLocksWhenComingBack() {
        // without a PIN nothing changes
        val open = Robolectric.buildActivity(WritingListEditActivity::class.java).setup()
        assertFalse(isSecure(open.get()))
        open.pause().resume()
        assertFalse(open.get().isFinishing)
        open.pause().stop().destroy()

        WritingLock.setPin(prefs, "2580")
        val controller = Robolectric.buildActivity(WritingListEditActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(isSecure(activity)) // not in the recent apps
        controller.pause().stop()
        WritingLock.lock(prefs)
        controller.start().resume()
        assertTrue(activity.isFinishing)
        assertEquals(WritingLockActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
        WritingLock.removePin(prefs)
    }

    @Test
    fun forgottenPinDeletesWhatItProtects() {
        Cards.save(context, Card(kind = CardKind.SNIPPET, title = "Secret", text = "t"))
        WritingLock.setPin(prefs, "2580")
        WritingLock.panic(prefs)
        WritingLock.reset(context)
        assertTrue(Cards.load(context).isEmpty())
        assertTrue(File(context.filesDir, "writing").listFiles().isNullOrEmpty())
        assertFalse(WritingLock.hasPin(prefs) || WritingLock.isLocked(prefs) || WritingLock.isPanic(prefs))
    }

    @Test
    fun otherAppsCanNotOpenUnknownScreens() {
        assertEquals(SettingsDestination.Voice, SettingsDestination.startDestination("voice"))
        assertNull(SettingsDestination.startDestination("nothing"))
        assertNull(SettingsDestination.startDestination("subtype/"))
        assertNull(SettingsDestination.startDestination(null))
    }
}
