package com.xlollx.songport.contract

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.providers.BeatSaberProvider
import com.xlollx.songport.providers.OsuProvider
import com.xlollx.songport.providers.ServiceCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** osu! (API v2, client credentials) as a read-only source; answers written from the documented shapes. */
class OsuContractTest : ContractTest() {
    private val osu = OsuProvider()

    @Before fun fast() { OsuProvider.pace = Pacer(0) }
    @After fun slow() { OsuProvider.pace = Pacer(1000) }

    private fun grant() = json("""{"token_type":"Bearer","expires_in":86400,"access_token":"BEARER1"}""")
    private fun user() = json("""{"id":2,"username":"peppy"}""")
    private fun set(id: Long, artist: String, title: String) = """{"id":$id,"artist":"$artist","title":"$title","artist_unicode":"x","title_unicode":"y","creator":"m"}"""

    private fun signIn() { grant(); user(); runBlocking { osu.login(env, "", "peppy", "12345:SECRET") }; next(); next() }

    @Test fun inGamesCategoryAndLoginKeepsClientAndUser() = runBlocking {
        assertEquals(ServiceCatalog.Category.GAMES, osu.category)
        grant(); user()
        osu.login(env, "", "peppy", " 12345 : SECRET ")
        val g = next()
        assertCall(g, "POST", "osu.ppy.sh", "/oauth/token")
        assertEquals(mapOf("client_id" to "12345", "client_secret" to "SECRET", "grant_type" to "client_credentials", "scope" to "public"), g.form())
        val u = next()
        assertCall(u, "GET", "osu.ppy.sh", "/api/v2/users/@peppy")
        assertEquals("Bearer BEARER1", u.getHeader("Authorization"))
        assertEquals("peppy", osu.accountName(env))
    }

    @Test fun aRefusedApplicationIsSaidPlainly() {
        json("""{"error":"invalid_client"}""", 401)
        try { runBlocking { osu.login(env, "", "peppy", "1:bad") }; fail() } catch (e: ProviderException) { assertEquals("osu_login_invalid", e.message) }
    }

    @Test fun favouritesAreReadByPagesAndCleaned() = runBlocking {
        signIn()
        val first = (1..50).joinToString(",") { set(it.toLong(), "Artist $it", "Song $it") }.replace("Song 1\"", "Song 1 (TV Size)\"")
        json("[$first]")
        json("[${set(51, "A feat. B", "Last [Cut Ver.]")},${set(1, "dup", "dup")}]")
        val ts = osu.tracks(env, OsuProvider.FAVOURITE)
        val r1 = next(); assertCall(r1, "GET", "osu.ppy.sh", "/api/v2/users/2/beatmapsets/favourite")
        assertEquals("50", r1.query("limit")); assertEquals("0", r1.query("offset"))
        assertEquals("50", next().query("offset"))
        assertEquals(51, ts.size)
        assertEquals("Song 1", ts[0].title); assertEquals("osu:1", ts[0].id)
        assertEquals("Last", ts[50].title); assertEquals(listOf("A", "B"), ts[50].artists)
        assertEquals("https://osu.ppy.sh/beatmapsets/7", osu.trackUrl(env, "osu:7"))
    }

    @Test fun mostPlayedTakesTheSetOfEachBeatmapOnce() = runBlocking {
        signIn()
        json("""[{"beatmap_id":1,"count":90,"beatmapset":${set(10, "X", "One")}},{"beatmap_id":2,"count":80,"beatmapset":${set(10, "X", "One")}},{"beatmap_id":3,"count":5,"beatmapset":${set(11, "Y", "Two")}}]""")
        val ts = osu.tracks(env, OsuProvider.MOST_PLAYED)
        assertCall(next(), "GET", "osu.ppy.sh", "/api/v2/users/2/beatmapsets/most_played")
        assertEquals(listOf("One", "Two"), ts.map { it.title })
    }

