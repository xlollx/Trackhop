package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.SharedGroups
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Puts a playlist of the person's in order on the service itself: by title, artist, album, date added,
 * year or tempo, or shuffled. Songs are only moved, with the service's own way to do it
 * ([MusicProvider.reorderTracks]): none is ever taken out and put back, so whatever stops it half way leaves
 * every song in the playlist. Where a service has no such way, or an order can only be sent by writing
 * the playlist again, [Look.problem] says so and nothing is offered.
 *
 * [look] reads the playlist and says what can be done; [Look.plan] works an order out, without asking the
 * service anything; [run] reads the playlist again, keeps a copy of the order it has ([RunCopies]), moves the
 * songs and reads it once more to compare. [undo] goes back to that copy the same way.
 */
object PlaylistOrder {
    enum class By { TITLE, ARTIST, ALBUM, ADDED, YEAR, TEMPO, SHUFFLE }

    /** The longest playlist put in order: as far as a sync that keeps the order goes. */
    const val MAX_SONGS = 1500

    /** What a sync that is on does with this playlist's order. */
    enum class Effect {
        /** It writes here and keeps its source's order: its next run puts that order back. */
        BACK,
        /** It writes here: the songs it adds later go at the end. */
        ADDS,
        /** It copies this playlist and its order: the new order goes there too. */
        CARRIED,
    }

    data class Concern(val sync: AfterPutBack.Sync, val effect: Effect) {
        /** Worth turning off first: it starts by itself, and would undo the order or take it elsewhere. */
        val toPause: Boolean get() = effect != Effect.ADDS && sync.byItself
    }

    /** The order the playlist had before it was last put in order here, from the copy made then. */
    class Undo internal constructor(val at: Long, internal val run: String, internal val songs: List<Track>)

    /**
     * The playlist as it is now. [problem]: why it cannot be put in order, in words; null when it can.
     * [off]: the orders that cannot be chosen for these songs, each with its reason.
     */
    class Look internal constructor(
        val provider: MusicProvider, val playlist: Playlist, val now: List<Track>, val problem: String?,
        val off: Map<By, String>, val syncs: List<Concern>, val undo: Undo?,
        /** Of a shuffle that stopped before its end: the number to go on with; null: none did. */
        val seed: Long? = null,
    ) {
        /** [seed]: the same number shuffles the same songs the same way, whatever order they are in when it starts. */
        fun plan(env: Env, by: By, backwards: Boolean = false, seed: Long = 0): Plan {
            val wanted = if (by == By.SHUFFLE) shuffled(now, seed) else PlaylistOps.order(now, by, backwards, env.locale)
            val moves = Reorder.moves(now.map { it.id }, wanted.map { it.id }).size
            return Plan(this, by, backwards && by != By.SHUFFLE, if (by == By.SHUFFLE) seed else 0, wanted, moves, if (by == By.SHUFFLE) 0 else now.count { !PlaylistOps.has(it, by) },
                problem ?: off[by] ?: tooMany(env, provider, moves))
        }
    }

