package com.xlollx.songport.plugins

import com.xlollx.songport.contract.ContractTest
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * A web plugin against a local mock of its server (every request lands on [server]; the host it was
 * meant for is checked), the sandbox around it, and the plugins of an app from install to removal.
 */
class WebPluginProviderTest : ContractTest() {
    private val charts = PluginManifestTest.sample().plugins.first { it.id == "org.example.charts" }
    private val finder = PluginManifestTest.sample().plugins.first { it.id == "org.example.finder" }

    @Before fun localDns() { PluginHttp.dnsForTests = Dns.SYSTEM }
    @After fun back() {
        PluginHttp.dnsForTests = null
        Providers.setPlugins(emptyList())
    }

    private fun noCredentials(r: okhttp3.mockwebserver.RecordedRequest) {
        assertNull(r.getHeader("Cookie")); assertNull(r.getHeader("Authorization"))
        assertEquals("application/json", r.getHeader("Accept"))
    }

    @Test fun catalogueAndTracksPageByPage() = runBlocking {
        val p = WebPluginProvider(charts, "Trackhop/2.4.0")
        json("""{"playlists": [{"id": "top-50", "name": "Top 50", "trackCount": 3, "imageUrl": "https://charts.example.org/top.jpg"},
            {"id": "x", "name": "Elsewhere", "imageUrl": "https://tracker.example.com/pixel.gif"}, {"name": "no id"}]}""")
        val lists = p.playlists(env)
        assertEquals(listOf("top-50", "x"), lists.map { it.id })
        // No cover is kept, even on a declared host: an image is loaded outside the sandbox.
        assertTrue(lists.all { it.imageUrl == null })
        next().let { assertCall(it, "GET", "charts.example.org", "/trackhop/v1/catalog"); noCredentials(it); assertEquals("Trackhop/2.4.0", it.getHeader("User-Agent")) }

        json("""{"tracks": [{"id": "1", "title": "One", "artists": ["A"], "durationMs": 200000, "isrc": "usabc2600001"},
            {"id": "2", "title": "Two", "artists": ["B", "C"], "isrc": "nope"}], "next": 2}""")
        json("""{"tracks": [{"id": "3", "title": "Three", "artists": []}, {"id": "4"}], "next": 2}""")
        val tracks = p.tracks(env, "top 50/€")
        assertEquals(listOf("One", "Two", "Three"), tracks.map { it.title })
        assertEquals("USABC2600001", tracks[0].isrc)
        assertNull(tracks[1].isrc)
        next().let { assertCall(it, "GET", "charts.example.org", "/trackhop/v1/playlists/top%2050%2F%E2%82%AC/tracks"); assertEquals("0", it.query("offset")) }
        // "next" that does not move forward ends the list: no third request.
        next().let { assertEquals("2", it.query("offset")) }
        noMoreRequests()
        assertFalse(p.canWrite)
        assertTrue(runCatching { p.addTracks(env, "top-50", tracks) }.isFailure)
    }

    @Test fun searchSendsTheSongsMetadataAndNothingElse() = runBlocking {
        val p = WebPluginProvider(finder)
        json("""{"tracks": [{"id": "f1", "title": "Song", "artists": ["Band"]}]}""")
        val found = p.search(env, Track("spotify:track:secret", "Song", listOf("Band", "Guest"), "LP", 201_000, "USABC2600001", uri = "spotify:track:secret", itemId = "item"))
        assertEquals(listOf("f1"), found.map { it.id })
        val r = next()
        assertCall(r, "GET", "api.finder.example.net", "/v1/search")
        assertEquals(setOf("title", "artists", "album", "durationMs", "isrc"), r.requestUrl!!.queryParameterNames)
        assertEquals("Band, Guest", r.query("artists"))
        assertFalse(r.path!!.contains("secret") || r.path!!.contains("item"))
        noCredentials(r)
        // Catalogue not declared: not asked.
        assertEquals(emptyList<Any>(), p.playlists(env))
        noMoreRequests()
    }

    @Test fun anUndeclaredHostIsRefused() = runBlocking {
        val http = PluginHttp(setOf("charts.example.org"))
        for (url in listOf("https://evil.example.com/catalog", "http://charts.example.org/catalog", "https://charts.example.org.evil.example.com/x")) {
            try { http.get(url.toHttpUrl(), "Test"); fail("$url was let through") } catch (_: PluginSandboxException) {}
        }
        noMoreRequests()
    }

