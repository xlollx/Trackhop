package com.xlollx.songport.sync

import com.xlollx.songport.providers.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xlollx.songport.Notifications

/**
 * Pausa, ripresa e interruzione dai pulsanti della notifica di avanzamento: di una sync, o di
 * tutte quelle in corso ([Notifications.ALL_JOBS], "Pause all" / "Stop all").
 */
class SyncControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val jobId = intent.getStringExtra(EXTRA_JOB) ?: return
        if (intent.action == ACTION_FOLLOWS) return turnOnFollows(context, jobId)
        val all = jobId == Notifications.ALL_JOBS
        when (intent.action) {
            ACTION_PAUSE -> if (all) SyncState.pauseAll() else each(context, setOf(jobId), SyncState::pauseGroup, SyncState::pause)
            ACTION_RESUME -> if (all) SyncState.resumeAll() else each(context, setOf(jobId), SyncState::resumeGroup, SyncState::resume)
            ACTION_STOP -> each(context, if (all) SyncState.running.value.keys else setOf(jobId), { group, _ -> Scheduler.stopGroup(context, group) }, SyncState::stop, between = all)
        }
        SyncNotice.refresh(context)
    }

    /**
     * [jobIds], each multi sync among them as one ([group], with the ids of all its syncs), the others one by one
     * ([single]): a sync of a multi sync is paused, resumed and stopped with the whole of it, as on its card. By the
     * time the button's tap arrives that sync can be over and the next one at work. [between]: the multi syncs between
     * two of their syncs too.
     */
    private fun each(context: Context, jobIds: Collection<String>, group: (String, List<String>) -> Unit, single: (String) -> Unit, between: Boolean = false) {
        val d = com.xlollx.songport.data.Store.get(context).data
        val multi = d.groups.filter { com.xlollx.songport.shared.Nway.isGroup(it) }.mapTo(HashSet()) { it.id }
        val groupOf = d.jobs.associate { it.id to com.xlollx.songport.shared.SharedGroups.sharedSide(it)?.takeIf { g -> g in multi } }
        val groups = jobIds.mapNotNullTo(LinkedHashSet()) { groupOf[it] }
        if (between) SyncState.batches.value.values.mapNotNullTo(groups) { b -> b.group?.takeIf { it in multi } }
        groups.forEach { g -> group(g, groupOf.filterValues { it == g }.keys.toList()) }
        jobIds.filter { groupOf[it] == null }.forEach(single)
    }

    /** The "Removals waiting" notification's button: this sync follows its source's new versions from now on. */
    private fun turnOnFollows(context: Context, jobId: String) {
        val store = com.xlollx.songport.data.Store.get(context)
        val job = store.job(jobId) ?: return
        if (job.mirrorRemovals && !job.archive) store.upsertJob(job.copy(followsChanges = true))
        androidx.core.app.NotificationManagerCompat.from(context).cancel(jobId.hashCode())
        android.widget.Toast.makeText(context, context.getString(com.xlollx.songport.R.string.preview_follows_done), android.widget.Toast.LENGTH_LONG).show()
    }

    companion object {
        const val ACTION_FOLLOWS = "com.xlollx.songport.sync.FOLLOWS"

        const val ACTION_PAUSE = "com.xlollx.songport.sync.PAUSE"
        const val ACTION_RESUME = "com.xlollx.songport.sync.RESUME"
        const val ACTION_STOP = "com.xlollx.songport.sync.STOP"
        const val EXTRA_JOB = "job"
    }
}
