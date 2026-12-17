@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.watchparty.friends

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.ui.screens.settings.SettingsChoiceChip
import com.nuvio.tv.ui.screens.settings.SettingsGroupCard
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import com.nuvio.tv.ui.screens.settings.settingsRowBorder
import com.nuvio.tv.ui.screens.settings.settingsRowColors
import com.nuvio.tv.ui.screens.settings.settingsRowShape
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.watchparty.Wp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Composable
internal fun FriendDetailPane(
    friend: Friend,
    friends: FriendsRepository,
    party: PartyRepository,
    togetherTab: Boolean,
    onSelectTab: (Boolean) -> Unit,
    onOpenMedia: (FriendMedia) -> Unit,
    firstDetailFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val partyState by party.state.collectAsStateWithLifecycle()
    val now = rememberFriendsServerNow(friends)

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
            .background(NuvioTheme.colors.BackgroundElevated)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header: Avatar, name, status, and optional party invite
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FriendAvatar(
                friend = friend,
                size = 52.dp,
                ringColor = NuvioTheme.colors.BackgroundElevated,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = friend.name.ifBlank { friend.username },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = if (friend.activity == null) {
                    FriendsText.status(friend, now)
                } else {
                    "@${friend.username}"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (partyState.party != null) {
                Button(
                    onClick = {
                        scope.launch {
                            friends.invite(friend)?.let { err ->
                                Toast.makeText(context, FriendsText.error(err), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.Secondary,
                        contentColor = NuvioTheme.colors.OnSecondary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                    Text(Wp.t("Einladen", "Invite"))
                }
            }
        }

        // Now watching or Last watched card
        val activity = friend.activity
        if (activity != null) {
            NowWatchingCard(
                friend = friend,
                activity = activity,
                now = now,
                friends = friends,
                onOpenMedia = onOpenMedia,
            )
        } else {
            friend.lastWatched?.let { last ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = Wp.t("Zuletzt geguckt", "Last watched"),
                        style = MaterialTheme.typography.labelLarge,
                        color = NuvioTheme.colors.TextSecondary,
                    )
                    FriendMediaCard(
                        media = last.media.copy(title = FriendsText.label(last.media)),
                        detail = FriendsText.moment(last.at, now),
                        onClick = { onOpenMedia(last.media) },
                    )
                }
            }
        }

        // Tabs: Chat | Gemeinsam
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsChoiceChip(
                label = Wp.t("Chat", "Chat"),
                selected = !togetherTab,
                onClick = { onSelectTab(false) },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(firstDetailFocusRequester),
            )
            SettingsChoiceChip(
                label = Wp.t("Gemeinsam", "Together"),
                selected = togetherTab,
                onClick = { onSelectTab(true) },
                modifier = Modifier.weight(1f),
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (togetherTab) {
                FriendTogetherTab(
                    friend = friend,
                    friends = friends,
                    onOpenMedia = onOpenMedia,
                )
            } else {
                FriendChatTab(
                    friend = friend,
                    friends = friends,
                    onOpenMedia = onOpenMedia,
                )
            }
        }
    }
}

@Composable
private fun NowWatchingCard(
    friend: Friend,
    activity: FriendActivity,
    now: Long,
    friends: FriendsRepository,
    onOpenMedia: (FriendMedia) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askBusy by remember(friend.userId) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NuvioTheme.colors.BackgroundCard)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FriendPosterThumb(media = activity.media, width = 48.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (activity.paused) {
                        Wp.t("Gerade pausiert", "Paused")
                    } else {
                        Wp.t("Schaut gerade", "Watching now")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = NuvioTheme.colors.Secondary,
                )
                Text(
                    text = FriendsText.label(activity.media),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                friend.party?.takeIf { it.isNotEmpty() }?.let { members ->
                    Text(
                        text = Wp.t("Watch Party mit ${members.joinToString(", ")}", "Watch party with ${members.joinToString(", ")}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        activity.progress(now)?.let { progress ->
            FriendProgressBar(progress = progress)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { onOpenMedia(activity.media) },
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.SurfaceVariant,
                    contentColor = NuvioTheme.colors.TextPrimary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 4.dp),
                )
                Text(Wp.t("Titel öffnen", "Open title"))
            }

            if (friend.canAsk) {
                Button(
                    onClick = {
                        askBusy = true
                        scope.launch {
                            friends.askToJoin(friend)?.let { err ->
                                Toast.makeText(context, FriendsText.error(err), Toast.LENGTH_SHORT).show()
                            }
                            delay(5_000L)
                            askBusy = false
                        }
                    },
                    enabled = !askBusy,
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.Secondary,
                        contentColor = NuvioTheme.colors.OnSecondary,
                    ),
                ) {
                    Text(Wp.t("Mitgucken", "Watch along"))
                }
            } else {
                Text(
                    text = Wp.t("Mitgucken auf diesem Gerät nicht möglich", "Watch along unavailable on this device"),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun FriendChatTab(
    friend: Friend,
    friends: FriendsRepository,
    onOpenMedia: (FriendMedia) -> Unit,
) {
    val chats by friends.chats.collectAsStateWithLifecycle()
    val olderAvailable by friends.olderAvailable.collectAsStateWithLifecycle()
    val drafts by friends.drafts.collectAsStateWithLifecycle()
    val messages = chats[friend.userId]
    val rows = remember(messages) { messages.orEmpty().asReversed() }
    val listState = rememberLazyListState()
    val now = rememberFriendsServerNow(friends)
    var draft by remember(friend.userId) { mutableStateOf(drafts[friend.userId].orEmpty()) }

    DisposableEffect(friend.userId) {
        friends.setOpenChat(friend.userId)
        onDispose { friends.closeChat(friend.userId) }
    }

    val newestKey = rows.firstOrNull()?.key
    LaunchedEffect(newestKey) {
        val newest = rows.firstOrNull()
        if (newest != null && (newest.mine || listState.firstVisibleItemIndex <= 1)) {
            listState.animateScrollToItem(0)
        }
    }

    fun sendText(text: String = draft) {
        if (text.isBlank()) return
        friends.send(friend.userId, text)
        if (text === draft) {
            draft = ""
            friends.drafts.update { it + (friend.userId to "") }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (messages != null && messages.isEmpty()) {
                Text(
                    text = Wp.t("Schreib ${friend.name} eine Nachricht", "Send ${friend.name} a message"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(rows, key = { _, msg -> msg.key }) { index, msg ->
                    ChatMessageRow(
                        message = msg,
                        previous = rows.getOrNull(index + 1),
                        newest = index == 0,
                        nowMs = now,
                        onOpenMedia = onOpenMedia,
                        onRetry = { friends.retry(msg) },
                    )
                }
                if (friend.userId in olderAvailable) {
                    item(key = "load_older") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Button(
                                onClick = { friends.loadOlder(friend.userId) },
                                colors = ButtonDefaults.colors(
                                    containerColor = NuvioTheme.colors.BackgroundCard,
                                    contentColor = NuvioTheme.colors.TextPrimary,
                                ),
                            ) {
                                Text(Wp.t("Ältere Nachrichten laden", "Load older messages"))
                            }
                        }
                    }
                }
            }
        }

        // Quick-reply chips for TV remote convenience
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FriendsText.quickReplies().forEach { reply ->
                Button(
                    onClick = { friends.send(friend.userId, reply) },
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        contentColor = NuvioTheme.colors.TextSecondary,
                    ),
                ) {
                    Text(
                        text = reply,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Text composer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FriendTvTextField(
                value = draft,
                onValueChange = { value ->
                    val trimmed = value.take(FriendsRepository.MAX_MESSAGE)
                    draft = trimmed
                    friends.drafts.update { it + (friend.userId to trimmed) }
                },
                placeholder = Wp.t("Nachricht schreiben…", "Write a message…"),
                imeAction = ImeAction.Send,
                onImeAction = { sendText() },
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { sendText() },
                enabled = draft.isNotBlank(),
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.Secondary,
                    contentColor = NuvioTheme.colors.OnSecondary,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = Wp.t("Senden", "Send"),
                )
            }
        }
    }
}

@Composable
private fun ChatMessageRow(
    message: FriendMessage,
    previous: FriendMessage?,
    newest: Boolean,
    nowMs: Long,
    onOpenMedia: (FriendMedia) -> Unit,
    onRetry: () -> Unit,
) {
    val showTime = previous == null || message.sentAt - previous.sentAt > 15 * 60_000L
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start,
    ) {
        if (showTime) {
            Text(
                text = FriendsText.moment(message.sentAt, nowMs),
                style = MaterialTheme.typography.labelSmall,
                color = NuvioTheme.colors.TextTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
            )
        }
        val media = message.media
        if (media != null) {
            Card(
                onClick = { onOpenMedia(media) },
                modifier = Modifier.widthIn(max = 420.dp),
                colors = settingsRowColors(),
                border = settingsRowBorder(),
                shape = CardDefaults.shape(settingsRowShape()),
                scale = CardDefaults.scale(focusedScale = 1.01f, pressedScale = 1f),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (message.mine) {
                            Wp.t("Du hast empfohlen", "You recommended")
                        } else {
                            Wp.t("Empfohlen", "Recommended")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = NuvioTheme.colors.Secondary,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FriendPosterThumb(media = media, width = 36.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = media.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = NuvioTheme.colors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            media.releaseInfo?.takeIf { it.isNotBlank() }?.let { info ->
                                Text(
                                    text = info,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NuvioTheme.colors.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    if (message.body.isNotBlank()) {
                        Text(
                            text = message.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NuvioTheme.colors.TextPrimary,
                        )
                    }
                }
            }
        } else {
            val bubbleBg = if (message.mine) {
                NuvioTheme.colors.Secondary.copy(alpha = 0.24f)
            } else {
                NuvioTheme.colors.BackgroundCard
            }
            Card(
                onClick = { if (message.failed) onRetry() },
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .alpha(if (message.pending || message.failed) 0.6f else 1f),
                colors = CardDefaults.colors(
                    containerColor = bubbleBg,
                    focusedContainerColor = NuvioTheme.colors.FocusBackground,
                ),
                border = settingsRowBorder(),
                shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
                scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f),
            ) {
                Text(
                    text = message.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }

        when {
            message.failed -> Text(
                text = Wp.t("Nicht gesendet – zum Wiederholen klicken", "Not sent – click to retry"),
                style = MaterialTheme.typography.labelSmall,
                color = NuvioTheme.colors.Error,
                modifier = Modifier.padding(top = 2.dp),
            )
            newest && message.mine && message.read -> Text(
                text = Wp.t("Gelesen", "Read"),
                style = MaterialTheme.typography.labelSmall,
                color = NuvioTheme.colors.TextTertiary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun FriendTogetherTab(
    friend: Friend,
    friends: FriendsRepository,
    onOpenMedia: (FriendMedia) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by FriendsPrefs.state.collectAsStateWithLifecycle()
    var profile by remember(friend.userId) { mutableStateOf<FriendProfile?>(null) }
    var shared by remember(friend.userId) { mutableStateOf<List<SharedTitle>>(emptyList()) }
    var confirmRemove by remember(friend.userId) { mutableStateOf(false) }

    LaunchedEffect(friend.userId) {
        shared = friends.sharedList(friend.userId).orEmpty()
    }
    LaunchedEffect(friend.userId) {
        repeat(12) {
            friends.profile(friend.userId)?.let { profile = it }
            if (profile?.forBothReady == true) return@LaunchedEffect
            delay(3_000L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Shared watch time
        val time = profile?.together
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = Wp.t("Gemeinsame Schauzeit", "Watch time together"),
                style = MaterialTheme.typography.titleSmall,
                color = NuvioTheme.colors.TextSecondary,
            )
            Text(
                text = when {
                    time == null -> "…"
                    !time.counted -> Wp.t("Schauzeit-Statistik ist ausgeschaltet", "Watch time statistics disabled")
                    else -> FriendsText.duration(time.minutes)
                },
                style = if (time?.counted == false) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.headlineSmall,
                color = NuvioTheme.colors.TextPrimary,
            )
            time?.titles.orEmpty().take(3).forEach { entry ->
                Text(
                    text = "${entry.title} · ${FriendsText.duration(entry.minutes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Shared watchlist
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = Wp.t("Gemeinsame Merkliste", "Shared watchlist"),
                style = MaterialTheme.typography.titleSmall,
                color = NuvioTheme.colors.TextSecondary,
            )
            if (shared.isEmpty()) {
                Text(
                    text = Wp.t("Noch keine gemeinsamen Titel.", "No shared titles yet."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextTertiary,
                )
            } else {
                shared.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FriendMediaCard(
                            media = item.media,
                            detail = if (item.mine) {
                                Wp.t("Von dir hinzugefügt", "Added by you")
                            } else {
                                Wp.t("Von ${friend.name}", "Added by ${friend.name}")
                            },
                            onClick = { onOpenMedia(item.media) },
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    val error = friends.removeShared(friend.userId, item.media.metaId)
                                    if (error == null) {
                                        shared = shared - item
                                    } else {
                                        Toast.makeText(context, FriendsText.error(error), Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.colors(
                                containerColor = NuvioTheme.colors.BackgroundCard,
                                contentColor = NuvioTheme.colors.TextSecondary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = Wp.t("Entfernen", "Remove"),
                            )
                        }
                    }
                }
            }
        }

        // Suggestions for both
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = Wp.t("Vorschläge für beide", "Suggestions for both"),
                style = MaterialTheme.typography.titleSmall,
                color = NuvioTheme.colors.TextSecondary,
            )
            val both = profile?.forBoth.orEmpty()
            if (both.isEmpty()) {
                Text(
                    text = if (profile?.forBothReady == true) {
                        Wp.t("Keine gemeinsamen Vorschläge gefunden.", "No shared suggestions yet.")
                    } else {
                        Wp.t("Vorschläge werden geladen…", "Loading suggestions…")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextTertiary,
                )
            } else {
                both.take(10).forEach { media ->
                    FriendMediaCard(
                        media = media,
                        detail = media.releaseInfo,
                        onClick = { onOpenMedia(media) },
                    )
                }
            }
        }

        // Mute & Remove friend
        SettingsGroupCard {
            SettingsToggleRow(
                title = Wp.t("${friend.name} stummschalten", "Mute ${friend.name}"),
                subtitle = Wp.t(
                    "Keine Mitteilungen mehr von diesem Freund anzeigen",
                    "Hide notifications from this friend",
                ),
                checked = friend.userId in prefs.mutedFriends,
                onToggle = {
                    FriendsPrefs.update { current ->
                        val next = if (friend.userId in current.mutedFriends) {
                            current.mutedFriends - friend.userId
                        } else {
                            current.mutedFriends + friend.userId
                        }
                        current.copy(mutedFriends = next)
                    }
                },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (confirmRemove) {
                Button(
                    onClick = {
                        confirmRemove = false
                        friends.removeFriend(friend.userId)
                    },
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.Error,
                        contentColor = NuvioTheme.colors.TextPrimary,
                    ),
                ) {
                    Text(Wp.t("Wirklich entfernen", "Confirm remove"))
                }
                Button(
                    onClick = { confirmRemove = false },
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        contentColor = NuvioTheme.colors.TextPrimary,
                    ),
                ) {
                    Text(Wp.t("Abbrechen", "Cancel"))
                }
            } else {
                Button(
                    onClick = { confirmRemove = true },
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        contentColor = NuvioTheme.colors.TextSecondary,
                    ),
                ) {
                    Text(Wp.t("Freund entfernen", "Remove friend"))
                }
            }
        }
    }
}
