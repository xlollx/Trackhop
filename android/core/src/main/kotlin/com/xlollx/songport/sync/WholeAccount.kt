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

    /** What [takeBack] did: the ids of the [syncs] to delete, and how many [playlists] it deleted there. */
    data class Taken(val syncs: Set<String>, val playlists: Int)

    /**
     * Stops, and answers which syncs go with it: the platform deletes them, as it does the ones picked by hand. With [copies] the playlists
     * they made on the other service are deleted too, each saved in Files first under the name [savedAs] gives it; one renamed there, not the
     * user's to delete, or used by another sync stays, and so do the songs added to the library.
     */
    suspend fun takeBack(env: Env, id: String, copies: Boolean, savedAs: (String) -> String): Taken {
        val k = FolderSyncs.of(env, id) ?: return Taken(emptySet(), 0)
        val mine = syncs(env, k)
        // Stopped first: nothing new starts meanwhile.
        FolderSyncs.stop(env, id)
        env.store.update { d -> d.copy(jobs = d.jobs.map { j -> if (mine.any { it.id == j.id }) j.copy(enabled = false) else j }) }
        val to = Providers.byId(k.target)
        var gone = 0
        if (copies && to != null && to.canDeletePlaylists) {
            val there = own(to, to.playlists(env)).associateBy { it.id }
            val inUse = LocalFilesProvider.protectedIds(env)
            val names = HashMap<String, Int>()
            for (j in mine) {
                val l = there[j.target.playlistId ?: continue]?.takeIf { it.name == j.target.playlistName } ?: continue
                if (PlaylistTwins.syncsOf(env.store.data.syncs.filter { it.id != j.id }, to.id, l.id).isNotEmpty()) continue
                val base = savedAs(l.name)
                val n = names.merge(base, 1, Int::plus)!!
                // One that cannot be read, saved or deleted stays: the syncs go all the same.
                try {
                    LocalFilesProvider.writeBackup(env, LibraryTools.backupService(to), if (n == 1) base else "$base $n", to.tracks(env, l.id), inUse)
                    to.deletePlaylist(env, l.id)
                    gone++
                } catch (e: CancellationException) { throw e } catch (e: Exception) { env.log("folders", "a copy on ${to.displayName} stays: ${e.javaClass.simpleName}") }
            }
        }
        env.log("folders", "the whole account of ${Providers.byId(k.provider)?.displayName ?: "a service that is gone"} taken back: ${mine.size} syncs, $gone playlists")
        return Taken(mine.mapTo(LinkedHashSet()) { it.id }, gone)
    }
}
