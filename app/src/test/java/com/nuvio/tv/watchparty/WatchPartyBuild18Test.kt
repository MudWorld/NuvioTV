package com.nuvio.tv.watchparty

import com.nuvio.tv.core.party.RemoteCommandParser
import com.nuvio.tv.core.party.isPartyPin
import com.nuvio.tv.core.party.isValidPartyCode
import com.nuvio.tv.core.party.normalizePartyCode
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPartyBuild18Test {

    // item 2: per-title DE/EN
    @Test
    fun titleOverrides_resolveEpisodeAndCacheKeys() {
        val map = mapOf("tt123" to SourceLanguageMode.ENGLISH_ONLY, "tmdb:99" to SourceLanguageMode.GERMAN_ONLY)
        assertEquals(SourceLanguageMode.ENGLISH_ONLY, TitleLanguageOverrides.resolve(map, "tt123"))
        assertEquals(SourceLanguageMode.ENGLISH_ONLY, TitleLanguageOverrides.resolve(map, "tt123:2:5"))
        assertEquals(SourceLanguageMode.ENGLISH_ONLY, TitleLanguageOverrides.resolve(map, "series|tt123:1:1"))
        assertEquals(SourceLanguageMode.GERMAN_ONLY, TitleLanguageOverrides.resolve(map, "tmdb:99:1:4"))
        assertNull(TitleLanguageOverrides.resolve(map, "tt999"))
        assertNull(TitleLanguageOverrides.resolve(map, "tmdb:12"))
        assertNull(TitleLanguageOverrides.resolve(map, null))
    }

    @Test
    fun titleOverrides_cycleAndPersist() {
        assertEquals(SourceLanguageMode.GERMAN_ONLY, TitleLanguageOverrides.next(null))
        assertEquals(SourceLanguageMode.ENGLISH_ONLY, TitleLanguageOverrides.next(SourceLanguageMode.GERMAN_ONLY))
        assertEquals(SourceLanguageMode.BOTH, TitleLanguageOverrides.next(SourceLanguageMode.ENGLISH_ONLY))
        assertNull(TitleLanguageOverrides.next(SourceLanguageMode.BOTH))
        val map = mapOf("tt1" to SourceLanguageMode.BOTH, "tmdb:5" to SourceLanguageMode.ENGLISH_ONLY)
        assertEquals(map, TitleLanguageOverrides.decode(TitleLanguageOverrides.encode(map)))
        assertTrue(TitleLanguageOverrides.decode("garbage\nx\tzz").isEmpty())
    }

    // item 5
    @Test
    fun subtitlesFollowSourceLanguage() {
        assertEquals("en" to "de", SubtitleFollowRules.resolve(SourceLanguageMode.ENGLISH_ONLY, "de", null))
        assertEquals("de" to "en", SubtitleFollowRules.resolve(SourceLanguageMode.GERMAN_ONLY, "en", null))
        assertEquals("fr" to "it", SubtitleFollowRules.resolve(SourceLanguageMode.BOTH, "fr", "it"))
        assertEquals("none" to null, SubtitleFollowRules.resolve(SourceLanguageMode.ENGLISH_ONLY, "none", null))
    }

    // item 7
    @Test
    fun fillerKinds() {
        assertEquals(FillerKind.FILLER, FillerKind.parse("filler"))
        assertEquals(FillerKind.RECAP, FillerKind.parse("Recap"))
        assertEquals(FillerKind.CANON, FillerKind.parse("canon"))
        assertNull(FillerKind.parse("?"))
        assertTrue(AnimeFillerRules.shouldSkip(FillerKind.FILLER))
        assertFalse(AnimeFillerRules.shouldSkip(FillerKind.RECAP))
        assertFalse(AnimeFillerRules.shouldSkip(null))
    }

    // item 9
    @Test
    fun newEpisodesBannerText() {
        assertNull(NewEpisodesBannerText.build(emptyList()))
        assertEquals("1 neue Folge: Conan", NewEpisodesBannerText.build(listOf("Conan", "Conan")))
        assertEquals(
            "5 neue Folgen: A, B, C und 2 weitere",
            NewEpisodesBannerText.build(listOf("A", "B", "C", "D", "E"))
        )
        assertEquals("2 new episodes: A, B", NewEpisodesBannerText.build(listOf("A", "B"), german = false))
    }

    // item 14
    @Test
    fun randomTitlePicker_prefersUnwatched() {
        val items = (1..10).toList()
        val watched = setOf(1, 2, 3, 4, 5, 6, 7, 8)
        val picks = RandomTitlePicker.pick(items, { it in watched }, random = Random(42))
        assertEquals(4, picks.size)
        assertEquals(setOf(9, 10), picks.take(2).toSet())
        assertEquals(picks.size, picks.distinct().size)
        val again = RandomTitlePicker.pick(items, { false }, exclude = picks.toSet(), random = Random(1))
        assertTrue(again.none { it in picks })
        assertTrue(RandomTitlePicker.pick(emptyList<Int>(), { false }).isEmpty())
    }

    // item 15
    @Test
    fun partyPin() {
        assertEquals("0142", normalizePartyCode("01 42"))
        assertTrue(isPartyPin("0142"))
        assertTrue(isValidPartyCode("0142"))
        assertFalse(isValidPartyCode("014"))
        assertEquals("ABC234", normalizePartyCode("abc-234"))
        assertTrue(isValidPartyCode("ABC 234"))
        // six digits are a normal code (alphabet has no 0/1)
        assertEquals("234567", normalizePartyCode("234567"))
        assertFalse(isPartyPin("234567"))
    }

    // item 21
    @Test
    fun remoteCommands() {
        fun obj(s: String) = Json.parseToJsonElement(s).jsonObject
        val seek = RemoteCommandParser.parse(obj("""{"to":"tv1","action":"seek_by","value":-10}"""), "tv1")!!
        assertEquals("seek_by", seek.action)
        assertEquals(-10.0, seek.value!!, 0.0)
        assertNull(RemoteCommandParser.parse(obj("""{"to":"pc","action":"play_pause"}"""), "tv1"))
        assertNull(RemoteCommandParser.parse(obj("""{"to":"tv1","action":"format_disk"}"""), "tv1"))
        assertNull(RemoteCommandParser.parse(obj("""{"to":"tv1","action":"open"}"""), "tv1"))
        val open = RemoteCommandParser.parse(
            obj("""{"to":"tv1","action":"open","media":{"type":"series","id":"tt1","season":2,"episode":3}}"""),
            "tv1"
        )!!
        assertEquals("tt1:2:3", RemoteCommandParser.videoId(open))
        val movie = RemoteCommandParser.parse(
            obj("""{"to":"tv1","action":"open","media":{"type":"movie","id":"tt9"}}"""),
            "tv1"
        )!!
        assertEquals("tt9", RemoteCommandParser.videoId(movie))
    }
}
