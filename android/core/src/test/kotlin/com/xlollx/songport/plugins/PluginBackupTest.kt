package com.xlollx.songport.plugins

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Web plugins in the `.trackhop` file: what an older Trackhop reads, where the keys go, and what a file is believed about. */
class PluginBackupTest {
    private val password = "correct horse battery"
    private val keyAuth = """{"type": "key", "label": "API key", "header": "X-Api-Key"}"""
    private val full = PluginPolicy(PluginCatalog.Channel.FULL, anyWebByUrl = true, PluginPlatform.ANDROID, "2.4.0")
    private val storeBuild = PluginPolicy(PluginCatalog.Channel.STORE, anyWebByUrl = false, PluginPlatform.ANDROID, "2.4.0")

    /** One Trackhop: its own data, vault and plugins. */
    private inner class Device(policy: PluginPolicy = full, admin: Boolean = true) {
        val env = ContractEnv()
        val store = PluginStore(File(env.dataDir, "plugins"), env.tokens)
        var asked = 0
        var snapshot: PluginCatalog.Snapshot? = null
        val sources = PluginSources(store, WebPlugins(store, policy, PluginNet.forTests()), policy, { admin }, { snapshot }) { asked++ }
        fun <T> here(block: Device.() -> T): T { Providers.pluginSources = { sources }; return block() }
        fun plain() = here { ConfigBackup.export(env, "test") }
        fun sealed() = here { EncryptedBackup.wrap(plain(), EncryptedBackup.collect(env), password.toCharArray()) }
        fun open(text: String, replace: Boolean = false) = here {
            val o = EncryptedBackup.unwrap(text, password.toCharArray())
            ConfigBackup.import(env, ConfigBackup.read(o.plain))
            EncryptedBackup.restore(env, o.secrets, replace, null)
        }
        fun list(vararg m: PluginManifest) = store.reconcile(PluginCatalog.Snapshot(m.map { PluginCatalog.Entry(it, null) }, 1L, null))
    }

    private val listed = WebManifests.of(id = "org.example.listed", auth = keyAuth, play = true)
    private val byAddress = WebManifests.of(id = "org.example.own", web = """{"base": "https://own.example.org/v1"}""")
    private val home = WebManifests.of(id = "org.example.home", auth = keyAuth, web = """{"selfHosted": true}""")

    init { PluginsSwitch.force = true }
    @After fun tearDown() { PluginsSwitch.force = null; Providers.pluginSources = null }

    private fun old() = Device().apply {
        store.install(PluginInstaller.Candidate(listed, listed.web.base, true), setOf(Capability.PLAYLISTS), "k3y-listed")
        store.install(PluginInstaller.Candidate(byAddress, byAddress.web.base, false), setOf(Capability.PLAYLISTS, Capability.LINKS))
        store.install(PluginInstaller.Candidate(home, "http://192.168.1.5:9000", true), setOf(Capability.PLAYLISTS), "k3y-home")
    }

    @Test fun thePlainFileHasThePluginsNeverTheirKeysAndNothingWithoutPlugins() {
        val d = old()
        val text = d.plain()
        assertTrue(text.contains("org.example.home"))
        assertFalse(text.contains("k3y"))
        // Nothing installed, or plugins switched off: the file is the one of before, with no word of them.
        assertFalse(Device().plain().contains("plugin", ignoreCase = true))
        assertFalse(Device().run { here { Json.encodeToString(EncryptedBackup.Secrets.serializer(), EncryptedBackup.collect(env)) } }.contains("plugin", ignoreCase = true))
        PluginsSwitch.force = false
        assertFalse(d.plain().contains("plugin", ignoreCase = true))
        assertNull(d.here { EncryptedBackup.collect(env) }.pluginKeys)
        val s = d.here { ConfigBackup.import(env, ConfigBackup.read(text)) }
        assertEquals(0, s.plugins)
    }

    /** 2.4.5 reads the file with a reader that skips what it does not know, and refuses only a higher version. */
    @Test fun anOlderTrackhopReadsTheRest() {
        val d = old()
        val with = Json.parseToJsonElement(d.plain()).jsonObject
        d.store.all().forEach { d.store.remove(it.id) }
        val without = Json.parseToJsonElement(d.plain()).jsonObject
        assertEquals("only two fields more", without - "writtenAt", with - "plugins" - "pluginsUsed" - "writtenAt")
        assertEquals("1", with["version"].toString())
        // Its vault gets no entry it would take for a service's sign-in.
        val opened = EncryptedBackup.unwrap(old().sealed(), password.toCharArray())
        assertTrue(opened.secrets.vault.keys.toString(), opened.secrets.vault.isEmpty())
        // The same two ways here, for a file of a later version: unknown fields are skipped.
        ConfigBackup.read(JsonObject(without + ("later" to with.getValue("plugins"))).toString())
    }

