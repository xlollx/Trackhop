package com.xlollx.songport.sync

import com.xlollx.songport.model.NoRetry
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The weekly look at the person's own playlists, on or off with [on]: which songs the service no longer
 * plays, and which it plays another recording of ([SongSwaps]). Nothing is changed: what it finds goes
 * in [PlaylistNotices], where one notice and one page say it.
 *
 * It must cost little, for nobody is waiting for it. A playlist whose songs a sync or a backup has read
 * in the last days is not read again; one at a time, with a pause; at most [MAX_SONGS] songs of a service
 * in one look, those not looked at for longest first; a service that says "too many requests" is left
 * alone until the next week; and where requests come out of a day's quota (YouTube), a tenth of it at most.
 */
object PlaylistCheck {
    const val EVERY_MS = 7L * 24 * 3_600_000
    /** Looked at less than this ago, by whoever: not again this week. */
    private const val RECENT_MS = 6L * 24 * 3_600_000
    const val MAX_SONGS = 10_000
    /** Units of YouTube's day a look may take, and never past half of the day's. */
    const val MAX_UNITS = QuotaMeter.YOUTUBE_DAILY / 10
    internal var pauseMs = 1_500L

    fun on(env: Env): Boolean = env.store.data.settings.unplayableCheck
    fun set(env: Env, on: Boolean) {
        env.store.updateSettings { it.copy(unplayableCheck = on) }
        // Turned on once, the offer has nothing more to ask, off again too.
        if (on) state(env)["offer"] = "answered"
    }

    /** The name is the one of before 2.6, when only the server kept its last look, and only for songs that no longer play. */
    private fun state(env: Env) = env.keyValues("unplayable_weekly")

    /** Whether to offer it: a sync went well, a service here can tell, and the person has not answered yet. */
    fun offered(env: Env): Boolean =
        !on(env) && state(env)["offer"] == null && env.store.data.reports.any { it.ok && !it.partial } && services(env).isNotEmpty()

    /** "No, thanks", for good: the switch is still where it is. */
    fun decline(env: Env) { state(env)["offer"] = "answered" }

    /** The last look: when, and what it left to say. */
    data class Last(val at: Long, val gone: Int, val swapped: Int, val playlists: Int, val services: Int, val failed: Int, val later: Int)

    fun last(env: Env): Last? {
        val kv = state(env)
        fun n(key: String) = kv[key]?.toIntOrNull() ?: 0
        return Last(kv["at"]?.toLongOrNull() ?: return null, n("count"), n("swapped"), n("playlists"), n("services"), n("failed"), n("later"))
    }

    /** The services that can tell: connected, and saying which songs they no longer play. */
    fun services(env: Env): List<MusicProvider> = Providers.connectors().filter { it.detectsUnplayable && it.isConnected(env) }

    private fun looks(env: Env) = env.keyValues("playlist_looks")
    /** Whoever read [playlistId] saw which of its songs play. */
    internal fun looked(env: Env, provider: String, playlistId: String, now: Long) { looks(env)["$provider|$playlistId"] = now.toString() }
    private fun lookedAt(env: Env, provider: String, playlistId: String): Long = looks(env)["$provider|$playlistId"]?.toLongOrNull() ?: 0

    /**
     * One service looked at. [gone], [swapped]: songs noted and not answered yet, in [playlists]
     * playlists; [read]: playlists read now; [later]: left for the next look; [failed]: why the others
     * could not be read.
     */
    data class Looked(val provider: String, val gone: Int, val swapped: Int, val playlists: Int, val read: Int, val later: Int, val failed: List<String>)

    data class Result(val services: List<Looked>) {
        val gone: Int get() = services.sumOf { it.gone }
        val swapped: Int get() = services.sumOf { it.swapped }
        val playlists: Int get() = services.sumOf { it.playlists }
        val later: Int get() = services.sumOf { it.later }
        val failed: List<String> get() = services.flatMap { it.failed }
        /** Not one playlist read, and not for lack of any: the network, most likely. */
        val nothingRead: Boolean get() = services.isNotEmpty() && services.all { it.read == 0 && it.failed.isNotEmpty() }
    }

    /** [all]: asked for by the person at [now], so also the playlists read lately; those read since then are not read again when a look cut short goes on. */
    suspend fun run(env: Env, services: List<MusicProvider> = services(env), all: Boolean = false, now: Long = System.currentTimeMillis(), onProgress: (MusicProvider, String) -> Unit = { _, _ -> }): Result {
        // One look at a time for each person: the second finds everything read just now.
        return locks.computeIfAbsent(env.dataDir.path) { Mutex() }.withLock { looked(env, services, all, now, onProgress) }
    }

    private val locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    /** The news this look finds, and takes back. */
    private val SONGS = setOf(PlaylistNotices.Kind.SWAPPED, PlaylistNotices.Kind.GONE)

