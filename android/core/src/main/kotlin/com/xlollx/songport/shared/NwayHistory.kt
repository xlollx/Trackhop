package com.xlollx.songport.shared

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.KeptOutSong
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track

/**
 * A multi sync's runs, as its card's figures and its run history show them (as a sync's own card
 * shows its reports): its services' reports put together run by run. A "Sync now" on the group runs
 * its syncs one after the other or side by side, so the reports of one run follow each other closely; a sync seen
 * twice, or a long pause with none of them at work, starts the next run. A service run alone by its schedule is a run of its own.
 * Kotlin puro: coperto dai test.
 */
object NwayHistory {
    /** Longer than this between the end of the syncs so far and the start of the next: another run. */
    const val GAP_MS = 10 * 60_000L

    /** The group's runs, oldest first, each the reports of its syncs in the order they ran (none still running). */
    fun batches(reports: List<SyncReport>, members: List<Nway.Member>): List<List<SyncReport>> {
        val ids = members.flatMapTo(HashSet()) { listOfNotNull(it.down.id, it.up?.id) }
        val mine = reports.filter { it.jobId in ids && !it.partial }.sortedBy { it.startedEpoch }
        val out = ArrayList<List<SyncReport>>()
        var now = ArrayList<SyncReport>()
        // When the last of this run's syncs ended: with several side by side, not always the last one started.
        var end = 0L
        for (r in mine) {
            if (now.isNotEmpty() && (now.any { it.jobId == r.jobId } || r.startedEpoch - end > GAP_MS)) {
                out += now; now = ArrayList(); end = 0
            }
            now += r
            end = maxOf(end, r.startedEpoch + r.durationMs)
        }
        if (now.isNotEmpty()) out += now
        return out
    }

    /**
     * One run of the group as one report: what its syncs added, removed and did not find, added up
     * (their lists one after the other), the source's size, and failed when any of them failed.
     * Added and removed count the services' playlists only: the syncs in [intoHub] write the group's
     * own list (the hub), which nobody sees, so its changes would count a song once more than the
     * card's added/removed lists show.
     */
    fun sum(batch: List<SyncReport>, intoHub: Set<String> = emptySet()): SyncReport {
        val first = batch.first()
        val failed = batch.firstOrNull { !it.ok && !it.offline } ?: batch.firstOrNull { !it.ok }
        val playlists = batch.filterNot { it.jobId in intoHub }
        return SyncReport(
            id = "group:" + first.id, jobId = "", jobName = first.jobName,
            startedEpoch = first.startedEpoch,
            durationMs = batch.maxOf { it.startedEpoch + it.durationMs } - first.startedEpoch,
            sourceCount = batch.maxOf { it.sourceCount },
            added = playlists.sumOf { it.added }, removed = playlists.sumOf { it.removed },
            unmatched = batch.flatMap { it.unmatched }, unmatchedTracks = batch.flatMap { it.unmatchedTracks },
            reviewTracks = batch.flatMap { it.reviewTracks },
            addedTracks = playlists.flatMap { it.addedTracks }, removedTracks = playlists.flatMap { it.removedTracks },
            heldBack = batch.sumOf { it.heldBack },
            notAdded = batch.flatMap { it.notAdded },
            rejected = batch.fold(emptyMap<String, String>()) { all, r -> all + r.rejected },
            error = failed?.error, netError = failed?.netError,
            // Stopped whole: also when what ran before the stop went well.
            stopped = batch.any { it.stopped },
        )
    }

    /** The group's last runs, each as one report ([sum]), oldest first: at most [n]. */
    fun runs(reports: List<SyncReport>, members: List<Nway.Member>, n: Int = 10): List<SyncReport> =
        members.mapNotNullTo(HashSet()) { it.up?.id }.let { intoHub -> batches(reports, members).takeLast(n).map { sum(it, intoHub) } }

