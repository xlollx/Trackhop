package com.xlollx.songport.plugins

/**
 * Whether people see anything of the web plugins: the one switch for every platform. Off, no page,
 * row, card, address, command or text of theirs exists in any build, nothing is downloaded and no
 * file is written. To turn them on, set [ON] once the registry is published and its key is in
 * [PluginRegistry.KEYS]: with [ON] alone, without a key, they stay hidden (the page would be empty).
 */
object PluginsSwitch {
    const val ON = false

    /** Tests only (the app's and the server's set it by reflection): shown or hidden whatever the build; null: as the build has it. */
    @Volatile internal var force: Boolean? = null

    private val keys by lazy { PluginRegistry.keys().size }

    val shown: Boolean get() = shown(ON, keys)

    internal fun shown(on: Boolean, keys: Int): Boolean = force ?: (on && keys > 0)
}
