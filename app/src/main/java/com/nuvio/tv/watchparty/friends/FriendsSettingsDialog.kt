@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.watchparty.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsChoiceChip
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow
import com.nuvio.tv.ui.screens.settings.SettingsGroupCard
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.watchparty.Wp
import kotlinx.coroutines.launch

@Composable
internal fun FriendsSettingsDialog(
    friends: FriendsRepository,
    onDismiss: () -> Unit,
) {
    val state by friends.state.collectAsStateWithLifecycle()
    val firstFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        friends.refreshSettingsIfNeeded()
        firstFocusRequester.requestFocusAfterFrames()
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = Wp.t("Freunde-Einstellungen", "Friends settings"),
        width = 660.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        ) {
            FriendsSettingsContent(
                friends = friends,
                me = state.me,
                firstFocusRequester = firstFocusRequester,
            )
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(
                text = Wp.t("Schließen", "Close"),
                onClick = onDismiss,
                primary = true,
            )
        }
    }
}

@Composable
fun FriendsSettingsContent(
    friends: FriendsRepository,
    me: FriendsMe,
    firstFocusRequester: FocusRequester? = null,
) {
    val prefs by FriendsPrefs.state.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
    ) {
        SettingsGroupCard {
            SettingsToggleRow(
                title = Wp.t("Freundesliste auf diesem Fernseher", "Friends list on this TV"),
                subtitle = Wp.t(
                    "Zeigt Freunde-Menü, Startseiten-Reihen und alle Mitteilungen auf diesem Gerät. Freunde sehen trotzdem weiter, was du guckst.",
                    "Shows Friends menu, home rows and notices on this TV. Friends can still see what you watch.",
                ),
                checked = prefs.enabledOnTv,
                onToggle = { FriendsPrefs.update { it.copy(enabledOnTv = !it.enabledOnTv) } },
                modifier = if (firstFocusRequester != null) Modifier.focusRequester(firstFocusRequester) else Modifier,
            )
        }

        Text(
            text = Wp.t("Sichtbarkeit", "Visibility"),
            style = MaterialTheme.typography.titleSmall,
            color = NuvioTheme.colors.TextSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
        ) {
            SettingsChoiceChip(
                label = Wp.t("Alles", "Everything"),
                selected = me.visibility == FriendsMe.VISIBILITY_ALL,
                onClick = { friends.setVisibility(FriendsMe.VISIBILITY_ALL) },
                modifier = Modifier.weight(1f),
            )
            SettingsChoiceChip(
                label = Wp.t("Nur online", "Online only"),
                selected = me.visibility == FriendsMe.VISIBILITY_ONLINE,
                onClick = { friends.setVisibility(FriendsMe.VISIBILITY_ONLINE) },
                modifier = Modifier.weight(1f),
            )
            SettingsChoiceChip(
                label = Wp.t("Versteckt", "Hidden"),
                selected = me.visibility == FriendsMe.VISIBILITY_HIDDEN,
                onClick = { friends.setVisibility(FriendsMe.VISIBILITY_HIDDEN) },
                modifier = Modifier.weight(1f),
            )
        }

        SettingsGroupCard {
            SettingsToggleRow(
                title = Wp.t("Bibliothek teilen", "Share library"),
                subtitle = Wp.t(
                    "Deine Merkliste auf der Startseite von Freunden zeigen",
                    "Show your watchlist on your friends' home screen",
                ),
                checked = me.shareLibrary,
                onToggle = { friends.setShareLibrary(!me.shareLibrary) },
            )
        }

        if (prefs.enabledOnTv) {
            Text(
                text = Wp.t("Mitteilungen", "Notifications"),
                style = MaterialTheme.typography.titleSmall,
                color = NuvioTheme.colors.TextSecondary,
            )
            SettingsGroupCard {
                SettingsToggleRow(
                    title = Wp.t("Nachrichten", "Messages"),
                    subtitle = null,
                    checked = prefs.notifyMessages,
                    onToggle = { FriendsPrefs.update { it.copy(notifyMessages = !it.notifyMessages) } },
                )
                SettingsToggleRow(
                    title = Wp.t("Freunde online", "Friends online"),
                    subtitle = null,
                    checked = prefs.notifyOnline,
                    onToggle = { FriendsPrefs.update { it.copy(notifyOnline = !it.notifyOnline) } },
                )
                SettingsToggleRow(
                    title = Wp.t("Was Freunde gucken", "What friends are watching"),
                    subtitle = null,
                    checked = prefs.notifyWatching,
                    onToggle = { FriendsPrefs.update { it.copy(notifyWatching = !it.notifyWatching) } },
                )
                SettingsToggleRow(
                    title = Wp.t("Einladungen & Mitgucken", "Invites & watch along"),
                    subtitle = null,
                    checked = prefs.notifyInvites,
                    onToggle = { FriendsPrefs.update { it.copy(notifyInvites = !it.notifyInvites) } },
                )
                SettingsToggleRow(
                    title = Wp.t("Empfehlungen", "Recommendations"),
                    subtitle = null,
                    checked = prefs.notifyRecommendations,
                    onToggle = { FriendsPrefs.update { it.copy(notifyRecommendations = !it.notifyRecommendations) } },
                )
                SettingsToggleRow(
                    title = Wp.t("Beim Gucken ruhig", "Quiet while watching"),
                    subtitle = Wp.t(
                        "Während ein Titel läuft nur Einladungen zeigen",
                        "Only show invitations while something is playing",
                    ),
                    checked = prefs.quietWhileWatching,
                    onToggle = { FriendsPrefs.update { it.copy(quietWhileWatching = !it.quietWhileWatching) } },
                )
            }
        }
    }
}

