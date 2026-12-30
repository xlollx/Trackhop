package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.After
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

/** A sync turned off asks for nothing on the pages, as in the app, and its card turns it on. */
class OffSyncWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings.english, "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        val lost = Track(id = "s1", title = "Paper Lanterns", artists = listOf("The Velvet Orchard"))
        env.store.update { d ->
            d.copy(
                jobs = listOf(SyncJob("j", "Road Trip", PlaylistRef("spotify", "p", "Road Trip"), PlaylistRef("deezer", "d", "Road Trip"), lastReportId = "r")),
                reports = listOf(SyncReport("r", "j", "Road Trip", 1, 1, sourceCount = 9, unmatched = listOf("$lost"), unmatchedTracks = listOf(lost), heldBack = 3)),
            )
        }
    }

    @After fun stop() = server.stop(0)

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun turn(on: Boolean) = env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(enabled = on) }) }

    @Test fun offAndOnAgain() {
        val toggle = "/syncs/j/toggle"
        assertTrue(get("/tofix").contains("Paper Lanterns"))
        get("/").let { assertTrue(it.contains("/syncs/j/removals")); assertFalse(it.contains(toggle)) }
        turn(false)
        assertFalse(get("/tofix").contains("Paper Lanterns"))
        // The card: what it found stays to be read, nothing waits, and the way to turn it on.
        get("/").let {
            assertFalse(it.contains("/syncs/j/removals"))
            assertTrue(it.contains("/syncs/j/review/r"))
            assertTrue(it.contains(toggle) && it.contains("Turn on"))
        }
        turn(true)
        assertTrue(get("/tofix").contains("Paper Lanterns"))
    }
}
