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

    fun index(generated: String, vararg plugins: String) = """{"index": 1, "generated": "$generated", "plugins": [${plugins.joinToString(",")}]}"""
}

class PluginCatalogTest {
    private val registry = FakeRegistry()
    private val dir: File = Files.createTempDirectory("catalog").toFile()
    private var now = 1_800_000_000_000L
    private val net = PluginNet.forTests()

    @After fun tearDown() { registry.close(); dir.deleteRecursively() }

    private fun catalog(channel: PluginCatalog.Channel = PluginCatalog.Channel.FULL, platform: PluginPlatform = PluginPlatform.ANDROID, version: String? = "2.4.1", keys: List<ByteArray> = listOf(registry.publicKey)) =
        PluginCatalog(dir, channel, platform, version, keys, net, registry.base) { now }

    private val day1 = "2026-12-01T10:00:00Z"
    private val day2 = "2026-12-02T10:00:00Z"

    @Test fun withoutAKeyNothingIsAskedOrUsed() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a")))
        val c = catalog(keys = emptyList())
        assertEquals(RegistryProblem.NOT_CONFIGURED, c.cached().problem)
        val s = c.refresh(force = true)
        assertEquals(RegistryProblem.NOT_CONFIGURED, s.problem)
        assertTrue(s.entries.isEmpty())
        assertTrue("no request at all", registry.requests.isEmpty())
        // The placeholder of this branch: no key yet.
        assertTrue(PluginRegistry.keys().isEmpty())
    }

    @Test fun aSignedIndexIsReadCheckedAndKept() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.b", android = "2.5.0"), Manifests.web("org.example.c", android = null), Manifests.app("org.example.d")))
        val s = catalog().refresh()
        assertNull(s.problem)
        assertEquals(listOf("org.example.a", "org.example.b", "org.example.d"), s.entries.map { it.id })
        assertTrue(s.byId("org.example.a")!!.installable)
        assertEquals("2.5.0", s.byId("org.example.b")!!.needs.toString())
        assertEquals(now, s.checkedAt)
        // From the disk, without the network.
        registry.close()
        assertEquals(listOf("org.example.a", "org.example.b", "org.example.d"), catalog().cached().entries.map { it.id })
    }

    @Test fun desktopListsWebPluginsOnly() = runBlocking {
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.a"), Manifests.web("org.example.c", desktop = null), Manifests.app("org.example.d")))
        assertEquals(listOf("org.example.a"), catalog(platform = PluginPlatform.DESKTOP).refresh().entries.map { it.id })
    }

    @Test fun storeBuildsReadThePlayIndexAndFilterItAgain() = runBlocking {
        // Even if the play index ever held more than it should, a store build keeps only official web plugins with play: true.
        registry.publish("index.json", Manifests.index(day1, Manifests.web("org.example.full")))
        registry.publish("index-play.json", Manifests.index(day1, Manifests.web("org.example.ok"), Manifests.web("org.example.noplay", play = false),
            Manifests.web("org.example.unofficial", play = false, official = false), Manifests.app("org.example.apk")))
        val s = catalog(PluginCatalog.Channel.STORE).refresh()
        assertEquals(listOf("org.example.ok"), s.entries.map { it.id })
        assertEquals(listOf("index-play.json", "index-play.json.sig"), registry.requests)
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
        listOf("index.json", "index-play.json", "trust.json").forEach { registry.publish(it, File(signed, it).readText(), File(signed, "$it.sig").readText()) }
        val full = catalog(keys = key).refresh()
        assertNull(full.problem)
        assertEquals(emptyList<String>(), full.skipped)
        assertTrue(full.entries.map { it.id }.containsAll(listOf("org.trackhop.demo", "org.trackhop.bridge", "org.example.bridgelike")))
        val store = PluginCatalog(Files.createTempDirectory("store").toFile(), PluginCatalog.Channel.STORE, PluginPlatform.ANDROID, "2.4.0", key, net, registry.base) { now }.refresh()
        assertNull(store.problem)
        assertEquals(listOf("org.trackhop.demo"), store.entries.map { it.id })
        val (apps, problem) = PluginTrust(Files.createTempDirectory("trust").toFile(), key, net, registry.base).refresh()
        assertNull(problem)
        assertEquals(listOf("org.example.bridgelike"), apps!!.map { it.id })
        assertEquals(setOf("AB".repeat(32), "CD".repeat(32)), apps.single().certificates)
        // One byte changed: refused.
        registry.publish("index.json", File(signed, "index.json").readText().replace("Demo playlists", "Demo playlistz"), File(signed, "index.json.sig").readText())
        assertEquals(RegistryProblem.BAD_SIGNATURE, catalog(keys = key).refresh(force = true).problem)
    }

    @Test fun storeChannelOffersOfficialWebPlayPluginsOnly() {
        fun m(text: String) = (PluginManifests.parse(text) as PluginManifests.Parsed.Ok).manifest
        assertTrue(PluginCatalog.offeredBy(PluginCatalog.Channel.STORE, m(Manifests.web("org.example.a"))))
        assertFalse(PluginCatalog.offeredBy(PluginCatalog.Channel.STORE, m(Manifests.web("org.example.a", play = false))))
        assertFalse(PluginCatalog.offeredBy(PluginCatalog.Channel.STORE, m(Manifests.app("org.example.d"))))
        assertTrue(PluginCatalog.offeredBy(PluginCatalog.Channel.FULL, m(Manifests.app("org.example.d"))))
    }
}

