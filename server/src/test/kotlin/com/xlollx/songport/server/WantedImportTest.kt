package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Wanted
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** POST /api/v1/wanted/import: the phone's missing list joins the server's, tagged "app", and the folder follows. */
class WantedImportTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        val made = client.send(HttpRequest.newBuilder(URI("$base/tools/api")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("action=token")).build(), HttpResponse.BodyHandlers.ofString()).body()
        token = Regex("""<pre>(th_[A-Za-z0-9_-]+)</pre>""").find(made)?.groupValues?.get(1) ?: error(made)
    }

    @After fun stop() = server.stop(0)

    private fun call(path: String, method: String, body: String?, bearer: String? = token) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).apply { if (bearer != null) header("Authorization", "Bearer $bearer") }
            .method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun track(title: String, artist: String, isrc: String? = null) =
        """{"title":"$title","artists":["$artist"]""" + (isrc?.let { ""","isrc":"$it"""" } ?: "") + "}"

    @Test fun needsTheToken() {
        assertEquals(401, call("/api/v1/wanted/import", "POST", """{"tracks":[]}""", bearer = null).statusCode())
        assertEquals(401, call("/api/v1/wanted/import", "POST", """{"tracks":[]}""", bearer = "th_wrong").statusCode())
        assertEquals(0, env.store.data.wantedImports.size)
    }

    @Test fun mergesWithTheServersListWithoutDoublesAndTagsTheOrigin() {
        env.store.update { d ->
            d.copy(
                jobs = listOf(SyncJob("a", "Jelly", PlaylistRef("spotify", "p", "P"), PlaylistRef("jellyfin", "t", "T"))),
                reports = listOf(SyncReport("r", "a", "Jelly", 1_780_000_000_000L, 1000, sourceCount = 3, unmatched = listOf("x"),
                    unmatchedTracks = listOf(Track("sp1", "Hey Jude", listOf("The Beatles"))))),
            )
        }
        val r = call("/api/v1/wanted/import", "POST", """{"tracks":[${track("Hey Jude", "The Beatles")},${track("Karma Police", "Radiohead", "GBAYE9700123")},{"title":""}]}""")
        assertEquals(r.body(), 200, r.statusCode())
        assertTrue(r.body(), r.body().contains("\"kept\":2"))
        // No folder chosen here: the app says so, rather than "written".
        assertTrue(r.body(), r.body().contains("\"folder\":false"))
        val list = Wanted.list(env.store.data)
        assertEquals(listOf("Hey Jude", "Karma Police"), list.map { it.title }.sorted())
        assertTrue(list.first { it.title == "Karma Police" }.syncs.single().source == "app")
        assertEquals(setOf("a", "origin:app"), list.first { it.title == "Hey Jude" }.syncs.map { it.syncId }.toSet())
        // The list call shows them.
        assertTrue(call("/api/v1/wanted", "GET", null).body().contains("Karma Police"))
        // A second send replaces the first: what the app no longer misses leaves.
        call("/api/v1/wanted/import", "POST", """{"tracks":[${track("Karma Police", "Radiohead")}]}""")
        assertEquals(listOf("Hey Jude", "Karma Police"), Wanted.list(env.store.data).map { it.title }.sorted())
        call("/api/v1/wanted/import", "POST", """{"tracks":[]}""")
        assertEquals(listOf("Hey Jude"), Wanted.list(env.store.data).map { it.title })
    }

    @Test fun twoDevicesDoNotReplaceEachOtherAndShowWithoutAServerSync() {
        call("/api/v1/wanted/import", "POST", """{"device":"Pix-el8","tracks":[${track("A Song", "Band")}]}""")
        call("/api/v1/wanted/import", "POST", """{"device":"tablet","tracks":[${track("B Song", "Band")}]}""")
        assertEquals(listOf("A Song", "B Song"), Wanted.list(env.store.data).map { it.title })
        call("/api/v1/wanted/import", "POST", """{"device":"tablet","tracks":[]}""")
        assertEquals(listOf("A Song"), Wanted.list(env.store.data).map { it.title })
        val page = client.send(HttpRequest.newBuilder(URI("$base/tools/wanted")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
        assertTrue(page.contains("A Song") && !page.contains("No sync to your own server yet"))
    }

    @Test fun theSameTrackSentTwiceIsOneEntry() {
        call("/api/v1/wanted/import", "POST", """{"tracks":[${track("Song", "Band")},${track("Song", "Band")}]}""")
        assertEquals(1, Wanted.list(env.store.data).size)
    }

    @Test fun rewritesTheFolderChosenOnTheServer() {
        val dir = tmp.newFolder("lists")
        env.store.updateSettings { it.copy(wantedFolder = dir.path, wantedFolderFormats = "csv") }
        assertEquals(200, call("/api/v1/wanted/import", "POST", """{"tracks":[${track("Karma Police", "Radiohead")}]}""").statusCode())
        assertTrue(File(dir, "trackhop-missing.csv").readText().contains("Karma Police"))
    }

    @Test fun refusesWhatIsNotTheShapeOrTooBig() {
        assertEquals(400, call("/api/v1/wanted/import", "POST", """{"nope":1}""").statusCode())
        assertEquals(400, call("/api/v1/wanted/import", "POST", "not json").statusCode())
        val many = (0..Wanted.MAX_IMPORT).joinToString(",") { """{"title":"t$it"}""" }
        assertEquals(413, call("/api/v1/wanted/import", "POST", """{"tracks":[$many]}""").statusCode())
        assertFalse(env.store.data.wantedImports.isNotEmpty())
    }

    /** "I've got them": the server is asked (this one refuses, as Navidrome does to an account that is no administrator), said so, and the sync runs all the same. */
    @Test fun theTickedSongsServerReadsItsFilesAgainAndTheSyncRuns() {
        val asked = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val navidrome = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        navidrome.createContext("/") { ex ->
            asked += ex.requestURI.path.substringAfterLast('/')
            val body = """{"subsonic-response":{"status":"failed","version":"1.16.1","type":"navidrome","error":{"code":50,"message":"not authorized"}}}""".toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json"); ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
        }
        navidrome.start()
        try {
            env.tokens.set("subsonic", com.xlollx.songport.data.Tokens(accessToken = "p", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${navidrome.address.port}")))
            env.store.update { d ->
                d.copy(
                    jobs = listOf(SyncJob("a", "Home", PlaylistRef("csv", "p", "P"), PlaylistRef("subsonic", "t", "T"))),
                    reports = listOf(SyncReport("r", "a", "Home", 1_780_000_000_000L, 1000, sourceCount = 3, unmatched = listOf("x"), unmatchedTracks = listOf(Track("sp1", "First Song", listOf("Band"))))),
                )
            }
            fun page() = client.send(HttpRequest.newBuilder(URI("$base/tools/wanted")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
            // Nothing ticked: nothing to ask for.
            assertTrue(page().contains("""id="wt-bar" hidden"""))
            assertEquals(400, call("/api/v1/wanted/rescan", "POST", "{}").statusCode())
            Wanted.mark(env.store, Wanted.list(env.store.data).map { it.id }, got = true)
            assertTrue(page().contains("value=\"rescan\"") && !page().contains("""id="wt-bar" hidden"""))
            val r = call("/api/v1/wanted/rescan", "POST", "{}")
            assertEquals(r.body(), 202, r.statusCode())
            val id = Regex("\"task\":\\s*\"([^\"]+)").find(r.body())!!.groupValues[1]
            val until = System.currentTimeMillis() + 20_000
            while (Tasks.get(id)?.done != true && System.currentTimeMillis() < until) Thread.sleep(50)
            val html = Tasks.get(id)!!.resultHtml.orEmpty()
            assertTrue(html, html.contains("wanted_rescan_admin") && html.contains("1 sync started."))
            assertEquals("startScan", asked.first())
        } finally { navidrome.stop(0) }
    }
}
