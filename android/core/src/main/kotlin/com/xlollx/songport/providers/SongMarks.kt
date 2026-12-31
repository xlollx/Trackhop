package com.xlollx.songport.providers

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env

/**
 * A home server that keeps the user's own stars and play counts on its songs, for carrying them to
 * another one ([com.xlollx.songport.sync.MarksCopy]). Reading asks for the whole library, with what
 * its listing already carries. A play count is set only where the server's own API has a call that sets
 * one ([setsPlays]); counting plays that never happened is no way to do it.
 */
interface SongMarks {
    /** A song (or an album, [Track.kind]) with the user's stars, 0 (none) to 5, and the plays counted. */
    data class Marked(val track: Track, val stars: Int, val plays: Int)

    /** False where the connector shares the code but its server lists neither (Funkwhale). */
    val keepsMarks: Boolean get() = true
    val setsStars: Boolean get() = false
    val setsPlays: Boolean get() = false

    /** The server keeps the stars but its own apps show none (Jellyfin): said before they are written. */
    val starsUnseen: Boolean get() = false

    /** Every song of the library; [onProgress] gets the songs read so far. */
    suspend fun markedSongs(ctx: Env, onProgress: (Int) -> Unit = {}): List<Marked>

    /** Every album of the library, for its stars. */
    suspend fun markedAlbums(ctx: Env): List<Marked>

    /** The song or [album] [id] as the server has it at this moment. */
    suspend fun marked(ctx: Env, id: String, album: Boolean): Marked

    /** Sets the stars (1..5) of a song or an album, whatever it had: who asks has seen what goes. Only with [setsStars]. */
    suspend fun markStars(ctx: Env, id: String, stars: Int)

    /** Sets a song's play count. Only with [setsPlays]. */
    suspend fun markPlays(ctx: Env, id: String, plays: Int) { throw UnsupportedOperationException("play counts cannot be set") }

    companion object {
        fun of(p: MusicProvider?): SongMarks? = (p as? SongMarks)?.takeIf { it.keepsMarks }

        /** A listing read [size] at a time until a page comes short. */
        internal suspend fun paged(size: Int, onProgress: (Int) -> Unit, page: suspend (start: Int) -> List<Marked?>): List<Marked> {
            val out = LinkedHashMap<String, Marked>()
            var start = 0
            while (true) {
                val p = page(start)
                val before = out.size
                p.forEach { m -> if (m != null) out.putIfAbsent(m.track.id, m) }
                start += p.size
                onProgress(out.size)
                // The same page again: a server that takes no offset.
                if (p.size < size || out.size == before) return out.values.toList()
            }
        }
    }
}
