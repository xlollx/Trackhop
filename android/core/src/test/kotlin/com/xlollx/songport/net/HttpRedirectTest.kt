package com.xlollx.songport.net

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * The shared client's redirects ([Http.send], [Http.open]): followed by Trackhop itself, five at
 * most, the caller's credentials (headers and the address's own parameters) kept to the address
 * they are for. Two mock servers: another port is another address, and "localhost" another host
 * than "127.0.0.1".
 */
class HttpRedirectTest {
    private lateinit var a: MockWebServer
    private lateinit var b: MockWebServer

    /** What a connector sends: Jellyfin's and Emby's tokens, Plex's, an API key, a bearer, a cookie, a header of its own. */
    private val credentials = mapOf(
        "X-Emby-Token" to "emby-secret", "X-Emby-Authorization" to "MediaBrowser Token=\"emby-secret\"",
        "X-MediaBrowser-Token" to "mb-secret", "X-Plex-Token" to "plex-secret", "X-Api-Key" to "api-secret",
        "Authorization" to "Bearer bearer-secret", "Cookie" to "session=cookie-secret", "X-Gotify-Key" to "gotify-secret",
    )
    private val harmless = mapOf("User-Agent" to "Trackhop-test", "Accept" to "application/json", "Accept-Language" to "it-IT")

    /** Subsonic's sign-in (u, t, s), an API key and Plex's token in the address, and a parameter that is no credential. */
    private val query = "u=alice&t=26719a1196d2a940705a59634eb18eab&s=c19b2d&apiKey=subsonic-key-123&X-Plex-Token=plex-secret&api_key=jf-secret-123&f=json"

    @Before fun start() {
        a = MockWebServer().apply { start() }
        b = MockWebServer().apply { start() }
    }

    @After fun stop() {
        a.shutdown(); b.shutdown()
    }

    private fun MockWebServer.at(host: String, path: String): HttpUrl = url(path).newBuilder().host(host).build()
    private fun MockWebServer.next(): RecordedRequest = takeRequest(2, TimeUnit.SECONDS) ?: throw AssertionError("expected one more request")
    private fun redirect(code: Int, to: String) = MockResponse().setResponseCode(code).setHeader("Location", to)
    private fun ok(body: String = "ok") = MockResponse().setBody(body)

    @Test fun aRedirectOnTheSameAddressKeepsTheCredentials() = runBlocking {
        // A server behind a proxy: a trailing slash added, then a path moved, both on the same address.
        a.enqueue(redirect(301, "/rest/ping/?$query"))
        a.enqueue(redirect(302, "/rest/ping.view?$query"))
        a.enqueue(ok())
        val r = Http.send("GET", a.at("127.0.0.1", "/rest/ping").toString() + "?$query", credentials + harmless)
        assertEquals(200, r.code)
        assertTrue(r.url!!, r.url!!.contains("/rest/ping.view?"))
        a.next()
        repeat(2) {
            val req = a.next()
            credentials.forEach { (k, v) -> assertEquals(k, v, req.getHeader(k)) }
            assertEquals("alice", req.requestUrl!!.queryParameter("u"))
            assertEquals("c19b2d", req.requestUrl!!.queryParameter("s"))
        }
    }

    @Test fun aRedirectToAnotherHostDropsEveryCredential() = runBlocking {
        // A proxy that sends the whole address on, query and all, to another host.
        a.enqueue(redirect(302, b.at("localhost", "/rest/ping.view").toString() + "?$query&next=1"))
        b.enqueue(ok("there"))
        val r = Http.send("GET", a.at("127.0.0.1", "/rest/ping.view").toString() + "?$query", credentials + harmless)
        assertEquals("there", r.body)
        val first = a.next()
        assertEquals("emby-secret", first.getHeader("X-Emby-Token"))
        val there = b.next()
        credentials.keys.forEach { assertNull("$it went to another host", there.getHeader(it)) }
        harmless.forEach { (k, v) -> assertEquals(k, v, there.getHeader(k)) }
        val u = there.requestUrl!!
        listOf("u", "t", "s", "apiKey", "X-Plex-Token", "api_key").forEach { assertNull("$it went to another host", u.queryParameter(it)) }
        assertEquals("json", u.queryParameter("f"))
        assertEquals("1", u.queryParameter("next"))
        listOf("emby-secret", "plex-secret", "api-secret", "bearer-secret", "cookie-secret", "26719a1196d2a940705a59634eb18eab", "subsonic-key-123", "jf-secret-123")
            .forEach { assertFalse("$it went to another host", there.headers.toString().contains(it) || u.toString().contains(it)) }
    }