    @Test fun featuredArtistsFollowTheCursor() = runBlocking {
        signIn()
        json("""{"beatmapsets":[${set(1, "F1", "T1")}],"cursor_string":"CUR","total":2}""")
        json("""{"beatmapsets":[${set(2, "F2", "T2")}],"cursor_string":null,"total":2}""")
        val ts = osu.tracks(env, OsuProvider.FEATURED)
        val a = next(); assertCall(a, "GET", "osu.ppy.sh", "/api/v2/beatmapsets/search"); assertEquals("featured_artists", a.query("c"))
        assertEquals("CUR", next().query("cursor_string"))
        assertEquals(2, ts.size)
        noMoreRequests()
    }
}

/** Beat Saber: ScoreSaber and BeatLeader public APIs, shapes as the live APIs answer. */
class BeatSaberContractTest : ContractTest() {
    private val bs = BeatSaberProvider()

    @Before fun fast() { BeatSaberProvider.pace = Pacer(0) }
    @After fun slow() { BeatSaberProvider.pace = Pacer(400) }

    private fun ssScore(hash: String, name: String, sub: String, author: String) =
        """{"score":{"id":1,"rank":1},"leaderboard":{"id":9,"songHash":"$hash","songName":"$name","songSubName":"$sub","songAuthorName":"$author","levelAuthorName":"mapper"}}"""

    private fun signIn() {
        json("""{"id":"76561198333869741","name":"cerret"}""")
        runBlocking { bs.login(env, "", "https://scoresaber.com/u/76561198333869741", "") }
        next()
    }

    @Test fun playerIdComesFromALinkOrTheNumber() {
        assertEquals("76561198333869741", BeatSaberProvider.playerId("https://scoresaber.com/u/76561198333869741?page=2"))
        assertEquals("76561198333869741", BeatSaberProvider.playerId("https://www.beatleader.xyz/u/76561198333869741/"))
        assertEquals("76561198333869741", BeatSaberProvider.playerId(" 76561198333869741 "))
        assertEquals(null, BeatSaberProvider.playerId("cerret"))
    }

    @Test fun loginNamesThePlayerAndRefusesWhatIsNoId() {
        assertEquals(com.xlollx.songport.providers.ServiceCatalog.Category.GAMES, bs.category)
        signIn()
        assertEquals("cerret", bs.accountName(env))
        try { runBlocking { bs.login(env, "", "cerret", "") }; fail() } catch (e: ProviderException) { assertEquals("beatsaber_id_invalid", e.message) }
    }

    @Test fun scoreSaberTopPlaysGiveOneSongPerMap() = runBlocking {
        signIn()
        json("""{"playerScores":[${ssScore("AA", "SLIME INCIDENT", "", "Camellia")},${ssScore("AA", "SLIME INCIDENT", "", "Camellia")},
            ${ssScore("BB", "Song", "(feat. Singer)", "Band")},${ssScore("CC", "Custom", "", "")}],"metadata":{"total":4,"page":1,"itemsPerPage":50}}""")
        val ts = bs.tracks(env, BeatSaberProvider.SS_TOP)
        val r = next(); assertCall(r, "GET", "scoresaber.com", "/api/player/76561198333869741/scores")
        assertEquals("top", r.query("sort"))
        assertEquals(listOf("SLIME INCIDENT", "Song (feat. Singer)", "Custom"), ts.map { it.title })
        assertEquals(listOf("Camellia"), ts[0].artists); assertTrue(ts[2].artists.isEmpty())
        noMoreRequests()
    }

    @Test fun beatLeaderRecentPlaysPageUntilTheTotal() = runBlocking {
        signIn()
        fun item(h: String, n: String) = """{"leaderboard":{"song":{"hash":"$h","name":"$n","subName":"","author":"Au $n","mapper":"m"}}}"""
        json("""{"metadata":{"itemsPerPage":50,"page":1,"total":51},"data":[${(1..50).joinToString(",") { item("h$it", "S$it") }}]}""")
        json("""{"metadata":{"itemsPerPage":50,"page":2,"total":51},"data":[${item("h51", "Last (TV Size)")}]}""")
        val ts = bs.tracks(env, BeatSaberProvider.BL_RECENT)
        val r = next(); assertCall(r, "GET", "api.beatleader.xyz", "/player/76561198333869741/scores"); assertEquals("date", r.query("sortBy"))
        assertEquals("2", next().query("page"))
        assertEquals(51, ts.size); assertEquals("Last", ts[50].title)
        noMoreRequests()
    }
}
