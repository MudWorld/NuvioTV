package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * WatchParty item 21: the player executes iPhone/iPad remote commands (play/pause, seek, stop)
 * and reports what plays to the remote's device list. `open` is handled by the nav host.
 */
internal fun PlayerRuntimeController.startRemoteControlBridge() {
    val remote = com.nuvio.tv.core.party.DeviceRemoteChannel.instance ?: return
    val job = scope.launch {
        remote.commands.collect { command ->
            when (command.action) {
                "play_pause" -> onEvent(PlayerEvent.OnPlayPause)
                "seek_by" -> command.value?.let { onEvent(PlayerEvent.OnSeekBy((it * 1000).toLong())) }
                "seek_to" -> command.value?.let { onEvent(PlayerEvent.OnSeekTo((it * 1000).toLong().coerceAtLeast(0L))) }
                "stop" -> _uiState.update { it.copy(pendingExitReason = PlayerExitReason.RemoteStop) }
            }
        }
    }
    val reporter = scope.launch {
        while (isActive) {
            val state = _uiState.value
            val timeline = playbackTimeline.value
            val title = listOfNotNull(
                state.contentName?.takeIf { it.isNotBlank() },
                state.title.takeIf { it.isNotBlank() && it != state.contentName }
            ).joinToString(" – ").ifBlank { state.title }
            remote.nowPlaying.value = com.nuvio.tv.core.party.RemotePlaying(
                title = title,
                positionMs = timeline.currentPosition,
                durationMs = timeline.duration,
                paused = !state.isPlaying
            )
            delay(2_000L)
        }
    }
    reporter.invokeOnCompletion {
        remote.nowPlaying.value = null
        job.cancel()
    }
    remoteBridgeJob = reporter
}

/**
 * WatchParty Build 19: reports active playback (`friends_activity`) while watching
 * and supplies the current title when a friend asks to watch along.
 */
internal fun PlayerRuntimeController.startFriendsActivityBridge() {
    val friends = com.nuvio.tv.watchparty.friends.FriendsRepository.instance ?: return
    if (canUseParty) {
        friends.setPlayer { currentPartyMedia() }
    }
    val job = scope.launch {
        while (isActive) {
            val state = _uiState.value
            val timeline = playbackTimeline.value
            val ready = canUseParty &&
                (state.isPlaying || timeline.currentPosition > 0L || timeline.duration > 0L) &&
                state.error == null &&
                !state.playbackEnded
            if (ready) {
                friends.reportActivity(
                    media = currentPartyMedia(),
                    positionMs = timeline.currentPosition,
                    durationMs = timeline.duration,
                    paused = !state.isPlaying,
                )
            }
            delay(2_000L)
        }
    }
    job.invokeOnCompletion {
        friends.setPlayer(null)
    }
    friendsActivityJob = job
}
