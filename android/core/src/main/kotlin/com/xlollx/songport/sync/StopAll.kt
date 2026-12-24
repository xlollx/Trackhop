package com.xlollx.songport.sync

import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.Env
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayStop
import java.util.UUID

/**
 * "Stop all" means all: the syncs at work stop as a single one does (at their next step, what is written
 * stays), and the ones that wait their turn never start, those of a "Sync all" or a batch transfer as those
 * of a multi sync ([NwayStop]). Nothing is switched off: the next run, by hand or by the schedule, goes on
 * as usual.
 */
object StopAll {
    /** Answers the syncs that will not start; empty when none waited. [roundMs]: [NwayStop.stop]'s. */
    fun stop(env: Env, now: Long = System.currentTimeMillis(), roundMs: Long = NwayStop.ROUND_MS): List<String> = SyncState.turn {
        val multi = Nway.groups(env).flatMap { NwayStop.stop(env, it.id, now, roundMs) }
        val s = SyncState.stopAll()
        neverStarted(env, s.neverStarted, now)
        if (s.running.isNotEmpty() || s.neverStarted.isNotEmpty() || multi.isNotEmpty())
            env.log("sync", "stopped by the person: all, running=${s.running.size} not started=${s.neverStarted.size + multi.size}")
        multi + s.neverStarted
    }

    /**
     * The syncs [ids], stopped before they began, in the history as stopped ([SyncReport.stopped]), not failed. One
     * that was to go on after the day's limit does not come back by itself, as one stopped at work.
     */
    fun neverStarted(env: Env, ids: Collection<String>, now: Long = System.currentTimeMillis()) {
        for (job in ids.mapNotNull { env.store.job(it) }) {
            env.store.addReport(SyncReport(UUID.randomUUID().toString(), job.id, job.name, now, 0, stopped = true))
            env.store.update { DailyResume.stopped(it, job.id) }
        }
    }
}
