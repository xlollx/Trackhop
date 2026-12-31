package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroups

/**
 * "Put it back as it was before this sync": the time machine's moment ([TimeMachine.Moment]) just before a
 * run changed its playlist. The copy that run made ([RunCopies]) is exactly that; for a run older than those kept, the
 * version noted while it read the playlist, or the nearest one before it, and then [Before.exact] is false.
 */
object RunMoment {
    /** [id]: the moment to open, null where there is none to go back to. [unread]: the run did not see that many songs of the playlist, so it kept no copy of it. */
    data class Before(val id: String?, val at: Long, val count: Int, val exact: Boolean, val unread: Int = 0)

    /** What there is to go back to, in words; [day] writes a date as the page around it does. */
    fun words(env: Env, b: Before, day: (Long) -> String): List<String> = listOfNotNull(
        if (!b.exact && b.unread > 0) env.text("undo_run_unread", b.unread) else null,
        if (b.id == null) null else if (b.exact) env.plural("undo_run_exact", b.count, b.count) else env.text("undo_run_nearest", day(b.at), b.count),
    )

    private const val DAY = 24 * 60 * 60_000L

    /** The playlist [report]'s run wrote to. */
    fun playlist(report: SyncReport, job: SyncJob): PlaylistRef = job.target.copy(playlistId = report.targetId?.ifEmpty { null } ?: job.target.playlistId)

    /**
     * What there was before [report], a run of [job]; null for a run that changed nothing, one still going, and
     * one with nothing kept. It opens no list of songs, but reads files: not on the main thread.
     */
    fun before(env: Env, report: SyncReport, job: SyncJob, now: Long = System.currentTimeMillis()): Before? {
        if (report.added + report.removed == 0 || report.partial || job.starsOnly || Nway.onlyRead(env, job)) return null
        val ref = playlist(report, job)
        val id = ref.playlistId ?: return null
        val provider = Providers.byId(ref.provider) ?: return null
        if (!PlaylistHistory.followed(provider, id)) return null
        val copy = RunCopies.of(env, ref.provider, id).firstOrNull { it.run == report.id }
        if (copy?.whole == true) return Before("r${copy.at}", copy.at, copy.count, exact = true, unread = copy.unread)
        val unread = copy?.unread ?: 0
        val versions = PlaylistHistory.head(env, ref.provider, id)?.versions.orEmpty()
        // Read by the run itself, before it wrote anything: the first one of its time. Another sync's run cannot be in between: one writer at a time.
        val during = versions.firstOrNull { it.at in report.startedEpoch..(report.startedEpoch + report.durationMs) }?.takeIf { copy == null && it.count == report.targetCount }
        val v = during ?: versions.lastOrNull { it.at < report.startedEpoch }
            ?: return copy?.let { Before(null, 0, 0, exact = false, unread = unread) }
        // An unchanged playlist is not noted again: the version before the run is the one, while all of them are kept.
        val exact = during != null || (copy == null && v.count == report.targetCount && now - v.at < 2 * DAY)
        return Before("s${v.at}", v.at, v.count, exact, unread)
    }
}

/**
 * What the syncs would do to a playlist that was put back as it was: without a word, the next run of the sync
 * that changed it would change it again, and one that follows it would take the change to other playlists. Said
 * before anything is written, with the way to pause them first ([pause]).
 */
object AfterPutBack {
    enum class Effect {
        /** One way, into this playlist: its next run makes the same changes again. */
        AGAIN,
        /** Two ways, or a multi sync: what was taken out comes back from the others, what was put back goes to them. */
        BOTH,
        /** One way, out of this playlist, with its removals: what was taken out here leaves there too. */
        CARRIED,
    }

    /** One card of the list: a sync, both halves of a two-way one, or a whole multi sync. [byItself]: it has a schedule, nobody has to start it. */
    data class Sync(val name: String, val jobs: List<SyncJob>, val effect: Effect) {
        val byItself: Boolean get() = jobs.any { Timing.scheduled(it) }
    }

    /** What [s] would do, in words. */
    fun words(env: Env, s: Sync): String = env.text("undo_next_" + s.effect.name.lowercase(), s.name) + if (s.byItself) "" else " " + env.text("undo_next_hand")

    /** The syncs that are on and have to do with [playlistId] of [provider]. */
    fun syncs(env: Env, provider: String, playlistId: String): List<Sync> {
        val d = env.store.data
        val key = TargetLocks.key(PlaylistRef(provider, playlistId)) ?: return emptyList()
        fun here(r: PlaylistRef) = r.playlistId != null && TargetLocks.key(r) == key
        val seen = HashSet<String>()
        return d.syncs.filter { it.enabled && !it.starsOnly && (here(it.target) || here(it.source)) }.mapNotNull { j ->
            val group = SharedGroups.sharedSide(j)
            val jobs = whole(d, j).filter { it.enabled }
            if (jobs.any { it.id in seen }) return@mapNotNull null
            val effect = when {
                group != null -> if (jobs.filter { here(it.source) || here(it.target) }.all { Nway.onlyRead(env, it) }) return@mapNotNull null else Effect.BOTH
                j.linkedJobId != null && jobs.size > 1 -> Effect.BOTH
                here(j.target) -> Effect.AGAIN
                j.mirrorRemovals && !j.archive -> Effect.CARRIED
                else -> return@mapNotNull null
            }
            jobs.mapTo(seen) { it.id }
            Sync(if (group != null) d.groups.firstOrNull { it.id == group }?.name?.ifBlank { null } ?: j.name else (jobs.firstOrNull { !it.twin } ?: j).name, jobs, effect)
        }
    }

    internal fun whole(d: StoreData, j: SyncJob): List<SyncJob> =
        SharedGroups.sharedSide(j)?.let { Nway.jobsOf(d, it) } ?: d.jobs.filter { it.id == j.id || it.id == j.linkedJobId }

    /** Turns [syncs] off, those with a schedule: they start again when the person turns them on. Answers the ids turned off. */
    fun pause(env: Env, syncs: List<Sync>): Set<String> {
        val ids = syncs.filter { it.byItself }.flatMapTo(HashSet()) { s -> s.jobs.map { it.id } }
        return turned(env, ids, false)
    }

    /** Those [pause] turned off, on again: nothing was put back after all. */
    fun resume(env: Env, ids: Set<String>) { turned(env, ids, true) }

    private fun turned(env: Env, ids: Set<String>, on: Boolean): Set<String> {
        if (ids.isEmpty()) return ids
        val changed = HashSet<String>()
        env.store.update { d ->
            changed.clear()
            d.copy(jobs = d.jobs.map { if (it.id in ids && it.enabled != on) it.copy(enabled = on).also { j -> changed += j.id } else it })
        }
        return changed
    }
}
