package com.nuvio.tv.watchparty

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.LocaleCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * WatchParty device-local source language selection (never synced across devices).
 * Matches PC/iPad/iPhone/Apple TV: Deutsch only, English only, or Both.
 */
enum class SourceLanguageMode(val code: String, val label: String) {
    GERMAN_ONLY("de", "Nur Deutsch"),
    ENGLISH_ONLY("en", "Nur Englisch"),
    BOTH("both", "Deutsch & Englisch"),
    ;

    companion object {
        fun fromCodeOrNull(value: String?): SourceLanguageMode? =
            when (value?.trim()?.lowercase()) {
                "de", "german", "german_only" -> GERMAN_ONLY
                "en", "english", "english_only" -> ENGLISH_ONLY
                "both", "all" -> BOTH
                else -> null
            }

        fun defaultForLocaleTag(tag: String?): SourceLanguageMode {
            val normalized = tag?.trim()?.lowercase().orEmpty()
            return when {
                normalized.startsWith("en") -> ENGLISH_ONLY
                normalized.startsWith("de") -> GERMAN_ONLY
                normalized.isEmpty() -> {
                    val sys = Locale.getDefault().language.lowercase()
                    if (sys == "en") ENGLISH_ONLY else GERMAN_ONLY
                }
                else -> GERMAN_ONLY
            }
        }
    }
}

object WatchPartyLanguagePrefs {
    private const val PREFS_NAME = "app_locale"
    private const val KEY_LOCALE = "locale_tag"
    private const val KEY_SOURCE_MODE = "watchparty_source_language_mode"
    private const val KEY_TITLE_MODES = "watchparty_source_language_per_title"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _mode = MutableStateFlow(SourceLanguageMode.GERMAN_ONLY)
    val mode: StateFlow<SourceLanguageMode> = _mode.asStateFlow()

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val storedTag = sp.getString(KEY_LOCALE, null)?.takeIf { it.isNotEmpty() }
        val storedMode = SourceLanguageMode.fromCodeOrNull(sp.getString(KEY_SOURCE_MODE, null))
        val effectiveTag = when {
            storedTag != null -> storedTag
            storedMode == SourceLanguageMode.ENGLISH_ONLY -> "en"
            storedMode == SourceLanguageMode.GERMAN_ONLY -> "de"
            else -> ""
        }
        if (effectiveTag.isNotEmpty() && LocaleCache.localeTag != effectiveTag) {
            LocaleCache.localeTag = effectiveTag
        }
        _mode.value = storedMode ?: SourceLanguageMode.defaultForLocaleTag(effectiveTag)
        _titleModes.value = TitleLanguageOverrides.decode(sp.getString(KEY_TITLE_MODES, null))
    }

    // WatchParty: per-title DE/EN choice from the detail page. Kept only on this device, never touches the app locale.
    private val _titleModes = MutableStateFlow<Map<String, SourceLanguageMode>>(emptyMap())
    val titleModes: StateFlow<Map<String, SourceLanguageMode>> = _titleModes.asStateFlow()

    fun effectiveMode(): SourceLanguageMode = _mode.value

    /** Source language for one title (meta id, video id like `tt1:2:3` or cache key `series|tt1:2:3`). */
    fun effectiveMode(contentId: String?): SourceLanguageMode =
        TitleLanguageOverrides.resolve(_titleModes.value, contentId) ?: _mode.value

    fun modeFor(contentId: String?): SourceLanguageMode = effectiveMode(contentId)

    fun titleOverride(contentId: String?): SourceLanguageMode? =
        TitleLanguageOverrides.resolve(_titleModes.value, contentId)

    /** null = back to the device-wide setting. */
    fun setTitleMode(context: Context, contentId: String, mode: SourceLanguageMode?) {
        val key = TitleLanguageOverrides.baseId(contentId) ?: return
        val sp = prefs ?: context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { prefs = it }
        val next = _titleModes.value.toMutableMap()
        if (mode == null) next.remove(key) else next[key] = mode
        _titleModes.value = next
        sp.edit().putString(KEY_TITLE_MODES, TitleLanguageOverrides.encode(next)).apply()
    }

    fun effectiveTmdbLanguage(): String {
        val tag = LocaleCache.localeTag
            .takeIf { it != LocaleCache.UNSET && it.isNotBlank() }
            ?.lowercase()
        return when {
            tag != null && tag.startsWith("en") -> "en"
            tag != null && tag.startsWith("de") -> "de"
            _mode.value == SourceLanguageMode.ENGLISH_ONLY -> "en"
            else -> "de"
        }
    }

    fun effectiveTmdbLocale(): String =
        if (effectiveTmdbLanguage() == "en") "en-US" else "de-DE"

    fun setSourceLanguageMode(context: Context, newMode: SourceLanguageMode): Boolean {
        val sp = prefs ?: context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { prefs = it }
        val previousMode = _mode.value
        sp.edit().putString(KEY_SOURCE_MODE, newMode.code).apply()
        _mode.value = newMode
        val syncedTag = when (newMode) {
            SourceLanguageMode.ENGLISH_ONLY -> "en"
            SourceLanguageMode.GERMAN_ONLY -> "de"
            SourceLanguageMode.BOTH -> null
        }
        var localeChanged = false
        if (syncedTag != null) {
            val currentTag = sp.getString(KEY_LOCALE, null).orEmpty()
            if (currentTag != syncedTag) {
                sp.edit().putString(KEY_LOCALE, syncedTag).apply()
                LocaleCache.localeTag = syncedTag
                localeChanged = true
            }
        }
        if (previousMode != newMode || localeChanged) {
            com.nuvio.tv.core.tmdb.LocalizedTitles.clearMemoryCache()
        }
        return localeChanged
    }

    fun syncFromAppLocale(context: Context, newTag: String?) {
        val sp = prefs ?: context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { prefs = it }
        if (_mode.value != SourceLanguageMode.BOTH) {
            val defaultMode = SourceLanguageMode.defaultForLocaleTag(newTag)
            if (_mode.value != defaultMode) {
                sp.edit().putString(KEY_SOURCE_MODE, defaultMode.code).apply()
                _mode.value = defaultMode
            }
        }
        com.nuvio.tv.core.tmdb.LocalizedTitles.clearMemoryCache()
    }

    fun matchesScraper(contentLanguages: List<String>, activeMode: SourceLanguageMode = _mode.value): Boolean {
        val normalized = contentLanguages.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return when (activeMode) {
            SourceLanguageMode.GERMAN_ONLY -> normalized.isEmpty() || normalized.any { it == "de" || it.startsWith("de-") }
            SourceLanguageMode.ENGLISH_ONLY -> normalized.any { it == "en" || it.startsWith("en-") }
            SourceLanguageMode.BOTH -> normalized.isEmpty() || normalized.any {
                it == "de" || it.startsWith("de-") || it == "en" || it.startsWith("en-")
            }
        }
    }
}

