package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.HandOver
import com.xlollx.songport.sync.ServerSyncs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** Album edition, song or video, and the description that follows: on the form, in Settings, through the API and from the phone. */
class PreferredWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** A signed-in service; [tube]: with videos and descriptions that can be changed. */
    private class Shop(override val serviceId: String, private val tube: Boolean) : MusicProvider {
        override val displayName = serviceId
        override val brandColor = 0xFF1DB954
        override val noteName = "provider_note_spotify"
        override val hasVideos get() = tube
        override val canSetDescription get() = tube
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "alex"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = listOf(Playlist("road", "Road Trip", 8))
        override suspend fun tracks(ctx: Env, playlistId: String) = emptyList<Track>()
        override suspend fun search(ctx: Env, track: Track) = emptyList<Track>()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = Playlist("new", name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
    }

    @Before fun start() {
        Providers.install(listOf(Providers.Factory("spotify") { Shop("spotify", false) }, Providers.Factory("youtube") { Shop("youtube", true) }))
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        for (s in listOf("spotify", "youtube")) assertEquals(303, post("/connectors/add", "service=$s").statusCode())
    }

    @After fun stop() {
        server.stop(0)
        installServerConnectors()
    }

    private fun send(method: String, path: String, body: String?, type: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", type)
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun get(path: String) = send("GET", path, null, "text/plain").body()
    private fun post(path: String, body: String) = send("POST", path, body, "application/x-www-form-urlencoded")
    private val token by lazy { Api.newToken(env) }
    private fun api(method: String, path: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun ticked(page: String, name: String) = Regex("""name="$name" value="(\w*)" checked""").find(page)?.groupValues?.get(1)

    private fun sync(id: String, from: String, to: String, policy: MatchPolicy = MatchPolicy()) =
        SyncJob(id, id, PlaylistRef(from, "road", "Road Trip"), PlaylistRef(to, "road", "Road Trip"), policy = policy).also { env.store.upsertJob(it) }
    private fun now(id: String) = env.store.job(id)!!

    @Test fun theFormHasThemAndALeftOutFieldChangesNothing() {
        sync("j", "spotify", "youtube"); sync("back", "youtube", "spotify")
        val page = get("/syncs/j")
        assertEquals("", ticked(page, "edition")); assertEquals("", ticked(page, "media"))
        assertTrue("name=\"followDescription\">" in page)
        val other = get("/syncs/back")
        assertEquals("", ticked(other, "edition")); assertNull("no videos there", ticked(other, "media"))
        assertFalse("followDescription" in other)

        val form = "name=j&schedule=MANUAL&matching=1&strictness=0&explicit=0"
        assertEquals(303, post("/syncs/j/schedule", "$form&edition=original&media=video&description=1&followDescription=on").statusCode())
        assertEquals(MatchPolicy(edition = "original", media = "video"), now("j").policy)
        assertTrue(now("j").followDescription)
        assertEquals("original", ticked(get("/syncs/j"), "edition"))
        assertEquals(303, post("/syncs/j/schedule", "name=j&schedule=MANUAL").statusCode())
        assertEquals(MatchPolicy(edition = "original", media = "video"), now("j").policy)
        assertTrue(now("j").followDescription)
        assertEquals(303, post("/syncs/j/schedule", "$form&edition=&media=&description=1").statusCode())
        assertEquals(MatchPolicy(), now("j").policy)
        assertFalse(now("j").followDescription)
    }

    @Test fun settingsKeepWhatHoldsForAll() {
        sync("j", "spotify", "youtube")
        assertEquals("any", ticked(get("/settings"), "edition"))
        assertEquals(303, post("/settings", "action=edition&edition=deluxe").statusCode())
        assertEquals(303, post("/settings", "action=media&media=song").statusCode())
        post("/settings", "action=edition&edition=vinyl")
        assertEquals("deluxe" to "song", env.store.data.settings.let { it.edition to it.media })
        assertEquals("deluxe", ticked(get("/settings"), "edition"))
        assertEquals("the sync still says nothing itself", "", ticked(get("/syncs/j"), "edition"))
    }

    @Test fun theApiReadsAndChangesThem() {
        sync("j", "spotify", "youtube"); sync("back", "youtube", "spotify")
        assertTrue(api("GET", "/syncs/j").body().replace(" ", "").contains("\"edition\":\"settings\""))
        val changed = api("PATCH", "/syncs/j", """{"policy":{"edition":"deluxe","media":"song"},"followDescription":true}""")
        assertEquals(changed.body(), 200, changed.statusCode())
        assertEquals(MatchPolicy(edition = "deluxe", media = "song"), now("j").policy)
        assertTrue(now("j").followDescription)
        assertEquals(200, api("PATCH", "/syncs/j", """{"policy":{"edition":"settings"}}""").statusCode())
        assertEquals(MatchPolicy(media = "song"), now("j").policy)
        assertEquals(400, api("PATCH", "/syncs/j", """{"policy":{"edition":"vinyl"}}""").statusCode())
        assertEquals("nowhere to write it", 400, api("PATCH", "/syncs/back", """{"followDescription":true}""").statusCode())
        assertEquals(200, api("PATCH", "/settings", """{"edition":"original","media":"video"}""").statusCode())
        assertEquals("original" to "video", env.store.data.settings.let { it.edition to it.media })
        assertEquals(400, api("PATCH", "/settings", """{"edition":"vinyl"}""").statusCode())
        assertEquals("original", env.store.data.settings.edition)
    }

    /** The phone's own call to this very server. */
    @Test fun aSyncHandedOverKeepsThem() = runBlocking {
        val phone = ServerSyncs(base, Api.newToken(env))
        val job = SyncJob("p", "Road", PlaylistRef("spotify", "road", "Road Trip"), PlaylistRef("youtube", "road", "Road Trip"), policy = MatchPolicy(edition = "original", media = "video"), followDescription = true)
        val here = now(phone.made(job, HandOver.Plan.Ready("spotify", "youtube"), pair = false).id)
        assertEquals("original" to "video", here.policy.edition to here.policy.media)
        assertTrue(here.followDescription)
        val plain = now(phone.made(job.copy(id = "q", policy = MatchPolicy(), followDescription = false), HandOver.Plan.Ready("spotify", "youtube"), pair = false).id)
        assertEquals(MatchPolicy(), plain.policy)
        assertFalse(plain.followDescription)
    }
}
