package com.xlollx.songport.shared

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider

/**
 * "Follow this playlist" (#268): the user lets whoever has a link follow one of their playlists, on
 * their own service, also while it stays private where it is. A shared playlist ([SharedGroups]) with
 * one writer: the same channels, signatures and pair of syncs, around the user's own playlist (no copy
 * of it is made). It has a key of its own, so a link that goes far opens this playlist alone, also when
 * the same playlist is in a multi sync or in a group with friends.
 *
 * What a holder of the link can do. Read the playlist: names of songs, when each came, and the name of
 * whoever shares it if they gave one. Not change it: only the creator's signature counts. Not learn who
 * else follows: followers send nothing ([SharedGroups.quiet]); a name, if they chose one, goes to the
 * creator, and their Trackhops neither keep nor pass on another's. Somebody who bends their own software could
 * fill an ntfy channel (the server's limits by address and [NtfyServer.MAX_POLL_BYTES] bound it) and so hold
 * up the news, or read the names chosen; the answer is to stop and share a new link.
 */
object PlaylistFollow {
    /** The ways a playlist can be followed: each member writes only what they sign, and the link holds all it takes to read. */
    val WAYS = listOf(Invite.NTFY, Invite.SERVER, Invite.CLOUD)

    /** A playlist of the user's on a service that can be written: what a group needs of its members. */
    fun canOffer(p: MusicProvider, playlist: Playlist): Boolean =
        playlist.ownedByMe && !MusicProvider.isLibrary(playlist.id) && !p.isLikes(playlist.id) && p.canWrite && p.canRemoveTracks && p.serviceId != LocalFilesProvider.serviceId

    /** The one that lets others follow [playlistId] of [providerId], made on this device; null: nobody can. */
    fun of(d: StoreData, providerId: String, playlistId: String): SharedGroup? = d.groups.firstOrNull { g ->
        g.follow && g.createdHere && d.jobs.any { it.id == g.jobId && it.target.provider == providerId && it.target.playlistId == playlistId }
    }

    /** Lets others follow [local] from now on; its songs reach the channel with the first run of the pair ([SharedGroup.twinId], then [SharedGroup.jobId]). */
    fun open(env: Env, local: PlaylistRef, service: String, myName: String, transport: String, server: String, ntfyAuth: String? = null, cloudFile: String = ""): SharedGroup = synchronized(this) {
        // Asked twice at once (a page's button pressed twice): still one channel, one link.
        of(env.store.data, local.provider, local.playlistId.orEmpty()) ?: SharedGroups.create(env, local.playlistName.ifBlank { service }, server, SharedGroups.placeOf(transport, server), myName, service, local, transport, ntfyAuth, follow = true, cloudFile = cloudFile)
    }

    /** What the universal link carries. */
    fun invitation(env: Env, group: SharedGroup): String = SharedTransports.invite(env, group).fields
}
