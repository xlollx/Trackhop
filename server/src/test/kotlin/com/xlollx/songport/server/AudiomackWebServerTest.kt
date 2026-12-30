package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.ytmbridge.AudiomackWebClient
import com.xlollx.songport.ytmbridge.BridgeNet
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

/**
 * Audiomack on the server: the app's web client (compiled from :bridge) with the two cookies the
 * site keeps, pasted. Every request goes to a local stub through the client's own hook, never to
 * Audiomack; the stub answers in the shapes of the app's contract test, with made-up values. The
 * site's consumer values are read from the stub's "page", as the client reads them from the site's.
 */
class AudiomackWebServerTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Seen(val host: String, val method: String, val path: String, val query: Map<String, String>, val body: String)
    private class Answer(val body: String, val code: Int = 200)

    private lateinit var stub: HttpServer
    private val seen: MutableList<Seen> = Collections.synchronizedList(ArrayList())
    @Volatile private var answer: (Seen) -> Answer? = { null }

    private val otoken = "tok" + "a1B2".repeat(8)
    private val osecret = "sec" + "c3D4".repeat(8)
    private val cookies = "theme=dark; otoken=$otoken; osecret=$osecret"

    @Before fun start() {
        stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        stub.createContext("/") { ex ->
            val s = Seen(
                host = ex.requestHeaders.getFirst("X-Test-Original-Host") ?: "", method = ex.requestMethod, path = ex.requestURI.path,
                query = ex.requestURI.rawQuery.orEmpty().split('&').filter { it.contains('=') }
                    .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") },
                body = ex.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            seen += s
            val a = answer(s) ?: Answer("not stubbed", 404)
            val bytes = a.body.toByteArray()
            ex.sendResponseHeaders(a.code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
        }
        stub.start()
        val port = stub.address.port
        BridgeNet.interceptor = Interceptor { chain ->
            val u = chain.request().url
            chain.proceed(chain.request().newBuilder().url(u.newBuilder().scheme("http").host("127.0.0.1").port(port).build()).header("X-Test-Original-Host", u.host).build())
        }
        AudiomackWebClient.gapMs = 0
        AudiomackWebClient.forgetAddresses()
    }

    @After fun stop() {
        AudiomackWebClient.gapMs = 400
        BridgeNet.interceptor = null
        stub.stop(0)
    }

    private fun env() = ServerEnv(tmp.root, Strings.load(null), "http://localhost:8080")
    private fun failure(block: suspend () -> Unit): Throwable? = runCatching { runBlocking { block() } }.exceptionOrNull()

    private fun audiomack(): (Seen) -> Answer? = { r ->
        when {
            r.host == "audiomack.com" && r.path == "/" -> Answer("""<script src="/_next/static/chunks/7919-x.js"></script>""")
            r.host == "audiomack.com" -> Answer("""let o={API_CONSUMER_SECRET:"stub-consumer-secret-0123",API_CONSUMER_KEY:"stub-web"};""")
            r.path == "/v1/user" -> Answer("""{"results":{"id":"42","name":"Listener","url_slug":"listener"}}""")
            r.path == "/v1/user/playlists/page/1" -> Answer("""{"results":[{"id":7001,"title":"Mine","url_slug":"mine","track_count":3,"artist":{"url_slug":"listener"}}]}""")
            r.path.startsWith("/v1/user/playlists/page/") -> Answer("""{"results":[]}""")
            r.path == "/v1/playlist/7001/track" && r.method == "POST" -> Answer("", 201)
            r.path == "/v1/livesearch" -> Answer("""{"results":[{"id":12,"type":"song","title":"Found","artist":"Someone","duration":"180","url_slug":"found","uploader":{"url_slug":"someone"}},{"id":13,"type":"album","title":"Nope"}]}""")
            else -> null
        }
    }

    @Test fun cookiesWithoutBothSessionCookiesAreRefusedBeforeAnyCall() {
        val env = env()
        val p = AudiomackWebServerProvider()
        for (pasted in listOf("otoken=$otoken", "osecret=$osecret", "theme=dark")) {
            val e = failure { p.connect(env, pasted, null) }
            assertTrue(pasted, e is ProviderException && e.message!!.contains("otoken and osecret"))
        }
        assertFalse(p.isConnected(env))
        assertTrue(seen.isEmpty())
    }

    @Test fun pastedCookiesAreCheckedStoredAndUsedWithASignedRequest() {
        answer = audiomack()
        val env = env()
        val p = AudiomackWebServerProvider()
        runBlocking { p.connect(env, cookies, null) }
        assertTrue(p.isConnected(env))
        assertEquals("Listener", p.accountName(env))
        // The first calls read the site's own values, then the account's page, signed.
        assertEquals(listOf("audiomack.com", "audiomack.com", "api.audiomack.com"), seen.map { it.host })
        val signed = seen.last()
        assertEquals("/v1/user", signed.path)
        assertEquals("stub-web", signed.query["oauth_consumer_key"])
        assertEquals(otoken, signed.query["oauth_token"])
        assertTrue(signed.query["oauth_signature"]!!.isNotEmpty())

        val lists = runBlocking { p.playlists(env) }
        assertEquals(listOf("7001"), lists.map { it.id })
        assertEquals(3, lists.single().trackCount)

        runBlocking { p.addTracks(env, "7001", listOf(Track("11", "One"), Track("12", "Two"))) }
        val adds = seen.filter { it.method == "POST" }
        assertEquals(listOf("11", "12"), adds.map { it.query["music_id"] })

        val found = runBlocking { p.search(env, Track("x", "Found", artists = listOf("Someone"))) }
        assertEquals(listOf("12"), found.map { it.id })
        assertEquals(180_000L, found.single().durationMs)
    }

    @Test fun anEndedSessionSaysToPasteFreshCookies() {
        answer = audiomack()
        val env = env()
        val p = AudiomackWebServerProvider()
        runBlocking { p.connect(env, cookies, null) }
        answer = { r -> if (r.host == "api.audiomack.com") Answer("""{"errorcode":1038,"message":"Unauthorized"}""", 401) else audiomack()(r) }
        val e = failure { p.playlists(env) }
        assertTrue(e is ProviderException && e.message!!.contains("sign in again") && e.message!!.contains("paste fresh cookies"))
    }

    @Test fun aSongAudiomackStillListsAfterItsRemovalIsSaid() {
        var songs = listOf("11", "12")
        var stuck = false
        answer = { r ->
            when {
                r.host != "api.audiomack.com" -> audiomack()(r)
                r.path.startsWith("/v1/user/playlists/page/") -> Answer(if (r.path.endsWith("/1")) """{"results":[{"id":7001,"title":"Mine","url_slug":"mine","artist":{"url_slug":"listener"}}]}""" else """{"results":[]}""")
                r.path == "/v1/playlist/listener/mine" -> Answer("""{"results":{"id":7001,"tracks":[${songs.joinToString(",") { """{"id":$it,"title":"Song $it","artist":"A"}""" }}]}}""")
                r.method == "DELETE" -> { if (!stuck) songs = songs - r.path.substringAfterLast('/'); Answer("", 204) }
                else -> audiomack()(r)
            }
        }
        val env = env()
        val p = AudiomackWebServerProvider()
        runBlocking { p.connect(env, cookies, null) }
        assertEquals(emptySet<String>(), runBlocking { p.removeTracksReportingKept(env, "7001", listOf(Track("11", "Song 11"))) })
        assertEquals(listOf("12"), songs)
        stuck = true
        assertEquals(setOf("12"), runBlocking { p.removeTracksReportingKept(env, "7001", listOf(Track("12", "Song 12"))) })
        val e = failure { p.removeTracks(env, "7001", listOf(Track("12", "Song 12"))) }
        assertTrue(e is ProviderException && "still lists" in e.message!!)
    }

    @Test fun aRefusedPasteStoresNothing() {
        answer = { r -> if (r.host == "api.audiomack.com") Answer("""{"errorcode":1038}""", 401) else audiomack()(r) }
        val env = env()
        val p = AudiomackWebServerProvider()
        val e = failure { p.connect(env, cookies, null) }
        assertTrue(e is ProviderException)
        assertFalse(p.isConnected(env))
    }

    @Test fun theConnectorIsOfferedAsUnofficialAlphaWithItsCookieForm() {
        val data = tmp.newFolder("web")
        installServerConnectors()
        val env = ServerEnv(data, Strings(emptyMap()), "https://songport.example.org")
        val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
            val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
            fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
            val add = get("/connectors/add?service=audiomack_web").body()
            assertTrue(add.contains("""<span class="badge">unofficial</span> <span class="alpha">experimental</span>"""))
            val page = get("/connectors/audiomack_web").body()
            assertTrue(page.contains("otoken") && page.contains("osecret"))
            assertTrue(page.contains("against Audiomack&#39;s terms") || page.contains("against Audiomack's terms"))
            assertTrue(page.contains("""action="/connectors/audiomack_web/connect""""))
        } finally { server.stop(0) }
    }

    /** 2.3: the playlist's picture the shared client reads goes on as the Playlist's cover. */
    @Test fun playlistsCarryTheirPicture() {
        answer = { r ->
            if (r.path == "/v1/user/playlists/page/1") Answer("""{"results":[{"id":7001,"title":"Mine","url_slug":"mine","track_count":3,"artist":{"url_slug":"listener"},
                "image":"https://assets.audiomack.com/listener/mine-275-275.jpg"},{"id":7002,"title":"Bare","track_count":0}]}""")
            else audiomack()(r)
        }
        val env = env()
        val p = AudiomackWebServerProvider()
        runBlocking { p.connect(env, cookies, null) }
        val lists = runBlocking { p.playlists(env) }
        assertEquals(listOf("https://assets.audiomack.com/listener/mine-275-275.jpg", null), lists.map { it.imageUrl })
    }
}
