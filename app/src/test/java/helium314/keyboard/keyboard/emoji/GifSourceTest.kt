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
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** the kept answers of the services, when they are asked again, and what is shown when they can't be asked */
@RunWith(RobolectricTestRunner::class)
class GifSourceTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val requests = mutableListOf<String>()
    private var time = 1_000_000_000L
    /** what the fake service answers to API requests; media files are their url */
    private var answer: (String) -> ByteArray = { KLIPY_PAGE.toByteArray() }

    @Before
    fun setUp() {
        context.prefs().edit { remove(Settings.PREF_GIF_LIBRARY_SAVE); remove(Settings.PREF_GIF_LIBRARY_WIFI_ONLY) }
        GifLibrary.now = { time }
        GifSource.resetPauses()
        GifDownloader.pause = 0
        GifHttp.fakeResponses = { url ->
            if (url.startsWith("https://media")) url.toByteArray()
            else { requests.add(url); answer(url) }
        }
    }

    @After
    fun tearDown() {
        GifHttp.fakeResponses = null
        GifLibrary.now = { System.currentTimeMillis() }
        GifSource.resetPauses()
        GifLibrary.get(context).close()
    }

    private fun load(query: String, page: Int = 0, kind: GifKind = GifKind.GIFS, remember: Boolean = true) =
        GifSource.load(context, GifProvider.KLIPY, "k", kind, query, page, "c", remember)

    @Test
    fun searchIsKept() {
        val first = load("Cat")
        assertEquals(GifSource.Origin.LIVE, first.origin)
        assertEquals(listOf("a", "b"), first.page.results.map { it.id })
        assertEquals(1, requests.size)
        // the same search, also written otherwise, is shown without asking
        time += 6 * 24 * GifSource.HOUR
        val again = load(" cat ")
        assertEquals(GifSource.Origin.CACHED, again.origin)
        assertEquals(listOf("a", "b"), again.page.results.map { it.id })
        assertTrue(again.page.hasMore)
        assertEquals("https://media.klipy/b/send.gif", again.page.results[1].sendUrl)
        assertEquals(1, requests.size)
        // other kinds and pages are asked for
        load("cat", page = 1)
        load("cat", kind = GifKind.STICKERS)
        assertEquals(3, requests.size)
        // after a week the search is made again
        time += 2 * 24 * GifSource.HOUR
        assertEquals(GifSource.Origin.LIVE, load("cat").origin)
        assertEquals(4, requests.size)
        assertEquals(1, GifLibrary.get(context).callsToday()[GifProvider.KLIPY], "the others were on other days")
    }

    @Test
    fun trendingIsKeptOneDay() {
        load("")
        time += 23 * GifSource.HOUR
        assertEquals(GifSource.Origin.CACHED, load("").origin)
        time += 2 * GifSource.HOUR
        assertEquals(GifSource.Origin.LIVE, load("").origin)
        assertEquals(2, requests.size)
    }

    @Test
    fun incognitoKeepsNothing() {
        load("cat", remember = false)
        load("cat", remember = false)
        assertEquals(2, requests.size)
        assertEquals(0, GifLibrary.get(context).stats().items)
    }

    @Test
    fun rateLimit() {
        load("cat")
        time += 30 * 24 * GifSource.HOUR
        answer = { throw GifRateLimitException() }
        // the old answer is shown, with the reason
        val old = load("cat")
        assertEquals(GifSource.Origin.STALE, old.origin)
        assertTrue(old.error is GifRateLimitException)
        assertEquals(listOf("a", "b"), old.page.results.map { it.id })
        assertEquals(2, requests.size)
        // a search that was not made: the library is searched, also for ones without files
        val other = load("dancing")
        assertEquals(GifSource.Origin.OFFLINE, other.origin)
        assertEquals(listOf("b"), other.page.results.map { it.id }, "by its title")
        assertTrue(!other.page.hasMore)
        // the service is not asked again for a while
        assertEquals(2, requests.size)
        assertFailsWith<GifRateLimitException> { load("nothing like it") }
        assertEquals(2, requests.size)
        time += GifSource.RATE_LIMIT_PAUSE + 1
        answer = { KLIPY_PAGE.toByteArray() }
        assertEquals(GifSource.Origin.LIVE, load("nothing like it").origin)
    }

    @Test
    fun offline() {
        load("cat dance")
        answer = { throw IOException("no connection") }
        // without connection only downloaded ones can be shown
        assertFailsWith<IOException> { load("cat") }
        runBlocking { GifDownloader.run(context) }
        val found = load("cat")
        assertEquals(GifSource.Origin.OFFLINE, found.origin)
        assertEquals(setOf("a", "b"), found.page.results.map { it.id }.toSet())
        // only from the service that is searched, and not for more pages
        assertFailsWith<IOException> { GifSource.load(context, GifProvider.GIPHY, "k", GifKind.GIFS, "cat", 0, "c", true) }
        assertFailsWith<IOException> { load("cat", page = 1) }
        // a key that is not accepted is told, not hidden by saved results
        answer = { throw GifKeyException() }
        time += 30 * 24 * GifSource.HOUR
        assertFailsWith<GifKeyException> { load("cat dance") }
    }

    @Test
    fun deletedLibrary() {
        load("cat")
        GifLibrary.get(context).clear()
        // the kept answer went with the library
        assertEquals(GifSource.Origin.LIVE, load("cat").origin)
        assertEquals(2, requests.size)
    }

    @Test
    fun terms() {
        answer = { """{"result":true,"data":["hello","heart"]}""".toByteArray() }
        fun terms(which: GifSource.Terms, q: String = "", kind: GifKind = GifKind.GIFS) =
            GifSource.terms(context, GifProvider.KLIPY, "k", which, kind, q, true)
        assertEquals(listOf("hello", "heart"), terms(GifSource.Terms.AUTOCOMPLETE, "he"))
        assertEquals(listOf("hello", "heart"), terms(GifSource.Terms.AUTOCOMPLETE, "He "))
        assertEquals(1, requests.size)
        assertEquals("https://api.klipy.com/api/v1/k/autocomplete/he?limit=20", requests[0])
        answer = { """{"result":true,"data":{"categories":[{"category":"Smile","query":"smile"}]}}""".toByteArray() }
        assertEquals(listOf("smile"), terms(GifSource.Terms.CATEGORIES, kind = GifKind.CLIPS))
        assertEquals("https://api.klipy.com/api/v1/k/clips/categories?locale=en_US", requests.last())
        answer = { throw IOException() }
        assertEquals(emptyList(), terms(GifSource.Terms.TRENDING))
        // old ones are better than none
        time += 30 * 24 * GifSource.HOUR
        assertEquals(listOf("smile"), terms(GifSource.Terms.CATEGORIES, kind = GifKind.CLIPS))
        assertEquals(emptyList(), GifSource.terms(context, GifProvider.GIPHY, "k", GifSource.Terms.CATEGORIES, GifKind.CLIPS, "", true),
            "GIPHY has categories only for GIFs")
    }

    @Test
    fun callsAreCounted() {
        load("cat")
        GifSource.onSent(context, GifProvider.KLIPY, "k", load("cat").page.results[0], "cat", "c")
        GifSource.load(context, GifProvider.GIPHY, "k", GifKind.GIFS, "x", 0, "c", true).let { }
        val calls = GifLibrary.get(context).callsToday()
        assertEquals(2, calls[GifProvider.KLIPY])
        assertEquals(1, calls[GifProvider.GIPHY])
        time += 24 * GifSource.HOUR
        assertEquals(null, GifLibrary.get(context).callsToday()[GifProvider.KLIPY], "a new day")
    }

    companion object {
        const val KLIPY_PAGE = """{"result":true,"data":{"current_page":1,"per_page":50,"has_next":true,"data":[
            {"id":1,"slug":"a","title":"Cat","type":"gif","file":{"md":{"gif":{"url":"https://media.klipy/a/send.gif"}},
              "sm":{"webp":{"url":"https://media.klipy/a/preview.webp"}}}},
            {"id":2,"slug":"b","title":"Dancing","type":"gif","file":{"md":{"gif":{"url":"https://media.klipy/b/send.gif"}},
              "sm":{"webp":{"url":"https://media.klipy/b/preview.webp"}}}}]}}"""
    }
}
