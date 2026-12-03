package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.LibraryStars
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

/**
 * #102 on Desktop/Docker: the File playlists page's "Copy stars for the whole library" saves one
 * stars-only sync towards the server picked and runs it: the stars land, no playlist is made.
 */
class LibraryStarsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var navidrome: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    /** What the fake Navidrome was asked: its Subsonic calls, with setRating's id and rating. */
    private val calls: MutableList<String> = Collections.synchronizedList(ArrayList())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        // A Navidrome that has one of the two rated songs, unrated.
        navidrome = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val method = ex.requestURI.path.substringAfterLast('/').removeSuffix(".view")
                val query = URLDecoder.decode(ex.requestURI.rawQuery.orEmpty(), Charsets.UTF_8)
                fun param(k: String) = query.split('&').firstOrNull { it.startsWith("$k=") }?.substringAfter('=')
                calls += if (method == "setRating") "setRating ${param("id")} ${param("rating")}" else method
                val brazil = """{"id":"n1","title":"Brazil","artist":"Declan McKenna","album":"What Do You Think About the Car?","albumId":"al1","duration":200}"""
                val extra = when (method) {
                    "search3" -> if (param("query").orEmpty().contains("brazil", ignoreCase = true)) ""","searchResult3":{"song":[$brazil]}""" else ""","searchResult3":{}"""
                    "getSong" -> ""","song":$brazil"""
                    "getAlbum" -> ""","album":{"id":"al1","userRating":0}"""
                    else -> ""
                }
                val body = """{"subsonic-response":{"status":"ok","version":"1.16.1"$extra}}""".toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        env.tokens.set("subsonic", Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${navidrome.address.port}")))
        env.store.updateSettings { it.copy(connectors = listOf("csv", "subsonic"), connectorsInit = true) }
        fun song(title: String, artist: String, rating: Int) = Track(id = "", title = title, artists = listOf(artist), album = "Album", durationMs = 200_000, rating = rating)
        LocalFilesProvider.importTracks(env, "Library", listOf(song("Brazil", "Declan McKenna", 4), song("La Soledad", "Pink Martini", 5), song("Unrated", "Band", 0)))
    }

    @After fun stop() { server.stop(0); navidrome.stop(0) }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    @Test fun theFilesPageCopiesTheWholeLibrarysStarsWithoutAPlaylist() {
        val page = get("/connectors/csv").body()
        assertTrue(page, page.contains("Copy stars for the whole library") && page.contains("""action="/files/stars"""") && page.contains("""<option value="subsonic">"""))

        // A server that is not one of the choices: back to the page, nothing saved.
        val wrong = post("/files/stars", "target=spotify")
        assertEquals(303, wrong.statusCode())
        assertTrue(env.store.data.jobs.isEmpty())

        val r = post("/files/stars", "target=subsonic")
        assertEquals(303, r.statusCode())
        val id = LibraryStars.jobId("subsonic")
        assertEquals("/syncs/$id", URLDecoder.decode(r.headers().firstValue("Location").orElse(""), Charsets.UTF_8))
        val job = env.store.job(id)!!
        assertTrue(job.starsOnly && job.copyRatings && !job.copyComputedRatings)
        assertEquals(LocalFilesProvider.ALL_ID, job.source.playlistId)

        val deadline = System.currentTimeMillis() + 30_000
        while (env.store.data.reports.none { it.jobId == id && !it.partial } && System.currentTimeMillis() < deadline) Thread.sleep(100)
        val report = env.store.data.reports.last { it.jobId == id }
        assertNull(report.error)
        // Brazil gets its 4 stars; La Soledad is not on the server; no playlist is made or written.
        assertTrue(calls.toString(), "setRating n1 4" in calls)
        assertTrue(calls.toString(), calls.none { it == "createPlaylist" || it == "updatePlaylist" })
        assertEquals(1, report.ratingsSet)
        assertEquals(listOf("La Soledad"), report.unmatchedTracks.map { it.title })

        // Asked again, with the album-derived stars: the same sync, changed, not a second one.
        post("/files/stars", "target=subsonic&computed=on")
        assertEquals(1, env.store.data.jobs.count { it.starsOnly })
        assertTrue(env.store.job(id)!!.copyComputedRatings)
        val end = System.currentTimeMillis() + 30_000
        while (runner.isRunning(id) && System.currentTimeMillis() < end) Thread.sleep(100)
    }
}
