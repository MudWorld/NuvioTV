package com.nuvio.tv.ui.screens.player

import android.util.Log
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * WatchParty item 3: silent source fallback.
 * A stream that shows no picture 8 s after start (and no retry is running), or that ends in the final error
 * branch (after the built-in retry and engine-failover chains gave up), is replaced by the next untried stream
 * of the same title from the source list. Off in a watch party and for torrents; at most 3 jumps per title.
 */
internal object SilentFallbackPolicy {
    const val START_TIMEOUT_MS = 8_000L
    const val MAX_JUMPS = 3

    fun isTorrentLike(url: String?): Boolean =
        url != null && (url.startsWith("magnet:", ignoreCase = true) || url.contains("127.0.0.1") || url.contains("localhost"))

    /** Next stream in list order (the list is already ranked) that has a playable url and was not tried. */
    fun pickNext(streams: List<Stream>, tried: Set<String>, currentUrl: String?): Stream? =
        streams.firstOrNull { stream ->
            val url = stream.getStreamUrl()
            !url.isNullOrBlank() &&
                url != currentUrl &&
                url !in tried &&
                stream.externalUrl.isNullOrBlank() &&
                !isTorrentLike(url)
        }
}

internal fun PlayerRuntimeController.startSilentFallbackWatcher() {
    scope.launch {
        _uiState.map { it.currentStreamUrl }.distinctUntilChanged().collect { url ->
            silentFallbackJob?.cancel()
            if (url.isNullOrBlank()) return@collect
            silentFallbackTried += url
            if (SilentFallbackPolicy.isTorrentLike(url) || _uiState.value.isTorrentStream) return@collect
            silentFallbackJob = scope.launch {
                var waited = 0
                while (true) {
                    delay(SilentFallbackPolicy.START_TIMEOUT_MS)
                    val state = _uiState.value
                    if (state.currentStreamUrl != url || hasRenderedFirstFrame || state.error != null) return@launch
                    if (!state.showLoadingOverlay && !state.isBuffering) return@launch
                    // a built-in retry is running: give it one more round before jumping
                    if ((startupRetryCount > 0 || errorRetryCount > 0) && waited < 1) {
                        waited++
                        continue
                    }
                    trySilentFallback(reason = "no picture after start")
                    return@launch
                }
            }
        }
    }
    scope.launch {
        _uiState.map { it.isPlaying }.distinctUntilChanged().collect { playing ->
            if (playing && hasRenderedFirstFrame) {
                silentFallbackJumps = 0
                silentFallbackLoadRequested = false
            }
        }
    }
    scope.launch {
        _uiState.map { it.error }.distinctUntilChanged().collect { error ->
            if (error != null) trySilentFallback(reason = "error: $error")
        }
    }
}

internal fun PlayerRuntimeController.trySilentFallback(reason: String): Boolean {
    if (!com.nuvio.tv.watchparty.WatchPartyPlayerPrefs.silentFallback.value) return false
    if (party.state.value.party != null) return false
    if (silentFallbackJumps >= SilentFallbackPolicy.MAX_JUMPS) return false
    val state = _uiState.value
    val next = SilentFallbackPolicy.pickNext(state.sourceAllStreams, silentFallbackTried, state.currentStreamUrl)
    if (next == null) {
        // the source list may not be loaded yet (player started directly): load it once and try again
        if (state.sourceAllStreams.isEmpty() && !state.isLoadingSourceStreams && !silentFallbackLoadRequested) {
            silentFallbackLoadRequested = true
            scope.launch {
                loadSourceStreams(forceRefresh = false)
                val started = System.currentTimeMillis()
                while (System.currentTimeMillis() - started < 20_000L) {
                    delay(500L)
                    val s = _uiState.value
                    if (!s.isLoadingSourceStreams && s.sourceAllStreams.isNotEmpty()) break
                }
                val s = _uiState.value
                if (!hasRenderedFirstFrame || s.error != null) trySilentFallback(reason)
            }
        }
        return false
    }
    silentFallbackJumps++
    Log.w(PlayerRuntimeController.TAG, "Silent fallback ($reason) → ${next.addonName} / ${next.name}")
    _uiState.update {
        it.copy(
            error = null,
            showLoadingOverlay = it.loadingOverlayEnabled,
            loadingMessage = com.nuvio.tv.watchparty.Wp.t("Quelle hakt – nehme die nächste …", "Source stuck – trying the next one …")
        )
    }
    switchToSourceStream(next)
    return true
}