    @Test fun aRedirectIsNotFollowed() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://evil.example.com/steal"))
        try { WebPluginProvider(charts).playlists(env); fail("redirect followed") } catch (_: PluginSandboxException) {}
        next()
        noMoreRequests()
    }

    @Test fun aHugeAnswerIsRefused() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setChunkedBody("{\"playlists\": [\"" + "x".repeat(2_100_000) + "\"]}", 65536))
        try { WebPluginProvider(charts).playlists(env); fail("2 MB let through") } catch (_: PluginSandboxException) {}
    }

    @Test fun cookiesAreNeverKept() = runBlocking {
        val p = WebPluginProvider(charts)
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setHeader("Set-Cookie", "session=abc; Path=/").setBody("""{"playlists": []}"""))
        json("""{"playlists": []}""")
        p.playlists(env); p.playlists(env)
        next(); noCredentials(next())
    }

    @Test fun privateAddressesAreRefused() {
        assertTrue(PluginHttp.isPrivate(InetAddress.getByName("127.0.0.1")))
        assertTrue(PluginHttp.isPrivate(InetAddress.getByName("192.168.1.10")))
        assertTrue(PluginHttp.isPrivate(InetAddress.getByName("10.0.0.1")))
        assertTrue(PluginHttp.isPrivate(InetAddress.getByName("169.254.169.254")))
        assertTrue(PluginHttp.isPrivate(InetAddress.getByName("fd00::1")))
        assertFalse(PluginHttp.isPrivate(InetAddress.getByName("93.184.216.34")))
        try { PluginHttp.PUBLIC_ONLY.lookup("localhost"); fail("localhost let through") } catch (_: UnknownHostException) {}
    }

    // ------------------------------------------------------------------ the plugins of an app

    private fun registry(dir: File, index: ByteArray) = PluginRegistry(File(dir, "registry"), listOf(PluginRegistryTest.TEST_KEY), "https://r.example.org/index.json", { url ->
        if (url.endsWith(".sig")) PluginRegistryTest.sign(index) else index
    })

    @Test fun installUseDisableAndRemove() = runBlocking {
        val dir = File(env.dataDir, "plugins")
        val index = PluginRegistryTest.indexBytes()
        Plugins.init(dir, PluginChannel.STORE, "2.4.0", registry(dir, index))
        Plugins.refresh()
        // The store build lists the plugin marked play only.
        assertEquals(listOf("org.example.charts"), Plugins.catalog().map { it.manifest.id })
        assertEquals("available", Plugins.catalog().single().state)
        assertTrue(runCatching { Plugins.install("org.example.finder", env) }.isFailure)

        Plugins.install("org.example.charts", env)
        val id = WebPluginProvider.serviceIdOf("org.example.charts")
        assertTrue(Providers.byId(id) is WebPluginProvider)
        assertTrue(id in env.store.data.settings.connectors)
        // Kept: a new start finds it installed and in use.
        Plugins.init(dir, PluginChannel.STORE, "2.4.0", registry(dir, index))
        assertTrue(Providers.byId(id) is WebPluginProvider)

        Plugins.setEnabled("org.example.charts", false)
        assertNull(Providers.byId(id))
        assertEquals("disabled", Plugins.catalog().single().state)
        Plugins.setEnabled("org.example.charts", true)
        assertTrue(Providers.byId(id) is WebPluginProvider)

        assertTrue(Plugins.remove("org.example.charts", env))
        assertNull(Providers.byId(id))
        assertFalse(id in env.store.data.settings.connectors)
    }

    @Test fun tooOldATrackhopCannotInstall() = runBlocking {
        val dir = File(env.dataDir, "plugins")
        Plugins.init(dir, PluginChannel.FULL, "2.3.0", registry(dir, PluginRegistryTest.indexBytes()))
        Plugins.refresh()
        assertEquals(setOf("incompatible"), Plugins.catalog().map { it.state }.toSet())
        assertTrue(runCatching { Plugins.install("org.example.charts", env) }.isFailure)
    }

    @Test fun theRegistryTakesOffOrWidensAPlugin() = runBlocking {
        val dir = File(env.dataDir, "plugins")
        val id = WebPluginProvider.serviceIdOf("org.example.charts")
        Plugins.init(dir, PluginChannel.FULL, "2.4.0", registry(dir, PluginRegistryTest.indexBytes()))
        Plugins.refresh()
        Plugins.install("org.example.charts", env)
        Plugins.install("org.example.finder", env)

        // An update that adds a host: off until the user turns it on again.
        val widened = PluginRegistryTest.indexBytes("2026-12-04T10:00:00Z") {
            it.replace("\"hosts\": [\"charts.example.org\"]", "\"hosts\": [\"charts.example.org\", \"cdn.example.org\"]").replace("\"version\": \"1.0.0\"", "\"version\": \"1.1.0\"")
        }
        Plugins.init(dir, PluginChannel.FULL, "2.4.0", registry(dir, widened))
        Plugins.refresh()
        assertEquals("review", Plugins.catalog().first { it.manifest.id == "org.example.charts" }.state)
        assertEquals("1.1.0", Plugins.installed().first { it.id == "org.example.charts" }.manifest.version)
        assertNull(Providers.byId(id))
        Plugins.setEnabled("org.example.charts", true)
        assertTrue(Providers.byId(id) is WebPluginProvider)

        // Taken off the registry: stops, stays listed as such until removed.
        val without = PluginRegistryTest.indexBytes("2026-12-05T10:00:00Z") { it.replace("org.example.finder", "org.example.other") }
        Plugins.init(dir, PluginChannel.FULL, "2.4.0", registry(dir, without))
        Plugins.refresh()
        assertEquals("delisted", Plugins.catalog().first { it.manifest.id == "org.example.finder" }.state)
        assertNull(Providers.byId(WebPluginProvider.serviceIdOf("org.example.finder")))
        assertTrue(Providers.byId(id) is WebPluginProvider)
    }
}
