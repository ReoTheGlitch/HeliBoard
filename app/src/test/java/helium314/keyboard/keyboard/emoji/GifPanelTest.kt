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
import org.junit.Before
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

    @Before
    fun setUp() {
        // FileProvider keeps the folders of the first test that used it, each test has other ones
        androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
            .let { (it.get(null) as MutableMap<*, *>).clear() }
    }

    @After
    fun tearDown() {
        GifHttp.fakeResponses = null
    }

    @Test
    fun parsesKlipyAndGiphy() {
        GifHttp.fakeResponses = { url -> requests.add(url); if ("giphy" in url) GIPHY_JSON.toByteArray() else KLIPY_JSON.toByteArray() }
        val klipy = GifProvider.KLIPY.load("key/1", GifKind.GIFS, "cat dance", 0, "abc")
        assertEquals(listOf("dancing-cat"), klipy.results.map { it.id }, "the ad without files is skipped")
        assertEquals("https://static.klipy.com/sm.gif", klipy.results[0].previewUrl)
        assertEquals("https://static.klipy.com/md.gif", klipy.results[0].sendUrl)
        assertTrue(klipy.hasMore)
        assertEquals("https://api.klipy.com/api/v1/key%2F1/gifs/search?q=cat+dance&page=1&per_page=50&customer_id=abc&locale=US&content_filter=off", requests.last())
        GifProvider.KLIPY.load("k", GifKind.STICKERS, "", 1, "abc")
        assertTrue(requests.last().startsWith("https://api.klipy.com/api/v1/k/stickers/trending?page=2&"), requests.last())

        val giphy = GifProvider.GIPHY.load("gk", GifKind.STICKERS, "cat", 1, "abc")
        assertEquals(listOf("g1"), giphy.results.map { it.id })
        assertEquals("https://media.giphy.com/small.gif", giphy.results[0].previewUrl)
        assertEquals("https://media.giphy.com/downsized.gif", giphy.results[0].sendUrl)
        assertEquals("https://giphy.com/gifs/g1", giphy.results[0].pageUrl)
        assertTrue(!giphy.hasMore, "31 of 31")
        assertTrue(requests.last().startsWith("https://api.giphy.com/v1/stickers/search?q=cat&"), requests.last())
        assertTrue(requests.last().endsWith("&rating=r&api_key=gk&limit=50&offset=50"), requests.last())
        GifProvider.GIPHY.onSent("gk", giphy.results[0], "cat", "abc")
        assertTrue(requests.last().startsWith("https://pingback.giphy.com/sent?x=1&ts="), requests.last())
        assertTrue(requests.last().endsWith("&customer_id=abc"), requests.last())
        GifProvider.KLIPY.onSent("k", klipy.results[0], "cat dance", "abc")
        assertEquals("https://api.klipy.com/api/v1/k/gifs/share/dancing-cat", requests.last())
    }

    @Test
    fun gifTab() {
        val prefs = latinIME.prefs()
        prefs.edit { remove(Settings.PREF_GIF_KLIPY_KEY); remove(Settings.PREF_GIF_GIPHY_KEY) }
        // the library has its own test, its downloads would be counted here
        prefs.edit { putBoolean(Settings.PREF_GIF_LIBRARY_SAVE, false) }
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
        // held once, then the panel is closed: holding it once later does not remove it
        repeat(2) {
            grid.findViewHolderForAdapterPosition(0)!!.itemView.performLongClick()
            idle()
            assertEquals(1, RecentGifs.list(latinIME).size)
            panel.stop()
            panel.start(listener)
            idle()
            assertEquals(GifPanel.Tab.RECENT, panel.tab)
            grid.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
            grid.layout(0, 0, 720, 600)
        }

        // saved: tap sends the file, holding it twice removes it (a tap in between keeps it)
        panel.selectTab(GifPanel.Tab.SAVED)
        idle()
        assertEquals(3, grid.adapter!!.itemCount)
        grid.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        grid.layout(0, 0, 720, 600)
        val sentBefore = sent.size
        grid.findViewHolderForAdapterPosition(2)!!.itemView.performLongClick()
        idle()
        assertTrue(saved.exists())
        grid.findViewHolderForAdapterPosition(2)!!.itemView.performClick() // keeps it, sends nothing
        idle()
        assertEquals(sentBefore, sent.size)
        grid.findViewHolderForAdapterPosition(2)!!.itemView.performLongClick()
        idle()
        assertTrue(saved.exists())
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

    @Test
    fun libraryAndClips() {
        val prefs = latinIME.prefs()
        prefs.edit {
            putString(Settings.PREF_GIF_KLIPY_KEY, "key"); remove(Settings.PREF_GIF_GIPHY_KEY); remove(Settings.PREF_GIF_TAB)
            remove(Settings.PREF_GIF_LIBRARY_SAVE); remove(Settings.PREF_GIF_LIBRARY_WIFI_ONLY)
        }
        GifDownloader.pause = 0
        GifSource.resetPauses()
        val online: (String) -> ByteArray = { url ->
            synchronized(requests) { requests.add(url) }
            when {
                url.substringBefore('?').let { it.endsWith(".gif") || it.endsWith(".webp") || it.endsWith(".mp4") } -> GIF
                "/clips/" in url -> GifApiTest.KLIPY_CLIPS.toByteArray()
                else -> KLIPY_JSON.toByteArray()
            }
        }
        GifHttp.fakeResponses = online
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keyboardSwitcher.setEmojiKeyboard()
        idle()
        val tabs = keyboardSwitcher.emojiTabStrip as ViewGroup
        assertTrue((0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.tag == EmojiCategory.Category.GIFS }.performClick())
        idle()
        val panel = (keyboardSwitcher.visibleKeyboardView as EmojiPalettesView).findViewById<GifPanel>(R.id.gif_panel)
        val sent = mutableListOf<InputContentInfoCompat>()
        panel.start(object : KeyboardActionListener.Adapter() {
            override fun onContent(content: InputContentInfoCompat) { sent.add(content) }
        })
        panel.acceptedMimeTypes = { arrayOf("image/gif", "image/png") }
        val grid = panel.findGrid()
        fun layout() {
            grid.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
            grid.layout(0, 0, 720, 900)
        }
        val library = GifLibrary.get(latinIME)
        library.clear() // the other tests searched too

        // a search: the results go into the library and are downloaded in the background
        panel.searchFor("cat")
        waitFor({ "${grid.adapter!!.itemCount} $requests" + panel.allText() }) { grid.adapter!!.itemCount == 1 && synchronized(requests) { requests.any { "/search?q=cat&" in it } } }
        waitFor({ "${library.pending(10).size} $requests" }) { library.pending(10).isEmpty() && !GifDownloader.running }
        assertEquals(1, library.stats().items)
        assertEquals(2, library.stats().files)
        // the same search again: no request
        val searches = synchronized(requests) { requests.count { "/search?" in it } }
        panel.searchFor("cat")
        waitFor { grid.adapter!!.itemCount == 1 }
        assertEquals(searches, requests.count { "/search?" in it })

        // offline and the search is old: the saved results, with a note
        GifHttp.fakeResponses = { throw java.io.IOException("offline") }
        val now = System.currentTimeMillis()
        GifLibrary.now = { now + 8 * 24 * GifSource.HOUR }
        try {
            panel.searchFor("cat")
            waitFor({ panel.allText() }) { panel.allText().contains(latinIME.getString(R.string.gif_saved_results_offline)) }
            assertEquals(2, grid.adapter!!.itemCount, "the note and the GIF")
        } finally {
            GifLibrary.now = { System.currentTimeMillis() }
        }

        // the library tab, also offline; tap sends the downloaded file
        panel.selectTab(GifPanel.Tab.LIBRARY)
        waitFor({ panel.allText() }) { grid.adapter!!.itemCount == 1 }
        layout()
        grid.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        waitFor { sent.size == 1 }
        assertTrue(sent[0].description.hasMimeType("image/gif"))
        panel.searchFor("nothing")
        waitFor { panel.allText().contains(latinIME.getString(R.string.gif_no_results)) }
        assertEquals(GifPanel.Tab.LIBRARY, panel.tab, "the library is searched")

        // a clip goes as GIF to an app that takes no videos, and as video to one that does
        GifHttp.fakeResponses = online
        panel.searchFor("")
        panel.selectTab(GifPanel.Tab.CLIPS)
        waitFor({ panel.allText() + requests }) { grid.adapter!!.itemCount == 1 }
        assertTrue(requests.any { it.startsWith("https://api.klipy.com/api/v1/key/clips/trending?") })
        layout()
        grid.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        waitFor { sent.size == 2 }
        assertTrue(sent[1].description.hasMimeType("image/gif"))
        panel.acceptedMimeTypes = { arrayOf("image/*", "video/mp4") }
        grid.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        waitFor { sent.size == 3 }
        assertTrue(sent[2].description.hasMimeType("video/mp4"))
        waitFor { synchronized(requests) { requests.any { it == "https://api.klipy.com/api/v1/key/clips/share/they-love-me-spider-man" } } }
        prefs.edit { remove(Settings.PREF_GIF_TAB) }
    }

    @Test
    fun stickerPacks() {
        val id = "9b3dc73b241dd5809e2d92fd8509eff7"
        val key = "213e27f3e8b28158a9b4b83caf15adf61e93c2764d0e84869f37f7f9208e48ab"
        assertEquals(id to key, StickerPacks.parseSignalLink("look https://signal.art/addstickers/#pack_id=$id&pack_key=$key"))
        assertEquals(id to key, StickerPacks.parseSignalLink("sgnl://addstickers/?pack_id=$id&pack_key=$key"))
        assertEquals(null, StickerPacks.parseSignalLink("https://signal.art/addstickers/#pack_id=$id"))

        // a Signal pack: the manifest and the stickers are encrypted with keys from the pack key
        val manifest = proto(1, "Cats".toByteArray()) + proto(2, "Me".toByteArray()) +
            proto(3, byteArrayOf(8, 0)) + proto(4, byteArrayOf(8, 0, 0x12, 1, 0x41)) + proto(4, byteArrayOf(8, 1))
        GifHttp.fakeResponses = { url ->
            requests.add(url)
            when {
                url.endsWith("/manifest.proto") -> signalEncrypt(manifest, key)
                url.endsWith("/full/0") -> signalEncrypt(GIF, key)
                url.endsWith("/full/1") -> signalEncrypt(WEBP, key)
                else -> throw java.io.IOException(url)
            }
        }
        val pack = StickerPacks.installSignal(latinIME, id, key)
        assertEquals("https://cdn-ca.signal.org/stickers/$id/manifest.proto", requests.first())
        assertEquals("Cats", pack.title)
        assertEquals("Me", pack.author)
        assertEquals(listOf("000.gif", "001.webp"), pack.stickers.map { it.name })
        assertTrue(runCatching { StickerPacks.installSignal(latinIME, id, key.replace('2', '3')) }.isFailure, "wrong key")

        // a WhatsApp pack file, the tray icon is not a sticker
        val zip = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zip).use { out ->
            listOf("title.txt" to "Dogs".toByteArray(), "tray.png" to PNG, "tray_icon.png" to PNG, "icon.png" to PNG, "1.webp" to WEBP, "../2.png" to PNG, "betrayal.png" to PNG, "iconic.gif" to GIF, "x.txt" to "hi".toByteArray())
                .forEach { (name, bytes) -> out.putNextEntry(java.util.zip.ZipEntry(name)); out.write(bytes); out.closeEntry() }
        }
        val dogs = StickerPacks.importZip(latinIME, zip.toByteArray().inputStream(), "dogs file")
        assertEquals("Dogs", dogs.title)
        assertEquals(listOf("000.webp", "001.png", "002.png", "003.gif"), dogs.stickers.map { it.name })
        assertEquals(listOf("Dogs", "Cats"), StickerPacks.list(latinIME).map { it.title })

        // the saved tab shows each pack with its title
        val inputView = keyboardSwitcher.onCreateInputView(latinIME, false)
        keyboardSwitcher.reloadMainKeyboard()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inputView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keyboardSwitcher.setEmojiKeyboard()
        idle()
        val tabs = keyboardSwitcher.emojiTabStrip as ViewGroup
        assertTrue((0 until tabs.childCount).map { tabs.getChildAt(it) }.first { it.tag == EmojiCategory.Category.GIFS }.performClick())
        idle()
        val panel = (keyboardSwitcher.visibleKeyboardView as EmojiPalettesView).findViewById<GifPanel>(R.id.gif_panel)
        val sent = mutableListOf<InputContentInfoCompat>()
        panel.start(object : KeyboardActionListener.Adapter() {
            override fun onContent(content: InputContentInfoCompat) { sent.add(content) }
        })
        panel.selectTab(GifPanel.Tab.SAVED)
        idle()
        val grid = panel.findGrid()
        assertEquals(1 + 5 + 3, grid.adapter!!.itemCount, "add, Dogs with 4, Cats with 2")
        grid.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
        grid.layout(0, 0, 720, 900)
        assertTrue(panel.allText().contains("Dogs"), panel.allText())
        assertTrue(panel.allText().contains("Cats  ·  Me"), panel.allText())
        screenshot(inputView, "sticker-packs")
        // a sticker is sent as webp and shows up in the recents
        grid.findViewHolderForAdapterPosition(2)!!.itemView.performClick()
        waitFor({ "${sent.size} ${RecentGifs.list(latinIME)} ${grid.findViewHolderForAdapterPosition(2)?.itemView}" }) { sent.isNotEmpty() && RecentGifs.list(latinIME).isNotEmpty() }
        assertTrue(sent[0].description.hasMimeType("image/webp"))
        assertTrue(sent[0].contentUri.toString().contains("sticker_packs"), sent[0].contentUri.toString())
        // removing a pack needs two taps
        val header = grid.findViewHolderForAdapterPosition(1)!!.itemView as ViewGroup
        header.getChildAt(1).performClick()
        idle()
        assertEquals(2, StickerPacks.list(latinIME).size)
        (grid.findViewHolderForAdapterPosition(1)!!.itemView as ViewGroup).getChildAt(1).performClick()
        idle()
        assertEquals(listOf("Cats"), StickerPacks.list(latinIME).map { it.title })
        assertEquals(1 + 3, grid.adapter!!.itemCount)
    }

    private fun proto(field: Int, bytes: ByteArray) = byteArrayOf((field shl 3 or 2).toByte(), bytes.size.toByte()) + bytes

    private fun signalEncrypt(data: ByteArray, packKey: String): ByteArray {
        fun hmac(k: ByteArray, d: ByteArray) = javax.crypto.Mac.getInstance("HmacSHA256")
            .apply { init(javax.crypto.spec.SecretKeySpec(k, "HmacSHA256")) }.doFinal(d)
        val ikm = ByteArray(32) { packKey.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val prk = hmac(ByteArray(32), ikm)
        val aes = hmac(prk, "Sticker Pack".toByteArray() + 1)
        val mac = hmac(prk, aes + "Sticker Pack".toByteArray() + 2)
        val iv = ByteArray(16) { it.toByte() }
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(aes, "AES"), javax.crypto.spec.IvParameterSpec(iv))
        val body = iv + cipher.doFinal(data)
        return body + hmac(mac, body)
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

        val WEBP = "RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()
        val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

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
