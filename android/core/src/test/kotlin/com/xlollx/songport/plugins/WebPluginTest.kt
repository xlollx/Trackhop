package com.xlollx.songport.plugins

import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/** A token vault in memory. */
internal class MemoryVault : TokenVault {
    val map = HashMap<String, Tokens>()
    override fun get(providerId: String) = map[providerId]
    override fun set(providerId: String, tokens: Tokens) { map[providerId] = tokens }
    override fun clear(providerId: String) { map.remove(providerId) }
    override fun ids() = map.keys.toSet()
}

/** Manifests with every field the runtime looks at. */
internal object WebManifests {
    fun of(
        id: String = "org.example.music",
        capabilities: String = """"playlists": true, "links": true, "search": true, "write": true""",
        auth: String = """{"type": "none"}""",
        web: String = """{"base": "https://music.example.org/v1"}""",
        official: Boolean = true,
        play: Boolean = false,
        version: String = "1.0.0",
        patterns: String = """["https://music.example.org/p/*"]""",
    ): PluginManifest {
        val text = """
            {"manifest": 1, "id": "$id", "kind": "web", "name": "Music", "version": "$version", "description": "Test plugin.",
             "author": "Tests", "license": "MIT", "source": "https://github.com/example/music", "official": $official, "play": $play,
             ${if (!official) "\"notice\": \"Unofficial.\"," else ""}
             "minAppVersion": {"android": "2.4.0", "desktop": "2.4.0", "docker": "2.4.0"},
             "capabilities": {$capabilities}, ${if ("\"links\": true" in capabilities) "\"urlPatterns\": $patterns," else ""}
             "auth": $auth, "web": $web}
        """.trimIndent()
        return when (val p = PluginManifests.parse(text)) {
            is PluginManifests.Parsed.Ok -> p.manifest
            is PluginManifests.Parsed.Invalid -> throw AssertionError(p.problems.toString())
        }
    }
}

class WebPluginTest {
    private val server = MockWebServer()
    private val dir: File = Files.createTempDirectory("webplugins").toFile()
    private val vault = MemoryVault()
    private val store = PluginStore(dir, vault, clock = { 1_000L })
    private var now = 1_800_000_000_000L
    private val lines = mutableListOf<String>()
    private val plugins = WebPlugins(store, full, PluginNet.forTests(), { synchronized(lines) { lines += it } }) { now }
    private val full get() = PluginPolicy(PluginCatalog.Channel.FULL, anyWebByUrl = true, PluginPlatform.ANDROID, "2.4.0")
    private val answers = HashMap<String, MockResponse>()
    private val requests = mutableListOf<RecordedRequest>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(requests) { requests += request }
                val path = request.requestUrl!!.encodedPath.removePrefix("/v1/") + (request.requestUrl!!.encodedQuery?.let { "?$it" } ?: "")
                return answers[path] ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun tearDown() { server.shutdown(); dir.deleteRecursively() }

    private val base get() = server.url("/v1").toString().trimEnd('/')

    private fun json(text: String) = MockResponse().setBody(text).setHeader("Content-Type", "application/json")

    private fun install(m: PluginManifest = WebManifests.of(), granted: Set<Capability> = m.capabilities, key: String? = null): WebPlugins.WebPlugin {
        store.install(PluginInstaller.Candidate(m, base, listed = true), granted, key)
        return plugins.client(m.id)
    }

    private suspend fun failsWith(kind: PluginCallException.Kind, block: suspend () -> Unit) {
        try {
            block()
            fail("expected $kind")
        } catch (e: PluginCallException) {
            assertEquals(e.message, kind, e.kind)
        }
    }

