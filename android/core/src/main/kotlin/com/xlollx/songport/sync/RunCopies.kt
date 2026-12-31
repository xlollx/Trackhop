package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncPlan
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import kotlinx.serialization.Serializable
import java.io.File

/**
 * The playlist a sync writes to, copied before every run that changes it, small ones too: "Put it back
 * as it was before this sync" on the run's row ([RunMoment]) goes back to exactly this. Taken from what the
 * run has read to make its plan: the service is not asked again. A target that was not read whole has no
 * copy, only how much of it was missing, so that the row can say so.
 *
 * One file per playlist: its songs once, and for each of its last runs only what differs from the next
 * ([PlaylistHistory.encode]). Kept: the last [keep] runs of each playlist, all together never more than
 * [MAX_BYTES], past which the playlists synced longest ago lose theirs first. Written beside the sync by
 * the history's own thread: no sync waits for it, and a copy that cannot be written is a line in the log.
 * It follows the setting of the copies before big syncs ([DestinationCopies.keep]): 0 = none.
 *
 * The copies made before the person puts a playlist in order ([beforeOrder]) are in the same files, with limits of
 * their own ([ORDERS], [ORDER_BYTES]): no sync, no lack of room for the syncs' copies and no setting takes them away.
 */
object RunCopies {
    /** All the files together: 200 playlists with 50,000 songs in all, five runs each, take 3 to 4 MB. */
    const val MAX_BYTES = 20L * 1024 * 1024
    /** Orders of one playlist that can be taken back one after the other. */
    const val ORDERS = 3
    /** The room of the orders' copies, once the syncs' have none left. */
    const val ORDER_BYTES = 5L * 1024 * 1024
    /** A limit of its own for a test. */
    @Volatile internal var maxBytes: Long? = null
    private const val DIR = "run-copies"

    /** The playlist as the run [run] (its report's id) read it at [at]. */
    @Serializable
    data class Copy(
        val run: String, val at: Long, val count: Int,
        /** Songs the service counts there and did not list: more than a few, and there is no copy ([whole]). */
        val unread: Int = 0,
        val whole: Boolean = true,
        /** The service gave no count, and the listing may have ended before the playlist did ([endedEarly]). */
        val unsure: Boolean = false,
        /** For the liked songs and the like: the account they were read from. */
        val account: String = "",
        /** Of an order that has not been seen on the service since ([unfinished]): the order asked for ([mark]); "" once it was. */
        val wanted: String = "",
        /** The shuffle's number, to go on with that very one. */
        val seed: Long = 0,
    ) {
        /** Not a sync's: made before the playlist was put in order ([PlaylistOrder]). */
        val ofOrder: Boolean get() = run.startsWith(ORDER)

        /** The order it was made for stopped, and is not there now either: what goes on from here goes back to this same copy. */
        fun unfinished(now: List<Track>): Boolean = wanted.isNotEmpty() && wanted != mark(now)
    }

