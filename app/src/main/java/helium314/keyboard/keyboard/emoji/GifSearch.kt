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

/** a GIF or sticker found online: a small [previewUrl] for the grid, [sendUrl] is what is sent to the app */
internal class GifResult(val id: String, val previewUrl: String, val sendUrl: String, val pageUrl: String?, val onSentUrl: String?)

internal class GifPage(val results: List<GifResult>, val hasMore: Boolean)

/** thrown when the service does not accept the key */
internal class GifKeyException : IOException()

/**
 * The services that are searched with a key the user adds in the settings. Nothing is loaded without a key.
 * Their rules: the KLIPY search field says "Search KLIPY", GIPHY results show "Powered by GIPHY", and results are shown
 * in the order they come, without mixing services.
 */
internal enum class GifProvider(val label: String, val keyPref: String, val searchHintId: Int) {
    KLIPY("KLIPY", Settings.PREF_GIF_KLIPY_KEY, R.string.gif_search_klipy),
    GIPHY("GIPHY", Settings.PREF_GIF_GIPHY_KEY, R.string.gif_search_giphy);

    fun key(prefs: SharedPreferences): String = prefs.getString(keyPref, "")?.trim() ?: ""

    /** trending when [query] is empty, [page] starts at 0 */
    fun load(key: String, query: String, stickers: Boolean, page: Int, customerId: String): GifPage = when (this) {
        KLIPY -> {
            val url = "https://api.klipy.com/api/v1/${enc(key)}/${if (stickers) "stickers" else "gifs"}/" +
                (if (query.isEmpty()) "trending?" else "search?q=${enc(query)}&") +
                "page=${page + 1}&per_page=$PAGE_SIZE&customer_id=${enc(customerId)}&locale=${enc(locale())}"
            val data = parse(GifHttp.get(url)).obj("data")
            val results = data?.arr("data")?.mapNotNull { item -> klipyResult(item as? JsonObject ?: return@mapNotNull null) }
            GifPage(results.orEmpty(), data?.get("has_next")?.jsonPrimitive?.booleanOrNull == true)
        }
        GIPHY -> {
            val url = "https://api.giphy.com/v1/${if (stickers) "stickers" else "gifs"}/" +
                (if (query.isEmpty()) "trending?" else "search?q=${enc(query)}&lang=${enc(Locale.getDefault().language)}&") +
                "api_key=${enc(key)}&limit=$PAGE_SIZE&offset=${page * PAGE_SIZE}"
            val root = parse(GifHttp.get(url))
            val results = root.arr("data")?.mapNotNull { item -> giphyResult(item as? JsonObject ?: return@mapNotNull null) }.orEmpty()
            val pagination = root.obj("pagination")
            val offset = pagination?.int("offset") ?: (page * PAGE_SIZE)
            val count = pagination?.int("count") ?: results.size
            val total = pagination?.int("total_count")
            // trending has an offset limit of 499
            val hasMore = count > 0 && (total?.let { offset + count < it } ?: (count >= PAGE_SIZE)) && (query.isNotEmpty() || offset + count < 499)
            GifPage(results, hasMore)
        }
    }

    /** the services count sent GIFs, that improves their results */
    fun onSent(key: String, result: GifResult, query: String, stickers: Boolean, customerId: String) {
        when (this) {
            KLIPY -> GifHttp.post("https://api.klipy.com/api/v1/${enc(key)}/${if (stickers) "stickers" else "gifs"}/share/${enc(result.id)}",
                "{\"customer_id\":${Json.encodeToString(customerId)},\"q\":${Json.encodeToString(query)}}")
            GIPHY -> result.onSentUrl?.let { GifHttp.get(it + (if ('?' in it) "&" else "?") + "ts=${System.currentTimeMillis()}") }
        }
    }

    companion object {
        const val PAGE_SIZE = 30

        /** a random id instead of anything that identifies the user, the services want one */
        fun customerId(prefs: SharedPreferences): String {
            prefs.getString(Settings.PREF_GIF_CUSTOMER_ID, Defaults.PREF_GIF_CUSTOMER_ID)?.takeIf { it.isNotEmpty() }?.let { return it }
            val id = UUID.randomUUID().toString().replace("-", "")
            prefs.edit { putString(Settings.PREF_GIF_CUSTOMER_ID, id) }
            return id
        }

        fun available(prefs: SharedPreferences) = entries.filter { it.key(prefs).isNotEmpty() }
    }
}

private fun klipyResult(item: JsonObject): GifResult? {
    // ads and other items without files are skipped
    val file = item.obj("file") ?: return null
    fun url(size: String, format: String) = file.obj(size)?.obj(format)?.string("url")
    val preview = url("sm", "gif") ?: url("xs", "gif") ?: url("md", "gif") ?: return null
    val send = url("md", "gif") ?: url("hd", "gif") ?: preview
    val slug = item.string("slug") ?: item.string("id") ?: return null
    return GifResult(slug, preview, send, null, null)
}

private fun giphyResult(item: JsonObject): GifResult? {
    val images = item.obj("images") ?: return null
    val preview = images.obj("fixed_width_small")?.string("url") ?: images.obj("fixed_width")?.string("url") ?: return null
    val send = images.obj("downsized")?.string("url") ?: images.obj("original")?.string("url") ?: return null
    val onSent = item.obj("analytics")?.obj("onsent")?.string("url")
    return GifResult(item.string("id") ?: return null, preview, send, item.string("url"), onSent)
}

private fun parse(bytes: ByteArray): JsonObject = Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
    ?: throw IOException("unexpected response")
private fun JsonObject.obj(name: String) = get(name) as? JsonObject
private fun JsonObject.arr(name: String) = get(name) as? JsonArray
private fun JsonObject.string(name: String): String? = (get(name) as? JsonElement)?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
private fun JsonObject.int(name: String): Int? = get(name)?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
private fun locale() = Locale.getDefault().country.ifEmpty { "US" }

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
            if (code !in 200..299) throw IOException("HTTP $code")
            return connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_SIZE) throw IOException("too large")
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
    fun fileFor(context: Context, provider: GifProvider, id: String) =
        File(dir(context), provider.name.lowercase() + "-" + id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80) + ".gif")

    /** newest first */
    fun list(context: Context): List<File> = dir(context).listFiles()?.filter { it.isFile && mimeType(it) != null }
        ?.sortedByDescending { it.lastModified() }.orEmpty()

    fun add(context: Context, bytes: ByteArray, extension: String): File {
        val file = File(dir(context), "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}.$extension")
        file.writeBytes(bytes)
        return file
    }

    fun remove(file: File) = file.delete()

    fun mimeType(file: File): String? = when (file.extension.lowercase()) {
        "gif" -> "image/gif"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "jpg", "jpeg" -> "image/jpeg"
        else -> null
    }

    fun extension(mimeType: String?): String? = when (mimeType) {
        "image/gif" -> "gif"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/jpeg" -> "jpg"
        else -> null
    }
}
