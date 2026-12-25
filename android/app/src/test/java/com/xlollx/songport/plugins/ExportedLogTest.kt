package com.xlollx.songport.plugins

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.WebAccounts
import com.xlollx.songport.providers.installConnectors
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * "Export log" makes a file for the share sheet, and people attach it to public questions: like any other
 * report, it does not say which web plugin the user added by its address. Nor does the log sent to the user's own server, which gives it as a file.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class ExportedLogTest {
    /** The app's strings are not in this test's package: its name is the only one a report asks for. */
    private val ctx: Context by lazy {
        val app = RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION") val names = object : Resources(app.assets, app.resources.displayMetrics, app.resources.configuration) { override fun getText(id: Int): CharSequence = "Trackhop" }
        object : ContextWrapper(app) { override fun getResources(): Resources = names }
    }

    private fun forget() {
        fun clear(owner: Class<*>, field: String) = owner.getDeclaredField(field).apply { isAccessible = true }.set(null, null)
        clear(AndroidEnv::class.java, "instance")
        clear(com.xlollx.songport.data.Store::class.java, "instance")
        AppPlugins::class.java.declaredFields.filter { it.name in setOf("store", "web", "sources", "community") }.forEach { it.isAccessible = true; it.set(null, null) }
    }

    private fun plugins(on: Boolean?) = PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)

    @Before fun setUp() { forget(); plugins(true); installConnectors(); AppPlugins.installSources(ctx); WebAccounts.app = RuntimeEnvironment.getApplication() }
    @After fun tearDown() { plugins(null); forget(); Providers.pluginSources = null; Providers.configure(emptyMap(), emptyMap(), emptyList()) }

    @Test fun theFileNamesNoPluginAddedByItsAddress() {
        val manifest = """{"manifest": 1, "id": "com.mariorossi.lists", "kind": "web", "name": "Mario's lists", "version": "1.0.0", "description": "Test plugin.",
            "author": "Tests", "license": "MIT", "source": "https://github.com/example/music", "official": true, "play": false,
            "minAppVersion": {"android": "2.4.0", "desktop": "2.4.0", "docker": "2.4.0"}, "capabilities": {"playlists": true},
            "auth": {"type": "none"}, "web": {"base": "https://plugin.mariorossi.it/v1"}}"""
        val m = (PluginManifests.parse(manifest) as PluginManifests.Parsed.Ok).manifest
        AppPlugins.store(ctx).install(PluginInstaller.Candidate(m, m.web.base, listed = false), setOf(Capability.PLAYLISTS))
        Diagnostics.log(ctx, "Plugins", "plugin com.mariorossi.lists playlist ok 120 ms")
        Diagnostics.log(ctx, "engine", "Jazz: Mario's lists gave 3 of the 5 tracks it counts: reading it again")
        Diagnostics.log(ctx, "engine", "Jazz: not on the internet: plugin.mariorossi.it resolves to a private or local address")
        val file = Diagnostics.exportFile(ctx, null).readText()
        assertTrue(file, "plugin [a plugin] playlist ok 120 ms" in file && "gave 3 of the 5 tracks" in file && "resolves to a private" in file)
        assertFalse(file, file.contains("mario", ignoreCase = true))
        val sent = Diagnostics.report(ctx, logLines = com.xlollx.songport.sync.LogsToServer.LINES, sinceMs = 0)
        assertTrue(sent, "plugin [a plugin] playlist ok 120 ms" in sent && !sent.contains("mario", ignoreCase = true))
    }
}
