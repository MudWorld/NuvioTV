package com.nuvio.tv.ui.screens.player

import android.widget.Toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * WatchParty item 10: sleep timer ("Ende der Folge" / 15 / 30 / 60 / 90 min).
 * Same pattern as the still-watching prompt: pause locally, do not leave the player.
 * In a watch party only this TV pauses (the timer never sends party commands itself).
 */
internal object SleepTimerRules {
    const val END_OF_EPISODE = -1
    val OPTIONS_MINUTES = listOf(0, END_OF_EPISODE, 15, 30, 60, 90)

    fun label(minutes: Int, german: Boolean = true): String = when (minutes) {
        0 -> if (german) "Aus" else "Off"
        END_OF_EPISODE -> if (german) "Ende der Folge" else "End of episode"
        else -> if (german) "$minutes Min." else "$minutes min"
    }

    /** "noch 12 Min." for the button hint; null when no timed timer runs. */
    fun remainingLabel(endsAtMs: Long?, nowMs: Long, german: Boolean = true): String? {
        if (endsAtMs == null) return null
        val remainingMin = ((endsAtMs - nowMs).coerceAtLeast(0L) + 59_999L) / 60_000L
        return if (german) "noch $remainingMin Min." else "$remainingMin min left"
    }
}

internal fun PlayerRuntimeController.setSleepTimer(minutes: Int) {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    sleepTimerEndOfEpisode = minutes == SleepTimerRules.END_OF_EPISODE
    val endsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else null
    _uiState.update {
        it.copy(sleepTimerEndsAtMs = endsAt, sleepTimerEndOfEpisode = sleepTimerEndOfEpisode)
    }
    val german = com.nuvio.tv.watchparty.WatchPartyLanguagePrefs.effectiveTmdbLanguage() != "en"
    if (minutes != 0) {
        Toast.makeText(
            context,
            (if (german) "Sleep-Timer: " else "Sleep timer: ") + SleepTimerRules.label(minutes, german),
            Toast.LENGTH_SHORT
        ).show()
    }
    if (minutes <= 0) return
    val job = scope.launch {
        try {
            delay(minutes * 60_000L)
            fireSleepTimer()
        } finally {
            if (sleepTimerJob === coroutineContext.job) sleepTimerJob = null
        }
    }
    sleepTimerJob = job
}

/** Called by the next-episode logic when the current episode reaches its end card. */
internal fun PlayerRuntimeController.consumeSleepTimerAtEpisodeEnd(): Boolean {
    if (!sleepTimerEndOfEpisode) return false
    fireSleepTimer()
    return true
}

internal fun PlayerRuntimeController.fireSleepTimer() {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    sleepTimerEndOfEpisode = false
    pauseForStillWatchingPrompt()
    _uiState.update {
        it.copy(
            sleepTimerEndsAtMs = null,
            sleepTimerEndOfEpisode = false,
            postPlayMode = null,
            showControls = true
        )
    }
    val german = com.nuvio.tv.watchparty.WatchPartyLanguagePrefs.effectiveTmdbLanguage() != "en"
    Toast.makeText(
        context,
        if (german) "Gute Nacht – Sleep-Timer hat pausiert" else "Good night – sleep timer paused playback",
        Toast.LENGTH_LONG
    ).show()
}

/** WatchParty item 12: second subtitle (mpv only; ExoPlayer has no secondary subtitle renderer). */
internal fun PlayerRuntimeController.selectSecondarySubtitleTrack(index: Int) {
    if (!isUsingMpvEngine()) return
    val track = _uiState.value.subtitleTracks.getOrNull(index)
    val trackId = track?.trackId?.toIntOrNull()
    val ok = mpvView?.selectSecondarySubtitleTrackById(if (index < 0) null else trackId) == true
    if (ok || index < 0) {
        _uiState.update { it.copy(secondarySubtitleTrackIndex = if (index < 0 || trackId == null) -1 else index) }
    }
}
