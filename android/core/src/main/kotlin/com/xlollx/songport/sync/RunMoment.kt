package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroups
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicInteger

/**
 * "Put it back as it was before this sync": the time machine's moment ([TimeMachine.Moment]) just before a
 * run changed its playlist. The copy that run made ([RunCopies]) is exactly that; for a run older than those kept, the
 * version noted while it read the playlist, or the nearest one before it, and then [Before.exact] is false.
 */
object RunMoment {
    /**
     * [id]: the moment to open, null where there is none to go back to. [exact]: it is the playlist just before the
     * run, and all of it. [unread]: the run did not see that many songs of the playlist; a few, and its copy has
     * holes ([own]), more, and it kept none. [unsure]: the service gave no count, and the copy may lack its end.
     * [own]: from this very run, else the nearest one kept.
     */
    data class Before(val id: String?, val at: Long, val count: Int, val exact: Boolean, val unread: Int = 0, val unsure: Boolean = false, val own: Boolean = exact)

    /** Whose liked songs they are, for telling two accounts apart: nothing that can be read. */
    fun accountMark(name: String?): String = if (name.isNullOrBlank()) "" else java.security.MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    /** What there is to go back to, in words (what its holes mean is in [TimeMachine.Plan.holes]); [day] writes a date as the page around it does. */
    fun words(env: Env, b: Before, day: (Long) -> String): List<String> = listOfNotNull(
        if (!b.own && b.unread > 0) env.text("undo_run_unread", b.unread) else null,
        if (b.id == null) null else if (b.own) env.plural("undo_run_exact", b.count, b.count) else env.text("undo_run_nearest", day(b.at), b.count),
    )

    private const val DAY = 24 * 60 * 60_000L

