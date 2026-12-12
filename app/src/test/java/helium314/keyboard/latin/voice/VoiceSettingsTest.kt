// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.screens.VoiceScreen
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

/** the voice settings, the settings page, and the voice key that opens the panel in built-in mode */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceSettingsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val prefs = latinIME.prefs()

    @Test
    fun defaults() {
        // the other voice keyboard until the user picks the built-in one
        assertEquals(VoiceSettings.Mode.OTHER, VoiceSettings.mode(prefs))
        assertFalse(VoiceSettings.isBuiltIn(prefs))
        assertEquals(VoiceSettings.Language.AUTO, VoiceSettings.language(prefs))
        assertEquals(VoiceModel.SMALL_Q5, VoiceSettings.model(prefs))
        assertTrue(VoiceSettings.useChatWords(prefs))
    }

    @Test
    fun changes() {
        prefs.edit { putString(Settings.PREF_VOICE_MODE, "BUILT_IN"); putString(Settings.PREF_VOICE_MODEL, "TINY") }
        assertTrue(VoiceSettings.isBuiltIn(prefs))
        assertEquals(VoiceModel.TINY, VoiceSettings.model(prefs))
        VoiceSettings.setLanguage(prefs, VoiceSettings.Language.ARABIC)
        assertEquals("ar", VoiceSettings.language(prefs).code)
        // unknown values (e.g. from an old backup) fall back
        prefs.edit { putString(Settings.PREF_VOICE_MODE, "nope"); putString(Settings.PREF_VOICE_MODEL, "HUGE"); putString(Settings.PREF_VOICE_LANGUAGE, "xx") }
        assertEquals(VoiceSettings.Mode.OTHER, VoiceSettings.mode(prefs))
        assertEquals(VoiceModel.DEFAULT, VoiceSettings.model(prefs))
        assertEquals(VoiceSettings.Language.AUTO, VoiceSettings.language(prefs))
    }

    @Test
    fun usableModel() {
        val store = VoiceModelStore(File(latinIME.cacheDir, "whisper-test").apply { deleteRecursively(); mkdirs() })
        assertNull(VoiceSettings.usableModel(prefs, store))
        // a downloaded model is used when the chosen one is not there
        fakeModel(store, VoiceModel.TINY)
        assertEquals(VoiceModel.TINY, VoiceSettings.usableModel(prefs, store))
        fakeModel(store, VoiceModel.SMALL_Q5)
        assertEquals(VoiceModel.SMALL_Q5, VoiceSettings.usableModel(prefs, store))
    }

    /** a file of the model's size, enough for the store to see it as downloaded */
    private fun fakeModel(store: VoiceModelStore, model: VoiceModel) =
        java.io.RandomAccessFile(store.file(model), "rw").use { it.setLength(model.size) }

    @Test
    fun inTheSettings() {
        val container = SettingsContainer(latinIME)
        assertNotNull(container[SettingsWithoutKey.VOICE_TYPING])
        assertNotNull(container[Settings.PREF_VOICE_MODE])
        assertNotNull(container[Settings.PREF_VOICE_LANGUAGE])
        assertTrue(container.filter("voice").any { it.key == SettingsWithoutKey.VOICE_TYPING })
    }

    @Test
    fun page() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { Theme(true) { Surface { VoiceScreen { } } } }
        idle()
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/reports/clipboard-ui").apply { mkdirs() }.resolve("voice-settings.png").outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(view.width > 0)
    }

    @Test
    fun voiceKeyOpensThePanel() {
        prefs.edit { putString(Settings.PREF_VOICE_MODE, "BUILT_IN") }
        Settings.getInstance().loadSettings(latinIME)
        val keyboardSwitcher = KeyboardSwitcher.getInstance()
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val field = EditText(activity)
        activity.setContentView(FrameLayout(activity).apply {
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 200))
            addView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 200 })
        })
        idle()

        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.VOICE_INPUT, -1, -1, false)
        idle()
        assertTrue(keyboardSwitcher.isShowingVoiceInput)
        val panel = inputView.findViewById<VoiceInputView>(R.id.voice_input_view)
        // no model downloaded: it says so and leads to the settings
        assertEquals(VoiceInputView.State.NO_MODEL, panel.state)
        assertTrue(panel.texts().any { it == latinIME.getString(R.string.voice_open_settings) }, panel.texts().toString())
        field.onCreateInputConnection(EditorInfo())

        // the key closes it again, and so does the writing tools key
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.VOICE_INPUT, -1, -1, false)
        idle()
        assertFalse(keyboardSwitcher.isShowingVoiceInput)
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.VOICE_INPUT, -1, -1, false)
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.WRITING_TOOLS, -1, -1, false)
        idle()
        assertFalse(keyboardSwitcher.isShowingVoiceInput)
        assertTrue(keyboardSwitcher.isShowingWritingTools)
        keyboardSwitcher.hideWritingTools()

        // with the other voice keyboard the key does not open the panel
        prefs.edit { putString(Settings.PREF_VOICE_MODE, "OTHER") }
        latinIME.mKeyboardActionListener.onCodeInput(KeyCode.VOICE_INPUT, -1, -1, false)
        idle()
        assertFalse(keyboardSwitcher.isShowingVoiceInput)
    }

    private fun View.texts(): List<String> = when (this) {
        is TextView -> listOf(text.toString())
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
        else -> emptyList()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
