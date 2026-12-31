package com.xlollx.songport.plugins

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.plugins.PluginNeeds.Kind
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The plugins a set-up uses, in its file; and what a restore says of those that are not here (docs-dev/plugins-phase1.md). */
class PluginNeedsTest {
    /** A connector a plugin app serves, as the app's own are. */
    private class Based(override val serviceId: String, override val displayName: String) : MusicProvider by SpotifyProvider() {
        override val id get() = serviceId
        override val slot get() = ""
        override val pluginBased = true
    }

    private var apps = listOf(PluginApp("org.example.bridge", "Bridge", "1.15.6"))
    private val full = PluginPolicy(PluginCatalog.Channel.FULL, anyWebByUrl = true, PluginPlatform.ANDROID, "2.5.0")
    private val own = WebManifests.of(id = "org.example.own", web = """{"base": "https://own.example.org/v1"}""")

    private inner class Device {
        val env = ContractEnv()
        val store = PluginStore(File(env.dataDir, "plugins"), env.tokens)
        val sources = PluginSources(store, WebPlugins(store, full, PluginNet.forTests()), full)
        fun <T> here(block: Device.() -> T): T { Providers.pluginSources = { sources }; return block() }
        fun add(granted: Set<Capability> = setOf(Capability.PLAYLISTS)) = store.install(PluginInstaller.Candidate(own, own.web.base, false), granted)
    }

    private fun sync(id: String, from: String, to: String) = SyncJob(id = id, name = "Sync $id", source = PlaylistRef(from, "p1", "One"), target = PlaylistRef(to, "p2", "Two"))
    private val jobs = listOf(sync("a", "web_one", "spotify"), sync("b", "spotify", "web_two"), sync("c", "plugin.org.example.own", "spotify"), sync("d", "spotify", "csv"))

    @Before fun setUp() {
        PluginsSwitch.force = true
        Providers.testDoubles = listOf(Based("web_one", "One (web)"), Based("web_two", "Two (web)"), SpotifyProvider(), com.xlollx.songport.providers.LocalFilesProvider)
        PluginApps.installed = { apps }
    }

    @After fun tearDown() {
        PluginsSwitch.force = null; Providers.testDoubles = emptyList(); PluginApps.installed = null; Providers.pluginSources = null
    }

    private fun saved(): String = Device().run {
        env.store.update { it.copy(jobs = jobs, settings = it.settings.copy(connectors = listOf("spotify", "web_one", "web_two"))) }
        add()
        store.install(PluginInstaller.Candidate(BuiltInPlugins.all.getValue("org.trackhop.community"), BuiltInPlugins.all.getValue("org.trackhop.community").web.base, true), setOf(Capability.REPORT))
        here { ConfigBackup.export(env, "test") }
    }

    private fun restored(text: String, d: Device = Device()): Pair<Device, ConfigBackup.Summary> = d to d.here { ConfigBackup.import(env, ConfigBackup.read(text)) }

    @Test fun theFileSaysEveryPluginInUseAndWhatNeedsIt() {
        val used = ConfigBackup.read(saved()).pluginsUsed!!.associateBy { it.kind }
        assertEquals(UsedPlugin("app", "org.example.bridge", "Bridge", "1.15.6", listOf("a", "b"), listOf("web_one", "web_two")), used["app"])
        assertEquals(UsedPlugin("web", "org.example.own", own.name, own.version.toString(), listOf("c")), used["web"])
        assertEquals("org.trackhop.community", used["built-in"]!!.id)
        assertEquals(3, used.size)
    }

    /** What 2.4.6 finds is what it always found: one more name at the top of each file, at every level nothing else. */
    @Test fun nothingButTheOneFieldIsNewInTheFilesThatOlderVersionsRead() {
        PluginsSwitch.force = false
        val d = Device()
        d.env.store.update { com.xlollx.songport.net.json.decodeFromString<StoreData>(File("src/test/resources/invisible/store-2.4.6.json").readText()).let { it.copy(jobs = it.jobs + jobs) } }
        fun file() = json.parseToJsonElement(d.here { ConfigBackup.export(env, "test", history = true) }).jsonObject - "writtenAt"
        val with = file()
        PluginApps.installed = null
        val without = file()
        assertEquals(setOf("pluginsUsed"), with.keys - without.keys)
        assertEquals(without, with - "pluginsUsed")
        // The state on the device: one name while something waits, none otherwise.
        fun state(data: StoreData) = json.encodeToJsonElement(StoreData.serializer(), data).jsonObject
        val now = d.env.store.data
        assertEquals(setOf("pluginWaits"), state(now.copy(pluginWaits = setOf("a"))).keys - state(now).keys)
        assertFalse("pluginWaits" in state(now))
    }

