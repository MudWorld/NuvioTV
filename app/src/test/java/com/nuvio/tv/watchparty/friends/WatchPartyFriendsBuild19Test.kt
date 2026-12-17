package com.nuvio.tv.watchparty.friends

import com.nuvio.tv.ui.screens.home.WatchPartyFriendsAddonId
import com.nuvio.tv.ui.screens.home.buildWatchPartyFriendsRows
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPartyFriendsBuild19Test {

    @Test
    fun activityProgress_advancesWhenPlayingAndCapsAtFiveMinutes() {
        val running = FriendActivity(
            media = FriendMedia(type = "movie", metaId = "tt1", title = "Inception"),
            positionMs = 60_000L,
            durationMs = 1_000_000L,
            paused = false,
            at = 1_000_000L,
        )
        assertEquals(0.12f, running.progress(1_060_000L)!!, 0.001f)
        // Capped at +5 min (300_000ms) -> 360_000 / 1_000_000 = 0.36
        assertEquals(0.36f, running.progress(2_000_000L)!!, 0.001f)

        val paused = running.copy(paused = true)
        assertEquals(0.06f, paused.progress(1_200_000L)!!, 0.001f)

        val unknownDuration = running.copy(durationMs = 0L)
        assertNull(unknownDuration.progress(1_050_000L))
    }

    @Test
    fun friendJson_decodesLastWatchedAndLastSeen() {
        val raw = """
            {
              "user_id": "u1",
              "username": "alice",
              "name": "Alice",
              "status": "offline",
              "last_seen_ms": 1734400000000,
              "last_watched": {
                "media": {
                  "type": "series",
                  "meta_id": "tt0944947",
                  "meta_type": "series",
                  "title": "Conan",
                  "season": 1,
                  "episode": 2
                },
                "at": 1734399000000
              },
              "can_ask": true,
              "unread": 3
            }
        """.trimIndent()
        val friend = FriendsJson.decodeFromString(Friend.serializer(), raw)
        assertEquals(FriendStatus.Offline, friend.status)
        assertEquals(1734400000000L, friend.lastSeenMs)
        val lastWatched = requireNotNull(friend.lastWatched)
        assertEquals("Conan", lastWatched.media.title)
        assertEquals(1, lastWatched.media.season)
        assertEquals(2, lastWatched.media.episode)
        assertEquals(3, friend.unread)
        assertTrue(friend.canAsk)
    }

    @Test
    fun sortedFriends_ordersWatchingOnlineThenOfflineMostRecentFirst() {
        val offlineOld = Friend(userId = "1", name = "Zed", status = FriendStatus.Offline, lastSeenMs = 100L)
        val offlineNew = Friend(userId = "2", name = "Bea", status = FriendStatus.Offline, lastSeenMs = 500L)
        val online = Friend(userId = "3", name = "Mia", status = FriendStatus.Online)
        val watching = Friend(userId = "4", name = "Tom", status = FriendStatus.Watching)

        val sorted = sortedFriends(listOf(offlineOld, online, offlineNew, watching))
        assertEquals(listOf("4", "3", "2", "1"), sorted.map { it.userId })
    }

    @Test
    fun mergeMessages_replacesPendingByClientIdAndKeepsOrder() {
        val pending = FriendMessage(
            id = 0L,
            sender = "me",
            target = "u1",
            body = "Hi!",
            clientId = "c1",
            sentAt = 200L,
            mine = true,
            pending = true,
        )
        val older = FriendMessage(id = 10L, sender = "u1", target = "me", body = "Hey", sentAt = 100L)
        val confirmed = FriendMessage(
            id = 11L,
            sender = "me",
            target = "u1",
            body = "Hi!",
            clientId = "c1",
            sentAt = 205L,
            mine = true,
            pending = false,
        )
        val merged = mergeMessages(listOf(older, pending), listOf(confirmed))
        assertEquals(listOf(10L, 11L), merged.map { it.id })
        assertFalse(merged.last().pending)
    }

    @Test
    fun uiStateBadge_sumsUnreadIncomingAndInvites() {
        val state = FriendsUiState(
            friends = listOf(
                Friend(userId = "1", unread = 2),
                Friend(userId = "2", unread = 1),
            ),
            incoming = listOf(FriendPerson(userId = "3")),
            invites = listOf(FriendInvite(id = "inv1")),
        )
        assertEquals(5, state.badge)
    }

    @Test
    fun prefs_encodeDecodeAndQuietWhileWatching() {
        assertFalse(FriendsPreferences().enabledOnTv)
        assertFalse(FriendsPrefs.decode("{}").enabledOnTv)
        FriendNoticeKind.entries.forEach { kind ->
            assertFalse(FriendsPreferences().allows(kind, "u1", watching = false))
            assertFalse(FriendsPreferences().allows(kind, "u1", watching = true))
        }

        val prefs = FriendsPreferences(
            enabledOnTv = true,
            notifyMessages = true,
            notifyOnline = false,
            notifyWatching = true,
            notifyInvites = true,
            notifyRecommendations = true,
            quietWhileWatching = true,
            mutedFriends = setOf("muted1"),
        )
        assertEquals(prefs, FriendsPrefs.decode(FriendsPrefs.encode(prefs)))
        assertTrue(FriendsPrefs.decode("not-json").notifyMessages)

        // Muted friend blocked even for asks/invites, Info always allowed
        assertFalse(prefs.allows(FriendNoticeKind.Invite, "muted1", watching = false))
        assertTrue(prefs.allows(FriendNoticeKind.Info, "muted1", watching = true))

        // Disabled online notice blocked
        assertFalse(prefs.allows(FriendNoticeKind.Online, "u1", watching = false))

        // While watching with quietWhileWatching=true: messages/watching suppressed, asks/invites allowed
        assertFalse(prefs.allows(FriendNoticeKind.Message, "u1", watching = true))
        assertFalse(prefs.allows(FriendNoticeKind.Watching, "u1", watching = true))
        assertTrue(prefs.allows(FriendNoticeKind.Invite, "u1", watching = true))
        assertTrue(prefs.allows(FriendNoticeKind.Ask, "u1", watching = true))
    }

    @Test
    fun noticeGateAndActivityGate_respectCooldownsAndSeeks() {
        val noticeGate = FriendNoticeGate()
        val offline = Friend(userId = "u1", status = FriendStatus.Offline)
        val online = Friend(userId = "u1", status = FriendStatus.Online)
        assertEquals(FriendNoticeKind.Online, noticeGate.pass(offline, online, 1_000L))
        // Repeated online within 10min suppressed
        assertNull(noticeGate.pass(offline, online, 60_000L))
        // Watching a title triggers immediately
        val watching = Friend(
            userId = "u1",
            status = FriendStatus.Watching,
            activity = FriendActivity(media = FriendMedia(metaId = "tt1", title = "Matrix")),
        )
        assertEquals(FriendNoticeKind.Watching, noticeGate.pass(online, watching, 61_000L))

        val activityGate = FriendActivityGate()
        assertTrue(activityGate.shouldSend("movie|tt1", paused = false, positionMs = 0L, nowMs = 0L))
        assertTrue(activityGate.isActive)
        // Normal playback after 10s does not resend
        assertFalse(activityGate.shouldSend("movie|tt1", paused = false, positionMs = 10_000L, nowMs = 10_000L))
        // Jump > 15s after >= 5s triggers immediate resend
        assertTrue(activityGate.shouldSend("movie|tt1", paused = false, positionMs = 90_000L, nowMs = 12_000L))
        // Keepalive after 40s triggers resend
        assertTrue(activityGate.shouldSend("movie|tt1", paused = false, positionMs = 130_000L, nowMs = 52_000L))
        // Pause state change sends immediately
        assertTrue(activityGate.shouldSend("movie|tt1", paused = true, positionMs = 130_500L, nowMs = 52_500L))
        activityGate.stop()
        assertFalse(activityGate.isActive)
    }

    @Test
    fun friendsText_formatsDatesLabelsAndStatuses() {
        val zone = ZoneOffset.UTC
        val lateDec16 = ZonedDateTime.of(2026, 12, 16, 23, 50, 0, 0, zone).toInstant().toEpochMilli()
        val earlyDec17 = ZonedDateTime.of(2026, 12, 17, 0, 10, 0, 0, zone).toInstant().toEpochMilli()
        val dec12 = ZonedDateTime.of(2026, 12, 12, 20, 15, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(FriendDay.Yesterday, FriendsText.dayOf(lateDec16, earlyDec17, zone))
        assertEquals("Zuletzt gestern um 23:50", FriendsText.lastSeen(lateDec16, earlyDec17, german = true, zone = zone))
        assertEquals("Zuletzt am 12.12. um 20:15", FriendsText.lastSeen(dec12, earlyDec17, german = true, zone = zone))
        assertEquals("Heute um 00:10", FriendsText.moment(earlyDec17, earlyDec17, german = true, zone = zone))

        val ep = FriendMedia(type = "series", metaId = "tt1", title = "Conan", season = 1, episode = 2)
        assertEquals("Conan · S1 F2", FriendsText.label(ep, german = true))
        assertEquals("Conan · S1 E2", FriendsText.label(ep, german = false))
        assertEquals("Zuletzt geguckt: Conan · S1 F2", FriendsText.lastWatched(FriendLastWatched(ep, dec12), german = true))
        assertEquals("1 Std. 35 Min.", FriendsText.duration(95, german = true))
        assertEquals("1 h 35 min", FriendsText.duration(95, german = false))

        val pausedFriend = Friend(
            userId = "u1",
            status = FriendStatus.Watching,
            activity = FriendActivity(media = ep, paused = true),
        )
        assertEquals("Conan · S1 F2 (pausiert)", FriendsText.status(pausedFriend, earlyDec17, german = true, zone = zone))
    }

    @Test
    fun putActivity_serializesMediaOrStopPayload() {
        val media = FriendMedia(type = "movie", metaId = "tt123", metaType = "movie", title = "Dune")
        val active = buildJsonObject {
            putActivity(deviceId = "dev1", profileId = 1, media = media, positionMs = 42_000L, durationMs = 120_000L, paused = false)
        }
        assertEquals("dev1", active["p_device_id"]?.jsonPrimitive?.content)
        assertEquals(1, active["p_profile_id"]?.jsonPrimitive?.longOrNull?.toInt())
        assertEquals("tt123", active["p_media"]?.jsonObject?.get("meta_id")?.jsonPrimitive?.content)
        assertEquals(42_000L, active["p_position_ms"]?.jsonPrimitive?.longOrNull)
        assertEquals(120_000L, active["p_duration_ms"]?.jsonPrimitive?.longOrNull)
        assertEquals(false, active["p_paused"]?.jsonPrimitive?.booleanOrNull)

        val stopped = buildJsonObject {
            putActivity(deviceId = "dev1", profileId = 1, media = null, positionMs = 0L, durationMs = 0L, paused = true)
        }
        assertEquals("dev1", stopped["p_device_id"]?.jsonPrimitive?.content)
        assertNull(stopped["p_media"])
        assertNull(stopped["p_position_ms"])
    }

    @Test
    fun homeRows_includeRecommendedAndWatchlistsOnlyWhenNonEmpty() {
        assertTrue(buildWatchPartyFriendsRows(FriendsHome()).isEmpty())

        val home = FriendsHome(
            recommended = listOf(FriendsHomeItem(media = FriendMedia(metaId = "tt1", title = "Film A"))),
            watchlists = listOf(FriendsHomeItem(media = FriendMedia(metaId = "tt2", metaType = "series", title = "Serie B"))),
        )
        val rows = buildWatchPartyFriendsRows(home)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.addonId == WatchPartyFriendsAddonId })
        assertEquals(listOf("friends_recommended", "friends_watchlists"), rows.map { it.catalogId })
        assertEquals("tt1", rows[0].items.first().id)
        assertEquals("tt2", rows[1].items.first().id)
    }
}
