package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.shared.SharedProvider
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import java.io.File

/**
 * "How much of my music is there?": of the songs in one service's playlists and liked songs, how many a sync would
 * find on another, before anybody moves. The songs are judged by the sync's own preview ([SyncEngine.plan], with no
 * target playlist): the same searches and rules, the matches and the misses saved from before, the service's pace and its
 * pauses. Nothing is written on either service; what is found for sure is kept as a preview keeps it, so a move made
 * later does not search for it again.
 *
 * It is an estimate, as of the day it was made: catalogues change, and a match can be wrong. A look is kept on the disk
 * as it goes, one for each pair of services, and one stopped half way (by the person, by the service, by the day's
 * quota) goes on where it was.
 */
object Coverage {
    /** A song found only near enough to ask the person: [found] may be another version of it. */
    @Serializable
    data class Doubt(val song: Track, val found: Track)

    /** One playlist, looked at whole: the [ids] of its songs, once each. */
    @Serializable
    data class Part(val id: String, val name: String, val ids: List<String>)

    @Serializable
    data class NotRead(val name: String, val why: String)

    /**
     * The songs of [from] on [to]: of one [playlist], or of all of them (null). [found]: ids of [from] a sync would add
     * there; [missing]: not found, or marked as not there by the person; [left]: on the person's blocklist, not looked for.
     * [ended]: 0 while there is something left to look for; [stopped]: why it stopped by itself, [renews] when it can go on (0: not known).
     */
    @Serializable
    data class Look(
        val from: String, val to: String, val playlist: String? = null, val playlistName: String = "", val lists: Int = 0,
        val parts: List<Part> = emptyList(), val notRead: List<NotRead> = emptyList(),
        val found: Set<String> = emptySet(), val doubts: List<Doubt> = emptyList(), val missing: List<Track> = emptyList(), val left: Set<String> = emptySet(),
        val at: Long = 0, val ended: Long = 0, val stopped: String = "", val renews: Long = 0,
    ) {
        /** How many songs were looked for, each once. */
        val songs: Int get() = found.size + doubts.size + missing.size

        /** Of 100 [songs], those found for sure; never 100 while one is not. */
        val percent: Int get() = share(found.size)
        /** The same, with those in doubt. */
        val percentAtMost: Int get() = share(found.size + doubts.size)
        private fun share(n: Int) = if (songs == 0) 0 else (n * 100L / songs).toInt()

        /** The playlists that lose songs, the most first: name, missing (or in doubt), songs. */
        fun byPlaylist(): List<Triple<String, Int, Int>> {
            val not = missing.mapTo(HashSet()) { it.id }.apply { doubts.mapTo(this) { it.song.id } }
            return parts.map { p -> Triple(p.name, p.ids.count { it in not }, p.ids.size) }.filter { it.second > 0 }.sortedByDescending { it.second }
        }
    }

    /** How far it is: [name] is the playlist, [done] of its [total] songs to look for (0: being read); [lists] of [allLists] done before it; [waiting]: seconds the service asked to wait. */
    data class Step(val name: String, val done: Int, val total: Int, val lists: Int, val allLists: Int, val waiting: Int = 0)

    /** Songs handed to one preview: a look that is stopped has to repeat no more than the doubts of these. */
    private const val AT_ONCE = 200
    private const val IN_A_ROW = 3
    private const val YOUTUBE = "youtube"
    /** Of YouTube's searches of a day, those a look leaves to the syncs. */
    private const val YOUTUBE_LEFT = QuotaMeter.YOUTUBE_SEARCH_DAILY / 2
    /** A song not found takes more than one search. */
    private const val YOUTUBE_PER_SONG = 4

    /** Services with songs of the person's to look for. */
    fun readable(p: MusicProvider): Boolean = !p.linkOnly && p.id != SharedProvider.ID

    /** Those [from]'s songs can be looked for on: another service (not another account of the same), connected, whose playlists a sync can fill. */
    fun targets(env: Env, from: MusicProvider, all: List<MusicProvider>): List<MusicProvider> = all.filter {
        it.requiresAuth && it.isConnected(env) && it.canWrite && !it.linkOnly && it.id != SharedProvider.ID && it.serviceId != LocalFilesProvider.serviceId &&
            FileStore.service(it.id) != FileStore.service(from.id)
    }

