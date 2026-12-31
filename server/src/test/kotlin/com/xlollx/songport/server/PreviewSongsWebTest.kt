package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

/** The preview's page names the ignored songs and those that are one song there, and each can be taken back, as in the app. */
class PreviewSongsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private class Mem(override val serviceId: String, override val displayName: String) : MusicProvider {
        val lists = HashMap<String, List<Track>>()
        val catalogue = ArrayList<Track>()
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.map { (id, t) -> Playlist(id, id, t.size) }
        override suspend fun tracks(ctx: Env, playlistId: String) = lists[playlistId].orEmpty()
        override suspend fun search(ctx: Env, track: Track) = catalogue.filter { it.title == track.title }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = Playlist(name, name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists[playlistId] = lists[playlistId].orEmpty() + tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
    }

    private fun song(id: String, title: String, album: String = "") = Track(id, title, listOf("Paper Lanterns"), album = album, durationMs = 200_000)

    @Before fun start() {
        installServerConnectors()
        val src = Mem("memsrc", "Source"); val dst = Mem("memdst", "Target")
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = listOf(song("s1", "Glass Harbour", "First Light"), song("s2", "Glass Harbour", "Best Of"), song("s3", "Quiet Engines"), song("s4", "Night Pier"))
        dst.lists["t"] = emptyList()
        dst.catalogue += listOf(song("d1", "Glass Harbour"), song("d3", "Quiet Engines"), song("d4", "Night Pier"))
        env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        env.store.upsertJob(SyncJob("j", "Evening", PlaylistRef("memsrc", "p", "Evening"), PlaylistRef("memdst", "t", "Evening"), ignoredSourceIds = listOf("s3")))
    }

    @After fun stop() { server.stop(0); Providers.testDoubles = emptyList() }

    private fun send(b: HttpRequest.Builder) = client.send(b.header("Authorization", auth).build(), HttpResponse.BodyHandlers.ofString())
    private fun get(path: String) = send(HttpRequest.newBuilder(URI("$base$path")).GET()).body()
    private fun post(path: String, body: String = ""): String = send(HttpRequest.newBuilder(URI("$base$path")).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
        .POST(HttpRequest.BodyPublishers.ofString(body))).headers().firstValue("Location").get()

    private fun preview(): Pair<String, String> {
        val page = post("/syncs/j/preview")
        val until = System.currentTimeMillis() + 20_000
        while (true) {
            val body = get(page)
            if ("http-equiv=\"refresh\"" !in body && "<progress>" !in body || System.currentTimeMillis() > until) return page to body
            Thread.sleep(100)
        }
    }

    @Test fun theSongsBehindTheCountsAndWhatCanBeSaidOfThem() {
        val (page, body) = preview()
        assertTrue(body, body.contains("id=\"ignored\"") && body.contains("Quiet Engines") && body.contains(env.text("preview_ignored_here")))
        assertTrue(body, body.contains("id=\"same\"") && body.contains("First Light") && body.contains("Best Of"))
        assertEquals("the note once", 1, Regex("tracks of the source are the same song").findAll(body).count())
        val task = page.substringAfterLast('/')

        assertTrue(post("/syncs/j/preview-song", "song=s3&task=$task").startsWith("$page?ok="))
        assertTrue(env.store.job("j")!!.ignoredSourceIds.isEmpty())
        assertTrue(post("/syncs/j/preview-song", "song=s2&other=d1&task=$task").startsWith("$page?ok="))
        assertTrue(env.store.areTwoSongs("memsrc", "s2", "memdst", "d1"))
        // The same page says what was chosen, and offers it no more.
        val after = get(page)
        assertTrue(after.contains(env.text("kept_out_done")) && after.contains(env.text("preview_not_same_done")))
        assertFalse(after.contains(">" + env.text("kept_out_let_in") + "<"))
        assertEquals("the other song can still be told apart", 1, Regex(">" + env.text("preview_not_same") + "<").findAll(after).count())
        // Nothing of the kind left in the next one.
        preview().second.let { assertFalse(it, it.contains("id=\"ignored\"") || it.contains("id=\"same\"")) }
    }

    @Test fun theApiNamesThemToo() {
        val o = Json.parseToJsonElement(client.send(HttpRequest.newBuilder(URI("$base/api/v1/syncs/j/preview")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofString()).body()).jsonObject
        assertEquals("s3", o["ignoredTracks"]!!.jsonArray.single().jsonObject["track"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        val same = o["sameSong"]!!.jsonArray.single().jsonObject
        assertEquals("d1", same["match"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals(listOf("s1", "s2"), same["tracks"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
    }
}
