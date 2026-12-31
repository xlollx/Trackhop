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
 *
 * Some services do not say how many songs there are (Apple Music, Synology, Lyrion, Mopidy), and any may
 * fail to when its playlists cannot be read now. Then the last size known tells: fewer songs than that are
 * asked for again, and believed only when two answers running hold the same ones.
 *
 * To say what a playlist holds, and what it lacks. A write that sends the whole list starts from [WholeList].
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
    /** Songs it counts and never lists, few and the same ones twice: [whole] all the same, for what is only added. */
    val off: Int = 0,
) {
    val whole: Boolean get() = !gone && shortOf == 0 && !unsure

    companion object {
        /**
         * [known]: how many songs it had the last time it was read whole; 0: never. [certain]: songs are about
         * to be added to it, so that without a count two answers alike are asked for whatever its size.
         */
        suspend fun read(env: Env, provider: MusicProvider, playlistId: String, known: Int, certain: Boolean = false): WholeListing =
            withContext(MusicProvider.FreshRead) { read(env, provider, playlistId, known, certain) { provider.playlists(env) } }

        /** The same, first with what the connector keeps, and only asked again fresh. [lists]: the account's playlists, null when they cannot be read now. */
        suspend fun read(env: Env, provider: MusicProvider, playlistId: String, known: Int, certain: Boolean = false, lists: suspend () -> List<Playlist>?): WholeListing {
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
            fun suspect() = missing() > 0 || twice() > 0 || (declared < 0 && (tracks.isEmpty() || tracks.size < known || (all == null && !library) || certain))
            if (!suspect()) return WholeListing(tracks, entry, false, 0, false)

            env.log("history", "${entry?.name ?: playlistId}: ${provider.displayName} gave ${tracks.size} of ${if (declared < 0) known else declared} songs: reading it again")
            var before = tracks.map { it.id }
            var most = maxOf(known, tracks.size)
            var steady = false
            var alike = false
            for (n in 1..2) {
                delay(shrinkRereadMs)
                withContext(MusicProvider.FreshRead) {
                    if (!library) entry = runCatching { provider.playlists(env) }.getOrNull()?.firstOrNull { it.id == playlistId } ?: entry
                    tracks = provider.tracks(env, playlistId)
                    declared = count(entry)
                }
                val ids = tracks.map { it.id }
                steady = ids == before
                alike = steady || ids.sorted() == before.sorted()
                before = ids
                // A count and two readings say it; without a count, two that hold the same songs, or one with all it had.
                if (declared >= 0 || alike || (!certain && tracks.size >= most)) break
                most = maxOf(most, tracks.size)
            }
            val off = maxOf(missing(), twice())
            val short = off > 0 && !(steady && !answeredShort(tracks.size + off, tracks.size))
            val unlike = declared < 0 && tracks.isNotEmpty() && !alike && (certain || tracks.size < most)
            return WholeListing(
                tracks, entry, false,
                if (short) maxOf(declared, tracks.size + missing(), 1) else if (unlike) maxOf(most, tracks.size + 1) else 0,
                declared < 0 && tracks.isEmpty(),
                missing().coerceAtLeast(0),
            )
        }
    }
}