@Composable
internal fun AddFriendDialog(
    friends: FriendsRepository,
    outgoing: List<FriendPerson>,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackError by remember { mutableStateOf(false) }
    val fieldFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { fieldFocusRequester.requestFocusAfterFrames() }

    fun submit() {
        if (busy || username.isBlank()) return
        busy = true
        feedback = null
        scope.launch {
            when (val result = friends.addFriend(username)) {
                is FriendsActionResult.Failed -> {
                    feedbackError = true
                    feedback = FriendsText.error(result.error)
                }
                FriendsActionResult.NowFriends -> {
                    feedbackError = false
                    feedback = Wp.t("Ihr seid jetzt Freunde!", "You are now friends!")
                    username = ""
                }
                FriendsActionResult.Done -> {
                    feedbackError = false
                    feedback = Wp.t("Anfrage gesendet", "Request sent")
                    username = ""
                }
            }
            busy = false
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = Wp.t("Freund hinzufügen", "Add friend"),
        subtitle = Wp.t("Benutzernamen des WatchParty-Kontos eingeben", "Enter WatchParty account username"),
        width = 560.dp,
    ) {
        FriendTvTextField(
            value = username,
            onValueChange = {
                username = it.take(64)
                feedback = null
            },
            placeholder = Wp.t("Benutzername", "Username"),
            imeAction = ImeAction.Done,
            onImeAction = ::submit,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocusRequester),
        )

        feedback?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (feedbackError) NuvioTheme.colors.Error else NuvioTheme.colors.Secondary,
            )
        }

        if (outgoing.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = Wp.t("Ausgehende Anfragen", "Sent requests"),
                    style = MaterialTheme.typography.labelLarge,
                    color = NuvioTheme.colors.TextSecondary,
                )
                outgoing.forEach { person ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FriendPersonAvatar(person, size = 32.dp)
                        Text(
                            text = person.name.ifBlank { person.username },
                            style = MaterialTheme.typography.bodyMedium,
                            color = NuvioTheme.colors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = { friends.removeFriend(person.userId) },
                            colors = ButtonDefaults.colors(
                                containerColor = NuvioTheme.colors.BackgroundCard,
                                contentColor = NuvioTheme.colors.TextSecondary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = Wp.t("Zurückziehen", "Withdraw"),
                            )
                        }
                    }
                }
            }
        }

        SettingsDialogActionRow {
            SettingsDialogActionButton(
                text = Wp.t("Schließen", "Close"),
                onClick = onDismiss,
            )
            Box(modifier = Modifier) {
                SettingsDialogActionButton(
                    text = if (busy) Wp.t("Sende…", "Sending…") else Wp.t("Anfragen", "Send request"),
                    onClick = ::submit,
                    enabled = !busy && username.isNotBlank(),
                    primary = true,
                )
            }
        }
    }
}
