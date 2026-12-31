package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import java.security.MessageDigest

/**
 * CSV di playlist. Scrive `title,artist,album,duration_ms,isrc`; in lettura riconosce anche le
 * intestazioni degli export piu' comuni (Exportify, TuneMyMusic, Soundiiz, Apple Music via terze parti).
 */
object CsvCodec {
    internal val HEADER = listOf("title", "artist", "album", "duration_ms", "isrc")

    private val TITLE_KEYS = setOf("title", "trackname", "name", "track", "song", "songname", "tracktitle", "titolo", "brano")
    private val ARTIST_KEYS = setOf("artist", "artists", "artistname", "artistnames", "artista", "artisti", "performer")
    private val ALBUM_KEYS = setOf("album", "albumname", "albumtitle")
    private val DURATION_KEYS = setOf("durationms", "duration", "length", "time", "durata")
    private val ISRC_KEYS = setOf("isrc")
    /** A followed podcast's feed and Apple id: written only when a row has one, so a file of songs stays as it was. */
    private val PODCAST_HEADER = listOf("feed_url", "itunes_id")
    // Only these exact columns (Trackhop's own): a file of songs from elsewhere is read as it always was.
    private val FEED_KEYS = setOf("feedurl")
    private val ITUNES_KEYS = setOf("itunesid")
    /**
     * Star ratings (1..5, empty = none), from an iTunes library: written only when a track has one,
     * and read only from a file Trackhop wrote (its own header first), so any other file reads as it did.
     */
    private val RATING_HEADER = listOf("rating", "album_rating")
    /** The stars iTunes derived for songs nobody rated ([Track.computedRating], #80): as the ratings, only in Trackhop's own files. */
    private const val COMPUTED_HEADER = "computed_rating"
    /** Where each song's file is ([Track.path], #103): written only when a track has one, read only from Trackhop's own files. */
    private const val PATH_HEADER = "path"
    /** The year, genre and composer ([Track.year], [Track.genre], [Track.composer], #92): as the path, only when set, read only from Trackhop's own files. */
    private const val YEAR_HEADER = "year"
    private const val GENRE_HEADER = "genre"
    private const val COMPOSER_HEADER = "composer"

    /**
     * The MusicBrainz recording id ([Track.recordingMbid]): written only when a song has one, named as ListenBrainz names it
     * (its API's `recording_mbid`, MusicBrainz's own canonical data too). Read from any file under that name or those of
     * beets (`mb_trackid`) and of the tags MusicBrainz Picard writes (`musicbrainz_trackid`, which is the recording's id).
     */
    internal const val MBID_HEADER = "recording_mbid"
    internal val MBID_KEYS = listOf("recordingmbid", "musicbrainzrecordingid", "mbtrackid", "musicbrainztrackid")

    /** Each track's page on its service (#150): only in an export given links, so stored files stay as they were. Read back as an unknown column. */
    private const val LINK_HEADER = "track_url"

    /**
     * An export of a service's playlist: the service, each song's exact id there, when it was added and by whom, where
     * the service says ([Track.idOn], [Track.addedAt], [Track.addedBy]). Read back only from Trackhop's own files.
     */
    private const val SERVICE_HEADER = "service"
    private const val ID_HEADER = "track_id"
    private const val ADDED_HEADER = "added_at"
    private const val BY_HEADER = "added_by"

