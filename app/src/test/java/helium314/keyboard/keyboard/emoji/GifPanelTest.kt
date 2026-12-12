// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import helium314.keyboard.ShadowInputMethodService

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.edit
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** the GIF and sticker tab, with the services answered by fake responses */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GifPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val keyboardSwitcher = KeyboardSwitcher.getInstance()
    private val requests = mutableListOf<String>()

    @After
    fun tearDown() {
        GifHttp.fakeResponses = null
    }

    @Test
    fun parsesKlipyAndGiphy() {
        GifHttp.fakeResponses = { url -> requests.add(url); if ("giphy" in url) GIPHY_JSON.toByteArray() else KLIPY_JSON.toByteArray() }
        val klipy = GifProvider.KLIPY.load("key/1", "cat dance", false, 0, "abc")
        assertEquals(listOf("dancing-cat"), klipy.results.map { it.id }, "the ad without files is skipped")
        assertEquals("https://static.klipy.com/sm.gif", klipy.results[0].previewUrl)
        assertEquals("https://static.klipy.com/md.gif", klipy.results[0].sendUrl)
        assertTrue(klipy.hasMore)
        assertEquals("https://api.klipy.com/api/v1/key%2F1/gifs/search?q=cat+dance&page=1&per_page=30&customer_id=abc&locale=US", requests.last())
        GifProvider.KLIPY.load("k", "", true, 1, "abc")
        assertTrue(requests.last().startsWith("https://api.klipy.com/api/v1/k/stickers/trending?page=2&"), requests.last())

        val giphy = GifProvider.GIPHY.load("gk", "cat", true, 1, "abc")
        assertEquals(listOf("g1"), giphy.results.map { it.id })
        assertEquals("https://media.giphy.com/small.gif", giphy.results[0].previewUrl)
        assertEquals("https://media.giphy.com/downsized.gif", giphy.results[0].sendUrl)
        assertEquals("https://giphy.com/gifs/g1", giphy.results[0].pageUrl)
        assertTrue(!giphy.hasMore, "31 of 31")
        assertTrue(requests.last().startsWith("https://api.giphy.com/v1/stickers/search?q=cat&"), requests.last())
        assertTrue(requests.last().endsWith("api_key=gk&limit=30&offset=30"), requests.last())
        GifProvider.GIPHY.onSent("gk", giphy.results[0], "cat", true, "abc")
        assertTrue(requests.last().startsWith("https://pingback.giphy.com/sent?x=1&ts="), requests.last())
        GifProvider.KLIPY.onSent("k", klipy.results[0], "cat dance", false, "abc")
        assertEquals("https://api.klipy.com/api/v1/k/gifs/share/dancing-cat", requests.last())
    }

    @Test
    fun gifTab() {
        val prefs = latinIME.prefs()
        prefs.edit { remove(Settings.PREF_GIF_KLIPY_KEY); remove(Settings.PREF_GIF_GIPHY_KEY) }
        GifHttp.fakeResponses = { url -> requests.add(url); if (url.endsWith(".gif")) GIF else KLIPY_JSON.toByteArray() }
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keyboardSwitcher.setEmojiKeyboard()
        idle()
        val tabs = keyboardSwitcher.emojiTabStrip as ViewGroup
        val gifTab = (0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.tag == EmojiCategory.Category.GIFS }
        assertEquals("GIFs and stickers", gifTab.contentDescription)
        assertTrue(gifTab.performClick())
        idle()
        val view = keyboardSwitcher.visibleKeyboardView as EmojiPalettesView
        val panel = view.findViewById<GifPanel>(R.id.gif_panel)
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.emoji_pager).visibility)

        // without a key nothing is loaded, the text says where to add one
        panel.selectTab(GifPanel.Tab.GIFS)
        idle()
        assertTrue(requests.isEmpty(), "nothing goes online without a key")
        assertTrue(panel.findTextView(latinIME.getString(R.string.gif_no_key)) != null)
        screenshot(inputView, "gif-no-key")

        // saved ones work offline, the first item adds own images
        val saved = SavedGifs.add(latinIME, GIF, "gif")
        panel.selectTab(GifPanel.Tab.SAVED)
        idle()
        val grid = panel.findGrid()
        assertEquals(2, grid.adapter!!.itemCount)
        assertTrue(requests.isEmpty())

        // with a key, typing a search shows the keyboard, enter searches
        prefs.edit { putString(Settings.PREF_GIF_KLIPY_KEY, " key ") }
        val sent = mutableListOf<InputContentInfoCompat>()
        val listener = object : KeyboardActionListener.Adapter() {
            override fun onContent(content: InputContentInfoCompat) { sent.add(content) }
        }
        panel.start(listener)
        panel.setTyping(true)
        assertEquals(View.VISIBLE, panel.inputKeyboard.view.visibility)
        "cat".forEach { panel.inputKeyboard.onCodeInput(it.code, -1, -1, false) }
        assertEquals("cat", panel.currentQuery)
        assertEquals(GifPanel.Tab.GIFS, panel.tab, "typing searches GIFs, not the saved ones")
        panel.inputKeyboard.onCodeInput(Constants.CODE_ENTER, -1, -1, false)
        waitFor({ "${requests} ${panel.allText()}" }) { grid.adapter!!.itemCount >= 1 }
        assertTrue(!panel.typing)
        assertEquals(View.INVISIBLE, panel.inputKeyboard.view.visibility)
        assertTrue(requests.any { it.startsWith("https://api.klipy.com/api/v1/key/gifs/search?q=cat&") }, requests.toString())
        grid.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        grid.layout(0, 0, 720, 600)
        screenshot(inputView, "gif-results")

        // tap sends the GIF to the app, as a file the app can read
        grid.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        waitFor { sent.isNotEmpty() }
        assertTrue(sent[0].description.hasMimeType("image/gif"))
        assertTrue(sent[0].contentUri.toString().startsWith("content://"))
        // sent GIFs are kept in the recents, sending one again does not load it again
        assertEquals(1, RecentGifs.list(latinIME).size)
        val gifLoads = requests.count { it.endsWith("md.gif") }
        grid.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        waitFor { sent.size == 2 }
        assertEquals(gifLoads, requests.count { it.endsWith("md.gif") })
        assertEquals(1, RecentGifs.list(latinIME).size)
        // long-press saves it
        grid.findViewHolderForAdapterPosition(0)!!.itemView.performLongClick()
        waitFor { SavedGifs.list(latinIME).size == 2 }
        // the recents tab works without internet
        GifHttp.fakeResponses = { throw java.io.IOException("offline") }
        panel.selectTab(GifPanel.Tab.RECENT)
        idle()
        assertEquals(1, grid.adapter!!.itemCount)
        grid.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        grid.layout(0, 0, 720, 600)
        grid.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        waitFor { sent.size == 3 }
        assertTrue(sent[2].contentUri.toString().contains("recent_gifs"))

        // saved: tap sends the file, long-press removes it
        panel.selectTab(GifPanel.Tab.SAVED)
        idle()
        assertEquals(3, grid.adapter!!.itemCount)
        grid.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        grid.layout(0, 0, 720, 600)
        grid.findViewHolderForAdapterPosition(2)!!.itemView.performLongClick()
        idle()
        assertTrue(!saved.exists())
        assertEquals(2, grid.adapter!!.itemCount)

        // leaving the tab gives the keys back to the emoji view, and the search is not kept
        val listenerField = helium314.keyboard.keyboard.PointerTracker::class.java.getDeclaredField("sListener").apply { isAccessible = true }
        val smileys = (0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.tag == EmojiCategory.Category.SMILEYS }
        assertTrue(smileys.performClick())
        assertTrue(gifTab.performClick())
        idle()
        panel.setTyping(true)
        assertEquals(panel.inputKeyboard, listenerField.get(null))
        "dog".forEach { panel.inputKeyboard.onCodeInput(it.code, -1, -1, false) }
        assertTrue(smileys.performClick())
        idle()
        assertEquals(View.GONE, panel.visibility)
        assertTrue(listenerField.get(null) != panel.inputKeyboard)
        assertEquals("", panel.currentQuery)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun View.allText(): String = if (this is android.widget.TextView) "[$text]"
        else if (this is ViewGroup) (0 until childCount).joinToString("") { getChildAt(it).allText() } else ""

    private fun waitFor(message: () -> String = { "" }, condition: () -> Boolean) {
        repeat(200) {
            idle()
            if (condition()) return
            Thread.sleep(20)
        }
        idle()
        assertTrue(condition(), "timed out " + message())
    }

    private fun View.findTextView(text: String): View? {
        if (this is android.widget.TextView && this.text.toString() == text && isShown) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findTextView(text)?.let { return it }
        return null
    }

    private fun View.findGrid(): RecyclerView {
        if (this is RecyclerView) return this
        (this as ViewGroup).let { for (i in 0 until childCount) runCatching { return getChildAt(i).findGrid() } }
        throw NoSuchElementException()
    }

    private fun screenshot(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/reports/clipboard-ui").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        // a red 1×1 GIF
        val GIF = byteArrayOf(0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 1, 0, 1, 0, 0x80.toByte(), 0, 0, 0xFF.toByte(), 0, 0,
            0, 0, 0, 0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 1, 0, 0x3B)

        const val KLIPY_JSON = """{"result":true,"data":{"current_page":1,"per_page":30,"has_next":true,"data":[
            {"id":1,"slug":"dancing-cat","title":"cat","type":"gif","file":{
              "hd":{"gif":{"url":"https://static.klipy.com/hd.gif","width":498,"height":280}},
              "md":{"gif":{"url":"https://static.klipy.com/md.gif","width":220,"height":124}},
              "sm":{"gif":{"url":"https://static.klipy.com/sm.gif","width":110,"height":62}}}},
            {"type":"ad","content":"<div></div>"}]}}"""

        const val GIPHY_JSON = """{"data":[{"type":"gif","id":"g1","url":"https://giphy.com/gifs/g1",
            "images":{"fixed_width_small":{"url":"https://media.giphy.com/small.gif","width":"100","height":"56"},
              "downsized":{"url":"https://media.giphy.com/downsized.gif"},"original":{"url":"https://media.giphy.com/original.gif"}},
            "analytics":{"onsent":{"url":"https://pingback.giphy.com/sent?x=1"}}}],
            "pagination":{"total_count":31,"count":1,"offset":30},"meta":{"status":200,"msg":"OK"}}"""
    }
}
