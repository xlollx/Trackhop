package com.xlollx.songport.plugins

import android.app.Application
import com.xlollx.songport.sync.Scheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The daily look at the plugin list: only while a web plugin is installed, and not a trace of it while plugins are switched off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class PluginListWorkTest {
    private val ctx: Application get() = RuntimeEnvironment.getApplication()

    private fun force(on: Boolean?) = PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)
    private fun forget() = listOf("store", "web", "sources", "community").forEach { AppPlugins::class.java.getDeclaredField(it).apply { isAccessible = true }.set(null, null) }

    @After fun tearDown() { force(null); forget() }

    @Test fun lookedAtEveryDayOnlyWhileAPluginIsInstalled() {
        forget()
        force(false)
        assertNull(Scheduler.pluginListWanted(ctx))
        Scheduler.applyPluginList(ctx) // There is no WorkManager in this test: asking it for anything would throw.
        force(true)
        assertEquals(false, Scheduler.pluginListWanted(ctx))
        val text = """{"manifest": 1, "id": "org.example.home", "kind": "web", "name": "Home", "version": "1.0.0", "description": "A test.", "author": "Tests", "license": "MIT",
            "source": "https://github.com/example/home", "official": true, "minAppVersion": {"android": "0.0.1"}, "capabilities": {"playlists": true},
            "auth": {"type": "none"}, "web": {"base": "https://home.example.org/v1"}}"""
        val m = (PluginManifests.parse(text) as PluginManifests.Parsed.Ok).manifest
        AppPlugins.store(ctx).install(PluginInstaller.Candidate(m, "https://home.example.org/v1", true), setOf(Capability.PLAYLISTS))
        assertEquals(true, Scheduler.pluginListWanted(ctx))
        AppPlugins.store(ctx).remove(m.id)
        assertEquals(false, Scheduler.pluginListWanted(ctx))
    }
}