    @Test fun anotherPortIsAnotherAddressAndTheCredentialsStayDroppedAfterIt() = runBlocking {
        a.enqueue(redirect(307, b.at("127.0.0.1", "/away").toString()))
        // Back to the first address from the other one: the credentials are not sent again.
        b.enqueue(redirect(302, a.at("127.0.0.1", "/back").toString() + "?$query"))
        a.enqueue(ok())
        Http.send("GET", a.at("127.0.0.1", "/start").toString() + "?$query", credentials + harmless)
        a.next()
        val away = b.next()
        assertNull(away.getHeader("X-Plex-Token"))
        assertNull(away.requestUrl!!.queryParameter("t"))
        val back = a.next()
        assertNull(back.getHeader("X-Plex-Token"))
        assertNull(back.getHeader("Authorization"))
        assertNull(back.requestUrl!!.queryParameter("t"))
    }

    @Test fun aRequestWithABodyBecomesAGetOnlyFor301To303() = runBlocking {
        for (code in listOf(301, 302, 303)) for (method in listOf("POST", "PUT")) {
            a.enqueue(redirect(code, "/done"))
            a.enqueue(ok())
            val r = Http.send(method, a.at("127.0.0.1", "/do").toString(), credentials, Http.jsonBody("""{"a":1}"""))
            assertEquals(200, r.code)
            assertEquals(method, a.next().method)
            val then = a.next()
            assertEquals("$code $method", "GET", then.method)
            assertEquals(0L, then.bodySize)
            assertNull(then.getHeader("Content-Type"))
            assertEquals("emby-secret", then.getHeader("X-Emby-Token"))
        }
        for (code in listOf(307, 308)) for (method in listOf("POST", "PUT")) {
            a.enqueue(redirect(code, "/done"))
            a.enqueue(ok())
            Http.send(method, a.at("127.0.0.1", "/do").toString(), credentials, Http.jsonBody("""{"a":1}"""))
            a.next()
            val then = a.next()
            assertEquals("$code $method", method, then.method)
            assertEquals("""{"a":1}""", then.body.readUtf8())
            assertEquals("emby-secret", then.getHeader("X-Emby-Token"))
        }
    }

    @Test fun aBodyIsNeverSentToAnotherAddress() = runBlocking {
        a.enqueue(redirect(307, b.at("localhost", "/stolen").toString()))
        val r = Http.send("POST", a.at("127.0.0.1", "/rest/createPlaylist").toString(), credentials, Http.form(mapOf("u" to "alice", "p" to "password")))
        assertEquals(307, r.code)
        a.next()
        assertEquals(0, b.requestCount)
    }

    @Test fun fiveRedirectsAtMost() = runBlocking {
        repeat(5) { a.enqueue(redirect(302, "/hop$it")) }
        a.enqueue(ok("five"))
        assertEquals("five", Http.send("GET", a.at("127.0.0.1", "/start").toString()).body)
        repeat(6) { a.enqueue(redirect(302, "/again$it")) }
        try { Http.send("GET", a.at("127.0.0.1", "/start").toString()); fail() } catch (e: java.net.ProtocolException) { assertTrue(e.message!!.contains("redirects")) }
    }

