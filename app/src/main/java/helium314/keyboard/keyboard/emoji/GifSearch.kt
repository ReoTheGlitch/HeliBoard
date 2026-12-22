// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

/** what a tab of the panel shows; not every service has every kind */
internal enum class GifKind { GIFS, STICKERS, CLIPS, MEMES, EMOJI }

/**
 * a GIF, sticker, clip or meme found online: a small [previewUrl] for the grid, [sendUrl] is what is sent to the app as
 * [sendMimeType]; [altUrl] is a format more apps take (e.g. a GIF of a clip), for apps that don't take the first one
 */
internal class GifResult(
    val id: String,
    val previewUrl: String,
    val sendUrl: String,
    val pageUrl: String?,
    val onSentUrl: String?,
    val kind: GifKind = GifKind.GIFS,
    val sendMimeType: String = "image/gif",
    val altUrl: String? = null,
    val altMimeType: String? = null,
    val title: String = "",
) {
    /** the url and type to send to an app that takes [accepted] types; all types when the app does not say */
    fun format(accepted: Array<String>): Pair<String, String> {
        fun takes(mime: String) = accepted.isEmpty() || accepted.any { android.content.ClipDescription.compareMimeTypes(mime, it) }
        if (takes(sendMimeType) || altUrl == null || altMimeType == null || !takes(altMimeType)) return sendUrl to sendMimeType
        return altUrl to altMimeType
    }
}

internal class GifPage(val results: List<GifResult>, val hasMore: Boolean)

/** thrown when the service does not accept the key */
internal class GifKeyException : IOException()

/** thrown when the service answers that too many requests were made (HTTP 429) */
internal class GifRateLimitException : IOException("HTTP 429")

/** thrown when the server answered, but not with the file or result: it's gone or too large, not a missing connection */
internal class GifHttpException(message: String) : IOException(message)

/**
 * The services that are searched with a key the user adds in the settings. Nothing is loaded without a key.
 * Their rules: the KLIPY search field says "Search KLIPY", GIPHY results show "Powered by GIPHY", and results are shown
 * in the order they come, without mixing services.
 * Docs: docs.klipy.com (GIFs, stickers, clips, memes, categories, autocomplete, search suggestions, trending terms in
 * "Migrate from Tenor") and developers.giphy.com/docs/api/endpoint and /docs/clips/endpoint.
 */
internal enum class GifProvider(val label: String, val keyPref: String, val searchHintId: Int, val kinds: List<GifKind>) {
    KLIPY("KLIPY", Settings.PREF_GIF_KLIPY_KEY, R.string.gif_search_klipy,
        listOf(GifKind.GIFS, GifKind.STICKERS, GifKind.CLIPS, GifKind.MEMES)),
    GIPHY("GIPHY", Settings.PREF_GIF_GIPHY_KEY, R.string.gif_search_giphy,
        listOf(GifKind.GIFS, GifKind.STICKERS, GifKind.CLIPS, GifKind.EMOJI));

    fun key(prefs: SharedPreferences): String = prefs.getString(keyPref, "")?.trim() ?: ""

    /** whether [kind] can be searched, or only shown as a list */
    fun canSearch(kind: GifKind) = kind in kinds && kind != GifKind.EMOJI

    /** the request for a page of [kind], trending when [query] is empty, [page] starts at 0 */
    fun pageUrl(key: String, kind: GifKind, query: String, page: Int, customerId: String): String {
        require(kind in kinds) { "$this has no $kind" }
        return when (this) {
            // content_filter off: all content the service has, this is a private keyboard for adults
            KLIPY -> "$KLIPY_API${enc(key)}/${klipyPath(kind)}/" +
                (if (query.isEmpty()) "trending?" else "search?q=${enc(query)}&") +
                "page=${page + 1}&per_page=$PAGE_SIZE&customer_id=${enc(customerId)}&locale=${enc(locale())}&content_filter=$KLIPY_CONTENT_FILTER"
            // rating r is the widest rating GIPHY has
            GIPHY -> when {
                kind == GifKind.EMOJI -> "https://api.giphy.com/v2/emoji?"
                query.isEmpty() -> "https://api.giphy.com/v1/${giphyPath(kind)}/trending?rating=$GIPHY_RATING&"
                else -> "https://api.giphy.com/v1/${giphyPath(kind)}/search?q=${enc(query.take(50))}&lang=${enc(Locale.getDefault().language)}&rating=$GIPHY_RATING&"
            } + "api_key=${enc(key)}&limit=$PAGE_SIZE&offset=${page * PAGE_SIZE}"
        }
    }

    /** trending when [query] is empty, [page] starts at 0 */
    fun load(key: String, kind: GifKind, query: String, page: Int, customerId: String): GifPage =
        parsePage(kind, query, page, GifHttp.get(pageUrl(key, kind, query, page, customerId)))

