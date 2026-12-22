package com.xlollx.songport.plugins

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PluginStoreTest {
    private val dir: File = Files.createTempDirectory("pluginstore").toFile()
    private val vault = MemoryVault()
    private val store = PluginStore(dir, vault) { 42L }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun candidate(m: PluginManifest, base: String? = m.web?.base, listed: Boolean = true) = PluginInstaller.Candidate(m, base, listed)

    private fun snapshot(vararg manifests: PluginManifest, skipped: List<String> = emptyList(), problem: RegistryProblem? = null) =
        PluginCatalog.Snapshot(manifests.map { PluginCatalog.Entry(it, null) }, 1L, problem, skipped)

    /** A file in the plugin's own folder. */
    private fun leave(id: String, name: String) = File(dir, "$id/$name").run { parentFile!!.mkdirs(); writeText("{}") }

    private val keyAuth = """{"type": "key", "label": "API key", "header": "X-Api-Key"}"""

    @Test fun eachPluginHasItsOwnStateKeyAndFolderAndRemovalWipesThem() {
        val a = WebManifests.of(id = "org.example.a", auth = keyAuth)
        val b = WebManifests.of(id = "org.example.b")
        store.install(candidate(a), setOf(Capability.PLAYLISTS, Capability.SEARCH), key = "key-a")
        store.install(candidate(b), setOf(Capability.PLAYLISTS))
        leave("org.example.a", "cache.json")
        leave("org.example.b", "cache.json")
        assertEquals(setOf("plugin:org.example.a"), vault.ids())
        assertEquals(42L, store.get("org.example.a")!!.installedAt)
        // A new store over the same folder reads the same.
        val again = PluginStore(dir, vault)
        assertEquals(listOf("org.example.a", "org.example.b"), again.all().map { it.id })
        assertEquals(setOf("playlists", "search"), again.get("org.example.a")!!.granted)
        store.remove("org.example.a")
        assertNull(store.get("org.example.a"))
        assertTrue(vault.ids().isEmpty())
        assertFalse(File(dir, "org.example.a").exists())
        assertTrue("the other plugin keeps its own", File(dir, "org.example.b/cache.json").isFile)
        assertFalse("no key in the plugins file", File(dir, "installed.json").readText().contains("key-a"))
    }

    @Test fun aNewInstallStartsClean() {
        val a = WebManifests.of(id = "org.example.a", auth = keyAuth)
        store.install(candidate(a), setOf(Capability.PLAYLISTS), key = "old")
        leave(a.id, "left.json")
        store.install(candidate(a), setOf(Capability.SEARCH), key = "new")
        assertEquals("new", vault.get("plugin:${a.id}")!!.accessToken)
        assertFalse(File(dir, "${a.id}/left.json").exists())
        assertEquals(setOf("search"), store.get(a.id)!!.granted)
        assertEquals(1, store.all().size)
    }

    @Test fun whatTheUserAllowsNeverWidens() {
        val m = WebManifests.of(capabilities = """"playlists": true, "search": true""")
        assertRefused { store.install(candidate(m), setOf(Capability.WRITE)) }
        assertRefused { store.install(candidate(m), emptySet()) }
        assertRefused { store.install(candidate(m, base = null), setOf(Capability.PLAYLISTS)) }
        assertRefused { store.install(candidate(WebManifests.of(auth = keyAuth)), setOf(Capability.PLAYLISTS)) }
        assertRefused { store.install(candidate(WebManifests.of(auth = keyAuth)), setOf(Capability.PLAYLISTS), key = "two\nlines") }
        store.install(candidate(m), setOf(Capability.PLAYLISTS))
        store.setGranted(m.id, setOf(Capability.SEARCH, Capability.WRITE, Capability.LINKS))
        assertEquals(setOf("search"), store.get(m.id)!!.granted)
        assertTrue(store.get(m.id)!!.allows(Capability.SEARCH))
        assertFalse(store.get(m.id)!!.allows(Capability.PLAYLISTS))
        assertTrue(PluginStore.validKey(" abc-DEF_123 "))
        assertFalse(PluginStore.validKey(""))
        assertFalse(PluginStore.validKey("caffè"))
    }

    @Test fun theListsUpdatesAreAppliedOnlyWhenTheyChangeNothingAgreed() {
        val v1 = WebManifests.of(capabilities = """"playlists": true, "search": true""")
        store.install(candidate(v1), setOf(Capability.PLAYLISTS))
        // Same address, a new capability: applied, the new capability not allowed.
        val v2 = WebManifests.of(version = "1.1.0", capabilities = """"playlists": true, "search": true, "links": true""")
        assertEquals(setOf(v1.id), store.reconcile(snapshot(v2)))
        assertEquals("1.1.0", store.get(v1.id)!!.parsed!!.version.toString())
        assertEquals(setOf("playlists"), store.get(v1.id)!!.granted)
        assertTrue("nothing new: nothing changes", store.reconcile(snapshot(v2)).isEmpty())
        // A capability taken away is no longer allowed.
        val v3 = WebManifests.of(version = "1.2.0", capabilities = """"search": true""")
        store.reconcile(snapshot(v3))
        assertTrue(store.get(v1.id)!!.granted.isEmpty())
        // A new address waits for the user, the old one keeps working.
        store.setGranted(v1.id, setOf(Capability.SEARCH))
        val moved = WebManifests.of(version = "2.0.0", capabilities = """"search": true""", web = """{"base": "https://new.example.org/v1"}""")
        store.reconcile(snapshot(moved))
        assertEquals("https://music.example.org/v1", store.get(v1.id)!!.base)
        assertNotNull(store.get(v1.id)!!.pending)
        store.approve(v1.id)
        assertEquals("https://new.example.org/v1", store.get(v1.id)!!.base)
        assertNull(store.get(v1.id)!!.pending)
        assertEquals(setOf("search"), store.get(v1.id)!!.granted)
        // No longer official, or a key now needed: the user decides.
        val unofficial = WebManifests.of(version = "2.1.0", capabilities = """"search": true""", web = """{"base": "https://new.example.org/v1"}""", official = false)
        store.reconcile(snapshot(unofficial))
        assertNotNull(store.get(v1.id)!!.pending)
        assertTrue(store.get(v1.id)!!.parsed!!.official)
    }

    @Test fun anUpdateThatReadsMoreLinksWaitsForTheUser() {
        val v1 = WebManifests.of()
        store.install(candidate(v1), setOf(Capability.LINKS))
        val wider = WebManifests.of(version = "1.1.0", patterns = """["https://music.example.org/p/*", "https://music.example.org/user/*"]""")
        store.reconcile(snapshot(wider))
        assertEquals("1.0.0", store.get(v1.id)!!.parsed!!.version.toString())
        assertNotNull(store.get(v1.id)!!.pending)
        // Links not allowed: nothing would be sent, nothing to ask.
        store.setGranted(v1.id, setOf(Capability.PLAYLISTS))
        store.reconcile(snapshot(wider))
        assertEquals("1.1.0", store.get(v1.id)!!.parsed!!.version.toString())
        assertNull(store.get(v1.id)!!.pending)
    }

    @Test fun whatThisVersionCannotReadIsNeverLost() {
        val m = WebManifests.of()
        store.install(candidate(m), setOf(Capability.PLAYLISTS))
        val f = File(dir, "installed.json")
        val newer = """{"id":"org.example.newer","manifest":"{\"manifest\": 2}","base":"https://newer.example.org","listed":true,"granted":["later"]}"""
        f.writeText(f.readText().replace("\"plugins\":[", "\"plugins\":[$newer,"))
        assertEquals(listOf(m.id), store.all().map { it.id })
        store.setEnabled(m.id, false)
        assertTrue("a newer version's entry survives a save", f.readText().contains(newer))
        assertEquals(listOf(m.id), store.all().map { it.id })
        // A file that is no list at all is kept beside the new one.
        f.writeText("{cut")
        store.install(candidate(m), setOf(Capability.PLAYLISTS))
        assertEquals("{cut", File(dir, "installed.json.damaged").readText())
        assertEquals(1, store.all().size)
    }

    @Test fun aPluginTakenOutOfTheListStops() {
        val m = WebManifests.of()
        store.install(candidate(m), setOf(Capability.PLAYLISTS))
        val unlisted = WebManifests.of(id = "org.example.byaddress")
        store.install(candidate(unlisted, listed = false), setOf(Capability.PLAYLISTS))
        // No good copy of the list: nothing happens.
        assertTrue(store.reconcile(PluginCatalog.Snapshot(emptyList(), null, RegistryProblem.OFFLINE)).isEmpty())
        assertTrue(store.reconcile(PluginCatalog.Snapshot(emptyList(), null, RegistryProblem.NOT_CONFIGURED)).isEmpty())
        // Skipped because this Trackhop cannot read its new manifest: kept as it is.
        assertTrue(store.reconcile(snapshot(skipped = listOf("${m.id}: needs a newer Trackhop"))).isEmpty())
        assertEquals(setOf(m.id), store.reconcile(snapshot()))
        assertTrue(store.get(m.id)!!.delisted)
        assertFalse(store.get(m.id)!!.allows(Capability.PLAYLISTS))
        assertFalse("added by address: the list does not decide", store.get(unlisted.id)!!.delisted)
        store.reconcile(snapshot(m))
        assertTrue(store.get(m.id)!!.allows(Capability.PLAYLISTS))
    }

    @Test fun selfHostedKeepsTheUsersAddress() {
        val v1 = WebManifests.of(web = """{"selfHosted": true, "path": "/api/plugin"}""")
        store.install(candidate(v1, base = "http://192.168.1.5:8080/api/plugin"), setOf(Capability.PLAYLISTS))
        val v2 = WebManifests.of(version = "1.1.0", web = """{"selfHosted": true, "path": "/api/plugin"}""")
        store.reconcile(snapshot(v2))
        assertEquals("http://192.168.1.5:8080/api/plugin", store.get(v1.id)!!.base)
        val v3 = WebManifests.of(version = "2.0.0", web = """{"selfHosted": true, "path": "/api/v2/plugin"}""")
        store.reconcile(snapshot(v3))
        store.approve(v1.id)
        assertEquals("http://192.168.1.5:8080/api/v2/plugin", store.get(v1.id)!!.base)
    }

    @Test fun aHandEditedFileCannotWidenAnything() {
        val m = WebManifests.of()
        store.install(candidate(m), setOf(Capability.PLAYLISTS))
        val f = File(dir, "installed.json")
        // An entry whose id does not match its manifest, and one with a path in its id, are dropped.
        f.writeText(f.readText().replace("\"id\":\"org.example.music\"", "\"id\":\"../../etc\""))
        assertTrue(store.all().isEmpty())
        f.writeText("not json")
        assertTrue(store.all().isEmpty())
    }

    private fun assertRefused(block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            return
        } catch (e: NullPointerException) {
            return
        }
        throw AssertionError("expected a refusal")
    }
}
