package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.NoRetry
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Playlists for NewPipe: added to a copy of the user's own backup (NewPipe's Settings › Backup and
 * restore › Export database), which NewPipe then imports. An import replaces everything NewPipe has,
 * so the lists go into its own backup and never into a new, empty one.
 *
 * The file given is only read; [add] writes another. In the copy, the database gets the new rows
 * ([SqliteFile]) and every other file of the zip is as it was. Known: the database's versions 7 to 9;
 * another one is refused, not guessed.
 */
object NewPipeBackup {
    /** [reason]: the name of the text that says it (newpipe_error_…). */
    class Refused(val reason: String, message: String) : Exception(message)

    /** A song as NewPipe keeps it. [id]: the YouTube video's. */
    data class Song(val id: String, val title: String, val artist: String, val durationMs: Long)
    data class Entry(val name: String, val songs: List<Song>)
    /** A playlist as it went in: its name there, how many songs. */
    data class Added(val name: String, val songs: Int)

    /** A source playlist's songs on YouTube, and the ones left out: not there, or ([stopped]) not looked for any more. */
    data class Resolved(val songs: List<Song>, val left: List<Track>, val stopped: String? = null)

    private const val DB = "newpipe.db"
    private const val YOUTUBE = 0L
    private val VERSIONS = 7..9
    private val VIDEO = Regex("[A-Za-z0-9_-]{11}")
    private val WRITTEN = setOf("uid", "name", "is_thumbnail_permanent", "thumbnail_stream_id", "display_index")

    /** The playlists in the backup, by name, with how many entries each has; or [Refused]. */
    fun playlists(backup: () -> InputStream): List<Added> {
        val db = read(backup)
        val counts = db.rows(table(db, "playlist_stream_join")).groupingBy { it["playlist_id"] as? Long }.eachCount()
        return db.rows(table(db, "playlists")).map { Added(it["name"] as? String ?: "", counts[it["uid"] as? Long] ?: 0) }
    }

    /**
     * Writes to [out] a copy of [backup] (opened twice, only read) with [lists] added, each as a new
     * playlist: one whose name is taken gets a number, an empty one is left out. Nothing goes to [out]
     * before the backup is read and understood.
     */
    fun add(backup: () -> InputStream, lists: List<Entry>, out: OutputStream): List<Added> {
        val db = read(backup)
        val added = write(db, lists)
        ZipInputStream(backup().buffered()).use { zip ->
            val to = ZipOutputStream(out)
            while (true) {
                val e = zip.nextEntry ?: break
                to.putNextEntry(ZipEntry(e.name).also { n -> if (e.time >= 0) n.time = e.time })
                if (e.name == DB) db.writeTo(to) else zip.copyTo(to)
                to.closeEntry()
            }
            to.finish(); to.flush()
        }
        return added
    }