    @Test fun playlistsAndPagesAreReadFieldByField() = runBlocking {
        val p = install()
        answers["playlists.json"] = json("""{"playlists": [{"id": "jazz", "name": "Jazz ‮evil", "count": 3, "owned": true}, {"id": "", "name": "no id"}, {"name": "x"}, "text"]}""")
        val lists = p.playlists()
        assertEquals(1, lists.size)
        assertEquals("jazz", lists[0].id)
        assertEquals("direction characters removed", "Jazz evil", lists[0].name)
        assertEquals(3, lists[0].trackCount)
        answers["playlist/jazz.json"] = json("""{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [
            {"id": "1", "title": "So What", "artists": ["Miles Davis"], "album": "Kind of Blue", "durationMs": 562000, "isrc": "usrc15900000", "explicit": false},
            {"id": "2", "title": "Bad duration", "artists": [], "durationMs": "long", "isrc": "nope"}], "next": "playlist/jazz-2.json"}""")
        answers["playlist/jazz-2.json"] = json("""{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [{"id": "4", "title": "Blue in Green", "artists": ["Miles Davis", "Bill Evans"]}]}""")
        val (playlist, tracks) = p.playlistAll("jazz")
        assertEquals("Jazz", playlist.name)
        assertEquals(listOf("1", "2", "4"), tracks.map { it.id })
        assertEquals("USRC15900000", tracks[0].isrc)
        assertEquals(562_000L, tracks[0].durationMs)
        assertEquals(0L, tracks[1].durationMs)
        assertNull(tracks[1].isrc)
        // A track that cannot be read is an error, on any page, and never a shorter playlist.
        for (track in listOf("""{"id": "3", "artists": ["No title"]}""", """{"title": "No id", "artists": []}""", """{"id": "3", "title": "No artists"}""", "\"text\"", "null")) {
            answers["playlist/jazz-2.json"] = json("""{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [{"id": "4", "title": "Blue in Green", "artists": []}, $track]}""")
            failsWith(PluginCallException.Kind.BAD_ANSWER) { p.playlistAll("jazz") }
        }
        // A playlist id goes into one path segment, encoded.
        answers["playlist/a%2Fb%3F.json"] = json("""{"playlist": {"id": "a/b?", "name": "Odd"}, "tracks": []}""")
        failsWith(PluginCallException.Kind.NOT_ALLOWED) { p.playlist("a/b?") }
        answers["playlist/a%20b%3F.json"] = json("""{"playlist": {"id": "a b?", "name": "Odd"}, "tracks": []}""")
        assertEquals("Odd", p.playlist("a b?").playlist.name)
    }

    /** One line stays one line, and what words and emoji are written with stays. */
    @Test fun invisibleCharactersAreTakenOutOfTheAnswersTexts() = runBlocking {
        val p = install()
        answers["playlists.json"] = json("""{"playlists": [{"id": "a", "name": "Good\u2028Checked\u200b\ufeff"}, {"id": "b", "name": "می‌خواهم 👩‍🎤"}]}""")
        assertEquals(listOf("GoodChecked", "می‌خواهم 👩‍🎤"), p.playlists().map { it.name })
    }

    @Test fun nextPagesStayUnderThePluginsAddress() = runBlocking {
        val p = install()
        for (next in listOf("../x.json", "playlist/../../x.json", "/v1/x.json", "https://elsewhere.example.org/x.json", "//elsewhere.example.org/x", "x.json#frag", "a\\b")) {
            answers["playlist/jazz.json"] = json("""{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [], "next": ${kotlinx.serialization.json.JsonPrimitive(next)}}""")
            failsWith(PluginCallException.Kind.BAD_ANSWER) { p.playlist("jazz") }
        }
        assertEquals("$base/playlist/jazz.json?page=2", PluginData.nextUrl(base, "playlist/jazz.json?page=2"))
        // A page that points to itself is an error, not a loop and not a list that ends there.
        answers["playlist/jazz.json"] = json("""{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [{"id": "1", "title": "t", "artists": []}], "next": "playlist/jazz.json"}""")
        failsWith(PluginCallException.Kind.BAD_ANSWER) { p.playlistAll("jazz") }
    }

    @Test fun aPlaylistIsWholeOrAnError() = runBlocking {
        val p = install()
        fun page(n: Int, next: Boolean) = json("""{"playlist": {"id": "jazz", "name": "Jazz"}, "tracks": [{"id": "$n", "title": "t", "artists": []}]${if (next) """, "next": "playlist/jazz-${n + 1}.json"""" else ""}}""")
        answers["playlist/jazz.json"] = page(1, next = true)
        answers["playlist/jazz-2.json"] = page(2, next = true)
        answers["playlist/jazz-3.json"] = page(3, next = false)
        assertEquals(listOf("1", "2", "3"), p.playlistAll("jazz", maxTracks = 3).second.map { it.id })
        // One song too many: a shorter list would look like songs taken out.
        failsWith(PluginCallException.Kind.BAD_ANSWER) { p.playlistAll("jazz", maxTracks = 2) }
    }

