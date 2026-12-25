package com.xlollx.songport.plugins

import kotlinx.serialization.Serializable

/**
 * An installed web plugin in a `.trackhop` file ([com.xlollx.songport.data.ConfigBackup]): what it is and
 * what the user allowed it, never its key. An older Trackhop does not know the field and reads the rest.
 */
@Serializable
data class SavedPlugin(
    val id: String,
    val manifest: String,
    val base: String,
    /** What the file says: only the signed list can confirm it ([PluginStore.restore]). */
    val listed: Boolean = false,
    val granted: Set<String> = emptySet(),
    val enabled: Boolean = true,
)

/** A plugin's key, in the encrypted full backup only, with the address it was given for: it goes to no other. */
@Serializable
data class SavedKey(val base: String, val key: String)
