package com.xlollx.songport.plugins

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.xlollx.songport.community.Community
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PluginRelay
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.WebAccounts
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.sync.Timing
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneOffset

/**
 * The move to plugins must not be noticed by anybody who has Trackhop today, above all with Trackhop
 * Bridge installed. This starts from a `store.json` written by the released 2.4.6 itself (a sync on
 * every service the Bridge serves, second and third accounts, a paused and a two-way sync, saved
 * matches) and a Bridge app next to it, then starts this version: the same connectors, accounts,
 * sign-ins and schedules must come out, and the Bridge must be asked only what 2.4.6 asks it. The same from 2.4.5.
 *
 * The Bridge is a fake with its real wire (the action, the meta-data, `ContentResolver.call`), in
 * three ages: [Age.OLD] from before slots, [Age.CURRENT], and [Age.NEWER], which also answers
 * `describe` and sends keys this version does not know. The GitHub and F-Droid builds carry the
 * connectors inside and never ask it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class InvisibleUpdateTest {
    enum class Age(val version: Int, val prefixes: Set<String>, val slots: Boolean) {
        OLD(34, setOf("", "amazon", "spotify", "apple", "deezer", "soundcloud", "liveone"), slots = false),
        CURRENT(71, setOf("", "amazon", "spotify", "apple", "deezer", "soundcloud", "liveone", "anghami", "qobuz", "gaana", "audiomack"), slots = true),
        NEWER(120, setOf("", "amazon", "spotify", "apple", "deezer", "soundcloud", "liveone", "anghami", "qobuz", "gaana", "audiomack", "later"), slots = true),
    }

    /** What the Bridge app's provider does with a call: answers by method, one account per slot. */
    class FakeBridge : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            val slot = extras?.getString("slot").orEmpty()
            calls += if (slot.isEmpty()) method else "$method@$slot"
            val a = age
            if (method == "net.status") return status(a) { putBoolean("ok", true) }
            if (method == "describe" && a == Age.NEWER) return Bundle().apply { putString("json", """{"api": 9, "plugin": {"id": "org.example.other"}, "services": []}""") }
            val prefix = method.substringBefore('.', "")
            if (prefix !in a.prefixes) return Bundle().apply { putString("error", "unknown method $method") }
            return when (method.substringAfter('.')) {
                // From before slots, every account was the first one: an extra account asked of it would answer the wrong one.
                "status" -> status(a) { putBoolean("connected", true); putString("account", "$prefix/" + if (a.slots) slot else "") }
                "tracks" -> Bundle().apply { putString("json", """[{"id":"101","title":"Song","artists":["Band"],"album":"Album","durationMs":200000}]"""); putInt("total", 1) }
                else -> Bundle().apply { putString("error", "unknown method $method") }
            }
        }

        private fun status(a: Age, more: Bundle.() -> Unit) = Bundle().apply {
            putInt("version", a.version)
            if (a.slots) putBoolean("slots", true)
            if (a == Age.NEWER) { putString("api", "9"); putStringArray("permissions", arrayOf("everything")) }
            more()
        }

        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

        companion object {
            @Volatile var age = Age.CURRENT
            val calls: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
        }
    }

    private val ctx: Application get() = RuntimeEnvironment.getApplication()
    private val env get() = AndroidEnv.of(ctx)
    private var saved = released("2.4.6")
    private fun released(version: String) = File("../core/src/test/resources/invisible/store-$version.json").readText()

    @Before fun setUp() {
        forgetProcess()
        FakeBridge.calls.clear()
        WebAccounts.profilesSupported = { true }
        // The app and the plugin signed with the same key, as an official pair is trusted (PluginSigning).
        shadowOf(ctx.packageManager).getInternalMutablePackageInfo(ctx.packageName).signingInfo = signedBy(OURS)
        File(ctx.filesDir, "store.json").writeText(saved)
    }

    @After fun tearDown() {
        forgetProcess()
        Providers.configure(emptyMap(), emptyMap(), emptyList())
    }

    /** What a new process starts without: the singletons and what the Bridge answered. */
    private fun forgetProcess() {
        fun clear(owner: Class<*>, field: String, value: Any? = null) =
            owner.getDeclaredField(field).apply { isAccessible = true }.set(null, value)
        clear(AndroidEnv::class.java, "instance")
        clear(com.xlollx.songport.data.Store::class.java, "instance")
        clear(BridgePlugin::class.java, "cache")
        clear(BridgePlugin::class.java, "pluginSlots")
        clear(BridgePlugin::class.java, "pluginVersion", 0)
        clear(PluginRelay::class.java, "checked")
        BridgePlugin.forgetUnknownMethods()
        WebAccounts.forget()
    }

    private fun signedBy(cert: ByteArray): SigningInfo = org.robolectric.shadow.api.Shadow.newInstanceOf(SigningInfo::class.java)
        .also { shadowOf(it).setSignatures(arrayOf(Signature(cert))) }

    private fun install(age: Age, pkg: String = BRIDGE, cert: ByteArray = OURS, authority: String = "$pkg.provider") {
        FakeBridge.age = age
        val screen = ActivityInfo().apply {
            packageName = pkg; name = "$pkg.MainActivity"; exported = true
            metaData = Bundle().apply { putString("com.xlollx.songport.connector.authority", authority) }
        }
        val pm = shadowOf(ctx.packageManager)
        pm.installPackage(PackageInfo().apply {
            packageName = pkg; versionName = "1.x"; signingInfo = signedBy(cert)
            applicationInfo = ApplicationInfo().apply { packageName = pkg; name = pkg; flags = ApplicationInfo.FLAG_INSTALLED }
        })
        pm.addOrUpdateActivity(screen)
        pm.addIntentFilterForActivity(ComponentName(pkg, screen.name), IntentFilter(BridgePlugin.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        // The system knows whose the address is, as it does of a real app's.
        pm.addOrUpdateProvider(android.content.pm.ProviderInfo().apply { packageName = pkg; name = "$pkg.Provider"; this.authority = authority; exported = true })
        Robolectric.buildContentProvider(FakeBridge::class.java).create(authority)
    }

    /** The start of the app after the update, in SongportApp's order. */
    private fun start(): FileStore {
        installConnectors()
        AppPlugins.installSources(ctx)
        WebAccounts.app = ctx
        return com.xlollx.songport.data.Store.get(ctx)
    }

    private val bridged = setOf("ytm", "amazon", "spotify_bridge", "apple_bridge", "deezer_bridge", "anghami_web", "qobuz_web", "gaana_web", "audiomack_web", "soundcloud", "liveone_web")

    /** Each Bridge-backed connector of the saved state: "id: account", or "id: -" when not signed in. */
    private fun signIns(): Map<String, String> = Providers.connectors().filter { it.serviceId in bridged }
        .associate { p -> p.id to if (p.isConnected(env)) p.accountName(env).orEmpty() else "-" }

    private val everyAccount = mapOf(
        "ytm" to "/", "ytm@2" to "/2", "spotify_bridge" to "spotify/", "spotify_bridge@2" to "spotify/2", "spotify_bridge@3" to "spotify/3",
        "apple_bridge" to "apple/", "apple_bridge@2" to "apple/2", "deezer_bridge" to "deezer/", "deezer_bridge@2" to "deezer/2", "amazon" to "amazon/",
        "anghami_web" to "anghami/", "qobuz_web" to "qobuz/", "qobuz_web@2" to "qobuz/2", "gaana_web" to "gaana/", "audiomack_web" to "audiomack/",
        "soundcloud" to "soundcloud/", "liveone_web" to "liveone/",
    )

    /** A Bridge from before slots: its first accounts as ever, no extra account taken for another, and no service it does not have. */
    private val firstAccountsOnly = everyAccount.mapValues { (id, account) ->
        if ('@' in id || listOf("anghami", "qobuz", "gaana", "audiomack").any { id.startsWith(it) }) "-" else account
    }

    /** The saved state, whole: every sync with its schedule, every setting and saved match as the older version left them. */
    private fun assertNothingChanged(store: FileStore) {
        assertNull("the saved state was not readable", store.damagedCopy)
        assertNull(store.readLenientlyCopy)
        // 2.4.5 had no mark for the keys of further servers (sync/ServerKeys): the only thing a start adds.
        val before = json.decodeFromString<StoreData>(saved).copy(serverKeys = com.xlollx.songport.sync.ServerKeys.REVISION)
        assertEquals(before.settings.connectors, Providers.connectors().map { it.id })
        assertEquals(before.jobs, store.data.jobs)
        assertEquals(before.settings, store.data.settings)
        assertEquals(before.matchCache, store.data.matchCache)
        assertEquals(before, store.data)
        val now = 1_766_400_000_000L
        assertEquals(before.jobs.map { Timing.nextRun(it, now, ZoneOffset.UTC) }, store.data.jobs.map { Timing.nextRun(it, now, ZoneOffset.UTC) })
        assertEquals(listOf(true, true, true, true, true, true, false, true, false, true, true, true), store.data.jobs.map { Timing.scheduled(it) })
        // Every playlist a sync names has its connector.
        store.data.jobs.flatMap { listOf(it.source.provider, it.target.provider) }.forEach { assertEquals(it, Providers.byId(it)?.id) }
        // What a save writes is still what 2.4.6 reads: the same names, none of a plugin's.
        store.flush()
        assertEquals(before, json.decodeFromString<StoreData>(File(ctx.filesDir, "store.json").readText()))
    }

    private fun assertAskedOnlyWhatTodayAsks() {
        val known = setOf("net.status", "status") + Age.CURRENT.prefixes.filter { it.isNotEmpty() }.map { "$it.status" }
        assertEquals("asked of the Bridge", emptySet<String>(), FakeBridge.calls.map { it.substringBefore('@') }.toSet() - known)
    }

    private fun afterTheUpdateWith(age: Age, expected: Map<String, String>) {
        assumeFalse("built in: no Bridge is asked", BridgePlugin.builtIn)
        install(age)
        val store = start()
        assertEquals(expected, signIns())
        assertNothingChanged(store)
        assertAskedOnlyWhatTodayAsks()
        assertEquals(listOf(BRIDGE), BridgePlugin.installedPlugins(ctx).map { it.packageName })
    }

    @Test fun withTheCurrentBridgeEveryAccountIsStillSignedIn() = afterTheUpdateWith(Age.CURRENT, everyAccount)
    @Test fun withANewerBridgeEveryAccountIsStillSignedIn() = afterTheUpdateWith(Age.NEWER, everyAccount)
    @Test fun withAnOldBridgeItsAccountsAreStillSignedIn() = afterTheUpdateWith(Age.OLD, firstAccountsOnly)

    @Test fun whoComesFrom245FindsTheSame() {
        saved = released("2.4.5")
        File(ctx.filesDir, "store.json").writeText(saved)
        install(Age.CURRENT)
        val store = start()
        if (!BridgePlugin.builtIn) assertEquals(everyAccount, signIns())
        assertNothingChanged(store)
    }

    @Test fun aSyncStillReadsItsPlaylistThroughTheBridgeFromItsOwnAccount() = runBlocking {
        assumeFalse(BridgePlugin.builtIn)
        for (age in listOf(Age.CURRENT, Age.NEWER)) {
            forgetProcess()
            install(age)
            val job = start().data.jobs.first { it.id == "j-apple2" }
            FakeBridge.calls.clear()
            val songs = Providers.byId(job.target.provider)!!.tracks(env, job.target.playlistId!!)
            assertEquals(listOf("Song"), songs.map { it.title })
            assertEquals("the second account's own session", listOf("qobuz.tracks@2"), FakeBridge.calls.filter { it.contains("tracks") })
        }
    }

    @Test fun aBridgeInstalledAfterTheUpdateServesTheSyncsAtOnce() {
        assumeFalse(BridgePlugin.builtIn)
        val store = start()
        assertEquals("nothing signed in without it, and nothing lost", everyAccount.mapValues { "-" }, signIns())
        assertNothingChanged(store)
        install(Age.CURRENT)
        forgetProcess()
        val again = start()
        assertEquals(everyAccount, signIns())
        assertNothingChanged(again)
    }

    /** The plugin list never downloaded is every other test here; these are the other ways it can be. */
    @Test fun whateverThePluginListIsTheConnectorsAreTheSame() {
        val folders = listOf(File(ctx.filesDir, "plugin-registry/store"), File(ctx.filesDir, "plugin-registry/full"))
        val installed = File(ctx.filesDir, "plugins/installed.json").also { it.parentFile!!.mkdirs() }
        val broken = listOf("", "{", """{"index": 99}""", """{"index":1,"generated":"2026-12-01T10:00:00Z","plugins":[{"id":"ytm"}]}""")
        for (text in broken) {
            forgetProcess()
            folders.forEach { d -> d.mkdirs(); listOf("index.json", "index-play.json", "index.json.sig", "index-play.json.sig", "index.json.meta.json").forEach { File(d, it).writeText(text) } }
            installed.writeText(text)
            install(Age.CURRENT)
            val store = start()
            if (!BridgePlugin.builtIn) assertEquals(text, everyAccount, signIns())
            assertNothingChanged(store)
        }
    }

    /** All of the above as it will be with plugins on (2.6.0), nothing added yet: whichever the version before, whichever the Bridge. */
    @Test fun withPluginsOnNothingIsDifferent() = withPluginsOnAfter("2.4.6")
    @Test fun withPluginsOnNothingIsDifferentFor245() = withPluginsOnAfter("2.4.5")

    private fun withPluginsOnAfter(from: String) {
        val force = PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }
        try {
            force.set(null, true)
            assertTrue(PluginsSwitch.shown)
            for ((age, expected) in listOf(null to everyAccount.mapValues { "-" }, Age.OLD to firstAccountsOnly, Age.CURRENT to everyAccount, Age.NEWER to everyAccount)) {
                val which = "$from, Bridge $age"
                forgetProcess()
                FakeBridge.calls.clear()
                saved = released(from)
                File(ctx.filesDir, "store.json").writeText(saved)
                if (age != null) install(age)
                val store = start()
                if (!BridgePlugin.builtIn) assertEquals(which, expected, signIns())
                assertNothingChanged(store)
                assertAskedOnlyWhatTodayAsks()
                assertTrue("$which: no source from a plugin", Providers.pluginSourcesOffered().isEmpty())
                assertTrue("$which: no sync waits for a plugin", store.data.jobs.none { PluginNeeds.waits(env, it) })
                assertTrue("$which: nothing installed", AppPlugins.store(ctx).all().isEmpty())
                if (!BridgePlugin.builtIn && age?.slots == true) runBlocking {
                    val job = store.data.jobs.first { it.id == "j-apple2" }
                    assertEquals(which, listOf("Song"), Providers.byId(job.target.provider)!!.tracks(env, job.target.playlistId!!).map { it.title })
                }
            }
        } finally {
            force.set(null, null)
            AppPlugins::class.java.declaredFields.filter { it.name in setOf("store", "web", "sources", "community") }.forEach { it.isAccessible = true; it.set(null, null) }
        }
    }

    @Test fun startingWritesAndAsksNothingForPlugins() {
        assertTrue("the registry's key is in this build, and nothing uses it", PluginRegistry.keys().isNotEmpty())
        install(Age.CURRENT)
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val before = com.xlollx.songport.net.Http.onRequest
        com.xlollx.songport.net.Http.onRequest = { asked += it; throw java.io.IOException("no network in this test") }
        try {
            assertNothingChanged(start())
            // Without a WorkManager here: asking it for anything would throw. With plugins on and none added there is no work to start either.
            if (PluginsSwitch.shown) assertEquals(false, com.xlollx.songport.sync.Scheduler.pluginListWanted(ctx))
            else com.xlollx.songport.sync.Scheduler.applyPluginList(ctx)
        } finally { com.xlollx.songport.net.Http.onRequest = before }
        assertEquals("asked over the network", emptyList<String>(), asked.toList())
        assertFalse(File(ctx.filesDir, "plugin-registry").exists())
        assertFalse(File(ctx.filesDir, "plugins").exists())
        assertTrue("no source from a plugin", Providers.pluginSourcesOffered().isEmpty())
        // Off, no id is a plugin's; on, one that is not here is still named to a sync that has it, and gives nothing.
        if (!PluginsSwitch.shown) assertNull(Providers.byId("plugin.org.example.music"))
        else assertTrue(AppPlugins.store(ctx).all().isEmpty())
    }

    /** While plugins are off (the store builds: always) "Report a problem" is not there, whatever a file says is installed: no button, no question to anybody, nothing written. */
    @Test fun reportAProblemIsNowhere() {
        val force = PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }
        force.set(null, false)
        try { nowhere() } finally { force.set(null, null) }
        assertTrue(ctx.filesDir.walk().none { it.name.contains("community") })
    }

    private fun nowhere() {
        val installed = File(ctx.filesDir, "plugins/installed.json").also { it.parentFile!!.mkdirs() }
        installed.writeText("""{"plugins":[{"id":"org.trackhop.community","enabled":true}]}""")
        start()
        val community = Community(env, AppPlugins.store(ctx))
        assertFalse(Community.offered)
        assertFalse(community.active)
        assertFalse(community.open)
        runBlocking { community.refreshStatus() }
        assertFalse(community.open)
        assertTrue(community.sent().isEmpty())
    }

    /** A backup with web plugins, brought in once they are on: they wait for their sheet, and the Bridge's accounts and syncs are as they were. */
    @Test fun aBackupWithWebPluginsLeavesTheBridgeAsItIs() {
        val force = PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }
        try {
            force.set(null, true)
            install(Age.CURRENT)
            val store = start()
            // As at the start, without the work that asks for the list right after (no WorkManager here).
            Providers.pluginSources = PluginSources(AppPlugins.store(ctx), AppPlugins.web(ctx), AppPlugins.policy).let { p -> { p } }
            val manifest = """{"manifest": 1, "id": "org.example.music", "kind": "web", "name": "Music", "version": "1.0.0", "description": "Test plugin.",
                "author": "Tests", "license": "MIT", "source": "https://github.com/example/music", "official": true, "play": true,
                "minAppVersion": {"android": "2.4.0", "desktop": "2.4.0", "docker": "2.4.0"}, "capabilities": {"playlists": true},
                "auth": {"type": "none"}, "web": {"base": "https://music.example.org/v1"}}"""
            val file = com.xlollx.songport.data.ConfigBackup.read(com.xlollx.songport.data.ConfigBackup.export(env, "test"))
            val s = com.xlollx.songport.data.ConfigBackup.import(env, file.copy(plugins = listOf(SavedPlugin("org.example.music", manifest, "https://music.example.org/v1", listed = true, granted = setOf("playlists")))))
            assertEquals(1, s.plugins)
            val p = AppPlugins.store(ctx).get("org.example.music")!!
            assertTrue(p.restored && p.wasOn && !p.enabled)
            assertTrue(Providers.pluginSourcesOffered().isEmpty())
            if (!BridgePlugin.builtIn) assertEquals(everyAccount, signIns())
            val before = json.decodeFromString<StoreData>(saved)
            assertEquals(before.settings.connectors, Providers.connectors().map { it.id })
            assertEquals(before.jobs.map { it.id to it.enabled }.toSet(), store.data.jobs.map { it.id to it.enabled }.toSet())
        } finally {
            force.set(null, null)
            AppPlugins::class.java.declaredFields.filter { it.name in setOf("store", "web", "sources", "community") }.forEach { it.isAccessible = true; it.set(null, null) }
        }
    }

    @Test fun anotherAppDeclaringItselfAPluginNeverTakesTheBridgesPlace() {
        assumeFalse(BridgePlugin.builtIn)
        install(Age.CURRENT, pkg = "org.example.aaa", cert = STRANGER)
        start()
        assertEquals("signed by nobody known: never asked", everyAccount.mapValues { "-" }, signIns())
        assertTrue(FakeBridge.calls.isEmpty())
        forgetProcess()
        install(Age.CURRENT)
        start()
        assertEquals(BRIDGE, BridgePlugin.packageName(ctx))
        assertEquals(everyAccount, signIns())
    }

    /** The Bridge's own address held by an app of somebody else: no call goes there, with no Bridge installed and with one. */
    @Test fun theBridgesAddressInAnotherAppsHandsIsNeverAsked() {
        assumeFalse(BridgePlugin.builtIn)
        install(Age.CURRENT, pkg = "org.example.aaa", cert = STRANGER, authority = "$BRIDGE.provider")
        start()
        assertNull(BridgePlugin.call(ctx, "net.status"))
        assertEquals(everyAccount.mapValues { "-" }, signIns())
        assertEquals("asked of the wrong app", emptyList<String>(), FakeBridge.calls.toList())
        // A Bridge that says that address is its own while the system gives it to the other app.
        forgetProcess()
        val pm = shadowOf(ctx.packageManager)
        install(Age.CURRENT)
        pm.addOrUpdateProvider(android.content.pm.ProviderInfo().apply { packageName = "org.example.aaa"; name = "org.example.aaa.Provider"; authority = "$BRIDGE.provider"; exported = true })
        pm.removeProvider(ComponentName(BRIDGE, "$BRIDGE.Provider"))
        assertEquals(BRIDGE, BridgePlugin.packageName(ctx))
        assertNull(BridgePlugin.call(ctx, "net.status"))
        assertEquals("asked of the wrong app", emptyList<String>(), FakeBridge.calls.toList())
    }

    /** GitHub and F-Droid: everything is inside the app, and a Bridge left installed is not asked. */
    @Test fun theBuildsWithTheConnectorsInsideDoNotTurnToTheBridge() {
        assumeTrue(BridgePlugin.builtIn)
        install(Age.CURRENT)
        val store = start()
        Providers.connectors().filter { it.serviceId in bridged }.forEach { runCatching { it.isConnected(env) } }
        assertTrue(FakeBridge.calls.toString(), FakeBridge.calls.isEmpty())
        assertNothingChanged(store)
    }

    /** Every connector 2.4.6 offers, in its order: no build loses one, and none is added by the plugins. New since, not in the store builds: Yandex Music, and the links of LINE MUSIC, AWA and Migu Music. */
    @Test fun theBuildOffersTheSameServices() {
        start()
        val tunefind = if (BridgePlugin.builtIn) listOf("tunefind_web") else emptyList()
        val yandex = if (BridgePlugin.builtIn) listOf("yandex_music") else emptyList()
        val links = if (BridgePlugin.builtIn) listOf("linemusic", "awa", "migu") else emptyList()
        assertEquals(SERVICES.flatMap { if (it == "subsonic") tunefind + it else if (it == "radio") listOf(it) + yandex else listOf(it) } + links, Providers.services().map(MusicProvider::serviceId))
    }

    companion object {
        private const val BRIDGE = "com.xlollx.songport.ytmbridge"
        private val OURS = byteArrayOf(1, 2, 3, 4)
        private val STRANGER = byteArrayOf(9, 9, 9)
        private val SERVICES = listOf(
            "spotify", "spotify_bridge", "apple", "apple_bridge", "ytm", "youtube", "amazon", "tidal", "ibroadcast", "deezer",
            "deezer_bridge", "jamendo", "audius", "liveone_web", "anghami_web", "qobuz_web", "gaana_web", "audiomack_web", "soundcloud", "subsonic",
            "koel", "funkwhale", "synology", "jellyfin", "emby", "plex", "lyrion", "mopidy", "kodi", "maloja",
            "lastfm", "librefm", "listenbrainz", "albums1001", "osu", "beatsaber", "clonehero", "kkbox", "radio", "csv",
            "charts", "shazam", "playlisturl", "netease", "anghami", "qqmusic", "jiosaavn", "gaana", "tunefind",
        )
    }
}
