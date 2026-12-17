package com.nuvio.tv.watchparty.friends

import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A film, series or episode as the friends feature sends it around. */
@Serializable
data class FriendMedia(
    val type: String = "",
    @SerialName("meta_id") val metaId: String = "",
    @SerialName("meta_type") val metaType: String = "",
    val title: String = "",
    @SerialName("episode_title") val episodeTitle: String? = null,
    val poster: String? = null,
    val background: String? = null,
    @SerialName("release_info") val releaseInfo: String? = null,
    val description: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
) {
    /** Type for the title page. */
    val detailType: String get() = metaType.ifBlank { type }.ifBlank { "movie" }

    fun toPreview(): MetaPreview = MetaPreview(
        id = metaId,
        type = ContentType.fromString(detailType),
        rawType = detailType,
        name = title,
        poster = poster,
        posterShape = PosterShape.POSTER,
        background = background,
        logo = null,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = null,
        genres = emptyList(),
    )
}

internal fun MetaPreview.toFriendMedia(): FriendMedia = FriendMedia(
    type = apiType,
    metaId = id,
    metaType = apiType,
    title = name,
    poster = poster,
    background = background,
    releaseInfo = releaseInfo,
    description = description,
)

internal fun PartyMedia.toFriendMedia(): FriendMedia = FriendMedia(
    type = type,
    metaId = metaId,
    metaType = metaType,
    title = title,
    episodeTitle = episodeTitle,
    poster = poster,
    background = background,
    season = season,
    episode = episode,
)

@Serializable
data class FriendPerson(
    @SerialName("user_id") val userId: String = "",
    val username: String = "",
    val name: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
)

@Serializable
data class FriendActivity(
    val media: FriendMedia = FriendMedia(),
    @SerialName("position_ms") val positionMs: Long = 0L,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    val paused: Boolean = false,
    val at: Long = 0L,
) {
    /** 0..1, or null when the length is unknown. [serverNowMs] moves a running title forward. */
    fun progress(serverNowMs: Long): Float? {
        if (durationMs <= 0L) return null
        val moved = if (paused) 0L else (serverNowMs - at).coerceIn(0L, 5 * 60_000L)
        return ((positionMs + moved).toFloat() / durationMs).coerceIn(0f, 1f)
    }
}

/** The title a friend watched last, and when. */
@Serializable
data class FriendLastWatched(
    val media: FriendMedia = FriendMedia(),
    val at: Long = 0L,
)

@Serializable
enum class FriendStatus {
    @SerialName("watching") Watching,
    @SerialName("online") Online,
    @SerialName("offline") Offline,
}

@Serializable
data class Friend(
    @SerialName("user_id") val userId: String = "",
    val username: String = "",
    val name: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
    val status: FriendStatus = FriendStatus.Offline,
    val activity: FriendActivity? = null,
    @SerialName("last_seen_ms") val lastSeenMs: Long? = null,
    @SerialName("last_watched") val lastWatched: FriendLastWatched? = null,
    /** Names of the others in the watch party, empty when alone in it, null without one. */
    val party: List<String>? = null,
    /** The device can answer "may I watch along?". */
    @SerialName("can_ask") val canAsk: Boolean = false,
    val unread: Int = 0,
) {
    val person: FriendPerson get() = FriendPerson(userId, username, name, avatarUrl, avatarColor)
    val isOnline: Boolean get() = status != FriendStatus.Offline
}

@Serializable
internal data class FriendStatusEvent(
    @SerialName("user_id") val userId: String = "",
    val status: FriendStatus = FriendStatus.Offline,
    val activity: FriendActivity? = null,
    @SerialName("last_seen_ms") val lastSeenMs: Long? = null,
    val party: List<String>? = null,
    @SerialName("can_ask") val canAsk: Boolean = false,
    @SerialName("last_watched") val lastWatched: FriendLastWatched? = null,
    @SerialName("server_time_ms") val serverTimeMs: Long? = null,
)

internal fun Friend.with(event: FriendStatusEvent): Friend = copy(
    status = event.status,
    activity = event.activity,
    lastSeenMs = event.lastSeenMs,
    lastWatched = event.lastWatched,
    party = event.party,
    canAsk = event.canAsk,
)

@Serializable
data class FriendsMe(
    @SerialName("user_id") val userId: String = "",
    val username: String = "",
    val name: String = "",
    val visibility: String = VISIBILITY_ALL,
    @SerialName("share_library") val shareLibrary: Boolean = true,
) {
    companion object {
        const val VISIBILITY_ALL = "all"
        const val VISIBILITY_ONLINE = "online"
        const val VISIBILITY_HIDDEN = "hidden"
    }
}

@Serializable
data class FriendInvite(
    val id: String = "",
    /** "ask" = someone wants to watch along with me, "invite" = I may join their watch party. */
    val kind: String = "",
    val from: FriendPerson = FriendPerson(),
    val media: FriendMedia? = null,
    val code: String? = null,
    /** Id of my own question that this invitation answers. */
    val answers: String? = null,
) {
    val isAsk: Boolean get() = kind == "ask"
}

