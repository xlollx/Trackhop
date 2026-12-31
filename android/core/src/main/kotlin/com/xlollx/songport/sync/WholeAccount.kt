package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * "The whole account": every playlist of the user's own on one service, those made later too ([FolderSyncs],
 * [KeptKind.ACCOUNT]), and the lists of the library both services have, each with an ordinary sync to another.
 * What it would copy is said before anything is made ([plan]); all of it is taken back at once ([takeBack]).
 */
object WholeAccount {
    /** The id of the one folder an account is, among what is kept in sync. */
    const val ID = "__account__"

    /** What a song takes the first time where no run says it yet: a thousand in an hour or two, as the guide says. */
    const val SONG_MS = 5_000L
    private const val HOUR = 3_600_000L

    fun shelf(env: Env, from: MusicProvider): List<PlaylistFolder> = listOf(PlaylistFolder(ID, from.label(env)))

    /** The user's own among [lists]: not the ones they only follow, nor the list a service keeps the likes in. */
    fun own(from: MusicProvider, lists: List<Playlist>): List<Playlist> = lists.filter { it.ownedByMe && !MusicProvider.isLibrary(it.id) && !from.isLikes(it.id) }

    /** Liked songs, albums, artists, podcasts: those [from] can read and [to] can take, as [from] names them. */
    fun library(env: Env, from: MusicProvider, to: MusicProvider): List<Playlist> {
        val takes = to.libraryEntries(env, asTarget = true).mapTo(HashSet()) { it.id }
        return from.libraryEntries(env, asTarget = false).filter { it.id in takes && it.id != MusicProvider.RECENT_ID }
    }

    /** What the copy would be. [songs]: of the [playlists] that say how many they have; [had]: how many lists have a sync there already; [ms]: about how long the first time takes. */
    data class Plan(val playlists: List<Playlist>, val library: List<Playlist>, val songs: Int, val had: Int, val ms: Long) {
        val empty: Boolean get() = playlists.isEmpty() && library.isEmpty()
        val all: List<Playlist> get() = playlists + library
    }

    /** Reads the account; nothing is made. The playlists that have a sync to [to] already, or are written by one, are left as they are. */
    suspend fun plan(env: Env, from: MusicProvider, to: MusicProvider): Plan {
        val own = own(from, from.playlists(env))
        val lists = own.filter { !FolderSyncs.hasSync(env, from.id, to.id, it.id) && !FolderSyncs.coming(env, from.id, it) }
        val library = library(env, from, to)
        val more = library.filter { !FolderSyncs.hasSync(env, from.id, to.id, it.id) }
        val songs = lists.sumOf { maxOf(it.trackCount, 0) }
        return Plan(PlaylistFolders.inFolders(env, from, lists), more, songs, own.size - lists.size + library.size - more.size, time(env, to, songs))
    }

    /** About how long [songs] take to go to [to]: by the runs there that added many, or by [SONG_MS]. A service with a cap on the day's searches takes days. */
    fun time(env: Env, to: MusicProvider, songs: Int): Long {
        val target = env.store.data.jobs.associate { it.id to it.target.provider }
        val seen = env.store.data.reports.filter { target[it.jobId] == to.id && it.added >= 20 && it.durationMs > 0 }.map { it.durationMs / it.added }.sorted()
        val one = seen.getOrNull(seen.size / 2) ?: SONG_MS
        val capped = if (to.serviceId == "youtube") songs / QuotaMeter.YOUTUBE_SEARCH_DAILY * 24 * HOUR else 0
        return maxOf(songs * one, capped)
    }

    /** [ms] in words, "about 3 hours". */
    fun words(env: Env, ms: Long): String {
        val hours = ((ms + HOUR / 2) / HOUR).toInt()
        return when {
            hours < 1 -> env.text("whole_time_short")
            hours < 48 -> env.plural("whole_hours", hours, hours)
            else -> ((hours + 12) / 24).let { env.plural("whole_days", it, it) }
        }
    }

