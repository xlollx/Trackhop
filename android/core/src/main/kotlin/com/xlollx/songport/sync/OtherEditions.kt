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
    /**
     * Qobuz's answer to an addition of a track it does not offer (in the account's country, or no
     * longer): "You must pass at least one parameter when using an IN() condition".
     */
    fun notOffered(message: String?): Boolean = message?.contains("IN() condition") == true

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
     * playable first, at most [MAX_ALBUMS]. [own], the album of the id refused, comes after all the
     * others (the one least likely to play), but is still read when there is room.
     */
    fun pick(source: Track, albums: List<Track>, own: String? = null): List<Track> {
        if (source.album.isBlank()) return emptyList()
        val wanted = Matcher.normalizeAlbum(source.album)
        return albums.asSequence()
            .filter { it.id.isNotBlank() && it.available != false && Matcher.sameAlbum(source.album, it.title) }
            .filter { source.artists.isEmpty() || it.artists.isEmpty() || Matcher.artistScore(source.artists, it.artists) >= 0.7 }
            .distinctBy { it.id }
            .sortedWith(compareBy({ own != null && it.id == own }, { Matcher.normalizeAlbum(it.title) != wanted }, { it.available != true }))
            .take(MAX_ALBUMS).toList()
    }

    /**
     * What a look at the other editions gave: the playable songs found ([songs]), those the albums
     * read list but Qobuz does not stream ([unplayable]), and, for the log, what each step gave
     * ([said]: the service's own steps, then the albums kept and read).
     */
    class Found(val songs: List<Track>, val said: String, val unplayable: List<Track> = emptyList()) {
        companion object { val NONE = Found(emptyList(), "") }
    }

    /**
     * The playable songs of [source]'s other editions among [albums], each album read by [read]. An
     * album that fails to read is passed over; all of them failing, the first failure is thrown.
     * [said]: what the service's steps gave, carried into [Found.said]. [own]: as in [pick].
     */
    suspend fun songs(source: Track, albums: List<Track>, said: String = "", own: String? = null, read: suspend (String) -> List<Track>): Found {
        val picked = pick(source, albums, own)
        var failure: Exception? = null
        var read1 = false
        var listed = 0
        val out = ArrayList<Track>()
        val off = ArrayList<Track>()
        for (a in picked) {
            val tracks = try { read(a.id).also { read1 = true } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { if (failure == null) failure = e; continue }
            listed += tracks.size
            val songs = tracks.filter { it.kind.isEmpty() }.map { if (it.album.isBlank()) it.copy(album = a.title) else it }
            out += songs.filter { it.available != false }
            off += songs.filter { it.available == false }
        }
        if (!read1) failure?.let { throw it }
        val songs = out.distinctBy { it.id }
        val steps = listOfNotNull(said.ifBlank { null }, "${albums.size} listed, ${picked.size} of the same name read" +
            (if (picked.isEmpty()) "" else " (${picked.joinToString(",") { it.id }})") + ", $listed songs on them, ${songs.size} streamed")
        return Found(songs, steps.joinToString("; "), off.distinctBy { it.id })
    }
}
