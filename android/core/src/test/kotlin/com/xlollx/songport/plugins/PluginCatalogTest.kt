package com.xlollx.songport.plugins

import com.xlollx.songport.shared.Ed25519
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

/** A registry on a local server: its files signed with a test key, served, changed, taken away. */
internal class FakeRegistry(private val seed: ByteArray = ByteArray(32) { (it * 7 + 3).toByte() }) {
    val publicKey: ByteArray = Ed25519.publicKey(seed)
    val files = HashMap<String, String>()
    val sigs = HashMap<String, String>()
    val requests = mutableListOf<String>()
    var etag: String? = null
    val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.requestUrl!!.encodedPath.removePrefix("/")
                requests += name
                if (etag != null && request.getHeader("If-None-Match") == etag && !name.endsWith(".sig")) return MockResponse().setResponseCode(304)
                val body = (if (name.endsWith(".sig")) sigs[name.removeSuffix(".sig")] else files[name]) ?: return MockResponse().setResponseCode(404)
                return MockResponse().setBody(body).apply { etag?.let { setHeader("ETag", it) } }
            }
        }
        start()
    }
    val base: String get() = server.url("/").toString().trimEnd('/')

    fun sign(text: String): String = Base64.getEncoder().encodeToString(Ed25519.sign(seed, text.toByteArray()))

    fun publish(name: String, text: String, signature: String = sign(text)) {
        files[name] = text
        sigs[name] = signature
    }

    fun close() = server.shutdown()
}

internal object Manifests {
    fun web(id: String, play: Boolean = true, official: Boolean = true, android: String? = "2.4.0", desktop: String? = "2.4.0", base: String = "https://$id.example.org/v1") = """
        {"manifest": 1, "id": "$id", "kind": "web", "name": "Plugin $id", "version": "1.0.0", "description": "Test plugin.",
         "author": "Tests", "license": "MIT", "source": "https://github.com/example/$id", "official": $official, "play": $play,
         ${if (!official) "\"notice\": \"Unofficial.\"," else ""}
         "minAppVersion": {${listOfNotNull(android?.let { "\"android\": \"$it\"" }, desktop?.let { "\"desktop\": \"$it\", \"docker\": \"$it\"" }).joinToString()}},
         "capabilities": {"playlists": true}, "auth": {"type": "none"}, "web": {"base": "$base"}}
    """.trimIndent()

    fun app(id: String, pkg: String = "org.example.$id") = """
        {"manifest": 1, "id": "$id", "kind": "app", "name": "App $id", "version": "1.0.0", "description": "Test app plugin.",
         "author": "Tests", "license": "GPL-3.0-only", "source": "https://github.com/example/$id", "official": false,
         "notice": "Unofficial.", "minAppVersion": {"android": "2.4.0"}, "capabilities": {"playlists": true, "signIn": true},
         "auth": {"type": "app"}, "app": {"android": {"package": "$pkg", "certificates": ["${"AB".repeat(32)}"]}}}
    """.trimIndent()

    fun index(generated: String, vararg plugins: String, off: String = "", channel: String = "full") = """{"index": 1, "channel": "$channel", "generated": "$generated"${if (off.isEmpty()) "" else """, "off": ["$off"]"""}, "plugins": [${plugins.joinToString(",")}]}"""
}

class PluginCatalogTest {
    private val registry = FakeRegistry()
    private val dir: File = Files.createTempDirectory("catalog").toFile()
    private var now = 1_800_000_000_000L
    private val net = PluginNet.forTests()

    @After fun tearDown() { registry.close(); dir.deleteRecursively() }

    private fun catalog(channel: PluginCatalog.Channel = PluginCatalog.Channel.FULL, platform: PluginPlatform = PluginPlatform.ANDROID, version: String? = "2.4.1", keys: List<ByteArray> = listOf(registry.publicKey)) =
        PluginCatalog(dir, channel, platform, version, keys, net, registry.base) { now }

    private val day1 = "2027-01-10T10:00:00Z"
    private val day2 = "2027-01-11T10:00:00Z"