    /** The playlist [report]'s run wrote to: [job] may write to another one since, on another service too. */
    fun playlist(report: SyncReport, job: SyncJob): PlaylistRef {
        val id = report.targetId?.ifEmpty { null } ?: job.target.playlistId
        return if (report.targetService.isEmpty()) job.target.copy(playlistId = id) else PlaylistRef(report.targetService, id, report.targetName)
    }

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
        if (copy?.whole == true) return Before("r${copy.at}", copy.at, copy.count, exact = copy.unread == 0 && !copy.unsure, unread = copy.unread, unsure = copy.unsure, own = true)
        val unread = copy?.unread ?: 0
        fun none() = copy?.let { Before(null, 0, 0, exact = false, unread = unread) }
        // A report of before 2.6.0 does not say on which service it wrote, and the same id is another playlist on another one: only what its own run kept is surely right.
        if (report.targetService.isEmpty()) return none()
        val versions = PlaylistHistory.head(env, ref.provider, id)?.versions.orEmpty()
            .filter { it.account.isEmpty() || report.targetAccount.isEmpty() || accountMark(it.account) == report.targetAccount }
        // Read by the run itself, before it wrote anything: the first one of its time. Another sync's run cannot be in between: one writer at a time.
        val during = versions.firstOrNull { it.at in report.startedEpoch..(report.startedEpoch + report.durationMs) }?.takeIf { copy == null && it.count == report.targetCount }
        val v = during ?: versions.lastOrNull { it.at < report.startedEpoch }
            ?: return none()
        // An unchanged playlist is not noted again: the version before the run is the one, while all of them are kept.
        val own = during != null || (copy == null && v.count == report.targetCount && now - v.at < 2 * DAY)
        return Before("s${v.at}", v.at, v.count, own && v.unread == 0, if (own) v.unread else unread, own = own)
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
        /** One way, out of this playlist, only adding: the songs put back here go there too. */
        GIVEN,
    }

    /** One card of the list: a sync, both halves of a two-way one, or a whole multi sync. [byItself]: it has a schedule, nobody has to start it. */
    data class Sync(val name: String, val jobs: List<SyncJob>, val effect: Effect) {
        val byItself: Boolean get() = jobs.any { Timing.scheduled(it) }
    }

    /** What [s] would do, in words. */
    fun words(env: Env, s: Sync): String = env.text("undo_next_" + s.effect.name.lowercase(), s.name) + if (s.byItself) "" else " " + env.text("undo_next_hand")

    /** The syncs that are on and have to do with [playlistId] of [provider]. [adds]: whether songs would be put back there; without, one that only takes new songs elsewhere has nothing to take. */
    fun syncs(env: Env, provider: String, playlistId: String, adds: Boolean = true): List<Sync> {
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
                adds -> Effect.GIVEN
                else -> return@mapNotNull null
            }
            jobs.mapTo(seen) { it.id }
            Sync(if (group != null) d.groups.firstOrNull { it.id == group }?.name?.ifBlank { null } ?: j.name else (jobs.firstOrNull { !it.twin } ?: j).name, jobs, effect)
        }
    }

    internal fun whole(d: StoreData, j: SyncJob): List<SyncJob> =
        SharedGroups.sharedSide(j)?.let { Nway.jobsOf(d, it) } ?: d.jobs.filter { it.id == j.id || it.id == j.linkedJobId }

    /**
     * The syncs [ids] are off since [playlist] was put back as it was, at [at]: kept with the syncs themselves, in
     * the one write that turns them off, so that nothing can leave them off without a word ([left]).
     */
    @Serializable
    data class Paused(val ids: Set<String>, val playlist: String, val at: Long)

    /** The restores going on now, in this process: until they end there is nothing to ask. */
    private val going = AtomicInteger()

    internal suspend fun <T> during(work: suspend () -> T): T {
        going.incrementAndGet()
        try { return work() } finally { going.decrementAndGet() }
    }

    /** What to ask about: the syncs that are still off since then, with how many they are as the person counts them. None while a restore runs. */
    fun left(d: StoreData): List<Pair<Paused, Int>> = if (going.get() > 0) emptyList() else d.undoPauses.map { p ->
        p to d.jobs.filter { it.id in p.ids }.distinctBy { j -> SharedGroups.sharedSide(j) ?: listOfNotNull(j.id, j.linkedJobId).min() }.size
    }

    /** One of [left] in words. */
    fun words(env: Env, p: Paused, count: Int): String = env.plural("undo_left_paused", count, count, p.playlist)

    /** "Turn them on" ([on]) or "Leave them off": either way it is not asked again. Every one of [left], or the one of [at]. */
    fun answer(env: Env, on: Boolean, at: Long? = null) = env.store.update { d ->
        val these = d.undoPauses.filter { at == null || it.at == at }
        val ids = if (on) these.flatMapTo(HashSet()) { it.ids } else emptySet()
        d.copy(undoPauses = d.undoPauses - these.toSet(), jobs = if (ids.isEmpty()) d.jobs else d.jobs.map { if (it.id in ids && !it.enabled) it.copy(enabled = true) else it })
    }

    /** A sync that is on again, or gone, is none of [StoreData.undoPauses]. */
    internal fun normalized(d: StoreData): StoreData {
        val off = d.jobs.mapNotNullTo(HashSet()) { j -> j.id.takeIf { !j.enabled } }
        if (d.undoPauses.all { off.containsAll(it.ids) }) return d
        return d.copy(undoPauses = d.undoPauses.map { it.copy(ids = it.ids intersect off) }.filter { it.ids.isNotEmpty() })
    }

    /** Turns [syncs] off, those with a schedule: they start again when the person turns them on. Answers the ids turned off. [playlist]: what is put back, for [left]. */
    fun pause(env: Env, syncs: List<Sync>, playlist: String = ""): Set<String> {
        val ids = syncs.filter { it.byItself }.flatMapTo(HashSet()) { s -> s.jobs.map { it.id } }
        return turned(env, ids, false, playlist)
    }

    /** Those [pause] turned off, on again: nothing was put back after all. */
    fun resume(env: Env, ids: Set<String>) { turned(env, ids, true) }

    private fun turned(env: Env, ids: Set<String>, on: Boolean, playlist: String = ""): Set<String> {
        if (ids.isEmpty()) return ids
        val changed = HashSet<String>()
        env.store.update { d ->
            changed.clear()
            val jobs = d.jobs.map { if (it.id in ids && it.enabled != on) it.copy(enabled = on).also { j -> changed += j.id } else it }
            d.copy(jobs = jobs, undoPauses = if (on || changed.isEmpty()) d.undoPauses else d.undoPauses + Paused(changed.toSet(), playlist, System.currentTimeMillis()))
        }
        return changed
    }
}