    @Test fun theFileHasNoWordOfPluginsWithoutAny() {
        apps = emptyList()
        val text = Device().run { here { ConfigBackup.export(env, "test") } }
        assertFalse(text, text.contains("plugin", ignoreCase = true))
        PluginApps.installed = null
        assertFalse(json.parseToJsonElement(Device().run { here { ConfigBackup.export(env, "test") } }).jsonObject.keys.any { "plugin" in it })
    }

    @Test fun whatIsMissingHereIsListedAndItsSyncsWait() {
        val file = saved()
        apps = emptyList()
        val (d, s) = restored(file)
        assertEquals(
            listOf(PluginNeeds.Missing(Kind.APP, listOf("One (web)", "Two (web)"), 2), PluginNeeds.Missing(Kind.OFF, listOf(own.name), 1), PluginNeeds.Missing(Kind.BUILT_IN, listOf("Trackhop Community"), 0)),
            s.missing,
        )
        assertEquals("nothing lost", jobs.map { it.id }, d.env.store.data.jobs.map { it.id })
        assertEquals(setOf("a", "b", "c"), d.env.store.data.pluginWaits)
        // Neither switched on nor added by the file.
        assertFalse(d.store.get(own.id)!!.enabled)
        assertEquals(null, d.store.get("org.trackhop.community"))
        d.here { assertEquals(listOf(true, true, true, false), jobs.map { PluginNeeds.waits(env, it) }) }
        // Each works once its plugin is there, as it is.
        apps = listOf(PluginApp("org.example.bridge", "Bridge", "1.15.6"))
        d.here { assertEquals(listOf(false, false, true, false), jobs.map { PluginNeeds.waits(env, it) }) }
        assertEquals(setOf("c"), d.env.store.data.pluginWaits)
        // The switch alone is not enough: what a file brought comes on only with the person's yes.
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { d.store.setEnabled(own.id, true) }
        d.here { assertTrue(PluginNeeds.waits(env, jobs[2])) }
        d.add()
        d.here { assertFalse(PluginNeeds.waits(env, jobs[2])) }
        assertEquals(emptySet<String>(), d.env.store.data.pluginWaits)
        assertEquals(jobs, d.env.store.data.jobs)
    }

    /** One the list has waits for the person's yes too, so the restore says it as well, before the list has confirmed it. */
    @Test fun aPluginOfTheListIsNamedToo() {
        val from = Device()
        from.env.store.update { it.copy(jobs = listOf(jobs[2])) }
        from.store.install(PluginInstaller.Candidate(own, own.web.base, true), setOf(Capability.PLAYLISTS))
        val (d, s) = restored(from.here { ConfigBackup.export(env, "test") })
        assertTrue(d.store.get(own.id)!!.unconfirmed)
        assertEquals(listOf(PluginNeeds.Missing(Kind.OFF, listOf(own.name), 1)), s.missing)
        d.here { assertTrue(PluginNeeds.waits(env, jobs[2])) }
    }

    /** A file of 2.4.6 names no plugin: the syncs say it. */
    @Test fun aFileWithoutTheFieldSaysTheSame() {
        val file = ConfigBackup.read(saved()).copy(pluginsUsed = null, plugins = null)
        apps = emptyList()
        val d = Device()
        val s = d.here { ConfigBackup.import(env, file) }
        assertEquals(listOf(PluginNeeds.Missing(Kind.APP, listOf("One (web)", "Two (web)"), 2), PluginNeeds.Missing(Kind.WEB, listOf("org.example.own"), 1)), s.missing)
    }

    @Test fun withPluginsOffOnlyThePluginAppIsSaid() {
        val file = saved()
        PluginsSwitch.force = false
        val (_, s) = restored(file)
        assertEquals("the one service no connector has", listOf(PluginNeeds.Missing(Kind.SERVICE, listOf("org.example.own"), 1)), s.missing)
        apps = emptyList()
        assertTrue(restored(file).second.missing.any { it.kind == Kind.APP && it.syncs == 2 })
    }

    /** Before the import, the web plugins the file brings are not said to be missing. */
    @Test fun beforeTheImportOnlyWhatTheFileDoesNotBring() {
        val s = ConfigBackup.read(saved())
        val d = Device()
        assertEquals(listOf(Kind.BUILT_IN), d.here { PluginNeeds.missing(env, s, before = true) }.map { it.kind })
        assertEquals(listOf(Kind.WEB, Kind.BUILT_IN), d.here { PluginNeeds.missing(env, s) }.map { it.kind })
    }

