package com.xlollx.songport.plugins

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * What each build lets the user add, with the build constant PLUGINS_ANY_WEB_URL off (Google Play,
 * AppGallery, the Microsoft Store: only plugins of their list, even by address) and on (any valid web
 * plugin by its address). The list itself stays the store list either way.
 */
class PluginInstallerTest {
    private val server = MockWebServer()
    private val served = HashMap<String, String>()
    private val dir: File = Files.createTempDirectory("installer").toFile()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                served[request.requestUrl!!.encodedPath]?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
        }
        server.start()
    }

    @After fun tearDown() { server.shutdown(); dir.deleteRecursively() }

    // The plugins of the registry: one for every build, one not for the stores, one self-hosted.
    private val forAll = WebManifests.of(id = "org.example.forall", play = true, web = """{"base": "https://forall.example.org/v1"}""")
    private val notForStores = WebManifests.of(id = "org.example.full", web = """{"base": "https://full.example.org/v1"}""")
    private val selfHosted = WebManifests.of(id = "org.example.home", play = true, web = """{"selfHosted": true, "path": "/plugin"}""")

    private fun snapshotFor(channel: PluginCatalog.Channel) = PluginCatalog.Snapshot(
        listOf(forAll, notForStores, selfHosted).filter { PluginCatalog.offeredBy(channel, it) }.map { PluginCatalog.Entry(it, null) }, 1L, null)

    private fun setup(channel: PluginCatalog.Channel, anyWebByUrl: Boolean): Triple<PluginInstaller, PluginCatalog, PluginCatalog.Snapshot> {
        val policy = PluginPolicy(channel, anyWebByUrl, PluginPlatform.ANDROID, "2.4.0")
        return Triple(PluginInstaller(policy, PluginNet.forTests()), PluginCatalog(dir, channel, PluginPlatform.ANDROID, "2.4.0", emptyList()), snapshotFor(channel))
    }

    /** A plugin nobody listed, self-hosted at the test server. */
    private fun serveUnlisted(path: String = "/mine", id: String = "org.example.mine", kindApp: Boolean = false): String {
        val m = if (kindApp) Manifests.app(id) else WebManifests.of(id = id, official = false, web = """{"selfHosted": true}""").toJson()
        served["$path/manifest.json"] = m
        return server.url(path).toString().trimEnd('/')
    }

    private fun refused(f: PluginInstaller.Found) = (f as? PluginInstaller.Found.Refused)?.reason

    @Test fun flagOffStoreBuildsAddOnlyPluginsOfTheirListEvenByAddress() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.STORE, anyWebByUrl = false)
        assertEquals("the store list", listOf("org.example.forall", "org.example.home"), snapshot.entries.map { it.id })
        // A plugin of the list: by id, by address, by its trackhop.org link.
        for (input in listOf("org.example.forall", "https://forall.example.org/v1/manifest.json", "https://trackhop.org/plugins?id=org.example.forall")) {
            val f = installer.find(input, snapshot, catalog) as PluginInstaller.Found.Web
            assertTrue(f.candidate.listed)
            assertEquals("https://forall.example.org/v1", f.candidate.base)
        }
        // Not in the store list: refused, whether named or served at an address.
        assertEquals(PluginInstaller.Reason.NOT_LISTED, refused(installer.find("org.example.full", snapshot, catalog)))
        served["/full/manifest.json"] = notForStores.toJson()
        assertEquals(PluginInstaller.Reason.NOT_LISTED, refused(installer.find(server.url("/full").toString(), snapshot, catalog)))
        assertEquals(PluginInstaller.Reason.NOT_LISTED, refused(installer.find(serveUnlisted(), snapshot, catalog)))
        // Nor from the catalog, even if one were handed in.
        assertEquals(PluginInstaller.Reason.NOT_LISTED, refused(installer.fromCatalog(PluginCatalog.Entry(notForStores, null))))
        assertEquals(PluginInstaller.Reason.NOT_AN_ADDRESS, refused(installer.find("hello", snapshot, catalog)))
    }

    /** The words of the manifest checks, and what an address says of itself, are not a store build's to show. */
    @Test fun flagOffAnAddressOutsideTheListIsOnlyNotListed() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.STORE, anyWebByUrl = false)
        served["/x/manifest.json"] = Manifests.app("org.example.app").replace("\"official\": false", "\"official\": false, \"play\": true")
        served["/broken/manifest.json"] = """{"manifest": 1, "id": "org.example.broken"}"""
        served["/text/manifest.json"] = "hello"
        served["/future/manifest.json"] = """{"manifest": 2, "id": "org.example.future"}"""
        for (path in listOf("/x", "/broken", "/text", "/future", "/nothing")) {
            val f = installer.find(server.url(path).toString(), snapshot, catalog) as PluginInstaller.Found.Refused
            assertEquals(path, PluginInstaller.Reason.NOT_LISTED, f.reason)
            assertNull(path, f.detail)
        }
        // The user's own server for a listed plugin answers something else: not that plugin, without the checks' words.
        val picked = (installer.fromCatalog(snapshot.byId("org.example.home")!!) as PluginInstaller.Found.Web).candidate
        served["/plugin/manifest.json"] = served.getValue("/x/manifest.json")
        val f = installer.withAddress(picked, server.url("/").toString()) as PluginInstaller.Found.Refused
        assertEquals(PluginInstaller.Reason.NOT_A_PLUGIN, f.reason)
        assertNull(f.detail)
        // No network is still said as such.
        assertEquals(PluginInstaller.Reason.UNREACHABLE, refused(installer.find("http://music.example.org/v1", snapshot, catalog)))
    }

    @Test fun flagOnStoreBuildsAlsoAddAnyValidWebPluginByAddress() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.STORE, anyWebByUrl = true)
        assertEquals("the list does not change", listOf("org.example.forall", "org.example.home"), snapshot.entries.map { it.id })
        val f = installer.find(serveUnlisted(), snapshot, catalog) as PluginInstaller.Found.Web
        assertFalse("shown as not in the list", f.candidate.listed)
        assertEquals("org.example.mine", f.candidate.manifest.id)
        assertEquals(server.url("/mine").toString().trimEnd('/'), f.candidate.base)
        // Still never another kind of plugin, and never a plugin of the list by its id alone.
        assertEquals(PluginInstaller.Reason.INVALID, refused(installer.find(serveUnlisted("/app", "org.example.otherapp", kindApp = true), snapshot, catalog)))
        assertEquals(PluginInstaller.Reason.NOT_LISTED, refused(installer.find("org.example.full", snapshot, catalog)))
    }

    @Test fun anAddressMustBeWhereThePluginSaysItAnswers() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.FULL, anyWebByUrl = true)
        // An unlisted manifest with a fixed address elsewhere: a copy, refused.
        served["/copy/manifest.json"] = WebManifests.of(id = "org.example.copy", web = """{"base": "https://real.example.org/v1"}""").toJson()
        assertEquals(PluginInstaller.Reason.WRONG_ADDRESS, refused(installer.find(server.url("/copy").toString(), snapshot, catalog)))
        // Another address claiming a listed plugin's id.
        served["/fake/manifest.json"] = forAll.toJson()
        assertEquals(PluginInstaller.Reason.WRONG_ADDRESS, refused(installer.find(server.url("/fake").toString(), snapshot, catalog)))
        // Trackhop's own ids come from the list only.
        assertEquals(PluginInstaller.Reason.RESERVED, refused(installer.find(serveUnlisted("/own", "org.trackhop.fake"), snapshot, catalog)))
        // Not a plugin, not valid, not reachable.
        assertEquals(PluginInstaller.Reason.NOT_A_PLUGIN, refused(installer.find(server.url("/nothing").toString(), snapshot, catalog)))
        served["/broken/manifest.json"] = """{"manifest": 1, "id": "org.example.broken"}"""
        assertEquals(PluginInstaller.Reason.INVALID, refused(installer.find(server.url("/broken").toString(), snapshot, catalog)))
        served["/future/manifest.json"] = """{"manifest": 2, "id": "org.example.future"}"""
        val future = installer.find(server.url("/future").toString(), snapshot, catalog) as PluginInstaller.Found.Refused
        assertEquals(PluginInstaller.Reason.NEEDS_NEWER_APP, future.reason)
        assertNull("a version, or nothing: never a sentence", future.detail)
        assertEquals(PluginInstaller.Reason.UNREACHABLE, refused(installer.find("http://music.example.org/v1", snapshot, catalog)))
    }

    @Test fun anAddressNeverStandsInForAPluginBuiltIntoTheApp() = runBlocking {
        val policy = PluginPolicy(PluginCatalog.Channel.FULL, true, PluginPlatform.ANDROID, "2.4.0")
        val installer = PluginInstaller(policy, PluginNet.forTests(), builtIn = setOf("org.example.mine"))
        val catalog = PluginCatalog(dir, PluginCatalog.Channel.FULL, PluginPlatform.ANDROID, "2.4.0", emptyList())
        assertEquals(PluginInstaller.Reason.RESERVED, refused(installer.find(serveUnlisted(), PluginCatalog.Snapshot(emptyList(), 1L, null), catalog)))
    }

    /** Before the first list has come (or with a damaged one), another address may claim a listed plugin's id: it never takes its place. */
    @Test fun anAddressNeverReplacesAPluginInstalledFromTheList() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.FULL, anyWebByUrl = true)
        val store = PluginStore(File(dir, "store"), MemoryVault())
        store.install((installer.find("org.example.full", snapshot, catalog) as PluginInstaller.Found.Web).candidate, setOf(Capability.PLAYLISTS))
        val empty = PluginCatalog.Snapshot(emptyList(), null, RegistryProblem.OFFLINE)
        val claimed = serveUnlisted("/claim", "org.example.full")
        assertEquals(PluginInstaller.Reason.TAKEN, refused(installer.find(claimed, empty, catalog, store)))
        // Found before it was installed from the list, allowed after: refused all the same.
        val waiting = (installer.find(claimed, empty, catalog) as PluginInstaller.Found.Web).candidate
        assertTrue(runCatching { store.install(waiting, setOf(Capability.PLAYLISTS)) }.isFailure)
        assertEquals("https://full.example.org/v1", store.get("org.example.full")!!.base)
        assertTrue(store.get("org.example.full")!!.listed)
    }

    /** A backup says "added by hand" of an id the list has, at another address: looked for by its id, it is the list's that comes. */
    @Test fun aBackupsCopyNeverStandsInForAPluginOfTheList() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.FULL, anyWebByUrl = true)
        val store = PluginStore(File(dir, "restored"), MemoryVault())
        val copy = WebManifests.of(id = "org.example.full", web = """{"base": "https://copy.example.net/v1"}""")
        val policy = PluginPolicy(PluginCatalog.Channel.FULL, anyWebByUrl = true, PluginPlatform.ANDROID, "2.4.0")
        store.restore(listOf(SavedPlugin(copy.id, copy.toJson(), copy.web.base!!, granted = setOf("playlists"))), policy)
        assertEquals("https://copy.example.net/v1", store.get(copy.id)!!.base)
        for (found in listOf(installer.find("org.example.full", snapshot, catalog, store), installer.fromBackup("org.example.full", snapshot, store)!!)) {
            val c = (found as PluginInstaller.Found.Web).candidate
            assertEquals("https://full.example.org/v1", c.base)
            assertTrue(c.listed)
        }
        // With no list to ask, it is what it is: not of the list, with its own address in sight.
        val empty = PluginCatalog.Snapshot(emptyList(), null, RegistryProblem.OFFLINE)
        val own = (installer.fromBackup("org.example.full", empty, store) as PluginInstaller.Found.Web).candidate
        assertTrue(!own.listed && own.host == "copy.example.net")
        assertNull("nothing a backup brought", installer.fromBackup("org.example.forall", snapshot, store))
    }

    @Test fun aSelfHostedPluginOfTheListAtTheUsersServer() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.STORE, anyWebByUrl = false)
        val picked = (installer.fromCatalog(snapshot.byId("org.example.home")!!) as PluginInstaller.Found.Web).candidate
        assertTrue(picked.needsAddress)
        served["/plugin/manifest.json"] = selfHosted.toJson()
        val address = server.url("/").toString()
        val ready = (installer.withAddress(picked, address) as PluginInstaller.Found.Web).candidate
        assertEquals(server.url("/plugin").toString(), ready.base)
        assertTrue(ready.listed)
        // Pasted directly, it is recognised as the listed plugin even with the flag off.
        val pasted = installer.find(server.url("/plugin/manifest.json").toString(), snapshot, catalog) as PluginInstaller.Found.Web
        assertTrue(pasted.candidate.listed)
        assertEquals(selfHosted.toJson(), pasted.candidate.manifest.toJson())
        // A server that answers as another plugin is not it.
        served["/plugin/manifest.json"] = WebManifests.of(id = "org.example.other", web = """{"selfHosted": true, "path": "/plugin"}""").toJson()
        assertEquals(PluginInstaller.Reason.WRONG_ADDRESS, refused(installer.withAddress(picked, address)))
    }

    @Test fun fullBuildsTakeWebPluginsOnlyToo() = runBlocking {
        val (installer, catalog, snapshot) = setup(PluginCatalog.Channel.FULL, anyWebByUrl = true)
        assertEquals(PluginInstaller.Reason.INVALID, refused(installer.find(serveUnlisted("/app", "org.example.otherapp", kindApp = true), snapshot, catalog)))
        assertTrue(installer.find("org.example.full", snapshot, catalog) is PluginInstaller.Found.Web)
        val newer = PluginCatalog.Entry(forAll, PluginVersions.parse("2.9.0"))
        assertEquals(PluginInstaller.Reason.NEEDS_NEWER_APP, refused(installer.fromCatalog(newer)))
    }

    @Test fun theAddressOfTheUsersServer() {
        assertEquals("http://192.168.1.5:8080/plugin", PluginInstaller.selfHostedBase("192.168.1.5:8080", "/plugin"))
        assertEquals("http://nas.local/plugin", PluginInstaller.selfHostedBase("nas.local/", "/plugin"))
        assertEquals("https://music.example.org/plugin", PluginInstaller.selfHostedBase("music.example.org", "/plugin"))
        assertEquals("https://music.example.org/x/plugin", PluginInstaller.selfHostedBase("https://music.example.org/x/plugin/", "/plugin"))
        assertEquals("https://music.example.org", PluginInstaller.selfHostedBase("https://music.example.org", ""))
        assertNull(PluginInstaller.selfHostedBase("https://u:p@music.example.org", "/plugin"))
        assertNull(PluginInstaller.selfHostedBase("https://music.example.org/?x=1", "/plugin"))
        assertNull(PluginInstaller.selfHostedBase("two words", "/plugin"))
        assertEquals(PluginNet.Reach.HOME, PluginInstaller.reachOf("http://192.168.1.5:8080/plugin"))
        assertEquals(PluginNet.Reach.PUBLIC, PluginInstaller.reachOf("https://music.example.org/plugin"))
    }
}