/** Pure helpers for the per-title language map (unit tested). */
object TitleLanguageOverrides {
    private const val MAX_ENTRIES = 300
    private val episodeSuffix = Regex(""":\d+:\d+$""")

    /** `series|tt1:2:3` → `tt1`, `tmdb:99:1:4` → `tmdb:99`, `tt1` → `tt1`. */
    fun baseId(raw: String?): String? {
        var id = raw?.trim().orEmpty()
        if (id.isEmpty()) return null
        if ('|' in id) id = id.substringAfter('|')
        id = id.replace(episodeSuffix, "")
        return id.ifBlank { null }
    }

    fun resolve(map: Map<String, SourceLanguageMode>, raw: String?): SourceLanguageMode? {
        if (map.isEmpty() || raw.isNullOrBlank()) return null
        val base = baseId(raw) ?: return null
        map[base]?.let { return it }
        // ids like `tt1:5` (season-less episode ids) fall back to the part before the first colon
        val head = base.substringBefore(':')
        return if (!base.startsWith("tmdb:") && head != base) map[head] else null
    }

    /** Device-wide → DE → EN → DE+EN → device-wide … */
    fun next(current: SourceLanguageMode?): SourceLanguageMode? = when (current) {
        null -> SourceLanguageMode.GERMAN_ONLY
        SourceLanguageMode.GERMAN_ONLY -> SourceLanguageMode.ENGLISH_ONLY
        SourceLanguageMode.ENGLISH_ONLY -> SourceLanguageMode.BOTH
        SourceLanguageMode.BOTH -> null
    }

    fun shortLabel(mode: SourceLanguageMode): String = when (mode) {
        SourceLanguageMode.GERMAN_ONLY -> "DE"
        SourceLanguageMode.ENGLISH_ONLY -> "EN"
        SourceLanguageMode.BOTH -> "DE+EN"
    }

    fun encode(map: Map<String, SourceLanguageMode>): String =
        map.entries.toList().takeLast(MAX_ENTRIES).joinToString("\n") { "${it.key}\t${it.value.code}" }

    fun decode(raw: String?): Map<String, SourceLanguageMode> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, SourceLanguageMode>()
        raw.split('\n').forEach { line ->
            val key = line.substringBefore('\t').trim()
            val mode = SourceLanguageMode.fromCodeOrNull(line.substringAfter('\t', ""))
            if (key.isNotEmpty() && mode != null) out[key] = mode
        }
        return out
    }
}
