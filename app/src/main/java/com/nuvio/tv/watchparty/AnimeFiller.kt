package com.nuvio.tv.watchparty

import android.util.Log
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.repository.SimklIdResolver
import com.nuvio.tv.domain.model.Video
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Kind of an anime episode as the WatchParty server reports it (Jikan data, cached there 7 days). */
enum class FillerKind { FILLER, RECAP, CANON;

    companion object {
        fun parse(value: String?): FillerKind? = when (value?.trim()?.lowercase()) {
            "filler" -> FILLER
            "recap" -> RECAP
            "canon", "mixed" -> CANON
            else -> null
        }
    }
}

/** Pure parts of the filler logic (unit tested). */
object AnimeFillerRules {
    fun parseEpisodes(body: String): Map<Int, FillerKind> {
        val episodes = runCatching { JSONObject(body).optJSONObject("episodes") }.getOrNull() ?: return emptyMap()
        val out = HashMap<Int, FillerKind>()
        episodes.keys().forEach { key ->
            val number = key.toIntOrNull() ?: return@forEach
            FillerKind.parse(episodes.optString(key))?.let { out[number] = it }
        }
        return out
    }

    /** Which videos to skip when "Filler überspringen" is on: only real filler, never recap/canon. */
    fun shouldSkip(kind: FillerKind?): Boolean = kind == FillerKind.FILLER
}

/**
 * WatchParty: anime filler badges + "skip filler" (item 7).
 * MAL id comes from the meta id (mal:/kitsu:) or from IMDB/TMDB via the Simkl resolver the skip-intro feature uses.
 * Nothing found → empty map, the UI simply shows no badges.
 */
@Singleton
class AnimeFillerRepository @Inject constructor(
    private val simklResolver: SimklIdResolver,
    private val tmdbService: TmdbService,
) {
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .build()
    }
    private val malEpisodes = ConcurrentHashMap<String, Map<Int, FillerKind>>()
    /** "<metaId>|<season>" → videoId → kind */
    private val seasonKinds = ConcurrentHashMap<String, Map<String, FillerKind>>()

    init {
        instance = this
    }

    fun cachedKind(metaId: String?, video: Video): FillerKind? {
        if (metaId.isNullOrBlank()) return null
        return seasonKinds["$metaId|${video.season}"]?.get(video.id)
    }

    fun isLoaded(metaId: String, season: Int?): Boolean = seasonKinds.containsKey("$metaId|$season")

    /** Badges for one season of the detail page (videoId → kind). */
    suspend fun kindsFor(metaId: String, season: Int?, videos: List<Video>): Map<String, FillerKind> {
        val key = "$metaId|$season"
        seasonKinds[key]?.let { return it }
        val seasonVideos = videos.filter { it.season == season && it.episode != null }
        if (seasonVideos.isEmpty()) return emptyMap()
        val result = runCatching { resolve(metaId, season, seasonVideos) }
            .onFailure { Log.d(TAG, "filler lookup $metaId failed: ${it.message}") }
            .getOrNull()
            .orEmpty()
        seasonKinds[key] = result
        return result
    }

    private suspend fun resolve(metaId: String, season: Int?, videos: List<Video>): Map<String, FillerKind> {
        val parts = metaId.split(':')
        val firstEpisode = videos.minOf { it.episode ?: Int.MAX_VALUE }
        var mapping: List<SimklIdResolver.EpisodeMapping> = emptyList()
        val malId: String? = when (parts[0]) {
            "mal" -> parts.getOrNull(1)
            "kitsu" -> parts.getOrNull(1)?.let { simklResolver.resolveIds("kitsu", it)?.mal }
            else -> {
                val imdb = when {
                    parts[0].matches(Regex("tt\\d+")) -> parts[0]
                    parts[0] == "tmdb" -> parts.getOrNull(1)?.toIntOrNull()?.let { tmdbService.tmdbToImdb(it, "tv") }
                    else -> null
                } ?: return emptyMap()
                val ids = simklResolver.resolveIdsForImdbEpisode(imdb, season ?: 1, firstEpisode) ?: return emptyMap()
                if (ids.type != "anime") return emptyMap()
                mapping = simklResolver.getEpisodeMapping(ids.simklId, ids.type)
                ids.mal
            }
        }
        if (malId.isNullOrBlank()) return emptyMap()
        val episodes = episodesForMal(malId)
        if (episodes.isEmpty()) return emptyMap()
        val out = HashMap<String, FillerKind>()
        videos.forEach { video ->
            val ep = video.episode ?: return@forEach
            val animeEp = mapping.firstOrNull { it.tvdbSeason == season && it.tvdbEpisode == ep }?.animeEpisode ?: ep
            episodes[animeEp]?.let { out[video.id] = it }
        }
        return out
    }

    suspend fun episodesForMal(malId: String): Map<Int, FillerKind> {
        malEpisodes[malId]?.let { return it }
        val parsed = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("$BASE_URL/v1/anime/filler?mal=$malId").get().build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) emptyMap() else AnimeFillerRules.parseEpisodes(response.body?.string().orEmpty())
                }
            }.getOrDefault(emptyMap())
        }
        if (parsed.isNotEmpty()) malEpisodes[malId] = parsed
        return parsed
    }

    companion object {
        private const val TAG = "AnimeFiller"
        private const val BASE_URL = "https://sync.mudworld.space"

        @Volatile
        var instance: AnimeFillerRepository? = null
            private set
    }
}
