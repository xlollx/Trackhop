package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaylistNotices.Kind
import com.xlollx.songport.sync.PlaysAgain
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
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
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Songs that play again on Desktop and Docker: the question on the news page, its answers there, in the API and on the command line, and the clock. */
class PlaysAgainWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var base: String
    private lateinit var token: String
    private lateinit var data: File
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val day = 24 * 3_600_000L

    private class Mem : MusicProvider {
        val songs = ArrayList<Track>()
        val catalogue = ArrayList<Track>()
        var words: Map<String, Offer> = emptyMap()
        override val serviceId = "mem"
        override val displayName = "Mem"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val detectsUnplayable = true
        override val canReorder = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = listOf(Playlist("road", "Road <trip>", songs.size))
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = songs.toList()
        override suspend fun search(ctx: Env, track: Track): List<Track> = catalogue.filter { it.title == track.title }
        override suspend fun offers(ctx: Env, ids: Collection<String>) = ids.associateWith { words[it] ?: Offer.UNKNOWN }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = throw IllegalStateException()
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { songs.clear(); songs += ordered }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { songs += tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { songs.removeAll { s -> tracks.any { it.id == s.id } } }
    }

    private val mem = Mem()
    private fun song(id: String, title: String, plays: Boolean = true) = Track(id, title, listOf("Band"), "Album", 200_000, available = plays)
    private fun ids() = mem.songs.map { it.id }

    @Before fun start() {
        Providers.install(Providers.engineFactories() + Providers.Factory("mem") { mem })
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("mem")) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        mem.songs += listOf(song("a", "Fine"), song("d1", "One", false), song("b", "Good"), song("d2", "Two", false), song("d3", "Three", false))
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); installServerConnectors() }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8")
    }

    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )
    private fun news(form: Map<String, String>) = URLDecoder.decode(page(PlaylistNews.PATH, form).headers().firstValue("Location").orElse(""), "UTF-8")

    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonObject {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body()).jsonObject
    }

    /** d1 and d3 taken out, d2 kept; a week later d1 and d3 play again, and another version of d2. */
    private fun aWeekLater() = runBlocking {
        val playlist = Playlist("road", "Road <trip>")
        fun dead(id: String) = mem.songs.indexOfFirst { it.id == id }.let { UnplayableEntry(mem.songs[it], it) }
        LibraryTools.leaveUnplayable(env, mem, "road", dead("d2"), playlist.name)
        LibraryTools.applyUnplayable(env, mem, playlist, emptyList(), listOf(dead("d1"), dead("d3")))
        assertEquals(listOf("a", "b", "d2"), ids())
        mem.catalogue += song("n2", "Two")
        mem.words = mapOf("d1" to Offer.PLAYABLE, "d3" to Offer.PLAYABLE, "d2" to Offer.UNAVAILABLE, "n2" to Offer.PLAYABLE)
        PlaysAgain.look(env, System.currentTimeMillis() + 8 * day)
    }
    private fun entry() = PlaylistNotices.entries(env).single { it.kind == Kind.AGAIN }

    @Test fun thePageAsksAndAYesPutsItBack() {
        aWeekLater()
        val html = page(PlaylistNews.PATH).body()
        for (s in listOf("Songs that play again", "3 songs play again", "“One” by Band can be played again on Mem. Put it back in “Road &lt;trip&gt;”?",
            "“Two” by Band can be played again on Mem, in another version. Put that one in “Road &lt;trip&gt;” in place of the one that doesn&#39;t play?", "The version that plays: Two · Band · Album", "Yes to all", "No to all", ">Yes<", ">No<"))
            assertTrue("$s in $html", s in html)
        // A link changes nothing: only the page's own buttons do.
        assertEquals(200, page("${PlaylistNews.PATH}?action=yes&id=${entry().id}&song=d1").statusCode())
        assertEquals(listOf("a", "b", "d2"), ids())
        val said = news(mapOf("action" to "yes", "id" to entry().id, "song" to "d1"))
        assertTrue(said, "“One” is back in its place." in said && "undo=mem" in said)
        assertEquals(listOf("a", "d1", "b", "d2"), ids())
        // The page it leads to has the way back.
        val fields = page("${PlaylistNews.PATH}?ok=x&undo=mem&playlist=road").body()
        assertTrue("""value="undo"""" in fields)
        news(mapOf("action" to "yes", "id" to entry().id, "song" to "d1"))
        assertEquals("answered already", listOf("a", "d1", "b", "d2"), ids())
        news(mapOf("action" to "yes", "id" to entry().id))
        assertEquals("the others at once, the one kept gives its place", listOf("a", "d1", "b", "n2", "d3"), ids())
        assertFalse("Songs that play again" in page(PlaylistNews.PATH).body())
    }

    @Test fun aNoHoldsUntilAskMeAgain() {
        aWeekLater()
        news(mapOf("action" to "no", "id" to entry().id, "song" to "d1"))
        assertEquals(setOf("d2", "d3"), entry().pairs.mapTo(HashSet()) { it.was.id })
        news(mapOf("action" to "remove", "id" to entry().id))
        val html = page(PlaylistNews.PATH).body()
        assertTrue(html, "Songs you said no to: 3" in html && "Ask me again" in html)
        assertEquals(listOf("a", "b", "d2"), ids())
        news(mapOf("action" to "ask_again"))
        assertEquals(3, entry().pairs.size)
    }

    @Test fun theSwitchIsOnThePageAndInTheApi() {
        val save = mapOf("action" to "weekly", "both" to "1", "has_again" to "1", "watch" to "on")
        news(save)
        assertFalse(env.store.data.settings.playsAgain)
        news(save + ("again" to "on"))
        assertTrue(env.store.data.settings.playsAgain)
        news(mapOf("action" to "weekly", "both" to "1", "watch" to "on"))
        assertTrue("a page opened before the update does not turn it off", env.store.data.settings.playsAgain)
        assertTrue(api("GET", "tools/unplayable/weekly")["again"]!!.jsonPrimitive.boolean)
        assertFalse(api("PATCH", "tools/unplayable/weekly", """{"again":false}""")["again"]!!.jsonPrimitive.boolean)
        assertFalse(env.store.data.settings.unplayableCheck)
        api("PATCH", "tools/unplayable/weekly", """{"enabled":true}""")
        assertTrue(env.store.data.settings.unplayableCheck)
        api("PATCH", "tools/unplayable/weekly", "{}", 400)
    }

    @Test fun theApiListsAndAnswers() {
        aWeekLater()
        val n = api("GET", "playlist-notices")["notices"]!!.jsonArray.map { it.jsonObject }.single { it["kind"]!!.jsonPrimitive.content == "again" }
        assertEquals(0, n["swapped"]!!.jsonArray.size)
        assertEquals(mapOf("d1" to "removed", "d3" to "removed", "d2" to "kept"), n["again"]!!.jsonArray.associate { it.jsonObject["was"]!!.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["why"]!!.jsonPrimitive.content })
        val path = "playlist-notices/${n["id"]!!.jsonPrimitive.content}/answer"
        api("POST", path, """{"answer":"fine","song":"d1"}""", 400)
        api("POST", path, """{"answer":"yes","song":"zz"}""", 404)
        assertEquals("no", api("POST", path, """{"answer":"no","song":"d3"}""")["outcome"]!!.jsonPrimitive.content)
        val r = api("POST", path, """{"answer":"yes"}""")
        assertEquals("done", r["outcome"]!!.jsonPrimitive.content)
        assertEquals(setOf("d1", "d2"), r["songs"]!!.jsonObject.keys)
        assertEquals(listOf("a", "d1", "b", "n2"), ids())
    }

    @Test fun theAnswersFromTheCommandLineAndAnAssistant() {
        aWeekLater()
        val (_, list) = cli("news")
        assertTrue(list, "you removed it: Band - One (Album)  [d1]" in list && "you kept it, another version plays: Band - Two (Album)  [d2]" in list && "now: Band - Two (Album)" in list)
        assertEquals("fine is not an answer to a question", 1, cli("news", "fine", entry().id, "d1").first)
        cli("news", "yes", entry().id, "One").let { assertEquals(it.second, 0, it.first); assertTrue(it.second, "back in its place" in it.second) }
        assertEquals(listOf("a", "d1", "b", "d2"), ids())
        fun ask(answer: String, song: String) = Mcp.run(Cli.Client(base, Api.newToken(env)), Mcp.callFor("answer_playlist_news", JsonObject(mapOf("answer" to answer, "notice" to entry().id, "song" to song).mapValues { JsonPrimitive(it.value) })))
        ask("no", "d3").let { (ok, said) -> assertTrue(said, ok) }
        ask("yes", "d2").let { (ok, said) -> assertTrue(said, ok) }
        assertEquals(listOf("a", "d1", "b", "n2"), ids())
        assertTrue("off" in cli("unplayable", "again", "off").second)
        assertFalse(env.store.data.settings.playsAgain)
        assertTrue("off" in cli("unplayable", "again").second)
        assertEquals(2, cli("unplayable", "again", "maybe").first)
    }

    /** With the weekly look off the clock still looks for these songs, once a week; with nothing to look for it does nothing. */
    @Test fun theClockLooksForThemAloneToo() = runBlocking {
        val now = System.currentTimeMillis()
        assertFalse(UnplayableWeekly.isDue(env, now + 8 * day))
        aWeekLater()
        assertFalse("looked for a moment ago, by the look's own clock", UnplayableWeekly.isDue(env, now + 9 * day))
        assertTrue(UnplayableWeekly.isDue(env, now + 16 * day))
        env.store.updateSettings { it.copy(playsAgain = false) }
        assertFalse(UnplayableWeekly.isDue(env, now + 16 * day))
    }

    @Test fun oneMessageWithTheQuestionAndTheLinkToThePage() {
        aWeekLater()
        val n = PlaylistNotices.notice(env)!!
        assertEquals("Songs that play again", n.title)
        assertTrue(n.text, n.text.startsWith("These songs of “Road <trip>” can be played again on Mem: ") && "“One” by Band" in n.text)
        PlaylistNews.tell(env)
        assertEquals("told once", null, PlaylistNotices.notice(env))
        assertEquals("and still there to answer", 3, entry().pairs.size)
    }
}
