package com.nuvio.tv.core.party

import android.os.Build
import android.util.Log
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sync.SyncClientIdentity
import com.nuvio.tv.domain.model.AuthState
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What this TV is playing, as the remote (iPhone/iPad) sees it in the device list. */
data class RemotePlaying(
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val paused: Boolean,
)

/** One command from the iPhone/iPad remote for this device. */
data class RemoteCommand(
    val action: String,
    val value: Double? = null,
    val mediaType: String? = null,
    val mediaId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
) {
    companion object {
        val ACTIONS = setOf("play_pause", "seek_by", "seek_to", "stop", "open")
    }
}

/** Pure parsing (unit tested). value: seconds for seek_by/seek_to. */
object RemoteCommandParser {
    fun parse(payload: JsonObject, ownDeviceId: String): RemoteCommand? {
        val to = (payload["to"] as? JsonPrimitive)?.contentOrNull
        if (to != null && to != ownDeviceId) return null
        val action = (payload["action"] as? JsonPrimitive)?.contentOrNull ?: return null
        if (action !in RemoteCommand.ACTIONS) return null
        val value = (payload["value"] as? JsonPrimitive)?.doubleOrNull
        val media = runCatching { payload["media"]?.jsonObject }.getOrNull()
        val mediaId = (media?.get("id") as? JsonPrimitive)?.contentOrNull
        if (action == "open" && mediaId.isNullOrBlank()) return null
        return RemoteCommand(
            action = action,
            value = value,
            mediaType = (media?.get("type") as? JsonPrimitive)?.contentOrNull,
            mediaId = mediaId,
            season = (media?.get("season") as? JsonPrimitive)?.intOrNull,
            episode = (media?.get("episode") as? JsonPrimitive)?.intOrNull,
        )
    }

    /** Stremio-style video id for `open`: `tt1:2:3` for an episode, the plain id for a film. */
    fun videoId(command: RemoteCommand): String? {
        val id = command.mediaId ?: return null
        val s = command.season
        val e = command.episode
        return if (s != null && e != null && !command.mediaType.equals("movie", true)) "$id:$s:$e" else id
    }
}

/**
 * WatchParty item 21: remote-control receiver. While the app runs, this TV joins the realtime topic
 * `remote:<user id>` (server: only the own account may join), announces itself via presence and executes
 * `cmd` broadcasts addressed to its device id. The iPhone/iPad apps are the senders.
 */
@Singleton
class DeviceRemoteChannel @Inject constructor(
    private val realtime: Realtime,
    private val authManager: AuthManager,
    private val syncClientIdentity: SyncClientIdentity,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var channel: RealtimeChannel? = null
    private var jobs: List<Job> = emptyList()

    private val _commands = MutableSharedFlow<RemoteCommand>(extraBufferCapacity = 8)
    val commands: SharedFlow<RemoteCommand> = _commands.asSharedFlow()

    /** Set by the player; null when nothing plays. */
    val nowPlaying = MutableStateFlow<RemotePlaying?>(null)

    @Volatile private var started = false

    init {
        instance = this
    }

    fun start() {
        if (started) return
        started = true
        scope.launch {
            authManager.authState
                .map { (it as? AuthState.FullAccount)?.userId }
                .distinctUntilChanged()
                .collectLatest { userId ->
                    close()
                    if (userId != null) runCatching { open(userId) }.onFailure { Log.w(TAG, "remote channel failed", it) }
                }
        }
        // presence refresh: on play/pause changes at once, otherwise every 15 s while playing
        scope.launch {
            nowPlaying.map { it?.paused to it?.title }.distinctUntilChanged().collect { trackPresence() }
        }
        scope.launch {
            while (true) {
                delay(15_000L)
                if (nowPlaying.value != null) trackPresence()
            }
        }
    }

    private suspend fun open(userId: String) {
        val deviceId = syncClientIdentity.currentClientId()
        val created = realtime.channel("remote:$userId") {
            isPrivate = true
            broadcast {
                receiveOwnBroadcasts = false
                acknowledgeBroadcasts = false
            }
            presence { key = deviceId }
        }
        channel = created
        jobs = listOf(
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                created.broadcastFlow<JsonObject>("cmd").collect { payload ->
                    RemoteCommandParser.parse(payload, deviceId)?.let { _commands.tryEmit(it) }
                }
            },
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                created.status.collect { status ->
                    if (status == RealtimeChannel.Status.SUBSCRIBED) trackPresence()
                }
            },
        )
        yield()
        created.subscribe(blockUntilSubscribed = false)
    }

    private suspend fun trackPresence() {
        val current = channel ?: return
        if (current.status.value != RealtimeChannel.Status.SUBSCRIBED) return
        val playing = nowPlaying.value
        runCatching {
            current.track(buildJsonObject {
                put("device_id", syncClientIdentity.currentClientId())
                put("name", deviceName())
                put("platform", "androidtv")
                if (playing != null) {
                    putJsonObject("playing") {
                        put("title", playing.title)
                        put("position_ms", playing.positionMs)
                        put("duration_ms", playing.durationMs)
                        put("paused", playing.paused)
                    }
                }
            })
        }
    }

    private suspend fun close() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        val current = channel ?: return
        channel = null
        runCatching { realtime.removeChannel(current) }
    }

    private fun deviceName(): String {
        val model = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.joinToString(" ")
        return "Android TV" + if (model.isNotBlank()) " ($model)" else ""
    }

    companion object {
        private const val TAG = "DeviceRemote"

        @Volatile
        var instance: DeviceRemoteChannel? = null
            private set
    }
}
