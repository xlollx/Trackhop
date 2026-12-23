package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * "Use from your phone" on Desktop (docs-dev/phone-access.md): off, Desktop is what it was; on, each
 * attack of the threat model against real sockets. The home network is stood in for by 127.0.0.2.
 */
class PhoneDoorTest {
    @get:Rule val tmp = TemporaryFolder()
    private val opened = mutableListOf<() -> Unit>()
    private var now = 1_800_000_000_000L
    private val mac = "aa:bb:cc:dd:ee:01"

    /** The network the computer is on, as the test says. */
    private inner class Look : NetworkLook {
        var nets: List<HomeNet> = listOf(HomeNet("wlan0", InetAddress.getByName(HOME), "127.0.0.254", mac))
        var looks = 0
        override fun signature() = nets.joinToString { it.signature }
        override fun networks(): List<HomeNet> { looks++; return nets }
    }

    private class Reply(val status: Int, val headers: List<Pair<String, String>>, val body: String) {
        fun header(name: String) = headers.firstOrNull { it.first.equals(name, true) }?.second
        val cookie get() = header("Set-Cookie")?.substringBefore(';')
        val location get() = header("Location").orEmpty()
    }

    /** One raw request: Host, Origin and the rest are exactly what the test says. Null when the connection is closed without an answer. */
    private fun ask(ip: String, port: Int, method: String, path: String, headers: Map<String, String>, body: String = ""): Reply? = Socket(ip, port).use { s ->
        s.soTimeout = 20_000
        val sb = StringBuilder("$method $path HTTP/1.1\r\n")
        headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        if (body.isNotEmpty() || method == "POST") sb.append("Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.toByteArray().size}\r\n")
        s.getOutputStream().write((sb.toString() + "Connection: close\r\n\r\n" + body).toByteArray())
        val all = ByteArrayOutputStream().also { o -> runCatching { s.getInputStream().copyTo(o) } }.toByteArray()
        val text = String(all, Charsets.ISO_8859_1)
        if (text.isEmpty()) return null
        val head = text.substringBefore("\r\n\r\n").split("\r\n")
        val raw = all.copyOfRange(text.indexOf("\r\n\r\n") + 4, all.size)
        val hs = head.drop(1).map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
        Reply(head[0].split(' ')[1].toInt(), hs, String(raw))
    }

    private inner class Desk(val dir: File = tmp.newFolder(), val look: Look = Look()) {
        val env = ServerEnv(dir, Strings(emptyMap()), "http://127.0.0.1:0")
        val logged = mutableListOf<String>()
        val web = Web(env, Runner(env), Auth(env), null, "9.9.9", Html.Edition.DESKTOP, onQuit = { quits++ })
        var quits = 0
        private val server: HttpServer = web.start(0, loopbackOnly = true).also { s -> opened += { s.stop(0) } }
        val ownPort = server.address.port
        val access = PhoneAccess(dir, { now }, { logged += it })
        val door = PhoneDoor(web, access, freePort(), look, { now }, { logged += it }, { "desk.local" }, watching = false, neighbour = { it.isLoopbackAddress }, links = web.phoneLinks(dir))
        val port get() = access.port
        val at get() = "$HOME:$port"

        init { web.phoneDoor = door; door.begin(); opened += { access.turnOff(); door.turnOff() } }

        fun on(password: String = PASSWORD) { assertNull(door.turnOn(password, door.around(fresh = true).map { it.key }.toSet())) }
        fun phone(method: String, path: String, cookie: String? = null, body: String = "", extra: Map<String, String> = emptyMap()): Reply? =
            ask(HOME, port, method, path, mapOf("Host" to at) + (if (method == "POST") mapOf("Origin" to "http://$at") else emptyMap()) + (cookie?.let { mapOf("Cookie" to it) } ?: emptyMap()) + extra, body)
        fun away(method: String, path: String, cookie: String? = null, body: String = "", extra: Map<String, String> = emptyMap()): Reply? =
            ask("127.0.0.1", port, method, path, TAILSCALE + (if (method == "POST") mapOf("Origin" to "https://$TS") else emptyMap()) + (cookie?.let { mapOf("Cookie" to it) } ?: emptyMap()) + extra, body)
        /** A phone paired with a new code: its cookie. */
        fun pair(name: String = "iPhone"): String = phone("POST", "/phone/pair", body = "c=${access.newCode().long}&name=$name")!!.cookie!!
        fun own(method: String, path: String, body: String = "", cookie: String? = null) = ask("127.0.0.1", ownPort, method, path,
            mapOf("Host" to "127.0.0.1:$ownPort") + (if (method == "POST") mapOf("Origin" to "http://127.0.0.1:$ownPort") else emptyMap()) + (cookie?.let { mapOf("Cookie" to it) } ?: emptyMap()), body)!!
        /** The cookie of the window Trackhop opened itself. */
        fun owner(): String = own("GET", LocalOwner.openUrl("")).cookie!!
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }
    private fun closed(ip: String, port: Int) = runCatching { Socket(ip, port).close() }.isFailure

    @Before fun setUp() { installServerConnectors(); Features.v2 = true; Tailnet.ask = { null } }
    @After fun tearDown() { opened.reversed().forEach { runCatching { it() } }; Features.v2 = Features.START }

