package com.xlollx.songport.sync

import com.xlollx.songport.data.Redact
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The code that connects the app to a Trackhop server: what is one, where it may lead, and the one call that uses it. */
class ServerCodeTest {
    private lateinit var server: MockWebServer
    private val secret = "thc_" + "Ab-_1234".repeat(4)
    private val token = "thd_" + "x".repeat(32)

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() { server.shutdown(); com.xlollx.songport.net.ServerAddresses.reset() }

    @Test fun theLinkComesBackAsItWas() {
        for (a in listOf("http://192.168.1.10:8080", "https://music.example.org", "https://example.org/trackhop", "http://nas:8080", "http://[fd00::5]:8080", "http://100.70.1.2:8080", "https://xn--bcher-kva.example")) {
            assertEquals(a, ServerCode.address(a))
            val code = ServerCode(a, secret)
            assertTrue(code.link().startsWith("https://trackhop.org/connect#a="))
            assertEquals(code, ServerCode.parse(code.link()))
            assertEquals(code, ServerCode.parse(code.link().replace("https://trackhop.org/connect", "songport://connect")))
            assertEquals(code, ServerCode.parse("Here it is:\n${code.link()}\n"))
        }
        // It fits a QR code, a long domain and a path included.
        QrCode.encode(ServerCode("https://trackhop.a-rather-long-name-for-a-home.example.org/tools/trackhop", secret).link())
        assertFalse(Redact.text("opened " + ServerCode("https://music.example.org", secret).link()).contains(secret))
        assertFalse(Redact.text("got $token there").contains(token))
    }

    @Test fun anAddressIsWrittenOneWayOnly() {
        assertEquals("https://music.example.org", ServerCode.address(" HTTPS://Music.Example.org:443/ "))
        assertEquals("http://192.168.1.10:8080", ServerCode.address("192.168.1.10:8080/api/v1/"))
        assertEquals("https://music.example.org/hop", ServerCode.address("music.example.org/hop/"))
        for (bad in listOf("", "http://", "ftp://nas", "https://me:pw@example.org", "https://example.org@evil.example", "https://example.org/?x=1", "https://example.org/#x", "http://a b", "https://" + "a".repeat(400)))
            assertNull(bad, ServerCode.address(bad))
        // A look-alike in another alphabet shows its real name.
        assertEquals("https://xn--rackhop-5rf.example", ServerCode.address("https://\u0442rackhop.example"))
    }

    @Test fun withoutEncryptionOnlyAtHomeAndNeverThePhoneItself() {
        for (home in listOf("http://192.168.1.10:8080", "http://nas", "http://trackhop.local", "http://100.64.0.9", "https://trackhop.example.org")) assertNull(home, ServerCode.check(home))
        for (out in listOf("http://trackhop.example.org", "http://8.8.8.8:8080", "http://192.168.1.10.example.org")) assertEquals(out, ServerCode.Problem.CLEAR, ServerCode.check(out))
        for (here in listOf("http://localhost:8080", "https://localhost", "http://127.0.0.1:8080", "http://127.9.9.9", "http://[::1]:8080", "http://0.0.0.0:8080")) assertEquals(here, ServerCode.Problem.THIS_DEVICE, ServerCode.check(here))
        assertTrue(ServerCode("http://nas", secret).inClear)
        assertFalse(ServerCode("https://nas", secret).inClear)
    }

