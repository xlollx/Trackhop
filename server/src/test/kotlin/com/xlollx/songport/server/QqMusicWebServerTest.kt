package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.ytmbridge.BridgeNet
import com.xlollx.songport.ytmbridge.QqMusicWebClient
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
 * QQ Music on the server: the app's web client (compiled from :bridge) with the session of a browser.
 * Every request goes to a local stub through the client's own hook, never to QQ Music; what is inside
 * the calls is pinned by the app's contract test. Made-up values throughout.
 */
class QqMusicWebServerTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var stub: HttpServer
    private val seen: MutableList<Pair<String, String?>> = Collections.synchronizedList(ArrayList())
    @Volatile private var answer: (String) -> String = { site(it) }
    private val session = "Q_H_L_" + "a1B2".repeat(20)

    @Before fun start() {
        stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        stub.createContext("/") { ex ->
            val method = Regex("\"method\":\"(\\w+)\"").find(ex.requestBody.readBytes().toString(Charsets.UTF_8))?.groupValues?.get(1) ?: ex.requestURI.path
            seen += method to ex.requestHeaders.getFirst("Cookie")
            val bytes = answer(method).toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        stub.start()
        val port = stub.address.port
        BridgeNet.interceptor = Interceptor { chain ->
            val u = chain.request().url
            chain.proceed(chain.request().newBuilder().url(u.newBuilder().scheme("http").host("127.0.0.1").port(port).build()).build())
        }
        QqMusicWebClient.gapMs = 0; QqMusicWebClient.writeGapMs = 0
    }

    @After fun stop() {
        QqMusicWebClient.gapMs = 400; QqMusicWebClient.writeGapMs = 1_500
        BridgeNet.interceptor = null
        stub.stop(0)
    }

    private fun site(method: String): String = when (method) {
        "GetPlaylistByUin" -> """{"code":0,"req_0":{"code":0,"data":{"total":2,"bFinish":true,"v_playlist":[{"tid":9001,"dirId":201,"dirName":"Liked","songNum":1},
            {"tid":9002,"dirId":5,"dirName":"Mine","songNum":2,"dirPicUrl":"https://y.example/a.jpg"}]}}}"""
        "GetLoginUserInfo" -> """{"code":0,"req_0":{"code":0,"data":{"info":{"nick":"Listener"}}}}"""
        "uniform_get_Dissinfo" -> """{"code":0,"req_0":{"code":0,"data":{"total_song_num":2,"songlist":[{"id":11,"name":"One","singer":[{"name":"A"}],"interval":180},{"id":12,"name":"Two","singer":[{"name":"B"}],"interval":190}]}}}"""
        "DoSearchForQQMusicDesktop" -> """{"code":0,"req_0":{"code":0,"data":{"body":{"song":{"list":[{"id":21,"name":"Found","singer":[{"name":"A"}],"interval":180}]}}}}}"""
        else -> """{"code":0,"req_0":{"code":0,"data":{}}}"""
    }

    private fun env() = ServerEnv(tmp.root, Strings.load(null), "http://localhost:8080")
    private fun failure(block: suspend () -> Unit): Throwable? = runCatching { runBlocking { block() } }.exceptionOrNull()

    @Test fun aPasteWithoutTheSessionIsRefusedBeforeAnyCall() {
        val env = env()
        val p = QqMusicWebServerProvider()
        val e = failure { p.connect(env, "uin=123; pgv_pvid=1", null) }
        assertTrue("$e", e is ProviderException && e.message!!.contains("qm_keyst"))
        assertFalse(p.isConnected(env))
        assertTrue(seen.isEmpty())
    }

    @Test fun aPastedSessionIsCheckedKeptAndUsed() {
        val env = env()
        val p = QqMusicWebServerProvider()
        runBlocking { p.connect(env, "pgv_pvid=1; uin=123; qm_keyst=$session", null) }
        assertEquals("Listener", p.accountName(env))
        assertEquals("only the cookies the calls need", "qm_keyst=$session; uin=123", seen.first().second)
        val lists = runBlocking { p.playlists(env) }
        assertEquals(listOf("9002"), lists.map { it.id })
        assertEquals("https://y.example/a.jpg", lists.single().imageUrl)
        assertEquals(listOf("One", "Two"), runBlocking { p.tracks(env, "9002") }.map { it.title })
        assertEquals(listOf("21"), runBlocking { p.search(env, Track("x", "Found", artists = listOf("A"))) }.map { it.id })
    }

    @Test fun whatQqMusicDoesNotListAfterAnAdditionIsRefused() {
        val env = env()
        val p = QqMusicWebServerProvider()
        runBlocking { p.connect(env, "uin=123; qm_keyst=$session", null) }
        val e = failure { p.addTracks(env, "9002", listOf(Track("11", "One"), Track("31", "New"))) } as TracksRefused
        assertEquals(setOf("31"), e.refused.keys)
        assertEquals(setOf("11"), e.present)
    }

    @Test fun anEndedSessionSaysToSignInAgain() {
        val env = env()
        val p = QqMusicWebServerProvider()
        runBlocking { p.connect(env, "uin=123; qm_keyst=$session", null) }
        answer = { """{"code":0,"req_0":{"code":1000}}""" }
        val e = failure { p.playlists(env) }
        assertTrue("$e", e is ProviderException && e.message!!.contains("sign in again"))
    }

    @Test fun theConnectorIsOfferedAsUnofficialWithItsCookieForm() {
        installServerConnectors()
        val env = ServerEnv(tmp.newFolder("web"), Strings.load(null), "https://songport.example.org")
        val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        try {
            val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
            val page = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}/connectors/qqmusic_web")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
            assertTrue(page.contains("""action="/connectors/qqmusic_web/connect""""))
            assertTrue(page.contains("qm_keyst") && page.contains("QQ Music may refuse the changes"))
        } finally { server.stop(0) }
    }
}
