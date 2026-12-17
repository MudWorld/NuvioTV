@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.watchparty.friends

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.settingsRowBorder
import com.nuvio.tv.ui.screens.settings.settingsRowColors
import com.nuvio.tv.ui.screens.settings.settingsRowShape
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.watchparty.Wp

/**
 * TV friends screen: left pane with invites, requests and sorted friends list;
 * right pane with the selected friend's activity, chat and shared section.
 */
@Composable
fun FriendsScreen(
    showBuiltInHeader: Boolean = true,
    onNavigateToDetail: (itemId: String, itemType: String) -> Unit,
    viewModel: FriendsViewModel = hiltViewModel(),
) {
    val friendsRepo = viewModel.friends
    val state by friendsRepo.state.collectAsStateWithLifecycle()
    val available by friendsRepo.available.collectAsStateWithLifecycle()
    val now = rememberFriendsServerNow(friendsRepo)

    var selectedFriendId by rememberSaveable { mutableStateOf<String?>(null) }
    var togetherTab by rememberSaveable { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    val firstListFocusRequester = remember { FocusRequester() }
    val firstDetailFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        friendsRepo.refreshNow()
    }

    LaunchedEffect(state.friends) {
        val current = selectedFriendId
        if (current == null || state.friends.none { it.userId == current }) {
            selectedFriendId = state.friends.firstOrNull()?.userId
        }
    }

    LaunchedEffect(available, state.loaded) {
        firstListFocusRequester.requestFocusAfterFrames()
    }

    val selectedFriend = state.friends.firstOrNull { it.userId == selectedFriendId }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background)
            .padding(
                start = NuvioTheme.spacing.xxl,
                end = NuvioTheme.spacing.xxl,
                top = if (showBuiltInHeader) NuvioTheme.spacing.xl else 68.dp,
                bottom = NuvioTheme.spacing.xl,
            ),
    ) {
        if (!available) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = Wp.t("Freunde nicht verfügbar", "Friends unavailable"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = NuvioTheme.colors.TextPrimary,
                )
                Text(
                    text = Wp.t(
                        "Die Freundesliste ist nur mit WatchParty-Konto im Hauptprofil (Profil 1) aktiv.",
                        "The friends list is only available for a WatchParty account on the primary profile (Profile 1).",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl),
            ) {
                // Left pane: header, invites, requests, friends list
                Column(
                    modifier = Modifier
                        .weight(0.40f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val onlineCount = state.friends.count { it.isOnline }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = Wp.t("Freunde", "Friends"),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = NuvioTheme.colors.TextPrimary,
                            )
                            Text(
                                text = Wp.t("$onlineCount online", "$onlineCount online"),
                                style = MaterialTheme.typography.bodySmall,
                                color = NuvioTheme.colors.TextSecondary,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showAddDialog = true },
                                modifier = Modifier.focusRequester(firstListFocusRequester),
                                colors = ButtonDefaults.colors(
                                    containerColor = NuvioTheme.colors.BackgroundCard,
                                    contentColor = NuvioTheme.colors.TextPrimary,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PersonAdd,
                                    contentDescription = Wp.t("Freund hinzufügen", "Add friend"),
                                )
                            }
                            Button(
                                onClick = { showSettingsDialog = true },
                                colors = ButtonDefaults.colors(
                                    containerColor = NuvioTheme.colors.BackgroundCard,
                                    contentColor = NuvioTheme.colors.TextPrimary,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = Wp.t("Einstellungen", "Settings"),
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.invites.isNotEmpty()) {
                            item(key = "header_invites") {
                                SectionLabel(Wp.t("Einladungen & Anfragen", "Invites & requests"))
                            }
                            items(state.invites, key = { "invite-${it.id}" }) { invite ->
                                InviteListCard(
                                    invite = invite,
                                    onAccept = { friendsRepo.accept(invite) },
                                    onDecline = { friendsRepo.decline(invite) },
                                )
                            }
                        }

                        if (state.incoming.isNotEmpty()) {
                            item(key = "header_requests") {
                                SectionLabel(Wp.t("Freundschaftsanfragen", "Friend requests"))
                            }
                            items(state.incoming, key = { "req-${it.userId}" }) { person ->
                                RequestListCard(
                                    person = person,
                                    onAccept = { friendsRepo.answerRequest(person.userId, true) },
                                    onDecline = { friendsRepo.answerRequest(person.userId, false) },
                                )
                            }
                        }

                        if (state.loaded && state.friends.isEmpty()) {
                            item(key = "empty_friends") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(NuvioTheme.colors.BackgroundCard)
                                        .padding(20.dp),
                                ) {
                                    Text(
                                        text = Wp.t(
                                            "Noch keine Freunde. Über „+“ oben rechts kannst du jemanden per Benutzername hinzufügen.",
                                            "No friends yet. Use the + button above to add someone by username.",
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = NuvioTheme.colors.TextSecondary,
                                    )
                                }
                            }
                        }

                        FriendStatus.entries.forEach { status ->
                            val group = state.friends.filter { it.status == status }
                            if (group.isEmpty()) return@forEach
                            item(key = "group-${status.name}") {
                                val title = when (status) {
                                    FriendStatus.Watching -> Wp.t("Schauen gerade", "Watching now")
                                    FriendStatus.Online -> "Online"
                                    FriendStatus.Offline -> "Offline"
                                }
                                SectionLabel("$title · ${group.size}")
                            }
                            items(group, key = { it.userId }) { friend ->
                                FriendListRowCard(
                                    friend = friend,
                                    selected = friend.userId == selectedFriend?.userId,
                                    now = now,
                                    onClick = {
                                        if (selectedFriendId == friend.userId) {
                                            runCatching { firstDetailFocusRequester.requestFocus() }
                                        } else {
                                            selectedFriendId = friend.userId
                                            togetherTab = false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // Right pane: selected friend detail
                Box(
                    modifier = Modifier
                        .weight(0.60f)
                        .fillMaxHeight(),
                ) {
                    if (selectedFriend != null) {
                        FriendDetailPane(
                            friend = selectedFriend,
                            friends = friendsRepo,
                            party = viewModel.party,
                            togetherTab = togetherTab,
                            onSelectTab = { togetherTab = it },
                            onOpenMedia = { media -> onNavigateToDetail(media.metaId, media.detailType) },
                            firstDetailFocusRequester = firstDetailFocusRequester,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .background(NuvioTheme.colors.BackgroundElevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = Wp.t(
                                    "Wähle links einen Freund aus",
                                    "Select a friend on the left",
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = NuvioTheme.colors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddFriendDialog(
            friends = friendsRepo,
            outgoing = state.outgoing,
            onDismiss = { showAddDialog = false },
        )
    }
    if (showSettingsDialog) {
        FriendsSettingsDialog(
            friends = friendsRepo,
            onDismiss = { showSettingsDialog = false },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = NuvioTheme.colors.TextTertiary,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun FriendListRowCard(
    friend: Friend,
    selected: Boolean,
    now: Long,
    onClick: () -> Unit,
) {
    val activity = friend.activity
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.colors(
            containerColor = if (selected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = NuvioTheme.colors.FocusBackground,
        ),
        border = settingsRowBorder(),
        shape = CardDefaults.shape(settingsRowShape()),
        scale = CardDefaults.scale(focusedScale = 1.01f, pressedScale = 1f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FriendAvatar(
                    friend = friend,
                    size = 42.dp,
                    ringColor = if (selected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = friend.name.ifBlank { friend.username },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (friend.isOnline) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = FriendsText.status(friend, now),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (activity != null) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (activity == null) {
                        friend.lastWatched?.let { last ->
                            Text(
                                text = FriendsText.lastWatched(last),
                                style = MaterialTheme.typography.bodySmall,
                                color = NuvioTheme.colors.TextTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (friend.unread > 0) {
                    FriendUnreadBadge(count = friend.unread)
                }
            }
            activity?.progress(now)?.let { progress ->
                FriendProgressBar(progress = progress)
            }
        }
    }
}

@Composable
private fun InviteListCard(
    invite: FriendInvite,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    val text = if (invite.isAsk) {
        Wp.t(
            "${invite.from.name} möchte bei ${invite.media?.title.orEmpty()} mitgucken",
            "${invite.from.name} wants to watch ${invite.media?.title.orEmpty()} with you",
        )
    } else {
        Wp.t(
            "${invite.from.name} lädt dich zu ${invite.media?.title.orEmpty()} ein",
            "${invite.from.name} invites you to ${invite.media?.title.orEmpty()}",
        )
    }
    val acceptLabel = if (invite.isAsk) Wp.t("Erlauben", "Allow") else Wp.t("Beitreten", "Join")
    ActionBannerCard(
        person = invite.from,
        text = text,
        acceptLabel = acceptLabel,
        onAccept = onAccept,
        onDecline = onDecline,
    )
}

@Composable
private fun RequestListCard(
    person: FriendPerson,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    ActionBannerCard(
        person = person,
        text = Wp.t("${person.name} möchte befreundet sein", "${person.name} sent a friend request"),
        acceptLabel = Wp.t("Annehmen", "Accept"),
        onAccept = onAccept,
        onDecline = onDecline,
    )
}

@Composable
private fun ActionBannerCard(
    person: FriendPerson,
    text: String,
    acceptLabel: String,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NuvioTheme.colors.BackgroundCard)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FriendPersonAvatar(person = person, size = 36.dp)
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onAccept,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.Secondary,
                    contentColor = NuvioTheme.colors.OnSecondary,
                ),
            ) {
                Text(acceptLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(
                onClick = onDecline,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.SurfaceVariant,
                    contentColor = NuvioTheme.colors.TextPrimary,
                ),
            ) {
                Text(Wp.t("Ablehnen", "Decline"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
