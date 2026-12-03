package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit

/**
 * The hidden browser of Desktop and Docker (BrowserEngine, EngineSessions, SpotifyPlayerToken): where
 * it is found, how its cookies become a connector's session, and what the web player's requests
 * say. Fixtures only; the last test drives a real Chromium on a local page, and runs only when
 * TRACKHOP_BROWSER_TEST names one (never against a real service).
 */
class BrowserEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun reset() { BrowserEngine.where = null; BrowserEngine.windows = false }

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun `the browser's port file names its socket`() {
        assertEquals("ws://127.0.0.1:41234/devtools/browser/ab-12", BrowserEngine.activePort("41234\n/devtools/browser/ab-12\n"))
        assertNull(BrowserEngine.activePort("41234\n"))
        assertNull(BrowserEngine.activePort("0\n/devtools/browser/x"))
        assertNull(BrowserEngine.activePort(""))
    }

    @Test fun `a window for the sign-in, none to renew`() {
        val p = File("/data/browser/spotify_bridge")
        val window = BrowserEngine.launchArgs("chrome", p, headless = false, startUrl = "https://accounts.example/login")
        assertEquals("chrome", window.first())
        assertTrue("--user-data-dir=${p.absolutePath}" in window)
        assertTrue("--remote-debugging-port=0" in window)
        assertFalse(window.any { it.startsWith("--headless") })
        assertEquals("https://accounts.example/login", window.last())
        val hidden = BrowserEngine.launchArgs("chrome", p, headless = true, startUrl = null)
        assertTrue("--headless=new" in hidden)
        assertEquals("about:blank", hidden.last())
    }

    @Test fun `Chrome first, then Edge, where each system installs them`() {
        val win = BrowserEngine.candidates(mapOf("ProgramFiles" to "C:\\PF", "LOCALAPPDATA" to "C:\\L"), "Windows 11")
        assertEquals("C:\\PF\\Google\\Chrome\\Application\\chrome.exe", win.first())
        assertTrue("C:\\PF\\Microsoft\\Edge\\Application\\msedge.exe" in win)
        val edgeOnly = BrowserEngine.locate(mapOf("ProgramFiles(x86)" to "C:\\X"), "Windows 10") { it.path.endsWith("msedge.exe") }
        assertEquals("C:\\X\\Microsoft\\Edge\\Application\\msedge.exe", edgeOnly?.path)
        val mac = BrowserEngine.candidates(mapOf("HOME" to "/Users/u"), "Mac OS X")
        assertEquals("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome", mac.first())
        // File's own separators: the test also runs on Windows.
        val snap = File("/snap/bin/chromium").path
        val linux = BrowserEngine.locate(mapOf("PATH" to "/usr/bin:/snap/bin"), "Linux") { it.path == snap }
        assertEquals(snap, linux?.path)
        assertEquals(listOf("/opt/my/chrome"), BrowserEngine.candidates(mapOf("TRACKHOP_BROWSER" to "/opt/my/chrome"), "Linux"))
        assertNull(BrowserEngine.locate(emptyMap(), "Linux") { false })
    }

    @Test fun `Desktop signs in with a window, Docker uses the Chromium next to it, the Store build none`() {
        val exe = tmp.newFile("chrome")
        BrowserEngine.configure(Html.Edition.DESKTOP, mapOf("TRACKHOP_BROWSER" to exe.path), officialOnly = false, headless = false)
        assertTrue(BrowserEngine.available)
        assertTrue(BrowserEngine.canSignIn)
        // A desktop without a screen: the browser renews, it does not show windows.
        BrowserEngine.configure(Html.Edition.DESKTOP, mapOf("TRACKHOP_BROWSER" to exe.path), officialOnly = false, headless = true)
        assertTrue(BrowserEngine.available)
        assertFalse(BrowserEngine.canSignIn)
        BrowserEngine.configure(Html.Edition.DESKTOP, mapOf("TRACKHOP_BROWSER" to exe.path), officialOnly = true, headless = false)
        assertFalse(BrowserEngine.available)
        BrowserEngine.configure(Html.Edition.DESKTOP, mapOf("TRACKHOP_BROWSER" to "off"), officialOnly = false, headless = false)
        assertFalse(BrowserEngine.available)
        // A server: nothing unless it is told where.
        BrowserEngine.configure(Html.Edition.SERVER, emptyMap(), officialOnly = false, headless = true)
        assertFalse(BrowserEngine.available)
        BrowserEngine.configure(Html.Edition.SERVER, mapOf("TRACKHOP_BROWSER_CDP" to "http://chromium:9222"), officialOnly = false, headless = true)
        assertEquals(BrowserEngine.Where.Remote("http://chromium:9222"), BrowserEngine.where)
        assertFalse(BrowserEngine.canSignIn)
        BrowserEngine.configure(Html.Edition.SERVER, mapOf("TRACKHOP_BROWSER" to exe.path), officialOnly = false, headless = true)
        assertTrue(BrowserEngine.where is BrowserEngine.Where.Local)
        assertFalse(BrowserEngine.canSignIn)
    }

    @Test fun `each account has its own profile, gone on disconnect`() {
        val data = tmp.newFolder("data")
        val p = BrowserEngine.profileDir(data, "spotify_bridge@2")
        assertEquals(File(data, "browser/spotify_bridge_2"), p)
        File(p, "Default").mkdirs()
        BrowserEngine.forget(data, "spotify_bridge@2")
        assertFalse(p.exists())
    }

    /** Storage.getCookies as Chromium answers it (made-up values). */
    private val cdpCookies = json(
        """{"cookies":[
          {"name":"sp_dc","value":"DC1","domain":".spotify.com","path":"/","expires":1830000000.5,"httpOnly":true,"secure":true},
          {"name":"sp_t","value":"T-outer","domain":".spotify.com","path":"/","expires":-1,"httpOnly":false,"secure":true},
          {"name":"sp_t","value":"T-inner","domain":"open.spotify.com","path":"/","expires":-1,"httpOnly":false,"secure":true},
          {"name":"empty","value":"","domain":".spotify.com","path":"/"},
          {"name":"SAPISID","value":"G1","domain":".google.com","path":"/","secure":true},
          {"name":"arl","value":"A1","domain":".deezer.com","path":"/","httpOnly":true,"secure":true}
        ]}""",
    )

    @Test fun `the browser's cookies become the connector's Cookie header, HttpOnly ones too`() {
        val cookies = WebCookieJar.fromCdp(cdpCookies)
        assertEquals(6, cookies.size)
        assertTrue(cookies.first { it.name == "sp_dc" }.httpOnly)
        // Only the site's, one value per name (the most specific domain's), no empty ones.
        assertEquals("sp_dc=DC1; sp_t=T-inner", WebCookieJar.header(cookies, WebSites.SPOTIFY.domains))
        assertEquals("arl=A1", WebCookieJar.header(cookies, WebSites.DEEZER.domains))
        assertNull(WebCookieJar.header(cookies, listOf("example.com")))
        assertTrue(WebSites.SPOTIFY.signedIn(cookies))
        assertTrue(WebSites.DEEZER.signedIn(cookies))
        // Google's SAPISID before the redirect to YouTube: not signed in to YouTube Music yet.
        assertFalse(WebSites.YTM.signedIn(cookies))
        assertTrue(WebSites.YTM.signedIn(cookies + BrowserCookie("SAPISID", "Y1", ".youtube.com")))
        // The header is what the paste form takes: the connectors read it back the same.
        assertEquals("sp_dc=DC1; sp_t=T-inner", pastedCookies(WebCookieJar.header(cookies, WebSites.SPOTIFY.domains)!!, WebSites.SPOTIFY.domains, "sp_dc"))
    }

    @Test fun `a stored session is seeded into a browser that has none`() {
        val seeded = WebCookieJar.seed("sp_dc=DC1; __Host-sp_csrf_sid=C2; bad; =x", WebSites.SPOTIFY)
        assertEquals(listOf("sp_dc", "__Host-sp_csrf_sid"), seeded.map { it.name })
        assertEquals(".spotify.com", seeded[0].domain)
        assertEquals("open.spotify.com", seeded[1].domain)
        assertTrue(seeded.all { it.secure })
        assertTrue(WebSites.SPOTIFY.signedIn(seeded))
        val j = seeded[0].toJson()
        assertEquals("DC1", j.text("value"))
        assertNull(j["expires"])
    }

    @Test fun `the browser's answers and events are told apart`() {
        val cdp = Cdp()
        cdp.received("""{"method":"Network.requestWillBeSent","sessionId":"S1","params":{"requestId":"7"}}""")
        cdp.received("""{"id":99,"result":{}}""")
        cdp.received("not json")
        val e = cdp.events.poll(1, TimeUnit.SECONDS)
        assertEquals("Network.requestWillBeSent", e?.method)
        assertEquals("S1", e?.session)
        assertEquals("7", e?.params?.text("requestId"))
        assertNull(cdp.events.poll())
    }

    @Test fun `the web player's calls carry its bearer and client token`() {
        val seen = SpotifyPlayerToken.Seen()
        SpotifyPlayerToken.request("1", "https://open.spotify.com/", json("""{"Accept":"text/html"}"""), seen, now = 1_000)
        SpotifyPlayerToken.request("2", "https://www.example.com/x", json("""{"authorization":"Bearer NOT-OURS"}"""), seen, now = 1_000)
        assertNull(seen.token)
        SpotifyPlayerToken.request(
            "3", "https://api-partner.spotify.com/pathfinder/v2/query",
            json("""{"Authorization":"Bearer BQ-made-up","client-token":"CT-made-up","Spotify-App-Version":"1.2.3.4.gabcdef0"}"""), seen, now = 1_000,
        )
        assertEquals("BQ-made-up", seen.token?.value)
        assertEquals(1_000 + 30 * 60_000L, seen.token?.expiresAt)
        assertEquals("CT-made-up", seen.clientToken)
        assertEquals("1.2.3.4.gabcdef0", seen.appVersion)
    }

    @Test fun `the player's own token request is answered with the token and its end`() {
        val seen = SpotifyPlayerToken.Seen()
        SpotifyPlayerToken.request("9", "https://open.spotify.com/api/token?reason=init&productType=web-player", json("{}"), seen)
        assertEquals(setOf("9"), seen.tokenRequests)
        SpotifyPlayerToken.tokenAnswer("""{"clientId":"c","accessToken":"BQ-token","accessTokenExpirationTimestampMs":1999,"isAnonymous":false}""", seen)
        assertEquals("BQ-token", seen.token?.value)
        assertEquals(1999L, seen.token?.expiresAt)
        val visitor = SpotifyPlayerToken.Seen()
        SpotifyPlayerToken.tokenAnswer("""{"accessToken":"BQ-anon","isAnonymous":true}""", visitor)
        assertTrue(visitor.anonymous)
        assertNull(visitor.token)
        SpotifyPlayerToken.tokenAnswer("<html>", visitor)
        assertNull(visitor.token)
        assertFalse(SpotifyPlayerToken.isTokenRequest("https://open.spotify.com/api/tokens"))
        assertTrue(SpotifyPlayerToken.isTokenRequest("https://open.spotify.com/get_access_token?reason=transport"))
    }

    @Test fun `without the engine nothing is captured or renewed`() {
        assertNull(SpotifyPlayerToken.capture(tmp.root, "spotify_bridge", "sp_dc=x", null))
        assertNull(EngineSessions.renewCookies(tmp.root, "ytm", WebSites.YTM, "SAPISID=x", null))
    }

    /** A real Chromium on a local page: its cookies (HttpOnly too) and its requests' headers, as the connectors read them. */
    @Test fun `a real browser hands over its cookies and the page's request headers`() {
        val exe = System.getenv("TRACKHOP_BROWSER_TEST")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue("set TRACKHOP_BROWSER_TEST to a Chromium to run", exe?.isFile == true)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = if (ex.requestURI.path == "/") "<html><script>fetch('/api',{headers:{'Authorization':'Bearer page-own'}})</script></html>" else "{}"
            if (ex.requestURI.path == "/") ex.responseHeaders.add("Set-Cookie", "sid=S1; Path=/; HttpOnly")
            ex.responseHeaders.add("Content-Type", if (ex.requestURI.path == "/") "text/html" else "application/json")
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            BrowserEngine.where = BrowserEngine.Where.Local(exe!!, listOf("--no-sandbox"))
            val base = "http://127.0.0.1:${server.address.port}/"
            val site = WebSite("test", "Test", base, base, listOf("127.0.0.1"), "sid", "127.0.0.1")
            val (auth, cookies) = EngineSessions.visit<String>(tmp.root, "test", site, stored = null, userAgent = null) { _, _, e ->
                if (e.method != "Network.requestWillBeSent") return@visit null
                val req = e.params.obj("request") ?: return@visit null
                if (req.text("url")?.endsWith("/api") != true) null else req.obj("headers")?.entries?.firstOrNull { it.key.equals("authorization", true) }?.value?.toString()
            }
            assertEquals("\"Bearer page-own\"", auth)
            assertEquals("sid=S1", cookies)
            assertTrue(BrowserEngine.profileDir(tmp.root, "test").isDirectory)

            // The same browser reached as Docker reaches its Chromium container: a fresh context, seeded with the stored session.
            val profile = tmp.newFolder("remote")
            val chrome = ProcessBuilder(BrowserEngine.launchArgs(exe.path, profile, headless = true, startUrl = null, extra = listOf("--no-sandbox")))
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            try {
                var ws: String? = null
                repeat(100) { if (ws == null) { ws = runCatching { BrowserEngine.activePort(File(profile, "DevToolsActivePort").readText()) }.getOrNull(); if (ws == null) Thread.sleep(200) } }
                val port = Regex(":(\\d+)/").find(ws!!)!!.groupValues[1]
                BrowserEngine.where = BrowserEngine.Where.Remote("http://localhost:$port")
                val sent = arrayOfNulls<String>(1)
                server.createContext("/seeded") { ex ->
                    sent[0] = ex.requestHeaders.getFirst("Cookie")
                    val bytes = "<html>seeded</html>".toByteArray()
                    ex.responseHeaders.add("Content-Type", "text/html")
                    ex.sendResponseHeaders(200, bytes.size.toLong())
                    ex.responseBody.use { it.write(bytes) }
                }
                val (loaded, remoteCookies) = EngineSessions.visit<Boolean>(tmp.root, "remote", site, stored = "__Host-sid=S9", userAgent = null, url = base + "seeded") { _, _, e ->
                    if (e.method == "Page.loadEventFired") true else null
                }
                assertEquals(true, loaded)
                assertEquals("__Host-sid=S9", sent[0])
                assertEquals("__Host-sid=S9", remoteCookies)
            } finally {
                chrome.destroyForcibly()
            }
        } finally {
            server.stop(0)
        }
    }
}