    @Test fun nothingIsAskedWithoutTheUsersConsent() = runBlocking {
        val p = install(granted = setOf(Capability.PLAYLISTS))
        failsWith(PluginCallException.Kind.NOT_ALLOWED) { p.search(Track("x", "Title", listOf("A"))) }
        failsWith(PluginCallException.Kind.NOT_ALLOWED) { p.create("New") }
        failsWith(PluginCallException.Kind.NOT_ALLOWED) { p.resolve("https://music.example.org/p/1") }
        store.setEnabled(p.id, false)
        failsWith(PluginCallException.Kind.OFF) { p.playlists() }
        store.remove(p.id)
        failsWith(PluginCallException.Kind.NOT_INSTALLED) { p.playlists() }
        assertTrue("no request went out", requests.isEmpty())
    }

    /** The data folder of a build that adds any plugin, opened by a store build. */
    @Test fun aStoreBuildCallsOnlyThePluginsItWouldAdd() = runBlocking {
        answers["playlists.json"] = json("""{"playlists": []}""")
        fun put(id: String, listed: Boolean, play: Boolean, official: Boolean = true) =
            store.install(PluginInstaller.Candidate(WebManifests.of(id = id, play = play, official = official), base, listed), setOf(Capability.PLAYLISTS))
        put("org.example.listed", listed = true, play = true)
        put("org.example.notforstores", listed = true, play = false)
        put("org.example.unofficial", listed = true, play = false, official = false)
        put("org.example.byaddress", listed = false, play = true)
        val ids = store.all().map { it.id }
        fun with(policy: PluginPolicy) = WebPlugins(store, policy, PluginNet.forTests()) { now }
        for (id in ids) with(full).client(id).playlists()
        requests.clear()
        val storeBuild = with(full.copy(channel = PluginCatalog.Channel.STORE, anyWebByUrl = false))
        storeBuild.client("org.example.listed").playlists()
        for (id in ids - "org.example.listed") failsWith(PluginCallException.Kind.OFF) { storeBuild.client(id).playlists() }
        assertEquals("nothing went out for the others", 1, requests.size)
        assertEquals("and nothing is lost for the build that uses them", ids, store.all().map { it.id })
    }

    @Test fun onlyDeclaredLinksAreSent() = runBlocking {
        val p = install()
        failsWith(PluginCallException.Kind.NOT_MATCHING) { p.resolve("https://other.example.org/p/1") }
        failsWith(PluginCallException.Kind.NOT_MATCHING) { p.resolve("https://music.example.org/private/1") }
        failsWith(PluginCallException.Kind.NOT_MATCHING) { p.resolve("https://user:pw@music.example.org/p/1") }
        assertTrue(requests.isEmpty())
        answers["resolve"] = json("""{"track": {"id": "9", "title": "One", "artists": ["A"]}}""")
        val r = p.resolve("http://music.example.org/p/9#x")
        assertEquals("9", (r as PluginResolved.OfTrack).track.id)
        assertEquals("""{"url":"https://music.example.org/p/9"}""", requests.single().body.readUtf8())
        // What follows the "?" goes too, whoever shared the link in it: the consent sheet says "each one whole" (plugins24_cap_links).
        p.resolve("https://music.example.org/p/9?si=9f8e7d&utm_source=mario")
        assertEquals("""{"url":"https://music.example.org/p/9?si=9f8e7d&utm_source=mario"}""", requests.last().body.readUtf8())
        answers["resolve"] = json("""{"playlist": {"id": "p", "name": "P"}, "tracks": [{"id": "1", "title": "t", "artists": []}]}""")
        assertEquals(1, (p.resolve("https://music.example.org/p/1") as PluginResolved.OfPlaylist).page.tracks.size)
    }

