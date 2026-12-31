package com.xlollx.songport.server

import com.xlollx.songport.plugins.PluginCatalog
import com.xlollx.songport.plugins.PluginsSwitch

/** The plugins shown (true), hidden (false) or as the build has them (null), for a test: only tests can, by reflection. */
internal fun showPlugins(on: Boolean?) =
    PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)

/** A plugin list with no key, so nothing is asked of the published one: for the tests that show the plugins. */
internal fun noPluginList() {
    ServerPlugins.testCatalog = { dir, p -> PluginCatalog(dir, p.channel, p.platform, p.appVersion, keys = emptyList()) }
}
