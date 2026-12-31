package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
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

/** Tools › Saved matches on the server (1.18): hidden with the release switch off; on, the list, its filters and Forget. */
class SavedMatchesWebTest {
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
        val job = SyncJob("j", "Road Trip", PlaylistRef("spotify", "p", "Road Trip"), PlaylistRef("deezer", "d", "Road Trip"))
        val src = Track(id = "s1", title = "Paper Lanterns", artists = listOf("The Velvet Orchard"))
        env.store.update { d ->
            d.copy(
                jobs = listOf(job),
                reports = listOf(SyncReport(id = "r", jobId = "j", jobName = "Road Trip", startedEpoch = 1, durationMs = 1, unmatchedTracks = listOf(src))),
                matchCache = mapOf("spotify:s2>deezer" to "d2"),
                ignoredTracks = setOf("spotify:s1>deezer"),
            )
        }
    }

    @After fun stop() {
        Features.v2 = false
        server.stop(0)
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    @Test fun hiddenWhileTheReleaseSwitchIsOff() {
        assertEquals(404, get("/tools/matches").statusCode())
        assertFalse(get("/tools").body().contains("/tools/matches"))
    }

    @Test fun theListNamesWhatTheReportsKnowAndForgetLeavesNothing() {
        Features.v2 = true
        assertTrue(get("/tools").body().contains("/tools/matches"))
        val page = get("/tools/matches").body()
        assertTrue(page, page.contains("Paper Lanterns") && page.contains("Ignored") && page.contains("Automatic"))
        assertFalse(get("/tools/matches?kind=IGNORED").body().contains("s2"))
        assertTrue(get("/tools/matches?q=velvet").body().contains("Paper Lanterns"))
        assertEquals(303, post("/tools/matches", "key=spotify%3As1%3Edeezer").statusCode())
        assertTrue(env.store.data.ignoredTracks.isEmpty())
        assertEquals(mapOf("spotify:s2>deezer" to "d2"), env.store.data.matchCache)
    }

    @Test fun forgetTheTickedOnesForgetsOnlyThose() {
        Features.v2 = true
        env.store.update { d -> d.copy(matchCache = d.matchCache + ("spotify:s3>deezer" to "d3")) }
        fun boxes(page: String) = Regex("""<input type="checkbox" name="key" value="([^"]+)" form="forget-matches"[^>]*>""").findAll(page).toList()
        val page = get("/tools/matches").body()
        assertTrue(page, page.contains(">Select all</a> · <a href=\"/tools/matches\">None</a>") && page.contains(">Forget the ticked ones</button>"))
        assertEquals(3, boxes(page).size)
        assertTrue(boxes(page).none { it.value.contains("checked") })
        assertEquals(3, boxes(get("/tools/matches?all=1").body()).count { it.value.contains("checked") })
        // The filters stay in Select all's link.
        assertTrue(get("/tools/matches?q=velvet").body().contains("href=\"/tools/matches?q=velvet&amp;all=1\""))
        val done = post("/tools/matches", "bulk=1&key=spotify%3As1%3Edeezer&key=spotify%3As3%3Edeezer")
        assertEquals(303, done.statusCode())
        assertTrue(done.headers().firstValue("Location").orElse("").contains("ok=2+matches+forgotten"))
        assertTrue(env.store.data.ignoredTracks.isEmpty())
        assertEquals(mapOf("spotify:s2>deezer" to "d2"), env.store.data.matchCache)
    }

    @Test fun forgetTheTickedOnesFromAnotherSiteIsRefused() {
        Features.v2 = true
        val refused = client.send(
            HttpRequest.newBuilder(URI("$base/tools/matches")).header("Authorization", auth).header("Origin", "http://evil.example")
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("bulk=1&key=spotify%3As2%3Edeezer")).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(403, refused.statusCode())
        assertEquals(mapOf("spotify:s2>deezer" to "d2"), env.store.data.matchCache)
    }

    /** #95: more matches to one service than the list shows go at once, from the list, the service's page or the API. */
    @Test fun forgetEveryMatchToOneServiceBeyondTheRowsShown() {
        Features.v2 = true
        fun many() = env.store.update { d -> d.copy(matchCache = mapOf("spotify:s2>deezer" to "d2") + (1..400).associate { "spotify:x$it>subsonic" to "n$it" }) }
        many()
        val page = get("/tools/matches?to=subsonic").body()
        assertTrue(page, page.contains("Forget every saved match to") && page.contains("(400)"))
        // Not offered without a service chosen.
        assertFalse(get("/tools/matches").body().contains("Forget every saved match"))
        val done = post("/tools/matches", "all=1&to=subsonic")
        assertEquals(303, done.statusCode())
        assertTrue(done.headers().firstValue("Location").orElse(""), done.headers().firstValue("Location").orElse("").contains("400+saved+matches+forgotten"))
        assertEquals(mapOf("spotify:s2>deezer" to "d2"), env.store.data.matchCache)

        // The service's own page.
        many()
        assertTrue(get("/connectors/subsonic").body().contains("/connectors/subsonic/forget-matches"))
        assertEquals(303, post("/connectors/subsonic/forget-matches", "").statusCode())
        assertEquals(mapOf("spotify:s2>deezer" to "d2"), env.store.data.matchCache)

        // The API.
        many()
        val made = post("/tools/api", "action=token").body()
        val token = Regex("""<pre>(th_[A-Za-z0-9_-]+)</pre>""").find(made)?.groupValues?.get(1) ?: error(made)
        fun delete(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", "Bearer $token").DELETE().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(400, delete("/api/v1/matches").statusCode())
        val api = delete("/api/v1/matches?to=subsonic")
        assertEquals(api.body(), 200, api.statusCode())
        assertTrue(api.body(), api.body().contains("\"forgotten\":400"))
        assertEquals(mapOf("spotify:s2>deezer" to "d2"), env.store.data.matchCache)
    }

    /** 2.3: every list as a CSV, from the page and the API, streamed, with the filters; a multi-sync is its group, never "shared". */
    @Test fun everyListExportsAsCsvAndAMultiSyncIsItsGroup() {
        Features.v2 = true
        env.store.update { d ->
            d.copy(
                groups = listOf(com.xlollx.songport.shared.SharedGroup(id = "1", name = "Metal & More", creator = "c", me = "m", folder = "f", jobId = "gj", twinId = "gt")),
                matchCache = d.matchCache + ("shared:isrc:AA1>deezer" to "d7"),
            )
        }
        java.io.File(env.dataDir, "shared").mkdirs()
        java.io.File(java.io.File(env.dataDir, "shared"), "1.json").writeText(kotlinx.serialization.json.Json.encodeToString(
            com.xlollx.songport.shared.GroupState.serializer(),
            com.xlollx.songport.shared.GroupState(events = listOf(com.xlollx.songport.shared.SharedEvent(by = "c", seq = 1, at = 10, op = com.xlollx.songport.shared.SharedEvent.ADD, key = "isrc:AA1", title = "Paper Comet", artists = listOf("Iron Finch")))),
        ))
        // The page: the link, the group's name and its song.
        val page = get("/tools/matches").body()
        assertTrue(page, page.contains("export=csv") && page.contains("Metal &amp; More → ") && page.contains("Paper Comet"))
        assertFalse(page, page.contains("shared: ") || page.contains(">shared<") || page.contains("To: shared"))
        val csv = get("/tools/matches?export=csv")
        assertEquals(200, csv.statusCode())
        assertTrue(csv.headers().firstValue("Content-Type").orElse("").startsWith("text/csv"))
        assertTrue(csv.headers().firstValue("Content-Disposition").orElse("").contains("saved-matches.csv"))
        val rows = com.xlollx.songport.sync.CsvCodec.parseRows(csv.body())
        assertEquals(com.xlollx.songport.sync.SavedMatchesCsv.HEADER, rows[0])
        assertEquals(4, rows.size)
        val group = rows.first { it[2] == "isrc:AA1" }
        assertEquals(listOf("automatic", "Metal & More", "isrc:AA1", "Paper Comet", "Iron Finch"), group.take(5))
        assertEquals("Paper Lanterns", rows.first { it[2] == "s1" }[3])
        // The filters narrow it.
        assertEquals(2, com.xlollx.songport.sync.CsvCodec.parseRows(get("/tools/matches?export=csv&kind=IGNORED").body()).size)
        assertEquals(2, com.xlollx.songport.sync.CsvCodec.parseRows(get("/tools/matches?export=csv&q=lanterns").body()).size)

        // The API, with a token.
        val made = post("/tools/api", "action=token").body()
        val token = Regex("""<pre>(th_[A-Za-z0-9_-]+)</pre>""").find(made)?.groupValues?.get(1) ?: error(made)
        fun api(q: String) = client.send(HttpRequest.newBuilder(URI("$base/api/v1/matches/export$q")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofString())
        val all = api("")
        assertEquals(all.body(), 200, all.statusCode())
        assertEquals(4, com.xlollx.songport.sync.CsvCodec.parseRows(all.body()).size)
        assertEquals(1, com.xlollx.songport.sync.CsvCodec.parseRows(api("?kind=not_found&to=deezer").body()).size)
        assertEquals(3, com.xlollx.songport.sync.CsvCodec.parseRows(api("?kind=automatic&to=deezer").body()).size)
        assertEquals(400, api("?kind=frob").statusCode())
    }
}
