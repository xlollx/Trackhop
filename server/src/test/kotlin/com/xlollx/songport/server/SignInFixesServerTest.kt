package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** The sign-in review of 03/12/2026, on the server: Deezer's stateless callback and the password limit. */
class SignInFixesServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv

    @Before fun start() {
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        Providers.testDoubles = listOf(DeezerProvider(), SpotifyProvider())
    }

    @After fun stop() {
        Providers.testDoubles = emptyList()
    }

    private fun refused(auth: Auth, params: Map<String, String>): String? =
        try { runBlocking { auth.complete(params) }; null } catch (e: IllegalStateException) { e.message }

    @Test fun aTokenWithoutStateIsTakenOnlyForTheOneDeezerSignInWaiting() {
        val auth = Auth(env)
        // Nothing waits: nothing is stored.
        assertEquals("auth_no_pending", refused(auth, mapOf("access_token" to "ATTACKER")))
        // Another service's sign-in waits: a stateless token is not its answer.
        auth.begin(SpotifyProvider())
        assertEquals("auth_state_mismatch", refused(auth, mapOf("access_token" to "ATTACKER")))
        // Deezer's and another's wait together: which one it answers cannot be told.
        auth.begin(DeezerProvider())
        assertEquals("auth_state_mismatch", refused(auth, mapOf("access_token" to "ATTACKER")))
        assertNull(env.tokens.get("deezer"))
    }

    @Test fun aTokenInTheCallbackAddressIsRefusedAndWrongPasswordsAreLimited() {
        installServerConnectors()
        val web = Web(env, Runner(env), Auth(env), "sekret", "test")
        val server: HttpServer = web.start(0)
        try {
            val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
            fun get(path: String, password: String, from: String? = null) = client.send(
                HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}$path"))
                    .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("any:$password".toByteArray()))
                    .apply { from?.let { header("X-Forwarded-For", it) } }.GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            val r = get("/callback?access_token=ATTACKER&expires=0", "sekret")
            assertTrue(r.statusCode() in 300..399)
            assertTrue(r.headers().firstValue("Location").orElse("").contains("err="))
            assertNull(env.tokens.get("deezer"))
            // The fragment goes back in a form posted to this page, never in the address.
            val page = get("/callback", "sekret").body()
            assertTrue(page.contains("f.method = 'post'") && !page.contains("'/callback?'"))
            // Behind a reverse proxy (this test's loopback): the client it names counts, not the proxy.
            repeat(10) { assertEquals(401, get("/", "wrong$it", from = "203.0.113.7").statusCode()) }
            assertEquals("the guessing client waits, even with the right password", 401, get("/", "sekret", from = "203.0.113.7").statusCode())
            assertEquals("the owner elsewhere is not locked out", 200, get("/", "sekret", from = "198.51.100.2").statusCode())
            // The same stale password again and again (a monitor, an old bookmark) is one guess, never a lock-out.
            repeat(20) { assertEquals(401, get("/", "old-password", from = "192.0.2.50").statusCode()) }
            assertEquals(200, get("/", "sekret", from = "192.0.2.50").statusCode())
        } finally {
            server.stop(0)
        }
    }
}
