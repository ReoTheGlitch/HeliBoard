// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Application
import android.content.Intent
import android.os.Parcel
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class WritingShareTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Suppress("DEPRECATION")
    private fun shared(text: String): Intent {
        WritingFileProvider.share(context, "Cards", "cards.txt", text)
        return shadowOf(context).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT)!!
    }

    /** many cards: Android closes the app when an intent is larger than about 1 MB */
    @Test fun manyCards() {
        val text = "a card\n".repeat(100_000)
        val send = shared(text)
        val parcel = Parcel.obtain()
        parcel.writeParcelable(send, 0)
        val size = parcel.dataSize()
        parcel.recycle()
        assertTrue(size < 500_000, "$size bytes")
        assertNotNull(send.clipData)
        assertEquals(text, File(context.cacheDir, "writing_share/cards.txt").readText())
        assertEquals("one card", shared("one card").getStringExtra(Intent.EXTRA_TEXT))
    }
}
