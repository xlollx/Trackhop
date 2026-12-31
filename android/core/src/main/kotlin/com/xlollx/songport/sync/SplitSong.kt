package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * Whether one song is several tracks of another service: "A / B" there, "A" and "B" here, one after the other on their
 * album ([SongParts]). Every one of these holds, or it is not said: the title is two to four titles joined by a slash with a
 * space on each side; each is the title of a track by the same artist and in the same version; those are on one album,
 * where it is numbered in a row and in the title's order; their lengths add up to the song's; and the song is not there as
 * one track. Never told from a dash, "&", "+", a comma or a slash inside a word.
 */
object SplitSong {
    /** [tracks] in the title's order. [numbered]: their places on the album say so too, not only their names and lengths. */
    data class Split(val tracks: List<Track>, val numbered: Boolean)

    /** The titles that [title] joins, in order; none where it is one title. */
    fun titles(title: String): List<String> = title.split(" / ").map { it.trim() }.let { l -> if (l.size in 2..SongParts.MAX && l.none { it.isEmpty() }) l else emptyList() }

    private fun same(a: String, b: String) = Matcher.normalizeTitle(a).let { it.isNotEmpty() && it == Matcher.normalizeTitle(b) } && Matcher.allMarkers(a) == Matcher.allMarkers(b)

    /** Whether [song] is by its title one of those that [longer], by the same artist, joins. */
    fun isPart(song: Track, longer: Track): Boolean =
        longer.kind.isEmpty() && titles(longer.title).any { same(it, song.title) } && Matcher.artistScore(song.artists, longer.artists) >= SAME_ARTIST

    /** The tracks among [found] that together are [one], or null. */
    fun of(one: Track, found: Collection<Track>): Split? {
        val titles = titles(one.title)
        if (titles.isEmpty() || one.kind.isNotEmpty() || one.durationMs <= 0 || one.artists.isEmpty()) return null
        // Two titles that read the same ("X / X (feat. Y)") cannot say which track is which.
        if (titles.distinctBy(Matcher::normalizeTitle).size < titles.size) return null
        val theirs = found.filter { it.kind.isEmpty() && it.id.isNotBlank() && Matcher.artistScore(one.artists, it.artists) >= SAME_ARTIST }.distinctBy { it.id }
        if (theirs.any { same(it.title, one.title) }) return null
        val live = Matcher.albumIsLive(one.album)
        return theirs.filter { it.durationMs > 0 && it.album.isNotBlank() && (one.album.isBlank() || Matcher.albumIsLive(it.album) == live) }
            .groupBy { Matcher.normalizeAlbum(it.album) }.values
            .sortedByDescending { Matcher.sameAlbum(one.album, it.first().album) }
            .firstNotNullOfOrNull { album -> onAlbum(one, titles, album) }
    }

    /** Whether tracks as long as [parts] add up to a song of [ms]; never where a length is not known. */
    fun addUp(ms: Long, parts: List<Long>) = ms > 0 && parts.all { it > 0 } && kotlin.math.abs(parts.sum() - ms) <= SLACK_MS + JOIN_MS * (parts.size - 1)

    private fun onAlbum(one: Track, titles: List<String>, album: List<Track>): Split? {
        val named = titles.map { t -> album.filter { same(it.title, t) } }
        if (named.any { it.isEmpty() }) return null
        return named.first().firstNotNullOfOrNull { first ->
            val numbered = named.all { l -> l.all { it.trackNo > 0 } }
            val rest = named.drop(1).mapIndexed { i, l -> l.firstOrNull { !numbered || it.trackNo == first.trackNo + i + 1 && maxOf(it.discNo, 1) == maxOf(first.discNo, 1) } }
            val tracks = listOf(first) + rest.filterNotNull()
            val whole = tracks.size == titles.size && tracks.distinctBy { it.id }.size == tracks.size &&
                addUp(one.durationMs, tracks.map { it.durationMs })
            if (whole) Split(tracks, numbered) else null
        }
    }

    /** More than [Matcher.artistScore] gives to a name inside another ("Air" in "Airbourne"). */
    private const val SAME_ARTIST = 0.95
    private const val SLACK_MS = 2_000L
    /** Each join may hold a little silence, or lose it. */
    private const val JOIN_MS = 1_000L
}
