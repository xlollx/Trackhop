package com.xlollx.songport.providers

import com.xlollx.songport.net.get
import com.xlollx.songport.net.str
import kotlinx.serialization.json.JsonElement

/**
 * A playlist's picture as the Bridge lists it (`image`, from 2.3 on): an https address on the
 * service's image server, shown by the picker. An older Bridge sends none: the picker's own tile.
 */
internal object BridgeImages {
    fun of(p: JsonElement?): String? = p["image"].str?.trim()?.takeIf { it.startsWith("https://") && it.length < 2048 }
}
