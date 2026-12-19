package com.nuvio.tv.watchparty

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.repository.parseArmResolvedIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchPartySkipBuild22Test {

    @Test
    fun buildConfig_introDbDefaultsToPublicApiAndBuild22() {
        assertEquals("https://api.introdb.app", BuildConfig.INTRODB_API_URL)
        assertTrue(BuildConfig.WATCHPARTY_BUILD >= 22)
    }

    @Test
    fun parseArmResolvedIds_conanMultiEntryPrefersMainTvEntry() {
        val conanJson = """
            [
              {
                "anidb": 5444,
                "anilist": 2597,
                "imdb": "tt0131179",
                "kitsu": 2361,
                "myanimelist": 2597,
                "media": "OVA",
                "simkl": 40963,
                "themoviedb": 30983,
                "themoviedb-season": 0,
                "thetvdb": 72454,
                "thetvdb-season": 0
              },
              {
                "anidb": 266,
                "anilist": 235,
                "imdb": "tt0131179",
                "kitsu": 210,
                "myanimelist": 235,
                "media": "TV",
                "simkl": 41422,
                "themoviedb": 30983,
                "themoviedb-season": null,
                "thetvdb": 72454,
                "thetvdb-season": null
              },
              {
                "anidb": 7496,
                "anilist": 12185,
                "imdb": "tt0131179",
                "kitsu": 6684,
                "myanimelist": 12185,
                "media": "TV",
                "simkl": 41201,
                "themoviedb": 30983,
                "themoviedb-season": 0,
                "thetvdb": 72454,
                "thetvdb-season": 0
              }
            ]
        """.trimIndent()

        val resolved = parseArmResolvedIds(conanJson, imdbId = "tt0131179", season = 1)
        assertNotNull(resolved)
        assertEquals("235", resolved!!.mal)
        assertEquals("235", resolved.anilist)
        assertEquals("210", resolved.kitsu)
        assertEquals("tt0131179", resolved.imdb)
        assertEquals(41422L, resolved.simklId)
    }

    @Test
    fun parseArmResolvedIds_selectsMatchingSeasonAndFallsBackToSeasonOne() {
        val multiSeasonJson = """
            [
              {
                "anilist": 16498,
                "imdb": "tt2560140",
                "kitsu": 7442,
                "myanimelist": 16498,
                "media": "TV",
                "simkl": 39687,
                "themoviedb-season": 1,
                "thetvdb-season": 1
              },
              {
                "anilist": 18397,
                "imdb": "tt2560140",
                "kitsu": 7694,
                "myanimelist": 18397,
                "media": "OVA",
                "simkl": 38688,
                "themoviedb-season": 0,
                "thetvdb-season": 0
              },
              {
                "anilist": 20958,
                "imdb": "tt2560140",
                "kitsu": 8671,
                "myanimelist": 25777,
                "media": "TV",
                "simkl": 439744,
                "themoviedb-season": 2,
                "thetvdb-season": 2
              }
            ]
        """.trimIndent()

        val season2 = parseArmResolvedIds(multiSeasonJson, imdbId = null, season = 2)
        assertNotNull(season2)
        assertEquals("25777", season2!!.mal)
        assertEquals("20958", season2.anilist)
        assertEquals("8671", season2.kitsu)
        assertEquals("tt2560140", season2.imdb)
        assertEquals(2, season2.tvdbSeason)

        val unknownSeason = parseArmResolvedIds(multiSeasonJson, imdbId = "tt2560140", season = 99)
        assertNotNull(unknownSeason)
        assertEquals("16498", unknownSeason!!.mal)
        assertEquals("16498", unknownSeason.anilist)
    }

    @Test
    fun parseArmResolvedIds_handlesNonTvFallbackAndEmptyResponses() {
        val movieOnlyJson = """
            [
              {
                "anilist": 9785,
                "imdb": null,
                "kitsu": 5866,
                "myanimelist": 9785,
                "media": "MOVIE",
                "simkl": 41285
              }
            ]
        """.trimIndent()

        val movie = parseArmResolvedIds(movieOnlyJson, imdbId = "tt1234567", season = null)
        assertNotNull(movie)
        assertEquals("9785", movie!!.mal)
        assertEquals("9785", movie.anilist)
        assertEquals("5866", movie.kitsu)
        assertEquals("tt1234567", movie.imdb)

        assertNull(parseArmResolvedIds("[]", imdbId = "tt0903747", season = 1))
        assertNull(parseArmResolvedIds("""{"statusCode":404}""", imdbId = "tt0903747", season = 1))
        assertNull(parseArmResolvedIds("not-json", imdbId = "tt0903747", season = 1))
    }
}