class PluginTrustTest {
    private val registry = FakeRegistry()
    private val dir: File = Files.createTempDirectory("trust").toFile()
    private val release = "21EADF268C72F85565961A6045BF4BE5ABAF256D680D1E0D808D93ED22D35032"
    private val listed = "AB".repeat(32)
    private val other = "CD".repeat(32)

    @After fun tearDown() { registry.close(); dir.deleteRecursively() }

    private fun trustFile(vararg apps: String) = """{"trust": 1, "generated": "2026-12-01T10:00:00Z", "apps": [${apps.joinToString(",")}]}"""
    private fun app(id: String, pkg: String, certs: List<String>, min: Int = 1) =
        """{"id": "$id", "package": "$pkg", "certificates": [${certs.joinToString { "\"$it\"" }}], "minVersionCode": $min}"""

    @Test fun verdicts() = runBlocking {
        registry.publish("trust.json", trustFile(
            app("org.example.one", "org.example.one", listOf(listed), min = 5),
            // A registry entry claiming Trackhop's own packages is ignored: the built-in list decides those.
            app("org.example.fake", "com.xlollx.songport.ytmbridge", listOf(other)),
            app("org.example.bad", "not a package", listOf(listed)),
        ))
        val t = PluginTrust(dir, listOf(registry.publicKey), PluginNet.forTests(), registry.base)
        val (apps, problem) = t.refresh()
        assertNull(problem)
        assertEquals(listOf("org.example.one"), apps!!.map { it.id })
        fun v(pkg: String, current: Set<String>, past: Set<String> = emptySet(), code: Long = 10) = PluginTrust.verdict(apps, pkg, current, past, code)
        assertEquals(PluginTrust.Verdict.VERIFIED, v("org.example.one", setOf(listed)))
        assertEquals(PluginTrust.Verdict.VERIFIED, v("org.example.one", setOf("ab".repeat(32))))
        assertEquals("rotated from a listed key", PluginTrust.Verdict.VERIFIED, v("org.example.one", setOf(other), past = setOf(listed)))
        assertEquals(PluginTrust.Verdict.OTHER_SIGNATURE, v("org.example.one", setOf(other)))
        assertEquals("every signer must be listed", PluginTrust.Verdict.OTHER_SIGNATURE, v("org.example.one", setOf(listed, other)))
        assertEquals(PluginTrust.Verdict.OTHER_SIGNATURE, v("org.example.one", emptySet()))
        assertEquals(PluginTrust.Verdict.TOO_OLD, v("org.example.one", setOf(listed), code = 4))
        assertEquals(PluginTrust.Verdict.NOT_LISTED, v("org.example.two", setOf(listed)))
        assertEquals(PluginTrust.Verdict.FIRST_PARTY, v("com.xlollx.songport.ytmbridge", setOf(other)))
        assertEquals(PluginTrust.Verdict.FIRST_PARTY, v("com.xlollx.songport", setOf(release)))
        assertEquals(PluginTrust.Verdict.UNKNOWN, PluginTrust.verdict(null, "org.example.one", setOf(listed), emptySet(), 10))
        // The copy on disk serves offline.
        registry.close()
        assertNotNull(PluginTrust(dir, listOf(registry.publicKey), PluginNet.forTests(), registry.base).cached())
    }

    @Test fun firstParty() {
        assertTrue(PluginTrust.firstParty("com.xlollx.songport"))
        assertTrue(PluginTrust.firstParty("com.xlollx.songport.ytmbridge"))
        assertFalse(PluginTrust.firstParty("com.xlollx.songportx"))
        assertFalse(PluginTrust.firstParty("org.example.one"))
    }
}

class PluginNetTest {
    @Test fun addressesOnTheInternetOnly() {
        fun a(s: String) = java.net.InetAddress.getByName(s)
        listOf("127.0.0.1", "10.1.2.3", "192.168.1.1", "172.16.0.1", "169.254.1.1", "100.64.0.1", "0.0.0.0", "224.0.0.1", "::1", "fd00::1", "fe80::1", "::ffff:192.168.1.1", "240.0.0.1")
            .forEach { assertFalse(it, PluginNet.isPublicAddress(a(it))) }
        listOf("1.1.1.1", "185.199.108.153", "2606:4700:4700::1111", "::ffff:8.8.8.8").forEach { assertTrue(it, PluginNet.isPublicAddress(a(it))) }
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
