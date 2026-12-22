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
    fun panicClosesEditorsAndSaves() {
        // with a PIN and without
        listOf(true, false).forEach { pin ->
            if (pin) WritingLock.setPin(prefs, "2580")
            val name = "New list $pin"
            val back = Robolectric.buildActivity(WritingLineEditActivity::class.java,
                android.content.Intent().putExtra(WritingLineEditActivity.EXTRA_LIST, "Lines")).setup()
            back.get().findViewById<android.widget.EditText>(android.R.id.edit).setText("line $pin")
            back.pause().stop()
            val front = Robolectric.buildActivity(WritingListEditActivity::class.java).setup()
            val field = front.get().findViewById<android.widget.EditText>(android.R.id.edit)
            field.setText(field.text.toString() + "\n\n## $name\nsomething\n")
            WritingLock.panic(prefs)
            assertTrue(front.get().isFinishing)
            front.pause().stop().destroy()
            assertTrue(name in WritingLists.text(context))
            // the one in the background closes when it comes back, and saves then
            assertFalse(back.get().isFinishing)
            back.start().resume()
            assertTrue(back.get().isFinishing)
            back.pause().stop().destroy()
            assertTrue("line $pin" in WritingLists.text(context))
            WritingLock.removePin(prefs)
            WritingLock.endPanic(prefs)
        }
        // later they open as before
        assertFalse(Robolectric.buildActivity(WritingListEditActivity::class.java).setup().get().isFinishing)
    }

    /** without a PIN nothing locks, but from the recent apps no editor shows anything after panic */
    @Test
    fun editorsStayClosedInPanic() {
        Partners.save(context, Partner(id = "m", name = "Mia"))
        val open = Robolectric.buildActivity(PartnerEditActivity::class.java, android.content.Intent().putExtra(PartnerEditActivity.EXTRA_ID, "m")).setup()
        WritingLock.panic(prefs)
        assertTrue(open.get().isFinishing && isSecure(open.get()))
        open.pause().stop().destroy()
        listOf(PartnerEditActivity::class.java, DiaryActivity::class.java, CardEditActivity::class.java).forEach {
            val again = Robolectric.buildActivity(it).create().start().resume()
            assertTrue(again.get().isFinishing && isSecure(again.get()), it.name)
            again.pause().stop().destroy()
        }
        WritingLock.endPanic(prefs)
        val later = Robolectric.buildActivity(PartnerEditActivity::class.java).setup().get()
        assertFalse(later.isFinishing || isSecure(later))
    }

    /** a new partner who was saved when leaving is opened again after the PIN, not an empty one */
    @Test
    fun newPartnerAfterThePin() {
        WritingLock.setPin(prefs, "2580")
        val controller = Robolectric.buildActivity(PartnerEditActivity::class.java).setup()
        fun fields(view: android.view.View): List<android.widget.EditText> = if (view is android.widget.EditText) listOf(view)
            else if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { fields(view.getChildAt(it)) } else emptyList()
        fields(controller.get().window.decorView).first().setText("Mia")
        controller.pause().stop()
        WritingLock.lock(prefs)
        controller.start().resume()
        @Suppress("DEPRECATION")
        val next = shadowOf(controller.get()).nextStartedActivity.getParcelableExtra<android.content.Intent>("next")
        assertEquals(Partners.load(context).single().id, next?.getStringExtra(PartnerEditActivity.EXTRA_ID))
        WritingLock.removePin(prefs)
    }

    @Test
    fun panicKeepsTheSceneBuilderText() {
        val controller = Robolectric.buildActivity(SceneBuildActivity::class.java).setup()
        fun fields(view: android.view.View): List<android.widget.EditText> = if (view is android.widget.EditText) listOf(view)
            else if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { fields(view.getChildAt(it)) } else emptyList()
        fields(controller.get().window.decorView).last().setText("my own plan")
        WritingLock.panic(prefs)
        controller.pause().stop().destroy()
        assertTrue("my own plan" in Drafts.load(context).first().text)
        WritingLock.endPanic(prefs)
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