    fun parsePage(kind: GifKind, query: String, page: Int, bytes: ByteArray): GifPage = when (this) {
        KLIPY -> {
            val data = parse(bytes).obj("data")
            val results = data?.arr("data")?.mapNotNull { item -> klipyResult(item as? JsonObject ?: return@mapNotNull null, kind) }
            GifPage(results.orEmpty(), data?.get("has_next")?.jsonPrimitive?.booleanOrNull == true)
        }
        GIPHY -> {
            val root = parse(bytes)
            val results = root.arr("data")?.mapNotNull { item -> giphyResult(item as? JsonObject ?: return@mapNotNull null, kind) }.orEmpty()
            val pagination = root.obj("pagination")
            val offset = pagination?.int("offset") ?: (page * PAGE_SIZE)
            val count = pagination?.int("count") ?: results.size
            val total = pagination?.int("total_count")
            // the offset can be at most 499 for trending and 4999 for search
            val maxOffset = if (query.isEmpty()) 499 else 4999
            val hasMore = count > 0 && (total?.let { offset + count < it } ?: (count >= PAGE_SIZE)) && offset + count < maxOffset
            GifPage(results, hasMore)
        }
    }

    /** searches that are popular now, shown as chips to tap */
    fun trendingTermsUrl(key: String): String = when (this) {
        KLIPY -> "https://api.klipy.com/v2/trending_terms?key=${enc(key)}&country=${enc(locale())}&locale=${enc(languageTag())}&limit=$TERMS_LIMIT"
        GIPHY -> "https://api.giphy.com/v1/trending/searches?api_key=${enc(key)}"
    }

    /** completions for what is being typed */
    fun autocompleteUrl(key: String, query: String): String = when (this) {
        KLIPY -> "$KLIPY_API${enc(key)}/autocomplete/${encPath(query)}?limit=$TERMS_LIMIT"
        GIPHY -> "https://api.giphy.com/v1/gifs/search/tags?api_key=${enc(key)}&q=${enc(query.take(50))}&limit=$TERMS_LIMIT"
    }

    /** searches related to one that was made */
    fun relatedUrl(key: String, query: String): String = when (this) {
        KLIPY -> "$KLIPY_API${enc(key)}/search-suggestions/${encPath(query)}?limit=$TERMS_LIMIT"
        GIPHY -> "https://api.giphy.com/v1/tags/related/${encPath(query)}?api_key=${enc(key)}"
    }

    /** the categories of [kind], or null if the service has none for it */
    fun categoriesUrl(key: String, kind: GifKind): String? = when (this) {
        KLIPY -> if (kind in kinds) "$KLIPY_API${enc(key)}/${klipyPath(kind)}/categories?locale=${enc(languageTag())}" else null
        GIPHY -> if (kind == GifKind.GIFS) "https://api.giphy.com/v1/gifs/categories?api_key=${enc(key)}" else null
    }

