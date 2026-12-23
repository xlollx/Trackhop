package com.xlollx.songport.server

import com.xlollx.songport.plugins.PluginsSwitch

/** The plugins shown (true), hidden (false) or as the build has them (null), for a test: only tests can, by reflection. */
internal fun showPlugins(on: Boolean?) =
    PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)
