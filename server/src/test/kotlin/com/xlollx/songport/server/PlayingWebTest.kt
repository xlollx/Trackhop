package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.NowPlaying
import com.xlollx.songport.providers.Playing
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** "Add the song that is playing" on Desktop and Docker: the page, the API and the command line. The songs are invented. */
class PlayingWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** A service with playlists; [Listens], one that says what plays. */
    private open class Fake(override val serviceId: String, override val displayName: String) : MusicProvider {
        val catalogue = ArrayList<Track>()
        val evening = ArrayList<Track>()
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val canWrite: Boolean get() = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = listOf(Playlist("P1", "Evening", evening.size))
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = evening.toList()
        override suspend fun search(ctx: Env, track: Track): List<Track> = catalogue.filter { it.title == track.title }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = Playlist(name, name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { evening += tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { evening -= tracks.toSet() }
    }
    private class Listens : Fake("listenbrainz", "ListenBrainz"), NowPlaying {
        var playing: List<Playing> = emptyList()
        var recent: List<Track> = emptyList()
        override val canWrite: Boolean get() = false
        override val supportsRecent = true
        override suspend fun nowPlaying(ctx: Env) = playing
        override suspend fun tracks(ctx: Env, playlistId: String) = if (playlistId == MusicProvider.RECENT_ID) recent else super.tracks(ctx, playlistId)
    }

    private val ears = Listens()
    private val shop = Fake("deezer", "Deezer")
    private fun song(p: String, i: Int) = Track("$p$i", listOf("Amber <One>", "Bridge Two", "Cobalt Three")[i], listOf("Paper Owls $i"), "Album $i", 180_000L + i * 7_000)

    @Before fun start() {
        installServerConnectors()
        shop.catalogue += listOf(song("z", 0), song("z", 1))
        Providers.testDoubles = listOf(ears, shop)
        data = tmp.newFolder("data")
        val env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("listenbrainz", "deezer"), connectorsInit = true) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); Providers.testDoubles = emptyList() }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun page() = get("/tools/playing").body().substringAfter("</header>")
    private fun has(page: String, text: String) = assertTrue("$text in ${page.take(4000)}", text in page)

    @Test fun thePageSaysWhatPlaysAndLeadsToThePlaylists() {
        has(get("/tools").body(), "/tools/playing")
        has(page(), "Your accounts say nothing is playing")
        ears.playing = listOf(Playing(song("e", 0)))
        val p = page()
        has(p, "Playing now on ListenBrainz"); has(p, "Amber &lt;One&gt;"); has(p, "Paper Owls 0 · Album 0"); has(p, "does not listen to your device")
        val next = Regex("href=\"(/tools/addlink[^\"]*)\"").find(p)!!.groupValues[1].replace("&amp;", "&")
        // What was found there, at once, and the way to look elsewhere under it.
        val found = get(next).body()
        has(found, "name=\"track\" value=\"z0\""); has(found, "Add the song that is playing"); has(found, "name=\"service\"")
        assertTrue("what was found comes first", found.indexOf("value=\"z0\"") < found.indexOf("method=\"get\" action=\"/tools/addlink\""))
        ears.playing = emptyList(); ears.recent = listOf(song("e", 1).copy(addedAt = 1_700_000_000_000L))
        has(page(), "Nothing is playing now. Last played on ListenBrainz · 2023-11-1")
        Providers.testDoubles = listOf(shop)
        has(page(), "None of your connected accounts can say")
    }

    /** A home server says what plays and takes songs, but gives none by its id: that very song is the first choice all the same, and the answer names it. */
    @Test fun onTheServerThatPlaysItItIsThatVerySong() {
        val home = object : Fake("jellyfin", "Jellyfin"), NowPlaying { override suspend fun nowPlaying(ctx: Env) = listOf(Playing(song("h", 0))) }
        home.catalogue += listOf(song("g", 0), song("h", 0))
        Providers.testDoubles = listOf(home, shop)
        server.stop(0)
        val env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("jellyfin", "deezer")) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0); base = "http://127.0.0.1:${server.address.port}"
        val found = get(Regex("href=\"(/tools/addlink[^\"]*)\"").find(page())!!.groupValues[1].replace("&amp;", "&")).body()
        has(found, "value=\"h0\" checked"); has(found, "value=\"g0\"")
        val sent = "from=playing&service=jellyfin&playlist=P1&track=h0&" + Regex("name=\"(name-h0)\" value=\"([^\"]*)\"").find(found)!!.let { it.groupValues[1] + "=" + java.net.URLEncoder.encode("Paper Owls 0 – Amber <One>", "UTF-8") }
        val r = client.send(HttpRequest.newBuilder(URI("$base/tools/addlink")).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(sent)).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(listOf("h0"), home.evening.map { it.id })
        val to = java.net.URLDecoder.decode(r.headers().firstValue("Location").get(), "UTF-8")
        assertTrue(to, to.startsWith("/tools/playing?") && "Paper Owls 0 – Amber <One>" in to)
    }

    private fun call(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return r.statusCode() to Json.parseToJsonElement(r.body()).jsonObject
    }
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
    private val add = """{"service":"deezer","playlist":"P1"}"""

    @Test fun theApi() {
        assertEquals(409, call("POST", "playing/add", add).first)
        ears.recent = listOf(song("e", 1).copy(addedAt = 1_700_000_000_000L))
        val none = call("POST", "playing/add", add)
        assertEquals(409, none.first); has(none.second.toString(), "Bridge Two")
        assertEquals("the last one is not taken unasked", 0, shop.evening.size)
        assertEquals("true", call("POST", "playing/add", """{"service":"deezer","playlist":"P1","last":true}""").second.s("added"))
        ears.playing = listOf(Playing(song("e", 0)))
        assertEquals("e0", call("GET", "playing").second["playing"]!!.jsonArray.single().jsonObject["song"]!!.jsonObject.s("id"))
        val r = call("POST", "playing/add", add).second
        assertEquals("true", r.s("added")); assertEquals("Evening", r.s("playlist"))
        assertEquals("true", call("POST", "playing/add", add).second.s("already"))
        assertEquals(listOf("z1", "z0"), shop.evening.map { it.id })
        // Not there for sure, two listeners, and a service that takes no songs: nothing is added.
        ears.playing = listOf(Playing(song("e", 2)))
        assertEquals(409, call("POST", "playing/add", add).first)
        ears.playing = listOf(Playing(song("e", 0), "ann"), Playing(song("e", 1), "bob"))
        has(call("POST", "playing/add", add).second.toString(), "bob")
        assertEquals(400, call("POST", "playing/add", """{"service":"listenbrainz","playlist":"P1"}""").first)
        assertEquals(400, call("POST", "playing/add", """{"service":"deezer"}""").first)
        assertEquals(2, shop.evening.size)
        assertEquals(Scopes.PLAYLISTS, Scopes.forRoute("POST", listOf("playing", "add")))
    }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    @Test fun theCommandLine() {
        has(cli("playing").second, "Nothing is playing")
        ears.playing = listOf(Playing(song("e", 0)))
        has(cli("playing").second, "Playing now: Paper Owls 0 - Amber <One>  (listenbrainz)")
        val (code, out) = cli("playing", "add", "deezer", "Evening")
        assertEquals(out, 0, code); has(out, "Added to Evening: Paper Owls 0 - Amber <One>")
        has(cli("playing", "add", "deezer", "Evening").second, "Already in Evening")
        assertEquals(2, cli("playing", "add", "deezer").first)
        assertFalse(cli("playing", "add", "deezer", "Nowhere").first == 0)
    }
}
