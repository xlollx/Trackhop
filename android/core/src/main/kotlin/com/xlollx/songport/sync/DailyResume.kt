package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import kotlinx.serialization.Serializable

/**
 * A sync stopped by a quota of the day (YouTube's: [com.xlollx.songport.model.DailyLimit]) goes on by
 * itself once the quota renews, day after day until the copy is done. The plan is one entry per sync in
 * the store ([StoreData.dailyResume]), written in the same step as the run's report ([FileStore.addReport]):
 * a restart of the phone or of the server loses nothing. The app (WorkManager) and the server (the minute
 * loop) only ask here what to do and when. No clock of its own: covered by tests.
 *
 * It is not a schedule: a sync that is manual only stays so, and its plan goes with the run that finishes
 * the copy. While a sync waits for the quota its own schedule waits with it (each run would only read the
 * lists again to be refused), so there is one run at the renewal, never two.
 */
object DailyResume {
    /** How long after the renewal the first sync goes on, with a key of the person's own. */
    const val DELAY_MS = 10 * 60_000L
    /** With the key built into the app, up to this much later ([delay]): everybody without a key of their own uses it. */
    const val SPREAD_MS = 90 * 60_000L
    /** Syncs waiting for the same quota start this far apart, the one stopped first before the others. */
    const val GAP_MS = 15 * 60_000L
    /** Another sync is using the quota, or there was no network: asked again after this long. */
    const val RETRY_MS = 15 * 60_000L
    /** Continuations that failed for another reason, one a day, before the person is left to look at it. */
    const val MAX_FAILURES = 3

    @Serializable
    data class Plan(
        /** The service whose quota ran out ("youtube"). */
        val service: String,
        /** When the sync goes on (epoch ms). */
        val at: Long,
        /** When it was first stopped (epoch ms): the order between syncs that wait for the same quota. */
        val since: Long,
        /** The two playlists it was copying ([route]): with another one chosen since, it is another copy and does not start by itself. */
        val route: String,
        /** The person said not to go on by itself: kept until the copy is done or they turn it on again. */
        val off: Boolean = false,
        val failures: Int = 0,
        /** The song to ask for before any list is read ([com.xlollx.songport.model.DailyStop.next]). */
        val next: Track? = null,
    )

    /**
     * How long after the renewal [jobId] goes on. On the key built into the app, the moment is each sync's
     * own, always the same: from its id, random and different on every phone, so nothing is stored or sent
     * for it. Together, everybody's syncs would only refuse each other.
     */
    private fun delay(d: StoreData, jobId: String, service: String): Long =
        if (BuildDefaults.shared && d.settings.clientIds[service].isNullOrBlank()) DELAY_MS + Math.floorMod(jobId.hashCode().toLong(), SPREAD_MS) else DELAY_MS

    /** The connector whichever its account ("youtube@2" is "youtube"): they share the quota. Not the service: another way to the same one has none. */
    internal fun connector(providerId: String) = providerId.substringBefore('@')

    private fun route(job: SyncJob) =
        FileStore.sideKey(job.source.provider, job.source.playlistId) + ">" + FileStore.sideKey(job.target.provider, job.target.playlistId)

    private fun runsHere(d: StoreData, job: SyncJob) = job.enabled && job.id !in d.handedOver

    /** The plan [jobId] goes on by, or null: none, turned off, or the sync is paused, gone, on the server or another copy now. */
    fun active(d: StoreData, jobId: String): Plan? {
        val plan = d.dailyResume[jobId]?.takeIf { !it.off } ?: return null
        val job = d.jobs.firstOrNull { it.id == jobId } ?: return null
        return plan.takeIf { runsHere(d, job) && it.route == route(job) }
    }

    /** What the card, the page and the API say of a sync the quota stopped: whether it goes on by itself, and when. */
    data class State(val on: Boolean, val at: Long, val service: String)

    /** Null when the quota did not stop [job]'s last run, or it is one that does not run here (paused, on the server). */
    fun state(d: StoreData, job: SyncJob): State? {
        active(d, job.id)?.let { return State(true, it.at, it.service) }
        if (!runsHere(d, job)) return null
        d.dailyResume[job.id]?.takeIf { it.route == route(job) }?.let { return State(false, it.at, it.service) }
        val service = FileStore.listedReport(d, job)?.let { stoppedBy(it, job) } ?: return null
        return State(false, 0, service)
    }

    /**
     * The service whose quota of the day stopped [r], or null. A report from before 2.5 says it in its note
     * alone, in the language of then: the search can have stopped early for anything else.
     */
    private fun stoppedBy(r: SyncReport, job: SyncJob): String? =
        r.dailyStop?.service ?: YOUTUBE.takeIf { r.searchInterrupted && connector(job.target.provider) == YOUTUBE && r.notes.any(::saysDailyLimit) }

    /** The note of 2.4.x about YouTube's daily limit says who sets it, Google, in every language; the one of a search cut short does not. */
    internal fun saysDailyLimit(note: String): Boolean = "YouTube" in note && "Google" in note

