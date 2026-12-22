// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.os.Looper
import android.widget.RelativeLayout
import android.widget.TextView
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.utils.prefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class LimitWarningTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java) // the colors
    private val strip = RelativeLayout(latinIME)
    private val warning = LimitWarning(latinIME)

    private fun shown() = strip.findViewWithTag<TextView>(LimitWarning.TAG)?.text?.toString()

    private fun type(text: String?, app: String = "chat") {
        warning.textChanged(app, { text }, { strip })
        // the partners are read on another thread
        shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS)
        repeat(20) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() }
    }

    // the settings are kept between tests
    @org.junit.After fun tearDown() = WritingLock.endPanic(latinIME.prefs())

    @Test fun showsOnce() {
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(strip)
        shadowOf(Looper.getMainLooper()).idle()
        Partners.save(latinIME, Partner(name = "Mia", apps = listOf("chat"), limits = "no anal, no choking"))
        type("hello")
        assertEquals(null, shown())
        type("let's do anal", "mail")
        assertEquals(null, shown())
        type("let's do anal")
        assertEquals("⚠ Mia: no anal", shown())
        // a tap offers to hide it for this text
        tap(LimitWarning.TAG)
        tap(LimitWarning.TAG_HIDE)
        type("let's do anal now")
        assertEquals(null, shown())
        type("let's do anal now and choke me")
        assertEquals("⚠ Mia: no choking", shown())
        // it goes by itself
        shadowOf(Looper.getMainLooper()).idleFor(6, TimeUnit.SECONDS)
        assertEquals(null, shown())
        // sent: a new text
        type("")
        type("anal?")
        assertEquals("⚠ Mia: no anal", shown())
        warning.reset()
        assertEquals(null, shown())
        // where the text must not be looked at, after panic, and when it is turned off
        type(null)
        assertEquals(null, shown())
        latinIME.prefs().edit().putBoolean(LimitWarning.PREF, false).commit()
        type("anal?")
        assertEquals(null, shown())
        latinIME.prefs().edit().putBoolean(LimitWarning.PREF, true).commit()
        WritingLock.panic(latinIME.prefs())
        type("anal?")
        assertEquals(null, shown())
    }

    private fun tap(tag: String) = strip.findViewWithTag<TextView>(tag).performClick()

    @Test fun phraseIsFine() {
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(strip)
        shadowOf(Looper.getMainLooper()).idle()
        val mia = Partner(name = "Mia", apps = listOf("chat"), limits = "no needles, no choking")
        val dana = Partner(name = "Dana", apps = listOf("other"), limits = "no needles")
        Partners.save(latinIME, mia)
        Partners.save(latinIME, dana)
        type("my sewing needles")
        assertEquals("⚠ Mia: no needles", shown())
        // the next word came while it is shown
        type("my sewing needles broke")
        tap(LimitWarning.TAG)
        assertEquals("✓ Fine: “needles broke”", strip.findViewWithTag<TextView>(LimitWarning.TAG_FINE).text.toString())
        tap(LimitWarning.TAG_FINE)
        assertEquals(0, strip.childCount)
        assertEquals(mia.copy(fine = listOf("needles broke")), Partners.get(latinIME, mia.id))
        type("my sewing needles broke again")
        assertEquals(null, shown())
        // other words in the same text, and for the other partner
        type("my sewing needles broke, but needles in you")
        assertEquals("⚠ Mia: no needles", shown())
        warning.reset()
        type("needles broke", "other")
        assertEquals("⚠ Dana: no needles", shown())
        // never for someone under 18
        warning.reset()
        type("choke sixteen")
        tap(LimitWarning.TAG)
        assertEquals(null, strip.findViewWithTag(LimitWarning.TAG_FINE))
        tap(LimitWarning.TAG_HIDE)
        assertEquals(true, AdultsOnly.saysUnderage("needles broke, she is 16"))
        // locked meanwhile: no names or phrases
        type("needles again")
        WritingLock.panic(latinIME.prefs())
        tap(LimitWarning.TAG)
        assertEquals(0, strip.childCount)
    }

    @Test fun goesWithPanic() {
        WritingLock.endPanic(latinIME.prefs()) // the preferences may be those of the other test
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(strip)
        shadowOf(Looper.getMainLooper()).idle()
        Partners.save(latinIME, Partner(name = "Mia", apps = listOf("chat"), limits = "no anal"))
        LatinIME::class.java.getDeclaredField("mLimitWarning").apply { isAccessible = true }.set(latinIME, warning)
        type("let's do anal")
        assertEquals("⚠ Mia: no anal", shown())
        latinIME.reloadSettings()
        assertEquals("⚠ Mia: no anal", shown())
        WritingLock.panic(latinIME.prefs())
        latinIME.reloadSettings()
        assertEquals(null, shown())
        WritingLock.endPanic(latinIME.prefs())
    }
}
