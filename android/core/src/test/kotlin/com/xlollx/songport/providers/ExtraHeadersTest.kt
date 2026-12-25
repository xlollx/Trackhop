package com.xlollx.songport.providers

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Redact
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.net.CoverAuth
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.ServerAddresses
import com.xlollx.songport.net.ServerHeaders
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** #135: extra HTTP headers for a personal server behind an authenticating proxy. */
class ExtraHeadersTest {
    private val server = MockWebServer()
    private val base get() = server.url("/").toString().trimEnd('/')
    private val ok = """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome"}}"""
    private val cf = "CF-Access-Client-Id: abc123.access\r\n\nCF-Access-Client-Secret: s3cr3t-value-0042\n"

    @Before fun start() { ServerHeaders.reset(); ServerAddresses.reset(); server.start() }
    @After fun stop() { ServerHeaders.reset(); ServerAddresses.reset(); CoverAuth.clear(); server.shutdown() }

    @Test fun headersAreParsedOnePerLine() {
        assertEquals(
            listOf("CF-Access-Client-Id" to "abc123.access", "CF-Access-Client-Secret" to "s3cr3t-value-0042"),
            ServerHeaders.parse(cf),
        )
        assertEquals(emptyList<Pair<String, String>>(), ServerHeaders.parse("  \n"))
        assertEquals(emptyList<Pair<String, String>>(), ServerHeaders.parse(null))
        // A value may hold colons and spaces; a Cookie is allowed.
        assertEquals(listOf("Cookie" to "a=1; b=2:3"), ServerHeaders.parse("Cookie:  a=1; b=2:3 "))
    }

    @Test fun badLinesAreRefusedWithTheirNumber() {
        fun refused(text: String, reserved: Set<String> = emptySet()) =
            runCatching { ServerHeaders.parse(text, reserved) }.exceptionOrNull() as ServerHeaders.Invalid
        assertEquals(2, refused("A: 1\nno colon here").line)
        assertEquals(ServerHeaders.Kind.FORMAT, refused("Bad Name: x").kind)
        assertEquals(ServerHeaders.Kind.FORMAT, refused(": x").kind)
        assertEquals(ServerHeaders.Kind.FORMAT, refused("X-A: one\rX-B: two").kind)
        assertEquals(ServerHeaders.Kind.FORMAT, refused("X-A: caffè").kind)
        // What the HTTP layer writes, and the connector's own sign-in, any case.
        assertEquals(ServerHeaders.Kind.RESERVED, refused("host: evil.example").kind)
        assertEquals(ServerHeaders.Kind.RESERVED, refused("Content-Length: 5").kind)
        assertEquals("authorization", refused("authorization: Basic eA==", setOf("Authorization")).name)
    }

    @Test fun eachConnectorKeepsItsOwnSignInHeaders() {
        val env = ContractEnv()
        // Subsonic signs in by the address: Authorization is free for a basic-auth proxy.
        assertEquals(1, SubsonicProvider().parseHeaders(env, "Authorization: Basic dXNlcjpwYXNz").size)
        for ((p, h) in listOf(JellyfinProvider() to "Authorization", JellyfinProvider() to "X-Emby-Token", EmbyProvider() to "X-Emby-Token", PlexProvider() to "x-plex-token")) {
            val e = runCatching { p.parseHeaders(env, "$h: x") }.exceptionOrNull()
            assertTrue("${p.serviceId} $h", e is ProviderException && e.message!!.startsWith("login_headers_reserved(1,"))
        }
        assertEquals(1, EmbyProvider().parseHeaders(env, "Authorization: Basic dXNlcjpwYXNz").size)
        assertTrue(SubsonicProvider().offersExtraHeaders && JellyfinProvider().offersExtraHeaders && EmbyProvider().offersExtraHeaders && PlexProvider().offersExtraHeaders)
    }

    @Test fun plexsOwnSignInTakesThemFromTheFirstRequest() = runBlocking {
        val env = ContractEnv()
        val p = PlexProvider()
        val picked = PlexSignIn.Server("Home", "m1", true, "tok", listOf(PlexSignIn.Connection(base, true, false)))
        repeat(3) { server.enqueue(MockResponse().setBody("""{"MediaContainer":{"machineIdentifier":"m1"}}""").setHeader("Content-Type", "application/json")) }
        p.loginWithServer(env, picked, "account", cf)
        val first = server.takeRequest()
        assertEquals("abc123.access", first.getHeader("CF-Access-Client-Id"))
        assertEquals("tok", first.getHeader("X-Plex-Token"))
        assertEquals(listOf("CF-Access-Client-Id", "CF-Access-Client-Secret"), p.extraHeaderNames(env))
        // Signed in to again without a word about them: the account keeps them.
        while (server.takeRequest(50, java.util.concurrent.TimeUnit.MILLISECONDS) != null) Unit
        p.loginWithServer(env, picked, "account")
        assertEquals("s3cr3t-value-0042", server.takeRequest().getHeader("CF-Access-Client-Secret"))
    }

