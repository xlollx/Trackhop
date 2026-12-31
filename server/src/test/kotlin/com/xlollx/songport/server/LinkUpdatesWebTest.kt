package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LinkUpdates
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.UniversalLink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** "Update by message" (#268) on the pages and in the API: the choice under a playlist's link, the message ready to send, and the link pasted by who receives it. */
class LinkUpdatesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private val titles = listOf("Tall Grass", "Slow Train", "Copper Moon", "Harbour Lights")
    private fun t(n: Int) = Track("s$n", titles[n], listOf("Paper Owls"), album = "Night Lanterns")
    private val lists = java.util.concurrent.ConcurrentHashMap<String, CopyOnWriteArrayList<Track>>()

    /** How many songs the service counts and does not list. */
    @Volatile private var short = 0

    /** An account with playlists, invented. */
    private inner class Fake : MusicProvider {
        override val serviceId = "deezer"
        override val displayName = "Deezer"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = true
        override val canCreatePlaylists = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.map { (id, l) -> Playlist(id, if (id == "10") "Mix" else id, l.size + short, ownedByMe = true) }
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(playlistId, playlistId, lists[playlistId]?.size ?: 0)
        override suspend fun tracks(ctx: Env, playlistId: String) = lists.getValue(playlistId).toList()
        override suspend fun search(ctx: Env, track: Track) = titles.indices.map(::t).filter { it.title == track.title }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { lists["new $name"] = CopyOnWriteArrayList(); return Playlist("new $name", name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists.getValue(playlistId) += tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { val ids = tracks.map { it.id }.toSet(); lists.getValue(playlistId).removeIf { it.id in ids } }
    }

    @Before fun start() {
        lists["10"] = CopyOnWriteArrayList(listOf(t(0), t(1)))
        Providers.install(listOf(Providers.Factory("deezer") { Fake() }), singletons = listOf(com.xlollx.songport.providers.LocalFilesProvider))
        env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("deezer"), connectorsInit = true) }
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() { server.stop(0); runner.stop(); installServerConnectors() }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun post(path: String, vararg f: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(f.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") })).build(), HttpResponse.BodyHandlers.ofString())
    private val key by lazy { "Bearer " + Api.newToken(env) }
    private fun api(method: String, path: String, body: String = ""): Pair<Int, JsonObject> = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", key).method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString(),
    ).let { it.statusCode() to Json.parseToJsonElement(it.body()).jsonObject }
    private fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content
    private fun update(text: String) = UniversalLink.parse(Regex("https://trackhop\\.org/open#[A-Za-z0-9_-]+").find(text)!!.value)!!.update
    private val page = "/playlists/deezer/10"
    private val updates = "services/deezer/playlists/10/updates"
    private fun awaitSongs(vararg n: Int) {
        val want = n.map { titles[it] }.sorted()
        repeat(200) { if (lists["new Mix"]?.map { it.title }?.sorted() == want) return; Thread.sleep(50) }
        assertEquals(want, lists["new Mix"]?.map { it.title }?.sorted())
    }

    @Test fun theLinkIsAnOrdinaryOneUntilItIsTurnedOn() {
        val before = get("$page?send=1")
        assertTrue(before.contains("name=\"action\" value=\"tell\""))
        assertNull(update(before))
        assertEquals("false", api("GET", updates).second.s("on"))
        post(page, "action" to "tell")
        val card = get("$page?send=1")
        assertEquals(1, update(card)!!.number)
        assertTrue("shared or copied, it counts as sent", card.contains("action:&#39;told&#39;") || card.contains("action:'told'"))
        assertEquals("looking at it sends nothing", 0, LinkUpdates.of(env, "deezer", "10")!!.number)
        assertEquals(200, post(page, "action" to "told", "number" to "1", "with" to "").statusCode())
        assertEquals(1, LinkUpdates.of(env, "deezer", "10")!!.number)
        post(page, "action" to "untell")
        assertNull(update(get("$page?send=1")))
    }

    @Test fun aChangeIsOfferedWithTheMessageReady() {
        assertEquals(200, api("POST", updates, """{"sent":true}""").first)
        lists.getValue("10").apply { add(t(2)); removeIf { it.id == "s0" } }
        // Read again by any page or sync: here, as the playlist's page does.
        LinkUpdates.note(env, "deezer", "10", "Mix", lists.getValue("10").toList())
        val news = get(PlaylistNews.PATH)
        assertTrue(news, news.contains(env.text("linkup_kind")))
        assertTrue(news.contains("Copper Moon") && news.contains("Tall Grass"))
        assertEquals(2, update(news)!!.number)
        val id = PlaylistNotices.entries(env).single { it.kind == PlaylistNotices.Kind.SENT }.id
        assertEquals(200, post(PlaylistNews.PATH, "action" to "told", "id" to id, "number" to "2").statusCode())
        assertEquals(2, LinkUpdates.of(env, "deezer", "10")!!.number)
        val m = api("GET", updates).second
        assertEquals("true" to "2", m.s("sent") to m.s("number"))
        assertTrue(m.getValue("messages").jsonArray.single().jsonPrimitive.content.startsWith("Mix: + 1, − 1\n"))
    }

    @Test fun theLinkPastedMakesACopyAndTheNextOneUpdatesIt() {
        val from = ServerEnv(tmp.newFolder("other"), Strings.load(null), "http://127.0.0.1")
        fun send(vararg n: Int): String = LinkUpdates.prepare(from, LinkUpdates.of(from, "x", "p") ?: LinkUpdates.start(from, "x", "p", "Mix"), n.map(::t))!!.also { LinkUpdates.commit(from, it) }.texts().single()
        val first = send(0, 1)
        // The services added are one list for the process: the other Trackhop's store has just emptied it.
        Providers.configure(emptyMap(), connectors = listOf("deezer"))
        val asks = post("/tools/songs", "text" to first).body()
        assertTrue(asks, asks.contains("name=\"step\" value=\"keep\"") && asks.contains("<option value=\"deezer\" selected>"))
        assertTrue("nothing yet", env.store.data.jobs.isEmpty())
        assertTrue(post("/tools/songs", "text" to first, "step" to "keep", "to" to "deezer").headers().firstValue("Location").orElse("").startsWith("/syncs/"))
        awaitSongs(0, 1)
        val second = send(1, 3)
        val said = api("POST", "links", """{"link":${kotlinx.serialization.json.JsonPrimitive(second)}}""").second
        assertEquals("update" to "false", said.s("state") to said.s("done"))
        val shown = post("/tools/songs", "text" to second).body()
        assertTrue(shown.contains("Harbour Lights") && shown.contains("name=\"step\" value=\"update\""))
        assertEquals(302, post("/tools/songs", "text" to second, "step" to "update").statusCode().let { if (it in 300..399) 302 else it })
        awaitSongs(1, 3)
        assertEquals("same", api("POST", "links", """{"link":${kotlinx.serialization.json.JsonPrimitive(second)}}""").second.s("state"))
        assertEquals(400, api("POST", "links", """{"link":"hello"}""").first)
        // "Only its songs": the page of any text.
        assertFalse(post("/tools/songs", "text" to second, "step" to "look").body().contains("name=\"step\" value=\"update\""))
        assertNotNull(LinkUpdates.copies(env).single())
    }

    /** What the page's buttons send, as the page has it. */
    private fun told(html: String): Array<Pair<String, String>> {
        val script = html.replace("&#39;", "'").substringAfter("new URLSearchParams({").substringBefore("})")
        return Regex("(\\w+):'([^']*)'").findAll(script).map { it.groupValues[1] to it.groupValues[2] }.toList().toTypedArray()
    }

    /** The playlist changed between the page and the click: what went out is what the page showed. */
    @Test fun whatCountsAsSentIsWhatThePageShowed() {
        fun n(i: Int) = Track("n$i", "Number $i of the long list", listOf("Paper Owls $i"))
        lists["10"] = CopyOnWriteArrayList((1..600).map(::n))
        post(page, "action" to "tell")
        val card = get("$page?send=1")
        lists.getValue("10").apply { removeIf { it.id == "n1" }; add(n(601)) }
        assertEquals(200, post(page, *told(card)).statusCode())
        lists.getValue("10").add(n(602))
        val m = api("GET", updates).second
        assertEquals("both that came and the one that went", 2 to 1, m.getValue("came").jsonArray.size to m.getValue("went").jsonArray.size)
    }

    /** Copied with the keyboard, or scanned: the next list has another number all the same. */
    @Test fun anAddressCopiedByHandIsFollowedByANewNumber() {
        post(page, "action" to "tell")
        assertEquals(1, update(get("$page?send=1"))!!.number)
        lists.getValue("10").add(t(2))
        assertEquals(2, update(get("$page?send=1"))!!.number)
    }

    /** A service that lists less than it counts: a link of that would tell everybody that songs left. */
    @Test fun aPlaylistNotGivenWholeMakesNoMessage() {
        val before = com.xlollx.songport.sync.shrinkRereadMs
        com.xlollx.songport.sync.shrinkRereadMs = 0
        try {
            post(page, "action" to "tell")
            short = 40
            val card = get("$page?send=1")
            assertFalse("no link of it", card.contains(UniversalLink.BASE + "#"))
            assertTrue(card.contains("href=\"$page?send=1#send\""))
            assertEquals(502, api("GET", updates).first)
            short = 0
            assertEquals(1, update(get("$page?send=1"))!!.number)
        } finally { com.xlollx.songport.sync.shrinkRereadMs = before }
    }

    /** The same songs in another order: that is asked too. */
    @Test fun onlyTheOrderIsAskedToo() {
        val from = ServerEnv(tmp.newFolder("other"), Strings.load(null), "http://127.0.0.1")
        fun send(vararg n: Int): String = LinkUpdates.prepare(from, LinkUpdates.of(from, "x", "p") ?: LinkUpdates.start(from, "x", "p", "Mix"), n.map(::t))!!.also { LinkUpdates.commit(from, it) }.texts().single()
        val first = send(0, 1)
        Providers.configure(emptyMap(), connectors = listOf("deezer"))
        post("/tools/songs", "text" to first, "step" to "keep", "to" to "deezer")
        awaitSongs(0, 1)
        // The person had it already: nothing to add.
        com.xlollx.songport.providers.LocalFilesProvider.let { f -> val c = LinkUpdates.copies(env).single(); f.update(env, f.planUpdate(env, c.file, "Mix", com.xlollx.songport.sync.FileUpdate.Read(f.songs(env, c.file) + t(2)))) }
        val second = send(0, 1, 2)
        val asks = post("/tools/songs", "text" to second).body()
        assertEquals("looking changes nothing", 1, LinkUpdates.copies(env).single().number)
        assertTrue(asks.contains("name=\"step\" value=\"update\""))
        assertEquals("update" to "false", api("POST", "links", """{"link":${kotlinx.serialization.json.JsonPrimitive(second)}}""").second.let { it.s("state") to it.s("done") })
        assertEquals(1, LinkUpdates.copies(env).single().number)
        post("/tools/songs", "text" to second, "step" to "update")
        assertEquals(2, LinkUpdates.copies(env).single().number)
    }
}
