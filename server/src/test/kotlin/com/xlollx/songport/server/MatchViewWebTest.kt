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
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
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

    /** The run's review and To fix say why a match is to check in the app's words; the API in English, beside what it answered before. */
    @Test fun aMatchToCheckSaysWhy() {
        val why = "not the version you have: Live at Kelso Hall"
        assertTrue(get("/syncs/j/review/r").body().let { it.contains(why) && it.contains("Low Tide") })
        assertTrue(get("/tofix").body().contains(why))
        val api = get("/api/v1/runs/r/review").body()
        assertTrue(api, api.contains("\"why\":\"the plain song, not: Live at Kelso Hall\"") && api.contains("\"score\":0.8"))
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
        assertTrue(body, body.contains("Paper Lanterns") && body.contains("not found"))
        assertTrue(body, body.contains("Low Tide") && body.contains("To review"))
        // Another pair of services is not this sync's.
        assertFalse(body.contains("s9"))
        assertTrue(get("/syncs/j/matches?filter=not_found").body().let { it.contains("Paper Lanterns") && !it.contains("Kelso") })
        assertTrue(get("/syncs/j/matches?q=sodium").body().let { it.contains("Sodium Lights") && !it.contains("Paper Lanterns") })
        assertTrue(get("/syncs/j").body().contains("/syncs/j/matches"))
        assertEquals(404, get("/syncs/none/matches").statusCode())
    }
}
