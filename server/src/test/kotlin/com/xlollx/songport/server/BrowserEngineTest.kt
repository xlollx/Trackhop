package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The browser of Desktop and Docker without one: where it is looked for, how it is started, how what it
 * holds becomes a connector's session, and who may see its window. What a real Chromium does with all
 * this is in [BrowserRealTest].
 */
class BrowserEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun reset() { BrowserEngine.place = null; BrowserEngine.missing = null; WebSites.forTests.clear() }

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun env() = ServerEnv(tmp.newFolder(), Strings.load(null), "http://localhost:8080")

    /** A browser that opens nothing and says what it was asked. */
    private class Pretend(override val shown: Boolean) : BrowserPlace {
        val asked = ArrayList<String>()
        override val name = "Pretend"
        override fun version() = "1"
        override fun window(profile: String, start: WindowStart): PlainWindow { asked += "window"; throw BrowserException("browser_error_start", "pretend") }
        override fun read(profile: String): BrowserSession { asked += "read"; throw BrowserException("browser_error_start", "pretend") }
        override fun driven(profile: String, start: WindowStart): BrowserSession { asked += "driven"; throw BrowserException("browser_error_start", "pretend") }
        override fun forget(profile: String) { asked += "forget $profile" }
        override fun startPage(next: String?) = StartPage(next)
    }

    @Test fun `the browser is looked for where each system installs it`() {
        val win = BrowserFinder.candidates(mapOf("ProgramFiles" to "C:\\Program Files", "LOCALAPPDATA" to "C:\\Users\\me\\AppData\\Local"), "Windows 11")
        assertEquals("C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe", win.first())
        assertTrue("Edge is on every Windows", win.any { it.endsWith("msedge.exe") })
        assertTrue(BrowserFinder.candidates(mapOf("HOME" to "/Users/me"), "Mac OS X").contains("/Users/me/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"))
        val linux = BrowserFinder.candidates(mapOf("PATH" to "/usr/bin"), "Linux")
        assertEquals("/usr/bin/google-chrome", linux.first())
        assertTrue("/snap/bin/chromium" in linux)
        assertEquals(listOf("/opt/mine"), BrowserFinder.candidates(mapOf("TRACKHOP_BROWSER" to " /opt/mine "), "Linux"))
        assertEquals(File("/usr/bin/chromium"), BrowserFinder.locate(mapOf("PATH" to "/usr/bin"), "Linux") { it.path == "/usr/bin/chromium" })
        assertNull(BrowserFinder.locate(mapOf("PATH" to "/usr/bin"), "Linux") { false })
        // A Snap browser may not open Trackhop's hidden folder.
        val data = File("/home/me/.local/share/trackhop")
        assertEquals(File("/home/me/snap/chromium/common/trackhop-browser"), BrowserFinder.profilesRoot(File("/snap/bin/chromium"), data, mapOf("HOME" to "/home/me")))
        assertEquals(File(data, "browser"), BrowserFinder.profilesRoot(File("/usr/bin/google-chrome"), data, mapOf("HOME" to "/home/me")))
    }

    @Test fun `there is a browser only where one can be used, and the page can say why not`() {
        val exe = tmp.newFile("chromium")
        val with = mapOf("TRACKHOP_BROWSER" to exe.path)
        fun set(edition: Html.Edition, env: Map<String, String>, officialOnly: Boolean = false, headless: Boolean = false) =
            BrowserEngine.configure(edition, env, officialOnly, headless, tmp.root, os = "Linux").let { (BrowserEngine.place != null) to BrowserEngine.missing }
        assertEquals(true to null, set(Html.Edition.DESKTOP, with))
        assertEquals("the Store's package has the official connectors only", false to null, set(Html.Edition.DESKTOP, with, officialOnly = true))
        assertEquals(false to null, set(Html.Edition.DESKTOP, mapOf("TRACKHOP_BROWSER" to "off")))
        assertEquals("no screen, no window", false to null, set(Html.Edition.DESKTOP, with, headless = true))
        assertEquals(false to "none", set(Html.Edition.DESKTOP, mapOf("TRACKHOP_BROWSER" to "/nowhere/chrome")))
        assertEquals(false to "package", set(Html.Edition.DESKTOP, with + ("FLATPAK_ID" to "org.trackhop.Trackhop")))
        assertEquals(false to "package", set(Html.Edition.DESKTOP, with + ("SNAP_NAME" to "trackhop")))
        assertEquals("a server uses its container, never a program of its own", false to "container", set(Html.Edition.SERVER, with))
        assertEquals(true to null, set(Html.Edition.SERVER, mapOf("TRACKHOP_BROWSER_HOST" to "trackhop-browser")))
        assertTrue(BrowserEngine.place!!.shown)
        // The key it is known by: made once, readable by nobody else.
        val key = File(tmp.root, "browser.key").readText()
        assertTrue(key.length >= 50)
        assertEquals(key, RemoteBrowser.keyIn(tmp.root, null))
        assertEquals("given", RemoteBrowser.keyIn(tmp.root, " given "))
    }

    @Test fun `the setting only turns it off, for that person`() {
        BrowserEngine.place = Pretend(shown = false)
        val one = env(); val two = env()
        assertTrue(BrowserEngine.on(one))
        BrowserEngine.turn(one, false)
        assertFalse(BrowserEngine.on(one))
        assertTrue(BrowserEngine.on(two))
        assertFalse(EngineSessions.offersSignIn(one, DeezerWebServerProvider()))
        assertTrue(EngineSessions.offersSignIn(two, DeezerWebServerProvider()))
        BrowserEngine.turn(one, true)
        assertTrue(BrowserEngine.on(one))
    }

    @Test fun `the window of the sign-in is an ordinary one`() {
        val l = BrowserLauncher(File("/usr/bin/chromium"), tmp.root, "Linux")
        val start = WindowStart("https://accounts.example.com/", 1100, 760, 2, "it-IT", "Europe/Rome")
        val window = l.arguments(BrowserLauncher.Mode.WINDOW, "p1", start)
        listOf("remote-debugging", "headless", "enable-automation", "user-agent", "disable-blink", "load-extension", "no-sandbox", "disable-web-security").forEach { bad ->
            assertTrue("$bad in $window", window.none { bad in it })
        }
        assertTrue("--lang=it-IT" in window)
        assertEquals("https://accounts.example.com/", window.last())
        // The page that is read has no network to say anything on.
        val read = l.arguments(BrowserLauncher.Mode.READ, "p1", null)
        assertTrue("--host-resolver-rules=MAP * ~NOTFOUND" in read)
        assertTrue("no port on this computer", "--remote-debugging-pipe" in read && read.none { "remote-debugging-port" in it })
        // What Trackhop drives keeps the browser's own name too, and says it is driven.
        val driven = l.arguments(BrowserLauncher.Mode.DRIVEN, "p1", WindowStart("about:blank", hidden = true))
        assertTrue(driven.none { "headless" in it || "user-agent" in it || "disable-blink" in it })
        // The container's: everything through the gate, this machine's own names too, WebRTC included.
        val gated = l.arguments(BrowserLauncher.Mode.WINDOW, "p1", start, proxy = "http://127.0.0.1:9")
        assertTrue("--proxy-server=http://127.0.0.1:9" in gated && "--proxy-bypass-list=<-loopback>" in gated && "--force-webrtc-ip-handling-policy=disable_non_proxied_udp" in gated)
        // Windows has no pipe to give: a port the system chooses, on this computer only.
        assertTrue("--remote-debugging-port=0" in BrowserLauncher(File("chrome.exe"), tmp.root, "Windows 11").arguments(BrowserLauncher.Mode.READ, "p1", null))
        assertEquals("ws://127.0.0.1:4711/devtools/browser/ab-c", BrowserLauncher.activePort("4711\n/devtools/browser/ab-c\n"))
        assertNull(BrowserLauncher.activePort("0\n/devtools/browser/x"))
        assertNull(BrowserLauncher.activePort("4711\n/elsewhere"))
    }

    @Test fun `a profile is one account's of one person, and says neither`() {
        val a = BrowserEngine.profile(File("/data/users/ann"), "spotify_bridge")
        assertNotEquals(a, BrowserEngine.profile(File("/data/users/bob"), "spotify_bridge"))
        assertNotEquals(a, BrowserEngine.profile(File("/data/users/ann"), "spotify_bridge@2"))
        assertTrue(Regex("[0-9a-f]{24}").matches(a))
        val l = BrowserLauncher(File("x"), tmp.root, "Linux")
        assertEquals("nothing climbs out of the folder", tmp.root, l.folder("../../etc").parentFile)
        // Signing out takes the profile too.
        val place = Pretend(shown = false).also { BrowserEngine.place = it }
        val env = env()
        listOf(AppleWebServerProvider(), SpotifyWebServerProvider(), DeezerWebServerProvider(), QobuzWebServerProvider(), AnghamiWebServerProvider(), GaanaWebServerProvider(),
            AudiomackWebServerProvider(), NeteaseWebServerProvider(), TunefindWebServerProvider(), LiveOneWebServerProvider(), YtmServerProvider()).forEach { p ->
            p.disconnect(env)
            assertEquals(p.id, "forget ${BrowserEngine.profile(env.dataDir, p.id)}", place.asked.last())
        }
    }

    @Test fun `each site's session is found in its cookies, and nothing more is kept than needed`() {
        val cookies = listOf(
            BrowserCookie("sp_dc", "DC1", ".spotify.com", httpOnly = true), BrowserCookie("sp_t", "T-outer", ".spotify.com"), BrowserCookie("sp_t", "T-inner", "open.spotify.com"),
            BrowserCookie("empty", "", ".spotify.com"), BrowserCookie("sp_dc", "other", ".notspotify.com"),
            BrowserCookie("media-user-token", "0.token%3D", ".music.apple.com"), BrowserCookie("myacinfo", "the Apple Account's own", ".apple.com"), BrowserCookie("aidsp", "x", "idmsa.apple.com"),
        )
        assertEquals("sp_dc=DC1; sp_t=T-inner", WebSites.SPOTIFY.session(cookies))
        assertEquals("media-user-token=0.token%3D", WebSites.APPLE.session(cookies))
        assertNull(WebSites.YTM.session(cookies))
        assertNull("a visitor's cookies are no session", WebSites.DEEZER.session(listOf(BrowserCookie("sid", "s", ".deezer.com"))))
        // What is found is what the paste form takes.
        assertEquals("sp_dc=DC1; sp_t=T-inner", pastedCookies(WebSites.SPOTIFY.session(cookies)!!, listOf("spotify.com"), "sp_dc"))
        val seeded = WebCookieJar.seed("sp_dc=DC1; __Host-sp_csrf_sid=C2; bad; =x", "open.spotify.com", "spotify.com", now = 0)
        assertEquals(listOf(".spotify.com", "open.spotify.com"), seeded.map { it.domain })
        assertTrue(seeded.all { it.secure && it.expires > 0 })
        assertEquals("sp_dc=DC1; __Host-sp_csrf_sid=C2".split("; ").sorted(), WebSites.SPOTIFY.session(seeded)!!.split("; ").sorted())
        // Every connector that takes a pasted session can be signed in to in the browser.
        installServerConnectors()
        com.xlollx.songport.providers.Providers.services().filterIsInstance<CookieConnector>().forEach { assertTrue(it.serviceId, WebSites.of(it.serviceId) != null) }
    }

    @Test fun `a window belongs to the page that opened it last`() {
        val s = EngineSessions.SignIn(WebSites.DEEZER)
        assertFalse(s.has(null)); assertFalse(s.has(""))
        val first = s.claim()
        assertTrue(first.length >= 39)
        assertTrue(s.has(first))
        val second = s.claim()
        assertFalse("the page that had it before no longer sees it", s.has(first))
        assertTrue(s.has(second))
        assertFalse(EngineSessions.SignIn(WebSites.DEEZER).has(second))
    }

    @Test fun `no window opens by itself for a session pasted on Desktop`() {
        val env = env()
        env.tokens.set("ytm_bridge", Tokens(accessToken = "SAPISID=x"))
        val here = Pretend(shown = false).also { BrowserEngine.place = it }
        assertFalse(EngineSessions.maySeed(env, "ytm_bridge"))
        assertNull(EngineSessions.renewCookies(env, "ytm_bridge", WebSites.YTM, "SAPISID=x"))
        assertNull(SpotifyPlayerToken.capture(env, "spotify_bridge", "sp_dc=x"))
        assertTrue(here.asked.isEmpty())
        // Signed in there, or with a container somebody added for it: it may.
        env.tokens.set("ytm_bridge", Tokens(accessToken = "SAPISID=x", extra = mapOf(EngineSessions.BROWSER to "1")))
        assertTrue(EngineSessions.maySeed(env, "ytm_bridge"))
        BrowserEngine.turn(env, false)
        assertFalse(EngineSessions.maySeed(env, "ytm_bridge"))
        BrowserEngine.turn(env, true)
        BrowserEngine.place = Pretend(shown = true)
        assertTrue(EngineSessions.maySeed(env, "spotify_bridge"))
    }

    @Test fun `a browser that does not open is said in the user's words, once`() {
        val env = env()
        BrowserEngine.place = Pretend(shown = false)
        val p = DeezerWebServerProvider()
        val s = EngineSessions.start(env, p, WindowStart(""))!!
        val until = System.currentTimeMillis() + 10_000
        while (s.running && System.currentTimeMillis() < until) Thread.sleep(20)
        assertEquals(EngineSessions.Step.FAILED, s.step)
        assertEquals(env.text("browser_error_start", "Deezer"), s.message)
        assertTrue("the text is there", s.message!!.contains("Deezer"))
        assertEquals(s, EngineSessions.takeEnded(env, p.id))
        assertNull(EngineSessions.takeEnded(env, p.id))
        assertFalse(p.isConnected(env))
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
}