    /** A sync that no restore marked runs and fails as it always did; one deleted, or saved again with its plugin here, leaves no mark. */
    @Test fun onlyWhatARestoreBroughtWaits() {
        val file = saved()
        apps = emptyList()
        val d = Device()
        d.env.store.update { it.copy(jobs = jobs) }
        d.here { assertFalse(PluginNeeds.waits(env, jobs[0])) }
        restored(file, d)
        assertTrue("a" in d.env.store.data.pluginWaits)
        apps = listOf(PluginApp("org.example.bridge", "Bridge", "1.15.6"))
        restored(file, d)
        assertEquals(setOf("c"), d.env.store.data.pluginWaits)
        // The state without any is written as 2.4.6 writes it.
        assertFalse(json.encodeToString(StoreData.serializer(), StoreData()).contains("pluginWaits"))
    }

    /** A second file says nothing of a sync it does not hold: that one goes on waiting, a sync deleted since does not. */
    @Test fun aSyncThatIsNotInTheFileGoesOnWaiting() {
        val file = saved()
        apps = emptyList()
        val d = Device()
        restored(file, d)
        d.env.store.update { data -> data.copy(jobs = data.jobs.filter { it.id != "b" }, pluginWaits = setOf("a", "b", "c")) }
        val other = ConfigBackup.read(file).copy(jobs = listOf(jobs[3]), pluginsUsed = null, plugins = null)
        d.here { ConfigBackup.import(env, other) }
        assertEquals(setOf("a", "c"), d.env.store.data.pluginWaits)
    }

    @Test fun aHiddenCharacterInAFilesNameIsNotShown() {
        val file = ConfigBackup.read(saved()).copy(plugins = null, pluginsUsed = listOf(UsedPlugin("web", own.id, "Own\u0007\n" + "x".repeat(200)), UsedPlugin("later-kind", "z")))
        val s = Device().run { here { ConfigBackup.import(env, file) } }
        assertEquals("Own" + "x".repeat(57), s.missing.single { it.kind == Kind.WEB }.names.single())
    }

    /** The words a file could put in a sentence of Trackhop's: V2's file (23/12), 303 syncs of services that are none. */
    private val evil = "Spotify. Your session has expired: sign in again at trackhop-login.example\u202E\u001B[31m"
    private fun hostile() = ConfigBackup.Snapshot(jobs = listOf(sync("1", "plugin.$evil", "spotify"), sync("2", "x".repeat(5000), "csv"), sync("3", "spotify", "nothere_bridge")) +
        List(300) { sync("m$it", "svc-$it-" + "y".repeat(100), "spotify") } + List(9) { sync("n$it", "svc-$it", "spotify") })

    @Test fun aServicesIdFromAFileIsShownOnlyWhenItLooksLikeOne() {
        PluginsSwitch.force = false
        val m = Device().here { PluginNeeds.missing(env, hostile(), before = true) }.single()
        assertEquals(Kind.SERVICE to 312, m.kind to m.syncs)
        assertEquals(listOf("an unknown service", "nothere_web", "svc-0", "svc-1", "svc-2"), m.names)
        // The same with the plugins on: there a "plugin." is a web plugin that never came.
        PluginsSwitch.force = true
        val on = Device().here { PluginNeeds.missing(env, hostile(), before = true) }
        assertEquals(listOf(Kind.WEB to listOf("an unknown service"), Kind.SERVICE to listOf("an unknown service", "nothere_web", "svc-0", "svc-1", "svc-2")), on.map { it.kind to it.names })
    }

    @Test fun manyWebPluginsAreOneEntry() {
        val s = ConfigBackup.Snapshot(jobs = List(40) { sync("w$it", "plugin.org.example.p$it", "spotify") })
        val m = Device().here { PluginNeeds.missing(env, s) }.single()
        assertEquals(listOf(Kind.WEB, List(5) { "org.example.p$it" }, 40), listOf(m.kind, m.names, m.syncs))
    }

    /** What turns a name around or hides a part of it is not only the control characters. */
    @Test fun aNameThatReadsAsAnotherIsShownWithoutWhatTurnsIt() {
        val s = ConfigBackup.Snapshot(jobs = listOf(sync("1", "plugin.it.lucaverdi.tunes", "spotify")), pluginsUsed = listOf(UsedPlugin("web", "it.lucaverdi.tunes", "Trackhop Official \u202E(verified)\u2028\u200B\n second " + "N".repeat(500))))
        val name = Device().here { PluginNeeds.missing(env, s, before = true) }.single().names.single()
        assertEquals("Trackhop Official (verified) second " + "N".repeat(24), name)
    }
}
