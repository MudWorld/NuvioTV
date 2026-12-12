package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.watchparty.Wp
import kotlinx.coroutines.flow.MutableStateFlow

/** WatchParty: visibility of the tools dialog (kept outside the auto-hiding controls). */
internal object WatchPartyPlayerToolsUi {
    val visible = MutableStateFlow(false)
}

/**
 * WatchParty player tools: sleep timer (item 10) and a second subtitle line (item 12, mpv only).
 */
@Composable
internal fun WatchPartyPlayerToolsDialog(
    uiState: PlayerUiState,
    isUsingMpv: Boolean,
    onEvent: (PlayerEvent) -> Unit,
    onDismiss: () -> Unit
) {
    val german = com.nuvio.tv.watchparty.WatchPartyLanguagePrefs.effectiveTmdbLanguage() != "en"
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(NuvioTheme.radii.xl))
                .background(NuvioTheme.colors.BackgroundElevated)
                .verticalScroll(rememberScrollState())
                .padding(NuvioTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Sleep-Timer",
                style = MaterialTheme.typography.headlineSmall,
                color = NuvioTheme.colors.TextPrimary
            )
            val running = when {
                uiState.sleepTimerEndOfEpisode -> SleepTimerRules.label(SleepTimerRules.END_OF_EPISODE, german)
                else -> SleepTimerRules.remainingLabel(uiState.sleepTimerEndsAtMs, System.currentTimeMillis(), german)
            }
            Text(
                text = running?.let { Wp.t("Aktiv: $it", "Active: $it") } ?: Wp.t("Aus", "Off"),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
            SleepTimerRules.OPTIONS_MINUTES.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { minutes ->
                        DialogButton(
                            text = SleepTimerRules.label(minutes, german),
                            onClick = {
                                onEvent(PlayerEvent.OnSetSleepTimer(minutes))
                                onDismiss()
                            },
                            isPrimary = false,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Text(
                text = Wp.t("Zweiter Untertitel", "Second subtitle"),
                style = MaterialTheme.typography.headlineSmall,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.padding(top = 8.dp)
            )
            if (!isUsingMpv) {
                Text(
                    text = Wp.t(
                        "Nur mit dem mpv-Player möglich (Mehr → Player wechseln).",
                        "Only with the mpv player (More → switch player)."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary
                )
            }
            val tracks = uiState.subtitleTracks
            DialogButton(
                text = Wp.t("Aus", "Off") + if (uiState.secondarySubtitleTrackIndex < 0) "  ✓" else "",
                onClick = { onEvent(PlayerEvent.OnSelectSecondarySubtitleTrack(-1)) },
                isPrimary = false,
                enabled = isUsingMpv,
                modifier = Modifier.fillMaxWidth()
            )
            tracks.forEach { track ->
                val isMain = track.index == uiState.selectedSubtitleTrackIndex
                val label = listOfNotNull(track.language?.uppercase(), track.name.takeIf { it.isNotBlank() })
                    .joinToString(" · ")
                    .ifBlank { "#${track.index + 1}" }
                DialogButton(
                    text = label +
                        (if (isMain) Wp.t("  (Haupt-Untertitel)", "  (main subtitle)") else "") +
                        (if (track.index == uiState.secondarySubtitleTrackIndex) "  ✓" else ""),
                    onClick = { onEvent(PlayerEvent.OnSelectSecondarySubtitleTrack(track.index)) },
                    isPrimary = false,
                    enabled = isUsingMpv && !isMain,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (tracks.isEmpty()) {
                Text(
                    text = Wp.t("Diese Quelle hat keine eingebauten Untertitel.", "This source has no built-in subtitles."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary
                )
            }
        }
    }
}
