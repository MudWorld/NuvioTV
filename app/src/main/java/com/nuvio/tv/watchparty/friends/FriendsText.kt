package com.nuvio.tv.watchparty.friends

import com.nuvio.tv.watchparty.WatchPartyLanguagePrefs
import com.nuvio.tv.watchparty.Wp
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

internal enum class FriendDay { Today, Yesterday, Earlier }

/** Date, time and title texts of the friends list (unit tested). */
internal object FriendsText {
    private fun isGerman() = WatchPartyLanguagePrefs.effectiveTmdbLanguage() != "en"

    private fun at(ms: Long, zone: ZoneId): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(zone)

    /** By the calendar, not by hours: 23:50 is "yesterday" ten minutes later. */
    fun dayOf(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): FriendDay {
        val day = at(atMs, zone).toLocalDate()
        val today = at(nowMs, zone).toLocalDate()
        return when {
            !day.isBefore(today) -> FriendDay.Today
            day == today.minusDays(1) -> FriendDay.Yesterday
            else -> FriendDay.Earlier
        }
    }

    fun clock(atMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        at(atMs, zone).let { String.format(Locale.ROOT, "%02d:%02d", it.hour, it.minute) }

    /** Day and month, with the year only when it is not the current one. */
    fun shortDate(atMs: Long, nowMs: Long, german: Boolean = isGerman(), zone: ZoneId = ZoneId.systemDefault()): String {
        val date = at(atMs, zone)
        val day = String.format(Locale.ROOT, "%02d", date.dayOfMonth)
        val month = String.format(Locale.ROOT, "%02d", date.monthValue)
        val sameYear = date.year == at(nowMs, zone).year
        return when {
            german -> "$day.$month." + if (sameYear) "" else date.year.toString()
            sameYear -> "$month/$day"
            else -> "$month/$day/${date.year}"
        }
    }

    /** "Zuletzt heute um 18:30", "Zuletzt gestern um 21:04", "Zuletzt am 12.12. um 20:15". */
    fun lastSeen(atMs: Long, nowMs: Long, german: Boolean = isGerman(), zone: ZoneId = ZoneId.systemDefault()): String {
        val clock = clock(atMs, zone)
        return when (dayOf(atMs, nowMs, zone)) {
            FriendDay.Today -> if (german) "Zuletzt heute um $clock" else "Last seen today at $clock"
            FriendDay.Yesterday -> if (german) "Zuletzt gestern um $clock" else "Last seen yesterday at $clock"
            FriendDay.Earlier -> shortDate(atMs, nowMs, german, zone).let {
                if (german) "Zuletzt am $it um $clock" else "Last seen $it at $clock"
            }
        }
    }

    /** "Heute um 18:30", "Gestern um 18:30" or "12.12. um 18:30". */
    fun moment(atMs: Long, nowMs: Long, german: Boolean = isGerman(), zone: ZoneId = ZoneId.systemDefault()): String {
        val clock = clock(atMs, zone)
        return when (dayOf(atMs, nowMs, zone)) {
            FriendDay.Today -> if (german) "Heute um $clock" else "Today at $clock"
            FriendDay.Yesterday -> if (german) "Gestern um $clock" else "Yesterday at $clock"
            FriendDay.Earlier -> shortDate(atMs, nowMs, german, zone).let { if (german) "$it um $clock" else "$it at $clock" }
        }
    }

    /** "Conan · S1 F2", or only the title. */
    fun label(media: FriendMedia, german: Boolean = isGerman()): String {
        val season = media.season
        val episode = media.episode
        if (season == null || episode == null) return media.title
        return "${media.title} · S$season ${if (german) "F" else "E"}$episode"
    }

    fun status(friend: Friend, nowMs: Long, german: Boolean = isGerman(), zone: ZoneId = ZoneId.systemDefault()): String {
        val activity = friend.activity
        if (activity != null) {
            val title = label(activity.media, german)
            return if (!activity.paused) title else if (german) "$title (pausiert)" else "$title (paused)"
        }
        if (friend.isOnline) return "Online"
        return friend.lastSeenMs?.let { lastSeen(it, nowMs, german, zone) } ?: "Offline"
    }

    fun lastWatched(last: FriendLastWatched, german: Boolean = isGerman()): String =
        label(last.media, german).let { if (german) "Zuletzt geguckt: $it" else "Last watched: $it" }

    fun duration(minutes: Int, german: Boolean = isGerman()): String = when {
        minutes < 60 -> if (german) "$minutes Min." else "$minutes min"
        german -> "${minutes / 60} Std. ${minutes % 60} Min."
        else -> "${minutes / 60} h ${minutes % 60} min"
    }

    fun from(names: List<String>): String = names.joinToString(", ").let { Wp.t("Von $it", "From $it") }

    fun quickReplies(): List<String> = listOf(
        Wp.t("Ja, gerne", "Yes, gladly"),
        Wp.t("Gleich", "In a moment"),
        Wp.t("Heute nicht", "Not today"),
        Wp.t("Was guckst du?", "What are you watching?"),
    )

    fun error(error: FriendsError): String = when (error) {
        FriendsError.NotFound -> Wp.t("Diesen Benutzernamen gibt es nicht", "This username does not exist")
        FriendsError.Self -> Wp.t("Das bist du selbst", "That is you")
        FriendsError.AlreadyFriends -> Wp.t("Ihr seid schon Freunde", "You are already friends")
        FriendsError.TooMany -> Wp.t("Die Liste ist voll", "The list is full")
        FriendsError.RateLimited -> Wp.t("Zu viele Versuche. Bitte kurz warten.", "Too many tries. Please wait a moment.")
        FriendsError.NotFriends -> Wp.t("Ihr seid nicht mehr befreundet", "You are no longer friends")
        FriendsError.NotWatching -> Wp.t("Dort läuft gerade nichts mehr", "Nothing is playing there anymore")
        FriendsError.CannotAnswer -> Wp.t("Auf diesem Gerät geht Mitgucken noch nicht", "Watching along does not work on this device yet")
        FriendsError.NotMember -> Wp.t("Es läuft keine Watch Party", "There is no watch party")
        FriendsError.Network -> Wp.t("Keine Verbindung zum Server", "No connection to the server")
    }
}
