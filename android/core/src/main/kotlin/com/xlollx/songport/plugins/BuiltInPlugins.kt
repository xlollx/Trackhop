package com.xlollx.songport.plugins

import com.xlollx.songport.community.CommunityServer

/**
 * Plugins whose manifest is compiled into Trackhop, by id. What the person reads about such a
 * plugin (who answers, where) is part of the app, so nothing from the network changes it: the signed list
 * can only switch one off ([PluginCatalog.Snapshot.off]), and a manifest with one of these ids that comes
 * from the list or from an address is refused, never merged. Another address takes a new version of Trackhop.
 */
object BuiltInPlugins {
    /**
     * Trackhop Community (com.xlollx.songport.community): the only plugin that may have [Capability.REPORT]. Its
     * `base` is for the page to show: the reports go to [CommunityServer], whatever a manifest says.
     */
    private val community = """
        {
          "manifest": 1, "id": "org.trackhop.community", "kind": "web", "name": "Trackhop Community", "version": "1.0.0",
          "description": "Sends the problem reports you approve to Trackhop's developer. Nothing by itself.",
          "author": "Trackhop", "license": "AGPL-3.0-only", "source": "https://github.com/xlollx/Trackhop", "official": true, "play": true,
          "minAppVersion": { "android": "1.0.0", "desktop": "1.0.0", "docker": "1.0.0" },
          "capabilities": { "report": true }, "auth": { "type": "none" },
          "web": { "base": "${if (CommunityServer.BUILT.configured) CommunityServer.BUILT.address else "https://trackhop.org/community"}" }
        }
    """.trimIndent()

    val all: Map<String, PluginManifest> = listOf(PluginManifests.builtIn(community)).associateBy { it.id }
}
