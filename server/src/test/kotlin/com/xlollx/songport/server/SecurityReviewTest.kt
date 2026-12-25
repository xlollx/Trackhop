package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** The fixes of the security review of 04/12/2026 on a single-user server and on Desktop (the shared server's: MultiUserTest). */
class SecurityReviewTest {
    @get:Rule val tmp = TemporaryFolder()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val servers = ArrayList<HttpServer>()

    @After fun stop() { servers.forEach { it.stop(0) } }

    private fun env() = ServerEnv(tmp.newFolder(), Strings(emptyMap()), "http://127.0.0.1:8080")
    private fun start(web: Web, loopbackOnly: Boolean = false): String =
        web.start(0, loopbackOnly).also { servers += it }.let { "http://127.0.0.1:${it.address.port}" }
    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())

    /** A GET with a Host header of the test's choosing (HttpClient will not send one). */
    private fun statusWithHost(base: String, host: String, auth: String? = null): Int = Socket("127.0.0.1", URI(base).port).use { s ->
        s.getOutputStream().apply {
            write("GET /log HTTP/1.1\r\nHost: $host\r\n${auth?.let { "Authorization: $it\r\n" } ?: ""}Connection: close\r\n\r\n".toByteArray())
            flush()
        }
        s.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
    }

    private fun post(base: String, path: String, body: String, cookie: String? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .apply { cookie?.let { header("Cookie", it) } }.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun location(r: HttpResponse<String>) = r.headers().firstValue("Location").orElse("")

    /** Point 4: DNS rebinding. Without a password the pages answer only to names a web page cannot point at the server. */
    @Test fun aServerWithoutAPasswordAnswersOnlyToLocalNames() {
        val e = env()
        val base = start(Web(e, Runner(e), Auth(e), null, "test").also { it.extraHosts = setOf("music.example.org") })
        for (h in listOf("127.0.0.1:8080", "localhost:8080", "[::1]:8080", "192.168.1.10:8080", "nas:8080", "trackhop", "nas.local", "box.lan:8080", "home.home.arpa", "music.example.org")) {
            assertNotEquals(h, 403, statusWithHost(base, h))
        }
        for (h in listOf("evil.example", "evil.example:8080", "192.168.1.10.evil.example", "localhost.evil.example", "nas.local.evil.example")) {
            assertEquals(h, 403, statusWithHost(base, h))
        }
        // With a password every name works: a reverse proxy's too.
        val e2 = env()
        val base2 = start(Web(e2, Runner(e2), Auth(e2), "sekret", "test"))
        assertEquals(401, statusWithHost(base2, "trackhop.example.org"))
        assertEquals(200, statusWithHost(base2, "trackhop.example.org", "Basic " + b64("me:sekret")))
        // SONGPORT_HOSTS (commas) and SONGPORT_URL's host.
        assertEquals(setOf("a.example", "b.example", "music.example.org"), Config(mapOf("SONGPORT_HOSTS" to "a.example, B.example", "SONGPORT_URL" to "https://music.example.org/trackhop")).extraHosts)
        assertTrue(localName(null))
    }

    /** Point 2: one address for everyone and no proxy. A browser that signed in before is not kept waiting by a guesser. */
    @Test fun aKnownBrowserSignsInWhileAGuesserOnTheSameAddressWaits() {
        val e = env()
        val base = start(Web(e, Runner(e), Auth(e), "sekret", "test"))
        fun get(auth: String, cookie: String? = null) = client.send(
            HttpRequest.newBuilder(URI("$base/log")).header("Authorization", "Basic " + b64(auth)).apply { cookie?.let { header("Cookie", it) } }.GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        val first = get("me:sekret")
        assertEquals(200, first.statusCode())
        val header = first.headers().allValues("Set-Cookie").first { it.startsWith(KnownBrowser.COOKIE + "=") }
        assertTrue(header, header.contains("HttpOnly") && header.contains("SameSite=Lax"))
        val known = header.substringBefore(';')
        repeat(LoginLimit.FREE) { assertEquals(401, get("bot:guess$it").statusCode()) }
        assertEquals("a browser never signed in waits with the address, and is told so", 429, get("me:sekret").statusCode())
        val again = get("me:sekret", known)
        assertEquals(200, again.statusCode())
        assertTrue(again.headers().allValues("Set-Cookie").none { it.startsWith(KnownBrowser.COOKIE + "=") })
        assertEquals("a made-up cookie is none", 429, get("me:sekret", "${KnownBrowser.COOKIE}=00.11").statusCode())
        // The cookie's own guesses count for it alone.
        repeat(LoginLimit.FREE) { assertEquals(401, get("me:typo$it", known).statusCode()) }
        assertEquals(429, get("me:sekret", known).statusCode())
    }

    /** Point 3: on Desktop, another user or program of the computer gets neither a new API token nor the sealed copy. */
    @Test fun onDesktopOnlyTheBrowserTrackhopOpenedGetsATokenOrTheSignIns() {
        Features.v2 = true
        try {
            val e = env()
            val base = start(Web(e, Runner(e), Auth(e), null, "test"), loopbackOnly = true)
            val refused = post(base, "/tools/api", "action=token")
            assertEquals(303, refused.statusCode())
            assertTrue(location(refused), location(refused).contains("err="))
            assertFalse(Api.enabled(e))
            val pw = "correct-horse-1"
            assertTrue(location(post(base, "/tools/config", "action=encrypted&password=$pw&password2=$pw")).contains("err="))

            val unlock = client.send(HttpRequest.newBuilder(URI(LocalOwner.openUrl(base))).GET().build(), HttpResponse.BodyHandlers.ofString())
            assertEquals(303, unlock.statusCode())
            val owner = unlock.headers().firstValue("Set-Cookie").get()
            assertTrue(owner, owner.startsWith(LocalOwner.COOKIE + "=") && owner.contains("HttpOnly") && owner.contains("SameSite=Strict"))
            val made = post(base, "/tools/api", "action=token", owner.substringBefore(';'))
            assertEquals(200, made.statusCode())
            assertTrue(Api.enabled(e))
            val sealed = post(base, "/tools/config", "action=encrypted&password=$pw&password2=$pw", owner.substringBefore(';'))
            assertTrue(com.xlollx.songport.data.EncryptedBackup.isEncrypted(sealed.body()))

            // A code works once; a made-up cookie is none.
            val url = LocalOwner.openUrl(base)
            assertTrue(client.send(HttpRequest.newBuilder(URI(url)).GET().build(), HttpResponse.BodyHandlers.ofString()).headers().firstValue("Set-Cookie").isPresent)
            assertFalse(client.send(HttpRequest.newBuilder(URI(url)).GET().build(), HttpResponse.BodyHandlers.ofString()).headers().firstValue("Set-Cookie").isPresent)
            assertTrue(location(post(base, "/tools/api", "action=token", "${LocalOwner.COOKIE}=made-up")).contains("err="))
        } finally { Features.v2 = Features.START }
    }

    /** Point 9: a person's Trackhop on a shared server sits behind its sign-in: it is not "a server without a password". */
    @Test fun aSharedServersPersonIsNotAServerWithoutAPassword() {
        val e = env()
        assertTrue(Web(e, Runner(e), Auth(e), null, "test").unprotected)
        val e2 = env()
        assertFalse(Web(e2, Runner(e2), Auth(e2), null, "test", account = Html.Account("anna", false)).unprotected)
    }

    /** Point 8: "back" goes only to a path of this server. */
    @Test fun backGoesOnlyToAPathOfThisServer() {
        for (bad in listOf("//evil.example", "/\\evil.example", "https://evil.example", "/tools\r\nSet-Cookie: x=1", "")) assertEquals(bad, "/", MultiUser.safeNext(bad))
        assertEquals("/tools/x?y=1", MultiUser.safeNext("/tools/x?y=1"))
        val e = env()
        val base = start(Web(e, Runner(e), Auth(e), null, "test"))
        assertEquals("/tools", location(post(base, "/tools/interrupted", "kind=x&id=y&back=%2F%5Cevil.example")))
        assertEquals("/syncs", location(post(base, "/tools/interrupted", "kind=x&id=y&back=%2Fsyncs")))
    }

    /** A change from another address is refused as always; a browser is told why, and which line puts a reverse proxy right. */
    @Test fun aRefusedChangeSaysWhyToABrowserAndTheSameAsEverToAScript() {
        val e = ServerEnv(tmp.newFolder(), Strings.load(null), "http://127.0.0.1:8080/trackhop")
        val web = Web(e, Runner(e), Auth(e), null, "test")
        val base = start(web)
        fun add(origin: String, vararg more: String) = client.send(
            HttpRequest.newBuilder(URI("$base/connectors/add")).header("Origin", origin).header("Content-Type", "application/x-www-form-urlencoded")
                .apply { if (more.isNotEmpty()) headers(*more) }.POST(HttpRequest.BodyPublishers.ofString("service=csv")).build(), HttpResponse.BodyHandlers.ofString(),
        ).also { assertEquals(403, it.statusCode()); assertFalse("nothing was done", "csv" in e.store.data.settings.connectors) }

        val html = arrayOf("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
        for (script in listOf(add("https://music.example.org"), add("https://music.example.org", "Accept", "*/*"), add("https://music.example.org", "Accept", "application/json")))
            assertEquals("Cross-site request refused", script.body())

        // Behind a proxy that changes Host: over https the browser says same-origin, over http it says nothing.
        val proxied = add("https://Music.example.org:8443", *html, "Sec-Fetch-Site", "same-origin").body()
        assertTrue(proxied, "SONGPORT_URL=https://music.example.org:8443/trackhop\n" in proxied && "proxy_set_header Host \$http_host;" in proxied)
        assertTrue("both addresses", "The request comes from https://Music.example.org:8443, while Trackhop answers at ${URI(base).authority}, 127.0.0.1:8080." in proxied)
        assertFalse("another site sent you here" in proxied)
        val plain = add("http://nas:9000", *html).body()
        assertTrue(plain, "SONGPORT_URL=http://nas:9000/trackhop\n" in plain && "another site sent you here" in plain)

        // Another site: never the line that would let it in.
        for (site in listOf("cross-site", "same-site")) add("https://evil.example", *html, "Sec-Fetch-Site", site).body().let {
            assertFalse(it, "SONGPORT_URL" in it)
            assertTrue("another site sent you here" in it)
        }
        for (odd in listOf("null", "https://a\"><script>alert(1)</script>", "https://a\nSONGPORT_PASSWORD=".replace("\n", " "), "file://x")) add(odd, *html).body().let {
            assertFalse(odd, "SONGPORT_URL" in it || "<script>alert" in it)
        }
    }
}
