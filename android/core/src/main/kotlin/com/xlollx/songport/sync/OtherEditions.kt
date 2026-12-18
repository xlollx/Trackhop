package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * The other editions of a song's album on a catalogue ([com.xlollx.songport.providers.MusicProvider.otherEditions]),
 * for a song whose id the catalogue refused and no search finds under another one (Qobuz,
 * 18/12/2026: an edition kept out of the account's country, the only one its track search gives).
 * Of the album rows the service lists ([Track.kind] album), those with [source]'s album and artist,
 * not marked unplayable, at most [MAX_ALBUMS]; their tracks read and the playable ones kept. What
 * comes back is scored against the song by the engine as a search's results are.
 */
object OtherEditions {
    /** Albums read at most for one song: each is one call to the service. */
    const val MAX_ALBUMS = 3

    /** What to search the albums by: the song's artist and its album; null without an album. */
    fun query(source: Track): String? {
        val album = source.album.trim().takeIf { it.isNotEmpty() } ?: return null
        return listOfNotNull(source.artists.firstOrNull()?.let { Matcher.searchArtist(it) }?.takeIf { it.isNotBlank() }, album).joinToString(" ")
    }

    /**
     * Of [albums], [source]'s album under another edition: the same name ([Matcher.sameAlbum]) by
     * the same artist where both say one, never one marked unplayable; the exact name and the
     * playable first, at most [MAX_ALBUMS].
     */
    fun pick(source: Track, albums: List<Track>): List<Track> {
        if (source.album.isBlank()) return emptyList()
        val wanted = Matcher.normalizeAlbum(source.album)
        return albums.asSequence()
            .filter { it.id.isNotBlank() && it.available != false && Matcher.sameAlbum(source.album, it.title) }
            .filter { source.artists.isEmpty() || it.artists.isEmpty() || Matcher.artistScore(source.artists, it.artists) >= 0.7 }
            .distinctBy { it.id }
            .sortedWith(compareBy({ Matcher.normalizeAlbum(it.title) != wanted }, { it.available != true }))
            .take(MAX_ALBUMS).toList()
    }

    /**
     * The playable songs of [source]'s other editions among [albums], each album read by [read]. An
     * album that fails to read is passed over; all of them failing, the first failure is thrown.
     */
    suspend fun songs(source: Track, albums: List<Track>, read: suspend (String) -> List<Track>): List<Track> {
        val picked = pick(source, albums)
        var failure: Exception? = null
        var read1 = false
        val out = ArrayList<Track>()
        for (a in picked) {
            val tracks = try { read(a.id).also { read1 = true } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (failure == null) failure = e; continue }
            out += tracks.filter { it.kind.isEmpty() && it.available != false }.map { if (it.album.isBlank()) it.copy(album = a.title) else it }
        }
        if (!read1) failure?.let { throw it }
        return out.distinctBy { it.id }
    }
}
