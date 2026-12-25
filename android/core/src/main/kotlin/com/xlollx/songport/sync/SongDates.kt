package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * When Trackhop first saw each song of a list whose service does not say when songs were added, for the
 * rules that ask ("added in the last N days", newest first). Kept on its own, a line for each song, as
 * long as a rule reads the list: the versions of the time machine ([PlaylistHistory]) go away with the
 * setting, and with the days. They are where a list starts from, when there are any.
 *
 * A song is itself under a new id (a server scanned again), as in [SongSet]. One missing for a few days
 * was only not listed, and keeps its date; gone longer, it was added again. When most of a list is new
 * at once, that is a service that changed its ids and names, or a list replaced: nobody can say which,
 * so those songs have no date, and the rules name them instead of taking them all for new.
 */
internal object SongDates {
    /** [at]: first seen; 0: already there at the first look; below zero: came with most of the list, at that time. [gone]: not listed since. */
    @Serializable
    data class Seen(val id: String, val name: String, val at: Long = 0, val gone: Long = 0)

    /** [since]: the first look. */
    @Serializable
    data class Book(val since: Long = 0, val songs: List<Seen> = emptyList()) {
        private val byId: Map<String, Seen> by lazy { songs.associateBy { it.id } }
        /** When [t] was added; 0 when that is not known. */
        fun added(t: Track): Long = byId[t.id]?.at?.coerceAtLeast(0) ?: 0
        /** A time [t] is known to have been there by, where [added] has none: it answers a rule whose days begin after it. */
        fun by(t: Track): Long? = byId[t.id]?.let { if (it.at < 0) -it.at else if (it.at == 0L) since else null }
    }

    private const val DAY = 24 * 60 * 60_000L
    /** Missing for less than this, a song was only left out of a listing. */
    const val BACK_MS = 7 * DAY
    /** Songs gone for longer are forgotten. */
    private const val FORGET_MS = 400 * DAY
    /** Up to this many songs at once are always new songs. */
    private const val FEW = 20
    private const val DIR = "rule-dates"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    /** [book] after a whole listing, [songs], read at [now]. */
    fun see(book: Book, songs: List<Track>, now: Long): Book {
        val names = SongSet.Names()
        fun name(t: Track) = if (t.title.isBlank()) "" else names.of(t)
        val listed = songs.distinctBy { it.id }
        if (book.since == 0L) return Book(now, listed.map { Seen(it.id, name(it)) })
        val byId = book.songs.associateBy { it.id }
        // The same song twice, under two ids: the first date of either.
        val byName = book.songs.filter { it.name.isNotEmpty() }.groupBy { it.name }.mapValues { (_, l) -> l.minBy { s -> kotlin.math.abs(s.at) } }
        val known = listed.associateWith { byId[it.id] ?: byName[name(it)] }
        /** Never seen, or gone for so long that it was added again. */
        fun new(was: Seen?) = was == null || (was.gone != 0L && now - was.gone > BACK_MS)
        val flood = known.count { new(it.value) } > maxOf(FEW, book.songs.count { it.gone == 0L })
        val out = LinkedHashMap<String, Seen>()
        for ((t, was) in known) out[t.id] = when {
            was == null || new(was) -> Seen(t.id, name(t), if (flood) -now else now)
            else -> Seen(t.id, was.name, was.at)
        }
        val there = out.values.filter { it.name.isNotEmpty() }.mapTo(HashSet()) { it.name }
        for (s in book.songs) if (s.id !in out && s.name !in there) {
            val gone = if (s.gone != 0L) s.gone else now
            if (now - gone < FORGET_MS) out[s.id] = s.copy(gone = gone)
        }
        return Book(book.since, out.values.toList())
    }

    /**
     * The dates of [playlistId] with [songs], its listing of [now], in them. [keep]: written down (a run);
     * a preview only looks.
     */
    fun of(env: Env, provider: String, playlistId: String, songs: List<Track>, now: Long, keep: Boolean): Book = synchronized(lock) {
        val file = file(env, provider, playlistId)
        val was = read(file) ?: PlaylistHistory.versions(env, provider, playlistId).filter { it.first < now && it.second.isNotEmpty() }
            .fold(Book()) { b, (at, l) -> see(b, l, at) }
        val book = see(was, songs, now)
        if (keep && book != read(file)) AtomicFiles.write(file, ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(json.encodeToString(Book.serializer(), book).toByteArray()) } }.toByteArray())
        book
    }

    /** Only the lists some rules still read are kept: [used], by service and playlist. */
    fun tidy(env: Env, used: Set<Pair<String, String>>) = synchronized(lock) {
        val names = used.mapTo(HashSet()) { (p, id) -> file(env, p, id).name }
        File(env.dataDir, DIR).listFiles().orEmpty().filter { it.name !in names }.forEach { it.delete() }
    }

    private fun file(env: Env, provider: String, playlistId: String) = File(File(env.dataDir, DIR), PlaylistHistory.key(provider, playlistId) + ".json.gz")

    private fun read(f: File): Book? = f.takeIf { it.isFile }?.let {
        runCatching { GZIPInputStream(it.inputStream()).use { g -> json.decodeFromString(Book.serializer(), g.readBytes().toString(Charsets.UTF_8)) } }.getOrNull()
    }
}
