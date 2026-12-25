package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.HandOver
import com.xlollx.songport.sync.OwnFiles
import com.xlollx.songport.sync.ServerSyncs
import kotlinx.coroutines.runBlocking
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

/** "Your own files too" on a sync's form: only between Spotify and another service, off until ticked. */
class OwnFilesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** Spotify, signed in, with the playlists in [lists]. */
    private class FakeSpotify(val lists: MutableList<Playlist>) : MusicProvider {
        override val serviceId = "spotify"
        override val displayName = "Spotify"
        override val brandColor = 0xFF1DB954
        override val noteName = "provider_note_spotify"
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "alex"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.toList()
        override suspend fun tracks(ctx: Env, playlistId: String) = emptyList<Track>()
        override suspend fun search(ctx: Env, track: Track) = emptyList<Track>()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = Playlist("new", name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
    }

    private val spotifyLists = mutableListOf(Playlist("road", "Road Trip", 8))

    @Before fun start() {
        val data = tmp.newFolder("data")
        File(data, "csv").mkdirs()
        Providers.install(listOf(Providers.Factory("spotify") { FakeSpotify(spotifyLists) }), singletons = listOf(LocalFilesProvider))
        env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() {
        server.stop(0)
        installServerConnectors()
    }

    private fun get(path: String) =
        client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun post(path: String, body: String) =
        client.send(
            HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    private fun add(service: String) = assertEquals(303, post("/connectors/add", "service=$service").statusCode())

    @Test fun theChoiceIsOffAndSavedFromTheForms() {
        add("spotify"); add("csv")
        File(tmp.root, "data/csv/In.csv").writeText("title,artist\nSong,Band\n")
        val field = Regex("""name="ownFiles"( checked)?>""")
        fun ticked(path: String): Boolean? = field.find(get(path).body())?.let { it.groupValues[1].isNotEmpty() }
        assertEquals(false, ticked("/syncs/new?src=spotify&dst=csv"))
        assertEquals(null, ticked("/syncs/new?src=csv&dst=csv"))

        assertEquals(303, post("/syncs", "src=spotify&srcPlaylist=road&dst=csv&dstPlaylist=&schedule=MANUAL&files=1").statusCode())
        val job = env.store.data.jobs.single()
        assertFalse(job.ownFiles)
        val edit = "/syncs/${job.id}"
        assertEquals(false, ticked(edit))
        assertEquals(303, post("$edit/schedule", "name=Road&schedule=MANUAL&files=1&ownFiles=on").statusCode())
        assertTrue(env.store.job(job.id)!!.ownFiles)
        assertEquals(true, ticked(edit))
        // A form without the field changes nothing.
        assertEquals(303, post("$edit/schedule", "name=Road&schedule=MANUAL").statusCode())
        assertTrue(env.store.job(job.id)!!.ownFiles)
        assertEquals(303, post("$edit/schedule", "name=Road&schedule=MANUAL&files=1").statusCode())
        assertFalse(env.store.job(job.id)!!.ownFiles)

        // One way into Spotify: ticked or not, it has none to take.
        val into = SyncJob("into", "Into", PlaylistRef("csv", "In", "In"), PlaylistRef("spotify", "road", "Road Trip"), ownFiles = true)
        env.store.upsertJob(into)
        assertEquals(null, ticked("/syncs/into"))
        assertTrue(Api.job(env, into, running = false).toString().contains("\"ownFiles\":false"))
    }

    /** The phone's own calls to this very server: it knows the files, takes the songs held for them, and gives them back. */
    @Test fun aSyncHandedOverKeepsTheSongsItHoldsForTheFiles() = runBlocking {
        File(env.dataDir, "csv/Out.csv").writeText("title,artist\nKitchen demo,Band\n")
        val phone = ServerSyncs(base, Api.newToken(env))
        assertTrue(phone.knowsOwnFiles())
        val job = SyncJob("j", "Road", PlaylistRef("spotify", "road", "Road Trip"), PlaylistRef("csv", "Out", "Out"), mirrorRemovals = true, ownFiles = true)
        val made = phone.made(job, HandOver.Plan.Ready("spotify", "csv"), pair = false, held = setOf("song1", "song2"))
        val here = env.store.job(made.id)!!
        assertTrue(here.ownFiles && here.mirrorRemovals)
        assertEquals(setOf("song1", "song2"), OwnFiles.held(env.store, here.id))
        assertEquals(setOf("song1", "song2"), phone.ownFilesHeld(made.id))
        assertEquals("asked again, the same one", made.id, phone.made(job, HandOver.Plan.Ready("spotify", "csv"), pair = false, held = setOf("other")).id)
        assertEquals(setOf("song1", "song2"), OwnFiles.held(env.store, here.id))
    }
}
