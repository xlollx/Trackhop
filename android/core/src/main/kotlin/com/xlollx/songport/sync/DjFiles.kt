package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import java.io.InputStream
import java.io.Reader

/**
 * The lists DJ programs give that are neither XML nor a plain M3U: rekordbox's text export of a playlist or of a
 * played set (history), Serato's export of a played set, and Serato's crates. Each becomes a playlist, a played
 * set in the order it was played. (rekordbox XML: [RekordboxXml]; Traktor: [TraktorNml]; the M3U8 that rekordbox
 * and Serato write is read as any other, [PlaylistFiles].)
 *
 * They come from strangers: read a piece at a time with a cap on every value, and refused with a reason
 * ([Refused], [ItunesLibrary.Incomplete]) rather than read by half. A path inside is a text, never opened.
 */
object DjFiles {
    enum class Why {
        /** A .crate that is not one of Serato's. */
        NOT_CRATE,
        /** An .nml that is not one of Traktor's. */
        NOT_NML,
        /** rekordbox names the columns in its own language: there is no telling which holds the title. */
        REKORDBOX_COLUMNS,
        /** Serato's text file with columns that do not line up: its CSV says the same without a doubt. */
        SERATO_COLUMNS,
    }

    /** Nothing was read. [textName]: the sentence for the person, in the app's texts. */
    class Refused(val why: Why) : IllegalArgumentException(
        when (why) {
            Why.NOT_CRATE -> "This is not a Serato crate."
            Why.NOT_NML -> "This is not a Traktor playlist or collection."
            Why.REKORDBOX_COLUMNS -> "The columns of this rekordbox list are not in English, so Trackhop cannot tell the titles. Export it again as M3U8 or as XML."
            Why.SERATO_COLUMNS -> "The columns of this Serato list do not line up. In Serato, export the history again as CSV."
        },
    ) {
        val textName: String get() = "dj_file_" + why.name.lowercase()
    }

    private fun incomplete() = ItunesLibrary.Incomplete("The file ends before its list does: it is incomplete. Export it again, or upload it again.", apple = false)

    // ---------------------------------------------------------------- rekordbox text

    /**
     * True for rekordbox's "Export a playlist to a file for KUVO (*.txt)", which its histories have too: UTF-16 with
     * a BOM, a tab between the columns, the first one the song's number ("#").
     */
    fun isRekordboxText(head: String): Boolean {
        if (!head.removePrefix("\uFEFF").startsWith("#\t")) return false
        val names = head.lineSequence().first().split('\t').map { it.trim().lowercase() }
        // Any other table with a "#" column stays with the CSV reader; one where that finds no title is told to be exported again.
        return "track title" in names || (names.size > 3 && !CsvCodec.namesTitle(names))
    }

    /**
     * A row at a time. The columns are told by their names, as the person can choose and move them; nothing is quoted
     * (`12" Mix` is a title), so the general CSV reader would lose rows here. The numbers give the order back when
     * the list was sorted by something else. [ItunesLibrary.Incomplete] when the last row stops before the others do.
     */
    internal fun readRekordboxText(source: CharSource): List<Track> {
        val header = source.line().orEmpty().split('\t').map { it.trim().lowercase() }
        fun col(vararg names: String) = header.indexOfFirst { it in names }
        val title = col("track title", "title")
        if (title < 0) throw Refused(Why.REKORDBOX_COLUMNS)
        val artist = col("artist"); val album = col("album"); val time = col("time"); val genre = col("genre"); val year = col("year")
        val rows = ArrayList<Pair<Int?, Track>>()
        var last = header.size
        while (true) {
            val line = source.line() ?: break
            if (line.isBlank()) continue
            val cells = line.split('\t', limit = MAX_COLUMNS)
            last = cells.size
            fun at(i: Int) = cells.getOrNull(i)?.trim().orEmpty()
            val name = at(title)
            if (name.isEmpty()) continue
            rows += at(0).toIntOrNull() to CsvCodec.withStableId(CsvCodec.credited(Track(
                id = "", title = name, artists = CsvCodec.splitArtists(at(artist)), album = at(album),
                durationMs = CsvCodec.parseDuration(at(time)), genre = at(genre), year = at(year).toIntOrNull()?.takeIf { it in 1..9999 } ?: 0,
            ), at(artist)))
        }
        if (last < header.size) throw incomplete()
        return if (rows.all { it.first != null }) rows.sortedBy { it.first }.map { it.second } else rows.map { it.second }
    }

