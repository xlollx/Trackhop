package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * One song, one row: a service lists the same recording under each of its releases (the single, the album, the deluxe),
 * and the figures of what was played take them as one. The rule is the one that says whether a service changed a song in
 * a playlist ([SongSwaps.sameRecording]), and a version is never its song: a live take, a remix or an acoustic one keeps
 * its own row, also where only the album says that it is live.
 */
object OneSong {
    /** What makes a version another song; a remaster, mono or stereo is the same one. */
    fun version(title: String, album: String = ""): Set<String> =
        (Matcher.versionMarkers(title) - setOf("remaster", "mono", "stereo")).ifEmpty { if (Matcher.albumIsLive(album)) setOf("live") else emptySet() }

    fun artist(t: Track): String = t.artists.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /** A song's name whatever its version: its first artist (of several written as one) and its title. */
    fun name(artist: String, title: String): String =
        (Matcher.primaryArtist(artist) ?: artist).let { a -> Matcher.normalizeArtist(a).ifEmpty { a.trim().lowercase() } } + "|" +
            Matcher.normalizeTitle(title).ifEmpty { title.trim().lowercase() }

    /**
     * [r] with each song once. Where the service counts plays, the plays of its releases added up and the songs in the
     * order of the sums; where it only ranks, the best place any of them had, and no number. A total that was the length of
     * this very list follows it; one the service gave stays as it gave it.
     */
    fun of(r: Listening.Report): Listening.Report {
        class Group(val first: Track, val version: Set<String>) { val all = ArrayList<Listening.Play>() }
        val groups = ArrayList<Group>()
        val byCode = HashMap<String, MutableList<Group>>()
        val byName = HashMap<String, MutableList<Group>>()
        for (p in r.tracks) {
            val t = p.track
            if (t.title.isBlank()) continue
            val version = version(t.title, t.album)
            val name = name(artist(t), t.title)
            val code = t.isrcNorm
            val near = code?.let { byCode[it] }.orEmpty() + byName[name].orEmpty()
            val g = near.firstOrNull { it.version == version && SongSwaps.sameRecording(it.first, t) } ?: Group(t, version).also { groups += it }
            g.all += p
            if (code != null) byCode.getOrPut(code) { ArrayList(1) }.let { if (g !in it) it += g }
            byName.getOrPut(name) { ArrayList(1) }.let { if (g !in it) it += g }
        }
        if (groups.size == r.tracks.size) return r
        val songs = groups.map { g ->
            if (g.all.size == 1) return@map g.all[0]
            // Named and drawn as the release played most (the list's first, where nothing is counted).
            val top = g.all.maxByOrNull { it.plays }!!
            val all = listOf(top) + (g.all - top)
            Listening.Play(
                top.track.copy(
                    year = all.map { it.track.year }.filter { it > 0 }.minOrNull() ?: 0, isrc = top.track.isrc ?: all.firstNotNullOfOrNull { it.track.isrc },
                    durationMs = all.firstOrNull { it.track.durationMs > 0 }?.track?.durationMs ?: 0,
                ),
                g.all.sumOf { it.plays.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), all.firstNotNullOfOrNull { p -> p.cover?.takeIf { it.isNotBlank() } },
            )
        }
        return r.copy(
            tracks = if (songs.any { it.plays > 0 }) songs.sortedByDescending { it.plays } else songs,
            totalTracks = if (r.totalTracks == r.tracks.size) songs.size else r.totalTracks,
        )
    }
}