    /** [from]: the service the [tracks] are read from now, whose ids they carry; null for what is kept here (backups, files). */
    fun encode(tracks: List<Track>, link: (Track) -> String? = { null }, from: String? = null): String = buildString {
        val links = tracks.map { link(it)?.takeIf(String::isNotBlank) }
        val linked = links.any { it != null }
        val shows = tracks.any { !it.feedUrl.isNullOrBlank() || !it.itunesId.isNullOrBlank() }
        val rated = tracks.any { it.rating > 0 || it.albumRating > 0 }
        val located = tracks.any { !it.path.isNullOrBlank() }
        val derived = tracks.any { it.computedRating > 0 }
        val dated = tracks.any { it.year > 0 }
        val genres = tracks.any { it.genre.isNotBlank() }
        val composers = tracks.any { it.composer.isNotBlank() }
        fun idOn(t: Track) = if (from != null) t.id.takeIf { it.isNotBlank() }?.let { "$from:$it" } else t.idOn
        val exact = tracks.any { idOn(it) != null }
        val added = exact && tracks.any { it.addedAt > 0 }
        val by = exact && tracks.any { it.addedBy.isNotBlank() }
        val recordings = tracks.any { it.recordingMbid != null }
        append((HEADER + (if (shows) PODCAST_HEADER else emptyList()) + (if (rated) RATING_HEADER else emptyList()) + (if (located) listOf(PATH_HEADER) else emptyList()) + (if (derived) listOf(COMPUTED_HEADER) else emptyList()) +
            (if (dated) listOf(YEAR_HEADER) else emptyList()) + (if (genres) listOf(GENRE_HEADER) else emptyList()) + (if (composers) listOf(COMPOSER_HEADER) else emptyList()) +
            (if (exact) listOf(SERVICE_HEADER, ID_HEADER) else emptyList()) + (if (added) listOf(ADDED_HEADER) else emptyList()) + (if (by) listOf(BY_HEADER) else emptyList()) +
            (if (recordings) listOf(MBID_HEADER) else emptyList()) + (if (linked) listOf(LINK_HEADER) else emptyList())).joinToString(",")).append("\r\n")
        fun stars(n: Int) = if (n > 0) n.toString() else ""
        for ((i, t) in tracks.withIndex()) {
            var cells = listOf(t.title, t.artistLine, t.album, if (t.durationMs > 0) t.durationMs.toString() else "", t.isrc ?: "")
            if (shows) cells = cells + listOf(t.feedUrl.orEmpty(), t.itunesId.orEmpty())
            if (rated) cells = cells + listOf(stars(t.rating), stars(t.albumRating))
            if (located) cells = cells + t.path.orEmpty()
            if (derived) cells = cells + stars(t.computedRating)
            if (dated) cells = cells + (if (t.year > 0) t.year.toString() else "")
            if (genres) cells = cells + t.genre
            if (composers) cells = cells + t.composer
            if (exact) cells = cells + listOf(idOn(t)?.substringBefore(':').orEmpty(), idOn(t)?.substringAfter(':').orEmpty())
            if (added) cells = cells + (if (t.addedAt > 0) java.time.Instant.ofEpochMilli(t.addedAt).toString() else "")
            if (by) cells = cells + t.addedBy
            if (recordings) cells = cells + t.recordingMbid.orEmpty()
            if (linked) cells = cells + links[i].orEmpty()
            append(cells.joinToString(",") { quote(it) }).append("\r\n")
        }
    }

    fun parse(text: String): List<Track> = read(CharSource(text.reader()))

    /**
     * The tracks of a CSV read a row at a time (#67): the file is never held whole. [cut] is told when the file
     * seems to end before its last row does: inside quotes, or in a last line without a line break that is the only
     * one with fewer cells.
     */
    internal fun read(source: CharSource, cut: () -> Unit = {}): List<Track> {
        val rows = Rows()
        if (!eachRowWhole(source) { rows.add(it) }) cut()
        return rows.finish()
    }

    /** Which column holds what, read off the header row; without one: title,artist,album,duration,isrc. */
    private class Columns(headerRow: List<String>) {
        private val header = headerRow.map { norm(it) }
        private fun col(keys: Set<String>) = header.indexOfFirst { it in keys }.takeIf { it >= 0 }
        private val iTitle = col(TITLE_KEYS)
        private val iArtist = col(ARTIST_KEYS)
        private val iAlbum = col(ALBUM_KEYS)
        private val iDur = col(DURATION_KEYS)
        private val iIsrc = col(ISRC_KEYS)
        private val iFeed = col(FEED_KEYS)
        private val iItunes = col(ITUNES_KEYS)
        private val iMbid = MBID_KEYS.firstNotNullOfOrNull { k -> header.indexOf(k).takeIf { it >= 0 } }
        private val ours = headerRow.take(HEADER.size).map { it.trim().lowercase() } == HEADER
        private val raw = headerRow.map { it.trim().lowercase() }
        private val iRating = if (ours) raw.indexOf(RATING_HEADER[0]).takeIf { it >= 0 } else null
        private val iAlbumRating = if (ours) raw.indexOf(RATING_HEADER[1]).takeIf { it >= 0 } else null
        private val iPath = if (ours) raw.indexOf(PATH_HEADER).takeIf { it >= 0 } else null
        private val iComputed = if (ours) raw.indexOf(COMPUTED_HEADER).takeIf { it >= 0 } else null
        private val iYear = if (ours) raw.indexOf(YEAR_HEADER).takeIf { it >= 0 } else null
        private val iGenre = if (ours) raw.indexOf(GENRE_HEADER).takeIf { it >= 0 } else null
        private val iComposer = if (ours) raw.indexOf(COMPOSER_HEADER).takeIf { it >= 0 } else null
        private val iService = if (ours) raw.indexOf(SERVICE_HEADER).takeIf { it >= 0 } else null
        private val iId = if (ours) raw.indexOf(ID_HEADER).takeIf { it >= 0 } else null
        private val iAdded = if (ours) raw.indexOf(ADDED_HEADER).takeIf { it >= 0 } else null
        private val iBy = if (ours) raw.indexOf(BY_HEADER).takeIf { it >= 0 } else null
        // "duration_ms" (ours, Exportify's "Duration (ms)") is milliseconds whatever the size: an 8-second
        // interlude is 8000 ms, not 8000 seconds.
        private val inMs = iDur != null && header[iDur].endsWith("ms")
        // Senza intestazione riconoscibile: assumiamo title,artist,album,duration,isrc.
        val hasHeader = iTitle != null

