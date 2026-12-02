package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.SyncJob

/**
 * "N new songs missing on <server>": what a run that made the Missing on my server list grow tells
 * the user, as the server's `wanted.added` webhook does. One notice per run, for the entries that
 * run's sync put on the list for the first time ([Wanted.refresh] returns them; the first look ever
 * and tracks that only another device sent are never news).
 */
object WantedNotice {
    /** [count] new songs, missing on the server [job] syncs to; the notice opens the list on that sync ([syncId]). */
    data class Notice(val count: Int, val syncId: String, val serverProvider: String)

    /** The notice for [job]'s run, or null when it added nothing to the list. [added]: what [Wanted.refresh] found new. */
    fun of(job: SyncJob, added: List<Wanted.Want>): Notice? {
        if (!Wanted.isServer(job.target.provider)) return null
        val mine = added.count { w -> w.syncs.any { it.syncId == job.id } }
        return if (mine > 0) Notice(mine, job.id, job.target.provider) else null
    }

    /** Whether it is told: its own switch and the general notifications are on, and the run was not one the user started and watched. */
    fun enabled(s: Settings, scheduled: Boolean): Boolean = s.notifyOnSync && s.notifyWanted && scheduled
}