    private suspend fun looked(env: Env, services: List<MusicProvider>, all: Boolean, now: Long, onProgress: (MusicProvider, String) -> Unit): Result {
        val looked = services.map { p -> look(env, p, all, now) { onProgress(p, it) } }
        // What the history found in these readings is on its writer's thread.
        PlaylistHistory.settle()
        val noted = PlaylistNotices.entries(env)
        val result = Result(looked.map { l ->
            val mine = noted.filter { it.provider == l.provider }
            val gone = mine.filter { it.kind == PlaylistNotices.Kind.GONE }
            val swapped = mine.filter { it.kind == PlaylistNotices.Kind.SWAPPED }
            l.copy(gone = gone.sumOf { it.counts.went }, swapped = swapped.sumOf { e -> e.counts.pairs }, playlists = (gone + swapped).distinctBy { it.playlistId }.size)
        })
        if (!result.nothingRead) state(env).let { kv ->
            mapOf("at" to now, "count" to result.gone, "swapped" to result.swapped, "playlists" to result.playlists, "services" to looked.size, "failed" to result.failed.size, "later" to result.later)
                .forEach { (k, v) -> kv[k] = v.toString() }
        }
        env.log("unplayable", "weekly check: ${result.gone} unplayable, ${result.swapped} swapped in ${looked.size} services, ${looked.sumOf { it.read }} playlists read, ${result.later} left for the next" +
            if (result.failed.isEmpty()) "" else "; ${result.failed.size} not read")
        return result
    }

    private suspend fun look(env: Env, p: MusicProvider, all: Boolean, now: Long, onProgress: (String) -> Unit): Looked {
        val failed = ArrayList<String>()
        var read = 0
        val targets = try {
            LibraryTools.unplayableTargets(env, p)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            env.log("unplayable", "${p.label(env)}: ${e.message ?: e.javaClass.simpleName}")
            return Looked(p.id, 0, 0, 0, 0, 0, listOf(e.message ?: e.javaClass.simpleName))
        }
        // A playlist that is there no more has nothing left to say.
        val there = targets.mapTo(HashSet()) { it.id }
        PlaylistNotices.entries(env).filter { it.provider == p.id && it.kind in SONGS && it.playlistId !in there }.forEach { PlaylistNotices.remove(env, it.id) }

        val due = targets.filter { it.trackCount != 0 && (if (all) lookedAt(env, p.id, it.id) < now else now - lookedAt(env, p.id, it.id) >= RECENT_MS) }.sortedBy { lookedAt(env, p.id, it.id) }
        var songs = 0
        val unitsBefore = QuotaMeter.used(env.store.data, p.id)
        for ((i, pl) in due.withIndex()) {
            val size = pl.trackCount.coerceAtLeast(0)
            if (read > 0 && songs + size > MAX_SONGS) return Looked(p.id, 0, 0, 0, read, due.size - i, failed)
            if (p.movesCostQuota) {
                val used = QuotaMeter.used(env.store.data, p.id)
                // A unit a page of fifty, and one more for its videos.
                val next = 2L * (size / 50 + 1)
                if (used - unitsBefore + next > MAX_UNITS || used + next > QuotaMeter.YOUTUBE_DAILY / 2) return Looked(p.id, 0, 0, 0, read, due.size - i, failed)
            }
            if (i > 0) delay(pauseMs)
            onProgress(pl.name)
            try {
                songs += maxOf(size, one(env, p, pl, now) { targets.filter { !MusicProvider.isLibrary(it.id) } })
                looked(env, p.id, pl.id, now)
                read++
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failed += e.message ?: e.javaClass.simpleName
                if (e is ProviderException && (e.code == 429 || e.cause is NoRetry)) {
                    env.log("unplayable", "${p.label(env)} asks to slow down: the other ${due.size - i - 1} playlists wait for the next look")
                    return Looked(p.id, 0, 0, 0, read, due.size - i - 1, failed)
                }
            }
        }
        return Looked(p.id, 0, 0, 0, read, 0, failed)
    }

    /** One playlist: what no longer plays, and what plays in place of a song of it. Answers how many songs it has, as far as it was read. */
    private suspend fun one(env: Env, p: MusicProvider, pl: Playlist, now: Long, lists: () -> List<Playlist>): Int {
        if (p.listsUnplayable(pl.id)) {
            // The listing says it all: read once, for the history too, which sees what was swapped.
            val listing = WholeListing.read(env, p, pl.id, PlaylistHistory.head(env, p.id, pl.id)?.newest?.count ?: 0) { lists() }
            if (listing.gone) return 0
            if (listing.whole) PlaylistHistory.record(env, p, pl.id, pl.name, listing.tracks, now, own = true)
            SongSwaps.noteGone(env, p.id, pl.id, pl.name, listing.tracks.filter { it.available == false }, now, whole = listing.whole)
            return listing.tracks.size
        }
        val entries = p.unplayable(env, pl.id)
        val gone = entries.filter { it.relinked == null }
        val names = if (gone.all { it.named }) emptyMap() else PlaylistHistory.songs(env, p.id, pl.id, gone.filter { !it.named }.mapTo(HashSet()) { it.track.id })
        SongSwaps.noteGone(env, p.id, pl.id, pl.name, gone.map { e -> if (e.named) e.track else names[e.track.id] ?: e.track }, now)
        val found = entries.filter { it.named }.mapNotNull { e ->
            e.relinked?.takeIf { !SongSwaps.sameRecording(e.track, it) }?.let { PlaylistNotices.Pair(e.track, it, e.index, SongSwaps.SERVICE) }
        }
        SongSwaps.note(env, p.id, pl.id, pl.name, found, now) { was ->
            was.why != SongSwaps.SERVICE || found.any { it.was.id == was.was.id && it.now.id == was.now.id }
        }
        return pl.trackCount.coerceAtLeast(entries.size)
    }
}
