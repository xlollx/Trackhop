package com.xlollx.songport.sync

import java.io.FilterInputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.zip.ZipInputStream

/**
 * The playlists in the backup of another music app for Android, picked and saved as files like those of
 * an Apple Music library ([ItunesLibrary]). Told by what the database holds, never by the file's name:
 *
 * - `song`, `playlist`, `playlist_song_map`: InnerTune and the apps made from it (OuterTune, Metrolist), a zip;
 * - `Song`, `Playlist`, `SongPlaylistMap`: ViMusic and the apps made from it (RiMusic, ViTune), the database alone;
 * - `streams`, `playlists`, `playlist_stream_join`: NewPipe, a zip ([NewPipeBackup] writes to it, this only reads).
 *
 * Only the playlists, the liked songs and the library are taken: what was only listened to or searched
 * for is not looked at. Songs with a YouTube video keep it ([ItunesLibrary.Info.video]).
 */
object AppBackup {
    enum class Reason { UNKNOWN, DAMAGED, LARGE }
    class Unreadable(val reason: Reason, message: String) : Exception(message)

    private const val MAX_ENTRIES = 1_000
    private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)
    private val VIDEO = Regex("[A-Za-z0-9_-]{11}")
    /** What the apps of the second family put before a name of theirs: "pinned:", and "e:" for an explicit song. */
    private val LIST_MARK = Regex("^(?:(?:pinned|modified|monthly|piped|account):)+")
    private val SONG_MARK = Regex("^(?:(?:modified|e):)+")

    /** True when the file is a database, or a zip with one in it: no list of songs is either. */
    fun isOne(open: () -> InputStream): Boolean = try {
        open().use { s ->
            val head = head(s)
            head.contentEquals(MAGIC) || zipped(head) && inZip(SequenceInputStream(head.inputStream(), s)) { true } == true
        }
    } catch (_: java.io.IOException) { false }

    /** Whether [s] begins as a zip or a database; only its first bytes are read. */
    fun packed(s: InputStream): Boolean = head(s).let { zipped(it) || it.contentEquals(MAGIC) }

    /** The playlists, with the liked songs as one called [liked]; [Unreadable] says why not. [progress]: bytes read so far. */
    fun read(open: () -> InputStream, liked: String, progress: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }): ItunesLibrary = try {
        open().use { file ->
            val s = Told(file, progress, cancelled)
            val head = head(s); val whole = SequenceInputStream(head.inputStream(), s)
            (if (zipped(head)) inZip(whole) { library(SqliteFile.open(it), liked) } else if (head.contentEquals(MAGIC)) library(SqliteFile.open(whole), liked) else null)
                ?: throw Unreadable(Reason.UNKNOWN, "This file is a database or a zip, but Trackhop finds no playlists in it.")
        }
    } catch (e: SqliteFile.TooLarge) { throw large() } catch (e: OutOfMemoryError) { throw large() } catch (e: SqliteFile.Unsupported) {
        throw Unreadable(Reason.UNKNOWN, "Trackhop cannot read this database: ${e.message}.")
    } catch (e: SqliteFile.Damaged) { throw damaged() } catch (e: java.util.zip.ZipException) { throw damaged() } catch (e: java.io.EOFException) { throw damaged() }

    private fun large() = Unreadable(Reason.LARGE, "This backup is too large for the memory there is.")
    private fun damaged() = Unreadable(Reason.DAMAGED, "This backup is damaged or cut short: export it again.")

    // ------------------------------------------------------------------ the file

    private fun head(s: InputStream): ByteArray {
        val b = ByteArray(MAGIC.size); var n = 0
        while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k }
        return b.copyOf(n)
    }

    private fun zipped(head: ByteArray) = head.size > 3 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2].toInt() == 3 && head[3].toInt() == 4

    /** What [found] makes of the first database in the zip that it knows. */
    private fun <T : Any> inZip(s: InputStream, found: (InputStream) -> T?): T? {
        val z = ZipInputStream(s.buffered())
        repeat(MAX_ENTRIES) {
            z.nextEntry ?: return null
            val head = head(z)
            // The archive goes on after a database: reading one must not close it.
            if (head.contentEquals(MAGIC)) found(SequenceInputStream(head.inputStream(), object : FilterInputStream(z) { override fun close() = Unit }))?.let { return it }
        }
        return null
    }

    private class Told(input: InputStream, private val progress: (Long) -> Unit, private val cancelled: () -> Boolean) : FilterInputStream(input) {
        private var n = 0L; private var said = 0L
        private fun count(k: Int): Int {
            if (k > 0) n += k
            if (n - said >= 1_000_000) { said = n; if (cancelled()) throw java.util.concurrent.CancellationException("reading stopped"); progress(n) }
            return k
        }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
    }

    // ------------------------------------------------------------------ the database

    private class Songs {
        val infos = LinkedHashMap<Int, ItunesLibrary.Info>()
        private val numbers = HashMap<Any, Int>()
        /** In an order of theirs: the liked songs, the last one first. */
        val liked = ArrayList<Pair<Long, Int>>()
        var leftOut = ItunesLibrary.LeftOut()
        operator fun get(id: Any?): Int? = numbers[id]
        fun add(id: Any, info: ItunesLibrary.Info) { if (info.title.isNotBlank()) numbers.getOrPut(id) { infos.size.also { infos[it] = info } } }
    }

    private class Listed(val name: String) { val songs = ArrayList<Pair<Long, Int>>() }

    private fun library(db: SqliteFile, liked: String): ItunesLibrary? {
        val lists = LinkedHashMap<Any, Listed>()
        val songs = when {
            db.table("playlist_song_map") != null -> tune(db, lists)
            db.table("SongPlaylistMap") != null -> vi(db, lists)
            db.table("playlist_stream_join") != null -> pipe(db, lists)
            else -> return null
        }
        fun entry(key: String, name: String, ids: List<Pair<Long, Int>>, kind: ItunesLibrary.Kind = ItunesLibrary.Kind.USER) =
            ItunesLibrary.Playlist(key, name, kind, null, IntArray(ids.size) { ids[it].second })
        val all = ArrayList<ItunesLibrary.Playlist>()
        // The app's own list of all its songs: what makes it a library, whose playlists are picked even when there is one alone.
        all += entry("library", "", emptyList(), ItunesLibrary.Kind.SYSTEM)
        if (songs.liked.isNotEmpty()) all += entry("liked", liked, songs.liked.sortedByDescending { it.first })
        lists.entries.forEachIndexed { i, (_, l) -> if (l.songs.isNotEmpty()) all += entry("#$i", l.name.ifBlank { "Playlist" }, l.songs.sortedBy { it.first }) }
        return ItunesLibrary.of(songs.infos, all, songs.leftOut)
    }

    private fun need(db: SqliteFile, name: String): SqliteFile.Table = db.table(name) ?: throw SqliteFile.Unsupported("no table $name")

    /** Every row of [t]: [columns], then those of [maybe] that this version of the app has (null for the others). */
    private fun rows(db: SqliteFile, t: SqliteFile.Table, columns: List<String>, maybe: List<String> = emptyList(), row: (List<Any?>) -> Unit) {
        val has = maybe.filter { it in t.columns }
        db.each(t, columns + has) { v -> row(columns.indices.map { v[it] } + maybe.map { m -> has.indexOf(m).let { if (it < 0) null else v[columns.size + it] } }) }
    }

    private fun text(v: Any?) = (v as? String).orEmpty().trim()
    private fun number(v: Any?): Long = (v as? Long) ?: 0
    private fun video(v: Any?) = (v as? String)?.takeIf { VIDEO.matches(it) }.orEmpty()

    private fun entries(db: SqliteFile, table: String, list: String, song: String, place: String, songs: Songs, lists: Map<Any, Listed>) =
        rows(db, need(db, table), listOf(list, song, place)) { (l, s, at) -> lists[l]?.let { to -> songs[s]?.let { to.songs += number(at) to it } } }

    /** InnerTune, OuterTune, Metrolist. */
    private fun tune(db: SqliteFile, lists: MutableMap<Any, Listed>): Songs {
        val names = HashMap<String, String>(); val artists = HashMap<String, ArrayList<Pair<Long, String>>>(); val songs = Songs()
        rows(db, need(db, "artist"), listOf("id", "name")) { (id, name) -> if (id is String) names[id] = text(name) }
        rows(db, need(db, "song_artist_map"), listOf("songId", "artistId", "position")) { (s, a, at) ->
            names[a]?.takeIf { it.isNotEmpty() }?.let { if (s is String) artists.getOrPut(s) { ArrayList(1) } += number(at) to it }
        }
        val asked = HashSet<String>()
        rows(db, need(db, "playlist_song_map"), listOf("songId")) { (s) -> if (s is String) asked += s }
        rows(db, need(db, "song"), listOf("id", "title", "duration", "liked"), listOf("albumName", "likedDate", "inLibrary", "isEpisode", "isLocal")) { v ->
            val id = v[0] as? String ?: return@rows
            val liked = number(v[3]) != 0L
            // The others were only played once, or found in a search.
            if (id !in asked && !liked && v[6] == null) return@rows
            if (number(v[7]) != 0L) { songs.leftOut = songs.leftOut.plus(ItunesLibrary.Why.PODCASTS); return@rows }
            val by = artists[id].orEmpty().sortedBy { it.first }.joinToString(", ") { it.second }
            songs.add(id, ItunesLibrary.Info(text(v[1]), by, text(v[4]), number(v[2]).coerceIn(0, MAX_SECONDS) * 1000, video = if (number(v[8]) != 0L) "" else video(id)))
            if (liked) songs[id]?.let { songs.liked += number(v[5]) to it }
        }
        rows(db, need(db, "playlist"), listOf("id", "name")) { (id, name) -> if (id is String) lists[id] = Listed(text(name)) }
        entries(db, "playlist_song_map", "playlistId", "songId", "position", songs, lists)
        return songs
    }

    /** ViMusic, RiMusic, ViTune. */
    private fun vi(db: SqliteFile, lists: MutableMap<Any, Listed>): Songs {
        val songs = Songs(); val albums = HashMap<String, String>(); val on = HashMap<String, String>()
        db.table("Album")?.let { t -> rows(db, t, listOf("id"), listOf("title")) { (id, title) -> if (id is String) albums[id] = text(title) } }
        db.table("SongAlbumMap")?.let { t -> rows(db, t, listOf("songId", "albumId")) { (s, a) -> albums[a]?.let { if (s is String) on[s] = it } } }
        rows(db, need(db, "Song"), listOf("id", "title", "artistsText", "durationText", "likedAt")) { v ->
            val id = v[0] as? String ?: return@rows
            songs.add(id, ItunesLibrary.Info(text(v[1]).replace(SONG_MARK, ""), text(v[2]), on[id].orEmpty(), CsvCodec.parseDuration(text(v[3])).coerceIn(0, MAX_SECONDS * 1000), video = video(id)))
            // A song marked as not liked has a number below zero.
            if (number(v[4]) > 0) songs[id]?.let { songs.liked += number(v[4]) to it }
        }
        rows(db, need(db, "Playlist"), listOf("id", "name")) { (id, name) -> if (id != null) lists[id] = Listed(text(name).replace(LIST_MARK, "")) }
        entries(db, "SongPlaylistMap", "playlistId", "songId", "position", songs, lists)
        return songs
    }

    /** NewPipe: videos, so the title and the channel say the song and its artist as well as they can. */
    private fun pipe(db: SqliteFile, lists: MutableMap<Any, Listed>): Songs {
        val songs = Songs(); val asked = HashSet<Long>()
        rows(db, need(db, "playlist_stream_join"), listOf("stream_id")) { (s) -> if (s is Long) asked += s }
        rows(db, need(db, "streams"), listOf("uid", "service_id", "url", "title", "uploader", "duration")) { v ->
            val id = v[0] as? Long ?: return@rows
            if (id !in asked) return@rows
            val youtube = number(v[1]) == 0L
            val (title, artists) = if (youtube) TitleParser.parseYouTube(text(v[3]), text(v[4])) else text(v[3]) to listOf(text(v[4]))
            songs.add(id, ItunesLibrary.Info(title, artists.joinToString(", "), "", number(v[5]).coerceIn(0, MAX_SECONDS) * 1000, video = if (youtube) video(text(v[2]).substringAfter("watch?v=", "").take(11)) else ""))
        }
        rows(db, need(db, "playlists"), listOf("uid", "name")) { (id, name) -> if (id != null) lists[id] = Listed(text(name)) }
        entries(db, "playlist_stream_join", "playlist_id", "stream_id", "join_index", songs, lists)
        return songs
    }

    private const val MAX_SECONDS = 86_400L
}
