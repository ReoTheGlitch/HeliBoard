// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** the PIN pad in the panel, the panic button and the texting style row */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WritingLockPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()

    @Test
    fun lockAndPanic() {
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val field = EditText(activity)
        activity.setContentView(FrameLayout(activity).apply {
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
            addView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 200 })
        })
        idle()
        val prefs = DeviceProtectedUtils.getSharedPreferences(latinIME)
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        val panel = inputView.findViewById<WritingToolsView>(helium314.keyboard.latin.R.id.writing_tools_view)
        val ic = field.onCreateInputConnection(EditorInfo())
        panel.inputConnection = { ic }
        fun tap(label: String) { assertNotNull(panel.findText(label), "no $label in ${panel.allText()}").performClick(); idle() }

        // her texting style
        panel.showTab(WritingToolsView.Tab.EDIT)
        idle()
        field.setText("Yes, please! I want it")
        field.setSelection(field.text.length)
        tap("no punctuation")
        assertEquals("Yes please I want it", field.text.toString())
        tap("pleaseee")
        assertEquals("Yesss pleaseee I waaant it", field.text.toString())

        // the scene of another app
        Scenes.save(latinIME, Scenes.State(listOf(Scene("One", id = "1"), Scene("Two", id = "2")), 0, 0))
        prefs.edit().putString("writing_story_last_app", "other").putString("writing_story_app_scenes", """{"com.example.story":"2"}""").apply()
        panel.packageName = { "com.example.story" }
        // no PIN: panic only turns spicy off, the settings turn it on again
        tap("🙈")
        assertFalse(keyboardSwitcher.isShowingWritingTools)
        assertFalse(SpicyApps.allowed(prefs, "com.example.chat"))
        assertTrue(blocksCrude())
        // and nothing private is in the panel until then
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        assertNull(panel.findText("Edit"), panel.allText())
        assertTrue("Hidden" in panel.allText(), panel.allText())
        assertEquals(0, Scenes.load(latinIME).active)
        keyboardSwitcher.hideWritingTools()
        WritingLock.endPanic(prefs)
        latinIME.reloadSettings()
        assertTrue(SpicyApps.allowed(prefs, "com.example.chat"))

        // with a PIN, the panel shows only the pad when locked
        WritingLock.setPin(prefs, "2580")
        WritingLock.lock(prefs)
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        assertTrue(keyboardSwitcher.isShowingWritingTools)
        assertNull(panel.findText("Edit"), panel.allText())
        assertNull(panel.findText("🙈"))
        assertTrue("Enter PIN" in panel.allText(), panel.allText())
        screenshot(inputView, "writing-locked")
        // not finished: no try
        repeat(WritingLock.FREE_TRIES) { tap("✓") }
        listOf("1", "1", "1", "1", "✓").forEach { tap(it) }
        assertTrue("Wrong PIN" in panel.allText(), panel.allText())
        listOf("2", "5", "8", "0", "✓").forEach { tap(it) }
        assertNotNull(panel.findText("Edit"), panel.allText())
        assertEquals(1, Scenes.load(latinIME).active) // the scene of the app, now that names may be shown

        // new text fields while the panel is closed are no use of it
        keyboardSwitcher.hideWritingTools()
        prefs.edit().putLong("writing_lock_last_used", 1234).apply()
        keyboardSwitcher.hideWritingTools()
        assertEquals(1234, prefs.getLong("writing_lock_last_used", 0))
        assertTrue(WritingLock.isLocked(prefs))
        // when the time is over while it is open, a touch only shows the pad
        WritingLock.unlock(prefs, "2580")
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        assertNotNull(panel.findText("Edit"), panel.allText())
        prefs.edit().putLong("writing_lock_last_used", 1234).apply()
        val down = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 20f, 20f, 0)
        assertTrue(panel.dispatchTouchEvent(down))
        assertNull(panel.findText("Edit"), panel.allText())
        assertTrue("Enter PIN" in panel.allText(), panel.allText())
        // too many wrong ones: the wait is counted down, ✓ does nothing
        repeat(WritingLock.FREE_TRIES) { listOf("1", "1", "1", "1", "✓").forEach { tap(it) } }
        assertTrue("[Wait " in panel.allText(), panel.allText())
        assertFalse(panel.findText("✓")!!.isEnabled)
        prefs.edit().putLong("writing_pin_wait_until", 0).apply()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertTrue(panel.findText("✓")!!.isEnabled)
        listOf("2", "5", "8", "0", "✓").forEach { tap(it) }
        assertNotNull(panel.findText("Edit"), panel.allText())

        // the long press of ✎ is panic too: closed, spicy off everywhere, locked
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_PANIC, -1, -1, false)
        idle()
        assertFalse(keyboardSwitcher.isShowingWritingTools)
        assertTrue(WritingLock.isLocked(prefs) && WritingLock.isPanic(prefs))
        assertTrue(blocksCrude())
        // the PIN ends panic
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        listOf("2", "5", "8", "0", "✓").forEach { tap(it) }
        assertFalse(WritingLock.isPanic(prefs))
        assertTrue(SpicyApps.allowed(prefs, "com.example.chat"))
        WritingLock.removePin(prefs)
    }

    /** the crude words are blocked in the suggestions, as where spicy is off */
    private fun blocksCrude() = helium314.keyboard.latin.settings.Settings.getValues().mBlockPotentiallyOffensive

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun View.findText(text: String): View? {
        if (this is TextView && this.text.toString() == text && isShown) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findText(text)?.let { return it }
        return null
    }

    private fun View.allText(): String = if (this is TextView) "[$text]"
        else if (this is ViewGroup) (0 until childCount).joinToString("") { getChildAt(it).allText() } else ""

    private fun screenshot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
