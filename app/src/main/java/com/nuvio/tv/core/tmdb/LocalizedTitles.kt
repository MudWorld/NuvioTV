package com.nuvio.tv.core.tmdb

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * WatchParty: German titles in every catalog row (home, catalogs, search) — the same as the PC (0.2.12).
 *
 * Add-on catalogs only carry English names, while the details page already shows TMDB's German texts. Each title is
 * looked up once on TMDB (/find by IMDb id, /movie|tv by TMDB id) and kept in a cache, so after the first visit a row
 * costs no extra request. A search also asks TMDB's German search, so "Die Eiskönigin" finds Frozen.
 */
object LocalizedTitles {
    private const val TAG = "LocalizedTitles"
    private const val PREFS = "watchparty_localized_titles"
    private const val MAX_CACHE = 6000
    private val requests = Semaphore(12)
    private var prefs: SharedPreferences? = null
    private var cache: MutableMap<String, String>? = null
    private var cacheLang: String? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun clearMemoryCache() {
        cache = null
        cacheLang = null
    }

    private val apiKey: String get() = BuildConfig.TMDB_API_KEY

    private fun activeLanguageTag(): String =
        com.nuvio.tv.watchparty.WatchPartyLanguagePrefs.effectiveTmdbLocale()

    private fun prefKeyFor(langTag: String): String =
        if (langTag.startsWith("en", ignoreCase = true)) "titles_en_v1" else "titles_de_v1"

    @Synchronized
    private fun cacheMap(langTag: String): MutableMap<String, String> {
        if (cacheLang == langTag) {
            cache?.let { return it }
        }
        val map = mutableMapOf<String, String>()
        prefs?.getString(prefKeyFor(langTag), null)?.let { raw ->
            runCatching {
                val json = JSONObject(raw)
                json.keys().forEach { k -> map[k] = json.getString(k) }
            }
        }
        cache = map
        cacheLang = langTag
        return map
    }

    @Synchronized
    private fun store(langTag: String, updates: Map<String, String>) {
        if (updates.isEmpty()) return
        val map = cacheMap(langTag)
        map.putAll(updates)
        if (map.size > MAX_CACHE) map.keys.take(map.size - MAX_CACHE).toList().forEach(map::remove)
        prefs?.edit()?.putString(prefKeyFor(langTag), JSONObject(map as Map<*, *>).toString())?.apply()
    }

    private fun lookupKey(item: MetaPreview): String? {
        val tmdbType = if (item.type == ContentType.MOVIE) "movie" else "tv"
        val id = item.id.trim()
        return when {
            id.startsWith("tt") && id.length > 2 -> "$tmdbType:${id.substringBefore(':')}"
            id.startsWith("tmdb:", ignoreCase = true) ->
                id.substringAfter(':').substringBefore(':').toIntOrNull()?.let { "$tmdbType:tmdb:$it" }
            else -> item.imdbId?.takeIf { it.startsWith("tt") }?.let { "$tmdbType:$it" }
        }
    }

    suspend fun localize(items: List<MetaPreview>): List<MetaPreview> {
        if (apiKey.isBlank() || items.isEmpty()) return items
        val langTag = activeLanguageTag()
        val known = cacheMap(langTag).toMap()
        val missing = items.mapNotNull(::lookupKey).distinct().filter { it !in known }
        val fetched = if (missing.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
            coroutineScope {
                missing.map { key -> async { requests.withPermit { key to fetchTitle(key, langTag) } } }
                    .awaitAll()
                    .mapNotNull { (key, title) -> title?.let { key to it } }
                    .toMap()
            }
        }
        store(langTag, fetched)
        val all = known + fetched
        return items.map { item ->
            val title = lookupKey(item)?.let(all::get)
            if (title.isNullOrBlank() || title == item.name) item else item.copy(name = title)
        }
    }

    private fun fetchTitle(key: String, langTag: String): String? = runCatching {
        val type = key.substringBefore(':')
        val id = key.substringAfter(':')
        if (id.startsWith("tmdb:")) {
            val json = get("https://api.themoviedb.org/3/$type/${id.removePrefix("tmdb:")}?api_key=$apiKey&language=$langTag")
            json.optString("title").ifBlank { json.optString("name") }
        } else {
            val json = get("https://api.themoviedb.org/3/find/$id?api_key=$apiKey&external_source=imdb_id&language=$langTag")
            val first = listOf(if (type == "movie") "movie_results" else "tv_results", "movie_results", "tv_results")
                .firstNotNullOfOrNull { field -> json.optJSONArray(field)?.optJSONObject(0) }
            first?.let { it.optString("title").ifBlank { it.optString("name") } }
        }
    }.onFailure { Log.d(TAG, "no title for $key: ${it.message}") }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    /** TMDB's localized search for an add-on search request ("movie" or "series"), with IMDb ids where TMDB has one. */
    suspend fun search(query: String, type: String): List<MetaPreview> {
        if (apiKey.isBlank()) return emptyList()
        val q = query.trim().takeIf { it.length >= 2 } ?: return emptyList()
        val tmdbType = when (type.lowercase()) { "movie" -> "movie"; "series", "tv" -> "tv"; else -> return emptyList() }
        val langTag = activeLanguageTag()
        return withContext(Dispatchers.IO) {
            val results = runCatching {
                get("https://api.themoviedb.org/3/search/$tmdbType?api_key=$apiKey&language=$langTag&include_adult=false&query=" +
                    URLEncoder.encode(q, "UTF-8")).optJSONArray("results")
            }.getOrNull() ?: return@withContext emptyList()
            val entries = (0 until minOf(results.length(), 12)).mapNotNull { results.optJSONObject(it) }
            val previews = coroutineScope {
                entries.map { r ->
                    async {
                        requests.withPermit {
                            val tmdbId = r.optInt("id")
                            val imdb = runCatching {
                                get("https://api.themoviedb.org/3/$tmdbType/$tmdbId/external_ids?api_key=$apiKey").optString("imdb_id")
                            }.getOrNull()?.takeIf { it.startsWith("tt") }
                            val title = r.optString("title").ifBlank { r.optString("name") }.trim()
                            if (title.isEmpty() || tmdbId == 0) null else MetaPreview(
                                id = imdb ?: "tmdb:$tmdbId",
                                type = if (tmdbType == "movie") ContentType.MOVIE else ContentType.SERIES,
                                name = title,
                                poster = r.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
                                    ?.let { "https://image.tmdb.org/t/p/w500$it" },
                                posterShape = PosterShape.POSTER,
                                background = r.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }
                                    ?.let { "https://image.tmdb.org/t/p/w1280$it" },
                                logo = null,
                                description = r.optString("overview").takeIf { it.isNotBlank() },
                                releaseInfo = r.optString("release_date").ifBlank { r.optString("first_air_date") }.take(4)
                                    .takeIf { it.length == 4 },
                                imdbRating = null,
                                genres = emptyList(),
                                imdbId = imdb,
                            )
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            store(langTag, previews.mapNotNull { p -> lookupKey(p)?.let { it to p.name } }.toMap())
            previews
        }
    }

    private fun get(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        return try {
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}