        fun track(r: List<String>): Track? {
            fun at(i: Int?) = i?.let { r.getOrNull(it) }?.trim() ?: ""
            val title = if (hasHeader) at(iTitle) else r.getOrNull(0)?.trim() ?: ""
            if (title.isEmpty()) return null
            val artist = if (hasHeader) at(iArtist) else r.getOrNull(1)?.trim() ?: ""
            val album = if (hasHeader) at(iAlbum) else r.getOrNull(2)?.trim() ?: ""
            val rawDur = if (hasHeader) at(iDur) else r.getOrNull(3)?.trim() ?: ""
            val dur = if (inMs) rawDur.toDoubleOrNull()?.toLong() ?: parseDuration(rawDur) else parseDuration(rawDur)
            val isrc = (if (hasHeader) at(iIsrc) else r.getOrNull(4)?.trim() ?: "").ifEmpty { null }
            val feed = if (hasHeader) at(iFeed).ifEmpty { null } else null
            val itunes = if (hasHeader) at(iItunes).ifEmpty { null } else null
            fun stars(i: Int?) = at(i).toIntOrNull()?.takeIf { it in 1..5 } ?: 0
            return withStableId(credited(Track(
                id = "", title = title, artists = splitArtists(artist), album = album, durationMs = dur, isrc = isrc, feedUrl = feed, itunesId = itunes,
                rating = stars(iRating), albumRating = stars(iAlbumRating), path = at(iPath).ifEmpty { null },
                computedRating = stars(iComputed), year = at(iYear).toIntOrNull()?.takeIf { it in 1..9999 } ?: 0,
                genre = at(iGenre), composer = at(iComposer),
                idOn = at(iId).takeIf { it.isNotEmpty() && at(iService).isNotEmpty() }?.let { "${at(iService)}:$it" },
                addedAt = at(iAdded).ifEmpty { null }?.let { Durations.parseInstant(it) } ?: 0, addedBy = at(iBy),
                mbids = listOfNotNull(MusicBrainz.mbid(at(iMbid))),
            ), artist))
        }
    }

    /** Rows turned into tracks as they come: the header is known once the second row is. */
    private class Rows {
        private var first: List<String>? = null
        private var columns: Columns? = null
        private val out = ArrayList<Track>()

        private fun startWith(header: List<String>): Columns =
            Columns(header).also { columns = it; if (!it.hasHeader) it.track(header)?.let(out::add) }

        fun add(row: List<String>) {
            val c = columns
            val f = first
            when {
                c != null -> c.track(row)?.let(out::add)
                f == null -> first = row
                // Shazam's export opens with a one-cell line ("Shazam Library") above the real header.
                f.size == 1 && row.size > 1 && row.map { norm(it) }.any { it in TITLE_KEYS } -> startWith(row)
                else -> startWith(f).track(row)?.let(out::add)
            }
        }

        fun finish(): List<Track> {
            if (columns == null) first?.let(::startWith)
            return out
        }
    }

    /**
     * The names of an artist column: "A, B", "A; B", "A / B", "A/B", "A & B". One act stays whole: a band such as "Of Mice
     * & Men", "Earth, Wind & Fire" or "Tyler, The Creator" ([Matcher.oneAct]), one told by its "& The …", and a name whose
     * "/" has no space around it and one or two characters on a side ("AC/DC", "M/A/R/R/S", "+/-"). "Elton John/Kiki Dee"
     * and "周杰伦/费玉清" (an ID3v2.3 tag, NetEase's lists) are still two names.
     */
    fun splitArtists(s: String): List<String> = Matcher.splitArtists(s, ARTIST_SEPARATORS)

    /** One or two characters (not a space, nor a separator) by a "/": the "AC" and "DC" of "AC/DC". */
    private const val SHORT = """[!-+\-.0-:<-~]{1,2}"""
    private val ARTIST_SEPARATORS = Regex("""\s*[,;]\s*|\s+&\s+|\s+/\s*|/\s+|(?<!(?:^|[\s,;/])$SHORT)/(?!$SHORT(?:$|[\s,;/]))""")

    /**
     * [t], read from the artist [field] of a file, with [field] as its [Track.artistCredit] where its names joined
     * with ", " would read otherwise ("Drake & Future", "A; B"): it is shown, and written back, as the file had it.
     */
    fun credited(t: Track, field: String): Track {
        val f = field.trim()
        return if (t.artists.isEmpty() || f.isEmpty() || f == t.artists.joinToString(", ")) t else t.copy(artistCredit = f)
    }