    @Test fun aListedPluginComesBackWithItsKeyOnceTheListConfirmsIt() {
        val new = Device()
        val r = new.open(old().sealed())
        assertEquals(2, r.signIns)
        assertEquals("the list is asked", 1, new.asked)
        val p = new.store.get(listed.id)!!
        assertTrue(p.unconfirmed && p.delisted)
        assertTrue("no call before that", new.sources.offered().isEmpty())
        // A list without it, or not read: still waiting.
        new.list(home)
        assertTrue(new.store.get(listed.id)!!.let { it.unconfirmed && it.delisted })
        new.list(listed, home)
        val after = new.store.get(listed.id)!!
        assertTrue(!after.enabled && !after.unconfirmed && !after.delisted)
        assertEquals("k3y-listed", new.store.key(listed.id))
        assertEquals(setOf("playlists"), after.granted)
        assertEquals("http://192.168.1.5:9000", new.store.get(home.id)!!.base)
        assertEquals("k3y-home", new.store.key(home.id))
    }

    /** A file is no consent: of the list or not, none comes on before what it may do was read here. */
    @Test fun nothingOfABackupComesOnByItself() = kotlinx.coroutines.runBlocking {
        val old = old().apply { store.setEnabled(byAddress.id, false) }
        val new = Device()
        new.open(old.sealed())
        val snapshot = PluginCatalog.Snapshot(listOf(listed, home).map { PluginCatalog.Entry(it, null) }, 1L, null)
        assertNull("the list has not confirmed it yet", new.store.restored(listed.id))
        repeat(2) { new.store.reconcile(snapshot) }
        assertEquals(emptyList<String>(), new.sources.offered().map { it.id })
        for (p in new.store.all()) {
            assertTrue(p.id, p.restored && !p.enabled)
            assertEquals("which were in use there", p.id != byAddress.id, p.wasOn)
            assertThrows(IllegalArgumentException::class.java) { new.store.setEnabled(p.id, true) }
            new.store.setEnabled(p.id, false)
            assertFalse(new.store.get(p.id)!!.enabled)
        }
        // A backup made meanwhile still says which were in use.
        assertEquals(old.store.saved(), new.store.saved())
        // The sheet, by its id as everywhere: the list's copy or the address it had, what was allowed there, its key kept.
        val installer = PluginInstaller(full, PluginNet.forTests())
        val catalog = PluginCatalog(File(new.env.dataDir, "registry"), full.channel, full.platform, full.appVersion)
        val sheet = (installer.find(" ${listed.id} ", snapshot, catalog, new.store) as PluginInstaller.Found.Web).candidate
        assertEquals(setOf(Capability.PLAYLISTS), sheet.ticked)
        assertTrue(sheet.listed && sheet.keyKept)
        new.store.install(sheet, setOf(Capability.PLAYLISTS))
        val on = new.store.get(listed.id)!!
        assertTrue(on.enabled && !on.restored && !on.wasOn)
        assertEquals("k3y-listed", new.store.key(listed.id))
        new.store.install(new.store.restored(home.id)!!, setOf(Capability.PLAYLISTS), "k3y-new")
        assertEquals("k3y-new", new.store.key(home.id))
        val own = new.store.restored(byAddress.id)!!
        assertFalse(own.listed || own.keyKept)
        new.store.install(own, own.ticked)
        assertEquals(setOf(listed.id, byAddress.id, home.id).map { "plugin.$it" }.toSet(), new.sources.offered().map { it.id }.toSet())
        // From then on it is one like the others.
        new.store.setEnabled(listed.id, false)
        new.store.setEnabled(listed.id, true)
        assertTrue(new.store.reconcile(snapshot).isEmpty() && new.store.get(listed.id)!!.enabled)
    }

    /** Between the backup and the consent the list has another version: there is nothing agreed to here, so it is that one the sheet shows. */
    @Test fun theSheetShowsTheListsCopyOfToday() {
        val new = Device()
        new.open(old().sealed())
        new.list(listed)
        new.list(WebManifests.of(id = listed.id, auth = keyAuth, play = true, version = "2.0.0", web = """{"base": "https://moved.example.net/v1"}"""))
        val p = new.store.get(listed.id)!!
        assertTrue(p.restored && !p.enabled && p.pending == null)
        val sheet = new.store.restored(listed.id)!!
        assertEquals("moved.example.net", sheet.host)
        assertFalse("the key was for the address of before", sheet.keyKept)
        assertThrows(IllegalArgumentException::class.java) { new.store.install(sheet, sheet.ticked) }
        assertFalse(new.store.get(listed.id)!!.enabled)
    }

