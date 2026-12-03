package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** SONGPORT_URL with a path (https://host/trackhop): the pages answer under it and their links keep it. */
class SubPathTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var web: Web
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        val env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://host.example.org/trackhop")
        web = Web(env, Runner(env), Auth(env), "sekret", "test")
        server = web.start(0)
    }

    @After fun stop() = server.stop(0)

    private fun get(path: String) = client.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}$path")).header("Authorization", auth).GET().build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    @Test fun answersWithAndWithoutThePrefixAndKeepsLinksUnderIt() {
        val plain = get("/tools")
        val prefixed = get("/trackhop/tools")
        assertEquals(200, plain.statusCode())
        assertEquals(200, prefixed.statusCode())
        assertTrue(prefixed.body().contains("href=\"/trackhop/"))
        assertFalse(Regex("""(href|src|action)=["']/(?!trackhop/|/)""").containsMatchIn(prefixed.body()))
        assertEquals("ok", get("/trackhop/health").body())
    }

    @Test fun scriptsManifestAndWorkerKeepThePrefix() {
        val page = web.withPrefix(Pwa.HEAD + "<script>fetch('/health',{});location.href=j.next</script>")
        assertTrue(page.contains("register('/trackhop/sw.js')") && page.contains("fetch('/trackhop/health'"))
        assertTrue(page.contains("'/trackhop'"))
        val manifest = get("/trackhop/manifest.webmanifest").body()
        assertTrue(manifest.contains("\"start_url\": \"/trackhop/\"") && manifest.contains("\"scope\": \"/trackhop/\"") && manifest.contains("\"/trackhop/icon-192.png\""))
        assertTrue(get("/trackhop/sw.js").body().contains("href=\"/trackhop/\""))
    }
}