    fun parseDuration(s: String): Long {
        if (s.isBlank()) return 0
        if (':' in s) {
            val p = s.split(':').map { it.trim().toDoubleOrNull() ?: 0.0 }
            return when (p.size) {
                2 -> ((p[0] * 60 + p[1]) * 1000).toLong()
                3 -> (((p[0] * 60 + p[1]) * 60 + p[2]) * 1000).toLong()
                else -> 0
            }
        }
        if (s.startsWith("P")) return Durations.parseIso8601(s)
        val n = s.toDoubleOrNull() ?: return 0
        return if (n > 10_000) n.toLong() else (n * 1000).toLong() // ms vs secondi
    }

    /** Id stabile derivato da titolo+artista, cosi' le sync ripetute riconoscono lo stesso brano. */
    fun withStableId(t: Track): Track {
        // A show with a feed is that feed, whatever its name: two shows of one name stay two.
        val key = Podcasts.feedKey(t.feedUrl)?.let { "feed|$it" }
            ?: (Matcher.normalizeTitle(t.title) + "|" + t.artists.map { Matcher.normalizeArtist(it) }.sorted().joinToString(","))
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
        val id = digest.take(8).joinToString("") { "%02x".format(it) }
        return t.copy(id = id, uri = null, itemId = null)
    }

    fun safeName(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().trim('.').take(80).ifBlank { "playlist" }

    /** True when one of these column [names] is a song's title to [read]. */
    internal fun namesTitle(names: List<String>): Boolean = names.any { norm(it) in TITLE_KEYS }

    private fun norm(h: String) = h.lowercase().replace(Regex("""[^a-z]"""), "")

    internal fun quote(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' || it == ';' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    /**
     * Parser RFC 4180 (virgolette, campi multilinea). Il separatore (`,`, `;` o TAB) e' dedotto
     * dalla prima riga: il TAB serve per gli export "Esporta playlist" di Apple Music/iTunes.
     */
    fun parseRows(text: String): List<List<String>> = ArrayList<List<String>>().also { rows -> eachRow(CharSource(text.reader())) { rows.add(it) } }

    /** The rows of a CSV of any size, one at a time. */
    internal fun rows(reader: java.io.Reader, each: (List<String>) -> Unit) { eachRow(CharSource(reader), each) }

    /** The rows of a CSV written whole by a program: false when it ends inside quotes, or in a last line, the only one, with fewer cells than the first. */
    internal fun eachRowWhole(source: CharSource, each: (List<String>) -> Unit): Boolean {
        var first = 0
        var ragged = false
        var last = 0
        val end = eachRow(source) { r ->
            if (first == 0) first = r.size else if (last in 1 until first) ragged = true
            last = r.size
            each(r)
        }
        return end != End.IN_QUOTES && (end != End.IN_ROW || ragged || last >= first)
    }

    /** No row keeps more cells than this: a file that is not a table cannot fill the memory. */
    private const val MAX_CELLS = 4096

    /** Where a CSV ended: after a line break, in a line without one, inside quotes that never closed. */
    private enum class End { WHOLE, IN_ROW, IN_QUOTES }

    private fun eachRow(source: CharSource, each: (List<String>) -> Unit): End {
        // The separator is read off the first lines that have one (a lone title line may come first).
        val firstLine = source.head().lineSequence().filter { it.isNotBlank() }.take(3).joinToString("\n")
        val sep = listOf(',', ';', '\t')
            .map { c -> c to firstLine.count { it == c } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first ?: ','
        var row = ArrayList<String>()
        val field = StringBuilder()
        fun cell() { if (row.size < MAX_CELLS) row.add(field.toString()); field.setLength(0) }
        fun keep(c: Char) { if (field.length < CharSource.MAX_TEXT) field.append(c) }
        var inQuotes = false
        while (true) {
            val i = source.next()
            if (i < 0) break
            val c = i.toChar()
            if (inQuotes) {
                if (c == '"') {
                    if (source.peek() == '"'.code) { keep('"'); source.next() } else inQuotes = false
                } else keep(c)
            } else when (c) {
                '"' -> inQuotes = true
                sep -> cell()
                '\r' -> { }
                '\n' -> { cell(); if (row.any { it.isNotBlank() }) each(row); row = ArrayList() }
                else -> keep(c)
            }
        }
        if (field.isEmpty() && row.isEmpty()) return if (inQuotes) End.IN_QUOTES else End.WHOLE
        cell()
        if (row.any { it.isNotBlank() }) each(row)
        return if (inQuotes) End.IN_QUOTES else End.IN_ROW
    }
}
