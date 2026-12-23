package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.CancellationException

/**
 * A Hopback of libraries: what is read of each service chosen ([Wrapped.LibraryPick]), the same in the app
 * (LibraryReader) and on the server (ServerWrapped). Only the playlists the user made are offered and read,
 * never those they follow, with the liked songs as an entry of their own.
 */
object HopbackLibrary {
    /** Lists read per service at most, the liked songs among them: enough for a portrait, without hours of reading. */
    const val MAX_PLAYLISTS = 60

    /** What a service offers a Hopback: its liked songs (null where it has none) and the playlists the user made there. */
    data class Shelf(val liked: Playlist?, val playlists: List<Playlist>)

    /** [p]'s [Shelf], read from the service (one call for its playlists). */
    suspend fun shelf(env: Env, p: MusicProvider): Shelf = Shelf(
        p.libraryEntries(env, asTarget = false).firstOrNull { it.id == MusicProvider.LIKED_ID },
        p.playlists(env).filter { it.ownedByMe },
    )

    /**
     * The lists to read for [pick] on [shelf]: the liked songs first (when picked), then every playlist ([Wrapped.LibraryPick.all])
     * or those picked, in the service's order; at most [max] of them, the limit applying to the selection. No pick: all of it.
     */
    fun toRead(shelf: Shelf, pick: Wrapped.LibraryPick?, max: Int = MAX_PLAYLISTS): List<Playlist> {
        val p = pick ?: Wrapped.LibraryPick("")
        val ids = p.playlists.toHashSet()
        val lists = if (p.all) shelf.playlists else shelf.playlists.filter { it.id in ids }
        return (listOfNotNull(shelf.liked?.takeIf { p.liked }) + lists).take(max)
    }

    /** The songs read from some lists, with how many of those could not be read ([unread]) and the first failure ([error]). */
    class Read(val tracks: List<Track>, val unread: Int = 0, val error: Exception? = null) {
        /** This, or the failure when it left no song at all: nothing read is not an empty library. */
        fun orThrow(): Read = if (tracks.isEmpty() && error != null) throw error else this
    }

    /**
     * The songs of [lists], each read by [read]; [onProgress] gets (lists read, lists to read). A list that cannot
     * be read doesn't stop the others: it is counted, for the page to say so ([Read]).
     */
    suspend fun read(lists: List<Playlist>, onProgress: (Int, Int) -> Unit = { _, _ -> }, read: suspend (Playlist) -> List<Track>): Read {
        val out = ArrayList<Track>()
        var unread = 0
        var error: Exception? = null
        lists.forEachIndexed { i, pl ->
            onProgress(i, lists.size)
            try { out += read(pl) } catch (e: CancellationException) { throw e } catch (e: Exception) { unread++; if (error == null) error = e }
        }
        onProgress(lists.size, lists.size)
        return Read(out, unread, error)
    }

    /** What a Hopback keeps of [pick] read on [shelf], under the service's [name]: how many playlists (or all) and the liked songs or not. */
    fun kept(name: String, shelf: Shelf, pick: Wrapped.LibraryPick?): Wrapped.Library {
        val p = pick ?: return Wrapped.Library(name)
        val ids = p.playlists.toHashSet()
        return Wrapped.Library(
            name,
            if (p.all) Wrapped.ALL_PLAYLISTS else shelf.playlists.count { it.id in ids },
            // A service without liked songs has none to leave out.
            p.liked || shelf.liked == null,
        )
    }

    /** The most songs a choice can bring ([upTo]): [songs], plus the liked songs when they are read and their count is not told. */
    data class Total(val songs: Int, val plusLiked: Boolean)

    /**
     * The most songs [pick] can bring on [shelf], from the services' own counts ("Up to 1,654 songs"): songs in two
     * playlists count once in the Hopback, so it is an upper bound. Null when a playlist read does not say its count;
     * liked songs without a count are said apart ([Total.plusLiked]).
     */
    fun upTo(shelf: Shelf, pick: Wrapped.LibraryPick?): Total? {
        val lists = toRead(shelf, pick)
        val liked = lists.firstOrNull { it.id == MusicProvider.LIKED_ID }
        val playlists = lists.filter { it.id != MusicProvider.LIKED_ID }
        if (playlists.any { it.trackCount < 0 }) return null
        val likedKnown = liked?.trackCount?.takeIf { it >= 0 }
        return Total(playlists.sumOf { it.trackCount } + (likedKnown ?: 0), liked != null && likedKnown == null)
    }
}
