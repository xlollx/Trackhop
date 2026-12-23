package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.util.Base64

/** A server with SONGPORT_PASSWORD, one person: the browser's own box (Basic) as it always was, and next to it a sign-in page with a session. */
class PasswordWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private val opened = mutableListOf<() -> Unit>()

    private class Reply(val status: Int, val headers: List<Pair<String, String>>, val body: String) {
        fun all(name: String) = headers.filter { it.first.equals(name, true) }.map { it.second }
        fun header(name: String) = all(name).firstOrNull()
        val session get() = all("Set-Cookie").firstOrNull { "trackhop_session" in it.substringBefore('=') }
    }

    private inner class Server(val dir: File = tmp.newFolder(), password: String? = "sekret", user: String? = null, baseUrl: String = "http://127.0.0.1", edition: Html.Edition = Html.Edition.SERVER, desktop: Boolean = false) {
        val env = ServerEnv(dir, Strings(emptyMap()), baseUrl)
        private val server = Web(env, Runner(env), Auth(env), password, "9.9.9", edition, user = user).start(0, loopbackOnly = desktop).also { s -> opened += { s.stop(0) } }
        val port = server.address.port
        fun ask(method: String, path: String, vararg headers: Pair<String, String>, body: String = ""): Reply = Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 20_000
            val all = (mapOf("Host" to "127.0.0.1:$port") + headers.toMap()).entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
            val length = if (method == "POST") "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\n" else ""
            s.getOutputStream().write("$method $path HTTP/1.1\r\n$all${length}Connection: close\r\n\r\n$body".toByteArray())
            val text = String(s.getInputStream().readBytes())
            val head = text.substringBefore("\r\n\r\n").split("\r\n")
            Reply(head[0].split(' ')[1].toInt(), head.drop(1).map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }, text.substringAfter("\r\n\r\n"))
        }
        val own get() = "Origin" to "http://127.0.0.1:$port"
        fun login(password: String, vararg headers: Pair<String, String>, more: String = "") = ask("POST", "/login", own, PAGE, *headers, body = "password=$password$more")
        fun session() = "Cookie" to login("sekret").session!!.substringBefore(';')
    }

    @Before fun setUp() { installServerConnectors() }
    @After fun tearDown() { opened.forEach { runCatching { it() } } }

    // ------------------------------------------------------------------ Basic, as it was

    @Test fun scriptsAndTheBrowsersBoxGetWhatTheyAlwaysGot() {
        val s = Server()
        for (accept in listOf(emptyArray(), arrayOf("Accept" to "*/*"), arrayOf("Accept" to "application/json"), arrayOf("Accept" to "*/*", IPHONE))) {
            for ((method, path) in listOf("GET" to "/", "GET" to "/log", "POST" to "/syncs/all")) {
                val r = s.ask(method, path, *accept)
                assertEquals(401, r.status)
                assertEquals("Basic realm=\"Trackhop\", charset=\"UTF-8\"", r.header("WWW-Authenticate"))
                assertEquals("Password required", r.body)
            }
        }
        val right = "Authorization" to basic("anyone:sekret")
        for (ua in listOf(CHROME, IPHONE, SAFARI)) {
            assertEquals(200, s.ask("GET", "/", right, PAGE, ua).status)
            assertEquals(303, s.ask("POST", "/settings", right, s.own, PAGE, ua, body = "action=theme&theme=dark").status)
        }
        assertEquals("a script's change, with no Origin", 303, s.ask("POST", "/settings", right, body = "action=theme&theme=light").status)
        assertEquals(401, s.ask("GET", "/", "Authorization" to basic("anyone:wrong")).status)
        assertEquals("no session is made for whoever sends the password each time", null, s.ask("GET", "/", right, PAGE).session)
        assertFalse(File(s.dir, "sessions.json").exists())
        // The API keeps its own token: neither the page's password nor its session opens it.
        assertEquals(s.ask("GET", "/api/v1/status").status, s.ask("GET", "/api/v1/status", s.session()).status)
        assertTrue(s.ask("GET", "/api/v1/status", s.session()).status != 200)
        s.ask("POST", "/mcp", s.session(), s.own, body = "{}").let { assertEquals("nor an assistant's address", s.ask("POST", "/mcp", s.own, body = "{}").status, it.status); assertTrue("${it.status}", it.status == 401 || it.status == 403) }
        assertEquals("ok", s.ask("GET", "/health").body)
    }

    @Test fun aBrowserWithTheBoxStillGetsItWithThePageUnderneath() {
        val s = Server()
        for (ua in listOf(CHROME, SAFARI)) {
            val r = s.ask("GET", "/log?x=1", PAGE, ua)
            assertEquals(401, r.status)
            assertTrue(r.header("WWW-Authenticate")!!.startsWith("Basic "))
            assertTrue(r.body.contains("""action="/login"""") && r.body.contains("""value="/log?x=1""""))
            assertFalse("no version before signing in", r.body.contains("9.9.9"))
        }
    }

    // ------------------------------------------------------------------ the sign-in page

    @Test fun anIPhoneGoesToThePageAndStaysSignedIn() {
        val s = Server()
        for (ua in listOf(IPHONE, IPAD_APP)) {
            val r = s.ask("GET", "/tools?q=a", PAGE, ua)
            assertEquals(303, r.status); assertEquals("/login?next=%2Ftools%3Fq%3Da", r.header("Location")); assertEquals(null, r.header("WWW-Authenticate"))
        }
        val page = s.ask("GET", "/login", PAGE, IPHONE)
        assertEquals(200, page.status); assertEquals(null, page.header("WWW-Authenticate"))
        for (part in Regex("""<(?:link|script|img)[^>]+(?:href|src)="(/[^"]+)"""").findAll(page.body).map { it.groupValues[1] }) assertEquals("$part must not ask for the password", 200, s.ask("GET", part).status)
        val r = s.login("sekret", IPHONE, more = "&next=%2Ftools")
        assertEquals(303, r.status); assertEquals("/tools", r.header("Location"))
        val set = r.session!!
        assertTrue(set, set.contains("HttpOnly") && set.contains("SameSite=Lax") && set.contains("Path=/;") && !set.contains("Secure"))
        val cookie = "Cookie" to set.substringBefore(';')
        assertEquals(200, s.ask("GET", "/", cookie, PAGE, IPHONE).status)
        assertEquals(303, s.ask("POST", "/settings", cookie, s.own, PAGE, body = "action=theme&theme=dark").status)
        assertEquals("/", s.ask("GET", "/login", cookie, PAGE).header("Location"))
        assertFalse(set.substringBefore(';').substringAfter('=') in File(s.dir, "sessions.json").readText())
        // A restart keeps it; a new password in the settings ends it.
        val again = Server(s.dir); val renamed = cookie.second.substringAfter('=')
        assertEquals(200, again.ask("GET", "/", "Cookie" to "trackhop_session_${again.port}=$renamed").status)
        val changed = Server(s.dir, password = "another")
        assertEquals(401, changed.ask("GET", "/", "Cookie" to "trackhop_session_${changed.port}=$renamed").status)
        assertEquals("another Trackhop's cookie, on another port", 401, s.ask("GET", "/", "Cookie" to "trackhop_session_1=$renamed").status)
    }

    @Test fun signingOutEndsTheSessionAndOnlySomebodyInSignsOutEverybody() {
        val s = Server()
        val a = s.session(); val b = s.session(); val c = s.session()
        assertTrue(s.ask("GET", "/settings", a).body.contains("id=\"sign-out\""))
        // Whoever sends the password sees the list too: a lost phone is signed out from there.
        assertEquals(3, Regex("Last here").findAll(s.ask("GET", "/settings", "Authorization" to basic("x:sekret")).body).count())
        assertFalse("nobody used the page: nothing new in Settings", Server().let { it.ask("GET", "/settings", "Authorization" to basic("x:sekret")).body }.contains("id=\"sign-out\""))
        val out = s.ask("POST", "/logout", a, s.own)
        assertTrue(out.session!!.contains("Max-Age=0"))
        assertEquals(401, s.ask("GET", "/", a).status); assertEquals(200, s.ask("GET", "/", b).status)
        s.ask("POST", "/logout", body = "all=1"); s.ask("POST", "/logout", a, s.own, body = "all=1")
        assertEquals("a stranger signs nobody out", 200, s.ask("GET", "/", b).status)
        s.ask("POST", "/logout", b, s.own, body = "all=1")
        assertEquals(401, s.ask("GET", "/", c).status)
        assertEquals("by a link nothing ends", 404, s.ask("GET", "/logout", s.session()).status)
    }

    @Test fun theUserNameCountsWhenItIsSet() {
        val s = Server(user = "Anna")
        assertTrue(s.ask("GET", "/login").body.contains("""<label for="user">"""))
        assertEquals(401, s.login("sekret").status)
        assertEquals(401, s.login("sekret", more = "&user=bob").status)
        val r = s.login("sekret", more = "&user=anna")
        assertEquals(303, r.status)
        assertEquals(200, s.ask("GET", "/", "Cookie" to r.session!!.substringBefore(';')).status)
    }

    @Test fun wrongPasswordsWaitAndBothWaysCountTogether() {
        val s = Server()
        val inside = s.session()
        // From here on, another client than the one that signed in: the proxy names it.
        val bot = "X-Forwarded-For" to "203.0.113.9"
        repeat(LoginLimit.FREE - 1) { assertEquals(401, s.login("guess$it", bot).status) }
        assertEquals(401, s.ask("GET", "/", "Authorization" to basic("me:guess-more"), bot).status)
        val waits = s.login("sekret", bot)
        assertEquals("not even the right one is looked at", 429, waits.status)
        assertTrue(waits.header("Retry-After")!!.toInt() >= 1); assertEquals(null, waits.session)
        assertEquals("the other way in waits as well", 401, s.ask("GET", "/", "Authorization" to basic("me:sekret"), bot).status)
        assertEquals("whoever is in goes on", 200, s.ask("GET", "/", inside, bot).status)
    }

    @Test fun eachBrowserIsInTheListAndGoesOutAlone() {
        val s = Server()
        val phone = "Cookie" to s.login("sekret", IPHONE).session!!.substringBefore(';')
        val pc = "Cookie" to s.login("sekret", CHROME).session!!.substringBefore(';')
        val list = s.ask("GET", "/settings", pc).body
        assertTrue(list.contains("<b>iPhone</b>") && list.contains("""<b>Chrome on Linux</b> <span class="badge">this one</span>"""))
        val id = Regex("""action="/logout"[^>]*><input type="hidden" name="id" value="([0-9a-f]{16})"""").find(list)!!.groupValues[1]
        assertEquals("a stranger signs nobody out", 200, s.ask("POST", "/logout", s.own, body = "id=$id").let { s.ask("GET", "/", phone).status })
        assertEquals("/settings#sign-out", s.ask("POST", "/logout", pc, s.own, body = "id=$id").header("Location"))
        assertEquals(401, s.ask("GET", "/", phone).status); assertEquals(200, s.ask("GET", "/", pc).status)
        // A new id at each sign-in, never the browser's; the one it had is over.
        val again = s.login("sekret", pc).session!!.substringBefore(';')
        assertTrue(again != pc.second); assertEquals(401, s.ask("GET", "/", pc).status)
        val mine = "trackhop_session_${s.port}=${"A".repeat(43)}"
        assertTrue(s.login("sekret", "Cookie" to mine).session!!.substringBefore(';') != mine); assertEquals(401, s.ask("GET", "/", "Cookie" to mine).status)
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(File(s.dir, "sessions.json").toPath())))
    }

    @Test fun aSessionLivesAsLongAsItIsUsedUpTo180DaysAndTheyAreNotEndless() {
        val day = 86_400_000L
        val f = File(tmp.newFolder(), "sessions.json")
        val s = Sessions(f, "admin")
        val t = s.create("admin", "pw", "iPhone", 3)
        val start = System.currentTimeMillis()
        fun until() = Regex(""""until":(\d+)""").find(f.readText())!!.groupValues[1].toLong()
        assertFalse("the same day nothing moves", s.used(t, start + 1_000))
        assertTrue(s.used(t, start + 20 * day)); assertTrue(until() - start in 49 * day..51 * day)
        assertFalse(s.used(t, start + 20 * day + 1_000))
        s.used(t, start + 45 * day); s.used(t, start + 170 * day)
        assertTrue("180 days in all", until() - start in 179 * day..180 * day + 60_000)
        assertFalse(s.used(t, start + 179 * day))
        repeat(5) { Thread.sleep(2); s.create("admin", "pw", "b$it", 3) }
        assertEquals(3, s.browsers("admin", "pw", null).size)
        assertTrue("another password ends them all", s.browsers("admin", "new", null).isEmpty())
        // A file of an older version: who is in stays in, for the days it had.
        val token = "old-token"; val key = MultiUser.sha256(token)
        f.writeText("""{"$key":{"user":"anna","until":${System.currentTimeMillis() + day}}}""")
        assertEquals("anna", Sessions(f, "admin").user(token, "pw"))
    }

    @Test fun nothingOnTheWireLetsThePasswordBeTriedElsewhere() {
        val a = Server(); val b = Server()
        fun known(s: Server) = s.login("sekret").all("Set-Cookie").first { it.startsWith(KnownBrowser.COOKIE) }.substringBefore(';').substringAfter('=')
        val value = known(a); val (nonce, sig) = value.split('.')
        // As it was made up to 2.4.6: from the password alone, so a list of passwords could be tried against it.
        val old = javax.crypto.Mac.getInstance("HmacSHA256").run { init(javax.crypto.spec.SecretKeySpec("sekret".toByteArray(), "HmacSHA256")); doFinal("known browser\n$nonce\n".toByteArray()).joinToString("") { "%02x".format(it) } }
        assertFalse(sig == old)
        // The same after a restart, unknown to another server with the same password.
        val again = Server(a.dir)
        fun asks(s: Server) = s.login("sekret", "Cookie" to "${KnownBrowser.COOKIE}=$value").all("Set-Cookie").any { it.startsWith(KnownBrowser.COOKIE) }
        assertFalse(asks(again)); assertTrue(asks(b)); assertTrue(asks(Server(a.dir).also { File(a.dir, KnownBrowser.FILE).delete() }.let { Server(a.dir) }))
    }

    @Test fun thePageSaysWhatHttpMeansAndIsKeptNowhere() {
        val s = Server(baseUrl = "https://music.example.org")
        val plain = s.ask("GET", "/login"); val safe = s.ask("GET", "/login", "Host" to "music.example.org")
        assertTrue(plain.body.contains("crosses the network without encryption")); assertFalse(safe.body.contains("without encryption"))
        assertEquals("no-store", plain.header("Cache-Control"))
        assertTrue(plain.body.contains("""autocomplete="username"""") && plain.body.contains("""autocomplete="current-password"""") && plain.body.contains("""method="post""""))
        assertEquals("a password in the address is not read", 200, s.ask("GET", "/login?password=sekret").status)
        val named = Server(user = "Anna")
        val a = named.login("sekret", more = "&user=bob").body; val b = named.login("wrong", more = "&user=anna").body
        assertTrue(a.contains("Wrong user name or password.") && b.contains("Wrong user name or password."))
    }

    @Test fun theServersPhonePageEscapesTheHostAndGivesNoCodeOfIt() {
        val s = Server(); val auth = "Authorization" to basic("x:sekret")
        for (host in listOf("\"><script>alert(1)</script>", "evil.example/x", "a b", "192.168.1.20:8080@evil.example", "x\" onload=\"y")) {
            val r = s.ask("GET", "/settings/phone", auth, "Host" to host)
            assertEquals(200, r.status)
            assertFalse(host, r.body.contains("<svg role") || r.body.contains("QR code of this server"))
            assertFalse(host, r.body.contains("<script>alert") || r.body.contains("\" onload=\"y"))
        }
    }

    // ------------------------------------------------------------------ other sites

    @Test fun anotherSitesFormChangesNothingWithTheCookie() {
        val s = Server(); val c = s.session()
        for (h in listOf("Origin" to "https://evil.example", "Origin" to "null", "Origin" to "http://127.0.0.1:1", "Sec-Fetch-Site" to "cross-site", "Sec-Fetch-Site" to "same-site", "Referer" to "https://evil.example/x",
            // Said nothing, or said well by a header that is not the Origin: with a cookie that is not enough.
            "X-Nothing" to "x", "Sec-Fetch-Site" to "same-origin", "Referer" to "http://127.0.0.1:${s.port}/settings")) {
            assertEquals("$h", 403, s.ask("POST", "/settings", c, h, body = "action=theme&theme=dark").status)
            assertEquals("$h", 403, s.ask("POST", "/logout", c, h).status)
            assertEquals("$h", 403, s.ask("POST", "/login", h, body = "password=sekret").status)
        }
        assertEquals("system", Theme.of(s.env))
        assertEquals("the password in the request goes on as before, cookie or not", 303, s.ask("POST", "/settings", c, "Authorization" to basic("x:sekret"), body = "action=theme&theme=system").status)
        assertEquals(200, s.ask("GET", "/", c).status)
        // Nobody is sent elsewhere after signing in.
        for (next in listOf("https%3A%2F%2Fevil.example", "%2F%2Fevil.example", "%2F%5Cevil.example", "javascript%3Aalert(1)")) assertEquals(next, "/", s.login("sekret", more = "&next=$next").header("Location"))
        assertTrue(s.ask("GET", "/login?next=%2F%22%3E%3Cscript%3E").body.contains("/&quot;&gt;&lt;script&gt;"))
    }

    @Test fun secureOnlyWhereTheAddressIsHttps() {
        val s = Server(baseUrl = "https://music.example.org")
        val https = arrayOf("X-Forwarded-Proto" to "https", "Origin" to "https://127.0.0.1:${s.port}")
        assertTrue(s.login("sekret", *https).session!!.endsWith("; Secure"))
        assertEquals("the proxy says https, the page says http", 403, s.login("sekret", "X-Forwarded-Proto" to "https").status)
        val proxied = s.ask("POST", "/login", "Host" to "music.example.org", "Origin" to "https://music.example.org", body = "password=sekret").session!!
        assertTrue(proxied, proxied.endsWith("; Secure") && proxied.startsWith("__Host-trackhop_session=") && proxied.contains("; Path=/;") && !proxied.contains("Domain"))
        val c = "Cookie" to proxied.substringBefore(';')
        assertEquals(200, s.ask("GET", "/", "Host" to "music.example.org", c).status)
        assertEquals("a page of http in between cannot post to it", 403, s.ask("POST", "/settings", "Host" to "music.example.org", "Origin" to "http://music.example.org", c, body = "action=theme&theme=dark").status)
        assertEquals("nor set a cookie that counts", 401, s.ask("GET", "/", "Host" to "music.example.org", "Cookie" to c.second.removePrefix("__Host-")).status)
        val sub = Server(baseUrl = "https://nas.example.org/trackhop")
        val under = sub.ask("POST", "/trackhop/login", "Host" to "nas.example.org", "Origin" to "https://nas.example.org", body = "password=sekret").session!!
        assertTrue(under, under.startsWith("__Secure-trackhop_session=") && under.contains("; Path=/trackhop;") && under.endsWith("; Secure"))
        assertEquals(200, sub.ask("GET", "/trackhop/", "Host" to "nas.example.org", "Cookie" to under.substringBefore(';')).status)
        // The same server by its plain home address: a Secure cookie would be thrown away, and the page would ask for ever.
        assertFalse(s.login("sekret").session!!.contains("Secure"))
    }

    // ------------------------------------------------------------------ where there is no password

    @Test fun withoutAPasswordAndOnDesktopThereIsNoSignInPage() {
        for (s in listOf(Server(password = null), Server(password = null, edition = Html.Edition.DESKTOP, desktop = true))) {
            assertEquals(200, s.ask("GET", "/", PAGE, IPHONE).status)
            assertEquals(404, s.ask("GET", "/login").status)
            assertFalse(s.ask("GET", "/settings").body.contains("id=\"sign-out\""))
            assertFalse(File(s.dir, "sessions.json").exists())
        }
    }

    @Test fun theServersPhonePageGivesTheAddressAndNothingSecret() {
        val s = Server(); val c = s.session()
        assertTrue("on this machine only", s.ask("GET", "/settings/phone", c).body.contains("only works on this machine"))
        val page = s.ask("GET", "/settings/phone", c, "Host" to "192.168.1.20:${s.port}").let { if (it.status == 200) it else s.ask("GET", "/settings/phone", "Authorization" to basic("x:sekret"), "Host" to "192.168.1.20:${s.port}") }
        assertTrue(page.body.contains("<code>http://192.168.1.20:${s.port}</code>") && page.body.contains("Add to Home Screen"))
        assertFalse(page.body.contains("sekret"))
        assertTrue(Server(password = null).let { it.ask("GET", "/settings/phone", "Host" to "192.168.1.20:${it.port}") }.body.contains("SONGPORT_PASSWORD"))
        assertEquals("nothing to switch there", 200, s.ask("POST", "/settings/phone", c, s.own, body = "action=on&password=x").status)
        assertFalse(File(s.dir, PhoneAccess.FILE).exists())
    }

    private companion object {
        val PAGE = "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        val IPHONE = "User-Agent" to "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"
        val IPAD_APP = "User-Agent" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko)"
        val SAFARI = "User-Agent" to "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15"
        val CHROME = "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
        fun basic(s: String) = "Basic " + Base64.getEncoder().encodeToString(s.toByteArray())
    }
}
