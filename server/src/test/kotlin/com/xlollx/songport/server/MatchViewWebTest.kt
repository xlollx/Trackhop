package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** "See matches" of a sync on the server: a read-only table of the source song, its match and how, from the caches and the last report. */
class MatchViewWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var web: Web
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        web = Web(env, Runner(env), Auth(env), "sekret", "test")
        server = web.start(0)
        base = "http://127.0.0.1:${server.address.port}"
        val job = SyncJob("j", "Road Trip", PlaylistRef("spotify", "p", "Road Trip"), PlaylistRef("deezer", "d", "Road Trip"), lastReportId = "r")
        val lost = Track(id = "s1", title = "Paper Lanterns", artists = listOf("The Velvet Orchard"))
        val loose = Track(id = "s2", title = "Low Tide (Live at Kelso Hall)", artists = listOf("Marlow & Finch"))
        val same = Track(id = "s3", title = "Sodium Lights", artists = listOf("North Pier Club"))
        env.store.update { d ->
            d.copy(
                jobs = listOf(job),
                reports = listOf(SyncReport(
                    id = "r", jobId = "j", jobName = "Road Trip", startedEpoch = 1, durationMs = 1, unmatchedTracks = listOf(lost),
                    reviewTracks = listOf(MatchReview(loose, Track(id = "d2", title = "Low Tide", artists = listOf("Marlow & Finch")), 0.8)),
                    addedTracks = listOf(Track(id = "d3", title = "Sodium Lights", artists = listOf("North Pier Club"))),
                    suggestions = emptyMap(),
                ).let { it.copy(reviewTracks = it.reviewTracks + MatchReview(same, Track(id = "d3", title = "Sodium Lights", artists = listOf("North Pier Club")), 0.95)) }),
                matchCache = mapOf("spotify:s2>deezer" to "d2", "spotify:s3>deezer" to "d3", "spotify:s9>other" to "x"),
            )
        }
    }

    @After fun stop() = server.stop(0)

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    /** The run's review and To fix say why a match is to check in the app's words. */
    @Test fun aMatchToCheckSaysWhy() {
        val why = "not the version you have: Live at Kelso Hall"
        assertTrue(get("/syncs/j/review/r").body().let { it.contains(why) && it.contains("Low Tide") })
        assertTrue(get("/tofix").body().contains(why))
    }

    /** Many matches that may be another version are one line, kept with one button; one alone can be told apart. */
    @Test fun manyThatMayBeAnotherVersionAreOneLine() {
        fun t(id: String, title: String) = Track(id = id, title = title, artists = listOf("Marrowbrook"), album = "Thin Weather", durationMs = 200_000)
        val rows = listOf("Antidote", "Lantern", "Undertow", "Brine", "Paper Tide").map { MatchReview(t("a$it", it), t("b$it", "$it (Revisited)"), 0.69) }
        env.store.update { d ->
            d.copy(jobs = d.jobs + SyncJob("m", "Many", PlaylistRef("spotify", "m", "m"), PlaylistRef("deezer", "m", "m"), lastReportId = "m-r") +
                    SyncJob("x", "Exact one", PlaylistRef("spotify", "x", "x"), PlaylistRef("deezer", "x", "x"), mirrorRemovals = true),
                reports = d.reports + SyncReport(id = "m-r", jobId = "m", jobName = "Many", startedEpoch = 2, durationMs = 1, reviewTracks = rows),
                matchCache = d.matchCache + rows.associate { "spotify:${it.source.id}>deezer" to it.chosen.id })
        }
        // To fix gathers every sync's, the live take of the other one included.
        for ((n, page) in listOf(5 to get("/syncs/m/review/m-r").body(), 6 to get("/tofix").body())) {
            assertTrue(page, page.contains("Maybe another version: $n") && page.contains("Keep them all") && page.contains("Two different songs"))
        }
        // This sync only adds; another one between the two services makes an exact copy, and is named before the answer.
        assertTrue(get("/syncs/m/review/m-r").body().contains("may then leave the playlist of Exact one"))
        assertTrue(get("/tofix").body().contains("may then leave the playlist of Exact one"))
        fun post(path: String, form: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString()).statusCode()
        assertEquals(303, post("/syncs/m/review/m-r/two", "track=aBrine"))
        assertEquals("the exact copies are said in the answer too", " Exact copies keep only what their source has: the next run of these may take one of the two off: Exact one.",
            web.exactCopiesLine(listOf(env.store.job("m")!!)))
        assertTrue(env.store.areTwoSongs("spotify", "aBrine", "deezer", "bBrine"))
        assertEquals(null, env.store.data.matchCache["spotify:aBrine>deezer"])
        assertEquals(303, post("/syncs/m/review/m-r/keep-many", rows.dropLast(2).joinToString("&") { "pick=" + it.source.id }))
        assertEquals(listOf("aPaper Tide"), env.store.data.reports.first { it.id == "m-r" }.reviewTracks.map { it.source.id })
    }

    /** A match whose two lengths differ says both. */
    @Test fun theTwoLengthsOfAMatchAreSaid() {
        env.store.update { d ->
            fun kestrels(id: String, ms: Long) = Track(id = id, title = "Kestrels", artists = listOf("Ash Of A Crown"), album = "Salinity", durationMs = ms)
            d.copy(
                jobs = d.jobs + SyncJob("k", "Kestrels", PlaylistRef("spotify", "k", "k"), PlaylistRef("jellyfin", "k", "k"), lastReportId = "k-r"),
                reports = d.reports + SyncReport(id = "k-r", jobId = "k", jobName = "k", startedEpoch = 1, durationMs = 1, addedTracks = listOf(kestrels("j1", 371_000)))
                    + SyncReport(id = "k-0", jobId = "k", jobName = "k", startedEpoch = 0, durationMs = 1, unmatchedTracks = listOf(kestrels("k1", 235_000))),
                matchCache = d.matchCache + ("spotify:k1>jellyfin" to "j1"),
            )
        }
        val body = get("/syncs/k/matches").body()
        assertTrue(body, body.contains("3:55 here, 6:11 there"))
    }

    @Test fun theTableShowsEachSongItsMatchAndHow() {
        val page = get("/syncs/j/matches")
        assertEquals(200, page.statusCode())
        val body = page.body()
        assertTrue(body, body.contains("Paper Lanterns") && body.contains("no song found") && body.contains("Not found"))
        assertTrue(body, body.contains("Low Tide") && body.contains("To review"))
        // Another pair of services is not this sync's.
        assertFalse(body.contains("s9"))
        assertTrue(get("/syncs/j/matches?filter=not_found").body().let { it.contains("Paper Lanterns") && !it.contains("Kelso") })
        assertTrue(get("/syncs/j/matches?q=sodium").body().let { it.contains("Sodium Lights") && !it.contains("Paper Lanterns") })
        assertTrue(get("/syncs/j").body().contains("/syncs/j/matches"))
        assertEquals(404, get("/syncs/none/matches").statusCode())
    }

    /** A multi sync's: one of its playlists at a time, every song of the group by name; the one the others copy from is not looked at. */
    @Test fun aMultiSyncsSongsOnEachOfItsPlaylists() {
        com.xlollx.songport.Features.build = true
        val group = com.xlollx.songport.shared.Nway.create(env, "Harbour Mix", listOf(PlaylistRef("spotify", "h", "Harbour Mix") to true, PlaylistRef("deezer", "h1", "Harbour Mix") to false, PlaylistRef("tidal", "h2", "Harbour Mix") to false))
        val songs = listOf("Glass Ferry", "Night Pier").map { com.xlollx.songport.shared.SharedGroups.asGroupTrack(env, group.id, Track(id = it, title = it, artists = listOf("Ash Of A Crown"))) }
        com.xlollx.songport.shared.SharedGroups.add(env, group, songs)
        env.store.update { d -> d.copy(matchCache = d.matchCache + ("shared:${songs[0].id}>deezer" to "dz-ferry") + ("shared:somewhere-else>deezer" to "dz-other")) }
        val (from, deezer, tidal) = com.xlollx.songport.shared.Nway.members(env, group).let { l -> listOf("spotify", "deezer", "tidal").map { p -> l.first { it.playlist.provider == p }.down.id } }

        assertTrue(get("/").body().contains("/multi/${group.id}/matches"))
        assertEquals("/syncs/$deezer/matches", get("/multi/${group.id}/matches").headers().firstValue("Location").get())
        assertEquals("/syncs/$tidal/matches", get("/multi/${group.id}/matches?member=$tidal").headers().firstValue("Location").get())
        val body = get("/syncs/$deezer/matches").body()
        assertTrue(body, body.contains("Glass Ferry") && body.contains("Night Pier") && body.contains("not searched yet"))
        assertTrue("a song without a name shows its service, as the app does", !Regex(">[^<]*dz-ferry").containsMatchIn(body) && body.contains("main to\"><span class=\"muted\">Deezer<"))
        assertTrue("another group's song is not one of these", !body.contains("dz-other"))
        assertTrue(body.contains("/syncs/$tidal/matches\"") && !body.contains("/syncs/$from/matches"))
        assertTrue("the multi sync's own name", body.contains("Harbour Mix") && !body.contains("Shared playlist"))
        assertTrue(get("/syncs/$tidal/matches").body().let { it.contains("Glass Ferry") && !it.contains("class=\"muted\">Tidal<", ignoreCase = true) })
    }
}