    /** search terms in all the forms the services answer with: a list of texts, or of objects with a name */
    fun parseTerms(bytes: ByteArray): List<String> {
        val root = parse(bytes)
        val list = root.arr("data") ?: root.arr("results") ?: return emptyList()
        return list.mapNotNull { element ->
            val text = (element as? JsonObject)?.string("name") ?: runCatching { element.jsonPrimitive.content }.getOrNull()
            text?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct()
    }

    /** the search terms of categories */
    fun parseCategories(bytes: ByteArray): List<String> {
        val root = parse(bytes)
        val list = when (this) {
            KLIPY -> root.obj("data")?.arr("categories")?.mapNotNull { (it as? JsonObject)?.let { c -> c.string("query") ?: c.string("category") } }
            GIPHY -> root.arr("data")?.mapNotNull { (it as? JsonObject)?.string("name") }
        }
        return list.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    /** the services count sent GIFs, that improves their results */
    fun onSent(key: String, result: GifResult, query: String, customerId: String) {
        when (this) {
            KLIPY -> GifHttp.post("$KLIPY_API${enc(key)}/${klipyPath(result.kind)}/share/${enc(result.id)}",
                "{\"customer_id\":${Json.encodeToString(customerId)},\"q\":${Json.encodeToString(query)}}")
            GIPHY -> result.onSentUrl?.let { GifHttp.get(it + (if ('?' in it) "&" else "?") + "ts=${System.currentTimeMillis()}&customer_id=${enc(customerId)}") }
        }
    }

    companion object {
        /** the most both services give in one request */
        const val PAGE_SIZE = 50
        const val TERMS_LIMIT = 20
        const val GIPHY_RATING = "r"
        const val KLIPY_CONTENT_FILTER = "off"
        private const val KLIPY_API = "https://api.klipy.com/api/v1/"

        /** a random id instead of anything that identifies the user, the services want one */
        fun customerId(prefs: SharedPreferences): String {
            prefs.getString(Settings.PREF_GIF_CUSTOMER_ID, Defaults.PREF_GIF_CUSTOMER_ID)?.takeIf { it.isNotEmpty() }?.let { return it }
            val id = UUID.randomUUID().toString().replace("-", "")
            prefs.edit { putString(Settings.PREF_GIF_CUSTOMER_ID, id) }
            return id
        }

        fun available(prefs: SharedPreferences) = entries.filter { it.key(prefs).isNotEmpty() }

        private fun klipyPath(kind: GifKind) = when (kind) {
            GifKind.GIFS -> "gifs"
            GifKind.STICKERS -> "stickers"
            GifKind.CLIPS -> "clips"
            GifKind.MEMES -> "static-memes"
            GifKind.EMOJI -> throw IllegalArgumentException("KLIPY has no $kind")
        }

        private fun giphyPath(kind: GifKind) = when (kind) {
            GifKind.GIFS -> "gifs"
            GifKind.STICKERS -> "stickers"
            GifKind.CLIPS -> "clips"
            else -> throw IllegalArgumentException("GIPHY has no $kind")
        }
    }
}

private fun klipyResult(item: JsonObject, kind: GifKind): GifResult? {
    if (item.string("type") == "ad") return null
    // ads and other items without files are skipped
    val file = item.obj("file") ?: return null
    val slug = item.string("slug") ?: item.string("id") ?: return null
    val title = item.string("title").orEmpty()
    if (kind == GifKind.CLIPS) {
        // clips have one file of each format: a video with sound, and a GIF and webp of it without sound
        val mp4 = file.string("mp4")
        val gif = file.string("gif")
        val preview = file.string("webp") ?: gif ?: return null
        return if (mp4 != null) GifResult(slug, preview, mp4, item.string("url"), null, kind, "video/mp4", gif, gif?.let { "image/gif" }, title)
        else GifResult(slug, preview, gif ?: return null, item.string("url"), null, kind, "image/gif", title = title)
    }
    fun url(size: String, format: String) = file.obj(size)?.obj(format)?.string("url")
    // small webp previews load faster than GIFs
    val preview = url("sm", "webp") ?: url("sm", "gif") ?: url("xs", "gif") ?: url("sm", "png") ?: url("sm", "jpg")
        ?: url("md", "gif") ?: url("md", "webp") ?: return null
    return when (kind) {
        // stickers keep their transparency as webp, apps that don't take webp get the GIF
        GifKind.STICKERS -> {
            val webp = url("md", "webp") ?: url("hd", "webp")
            val gif = url("md", "gif") ?: url("hd", "gif") ?: url("md", "png")
            val gifType = if (gif?.endsWith(".png") == true) "image/png" else "image/gif"
            if (webp != null) GifResult(slug, preview, webp, null, null, kind, "image/webp", gif, gif?.let { gifType }, title)
            else GifResult(slug, preview, gif ?: preview, null, null, kind, gifType, title = title)
        }
        // memes are pictures
        GifKind.MEMES -> {
            val png = url("md", "png") ?: url("hd", "png")
            val jpg = url("md", "jpg") ?: url("hd", "jpg")
            val webp = url("md", "webp") ?: url("hd", "webp")
            when {
                png != null -> GifResult(slug, preview, png, null, null, kind, "image/png", jpg ?: webp, jpg?.let { "image/jpeg" } ?: webp?.let { "image/webp" }, title)
                jpg != null -> GifResult(slug, preview, jpg, null, null, kind, "image/jpeg", webp, webp?.let { "image/webp" }, title)
                else -> GifResult(slug, preview, webp ?: preview, null, null, kind, "image/webp", title = title)
            }
        }
        else -> GifResult(slug, preview, url("md", "gif") ?: url("hd", "gif") ?: url("sm", "gif") ?: return null, null, null, kind, title = title)
    }
}

private fun giphyResult(item: JsonObject, kind: GifKind): GifResult? {
    val images = item.obj("images") ?: return null
    val id = item.string("id") ?: return null
    fun url(rendition: String, format: String = "url") = images.obj(rendition)?.string(format)?.takeIf { it.isNotEmpty() }
    val preview = url("fixed_width_small", "webp") ?: url("fixed_width_small") ?: url("fixed_width", "webp") ?: url("fixed_width") ?: return null
    val gif = url("downsized") ?: url("original") ?: url("fixed_width")
    val onSent = item.obj("analytics")?.obj("onsent")?.string("url")
    val title = item.string("title").orEmpty()
    return when (kind) {
        GifKind.CLIPS -> {
            // 360p is always there, 480p is sharper and still small
            val assets = item.obj("video")?.obj("assets")
            val mp4 = assets?.obj("480p")?.string("url") ?: assets?.obj("360p")?.string("url")
            if (mp4 != null) GifResult(id, preview, mp4, item.string("url"), onSent, kind, "video/mp4", gif, gif?.let { "image/gif" }, title)
            else GifResult(id, preview, gif ?: return null, item.string("url"), onSent, kind, title = title)
        }
        GifKind.STICKERS, GifKind.EMOJI -> {
            // webp keeps the transparency; the original if it is not too large
            val originalSize = images.obj("original")?.string("webp_size")?.toLongOrNull()
            val webp = url("original", "webp")?.takeIf { originalSize == null || originalSize < 1_500_000 } ?: url("fixed_width", "webp")
            if (webp != null) GifResult(id, preview, webp, item.string("url"), onSent, kind, "image/webp", gif, gif?.let { "image/gif" }, title)
            else GifResult(id, preview, gif ?: return null, item.string("url"), onSent, kind, title = title)
        }
        else -> GifResult(id, preview, gif ?: return null, item.string("url"), onSent, kind, title = title)
    }
}

private fun parse(bytes: ByteArray): JsonObject = Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
    ?: throw IOException("unexpected response")
private fun JsonObject.obj(name: String) = get(name) as? JsonObject
private fun JsonObject.arr(name: String) = get(name) as? JsonArray
private fun JsonObject.string(name: String): String? = (get(name) as? JsonElement)?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
private fun JsonObject.int(name: String): Int? = get(name)?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
/** in a path the space is %20, not + */
private fun encPath(s: String) = enc(s).replace("+", "%20")
private fun locale() = Locale.getDefault().country.ifEmpty { "US" }
/** e.g. en_US */
private fun languageTag() = Locale.getDefault().language.ifEmpty { "en" } + "_" + locale()

internal object GifHttp {
    private const val MAX_SIZE = 20 * 1024 * 1024

    fun get(url: String): ByteArray = request(url, null)

    fun post(url: String, json: String) { request(url, json) }

    /** answers instead of the network, for tests */
    @androidx.annotation.VisibleForTesting
    var fakeResponses: ((String) -> ByteArray)? = null

    private fun request(url: String, json: String?): ByteArray {
        fakeResponses?.let { return it(url) }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.setRequestProperty("Accept", "application/json, image/*")
            if (json != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(json.toByteArray()) }
            }
            val code = connection.responseCode
            if (code == 401 || code == 403) throw GifKeyException()
            if (code == 429) throw GifRateLimitException()
            if (code !in 200..299) throw GifHttpException("HTTP $code")
            return connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_SIZE) throw GifHttpException("too large")
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
}

/** GIFs, stickers and images the user saved, in the app's files. They are only removed when the user removes them. */
internal val SavedGifs = GifFolder("stickers")

/** the GIFs and stickers that were sent, kept so they can be sent again quickly and without internet; removed only by the user */
internal val RecentGifs = GifFolder("recent_gifs")

internal class GifFolder(private val name: String) {
    fun dir(context: Context) = File(context.filesDir, name).apply { mkdirs() }