    @Test fun theHeadersGoWithEveryRequestToThatServerOnly() = runBlocking {
        val env = ContractEnv()
        val p = SubsonicProvider()
        repeat(3) { server.enqueue(MockResponse().setBody(ok).setHeader("Content-Type", "application/json")) }
        p.loginWithAddresses(env, base, null, "me", "pw", headers = cf)
        assertEquals("abc123.access", server.takeRequest().getHeader("CF-Access-Client-Id"))
        // Kept with the sign-in, written back as entered.
        assertEquals("CF-Access-Client-Id: abc123.access\nCF-Access-Client-Secret: s3cr3t-value-0042", p.extraHeaders(env))
        assertEquals(listOf("CF-Access-Client-Id", "CF-Access-Client-Secret"), p.extraHeaderNames(env))
        // A later call (the connection test's keep-alive) and a cover read by the app's loaders.
        p.keepAlive(env)
        assertEquals("s3cr3t-value-0042", server.takeRequest().getHeader("CF-Access-Client-Secret"))
        CoverAuth.register(base, CoverAuth.headers(emptyMap()))
        Http.client.newCall(CoverAuth.request("$base/rest/getCoverArt?id=1")).execute().close()
        assertEquals("abc123.access", server.takeRequest().getHeader("CF-Access-Client-Id"))
        // Another server (another port) never gets them.
        val other = MockWebServer().apply { start() }
        try {
            other.enqueue(MockResponse().setBody("x"))
            Http.send("GET", other.url("/x").toString())
            assertNull(other.takeRequest().getHeader("CF-Access-Client-Id"))
        } finally { other.shutdown() }
    }

    @Test fun theConnectorsOwnHeaderIsNeverReplaced() = runBlocking {
        ServerHeaders.register(base, listOf("Accept" to "text/html", "X-Proxy" to "1"))
        server.enqueue(MockResponse().setBody("{}"))
        Http.send("GET", "$base/x", mapOf("Accept" to "application/json"))
        val r = server.takeRequest()
        assertEquals(listOf("application/json"), r.headers.values("Accept"))
        assertEquals("1", r.getHeader("X-Proxy"))
    }

    @Test fun emptyHeadersChangeNothingAndCanTakeThemAway() = runBlocking {
        val env = ContractEnv()
        val p = SubsonicProvider()
        repeat(3) { server.enqueue(MockResponse().setBody(ok)) }
        p.loginWithAddresses(env, base, null, "me", "pw")
        assertNull(p.extraHeaders(env))
        assertNull(env.tokens.get(p.id)!!.extra[CredentialsProvider.HEADERS])
        p.setExtraHeaders(env, "X-A: one")
        // A new sign-in from a form without the field keeps them; an empty field takes them away.
        p.loginWithAddresses(env, base, null, "me", "pw")
        assertEquals("X-A: one", p.extraHeaders(env))
        p.loginWithAddresses(env, base, null, "me", "pw", headers = "")
        assertNull(p.extraHeaders(env))
        server.takeRequest(); server.takeRequest()
        assertNull(server.takeRequest().getHeader("X-A"))
    }

    @Test fun badHeadersStopTheSignInBeforeAnythingIsSent() = runBlocking {
        val env = ContractEnv()
        val e = runCatching { SubsonicProvider().loginWithAddresses(env, base, null, "me", "pw", headers = "X-Ok: 1\nHost: x") }.exceptionOrNull()
        assertEquals("login_headers_reserved(2,Host)", e?.message)
        assertEquals(0, server.requestCount)
        assertNull(ServerHeaders.of(base))
    }

    @Test fun aProxyPageIsToldApartFromTheServersRefusal() = runBlocking {
        val env = ContractEnv()
        server.enqueue(MockResponse().setResponseCode(403).setHeader("Content-Type", "text/html").setBody("<!DOCTYPE html><title>Access denied</title>"))
        val e = runCatching { SubsonicProvider().loginWithAddresses(env, base, null, "me", "pw", headers = "X-A: wrong") }.exceptionOrNull()
        assertEquals("error_proxy_refused(Subsonic / Navidrome)", e?.message)
        // Its own JSON answer to a 401 is not the proxy.
        assertNull(SubsonicProvider().proxyRefusal(env, 401, """{"error":"x"}""", "application/json"))
        assertTrue(SubsonicProvider().proxyRefusal(env, 401, "  <html><body>Sign in</body></html>") != null)
        assertNull(SubsonicProvider().proxyRefusal(env, 500, "<html></html>", "text/html"))
    }

    @Test fun theValuesNeverReachAReport() {
        val extra = mapOf("url" to "https://music.example.org", CredentialsProvider.HEADERS to "CF-Access-Client-Secret: s3cr3t-value-0042\nAuthorization: Basic dXNlcjpwYXNzd29yZA==")
        val secrets = CredentialsProvider.headerValuesOf(extra)
        val line = "answer echoed s3cr3t-value-0042 and dXNlcjpwYXNzd29yZA== back"
        val text = Redact.text(line, CredentialsProvider.addressesOf(extra), secrets)
        assertFalse(text, text.contains("s3cr3t") || text.contains("dXNlcjpwYXNz"))
        // Those registered in this run are hidden even when the caller does not name them.
        ServerHeaders.register("https://music.example.org", listOf("X-Token" to "registered-only-777"))
        assertEquals("x [hidden] y", Redact.text("x registered-only-777 y"))
    }
}
