// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** the requests to KLIPY and GIPHY, and reading their answers; the JSON is shortened from the samples in their docs */
@RunWith(RobolectricTestRunner::class)
class GifApiTest {
    @After
    fun tearDown() {
        GifHttp.fakeResponses = null
    }

    @Test
    fun klipyUrls() {
        val k = GifProvider.KLIPY
        assertEquals("https://api.klipy.com/api/v1/k/clips/search?q=good+night&page=1&per_page=50&customer_id=c&locale=US&content_filter=off",
            k.pageUrl("k", GifKind.CLIPS, "good night", 0, "c"))
        assertEquals("https://api.klipy.com/api/v1/k/static-memes/trending?page=3&per_page=50&customer_id=c&locale=US&content_filter=off",
            k.pageUrl("k", GifKind.MEMES, "", 2, "c"))
        assertEquals("https://api.klipy.com/api/v1/k/autocomplete/he%20he?limit=20", k.autocompleteUrl("k", "he he"))
        assertEquals("https://api.klipy.com/api/v1/k/search-suggestions/hello?limit=20", k.relatedUrl("k", "hello"))
        assertEquals("https://api.klipy.com/v2/trending_terms?key=k&country=US&locale=en_US&limit=20", k.trendingTermsUrl("k"))
        assertEquals("https://api.klipy.com/api/v1/k/static-memes/categories?locale=en_US", k.categoriesUrl("k", GifKind.MEMES))
        assertFailsWith<IllegalArgumentException> { k.pageUrl("k", GifKind.EMOJI, "", 0, "c") }
        assertTrue(!k.canSearch(GifKind.EMOJI))
        assertTrue(k.canSearch(GifKind.CLIPS))
    }

    @Test
    fun giphyUrls() {
        val g = GifProvider.GIPHY
        assertEquals("https://api.giphy.com/v1/clips/trending?rating=r&api_key=k&limit=50&offset=0", g.pageUrl("k", GifKind.CLIPS, "", 0, "c"))
        assertEquals("https://api.giphy.com/v1/clips/search?q=hi+there&lang=en&rating=r&api_key=k&limit=50&offset=100",
            g.pageUrl("k", GifKind.CLIPS, "hi there", 2, "c"))
        assertEquals("https://api.giphy.com/v2/emoji?api_key=k&limit=50&offset=50", g.pageUrl("k", GifKind.EMOJI, "", 1, "c"))
        assertEquals("https://api.giphy.com/v1/gifs/trending?rating=r&api_key=k&limit=50&offset=0", g.pageUrl("k", GifKind.GIFS, "", 0, "c"))
        assertEquals("https://api.giphy.com/v1/trending/searches?api_key=k", g.trendingTermsUrl("k"))
        assertEquals("https://api.giphy.com/v1/gifs/search/tags?api_key=k&q=lo&limit=20", g.autocompleteUrl("k", "lo"))
        assertEquals("https://api.giphy.com/v1/tags/related/good%20night?api_key=k", g.relatedUrl("k", "good night"))
        assertEquals("https://api.giphy.com/v1/gifs/categories?api_key=k", g.categoriesUrl("k", GifKind.GIFS))
        assertEquals(null, g.categoriesUrl("k", GifKind.CLIPS))
        // search terms are at most 50 letters
        assertTrue("q=${"a".repeat(50)}&" in g.pageUrl("k", GifKind.GIFS, "a".repeat(60), 0, "c"))
        assertFailsWith<IllegalArgumentException> { g.pageUrl("k", GifKind.MEMES, "", 0, "c") }
    }

