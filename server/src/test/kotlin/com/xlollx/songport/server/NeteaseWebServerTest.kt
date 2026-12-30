package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.ytmbridge.BridgeNet
import com.xlollx.songport.ytmbridge.NeteaseWebClient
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
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

/**
 * NetEase Cloud Music on the server: the app's web client (compiled from :bridge) with the session of
 * a browser, and the notice about suspended accounts that comes before any way to sign in. Every
 * request goes to a local stub through the client's own hook, never to NetEase; what is inside the
 * calls is pinned by the app's contract test. Made-up values throughout.
 */
class NeteaseWebServerTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var stub: HttpServer
    private val seen: MutableList<Pair<String, String?>> = Collections.synchronizedList(ArrayList())
    @Volatile private var answer: (String) -> String = { site(it) }
    private val session = "sess" + "a1B2".repeat(30)

    @Before fun start() {
        stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        stub.createContext("/") { ex ->
            ex.requestBody.readBytes()
            seen += ex.requestURI.path to ex.requestHeaders.getFirst("Cookie")
            val bytes = answer(ex.requestURI.path).toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        stub.start()
        val port = stub.address.port
        BridgeNet.interceptor = Interceptor { chain ->
            val u = chain.request().url
            chain.proceed(chain.request().newBuilder().url(u.newBuilder().scheme("http").host("127.0.0.1").port(port).build()).build())
        }
        NeteaseWebClient.gapMs = 0; NeteaseWebClient.writeGapMs = 0; NeteaseWebClient.release()
    }

    @After fun stop() {
        NeteaseWebClient.gapMs = 600; NeteaseWebClient.writeGapMs = 4_000; NeteaseWebClient.release()
        BridgeNet.interceptor = null
        stub.stop(0)
    }

    private fun site(path: String): String = when (path) {
        "/weapi/nuser/account/get" -> """{"code":200,"profile":{"userId":42,"nickname":"Listener"}}"""
        "/weapi/user/playlist" -> """{"code":200,"more":false,"playlist":[{"id":500,"name":"Liked","specialType":5,"trackCount":1,"creator":{"userId":42}},
            {"id":501,"name":"Mine","trackCount":2,"coverImgUrl":"https://p1.example/a.jpg","creator":{"userId":42}}]}"""
        "/weapi/v6/playlist/detail" -> """{"code":200,"playlist":{"trackCount":2,"trackIds":[{"id":11},{"id":12}]}}"""
        "/weapi/v3/song/detail" -> """{"code":200,"songs":[{"id":11,"name":"One","ar":[{"name":"A"}],"dt":180000},{"id":12,"name":"Two","ar":[{"name":"B"}],"dt":190000}]}"""
        "/api/cloudsearch/pc" -> """{"code":200,"result":{"songs":[{"id":21,"name":"Found","ar":[{"name":"A"}],"dt":180000}]}}"""
        else -> """{"code":200}"""
    }

    private fun env() = ServerEnv(tmp.root, Strings.load(null), "http://localhost:8080")
    private fun failure(block: suspend () -> Unit): Throwable? = runCatching { runBlocking { block() } }.exceptionOrNull()

    @Test fun aPasteWithoutTheSessionIsRefusedBeforeAnyCall() {
        val env = env()
        val p = NeteaseWebServerProvider()
        val e = failure { p.connect(env, "MUSIC_A=visitor; __csrf=c", null) }
        assertTrue("$e", e is ProviderException && e.message!!.contains("MUSIC_U"))
        assertFalse(p.isConnected(env))
        assertTrue(seen.isEmpty())
    }

    @Test fun aPastedSessionIsCheckedKeptAndUsed() {
        val env = env()
        val p = NeteaseWebServerProvider()
        runBlocking { p.connect(env, "_ntes=1; MUSIC_U=$session; __csrf=c5rf", null) }
        assertEquals("Listener", p.accountName(env))
        assertEquals("only the two cookies the calls need", "MUSIC_U=$session; __csrf=c5rf", seen.single().second)
        val lists = runBlocking { p.playlists(env) }
        assertEquals(listOf("501"), lists.map { it.id })
        assertEquals("https://p1.example/a.jpg", lists.single().imageUrl)
        assertEquals(listOf("One", "Two"), runBlocking { p.tracks(env, "501") }.map { it.title })
        seen.clear()
        assertEquals(listOf("21"), runBlocking { p.search(env, Track("x", "Found", artists = listOf("A"))) }.map { it.id })
        assertEquals("a search is not the account's", listOf("/api/cloudsearch/pc" to null), seen.toList())
    }

    @Test fun whatNetEaseDoesNotListAfterAnAdditionIsRefused() {
        val env = env()
        val p = NeteaseWebServerProvider()
        runBlocking { p.connect(env, "MUSIC_U=$session", null) }
        val e = failure { p.addTracks(env, "501", listOf(Track("11", "One"), Track("31", "New"))) } as TracksRefused
        assertEquals(setOf("31"), e.refused.keys)
        assertEquals(setOf("11"), e.present)
    }

    @Test fun anEndedSessionSaysToSignInAgain() {
        val env = env()
        val p = NeteaseWebServerProvider()
        runBlocking { p.connect(env, "MUSIC_U=$session", null) }
        answer = { """{"code":301}""" }
        val e = failure { p.playlists(env) }
        assertTrue("$e", e is ProviderException && e.message!!.contains("sign in again"))
    }

    /** NetEase suspends accounts: nothing to sign in with is shown, and none is taken, before that is read and accepted; asked again after a sign-out. */
    @Test fun theRiskIsAcceptedBeforeAnyWayToSignIn() {
        installServerConnectors()
        val env = ServerEnv(tmp.newFolder("web"), Strings.load(null), "https://songport.example.org")
        val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
            val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
            fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
            fun post(path: String, form: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString()).statusCode()
            val form = """action="/connectors/netease_web/connect""""
            val accept = """action="/connectors/netease_web/risk-accept""""
            get("/connectors/netease_web").let { assertTrue(accept in it && "suspend accounts" in it); assertFalse(form in it) }
            post("/connectors/netease_web/connect", "cookies=MUSIC_U%3D$session")
            assertTrue("a form sent past the notice reaches nobody", seen.isEmpty())
            post("/connectors/netease_web/risk-accept", "")
            assertTrue("not accepted without the tick", RiskNotice.asks(env, NeteaseWebServerProvider()))
            post("/connectors/netease_web/risk-accept", "understood=on")
            get("/connectors/netease_web").let { assertTrue(form in it); assertFalse(accept in it) }
            NeteaseWebServerProvider().disconnect(env)
            assertTrue(accept in get("/connectors/netease_web"))
        } finally { server.stop(0) }
    }
}
