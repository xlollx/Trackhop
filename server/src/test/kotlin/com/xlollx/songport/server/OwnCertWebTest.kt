package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.net.OwnCerts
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
import java.io.PrintStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** A home server with a certificate of its own, on Desktop and Docker: the question on the page, the API and the command line. */
class OwnCertWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var web: HttpServer
    private lateinit var base: String
    private lateinit var token: String
    private val music = OwnServer(OWN)
    private val url get() = "https://127.0.0.1:${music.port}"

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings.load("en"), "http://127.0.0.1")
        OwnCerts.start(env)
        token = Api.newToken(env)
        serve(null)
    }

    private fun serve(sharedRoot: File?) {
        web = Web(env, Runner(env), Auth(env), "sekret", "test", sharedRoot = sharedRoot).start(0)
        base = "http://127.0.0.1:${web.address.port}"
    }

    @After fun stop() { web.stop(0); music.close(); com.xlollx.songport.net.ServerAddresses.reset() }

    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private fun ask(path: String) = HttpRequest.newBuilder(URI("$base$path")).header("Authorization", "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray()))
    private fun get(path: String) = client.send(ask(path.substringBefore('#')).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun post(path: String, vararg form: Pair<String, String>) = client.send(
        ask(path).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> "$k=${java.net.URLEncoder.encode(v, "UTF-8")}" })).build(), HttpResponse.BodyHandlers.ofString(),
    ).headers().firstValue("Location").orElse("")
    private fun signIn(address: String = url, away: String = "") = post("/connectors/subsonic/connect", "url" to address, "url2" to away, "user" to "anna", "secret" to "s3cret-pw", "headers" to "X-Proxy: header-s3cret")
    private fun code(page: String) = Regex("name=\"certificate\" value=\"([^\"]+)\"").find(page)?.groupValues?.get(1)
    private fun api(method: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/services/subsonic/certificate")).header("Authorization", "Bearer $token").method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    ).let { it.statusCode() to it.body() }

    private fun trusted() { post("/connectors/subsonic/certificate", "certificate" to code(get(signIn()))!!); assertTrue("ok=" in signIn()) }

    @Test fun thePageAsksBeforeAnythingIsSent() {
        val back = signIn()
        for (secret in listOf("s3cret-pw", "header-s3cret", "anna", OWN.sha256)) assertFalse("$secret is in the address", secret in back)
        val page = get(back)
        assertTrue(page, "Trust this server&#39;s certificate?" in page || "Trust this server's certificate?" in page)
        assertTrue(page, OwnCerts.shown(OWN.sha256) in page && "the server itself" in page && "It is made for" !in page)
        assertTrue("the form is filled in again", "value=\"$url\"" in page && "value=\"anna\"" in page && "s3cret-pw" !in page)
        assertEquals("nothing went to the server", 0, music.requests.size)
        val after = post("/connectors/subsonic/certificate", "certificate" to code(page)!!)
        assertTrue(after, "ok=" in after)
        assertTrue("the form again, without the question", get(after).let { "value=\"anna\"" in it && "certprint" !in it && "Type the password again" in it })
        assertTrue("ok=" in signIn())
        assertEquals(url, env.tokens.get("subsonic")!!.extra["url"])
        // Its details: what is trusted, until when, and the way out.
        assertTrue(get("/connectors/subsonic").let { "Own certificate trusted for 127.0.0.1:${music.port}" in it && "Stop trusting it" in it })
    }

    @Test fun aCodeWorksOnceAndForItsOwnService() {
        val c = code(get(signIn()))!!
        post("/connectors/koel/certificate", "certificate" to c)
        assertNull(OwnCerts.of(url))
        for (made in listOf("", "x", OWN.sha256)) post("/connectors/subsonic/certificate", "certificate" to made)
        assertNull("only what a page showed", OwnCerts.of(url))
        post("/connectors/subsonic/certificate", "certificate" to c)
        assertNotNull(OwnCerts.of(url))
        OwnCerts.forget("127.0.0.1", music.port)
        post("/connectors/subsonic/certificate", "certificate" to c)
        assertNull("used", OwnCerts.of(url))
    }

    @Test fun anotherSiteCannotSayYes() {
        val c = code(get(signIn()))!!
        val r = client.send(ask("/connectors/subsonic/certificate").header("Origin", "https://elsewhere.example").header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString("certificate=$c")).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(403, r.statusCode())
        assertNull(OwnCerts.of(url))
    }

    @Test fun aChangedCertificateStopsAndSaysSo() {
        trusted(); val n = music.requests.size
        music.cert = OTHER; com.xlollx.songport.net.Http.client.connectionPool.evictAll()
        val page = get(post("/connectors/subsonic/certificate", "look" to "1"))
        assertTrue(page, "has changed" in page && OwnCerts.shown(OTHER.sha256) in page && OwnCerts.shown(OWN.sha256) in page)
        assertEquals("nothing went to it", n, music.requests.size)
        post("/connectors/subsonic/certificate", "certificate" to code(page)!!)
        assertEquals(OTHER.sha256, OwnCerts.of(url)!!.sha256)
        assertTrue("ok=" in post("/connectors/subsonic/certificate", "forget" to "127.0.0.1:${music.port}"))
        assertNull(OwnCerts.of(url))
    }

    @Test fun theAwayAddressIsAskedAboutToo() {
        trusted()
        OwnServer(OTHER).use { away ->
            val back = signIn(away = "https://127.0.0.1:${away.port}")
            assertTrue(back, "ok=" in back)
            assertTrue(OwnCerts.shown(OTHER.sha256) in get(back))
            assertEquals(0, away.requests.size)
        }
    }

    @Test fun onASharedServerTheMachineItselfIsNotLookedAt() {
        web.stop(0); serve(data.parentFile)
        val back = signIn()
        assertTrue(back, "err=" in back)
        assertNull(code(get(back)))
        env.tokens.set("subsonic", com.xlollx.songport.data.Tokens("pw", userName = "anna", extra = mapOf("url" to "http://192.168.1.9:4533")))
        assertTrue("err=" in post("/connectors/subsonic/address", "url2" to "https://127.0.0.1:${music.port}"))
        assertNull(env.tokens.get("subsonic")!!.extra["url2"])
    }

    @Test fun theApiAndTheCommandLine() {
        trusted()
        assertTrue(api("GET").second.let { OwnCerts.shown(OWN.sha256) in it && "\"asks\":null" in it.replace(" ", "") })
        assertEquals(200, api("DELETE").first)
        assertNull(OwnCerts.of(url))
        assertTrue(api("GET").second, "\"new\"" in api("GET").second)
        assertEquals(400, api("PUT", "{}").first)
        assertEquals(409, api("PUT", """{"fingerprint":"${OTHER.sha256}"}""").first)
        assertNull(OwnCerts.of(url))
        assertEquals(200, api("PUT", """{"fingerprint":"${OwnCerts.shown(OWN.sha256)}"}""").first)
        assertNotNull(OwnCerts.of(url))
        assertEquals(409, api("PUT", """{"fingerprint":"${OWN.sha256}"}""").first)
    }

    private companion object {
        val OWN by lazy { OwnCert("nas", "ip:127.0.0.1") }
        val OTHER by lazy { OwnCert("second", "ip:127.0.0.1") }
    }
}