    @Test fun withoutAKeyNothingIsAskedOrUsed() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        val c = catalog(keys = emptyList())
        assertEquals(RegistryProblem.NOT_CONFIGURED, c.cached().problem)
        val s = c.refresh(force = true)
        assertEquals(RegistryProblem.NOT_CONFIGURED, s.problem)
        assertTrue(s.entries.isEmpty())
        assertTrue("no request at all", registry.requests.isEmpty())
    }

    @Test fun aSignedIndexIsReadCheckedAndKept() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.b", android = "2.5.0"), Manifests.web("org.example.c", android = null), Manifests.app("org.example.d")))
        val s = catalog().refresh()
        assertNull(s.problem)
        assertTrue("another kind of plugin is skipped", s.skipped.single().startsWith("org.example.d: "))
        assertEquals(listOf("org.example.a", "org.example.b"), s.entries.map { it.id })
        assertTrue(s.byId("org.example.a")!!.installable)
        assertEquals("2.5.0", s.byId("org.example.b")!!.needs.toString())
        assertEquals(now, s.checkedAt)
        // From the disk, without the network.
        registry.close()
        assertEquals(listOf("org.example.a", "org.example.b"), catalog().cached().entries.map { it.id })
    }

    @Test fun desktopListsWebPluginsOnly() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.c", desktop = null), Manifests.app("org.example.d")))
        assertEquals(listOf("org.example.a"), catalog(platform = PluginPlatform.DESKTOP).refresh().entries.map { it.id })
    }

    @Test fun storeBuildsReadThePlayIndexAndFilterItAgain() = runBlocking {
        // Even if the play index ever held more than it should, a store build keeps only official web plugins with play: true.
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.full")))
        registry.publish("index-play.json", Manifests.index(day1, Manifests.web("org.example.ok"), Manifests.web("org.example.noplay", play = false),
            Manifests.web("org.example.unofficial", play = false, official = false), Manifests.app("org.example.apk"), channel = "play"))
        val s = catalog(PluginCatalog.Channel.STORE).refresh()
        assertEquals(listOf("org.example.ok"), s.entries.map { it.id })
        assertEquals(listOf("index-play.json", "index-play.json.sig"), registry.requests)
    }

    /** Whoever holds the hosting but not the key: the store builds' short list under the other name would switch the rest off, and the reverse. */
    @Test fun oneListNeverPassesForTheOther() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.full", play = false)))
        catalog().refresh()
        val play = Manifests.index(day2, Manifests.web("org.example.a"), channel = "play")
        listOf(play, play.replace("\"channel\": \"play\", ", ""), play.replace("\"play\", \"gen", "[\"full\"], \"gen")).forEach {
            registry.publish("index.json", it)
            val s = catalog().refresh(force = true)
            assertEquals(RegistryProblem.BAD_FILE, s.problem)
            assertEquals(listOf("org.example.a", "org.example.full"), s.entries.map { e -> e.id })
        }
        registry.publish("index-play.json", Manifests.index(day2, Manifests.web("org.example.a")))
        assertEquals(RegistryProblem.BAD_FILE, catalog(PluginCatalog.Channel.STORE).refresh().problem)
    }

    @Test fun aBadSignatureIsNeverUsed() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")), signature = Base64.getEncoder().encodeToString(ByteArray(64)))
        val s = catalog().refresh()
        assertEquals(RegistryProblem.BAD_SIGNATURE, s.problem)
        assertTrue(s.entries.isEmpty())
        // Another key's signature is no better.
        val other = FakeRegistry(ByteArray(32) { 9 })
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")), signature = other.sign(Manifests.index(day1, Manifests.web("org.example.a"))))
        other.close()
        assertEquals(RegistryProblem.BAD_SIGNATURE, catalog().refresh(force = true).problem)
    }

    /** With nothing to show the page says which it is: not published yet, no connection, or something that is not our list. */
    @Test fun withoutAListTheReasonIsSaid() = runBlocking {
        assertEquals("plugins24_catalog_empty", catalog().refresh().problem!!.emptyText)
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")), signature = "x")
        assertEquals("plugins26_list_refused", catalog().refresh().problem!!.emptyText)
        registry.close()
        val s = catalog().refresh()
        assertTrue(s.entries.isEmpty())
        assertEquals("plugins26_list_unreachable", s.problem!!.emptyText)
    }

    @Test fun offlineTheLastGoodCopyStays() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        catalog().refresh()
        registry.close()
        now += PluginRegistry.MAX_AGE_MS + 1
        val s = catalog().refresh()
        assertEquals(RegistryProblem.OFFLINE, s.problem)
        assertEquals(listOf("org.example.a"), s.entries.map { it.id })
    }

    @Test fun anOlderIndexCannotComeBack() = runBlocking {
        registry.publish("index.json", Manifests.index(day2, Manifests.web("org.example.a")))
        catalog().refresh()
        // Day 1's index still had a plugin the registry has since taken out.
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.removed")))
        val s = catalog().refresh(force = true)
        assertEquals(RegistryProblem.ROLLBACK, s.problem)
        assertEquals(listOf("org.example.a"), s.entries.map { it.id })
    }

    @Test fun anOlderIndexCannotComeBackThroughADamagedCopyEither() = runBlocking {
        registry.publish("index.json", Manifests.index(day2, Manifests.web("org.example.a")))
        catalog().refresh()
        File(dir, "full/index.json").writeText("{")
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.removed")))
        val s = catalog().refresh()
        assertEquals(RegistryProblem.ROLLBACK, s.problem)
        assertTrue(s.entries.isEmpty())
        // The current one replaces the damaged copy.
        registry.publish("index.json", Manifests.index(day2, Manifests.web("org.example.a")))
        assertEquals(listOf("org.example.a"), catalog().refresh().entries.map { it.id })
    }

    /** The same with the small file beside the copy damaged: the copy itself says when it was written. */
    @Test fun anOlderIndexCannotComeBackThroughADamagedNoteEither() = runBlocking {
        registry.publish("index.json", Manifests.index(day2, Manifests.web("org.example.a")))
        catalog().refresh()
        File(dir, "full/index.json.meta.json").writeText("{")
        assertEquals("the signed copy is still good", listOf("org.example.a"), catalog().cached().entries.map { it.id })
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.removed")))
        val s = catalog().refresh()
        assertEquals(RegistryProblem.ROLLBACK, s.problem)
        assertEquals(listOf("org.example.a"), s.entries.map { it.id })
    }

    /** One signed list dated far ahead would make every later one "older", for good. */
    @Test fun aListFromTheFutureIsRefused() = runBlocking {
        registry.publish("index.json", Manifests.index("2099-01-01T00:00:00Z", Manifests.web("org.example.a")))
        assertEquals(RegistryProblem.BAD_FILE, catalog().refresh().problem)
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.b")))
        val s = catalog().refresh()
        assertNull(s.problem)
        assertEquals(listOf("org.example.b"), s.entries.map { it.id })
    }

    /** A host that keeps serving the last good file hides what was taken out since: the list says it is old, and stays. */
    @Test fun aListThatIsNeverRenewedSaysSo() = runBlocking {
        registry.etag = "\"v1\""
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        assertNull(catalog().refresh().problem)
        now += PluginRegistry.STALE_AFTER_MS
        listOf(catalog().refresh(), catalog().cached()).forEach {
            assertEquals(RegistryProblem.STALE, it.problem)
            assertEquals(listOf("org.example.a"), it.entries.map { e -> e.id })
        }
    }

    /** The registry signs every week. An older list still says what is installed, but nothing is added from it: a plugin taken out since could be offered as new. */
    @Test fun nothingIsAddedFromAListMoreThanTenDaysOld() = runBlocking {
        val installer = PluginInstaller(PluginPolicy(PluginCatalog.Channel.FULL, true, PluginPlatform.ANDROID, "2.4.0"))
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        catalog().refresh().let { assertTrue(installer.find("org.example.a", it, catalog()) is PluginInstaller.Found.Web) }
        now += PluginRegistry.ADD_WITHIN_MS
        for (s in listOf(catalog().refresh(force = true), catalog().cached())) {
            assertEquals(PluginInstaller.Reason.OLD_LIST, (installer.find("org.example.a", s, catalog()) as PluginInstaller.Found.Refused).reason)
            assertEquals("still in the list", listOf("org.example.a"), s.entries.map { it.id })
        }
    }

    @Test fun onceADayUnlessAskedAndNotModifiedKeepsTheCopy() = runBlocking {
        registry.etag = "\"v1\""
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        catalog().refresh()
        registry.requests.clear()
        now += 60_000
        catalog().refresh()
        assertTrue("fresh enough: not asked", registry.requests.isEmpty())
        now += PluginRegistry.MAX_AGE_MS
        val s = catalog().refresh()
        assertEquals("only the index, answered 304", listOf("index.json"), registry.requests)
        assertEquals(now, s.checkedAt)
        assertEquals(listOf("org.example.a"), s.entries.map { it.id })
    }

    @Test fun brokenEntriesAreSkippedOneByOne() = runBlocking {
        val broken = Manifests.web("org.example.bad").replace("\"https://org.example.bad.example.org/v1\"", "\"http://10.0.0.1/v1\"")
        val newer = Manifests.web("org.example.future").replace("\"manifest\": 1", "\"manifest\": 2")
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), broken, newer, Manifests.web("org.example.a")))
        val s = catalog().refresh()
        assertEquals(listOf("org.example.a"), s.entries.map { it.id })
        assertEquals(3, s.skipped.size)
        assertTrue(s.skipped.toString(), s.skipped.any { it.startsWith("org.example.future: needs a newer Trackhop") })
        assertTrue(s.skipped.any { it == "org.example.a: listed twice" })
    }

    @Test fun theListSwitchesABuiltInPluginOffAndChangesNothingElseOfIt() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.trackhop.own"), off = "org.trackhop.own"))
        val c = PluginCatalog(dir, PluginCatalog.Channel.FULL, PluginPlatform.ANDROID, "2.4.1", listOf(registry.publicKey), net, registry.base, builtIn = setOf("org.trackhop.own")) { now }
        val s = c.refresh()
        assertEquals("a manifest of the list with its id is not used", listOf("org.example.a"), s.entries.map { it.id })
        assertEquals(setOf("org.trackhop.own"), s.off)
        assertEquals(setOf("org.trackhop.own"), c.cached().off)
    }

    @Test fun aNewerIndexFormatKeepsTheCopy() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        catalog().refresh()
        registry.publish("index.json", Manifests.index(day2, Manifests.web("org.example.b")).replace("\"index\": 1", "\"index\": 2"))
        val s = catalog().refresh(force = true)
        assertEquals(RegistryProblem.NEEDS_NEWER_APP, s.problem)
        assertEquals(listOf("org.example.a"), s.entries.map { it.id })
    }

    @Test fun aTamperedCopyOnDiskIsNotUsed() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        catalog().refresh()
        val copy = File(dir, "full/index.json")
        copy.writeText(copy.readText().replace("org.example.a", "org.example.z"))
        assertTrue(catalog().cached().entries.isEmpty())
    }

    @Test fun tooLargeAndRedirectsAreRefused() = runBlocking {
        registry.publish("index.json", " ".repeat(PluginRegistry.MAX_INDEX_BYTES.toInt() + 10))
        assertEquals(RegistryProblem.UNAVAILABLE, catalog().refresh().problem)
        registry.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(302).setHeader("Location", "https://elsewhere.example.org/index.json")
        }
        assertEquals(RegistryProblem.UNAVAILABLE, catalog().refresh(force = true).problem)
    }

    @Test fun pastedAddressesFindListedPlugins() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a", base = "https://plugins.example.org/a/v1")))
        val c = catalog()
        val s = c.refresh()
        listOf(
            "org.example.a", "https://plugins.example.org/a/v1", "https://plugins.example.org/a/v1/", "https://plugins.example.org/a/v1/manifest.json",
            "https://PLUGINS.example.org/a/v1/manifest.json?x=1", "https://trackhop.org/plugins?id=org.example.a", "https://trackhop.org/plugins#org.example.a",
            "https://www.trackhop.org/it/plugins?id=org.example.a",
        ).forEach { assertEquals(it, "org.example.a", c.find(s, it)?.id) }
        listOf("org.example.b", "https://plugins.example.org/a", "https://plugins.example.org/a/v1/x", "https://trackhop.org/plugins?id=org.example.b", "").forEach {
            assertNull(it, c.find(s, it))
        }
    }

    @Test fun webBaseOfAPastedAddress() {
        assertEquals("https://p.example.org/v1", PluginCatalog.webBaseOf("https://p.example.org/v1/manifest.json"))
        assertEquals("https://p.example.org", PluginCatalog.webBaseOf("https://p.example.org/"))
        assertEquals("http://192.168.1.5:8080/api/v1/plugin", PluginCatalog.webBaseOf("http://192.168.1.5:8080/api/v1/plugin/manifest.json#x"))
        assertNull(PluginCatalog.webBaseOf("https://user:pw@p.example.org/v1"))
        assertNull(PluginCatalog.webBaseOf("p.example.org"))
    }

    /** The files the registry's publish workflow makes (tools/build_index.py, signed with openssl) are read as they are. */
    @Test fun filesSignedByTheRegistryToolsAreAccepted() = runBlocking {
        val signed = File(RegistryFiles.root ?: return@runBlocking, "tests/fixtures/signed")
        assumeTrue(File(signed, "key.pub").isFile)
        val key = PluginRegistry.keys(listOf(File(signed, "key.pub").readText()))
        assertEquals("the key as the README prints it", 1, key.size)
        now = java.time.Instant.parse("2026-12-16T00:00:00Z").toEpochMilli()
        listOf("index.json", "index-play.json").forEach { registry.publish(it, File(signed, it).readText(), File(signed, "$it.sig").readText()) }
        val full = catalog(keys = key).refresh()
        assertNull(full.problem)
        assertEquals(emptyList<String>(), full.skipped)
        assertEquals(listOf("org.trackhop.demo"), full.entries.map { it.id })
        val store = PluginCatalog(Files.createTempDirectory("store").toFile(), PluginCatalog.Channel.STORE, PluginPlatform.ANDROID, "2.4.0", key, net, registry.base) { now }.refresh()
        assertNull(store.problem)
        assertEquals(listOf("org.trackhop.demo"), store.entries.map { it.id })
        // One byte changed: refused.
        registry.publish("index.json", File(signed, "index.json").readText().replace("Demo playlists", "Demo playlistz"), File(signed, "index.json.sig").readText())
        assertEquals(RegistryProblem.BAD_SIGNATURE, catalog(keys = key).refresh(force = true).problem)
    }

    @Test fun storeChannelOffersOfficialWebPlayPluginsOnly() {
        fun m(text: String) = (PluginManifests.parse(text) as PluginManifests.Parsed.Ok).manifest
        assertTrue(PluginCatalog.offeredBy(PluginCatalog.Channel.STORE, m(Manifests.web("org.example.a"))))
        assertFalse(PluginCatalog.offeredBy(PluginCatalog.Channel.STORE, m(Manifests.web("org.example.a", play = false))))
        assertTrue(PluginCatalog.offeredBy(PluginCatalog.Channel.FULL, m(Manifests.web("org.example.a", play = false, official = false))))
    }
}