    /** [wanted]: the songs in the order asked for; [moves]: how many have to move; [unknown]: songs the order has nothing to go by, which go last. */
    class Plan internal constructor(
        val look: Look, val by: By, val backwards: Boolean, val seed: Long, val wanted: List<Track>, val moves: Int, val unknown: Int, val problem: String?,
    ) {
        val ready: Boolean get() = problem == null && moves > 0
        /** Names the list this was worked out from and the order chosen: a page that makes its plan again at the tap compares them. */
        val shown: String get() = java.security.MessageDigest.getInstance("SHA-256")
            .digest((look.now.map { it.id } + by.name + backwards.toString() + seed.toString()).joinToString("\n").toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    /**
     * [done]: the playlist, read again, is in the order asked for. Otherwise [why] says what happened, and [came] and
     * [went] count the songs somebody else added or took out meanwhile. [moved]: whether anything changed at all.
     * [late], the service's name: it took the order and lists the old one all the same, so far.
     */
    data class Result(
        val name: String, val songs: Int, val done: Boolean, val moved: Boolean, val why: String? = null, val came: Int = 0, val went: Int = 0,
        val paused: List<String> = emptyList(), val late: String? = null,
    )

    /** [Result] in words, a line each. */
    fun words(env: Env, r: Result, undone: Boolean = false): List<String> = listOfNotNull(
        when {
            r.done -> env.text(if (undone) "order_undone" else "order_done", r.name)
            r.came + r.went > 0 -> env.text("order_changed_meanwhile", r.name, r.came, r.went)
            r.late != null -> env.text("order_late", r.name, r.late)
            r.moved -> env.text("order_part", r.name)
            else -> env.text("order_not_moved", r.name)
        },
        r.why,
        if (r.paused.isEmpty()) null else env.text("undo_paused", r.paused.joinToString(", ")),
    )

    fun words(env: Env, c: Concern): String =
        env.text("order_sync_" + c.effect.name.lowercase(), c.sync.name) + if (c.sync.byItself || c.effect == Effect.ADDS) "" else " " + env.text("undo_next_hand")

    /** How an order is called, in the words of the tool that makes a sorted playlist. */
    fun label(env: Env, by: By): String = env.text(
        when (by) {
            By.TEMPO -> "order_sort_tempo"
            By.SHUFFLE -> "tools_make_shuffle"
            else -> "tools_make_sort_" + by.name.lowercase()
        },
    )

    /** Beside a song in the preview: what the order went by, or its album; [day] writes a date as the page does. */
    fun detail(t: Track, by: By, day: (Long) -> String): String = listOf(
        t.artistLine,
        when (by) {
            By.YEAR -> if (t.year > 0) t.year.toString() else ""
            By.ADDED -> if (t.addedAt > 0) day(t.addedAt) else ""
            By.TEMPO -> if (t.bpm > 0) "${Math.round(t.bpm)} BPM" else ""
            else -> t.album
        },
    ).filter { it.isNotBlank() }.joinToString(" · ")

    /** How many songs of the new order a page shows before anything is written. */
    const val PREVIEW = 10

    // ------------------------------------------------------------------ what can be done

    /** Whether [p] can move songs inside a playlist without writing the playlist again; null: it can, else why not. */
    fun refusal(env: Env, p: MusicProvider, now: List<Track>): String? = when {
        !p.canWrite || !Features.reorderOn(p) -> env.text("order_off_none", p.label(env))
        writesSongs(p, now) -> env.text(if (writesSongs(p, emptyList())) "order_off_rewrite" else "order_off_copies", p.label(env))
        else -> null
    }

    /** The order is sent as the list of songs, which then is the playlist: one missing or cut short takes songs out. */
    private fun writesSongs(p: MusicProvider, now: List<Track>) = p.reorderWritesWhole && p.orderDropsUnlisted(now) && !p.ordersAlone

    /** A list with an order of its own (likes, albums), or a playlist of somebody else's; null: one of the person's playlists. */
    private fun notOne(env: Env, p: MusicProvider, pl: Playlist): String? = when {
        MusicProvider.isLibrary(pl.id) || p.isLikes(pl.id) -> env.text("order_off_likes")
        !pl.ownedByMe -> env.text("order_off_not_yours")
        else -> null
    }

    /** Each move takes a part of the day's quota (YouTube): said before the first one, never found out half way. */
    private fun tooMany(env: Env, p: MusicProvider, moves: Int): String? {
        if (!p.movesCostQuota || moves == 0) return null
        val left = movesLeft(env, p)
        return if (moves <= left) null else env.text("order_off_quota", p.label(env), moves, left)
    }

    /** How many moves today's quota has room for, as this device counts it; -1 where moves are free. */
    fun movesLeft(env: Env, p: MusicProvider): Int =
        if (!p.movesCostQuota) -1 else ((QuotaMeter.YOUTUBE_DAILY - QuotaMeter.used(env.store.data, p.serviceId)) / QuotaMeter.COST_WRITE).toInt().coerceAtLeast(0)

    suspend fun look(env: Env, provider: MusicProvider, playlist: Playlist): Look {
        val early = notOne(env, provider, playlist) ?: refusal(env, provider, emptyList())
        if (early != null) return Look(provider, playlist, emptyList(), early, emptyMap(), emptyList(), null)
        val read = WholeListing.read(env, provider, playlist.id, playlist.trackCount.coerceAtLeast(0))
        val now = read.tracks
        val problem = when {
            read.gone -> env.text("order_off_gone", provider.label(env))
            !read.whole -> env.text("error_list_not_whole", provider.label(env))
            now.size > MAX_SONGS -> env.text("order_off_long", MAX_SONGS, now.size)
            else -> refusal(env, provider, now)
        }
        if (read.whole) PlaylistHistory.record(env, provider, playlist.id, playlist.name, now, own = true)
        val off = if (now.isEmpty()) emptyMap() else By.entries.filter { it != By.SHUFFLE && now.none { t -> PlaylistOps.has(t, it) } }
            .associateWith { env.text("order_off_" + if (it == By.TITLE || it == By.ARTIST) "names" else it.name.lowercase(), provider.label(env)) }
        val orders = if (problem == null) RunCopies.lists(env, provider.id, playlist.id).filter { (c, _) -> c.ofOrder } else emptyList()
        // The last copy that going back to would still move something.
        val undo = orders.lastOrNull { (_, songs) -> back(songs, now).map { it.id } != now.map { it.id } }?.let { (c, songs) -> Undo(c.at, c.run, songs) }
        val seed = orders.lastOrNull()?.first?.takeIf { it.seed != 0L && it.unfinished(now) }?.seed
        return Look(provider, playlist, now, problem, off, syncs(env, provider.id, playlist.id), undo, seed)
    }

    /** The syncs that are on and have to do with the order of [playlistId]. */
    fun syncs(env: Env, provider: String, playlistId: String): List<Concern> {
        val d = env.store.data
        val key = TargetLocks.key(PlaylistRef(provider, playlistId)) ?: return emptyList()
        fun here(r: PlaylistRef) = r.playlistId != null && TargetLocks.key(r) == key
        val seen = HashSet<String>()
        return d.syncs.filter { it.enabled && !it.starsOnly && (here(it.target) || here(it.source)) }.mapNotNull { j ->
            if (j.id in seen) return@mapNotNull null
            val group = SharedGroups.sharedSide(j)
            val jobs = AfterPutBack.whole(d, j).filter { it.enabled }
            jobs.mapTo(seen) { it.id }
            fun keeps(k: com.xlollx.songport.model.SyncJob) = group == null && k.keepOrder && !k.archive
            val effect = when {
                jobs.any { here(it.target) && keeps(it) } -> Effect.BACK
                jobs.any { here(it.source) && keeps(it) && Providers.byId(it.target.provider)?.let(Features::reorderOn) == true } -> Effect.CARRIED
                jobs.any { here(it.target) && !com.xlollx.songport.shared.Nway.onlyRead(env, it) } -> Effect.ADDS
                else -> return@mapNotNull null
            }
            val name = if (group != null) d.groups.firstOrNull { it.id == group }?.name?.ifBlank { null } ?: j.name else (jobs.firstOrNull { !it.twin } ?: j).name
            Concern(AfterPutBack.Sync(name, jobs, if (effect == Effect.CARRIED) AfterPutBack.Effect.CARRIED else AfterPutBack.Effect.AGAIN), effect)
        }.sortedBy { it.effect }
    }

    // ------------------------------------------------------------------ the orders

    /** By a number drawn for each song: the same [seed] gives the same order again, also when a run that stopped is started once more. */
    internal fun shuffled(tracks: List<Track>, seed: Long): List<Track> {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return tracks.zip(Reorder.numbered(tracks.map { it.id })).sortedBy { (_, key) -> md.digest("$seed\n$key".toByteArray()).joinToString("") { "%02x".format(it) } }.map { it.first }
    }

    /** [now] in the order of [then]: a song each, copies too; the songs that were not there yet stay in their order at the end. */
    internal fun back(then: List<Track>, now: List<Track>): List<Track> {
        val byId = now.groupByTo(HashMap()) { it.id }
        val first = then.mapNotNull { byId[it.id]?.removeFirstOrNull() }
        val taken = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Track, Boolean>()).apply { addAll(first) }
        return first + now.filter { it !in taken }
    }

    // ------------------------------------------------------------------ on the service

    /**
     * Puts the playlist in [plan]'s order. It is read again first: one that is no longer as [plan] saw it is left as
     * it is, and the person looks again. [pause]: the scheduled syncs that would undo the order or take it elsewhere
     * are turned off first, and on again when nothing was moved. One that stopped is gone on with by calling this
     * once more: the copy stays the one of the order before the first try.
     */
    suspend fun run(env: Env, plan: Plan, pause: Boolean = false, onProgress: (Progress) -> Unit = {}): Result {
        plan.problem?.let { throw ProviderException(it) }
        val look = plan.look
        if (plan.moves == 0) return Result(look.playlist.name, look.now.size, done = true, moved = false)
        return paused(env, look, pause) { sent ->
            write(env, look, onProgress, sent, seed = plan.seed) { now ->
                if (now.map { it.id } != look.now.map { it.id }) throw ProviderException(env.text("order_changed"))
                back(plan.wanted, now)
            }
        }
    }

    /** Back to the order the playlist had before [run], from its copy: only moves again. The songs that came since stay at the end. */
    suspend fun undo(env: Env, look: Look, pause: Boolean = false, onProgress: (Progress) -> Unit = {}): Result {
        look.problem?.let { throw ProviderException(it) }
        val undo = look.undo ?: throw ProviderException(env.text("order_undo_none"))
        return paused(env, look, pause) { sent -> write(env, look, onProgress, sent, undo) { now -> back(undo.songs, now) } }.also {
            // Used up, and what was made after it with it: the one before it, if there is one, is next.
            if (it.done) RunCopies.drop(env, look.provider.id, look.playlist.id, undo.run)
        }
    }

    /** The syncs are on again only where no song can have moved: [block] sets what it is given once the service is asked to. */
    private suspend fun paused(env: Env, look: Look, pause: Boolean, block: suspend (AtomicBoolean) -> Result): Result = AfterPutBack.during {
        val syncs = if (pause) look.syncs.filter { it.toPause }.map { it.sync } else emptyList()
        val off = AfterPutBack.pause(env, syncs, look.playlist.name)
        val sent = AtomicBoolean()
        val r = try { block(sent) } catch (e: Throwable) { if (!sent.get()) AfterPutBack.resume(env, off); throw e }
        if (r.moved) r.copy(paused = syncs.map { it.name }.distinct()) else r.also { AfterPutBack.resume(env, off) }
    }

    /** [undo]: the copy gone back to; null: an order, before which a copy is made. */
    private suspend fun write(env: Env, look: Look, onProgress: (Progress) -> Unit, sent: AtomicBoolean, undo: Undo? = null, seed: Long = 0, order: (List<Track>) -> List<Track>): Result {
        val p = look.provider
        val id = look.playlist.id
        val name = look.playlist.name
        // One writer at a time, here and on the devices that agree through the server.
        return LibraryTools.writing(env, p, id, onProgress) {
            onProgress(Progress(Progress.Step.FETCH_TARGET))
            val read = WholeListing.read(env, p, id, look.now.size, certain = true)
            if (!read.whole) throw ProviderException(env.text("error_list_not_whole", p.label(env)))
            // An order sent in one call names every song: from a listing that is known to have them all.
            val now = if (p.reorderWritesWhole && p.orderDropsUnlisted(read.tracks)) WholeList.read(env, p, id, read.tracks.mapTo(HashSet()) { it.id }) else read.tracks
            val was = now.map { it.id }
            val wanted = order(now)
            val ids = wanted.map { it.id }
            if (ids == was) return@writing Result(name, now.size, done = true, moved = false)
            (refusal(env, p, now) ?: tooMany(env, p, Reorder.moves(was, ids).size))?.let { throw ProviderException(it) }
            // The order it has is on the disk before a song moves; without room for it, nothing is moved.
            val (kept, new) = if (undo == null) RunCopies.beforeOrder(env, p, id, name, now, wanted, seed) else undo.run to false
            // The one call that carries the whole order: only on the very list it was worked out from.
            if (p.reorderWritesWhole) {
                val again = try { withContext(MusicProvider.FreshRead) { p.tracks(env, id) }.map { it.id } } catch (e: Exception) { if (new) RunCopies.drop(env, p.id, id, kept); throw e }
                if (again != was) { if (new) RunCopies.drop(env, p.id, id, kept); throw ProviderException(env.text("order_changed")) }
            }
            onProgress(Progress(Progress.Step.ORDERING))
            sent.set(true)
            val why = try {
                withContext(MusicProvider.OrderedAdds) { p.reorderTracks(env, id, now, wanted) }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                env.log("history", "$name: not all put in order: ${e.message?.take(160) ?: e.javaClass.simpleName}")
                e.message ?: e.javaClass.simpleName
            }
            compare(env, look, was, ids, why).also { r ->
                when {
                    r.done -> if (undo == null) RunCopies.going(env, p.id, id, kept, null)
                    // Refused before a song moved: there is nothing more to undo than there was.
                    !r.moved -> if (new) RunCopies.drop(env, p.id, id, kept)
                    // An undo that stopped is an order that stopped: what comes next goes back to the same copy.
                    undo != null -> RunCopies.going(env, p.id, id, kept, wanted)
                }
            }
        }
    }

    /** The playlist once more, fresh: is it as asked, are all the songs there? A service may show the old order for some seconds. */
    private suspend fun compare(env: Env, look: Look, was: List<String>, wanted: List<String>, why: String?): Result {
        val name = look.playlist.name
        var there: List<Track>? = null
        for (n in 0..2) {
            if (n > 0) delay(shrinkRereadMs)
            there = try {
                withContext(MusicProvider.FreshRead) { look.provider.tracks(env, look.playlist.id) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { there }
            if (there?.map { it.id } == wanted) break
            // It stopped: the order is the one it stopped in, as soon as every song is listed.
            if (why != null && there != null && there.size == was.size && there.map { it.id } != was) break
        }
        val ids = there?.map { it.id } ?: return Result(name, was.size, done = false, moved = true, why = why ?: env.text("order_unread", look.provider.label(env)))
        val came = Reorder.numbered(ids).toHashSet().apply { removeAll(Reorder.numbered(was).toHashSet()) }.size
        val went = Reorder.numbered(was).toHashSet().apply { removeAll(Reorder.numbered(ids).toHashSet()) }.size
        if (came + went == 0) PlaylistHistory.record(env, look.provider, look.playlist.id, name, there, own = true)
        val done = ids == wanted
        env.log("history", "$name: put in order: ${if (done) "done" else "not as asked"}, ${ids.size} songs, $came came, $went went")
        // It said yes, and three readings show the order of before: late, for all we know. Not a refusal.
        val late = why == null && ids == was
        return Result(name, ids.size, done, moved = late || ids != was, why = why.takeUnless { done }, came = came, went = went, late = if (late) look.provider.label(env) else null)
    }
}
