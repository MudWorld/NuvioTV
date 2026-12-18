package com.nuvio.tv.data.repository

import android.util.Log
import com.nuvio.tv.data.simkl.SimklApiConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

private data class RedirectResult(val type: String, val simklId: Long)

private fun parseRedirectLocation(location: String): RedirectResult? {
    val segments = location.substringBefore('?').split('/')
    val typeIndex = segments.indexOfLast { it == "anime" || it == "tv" || it == "movies" }
    val type = segments.getOrNull(typeIndex) ?: return null
    val id = segments.getOrNull(typeIndex + 1)?.toLongOrNull() ?: return null
    return RedirectResult(type, id)
}

@Singleton
class SimklIdResolver @Inject constructor(
    @Named("simkl") private val okHttpClient: OkHttpClient,
    private val simklConfig: SimklApiConfiguration
) {
    private val clientId = simklConfig.clientId
    private val appName = simklConfig.appName
    private val appVersion = simklConfig.appVersion

    data class ResolvedIds(
        val simklId: Long,
        val type: String,
        val mal: String? = null,
        val anilist: String? = null,
        val kitsu: String? = null,
        val imdb: String? = null,
        val tvdbSeason: Int? = null
    )

    data class EpisodeMapping(
        val animeEpisode: Int,
        val tvdbSeason: Int,
        val tvdbEpisode: Int
    )

    private val idsCache = ConcurrentHashMap<String, ResolvedIds?>()
    private val episodeCache = ConcurrentHashMap<Long, List<EpisodeMapping>>()
    private val animeSeasonCache = ConcurrentHashMap<String, List<AnimeSeasonEntry>>()
    private val armNotFoundCache = ConcurrentHashMap.newKeySet<String>()

    suspend fun resolveIds(source: String, id: String, contentTypeHint: String? = null): ResolvedIds? {
        val cacheKey = if (contentTypeHint != null) "$source:$id:$contentTypeHint" else "$source:$id"
        idsCache[cacheKey]?.let { return it }
        if (clientId.isBlank()) {
            return resolveViaArm(source = source, id = id, season = null)?.also {
                idsCache[cacheKey] = it
            }
        }

        return try {
            val redirect = resolveViaRedirect(source, id, contentTypeHint) ?: return null

            val detailsBody = httpGet("$baseUrl/${redirect.type}/${redirect.simklId}?extended=full&${commonParams()}") ?: return null
            val details = JSONObject(detailsBody)
            val ids = details.optJSONObject("ids")

            ResolvedIds(
                simklId = redirect.simklId,
                type = redirect.type,
                mal = ids?.optString("mal")?.takeIf { it.isNotBlank() },
                anilist = ids?.optString("anilist")?.takeIf { it.isNotBlank() },
                kitsu = ids?.optString("kitsu")?.takeIf { it.isNotBlank() },
                imdb = ids?.optString("imdb")?.takeIf { it.isNotBlank() },
                tvdbSeason = details.optInt("season", -1).takeIf { it > 0 }
            ).also { idsCache[cacheKey] = it }
        } catch (e: Exception) {
            Log.d(TAG, "resolveIds $source:$id failed: ${e.message}")
            null
        }
    }

    suspend fun getEpisodeMapping(simklId: Long, type: String = "anime"): List<EpisodeMapping> {
        episodeCache[simklId]?.let { return it }
        if (clientId.isBlank()) return emptyList()

        return try {
            val body = httpGet("$baseUrl/$type/episodes/$simklId?${commonParams()}") ?: return emptyList()
            val episodes = JSONArray(body)
            val mapping = mutableListOf<EpisodeMapping>()
            for (i in 0 until episodes.length()) {
                val ep = episodes.getJSONObject(i)
                val epNum = ep.optInt("episode", -1)
                val tvdb = ep.optJSONObject("tvdb") ?: continue
                val tvdbSeason = tvdb.optInt("season", -1)
                val tvdbEpisode = tvdb.optInt("episode", -1)
                if (epNum > 0 && tvdbSeason > 0 && tvdbEpisode > 0) {
                    mapping.add(EpisodeMapping(epNum, tvdbSeason, tvdbEpisode))
                }
            }
            mapping.also { episodeCache[simklId] = it }
        } catch (e: Exception) {
            Log.d(TAG, "getEpisodeMapping $type:$simklId failed: ${e.message}")
            emptyList()
        }
    }

    suspend fun resolveEpisodeTvdb(source: String, id: String, episode: Int): Pair<Int, Int>? {
        val ids = resolveIds(source, id) ?: return null
        val entry = getEpisodeMapping(ids.simklId, ids.type).firstOrNull { it.animeEpisode == episode }
        return entry?.let { it.tvdbSeason to it.tvdbEpisode }
    }

    /**
     * Given an IMDB ID and a TVDB-style season+episode, resolve the anime-specific IDs
     * (MAL, AniList, Kitsu) for the correct season entry.
     */
    suspend fun resolveIdsForImdbEpisode(
        imdbId: String,
        season: Int,
        episode: Int
    ): ResolvedIds? {
        if (clientId.isBlank()) {
            val cacheKey = "arm:imdb:$imdbId:s$season"
            idsCache[cacheKey]?.let { return it }
            return resolveViaArm(source = "imdb", id = imdbId, season = season)?.also {
                idsCache[cacheKey] = it
            }
        }
        val base = resolveIds("imdb", imdbId) ?: return null
        if (base.type != "anime") return base

        // If the parent entry already owns this season, no sibling lookup needed.
        val baseSeason = base.tvdbSeason
        if (baseSeason != null && baseSeason == season) return base

        // Fetch the parent with full_anime_seasons to discover per-season entries.
        val seasonSimklId = resolveSeasonSimklId(base.simklId, base.type, season)
        if (seasonSimklId != null && seasonSimklId != base.simklId) {
            val siblingIds = resolveIdsBySimklId(seasonSimklId, base.type)
            if (siblingIds != null) return siblingIds
        }

        return base
    }

    private suspend fun resolveSeasonSimklId(parentSimklId: Long, type: String, tvdbSeason: Int): Long? {
        val cacheKey = "anime_seasons:$parentSimklId"
        animeSeasonCache[cacheKey]?.let { seasons ->
            return seasons.firstOrNull { it.tvdbSeason == tvdbSeason }?.simklId
        }

        return try {
            val body = httpGet(
                "$baseUrl/$type/$parentSimklId?extended=full_anime_seasons&${commonParams()}"
            ) ?: return null
            val details = JSONObject(body)
            val seasonsArray = details.optJSONArray("mapped_tvdb_seasons") ?: return null

            val seasons = mutableListOf<AnimeSeasonEntry>()
            for (i in 0 until seasonsArray.length()) {
                val entry = seasonsArray.getJSONObject(i)
                val simklId = entry.optLong("simkl_id", -1L).takeIf { it > 0 } ?: continue
                val mappedTvdbSeason = entry.optInt("tvdb_season", -1).takeIf { it > 0 } ?: continue
                seasons.add(AnimeSeasonEntry(simklId, mappedTvdbSeason))
            }
            animeSeasonCache[cacheKey] = seasons
            seasons.firstOrNull { it.tvdbSeason == tvdbSeason }?.simklId
        } catch (e: Exception) {
            Log.d(TAG, "resolveSeasonSimklId anime:$parentSimklId season:$tvdbSeason failed: ${e.message}")
            null
        }
    }

    private suspend fun resolveIdsBySimklId(simklId: Long, type: String): ResolvedIds? {
        val cacheKey = "simkl:$simklId"
        idsCache[cacheKey]?.let { return it }

        return try {
            val detailsBody = httpGet("$baseUrl/$type/$simklId?extended=full&${commonParams()}") ?: return null
            val details = JSONObject(detailsBody)
            val ids = details.optJSONObject("ids")

            ResolvedIds(
                simklId = simklId,
                type = type,
                mal = ids?.optString("mal")?.takeIf { it.isNotBlank() },
                anilist = ids?.optString("anilist")?.takeIf { it.isNotBlank() },
                kitsu = ids?.optString("kitsu")?.takeIf { it.isNotBlank() },
                imdb = ids?.optString("imdb")?.takeIf { it.isNotBlank() },
                tvdbSeason = details.optInt("season", -1).takeIf { it > 0 }
            ).also { idsCache[cacheKey] = it }
        } catch (e: Exception) {
            Log.d(TAG, "resolveIdsBySimklId $type:$simklId failed: ${e.message}")
            null
        }
    }

    private suspend fun resolveViaRedirect(source: String, id: String, contentTypeHint: String? = null): RedirectResult? {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val typeParam = when (contentTypeHint?.trim()?.lowercase()) {
                "movie", "film" -> "&type=movie"
                "series", "tv", "show", "tvshow" -> "&type=tv"
                "anime" -> "&type=anime"
                else -> ""
            }
            val url = "$baseUrl/redirect?to=simkl&$source=$id$typeParam&${commonParams()}"
            val noRedirectClient = okHttpClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            val request = Request.Builder().url(url).get().build()
            val response = noRedirectClient.newCall(request).execute()
            val location = response.header("Location")
            response.close()
            location?.let { parseRedirectLocation(it) }
        }
    }

    private suspend fun resolveViaArm(
        source: String,
        id: String,
        season: Int?
    ): ResolvedIds? {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return null
        val armPath = when (source.trim().lowercase()) {
            "imdb" -> "imdb"
            "tmdb", "themoviedb" -> "themoviedb"
            else -> return null
        }
        val missKey = "$armPath:$cleanId:${season ?: 0}"
        if (armNotFoundCache.contains(missKey)) return null
        val imdbHint = cleanId.takeIf { armPath == "imdb" }
        return try {
            val encodedId = URLEncoder.encode(cleanId, "UTF-8")
            val body = httpGet("$ARM_API_BASE_URL/$armPath?id=$encodedId") ?: return null
            val resolved = parseArmResolvedIds(body, imdbId = imdbHint, season = season)
            if (resolved == null) {
                armNotFoundCache.add(missKey)
            }
            resolved
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "resolveViaArm $source:$cleanId failed: ${e.message}")
            null
        }
    }

    @Suppress("BlockingMethodInNonBlockingContext")
    private suspend fun httpGet(url: String): String? {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val request = Request.Builder().url(url).get().build()
            okHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }
    }

    private fun commonParams() = "client_id=$clientId&app-name=$appName&app-version=$appVersion"
    private val baseUrl get() = simklConfig.baseUrl

    companion object {
        private const val TAG = "SimklIdResolver"
        private const val ARM_API_BASE_URL = "https://arm.haglund.dev/api/v2"
    }
}