    /**
     * Makes a sync for each list of [plan] and keeps the account so from now on. Null when [FolderSyncs.MAX] are kept already: then nothing is
     * made. [removals]: a song taken out here goes there too, in the playlists copied alone, never in the library, where the user's other likes are.
     * The platform sets the schedule of the syncs returned, and starts them.
     */
    fun start(env: Env, from: MusicProvider, to: MusicProvider, plan: Plan, schedule: Schedule = Schedule.DAILY, placing: FolderPlacing = FolderPlacing.NONE, removals: Boolean = false, now: Long = System.currentTimeMillis()): Pair<KeptFolder, List<SyncJob>>? {
        val named = to.libraryEntries(env, asTarget = true).associateBy { it.id }
        val jobs = plan.playlists.map { l ->
            SyncJob(UUID.randomUUID().toString(), l.name, PlaylistRef(from.id, l.id, l.name), PlaylistFolders.target(to, l, placing), schedule = schedule, mirrorRemovals = removals)
        } + plan.library.map { l ->
            SyncJob(UUID.randomUUID().toString(), l.name, PlaylistRef(from.id, l.id, l.name), PlaylistRef(to.id, l.id, named[l.id]?.name ?: l.name), schedule = schedule)
        }
        val kept = FolderSyncs.keep(env, from.id, shelf(env, from), to.id, schedule, placing, plan.playlists.map { it.id }, now, KeptKind.ACCOUNT, removals, jobs.map { it.id }) ?: return null
        jobs.forEach(env.store::upsertJob)
        env.log("folders", "the whole account of ${from.displayName} to ${to.displayName}: ${plan.playlists.size} playlists, ${plan.library.size} lists of the library")
        return kept to jobs
    }

    /** The syncs [k] made that are still its own: one since joined with others (both ways, a group) or sent elsewhere is the user's. */
    fun syncs(env: Env, k: KeptFolder): List<SyncJob> {
        val d = env.store.data
        val made = k.made.toSet()
        return d.jobs.filter { j -> j.id in made && j.source.provider == k.provider && j.target.provider == k.target && BulkEdit.reach(d, setOf(j.id)) == setOf(j.id) }
    }

    /**
     * Told by the runs ([Signature.noteCreated]): the playlist [playlistId] was made on [provider] just now. Kept with each account that has a sync there
     * whose playlist was still to be made: only what is written here can be deleted by [takeBack], whatever a sync points to by then.
     */
    fun noteMade(env: Env, provider: String, playlistId: String) {
        if (env.store.data.settings.keptFolders.none { it.kind == KeptKind.ACCOUNT && it.target == provider }) return
        env.store.updateSettings { s ->
            val waits = env.store.data.jobs.filter { it.target.provider == provider && it.target.playlistId == null }.mapTo(HashSet()) { it.id }
            s.copy(keptFolders = s.keptFolders.map { k -> if (k.kind == KeptKind.ACCOUNT && k.target == provider && k.made.any { it in waits }) k.copy(copies = (k.copies + playlistId).distinct()) else k })
        }
    }

    /** What was made there for [k] and would stay if its copies were deleted: [byHand] hold songs added there, [shared] are used by another sync too. */
    data class Staying(val byHand: Int = 0, val shared: Int = 0)

    /** As the last runs left the copies: nothing is asked of a service. [takeBack] looks again at each. */
    fun staying(env: Env, k: KeptFolder): Staying {
        val copies = syncs(env, k).filter { it.target.playlistId in k.copies }
        val (shared, own) = copies.partition { shared(env, it) }
        val ours = ours(env, k)
        return Staying(own.count { j -> env.store.targetSongs(j.id)?.ids.orEmpty().any { it !in ours(j.id) } }, shared.size)
    }

    private fun shared(env: Env, j: SyncJob) = PlaylistTwins.syncsOf(env.store.data.syncs.filter { it.id != j.id }, j.target.provider, j.target.playlistId!!).isNotEmpty()

    /** The songs there that came from here, for the copy of a sync: what the runs matched between the two services, and what they say they added. The others were put there by somebody else. */
    private fun ours(env: Env, k: KeptFolder): (String) -> Set<String> {
        val matched = env.store.targetsMatched(k.provider, k.target)
        val added = env.store.data.reports.groupBy({ it.jobId }) { r -> r.addedTracks.map { it.id } }
        return { job -> matched + added[job].orEmpty().flatten() }
    }

    /** What [takeBack] did: the ids of the [syncs] to delete, how many [playlists] it deleted there, which copies it left ([staying]), and how many it could not save or delete ([failed]). */
    data class Taken(val syncs: Set<String>, val playlists: Int, val staying: Staying = Staying(), val failed: Int = 0)

