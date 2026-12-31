package com.xlollx.songport.sync

import com.xlollx.songport.model.PlaylistCut
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.shared.SharedProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The playlist time machine: how a playlist was at earlier dates, what came and went between two of
 * them, and the way back: whole, or only the songs that left. Everything is read from what is already
 * on the device: the versions noted as the syncs read ([PlaylistHistory]), the copies made before each
 * sync ([RunCopies]) and before big ones ([DestinationCopies]) and the dated backups ([LocalFilesProvider.writeBackup]). The service is
 * asked for the playlist as it is now when a way back is shown, and again right before anything is
 * written ([WholeListing]): a playlist not read whole is not touched.
 */
object TimeMachine {
    /** Where a version comes from: seen by a sync, a copy before a big sync, a backup in Files, the copy made just before a sync changed the playlist. */
    enum class From { SEEN, COPY, BACKUP, RUN }

    /** The playlist at [at]; [came] and [went]: how many songs differ from the version before it. */
    class Moment internal constructor(
        val at: Long, val from: From, val tracks: List<Track>, val came: Int = 0, val went: Int = 0,
        /** For the liked songs and the like: the account they were read from, where it is known. */
        val account: String = "",
        /** Songs the service counted then and did not list. */
        val unread: Int = 0,
        /** No count, and the listing may have ended before the playlist did. */
        val unsure: Boolean = false,
    ) {
        /** What was not read then would look like songs that came since: nothing may be taken out by this version. */
        val holes: Boolean get() = unread > 0 || unsure

        val id: String get() = from.name.first().lowercase() + at
        val count: Int get() = tracks.size
    }

    /** Every version of one playlist that is known, the newest first. One the same as the version before it is left out. */
    fun moments(env: Env, provider: MusicProvider, playlistId: String, name: String): List<Moment> {
        val all = ArrayList<Moment>()
        val whose = PlaylistHistory.head(env, provider.id, playlistId)?.versions.orEmpty().associateBy { it.at }
        PlaylistHistory.versions(env, provider.id, playlistId).mapTo(all) { (at, songs) -> Moment(at, From.SEEN, songs, account = whose[at]?.account.orEmpty(), unread = whose[at]?.unread ?: 0) }
        DestinationCopies.list(env).filter { it.provider == provider.id }.forEach { s ->
            DestinationCopies.load(env, s.id)?.parts?.firstOrNull { it.id == playlistId }?.let { all += Moment(s.takenAt, From.COPY, it.tracks.filterNot { t -> PlaylistHistory.ownFile(t.id) }) }
        }
        RunCopies.lists(env, provider.id, playlistId).forEach { (c, songs) -> all += of(c, songs) }
        backups(env, provider, name).forEach { (at, songs) -> all += Moment(at, From.BACKUP, songs) }
        val out = ArrayList<Moment>()
        val names = SongSet.Names()
        for (m in all.sortedBy { it.at }) {
            val before = out.lastOrNull()
            if (before == null) { out += m; continue }
            val d = SongSet.difference(before.tracks, m.tracks, names)
            // The same songs: worth a line only as another order of the service's own list, or as the first time all of them were read.
            if (d.none && (m.holes || !before.holes) && m.count == before.count && (m.from != From.SEEN || before.tracks.map { it.id } == m.tracks.map { it.id } || before.from != From.SEEN)) {
                // One reading known by two of them: what it lacked is known of both.
                if (m.from == From.RUN && m.holes && !before.holes) out[out.lastIndex] = Moment(before.at, before.from, before.tracks, before.came, before.went, before.account, m.unread, m.unsure)
                continue
            }
            out += Moment(m.at, m.from, m.tracks, d.came.size, d.went.size, m.account, m.unread, m.unsure)
        }
        return out.asReversed()
    }

    private fun of(c: RunCopies.Copy, songs: List<Track>) = Moment(c.at, From.RUN, songs, account = c.account, unread = c.unread, unsure = c.unsure)

    private fun backups(env: Env, provider: MusicProvider, name: String): List<Pair<Long, List<Track>>> {
        if (name.isBlank()) return emptyList()
        return LocalFilesProvider.versionsOf(env, LibraryTools.backupService(provider), name)
    }

