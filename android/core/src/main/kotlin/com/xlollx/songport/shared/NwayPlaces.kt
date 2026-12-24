package com.xlollx.songport.shared

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Why
import com.xlollx.songport.providers.serviceRole

/**
 * The services of "Add a playlist" to a multi sync, in its three groups (2.5.0): those whose
 * playlists can be kept equal, those that only receive and those of no use there, with the reason.
 * What a service can do is [serviceRole]'s to say; this only puts each in its group, the same for
 * the app's page and Desktop's and Docker's.
 */
object NwayPlaces {
    enum class Place { EQUAL, RECEIVES, NOT_HERE }

    /** [gives]: "Copy from one" can start from one of its playlists (a service read by link alone has none to list). */
    data class Spot(val provider: MusicProvider, val place: Place, val why: Why? = null, val gives: Boolean = true)

    /** Where [p]'s lists can be, for the account signed in here. */
    fun of(env: Env, p: MusicProvider): Spot = serviceRole(env, p).let { r ->
        val gives = r.gives && !p.linkOnly
        when {
            r.equal -> Spot(p, Place.EQUAL, gives = gives)
            r.receives -> Spot(p, Place.RECEIVES, r.noEqual, gives)
            else -> Spot(p, Place.NOT_HERE, r.noReceive, gives)
        }
    }

    /** The [connected] services by group, each group in their own order. A file on this device is not one of them. */
    fun of(env: Env, connected: List<MusicProvider>): List<Spot> =
        connected.filter { it.serviceId != LocalFilesProvider.serviceId }.map { of(env, it) }.sortedBy { it.place }
}