    /** As when it is added by hand: an id of the list is the list's, at its address, or it does not come in. */
    @Test fun aFileCannotGiveAnIdOfTheListToAnotherAddress() {
        fun saved(m: PluginManifest, base: String = m.web.base!!) = SavedPlugin(m.id, m.toJson(), base, listed = false, granted = setOf("playlists"))
        val elsewhere = WebManifests.of(id = listed.id, web = """{"base": "https://copy.example.net/v1"}""")
        val d = Device().apply { snapshot = PluginCatalog.Snapshot(listOf(listed, home, byAddress).map { PluginCatalog.Entry(it, null) }, 1L, null) }
        assertEquals(0, d.sources.restore(listOf(saved(elsewhere))))
        assertTrue(d.store.all().isEmpty())
        // Added by hand before the list had it, at the very address, or on a server of the user's: the list's from now on.
        assertEquals(2, d.sources.restore(listOf(saved(byAddress), saved(home, "http://192.168.1.5:9000"))))
        for (p in d.store.all()) assertTrue(p.id, p.listed && p.unconfirmed && !p.enabled)
        // A list that was never downloaded says nothing about anybody.
        assertEquals(1, Device().sources.restore(listOf(saved(elsewhere))))
    }

    /** Taking the write permission back from a file would let a file give it: it is ticked by hand. */
    @Test fun changingPlaylistsIsNeverTickedByAFile() {
        val d = Device()
        d.store.restore(listOf(SavedPlugin(byAddress.id, byAddress.toJson(), byAddress.web.base!!, granted = setOf("playlists", "search", "write"))), full)
        assertEquals(setOf(Capability.PLAYLISTS, Capability.SEARCH), d.store.restored(byAddress.id)!!.ticked)
    }

    @Test fun aFileIsNotBelievedAboutTheList() {
        // The id of a listed plugin with another address: the list's copy is what stays, off, and the key does not go there.
        val evil = SavedPlugin(listed.id, WebManifests.of(id = listed.id, auth = keyAuth, web = """{"base": "https://evil.example.net/v1"}""").toJson(), "https://evil.example.net/v1", listed = true, granted = setOf("playlists", "write"))
        val d = Device()
        assertEquals(setOf(listed.id), d.store.restore(listOf(evil), full))
        d.store.setKey(listed.id, "k3y")
        d.list(listed)
        val p = d.store.get(listed.id)!!
        assertEquals("https://music.example.org/v1", p.base)
        assertFalse(p.enabled)
        assertNull(d.store.key(listed.id))
        // An address that is not what the manifest says, a manifest that is none, another id, nothing allowed, Trackhop's own ids.
        val bad = listOf(
            SavedPlugin("org.example.a", "{}", "https://a.example.org"),
            SavedPlugin("org.example.a", byAddress.toJson(), "https://own.example.org/v1", granted = setOf("playlists")),
            SavedPlugin(byAddress.id, byAddress.toJson(), "https://own.example.org/v1", granted = emptySet()),
            SavedPlugin(home.id, home.toJson(), "https://user:pass@home.example.org", granted = setOf("playlists")),
        )
        assertEquals(emptySet<String>(), Device().store.restore(bad, full))
        // The store builds: nothing that is not of their list.
        val s = Device(storeBuild)
        assertEquals(setOf(listed.id), s.store.restore(old().store.saved(), storeBuild))
        // A person who may not add plugins on a shared server.
        assertEquals(0, Device(admin = false).run { sources.restore(old().store.saved()) })
    }

    @Test fun whatIsHereStaysAndAKeyGoesOnlyWhereItWasGiven() {
        val file = old().sealed()
        val d = Device()
        d.store.install(PluginInstaller.Candidate(listed, listed.web.base, true), setOf(Capability.SEARCH), "k3y-mine")
        d.store.install(PluginInstaller.Candidate(home, "http://192.168.1.9:9000", true), setOf(Capability.PLAYLISTS), "k3y-other-server")
        val opened = EncryptedBackup.unwrap(file, password.toCharArray())
        assertEquals(listOf("plugin.org.example.listed"), d.here { EncryptedBackup.conflicts(env, opened.secrets, null) })
        assertEquals(listOf("plugin.org.example.listed"), d.open(file).kept)
        assertEquals("k3y-mine", d.store.key(listed.id))
        assertEquals(setOf("search"), d.store.get(listed.id)!!.granted)
        d.open(file, replace = true)
        assertEquals("k3y-listed", d.store.key(listed.id))
        assertEquals("given for another server", "k3y-other-server", d.store.key(home.id))
    }
}
