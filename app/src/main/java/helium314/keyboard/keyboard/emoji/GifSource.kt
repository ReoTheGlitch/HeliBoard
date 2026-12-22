// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Asks the services as rarely as possible, their keys allow only some requests: an answer is kept in the [GifLibrary]
 * and shown again without asking until it is old ([TRENDING_MAX_AGE], [SEARCH_MAX_AGE]); more pages are asked for when
 * they are scrolled to. When a service says it was asked too often, or there is no connection, the kept answer is
 * shown even if it is old, or else what the library has for the words of the search.
 * Each request to an API is counted, the settings show how many were made today.
 */
internal object GifSource {
    const val HOUR = 60 * 60 * 1000L
    const val TRENDING_MAX_AGE = 24 * HOUR
    const val SEARCH_MAX_AGE = 7 * 24 * HOUR
    const val TERMS_MAX_AGE = 24 * HOUR
    const val SUGGESTIONS_MAX_AGE = 7 * 24 * HOUR
    /** after a "too many requests" the service is not asked again for this long */
    const val RATE_LIMIT_PAUSE = HOUR / 4

    private val pausedUntil = HashMap<GifProvider, Long>()

    enum class Origin {
        /** from the service now */
        LIVE,
        /** the kept answer, it is new enough */
        CACHED,
        /** the kept answer, older, because the service could not be asked */
        STALE,
        /** found in the library by the words of the search, because the service could not be asked */
        OFFLINE
    }

    /** [error] is why the service was not asked, for [Origin.STALE] and [Origin.OFFLINE] */
    class Result(val page: GifPage, val origin: Origin, val error: Exception? = null)

    enum class Terms { TRENDING, CATEGORIES, RELATED, AUTOCOMPLETE }

    /**
     * a page of [kind], trending for an empty [query]; [remember] is false in incognito mode: nothing is written then,
     * and neither when the user turned the library off.
     * Throws [GifKeyException] when the key is not accepted, and the error when nothing could be found.
     */
    fun load(context: Context, provider: GifProvider, key: String, kind: GifKind, query: String, page: Int, customerId: String,
             remember: Boolean): Result {
        val library = runCatching { GifLibrary.get(context) }.getOrNull()
        val cacheKey = "page|${provider.name}|${kind.name}|${GifLibrary.normalize(query)}|$page"
        val cached = runCatching { library?.response(cacheKey) }.getOrNull()
        val maxAge = if (query.isEmpty()) TRENDING_MAX_AGE else SEARCH_MAX_AGE
        if (cached != null && GifLibrary.now() - cached.fetched < maxAge)
            cachedPage(library!!, provider, kind, cached)?.let { return Result(it, Origin.CACHED) }
        val error: Exception = try {
            if (paused(provider)) throw GifRateLimitException()
            count(library, provider)
            val result = provider.load(key, kind, query, page, customerId)
            if (remember && library != null && GifLibrary.enabled(context)) runCatching {
                library.add(provider, result.results, query)
                library.putResponse(cacheKey, JsonArray(result.results.map { JsonPrimitive(it.id) }).toString(), result.hasMore)
            }.onFailure { GifLibrary.log("keeping the answer failed", it) }
            return Result(result, Origin.LIVE)
        } catch (e: GifKeyException) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e is GifRateLimitException) pause(provider)
            e
        }
        if (library == null) throw error
        if (cached != null) cachedPage(library, provider, kind, cached)?.let { return Result(it, Origin.STALE, error) }
        if (page > 0) throw error
        // without connection only the downloaded ones can be shown
        val found = runCatching { library.search(provider, kind, query, onlyDownloaded = error !is GifRateLimitException) }
            .getOrDefault(emptyList())
        if (found.isEmpty()) throw error
        return Result(GifPage(found.map { it.result }, false), Origin.OFFLINE, error)
    }

    private fun cachedPage(library: GifLibrary, provider: GifProvider, kind: GifKind, cached: GifLibrary.Response): GifPage? {
        val ids = runCatching { (Json.parseToJsonElement(cached.body) as JsonArray).map { it.jsonPrimitive.content } }.getOrNull() ?: return null
        val entries = library.entries(provider, kind, ids)
        // e.g. the library was deleted
        if (entries.size < ids.size) return null
        return GifPage(entries.map { it.result }, cached.hasMore)
    }

    /** search terms to show as chips, an empty list when there are none or they can't be loaded */
    fun terms(context: Context, provider: GifProvider, key: String, which: Terms, kind: GifKind, query: String, remember: Boolean): List<String> {
        val url = when (which) {
            Terms.TRENDING -> provider.trendingTermsUrl(key)
            Terms.CATEGORIES -> provider.categoriesUrl(key, kind) ?: return emptyList()
            Terms.RELATED -> provider.relatedUrl(key, query)
            Terms.AUTOCOMPLETE -> provider.autocompleteUrl(key, query)
        }
        val library = runCatching { GifLibrary.get(context) }.getOrNull()
        val cacheKey = "terms|${provider.name}|${which.name}|" + (if (which == Terms.CATEGORIES) kind.name else "") + "|" + GifLibrary.normalize(query)
        val cached = runCatching { library?.response(cacheKey) }.getOrNull()
        val cachedTerms = cached?.let { runCatching { (Json.parseToJsonElement(it.body) as JsonArray).map { t -> t.jsonPrimitive.content } }.getOrNull() }
        val maxAge = if (which == Terms.TRENDING) TERMS_MAX_AGE else SUGGESTIONS_MAX_AGE
        if (cached != null && cachedTerms != null && GifLibrary.now() - cached.fetched < maxAge) return cachedTerms
        if (paused(provider)) return cachedTerms.orEmpty()
        return try {
            count(library, provider)
            val bytes = GifHttp.get(url)
            val terms = if (which == Terms.CATEGORIES) provider.parseCategories(bytes) else provider.parseTerms(bytes)
            if (remember) runCatching { library?.putResponse(cacheKey, JsonArray(terms.map { JsonPrimitive(it) }).toString(), false) }
            terms
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e is GifRateLimitException) pause(provider)
            cachedTerms.orEmpty()
        }
    }

    /** tells the service that one was sent, as its docs ask; silently */
    fun onSent(context: Context, provider: GifProvider, key: String, result: GifResult, query: String, customerId: String) {
        runCatching {
            count(runCatching { GifLibrary.get(context) }.getOrNull(), provider)
            provider.onSent(key, result, query, customerId)
        }
    }

    private fun count(library: GifLibrary?, provider: GifProvider) {
        runCatching { library?.countCall(provider) }
    }

    @Synchronized
    private fun paused(provider: GifProvider) = (pausedUntil[provider] ?: 0) > GifLibrary.now()

    @Synchronized
    private fun pause(provider: GifProvider) {
        pausedUntil[provider] = GifLibrary.now() + RATE_LIMIT_PAUSE
    }

    @Synchronized
    @androidx.annotation.VisibleForTesting
    fun resetPauses() = pausedUntil.clear()
}