class PluginNetTest {
    @Test fun addressesOnTheInternetOnly() {
        fun a(s: String) = java.net.InetAddress.getByName(s)
        listOf("127.0.0.1", "10.1.2.3", "192.168.1.1", "172.16.0.1", "169.254.1.1", "100.64.0.1", "0.0.0.0", "224.0.0.1", "::1", "fd00::1", "fe80::1", "::ffff:192.168.1.1", "240.0.0.1",
            // Private IPv4 addresses inside IPv6 ones: NAT64 (its local form too), 6to4, IPv4-compatible.
            "64:ff9b::192.168.1.1", "64:ff9b::7f00:1", "64:ff9b:1::808:808", "2002:c0a8:101::1", "2002:7f00:1::", "::10.0.0.1")
            .forEach { assertFalse(it, PluginNet.isPublicAddress(a(it))) }
        listOf("1.1.1.1", "185.199.108.153", "2606:4700:4700::1111", "::ffff:8.8.8.8", "64:ff9b::8.8.8.8", "2002:808:808::1").forEach { assertTrue(it, PluginNet.isPublicAddress(a(it))) }
    }

    /** Behind a system proxy the name checked would be the proxy's: a fixed address is asked directly. */
    @Test fun fixedAddressesNeverGoThroughTheSystemsProxy() = runBlocking {
        val server = MockWebServer().apply { enqueue(MockResponse().setBody("{}")); start() }
        val before = java.net.ProxySelector.getDefault()
        val asked = mutableListOf<java.net.URI>()
        java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
            override fun select(uri: java.net.URI) = listOf(java.net.Proxy.NO_PROXY).also { if (uri.scheme != "socket") asked += uri } // "socket": Java's own question, for SOCKS
            override fun connectFailed(uri: java.net.URI, sa: java.net.SocketAddress, e: java.io.IOException) = Unit
        })
        try {
            assertEquals("{}", PluginNet.forTests().get(server.url("/x").toString(), PluginNet.Reach.PUBLIC, emptyMap(), 100, 5_000).text)
            assertTrue(asked.toString(), asked.isEmpty())
        } finally {
            java.net.ProxySelector.setDefault(before)
            server.shutdown()
        }
    }

    @Test fun whereEachReachMayGo() {
        val net = PluginNet.shared
        assertNull(net.refusal("https://plugins.example.org/v1/playlists.json", PluginNet.Reach.PUBLIC))
        assertNotNull(net.refusal("http://plugins.example.org/v1", PluginNet.Reach.PUBLIC))
        assertNotNull(net.refusal("https://192.168.1.5/v1", PluginNet.Reach.PUBLIC))
        assertNotNull(net.refusal("https://localhost/v1", PluginNet.Reach.PUBLIC))
        assertNotNull(net.refusal("https://u:p@plugins.example.org/v1", PluginNet.Reach.PUBLIC))
        assertNull(net.refusal("http://192.168.1.5:8080/api", PluginNet.Reach.HOME))
        assertNull(net.refusal("http://nas.local:8080/api", PluginNet.Reach.HOME))
        assertNull(net.refusal("https://music.example.org/api", PluginNet.Reach.HOME))
        assertNotNull("plain http on the internet", net.refusal("http://music.example.org/api", PluginNet.Reach.HOME))
    }
}

