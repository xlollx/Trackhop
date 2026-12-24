package com.xlollx.songport.plugins

import com.xlollx.songport.community.CommunityServer

/**
 * Whether people see anything of the web plugins: the one switch for every platform. Off, no page,
 * row, card, address, command or text of theirs exists in any build, nothing is downloaded and no
 * file is written. The registry's key is in [PluginRegistry.KEYS] already, so [ON] alone shows them: set
 * it once the registry is published. Without a key and without Trackhop Community's address
 * ([CommunityServer.BUILT]) they would stay hidden (the page would be empty).
 */
object PluginsSwitch {
    const val ON = false

    /** Tests only (the app's and the server's set it by reflection): shown or hidden whatever the build; null: as the build has it. */
    @Volatile internal var force: Boolean? = null

    private val keys by lazy { PluginRegistry.keys().size }

    val shown: Boolean get() = shown(ON, { keys }) { CommunityServer.target.configured }

    /** [community]: the plugin built into Trackhop has its database, and needs no list. Neither is looked at while [on] is false. */
    internal inline fun shown(on: Boolean, keys: () -> Int, community: () -> Boolean): Boolean = force ?: (on && (keys() > 0 || community()))
}
