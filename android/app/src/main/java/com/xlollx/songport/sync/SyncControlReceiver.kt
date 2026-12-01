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
        val jobs = if (jobId == Notifications.ALL_JOBS) SyncState.running.value.keys else setOf(jobId)
        when (intent.action) {
            ACTION_PAUSE -> jobs.forEach { SyncState.pause(it) }
            ACTION_RESUME -> (if (jobId == Notifications.ALL_JOBS) SyncState.paused.value else jobs).forEach { SyncState.resume(it) }
            ACTION_STOP -> jobs.forEach { SyncState.stop(it) }
        }
        SyncNotice.refresh(context)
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
