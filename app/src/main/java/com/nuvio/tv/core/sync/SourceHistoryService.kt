package com.nuvio.tv.core.sync

import android.util.Log
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.Stream
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/** One source this profile played on some device (server table source_history). */
@Serializable
data class SourceHistoryEntry(
    @SerialName("content_id") val contentId: String,
    val season: Int? = null,
    val episode: Int? = null,
    val provider: String,
    @SerialName("stream_name") val streamName: String,
    val quality: String? = null,
    val language: String? = null,
    val device: String? = null,
    val platform: String? = null,
    @SerialName("watched_ms") val watchedMs: Long? = null,
)

/**
 * WatchParty: cross-device source history ("Zuletzt genutzt").
 * A stream picked in the source list is reported to the sync server once the player saved progress for 20 s;
 * the source list shows the newest entries of the same title from all devices above the add-on chips.
 * Same RPCs and labels as the PC/iPad/iPhone (SourceHistory.kt) and Apple TV (SourceHistory.swift) apps.
 */
@Singleton
class SourceHistoryService @Inject constructor(
    private val authManager: AuthManager,
    private val postgrest: Postgrest,
    private val profileManager: ProfileManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class Pending(val stream: Stream, val startedAt: Long)

    @Volatile private var pending: Pending? = null

    init {
        instance = this
    }

    fun noteStarted(stream: Stream) {
        val url = stream.url
        if (url != null && url.isNotBlank() && !url.startsWith("http")) return // local file, not a source
        pending = Pending(stream, System.currentTimeMillis())
    }

    /** Called from the player's progress save; reports the started source once, after 20 s of playback. */
    fun confirmPlaying(contentId: String?, season: Int?, episode: Int?) {
        val current = pending ?: return
        if (contentId.isNullOrBlank() || System.currentTimeMillis() - current.startedAt < 20_000L) return
        pending = null
        if (!authManager.isAuthenticated) return
        val stream = current.stream
        val provider = providerName(stream)
        val name = displayName(stream)
        if (provider.isBlank() || name.isBlank()) return
        val profileId = profileManager.activeProfileId.value
        scope.launch {
            runCatching {
                val params = buildJsonObject {
                    put("p_profile_id", profileId)
                    put("p_entries", buildJsonArray {
                        addJsonObject {
                            put("content_id", contentId)
                            season?.let { put("season", it) }
                            episode?.let { put("episode", it) }
                            put("provider", provider)
                            put("stream_name", name)
                            put("quality", quality(stream))
                            put("language", language(stream))
                            put("device", "Android TV")
                            put("platform", "Android TV")
                            put("watched_ms", System.currentTimeMillis())
                        }
                    })
                }
                postgrest.rpc("sync_push_source_history", params)
            }.onFailure { Log.w(TAG, "push failed: ${it.message}") }
        }
    }

    suspend fun load(contentId: String, season: Int?, episode: Int?): List<SourceHistoryEntry> {
        if (!authManager.isAuthenticated || contentId.isBlank()) return emptyList()
        return runCatching {
            val params = buildJsonObject {
                put("p_profile_id", profileManager.activeProfileId.value)
                put("p_content_id", contentId)
                season?.let { put("p_season", it) }
                episode?.let { put("p_episode", it) }
            }
            postgrest.rpc("sync_pull_source_history", params).decodeList<SourceHistoryEntry>()
        }.onFailure { Log.w(TAG, "pull failed: ${it.message}") }.getOrDefault(emptyList())
    }

    companion object {
        private const val TAG = "SourceHistory"

        @Volatile var instance: SourceHistoryService? = null
            private set

        fun providerName(stream: Stream): String =
            (stream.pluginSourceName?.takeIf { it.isNotBlank() } ?: stream.addonName).trim()

        fun displayName(stream: Stream): String =
            (stream.name?.takeIf { it.isNotBlank() } ?: stream.title.orEmpty())
                .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ").take(160)

        fun language(stream: Stream): String {
            val text = listOfNotNull(stream.name, stream.title, stream.description, stream.addonName)
                .joinToString(" ").lowercase()
            return when {
                "omu" in text || "ger sub" in text || "gersub" in text || "untertitel" in text -> "OmU"
                "deutsch" in text || "german" in text || "gerdub" in text || "[de" in text || " de " in text || "🇩🇪" in text -> "DE"
                "english" in text || "(en)" in text || "[en" in text || "🇬🇧" in text || "🇺🇸" in text -> "EN"
                else -> ""
            }
        }

        private val qualityRegex = Regex("""\b(2160p|4k|1440p|1080p|720p|480p|360p)\b""", RegexOption.IGNORE_CASE)

        fun quality(stream: Stream): String =
            listOfNotNull(stream.name, stream.title, stream.description).firstNotNullOfOrNull {
                qualityRegex.find(it)?.value?.lowercase()?.let { q -> if (q == "4k") "2160p" else q }
            }.orEmpty()

        /** Same provider and name, else same provider and language. */
        fun match(entry: SourceHistoryEntry, streams: List<Stream>): Stream? {
            val provider = entry.provider.trim().lowercase()
            val same = streams.filter { providerName(it).lowercase() == provider }
            same.firstOrNull { displayName(it) == entry.streamName }?.let { return it }
            val lang = entry.language.orEmpty()
            if (lang.isNotBlank()) same.firstOrNull { language(it) == lang }?.let { return it }
            return null
        }

        fun label(entry: SourceHistoryEntry, season: Int?, episode: Int?): Pair<String, String> {
            val title = listOf(entry.provider, entry.streamName.take(36), entry.language.orEmpty(), entry.quality.orEmpty())
                .filter { it.isNotBlank() }.distinct().joinToString(" · ")
            val info = buildList {
                if (entry.episode != null && (entry.season != season || entry.episode != episode)) {
                    add(if (entry.season != null) "S${entry.season} E${entry.episode}" else "E${entry.episode}")
                }
                entry.watchedMs?.let { ms ->
                    val days = ((System.currentTimeMillis() - ms).coerceAtLeast(0L) / 86_400_000L).toInt()
                    add(when (days) { 0 -> "heute"; 1 -> "gestern"; else -> "vor $days Tagen" })
                }
                entry.device?.takeIf { it.isNotBlank() }?.let { add("auf $it") }
            }.joinToString(" · ")
            return title to info
        }
    }
}