    @Test fun theSameAddressIsTheSameSchemeHostAndPortOrAnUpgradeToHttps() {
        fun same(from: String, to: String) = Http.sameOrigin(from.toHttpUrl(), to.toHttpUrl())
        assertTrue(same("https://music.example.org/rest", "https://music.example.org/rest/"))
        assertTrue(same("https://Music.Example.org:8443/a", "https://music.example.org:8443/b"))
        // A proxy that moves http to https on the same host.
        assertTrue(same("http://music.example.org/a", "https://music.example.org/a"))
        assertFalse(same("https://music.example.org/a", "http://music.example.org/a"))
        // Jellyfin's and Emby's "Require HTTPS" (8096 to 8920), a proxy on the same port: an upgrade on the same host, whatever the ports.
        assertTrue(same("http://music.example.org:8096/a", "https://music.example.org:8920/a"))
        assertTrue(same("http://music.example.org:32400/a", "https://music.example.org:32400/a"))
        assertTrue(same("http://music.example.org:4533/a", "https://Music.Example.org:4443/a"))
        // Never down to http, on any port, nor to another host.
        assertFalse(same("https://music.example.org:8920/a", "http://music.example.org:8096/a"))
        assertFalse(same("https://music.example.org:8920/a", "http://music.example.org:8920/a"))
        assertFalse(same("http://music.example.org:8096/a", "https://other.example.org:8920/a"))
        assertFalse(same("http://music.example.org:8096/a", "http://music.example.org:8920/a"))
        assertFalse(same("https://music.example.org/a", "https://music.example.org:444/a"))
        assertFalse(same("https://music.example.org/a", "https://evil.example.org/a"))
        assertFalse(same("https://music.example.org/a", "https://music.example.org.evil.net/a"))
    }

    /**
     * Jellyfin or Emby with "Require HTTPS" answer http://host:8096 with https://host:8920 (a Subsonic
     * proxy can do the same): the same host upgraded, so the token header and Subsonic's u, t and s go along.
     */
    @Test fun anUpgradeToHttpsOnAnotherPortOfTheSameHostKeepsTheCredentials() {
        val from = "http://music.example.org:8096/rest/ping.view?$query"
        val first = Request.Builder().url(from).apply { (credentials + harmless).forEach { (k, v) -> header(k, v) } }.build()
        val (next, trusted) = Http.redirect(first, first, 302, "https://music.example.org:8920/rest/ping.view?$query", trusted = true)!!
        assertTrue(trusted)
        assertEquals("https://music.example.org:8920/rest/ping.view?$query", next.url.toString())
        assertEquals("emby-secret", next.header("X-Emby-Token"))
        credentials.forEach { (k, v) -> assertEquals(k, v, next.header(k)) }
        assertEquals("alice", next.url.queryParameter("u"))
        assertEquals("26719a1196d2a940705a59634eb18eab", next.url.queryParameter("t"))
        assertEquals("c19b2d", next.url.queryParameter("s"))
        // A Location without the query: the address moves, the headers stay.
        val (bare, _) = Http.redirect(first, first, 302, "https://music.example.org:8920/rest/ping.view", trusted = true)!!
        assertEquals("emby-secret", bare.header("X-Emby-Token"))
        // Back down to http from there, or on to another host: nothing goes.
        val upgraded = first.newBuilder().url(next.url).build()
        val (down, downTrusted) = Http.redirect(upgraded, upgraded, 302, "http://music.example.org:8096/rest/ping.view?$query", trusted = true)!!
        assertFalse(downTrusted)
        assertNull(down.header("X-Emby-Token"))
        assertNull(down.url.queryParameter("t"))
        val (away, _) = Http.redirect(first, first, 302, "https://other.example.org:8920/rest/ping.view?$query", trusted = true)!!
        assertNull(away.header("X-Emby-Token"))
        assertNull(away.url.queryParameter("u"))
        assertNull(away.url.queryParameter("s"))
    }

    /** The pictures on the user's own server (CoverAuth's headers) go through [Http.open]: the same rule. */
    @Test fun openKeepsASignedPicturesHeadersToItsServer() {
        a.enqueue(redirect(302, "/art.jpg"))
        a.enqueue(ok("jpeg"))
        val req = Request.Builder().url(a.at("127.0.0.1", "/cover")).header("X-Plex-Token", "plex-secret").build()
        Http.open(req).use { assertEquals("jpeg", it.body!!.string()) }
        a.next()
        assertEquals("plex-secret", a.next().getHeader("X-Plex-Token"))
        a.enqueue(redirect(302, b.at("localhost", "/cdn/art.jpg").toString()))
        b.enqueue(ok("cdn"))
        Http.open(req).use { assertEquals("cdn", it.body!!.string()) }
        a.next()
        assertNull(b.next().getHeader("X-Plex-Token"))
    }
}
