package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.sync.HopbackLibrary
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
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
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

/**
 * Hopback from several libraries on Desktop and Docker, as in the app: Spotify's library next to its plays, several
 * libraries together (the same song on two counted once), the playlists picked on each, through the API, the page's
 * form and its playlists' list, and the command line; the lines that say what it was made from.
 */
class HopbackSourcesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private val spotify = SpotifyProvider()
    private val ytm = YtmServerProvider()
    /** The lists each read, by connector and list id. */
    private val read = Collections.synchronizedList(ArrayList<String>())

    /** The lists the services fail to read. */
    private val broken = Collections.synchronizedSet(HashSet<String>())

    private val liked = Playlist(MusicProvider.LIKED_ID, "Liked songs")
    private val shelves = mapOf(
        spotify.id to HopbackLibrary.Shelf(liked, listOf(Playlist("road", "Road trip", 2), Playlist("jazz", "Jazz", 1))),
        ytm.id to HopbackLibrary.Shelf(liked, listOf(Playlist("mix", "Mix", -1))),
    )
    private val songs = mapOf(
        spotify.id + "/" + MusicProvider.LIKED_ID to listOf(Track("s1", "Bohemian Rhapsody", listOf("Queen"), isrc = "GBUM71029604", year = 1975)),
        spotify.id + "/road" to listOf(Track("s2", "Africa", listOf("Toto"), isrc = "USSM18200443", year = 1982), Track("s1", "Bohemian Rhapsody", listOf("Queen"), isrc = "GBUM71029604", year = 1975)),
        spotify.id + "/jazz" to listOf(Track("s3", "So What", listOf("Miles Davis"), year = 1959)),
        // YouTube Music tells no ISRC: the same songs by name.
        ytm.id + "/" + MusicProvider.LIKED_ID to listOf(Track("y1", "bohemian rhapsody", listOf("QUEEN"))),
        ytm.id + "/mix" to listOf(Track("y2", "Africa", listOf("Toto")), Track("y3", "Heroes", listOf("David Bowie"), year = 1977)),
    )

    @Before fun start() {
        Features.v2 = true
        data = tmp.newFolder("data")
        installServerConnectors()
        BuildDefaults.values = emptyMap()
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        ServerWrapped.details = { null }
        ServerWrapped.fake = ServerWrapped.Fake(
            listOf(Listening.Source.SPOTIFY to spotify, Listening.Source.LASTFM to LastFmProvider()), libraries = listOf(spotify, ytm),
            shelf = { shelves[it.id] },
            list = { p, id -> read += "${p.id}/$id"; if (id in broken) throw java.io.IOException("timeout"); songs["${p.id}/$id"].orEmpty() },
        ) { _, _ -> Listening.fromCounts(listOf(Listening.Play(Track("h", "Hit", listOf("Band A"), year = 2001), 40))) }
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
        ServerWrapped.fake = null
        Features.v2 = Features.START
    }

    private fun api(method: String, path: String, body: String? = null): Pair<Int, String> {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return r.statusCode() to r.body()
    }
    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
    private fun page(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, form: List<Pair<String, String>>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { "${URLEncoder.encode(it.first, Charsets.UTF_8)}=${URLEncoder.encode(it.second, Charsets.UTF_8)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return code to (out.toString("UTF-8") + err.toString("UTF-8"))
    }

    /** What is left out counts in nothing of a library's: the songs, the artists, the decades. */
    @Test fun aLibrarysTotalsAreWithoutWhatIsLeftOut() {
        com.xlollx.songport.sync.HopbackLeftOut.leaveOut(env, com.xlollx.songport.sync.HopbackLeftOut.Entry("Toto"))
        val w = obj(api("POST", "hopback", """{"source":"library:spotify"}""").second)
        assertEquals("2", w.s("trackCount")); assertEquals("2", w.s("artistCount"))
        assertEquals(listOf("1950", "1970"), w["decades"]!!.jsonArray.map { it.jsonObject.s("decade")!! }.sorted())
    }

    /** Spotify's plays under its own key, its library under "library:spotify"; YouTube Music's library under its own. */
    @Test fun spotifysLibraryIsOfferedNextToItsPlays() {
        val sources = obj(api("GET", "hopback").second)["sources"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("spotify", "lastfm", "library:spotify", ytm.serviceId), sources.map { it.s("source") })
        assertEquals("true", sources[2].s("library"))
        // "spotify" is still its plays, as before.
        val heard = obj(api("POST", "hopback", """{"source":"spotify"}""").second)
        assertEquals("From your listening on Spotify", heard.s("from"))
        assertTrue(read.isEmpty())
        val (code, text) = api("POST", "hopback", """{"source":"library:spotify"}""")
        assertEquals(text, 200, code)
        assertEquals("From your playlists and liked songs on Spotify", obj(text).s("from"))
        assertEquals(listOf("${spotify.id}/${MusicProvider.LIKED_ID}", "${spotify.id}/road", "${spotify.id}/jazz"), read.toList())
    }

    /** Two libraries: a song on both counts once, matched by ISRC or, for YouTube Music, by title and artist. */
    @Test fun severalLibrariesCountTheSameSongOnce() {
        val (code, text) = api("POST", "hopback", """{"source":"library:spotify,${ytm.serviceId}"}""")
        assertEquals(text, 200, code)
        val w = obj(text)
        // Bohemian Rhapsody, Africa, So What, Heroes: four songs, not seven.
        assertEquals(4, w["trackCount"]!!.jsonPrimitive.int)
        assertEquals(listOf("Spotify", "YouTube Music"), w["services"]!!.jsonArray.map { it.jsonObject.s("name") })
        assertEquals("Spotify + YouTube Music", w.s("from"))
        // Kept: the card's foot says it too.
        val saved = env.store.data.wrapped.first()
        assertEquals("From Spotify and YouTube Music", ServerWrapped.labelLine(saved))
        // The card's foot: what it was made from, and where Hopback lives, as on the app's and the site's cards.
        assertEquals("trackhop.org/hopback", ServerWrapped.SITE)
        val card = client.send(HttpRequest.newBuilder(URI("$base/api/v1/hopback/${saved.id}/card")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofByteArray())
        assertEquals(200, card.statusCode())
        assertEquals("image/png", card.headers().firstValue("Content-Type").orElse("").substringBefore(';'))
    }

    /** The playlists picked on each library are what is read; the card names them. */
    @Test fun aFilterReadsThePlaylistsPicked() {
        val (code, text) = api("POST", "hopback", """{"libraries":[{"service":"spotify","playlists":["jazz"],"liked":false},{"service":"${ytm.serviceId}"}]}""")
        assertEquals(text, 200, code)
        assertEquals(listOf("${spotify.id}/jazz", "${ytm.id}/${MusicProvider.LIKED_ID}", "${ytm.id}/mix"), read.toList())
        val w = obj(text)
        assertEquals("Spotify · 1 playlist, without liked songs + YouTube Music", w.s("from"))
        assertEquals(listOf(Wrapped.Library("Spotify", 1, false), Wrapped.Library("YouTube Music")), env.store.data.wrapped.first().libraries)
        assertEquals("From Spotify (1 playlist, without liked songs) and YouTube Music", ServerWrapped.labelLine(env.store.data.wrapped.first()))
        // Nothing to read on a service: refused, with words.
        assertEquals(400, api("POST", "hopback", """{"libraries":[{"service":"spotify","playlists":[],"liked":false}]}""").first)
        assertEquals(400, api("POST", "hopback", """{"libraries":[{"service":"nope"}]}""").first)
    }

    @Test fun aLibrarysPlaylistsAreListedForPicking() {
        val (code, text) = api("GET", "hopback/libraries/spotify")
        assertEquals(text, 200, code)
        val o = obj(text)
        assertEquals(listOf("road", "jazz"), o["playlists"]!!.jsonArray.map { it.jsonObject.s("id") })
        assertEquals(2, o["playlists"]!!.jsonArray[0].jsonObject["tracks"]!!.jsonPrimitive.int)
        assertEquals(MusicProvider.LIKED_ID, o["liked"]!!.jsonObject.s("id"))
        assertEquals(HopbackLibrary.MAX_PLAYLISTS, o["max"]!!.jsonPrimitive.int)
        assertEquals(404, api("GET", "hopback/libraries/nope").first)
        // The page's filter reads the same, with the page's own sign-in.
        val pageJson = page("/tools/hopback/playlists/${ytm.id}")
        assertEquals(200, pageJson.statusCode())
        assertEquals(-1, obj(pageJson.body())["playlists"]!!.jsonArray[0].jsonObject["tracks"]!!.jsonPrimitive.int)
    }

    /** The page's form: libraries ticked (several values of one field) with their playlists; the choice comes back ticked. */
    @Test fun thePageMakesOneFromTheLibrariesTicked() {
        val html = page("/tools/hopback").body()
        assertTrue(html, html.contains("""<input type="radio" name="source" value="spotify" checked>"""))
        assertTrue(html, html.contains("""name="library" value="${spotify.id}""""))
        assertTrue(html, html.contains("/hopback/hopback-make.js"))
        val r = post("/tools/hopback", listOf(
            "source" to "spotify", "period" to "year",
            "library" to spotify.id, "playlists:${spotify.id}" to """["road"]""", "liked:${spotify.id}" to "0",
            "library" to ytm.id, "playlists:${ytm.id}" to "all", "liked:${ytm.id}" to "1",
        ))
        assertEquals(303, r.statusCode())
        for (i in 0 until 50) { if (env.store.data.wrapped.isNotEmpty()) break; Thread.sleep(100) }
        val w = env.store.data.wrapped.first()
        // The libraries win over the listening source the form still carried.
        assertFalse(w.listening)
        assertEquals(listOf(Wrapped.Library("Spotify", 1, false), Wrapped.Library("YouTube Music")), w.libraries)
        assertEquals(listOf("${spotify.id}/road", "${ytm.id}/${MusicProvider.LIKED_ID}", "${ytm.id}/mix"), read.toList())
        val st = env.store.data.settings
        assertEquals(ServerWrapped.FROM_LIBRARIES, st.wrappedSource)
        assertEquals(listOf(Wrapped.LibraryPick(spotify.id, false, listOf("road"), false), Wrapped.LibraryPick(ytm.id)), st.hopbackLibraries)
        val again = page("/tools/hopback").body()
        assertTrue(again, again.contains("""<input type="checkbox" name="library" value="${spotify.id}" checked>"""))
        assertTrue(again, again.contains("""name="playlists:${spotify.id}" value="[&quot;road&quot;]""""))
        assertFalse(again, again.contains("""name="source" value="spotify" checked"""))
        // The story's first card names what it was made from.
        val story = page("/tools/hopback/${w.id}").body()
        assertTrue(story, story.contains("Spotify · 1 playlist, without liked songs + YouTube Music"))
    }

    /** The command line's and the MCP's --playlists: "service", "service:all", "service:liked", "service:<id>". */
    @Test fun playlistsAreNamedServiceByService() {
        assertEquals(
            listOf(Wrapped.LibraryPick("spotify", all = false, playlists = listOf("jazz"), liked = true), Wrapped.LibraryPick("ytmusic"), Wrapped.LibraryPick("deezer", all = true, liked = false)),
            ServerWrapped.picksOf(listOf("spotify:liked,spotify:jazz", "library:ytmusic", "deezer:all")),
        )
        val (code, text) = cli("hopback", "new", "--playlists", "spotify:jazz", "--playlists", ytm.serviceId)
        assertEquals(text, 0, code)
        assertEquals(listOf("${spotify.id}/jazz", "${ytm.id}/${MusicProvider.LIKED_ID}", "${ytm.id}/mix"), read.toList())
        assertEquals(listOf(Wrapped.Library("Spotify", 1, false), Wrapped.Library("YouTube Music")), env.store.data.wrapped.first().libraries)
        assertTrue("make_hopback" in Mcp.toolNames)
    }

    @Test fun theCommandLineTakesSeveralLibraries() {
        val (code, text) = cli("hopback", "new", "--source", "library:spotify,${ytm.serviceId}")
        assertEquals(text, 0, code)
        assertTrue(text, text.contains("Spotify + YouTube Music"))
        assertEquals(2, env.store.data.wrapped.first().services.size)
    }

    /** Lists that cannot be read: said on the Hopback (API, page, command line); none read is the refusal, not "no songs". */
    @Test fun listsThatCannotBeReadAreSaid() {
        broken += listOf("jazz", "mix")
        val (code, text) = api("POST", "hopback", """{"source":"library:spotify,${ytm.serviceId}"}""")
        assertEquals(text, 200, code)
        val w = obj(text)
        assertEquals(2, w["unread"]!!.jsonPrimitive.int)
        val said = "2 playlists could not be read: their songs are missing here."
        assertTrue(page("/tools/hopback/${w.s("id")}").body().contains(said))
        assertTrue(cli("hopback", "show", w.s("id")!!).second.contains(said))
        broken += listOf("road", MusicProvider.LIKED_ID)
        val (refused, why) = api("POST", "hopback", """{"source":"library:spotify"}""")
        assertEquals(why, 502, refused)
        assertTrue(why, why.contains("timeout"))
        broken.clear()
        val whole = obj(api("POST", "hopback", """{"source":"library:spotify"}""").second)
        assertEquals(0, whole["unread"]!!.jsonPrimitive.int)
        assertFalse(page("/tools/hopback/${whole.s("id")}").body().contains("could not be read"))
    }

    @Test fun twoSubscriptionsCountTheListsNotRead() = kotlinx.coroutines.runBlocking {
        fun service(name: String, fails: Set<String>) = object : MusicProvider by com.xlollx.songport.providers.Providers.byId("csv")!! {
            override val id = name
            override fun libraryEntries(ctx: com.xlollx.songport.platform.Env, asTarget: Boolean) = emptyList<Playlist>()
            override suspend fun playlists(ctx: com.xlollx.songport.platform.Env) = listOf("Africa", "Heroes", "So What").map { Playlist(it, it, 1) }
            override suspend fun tracks(ctx: com.xlollx.songport.platform.Env, playlistId: String): List<Track> =
                if (playlistId in fails) throw java.io.IOException("timeout") else listOf(Track(playlistId, playlistId, listOf("Band")))
        }
        val some = Overlap.compare(env, service("one", setOf("Africa")), service("two", setOf("Heroes")))
        assertEquals(2, some.unread)
        assertEquals(1, some.result.common.size)
        val none = runCatching { Overlap.compare(env, service("one", emptySet()), service("two", setOf("Africa", "Heroes", "So What"))) }
        assertEquals("timeout", none.exceptionOrNull()?.message)
    }
}
