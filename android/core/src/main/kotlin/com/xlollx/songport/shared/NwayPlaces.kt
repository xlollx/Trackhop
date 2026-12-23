package com.xlollx.songport.shared

import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider

/**
 * The services of "Add a playlist" to a multi sync, in its three groups (2.5.0): those whose
 * playlists can be kept equal, those that only receive and those of no use there, with the reason
 * as the name of a text of the app. The same for the app's page and Desktop's and Docker's.
 */
object NwayPlaces {
    enum class Place { EQUAL, RECEIVES, NOT_HERE }

    data class Spot(val provider: MusicProvider, val place: Place, val why: String? = null)

    /** Where [p]'s own playlists can be. */
    fun of(p: MusicProvider): Spot = when {
        !p.canWrite -> Spot(p, Place.NOT_HERE, "nway_why_read_only")
        !p.canRemoveTracks -> Spot(p, Place.RECEIVES, "nway_why_no_remove")
        else -> Spot(p, Place.EQUAL)
    }

    /** The [connected] services by group, each group in their own order. A file on this device is not one of them. */
    fun of(connected: List<MusicProvider>): List<Spot> =
        connected.filter { it.serviceId != LocalFilesProvider.serviceId }.map { of(it) }.sortedBy { it.place }

    /** Whether "Copy from one" can start from a playlist of [p]. */
    fun gives(p: MusicProvider): Boolean = p.canWrite && p.serviceId != LocalFilesProvider.serviceId
}
