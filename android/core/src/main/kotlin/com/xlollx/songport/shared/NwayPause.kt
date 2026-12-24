package com.xlollx.songport.shared

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.SyncState

/**
 * Pause on a multi sync: the whole of that run. On the phone each sync of a scheduled multi sync has a work of its
 * own, woken within a quarter of an hour of the others ([NwayStop.ROUND_MS]): one that wakes while the run is paused
 * belongs to it and starts paused, whether or not the one paused first is still at work. In memory, as every pause.
 */
object NwayPause {
    /** The multi syncs paused while their schedule ran them, and until when a start by it belongs to that run. */
    private val until = HashMap<String, Long>()

    fun pause(env: Env, groupId: String, now: Long = System.currentTimeMillis()) = SyncState.turn {
        val jobs = ids(env.store.data, groupId)
        if (jobs.any { SyncState.startedBySchedule(it) }) until[groupId] = now + NwayStop.ROUND_MS
        SyncState.pauseGroup(groupId, jobs)
    }

    fun resume(env: Env, groupId: String) = SyncState.turn {
        until.remove(groupId)
        SyncState.resumeGroup(groupId, ids(env.store.data, groupId))
    }

    /** "Pause all": every sync at work, and each multi sync at work whole. */
    fun pauseAll(env: Env, now: Long = System.currentTimeMillis()) = SyncState.turn {
        Nway.groups(env).forEach { pause(env, it.id, now) }
        SyncState.pauseAll()
    }

    fun resumeAll() = SyncState.turn { until.clear(); SyncState.resumeAll() }

    /** The run of [groupId] was stopped: nothing of it is paused any more. */
    internal fun over(groupId: String) { SyncState.turn { until.remove(groupId) } }

    /** True when [job], started by its schedule at [now], belongs to a run of its multi sync that is paused: it starts paused. */
    fun holds(d: StoreData, job: SyncJob, now: Long): Boolean = SyncState.turn {
        val group = SharedGroups.sharedSide(job) ?: return@turn false
        val atWork = ids(d, group).filter { it != job.id && it in SyncState.running.value }
        // One of them resumed is the run resumed.
        if (atWork.isNotEmpty()) atWork.all { SyncState.isPaused(it) } else now < (until[group] ?: 0)
    }

    private fun ids(d: StoreData, groupId: String) = Nway.jobsOf(d, groupId).map { it.id }
}
