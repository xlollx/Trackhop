package com.xlollx.songport.sync

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * The playlist time machine: how a playlist was at earlier dates, what came and went between two of
 * them, and the way back: whole, or only the songs that left. Everything is read from what is already
 * on the device: the versions noted as the syncs read ([PlaylistHistory]), the copies made before big
 * syncs ([DestinationCopies]) and the dated backups ([LocalFilesProvider.writeBackup]). The service is
 * asked once, for the playlist as it is now, when the person wants something put back.
 */
object TimeMachine {
    /** Where a version comes from: seen by a sync, a copy before a big sync, a backup in Files. */
    enum class From { SEEN, COPY, BACKUP }

    /** The playlist at [at]; [came] and [went]: how many songs differ from the version before it. */
    class Moment internal constructor(val at: Long, val from: From, val tracks: List<Track>, val came: Int = 0, val went: Int = 0) {
        val id: String get() = from.name.first().lowercase() + at
        val count: Int get() = tracks.size
    }

    /** Every version of one playlist that is known, the newest first. One the same as the version before it is left out. */
    fun moments(env: Env, provider: MusicProvider, playlistId: String, name: String): List<Moment> {
        val all = ArrayList<Moment>()
        PlaylistHistory.versions(env, provider.id, playlistId).mapTo(all) { (at, songs) -> Moment(at, From.SEEN, songs) }
        DestinationCopies.list(env).filter { it.provider == provider.id }.forEach { s ->
            DestinationCopies.load(env, s.id)?.parts?.firstOrNull { it.id == playlistId }?.let { all += Moment(s.takenAt, From.COPY, it.tracks) }
        }
        backups(env, provider, name).forEach { (at, songs) -> all += Moment(at, From.BACKUP, songs) }
        val out = ArrayList<Moment>()
        for (m in all.sortedBy { it.at }) {
            val before = out.lastOrNull()
            if (before == null) { out += m; continue }
            val d = SongSet.difference(before.tracks, m.tracks)
            // The same songs: worth a line only as another order of the service's own list.
            if (d.none && m.count == before.count && (m.from != From.SEEN || before.tracks.map { it.id } == m.tracks.map { it.id } || before.from != From.SEEN)) continue
            out += Moment(m.at, m.from, m.tracks, d.came.size, d.went.size)
        }
        return out.asReversed()
    }

    private fun backups(env: Env, provider: MusicProvider, name: String): List<Pair<Long, List<Track>>> {
        if (name.isBlank()) return emptyList()
        return LocalFilesProvider.versionsOf(env, LibraryTools.backupService(provider), name)
    }