    private fun read(backup: () -> InputStream): SqliteFile {
        var db: SqliteFile? = null
        try {
            ZipInputStream(backup().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name == DB) {
                        if (db != null) throw Refused("newpipe_error_not_backup", "two databases in the zip")
                        // The database ends with its entry; the zip goes on.
                        db = SqliteFile.open(object : FilterInputStream(zip) { override fun close() = Unit })
                    } else if (e.name.startsWith("$DB-")) throw Refused("newpipe_error_not_backup", "the database was still in use")
                }
            }
        } catch (e: java.util.zip.ZipException) {
            throw Refused("newpipe_error_damaged", "the zip is damaged: ${e.message}")
        } catch (e: java.io.EOFException) {
            throw Refused("newpipe_error_damaged", "the zip is cut short")
        } catch (e: SqliteFile.Damaged) {
            throw damaged(e)
        } catch (e: SqliteFile.Unsupported) {
            throw unknown(e)
        } catch (e: OutOfMemoryError) {
            throw noRoom()
        }
        val found = db ?: throw Refused("newpipe_error_not_backup", "no $DB in it")
        if (found.userVersion !in VERSIONS) throw Refused("newpipe_error_version", "database version ${found.userVersion}")
        return found
    }

    private fun damaged(e: Exception) = Refused("newpipe_error_damaged", "the database is damaged: ${e.message}")
    private fun unknown(e: Exception) = Refused(if (e is SqliteFile.TooLarge) "newpipe_error_large" else "newpipe_error_version", "the database is not one Trackhop writes: ${e.message}")
    private fun noRoom() = Refused("newpipe_error_large", "not enough memory for this database")

    private fun table(db: SqliteFile, name: String): SqliteFile.Table = try {
        db.table(name) ?: throw Refused("newpipe_error_version", "no table $name")
    } catch (e: SqliteFile.Damaged) { throw damaged(e) } catch (e: SqliteFile.Unsupported) { throw unknown(e) }

    private fun write(db: SqliteFile, lists: List<Entry>): List<Added> = try {
        val streams = table(db, "streams"); val playlists = table(db, "playlists"); val join = table(db, "playlist_stream_join")
        val known = db.rows(streams).filter { it["service_id"] == YOUTUBE }.associateTo(HashMap()) { it["url"] as? String to it["uid"] as Long }
        val names = db.rows(playlists).mapNotNullTo(HashSet()) { it["name"] as? String }
        val firstStream = db.nextRow(streams); val firstList = db.nextRow(playlists)
        val newStreams = ArrayList<Map<String, Any?>>(); val newLists = ArrayList<Map<String, Any?>>(); val entries = ArrayList<Map<String, Any?>>()
        val added = ArrayList<Added>()
        for (list in lists) {
            val songs = list.songs.filter { VIDEO.matches(it.id) }
            if (songs.isEmpty()) continue
            val ids = songs.map { s ->
                val url = "https://www.youtube.com/watch?v=${s.id}"
                known.getOrPut(url) {
                    newStreams += mapOf(
                        "service_id" to YOUTUBE, "url" to url, "title" to s.title, "stream_type" to "VIDEO_STREAM", "duration" to s.durationMs / 1000,
                        "uploader" to s.artist, "thumbnail_url" to "https://i.ytimg.com/vi/${s.id}/hqdefault.jpg",
                    )
                    firstStream + newStreams.size - 1
                }
            }
            val base = list.name.trim().ifEmpty { "Trackhop" }
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { names.add(it) }
            val uid = firstList + newLists.size
            // As NewPipe makes one: its first song's picture and, where the lists have an order (version 9), -1: before the others.
            newLists += mapOf("name" to name, "is_thumbnail_permanent" to false, "thumbnail_stream_id" to ids.first(), "display_index" to -1L).filterKeys { it in playlists.columns }
            ids.forEachIndexed { i, id -> entries += mapOf("playlist_id" to uid, "stream_id" to id, "join_index" to i.toLong()) }
            added += Added(name, ids.size)
        }
        if (newLists.isNotEmpty()) {
            // A column this code does not know may not be left empty: refused rather than guessed.
            if (!WRITTEN.containsAll(playlists.columns)) throw Refused("newpipe_error_version", "unknown columns")
            db.insert(streams, firstStream, newStreams)
            db.insert(playlists, firstList, newLists)
            db.insert(join, db.nextRow(join), entries)
        }
        added
    } catch (e: SqliteFile.Damaged) { throw damaged(e) } catch (e: SqliteFile.Unsupported) { throw unknown(e) } catch (e: OutOfMemoryError) { throw noRoom() }

    // ------------------------------------------------------------------ songs on YouTube

    private fun onYouTube(providerId: String) = FileStore.family(providerId) == "youtube"

    /** The connected YouTube account the songs of other services are looked for with: one without a daily quota first. */
    fun searcher(env: Env): MusicProvider? = Providers.connectors().filter { onYouTube(it.id) && it.isConnected(env) }.minByOrNull { if (it.id.startsWith("youtube")) 1 else 0 }

    /**
     * [tracks] of [source] as YouTube videos: a YouTube playlist's own, a match a sync or the user made
     * before, else [search]ed for, and kept as a sync keeps it. A song not found is left out and named.
     * A quota that is used up, or a service that says not to be asked again, ends the looking, not the export.
     */
    suspend fun resolve(env: Env, source: MusicProvider, tracks: List<Track>, search: MusicProvider?, progress: (Int, Int) -> Unit = { _, _ -> }): Resolved {
        val songs = ArrayList<Song>(); val left = ArrayList<Track>(); val fresh = HashMap<String, String>()
        var stopped: String? = null; var failed = 0
        fun add(t: Track, id: String) { songs += Song(id, t.title, t.artistLine, t.durationMs) }
        tracks.forEachIndexed { i, t ->
            progress(i, tracks.size)
            val known = if (onYouTube(source.id)) t.id else env.store.cachedMatch(source.id, t.id, "youtube")
            when {
                known != null && VIDEO.matches(known) -> add(t, known)
                onYouTube(source.id) || search == null || stopped != null || env.store.isIgnored(source.id, t.id, "youtube") -> left += t
                else -> {
                    val best = try {
                        Matcher.best(t, search.search(env, t)).also { failed = 0 }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        // Three in a row, or a plain "not again": the rest would only wait for the same answer.
                        if ((e as? ProviderException)?.cause is NoRetry || ++failed == 3) stopped = e.message ?: e.javaClass.simpleName
                        null
                    }
                    if (best != null && VIDEO.matches(best.id)) { add(t, best.id); fresh[FileStore.cacheKey(source.id, t.id, search.id)] = best.id } else left += t
                }
            }
        }
        progress(tracks.size, tracks.size)
        env.store.putMatches(fresh, auto = true)
        return Resolved(songs, left, stopped)
    }

    /** What an export did, for the person: each playlist as it went in, and by playlist the songs left out. */
    data class Outcome(val added: List<Added>, val left: Map<String, List<Track>>, val stopped: String?)

    /** Reads [playlists] of [source], finds their songs on YouTube and writes the copy of [backup] to [out] (nothing, when no song was found). */
    suspend fun export(
        env: Env, source: MusicProvider, playlists: List<Playlist>, backup: () -> InputStream, out: OutputStream,
        search: MusicProvider? = searcher(env), progress: (String, Int, Int) -> Unit = { _, _, _ -> },
    ): Outcome {
        // The backup first: a file that is not one costs no search.
        read(backup)
        var stopped: String? = null
        val left = LinkedHashMap<String, List<Track>>()
        val lists = playlists.map { p ->
            val r = resolve(env, source, source.tracks(env, p.id), search.takeIf { stopped == null }) { n, all -> progress(p.name, n, all) }
            r.stopped?.let { stopped = it }
            if (r.left.isNotEmpty()) left[p.name] = left[p.name].orEmpty() + r.left
            Entry(p.name, r.songs)
        }
        if (lists.all { it.songs.isEmpty() }) return Outcome(emptyList(), left, stopped)
        val added = add(backup, lists, out)
        env.log("newpipe", "${added.size} playlists, ${added.sumOf { it.songs }} songs added to a copy of the backup, ${left.values.sumOf { it.size }} left out")
        return Outcome(added, left, stopped)
    }
}
