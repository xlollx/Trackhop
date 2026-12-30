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

/** The song to match opens on its own service from every page it is chosen on (#266), as the ones proposed for it do on theirs. */
class SongLinksWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private val lost = Track(id = "s1", title = "Paper Lanterns", artists = listOf("The Velvet Orchard"))
    private val loose = Track(id = "s2", title = "Low Tide (Live at Kelso Hall)", artists = listOf("Marlow & Finch"))
    private val chosen = Track(id = "22", title = "Low Tide", artists = listOf("Marlow & Finch"))

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings.english, "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        fun report(id: String, job: String) = SyncReport(id = id, jobId = job, jobName = job, startedEpoch = 1, durationMs = 1, unmatchedTracks = listOf(lost), reviewTracks = listOf(MatchReview(loose, chosen, 0.8)))
        env.store.update { d ->
            d.copy(
                jobs = listOf(
                    SyncJob("j", "Road Trip", PlaylistRef("spotify", "p", "Road Trip"), PlaylistRef("deezer", "d", "Road Trip"), lastReportId = "r"),
                    SyncJob("f", "From a file", PlaylistRef("local", "f", "File"), PlaylistRef("deezer", "e", "File"), lastReportId = "rf"),
                ),
                reports = listOf(report("r", "j"), report("rf", "f")),
                matchCache = mapOf("spotify:s2>deezer" to "22", "spotify:al1>deezer#album" to "55"),
            )
        }
    }

    @After fun stop() {
        Features.v2 = false
        server.stop(0)
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun link(url: String, words: String) = """<a href="$url" target="_blank" rel="noopener noreferrer">$words</a>"""
    private fun assertHas(page: String, part: String) = assertTrue("$part in\n$page", page.contains(part))

    @Test fun theReviewAndToFixOpenBothSongs() {
        for (page in listOf(get("/syncs/j/review/r"), get("/tofix"))) {
            assertHas(page, link("https://open.spotify.com/track/s1", "Open in Spotify"))
            assertHas(page, link("https://open.spotify.com/track/s2", "Open in Spotify"))
            assertHas(page, link("https://www.deezer.com/track/22", "Open in Deezer"))
        }
    }

    @Test fun theSearchOpensTheSongLookedFor() {
        assertHas(get("/syncs/j/review/r/search?track=s2&mode=replace&q=x"), link("https://open.spotify.com/track/s2", "Open in Spotify"))
        assertHas(get("/syncs/j/review/r/why?track=s1"), link("https://open.spotify.com/track/s1", "Open in Spotify"))
    }

    @Test fun inTheListsTheNameIsTheLink() {
        Features.v2 = true
        fun name(url: String, service: String, name: String) = """<a href="$url" target="_blank" rel="noopener noreferrer" title="Open in $service">$name</a>"""
        val saved = get("/tools/matches")
        assertHas(saved, name("https://open.spotify.com/track/s2", "Spotify", "Low Tide (Live at Kelso Hall) · Marlow &amp; Finch"))
        assertHas(saved, name("https://www.deezer.com/track/22", "Deezer", "Low Tide · Marlow &amp; Finch"))
        assertFalse("an album's id is no song's", saved.contains("/track/al1") || saved.contains("/track/55"))
        assertHas(get("/syncs/j/matches"), name("https://open.spotify.com/track/s2", "Spotify", "Low Tide (Live at Kelso Hall)"))
    }

    @Test fun aSongOfAFileHasNoLink() {
        val page = get("/syncs/f/review/rf")
        assertHas(page, "Paper Lanterns")
        assertEquals("the target's alone", 1, Regex("target=\"_blank\" rel=\"noopener noreferrer\">").findAll(page).count())
    }
}
