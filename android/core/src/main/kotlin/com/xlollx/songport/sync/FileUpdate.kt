package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import java.io.InputStream

/**
 * "Update from file" (#267): the songs of a File playlist replaced by those of a newer file, under the
 * same id, so every sync, group, saved match and block that names the playlist goes on with it. First a
 * [Plan] to look at, which writes nothing; then [LocalFilesProvider.update] writes it and keeps what was
 * there, for [LocalFilesProvider.undoUpdate].
 */
object FileUpdate {
    /** Why nothing can be taken from a file: said by the pages in the person's language, and by the API in [message]. */
    enum class Why { EMPTY, CUT_SHORT, UNREADABLE, OTHER_PLAYLISTS, GONE }

    /** The playlist stays as it is. [detail]: what the reading said, or how many playlists the file has. */
    class Refused(val why: Why, val detail: String = "", message: String) : Exception(message)

    /** The playlist changed (a sync, a radio) after the plan was made: look again. */
    class Changed : Exception("The playlist changed meanwhile: look at the update again.")

    /** What must be asked about, beside the plain preview. */
    enum class Doubt {
        /** None of the playlist's songs is in the file: likely the file of another playlist. */
        ANOTHER,
        /** Many songs would go. */
        FEWER,
    }

    /**
     * What the update of [playlistId] with [fileName] would do. [tracks] is the whole new content, in the file's
     * order; [added] and [removed] what it changes, a song listed twice counted twice; [same] the songs that stay.
     * [version] is the content it was worked out on.
     */
    class Plan(
        val playlistId: String, val fileName: String, val tracks: List<Track>, val added: List<Track>, val removed: List<Track>,
        val same: Int, val before: Int, val nothingNew: Boolean, val version: String, val leftOut: ItunesLibrary.LeftOut = ItunesLibrary.LeftOut(),
        /** The songs' videos on YouTube, where the file says them ([ItunesLibrary.videos]). */
        val videos: Map<String, String> = emptyMap(),
        /**
         * The file is the playlist without its last songs, as a copy that stopped half way is too. Its own last
         * song may be another one: a line cut in two.
         */
        val endGone: Boolean = false,
    ) {
        /** The same songs, in another order or with other details. */
        val onlyOrder: Boolean get() = !nothingNew && added.isEmpty() && removed.isEmpty()

        val doubt: Doubt? = when {
            same == 0 && before >= ANOTHER_MIN -> Doubt.ANOTHER
            removed.size > FEWER_MIN && removed.size * 4 > before || removed.size >= ANOTHER_MIN && removed.size * 2 > before -> Doubt.FEWER
            else -> null
        }
    }

    /** A shorter playlist may well change all its songs. */
    private const val ANOTHER_MIN = 5

    /** As the engine's own net on removals: more than this many songs, and more than a quarter of the playlist. */
    private const val FEWER_MIN = 10

    /** The songs of a file for one playlist. */
    class Read(val tracks: List<Track>, val leftOut: ItunesLibrary.LeftOut = ItunesLibrary.LeftOut(), val videos: Map<String, String> = emptyMap())

