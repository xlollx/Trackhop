package com.xlollx.songport.shared

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.Timing
import java.util.UUID

/**
 * Stop on a multi sync: the whole of that run. Its syncs at work stop as a single one does (at their next
 * step, what is written stays) and none of the waiting ones starts. The ones that never started are in the
 * history as stopped ([SyncReport.stopped]), not failed, and nobody is notified of them. Nothing is
 * switched off: the next run, by hand or by the schedule, goes on as usual.
 */
object NwayStop {
    /**
     * On the phone each sync of a multi sync has a work of its own, woken within a quarter of an hour of the
     * others: those due this soon belong to the scheduled run being stopped. Half the shortest interval.
     */
    const val ROUND_MS = 30 * 60_000L
    /** Of a run by hand only a schedule firing at the same moment is stopped with it: one due later is the next run. */
    const val MOMENT_MS = 60_000L

    /** Stops the run under way of the multi sync [groupId]; answers its syncs that will not start, empty when nothing runs. [roundMs]: [ROUND_MS]. */
    fun stop(env: Env, groupId: String, now: Long = System.currentTimeMillis(), roundMs: Long = ROUND_MS): List<String> = SyncState.turn {
        val jobs = Nway.jobsOf(env.store.data, groupId)
        val byItself = jobs.any { SyncState.startedBySchedule(it.id) }
        val s = SyncState.stopGroup(groupId, jobs.map { it.id })
        val batch = s.order.isNotEmpty()
        NwayPause.over(groupId)
        if (s.running.isEmpty() && !batch) return@turn emptyList()
        val round = now + if (byItself) roundMs else minOf(roundMs, MOMENT_MS)
        // Due now by the schedule and not started yet: the same run, whoever would start them.
        val due = if (batch || byItself) jobs.filter { it.id !in s.running && it.id !in s.order && Timing.isDue(it, round) }.map { it.id } else emptyList()
        val never = s.neverStarted + due
        for (job in jobs) if (job.id in never) {
            env.store.addReport(SyncReport(UUID.randomUUID().toString(), job.id, job.name, now, 0, stopped = true, roundEnds = round))
        }
        // What waits for the day's limit to renew does not come back by itself: all of the run, or the one sync run alone.
        val whole = if (batch || byItself) jobs.map { it.id } else s.running
        env.store.update { d -> whole.fold(d) { all, id -> DailyResume.stopped(all, id) } }
        env.log("sync", "stopped by the person: group=$groupId running=${s.running.size} not started=${never.size}")
        never
    }

    /**
     * True when a start of [job] by its interval at [now] belongs to a run of its multi sync the person has just
     * stopped. One at a time of day is asked first whether it is due (Timing.isDue), and that turn has passed.
     */
    fun holds(d: StoreData, job: SyncJob, now: Long): Boolean =
        d.reports.firstOrNull { it.jobId == job.id }?.let { it.stopped && !Timing.timed(job) && now in it.startedEpoch until it.roundEnds } == true
}