internal fun parseArmResolvedIds(
    jsonText: String,
    imdbId: String?,
    season: Int?
): SimklIdResolver.ResolvedIds? {
    val entries = runCatching { Json.parseToJsonElement(jsonText) as? JsonArray }
        .getOrNull()
        ?.mapNotNull { it as? JsonObject }
        ?: return null
    if (entries.isEmpty()) return null

    val withMalOrAnilist = entries.filter {
        it.armPositiveId("myanimelist") != null || it.armPositiveId("anilist") != null
    }
    val candidates = withMalOrAnilist.ifEmpty {
        entries.filter { it.armPositiveId("kitsu") != null }
    }
    if (candidates.isEmpty()) return null

    fun JsonObject.isTv(): Boolean = armString("media").equals("TV", ignoreCase = true)
    fun JsonObject.matchesSeason(target: Int): Boolean =
        armInt("themoviedb-season") == target || armInt("thetvdb-season") == target

    val targetSeason = season?.takeIf { it > 0 }
    val selected = (if (targetSeason != null) {
        candidates.firstOrNull { it.isTv() && it.matchesSeason(targetSeason) }
            ?: candidates.firstOrNull { it.matchesSeason(targetSeason) }
    } else null)
        ?: candidates.firstOrNull { it.isTv() && it.matchesSeason(1) }
        ?: candidates.firstOrNull {
            it.isTv() &&
                it.armInt("themoviedb-season") != 0 &&
                it.armInt("thetvdb-season") != 0
        }
        ?: candidates.firstOrNull { it.isTv() }
        ?: candidates.firstOrNull()
        ?: return null

    val resolvedImdb = selected.armString("imdb") ?: imdbId?.trim()?.takeIf { it.isNotEmpty() }
    val resolvedTvdbSeason = selected.armInt("thetvdb-season")?.takeIf { it > 0 }
        ?: selected.armInt("themoviedb-season")?.takeIf { it > 0 }
        ?: targetSeason

    return SimklIdResolver.ResolvedIds(
        simklId = selected.armLong("simkl")?.takeIf { it > 0 } ?: 0L,
        type = "anime",
        mal = selected.armPositiveId("myanimelist"),
        anilist = selected.armPositiveId("anilist"),
        kitsu = selected.armPositiveId("kitsu"),
        imdb = resolvedImdb,
        tvdbSeason = resolvedTvdbSeason
    )
}

private fun JsonObject.armPrimitive(key: String): JsonPrimitive? =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }

private fun JsonObject.armString(key: String): String? =
    armPrimitive(key)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

private fun JsonObject.armInt(key: String): Int? = armPrimitive(key)?.intOrNull

private fun JsonObject.armLong(key: String): Long? = armPrimitive(key)?.longOrNull

private fun JsonObject.armPositiveId(key: String): String? {
    val primitive = armPrimitive(key) ?: return null
    val numeric = primitive.longOrNull
    if (numeric != null) return numeric.takeIf { it > 0 }?.toString()
    return primitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private data class AnimeSeasonEntry(val simklId: Long, val tvdbSeason: Int)
