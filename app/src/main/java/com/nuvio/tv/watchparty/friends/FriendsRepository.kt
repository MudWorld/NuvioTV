package com.nuvio.tv.watchparty.friends

import android.util.Log
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.party.PartyError
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sync.SyncClientIdentity
import com.nuvio.tv.data.remote.supabase.AvatarRepository
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.ServerConfiguration
import com.nuvio.tv.watchparty.Wp
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

sealed interface FriendsActionResult {
    data object Done : FriendsActionResult
    data object NowFriends : FriendsActionResult
    data class Failed(val error: FriendsError) : FriendsActionResult
}

/**
 * Friends list, status, chat, recommendations, shared watchlists and watch-along invitations.
 * Listens on Supabase realtime topic `friends:<user_id>` and refreshes every 60s as fallback.
 * Only profile 1 of a full WatchParty account takes part.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FriendsRepository @Inject constructor(
    private val api: FriendsApi,
    private val realtime: Realtime,
    private val authManager: AuthManager,
    private val profileManager: ProfileManager,
    private val avatarRepository: AvatarRepository,
    private val syncClientIdentity: SyncClientIdentity,
    private val serverConfiguration: ServerConfiguration,
    private val partyRepository: PartyRepository,
) {
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _state = MutableStateFlow(FriendsUiState())
    val state: StateFlow<FriendsUiState> = _state.asStateFlow()

    private val _chats = MutableStateFlow<Map<String, List<FriendMessage>>>(emptyMap())
    /** Loaded messages per friend, oldest first. */
    val chats: StateFlow<Map<String, List<FriendMessage>>> = _chats.asStateFlow()

    private val _olderAvailable = MutableStateFlow<Set<String>>(emptySet())
    val olderAvailable: StateFlow<Set<String>> = _olderAvailable.asStateFlow()

    private val _notices = MutableStateFlow<List<FriendNotice>>(emptyList())
    val notices: StateFlow<List<FriendNotice>> = _notices.asStateFlow()

    private val _noticeEvents = MutableSharedFlow<FriendNotice>(extraBufferCapacity = 16)
    val noticeEvents: SharedFlow<FriendNotice> = _noticeEvents.asSharedFlow()

    private val _home = MutableStateFlow(FriendsHome())
    val home: StateFlow<FriendsHome> = _home.asStateFlow()

    private val _pendingJoin = MutableStateFlow<FriendInvite?>(null)
    /** Invitation that should be joined automatically now (e.g. accepted invite or answered ask). */
    val pendingJoin: StateFlow<FriendInvite?> = _pendingJoin.asStateFlow()

    /** Unsent message drafts per friend userId. */
    val drafts = MutableStateFlow<Map<String, String>>(emptyMap())

    private val account: StateFlow<String?> = combine(
        authManager.authState,
        profileManager.activeProfileId,
    ) { auth, activeProfileId ->
        if (!serverConfiguration.capabilities.watchParty || activeProfileId != MAIN_PROFILE) {
            return@combine null
        }
        (auth as? AuthState.FullAccount)?.userId
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    /** True when the signed-in account and profile 1 support friends (used for activity reporting & settings). */
    val accountAvailable: StateFlow<Boolean> = account.map { it != null }
        .stateIn(scope, SharingStarted.Eagerly, false)

    /** True when this TV should show the friends UI, home rows, send button and notices. */
    val available: StateFlow<Boolean> = combine(
        account,
        FriendsPrefs.state.map { it.enabledOnTv }.distinctUntilChanged(),
    ) { userId, enabled ->
        userId != null && enabled
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, false)

    @Volatile private var started = false
    private var channel: RealtimeChannel? = null
    private var channelJobs: List<Job> = emptyList()
    private var openChat: String? = null
    private var inForeground = true
    @Volatile private var clockOffsetMs = 0L
    private val noticeGate = FriendNoticeGate()
    private val activityGate = FriendActivityGate()
    private val ownQuestions = mutableSetOf<String>()

    /** Set by the player: provides current PartyMedia so an incoming "ask" can start a watch party. */
    @Volatile private var playerMediaProvider: (() -> PartyMedia)? = null

    internal val party: PartyRepository get() = partyRepository

    init {
        instance = this
    }

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(
                account,
                FriendsPrefs.state.map { it.enabledOnTv }.distinctUntilChanged(),
            ) { userId, enabled ->
                if (enabled) userId else null
            }.distinctUntilChanged().collectLatest { userId ->
                close()
                if (userId != null) runSession(userId)
            }
        }
    }

    fun onAppForeground() {
        scope.launch {
            inForeground = true
            openChat?.let { markRead(it) }
            if (available.value) {
                refresh()
                refreshHome()
            }
        }
    }

    fun onAppBackground() {
        scope.launch { inForeground = false }
    }

    fun serverNowMs(): Long = System.currentTimeMillis() + clockOffsetMs

    fun refreshNow() {
        scope.launch {
            if (available.value) {
                refresh()
                refreshHome()
            }
        }
    }

    fun refreshSettingsIfNeeded() {
        scope.launch {
            if (!accountAvailable.value || _state.value.loaded) return@launch
            val snapshot = call { api.state(null) } ?: return@launch
            _state.update { it.copy(me = snapshot.me) }
        }
    }

    fun clearPendingJoin(inviteId: String? = null) {
        _pendingJoin.update { current ->
            if (inviteId == null || current?.id == inviteId) null else current
        }
    }

    // ---- list, requests, settings ---------------------------------------------------------

    suspend fun addFriend(username: String): FriendsActionResult = withContext(dispatcher) {
        val name = username.trim().removePrefix("@")
        if (name.isEmpty()) return@withContext FriendsActionResult.Failed(FriendsError.NotFound)
        val result = call { api.request(name) } ?: return@withContext FriendsActionResult.Failed(FriendsError.Network)
        friendsErrorOf(result.error)?.let { return@withContext FriendsActionResult.Failed(it) }
        refresh()
        if (result.friends) FriendsActionResult.NowFriends else FriendsActionResult.Done
    }

    fun answerRequest(userId: String, accept: Boolean) {
        scope.launch {
            _state.update { state -> state.copy(incoming = state.incoming.filter { it.userId != userId }) }
            dismissNotice("request-$userId")
            call { api.respond(userId, accept) }
            refresh()
            if (accept) refreshHome()
        }
    }

    /** Ends a friendship or withdraws an outgoing friend request. */
    fun removeFriend(userId: String) {
        scope.launch {
            call { api.remove(userId) }
            forget(userId)
            refresh()
            refreshHome()
        }
    }

    fun setVisibility(visibility: String) {
        scope.launch {
            _state.update { it.copy(me = it.me.copy(visibility = visibility)) }
            call { api.settings(visibility, null) }
            if (available.value) refresh()
        }
    }

    fun setShareLibrary(share: Boolean) {
        scope.launch {
            _state.update { it.copy(me = it.me.copy(shareLibrary = share)) }
            call { api.settings(null, share) }
            if (available.value) refresh()
        }
    }

    // ---- chat -----------------------------------------------------------------------------

    fun setOpenChat(userId: String?) {
        scope.launch {
            openChat = userId
            if (userId == null) return@launch
            dismissNotice("message-$userId")
            loadMessages(userId, before = null)
            if (inForeground && openChat == userId) markRead(userId)
        }
    }

    fun closeChat(userId: String) {
        scope.launch { if (openChat == userId) openChat = null }
    }

    fun loadOlder(userId: String) {
        scope.launch {
            val oldest = _chats.value[userId]?.firstOrNull { it.id > 0L }?.id ?: return@launch
            loadMessages(userId, before = oldest)
        }
    }

    fun send(userId: String, text: String) {
        val body = text.trim().take(MAX_MESSAGE)
        if (body.isEmpty()) return
        scope.launch {
            val message = FriendMessage(
                sender = _state.value.me.userId,
                target = userId,
                body = body,
                clientId = Random.nextLong().toULong().toString(36) + Random.nextLong().toULong().toString(36),
                sentAt = serverNowMs(),
                mine = true,
                pending = true,
            )
            store(userId, listOf(message))
            deliver(message)
        }
    }

    fun retry(message: FriendMessage) {
        scope.launch {
            val again = message.copy(pending = true, failed = false)
            store(message.target, listOf(again))
            deliver(again)
        }
    }

    private suspend fun deliver(message: FriendMessage) {
        val clientId = message.clientId ?: return
        val stored = call { api.send(message.target, message.body, clientId) }?.message
        store(message.target, listOf(stored ?: message.copy(pending = false, failed = true)))
    }

    private suspend fun loadMessages(userId: String, before: Long?) {
        val page = call { api.messages(userId, before) }?.takeIf { it.error == null } ?: return
        store(userId, page.messages)
        if (before != null || _chats.value[userId].orEmpty().count { it.id > 0L } <= page.messages.size) {
            _olderAvailable.update { if (page.more) it + userId else it - userId }
        }
    }

    private fun store(userId: String, messages: List<FriendMessage>) {
        _chats.update { chats -> chats + (userId to mergeMessages(chats[userId].orEmpty(), messages)) }
    }

    private suspend fun markRead(userId: String) {
        if ((_state.value.friend(userId)?.unread ?: 0) == 0) return
        setUnread(userId) { 0 }
        call { api.read(userId) }
    }

    private fun setUnread(userId: String, change: (Int) -> Int) {
        _state.update { state ->
            state.copy(friends = state.friends.map { if (it.userId == userId) it.copy(unread = change(it.unread)) else it })
        }
    }

    // ---- recommendations, shared list, profile --------------------------------------------

    suspend fun recommend(userIds: List<String>, media: FriendMedia, note: String): FriendsError? =
        withContext(dispatcher) {
            result { api.recommend(userIds, media, note.trim().take(MAX_NOTE).ifEmpty { null }) }
        }

    suspend fun addShared(userIds: List<String>, media: FriendMedia): FriendsError? =
        withContext(dispatcher) {
            result { api.sharedAdd(userIds, media) }
        }

    suspend fun removeShared(userId: String, metaId: String): FriendsError? =
        withContext(dispatcher) {
            result { api.sharedRemove(userId, metaId) }
        }

    suspend fun sharedList(userId: String): List<SharedTitle>? =
        withContext(dispatcher) {
            call { api.sharedList(userId) }?.takeIf { it.error == null }?.items
        }

    suspend fun profile(userId: String): FriendProfile? =
        withContext(dispatcher) {
            call { api.profile(userId) }?.takeIf { it.error == null }
        }

    fun dismissRecommendation(metaId: String) {
        _home.update { home -> home.copy(recommended = home.recommended.filter { it.media.metaId != metaId }) }
        scope.launch { call { api.dismissRecommendation(metaId) } }
    }

    // ---- watch along / invitations --------------------------------------------------------

    /** "Darf ich mitgucken?" The friend's device answers with an invite, which joins automatically. */
    suspend fun askToJoin(friend: Friend): FriendsError? = withContext(dispatcher) {
        val res = call { api.askJoin(friend.userId) } ?: return@withContext FriendsError.Network
        friendsErrorOf(res.error)?.let { return@withContext it }
        res.id?.let { ownQuestions += it }
        info(
            Wp.t("Anfrage an ${friend.name} gesendet", "Request sent to ${friend.name}"),
            friend.person,
        )
        null
    }

    /** Invites a friend into the active watch party. */
    suspend fun invite(friend: Friend): FriendsError? = withContext(dispatcher) {
        val party = partyRepository.state.value.party ?: return@withContext FriendsError.NotMember
        result { api.invite(friend.userId, party.id, null) }?.let { return@withContext it }
        info(
            Wp.t("Einladung an ${friend.name} gesendet", "Invitation sent to ${friend.name}"),
            friend.person,
        )
        null
    }

    fun accept(invite: FriendInvite) {
        scope.launch {
            dropInvite(invite.id)
            if (!invite.isAsk) {
                _pendingJoin.value = invite
                call { api.inviteDone(invite.id, declined = false) }
                return@launch
            }
            if (partyRepository.state.value.party == null) {
                val mediaProvider = playerMediaProvider
                if (mediaProvider == null) {
                    call { api.inviteDone(invite.id, declined = true) }
                    info(Wp.t("Gerade läuft kein Titel", "Nothing is playing right now"), null)
                    return@launch
                }
                val createError = partyRepository.create(mediaProvider())
                if (createError != null) {
                    info(partyErrorText(createError), null)
                    return@launch
                }
                // Share the stream automatically when opening a watch party for a friend.
                partyRepository.setSharing(true)
            }
            val party = partyRepository.state.value.party ?: return@launch
            val error = result { api.invite(invite.from.userId, party.id, invite.id) }
            if (error == null) {
                info(
                    Wp.t("${invite.from.name} darf mitgucken", "${invite.from.name} can watch along"),
                    invite.from,
                )
            } else {
                info(FriendsText.error(error), invite.from)
            }
        }
    }

    fun decline(invite: FriendInvite) {
        scope.launch {
            dropInvite(invite.id)
            call { api.inviteDone(invite.id, declined = true) }
        }
    }

    // ---- player activity ------------------------------------------------------------------

    fun setPlayer(media: (() -> PartyMedia)?) {
        playerMediaProvider = media
        if (media == null) {
            stopActivity()
        }
    }

    /** Called periodically by the player; sends immediate changes and 40s keepalives even when TV UI is off. */
    fun reportActivity(media: PartyMedia, positionMs: Long, durationMs: Long, paused: Boolean) {
        if (!accountAvailable.value) return
        scope.launch {
            val now = System.currentTimeMillis()
            if (!activityGate.shouldSend(media.key, paused, positionMs, now)) return@launch
            call {
                api.activity(
                    deviceId = syncClientIdentity.currentClientId(),
                    profileId = MAIN_PROFILE,
                    media = media.toFriendMedia(),
                    positionMs = positionMs,
                    durationMs = durationMs,
                    paused = paused,
                )
            }
        }
    }

    fun stopActivity() {
        scope.launch {
            if (!activityGate.isActive) return@launch
            activityGate.stop()
            if (account.value != null) {
                call {
                    api.activity(
                        deviceId = syncClientIdentity.currentClientId(),
                        profileId = MAIN_PROFILE,
                        media = null,
                        positionMs = 0L,
                        durationMs = 0L,
                        paused = true,
                    )
                }
            }
        }
    }

    // ---- notices --------------------------------------------------------------------------

    fun dismissNotice(id: String) {
        _notices.update { list -> list.filter { it.id != id } }
    }

    private suspend fun info(text: String, friend: FriendPerson?) =
        show(FriendNotice(id = "info-${Random.nextInt()}", kind = FriendNoticeKind.Info, friend = friend, text = text))

    private suspend fun show(notice: FriendNotice) {
        val allowed = FriendsPrefs.state.value.allows(
            kind = notice.kind,
            friendId = notice.friend?.userId.orEmpty(),
            watching = playerMediaProvider != null,
        )
        if (!allowed) return
        _notices.update { list -> (list.filter { it.id != notice.id } + notice).takeLast(MAX_NOTICES) }
        _noticeEvents.emit(notice)
        scope.launch {
            delay(if (notice.invite != null) INVITE_NOTICE_MS else NOTICE_MS)
            _notices.update { list -> list.filter { it !== notice } }
        }
    }

    private suspend fun announceChange(before: Friend, after: Friend) {
        val kind = noticeGate.pass(before, after, System.currentTimeMillis()) ?: return
        val text = if (kind == FriendNoticeKind.Watching) {
            val media = after.activity?.media ?: return
            Wp.t("${after.name} guckt ${media.title}", "${after.name} is watching ${media.title}")
        } else {
            Wp.t("${after.name} ist online", "${after.name} is online")
        }
        show(FriendNotice(id = "friend-${after.userId}", kind = kind, friend = after.person, text = text))
    }

    // ---- realtime & polling ---------------------------------------------------------------

    private suspend fun runSession(userId: String) {
        val avatar = call {
            profileManager.profiles.value.firstOrNull { it.id == MAIN_PROFILE }
                ?.let { avatarRepository.shareableImageUrl(it) }
        }?.takeIf { it.startsWith("https://") && it.length <= 512 }
        refresh(avatar)
        call { openChannel(userId) }
        refreshHome()
        var round = 0
        while (true) {
            delay(POLL_MS)
            refresh()
            round += 1
            if (round % HOME_EVERY_POLLS == 0) refreshHome()
        }
    }

    private suspend fun openChannel(userId: String) {
        val created = realtime.channel("friends:$userId") {
            isPrivate = true
            broadcast {
                receiveOwnBroadcasts = false
                acknowledgeBroadcasts = false
            }
        }
        channel = created
        channelJobs = EVENTS.map { event ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                created.broadcastFlow<JsonObject>(event).collect { payload -> call { onEvent(event, payload) } }
            }
        } + scope.launch(start = CoroutineStart.UNDISPATCHED) {
            created.status.collect { status ->
                if (status == RealtimeChannel.Status.SUBSCRIBED) refresh()
            }
        }
        yield()
        created.subscribe(blockUntilSubscribed = false)
    }

    private suspend fun close() {
        channelJobs.forEach { it.cancel() }
        channelJobs = emptyList()
        _state.value = FriendsUiState()
        _chats.value = emptyMap()
        _olderAvailable.value = emptySet()
        _notices.value = emptyList()
        _home.value = FriendsHome()
        _pendingJoin.value = null
        drafts.value = emptyMap()
        ownQuestions.clear()
        noticeGate.clear()
        activityGate.stop()
        val current = channel ?: return
        channel = null
        call { realtime.removeChannel(current) }
    }

    private suspend fun refresh(avatarUrl: String? = null) {
        val snapshot = call { api.state(avatarUrl) } ?: return
        snapshot.serverTimeMs?.let { clockOffsetMs = it - System.currentTimeMillis() }
        val before = _state.value
        _state.value = FriendsUiState(
            loaded = true,
            me = snapshot.me,
            friends = sortedFriends(snapshot.friends),
            incoming = snapshot.incoming,
            outgoing = snapshot.outgoing,
            invites = snapshot.invites,
        )
        if (before.loaded) {
            snapshot.friends.forEach { friend -> before.friend(friend.userId)?.let { announceChange(it, friend) } }
        }
        val open = openChat
        if (open != null && inForeground && (_state.value.friend(open)?.unread ?: 0) > 0) {
            loadMessages(open, before = null)
            markRead(open)
        }
    }

    private suspend fun refreshHome() {
        call { api.home() }?.let { _home.value = it }
    }

    private suspend fun onEvent(event: String, payload: JsonObject) {
        when (event) {
            "status" -> decode(payload, FriendStatusEvent.serializer())?.let { onStatus(it) }
            "message" -> decode(payload, FriendMessage.serializer())?.let { onMessage(it) }
            "read" -> payload.text("user_id")?.let { reader ->
                _chats.update { chats ->
                    val known = chats[reader] ?: return@update chats
                    chats + (reader to known.map { if (it.mine && it.id > 0L) it.copy(read = true) else it })
                }
            }
            "read_here" -> payload.text("user_id")?.let { friend -> setUnread(friend) { 0 } }
            "request" -> {
                val person = decode(payload, FriendPerson.serializer()) ?: return
                refresh()
                show(
                    FriendNotice(
                        id = "request-${person.userId}",
                        kind = FriendNoticeKind.Request,
                        friend = person,
                        text = Wp.t(
                            "${person.name} möchte befreundet sein",
                            "${person.name} sent a friend request",
                        ),
                    ),
                )
            }
            "friend_added" -> {
                refresh()
                refreshHome()
            }
            "friend_removed" -> {
                payload.text("user_id")?.let(::forget)
                refresh()
                refreshHome()
            }
            "invite" -> decode(payload, FriendInvite.serializer())?.let { onInvite(it) }
            "invite_closed" -> payload.text("id")?.let(::dropInvite)
            "declined" -> {
                payload.text("id")?.let { ownQuestions -= it }
                val friend = payload.text("user_id")?.let { _state.value.friend(it) } ?: return
                val text = if (payload.text("kind") == "ask") {
                    Wp.t("${friend.name} kann gerade nicht", "${friend.name} can't watch along right now")
                } else {
                    Wp.t("${friend.name} hat abgelehnt", "${friend.name} declined")
                }
                info(text, friend.person)
            }
        }
    }

    private suspend fun onStatus(event: FriendStatusEvent) {
        event.serverTimeMs?.let { clockOffsetMs = it - System.currentTimeMillis() }
        val before = _state.value.friend(event.userId) ?: return
        val after = before.with(event)
        _state.update { state ->
            state.copy(friends = sortedFriends(state.friends.map { if (it.userId == after.userId) after else it }))
        }
        announceChange(before, after)
    }

    private suspend fun onMessage(message: FriendMessage) {
        val friendId = message.friendId
        if (_chats.value.containsKey(friendId)) store(friendId, listOf(message))
        if (message.mine) return
        if (message.kind == KIND_RECOMMEND) refreshHome()
        setUnread(friendId) { it + 1 }
        if (openChat == friendId && inForeground) {
            markRead(friendId)
            return
        }
        val friend = _state.value.friend(friendId) ?: return
        val recommended = message.media?.takeIf { message.kind == KIND_RECOMMEND }
        show(
            FriendNotice(
                id = "message-$friendId",
                kind = if (recommended != null) FriendNoticeKind.Recommendation else FriendNoticeKind.Message,
                friend = friend.person,
                text = if (recommended != null) {
                    Wp.t("${friend.name} empfiehlt ${recommended.title}", "${friend.name} recommends ${recommended.title}")
                } else {
                    Wp.t("Neue Nachricht von ${friend.name}", "New message from ${friend.name}")
                },
                detail = message.body.takeIf { it.isNotBlank() },
            ),
        )
    }

    private suspend fun onInvite(invite: FriendInvite) {
        // Answer to our own "may I watch along?" question: join immediately.
        if (invite.answers != null && ownQuestions.remove(invite.answers)) {
            _pendingJoin.value = invite
            call { api.inviteDone(invite.id, declined = false) }
            return
        }
        _state.update { state ->
            state.copy(
                invites = state.invites.filter { it.from.userId != invite.from.userId || it.kind != invite.kind } + invite,
            )
        }
        show(
            FriendNotice(
                id = invite.id,
                kind = if (invite.isAsk) FriendNoticeKind.Ask else FriendNoticeKind.Invite,
                friend = invite.from,
                text = if (invite.isAsk) {
                    Wp.t(
                        "${invite.from.name} möchte bei ${invite.media?.title.orEmpty()} mitgucken",
                        "${invite.from.name} wants to watch ${invite.media?.title.orEmpty()} with you",
                    )
                } else {
                    Wp.t(
                        "${invite.from.name} lädt dich zu ${invite.media?.title.orEmpty()} ein",
                        "${invite.from.name} invites you to ${invite.media?.title.orEmpty()}",
                    )
                },
                invite = invite,
            ),
        )
    }

    private fun dropInvite(inviteId: String) {
        _state.update { state -> state.copy(invites = state.invites.filter { it.id != inviteId }) }
        dismissNotice(inviteId)
    }

    private fun forget(userId: String) {
        _state.update { state -> state.copy(friends = state.friends.filter { it.userId != userId }) }
        _chats.update { it - userId }
        _notices.update { list -> list.filter { it.friend?.userId != userId } }
    }

    private suspend fun result(block: suspend () -> FriendsResult): FriendsError? {
        val result = call(block) ?: return FriendsError.Network
        return friendsErrorOf(result.error)
    }

    private suspend fun <T> call(block: suspend () -> T): T? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Log.w(TAG, "Friends call failed: ${error.message}")
            null
        }

    private fun <T> decode(payload: JsonObject, serializer: KSerializer<T>): T? =
        runCatching { FriendsJson.decodeFromJsonElement(serializer, payload) }
            .onFailure { Log.w(TAG, "Friends event decode failed: ${it.message}") }
            .getOrNull()

    private fun JsonObject.text(key: String): String? =
        runCatching { get(key)?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun partyErrorText(error: PartyError): String = when (error) {
        PartyError.NotFound -> Wp.t("Watch Party nicht gefunden", "Watch party not found")
        PartyError.Full -> Wp.t("Die Watch Party ist voll", "Watch party is full")
        PartyError.Removed -> Wp.t("Du wurdest entfernt", "You were removed")
        PartyError.Ended -> Wp.t("Watch Party beendet", "Watch party ended")
        PartyError.RateLimited -> Wp.t("Zu viele Versuche", "Too many tries")
        PartyError.SignInRequired -> Wp.t("Bitte zuerst anmelden", "Please sign in first")
        PartyError.Unavailable -> Wp.t("Watch Party nicht verfügbar", "Watch party unavailable")
        PartyError.Network -> Wp.t("Keine Verbindung zum Server", "No connection to server")
    }

    companion object {
        private const val TAG = "FriendsRepo"
        const val MAIN_PROFILE = 1
        const val MAX_MESSAGE = 1000
        const val MAX_NOTE = 200
        const val KIND_RECOMMEND = "recommend"
        private const val MAX_NOTICES = 3
        private const val POLL_MS = 60_000L
        private const val HOME_EVERY_POLLS = 15
        private const val NOTICE_MS = 7_000L
        private const val INVITE_NOTICE_MS = 60_000L
        private val EVENTS = listOf(
            "status", "message", "read", "read_here", "request", "friend_added", "friend_removed",
            "invite", "invite_closed", "declined",
        )

        @Volatile
        var instance: FriendsRepository? = null
            private set
    }
}
