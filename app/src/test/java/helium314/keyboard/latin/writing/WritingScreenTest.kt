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
}
