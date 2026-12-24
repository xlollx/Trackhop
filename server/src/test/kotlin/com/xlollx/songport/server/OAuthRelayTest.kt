package com.xlollx.songport.server

import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI

/** The https relay (docs/oauth-return.html): the callback address rides in the state, from the page's own host. */
class OAuthRelayTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv

    @Before fun start() {
        // SONGPORT_URL left at the docs example, as in the report.
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://192.168.1.10:8080")
        Providers.testDoubles = listOf(SpotifyProvider())
    }

    @After fun stop() { Providers.testDoubles = emptyList() }

    private fun query(url: String) = URI(url).rawQuery.split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    @Test fun stateRoundTrips() {
        val s = Auth.encodeState("abc_DEF-1", "http://10.0.69.5:8080/callback")
        assertTrue(s.startsWith("abc_DEF-1."))
        assertEquals("http://10.0.69.5:8080/callback", Auth.decodeState(s))
        assertNull(Auth.decodeState("justrandom"))
        assertNull(Auth.decodeState("x." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("javascript:alert(1)".toByteArray())))
    }

    @Test fun theHostTheBrowserUsedWinsOverSongportUrl() {
        assertEquals("http://10.0.69.5:8080", Auth.callbackBase("10.0.69.5:8080", "http://192.168.1.10:8080"))
        assertEquals("http://nas.local:8080/trackhop", Auth.callbackBase("nas.local:8080", "http://x:1/trackhop/"))
        assertEquals("http://192.168.1.10:8080", Auth.callbackBase(null, "http://192.168.1.10:8080"))
        assertEquals("http://192.168.1.10:8080", Auth.callbackBase("evil.com/x y", "http://192.168.1.10:8080"))
        // https SONGPORT_URL (a reverse proxy) is kept; the Host header there is the inner one.
        assertEquals("https://music.example.org", Auth.callbackBase("inner:8080", "https://music.example.org"))
        assertTrue(Auth.needsRelay("http://10.0.69.5:8080"))
        assertFalse(Auth.needsRelay("http://127.0.0.1:8080"))
        assertFalse(Auth.needsRelay("https://music.example.org"))
        assertEquals(Auth.RELAY_URL, Auth.redirectFor("http://10.0.69.5:8080"))
        assertEquals("http://127.0.0.1:8080/callback", Auth.redirectFor("http://127.0.0.1:8080"))
    }

    @Test fun aSignInFromALanHostGoesThroughTheRelayAndItsAnswerIsAccepted() {
        val auth = Auth(env)
        val q = query(auth.begin(SpotifyProvider(), "10.0.69.5:8080")!!)
        assertEquals(Auth.RELAY_URL, q["redirect_uri"])
        assertEquals("http://10.0.69.5:8080/callback", Auth.decodeState(q["state"]!!))
        // The relay's forwarded request carries the state back: it is taken (the code exchange then fails, not the state check).
        val err = try { runBlocking { auth.complete(mapOf("code" to "x", "state" to q["state"]!!)) }; null } catch (e: Exception) { e.message }
        assertNotEquals("auth_state_mismatch", err)
        // Once only, and a state the server did not start is refused.
        assertEquals("auth_state_mismatch", try { runBlocking { auth.complete(mapOf("code" to "x", "state" to q["state"]!!)) }; null } catch (e: IllegalStateException) { e.message })
        val forged = Auth.encodeState("forged", "http://10.0.69.5:8080/callback")
        assertEquals("auth_state_mismatch", try { runBlocking { auth.complete(mapOf("code" to "x", "state" to forged)) }; null } catch (e: IllegalStateException) { e.message })
    }

    @Test fun loopbackKeepsTheDirectCallback() {
        val q = query(Auth(env).begin(SpotifyProvider(), "127.0.0.1:8080")!!)
        assertEquals("http://127.0.0.1:8080/callback", q["redirect_uri"])
        assertNull(Auth.decodeState(q["state"]!!))
    }

    /** Docker on one's own computer, opened as every guide says: Spotify refuses localhost ("not secure") and takes 127.0.0.1. */
    @Test fun spotifyComesBackTo127001WhenOpenedAsLocalhost() {
        val spotify = SpotifyProvider()
        assertEquals("http://127.0.0.1:18080", Auth.callbackBase(spotify, "localhost:18080", "http://x:1"))
        assertEquals("http://127.0.0.1/trackhop", Auth.callbackBase(spotify, "LOCALHOST", "http://x:1/trackhop"))
        assertEquals("http://127.0.0.1:8080", Auth.callbackBase(spotify, null, "http://localhost:8080"))
        for (kept in listOf("localhost.example.org:8080", "nas:8080", "127.0.0.1:8080")) assertEquals("http://$kept", Auth.callbackBase(spotify, kept, "http://x:1"))
        // The others take localhost, and keep it: an address registered with them stays good.
        for (other in listOf(com.xlollx.songport.providers.YouTubeProvider(), com.xlollx.songport.providers.TidalProvider()))
            assertEquals("http://localhost:18080", Auth.callbackBase(other, "localhost:18080", "http://x:1"))

        val auth = Auth(env)
        val q = query(auth.begin(spotify, "localhost:18080")!!)
        assertEquals("http://127.0.0.1:18080/callback", q["redirect_uri"])
        // Begun on localhost, back on 127.0.0.1: the state is the server's, and is taken.
        val err = try { runBlocking { auth.complete(mapOf("code" to "x", "state" to q["state"]!!)) }; null } catch (e: Exception) { e.message }
        assertNotEquals("auth_state_mismatch", err)
    }

    @Test fun thePageShowsTheSameAddressAsTheRequest() {
        Providers.testDoubles = emptyList()
        installServerConnectors()
        val env = ServerEnv(tmp.newFolder("page"), Strings.load(null), "http://localhost:8080")
        env.store.updateSettings { it.copy(connectors = listOf("spotify", "tidal")) }
        val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        val port = server.address.port
        /** A page as a browser that opened [host] gets it (the JDK's client does not let a test choose the Host). */
        fun page(host: String, path: String) = java.net.Socket("127.0.0.1", port).use { s ->
            val auth = java.util.Base64.getEncoder().encodeToString("any:sekret".toByteArray())
            s.getOutputStream().run { write("GET $path HTTP/1.1\r\nHost: $host\r\nAuthorization: Basic $auth\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            s.getInputStream().readBytes().toString(Charsets.UTF_8)
        }
        try {
            val there = page("localhost:$port", "/connectors/spotify")
            assertTrue(there, "<code>http://127.0.0.1:$port/callback</code>" in there)
            assertTrue("where to open Trackhop", "Spotify refuses the address localhost" in there && """<a href="http://127.0.0.1:$port/connectors/spotify" """ in there)
            assertFalse("no address nobody opened", "You opened this page at" in there)
            assertFalse("Spotify refuses the address localhost" in page("127.0.0.1:$port", "/connectors/spotify"))
            assertTrue("<code>http://localhost:$port/callback</code>" in page("localhost:$port", "/connectors/tidal"))
        } finally {
            server.stop(0)
        }
    }
}
