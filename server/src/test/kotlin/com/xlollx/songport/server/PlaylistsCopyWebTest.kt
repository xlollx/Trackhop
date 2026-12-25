package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.Providers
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
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/**
 * Playlists › tick › Copy (PlaylistsWeb.kt): Liked songs, saved albums and followed artists go to the same list of the
 * target, as the app's Transfer sends them; where the target has none, the page says so and nothing is written.
 */
class PlaylistsCopyWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var navidrome: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** A music service in memory, as strict as the real ones: a playlist takes songs only, the saved albums albums only. */
    private class Fake(override val serviceId: String, private val library: Set<String>, private val makes: Boolean = true) : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        override val displayName = serviceId.uppercase()
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val searchParallelism = 1
        override val canCreatePlaylists get() = makes
        override val supportsLikedSongs get() = MusicProvider.LIKED_ID in library
        override val supportsLikedTarget get() = MusicProvider.LIKED_ID in library
        override val supportsAlbums get() = MusicProvider.ALBUMS_ID in library
        override val supportsArtists get() = MusicProvider.ARTISTS_ID in library
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.filterKeys { !MusicProvider.isLibrary(it) }.map { (id, t) -> Playlist(id, id, t.size) } }
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(playlistId, playlistId)
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { lists[playlistId]?.toList() } ?: emptyList()
        override suspend fun search(ctx: Env, track: Track): List<Track> = listOf(track.copy(id = "$serviceId-${track.id}"))
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            val kind = MusicProvider.libraryKind(playlistId).orEmpty()
            if (tracks.any { it.kind != kind }) throw ProviderException("$displayName: HTTP 400, invalid item for $playlistId")
            synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks }
        }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = error("nothing is removed by a copy")
        fun titles() = synchronized(lists) { lists.mapValues { (_, l) -> l.map { it.title } } }
    }

    /** Navidrome's playlist has a picture of its own. */
    @Volatile private var picture = ""
    private val all = setOf(MusicProvider.LIKED_ID, MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID)
    private val whole = Fake("whole", all)
    private val plain = Fake("plain", emptySet())
    private val likesOnly = Fake("likesonly", setOf(MusicProvider.LIKED_ID), makes = false)

    @Before fun start() {
        installServerConnectors()
        Providers.testDoubles = listOf(whole, plain, likesOnly)
        env = ServerEnv(tmp.newFolder("data"), Strings(mapOf("liked_songs" to "Liked songs", "saved_albums" to "Saved albums", "followed_artists" to "Followed artists", "lastfm_loved" to "Loved tracks", "lastfm_needs_password" to "Sign in with your password to love tracks.")), "http://127.0.0.1")
        // The source: a Navidrome with a playlist, two songs, an album and an artist starred.
        navidrome = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/rest/getCoverArt") { ex ->
                val body = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(1000, 800, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            createContext("/") { ex ->
                fun song(id: String, title: String) = """{"id":"$id","title":"$title","artist":"Band","album":"Album","duration":200}"""
                val body = when (ex.requestURI.path.substringAfterLast('/').removeSuffix(".view")) {
                    "getPlaylists" -> ""","playlists":{"playlist":[{"id":"mix","name":"Mix","songCount":1,"owner":"me"$picture}]}"""
                    "getPlaylist" -> ""","playlist":{"id":"mix","name":"Mix","songCount":1,"entry":[${song("s0", "Mixed")}]}"""
                    "getStarred2" -> ""","starred2":{"song":[${song("s1", "Liked one")},${song("s2", "Liked two")}],"album":[{"id":"al1","name":"An album","artist":"Band"}],"artist":[{"id":"ar1","name":"An artist"}]}"""
                    else -> ""
                }.let { """{"subsonic-response":{"status":"ok","version":"1.16.1"$it}}""".toByteArray() }
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        env.tokens.set("subsonic", Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${navidrome.address.port}")))
        env.store.updateSettings { it.copy(connectors = listOf("csv", "subsonic"), connectorsInit = true) }
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() {
        server.stop(0)
        navidrome.stop(0)
        runner.stop()
        Providers.testDoubles = emptyList()
    }

    private fun post(path: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun HttpResponse<String>.location() = URLDecoder.decode(headers().firstValue("Location").orElse(""), Charsets.UTF_8)
    private fun copy(to: String, vararg ids: String, more: String = "") = post("/playlists/subsonic/transfer", ids.joinToString("") { "p=$it&" } + "to=$to$more")

    /** Every sync's error once all have run. */
    private fun waitAll(n: Int): Map<String, String?> {
        val until = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < until && env.store.data.reports.count { !it.partial } < n) Thread.sleep(50)
        assertEquals(n, env.store.data.jobs.size)
        return env.store.data.jobs.associate { j -> j.source.playlistId!! to env.store.data.reports.last { it.jobId == j.id }.error }
    }

    @Test fun eachListGoesToTheSameListOfTheTarget() {
        val r = copy("whole", "mix", *all.toTypedArray())
        assertEquals(303, r.statusCode())
        assertTrue(r.location(), r.location().startsWith("/?ok="))
        val errors = waitAll(4)
        assertEquals("what each did: ${whole.titles()}", errors.mapValues { null }, errors)
        assertEquals(
            mapOf("Mix" to listOf("Mixed"), MusicProvider.LIKED_ID to listOf("Liked one", "Liked two"), MusicProvider.ALBUMS_ID to listOf("An album"), MusicProvider.ARTISTS_ID to listOf("An artist")),
            whole.titles().mapValues { (_, l) -> l.sorted() },
        )
    }

    @Test fun whatTheTargetHasNoListForIsSaidBeforeAnythingIsWritten() {
        val r = copy("plain", "mix", *all.toTypedArray(), more = "&keep=on")
        assertEquals(200, r.statusCode())
        val page = r.body()
        for (name in listOf("Liked songs", "Saved albums", "Followed artists")) assertTrue(page, "<li>$name</li>" in page)
        assertTrue(page, "Nothing was copied" in page)
        assertTrue("no sync is saved", env.store.data.jobs.isEmpty())
        assertTrue("nothing is made there", plain.titles().isEmpty())
        // The rest goes on from there, as it was asked: the playlist, kept in sync.
        assertTrue(page, """name="p" value="mix"""" in page && """name="to" value="plain"""" in page && """name="keep" value="on"""" in page)
        assertFalse(page, """name="p" value="${MusicProvider.LIKED_ID}"""" in page)
        // The songs can still become an ordinary playlist, by a sync that says so.
        assertTrue(page, "/syncs/new?src=subsonic&amp;srcPlaylist=${MusicProvider.LIKED_ID}" in page)
        assertEquals(303, copy("plain", "mix", more = "&keep=on").statusCode())
        assertNull(waitAll(1)["mix"])
        assertEquals(Schedule.DAILY, env.store.data.jobs.single().schedule)
        assertEquals(mapOf("Mix" to listOf("Mixed")), plain.titles())
    }

    @Test fun nothingLeftToCopyOffersNoButton() {
        val page = copy("plain", MusicProvider.ALBUMS_ID).body()
        assertTrue(page, "<li>Saved albums</li>" in page && "Nothing was copied" in page)
        assertFalse(page, "Copy the rest" in page || "/syncs/new?src=subsonic" in page)
        assertTrue(env.store.data.jobs.isEmpty())
    }

    /** A service that takes no picture from an app (#32): the sync's page says so and gives the source's, to put there by hand. */
    @Test fun thePictureATargetDoesNotTakeCanBeSaved() {
        picture = ""","coverArt":"pl-mix""""
        env.store.upsertJob(com.xlollx.songport.model.SyncJob(
            id = "j1", name = "Rock", source = com.xlollx.songport.model.PlaylistRef("subsonic", "mix", "Mix"),
            target = com.xlollx.songport.model.PlaylistRef("plain", "there", "there"),
        ))
        fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).build(), HttpResponse.BodyHandlers.ofByteArray())
        val page = String(get("/syncs/j1").body())
        assertTrue(page, "Trackhop cannot put the playlist&#39;s picture on PLAIN" in page || "Trackhop cannot put the playlist's picture on PLAIN" in page)
        assertTrue(page, "/playlists/subsonic/mix/picture.jpg" in page)
        assertFalse("no switch for what cannot be", "Copy the cover" in page)
        val file = get("/playlists/subsonic/mix/picture.jpg")
        assertEquals(200, file.statusCode())
        val saved = javax.imageio.ImageIO.read(file.body().inputStream()) ?: throw AssertionError("not a picture: ${file.headers().map()} ${String(file.body()).take(300)}")
        assertEquals("the centre square, at its own size", 800 to 800, saved.width to saved.height)
        assertEquals("attachment; filename=\"Mix.jpg\"; filename*=UTF-8''Mix.jpg", file.headers().firstValue("Content-Disposition").get())
        // The service's playlists say which syncs use each.
        String(get("/playlists/subsonic").body()).let { assertTrue(it, """used by <a href="/syncs/j1">Rock</a>""" in it) }
        // None to save: said on the playlist's page, not an empty file.
        picture = ""
        val none = get("/playlists/subsonic/mix/picture.jpg")
        assertEquals(303, none.statusCode())
        assertTrue(none.headers().firstValue("Location").get().contains("err="))
    }

    /** Last.fm, Jamendo: loved songs and no playlists. */
    @Test fun likedSongsGoToAServiceThatOnlyKeepsLikes() {
        assertEquals(303, copy("likesonly", MusicProvider.LIKED_ID).statusCode())
        assertNull(waitAll(1)[MusicProvider.LIKED_ID])
        assertEquals(listOf("Liked one", "Liked two"), likesOnly.titles()[MusicProvider.LIKED_ID]?.sorted())
        // A playlist cannot be made there: said as before, nothing started.
        val r = copy("likesonly", MusicProvider.LIKED_ID, "mix")
        assertTrue(r.location(), "Pick a service that can create playlists." in r.location())
        assertEquals(1, env.store.data.jobs.size)
    }

    /** Last.fm signed in by name alone reads and cannot love: known before the run, so said before it. */
    @Test fun lastFmWithoutItsPasswordIsSaidFirst() {
        env.tokens.set("lastfm", Tokens(accessToken = "me", userName = "me"))
        val page = copy("lastfm", MusicProvider.LIKED_ID).body()
        assertTrue(page, "Nothing was copied" in page && "password" in page)
        assertTrue(env.store.data.jobs.isEmpty())
    }
}