    @Test
    fun klipyKinds() {
        val clip = GifProvider.KLIPY.parsePage(GifKind.CLIPS, "x", 0, KLIPY_CLIPS.toByteArray()).results.single()
        assertEquals("they-love-me-spider-man", clip.id)
        assertEquals("https://static.klipy.com/ii/d0/QO60JGjF.mp4", clip.sendUrl)
        assertEquals("video/mp4", clip.sendMimeType)
        assertEquals("https://static.klipy.com/ii/d0/TyGnppPI.webp", clip.previewUrl)
        assertEquals("https://klipy.com/clips/they-love-me-spider-man", clip.pageUrl)
        assertEquals(GifKind.CLIPS, clip.kind)
        // an app that takes no videos gets the GIF of the clip
        assertEquals("https://static.klipy.com/ii/d0/adW975M3.gif" to "image/gif", clip.format(arrayOf("image/*")))
        assertEquals(clip.sendUrl to "video/mp4", clip.format(arrayOf("image/gif", "video/mp4")))
        assertEquals(clip.sendUrl to "video/mp4", clip.format(emptyArray()))

        val meme = GifProvider.KLIPY.parsePage(GifKind.MEMES, "", 0, KLIPY_MEMES.toByteArray())
        assertTrue(meme.hasMore)
        assertEquals("https://static.klipy.com/ii/b3/JHXhEq0S.png", meme.results.single().sendUrl)
        assertEquals("image/png", meme.results.single().sendMimeType)
        assertEquals("https://static.klipy.com/ii/b3/bThosuyc.webp", meme.results.single().previewUrl)

        val sticker = GifProvider.KLIPY.parsePage(GifKind.STICKERS, "", 0, KLIPY_STICKERS.toByteArray()).results.single()
        assertEquals("https://static.klipy.com/ii/ff/SG2K9FPA.webp", sticker.sendUrl)
        assertEquals("image/webp", sticker.sendMimeType)
        assertEquals("https://static.klipy.com/ii/ff/Banizfo4.gif" to "image/gif", sticker.format(arrayOf("image/gif", "image/png")))

        assertEquals(listOf("smile", "high five"), GifProvider.KLIPY.parseCategories(KLIPY_CATEGORIES.toByteArray()))
        assertEquals(listOf("hello", "heart", "he he"), GifProvider.KLIPY.parseTerms(KLIPY_AUTOCOMPLETE.toByteArray()))
        assertEquals(listOf("happy hanukkah", "december"), GifProvider.KLIPY.parseTerms(KLIPY_TRENDING_TERMS.toByteArray()))
    }

    @Test
    fun giphyKinds() {
        val clip = GifProvider.GIPHY.parsePage(GifKind.CLIPS, "", 0, GIPHY_CLIPS.toByteArray()).results.single()
        assertEquals("https://media.giphy.com/clip/480p.mp4", clip.sendUrl)
        assertEquals("video/mp4", clip.sendMimeType)
        assertEquals("https://media.giphy.com/clip/small.webp", clip.previewUrl)
        assertEquals("https://media.giphy.com/clip/downsized.gif", clip.altUrl)
        assertEquals("https://pingback.giphy.com/sent?c=1", clip.onSentUrl)

        val emoji = GifProvider.GIPHY.parsePage(GifKind.EMOJI, "", 0, GIPHY_EMOJI.toByteArray())
        assertEquals("https://media.giphy.com/e/original.webp", emoji.results.single().sendUrl)
        assertEquals("image/webp", emoji.results.single().sendMimeType)
        assertTrue(!emoji.hasMore, "fewer than a page")

        assertEquals(listOf("lol", "love"), GifProvider.GIPHY.parseTerms(GIPHY_TERMS.toByteArray()))
        assertEquals(listOf("cats", "dogs"), GifProvider.GIPHY.parseTerms("""{"data":["cats","dogs"],"meta":{"status":200}}""".toByteArray()))
        assertEquals(listOf("actions", "animals"), GifProvider.GIPHY.parseCategories(GIPHY_CATEGORIES.toByteArray()))
    }

    @Test
    fun rateLimit() {
        // the fake answers are not HTTP, a 429 is checked by the exception type the panel gets
        GifHttp.fakeResponses = { throw GifRateLimitException() }
        assertFailsWith<GifRateLimitException> { GifProvider.KLIPY.load("k", GifKind.GIFS, "x", 0, "c") }
    }

    @Test
    fun sharing() {
        val urls = mutableListOf<String>()
        GifHttp.fakeResponses = { urls.add(it); "{}".toByteArray() }
        val clip = GifProvider.KLIPY.parsePage(GifKind.CLIPS, "x", 0, KLIPY_CLIPS.toByteArray()).results.single()
        GifProvider.KLIPY.onSent("k", clip, "x", "c")
        assertEquals("https://api.klipy.com/api/v1/k/clips/share/they-love-me-spider-man", urls.last())
        val meme = GifProvider.KLIPY.parsePage(GifKind.MEMES, "", 0, KLIPY_MEMES.toByteArray()).results.single()
        GifProvider.KLIPY.onSent("k", meme, "", "c")
        assertEquals("https://api.klipy.com/api/v1/k/static-memes/share/3-am-video-game-meme", urls.last())
    }

