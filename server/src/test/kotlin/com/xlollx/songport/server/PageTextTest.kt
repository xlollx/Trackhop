package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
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
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** A name written by somebody else is a text on the page, whatever is in it. */
class PageTextTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv
    private lateinit var server: HttpServer
    private val name = "a\"'<zq>&y"

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), null, "test").start(0)
    }

    @After fun stop() = server.stop(0)

    private fun page(path: String): String = HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}$path")).header("Accept", "text/html").build(), HttpResponse.BodyHandlers.ofString()).body()

    private fun check(html: String) {
        assertTrue(html, "&lt;zq&gt;" in html)
        assertFalse(html, "<zq" in html)
    }

    @Test fun aStationsNameIsAText() =
        check(page("/syncs/radio?dst=csv&stream=" + URLEncoder.encode("https://radio.invalid/a", "UTF-8") + "&station=" + URLEncoder.encode(name, "UTF-8")))

    @Test fun aServiceThatIsNotHereIsAText() {
        val other = ServerEnv(tmp.newFolder("other"), Strings.load(null), "http://127.0.0.1")
        other.store.upsertJob(SyncJob("s1", "Mine", PlaylistRef("x$name", "p", "One"), PlaylistRef("y$name", "q", "Two"), Schedule.MANUAL))
        ConfigBackup.import(env, ConfigBackup.read(ConfigBackup.export(other, "test")))
        check(page("/syncs/s1/matches"))
    }

    /** Two matches to check give the page its "Remove the ticked" button, whose question names the service. */
    @Test fun aQuestionStaysAQuestion() {
        val service = "a\\');zq("
        val track = Track("1", "One", listOf("Two"))
        env.store.addReport(SyncReport("r1", "s1", "Mine", 1L, 1L, reviewTracks = List(2) { MatchReview(track.copy(id = "$it"), track, 0.6) }))
        env.store.upsertJob(SyncJob("s1", "Mine", PlaylistRef("csv", "p", "One"), PlaylistRef(service, "q", "Two"), Schedule.MANUAL, lastReportId = "r1"))
        val asked = Regex("onclick=\"return confirm\\('([^\"]*)'\\)\"").findAll(page("/syncs/s1/review/r1")).map { it.groupValues[1].replace("&#39;", "'").replace("&quot;", "\"") }.toList()
        assertTrue("$asked", asked.any { "zq(" in it })
        // Every quote in it has an odd number of backslashes before it.
        for (q in asked) assertFalse(q, Regex("(?<!\\\\)(?:\\\\\\\\)*'").containsMatchIn(q))
    }
}
