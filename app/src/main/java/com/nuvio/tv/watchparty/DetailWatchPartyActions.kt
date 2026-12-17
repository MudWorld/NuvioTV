package com.nuvio.tv.watchparty

import androidx.compose.runtime.compositionLocalOf

/**
 * WatchParty extras for the detail page hero row: reset watch progress and the per-title DE/EN switch.
 * Provided by MetaDetailsScreen, read by HeroContentSection (keeps the long parameter chain untouched).
 */
data class DetailWatchPartyActions(
    val showResetProgress: Boolean = false,
    val onResetProgress: () -> Unit = {},
    val languageLabel: String? = null,
    val languageOverridden: Boolean = false,
    val onCycleLanguage: () -> Unit = {},
    val showSendToFriends: Boolean = false,
    val onSendToFriends: () -> Unit = {},
)

val LocalDetailWatchPartyActions = compositionLocalOf { DetailWatchPartyActions() }

/** WatchParty: anime filler kinds of the shown season (videoId → kind), read by the episode cards. */
val LocalEpisodeFillerKinds = compositionLocalOf<Map<String, FillerKind>> { emptyMap() }
