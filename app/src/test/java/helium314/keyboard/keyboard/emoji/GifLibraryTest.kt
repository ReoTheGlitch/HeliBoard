// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.app.Application
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** the library of everything the services returned, and its downloads */
@RunWith(RobolectricTestRunner::class)
class GifLibraryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var library: GifLibrary
    private val requests = mutableListOf<String>()

    @Before
    fun setUp() {
        library = GifLibrary.get(context)
        // the preferences are kept between tests
        context.prefs().edit { remove(Settings.PREF_GIF_LIBRARY_SAVE); remove(Settings.PREF_GIF_LIBRARY_WIFI_ONLY) }
        GifDownloader.pause = 0
        GifHttp.fakeResponses = { url -> synchronized(requests) { requests.add(url) }; url.toByteArray() }
    }

    @After
    fun tearDown() {
        GifDownloader.stop()
        GifHttp.fakeResponses = null
        GifLibrary.now = { System.currentTimeMillis() }
        library.close()
    }

    private fun gif(id: String, kind: GifKind = GifKind.GIFS, title: String = "") =
        GifResult(id, "https://m.example/$id/p.webp?x=1", "https://m.example/$id/s.gif", null, null, kind, "image/gif", title = title)

    @Test
    fun index() {
        library.add(GifProvider.KLIPY, listOf(gif("a", title = "Dancing Cat"), gif("b")), "Cat  Dance")
        library.add(GifProvider.KLIPY, listOf(gif("a")), "happy")
        library.add(GifProvider.KLIPY, listOf(gif("a"), gif("c", GifKind.STICKERS)), "") // trending: no search to keep
        library.add(GifProvider.GIPHY, listOf(gif("a")), "cat")
        // the same one is kept once, with all searches it was found for
        assertEquals(listOf("cat dance", "happy"), library.queries(GifProvider.KLIPY, GifKind.GIFS, "a"))
        assertEquals(4, library.stats().items)
        assertEquals("https://m.example/a/s.gif", library.entry(GifProvider.KLIPY, GifKind.GIFS, "a")!!.result.sendUrl)
        assertEquals(listOf("b", "a"), library.entries(GifProvider.KLIPY, GifKind.GIFS, listOf("b", "x", "a")).map { it.result.id })
        assertEquals(4, library.pending(10).size, "nothing downloaded yet")
    }

    @Test
    fun offlineSearch() {
        var time = 1000L
        GifLibrary.now = { time++ }
        library.add(GifProvider.KLIPY, listOf(gif("a", title = "Dancing Cat"), gif("b")), "cat dance")
        library.add(GifProvider.KLIPY, listOf(gif("c")), "good night")
        library.add(GifProvider.KLIPY, listOf(gif("d", GifKind.STICKERS)), "cat")
        library.add(GifProvider.GIPHY, listOf(gif("e")), "cat")
        fun ids(kind: GifKind?, q: String, downloaded: Boolean = false) =
            library.search(GifProvider.KLIPY, kind, q, downloaded).map { it.result.id }
        // all words, in any order, from the searches or the title; never from the other service
        assertEquals(listOf("b", "a"), ids(GifKind.GIFS, "Dance  CAT"))
        assertEquals(listOf("a"), ids(GifKind.GIFS, "dancing"))
        assertEquals(listOf("d", "b", "a"), ids(null, "cat"))
        assertEquals(listOf("c"), ids(GifKind.GIFS, "nig"))
        assertEquals(emptyList(), ids(GifKind.GIFS, "cat 100%"))
        assertEquals(listOf("c", "b", "a"), ids(GifKind.GIFS, ""))
        // when offline only the ones with a downloaded preview can be shown
        assertEquals(emptyList(), ids(GifKind.GIFS, "cat", downloaded = true))
        runBlocking { GifDownloader.run(context) }
        assertEquals(listOf("b", "a"), ids(GifKind.GIFS, "cat", downloaded = true))
    }

    @Test
    fun downloads() {
        library.add(GifProvider.KLIPY, listOf(gif("a"), gif("b", GifKind.CLIPS)), "x")
        library.add(GifProvider.KLIPY, listOf(gif("a")), "y") // added again: downloaded once
        runBlocking { GifDownloader.run(context) }
        assertEquals(4, requests.size, requests.toString())
        val a = library.entry(GifProvider.KLIPY, GifKind.GIFS, "a")!!
        assertEquals("https://m.example/a/p.webp?x=1", a.previewFile!!.readText())
        assertTrue(a.previewFile!!.name.endsWith(".preview.webp"), a.previewFile!!.name)
        assertEquals("https://m.example/a/s.gif", a.sendFile!!.readText())
        assertEquals(0, library.pending(10).size)
        // nothing is loaded again
        runBlocking { GifDownloader.run(context) }
        assertEquals(4, requests.size)
        assertEquals(2, library.stats().items)
        assertEquals(4, library.stats().files)
        assertTrue(library.stats().bytes > 0)
    }

    @Test
    fun failedDownloads() {
        library.add(GifProvider.GIPHY, listOf(gif("a"), gif("b")), "x")
        GifHttp.fakeResponses = { url -> if ("/a/" in url) throw GifHttpException("HTTP 404") else url.toByteArray() }
        // a failing one doesn't stop the others, and is tried a few times only
        repeat(GifLibrary.MAX_TRIES + 1) { runBlocking { GifDownloader.run(context) } }
        assertEquals(null, library.entry(GifProvider.GIPHY, GifKind.GIFS, "a")!!.previewFile)
        assertTrue(library.entry(GifProvider.GIPHY, GifKind.GIFS, "b")!!.sendFile!!.exists())
        assertEquals(0, library.pending(10).size)
    }

    @Test
    fun noConnectionIsNotAFailedDownload() {
        library.add(GifProvider.GIPHY, listOf(gif("a")), "x")
        GifHttp.fakeResponses = { throw java.io.IOException("no connection") }
        repeat(GifLibrary.MAX_TRIES + 1) { runBlocking { GifDownloader.run(context) } }
        assertEquals(1, library.pending(10).size)
        GifHttp.fakeResponses = { it.toByteArray() }
        runBlocking { GifDownloader.run(context) }
        assertEquals(0, library.pending(10).size)
    }

    @Test
    fun unreachableOnesDontBlockTheOthers() {
        library.add(GifProvider.GIPHY, List(30) { gif("ok$it") }, "x")
        library.add(GifProvider.GIPHY, List(12) { gif("blocked$it") }, "y")
        GifHttp.fakeResponses = { url -> if ("blocked" in url) throw java.io.IOException("blocked") else url.toByteArray() }
        repeat(5) { runBlocking { GifDownloader.run(context) } }
        assertTrue((0 until 30).all { library.entry(GifProvider.GIPHY, GifKind.GIFS, "ok$it")!!.sendFile != null })
        assertEquals(12, library.pending(100).size, "tried again later")
    }

    @Test
    fun eachGifHasItsOwnRecentFile() {
        fun name(id: String) = RecentGifs.fileFor(context, GifProvider.KLIPY, id).name
        assertEquals("klipy-dancing-cat_1.gif", name("dancing-cat_1"))
        assertTrue(name("猫猫") != name("犬犬"))
        assertTrue(name("a".repeat(80) + "1") != name("a".repeat(80) + "2"))
    }

    @Test
    fun settings() {
        val prefs = context.prefs()
        assertTrue(GifLibrary.enabled(context), "on by default")
        assertTrue(GifDownloader.networkAllowed(context), "any network by default")
        prefs.edit { putBoolean(Settings.PREF_GIF_LIBRARY_SAVE, false) }
        assertTrue(!GifLibrary.enabled(context))
        // turned off: nothing is downloaded
        library.add(GifProvider.KLIPY, listOf(gif("a")), "x")
        runBlocking { GifDownloader.run(context) }
        assertEquals(0, requests.size)
        prefs.edit { putBoolean(Settings.PREF_GIF_LIBRARY_SAVE, true); putBoolean(Settings.PREF_GIF_LIBRARY_WIFI_ONLY, true) }
        val shadow = org.robolectric.Shadows.shadowOf(context.getSystemService(android.net.ConnectivityManager::class.java))
        shadow.setDefaultNetworkActive(true)
        @Suppress("DEPRECATION")
        shadow.setActiveNetworkInfo(org.robolectric.shadows.ShadowNetworkInfo.newInstance(android.net.NetworkInfo.DetailedState.CONNECTED,
            android.net.ConnectivityManager.TYPE_MOBILE, 0, true, android.net.NetworkInfo.State.CONNECTED))
        assertTrue(!GifDownloader.networkAllowed(context), "mobile data is metered")
        prefs.edit { remove(Settings.PREF_GIF_LIBRARY_WIFI_ONLY) }
        assertTrue(GifDownloader.networkAllowed(context))
        shadow.setActiveNetworkInfo(null)
        assertTrue(!GifDownloader.networkAllowed(context), "nothing without a connection")
    }

    @Test
    fun deleteKeepsSavedAndRecent() {
        val saved = SavedGifs.add(context, GifPanelTest.GIF, "gif")
        val recent = RecentGifs.fileFor(context, GifProvider.KLIPY, "a").apply { writeBytes(GifPanelTest.GIF) }
        library.add(GifProvider.KLIPY, listOf(gif("a")), "x")
        runBlocking { GifDownloader.run(context) }
        assertEquals(2, library.stats().files)
        library.clear()
        assertEquals(0, library.stats().items)
        assertEquals(0, library.stats().files)
        assertTrue(saved.exists() && recent.exists())
        // works again after deleting
        library.add(GifProvider.KLIPY, listOf(gif("b")), "x")
        assertEquals(1, library.stats().items)
    }
}
