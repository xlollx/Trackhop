package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.serialization.Serializable

/**
 * What the user leaves out of the figures of their listening (children's songs, sleep sounds): a song, an artist with
 * every song of theirs, or every Christmas song ([Christmas]). It changes Hopback, the lifetime stats' lists, their pictures and the playlists made from them;
 * nothing on any service. Kept in the settings, so in a backup too.
 */
object HopbackLeftOut {
    /** The one [Entry.group] there is. */
    const val CHRISTMAS = "christmas"

    /** A song ([title] of [artist], whatever release it is on), the whole [artist] when [title] is empty, or a [group] of songs, alone. */
    @Serializable
    data class Entry(val artist: String, val title: String = "", val group: String = "") {
        val key: String get() = if (group.isNotEmpty()) "#$group" else if (title.isEmpty()) artistKey(artist) else songKey(artist, title)
        /** Names it in the page's forms, the API and the command line. */
        val id: String get() = key.hashCode().toUInt().toString(16).padStart(8, '0')
    }

    // The whole name: "Earth, Wind & Fire" is not every "Earth".
    private fun artistKey(name: String) = Matcher.normalizeArtist(name).ifEmpty { name.trim().lowercase() }
    /** Its title says the version: the row the user pointed at does not know its album. */
    private fun songKey(artist: String, title: String) = OneSong.name(artist, title) + "|" + OneSong.version(title).sorted().joinToString(",")

    /** The entries' names, worked out once for a list of songs. */
    class Rule(entries: List<Entry>) {
        private val artists = entries.filter { it.group.isEmpty() && it.title.isEmpty() }.mapTo(HashSet()) { it.key }
        private val songs = entries.filter { it.group.isEmpty() && it.title.isNotEmpty() }.mapTo(HashSet()) { it.key }
        private val christmas = entries.any { it.group == CHRISTMAS }
        val none: Boolean get() = artists.isEmpty() && songs.isEmpty() && !christmas
        fun artist(name: String): Boolean = artists.isNotEmpty() && artistKey(name) in artists
        fun song(artist: String, title: String): Boolean = artist(artist) || (songs.isNotEmpty() && songKey(artist, title) in songs) || (christmas && Christmas.named(title))
        fun song(t: Track): Boolean = song(OneSong.artist(t), t.title) || (christmas && Christmas.about(t))
    }

    fun list(env: Env): List<Entry> = env.store.data.settings.hopbackLeftOut
    fun rule(env: Env): Rule = Rule(list(env))

    /** To be offered as a whole: one of [songs] (titles) is a Christmas song, and they are not left out yet. */
    fun offersChristmas(env: Env, songs: Collection<String>): Boolean = list(env).none { it.group == CHRISTMAS } && songs.any(Christmas::named)

    /** Leaves [e] out, or puts back the one named [id], in the Hopbacks already made too. False when that is how it was. */
    fun leaveOut(env: Env, e: Entry): Boolean = (e.artist.isNotBlank() || e.group == CHRISTMAS) && change(env) { l -> if (l.any { it.key == e.key }) l else l + e }
    fun putBack(env: Env, id: String): Boolean = change(env) { l -> l.filter { it.id != id } }

    private fun change(env: Env, edit: (List<Entry>) -> List<Entry>): Boolean {
        val was = list(env)
        if (edit(was) == was) return false
        env.store.updateSettings { it.copy(hopbackLeftOut = edit(it.hopbackLeftOut)) }
        HopbackMonth.redo(env)
        env.log("hopback", "${list(env).size} entries left out")
        return true
    }

    /**
     * [r] with each song once ([OneSong]) and without what [rule] leaves out. The plays of what goes are taken off the
     * total and off the artist's; how many different songs or artists there were is said only while it can still be told;
     * and the month before is not compared any more, since nobody says how much of it was theirs.
     */
    fun report(r: Listening.Report, rule: Rule): Listening.Report {
        val all = OneSong.of(r)
        if (rule.none) return all
        val songs = all.tracks.filter { rule.song(it.track) }
        val artists = all.artists.filter { rule.artist(it.name) }
        if (songs.isEmpty() && artists.isEmpty()) return all
        // A song of an artist who goes is in that artist's plays already.
        val counted = artists.mapTo(HashSet()) { artistKey(it.name) }
        val alone = songs.filter { artistKey(OneSong.artist(it.track)) !in counted }
        val off = alone.groupBy { artistKey(OneSong.artist(it.track)) }.mapValues { (_, l) -> l.sumOf { it.plays } }
        val rest = (all.artists - artists.toSet()).mapNotNull { a ->
            val less = off[artistKey(a.name)] ?: return@mapNotNull a
            // Nothing else of theirs was played: the artist goes too.
            a.copy(plays = (a.plays - less).coerceAtLeast(0)).takeIf { it.plays > 0 || a.plays == 0 }
        }
        val left = all.tracks - songs.toSet()
        val whole = all.totalTracks <= all.tracks.size
        // How many songs an artist had is told only where every song is listed.
        val onlySongs = artists.isEmpty() && songs.none { rule.artist(OneSong.artist(it.track)) }
        return all.copy(
            tracks = left, artists = if (rest.any { it.plays > 0 }) rest.sortedByDescending { it.plays } else rest,
            totalTracks = if (all.totalTracks == 0) 0 else if (whole) left.size else (all.totalTracks - songs.size).coerceAtLeast(left.size),
            totalArtists = if (all.totalArtists == 0) 0 else (all.totalArtists - (all.artists.size - rest.size)).coerceAtLeast(rest.size),
            totalPlays = (all.totalPlays - artists.sumOf { it.plays } - alone.sumOf { it.plays }).coerceAtLeast(0),
            countsExact = all.countsExact && (whole || onlySongs), playsBefore = 0, topBefore = "",
        )
    }

    /** [w] without what [rule] leaves out, where only its figures are there: the rows go, nothing takes their place until a new one is made. */
    fun without(w: Wrapped.Saved, rule: Rule): Wrapped.Saved {
        if (rule.none) return w
        fun Wrapped.Song?.stays() = this?.takeUnless { rule.song(it.artist, it.title) }
        return w.copy(
            topArtists = w.topArtists.filterNot { rule.artist(it.name) }, topTracks = w.topTracks.filter { it.stays() != null },
            oldest = w.oldest.stays(), newest = w.newest.stays(),
            discovery = w.discovery?.takeUnless(rule::artist) ?: w.discoveries.firstOrNull { !rule.artist(it) }, discoveries = w.discoveries.filterNot(rule::artist),
        )
    }

    /** The lifetime stats' lists without what is left out; their sums are the file's, and stay. */
    fun stats(s: ListeningExport.Stats, rule: Rule): ListeningExport.Stats = if (rule.none) s else s.copy(
        topArtists = s.topArtists.filterNot { rule.artist(it.name) }, topTracks = s.topTracks.filterNot { rule.song(it.artist, it.title) },
        years = s.years.map { y -> y.copy(song = y.song?.takeUnless { rule.song(it.artist, it.title) }, artist = y.artist.takeUnless(rule::artist).orEmpty()) },
    )
}