    /**
     * What one run did on one service's playlist: [down] wrote to it, [up] read its own changes into the
     * group's list (null for one that only receives, or where that sync did not run). One of the two is always there.
     */
    data class Part(val down: SyncReport?, val up: SyncReport?) {
        private val both get() = listOfNotNull(down, up)
        /** The run's id where the songs can be read (GET /runs/{id}): the sync that writes to the playlist. */
        val id: String get() = both.first().id
        val at: Long get() = both.minOf { it.startedEpoch }
        val added: Int get() = down?.added ?: 0
        val removed: Int get() = down?.removed ?: 0
        val changed: Boolean get() = added > 0 || removed > 0
        val addedTracks: List<Track> get() = down?.addedTracks.orEmpty()
        val removedTracks: List<Track> get() = down?.removedTracks.orEmpty()
        /** The group's songs this service does not have, by name; those it refused when added are [refused], with its answer. */
        val notFound: List<String> get() = down?.unmatched.orEmpty()
        val refused: List<Pair<Track, String>> get() = down?.let { r -> r.refusedTracks.map { it to r.rejected[it.id].orEmpty() } }.orEmpty()
        /** Songs found that the service did not take this time: the next run adds them. */
        val waiting: List<String> get() = down?.notAdded.orEmpty()
        /** Removals on hold, here or towards the others, and why. */
        val held: Int get() = both.sumOf { it.heldBack }
        val heldWhy: List<String> get() = both.flatMap { it.heldWhy }.distinct()
        /** Songs left out because the person ignored them before, here or on another playlist of the group. */
        val keptOut: Int get() = down?.ignored ?: 0
        val keptOutSongs: List<KeptOutSong> get() = down?.keptOut.orEmpty()
        /** What else the run had to say here, whatever it is. */
        val notes: List<String> get() = both.flatMap { it.notes }.distinct() - heldWhy.toSet()
        /** The one that failed, if one did (no internet only when nothing else went wrong). */
        val failed: SyncReport? get() = both.firstOrNull { !it.ok && !it.offline } ?: both.firstOrNull { !it.ok }
        /** Nothing to list: no song moved, none missing, nothing waits, nothing went wrong. */
        val quiet: Boolean get() = !changed && notFound.isEmpty() && refused.isEmpty() && waiting.isEmpty() && held == 0 && heldWhy.isEmpty() && failed == null
    }

    /** How many runs back the group's page goes, the last one among them. */
    const val PARTS = 5

    /** What the group's runs ([batches], oldest first) did on [m]'s playlist, the last one first, at most [n]: without those it was stopped before its turn. */
    fun parts(batches: List<List<SyncReport>>, m: Nway.Member, n: Int = PARTS): List<Part> =
        batches.asReversed().asSequence().mapNotNull { b ->
            fun of(id: String?) = b.firstOrNull { it.jobId == id && !it.stopped }
            Part(of(m.down.id), m.up?.let { of(it.id) }).takeIf { it.down != null || it.up != null }
        }.take(n).toList()

    /**
     * The songs an earlier choice keeps out of [parts]' playlist, when that is news: more than at the run before. The
     * person chose it, so it is said once above the services and then stays in what the run did there. 0 for nothing new.
     */
    fun keptOutNow(parts: List<Part>): Int = parts.firstOrNull()?.keptOut?.takeIf { it > (parts.getOrNull(1)?.keptOut ?: 0) } ?: 0

    /** "1 song on 6 services": one song put on six playlists is one, not six. */
    data class Spread(val songs: Int, val services: Int)

    private fun servicesWith(batch: List<SyncReport>, members: List<Nway.Member>, count: (SyncReport) -> Int): Int {
        val changed = batch.filter { count(it) > 0 }.mapTo(HashSet()) { it.jobId }
        return members.filter { it.down.id in changed }.map { it.playlist.provider }.distinct().size
    }

    private fun count(kind: NwayChanges.Kind): (SyncReport) -> Int = if (kind == NwayChanges.Kind.ADDED) ({ it.added }) else ({ it.removed })

    /**
     * What [batch] added or removed, read at once from the runs' figures: the services it changed and the
     * most songs one of them got. There were more songs than that only where the services got different
     * ones: [spread] reads the names too.
     */
    fun quickSpread(batch: List<SyncReport>, members: List<Nway.Member>, kind: NwayChanges.Kind): Spread {
        val n = count(kind)
        val downs = members.mapTo(HashSet()) { it.down.id }
        return Spread(batch.filter { it.jobId in downs }.maxOfOrNull(n) ?: 0, servicesWith(batch, members, n))
    }

    /** [quickSpread] with the songs told apart by the names the runs kept ([NwayChanges]). It reads every match kept: not on the main thread. */
    fun spread(d: StoreData, batch: List<SyncReport>, members: List<Nway.Member>, kind: NwayChanges.Kind): Spread {
        val quick = quickSpread(batch, members, kind)
        if (quick.services < 2) return quick
        return quick.copy(songs = maxOf(quick.songs, NwayChanges.group(NwayChanges.changes(d, batch, members, kind)).size))
    }

    /** The songs [batch] did not find, and on how many services: the group's own list names them, so the same one is the same id everywhere. */
    fun notFound(batch: List<SyncReport>, members: List<Nway.Member>): Spread {
        val downs = members.mapTo(HashSet()) { it.down.id }
        val mine = batch.filter { it.jobId in downs && it.unmatched.isNotEmpty() }
        val named = mine.flatMap { it.notFoundTracks }.distinctBy { it.id }.size
        return Spread(maxOf(named, mine.maxOfOrNull { it.unmatched.size } ?: 0), servicesWith(mine, members) { it.unmatched.size })
    }
}
