package com.xlollx.songport.plugins

/**
 * Plugins whose manifest is compiled into Trackhop, by id (none yet). What the person reads about such a
 * plugin (who answers, where) is part of the app, so nothing from the network changes it: the signed list
 * can only switch one off ([PluginCatalog.Snapshot.off]), and a manifest with one of these ids that comes
 * from the list or from an address is refused, never merged. Another address takes a new version of Trackhop.
 */
object BuiltInPlugins {
    val all: Map<String, PluginManifest> = emptyMap()
}