    /** The plans once [report] is in [d]: made, moved to the next day, or gone with the copy done. */
    fun after(d: StoreData, report: SyncReport): Map<String, Plan> {
        val plans = d.dailyResume
        if (report.partial || report.stopped) return plans
        val job = d.jobs.firstOrNull { it.id == report.jobId } ?: return plans
        val end = report.startedEpoch + report.durationMs
        val old = plans[job.id]?.takeIf { it.route == route(job) }
        val stop = report.dailyStop
        if (stop != null) {
            // Refused before it did anything: neither a failure nor the end of a row of them.
            val failures = old?.failures?.takeIf { report.skipped || !report.ok } ?: 0
            val plan = Plan(stop.service, stop.renews + delay(d, job.id, stop.service), old?.since ?: end, route(job), off = old?.off ?: false, failures = failures, next = stop.next ?: old?.next)
            return inTurn(d, plans + (job.id to plan), stop.service, stop.renews)
        }
        if (old == null) return plans - job.id
        fun later(at: Long, failures: Int = old.failures) = plans + (job.id to old.copy(at = maxOf(old.at, at), failures = failures))
        return when {
            // Another device was writing there, or nothing was read: nothing learnt, asked again shortly.
            report.skipped -> later(end + RETRY_MS)
            report.netError != null -> later(end + RETRY_MS)
            report.ok && !report.unfinished -> plans - job.id
            // Waits for the person's answer (the target far smaller, no copy of it): not for a new day.
            report.targetShrunkFrom > 0 || report.copyFailed -> plans - job.id
            // Before its time, a run by hand that failed changes nothing.
            old.off || old.at > end -> plans
            old.failures + 1 >= MAX_FAILURES -> plans - job.id
            else -> later(QuotaMeter.renewal(end) + delay(d, job.id, old.service), old.failures + 1)
        }
    }

    /** [service]'s quota is out until [renews]: every sync waiting for it moves after that, one after the other, the first stopped first, at its own moment ([delay]). */
    private fun inTurn(d: StoreData, plans: Map<String, Plan>, service: String, renews: Long): Map<String, Plan> {
        val with = d.copy(dailyResume = plans)
        val waiting = plans.entries.filter { it.value.service == service && active(with, it.key) != null }.sortedBy { it.value.since }
        val at = renews + delay(d, (waiting.firstOrNull() ?: return plans).key, service)
        return plans + waiting.mapIndexed { i, (id, p) -> id to p.copy(at = at + i * GAP_MS) }
    }

    /** What to do with [Turn.jobId]'s continuation at a given moment. */
    sealed interface Turn {
        /** Its time, and nobody is using the quota. */
        object Run : Turn
        /** Not before [at]. */
        data class Wait(val at: Long) : Turn
        /** Nothing to go on with: done meanwhile, turned off, paused, deleted or on the server. */
        object None : Turn
    }

    /** [running]: the syncs running now, whoever started them. Two never use the same quota at once. */
    fun turn(d: StoreData, jobId: String, now: Long, running: Set<String>): Turn {
        val plan = active(d, jobId) ?: return Turn.None
        if (now < plan.at) return Turn.Wait(plan.at)
        val busy = d.jobs.any { it.id in running && plan.service in setOf(connector(it.source.provider), connector(it.target.provider)) }
        return if (busy) Turn.Wait(now + RETRY_MS) else Turn.Run
    }

    /** The syncs whose continuation is due at [now], the one stopped first before the others. */
    fun due(d: StoreData, now: Long): List<SyncJob> =
        d.jobs.mapNotNull { j -> active(d, j.id)?.takeIf { now >= it.at }?.let { j to it.since } }.sortedBy { it.second }.map { it.first }

    /** When [job] runs next by itself: its continuation, which its schedule waits for, else its schedule. */
    fun nextRun(d: StoreData, job: SyncJob, now: Long): Long? = active(d, job.id)?.at ?: Timing.nextRun(job, now)

    /**
     * The person's choice for a sync the quota stopped: to go on by itself, or not. Turned on after the
     * renewal it goes on at once. A sync the quota did not stop stays as it is.
     */
    fun set(d: StoreData, jobId: String, on: Boolean): StoreData {
        val job = d.jobs.firstOrNull { it.id == jobId } ?: return d
        val report = FileStore.listedReport(d, job) ?: return d
        val old = d.dailyResume[jobId]?.takeIf { it.route == route(job) }
        val service = old?.service ?: stoppedBy(report, job) ?: return d
        val end = report.startedEpoch + report.durationMs
        // Its time may be past already: it then goes on at once.
        val at = old?.at ?: ((report.dailyStop?.renews ?: QuotaMeter.renewal(end)) + delay(d, jobId, service))
        return d.copy(dailyResume = d.dailyResume + (jobId to Plan(service, at, old?.since ?: end, route(job), off = !on, next = old?.next ?: report.dailyStop?.next)))
    }

    /** The person stopped a run of [jobId]: it does not start again by itself. */
    fun stopped(d: StoreData, jobId: String): StoreData =
        d.dailyResume[jobId]?.takeIf { !it.off }?.let { d.copy(dailyResume = d.dailyResume + (jobId to it.copy(off = true))) } ?: d

    /** A run of [jobId] ended without a report (an error of the program itself): asked again at [at], not at once. */
    fun postponed(d: StoreData, jobId: String, at: Long): StoreData =
        d.dailyResume[jobId]?.takeIf { it.at < at }?.let { d.copy(dailyResume = d.dailyResume + (jobId to it.copy(at = at))) } ?: d

    internal const val YOUTUBE = "youtube"
}