    fun moment(env: Env, provider: MusicProvider, playlistId: String, name: String, id: String): Moment? =
        moments(env, provider, playlistId, name).firstOrNull { it.id == id }
            // The copy a run made: not among them where it is the same as the version before it.
            ?: RunCopies.lists(env, provider.id, playlistId).firstOrNull { (c, _) -> "r${c.at}" == id }?.let { (c, songs) -> of(c, songs) }

    // ------------------------------------------------------------------ the way back

    enum class How {
        /** The songs that left are added again; nothing is removed. */
        MISSING,
        /** A new private playlist as it was then; the playlist itself is not touched. */
        COPY,
        /** The playlist itself as it was: songs added, songs that came since taken out, the old order where the service has one. */
        EXACT,
    }

    /**
     * What going back to [moment] means now, before anything is written. [missing]: its songs the
     * playlist lacks; [extra]: the playlist's songs it did not have. [ways]: what this service allows and
     * makes sense. [undoneBy]: the syncs that would take the songs away again at their next run (a mirror
     * writing here); [others]: the other syncs of this playlist, which may bring back what is taken out, or
     * take the change to more playlists. [gone]: the playlist is no longer on the service. [problem]: why
     * the playlist itself cannot be touched now, in words (it was not read whole): then [missing] and
     * [extra] say nothing. [kept]: how it is now is among the versions, so the way back can be undone.
     * [holes]: why nothing can be taken out, in words, for a version that was not read whole; null: it was.
     */
    class Plan internal constructor(
        val playlistId: String, val name: String, val moment: Moment, val now: List<Track>,
        val missing: List<Track>, val extra: List<Track>, val ways: Set<How>, val undoneBy: List<String>, val others: List<String>,
        val gone: Boolean, val problem: String?, val kept: Boolean, val holes: String? = null,
    ) {
        /**
         * Says which songs [How.EXACT] would take out, for a page that makes its plan again at the tap: when
         * it no longer matches what the page showed, the person is asked again.
         */
        val shown: String get() = java.security.MessageDigest.getInstance("SHA-256").digest(extra.map { it.id }.sorted().joinToString("\n").toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    /** [failed]: the songs that could not be put back (or taken out), named. [paused]: the syncs turned off first, by name. */
    data class Result(val playlistId: String, val name: String, val added: Int, val removed: Int, val failed: List<String>, val paused: List<String> = emptyList())

    suspend fun plan(env: Env, provider: MusicProvider, playlistId: String, name: String, moment: Moment): Plan = plan(env, provider, playlistId, name, moment, writing = false)

    /**
     * [writing]: the playlist is written next, so a service that gives no count is asked until two answers agree.
     * [empty]: no songs, twice, is believed even where nobody can tell.
     */
    private suspend fun plan(env: Env, provider: MusicProvider, playlistId: String, name: String, moment: Moment, writing: Boolean, empty: Boolean = false): Plan {
        val library = MusicProvider.isLibrary(playlistId)
        // The same songs are left out of both sides: the user's own files, and entries without an id (all of them in a backup in Files, which has names only).
        fun side(l: List<Track>) = if (moment.from == From.BACKUP) l.filterNot { PlaylistHistory.ownFile(it.id) } else l.filter(PlaylistHistory::listed)
        val then = side(moment.tracks)
        val at = if (then.size == moment.tracks.size) moment else Moment(moment.at, moment.from, then, moment.came, moment.went, moment.account, moment.unread, moment.unsure)
        val read = WholeListing.read(env, provider, playlistId, PlaylistHistory.head(env, provider.id, playlistId)?.newest?.count ?: then.size, certain = writing)
        val now = side(read.tracks)
        val account = if (library) runCatching { provider.accountName(env) }.getOrNull().orEmpty() else ""
        // Empty for a day already as the syncs read it: then it is so.
        val whole = read.whole || (read.unsure && (empty || PlaylistHistory.head(env, provider.id, playlistId)?.newest?.count == 0))
        val problem = when {
            read.gone || whole && (moment.account.isEmpty() || account.isEmpty() || moment.account == account) -> null
            whole -> env.text("time_machine_account", moment.account)
            read.unsure -> env.text("time_machine_unsure", provider.label(env))
            else -> env.text("time_machine_short", provider.label(env), read.tracks.size, read.shortOf)
        }
        // Known from here on: what goes back can come forward again.
        if (whole) PlaylistHistory.record(env, provider, playlistId, name, now, own = read.entry?.ownedByMe, unread = read.off)
        val d = if (problem == null) SongSet.difference(then, now) else SongSet.Difference(emptyList(), emptyList())
        val extra = d.came.filter { it.id.isNotBlank() }
        // One of somebody else's that the user follows is not the user's to change.
        val writable = problem == null && !read.gone && provider.canWrite &&
            (if (library) provider.supportsLibrary(playlistId, asTarget = true) else read.entry?.ownedByMe == true)
        val songs = then.all { it.kind.isEmpty() }
        val moved = now.map { it.id } != then.map { it.id }
        val ways = buildSet {
            if (writable && d.went.isNotEmpty()) add(How.MISSING)
            if (then.isNotEmpty() && songs && provider.canWrite && provider.canCreatePlaylists) add(How.COPY)
            // An empty version has nothing to give back: never a way to empty a playlist.
            if (then.isNotEmpty() && !at.holes && writable && provider.canRemoveTracks && (!d.none || (moved && !library && reorders(provider)))) add(How.EXACT)
        }
        val (undoes, others) = writers(env, provider, playlistId)
        return Plan(
            playlistId, name, at, now, d.went, extra, ways, undoes, others, read.gone, problem,
            PlaylistHistory.days(env) > 0 && PlaylistHistory.followed(provider, playlistId),
            if (at.unread > 0) env.plural("undo_copy_holes", at.unread, at.unread) else if (at.unsure) env.text("undo_copy_unsure", provider.label(env)) else null,
        )
    }

    /** By name: the syncs that would take songs put back into [playlistId] away again, and the others that write it or read it for more playlists. */
    internal fun writers(env: Env, provider: MusicProvider, playlistId: String): Pair<List<String>, List<String>> {
        val key = TargetLocks.key(PlaylistRef(provider.id, playlistId))
        fun here(r: PlaylistRef) = TargetLocks.key(r) == key
        val syncs = env.store.data.syncs.filter { it.enabled }
        val undoes = syncs.filter { here(it.target) && it.mirrorRemovals && !it.archive && !it.twoWayRemovals && it.source.provider != SharedProvider.ID }
        val others = (syncs - undoes.toSet()).filter { here(it.target) || (here(it.source) && !it.archive && (it.mirrorRemovals || it.twoWayRemovals || it.linkedJobId != null || it.target.provider == SharedProvider.ID)) }
        return undoes.map { it.name }.distinct() to others.map { it.name }.distinct()
    }

    /** Not where every move takes a part of the day's quota (YouTube): a long playlist would take all of it. */
    private fun reorders(p: MusicProvider) = com.xlollx.songport.Features.reorderOn(p) && !p.movesCostQuota

    /**
     * Goes back to [plan]'s moment. The playlist is read again and the plan made again before it is written:
     * since the page was opened a sync may have put the songs back. Of the songs that came since, only those
     * [plan] showed are taken out. [pause]: the syncs with a schedule that would undo it or take it elsewhere
     * ([AfterPutBack]) are turned off first, and on again if it cannot be done; a new copy concerns none of them.
     * That they are off, and why, is on the disk before a song moves: this process may be ended half way.
     */
    suspend fun restore(env: Env, provider: MusicProvider, plan: Plan, how: How, pause: Boolean, onProgress: (Progress) -> Unit = {}): Result {
        val syncs = if (pause) toPause(env, provider, plan, how) else emptyList()
        return AfterPutBack.during {
            val off = AfterPutBack.pause(env, syncs, plan.name)
            try {
                if (off.isNotEmpty()) withContext(kotlinx.coroutines.Dispatchers.IO) { env.store.flush() }
                restore(env, provider, plan, how, onProgress).copy(paused = syncs.map { it.name }.distinct())
            } catch (e: Throwable) {
                AfterPutBack.resume(env, off)
                throw e
            }
        }
    }

    /** The syncs [restore] turns off when asked to: those with a schedule that would undo [how], or take it elsewhere. */
    fun toPause(env: Env, provider: MusicProvider, plan: Plan, how: How): List<AfterPutBack.Sync> =
        if (how == How.COPY || how !in plan.ways) emptyList() else AfterPutBack.syncs(env, provider.id, plan.playlistId, adds = plan.missing.isNotEmpty()).filter { it.byItself }

    suspend fun restore(env: Env, provider: MusicProvider, plan: Plan, how: How, onProgress: (Progress) -> Unit = {}): Result {
        if (how !in plan.ways) throw ProviderException(env.text("time_machine_cannot"))
        if (how == How.COPY) {
            val (songs, lost) = named(env, provider, plan, plan.moment.tracks)
            val title = DestinationCopies.copyName(plan.name, plan.moment.at)
            val made = withContext(MusicProvider.OrderedAdds) {
                LibraryTools.createWith(env, provider, title, "Restored with " + env.text("app_name"), songs.map { provider.rehydrate(it) }, onProgress)
            }
            if (provider.canSetVisibility) runCatching { provider.setPlaylistVisibility(env, made.playlist.id, public = false) }
            env.log("history", "${plan.name}: made again as it was on ${plan.moment.at}: ${made.added} songs")
            return Result(made.playlist.id, title, made.added, 0, made.failed + lost)
        }
        return alone(env, provider, plan.playlistId) {
            val fresh = plan(env, provider, plan.playlistId, plan.name, plan.moment, writing = true)
            fresh.problem?.let { throw ProviderException(it) }
            if (fresh.gone) throw ProviderException(env.text("time_machine_cannot"))
            // It is back already.
            if (how !in fresh.ways) return@alone Result(plan.playlistId, plan.name, 0, 0, emptyList())
            // What it was is on the disk before a song goes.
            if (how == How.EXACT) PlaylistHistory.settle()
            back(env, provider, fresh, how, plan.extra.mapTo(HashSet()) { it.id }, onProgress)
        }
    }

    /** As a sync does: one writer at a time, here and on the devices that agree through the server. */
    private suspend fun <T> alone(env: Env, provider: MusicProvider, playlistId: String, go: suspend () -> T): T {
        val keys = listOfNotNull(TargetLocks.key(PlaylistRef(provider.id, playlistId)))
        TargetLocks.lockRun(keys)?.let { throw ProviderException(env.text("note_running_elsewhere", it.holder)) }
        try {
            val coordinator = env.targetCoordinator
            return if (coordinator == null) go() else coordinator.holding(keys) { go() }
        } finally {
            TargetLocks.unlockRun(keys)
        }
    }

    /**
     * For [MovedFiles]: the songs of [moment] whose files moved go back into the playlist under the ids the server
     * gives them now ([found], by the old id). Nothing else is added and nothing is removed. They take their old
     * places where the songs that stayed are still in the order they had; otherwise they are the last ones.
     * A playlist no longer on the server is made again, private, with those of its songs that are there.
     */
    internal suspend fun putMoved(
        env: Env, provider: MusicProvider, playlistId: String, name: String, moment: Moment, found: Map<String, Track>, alive: (Track) -> Boolean, onProgress: (Progress) -> Unit,
    ): Result {
        val new = found.values.mapTo(HashSet()) { it.id }
        val then = Moment(moment.at, moment.from, moment.tracks.map { found[it.id] ?: it }, account = moment.account)
        return alone(env, provider, playlistId) {
            // The favourites may have lost every song they had; a song of theirs added twice is there once.
            val p = plan(env, provider, playlistId, name, then, writing = true, empty = MusicProvider.isLibrary(playlistId))
            p.problem?.let { throw ProviderException(it) }
            if (p.gone) {
                val made = withContext(MusicProvider.OrderedAdds) {
                    LibraryTools.createWith(env, provider, name, "", then.tracks.filter { it.id in new || alive(it) }.map { provider.rehydrate(it) }, onProgress)
                }
                if (provider.canSetVisibility) runCatching { provider.setPlaylistVisibility(env, made.playlist.id, public = false) }
                env.log("history", "$name: made again after the files moved: ${made.added} songs")
                return@alone Result(made.playlist.id, name, made.added, 0, made.failed)
            }
            val again = p.missing.filter { it.id in new }.distinctBy { it.id }
            if (again.isEmpty()) return@alone Result(playlistId, name, 0, 0, emptyList())
            if (How.MISSING !in p.ways) throw ProviderException(env.text("time_machine_cannot"))
            // Known before it changes: the way back from here.
            PlaylistHistory.settle()
            val r = back(env, provider, Plan(p.playlistId, p.name, p.moment, p.now, again, emptyList(), p.ways, p.undoneBy, p.others, false, null, p.kept), How.MISSING, emptySet(), onProgress)
            if (MusicProvider.isLibrary(playlistId)) return@alone r
            val place = HashMap<String, Int>().also { m -> then.tracks.forEachIndexed { i, t -> m.putIfAbsent(t.id, i) } }
            // One added since counts as last: put in among the others by hand, the order is the person's own now.
            val stayed = p.now.map { place[it.id] ?: Int.MAX_VALUE }
            if (stayed != stayed.sorted()) return@alone r
            val inside = (p.now + again.filter { s -> r.failed.none { it.startsWith("$s (") } }).mapTo(HashSet()) { it.id }
            val there = withContext(MusicProvider.FreshRead) { provider.tracks(env, playlistId) }
            r.copy(failed = r.failed + listOfNotNull(order(env, provider, p, there, inside, emptySet())))
        }
    }

    private suspend fun back(env: Env, provider: MusicProvider, plan: Plan, how: How, shown: Set<String>, onProgress: (Progress) -> Unit): Result {
        val library = MusicProvider.isLibrary(plan.playlistId)
        val (songs, lost) = named(env, provider, plan, plan.missing)
        // Before a song moves: stopped half way, a two-way sync must not read it as the person's own removal.
        forgetLinks(env, provider.id, plan.playlistId, songs.mapTo(HashSet()) { it.id } + if (how == How.EXACT) shown else emptySet(), if (how == How.EXACT) shown else emptySet())
        // Newest on top in a library section: added from the last, as a sync adds them.
        val (added, refused, sure) = LibraryTools.addInOrder(env, provider, plan.playlistId, (if (library) songs.asReversed() else songs).map { provider.rehydrate(it) }, onProgress, plan.now)
        val failed = ArrayList(refused + lost)
        forgetRemovals(env, provider.id, plan.playlistId, songs.mapTo(HashSet()) { it.id })
        var removed = 0
        // Only once most of what was missing is back: a playlist is never left with less than it had and little of what it was to get.
        val enough = sure && failed.size * 2 <= plan.missing.size
        val extra = plan.extra.mapNotNullTo(HashSet()) { t -> t.id.takeIf { it in shown } }
        if (how == How.EXACT) {
            if (!enough) failed += env.text("time_machine_not_removed", extra.size)
            else {
                suspend fun listing() = withContext(MusicProvider.FreshRead) { provider.tracks(env, plan.playlistId) }
                var there = listing()
                // A listing that lags, or came in part, does not show them all: asked again, and what stays hidden is named.
                for (n in 1..2) if (there.mapTo(HashSet()) { it.id }.containsAll(extra)) break else { delay(shrinkRereadMs); there = listing() }
                val out = there.filter { it.id in extra }
                val gone = HashSet<String>()
                (extra - out.mapTo(HashSet()) { it.id }).let { hidden -> plan.extra.filter { it.id in hidden } }.mapTo(failed) { it.toString() }
                if (out.isNotEmpty()) try {
                    onProgress(Progress(Progress.Step.REMOVING, 0, out.size))
                    val kept = provider.removeTracksReportingKept(env, plan.playlistId, out)
                    removed = out.count { it.id !in kept }
                    out.filter { it.id !in kept }.mapTo(gone) { it.id }
                    out.filter { it.id in kept }.mapTo(failed) { it.toString() }
                    there = listing()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed += e.message ?: e.javaClass.simpleName
                }
                // What it held and what went in, less what was taken out: a listing without one of them is late or in part.
                val inside = plan.now.filter { it.id !in extra } + songs.filter { s -> refused.none { it.startsWith("$s (") } }
                if (!library) order(env, provider, plan, there, inside.mapTo(HashSet()) { it.id }, gone)?.let { failed += it }
            }
        }
        env.log("history", "${plan.name}: back to ${plan.moment.at} (${how.name.lowercase()}): $added added, $removed removed, ${failed.size} not done")
        return Result(plan.playlistId, plan.name, added, removed, failed)
    }

    private const val MAX_REORDER = 1500

    /**
     * The songs in the order they had, those that were not there after them. Null when it is so, else what to
     * say. Where the order is sent as the whole list, it starts from a listing known to be whole, with all of
     * [inside] and nothing of what is [gone] ([WholeList]): what a late one lacks would leave the playlist
     * for good, and what it still shows would be back in it.
     */
    private suspend fun order(env: Env, provider: MusicProvider, plan: Plan, there: List<Track>, inside: Set<String>, gone: Set<String>): String? {
        val off = env.text("time_machine_order_off")
        fun ordered(l: List<Track>): List<Track> {
            val left = l.toMutableList()
            return plan.moment.tracks.mapNotNull { t -> left.firstOrNull { it.id == t.id }?.also { left.remove(it) } } + left
        }
        fun whole(l: List<Track>) = l.mapTo(HashSet()) { it.id }.containsAll(inside)
        fun right(l: List<Track>) = whole(l) && ordered(l).map { it.id } == l.map { it.id }
        if (right(there)) return null
        if (!reorders(provider) || there.size > MAX_REORDER) return off
        return try {
            val now = if (provider.reorderWritesWhole && provider.orderDropsUnlisted(there)) WholeList.read(env, provider, plan.playlistId, inside, gone) else there
            if (!right(now)) withContext(MusicProvider.OrderedAdds) { provider.reorderTracks(env, plan.playlistId, now, ordered(now)) }
            off.takeUnless { whole(now) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlaylistCut) {
            // Written in part: how many songs are there is in its words.
            e.message
        } catch (e: Exception) {
            env.log("history", "${plan.name}: order not restored: ${e.message?.take(120)}")
            off
        }
    }

    /** The songs a sync took out and the person put back are not songs "the service would not let go" (see SyncEngine.restoreRemoved). */
    internal fun forgetRemovals(env: Env, provider: String, playlistId: String, back: Set<String>) {
        env.store.data.syncs.filter { it.target.provider == provider && it.target.playlistId == playlistId }.forEach { j ->
            env.store.lastWrites(j.id)?.let { w -> if (w.removed.any { it in back }) env.store.putLastWrites(j.id, w.copy(removed = w.removed - back)) }
        }
    }

    /**
     * [moved], the songs about to go back or out, are no longer songs both sides of a two-way sync (or of a multi
     * sync) held: one missing here at its next run comes back from the other side, instead of leaving it there too.
     * [out] are not songs a sync added and waits to see either: its next run adds them again at once.
     */
    internal fun forgetLinks(env: Env, provider: String, playlistId: String, moved: Set<String>, out: Set<String>) {
        if (moved.isEmpty()) return
        val key = TargetLocks.key(PlaylistRef(provider, playlistId)) ?: return
        env.store.data.syncs.forEach { j ->
            fun mine(r: PlaylistRef) = r.playlistId != null && TargetLocks.key(r) == key
            val side = listOf(j.target, j.source).firstOrNull(::mine)?.let { com.xlollx.songport.data.FileStore.sideKey(it.provider, it.playlistId) } ?: return@forEach
            env.store.pairState(j)?.let { st ->
                val left = st.links.filterNot { (a, b) -> (if (st.a == side) a else b) in moved }
                if (left.size < st.links.size) env.store.putPairState(j, st.copy(links = left))
            }
            if (mine(j.target)) env.store.lastWrites(j.id)?.let { w -> if (w.added.any { it in out }) env.store.putLastWrites(j.id, w.copy(added = w.added - out)) }
        }
    }

    /**
     * [wanted] with the service's ids, and the names of those it has none for. A backup in Files holds
     * names only: each song is taken from another version that has its id, else searched for, and used only
     * when the match is a sure one.
     */
    private suspend fun named(env: Env, provider: MusicProvider, plan: Plan, wanted: List<Track>): Pair<List<Track>, List<String>> {
        if (plan.moment.from != From.BACKUP) return wanted to emptyList()
        val names = SongSet.Names()
        val byName = HashMap<String, Track>()
        (moments(env, provider, plan.playlistId, plan.name).filter { it.from != From.BACKUP }.flatMap { it.tracks } + plan.now).distinctBy { it.id }
            .forEach { byName.putIfAbsent(names.of(it), it) }
        val lost = ArrayList<String>()
        val songs = wanted.mapNotNull { t ->
            byName[names.of(t)]
                ?: Matcher.bestScored(t, provider.searchFor(env, t, plan.playlistId), com.xlollx.songport.model.MatchPolicy().reviewThreshold)?.track
                ?: null.also { lost += t.toString() }
        }
        return songs to lost
    }
}
