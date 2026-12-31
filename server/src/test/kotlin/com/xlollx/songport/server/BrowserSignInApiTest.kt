package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.HttpURLConnection
import java.net.URI

/**
 * The browser's sign-in from the API and the command line, and what must stay on this computer: the
 * profiles, the key of the browser container and the answer to Amazon's notice go in no backup and no
 * report, and leave with "Start from scratch".
 */
class BrowserSignInApiTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var token: String

    /** A window that stays open until it is closed; nobody signs in in it. */
    private inner class Pretend(override val shown: Boolean, override val linux: Boolean = shown) : BrowserPlace {
        val opened = java.util.Collections.synchronizedList(ArrayList<String>())
        val forgotten = java.util.Collections.synchronizedList(ArrayList<String>())
        override val name = "pretend"
        override fun version() = "1"
        override fun window(profile: String, start: WindowStart): PlainWindow {
            opened += profile
            return object : PlainWindow { @Volatile override var open = true; override fun close() { open = false } }
        }
        override fun read(profile: String): BrowserSession = throw BrowserException("browser_error_start", "pretend")
        override fun driven(profile: String, start: WindowStart): BrowserSession = throw BrowserException("browser_error_start", "pretend")
        override fun forget(profile: String) { forgotten += profile }
        override fun startPage(next: String?) = StartPage(next)
    }

    @Before fun start() {
        val data = tmp.newFolder("trackhop")
        installServerConnectors()
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        token = Api.newToken(env)
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); BrowserEngine.place = null; BrowserEngine.missing = null }

    private fun call(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val c = URI("http://127.0.0.1:${server.address.port}/api/v1$path").toURL().openConnection() as HttpURLConnection
        c.requestMethod = method
        c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        val text = (if (c.responseCode < 400) c.inputStream else c.errorStream).use { String(it.readBytes()) }
        return c.responseCode to Json.parseToJsonElement(text).jsonObject
    }
    private fun until(ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!ok()) { assertTrue(System.currentTimeMillis() < end); Thread.sleep(30) } }

    @Test fun `on Desktop a call opens the window, and another ends it`() {
        val b = Pretend(shown = false).also { BrowserEngine.place = it }
        call("GET", "/services/deezer_bridge/signin").let { (code, r) -> assertEquals(200 to "none", code to r.text("state")); assertEquals("true", r["offered"].toString()) }
        assertEquals(404, call("GET", "/services/spotify/signin").first)
        assertEquals(200, call("POST", "/services/deezer_bridge/signin", "{}").first)
        until { call("GET", "/services/deezer_bridge/signin").second.text("state") == "open" }
        // Asked twice, it is the same window.
        call("POST", "/services/deezer_bridge/signin", "{}")
        assertEquals(1, b.opened.size)
        call("POST", "/services/deezer_bridge/signin", """{"cancel":true}""")
        until { call("GET", "/services/deezer_bridge/signin").second.text("state") == "failed" }
        assertEquals(env.text("browser_error_closed", "Deezer"), call("GET", "/services/deezer_bridge/signin").second.text("message"))
        assertEquals(400, call("POST", "/services/amazon/signin", """{"store":"evil.example"}""").first)
        assertEquals(400, call("POST", "/services/deezer_bridge/signin", """{"store":"music.amazon.de"}""").first)

        // The command line waits for the user and says how it went.
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val before = b.opened.size
        val run = Thread { Cli.run(listOf("services", "signin", "deezer_bridge"), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { env.dataDir } }.apply { start() }
        until { b.opened.size > before && EngineSessions.signIn(env, "deezer_bridge")?.step == EngineSessions.Step.OPEN }
        EngineSessions.signIn(env, "deezer_bridge")!!.finish(false)
        run.join(15_000)
        assertTrue(out.toString() + err, env.text("browser_error_closed", "Deezer") in out.toString())
    }

    @Test fun `where there is nothing to open the answer says why, and where to go`() {
        BrowserEngine.place = Pretend(shown = true)
        call("POST", "/services/deezer_bridge/signin", "{}").let { (code, r) -> assertEquals(409, code); assertTrue(r.toString(), "/connectors/deezer_bridge" in r.toString()) }
        // The notice is read and accepted in the page, by a person: a call cannot do it.
        call("POST", "/services/amazon/signin", "{}").let { (code, r) -> assertEquals(409, code); assertTrue(r.toString(), "/connectors/amazon" in r.toString()) }
        assertNull(AmazonNotice.accepted(env))
        BrowserEngine.turn(env, false)
        assertEquals(env.text("browser_is_off"), call("POST", "/services/deezer_bridge/signin", "{}").second.let { it.text("error") ?: it.obj("error")?.text("message") })
        assertNull(EngineSessions.signIn(env, "deezer_bridge"))
    }

    private val client = java.net.http.HttpClient.newBuilder().followRedirects(java.net.http.HttpClient.Redirect.NEVER).build()
    private fun page(at: String, method: String, path: String, body: String = "", cookie: String? = null) = client.send(java.net.http.HttpRequest.newBuilder(URI("$at/connectors/$path")).apply {
        cookie?.let { header("Cookie", it) }
        if (method == "POST") { header("Origin", at); header("Content-Type", "application/x-www-form-urlencoded") }
    }.method(method, java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(), java.net.http.HttpResponse.BodyHandlers.ofString())

    @Test fun `a server without a password shows its browser to nobody`() {
        val b = Pretend(shown = true).also { BrowserEngine.place = it }
        // An account that is signed in: its profile is, too.
        env.tokens.set("deezer_bridge", Tokens(accessToken = "arl=made-up", extra = mapOf(EngineSessions.BROWSER to "1")))
        val open = Web(env, Runner(env), Auth(env), null, "test").start(0)
        try {
            val at = "http://127.0.0.1:${open.address.port}"
            for (id in listOf("deezer_bridge", "apple_bridge")) {
                page(at, "POST", "$id/browser-signin", "width=500&height=800")
                Thread.sleep(300)
                assertEquals("$id: nothing opens", 0, b.opened.size)
            }
            assertFalse("browser-signin" in page(at, "GET", "apple_bridge").body())
            assertTrue("SONGPORT_PASSWORD" in page(at, "GET", "apple_bridge").body())
            page(at, "POST", "amazon/amazon-accept", "understood=1")
            assertNull("nor does anybody say yes for its owner", AmazonNotice.accepted(env))
            // A window that is open all the same is not given away, nor its picture, nor its keys.
            val s = EngineSessions.start(env, Providers.byId("apple_bridge") as CookieConnector, WindowStart(""))!!
            until { s.step == EngineSessions.Step.OPEN }
            val ticket = s.claim()
            assertFalse("bw-box" in page(at, "GET", "apple_bridge/browser").body())
            assertTrue("the page that had it still has", s.has(ticket))
            for ((m, p) in listOf("GET" to "next?v=0", "POST" to "input", "POST" to "take")) assertEquals(p, 403, client.send(java.net.http.HttpRequest.newBuilder(URI("$at/connectors/apple_bridge/browser/$p"))
                .header("X-Trackhop-Window", ticket).header("Origin", at).method(m, java.net.http.HttpRequest.BodyPublishers.noBody()).build(), java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode())
            s.finish(false)
            until { !s.running }
        } finally { open.stop(0) }
    }

    @Test fun `on Desktop only the owner's own window says yes to the notice and opens the browser`() {
        val b = Pretend(shown = false, linux = true).also { BrowserEngine.place = it }
        val desktop = Web(env, Runner(env), Auth(env), null, "test", Html.Edition.DESKTOP).start(0, loopbackOnly = true)
        try {
            val at = "http://127.0.0.1:${desktop.address.port}"
            // Another user or program of the computer: these pages answer it too.
            assertTrue(LocalOwner.NEEDED.take(40).replace(" ", "%20").replace("'", "%27") in page(at, "POST", "amazon/amazon-accept", "understood=1").headers().firstValue("Location").get().replace("+", "%20"))
            assertNull(AmazonNotice.accepted(env))
            page(at, "POST", "deezer_bridge/browser-signin")
            Thread.sleep(300)
            assertEquals(0, b.opened.size)
            // Trackhop's window, or the browser it opened.
            val cookie = client.send(java.net.http.HttpRequest.newBuilder(URI(LocalOwner.openUrl(at))).build(), java.net.http.HttpResponse.BodyHandlers.discarding()).headers().firstValue("Set-Cookie").get().substringBefore(';')
            page(at, "POST", "amazon/amazon-accept", "understood=1", cookie)
            assertEquals(java.time.LocalDate.now().toString(), AmazonNotice.accepted(env))
            page(at, "POST", "deezer_bridge/browser-signin", "", cookie)
            until { b.opened.size == 1 }
            EngineSessions.signIn(env, "deezer_bridge")!!.let { s -> s.finish(false); until { !s.running } }
        } finally { desktop.stop(0) }
    }

    @Test fun `profiles, the container's key and the answer to the notice stay here`() {
        BrowserEngine.place = Pretend(shown = true)
        val key = RemoteBrowser.keyIn(env.dataDir, null)
        assertEquals("made once", key, RemoteBrowser.keyIn(env.dataDir, null))
        assertEquals("its owner's alone", "rw-------", java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(File(env.dataDir, "browser.key").toPath())))
        val profile = File(env.dataDir, "browser/${BrowserEngine.profile(env.dataDir, "amazon")}").apply { mkdirs() }
        File(profile, "Cookies").writeText("made-up-profile-content")
        AmazonNotice.accept(env)
        env.tokens.set("amazon", Tokens(accessToken = "at-acbit=Atza|" + "x".repeat(40), extra = mapOf("amazon.domain" to "music.amazon.it", EngineSessions.BROWSER to "1")))

        // Both backups: the plain one has no session either, the one with a password has the session and nothing of the browser.
        val plain = com.xlollx.songport.data.ConfigBackup.export(env, "test", history = true)
        val (file, count) = FullBackupServer.export(env, "test", true, "a long password".toCharArray())
        val sealed = try { file.readText() } finally { file.delete() }
        assertEquals(1, count)
        for (words in listOf(key, "made-up-profile-content", "amazon_notice", profile.name)) for (text in listOf(plain, sealed)) assertFalse(words, words in text)
        assertFalse("Atza" in plain || "Atza" in sealed)
        val other = ServerEnv(tmp.newFolder("other"), Strings.load(null), "http://127.0.0.1")
        FullBackupServer.import(other, com.xlollx.songport.data.EncryptedBackup.locked(sealed.byteInputStream(), null)!!.use { FullBackupServer.open(other, it, "a long password".toCharArray()) }, replacesDevice = false, replaceSignIns = false, channels = true)
        assertTrue("the account came", AmazonWebServerProvider().isConnected(other))
        assertTrue("and is asked about again", AmazonNotice.asks(other, AmazonWebServerProvider()))
        assertNotEquals(key, RemoteBrowser.keyIn(other.dataDir, null))

        // A report has none of it.
        val report = Diagnostics.report(env, "Trackhop", "test", 0, names = true)
        for (words in listOf(key, "made-up-profile-content", "amazon_notice", profile.name, "Atza")) assertFalse(words, words in report)

        // Two people, or two accounts of one, never share a profile; its name says neither.
        assertNotEquals(BrowserEngine.profile(env.dataDir, "amazon"), BrowserEngine.profile(other.dataDir, "amazon"))
        assertNotEquals(BrowserEngine.profile(env.dataDir, "deezer_bridge"), BrowserEngine.profile(env.dataDir, "deezer_bridge@2"))
        assertTrue(Regex("[0-9a-f]{24}").matches(profile.name))
    }

    @Test fun `a recipe's calls open no profile but their own person's, and none for an address at home`() {
        val driven = java.util.Collections.synchronizedList(ArrayList<String>())
        BrowserEngine.place = object : BrowserPlace by Pretend(shown = false) {
            override fun driven(profile: String, start: WindowStart): BrowserSession { driven += profile; throw BrowserException("browser_error_start", "pretend") }
        }
        val another = BrowserEngine.profile(File("/data/users/anna"), "deezer_bridge")
        env.tokens.set("custom.1", Tokens(accessToken = "", extra = mapOf("siteProfile" to another, "siteStart" to "https://music.example/")))
        val t = BrowserRecipeTransport(env, com.xlollx.songport.diy.HttpRecipeTransport(env.tokens))
        fun send(url: String, host: String) = kotlinx.coroutines.runBlocking { t.send(com.xlollx.songport.diy.RecipeCall("custom.1", setOf(host), "GET", url, timeoutMs = 3_000)) }
        runCatching { send("https://music.example/api", "music.example") }
        assertFalse(driven.toString(), another in driven)
        driven.clear()
        // Refused before anything is asked of anybody: by number, and by a name that leads home.
        for (host in listOf("192.168.1.1", "127.0.0.1", "localhost")) {
            val e = runCatching { send("https://$host/admin", host) }.exceptionOrNull()
            assertEquals(host, com.xlollx.songport.diy.RecipeException.Kind.ADDRESS, (e as? com.xlollx.songport.diy.RecipeException)?.kind)
        }
        assertEquals(emptyList<String>(), driven.toList())
    }

    @Test fun `starting from scratch takes the profiles too, wherever they are`() {
        val b = Pretend(shown = true).also { BrowserEngine.place = it }
        env.tokens.set("deezer_bridge", Tokens(accessToken = "arl=made-up"))
        // What the vault says is this person's own data, a backup's perhaps: it can name no profile but theirs.
        val another = BrowserEngine.profile(File("/data/users/anna"), "deezer_bridge")
        env.tokens.set("custom.2", Tokens(accessToken = "", extra = mapOf("siteProfile" to another, "siteStart" to "https://music.example/")))
        val site = BrowserRecipeTransport.newProfile()
        env.tokens.set("custom.1", BrowserRecipeTransport.tokens(site, "https://music.example/", BrowserIdentity("Mozilla/5.0 made up")))
        RemoteBrowser.keyIn(env.dataDir, null)
        val before = DataReset.exit
        val ended = java.util.concurrent.CountDownLatch(1)
        DataReset.exit = { ended.countDown() }
        try {
            DataReset.reset(env, Runner(env))
            assertTrue(b.forgotten.toString(), b.forgotten.containsAll(listOf(BrowserEngine.profile(env.dataDir, "deezer_bridge"), BrowserEngine.profile(env.dataDir, "custom:$site"))))
            assertFalse("somebody else's profile", another in b.forgotten)
            assertFalse(File(env.dataDir, "browser.key").exists())
            assertTrue(ended.await(10, java.util.concurrent.TimeUnit.SECONDS))
        } finally { DataReset.exit = before }
    }
}