    /**
     * Looks for the songs of [playlist] (null: every playlist of the person's, and the liked songs) on [to]. One stopped
     * half way goes on where it was, unless [anew].
     */
    suspend fun look(env: Env, from: MusicProvider, to: MusicProvider, playlist: String? = null, anew: Boolean = false, onStep: (Step) -> Unit = {}): Look {
        val all = LibraryTools.unplayableTargets(env, from)
        val lists: List<Playlist> = if (playlist == null) all else all.filter { it.id == playlist }.ifEmpty { throw ProviderException(env.text("ai_songs_no_playlist")) }
        val going = last(env, from.id, to.id)?.takeIf { !anew && it.ended == 0L && it.playlist == playlist }
        val ids = lists.mapTo(HashSet()) { it.id }
        var now = (going ?: Look(from.id, to.id, playlist, if (playlist == null) "" else lists.first().name, at = System.currentTimeMillis()))
            .let { l -> l.copy(lists = lists.size, parts = l.parts.filter { it.id in ids }, notRead = emptyList(), stopped = "", renews = 0) }
        save(env, now)
        val engine = SyncEngine(env)
        val dstKey = FileStore.matchTarget(to.id, null)
        val judged = HashSet<String>().apply { addAll(now.found); addAll(now.left); now.doubts.mapTo(this) { it.song.id }; now.missing.mapTo(this) { it.id } }
        try {
            var row = 0
            val whole = now.parts.mapTo(HashSet()) { it.id }
            for (pl in lists.filter { it.id !in whole }) {
                fun step(done: Int, total: Int, waiting: Int = 0) = onStep(Step(pl.name, done, total, now.parts.size + now.notRead.size, lists.size, waiting))
                step(0, 0)
                val songs = try {
                    from.tracks(env, pl.id).filter { it.kind.isEmpty() && it.id.isNotBlank() }.distinctBy { it.id }.also { row = 0 }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    now = now.copy(notRead = now.notRead + NotRead(pl.name, e.message ?: e.javaClass.simpleName))
                    save(env, now)
                    if (++row >= IN_A_ROW) { now = now.copy(stopped = e.message ?: e.javaClass.simpleName); break }
                    continue
                }
                // What is known already asks nothing of anybody.
                val known = songs.filter { it.id !in judged }.groupBy { t ->
                    when {
                        env.store.isIgnored(from.id, t.id, dstKey) -> 1
                        env.store.cachedMatch(from.id, t.id, dstKey) != null && env.store.autoRevision(FileStore.cacheKey(from.id, t.id, dstKey)) != Matcher.OPEN_REVISION -> 2
                        else -> 0
                    }
                }
                now = now.copy(found = now.found + known[2].orEmpty().map { it.id }, missing = now.missing + known[1].orEmpty())
                known.filterKeys { it != 0 }.values.forEach { l -> l.mapTo(judged) { it.id } }
                val open = known[0].orEmpty().toMutableList()
                val total = open.size
                while (open.isNotEmpty()) {
                    val size = if (to.serviceId != YOUTUBE) AT_ONCE else {
                        val searches = QuotaMeter.YOUTUBE_SEARCH_DAILY - YOUTUBE_LEFT - QuotaMeter.searchesUsed(env.store.data, to.serviceId)
                        if (searches <= 0) { now = now.copy(stopped = env.text("cover_quota", to.label(env), YOUTUBE_LEFT.toInt(), QuotaMeter.renewsAt()), renews = QuotaMeter.renewal()); break }
                        (searches / YOUTUBE_PER_SONG).toInt().coerceIn(1, AT_ONCE)
                    }
                    val some = open.take(size)
                    val mine = some.mapTo(HashSet()) { it.id }
                    // Every other song of the playlist is left out of this preview, as a person leaves one out of a sync.
                    val job = SyncJob(
                        id = "coverage", name = pl.name, source = PlaylistRef(from.id, pl.id, pl.name), target = PlaylistRef(to.id),
                        ignoredSourceIds = songs.filter { it.id !in mine }.map { it.id },
                    )
                    val before = total - open.size
                    step(before, total)
                    val plan = engine.plan(job, { p ->
                        if (p.step == Progress.Step.MATCHING) step(before + p.done, total) else if (p.isWait) step(before, total, waiting = (p.total - p.done).coerceAtLeast(1))
                    }, createTarget = false, interactive = true)
                    val sure = some.filter { FileStore.cacheKey(from.id, it.id, to.id) in plan.newMatches }.map { it.id }
                    val doubts = plan.uncertain.filter { it.source.id in mine }.map { Doubt(it.source, it.chosen) }.distinctBy { it.song.id }
                    val missing = (plan.unmatched + plan.noVersion).filter { it.id in mine }.distinctBy { it.id }
                    val said = HashSet(sure).apply { doubts.mapTo(this) { it.song.id }; missing.mapTo(this) { it.id } }
                    // Neither found nor missing: on the blocklist, or not reached because the service stopped answering.
                    val rest = some.filter { it.id !in said }
                    val stopped = plan.dailyStop != null || rest.size > plan.blocked
                    now = now.copy(found = now.found + sure, doubts = now.doubts + doubts, missing = now.missing + missing, left = if (stopped) now.left else now.left + rest.map { it.id })
                    judged += said
                    if (!stopped) rest.mapTo(judged) { it.id }
                    open.removeAll { it.id in judged }
                    if (stopped) {
                        now = now.copy(stopped = plan.dailyStop?.let { env.text("yt_quota_used", to.label(env), QuotaMeter.renewsAt()) } ?: env.text("cover_pause", to.label(env)), renews = plan.dailyStop?.renews ?: 0)
                        break
                    }
                    save(env, now)
                }
                if (now.stopped.isNotEmpty()) break
                now = now.copy(parts = now.parts + Part(pl.id, pl.name, songs.map { it.id }))
                save(env, now)
            }
            if (now.stopped.isEmpty()) now = now.copy(ended = System.currentTimeMillis())
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // Nothing could be looked up: said on the page, and what was found before stays.
            now = now.copy(stopped = e.message ?: e.javaClass.simpleName)
        } finally {
            val order = lists.withIndex().associate { (i, p) -> p.id to i }
            now = now.copy(parts = now.parts.sortedBy { order[it.id] })
            save(env, now)
        }
        env.log("overlap", "${from.displayName} on ${to.displayName}: ${now.found.size} of ${now.songs} songs found, ${now.doubts.size} in doubt, ${now.missing.size} not, ${now.parts.size} of ${lists.size} playlists" + if (now.stopped.isEmpty()) "" else ", stopped: ${now.stopped.take(160)}")
        return now
    }

    // ---------------------------------------------------------------- what is kept

    private const val DIR = "coverage"
    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9.-]"), "_")
    private fun file(env: Env, from: String, to: String) = File(File(env.dataDir, DIR), safe(from) + "__" + safe(to) + ".json")

    /** The last look for [from]'s songs on [to], ended or not; null when there was none. */
    fun last(env: Env, from: String, to: String): Look? = synchronized(this) { read(file(env, from, to)) }

    /** The looks for [from]'s songs, one for each service, those with the most of them first. */
    fun all(env: Env, from: String): List<Look> = synchronized(this) {
        File(env.dataDir, DIR).listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull(::read).filter { it.from == from }.sortedWith(compareByDescending<Look> { it.percent }.thenBy { it.to })
    }

    fun forget(env: Env, from: String, to: String) = synchronized(this) { file(env, from, to).delete(); Unit }

    private fun read(f: File): Look? = f.takeIf { it.isFile }?.let { runCatching { json.decodeFromString(Look.serializer(), it.readText()) }.getOrNull() }
    private fun save(env: Env, look: Look) = synchronized(this) { AtomicFiles.write(file(env, look.from, look.to), json.encodeToString(Look.serializer(), look)) }
}
