package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPartyPlayerBuild18Test {

    private fun stream(url: String?, name: String = "s") = Stream(
        name = name, title = null, description = null, url = url, ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "a", addonLogo = null
    )

    private fun ep(n: Int, season: Int? = 1) = Video(
        id = "tt1:${season ?: 0}:$n", title = "E$n", released = null, thumbnail = null,
        season = season, episode = n, overview = null
    )

    // item 13
    @Test
    fun scrub_firstTapAndHoldStages() {
        assertEquals(10_000L, PlayerScrubRates.stepMsForHold(0L, 45 * 60_000L))
        assertEquals(15_000L, PlayerScrubRates.stepMsForHold(700L, 45 * 60_000L))
        assertEquals(60_000L, PlayerScrubRates.stepMsForHold(3_500L, 45 * 60_000L))
        // two-hour film scrubs faster than a 22-minute episode
        assertTrue(PlayerScrubRates.stepMsForHold(5_500L, 120 * 60_000L) > PlayerScrubRates.stepMsForHold(5_500L, 22 * 60_000L))
        // never more than 1/12 of the title
        assertTrue(PlayerScrubRates.stepMsForHold(20_000L, 22 * 60_000L) <= 22 * 60_000L / 12)
        assertEquals(-10_000L, PlayerScrubRates.deltaMsForHold(0L, 0L, forward = false))
        // steps grow monotonically with hold time
        val steps = listOf(0L, 700L, 1_600L, 3_100L, 5_100L, 9_000L).map { PlayerScrubRates.stepMsForHold(it, 60 * 60_000L) }
        assertEquals(steps.sorted(), steps)
    }

    // item 3
    @Test
    fun silentFallback_picksNextUntried() {
        val list = listOf(stream("https://a/1"), stream("magnet:?xt=abc"), stream("https://b/2"), stream("https://c/3"))
        assertEquals("https://b/2", SilentFallbackPolicy.pickNext(list, setOf("https://a/1"), "https://a/1")?.url)
        assertEquals("https://c/3", SilentFallbackPolicy.pickNext(list, setOf("https://a/1", "https://b/2"), "https://b/2")?.url)
        assertNull(SilentFallbackPolicy.pickNext(list, setOf("https://a/1", "https://b/2", "https://c/3"), null))
        assertTrue(SilentFallbackPolicy.isTorrentLike("http://127.0.0.1:8090/stream"))
    }

    // item 7
    @Test
    fun nextEpisode_skipsFiller() {
        val videos = (1..6).map { ep(it) }
        val filler = setOf("tt1:1:2", "tt1:1:3")
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, 1, 1) { it.id in filler }
        assertEquals(4, next?.episode)
        // all remaining filler → plain next episode
        val allFiller = PlayerNextEpisodeRules.resolveNextEpisode(videos, 1, 4) { true }
        assertEquals(5, allFiller?.episode)
        assertEquals(2, PlayerNextEpisodeRules.resolveNextEpisode(videos, 1, 1) { false }?.episode)
    }

    // item 10
    @Test
    fun sleepTimerLabels() {
        assertEquals("Ende der Folge", SleepTimerRules.label(SleepTimerRules.END_OF_EPISODE))
        assertEquals("30 Min.", SleepTimerRules.label(30))
        assertEquals("noch 2 Min.", SleepTimerRules.remainingLabel(100_000L + 90_000L, 100_000L))
        assertNull(SleepTimerRules.remainingLabel(null, 0L))
    }
}
