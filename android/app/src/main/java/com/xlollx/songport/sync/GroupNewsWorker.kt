package com.xlollx.songport.sync

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.GroupNews
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * The hourly look for new songs of the shared playlists ([GroupNews]): one small request per group,
 * with the network and a battery not low. Without such a group the work does not exist.
 */
class GroupNewsWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (GroupNews.wanted(Store.get(ctx).data).isEmpty()) { apply(ctx); return Result.success() }
        val metered = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false
        val due = withContext(Dispatchers.IO) { GroupNews.due(ctx.env) { !it.wifiOnly || !metered } }
        due.forEach { run(ctx, it.id, it.wifiOnly) }
        return Result.success()
    }

    companion object {
        internal const val WORK = "group-news"

        /** The look on or off, in line with the groups and their syncs. Called again it changes nothing. */
        fun apply(ctx: Context) {
            val wm = WorkManager.getInstance(ctx)
            val d = Store.get(ctx).data
            // A group just made has not run yet: its look starts now all the same.
            val any = GroupNews.wanted(d.copy(jobs = d.jobs.map { it.copy(lastRunEpoch = maxOf(1, it.lastRunEpoch)) })).isNotEmpty()
            if (!any) { wm.cancelUniqueWork(WORK); return }
            val req = PeriodicWorkRequestBuilder<GroupNewsWorker>(GroupNews.EVERY_MINUTES, TimeUnit.MINUTES)
                .setInitialDelay(GroupNews.EVERY_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** As a scheduled run of that sync: its checks on removals, its notices, the day's limit. */
        internal fun run(ctx: Context, jobId: String, wifiOnly: Boolean) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .setInputData(workDataOf(SyncWorker.KEY_JOB to jobId, SyncWorker.KEY_SCHEDULED to true))
                .addTag("sync")
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("run-$jobId", ExistingWorkPolicy.KEEP, req)
        }
    }
}
