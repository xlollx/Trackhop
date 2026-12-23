package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A playlist read fresh, and whether it was given whole: what may be written from. Where a sync can go on
 * with a listing a little short, and hold its removals, what puts songs back can not: each song the
 * service forgot to list would go in a second time.
 *
 * Asked twice when the count and the listing differ at all. The same few songs apart both times (a
 * couple, or 2%: [answeredShort]) is how that service counts; anything else is a listing not to trust.
 */
internal class WholeListing private constructor(
    val tracks: List<Track>,
    /** The service's own entry for it; null for a library section, a playlist followed by its link, or one that is [gone]. */
    val entry: Playlist?,
    val gone: Boolean,
    /** How many songs the service counts when it did not give them all (or gave some twice); 0: whole. */
    val shortOf: Int,
    /** No songs, twice, from a service that does not say how many there are: true or not, nobody can tell. */
    val unsure: Boolean,
) {
    val whole: Boolean get() = !gone && shortOf == 0 && !unsure

    companion object {
        suspend fun read(env: Env, provider: MusicProvider, playlistId: String): WholeListing =
            withContext(MusicProvider.FreshRead) { read(env, provider, playlistId) { provider.playlists(env) } }

        /** The same, first with what the connector keeps, and only asked again fresh. [lists]: the account's playlists, null when they cannot be read now. */
        suspend fun read(env: Env, provider: MusicProvider, playlistId: String, lists: suspend () -> List<Playlist>?): WholeListing {
            val library = MusicProvider.isLibrary(playlistId)
            suspend fun count(entry: Playlist?): Int =
                if (playlistId == MusicProvider.LIKED_ID) runCatching { provider.likedCount(env) }.getOrNull()?.let { it.total - it.skipped.size } ?: -1
                else entry?.trackCount ?: -1

            val all = if (library) null else lists()
            var entry = all?.firstOrNull { it.id == playlistId }
            // Not among the account's own: one read by its link is there all the same.
            val byLink = !library && all != null && entry == null
            if (byLink && !provider.requiresAuth) return WholeListing(emptyList(), null, true, 0, false)
            var tracks = try {
                provider.tracks(env, playlistId)
            } catch (e: ProviderException) {
                if (byLink) return WholeListing(emptyList(), null, true, 0, false)
                throw e
            }
            if (byLink && tracks.isEmpty()) return WholeListing(emptyList(), null, true, 0, false)
            var declared = count(entry)
            fun missing() = maxOf(provider.leftOut(playlistId), if (declared < 0) 0 else declared - provider.unlisted(playlistId) - tracks.size)
            /** A page given twice: more songs than there are, the same ones again. */
            fun twice() = if (declared < 0) 0 else minOf(tracks.size - declared, tracks.size - tracks.distinctBy { it.itemId ?: it.id }.size)
            fun suspect() = missing() > 0 || twice() > 0 || (declared < 0 && tracks.isEmpty())
            if (!suspect()) return WholeListing(tracks, entry, false, 0, false)

            env.log("history", "${entry?.name ?: playlistId}: ${provider.displayName} gave ${tracks.size} of $declared songs: reading it again")
            delay(shrinkRereadMs)
            val first = tracks.map { it.id }
            withContext(MusicProvider.FreshRead) {
                if (!library) entry = runCatching { provider.playlists(env) }.getOrNull()?.firstOrNull { it.id == playlistId } ?: entry
                tracks = provider.tracks(env, playlistId)
                declared = count(entry)
            }
            val steady = tracks.map { it.id } == first
            val off = maxOf(missing(), twice())
            val short = off > 0 && !(steady && !answeredShort(tracks.size + off, tracks.size))
            return WholeListing(tracks, entry, false, if (short) maxOf(declared, tracks.size + missing(), 1) else 0, declared < 0 && tracks.isEmpty())
        }
    }
}
