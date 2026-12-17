package com.nuvio.tv.watchparty.friends

import com.nuvio.tv.core.auth.AuthManager
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.rpc
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Calls of the WatchParty server for the friends list (server side: friends.py). */
@Singleton
class FriendsApi @Inject constructor(
    private val postgrest: Postgrest,
    private val authManager: AuthManager,
) {
    internal suspend fun state(avatarUrl: String?): FriendsSnapshot =
        call("friends_state", FriendsSnapshot.serializer()) {
            avatarUrl?.let { put("p_avatar_url", it) }
        }

    internal suspend fun request(username: String): FriendsResult =
        call("friends_request", FriendsResult.serializer()) { put("p_username", username) }

    internal suspend fun respond(userId: String, accept: Boolean): FriendsResult =
        call("friends_respond", FriendsResult.serializer()) {
            put("p_user_id", userId)
            put("p_accept", accept)
        }

    internal suspend fun remove(userId: String): FriendsResult =
        call("friends_remove", FriendsResult.serializer()) { put("p_user_id", userId) }

    internal suspend fun settings(visibility: String?, shareLibrary: Boolean?) {
        call("friends_settings", FriendsMe.serializer()) {
            visibility?.let { put("p_visibility", it) }
            shareLibrary?.let { put("p_share_library", it) }
        }
    }

    internal suspend fun activity(
        deviceId: String,
        profileId: Int,
        media: FriendMedia?,
        positionMs: Long,
        durationMs: Long,
        paused: Boolean,
    ) {
        call("friends_activity", FriendsResult.serializer()) {
            putActivity(deviceId, profileId, media, positionMs, durationMs, paused)
        }
    }

    internal suspend fun send(userId: String, body: String, clientId: String): FriendSendResult =
        call("friends_send", FriendSendResult.serializer()) {
            put("p_user_id", userId)
            put("p_body", body)
            put("p_client_id", clientId)
        }

    internal suspend fun messages(userId: String, before: Long?): FriendMessages =
        call("friends_messages", FriendMessages.serializer()) {
            put("p_user_id", userId)
            before?.let { put("p_before", it) }
        }

    internal suspend fun read(userId: String) {
        call("friends_read", FriendsResult.serializer()) { put("p_user_id", userId) }
    }

    internal suspend fun recommend(userIds: List<String>, media: FriendMedia, note: String?): FriendsResult =
        call("friends_recommend", FriendsResult.serializer()) {
            putUsers(userIds)
            putMedia(media)
            note?.let { put("p_note", it) }
        }

    internal suspend fun dismissRecommendation(metaId: String) {
        call("friends_recommend_dismiss", FriendsResult.serializer()) { put("p_meta_id", metaId) }
    }

    internal suspend fun sharedList(userId: String): SharedTitles =
        call("friends_shared_list", SharedTitles.serializer()) { put("p_user_id", userId) }

    internal suspend fun sharedAdd(userIds: List<String>, media: FriendMedia): FriendsResult =
        call("friends_shared_add", FriendsResult.serializer()) {
            putUsers(userIds)
            putMedia(media)
        }

    internal suspend fun sharedRemove(userId: String, metaId: String): FriendsResult =
        call("friends_shared_remove", FriendsResult.serializer()) {
            put("p_user_id", userId)
            put("p_meta_id", metaId)
        }

    internal suspend fun home(): FriendsHome = call("friends_home", FriendsHome.serializer()) {}

    internal suspend fun askJoin(userId: String): FriendsResult =
        call("friends_ask_join", FriendsResult.serializer()) { put("p_user_id", userId) }

    internal suspend fun invite(userId: String, partyId: String, answers: String?): FriendsResult =
        call("friends_invite", FriendsResult.serializer()) {
            put("p_user_id", userId)
            put("p_party_id", partyId)
            answers?.let { put("p_answers", it) }
        }

    internal suspend fun inviteDone(id: String, declined: Boolean) {
        call("friends_invite_done", FriendsResult.serializer()) {
            put("p_id", id)
            put("p_declined", declined)
        }
    }

    internal suspend fun profile(userId: String): FriendProfile =
        call("friends_profile", FriendProfile.serializer()) { put("p_user_id", userId) }

    private fun JsonObjectBuilder.putUsers(userIds: List<String>) {
        put("p_user_ids", JsonArray(userIds.map(::JsonPrimitive)))
    }

    private suspend fun <T> call(
        function: String,
        serializer: DeserializationStrategy<T>,
        params: JsonObjectBuilder.() -> Unit,
    ): T {
        val body: JsonObject = buildJsonObject(params)
        val answer = try {
            postgrest.rpc(function, body).data
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // After standby the session may be too old.
            if (!authManager.refreshSessionIfJwtExpired(error)) throw error
            postgrest.rpc(function, body).data
        }
        return FriendsJson.decodeFromString(serializer, answer)
    }
}

private fun JsonObjectBuilder.putMedia(media: FriendMedia) {
    put("p_media", FriendsJson.encodeToJsonElement(FriendMedia.serializer(), media))
}

/** Arguments of friends_activity; without [media] the player has closed. */
internal fun JsonObjectBuilder.putActivity(
    deviceId: String,
    profileId: Int,
    media: FriendMedia?,
    positionMs: Long,
    durationMs: Long,
    paused: Boolean,
) {
    put("p_device_id", deviceId)
    put("p_profile_id", profileId)
    if (media == null) return
    putMedia(media)
    put("p_position_ms", positionMs.coerceAtLeast(0L))
    put("p_duration_ms", durationMs.coerceAtLeast(0L))
    put("p_paused", paused)
}