    @Test fun searchAndWriteSendTheContractsBodies() = runBlocking {
        val p = install()
        answers["search"] = json("""{"tracks": [{"id": "s1", "title": "So What", "artists": ["Miles Davis"]}]}""")
        val found = p.search(Track("src", "So What", listOf("Miles Davis"), album = "Kind of Blue", durationMs = 562_000, isrc = "USRC15900000"))
        assertEquals("s1", found.single().id)
        assertEquals("""{"title":"So What","artists":["Miles Davis"],"album":"Kind of Blue","durationMs":562000,"isrc":"USRC15900000","limit":5}""", requests.last().body.readUtf8())
        assertEquals("application/json; charset=utf-8", requests.last().getHeader("Content-Type"))
        answers["create"] = json("""{"playlist": {"id": "new", "name": "New", "owned": true}}""")
        assertEquals("new", p.create("New", "From Trackhop").id)
        answers["add"] = json("{}")
        p.add("new", (1..150).map { "t$it" })
        val adds = requests.filter { it.path == "/v1/add" }
        assertEquals("in chunks of 100", 2, adds.size)
        assertTrue(adds[0].body.readUtf8().startsWith("""{"playlist":"new","tracks":["t1","t2""""))
    }

    @Test fun theKeyGoesInItsHeaderOnlyAndNeverInTheLog() = runBlocking {
        val m = WebManifests.of(auth = """{"type": "key", "label": "API key", "header": "X-Api-Key"}""")
        val p = install(m, key = "  s3cret-key  ")
        assertEquals("s3cret-key", vault.get("plugin:${m.id}")!!.accessToken)
        answers["playlists.json"] = json("""{"playlists": []}""")
        answers["search"] = json("""{"tracks": []}""")
        p.playlists()
        p.search(Track("x", "Secret Title", listOf("Secret Artist")))
        assertEquals("s3cret-key", requests[0].getHeader("X-Api-Key"))
        assertNull(requests[0].getHeader("Authorization"))
        assertNull("no cookies", requests[0].getHeader("Cookie"))
        assertEquals(2, lines.size)
        lines.forEach { line ->
            assertTrue(line, line.startsWith("plugin org.example.music "))
            listOf("s3cret", "Secret", base).forEach { assertFalse(line, it in line) }
        }
        val bearer = WebManifests.of(id = "org.example.bearer", auth = """{"type": "key", "label": "Token", "header": "Authorization", "scheme": "Bearer"}""")
        val b = install(bearer, key = "tok")
        b.playlists()
        assertEquals("Bearer tok", requests.last().getHeader("Authorization"))
        vault.clear("plugin:${bearer.id}")
        failsWith(PluginCallException.Kind.KEY_MISSING) { b.playlists() }
    }

    @Test fun badAnswersAndErrors() = runBlocking {
        val p = install()
        answers["playlists.json"] = json("""{"playlists": [], "playlists": []}""")
        failsWith(PluginCallException.Kind.BAD_ANSWER) { p.playlists() }
        answers["playlists.json"] = json("""[1, 2]""")
        failsWith(PluginCallException.Kind.BAD_ANSWER) { p.playlists() }
        answers["playlists.json"] = json("""{"playlists": [], }""")
        failsWith(PluginCallException.Kind.BAD_ANSWER) { p.playlists() }
        answers["playlists.json"] = json("""{"error": {"code": "quota", "message": "Too many requests\u0007 today"}}""").setResponseCode(429)
        try {
            p.playlists()
            fail()
        } catch (e: PluginCallException) {
            assertEquals(PluginCallException.Kind.REFUSED, e.kind)
            assertEquals(429, e.status)
            assertEquals("HTTP 429: Too many requests today", e.message)
        }
        answers["playlists.json"] = MockResponse().setResponseCode(302).setHeader("Location", "https://elsewhere.example.org/")
        failsWith(PluginCallException.Kind.NETWORK) { p.playlists() }
        answers["playlists.json"] = json("""{"playlists": [""" + (1..60_000).joinToString(",") { """{"id": "p$it", "name": "Playlist number $it"}""" } + "]}")
        failsWith(PluginCallException.Kind.NETWORK) { p.playlists() }
    }

    @Test fun repeatedFailuresPauseThePlugin() = runBlocking {
        val p = install()
        answers["playlists.json"] = MockResponse().setResponseCode(404)
        repeat(6) { failsWith(PluginCallException.Kind.REFUSED) { p.playlists() } }
        assertEquals("4xx answers are the plugin working", 0L, plugins.pausedUntil(p.id))
        answers["playlists.json"] = MockResponse().setResponseCode(503)
        repeat(WebPlugins.MAX_FAILURES) { failsWith(PluginCallException.Kind.REFUSED) { p.playlists() } }
        val asked = requests.size
        failsWith(PluginCallException.Kind.PAUSED) { p.playlists() }
        assertEquals("paused: not asked", asked, requests.size)
        assertEquals(now + WebPlugins.PAUSE_MS, plugins.pausedUntil(p.id))
        now += WebPlugins.PAUSE_MS + 1
        answers["playlists.json"] = json("""{"playlists": []}""")
        assertTrue(p.playlists().isEmpty())
    }

    @Test fun atMostFourCallsAtOnce() = runBlocking {
        val p = install()
        val inFlight = AtomicInteger()
        val most = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                most.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
                Thread.sleep(150)
                inFlight.decrementAndGet()
                return json("""{"playlists": []}""")
            }
        }
        (1..12).map { async { p.playlists() } }.awaitAll()
        assertTrue("at most ${WebPlugins.MAX_CALLS}, was ${most.get()}", most.get() in 1..WebPlugins.MAX_CALLS)
    }
}
