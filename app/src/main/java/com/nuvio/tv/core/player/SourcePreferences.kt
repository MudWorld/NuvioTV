package com.nuvio.tv.core.player

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.domain.model.Stream
import org.json.JSONObject

/**
 * WatchParty: learns which providers this profile watches (same idea as the PC's SmartStreamSelector and the
 * Apple TV's SourcePreferences).
 *
 * Every stream that starts is remembered per series and overall: provider (plugin or add-on, e.g. "Aniworld") and
 * format (MP4 / HLS). [rank] sorts candidates by that for the SMART auto-play mode: the provider used last for the
 * series first, then the most watched providers, MP4 before HLS. Episodes split for German TV come as "Teil 1/2" and
 * "Teil 2/2" from the plugins; automatic picks never start with a later part.
 */
object SourcePreferences {
    private const val PREFS = "watchparty_source_preferences"
    private const val KEY = "data_v1"
    private const val MAX_SERIES = 400
    private var prefs: SharedPreferences? = null

    /** Series the current stream search belongs to (set by the stream screen and the player). */
    @Volatile
    var activeSeriesKey: String? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    enum class Format { MP4, HLS, TORRENT, UNKNOWN }

    private val partPattern = Regex("""Teil (\d+)/(\d+)""")

    fun providerKey(stream: Stream): String =
        (stream.pluginSourceName?.takeIf { it.isNotBlank() } ?: stream.addonName).trim().lowercase()

    fun format(stream: Stream): Format {
        if (!stream.infoHash.isNullOrBlank() && stream.url.isNullOrBlank()) return Format.TORRENT
        val url = stream.url.orEmpty().lowercase()
        if (url.contains(".m3u8") || url.contains("/hls")) return Format.HLS
        if (Regex("""\.(mp4|m4v|mkv|webm|mov)(\?|#|$|/)""").containsMatchIn(url)) return Format.MP4
        val text = listOfNotNull(stream.quality, stream.name, stream.title, stream.description).joinToString(" ")
        if (Regex("""\bHLS\b|m3u8""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return Format.HLS
        if (Regex("""\bMP4\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return Format.MP4
        return Format.UNKNOWN
    }

    /** "Teil 2/2" when [streamName] is part 1 of 2; null when it is no split episode or the last part. */
    fun nextPartLabel(streamName: String?): String? {
        val match = partPattern.find(streamName ?: return null) ?: return null
        val part = match.groupValues[1].toIntOrNull() ?: return null
        val total = match.groupValues[2].toIntOrNull() ?: return null
        return if (part < total) "Teil ${part + 1}/$total" else null
    }

    private fun normalizedSeriesKey(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = trimmed.split(':')
        return if (parts.size >= 3 && parts.last().toIntOrNull() != null && parts[parts.size - 2].toIntOrNull() != null) {
            parts.dropLast(2).joinToString(":")
        } else {
            trimmed
        }
    }

    fun score(stream: Stream, seriesKey: String? = activeSeriesKey): Int {
        val part = partPattern.find(stream.name.orEmpty())
        if (part != null && (part.groupValues[1].toIntOrNull() ?: 1) > 1) return -1_000_000
        val data = load()
        val provider = providerKey(stream)
        val format = format(stream)
        var score = when (format) {
            Format.MP4 -> 40
            Format.UNKNOWN -> 15
            Format.HLS -> 0
            Format.TORRENT -> -25
        }
        normalizedSeriesKey(seriesKey)?.let { key ->
            data.optJSONObject("series")?.optJSONObject(key)?.let { series ->
                if (series.optString("lastProvider") == provider) score += 120
                score += minOf(series.optJSONObject("plays")?.optInt(provider) ?: 0, 6) * 8
                if (series.optString("lastFormat") == format.name) score += 15
            }
        }
        data.optJSONObject("providers")?.optJSONObject(provider)?.let { stat ->
            score += (minOf(stat.optInt("plays"), 30) * 1.5).toInt()
        }
        return score
    }

    /** Best first; equal scores keep the list order. */
    fun rank(streams: List<Stream>, seriesKey: String? = activeSeriesKey): List<Stream> =
        streams.withIndex()
            .sortedWith(compareByDescending<IndexedValue<Stream>> { score(it.value, seriesKey) }.thenBy { it.index })
            .map { it.value }

    @Synchronized
    fun record(seriesKey: String?, stream: Stream) {
        val store = prefs ?: return
        val provider = providerKey(stream)
        if (provider.isBlank()) return
        val format = format(stream)
        val data = load()
        val providers = data.optJSONObject("providers") ?: JSONObject()
        val stat = providers.optJSONObject(provider) ?: JSONObject()
        stat.put("plays", stat.optInt("plays") + 1)
        stat.put("lastPlay", System.currentTimeMillis())
        providers.put(provider, stat)
        data.put("providers", providers)
        normalizedSeriesKey(seriesKey)?.let { key ->
            val seriesAll = data.optJSONObject("series") ?: JSONObject()
            val series = seriesAll.optJSONObject(key) ?: JSONObject()
            series.put("lastProvider", provider)
            series.put("lastFormat", format.name)
            val plays = series.optJSONObject("plays") ?: JSONObject()
            plays.put(provider, plays.optInt(provider) + 1)
            series.put("plays", plays)
            series.put("updated", System.currentTimeMillis())
            seriesAll.put(key, series)
            if (seriesAll.length() > MAX_SERIES) {
                val oldest = seriesAll.keys().asSequence().toList()
                    .sortedBy { seriesAll.optJSONObject(it)?.optLong("updated") ?: 0L }
                    .take(seriesAll.length() - MAX_SERIES)
                oldest.forEach { seriesAll.remove(it) }
            }
            data.put("series", seriesAll)
        }
        store.edit().putString(KEY, data.toString()).apply()
    }

    private fun load(): JSONObject =
        prefs?.getString(KEY, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
}
