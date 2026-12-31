package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.net.ServerHeaders
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** #135: the extra HTTP headers of a personal server behind an authenticating proxy, on its web page. */
class ExtraHeadersWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private val navidrome = MockWebServer()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        ServerHeaders.reset()
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        env.store.updateSettings { it.copy(connectors = listOf("subsonic", "jellyfin", "plex", "lastfm"), connectorsInit = true) }
        navidrome.start()
    }

    @After fun stop() { server.stop(0); navidrome.shutdown(); ServerHeaders.reset() }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, form: Map<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, Charsets.UTF_8) })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun HttpResponse<String>.location() = URLDecoder.decode(headers().firstValue("Location").orElse(""), Charsets.UTF_8)

    @Test fun theSignInFormsOfferTheField() {
        for (id in listOf("subsonic", "jellyfin", "plex")) {
            val page = get("/connectors/$id").body()
            assertTrue(id, Regex("""<textarea [^>]*name="headers"""").containsMatchIn(page))
        }
        // Subsonic's API key form and Jellyfin's Quick Connect have it too.
        assertEquals(2, Regex("""<textarea [^>]*name="headers"""").findAll(get("/connectors/subsonic").body()).count())
        assertEquals(2, Regex("""<textarea [^>]*name="headers"""").findAll(get("/connectors/jellyfin").body()).count())
        // A service read by user name only has no server, no proxy.
        assertFalse(get("/connectors/lastfm").body().contains("""name="headers""""))
    }

    @Test fun aSignInSendsThemAndKeepsThemWithTheAccount() {
        val ok = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""
        navidrome.enqueue(MockResponse().setBody(ok))
        val url = navidrome.url("/").toString().trimEnd('/')
        val r = post("/connectors/subsonic/connect", mapOf("url" to url, "user" to "me", "secret" to "pw", "headers" to "CF-Access-Client-Id: id.access\r\nCF-Access-Client-Secret: very-secret-1"))
        assertEquals(r.location(), "/connectors/subsonic?ok=Connected.", r.location())
        assertEquals("very-secret-1", navidrome.takeRequest().getHeader("CF-Access-Client-Secret"))
        assertEquals("CF-Access-Client-Id: id.access\nCF-Access-Client-Secret: very-secret-1", env.tokens.get("subsonic")!!.extra["headers"])
        // The page names them, never shows their values.
        val page = get("/connectors/subsonic").body()
        assertTrue(page, page.contains("CF-Access-Client-Id, CF-Access-Client-Secret"))
        assertFalse(page.contains("very-secret-1"))
        assertTrue(page.contains("""action="/connectors/subsonic/headers""""))
    }

    @Test fun badHeadersAreRefusedBeforeTheServerIsCalled() {
        val r = post("/connectors/jellyfin/connect", mapOf("url" to navidrome.url("/").toString(), "user" to "me", "secret" to "pw", "headers" to "X-Emby-Token: mine"))
        assertTrue(r.location(), r.location().startsWith("/connectors/jellyfin?err=login_headers_reserved"))
        assertEquals(0, navidrome.requestCount)
        assertNull(env.tokens.get("jellyfin"))
    }

    @Test fun aConnectedServersHeadersAreReplacedAndTakenAway() {
        env.tokens.set("subsonic", Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "https://music.example.org")))
        val set = post("/connectors/subsonic/headers", mapOf("headers" to "Authorization: Basic dXNlcjpwYXNz"))
        assertEquals("/connectors/subsonic?ok=Saved.", set.location())
        assertEquals("Authorization: Basic dXNlcjpwYXNz", env.tokens.get("subsonic")!!.extra["headers"])
        assertEquals(listOf("Authorization" to "Basic dXNlcjpwYXNz"), ServerHeaders.of("https://music.example.org"))
        assertTrue(post("/connectors/subsonic/headers", mapOf("headers" to "Bad Name: x")).location().contains("err=login_headers_invalid"))
        assertEquals("Authorization: Basic dXNlcjpwYXNz", env.tokens.get("subsonic")!!.extra["headers"])
        post("/connectors/subsonic/headers", mapOf("remove" to "1"))
        assertNull(env.tokens.get("subsonic")!!.extra["headers"])
        assertNull(ServerHeaders.of("https://music.example.org"))
        // A GET changes nothing.
        assertEquals(405, get("/connectors/subsonic/headers").statusCode())
    }

    @Test fun theDiagnosticsNeverShowTheValues() {
        env.tokens.set("subsonic", Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "https://music.example.org", "headers" to "X-Proxy-Key: proxy-key-31337")))
        env.log("subsonic", "the proxy echoed proxy-key-31337")
        val text = Diagnostics.clean(env, "line with proxy-key-31337", names = true)
        assertFalse(text, text.contains("proxy-key-31337"))
    }
}