    /** the file of a GIF from a service, the same GIF always gets the same file */
    fun fileFor(context: Context, provider: GifProvider, id: String, kind: GifKind = GifKind.GIFS, extension: String = "gif") =
        File(dir(context), provider.name.lowercase() + (if (kind == GifKind.GIFS) "" else "-" + kind.name.lowercase()) + "-" +
            fileName(id) + "." + extension)

    /** a changed or cut id gets a hash, so two GIFs never have the same file */
    private fun fileName(id: String): String {
        val name = id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        return if (name == id) name else name + "-" + Integer.toHexString(id.hashCode())
    }

    /** newest first */
    fun list(context: Context): List<File> = dir(context).listFiles()?.filter { it.isFile && mimeType(it) != null }
        ?.sortedByDescending { it.lastModified() }.orEmpty()

    fun add(context: Context, bytes: ByteArray, extension: String): File {
        val file = File(dir(context), "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}.$extension")
        GifDownloader.writeAtomically(file, bytes) // or a part of it would stay when the storage is full
        return file
    }

    fun remove(file: File) = file.delete()

    fun mimeType(file: File): String? = when (file.extension.lowercase()) {
        "gif" -> "image/gif"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "jpg", "jpeg" -> "image/jpeg"
        "mp4" -> "video/mp4"
        else -> null
    }

    fun extension(mimeType: String?): String? = when (mimeType) {
        "image/gif" -> "gif"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/jpeg" -> "jpg"
        "video/mp4" -> "mp4"
        else -> null
    }
}
