package com.nuvio.tv.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.watchparty.Wp
import com.nuvio.tv.watchparty.friends.FriendsHome
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * WatchParty: friends home rows ("Von deinen Freunden empfohlen" and
 * "Auf der Merkliste deiner Freunde"), shown on Home whenever non-empty.
 */
internal const val WatchPartyFriendsAddonId = "wp_friends"

internal fun buildWatchPartyFriendsRows(home: FriendsHome): List<CatalogRow> = buildList {
    if (home.recommended.isNotEmpty()) {
        add(
            CatalogRow(
                addonId = WatchPartyFriendsAddonId,
                addonName = Wp.t("Freunde", "Friends"),
                addonBaseUrl = WatchPartyFriendsAddonId,
                catalogId = "friends_recommended",
                catalogName = Wp.t("Von deinen Freunden empfohlen", "Recommended by friends"),
                type = ContentType.MOVIE,
                rawType = "movie",
                items = home.recommended.map { it.media.toPreview() },
                hasMore = false,
                isLoading = false,
            )
        )
    }
    if (home.watchlists.isNotEmpty()) {
        add(
            CatalogRow(
                addonId = WatchPartyFriendsAddonId,
                addonName = Wp.t("Freunde", "Friends"),
                addonBaseUrl = WatchPartyFriendsAddonId,
                catalogId = "friends_watchlists",
                catalogName = Wp.t("Auf der Merkliste deiner Freunde", "On your friends' watchlists"),
                type = ContentType.MOVIE,
                rawType = "movie",
                items = home.watchlists.map { it.media.toPreview() },
                hasMore = false,
                isLoading = false,
            )
        )
    }
}

internal fun HomeViewModel.watchPartyFriendsRows(): List<CatalogRow> {
    val repo = com.nuvio.tv.watchparty.friends.FriendsRepository.instance ?: return emptyList()
    return if (repo.available.value) buildWatchPartyFriendsRows(repo.home.value) else emptyList()
}

internal fun HomeViewModel.observeWatchPartyFriends() {
    val repo = com.nuvio.tv.watchparty.friends.FriendsRepository.instance ?: return
    viewModelScope.launch {
        combine(repo.available, repo.home) { available, home ->
            if (available) home else FriendsHome()
        }.collect {
            scheduleUpdateCatalogRows()
        }
    }
}

/**
 * Places friends rows right below the first two catalog rows and any WatchParty collection folder rows.
 */
internal fun watchPartyPlaceFriendsRows(rows: List<HomeRow>, friendsRows: List<CatalogRow>): List<HomeRow> {
    if (friendsRows.isEmpty()) return rows
    val wrapped = friendsRows.map { HomeRow.Catalog(it) }
    val lastFolderIndex = rows.indexOfLast { it is HomeRow.Catalog && it.row.addonId == WatchPartyFolderAddonId }
    if (lastFolderIndex >= 0) {
        val insertAt = lastFolderIndex + 1
        return rows.take(insertAt) + wrapped + rows.drop(insertAt)
    }
    var catalogsSeen = 0
    var insertAt = rows.size
    for ((index, row) in rows.withIndex()) {
        if (row is HomeRow.Catalog && ++catalogsSeen == 2) {
            insertAt = index + 1
            break
        }
    }
    return rows.take(insertAt) + wrapped + rows.drop(insertAt)
}
