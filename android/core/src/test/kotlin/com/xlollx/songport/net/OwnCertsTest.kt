package com.xlollx.songport.net

import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.PrivateData
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.providers.SubsonicProvider
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/** A home server with a certificate of its own: what is asked, what is sent before the yes, and how far a yes reaches. */
class OwnCertsTest {
    private val ctx = TestEnv()
    private val before = System.getProperty("http.nonProxyHosts")
    private val system = OwnCerts.system
    private val open = ArrayList<AutoCloseable>()

    private fun serve(cert: OwnCert, answer: ((okhttp3.mockwebserver.RecordedRequest) -> MockResponse)? = null) =
        (if (answer == null) OwnServer(cert) else OwnServer(cert, answer)).also { open += it }

    @Before fun start() {
        Http.dns = object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByAddress(hostname, byteArrayOf(127, 0, 0, 1))) }
        System.setProperty("http.nonProxyHosts", listOfNotNull(before, "*.lan", "nas", "*.example.org", "*.spotify.com").joinToString("|"))
        OwnCerts.start(ctx)
    }

    @After fun stop() {
        open.forEach { runCatching { it.close() } }
        OwnCerts.system = system
        OwnCerts.start(TestEnv())
        Http.dns = Dns.SYSTEM
        if (before == null) System.clearProperty("http.nonProxyHosts") else System.setProperty("http.nonProxyHosts", before)
    }

    private fun signIn(url: String, away: String? = null) = runBlocking { SubsonicProvider().loginWithAddresses(ctx, url, away, "anna", "s3cret-pw", headers = "X-Proxy-Key: proxy-s3cret") }
    private fun look(url: String) = runBlocking { OwnCerts.look(url) }
    private fun get(url: String) = runBlocking { Http.send("GET", url) }
    private fun failure(f: () -> Unit) = runCatching(f).exceptionOrNull()

    /** An authority of the system that vouches for [certs]. */
    private fun vouch(vararg certs: OwnCert) {
        OwnCerts.system = {
            object : X509TrustManager {
                override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) { if (certs.none { it.certificate == chain[0] }) throw CertificateException("unknown") }
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
        }
    }

    @Test fun nothingIsSentBeforeTheYesAndTheSignInWorksAfterIt() {
        val s = serve(OWN); val url = "https://nas.lan:${s.port}"
        val e = failure { signIn(url) }
        assertTrue("$e", OwnCerts.refused(e))
        assertEquals("cert_refused(nas.lan:${s.port})", e!!.message)
        val seen = runBlocking { OwnCerts.ask(e, listOf(url, null)) }!!
        assertEquals(OwnCerts.Kind.NEW, seen.kind)
        assertEquals(OWN.sha256, seen.sha256)
        assertEquals("nas", seen.name); assertNull("it signed itself", seen.issuer)
        assertTrue(seen.matches); assertFalse(seen.expired); assertFalse("a name at home", seen.away)
        assertEquals("nas.lan:${s.port}", seen.address)
        assertEquals("nothing went to the server before the yes", 0, s.requests.size)
        assertTrue(OwnCerts.trust(seen))
        signIn(url)
        assertEquals(url, ctx.tokens.get("subsonic")!!.extra["url"])
        assertTrue(s.requests.isNotEmpty())
        assertNull("nothing more to ask", look(url))
        assertEquals(listOf(OWN.sha256), OwnCerts.of(listOf(url, null, "http://nas.lan:${s.port}")).map { it.sha256 })
    }

    @Test fun anotherCertificateStopsEverythingAndIsAskedAgain() {
        val s = serve(OWN); val port = s.port; val url = "https://nas.lan:$port"
        OwnCerts.trust(look(url)!!)
        assertEquals(200, get(url).code)
        s.cert = OTHER; Http.client.connectionPool.evictAll()
        val e = failure { get(url) }
        assertTrue("$e", OwnCerts.refused(e))
        assertEquals(1, s.requests.size)
        val seen = look(url)!!
        assertEquals(OwnCerts.Kind.CHANGED, seen.kind)
        assertEquals(OWN.sha256, seen.before!!.sha256); assertEquals(OTHER.sha256, seen.sha256)
        assertTrue(OwnCerts.trust(seen))
        assertEquals(200, get(url).code)
        assertEquals("the old one is gone", OTHER.sha256, OwnCerts.of(url)!!.sha256)
    }

    @Test fun aYesIsForWhatWasShown() {
        val s = serve(OWN); val port = s.port; val url = "https://nas.lan:$port"
        val seen = look(url)!!
        s.cert = OTHER
        // The one on screen is the one that is taken: the other, that came meanwhile, is not.
        assertTrue(OwnCerts.trust(seen))
        assertTrue(OwnCerts.refused(failure { get(url) }))
        OwnCerts.forget("nas.lan", port)
        // With the fingerprint alone: only if it is still that one. In any of the ways it is written.
        assertFalse(runBlocking { OwnCerts.trust(url, OWN.sha256) })
        assertNull(OwnCerts.of(url))
        assertEquals(0, s.requests.size)
        assertTrue(runBlocking { OwnCerts.trust(url, OwnCerts.shown(OTHER.sha256)) })
        assertEquals(200, get(url).code)
    }

    @Test fun aYesReachesOneHostAndOnePort() {
        val s = serve(OWN); val same = serve(OWN)
        OwnCerts.trust(look("https://nas.lan:${s.port}")!!)
        assertEquals(200, get("https://nas.lan:${s.port}").code)
        // The same certificate, another port or another name: asked for each.
        for (u in listOf("https://nas.lan:${same.port}", "https://other.lan:${s.port}", "https://127.0.0.1:${s.port}")) {
            assertTrue(u, OwnCerts.refused(failure { get(u) }))
            assertEquals(u, OwnCerts.Kind.NEW, look(u)!!.kind)
        }
        assertEquals(0, same.requests.size); assertEquals(1, s.requests.size)
        assertFalse("for another name, and it says so", look("https://other.lan:${s.port}")!!.matches)
    }

    @Test fun aRedirectDoesNotTakeTheYesAlong() {
        val there = serve(OWN)
        val s = serve(OWN) { MockResponse().setResponseCode(302).setHeader("Location", "https://nas.lan:${there.port}/x") }
        OwnCerts.trust(look("https://nas.lan:${s.port}")!!)
        assertTrue(OwnCerts.refused(failure { get("https://nas.lan:${s.port}") }))
        // A client that follows by itself (the calls to the user's own Trackhop server) as well.
        val e = failure { ServerAddresses.execute(Http.client, Request.Builder().url("https://nas.lan:${s.port}/").build()).close() }
        assertNotNull(e)
        assertEquals("nothing arrived where it was not trusted", 0, there.requests.size)
        assertEquals(2, s.requests.size)
    }

    @Test fun aPublicServiceIsNeverTrustedThisWay() {
        val cert = OwnCert("api.spotify.com", "dns:api.spotify.com")
        val s = serve(cert); val url = "https://api.spotify.com:${s.port}"
        assertNull("not even asked", look(url))
        assertNull(runBlocking { OwnCerts.ask(failure { get(url) }, listOf(url)) })
        val seen = OwnCerts.Seen("api.spotify.com", s.port, OwnCerts.Kind.NEW, cert.sha256, "x", null, 0, Long.MAX_VALUE, true, null)
        assertFalse(OwnCerts.trust(seen))
        // Written by hand into what is kept: passed over.
        ctx.tokens.set("subsonic", Tokens("k", extra = mapOf("url" to url)))
        ctx.tokens.set(OwnCerts.STORE_ID, Tokens("", extra = mapOf("api.spotify.com:${s.port}" to "${cert.sha256}|0|0|0|x")))
        OwnCerts.start(ctx)
        assertNull(OwnCerts.of(url))
        assertNotNull(failure { get(url) })
        assertEquals(0, s.requests.size)
    }

    @Test fun theOtherClientsAreLeftAsTheyWere() {
        val s = serve(OWN); val url = "https://nas.lan:${s.port}/"
        OwnCerts.trust(look(url)!!)
        assertSame(Http.client, OwnCerts.client(Http.client, "https://nas.lan:1/".toHttpUrl()))
        assertSame(Http.client, OwnCerts.client(Http.client, "http://nas.lan:${s.port}/".toHttpUrl()))
        assertEquals(200, get(url).code)
        // The connection is there, open, in the same pool: a client without the trust does not get it.
        assertTrue(OwnCerts.refused(failure { Http.client.newCall(Request.Builder().url(url).build()).execute().close() }))
        assertEquals(1, s.requests.size)
    }

    @Test fun takenAwayItIsAskedAgain() {
        val s = serve(OWN); val url = "https://nas.lan:${s.port}"
        OwnCerts.trust(look(url)!!); signIn(url)
        val n = s.requests.size
        OwnCerts.forget("nas.lan", s.port)
        assertTrue(OwnCerts.refused(failure { get(url) }))
        assertEquals(n, s.requests.size)
        assertNull(ctx.tokens.get(OwnCerts.STORE_ID))
    }

    @Test fun itGoesWithTheAccountAndOneNeverUsedDoesNotStay() {
        val s = serve(OWN); val url = "https://nas.lan:${s.port}"
        OwnCerts.trust(look(url)!!); signIn(url)
        OwnCerts.start(ctx)
        assertNotNull("read again at the next start", OwnCerts.of(url))
        SubsonicProvider().disconnect(ctx)
        assertNull(OwnCerts.of(url)); assertNull(ctx.tokens.get(OwnCerts.STORE_ID))
        // A yes with no sign-in after it: gone at the next start, there is no account it could be seen on.
        OwnCerts.trust(look(url)!!)
        assertNotNull(OwnCerts.of(url))
        OwnCerts.start(ctx)
        assertNull(OwnCerts.of(url))
    }

    @Test fun homeAndAwayAreAskedEachForItself() {
        val home = serve(OWN); val away = serve(OTHER)
        val h = "https://nas.lan:${home.port}"; val a = "https://music.example.org:${away.port}"
        val e = failure { signIn(h, a) }
        val first = runBlocking { OwnCerts.ask(e, listOf(h, a)) }!!
        assertEquals("nas.lan", first.host)
        OwnCerts.trust(first)
        signIn(h, a)
        val second = look(a)!!
        assertTrue("an address on the internet gets one more word", second.away)
        OwnCerts.trust(second)
        assertEquals(setOf(h, a), listOf(h, a).filter { OwnCerts.of(it) != null }.toSet())
        SubsonicProvider().setAwayAddress(ctx, null)
        assertNull("the away one went with its address", OwnCerts.of(a)); assertNotNull(OwnCerts.of(h))
    }

    @Test fun aCertificateTheSystemAcceptsTakesTheTrustsPlace() {
        val s = serve(OWN); val port = s.port; val url = "https://nas.lan:$port"
        OwnCerts.trust(look(url)!!)
        s.cert = OTHER
        vouch(OTHER)
        val seen = look(url)!!
        assertEquals(OwnCerts.Kind.NOW_GOOD, seen.kind)
        assertTrue(OwnCerts.trust(seen))
        assertNull(OwnCerts.of(url))
        assertNull("nothing to ask: the system is enough", look(url))
        // Vouched for, but for another name: asked, and it says which name it has.
        val other = look("https://nas:$port")!!
        assertEquals(OwnCerts.Kind.NEW, other.kind); assertFalse(other.matches); assertEquals("second", other.name)
    }

    @Test fun anExpiredOneIsShownAsSuch() {
        val s = serve(OwnCert("old", "dns:nas.lan", "-40d", 10)); val url = "https://nas.lan:${s.port}"
        val seen = look(url)!!
        assertTrue(seen.expired)
        OwnCerts.trust(seen)
        assertEquals("a yes is a yes", 200, get(url).code)
        assertTrue(OwnCerts.of(url)!!.expired)
    }

    @Test fun whatItSaysOfItselfCannotHideTheWordsAround() {
        val s = serve(OwnCert("a\u202Eb|c" + "x".repeat(200), null))
        val seen = look("https://nas.lan:${s.port}")!!
        assertEquals("abc" + "x".repeat(77), seen.name)
        assertFalse(seen.matches)
        OwnCerts.trust(seen)
        ctx.tokens.set("subsonic", Tokens("k", extra = mapOf("url" to "https://nas.lan:${s.port}")))
        OwnCerts.start(ctx)
        assertEquals(seen.name, OwnCerts.of("https://nas.lan:${s.port}")!!.name)
    }

    @Test fun itStaysOnThisDeviceAndOutOfReports() {
        val s = serve(OWN); val url = "https://nas.lan:${s.port}"
        OwnCerts.trust(look(url)!!); signIn(url)
        assertTrue("subsonic" in EncryptedBackup.collect(ctx).vault)
        assertFalse(OwnCerts.STORE_ID in EncryptedBackup.collect(ctx).vault)
        assertTrue(PrivateData.of(ctx).servers.any { it == "nas.lan" })
        // A file that brings one in: left where it is.
        val crafted = EncryptedBackup.Secrets(vault = mapOf(OwnCerts.STORE_ID to Tokens("", extra = mapOf("nas.lan:${s.port}" to "${OTHER.sha256}|0|0|0|x"))))
        assertEquals(emptyList<String>(), EncryptedBackup.conflicts(ctx, crafted, null))
        EncryptedBackup.restore(ctx, crafted, replace = true, webHere = null)
        OwnCerts.start(ctx)
        assertEquals(OWN.sha256, OwnCerts.of(url)!!.sha256)
    }

    @Test fun whereNoHttpsAnswersThereIsNothingToAsk() {
        assertNull(look("http://nas.lan:1")); assertNull(look("https://nas.lan:1")); assertNull(look("")); assertNull(look("https://"))
        assertNull(runBlocking { OwnCerts.ask(java.net.ConnectException("refused"), listOf("https://nas.lan:1")) })
        java.net.ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { plain ->
            kotlin.concurrent.thread(isDaemon = true) { runCatching { plain.accept().use { it.getOutputStream().write("HTTP/1.1 400 Bad\r\n\r\n".toByteArray()) } } }
            assertNull(look("https://nas.lan:${plain.localPort}"))
        }
    }

    private companion object {
        val OWN by lazy { OwnCert() }
        val OTHER by lazy { OwnCert("second") }
    }
}
