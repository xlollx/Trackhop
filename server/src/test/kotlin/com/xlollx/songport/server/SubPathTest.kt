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
    private lateinit var env: ServerEnv
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://host.example.org/trackhop")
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

    /** What a page asks for at the root of the address, where another site answers: links, forms, buttons, scripts. */
    private fun strays(html: String): List<String> {
        val outside = """(?!trackhop(?:["'/?#])|/)"""
        val attributes = Regex("""(?<![\w-])(?:href|src|action|formaction|poster|data-poll|data-src|data-href|data-url)=["']/$outside[^"']*""").findAll(html).map { it.value }
        // In a script any text that starts as an address does: fetch('/x'), location='/x', a = "/x" + id.
        val scripts = Regex("""<script(?![^>]*json)[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).findAll(html)
            .flatMap { s -> Regex("""["'`]/$outside[a-z][\w/-]*""").findAll(s.groupValues[1]).map { "script: " + it.value } }
        return (attributes + scripts).toList()
    }

    private val pages = listOf(
        "/", "/connectors", "/files", "/files/library", "/tofix", "/settings", "/settings/notifications", "/settings/schedules", "/settings/profiles", "/settings/profiles?new=1", "/settings/blocklist", "/notifications",
        "/syncs/new", "/syncs/j1", "/syncs/j1/review/r1", "/multi/new", "/playlists", "/playlists/csv", "/tools", "/tools/wanted", "/tools/wanted/where", "/tools/hopback", "/tools/api", "/tools/stats",
        "/tools/matches", "/tools/unplayable", "/tools/concerts", "/tools/log", "/callback", "/no-such-page",
    )

    /** A sync between two CSV files with songs to review and one missing on a Jellyfin, so the pages have their buttons. */
    private fun fill(data: java.io.File, store: com.xlollx.songport.data.FileStore) {
        java.io.File(data, "csv").mkdirs()
        java.io.File(data, "csv/In.csv").writeText("Track Name,Artist Name(s)\nSong One,Band A\nSong Two,Band B\n")
        fun t(id: String, title: String) = com.xlollx.songport.model.Track(id, title, listOf("Band"))
        fun ref(p: String, id: String) = com.xlollx.songport.model.PlaylistRef(p, id, id)
        store.upsertJob(com.xlollx.songport.model.SyncJob("j1", "Sync", ref("csv", "In"), ref("csv", "Out")))
        store.upsertJob(com.xlollx.songport.model.SyncJob("j2", "To Jellyfin", ref("csv", "In"), ref("jellyfin", "x")))
        for (j in listOf("j1", "j2")) store.addReport(com.xlollx.songport.model.SyncReport("r" + j.drop(1), j, j, System.currentTimeMillis(), 1, sourceCount = 3,
            unmatched = listOf("Band - Lost"), unmatchedTracks = listOf(t("a", "Lost")), reviewTracks = listOf(com.xlollx.songport.model.MatchReview(t("b", "Near"), t("c", "Near (Live)"), 0.7))))
    }

    /** Opens [pages] and what they link to, and lists what leaves the sub-path. */
    private fun tour(get: (String) -> HttpResponse<String>): List<String> {
        val seen = LinkedHashSet<String>()
        val wrong = ArrayList<String>()
        fun open(path: String): String? {
            if (!seen.add(path)) return null
            val r = get("/trackhop$path")
            r.headers().firstValue("Location").ifPresent { if (it.startsWith("/") && !it.startsWith("/trackhop/")) wrong += "$path: redirect to $it" }
            if (!r.headers().firstValue("Content-Type").orElse("").startsWith("text/html")) return null
            return r.body().also { b -> strays(b).forEach { wrong += "$path: $it" } }
        }
        // One step further: the tools, a playlist, the files. Never a service's own pages, which would call it.
        val links = pages.mapNotNull { open(it) }.flatMap { b -> Regex("""href=["']/trackhop(/[^"'#]*)""").findAll(b).map { it.groupValues[1].replace("&amp;", "&") } }
        links.filter { it.startsWith("/tools/") || it.startsWith("/files/") || it.startsWith("/settings/") || it.startsWith("/syncs/") || it.startsWith("/multi/") || it.startsWith("/playlists/csv") }
            .distinct().take(120).forEach { open(it) }
        assertTrue("the sync's page and its review were not there", listOf("/syncs/j1", "/syncs/j1/review/r1", "/tools/wanted").all { get("/trackhop$it").statusCode() == 200 })
        assertTrue("only ${seen.size} pages opened", seen.size > 60)
        for (js in listOf("hopback-server.js", "hopback-make.js", "hopback-story.js", "hopback-cards.js", "hopback-wordmark.js")) {
            val r = get("/trackhop/hopback/$js")
            assertEquals(js, 200, r.statusCode())
            strays("<script>${r.body()}</script>").forEach { wrong += "$js: $it" }
        }
        return wrong.distinct()
    }

    @Test fun noPageLeavesTheSubPath() {
        fill(env.dataDir, env.store)
        val wrong = tour(::get)
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun severalPeopleSignInAndUseItUnderTheSubPath() {
        val vars = mapOf("SONGPORT_DATA" to tmp.newFolder("several").path, "SONGPORT_PORT" to "0", "SONGPORT_PASSWORD" to "admin-secret", "SONGPORT_MULTIUSER" to "true",
            "SONGPORT_URL" to "https://host.example.org/trackhop")
        ServerEnv(java.io.File(vars.getValue("SONGPORT_DATA")), Strings(emptyMap()), "").let { fill(it.dataDir, it.store); it.store.flush() }
        val hub = MultiUser.serve(Config(vars), vars)
        try {
            val base = "http://127.0.0.1:${hub.server!!.address.port}"
            fun get(path: String, cookie: String? = null) = client.send(
                HttpRequest.newBuilder(URI(base + path)).apply { cookie?.let { header("Cookie", it) } }.GET().build(), HttpResponse.BodyHandlers.ofString())
            fun HttpResponse<String>.to() = headers().firstValue("Location").orElse("")
            // The proxy keeps the prefix, or takes it off: the same answers.
            for (at in listOf("/trackhop", "")) {
                assertEquals("/trackhop/login", get("$at/").to())
                assertEquals("/trackhop/login?next=%2Ftools", get("$at/tools").to())
                val login = get("$at/login")
                assertEquals(200, login.statusCode())
                assertTrue(login.body(), login.body().contains("action=\"/trackhop/login\""))
                assertEquals(emptyList<String>(), strays(login.body()))
                val broken = get("$at/invite/nobody")
                assertEquals(404, broken.statusCode())
                assertTrue(broken.body(), broken.body().contains("This invitation does not work") && broken.body().contains("href=\"/trackhop/login\""))
                val signed = client.send(
                    HttpRequest.newBuilder(URI("$base$at/login")).header("Origin", "https://host.example.org").header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("user=admin&password=admin-secret&next=%2Ftools")).build(), HttpResponse.BodyHandlers.ofString())
                assertEquals(303, signed.statusCode())
                assertEquals("/trackhop/tools", signed.to())
                val cookie = signed.headers().firstValue("Set-Cookie").get().substringBefore(';')
                assertEquals(200, get("$at/", cookie).statusCode())
                val users = get("$at/users", cookie)
                assertEquals(200, users.statusCode())
                assertEquals(emptyList<String>(), strays(users.body()) + strays(get("$at/account", cookie).body()))
                if (at.isNotEmpty()) assertEquals(emptyList<String>(), tour { get(it, cookie) })
            }
        } finally {
            hub.stop()
            LocalKey.reset()
        }
    }

    /**
     * An assistant that follows RFC 8414 and RFC 9728 to the letter asks at the root of the address, with the
     * sub-path at the end: a proxy that forwards those two addresses to Trackhop gets the same answers.
     */
    @Test fun anAssistantFindsTheSignInOfASubPathAtTheRootToo() {
        fun open(path: String) = client.send(HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}$path")).GET().build(), HttpResponse.BodyHandlers.ofString())
        val server = open("/trackhop/.well-known/oauth-authorization-server")
        assertEquals(200, server.statusCode())
        assertTrue(server.body(), server.body().contains("\"issuer\":\"https://host.example.org/trackhop\""))
        assertEquals(server.body(), open("/.well-known/oauth-authorization-server/trackhop").body())
        val resource = open("/trackhop/.well-known/oauth-protected-resource/mcp")
        assertEquals(200, resource.statusCode())
        assertTrue(resource.body(), resource.body().contains("\"resource\":\"https://host.example.org/trackhop/mcp\""))
        assertEquals(resource.body(), open("/.well-known/oauth-protected-resource/trackhop/mcp").body())
        // Tools › API says which two they are.
        val card = get("/trackhop/tools/api").body()
        assertTrue(card.contains("<code>/.well-known/oauth-authorization-server/trackhop</code>") && card.contains("<code>/.well-known/oauth-protected-resource/trackhop/mcp</code>"))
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
