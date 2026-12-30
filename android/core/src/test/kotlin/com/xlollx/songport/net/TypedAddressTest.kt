package com.xlollx.songport.net

import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.SubsonicProvider
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/**
 * A personal server's address typed without http:// or https://, as people read it in the browser's
 * bar: most servers at home have only http. The password goes in clear to a home address only.
 */
class TypedAddressTest {
    @get:Rule val nobody = ClosedPort()
    /** Everything that reached the server, one entry per connection, as raw bytes in Latin-1. */
    private val seen: MutableList<String> = Collections.synchronizedList(ArrayList())
    /** What it does with something that is not http: null = hangs up without a word, as some servers do. */
    private var notHttp: String? = "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
    private var body = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}"""
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val port get() = socket.localPort
    private val ctx = TestEnv()
    private val before = System.getProperty("http.nonProxyHosts")

    private fun names(f: (String) -> List<InetAddress>) = object : Dns { override fun lookup(hostname: String) = f(hostname) }

    /** A server that speaks http and nothing else. */
    private fun serve(s: Socket) = s.use {
        it.soTimeout = 3_000
        val buf = ByteArray(16_384)
        val n = it.getInputStream().read(buf)
        if (n <= 0) return@use
        val text = String(buf, 0, n, Charsets.ISO_8859_1)
        seen += text
        val answer = if (Regex("^[A-Z]+ /").containsMatchIn(text)) "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body" else notHttp
        answer?.let { a -> it.getOutputStream().run { write(a.toByteArray(Charsets.ISO_8859_1)); flush() } }
    }

    @Before fun start() {
        thread(isDaemon = true) { while (true) { val s = runCatching { socket.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { serve(s) } } } }
        // Every name leads to this machine, whatever it is called, and none through a proxy.
        Http.dns = names { host -> listOf(InetAddress.getByAddress(host, byteArrayOf(127, 0, 0, 1))) }
        System.setProperty("http.nonProxyHosts", listOfNotNull(before, "*.example.org", "nas", "*.lan").joinToString("|"))
    }

    @After fun stop() {
        socket.close()
        Http.dns = Dns.SYSTEM
        if (before == null) System.clearProperty("http.nonProxyHosts") else System.setProperty("http.nonProxyHosts", before)
    }

    /** What went in clear: requests that anyone on the way can read. */
    private fun inClear() = seen.filter { Regex("^[A-Z]+ /").containsMatchIn(it) }

    private fun signIn(url: String, away: String? = null) = runBlocking {
        SubsonicProvider().loginWithAddresses(ctx, url, away, "anna", "s3cret-pw", headers = "X-Proxy-Key: proxy-s3cret")
    }

    // ------------------------------------------------------------ never in clear towards a public name

    @Test fun aPasswordNeverLeavesInClearTowardsAPublicName() {
        for (typed in listOf("music.example.org:$port", "https://music.example.org:$port", " music.example.org:$port/ ")) {
            for (answer in listOf(notHttp, null)) {
                notHttp = answer; seen.clear()
                val e = runCatching { signIn(typed) }.exceptionOrNull()
                assertTrue("$typed: the server has no https, the sign-in must fail: $e", e != null)
                assertEquals(typed, emptyList<String>(), inClear())
                assertTrue(seen.none { "s3cret" in it || "anna" in it })
                assertNull(ctx.tokens.get("subsonic"))
            }
        }
        // Quick Connect as well: its code is a sign-in too.
        seen.clear()
        assertTrue(runCatching { runBlocking { JellyfinProvider().quickConnectStart(ctx, "music.example.org:$port", "X-Proxy-Key: proxy-s3cret") } }.isFailure)
        assertEquals(emptyList<String>(), inClear())
    }

    @Test fun aHomeNameThatLeadsOutOfTheHouseIsAPublicOne() = runBlocking {
        // "nas" on mobile data, where the provider answers every unknown name with a page of its own.
        val asked = ArrayList<String>()
        Http.dns = names { host -> asked += host; listOf(InetAddress.getByAddress(host, byteArrayOf(93, 184.toByte(), 216.toByte(), 34))) }
        assertEquals("https://nas:$port", TypedAddress.resolve("nas:$port"))
        assertEquals("https://music.lan", TypedAddress.resolve("music.lan"))
        assertEquals("only looked up", listOf("nas", "music.lan"), asked)
        // One private address among public ones is not enough.
        Http.dns = names { h -> listOf(InetAddress.getByAddress(h, byteArrayOf(127, 0, 0, 1)), InetAddress.getByAddress(h, byteArrayOf(8, 8, 8, 8))) }
        assertEquals("https://nas:$port", TypedAddress.resolve("nas:$port"))
        assertEquals(emptyList<String>(), seen.toList())
    }

    @Test fun aPublicNameWithoutHttpsIsSaidInPlainWords() {
        for (typed in listOf("music.example.org:$port", "https://music.example.org:$port")) {
            val e = runCatching { signIn(typed) }.exceptionOrNull()
            assertTrue("$e", e is ProviderException)
            assertEquals("login_no_https(music.example.org:$port)", e!!.message)
        }
    }

    // ------------------------------------------------------------ at home

    @Test fun atHomeTheAddressWorksAsTyped() {
        for (typed in listOf("127.0.0.1:$port", "nas:$port", "music.lan:$port/", "localhost:$port")) for (answer in listOf(notHttp, null)) {
            notHttp = answer; seen.clear()
            signIn(typed)
            assertEquals("http://" + typed.trimEnd('/'), ctx.tokens.get("subsonic")!!.extra["url"])
            // https is tried first, and the look before the sign-in carries neither the password nor the proxy's key.
            assertFalse("https first", Regex("^[A-Z]+ /").containsMatchIn(seen.first()))
            assertFalse(inClear().first().let { "anna" in it || "s3cret" in it })
            assertTrue("and then the sign-in", inClear().drop(1).any { "u=anna" in it && "proxy-s3cret" in it })
            ctx.tokens.clear("subsonic")
        }
    }

    @Test fun theSecondAddressToo() {
        signIn("nas:$port", away = "music.lan:$port")
        assertEquals("http://music.lan:$port", ctx.tokens.get("subsonic")!!.extra["url2"])
    }

    @Test fun aSchemeTypedByHandIsNeverTouched() = runBlocking {
        for (t in listOf("http://music.example.org", "https://nas:4533", "http://nas:4533/navidrome/")) assertEquals(t.trimEnd('/'), TypedAddress.resolve(t))
        // A phone's keyboard starts with a capital letter.
        assertEquals("http://nas:4533", TypedAddress.resolve("Http://nas:4533"))
        assertEquals("nothing asked", emptyList<String>(), seen.toList())
        // https typed at home stays https, though the server has none.
        val e = runCatching { signIn("https://nas:$port") }.exceptionOrNull()
        assertEquals("login_no_https(nas:$port)", e?.message)
        assertEquals(emptyList<String>(), inClear())
    }

    @Test fun aServerThatIsOffIsNotTriedInClear() = runBlocking {
        val closed = nobody.port
        assertEquals("https://nas:$closed", TypedAddress.resolve("nas:$closed"))
    }

    @Test fun whichNamesAreHomes() {
        for (h in listOf("nas", "localhost", "192.168.1.5", "10.0.0.2", "172.20.0.3", "100.101.102.103", "nas.local", "music.lan", "x.home.arpa", "host.docker.internal", "[fd12::5]", "[::1]"))
            assertTrue(h, TypedAddress.isHome(h))
        for (h in listOf("example.org", "8.8.8.8", "172.32.0.1", "nas.example.org", "local.example.org", "[2001:db8::1]", ""))
            assertFalse(h, TypedAddress.isHome(h))
    }
}
