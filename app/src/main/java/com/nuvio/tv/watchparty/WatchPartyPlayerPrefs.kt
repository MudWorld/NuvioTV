package com.nuvio.tv.watchparty

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * WatchParty player switches (device-local, never synced):
 * filler skip, silent source fallback, subtitles that follow the source language.
 */
object WatchPartyPlayerPrefs {
    private const val PREFS = "watchparty_player"
    private const val KEY_SKIP_FILLER = "skip_filler"
    private const val KEY_SILENT_FALLBACK = "silent_fallback"
    private const val KEY_SUBTITLES_FOLLOW_SOURCE = "subtitles_follow_source"
    private const val KEY_SHOW_FILLER_BADGES = "show_filler_badges"

    @Volatile private var prefs: SharedPreferences? = null

    private val _skipFiller = MutableStateFlow(false)
    val skipFiller: StateFlow<Boolean> = _skipFiller.asStateFlow()
    private val _silentFallback = MutableStateFlow(true)
    val silentFallback: StateFlow<Boolean> = _silentFallback.asStateFlow()
    private val _subtitlesFollowSource = MutableStateFlow(true)
    val subtitlesFollowSource: StateFlow<Boolean> = _subtitlesFollowSource.asStateFlow()
    private val _showFillerBadges = MutableStateFlow(true)
    val showFillerBadges: StateFlow<Boolean> = _showFillerBadges.asStateFlow()

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = sp
        _skipFiller.value = sp.getBoolean(KEY_SKIP_FILLER, false)
        _silentFallback.value = sp.getBoolean(KEY_SILENT_FALLBACK, true)
        _subtitlesFollowSource.value = sp.getBoolean(KEY_SUBTITLES_FOLLOW_SOURCE, true)
        _showFillerBadges.value = sp.getBoolean(KEY_SHOW_FILLER_BADGES, true)
    }

    fun setSkipFiller(value: Boolean) = put(KEY_SKIP_FILLER, value) { _skipFiller.value = it }
    fun setSilentFallback(value: Boolean) = put(KEY_SILENT_FALLBACK, value) { _silentFallback.value = it }
    fun setSubtitlesFollowSource(value: Boolean) = put(KEY_SUBTITLES_FOLLOW_SOURCE, value) { _subtitlesFollowSource.value = it }
    fun setShowFillerBadges(value: Boolean) = put(KEY_SHOW_FILLER_BADGES, value) { _showFillerBadges.value = it }

    private inline fun put(key: String, value: Boolean, apply: (Boolean) -> Unit) {
        apply(value)
        prefs?.edit()?.putBoolean(key, value)?.apply()
    }
}
