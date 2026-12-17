package com.nuvio.tv.watchparty.friends

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** Kept on this TV only: whether the friends UI/notices are shown, which notices appear, and muted friends. */
@Serializable
data class FriendsPreferences(
    /** Disabled by default on TV so friends UI & popups stay out of the way unless turned on. */
    val enabledOnTv: Boolean = false,
    val notifyMessages: Boolean = true,
    val notifyOnline: Boolean = true,
    val notifyWatching: Boolean = true,
    val notifyInvites: Boolean = true,
    val notifyRecommendations: Boolean = true,
    /** While something plays only invitations may appear. */
    val quietWhileWatching: Boolean = true,
    val mutedFriends: Set<String> = emptySet(),
)

object FriendsPrefs {
    private const val PREFS = "watchparty_friends"
    private const val KEY = "preferences"

    @Volatile private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(FriendsPreferences())
    val state: StateFlow<FriendsPreferences> = _state.asStateFlow()

    fun init(context: Context) {
        val stored = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = stored
        _state.value = decode(stored.getString(KEY, null))
    }

    fun update(transform: (FriendsPreferences) -> FriendsPreferences) {
        val next = transform(_state.value)
        if (next == _state.value) return
        _state.value = next
        prefs?.edit()?.putString(KEY, encode(next))?.apply()
    }

    internal fun encode(value: FriendsPreferences): String =
        FriendsJson.encodeToString(FriendsPreferences.serializer(), value)

    internal fun decode(value: String?): FriendsPreferences =
        value?.let { runCatching { FriendsJson.decodeFromString(FriendsPreferences.serializer(), it) }.getOrNull() }
            ?: FriendsPreferences()
}

enum class FriendNoticeKind { Message, Online, Watching, Ask, Invite, Request, Recommendation, Info }

/** A short notice; [invite] is set when it can be answered. */
data class FriendNotice(
    val id: String,
    val kind: FriendNoticeKind,
    val friend: FriendPerson?,
    val text: String,
    val detail: String? = null,
    val invite: FriendInvite? = null,
)

/** Whether a notice may appear. Invitations and questions get through even while something plays. */
internal fun FriendsPreferences.allows(kind: FriendNoticeKind, friendId: String, watching: Boolean): Boolean {
    if (!enabledOnTv) return false
    if (kind == FriendNoticeKind.Info) return true
    if (friendId in mutedFriends) return false
    val wanted = when (kind) {
        FriendNoticeKind.Message -> notifyMessages
        FriendNoticeKind.Online -> notifyOnline
        FriendNoticeKind.Watching -> notifyWatching
        FriendNoticeKind.Ask, FriendNoticeKind.Invite, FriendNoticeKind.Request -> notifyInvites
        FriendNoticeKind.Recommendation -> notifyRecommendations
        FriendNoticeKind.Info -> true
    }
    if (!wanted) return false
    return !watching || !quietWhileWatching || kind == FriendNoticeKind.Ask || kind == FriendNoticeKind.Invite
}

/** What a change of a friend is worth telling: a new title, or coming online. */
internal fun friendTransition(before: Friend, after: Friend): FriendNoticeKind? {
    val now = after.activity?.media?.metaId
    return when {
        now != null && now != before.activity?.media?.metaId -> FriendNoticeKind.Watching
        !before.isOnline && after.isOnline -> FriendNoticeKind.Online
        else -> null
    }
}

/** Keeps the same news from being told again within the quiet period. */
internal class FriendNoticeGate {
    private val last = HashMap<String, Long>()

    /** The notice for this change, or null when there is none or it was told a moment ago. */
    fun pass(before: Friend, after: Friend, nowMs: Long): FriendNoticeKind? {
        val kind = friendTransition(before, after) ?: return null
        val media = after.activity?.media
        if (kind == FriendNoticeKind.Watching && media != null) {
            if (!fresh("watching-${after.userId}-${media.metaId}", nowMs, WATCHING_QUIET_MS)) return null
            last["online-${after.userId}"] = nowMs
            return kind
        }
        return kind.takeIf { fresh("online-${after.userId}", nowMs, ONLINE_QUIET_MS) }
    }

    fun clear() = last.clear()

    private fun fresh(key: String, nowMs: Long, withinMs: Long): Boolean {
        val before = last[key]
        if (before != null && nowMs - before < withinMs) return false
        last[key] = nowMs
        return true
    }

    companion object {
        const val ONLINE_QUIET_MS = 10 * 60_000L
        const val WATCHING_QUIET_MS = 30 * 60_000L
    }
}

/** Decides when the running title is told to the server again: changes at once, else a sign of life. */
internal class FriendActivityGate {
    private class Sent(val key: String, val paused: Boolean, val positionMs: Long, val at: Long)

    private var sent: Sent? = null

    val isActive: Boolean get() = sent != null

    fun shouldSend(key: String, paused: Boolean, positionMs: Long, nowMs: Long): Boolean {
        val last = sent
        if (last != null && last.key == key && last.paused == paused) {
            val age = nowMs - last.at
            val expected = last.positionMs + if (last.paused) 0L else age
            val jumped = age >= MIN_GAP_MS && abs(positionMs - expected) > SEEK_MS
            if (age < INTERVAL_MS && !jumped) return false
        }
        sent = Sent(key, paused, positionMs, nowMs)
        return true
    }

    fun stop() {
        sent = null
    }

    companion object {
        /** The server wants a sign at least every 45 seconds; the player asks every 2 seconds. */
        const val INTERVAL_MS = 40_000L
        const val MIN_GAP_MS = 5_000L
        const val SEEK_MS = 15_000L
    }
}
