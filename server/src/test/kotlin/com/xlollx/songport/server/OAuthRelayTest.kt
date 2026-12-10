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
}
