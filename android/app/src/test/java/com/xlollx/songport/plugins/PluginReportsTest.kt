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
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.xlollx.songport.community.ReportText
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.ui.missingLines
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
import java.text.SimpleDateFormat
import java.util.Date

/**
 * The plugin app (a fake one with the Bridge's real wire) in what the app writes: the head and the log of a
 * report, and a set-up's file; and what a restore says of a phone without it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class PluginReportsTest {
    class Bridge : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            if (silent) Thread.sleep(20_000)
            return when {
                method == "net.status" && api > 0 -> Bundle().apply { putBoolean("ok", true); putInt("version", api); putBoolean("slots", true) }
                method == "log" && logs -> Bundle().apply { putString("log", log) }
                method == "stats" -> Bundle().apply { putString("stats", "3 calls") }
                method != "net.status" && method.endsWith(".status") || method == "status" -> Bundle().apply { putBoolean("connected", true); putInt("version", api); putString("account", "giulia.bianchi") }
                else -> Bundle().apply { putString("error", "unknown method $method") }
            }
        }

        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

        companion object {
            @Volatile var api = 71
            @Volatile var logs = true
            @Volatile var silent = false
            @Volatile var log = ""
        }
    }

    private val ctx: Application get() = RuntimeEnvironment.getApplication()
    private val env get() = AndroidEnv.of(ctx)
    private val at: String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(Date())

    @Before fun setUp() {
        forgetProcess()
        Bridge.api = 71; Bridge.logs = true; Bridge.silent = false
        Bridge.log = "$at [ytm] addTracks 200 in 812 ms for giulia.bianchi"
        shadowOf(ctx.packageManager).getInternalMutablePackageInfo(ctx.packageName).signingInfo = signedBy()
        File(ctx.filesDir, "store.json").writeText(File("../core/src/test/resources/invisible/store-2.4.6.json").readText())
    }

    @After fun tearDown() { forgetProcess(); PluginApps.installed = null; Providers.configure(emptyMap(), emptyMap(), emptyList()) }

    private fun forgetProcess() {
        fun clear(owner: Class<*>, field: String, value: Any? = null) = owner.getDeclaredField(field).apply { isAccessible = true }.set(null, value)
        clear(AndroidEnv::class.java, "instance")
        clear(Store::class.java, "instance")
        clear(BridgePlugin::class.java, "cache")
        clear(BridgePlugin::class.java, "pluginSlots")
        clear(BridgePlugin::class.java, "pluginVersion", 0)
        BridgePlugin.forgetUnknownMethods()
    }

    private fun signedBy(): SigningInfo = org.robolectric.shadow.api.Shadow.newInstanceOf(SigningInfo::class.java).also { shadowOf(it).setSignatures(arrayOf(Signature(byteArrayOf(1, 2, 3, 4)))) }

    private fun install(providerOf: String = BRIDGE, version: Pair<String, Long> = "1.15.6" to 72L) {
        val authority = "$BRIDGE.provider"
        val pm = shadowOf(ctx.packageManager)
        val screen = ActivityInfo().apply { packageName = BRIDGE; name = "$BRIDGE.MainActivity"; exported = true; metaData = Bundle().apply { putString("com.xlollx.songport.connector.authority", authority) } }
        pm.installPackage(PackageInfo().apply {
            packageName = BRIDGE; versionName = version.first; longVersionCode = version.second; signingInfo = signedBy()
            applicationInfo = ApplicationInfo().apply { packageName = BRIDGE; name = BRIDGE; flags = ApplicationInfo.FLAG_INSTALLED }
        })
        pm.addOrUpdateActivity(screen)
        pm.addIntentFilterForActivity(ComponentName(BRIDGE, screen.name), IntentFilter(BridgePlugin.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        if (providerOf != BRIDGE) pm.installPackage(PackageInfo().apply { packageName = providerOf; applicationInfo = ApplicationInfo().apply { packageName = providerOf; flags = ApplicationInfo.FLAG_INSTALLED } })
        pm.addOrUpdateProvider(ProviderInfo().apply { packageName = providerOf; name = "$providerOf.Provider"; this.authority = authority; exported = true })
        Robolectric.buildContentProvider(Bridge::class.java).create(authority)
    }

    private fun start() { installConnectors(); AppPlugins.installSources(ctx); Store.get(ctx) }

    /** The unit tests have no resources: the texts as a store build merges them, src/storeCommon over src/main. */
    private val said: android.content.Context by lazy {
        fun texts(set: String) = Regex("""<string name="(\w+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File("src/$set/res/values/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'") }
        val all = texts("main") + texts("storeCommon")
        val names = com.xlollx.songport.R.string::class.java.fields.associate { it.getInt(null) to it.name }
        @Suppress("DEPRECATION")
        val res = object : android.content.res.Resources(ctx.assets, ctx.resources.displayMetrics, ctx.resources.configuration) {
            override fun getText(id: Int): CharSequence = all.getValue(names.getValue(id))
        }
        object : android.content.ContextWrapper(ctx) { override fun getResources() = res }
    }

    private fun exported() = Diagnostics.report(said)
    private fun reported() = ReportText.build(env, AppPlugins.reportSource(ctx)).text

    @Test fun theExportedLogSaysWhichPluginAndWhetherItAnswers() {
        assumeFalse(BridgePlugin.builtIn)
        install(); start()
        val t = exported()
        // A store build's text: the app is an "add-on", never by its name or package (as in "Report a problem").
        assertTrue(t, "\nPlugin: add-on 1.15.6 (72), API 71, answers\n" in t)
        assertFalse(t, t.contains("ytmbridge") || t.contains("Bridge"))
        assertTrue(t, "\nPlugin log:\n  $at [ytm] addTracks 200 in 812 ms for " in t)
        assertFalse(t, "bianchi" in t)
        assertFalse("nothing of the web plugins while they are off", "\nPlugins:\n" in t)
    }

    @Test fun anOldPluginAndOneThatDoesNotAnswerAreSaid() {
        assumeFalse(BridgePlugin.builtIn)
        install(); start()
        Bridge.api = 34
        assertTrue(exported(), "API 34, OLDER than this Trackhop expects (${BridgePlugin.SITES_VERSION}), answers\n" in exported())
        Bridge.api = 0
        assertTrue(exported(), "\nPlugin: add-on 1.15.6 (72), does not answer\n" in exported())
    }

    @Test fun aPluginThatHangsHoldsNoReport() {
        val from = System.nanoTime()
        assertNull(PluginReports.soon(200) { Thread.sleep(20_000); "late" })
        assertTrue((System.nanoTime() - from) / 1_000_000 < 5_000)
        assertNull(PluginReports.soon { error("broken") })
        assertEquals("ok", PluginReports.soon { "ok" })
    }

    /** "Report a problem": the plugin app's lines cleaned with the rest, and the app never named. */
    @Test fun theReportHasThePluginAppsLines() {
        assumeFalse(BridgePlugin.builtIn)
        install(); start()
        val t = reported()
        assertTrue(t, "\nPlugins:\n  add-on 1.15.6 (72), API 71, answers\n" in t)
        assertTrue(t, "\n\nLog of the add-on:\n$at [ytm] addTracks 200 in 812 ms for [user]" in t)
        assertFalse(t, t.contains("bridge", ignoreCase = true) || "bianchi" in t)
    }

    @Test fun aPluginAppWithoutTheCallAndAnAddressThatIsNotItsOwn() {
        assumeFalse(BridgePlugin.builtIn)
        install(); start()
        Bridge.logs = false
        assertTrue(reported(), reported().endsWith("\n\nLog of the add-on:\n  (not available in this version)"))
        Bridge.logs = true
        shadowOf(ctx.packageManager).removePackage(BRIDGE)
        forgetProcess()
        install(providerOf = "org.example.other")
        assertTrue(reported(), reported().endsWith("\n  (not asked: its address is another app's)"))
    }

    /** Nobody read what the versions before 1.15.6 write: their log is not asked for, and the report says so. */
    @Test fun theLogOfAnOldPluginAppStaysOut() {
        assumeFalse(BridgePlugin.builtIn)
        install(version = "1.15.5" to 71L); start()
        val t = reported()
        assertTrue(t, "\n  add-on 1.15.5 (71), API 71, answers\n" in t)
        assertTrue(t, t.endsWith("\n\nLog of the add-on:\n  (not included: update the add-on)"))
    }

    @Test fun theBuildsWithTheConnectorsInsideNameNoPluginApp() {
        assumeTrue(BridgePlugin.builtIn)
        install(); start()
        assertNull(PluginReports.app(ctx))
        assertNull(PluginReports.log(ctx) { it })
        assertNull(PluginApps.installed)
        assertFalse("Plugin: " in exported())
        val file = ConfigBackup.export(env, "test")
        assertNull(ConfigBackup.read(file).pluginsUsed)
        assertEquals("nothing is missing where they are inside", emptyList<PluginNeeds.Missing>(), ConfigBackup.import(env, ConfigBackup.read(file)).missing)
    }

    @Test fun aSetUpMovesToAPhoneWithoutThePluginAndGoesOnOnceItIsThere() {
        assumeFalse(BridgePlugin.builtIn)
        install(); start()
        val file = ConfigBackup.export(env, "test")
        val used = ConfigBackup.read(file).pluginsUsed!!.single()
        assertEquals(listOf(UsedPlugin.APP, BRIDGE, "1.15.6"), listOf(used.kind, used.id, used.version))
        val based = Store.get(ctx).data.jobs.filter { j -> listOf(j.source.provider, j.target.provider).any { Providers.byId(it)?.pluginBased == true } }.map { it.id }
        assertEquals(based, used.syncs)
        assertTrue(used.accounts.toString(), "ytm@2" in used.accounts && "spotify" !in used.accounts)

        // The other phone: the released 2.4.6's file and this one say the same.
        shadowOf(ctx.packageManager).removePackage(BRIDGE)
        for (text in listOf(file, File("../core/src/test/resources/invisible/setup-2.4.6.trackhop").readText())) {
            forgetProcess(); File(ctx.filesDir, "store.json").delete(); start()
            val s = ConfigBackup.import(env, ConfigBackup.read(text))
            val m = s.missing.single()
            assertEquals(PluginNeeds.Kind.APP, m.kind)
            assertEquals(based.size, m.syncs)
            val lines = missingLines(said, s.missing, webSignIns = true)
            assertEquals(2, lines.size)
            assertTrue(lines[0], "Amazon Music" in lines[0] && "${based.size}" in lines[0])
            assertFalse(lines.toString(), lines.any { it.contains("Bridge") })
            val d = Store.get(ctx).data
            assertEquals(based.toSet(), d.pluginWaits)
            assertTrue(d.jobs.filter { it.id in based }.all { PluginNeeds.waits(env, it) })
        }
        install(); forgetProcess(); start()
        val d = Store.get(ctx).data
        assertTrue(d.jobs.none { PluginNeeds.waits(env, it) })
        assertEquals(emptySet<String>(), Store.get(ctx).data.pluginWaits)
    }

    private companion object { const val BRIDGE = "com.xlollx.songport.ytmbridge" }
}