    /** One order of songs, in a few letters. */
    internal fun mark(songs: List<Track>): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(songs.joinToString("\n") { it.id }.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private const val ORDER = "order-"

    /** What a row asks for, kept beside the songs so that nothing has to read them. */
    @Serializable
    data class Head(val provider: String, val playlistId: String, val name: String = "", val service: String = "", val copies: List<Copy> = emptyList())

    private val json get() = PlaylistHistory.json
    fun dir(env: Env): File = File(env.dataDir, DIR)
    private fun headFile(env: Env, key: String) = File(dir(env), "$key.json")
    private fun bodyFile(env: Env, key: String) = File(dir(env), "$key.json.gz")

    /** How many runs of each playlist are kept. */
    fun keep(env: Env): Int = DestinationCopies.keep(env)

    /**
     * Before [plan] is written: [reportId]'s run is about to change its target. Only handed over here. Nothing
     * for a run with nothing to do, for a playlist the run has just made, and for a target that is no
     * service's playlist (File playlists, a multi sync's own list). [started]: when the run began. [again]: the
     * target as the run read it a second time, right before writing: then the copy is that.
     */
    fun before(env: Env, job: SyncJob, dst: MusicProvider, plan: SyncPlan, reportId: String, started: Long = System.currentTimeMillis(), again: List<Track>? = null) {
        fun failed(e: Exception) = env.log("history", "${job.name}: no copy before this sync: ${e.message?.take(120) ?: e.javaClass.simpleName}")
        try {
            val id = plan.targetPlaylistId
            val changes = plan.toAdd.isNotEmpty() || plan.toRemove.isNotEmpty() || plan.duplicates.isNotEmpty() || plan.unlistedToRepair > 0 || plan.rebuild || (job.keepOrder && !job.archive)
            if (!changes || plan.targetCreated || id.isEmpty() || keep(env) == 0 || !PlaylistHistory.followed(dst, id)) return
            val songs = again ?: plan.targetTracks
            if (again == null && songs.size != plan.targetCount) return
            val hides = if (again == null) plan.targetHides else if (plan.targetUncounted) 0 else plan.targetCount + plan.targetHides - songs.size
            val unread = maxOf(hides - dst.unlisted(id), dst.leftOut(id), 0)
            val whole = dst.leftOut(id) == 0 && !answeredShort(songs.size + unread, songs.size)
            val account = if (MusicProvider.isLibrary(id)) runCatching { dst.accountName(env) }.getOrNull().orEmpty() else ""
            // Entries without an id can neither go back nor come out: in no count and in no list ([TimeMachine.plan]).
            val named = songs.filter(PlaylistHistory::listed)
            val copy = Copy(reportId, plan.targetReadAt.takeIf { it > 0 && again == null } ?: System.currentTimeMillis(), named.size, unread, whole, account = account)
            // Asked for a second time, nobody counted it: held against the first reading.
            val uncounted = plan.targetUncounted || again != null
            val first = plan.targetTracks.takeIf { again != null }
            val head = Head(dst.id, id, job.target.playlistName.ifBlank { id }, dst.label(env))
            PlaylistHistory.later(::failed) { synchronized(PlaylistHistory.lock(env)) { write(env, head, copy, named, uncounted, first, started) } }
        } catch (e: Exception) {
            failed(e)
        }
    }

    /**
     * Before the playlist is put in order ([PlaylistOrder]): written before it answers, and an error when it cannot be,
     * since Undo goes by it. One is kept also with the copies before syncs turned off: the person asked for this change
     * themselves. The files of the person's own in it stay named: they have a place too. None is made while the last
     * order is [Copy.unfinished] with the same songs: Undo is to give back the order from before the first try.
     * [wanted]: the order about to be made, [seed] its shuffle's. Answers the copy's run, and whether it is a new one.
     */
    internal fun beforeOrder(env: Env, p: MusicProvider, playlistId: String, name: String, tracks: List<Track>, wanted: List<Track>, seed: Long = 0, now: Long = System.currentTimeMillis()): Pair<String, Boolean> {
        val named = tracks.filter { it.id.isNotBlank() }
        fun ids(l: List<Track>) = l.map { it.id }.sorted()
        lists(env, p.id, playlistId).lastOrNull { (c, _) -> c.ofOrder }?.takeIf { (c, songs) -> c.unfinished(tracks) && ids(songs) == ids(named) }?.let { (c, _) ->
            going(env, p.id, playlistId, c.run, wanted, seed)
            return c.run to false
        }
        PlaylistHistory.settle()
        val copy = Copy(ORDER + java.util.UUID.randomUUID(), now, named.size, wanted = mark(wanted), seed = seed)
        synchronized(PlaylistHistory.lock(env)) { write(env, Head(p.id, playlistId, name.ifBlank { playlistId }, p.label(env)), copy, named) }
        return copy.run to true
    }

    /** What the copy [run] was made for is [wanted] now; null: it is there, the next order has a copy of its own. */
    internal fun going(env: Env, provider: String, playlistId: String, run: String, wanted: List<Track>?, seed: Long = 0) =
        change(env, provider, playlistId) { l -> l.map { if (it.run == run) it.copy(wanted = wanted?.let(::mark).orEmpty(), seed = seed) else it } }

    /** The copy of [run], an order's, is of no more use, nor are the orders' made after it; the others stay. */
    internal fun drop(env: Env, provider: String, playlistId: String, run: String) = change(env, provider, playlistId) { l ->
        val from = l.indexOfFirst { it.run == run }
        if (from < 0) l else l.filterIndexed { i, c -> i < from || !c.ofOrder }
    }

    private fun change(env: Env, provider: String, playlistId: String, what: (List<Copy>) -> List<Copy>) {
        PlaylistHistory.settle()
        synchronized(PlaylistHistory.lock(env)) {
            val key = PlaylistHistory.key(provider, playlistId)
            val head = read(headFile(env, key)) ?: return
            val left = what(head.copies)
            if (left == head.copies) return
            if (left.isEmpty()) { bodyFile(env, key).delete(); headFile(env, key).delete(); return }
            // Its songs go with the next copy written: they are only read by the lines that name them.
            AtomicFiles.write(headFile(env, key), json.encodeToString(Head.serializer(), head.copy(copies = left)))
        }
    }

    /**
     * Whether [songs], from a service that does not say how many there are, may be only the first part of the
     * playlist: they end where a page ends, or lack the end of what it held before ([known], null: never read).
     */
    internal fun endedEarly(songs: List<Track>, known: List<Track>?): Boolean {
        if (songs.isEmpty()) return !known.isNullOrEmpty()
        if (songs.size % 20 == 0 || songs.size % 25 == 0) return true
        val last = known.orEmpty().takeLast(5).ifEmpty { return false }
        val ids = songs.mapTo(HashSet()) { it.id }
        return last.none { it.id in ids }
    }

    /** [uncounted], [first] and [started]: for [endedEarly], where a run read the playlist. Answers the copy as it was written. */
    private fun write(env: Env, head: Head, copy: Copy, tracks: List<Track>, uncounted: Boolean = false, first: List<Track>? = null, started: Long = 0, keep: Int = keep(env)): Copy {
        // Turned off since it was handed over: [clearSyncs] has been here already.
        if (keep == 0 && !copy.ofOrder) return copy
        val key = PlaylistHistory.key(head.provider, head.playlistId)
        val old = read(headFile(env, key))?.copies.orEmpty()
        val lists = old.filter { it.whole }.associate { it.at to it }
        val kept = PlaylistHistory.readBody(bodyFile(env, key))?.let { runCatching { PlaylistHistory.decode(it) }.getOrNull() }.orEmpty().filter { it.first in lists }
        // Two runs in one instant, or a clock set back: the order is that of the runs.
        val now = copy.copy(
            at = maxOf(copy.at, (old.maxOfOrNull { it.at } ?: 0) + 1),
            // Not the version this run itself has just noted, which is this very reading.
            unsure = uncounted && copy.whole && endedEarly(tracks, first ?: listOfNotNull(
                kept.lastOrNull(), PlaylistHistory.versionsNow(env, key).lastOrNull { it.first < started },
            ).maxByOrNull { it.first }?.second),
        )
        val songs = tracks.map(PlaylistHistory::kept)
        val there = kept.mapTo(HashSet()) { it.first }
        val copies = limited(old.filter { !it.whole || it.at in there } + now, keep)
        val ats = copies.mapTo(HashSet()) { it.at }
        save(env, key, head.copy(copies = copies), (if (now.whole) kept + (now.at to songs) else kept).filter { it.first in ats })
        shrink(env, key)
        return now
    }

    /** The last [keep] of the syncs and, not counted among them, the last [ORDERS] of the orders. */
    private fun limited(copies: List<Copy>, keep: Int): List<Copy> {
        val (orders, syncs) = copies.partition { it.ofOrder }
        val stay = (orders.takeLast(ORDERS) + syncs.takeLast(keep)).mapTo(HashSet()) { it.run to it.at }
        return copies.filter { (it.run to it.at) in stay }
    }

    private fun save(env: Env, key: String, head: Head, body: List<Pair<Long, List<Track>>>) {
        if (head.copies.isEmpty()) { bodyFile(env, key).delete(); headFile(env, key).delete(); return }
        // The songs first, then the line that names them.
        if (body.isEmpty()) bodyFile(env, key).delete()
        else AtomicFiles.write(bodyFile(env, key), PlaylistHistory.gzip(json.encodeToString(PlaylistHistory.Body.serializer(), PlaylistHistory.encode(body))))
        AtomicFiles.write(headFile(env, key), json.encodeToString(Head.serializer(), head))
    }

    /** The syncs' copies of the playlist [key] go, the orders' stay. Answers the bytes left. */
    private fun ordersOnly(env: Env, key: String): Long {
        val f = bodyFile(env, key)
        val head = read(headFile(env, key))
        val orders = head?.copies.orEmpty().filter { it.ofOrder }
        if (head != null && orders.size < head.copies.size || orders.isEmpty()) {
            val ats = orders.mapTo(HashSet()) { it.at }
            val songs = if (ats.isEmpty()) emptyList() else PlaylistHistory.readBody(f)?.let { runCatching { PlaylistHistory.decode(it) }.getOrNull() }.orEmpty().filter { it.first in ats }
            val written = f.lastModified()
            save(env, key, (head ?: Head("", "")).copy(copies = orders), songs)
            f.setLastModified(written)
        }
        return f.length()
    }

    /**
     * Past the room there is, the playlists whose last copy is the oldest lose theirs; [last], just written, stays. The
     * orders' copies are not among them: they go only past [ORDER_BYTES] of their own.
     */
    private fun shrink(env: Env, last: String) {
        val room = maxBytes ?: MAX_BYTES
        val files = dir(env).listFiles { f -> f.name.endsWith(".json.gz") && !f.name.startsWith(".") }.orEmpty().associateBy { it.name.removeSuffix(".json.gz") }
        var used = files.values.sumOf { it.length() }
        if (used <= room) return
        val orders = ArrayList<Pair<String, Long>>()
        for ((key, f) in files.entries.sortedBy { it.value.lastModified() }) {
            if (used <= room) break
            if (key == last) continue
            used -= f.length()
            ordersOnly(env, key).let { if (it > 0) orders += key to it }
        }
        while (orders.sumOf { it.second } > ORDER_BYTES) orders.removeAt(0).let { (key, _) -> bodyFile(env, key).delete(); headFile(env, key).delete() }
        env.log("history", "copies before syncs: no more room, the oldest are gone")
    }

    private fun read(f: File): Head? = f.takeIf { it.isFile }?.let { runCatching { json.decodeFromString(Head.serializer(), it.readText()) }.getOrNull() }

    fun head(env: Env, provider: String, playlistId: String): Head? {
        PlaylistHistory.settle()
        return read(headFile(env, PlaylistHistory.key(provider, playlistId)))
    }

    /** The copies of [playlistId], the oldest first, without their songs. */
    fun of(env: Env, provider: String, playlistId: String): List<Copy> = head(env, provider, playlistId)?.copies.orEmpty()

    /** The copies read whole, with their songs, the oldest first. */
    fun lists(env: Env, provider: String, playlistId: String): List<Pair<Copy, List<Track>>> {
        val copies = of(env, provider, playlistId).filter { it.whole }.associateBy { it.at }
        if (copies.isEmpty()) return emptyList()
        val body = PlaylistHistory.readBody(bodyFile(env, PlaylistHistory.key(provider, playlistId))) ?: return emptyList()
        return runCatching { PlaylistHistory.decode(body) }.getOrNull().orEmpty().mapNotNull { (at, songs) -> copies[at]?.let { it to songs } }
    }

    fun delete(env: Env, provider: String, playlistId: String): Boolean = synchronized(PlaylistHistory.lock(env)) {
        val key = PlaylistHistory.key(provider, playlistId)
        val had = bodyFile(env, key).delete()
        headFile(env, key).delete() || had
    }

    /** The copies turned off: those before syncs go, the orders' can still be taken back. */
    fun clearSyncs(env: Env) {
        PlaylistHistory.settle()
        synchronized(PlaylistHistory.lock(env)) {
            dir(env).listFiles { f -> f.name.endsWith(".json") && !f.name.startsWith(".") }.orEmpty().forEach { ordersOnly(env, it.name.removeSuffix(".json")) }
        }
    }

    /** All of them gone. */
    fun clear(env: Env) {
        PlaylistHistory.settle()
        synchronized(PlaylistHistory.lock(env)) { dir(env).deleteRecursively() }
    }

    fun bytes(env: Env): Long { PlaylistHistory.settle(); return dir(env).listFiles().orEmpty().sumOf { it.length() } }
}
