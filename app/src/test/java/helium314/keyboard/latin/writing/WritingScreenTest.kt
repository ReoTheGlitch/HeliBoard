// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.screens.WritingScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertTrue

/** the settings page of the writing tools shows the cards, lists, scenes, spicy apps and drafts */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WritingScreenTest {
    @Test
    fun page() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        Cards.save(activity, Card(kind = CardKind.CHARACTER, title = "Mia", text = "Mia — Female, 23"))
        SpicyApps.set(helium314.keyboard.latin.utils.DeviceProtectedUtils.getSharedPreferences(activity), "com.example.office", false)
        Drafts.keep(activity, "com.example.chat", "A draft that is long enough to be kept")
        activity.setContent { Theme(true) { Surface { WritingScreen { } } } }
        shadowOf(Looper.getMainLooper()).idle()
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/reports/clipboard-ui").apply { mkdirs() }.resolve("writing-settings.png").outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(view.width > 0)
    }

    @Test
    fun panicHidesThePage() {
        val prefs = helium314.keyboard.latin.utils.DeviceProtectedUtils.getSharedPreferences(org.robolectric.RuntimeEnvironment.getApplication())
        WritingLock.endPanic(prefs)
        listOf(false, true).forEach { pin ->
            if (pin) WritingLock.setPin(prefs, "2580")
            var left = 0
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val activity = controller.get()
            activity.setContent { Theme(true) { Surface { WritingScreen { left++ } } } }
            shadowOf(Looper.getMainLooper()).idle()
            // not in the recent apps with a PIN
            val secure = activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
            assertTrue(secure == pin)
            // turned on in the settings without a PIN: stays open
            WritingLock.panic(prefs, hide = pin)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(left == 0)
            // from the keyboard: closes, or asks for the PIN
            WritingLock.panic(prefs)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(left == if (pin) 0 else 1, "$pin $left")
            WritingLock.removePin(prefs)
            WritingLock.endPanic(prefs)
            controller.pause().stop().destroy()
        }
    }
}