    private const val MAX_COLUMNS = 200

    // ---------------------------------------------------------------- Serato history

    /** True for a session exported from Serato's History: a header with the song's "name" and when it started. */
    fun isSeratoHistory(head: String): Boolean {
        val first = head.removePrefix("\uFEFF").lineSequence().firstOrNull { it.isNotBlank() }?.lowercase() ?: return false
        return SERATO_NAME.containsMatchIn(first) && "start time" in first && ("end time" in first || "playtime" in first)
    }

    private val SERATO_NAME = Regex("""(?:^|[\s",;])name(?:$|[\s",;])""")
    /** A time of the day alone: "16:40:36", "5:50:31 PM", "22.57.27". A session's own row has the day with it. */
    private val CLOCK = Regex("""^(\d{1,2})[:.](\d{2})(?:[:.](\d{2}))?\s*([AaPp])?\.?(?:[Mm]\.?)?$""")

    /**
     * The songs of a played set. The rows of the session itself (its day, no deck) are not songs. Without a column for
     * the artist the name holds both, "Artist - Title". Serato's "playtime" is how long a song was played, not how
     * long it is: left out. When most rows start before the one above them the file has the last song first: turned round.
     */
    internal fun readSeratoHistory(source: CharSource): List<Track> {
        val first = source.head().removePrefix("\uFEFF").lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val rows = ArrayList<List<String>>()
        if (first.any { it == ',' || it == ';' || it == '\t' }) {
            if (CsvCodec.eachRowWhole(source) { rows.add(it) }.not()) throw incomplete()
        } else columnsOf(source, rows)
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return emptyList()
        fun col(name: String) = header.indexOf(name)
        val name = col("name"); val start = col("start time"); val deck = col("deck")
        val artist = col("artist"); val album = col("album"); val length = col("length"); val genre = col("genre"); val year = col("year")
        if (name < 0) throw Refused(Why.SERATO_COLUMNS)
        val starts = ArrayList<Int?>()
        val songs = ArrayList<Track>()
        for (r in rows.drop(1)) {
            fun at(i: Int) = r.getOrNull(i)?.trim().orEmpty()
            val called = at(name)
            val clock = clock(at(start))
            if (called.isEmpty() || (at(deck).isEmpty() && at(artist).isEmpty() && (called.none { it.isLetter() } || (at(start).isNotEmpty() && clock == null)))) continue
            val (names, title) = if (artist >= 0) CsvCodec.splitArtists(at(artist)) to called else PlaylistFiles.splitArtistTitle(called)
            val by = if (artist >= 0) at(artist) else called.removeSuffix(title).trim().trimEnd('-', '–', '—').trim()
            songs += CsvCodec.withStableId(CsvCodec.credited(Track(
                id = "", title = title, artists = names, album = at(album), durationMs = CsvCodec.parseDuration(at(length)),
                genre = at(genre), year = at(year).toIntOrNull()?.takeIf { it in 1..9999 } ?: 0,
            ), by))
            starts += clock
        }
        val steps = starts.filterNotNull().zipWithNext { a, b -> b.compareTo(a) }
        return if (steps.count { it < 0 } > steps.count { it > 0 }) songs.asReversed().toList() else songs
    }

    /** Seconds since midnight, or null for anything but a time of the day. */
    private fun clock(s: String): Int? {
        val m = CLOCK.matchEntire(s) ?: return null
        val (h, min, sec, half) = m.destructured
        val hour = h.toInt().let { if (half.isEmpty()) it else it % 12 + if (half.equals("p", ignoreCase = true)) 12 else 0 }
        return hour * 3600 + min.toInt() * 60 + (sec.toIntOrNull() ?: 0)
    }

