package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import kotlinx.serialization.Serializable

/**
 * Scheduled syncs that began long after their time: the phone held them back. Said by a line in the app when it is
 * opened, never by a notification. Only what the phone itself decided counts: see [due]. No clock and no files of its
 * own (the app's LateWatch keeps them), so it is covered by tests.
 */
object LateRuns {
    /** Less than this is not said: a phone kept offline or off for a night is not one that holds syncs back. */
    const val MIN_LATE_MS = 12 * 3_600_000L
    /** A late start is news for this long. */
    const val NEWS_MS = 7 * 86_400_000L
    /** "Not now": nothing is said again for this long. */
    const val QUIET_MS = 14 * 86_400_000L

    /** [started] 0: not started yet. */
    @Serializable
    data class Late(val jobId: String, val due: Long, val started: Long = 0)

    /** Since when a sync has the schedule it has now ([spec]), as far as this app saw. */
    @Serializable
    data class Armed(val spec: String, val at: Long)

    /** What makes a new count: another timing, turned off and on, moved to the server and back, Wi-Fi only or not. */
    private fun spec(d: StoreData, j: SyncJob) = "${Schedules.specOf(j)} ${watched(d, j)}"

    /**
     * Its runs are left to the phone alone. Not one that is off or by hand, that waits for Wi-Fi by the person's own
     * choice, that the server runs, or that listens to the radio by its own alarm.
     */
    private fun watched(d: StoreData, j: SyncJob) = Timing.scheduled(j) && !j.wifiOnly && j.radio == null && j.id !in d.handedOver

    /** [was] brought up to date with [d]: a sync new here, or with another schedule, counts from [now]. */
    fun armed(was: Map<String, Armed>, d: StoreData, now: Long): Map<String, Armed> = d.jobs.associate { j ->
        val s = spec(d, j)
        j.id to (was[j.id]?.takeIf { it.spec == s && it.at <= now } ?: Armed(s, now))
    }

    /**
     * When [job] should have begun, or null when it is not for the phone to begin it. Not before the phone was on
     * ([boot]), nor before the schedule was set. One that waits for a service's daily limit waits by itself.
     */
    fun due(d: StoreData, job: SyncJob, armed: Map<String, Armed>, boot: Long, now: Long): Long? {
        if (!watched(d, job) || DailyResume.active(d, job.id) != null) return null
        val since = armed[job.id]?.takeIf { it.spec == spec(d, job) }?.at ?: return null
        return Timing.nextRun(job, now)?.let { maxOf(it, since, boot) }
    }

    /** [due] was so long before [at] that it is worth a line; a sync every few days may slip by as much as its interval. */
    fun late(job: SyncJob, due: Long, at: Long): Boolean =
        at - due >= if (Timing.timed(job)) MIN_LATE_MS else maxOf(MIN_LATE_MS, Timing.interval(job) * 60_000L)

    /** The line to show at [now]: a sync still waiting first, else the last late start ([seen]) while it is news and its sync is still there and watched. */
    fun line(d: StoreData, seen: Late?, armed: Map<String, Armed>, running: Set<String>, boot: Long, now: Long): Late? {
        d.jobs.filter { it.id !in running }
            .mapNotNull { j -> due(d, j, armed, boot, now)?.takeIf { late(j, it, now) }?.let { Late(j.id, it) } }
            .minByOrNull { it.due }?.let { return it }
        return seen?.takeIf { s -> now - s.started in 0..NEWS_MS && d.jobs.any { it.id == s.jobId && watched(d, it) } }
    }
}
