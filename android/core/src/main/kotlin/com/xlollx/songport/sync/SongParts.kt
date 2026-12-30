package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import kotlinx.serialization.Serializable

/**
 * One of the tracks that together are one song of another service ("A / B" there, "A" and "B" here), with its
 * own names: a personal server that numbers its songs anew leaves them to find it by. [id] is blank while that
 * server has no such track.
 */
@Serializable
data class SongPart(val id: String, val title: String = "", val artist: String = "", val album: String = "", val ms: Long = 0) {
    fun track() = Track(id = id, title = title, artists = if (artist.isBlank()) emptyList() else listOf(artist), album = album, durationMs = ms)

    companion object {
        fun of(t: Track) = SongPart(t.id, t.title, t.artistLine, t.album, t.durationMs)
    }
}

/**
 * One song that is several tracks on another service. The person says it in the review, and it is kept with
 * their choice ([ReviewDecision.tracks]), the first track where a match has always been: a version before 2.6.0
 * reads the same files and sees that first track as the song's match.
 */
object SongParts {
    /** The most tracks one song may be. */
    const val MAX = 4

    /** The tracks of the choice [c]; none where it is one track, or its saved match ([match]) has become another song: not one the engine found by itself ([auto]), which a person's word beats. */
    private fun of(c: ReviewDecision?, match: String?, auto: String?): List<SongPart> =
        if (c == null || c.kind == DecisionKind.IGNORE || c.tracks.size < 2 || match != null && match != c.tracks.first().id && auto?.substringAfter('|') != match) emptyList() else c.tracks

    /** The tracks that the song under [key] ([FileStore.cacheKey]) is, in order; none where it is one track, or not matched. */
    fun of(d: StoreData, key: String): List<SongPart> = of(d.reviewDecisions[key], d.matchCache[key], d.autoMatches[key])

    /** Every song of [srcProvider] that is several tracks on [dstKey] ([FileStore.matchTarget]), by its id. */
    fun between(d: StoreData, srcProvider: String, dstKey: String): Map<String, List<SongPart>> {
        val start = FileStore.family(srcProvider) + ":"
        val end = ">" + FileStore.family(dstKey)
        val out = LinkedHashMap<String, List<SongPart>>()
        for ((k, c) in d.reviewDecisions) {
            if (c.tracks.size < 2 || k.length <= start.length + end.length || !k.startsWith(start) || !k.endsWith(end)) continue
            of(c, d.matchCache[k], d.autoMatches[k]).ifEmpty { null }?.let { out[k.substring(start.length, k.length - end.length)] = it }
        }
        return out
    }

    /** [d] with the first track as the match of each such song again, where a match the engine found by itself had its place (after a restore). Only those under [keys], where given. */
    fun healed(d: StoreData, keys: Set<String>? = null): StoreData {
        val first = d.reviewDecisions.filter { (k, _) -> d.matchCache[k] != null && (keys == null || k in keys) }.mapNotNull { (k, _) -> of(d, k).firstOrNull()?.id?.takeIf { it.isNotBlank() && it != d.matchCache[k] }?.let { k to it } }.toMap()
        return if (first.isEmpty()) d else d.copy(matchCache = d.matchCache + first, autoMatches = d.autoMatches - first.keys)
    }

    /** Whether a track is the recording [p] is, under another id: not only its title and artist, its album and length too. */
    fun same(p: SongPart, t: Track) = Wanted.titleKey(p.track()) == Wanted.titleKey(t) && SplitSong.addUp(t.durationMs, listOf(p.ms)) && Matcher.sameAlbum(p.album, t.album)

    /** Whether a song [s] of the same title and artist is the recording that these [parts] are: they add up to its length, and neither is a live album's alone. */
    fun fit(s: Track, parts: List<SongPart>) = SplitSong.addUp(s.durationMs, parts.map { it.ms }) &&
        (s.album.isBlank() || parts.all { it.album.isBlank() || Matcher.albumIsLive(it.album) == Matcher.albumIsLive(s.album) })

    /** Whether a song of [job] may be several tracks: songs between two services, not albums, artists or ratings. */
    fun offered(job: SyncJob): Boolean = !job.starsOnly && job.source.provider != job.target.provider && '#' !in FileStore.matchTarget(job.target.provider, job.target.playlistId)

    /** [parts] as the one song they are, to show: "A + B", with the lengths added up. */
    fun joined(parts: List<SongPart>): Track = parts.first().track().copy(
        title = parts.joinToString(" + ") { it.title.ifBlank { it.id } }, durationMs = if (parts.all { it.ms > 0 }) parts.sumOf { it.ms } else 0,
        album = parts.map { it.album }.distinct().singleOrNull().orEmpty(),
    )

    /** What a choice for these [tracks] keeps, in their order: nothing for one track. A person's tick boxes may name one twice. */
    fun chosen(tracks: List<Track>): List<SongPart> = tracks.distinctBy { it.id }.let { if (it.size < 2) emptyList() else it.map(SongPart::of) }

    /**
     * As [chosen], and one track says so too, by its id: a version before 2.6.0 cannot write that, so a newer choice of one
     * track made here is told from its word on the first of several ([ReviewDecisions.wins]).
     */
    fun said(tracks: List<Track>): List<SongPart> = chosen(tracks).ifEmpty { tracks.take(1).map { SongPart(it.id) } }

    /**
     * [c], about to take the place of [before]. "It is right" said of a song that is several tracks says it of all of
     * them; its first track chosen alone is marked so ([ReviewDecision.tracks] with that one), or the word of a
     * version that knows one track only could not be told from it.
     */
    fun after(before: ReviewDecision?, c: ReviewDecision): ReviewDecision = when {
        before == null || before.tracks.size < 2 || c.tracks.isNotEmpty() || c.kind == DecisionKind.IGNORE -> c
        c.kind == DecisionKind.KEEP && before.tracks.any { it.id == c.track } -> before.copy(at = c.at)
        c.track == before.tracks.first().id -> c.copy(tracks = before.tracks.take(1))
        else -> c
    }

    /** [entries] (matches the engine found or used again) with a song's first track for any of its tracks: the one kept in the saved matches. */
    fun firsts(d: StoreData, entries: Map<String, String>): Map<String, String> {
        if (entries.none { (k, _) -> (d.reviewDecisions[k]?.tracks?.size ?: 0) > 1 }) return entries
        val out = HashMap<String, String>(entries.size * 4 / 3 + 1)
        for ((k, v) in entries) {
            val tracks = of(d, k)
            if (tracks.none { it.id == v }) out[k] = v else tracks.first().id.takeIf { it.isNotBlank() }?.let { out[k] = it }
        }
        return out
    }

    /** [c] without the ids of [lost] (null: any): the names stay, to find those tracks by. */
    fun without(c: ReviewDecision, lost: Set<String>?): ReviewDecision {
        val left = c.tracks.map { if (lost == null || it.id in lost) it.copy(id = "") else it }
        return c.copy(track = left.first().id, tracks = left)
    }
}