@Serializable
internal data class FriendsSnapshot(
    val me: FriendsMe = FriendsMe(),
    val friends: List<Friend> = emptyList(),
    val incoming: List<FriendPerson> = emptyList(),
    val outgoing: List<FriendPerson> = emptyList(),
    val invites: List<FriendInvite> = emptyList(),
    @SerialName("server_time_ms") val serverTimeMs: Long? = null,
)

@Serializable
data class FriendMessage(
    val id: Long = 0L,
    val sender: String = "",
    val target: String = "",
    val kind: String = "text",
    val body: String = "",
    val media: FriendMedia? = null,
    @SerialName("client_id") val clientId: String? = null,
    @SerialName("sent_at") val sentAt: Long = 0L,
    val read: Boolean = false,
    val mine: Boolean = false,
    /** Only local: not confirmed by the server yet, or refused. */
    val pending: Boolean = false,
    val failed: Boolean = false,
) {
    val key: String get() = clientId ?: "id-$id"
    val friendId: String get() = if (mine) target else sender
}

@Serializable
internal data class FriendMessages(
    val messages: List<FriendMessage> = emptyList(),
    val more: Boolean = false,
    val error: String? = null,
)

@Serializable
internal data class FriendSendResult(
    val message: FriendMessage? = null,
    val error: String? = null,
)

@Serializable
internal data class FriendsResult(
    val ok: Boolean = false,
    val error: String? = null,
    /** friends_request: both had asked, so they are friends right away. */
    val friends: Boolean = false,
    val id: String? = null,
)

@Serializable
data class SharedTitle(
    val media: FriendMedia = FriendMedia(),
    val mine: Boolean = false,
)

@Serializable
internal data class SharedTitles(
    val items: List<SharedTitle> = emptyList(),
    val error: String? = null,
)

@Serializable
data class TogetherTitle(val title: String = "", val minutes: Int = 0)

@Serializable
data class Together(
    val minutes: Int = 0,
    val titles: List<TogetherTitle> = emptyList(),
    /** False when one of both switched the statistics off. */
    val counted: Boolean = false,
)

@Serializable
data class FriendProfile(
    val together: Together = Together(),
    @SerialName("for_both") val forBoth: List<FriendMedia> = emptyList(),
    @SerialName("for_both_ready") val forBothReady: Boolean = false,
    val error: String? = null,
)

@Serializable
data class FriendsHomeItem(
    val media: FriendMedia = FriendMedia(),
    val from: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
)

@Serializable
data class FriendsHome(
    val recommended: List<FriendsHomeItem> = emptyList(),
    val watchlists: List<FriendsHomeItem> = emptyList(),
)

data class FriendsUiState(
    val loaded: Boolean = false,
    val me: FriendsMe = FriendsMe(),
    val friends: List<Friend> = emptyList(),
    val incoming: List<FriendPerson> = emptyList(),
    val outgoing: List<FriendPerson> = emptyList(),
    val invites: List<FriendInvite> = emptyList(),
) {
    /** Everything that waits for an answer: unread messages, friend requests and invitations. */
    val badge: Int get() = friends.sumOf { it.unread } + incoming.size + invites.size
    fun friend(userId: String): Friend? = friends.firstOrNull { it.userId == userId }
}

/** Watching first, then online, then offline with the last seen on top; names decide inside a group. */
internal fun sortedFriends(friends: List<Friend>): List<Friend> =
    friends.sortedWith(
        compareBy<Friend> { it.status.ordinal }
            .thenByDescending { if (it.status == FriendStatus.Offline) it.lastSeenMs ?: 0L else 0L }
            .thenBy { it.name.lowercase() },
    )

/** Adds or replaces messages (a sent message comes back with its client id) and keeps the order. */
internal fun mergeMessages(known: List<FriendMessage>, incoming: List<FriendMessage>): List<FriendMessage> {
    val ids = incoming.mapTo(HashSet()) { it.id }
    val clientIds = incoming.mapNotNullTo(HashSet()) { it.clientId }
    val kept = known.filter { old ->
        (old.id == 0L || old.id !in ids) && (old.clientId == null || old.clientId !in clientIds)
    }
    return (kept + incoming).sortedWith(compareBy({ it.id == 0L }, { it.id }, { it.sentAt }))
}

enum class FriendsError {
    NotFound, Self, AlreadyFriends, TooMany, RateLimited, NotFriends, NotWatching, CannotAnswer, NotMember, Network,
}

internal fun friendsErrorOf(code: String?): FriendsError? = when (code) {
    null -> null
    "not_found" -> FriendsError.NotFound
    "self" -> FriendsError.Self
    "already_friends" -> FriendsError.AlreadyFriends
    "too_many" -> FriendsError.TooMany
    "rate_limited" -> FriendsError.RateLimited
    "not_friends" -> FriendsError.NotFriends
    "not_watching" -> FriendsError.NotWatching
    "cannot_answer" -> FriendsError.CannotAnswer
    "not_member" -> FriendsError.NotMember
    else -> FriendsError.Network
}

internal val FriendsJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}
