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
 * - `song`, `local_playlist`, `pair_song_local_playlist`: SimpMusic, a zip (before its database 6 a list kept its own songs' ids);
 * - `streams`, `playlists`, `playlist_stream_join`: NewPipe, a zip ([NewPipeBackup] writes to it, this only reads);
 * - no database but `localPlaylists` in a JSON object: LibreTube, Settings › Backup & restore;
 * - no database but `stores/Playlists` in a zip: Grayjay's export ([GrayjayBackup] writes one).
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
    /** What only LibreTube's backup has at its top: one without playlists is still told from a list of songs. */
    private val LIBRE = setOf("localPlaylists", "playlistBookmarks", "watchPositions", "customInstances")
    internal const val GRAYJAY_LISTS = "stores/Playlists"
    private const val GRAYJAY_VIDEOS = "cache_videos"

    /** True when the file is a database, a zip with one (or Grayjay's playlists) in it, or LibreTube's JSON: no list of songs is any of them. */
    fun isOne(open: () -> InputStream): Boolean = try {
        open().use { s ->
            val head = head(s); val whole = SequenceInputStream(head.inputStream(), s)
            head.contentEquals(MAGIC) || zipped(head) && inZip(whole, { true }) { name, _ -> if (name == GRAYJAY_LISTS) true else null } == true || braced(head) && isLibre(whole)
        }
    } catch (_: java.io.IOException) { false }

    /** The playlists, with the liked songs as one called [liked]; [Unreadable] says why not. [progress]: bytes read so far. */
    fun read(open: () -> InputStream, liked: String, progress: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }): ItunesLibrary = try {
        open().use { file ->
            val s = Told(file, progress, cancelled)
            val head = head(s); val whole = SequenceInputStream(head.inputStream(), s)
            val grayjay = Grayjay()
            when {
                zipped(head) -> inZip(whole, { library(SqliteFile.open(it), liked) }, grayjay::take) ?: grayjay.library()
                head.contentEquals(MAGIC) -> library(SqliteFile.open(whole), liked)
                braced(head) -> libre(whole)
                else -> null
            } ?: throw Unreadable(Reason.UNKNOWN, "This is another app's file, but Trackhop finds no playlists in it.")
        }
    } catch (e: SqliteFile.TooLarge) { throw large() } catch (e: OutOfMemoryError) { throw large() } catch (e: SqliteFile.Unsupported) {
        throw Unreadable(Reason.UNKNOWN, "Trackhop cannot read this database: ${e.message}.")
    } catch (e: SqliteFile.Damaged) { throw damaged() } catch (e: java.util.zip.ZipException) { throw damaged() } catch (e: java.io.EOFException) { throw damaged() } catch (e: JsonPull.Broken) { throw damaged() }

    private fun large() = Unreadable(Reason.LARGE, "This backup is too large for the memory there is.")
    private fun damaged() = Unreadable(Reason.DAMAGED, "This backup is damaged or cut short: export it again.")

    // ------------------------------------------------------------------ the file

    private fun head(s: InputStream): ByteArray {
        val b = ByteArray(MAGIC.size); var n = 0
        while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k }
        return b.copyOf(n)
    }

    private fun zipped(head: ByteArray) = head.size > 3 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2].toInt() == 3 && head[3].toInt() == 4

    /** The start of a JSON object. */
    private fun braced(head: ByteArray) = String(head, Charsets.UTF_8).trimStart { it.isWhitespace() || it == '\uFEFF' }.startsWith("{")

    /** What [found] makes of the first database in the zip that it knows, or [other] of another file of it, by its name. */
    private fun <T : Any> inZip(s: InputStream, found: (InputStream) -> T?, other: (String, InputStream) -> T?): T? {
        val z = ZipInputStream(s.buffered())
        // The archive goes on after a file: reading one must not close it.
        val open = object : FilterInputStream(z) { override fun close() = Unit }
        repeat(MAX_ENTRIES) {
            val e = z.nextEntry ?: return null
            val head = head(z); val whole = SequenceInputStream(head.inputStream(), open)
            (if (head.contentEquals(MAGIC)) found(whole) else other(e.name, whole))?.let { return it }
        }
        return null
    }

    private fun json(s: InputStream) = JsonPull(Chars(s.reader(Charsets.UTF_8)))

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
        fun add(id: Any, info: ItunesLibrary.Info) {
            if (info.title.isBlank()) return
            numbers.getOrPut(id) {
                // What a file holds is not known before it is read: asked now and then whether there is room for more.
                if (infos.size % 1_000 == 0) SqliteFile.room(1_000L * SONG_BYTES)
                infos.size.also { infos[it] = info }
            }
        }
    }

    private class Listed(val name: String) { val songs = ArrayList<Pair<Long, Int>>() }

    private fun library(db: SqliteFile, liked: String): ItunesLibrary? {
        val lists = LinkedHashMap<Any, Listed>()
        val songs = when {
            db.table("playlist_song_map") != null -> tune(db, lists)
            db.table("SongPlaylistMap") != null -> vi(db, lists)
            db.table("playlist_stream_join") != null -> pipe(db, lists)
            db.table("local_playlist") != null -> simp(db, lists)
            else -> return null
        }
        return library(songs, lists.values, liked)
    }

    private fun library(songs: Songs, lists: Collection<Listed>, liked: String): ItunesLibrary {
        fun entry(key: String, name: String, ids: List<Pair<Long, Int>>, kind: ItunesLibrary.Kind = ItunesLibrary.Kind.USER) =
            ItunesLibrary.Playlist(key, name, kind, null, IntArray(ids.size) { ids[it].second })
        val all = ArrayList<ItunesLibrary.Playlist>()
        // The app's own list of all its songs: what makes it a library, whose playlists are picked even when there is one alone.
        all += entry("library", "", emptyList(), ItunesLibrary.Kind.SYSTEM)
        if (songs.liked.isNotEmpty()) all += entry("liked", liked, songs.liked.sortedByDescending { it.first })
        lists.forEachIndexed { i, l -> if (l.songs.isNotEmpty()) all += entry("#$i", l.name.ifBlank { "Playlist" }, l.songs.sortedBy { it.first }) }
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

    /** NewPipe. */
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

    /** SimpMusic. A song is in its table once it was played: only the ones liked or in a playlist are taken. */
    private fun simp(db: SqliteFile, lists: MutableMap<Any, Listed>): Songs {
        val songs = Songs(); val asked = HashSet<String>(); val pairs = db.table("pair_song_local_playlist"); val own = HashMap<Any, List<String>>()
        pairs?.let { t -> rows(db, t, listOf("songId")) { (s) -> if (s is String) asked += s } }
        rows(db, need(db, "local_playlist"), listOf("id", "title"), listOf("tracks")) { (id, name, tracks) ->
            if (id == null) return@rows
            lists[id] = Listed(text(name))
            if (pairs == null) own[id] = strings(tracks).also { asked += it }
        }
        rows(db, need(db, "song"), listOf("videoId", "title", "artistName", "durationSeconds", "liked"), listOf("albumName", "favoriteAt", "videoType")) { v ->
            val id = v[0] as? String ?: return@rows
            val liked = number(v[4]) != 0L
            if (id !in asked && !liked) return@rows
            if (text(v[7]).endsWith("PODCAST_EPISODE")) { songs.leftOut = songs.leftOut.plus(ItunesLibrary.Why.PODCASTS); return@rows }
            songs.add(id, ItunesLibrary.Info(text(v[1]), strings(v[2]).filter { it.isNotBlank() }.joinToString(", ") { it.trim() }, text(v[5]), number(v[3]).coerceIn(0, MAX_SECONDS) * 1000, video = video(id)))
            if (liked) songs[id]?.let { songs.liked += number(v[6]) to it }
        }
        if (pairs != null) entries(db, pairs.name, "playlistId", "songId", "position", songs, lists)
        else for ((id, ids) in own) ids.forEachIndexed { i, s -> songs[s]?.let { lists.getValue(id).songs += i.toLong() to it } }
        return songs
    }

    /** A list of words the app keeps as JSON in one column; none when it is not one. */
    private fun strings(v: Any?): List<String> = (v as? String)?.takeIf { it.isNotBlank() }?.let { s ->
        try { ArrayList<String>().also { out -> JsonPull(Chars(s.reader())).let { j -> j.arr { out += j.scalar(MAX_TEXT) } } } } catch (_: JsonPull.Broken) { null }
    }.orEmpty()

    // ------------------------------------------------------------------ JSON

    private class Seen : RuntimeException(null, null, false, false)

    private fun isLibre(s: InputStream): Boolean = try {
        val j = json(s)
        j.obj { k -> if (k in LIBRE && j.isArray()) throw Seen() else j.skip() }
        false
    } catch (_: Seen) { true } catch (_: JsonPull.Broken) { false }

    /** A video as an app of videos keeps it: its title and channel say the song and its artist as well as they can. */
    private fun ofVideo(id: String, title: String, channel: String, seconds: Long): ItunesLibrary.Info {
        val (t, artists) = TitleParser.parseYouTube(title.trim(), channel.trim())
        return ItunesLibrary.Info(t, artists.joinToString(", "), "", seconds.coerceIn(0, MAX_SECONDS) * 1000, video = video(id))
    }

    /** LibreTube: `localPlaylists`, each `{playlist: {name}, videos: [{videoId, title, uploader, duration}]}`. What was watched is passed over. */
    private fun libre(s: InputStream): ItunesLibrary? {
        val j = json(s); val songs = Songs(); val lists = ArrayList<Listed>()
        j.obj { top ->
            if (top != "localPlaylists") j.skip() else j.arr {
                var name = ""; val ids = ArrayList<String>()
                j.obj { k ->
                    when (k) {
                        "playlist" -> j.obj { if (it == "name") name = j.scalar(MAX_TEXT) else j.skip() }
                        "videos" -> j.arr {
                            var id = ""; var title = ""; var by = ""; var seconds = 0L
                            j.obj { f -> when (f) { "videoId" -> id = j.scalar(MAX_TEXT); "title" -> title = j.scalar(MAX_TEXT); "uploader" -> by = j.scalar(MAX_TEXT); "duration" -> seconds = j.scalar(20).toLongOrNull() ?: 0; else -> j.skip() } }
                            if (id.isNotEmpty()) { ids += id; if (songs[id] == null) songs.add(id, ofVideo(id, title, by, seconds)) }
                        }
                        else -> j.skip()
                    }
                }
                add(lists, name, ids, songs)
            }
        }
        return if (lists.isEmpty()) null else library(songs, lists, "")
    }

    private fun add(lists: MutableList<Listed>, name: String, ids: List<String>, songs: Songs) {
        lists += Listed(name.trim()).also { l -> ids.forEachIndexed { i, id -> songs[id]?.let { l.songs += i.toLong() to it } } }
    }

    /**
     * Grayjay's export: `stores/Playlists`, a JSON list with one text for each playlist (its name, then `:::` and its number,
     * then a line for each address), and `cache_videos`, what it knows of each address. An address it knows nothing of has no title: left out.
     */
    private class Grayjay {
        private var lists: List<Pair<String, List<String>>>? = null
        private val songs = Songs()

        fun take(entry: String, s: InputStream): ItunesLibrary? {
            when (entry) {
                GRAYJAY_LISTS -> {
                    val found = ArrayList<Pair<String, List<String>>>(); val j = json(s)
                    j.arr {
                        val text = j.scalar(MAX_LIST)
                        if (text.length == MAX_LIST) throw SqliteFile.TooLarge()
                        SqliteFile.room(4L * text.length)
                        val lines = text.lines().let { if (it.first().startsWith("@/")) it.drop(1) else it }
                        found += lines.firstOrNull().orEmpty().substringBefore(":::") to lines.drop(1).map { it.trim() }.filter { it.isNotEmpty() }
                    }
                    lists = found
                }
                GRAYJAY_VIDEOS -> {
                    val wanted = lists?.flatMapTo(HashSet()) { it.second }; val j = json(s)
                    j.arr {
                        var url = ""; var title = ""; var by = ""; var seconds = 0L
                        j.obj { f -> when (f) { "url" -> url = j.scalar(MAX_TEXT); "name" -> title = j.scalar(MAX_TEXT); "author" -> j.obj { if (it == "name") by = j.scalar(MAX_TEXT) else j.skip() }; "duration" -> seconds = j.scalar(20).toLongOrNull() ?: 0; else -> j.skip() } }
                        if (wanted == null || url in wanted) {
                            val id = YOUTUBE.find(url)?.groupValues?.get(1)
                            songs.add(url, if (id != null) ofVideo(id, title, by, seconds) else ItunesLibrary.Info(title.trim(), by.trim(), "", seconds.coerceIn(0, MAX_SECONDS) * 1000))
                        }
                    }
                }
            }
            return null
        }

        /** Null when the zip had none of its playlists, or not one song of them with a title. */
        fun library(): ItunesLibrary? = lists?.takeIf { songs.infos.isNotEmpty() }?.let { found ->
            val all = ArrayList<Listed>()
            found.forEach { (name, urls) -> add(all, name, urls, songs) }
            library(songs, all, "")
        }
    }

    private val YOUTUBE = Regex("^https?://(?:www\\.|m\\.|music\\.)?youtube\\.com/watch\\?(?:.*&)?v=([A-Za-z0-9_-]{11})")
    private const val MAX_SECONDS = 86_400L
    private const val MAX_TEXT = 1_000
    /** One playlist of Grayjay, some hundred thousand addresses: more is no playlist. */
    private const val MAX_LIST = 8_000_000
    private const val SONG_BYTES = 400
}
