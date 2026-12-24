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
        val sources = PluginSources(store, WebPlugins(store, policy, PluginNet.forTests()), policy, { admin }) { asked++ }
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
        assertTrue(after.enabled && !after.unconfirmed && !after.delisted)
        assertEquals("k3y-listed", new.store.key(listed.id))
        assertEquals(setOf("playlists"), after.granted)
        // Added by its address, or on a server of the user's: off, until they turn it on.
        for (id in listOf(byAddress.id, home.id)) assertFalse(id, new.store.get(id)!!.enabled)
        assertEquals("http://192.168.1.5:9000", new.store.get(home.id)!!.base)
        assertEquals("k3y-home", new.store.key(home.id))
        assertEquals(listOf("plugin.org.example.listed"), new.sources.offered().map { it.id })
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
