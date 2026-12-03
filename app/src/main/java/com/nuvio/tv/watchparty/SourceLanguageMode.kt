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
    }

    fun effectiveMode(): SourceLanguageMode = _mode.value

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
