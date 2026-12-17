@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.watchparty.friends

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.ui.platform.LocalContext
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
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.watchparty.Wp
import kotlinx.coroutines.launch

/**
 * "An Freunde senden" dialog on MetaDetailsScreen: recommend a title or add it to a shared watchlist.
 */
@Composable
fun SendToFriendsDialog(
    friends: FriendsRepository,
    media: FriendMedia,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val state by friends.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var selectedIds by remember(media.metaId) { mutableStateOf(emptySet<String>()) }
    var note by remember(media.metaId) { mutableStateOf("") }
    var busy by remember(media.metaId) { mutableStateOf(false) }
    val firstFriendFocus = remember { FocusRequester() }

    LaunchedEffect(state.friends.isNotEmpty()) {
        if (state.friends.isNotEmpty()) firstFriendFocus.requestFocusAfterFrames()
    }

    fun sendAction(doneText: String, block: suspend () -> FriendsError?) {
        if (busy || selectedIds.isEmpty()) return
        busy = true
        scope.launch {
            val error = block()
            busy = false
            if (error == null) {
                Toast.makeText(context, doneText, Toast.LENGTH_SHORT).show()
                onDismiss()
            } else {
                Toast.makeText(context, FriendsText.error(error), Toast.LENGTH_SHORT).show()
            }
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = Wp.t("An Freunde senden", "Send to friends"),
        subtitle = media.title,
        width = 580.dp,
    ) {
        if (state.friends.isEmpty()) {
            Text(
                text = Wp.t("Noch keine Freunde in der Liste.", "No friends yet."),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.friends, key = { it.userId }) { friend ->
                    val selected = friend.userId in selectedIds
                    val isFirst = friend.userId == state.friends.firstOrNull()?.userId
                    Button(
                        onClick = {
                            selectedIds = if (selected) selectedIds - friend.userId else selectedIds + friend.userId
                        },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isFirst) Modifier.focusRequester(firstFriendFocus) else Modifier),
                        colors = ButtonDefaults.colors(
                            containerColor = if (selected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextPrimary,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FriendPersonAvatar(friend.person, size = 32.dp)
                            Text(
                                text = friend.name.ifBlank { friend.username },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = NuvioTheme.colors.Secondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            FriendTvTextField(
                value = note,
                onValueChange = { note = it.take(FriendsRepository.MAX_NOTE) },
                placeholder = Wp.t("Kurze Notiz (optional)", "Short note (optional)"),
                imeAction = ImeAction.Done,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.friends.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            sendAction(Wp.t("Auf gemeinsame Merkliste gesetzt", "Added to shared watchlist")) {
                                friends.addShared(selectedIds.toList(), media)
                            }
                        },
                        enabled = !busy && selectedIds.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextPrimary,
                        ),
                    ) {
                        Text(
                            text = Wp.t("Gemeinsame Merkliste", "Shared watchlist"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = {
                            sendAction(Wp.t("Empfehlung gesendet", "Recommendation sent")) {
                                friends.recommend(selectedIds.toList(), media, note)
                            }
                        },
                        enabled = !busy && selectedIds.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.Secondary,
                            contentColor = NuvioTheme.colors.OnSecondary,
                        ),
                    ) {
                        Text(
                            text = Wp.t("Empfehlen", "Recommend"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            SettingsDialogActionRow {
                Spacer(modifier = Modifier.weight(1f))
                SettingsDialogActionButton(
                    text = Wp.t("Abbrechen", "Cancel"),
                    onClick = onDismiss,
                )
            }
        }
    }
}