/** The one switch that shows or hides everything of the web plugins. */
class PluginsSwitchTest {
    @After fun tearDown() { PluginsSwitch.force = null; PluginsSwitch.storeBuild = false }

    @Test fun hiddenUntilItIsOnAndTheRegistryHasItsKey() {
        assertFalse(PluginsSwitch.shown(on = false, { error("the list's key looked at while off") }) { error("the database's address looked at while off") })
        assertFalse("never an empty page", PluginsSwitch.shown(on = true, { 0 }) { false })
        assertTrue(PluginsSwitch.shown(on = true, { 1 }) { false })
        assertTrue("Trackhop Community needs no list", PluginsSwitch.shown(on = true, { 0 }) { true })
        // This build has the registry's key, and while it is off nothing of it is to be seen.
        PluginsSwitch.force = false
        assertTrue(PluginRegistry.keys().isNotEmpty())
        assertEquals("a key dropped as malformed would go unnoticed", PluginRegistry.KEYS.size, PluginRegistry.keys().size)
        assertFalse(PluginsSwitch.shown)
        assertFalse(com.xlollx.songport.community.Community.offered)
        assertNull(com.xlollx.songport.providers.Providers.plugins())
    }

    /** GitHub, F-Droid, Desktop and Docker as the switch says; Google Play, AppGallery and the Microsoft Store never, whatever else is ready. */
    @Test fun theStoreBuildsDoNotHaveThem() {
        assertNull("no test left it forced", PluginsSwitch.force)
        assertEquals("the release's own decision", PluginsSwitch.ON, PluginsSwitch.shown)
        assertTrue(PluginsSwitch.here(on = true, storeBuild = false))
        assertFalse(PluginsSwitch.here(on = false, storeBuild = false))
        assertFalse("their list has no plugin", PluginsSwitch.here(on = true, storeBuild = true))
        PluginsSwitch.storeBuild = true
        assertFalse(PluginsSwitch.shown)
        assertFalse(com.xlollx.songport.community.Community.offered)
        val before = com.xlollx.songport.providers.Providers.pluginSources
        com.xlollx.songport.providers.Providers.pluginSources = { error("asked while plugins are off") }
        try { assertNull(com.xlollx.songport.providers.Providers.plugins()) } finally { com.xlollx.songport.providers.Providers.pluginSources = before }
    }
}