    // ------------------------------------------------------------------ off: exactly as today

    @Test fun offThereIsNoSocketNoFileNoLookAtTheNetworkAndNoThread() {
        val before = Thread.getAllStackTraces().keys.count { it.name == "phone-door" }
        val look = Look()
        val d = Desk(look = look)
        assertFalse(d.access.on)
        assertFalse(File(d.dir, PhoneAccess.FILE).exists())
        assertEquals("nothing asks the system about the network", 0, look.looks)
        assertEquals(before, Thread.getAllStackTraces().keys.count { it.name == "phone-door" })
        // As usePhones starts it, with its watch.
        val port = freePort()
        d.web.usePhones(d.dir, port)
        assertEquals(before, Thread.getAllStackTraces().keys.count { it.name == "phone-door" })
        assertTrue(closed("127.0.0.1", port)); assertTrue(closed(HOME, port))
        assertFalse(File(d.dir, PhoneAccess.FILE).exists())
    }

    @Test fun offAndOnTheComputersOwnPageAnswersAsItDid() {
        val d = Desk()
        fun asToday() {
            assertEquals(200, d.own("GET", "/").status)
            assertTrue("no password for the computer itself", d.own("GET", "/").header("WWW-Authenticate") == null)
            assertEquals(403, ask("127.0.0.1", d.ownPort, "GET", "/", mapOf("Host" to "evil.example:${d.ownPort}"))!!.status)
            assertEquals(403, ask("127.0.0.1", d.ownPort, "GET", "/", mapOf("Host" to "192.168.1.20:${d.ownPort}"))!!.status)
            assertEquals(403, ask("127.0.0.1", d.ownPort, "GET", "/", mapOf("Host" to "127.0.0.1:${d.ownPort}", "X-Forwarded-For" to "100.64.1.2"))!!.status)
            assertEquals(403, ask("127.0.0.1", d.ownPort, "GET", "/", TAILSCALE)!!.status)
            assertTrue("this port is on 127.0.0.1 only", closed(HOME, d.ownPort))
        }
        asToday(); d.on(); d.door.setAway(true, TS); asToday(); d.door.turnOff(); asToday()
    }

    @Test fun aFileThatCannotBeReadIsOff() {
        val dir = tmp.newFolder()
        for (text in listOf("{", "[]", """{"on":true,"port":8643}""", """{"on":true,"port":99999999,"password":{"salt":"a","rounds":1,"hash":"b"}}""", """{"on":true,"port":8643,"password":{"salt":"a"},"phones":[{"id":"x"}]}""")) {
            File(dir, PhoneAccess.FILE).writeText(text)
            val a = PhoneAccess(dir)
            assertFalse(text, a.on); assertTrue(a.phones.isEmpty())
        }
    }

    // ------------------------------------------------------------------ the switch