    fun moment(env: Env, provider: MusicProvider, playlistId: String, name: String, id: String): Moment? =
        moments(env, provider, playlistId, name).firstOrNull { it.id == id }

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
     * writing here). [gone]: the playlist is no longer on the service.
     */
    class Plan internal constructor(
        val playlistId: String, val name: String, val moment: Moment, val now: List<Track>,
        val missing: List<Track>, val extra: List<Track>, val ways: Set<How>, val undoneBy: List<String>, val gone: Boolean,
    )

    /** [failed]: the songs that could not be put back (or taken out), named. */
    data class Result(val playlistId: String, val name: String, val added: Int, val removed: Int, val failed: List<String>)

    suspend fun plan(env: Env, provider: MusicProvider, playlistId: String, name: String, moment: Moment): Plan {
        val library = MusicProvider.isLibrary(playlistId)
        val gone = !library && provider.playlists(env).none { it.id == playlistId }
        val now = if (gone) emptyList() else withContext(MusicProvider.FreshRead) { provider.tracks(env, playlistId) }
        // Known from here on: what goes back can come forward again.
        if (!gone && provider.leftOut(playlistId) == 0) PlaylistHistory.record(env, provider, playlistId, name, now)
        val d = SongSet.difference(moment.tracks, now)
        val writable = !gone && provider.canWrite && (!library || provider.supportsLibrary(playlistId, asTarget = true))
        val songs = moment.tracks.all { it.kind.isEmpty() }
        val moved = now.map { it.id } != moment.tracks.map { it.id }
        val ways = buildSet {
            if (writable && d.went.isNotEmpty()) add(How.MISSING)
            if (moment.count > 0 && songs && provider.canWrite && provider.canCreatePlaylists) add(How.COPY)
            // An empty version has nothing to give back: never a way to empty a playlist.
            if (moment.count > 0 && writable && provider.canRemoveTracks && (!d.none || (moved && !library && reorders(provider)))) add(How.EXACT)
        }
        val undoneBy = env.store.data.syncs.filter {
            it.enabled && it.target.provider == provider.id && it.target.playlistId == playlistId && it.mirrorRemovals && !it.archive
        }.map { it.name }
        return Plan(playlistId, name, moment, now, d.went, d.came, ways, undoneBy, gone)
    }

    private fun reorders(p: MusicProvider) = com.xlollx.songport.Features.reorderOn(p)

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
        // As a sync does: one writer at a time, here and on the devices that agree through the server.
        val keys = listOfNotNull(TargetLocks.key(PlaylistRef(provider.id, plan.playlistId)))
        TargetLocks.lockRun(keys)?.let { throw ProviderException(env.text("note_running_elsewhere", it.holder)) }
        try {
            val coordinator = env.targetCoordinator
            return if (coordinator == null) back(env, provider, plan, how, onProgress) else coordinator.holding(keys) { back(env, provider, plan, how, onProgress) }
        } finally {
            TargetLocks.unlockRun(keys)
        }
    }

    private suspend fun back(env: Env, provider: MusicProvider, plan: Plan, how: How, onProgress: (Progress) -> Unit): Result {
        val library = MusicProvider.isLibrary(plan.playlistId)
        val (songs, lost) = named(env, provider, plan, plan.missing)
        // Newest on top in a library section: added from the last, as a sync adds them.
        val (added, refused) = LibraryTools.addInOrder(env, provider, plan.playlistId, (if (library) songs.asReversed() else songs).map { provider.rehydrate(it) }, onProgress)
        val failed = ArrayList(refused + lost)
        forgetRemovals(env, provider, plan, songs)
        var removed = 0
        // Only once most of what was missing is back: a playlist is never left with less than it had and little of what it was to get.
        val enough = failed.size * 2 <= plan.missing.size
        if (how == How.EXACT) {
            if (!enough) failed += env.text("time_machine_not_removed", plan.extra.size)
            else {
                val extra = plan.extra.mapTo(HashSet()) { it.id }
                var there = withContext(MusicProvider.FreshRead) { provider.tracks(env, plan.playlistId) }
                val out = there.filter { it.id in extra }
                if (out.isNotEmpty()) try {
                    onProgress(Progress(Progress.Step.REMOVING, 0, out.size))
                    val kept = provider.removeTracksReportingKept(env, plan.playlistId, out)
                    removed = out.count { it.id !in kept }
                    out.filter { it.id in kept }.mapTo(failed) { it.toString() }
                    there = withContext(MusicProvider.FreshRead) { provider.tracks(env, plan.playlistId) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed += e.message ?: e.javaClass.simpleName
                }
                if (!library) order(env, provider, plan, there)
            }
        }
        env.log("history", "${plan.name}: back to ${plan.moment.at} (${how.name.lowercase()}): $added added, $removed removed, ${failed.size} not done")
        return Result(plan.playlistId, plan.name, added, removed, failed)
    }

    private const val MAX_REORDER = 1500

    /** The songs in the order they had, those that were not there after them; a refusal is a line in the log. */
    private suspend fun order(env: Env, provider: MusicProvider, plan: Plan, there: List<Track>) {
        if (!reorders(provider) || there.size > MAX_REORDER) return
        val left = there.toMutableList()
        val ordered = plan.moment.tracks.mapNotNull { t -> left.firstOrNull { it.id == t.id }?.also { left.remove(it) } } + left
        if (ordered.map { it.id } == there.map { it.id }) return
        try {
            withContext(MusicProvider.OrderedAdds) { provider.reorderTracks(env, plan.playlistId, there, ordered) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.log("history", "${plan.name}: order not restored: ${e.message?.take(120)}")
        }
    }

    /** The songs a sync took out and the person put back are not songs "the service would not let go" (see SyncEngine.restoreRemoved). */
    private fun forgetRemovals(env: Env, provider: MusicProvider, plan: Plan, songs: List<Track>) {
        val back = songs.mapTo(HashSet()) { it.id }
        env.store.data.syncs.filter { it.target.provider == provider.id && it.target.playlistId == plan.playlistId }.forEach { j ->
            env.store.lastWrites(j.id)?.let { w -> if (w.removed.any { it in back }) env.store.putLastWrites(j.id, w.copy(removed = w.removed - back)) }
        }
    }

    /**
     * [wanted] with the service's ids, and the names of those it has none for. A backup in Files holds
     * names only: each song is taken from another version that has its id, else searched for, and used only
     * when the match is a sure one.
     */
    private suspend fun named(env: Env, provider: MusicProvider, plan: Plan, wanted: List<Track>): Pair<List<Track>, List<String>> {
        if (plan.moment.from != From.BACKUP) return wanted to emptyList()
        val byName = HashMap<String, Track>()
        (moments(env, provider, plan.playlistId, plan.name).filter { it.from != From.BACKUP }.flatMap { it.tracks } + plan.now).forEach { byName.putIfAbsent(it.kind + "|" + Wanted.titleKey(it), it) }
        val lost = ArrayList<String>()
        val songs = wanted.mapNotNull { t ->
            byName[t.kind + "|" + Wanted.titleKey(t)]
                ?: Matcher.bestScored(t, provider.searchFor(env, t, plan.playlistId), com.xlollx.songport.model.MatchPolicy().reviewThreshold)?.track
                ?: null.also { lost += t.toString() }
        }
        return songs to lost
    }
}
