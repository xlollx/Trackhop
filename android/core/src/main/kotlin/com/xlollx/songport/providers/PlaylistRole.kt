package com.xlollx.songport.providers

import com.xlollx.songport.Features
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.Env

/**
 * Why a playlist cannot do something in a multi sync. A value only: the words are the platform's
 * strings ([text]), the same for the app, Desktop/Docker and the API.
 */
enum class Why {
    /** The service takes no songs from Trackhop at all (a chart, a radio, a public link). */
    READ_ONLY_SERVICE,
    /** Someone else's playlist, or one the service makes: it is read, never written. */
    NOT_YOURS,
    /** The service is written to, but not this list of it (Jamendo's playlists). */
    LIST_NOT_WRITABLE,
    /** The service does not give this list back (Apple Music's favorites). */
    LIST_NOT_READABLE,
    /** Not a list of songs: saved albums, followed artists, podcasts, recent plays. */
    NOT_A_PLAYLIST,
    /** The service lets apps add songs, never take them out. */
    CANNOT_REMOVE,
    /** The service has already refused it for this very account. */
    REFUSED_FOR_ACCOUNT,
    /** Only read until the account is signed in fully (a password, a token). */
    NEEDS_SIGN_IN,
    /** Writing there is new and the user has not turned it on ([NewWrites]). */
    NEW_WRITES_OFF,
    /** Liked songs whose list leaves some likes out: a missing one would look taken back. */
    LIKES_NOT_ALL_LISTED,
    /** Liked songs the service never counts: a list it cut short cannot be told from songs taken back ([MusicProvider.likesComeWhole]). */
    LIKES_NOT_COUNTED,
    /** An exact copy onto Liked songs would unlike everything else the user likes. */
    LIKES_WOULD_GO,
    /** Trackhop writes it as a file and reads it back from its own memory: what changes there is never seen. */
    CHANGES_NOT_READ_BACK,
    /** Whose playlist it is could not be asked just now. */
    COULD_NOT_CHECK;

    /** The reason in the user's language, about [service] (its name on this device). */
    fun text(env: Env, service: String): String = env.text("role_why_" + name.lowercase(), service)
}

/**
 * What a connector knows, without asking its service, that keeps one of its lists from being
 * written ([write]), emptied of a song ([remove]) or read back as the user changed it ([readBack]),
 * for this account ([MusicProvider.limits]). The flags of the service itself are not repeated here.
 * [untried]: whether this account can remove is found out at its first removal, which has not come yet.
 */
data class PlaylistLimits(val write: Why? = null, val remove: Why? = null, val readBack: Why? = null, val untried: Boolean = false) {
    companion object { val NONE = PlaylistLimits() }
}

/**
 * What one playlist can do in a multi sync, each with the reason it cannot (null: it can).
 *
 *  - [noGive]: its songs reach the others.
 *  - [noReceive]: the others' songs are added to it.
 *  - [noRemove]: a song that left the sync is taken out of it too.
 *  - [noExact]: it can be an exact copy.
 *  - [noEqual]: it can be kept equal to others (two-way): it gives, receives, removes, is the user's
 *    own, and what changes in it is read back. Only a service that really does all of these.
 */
data class PlaylistRole(val noGive: Why?, val noReceive: Why?, val noRemove: Why?, val noExact: Why?, val noEqual: Why?) {
    val gives: Boolean get() = noGive == null
    val receives: Boolean get() = noReceive == null
    val removes: Boolean get() = noRemove == null
    val exact: Boolean get() = noExact == null
    val equal: Boolean get() = noEqual == null
}

/**
 * The one rule of what [playlistId] on [provider] can do in a multi sync: for the app's pickers,
 * Desktop/Docker's forms, the API and the engine's own guards ([com.xlollx.songport.shared.NwayEdit]).
 * It never asks the service anything.
 *
 * [playlistId] null: a playlist still to be made there. [env] null: the service's own facts only,
 * nothing of the account. [owned]: the user's own playlist ([Playlist.ownedByMe]); null when nobody
 * asked, which decides nothing: a "no" is said only for what is known.
 */
fun roleOf(provider: MusicProvider, playlistId: String?, env: Env? = null, owned: Boolean? = null): PlaylistRole {
    val liked = playlistId == MusicProvider.LIKED_ID
    if (MusicProvider.isLibrary(playlistId) && !liked) return Why.NOT_A_PLAYLIST.let { PlaylistRole(it, it, it, it, it) }
    val limits = env?.let { runCatching { provider.limits(it, playlistId) }.getOrNull() } ?: PlaylistLimits.NONE
    fun offered(asTarget: Boolean) = !liked ||
        (provider.supportsLibrary(MusicProvider.LIKED_ID, asTarget) && Features.libraryOffered(provider, MusicProvider.LIKED_ID, asTarget))
    val noGive = when {
        !offered(asTarget = false) -> Why.LIST_NOT_READABLE
        liked && !provider.listsEveryLike -> Why.LIKES_NOT_ALL_LISTED
        else -> null
    }
    val noReceive = when {
        !provider.canWrite || provider.linkOnly -> Why.READ_ONLY_SERVICE
        !offered(asTarget = true) -> Why.LIST_NOT_WRITABLE
        !liked && owned == false -> Why.NOT_YOURS
        else -> limits.write
    }
    val noRemove = noReceive ?: if (provider.canRemoveTracks) limits.remove else Why.CANNOT_REMOVE
    return PlaylistRole(
        noGive = noGive,
        noReceive = noReceive,
        noRemove = noRemove,
        noExact = noReceive ?: if (liked) Why.LIKES_WOULD_GO else noRemove,
        noEqual = noGive ?: noRemove ?: limits.readBack ?: if (liked && !provider.likesComeWhole) Why.LIKES_NOT_COUNTED else null,
    )
}

/** [roleOf] for a playlist as its service lists it: whose it is is known. */
fun roleOf(env: Env, provider: MusicProvider, playlist: Playlist): PlaylistRole = roleOf(provider, playlist.id, env, playlist.ownedByMe)

/**
 * What [provider] can do with the best of its lists, a playlist of the user's or Liked songs: which
 * services a picker shows at all. Which list then can is [roleOf]'s to say.
 */
fun serviceRole(env: Env, provider: MusicProvider): PlaylistRole {
    val list = roleOf(provider, null, env)
    val liked = roleOf(provider, MusicProvider.LIKED_ID, env)
    // Of the two, the one that can do more says why it cannot do the rest.
    fun can(r: PlaylistRole) = listOf(r.noGive, r.noReceive, r.noRemove, r.noEqual).count { it == null }
    val (most, least) = if (can(liked) > can(list)) liked to list else list to liked
    fun best(why: (PlaylistRole) -> Why?): Why? = why(most)?.takeIf { why(least) != null }
    return PlaylistRole(best { it.noGive }, best { it.noReceive }, best { it.noRemove }, best { it.noExact }, best { it.noEqual })
}