    companion object {
        const val KLIPY_CLIPS = """{"result":true,"data":{"data":[{"url":"https://klipy.com/clips/they-love-me-spider-man",
            "title":"They love me - Spider-man","slug":"they-love-me-spider-man","file":{
            "mp4":"https://static.klipy.com/ii/d0/QO60JGjF.mp4","gif":"https://static.klipy.com/ii/d0/adW975M3.gif",
            "webp":"https://static.klipy.com/ii/d0/TyGnppPI.webp"},"file_meta":{"mp4":{"width":1280,"height":592},
            "gif":{"width":320,"height":148},"webp":{"width":320,"height":148}},"tags":[],"type":"clip"}],
            "current_page":1,"per_page":24,"has_next":true}}"""

        const val KLIPY_MEMES = """{"result":true,"data":{"data":[{"id":4895743751814617,"slug":"3-am-video-game-meme",
            "title":"3 Am Video Game Meme","file":{
            "hd":{"png":{"url":"https://static.klipy.com/ii/b3/JXDoZuAM.png","width":498,"height":467,"size":90568},
                  "webp":{"url":"https://static.klipy.com/ii/b3/nqThrPG6.webp","width":498,"height":467,"size":27248}},
            "md":{"png":{"url":"https://static.klipy.com/ii/b3/JHXhEq0S.png","width":498,"height":467,"size":130936},
                  "webp":{"url":"https://static.klipy.com/ii/b3/8U1BjcqG.webp","width":498,"height":467,"size":34304}},
            "sm":{"png":{"url":"https://static.klipy.com/ii/b3/Zsnxnc3o.png","width":220,"height":206,"size":31971},
                  "webp":{"url":"https://static.klipy.com/ii/b3/bThosuyc.webp","width":220,"height":206,"size":10350}}},
            "tags":[],"type":"static-meme"}],"current_page":1,"per_page":24,"has_next":true}}"""

        const val KLIPY_STICKERS = """{"result":true,"data":{"data":[{"id":6914457558367152,"slug":"grrr-rawr-sticker",
            "title":"Grrr Rawr Sticker","file":{
            "md":{"gif":{"url":"https://static.klipy.com/ii/ff/Banizfo4.gif","width":189,"height":200,"size":19826},
                  "webp":{"url":"https://static.klipy.com/ii/ff/SG2K9FPA.webp","width":189,"height":200,"size":23404}},
            "sm":{"gif":{"url":"https://static.klipy.com/ii/ff/sm.gif","width":94,"height":100},
                  "webp":{"url":"https://static.klipy.com/ii/ff/sm.webp","width":94,"height":100}}},
            "tags":[],"type":"sticker"}],"current_page":1,"per_page":24,"has_next":false}}"""

        const val KLIPY_CATEGORIES = """{"result":true,"data":{"locale":"en_US","categories":[
            {"category":"smile","query":"smile","preview_url":"https://static.klipy.com/ii/e2/NnGoLmO8.gif"},
            {"category":"high five","query":"high five","preview_url":"https://static.klipy.com/ii/92/rtepipfC.gif"}]}}"""

        const val KLIPY_AUTOCOMPLETE = """{"result":true,"data":["hello","heart","he he"]}"""

        const val KLIPY_TRENDING_TERMS = """{"locale":"en","results":["happy hanukkah","december"]}"""

        // the GIPHY docs show the fields of the objects, not whole answers
        const val GIPHY_CLIPS = """{"data":[{"type":"video","id":"c1","url":"https://giphy.com/clips/c1","title":"hi","duration":3.2,
            "images":{"fixed_width_small":{"url":"https://media.giphy.com/clip/small.gif","webp":"https://media.giphy.com/clip/small.webp"},
              "downsized":{"url":"https://media.giphy.com/clip/downsized.gif"}},
            "video":{"assets":{"360p":{"width":640,"height":360,"url":"https://media.giphy.com/clip/360p.mp4"},
              "480p":{"width":854,"height":480,"url":"https://media.giphy.com/clip/480p.mp4"}}},
            "analytics":{"onsent":{"url":"https://pingback.giphy.com/sent?c=1"}}}],
            "pagination":{"total_count":80,"count":1,"offset":0},"meta":{"status":200,"msg":"OK"}}"""

        const val GIPHY_EMOJI = """{"data":[{"type":"gif","id":"e1","variation_count":0,
            "images":{"fixed_width_small":{"url":"https://media.giphy.com/e/small.gif"},
              "original":{"url":"https://media.giphy.com/e/original.gif","webp":"https://media.giphy.com/e/original.webp","webp_size":"40000"}}}],
            "pagination":{"count":1,"offset":0},"meta":{"status":200,"msg":"OK"}}"""

        const val GIPHY_TERMS = """{"data":[{"name":"lol"},{"name":"love"}],"meta":{"status":200,"msg":"OK"}}"""

        const val GIPHY_CATEGORIES = """{"data":[{"name":"actions","name_encoded":"actions","subcategories":[],"gif":{}},
            {"name":"animals","name_encoded":"animals"}],"pagination":{"count":2,"offset":0},"meta":{"status":200,"msg":"OK"}}"""
    }
}