    /**
     * The songs that the file [fileName] ([open] gives it from its start, each time) has for [playlistId]: all of
     * them, or of a library with several playlists the one of that name. Throws [Refused] and never writes.
     * [alone]: only a file that is one playlist, for a reading nobody asked for ([FolderWatch]).
     */
    fun read(env: Env, playlistId: String, fileName: String, liked: String, progress: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }, alone: Boolean = false, open: () -> InputStream): Read {
        val read = try {
            // Another app's backup or any other zip is no playlist to follow: told by its first bytes, never unpacked.
            if (alone && open().use(AppBackup::packed)) throw Refused(Why.UNREADABLE, message = "The file is a zip or a database, no playlist.")
            val backup = AppBackup.isOne(open)
            val library = when {
                backup -> AppBackup.read(open, liked, progress, cancelled)
                open().use { ItunesLibrary.looksLike(String(head(it), Charsets.UTF_8)) } ->
                    open().use { ItunesLibrary.read(PlaylistFiles.reader(it), progress, cancelled) }
                else -> null
            }
            if (library != null && alone && library.worthPicking) throw Refused(Why.OTHER_PLAYLISTS, library.choices.size.toString(), "The file has ${library.choices.size} playlists: import it by hand.")
            if (library != null) ofLibrary(library, playlistId, fileName) else {
                val s = env.store.data.settings
                var leftOut = ItunesLibrary.LeftOut()
                val tracks = open().use {
                    PlaylistFiles.readStream(
                        fileName, PlaylistFiles.reader(it), PlaylistFiles.NameLayout.of(s.fileNameLayout), NamePatterns.compileAll(s.fileNamePatterns),
                        progress, cancelled, { l -> leftOut = l }, strict = true,
                    )
                }
                Read(tracks, leftOut)
            }
        } catch (e: Refused) { throw e } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: ItunesLibrary.Incomplete) {
            throw Refused(Why.CUT_SHORT, message = e.message.orEmpty())
        } catch (e: Exception) {
            throw Refused(Why.UNREADABLE, e.message.orEmpty(), "The file could not be read: ${e.message ?: e.javaClass.simpleName}")
        }
        // Stopped while the last piece was read.
        if (cancelled()) throw java.util.concurrent.CancellationException("reading stopped")
        if (read.tracks.isEmpty()) throw Refused(Why.EMPTY, message = "No songs found in the file: the playlist stays as it is.")
        return read
    }

    private fun ofLibrary(lib: ItunesLibrary, playlistId: String, fileName: String): Read {
        fun read(tracks: List<Track>) = Read(tracks, lib.leftOutWhy, lib.videos)
        if (!lib.worthPicking) return read(lib.asOneList())
        // A "Name (2)" is the second file made from the playlist "Name": its own name first.
        val names = listOf(playlistId, playlistId.replace(COPY_TAIL, ""))
        names.forEach { n -> lib.choices.firstOrNull { CsvCodec.safeName(it.name) == n && it.size > 0 }?.let { return read(lib.tracksOf(it)) } }
        // The whole library as one list was called after its file.
        if (LocalFilesProvider.nameOf(fileName) in names) return read(lib.asOneList())
        throw Refused(Why.OTHER_PLAYLISTS, lib.choices.size.toString(), "The file has ${lib.choices.size} playlists and none is called \"$playlistId\": the playlist stays as it is.")
    }

    private val COPY_TAIL = Regex(""" \(\d+\)$""")

    private fun head(from: InputStream): ByteArray {
        val buf = ByteArray(4096)
        var at = 0
        while (at < buf.size) { val n = from.read(buf, at, buf.size - at); if (n < 0) break; at += n }
        return buf.copyOf(at)
    }

    /** What [read] would change in [before], the playlist's songs at [version]. */
    fun plan(playlistId: String, fileName: String, before: List<Track>, version: String, read: Read): Plan {
        val left = HashMap<String, ArrayDeque<Track>>()
        before.forEach { left.getOrPut(it.id) { ArrayDeque() }.addLast(it) }
        val had = HashMap<String, Track>().also { m -> before.forEach { m.putIfAbsent(it.id, it) } }
        // Whether the file says stars at all: then a song without them has none any more.
        val rated = read.tracks.any { it.rating > 0 || it.albumRating > 0 }
        val computed = read.tracks.any { it.computedRating > 0 }
        val added = ArrayList<Track>()
        var same = 0
        val tracks = read.tracks.map { t ->
            val old = left[t.id]?.removeFirstOrNull()
            if (old != null) same++ else added += t
            // A second entry of a song the playlist had once is the same song.
            (old ?: had[t.id])?.let { kept(it, t, rated, computed) } ?: t
        }
        val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Track, Boolean>()).apply { left.values.forEach(::addAll) }
        return Plan(
            playlistId, fileName, tracks, added, before.filter { it in gone }, same, before.size,
            nothingNew = CsvCodec.encode(tracks) == CsvCodec.encode(before), version = version, leftOut = read.leftOut, videos = read.videos,
            endGone = gone.isNotEmpty() && tracks.size <= before.size && (0 until tracks.size - 1).all { read.tracks[it].id == before[it].id },
        )
    }

    /**
     * [new], as the file has it, with what only the playlist knew of the song. The stars are the file's where it has
     * any ([rated], [computed]). The code of the recording, the exact id on a service, the length and the place of its
     * file belong to one recording: kept only where album and length do not say it is another one.
     */
    internal fun kept(old: Track, new: Track, rated: Boolean, computed: Boolean): Track {
        val alike = (old.album.isBlank() || new.album.isBlank() || old.album.trim().equals(new.album.trim(), ignoreCase = true)) &&
            (old.durationMs <= 0 || new.durationMs <= 0 || kotlin.math.abs(old.durationMs - new.durationMs) <= SAME_LENGTH_MS)
        val own = new.copy(
            rating = if (rated) new.rating else old.rating,
            albumRating = if (rated) new.albumRating else old.albumRating,
            computedRating = if (computed || rated) new.computedRating else old.computedRating,
            addedAt = if (new.addedAt > 0) new.addedAt else old.addedAt,
            addedBy = new.addedBy.ifBlank { old.addedBy },
            genre = new.genre.ifBlank { old.genre },
            composer = new.composer.ifBlank { old.composer },
            feedUrl = new.feedUrl ?: old.feedUrl,
            itunesId = new.itunesId ?: old.itunesId,
        )
        if (!alike) return own
        return own.copy(
            album = own.album.ifBlank { old.album },
            durationMs = if (own.durationMs > 0) own.durationMs else old.durationMs,
            isrc = own.isrc ?: old.isrc,
            idOn = own.idOn ?: old.idOn,
            path = own.path ?: old.path,
            year = if (own.year > 0) own.year else old.year,
        )
    }

    private const val SAME_LENGTH_MS = 5_000L

    /**
     * The playlist before an update ([before]) put back: what a sync or a radio added to it since ([now], not among
     * the songs the update [wrote]) stays, and what was taken out of it since does not come back.
     */
    fun undone(before: List<Track>, wrote: Set<String>, now: List<Track>): List<Track> {
        val there = now.mapTo(HashSet()) { it.id }
        val had = before.mapTo(HashSet()) { it.id }
        return before.filter { it.id in there || it.id !in wrote } + now.filter { it.id !in wrote && it.id !in had }
    }
}
