@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.watchparty.friends

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.watchparty.Wp

/**
 * App-wide and player-safe friend notices:
 * - Non-actionable notices (online, watching, message, recommendation, info) float in the top-right corner.
 * - Actionable invitations / "Darf ich mitgucken?" questions open a D-Pad focusable card dialog so
 *   the TV user can accept or decline directly with the remote.
 */
@Composable
fun FriendsNoticesHost(
    friends: FriendsRepository,
    modifier: Modifier = Modifier,
) {
    val notices by friends.notices.collectAsStateWithLifecycle()
    val bannerNotices = notices.filter { it.invite == null }
    val activeInviteNotice = notices.lastOrNull { it.invite != null }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 24.dp, end = 28.dp)
                .focusProperties { canFocus = false },
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            bannerNotices.forEach { notice ->
                key(notice.id) {
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn() + slideInVertically { -it / 3 },
                        exit = fadeOut() + slideOutVertically { -it / 3 },
                    ) {
                        NoticeBannerCard(notice = notice)
                    }
                }
            }
        }

        val invite = activeInviteNotice?.invite
        if (activeInviteNotice != null && invite != null) {
            FriendInvitePromptDialog(
                notice = activeInviteNotice,
                invite = invite,
                onAccept = { friends.accept(invite) },
                onDecline = { friends.decline(invite) },
                onDismiss = { friends.dismissNotice(activeInviteNotice.id) },
            )
        }
    }
}

@Composable
private fun NoticeBannerCard(notice: FriendNotice) {
    Row(
        modifier = Modifier
            .widthIn(min = 260.dp, max = 420.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.95f))
            .border(1.dp, NuvioTheme.colors.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        notice.friend?.let { FriendPersonAvatar(person = it, size = 34.dp) }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = notice.text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            notice.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FriendInvitePromptDialog(
    notice: FriendNotice,
    invite: FriendInvite,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onDismiss: () -> Unit,
) {
    val acceptFocusRequester = remember(invite.id) { FocusRequester() }
    LaunchedEffect(invite.id) { acceptFocusRequester.requestFocusAfterFrames() }

    val title = if (invite.isAsk) {
        Wp.t("Mitgucken?", "Watch along?")
    } else {
        Wp.t("Watch Party Einladung", "Watch Party invitation")
    }
    val acceptLabel = if (invite.isAsk) {
        Wp.t("Erlauben", "Allow")
    } else {
        Wp.t("Beitreten", "Join")
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        width = 520.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FriendPersonAvatar(person = invite.from, size = 44.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = notice.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = NuvioTheme.colors.TextPrimary,
                )
                invite.media?.let { media ->
                    Text(
                        text = FriendsText.label(media),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary,
                    )
                }
            }
        }

        SettingsDialogActionRow {
            SettingsDialogActionButton(
                text = Wp.t("Ablehnen", "Decline"),
                onClick = onDecline,
            )
            Box(modifier = Modifier.focusRequester(acceptFocusRequester)) {
                SettingsDialogActionButton(
                    text = acceptLabel,
                    onClick = onAccept,
                    primary = true,
                )
            }
        }
    }
}