    /**
     * Stops, and answers which syncs go with it: the platform deletes them, as it does the ones picked by hand. With [copies] the playlists
     * the runs of these syncs made on the other service ([noteMade]) are deleted too, each read again and saved in Files first under the name [savedAs]
     * gives it. Never one that was there before, one renamed there or that is not the user's; one with a song added by hand, or that another sync
     * uses, stays and is counted; the songs added to the library stay.
     */
    suspend fun takeBack(env: Env, id: String, copies: Boolean, savedAs: (String) -> String): Taken {
        val k = FolderSyncs.of(env, id) ?: return Taken(emptySet(), 0)
        val mine = syncs(env, k)
        val to = Providers.byId(k.target)
        // Asked before anything is changed: a service that does not answer leaves all as it is, to try again.
        val there = if (copies && to != null && to.canDeletePlaylists) own(to, to.playlists(env)).associateBy { it.id } else emptyMap()
        // Stopped first: nothing new starts meanwhile.
        FolderSyncs.stop(env, id)
        env.store.update { d -> d.copy(jobs = d.jobs.map { j -> if (mine.any { it.id == j.id }) j.copy(enabled = false) else j }) }
        var gone = 0; var byHand = 0; var shared = 0; var failed = 0
        if (to != null && there.isNotEmpty()) {
            val inUse = LocalFilesProvider.protectedIds(env)
            val names = HashMap<String, Int>()
            for (j in mine) {
                val l = there[j.target.playlistId ?: continue]?.takeIf { it.id in k.copies && it.name == j.target.playlistName } ?: continue
                if (shared(env, j)) { shared++; continue }
                // Not while a run writes there, and none starts to meanwhile.
                val lease = (TargetLocks.take(TargetLocks.key(j.target) ?: continue, "whole account") as? TargetLocks.Answer.Taken)?.lease
                if (lease == null) { failed++; continue }
                // One that cannot be read whole, saved or deleted stays: the syncs go all the same.
                try {
                    val tracks = withContext(MusicProvider.FreshRead) { to.tracks(env, l.id) }
                    val ours = ours(env, k)(j.id)
                    if (tracks.size + to.unlisted(l.id) + to.leftOut(l.id) < l.trackCount) { failed++; continue }
                    if (tracks.any { it.id !in ours }) { byHand++; continue }
                    // A sync made for it while its songs were read.
                    if (shared(env, j)) { shared++; continue }
                    val base = savedAs(l.name)
                    val n = names.merge(base, 1, Int::plus)!!
                    LocalFilesProvider.writeBackup(env, LibraryTools.backupService(to), if (n == 1) base else "$base $n", tracks, inUse)
                    to.deletePlaylist(env, l.id)
                    gone++
                } catch (e: CancellationException) { throw e } catch (e: Exception) { failed++; env.log("folders", "a copy on ${to.displayName} stays: ${e.javaClass.simpleName}") } finally { TargetLocks.release(lease.id) }
            }
        }
        env.log("folders", "the whole account of ${Providers.byId(k.provider)?.displayName ?: "a service that is gone"} taken back: ${mine.size} syncs, $gone playlists; left: $byHand with songs added by hand, $shared used by others, $failed not read or deleted")
        return Taken(mine.mapTo(LinkedHashSet()) { it.id }, gone, Staying(byHand, shared), failed)
    }

    /** Which copies stay, a line each: before ([staying]) and after ([Taken]). */
    fun words(env: Env, s: Staying): List<String> = listOfNotNull(
        if (s.byHand > 0) env.plural("whole_by_hand", s.byHand, s.byHand) else null,
        if (s.shared > 0) env.plural("whole_shared", s.shared, s.shared) else null,
    )

    /** What was done, for the user. */
    fun words(env: Env, t: Taken): String = (listOfNotNull(
        env.plural("whole_taken", t.syncs.size, t.syncs.size), if (t.playlists > 0) env.plural("whole_gone", t.playlists, t.playlists) else null,
    ) + words(env, t.staying) + listOfNotNull(if (t.failed > 0) env.plural("whole_failed", t.failed, t.failed) else null)).joinToString(" \u00b7 ")
}