    /**
     * Serato's .txt: columns padded with spaces, each starting under its name. A row whose text runs into the next
     * column cannot be told apart, so it refuses the whole file.
     */
    private fun columnsOf(source: CharSource, rows: MutableList<List<String>>) {
        var at: List<Int>? = null
        while (true) {
            val line = source.line() ?: break
            if (line.isBlank() || line.all { it == '-' || it == '=' || it.isWhitespace() }) continue
            val starts = at ?: COLUMN.findAll(line).map { it.range.first }.toList().also { at = it }
            if (starts.drop(1).any { it < line.length && !line[it - 1].isWhitespace() }) throw Refused(Why.SERATO_COLUMNS)
            rows += starts.mapIndexed { i, from -> if (from >= line.length) "" else line.substring(from, minOf(line.length, starts.getOrNull(i + 1) ?: line.length)).trim() }
        }
    }

    /** A column's name, words with one space between them. */
    private val COLUMN = Regex("""\S+(?: \S+)*""")

    // ---------------------------------------------------------------- Serato crates

    /**
     * A crate (`_Serato_/Subcrates/Name.crate`) as the text of an M3U, so that everything that reads a playlist file
     * reads a crate: null when [start], the file's first bytes, is not one. Serato publishes no description: a crate
     * is a row of records, each a name of four letters, the length of what follows (32 bits, big end first) and that;
     * `vrsn` says what the file is, an `otrk` holds one song and in it `ptrk` its path in UTF-16, from the root of the
     * disk, with no letter or name for the disk (Mixxx's seratofeature.cpp, triseratops, pyserato).
     */
    internal fun crate(start: ByteArray, input: InputStream): Reader? = if (isCrate(start)) CrateReader(input) else null

    /** The first bytes that tell a crate. */
    internal const val CRATE_HEAD = 8

    private fun isCrate(b: ByteArray): Boolean = b.size >= CRATE_HEAD && String(b, 0, 4, Charsets.ISO_8859_1) == "vrsn" && b[4].toInt() == 0 && b[5].toInt() == 0

    /** No record of a crate is longer: a path takes a few hundred bytes. */
    private const val MAX_RECORD = 1 shl 18

    private class CrateReader(private val input: InputStream) : Reader() {
        private var text = "#EXTM3U\n"
        private var at = 0
        private var ended = false

        init {
            val (name, body) = record(input) ?: throw incomplete()
            if (name != "vrsn" || !String(body, Charsets.UTF_16BE).contains("Crate")) throw Refused(Why.NOT_CRATE)
        }

        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            while (at == text.length) {
                if (ended) return -1
                val (name, body) = record(input) ?: run { ended = true; return -1 }
                text = if (name == "otrk") line(body) else ""
                at = 0
            }
            val n = minOf(len, text.length - at)
            text.toCharArray(cbuf, off, at, at + n)
            at += n
            return n
        }

        private fun line(song: ByteArray): String {
            val inside = song.inputStream()
            while (true) {
                val (name, body) = record(inside) ?: return ""
                if (name != "ptrk") continue
                val path = String(body, Charsets.UTF_16BE).trim('\u0000').replace('\n', ' ').replace('\r', ' ').trim()
                // A folder may start as a comment of an M3U does.
                return if (path.isEmpty()) "" else (if (path.startsWith("#")) "./" else "") + path + "\n"
            }
        }

        override fun close() = input.close()
    }

    /** The next record of a crate, null at its end; a file that stops inside one is incomplete. */
    private fun record(from: InputStream): Pair<String, ByteArray>? {
        val head = take(from, 8)
        if (head.isEmpty()) return null
        if (head.size < 8) throw incomplete()
        val length = java.nio.ByteBuffer.wrap(head, 4, 4).int
        if (length < 0 || length > MAX_RECORD) throw Refused(Why.NOT_CRATE)
        val body = take(from, length)
        if (body.size < length) throw incomplete()
        return String(head, 0, 4, Charsets.ISO_8859_1) to body
    }

    /** Up to [n] bytes of [from], fewer when it ends before (InputStream.readNBytes is there only from Android 13). */
    internal fun take(from: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var at = 0
        while (at < n) { val got = from.read(buf, at, n - at); if (got < 0) break; at += got }
        return if (at == n) buf else buf.copyOf(at)
    }
}