    @Test fun aPasswordIsNeededAndNotAnEasyOne() {
        val d = Desk()
        for (weak in listOf("", "short", "aaaaaaaaaaaaaaa", "trackhop-trackhop", "Password12345")) assertNotNull(weak, d.door.turnOn(weak, emptySet()))
        assertFalse(d.access.on); assertFalse(File(d.dir, PhoneAccess.FILE).exists())
        assertNull(d.access.passwordProblem(PhoneAccess.proposedPassword()))
        assertTrue(PhoneAccess.proposedPassword() != PhoneAccess.proposedPassword())
        d.on()
        val kept = File(d.dir, PhoneAccess.FILE).readText()
        assertFalse(PASSWORD in kept)
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(File(d.dir, PhoneAccess.FILE).toPath())))
    }

    @Test fun onlyTrackhopsOwnWindowTurnsItOnOrMakesACode() {
        val d = Desk()
        val key = d.door.around(fresh = true).single().key
        assertTrue(d.own("POST", "/settings/phone", "action=on&password=$PASSWORD&net=$key").location.contains("err="))
        assertFalse(d.access.on)
        assertFalse("the proposed password is the owner's to see", d.own("GET", "/settings/phone").body.contains("name=\"password\""))
        val owner = d.owner()
        assertTrue(d.own("GET", "/settings/phone", cookie = owner).body.contains("Turn on and show the code"))
        assertEquals("/settings/phone?pair=1", d.own("POST", "/settings/phone", "action=on&password=$PASSWORD&net=$key", owner).location)
        assertTrue(d.access.on)
        val shown = d.own("GET", "/settings/phone?pair=1", cookie = owner).body
        assertTrue(shown.contains("<svg") && shown.contains(PhoneView.spaced(d.access.shownCode()!!.short)))
        assertFalse(shown.contains(PASSWORD))
        val other = d.own("GET", "/settings/phone?pair=1").body
        assertFalse(other.contains(PhoneView.spaced(d.access.shownCode()!!.short)))
        assertTrue(d.own("POST", "/settings/phone", "action=out-all").location.contains("err="))
        assertTrue(d.own("GET", "/settings").body.contains("""<a href="/settings/phone">Use from your phone</a>"""))
    }

    @Test fun offClosesAtOnceAndOnAgainFindsThePhonesAndThePort() {
        val d = Desk(); d.on()
        val port = d.port
        val c = d.pair()
        assertEquals(200, d.phone("GET", "/", c)!!.status)
        d.door.turnOff()
        assertTrue(closed(HOME, port)); assertTrue(closed("127.0.0.1", port))
        d.on("another-Strong-1")
        assertEquals("the home screen's icon holds the port", port, d.port)
        assertEquals(200, d.phone("GET", "/", c)!!.status)
        // Trackhop started again on the same folder.
        val again = PhoneAccess(d.dir, { now })
        assertTrue(again.on); assertEquals(port, again.port); assertEquals(1, again.livePhones().size)
    }

    @Test fun aTakenPortIsSaidAndAnotherIsUsed() {
        val d = Desk()
        val first = d.door.let { val f = it.javaClass.getDeclaredField("firstPort"); f.isAccessible = true; f.getInt(it) }
        ServerSocket().use { s ->
            s.bind(java.net.InetSocketAddress(HOME, first))
            d.on()
            assertTrue(d.port in first + 1..first + 9)
            assertNull(d.door.trouble)
        }
        d.door.turnOff()
        val port = d.port
        // Taken later, by another program, while Trackhop was closed.
        d.access.turnOn(port)
        ServerSocket().use { s ->
            s.bind(java.net.InetSocketAddress(HOME, port))
            d.door.tick(full = true)
            assertTrue(d.door.trouble!!.contains("$port"))
        }
        d.door.tick(full = true)
        assertNull(d.door.trouble); assertFalse(closed(HOME, port))
    }

    // ------------------------------------------------------------------ getting in

    @Test fun nothingButTheSignInWithoutASession() {
        val d = Desk(); d.on()
        for (p in listOf("/", "/settings", "/connectors", "/log", "/playlists", "/tools", "/settings/phone", "/files/x.csv", "/unlock?c=x", "/api/v1/status", "/mcp", "/.well-known/oauth-authorization-server", "/cal/x.ics")) {
            val r = d.phone("GET", p)!!
            assertEquals(p, 303, r.status); assertEquals(p, "/phone/in", r.location); assertEquals(p, "", r.body)
        }
        for (p in listOf("/quit", "/show", "/syncs/all", "/settings", "/api/v1/reset", "/sw.js")) assertEquals(p, 401, d.phone("POST", p)!!.status)
        assertEquals(0, d.quits)
        assertEquals(405, d.phone("PUT", "/")!!.status)
        // What is everybody's: no version, no state, nobody's name.
        assertEquals("ok", d.phone("GET", "/health")!!.body)
        assertEquals(200, d.phone("GET", "/icon-192.png")!!.status)
        val page = d.phone("GET", "/phone/in")!!.body
        assertFalse(page.contains("9.9.9")); assertFalse(page.contains("/quit")); assertFalse(page.contains("trackhop-external"))
        // A made-up session, and the API's key of the command line, are none.
        assertEquals(303, d.phone("GET", "/", "trackhop_phone=made-up")!!.status)
        assertEquals(303, d.phone("GET", "/", "trackhop_owner=x")!!.status)
    }

    @Test fun aCodePairsOnePhoneOnceAndForFiveMinutes() {
        val d = Desk(); d.on()
        val code = d.access.newCode()
        // Opening the link (a camera's preview) does not use it.
        repeat(2) { assertTrue(d.phone("GET", "/phone/pair?c=${code.long}")!!.body.contains("""action="/phone/pair"""")) }
        val r = d.phone("POST", "/phone/pair", body = "c=${code.long}&name=Anna%27s+%3Cb%3EiPhone")!!
        assertEquals(303, r.status)
        val set = r.header("Set-Cookie")!!
        assertTrue(set, set.contains("HttpOnly") && set.contains("SameSite=Strict") && set.contains("Path=/;"))
        val home = d.phone("GET", "/", r.cookie)!!
        assertEquals(200, home.status)
        assertEquals("Anna's <b>iPhone", d.access.livePhones().single().name)
        assertTrue(d.own("GET", "/settings/phone").body.contains("Anna&#39;s &lt;b&gt;iPhone"))
        // Used: neither of its two forms works again.
        assertNull(d.phone("POST", "/phone/pair", body = "c=${code.long}")!!.cookie)
        assertNull(d.phone("POST", "/phone/in", body = "typed=${code.short}")!!.cookie)
        assertEquals(410, d.phone("GET", "/phone/pair?c=${code.long}")!!.status)
        // Old; replaced by a newer one; none at all.
        val old = d.access.newCode(); now += PhoneAccess.CODE_MS + 1
        assertNull(d.phone("POST", "/phone/pair", body = "c=${old.long}")!!.cookie)
        val replaced = d.access.newCode(); d.access.newCode()
        assertNull(d.phone("POST", "/phone/pair", body = "c=${replaced.long}")!!.cookie)
        assertNull(d.phone("POST", "/phone/pair", body = "")!!.cookie)
        assertEquals(1, d.access.livePhones().size)
    }

    @Test fun theShortCodeAndThePasswordWorkToo() {
        val d = Desk(); d.on()
        val code = d.access.newCode()
        val typed = PhoneView.spaced(code.short).lowercase().replace(" ", "+")
        assertNotNull(d.phone("POST", "/phone/in", body = "typed=$typed")!!.cookie)
        assertNotNull(d.phone("POST", "/phone/in", body = "typed=$PASSWORD")!!.cookie)
        assertNull(d.phone("POST", "/phone/in", body = "typed=${PASSWORD}x")!!.cookie)
        assertNull(d.phone("POST", "/phone/in", body = "typed=")!!.cookie)
        d.door.turnOff(); d.on("another-Strong-1")
        assertNull("the old password", d.phone("POST", "/phone/in", body = "typed=$PASSWORD")!!.cookie)
        assertNotNull(d.phone("POST", "/phone/in", body = "typed=another-Strong-1")!!.cookie)
    }

    @Test fun guessingIsSlowedAndPairingByQrIsNot() {
        val d = Desk(); d.on()
        val inside = d.pair()
        repeat(LoginLimit.FREE) { assertTrue(d.phone("POST", "/phone/in", body = "typed=guess-$it")!!.location.endsWith("e=no")) }
        // Now it waits: not even the right one is looked at, and the wait grows.
        assertTrue(d.phone("POST", "/phone/in", body = "typed=$PASSWORD")!!.location.endsWith("e=wait"))
        assertTrue(d.phone("POST", "/phone/in", body = "typed=${d.access.newCode().short}")!!.location.endsWith("e=wait"))
        now += 1_500
        assertTrue(d.phone("POST", "/phone/in", body = "typed=guess-again")!!.location.endsWith("e=no"))
        now += 1_500
        assertTrue(d.phone("POST", "/phone/in", body = "typed=$PASSWORD")!!.location.endsWith("e=wait"))
        assertEquals("a phone already in is not kept waiting", 200, d.phone("GET", "/", inside)!!.status)
        assertNotNull(d.phone("POST", "/phone/pair", body = "c=${d.access.newCode().long}")!!.cookie)
        // A made-up address in a header does not start the count again: on the home address it is refused.
        assertNull(d.phone("POST", "/phone/in", body = "typed=$PASSWORD", extra = mapOf("X-Forwarded-For" to "192.168.1.99")))
    }

    @Test fun theHomeScreenAppGetsItsOwnSessionOfTheSamePhoneOnce() {
        val d = Desk(); d.on()
        val r = d.phone("POST", "/phone/pair", body = "c=${d.access.newCode().long}&name=iPhone")!!
        val k = r.location.substringAfter("k=")
        val steps = d.phone("GET", r.location, r.cookie)!!
        assertTrue(steps.body.contains("Add to Home Screen"))
        assertTrue("the icon opens this address", steps.body.contains("/phone/app.webmanifest?k=$k"))
        assertTrue(d.phone("GET", "/phone/app.webmanifest?k=$k")!!.body.contains(""""start_url": "/phone/home?k=$k""""))
        // The home-screen app, without Safari's cookie: opening is not enough, its press is.
        assertNull(d.phone("GET", "/phone/home?k=$k")!!.cookie)
        val app = d.phone("POST", "/phone/home", body = "k=$k")!!
        assertEquals("/", app.location)
        assertEquals(200, d.phone("GET", "/", app.cookie)!!.status)
        assertEquals(200, d.phone("GET", "/", r.cookie)!!.status)
        assertEquals("one phone, two sessions", 1, d.access.livePhones().size)
        // Used: the icon's address is now just Trackhop.
        assertNull(d.phone("POST", "/phone/home", body = "k=$k")!!.cookie)
        assertEquals("/", d.phone("GET", "/phone/home?k=$k", app.cookie)!!.location)
        // Signing the phone out ends both; a code left over does nothing after that.
        val late = d.phone("POST", "/phone/pair", body = "c=${d.access.newCode().long}")!!
        d.access.livePhones().forEach { d.access.signOut(it.id) }
        assertEquals(303, d.phone("GET", "/", app.cookie)!!.status)
        assertEquals(303, d.phone("GET", "/", r.cookie)!!.status)
        assertNull(d.phone("POST", "/phone/home", body = "k=${late.location.substringAfter("k=")}")!!.cookie)
        val old = d.phone("POST", "/phone/pair", body = "c=${d.access.newCode().long}")!!
        now += PhoneAccess.HANDOFF_MS + 1
        assertNull(d.phone("POST", "/phone/home", body = "k=${old.location.substringAfter("k=")}")!!.cookie)
    }

    @Test fun phonesAreSignedOutOneByOneAllTogetherByThemselvesAndByTime() {
        val d = Desk(); d.on(); val owner = d.owner()
        val a = d.pair("A"); val b = d.pair("B"); val c = d.pair("C")
        val id = d.access.livePhones().first { it.name == "A" }.id
        d.own("POST", "/settings/phone", "action=out&id=$id", owner)
        assertEquals(303, d.phone("GET", "/", a)!!.status); assertEquals(200, d.phone("GET", "/", b)!!.status)
        val out = d.phone("POST", "/phone/out", b)!!
        assertTrue(out.header("Set-Cookie")!!.contains("Max-Age=0"))
        assertEquals(303, d.phone("GET", "/", b)!!.status); assertEquals(200, d.phone("GET", "/", c)!!.status)
        d.own("POST", "/settings/phone", "action=out-all", owner)
        assertEquals(303, d.phone("GET", "/", c)!!.status)
        // Used every 20 days it lives 180 days; left alone, 30.
        val used = d.pair("used"); val left = d.pair("left")
        d.access.networks.size
        repeat(8) { now += 20 * DAY; assertEquals("day ${(it + 1) * 20}", 200, d.phone("GET", "/", used)!!.status) }
        assertEquals(303, d.phone("GET", "/", left)!!.status)
        now += 21 * DAY
        assertEquals(303, d.phone("GET", "/", used)!!.status)
    }

    @Test fun theFileOpensNothing() {
        val d = Desk(); d.on(); val c = d.pair()
        val code = d.access.newCode()
        val kept = File(d.dir, PhoneAccess.FILE).readText() + d.logged.joinToString("\n")
        for (secret in listOf(c.substringAfter('='), code.long, code.short, PASSWORD)) assertFalse(secret in kept)
        assertTrue(PhoneNetwork.sha256(c.substringAfter('=')) in kept)
        assertEquals("the hash is not the session", 303, d.phone("GET", "/", "trackhop_phone=" + PhoneNetwork.sha256(c.substringAfter('=')))!!.status)
        assertFalse("nor is the router's hardware address written", mac in kept)
    }

    // ------------------------------------------------------------------ attacks from the network and from other pages

    @Test fun onlyTheVeryAddressIsAnswered() {
        val d = Desk(); d.on(); val c = d.pair()
        fun status(host: String?) = ask(HOME, d.port, "GET", "/", listOfNotNull(host?.let { "Host" to it }, "Cookie" to c).toMap())?.status
        assertEquals(200, status(d.at)); assertEquals(200, status("desk.local:${d.port}")); assertEquals(200, status("DESK.local:${d.port}"))
        for (bad in listOf("evil.example", "evil.example:${d.port}", "localhost:${d.port}", "127.0.0.1:${d.port}", HOME, "$HOME:80", "192.168.1.20:${d.port}", "other.local:${d.port}", "desk.local.evil.example:${d.port}", "desk", "$HOME:${d.port}@evil.example", TS, ""))
            assertEquals(bad, 403, status(bad))
        assertTrue(status(null).let { it == 403 || it == 400 })
    }

    @Test fun anotherSitesPageChangesNothing() {
        val d = Desk(); d.on(); val c = d.pair()
        fun post(headers: Map<String, String>) = ask(HOME, d.port, "POST", "/settings", mapOf("Host" to d.at, "Cookie" to c) + headers, "action=theme&theme=dark")!!.status
        for (origin in listOf("http://evil.example", "null", "http://$HOME", "http://$HOME:${d.port + 1}", "https://$HOME:${d.port}", "http://desk.local:${d.port}", "http://127.0.0.1:${d.ownPort}", "")) assertEquals(origin, 403, post(mapOf("Origin" to origin)))
        assertEquals("no Origin at all", 403, post(emptyMap()))
        assertEquals(403, post(mapOf("Referer" to "http://${d.at}/settings")))
        assertEquals("system", Theme.of(d.env))
        assertEquals(303, post(mapOf("Origin" to "http://${d.at}")))
        assertEquals("dark", Theme.of(d.env))
        // Neither can it sign in for the person, or read with their cookie.
        assertEquals(403, ask(HOME, d.port, "POST", "/phone/in", mapOf("Host" to d.at, "Origin" to "http://evil.example"), "typed=$PASSWORD")!!.status)
        fun get(vararg h: Pair<String, String>) = d.phone("GET", "/log", c, extra = h.toMap())!!.status
        assertEquals(403, get("Origin" to "http://evil.example"))
        assertEquals(403, get("Sec-Fetch-Site" to "cross-site", "Sec-Fetch-Mode" to "no-cors", "Sec-Fetch-Dest" to "image"))
        assertEquals(403, get("Sec-Fetch-Site" to "cross-site", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "iframe"))
        assertEquals(200, get("Sec-Fetch-Site" to "cross-site", "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Dest" to "document"))
        val page = d.phone("GET", "/", c)!!
        assertEquals("DENY", page.header("X-Frame-Options"))
        assertTrue(page.header("Content-Security-Policy")!!.contains("frame-ancestors 'none'"))
        assertEquals("nosniff", page.header("X-Content-Type-Options"))
        assertNull("no page elsewhere may read ours", page.header("Access-Control-Allow-Origin"))
    }

    @Test fun nobodyFromOutsideThePrivateNetworkIsHeard() {
        val none = { _: String -> null as String? }
        fun home(ip: String, header: (String) -> String? = none) = PhoneGate.from(PhoneAccess.Side.HOME, InetAddress.getByName(ip), header)
        for (ip in listOf("192.168.1.50", "10.3.2.1", "172.16.0.9", "172.31.255.1")) assertEquals(ip, home(ip))
        for (ip in listOf("8.8.8.8", "172.32.0.1", "100.64.1.1", "169.254.1.1", "127.0.0.1", "2001:db8::1", "fe80::1", "fd00::1", "::1")) assertNull(ip, home(ip))
        for (h in listOf("X-Forwarded-For", "Forwarded", "X-Real-IP", "CF-Connecting-IP", "Via", "X-Forwarded-Host")) assertNull(h, home("192.168.1.50") { if (it == h) "1.2.3.4" else null })
    }

    // ------------------------------------------------------------------ the network changes

    @Test fun onAnotherNetworkTheDoorClosesAndOpensAgainAtHome() {
        val d = Desk(); d.on(); val c = d.pair()
        val home = d.look.nets
        // A café: the same numbers, another router.
        d.look.nets = listOf(home[0].copy(gatewayMac = "00:11:22:33:44:55"))
        now += PhoneDoor.LOOK_MS + 1
        d.door.tick()
        assertTrue(closed(HOME, d.port)); assertTrue(d.door.homeAddresses().isEmpty())
        assertFalse(d.door.around().single().allowed)
        assertTrue(d.own("GET", "/settings/phone", cookie = d.owner()).body.contains("You are on another network"))
        // Nothing at all (cable out), then home.
        d.look.nets = emptyList(); d.door.tick()
        assertTrue(closed(HOME, d.port))
        d.look.nets = home; d.door.tick()
        assertEquals(200, d.phone("GET", "/", c)!!.status)
        // The person says the other one is theirs too.
        d.look.nets = listOf(home[0].copy(gatewayMac = "00:11:22:33:44:55")); d.door.tick(full = true)
        d.own("POST", "/settings/phone", "action=allow&net=${d.door.around().single().key}", d.owner())
        assertEquals(200, d.phone("GET", "/", c)!!.status)
        d.own("POST", "/settings/phone", "action=forget-network&id=${d.door.around().single().key}", d.owner())
        assertTrue(closed(HOME, d.port))
    }

    @Test fun aLaptopWakingInACafeAnswersNobodyFirst() {
        val d = Desk(); d.on(); val c = d.pair()
        d.look.nets = listOf(d.look.nets[0].copy(gatewayMac = "00:11:22:33:44:55"))
        // Asleep for an hour, the same address given by the café, and a request before the watch's turn.
        now += 3_600_000
        assertNull(d.phone("GET", "/", c))
        assertTrue(closed(HOME, d.port))
    }

    @Test fun aNetworkThatCannotBeRecognisedIsOnOnlyUntilSomethingChanges() {
        val look = Look().apply { nets = listOf(nets[0].copy(gatewayMac = null)) }
        val d = Desk(look = look); d.on()
        assertFalse(d.door.around().single().known)
        assertTrue(d.access.networks.isEmpty())
        assertEquals(200, d.phone("GET", "/phone/in")!!.status)
        repeat(8) { now += 20_000; d.door.tick() }
        assertFalse("still there while nothing changes", closed(HOME, d.port))
        now += 600_000; d.door.tick()
        assertTrue("after a sleep it is asked again", closed(HOME, d.port))
        val again = PhoneDoor(d.web, PhoneAccess(d.dir, { now }), 1, look, { now }, watching = false).also { it.begin() }
        assertTrue("and after a restart", again.homeAddresses().isEmpty())
    }

    @Test fun aRouterSilentForAMomentIsStillHomeButNotForLong() {
        val d = Desk(); d.on()
        val home = d.look.nets
        d.look.nets = listOf(home[0].copy(gatewayMac = null))
        repeat(3) { now += 30_000; d.door.tick(full = true) }
        assertFalse(closed(HOME, d.port))
        repeat(5) { now += 30_000; d.door.tick(full = true) }
        assertTrue(closed(HOME, d.port))
        d.look.nets = home; d.door.tick(full = true)
        assertFalse(closed(HOME, d.port))
    }

    @Test fun onlyTheNetworksChosenAreOpened() {
        val look = Look().apply { nets = nets + HomeNet("eth0", InetAddress.getByName("127.0.0.3"), "127.0.0.253", "aa:bb:cc:dd:ee:02") }
        val d = Desk(look = look)
        val (wifi, office) = d.door.around(fresh = true)
        assertNull(d.door.turnOn(PASSWORD, setOf(wifi.key, "made-up")))
        assertFalse(closed(HOME, d.port)); assertTrue(closed("127.0.0.3", d.port)); assertTrue(closed("127.0.0.1", d.port))
        assertFalse(d.door.around().first { it.key == office.key }.allowed)
    }

    // ------------------------------------------------------------------ Tailscale

    @Test fun awayAnswersTailscaleForTheTailnetsNameOnly() {
        val d = Desk(); d.on()
        assertTrue("closed until asked", closed("127.0.0.1", d.port))
        d.door.setAway(true, TS)
        val r = d.away("POST", "/phone/pair", body = "c=${d.access.newCode().long}&name=Out")!!
        val set = r.header("Set-Cookie")!!
        assertTrue(set, set.startsWith("__Host-trackhop_phone=") && set.endsWith("; Secure") && !set.contains("Domain"))
        assertEquals(200, d.away("GET", "/", r.cookie)!!.status)
        assertEquals(200, d.away("GET", "/", r.cookie, extra = mapOf("Host" to "$TS:8443"))!!.status)
        for (bad in listOf("127.0.0.1:${d.port}", "localhost:${d.port}", "other.tail1234.ts.net", "$TS.evil.example", "evil.example", "$TS:x")) assertEquals(bad, 403, d.away("GET", "/", r.cookie, extra = mapOf("Host" to bad))!!.status)
        // Funnel's visitors, in both ways they can be told; a program of this computer without Tailscale; plain http.
        assertNull(d.away("GET", "/", r.cookie, extra = mapOf("Tailscale-Funnel-Request" to "?1")))
        assertNull(d.away("GET", "/", r.cookie, extra = mapOf("X-Forwarded-For" to "203.0.113.7")))
        assertNull(d.away("GET", "/", r.cookie, extra = mapOf("X-Forwarded-Proto" to "http")))
        assertNull(ask("127.0.0.1", d.port, "GET", "/phone/in", mapOf("Host" to TS)))
        assertEquals(403, d.away("POST", "/settings", r.cookie, "action=theme&theme=dark", mapOf("Origin" to "http://$TS"))!!.status)
        // One side's session is nothing on the other.
        val home = d.pair()
        assertEquals(303, d.away("GET", "/", "__Host-" + home)!!.status)
        assertEquals(303, d.phone("GET", "/", r.cookie!!.removePrefix("__Host-"))!!.status)
        // The tries are counted for the phone, not for Tailscale's own address.
        repeat(LoginLimit.FREE) { d.away("POST", "/phone/in", body = "typed=guess-$it") }
        assertTrue(d.away("POST", "/phone/in", body = "typed=$PASSWORD")!!.location.endsWith("e=wait"))
        assertNotNull(d.away("POST", "/phone/in", body = "typed=$PASSWORD", extra = mapOf("X-Forwarded-For" to "100.101.1.9"))!!.cookie)
        d.door.setAway(false, null)
        assertTrue(closed("127.0.0.1", d.port)); assertFalse(closed(HOME, d.port))
    }

    // ------------------------------------------------------------------ what a phone may not do

    @Test fun aPhoneHasTheProgramButNotTheSignInsNorTheComputer() {
        val d = Desk(); d.on(); val c = d.pair()
        for (p in listOf("/", "/playlists", "/connectors", "/tools", "/log", "/notifications", "/settings", "/syncs/new", "/settings/phone", "/settings/schedules", "/tools/dedupe", "/style.css", "/manifest.webmanifest")) assertEquals(p, 200, d.phone("GET", p, c)!!.status)
        for (p in listOf("/tools/backup", "/tools/config?download=1", "/tools/config?download=1&history=on", "/tools/api", "/tools/api/recipes", "/settings/reset", "/settings/notifications", "/settings/plugins", "/settings/plugins/community",
            "/callback?code=x", "/unlock?c=x", "/api/v1/status", "/api/v1/config", "/mcp", "/oauth/authorize", "/cal/x.ics", "/users", "/something-new", "/tools/something-new", "/connectors/jellyfin/quickconnect?t=x", "/connectors/add", "/connectors/station", "/tools//backup", "/./tools/backup", "/settings/../tools/backup", "/tools/%62ackup", "/tools/backup/")) {
            val r = d.phone("GET", p, c)!!
            assertEquals(p, 403, r.status); assertTrue(p, r.body.contains(PhoneRules.TITLE)); assertFalse(p, r.body.contains("\"schemaVersion\""))
        }
        assertEquals("not an address of ours at all", 400, d.phone("GET", "//tools//backup", c)!!.status)
        val before = d.env.store.data.settings
        for ((p, form) in listOf(
            "/quit" to "", "/show" to "", "/settings/reset" to "confirm=RESET&understood=on", "/settings/phone" to "action=off", "/settings/phone" to "action=code",
            "/settings" to "action=ticketmaster&key=x", "/settings" to "action=updates", "/settings" to "action=update-now", "/settings" to "", "/settings" to "action=something-new", "/connectors/add" to "service=playlisturl", "/connectors/station" to "station=x&stream=https%3A%2F%2Fexample.com%2Fs", "/tools/shared" to "action=join&link=x", "/tools/dedupe" to "action=something-new",
            "/connectors/subsonic/connect" to "url=http%3A%2F%2Fevil.example&user=a&secret=b", "/connectors/spotify/settings" to "clientId=x&redirect=https%3A%2F%2Fevil.example", "/connectors/subsonic/address" to "url2=http%3A%2F%2Fevil.example",
            "/connectors/subsonic/headers" to "headers=X%3A1", "/connectors/kodi/kodi-folder" to "folder=%2Ftmp", "/connectors/spotify/disconnect" to "", "/connectors/spotify/remove" to "", "/connectors/spotify/reconnect" to "",
            "/tools/ai" to "action=settings&vendor=CUSTOM&base=http%3A%2F%2Fevil.example", "/tools/wanted" to "action=folder&folder=%2Ftmp", "/tools/wanted" to "action=lidarr-save&url=http%3A%2F%2Fevil.example", "/tools/backup" to "action=settings&folder=%2Ftmp",
            "/tools/nolyrics" to "action=folder&local=%2Ftmp", "/tools/api" to "action=token", "/tools/config" to "action=encrypted&password=correct-horse-1&password2=correct-horse-1",
        )) assertEquals("$p $form", 403, d.phone("POST", p, c, form)!!.status)
        assertEquals(before, d.env.store.data.settings)
        assertEquals(0, d.quits); assertTrue(d.access.on); assertFalse(Api.enabled(d.env))
        // Even with the owner's own cookie: the door is the door.
        assertEquals(403, d.phone("POST", "/settings/phone", "$c; ${d.owner()}", "action=code")!!.status)
        // The computer still has it all.
        assertEquals(200, d.own("GET", "/tools/backup").status)
    }

    /** The review's sequence (M1): a sync a phone makes, or was let make before, reads nothing of this computer's. */
    @Test fun aPhoneCannotMakeTheComputerReadItsOwnPages() {
        val d = Desk(); d.on(); val c = d.pair()
        val asked = java.util.concurrent.atomic.AtomicInteger()
        val local = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply { createContext("/") { ex -> asked.incrementAndGet(); val b = "Secret - Line\n".toByteArray(); ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) } }; start() }
        opened += { local.stop(0); com.xlollx.songport.net.PublicOnly.applies = { false } }
        com.xlollx.songport.net.PublicOnly.applies = d.door.links::held
        val file = "http://127.0.0.1:${local.address.port}/x.m3u"; val name = "http://localhost:${local.address.port}/x.m3u"
        fun e(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        for (link in listOf(file, name)) {
            for ((p, form) in listOf(
                "/syncs" to "src=playlisturl&dst=csv&srcLink=${e(link)}", "/syncs/radio" to "station=x&dst=csv&stream=${e(link)}", "/syncs/radio" to "station=x&dst=csv&stream=https%3A%2F%2Fexample.com&homepage=${e(link)}", "/tools/compat" to "link=${e(link)}",
            )) assertEquals("$p $form", 403, d.phone("POST", p, c, form)!!.status)
            for (p in listOf("/tools/addlink?link=${e(link)}", "/tools/roast?service=playlisturl&playlist=${e(link)}", "/playlists/playlisturl/${e(link)}")) assertEquals(p, 403, d.phone("GET", p, c)!!.status)
        }
        // A radio of its own is refused too, wherever it leads.
        assertTrue(d.phone("POST", "/syncs/radio", c, "station=x&dst=csv&stream=https%3A%2F%2F93.184.216.34%2Fs")!!.location.contains("err="))
        assertTrue(d.env.store.data.jobs.isEmpty())
        // One whose name led to the internet when it was sent, and leads here at the run.
        java.io.File(d.dir, PhoneLinks.FILE).writeText("""["127.0.0.1:${local.address.port}"]""")
        com.xlollx.songport.net.PublicOnly.applies = d.web.phoneLinks(d.dir)::held
        assertTrue(runCatching { kotlinx.coroutines.runBlocking { com.xlollx.songport.providers.PlaylistUrlProvider.tracks(d.env, file) } }.isFailure)
        assertEquals("no request reached the computer's own server", 0, asked.get())
        // The owner's own window still may.
        com.xlollx.songport.net.PublicOnly.applies = d.door.links::held
        val made = d.own("POST", "/syncs", "src=playlisturl&dst=csv&srcLink=${e(file)}", d.owner())
        assertTrue(made.location, made.location.startsWith("/syncs/") && !made.location.contains("err="))
        assertEquals(1, d.env.store.data.jobs.size)
        assertEquals("and a phone runs it", 303, d.phone("POST", "/syncs/${d.env.store.data.jobs[0].id}/run", c)!!.status)
    }

    @Test fun thePagesAPhoneSeesAreMadeForIt() {
        val d = Desk(); d.on(); val c = d.pair()
        val home = d.phone("GET", "/", c)!!.body
        assertFalse("Desktop's own window opens links this way, a phone cannot", home.contains("trackhop-external"))
        assertFalse(home.contains("action=\"/quit\"")); assertTrue(home.contains("action=\"/phone/out\""))
        assertTrue(home.contains("apple-mobile-web-app-capable")); assertTrue(home.contains("/manifest.webmanifest"))
        val tools = d.phone("GET", "/tools", c)!!.body
        assertFalse(tools.contains("href=\"/tools/backup\"")); assertFalse(tools.contains("href=\"/tools/api\"")); assertTrue(tools.contains("href=\"/tools/dedupe\""))
        assertTrue(d.own("GET", "/").body.contains("trackhop-external")); assertTrue(d.own("GET", "/tools").body.contains("href=\"/tools/backup\""))
    }

    private companion object {
        const val HOME = "127.0.0.2"
        const val PASSWORD = "correct-horse-battery"
        const val TS = "desk.tail1234.ts.net"
        const val DAY = 86_400_000L
        /** What `tailscale serve` sends (ipn/ipnlocal/serve.go, addProxyForwardedHeaders and addTailscaleIdentityHeaders). */
        val TAILSCALE = mapOf("Host" to TS, "X-Forwarded-Host" to TS, "X-Forwarded-Proto" to "https", "X-Forwarded-For" to "100.101.102.103", "Tailscale-User-Login" to "me@example.com")
    }
}