    @Test fun whatIsNoCodeIsRefused() {
        fun link(a: String, c: String = secret, page: String = "https://trackhop.org/connect") = "$page#a=${java.net.URLEncoder.encode(a, "UTF-8")}&c=$c"
        val bad = listOf(
            "", "https://trackhop.org/connect", "https://trackhop.org/connect#", "https://trackhop.org/connected#a=http%3A%2F%2Fnas&c=$secret",
            link("http://nas", page = "https://trackhop.org.example.com/connect"), link("http://nas", page = "http://trackhop.org/connect"), link("http://nas", page = "https://trackhop.org/connect/x"),
            link("http://nas", "short"), link("http://nas", "$secret-more"), link("http://nas", "thd_" + "x".repeat(32)), link(""),
            // http on the internet, this phone, a sign-in inside, not written as the server writes it.
            link("http://trackhop.example.org"), link("http://127.0.0.1:8080"), link("https://a:b@example.org"), link("https://Example.org"), link("https://example.org/"), link("https://\u0442rackhop.example"),
            "https://trackhop.org/connect#a=%zz&c=$secret", link("https://" + "a".repeat(2000)),
        )
        for (b in bad) assertNull(b, ServerCode.parse(b))
        val rnd = java.util.Random(5)
        repeat(2000) { ServerCode.parse("https://trackhop.org/connect#" + (1..rnd.nextInt(60)).map { "a=&c%3:/@thc_\u0000é"[rnd.nextInt(17)] }.joinToString("")) }
    }

    private fun code() = ServerCode("http://127.0.0.1:${server.port}", secret)

    @Test fun theCodeGoesOnceInAHeaderAndGivesTheAccess() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"token":"$token","id":"a1b2","name":"Pixel 8"}"""))
        val a = ServerCode.redeem(code(), "Pixel 8") as ServerCode.Answer.Linked
        assertEquals(token to "a1b2", a.token to a.id)
        val req = server.takeRequest()
        assertEquals("POST /api/v1/apps/link", "${req.method} ${req.path}")
        assertEquals("Link $secret", req.getHeader("Authorization"))
        assertEquals("""{"name":"Pixel 8"}""", req.body.readUtf8())
        assertEquals(1, server.requestCount)
    }

    @Test fun everyOtherAnswerIsSaidAndNothingIsFollowed() = runBlocking {
        fun answer(r: MockResponse): ServerCode.Answer { server.enqueue(r); return runBlocking { ServerCode.redeem(code(), "x") } }
        assertEquals(ServerCode.Answer.Expired, answer(MockResponse().setResponseCode(410).setBody("""{"error":"no"}""")))
        assertEquals(ServerCode.Answer.Wait, answer(MockResponse().setResponseCode(429)))
        for (c in listOf(401, 404)) assertEquals(ServerCode.Answer.Old, answer(MockResponse().setResponseCode(c).setBody("""{"error":"Unknown"}""")))
        assertEquals("not for you", (answer(MockResponse().setResponseCode(403).setBody("""{"error":"not for you"}""")) as ServerCode.Answer.Refused).why)
        // Another site's page, a token of another kind, an endless answer: no access.
        assertEquals(ServerCode.Answer.Old, answer(MockResponse().setBody("<html>hello</html>")))
        assertEquals(ServerCode.Answer.Old, answer(MockResponse().setBody("""{"token":"th_${"x".repeat(32)}"}""")))
        assertEquals(ServerCode.Answer.Old, answer(MockResponse().setBody("x".repeat(200_000))))
        val before = server.requestCount
        assertEquals(ServerCode.Answer.Old, answer(MockResponse().setResponseCode(307).setHeader("Location", server.url("/elsewhere"))))
        assertEquals(before + 1, server.requestCount)
        assertTrue(answer(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)) is ServerCode.Answer.Unreachable)
        assertEquals("sent once, whatever happened", before + 2, server.requestCount)
    }

    @Test fun onlyAnAccessGivenByACodeIsGivenBack() = runBlocking {
        val base = "http://127.0.0.1:${server.port}"
        assertFalse(ServerCode.giveBack(ServerLocks.Config(base, "th_typed")))
        assertEquals(0, server.requestCount)
        server.enqueue(MockResponse().setBody("{}"))
        assertTrue(ServerCode.giveBack(ServerLocks.Config(base, token)))
        server.takeRequest().let { assertEquals("DELETE /api/v1/apps/self", "${it.method} ${it.path}"); assertEquals("Bearer $token", it.getHeader("Authorization")) }
        server.shutdown()
        assertFalse(ServerCode.giveBack(ServerLocks.Config(base, token)))
    }
}
