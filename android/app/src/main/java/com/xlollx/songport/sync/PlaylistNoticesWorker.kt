package com.xlollx.songport.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.xlollx.songport.Notifications
import com.xlollx.songport.platform.env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Once a day, at [PlaylistNotices.HOUR]: the one notice for what happened to the user's playlists
 * ([PlaylistNotices]), whoever found it; songs that play again have theirs, with the question ([PlaysAgain]). With nothing to tell and no playlist kept an eye on ([WatchedPlaylists]) nor folder kept in sync ([FolderSyncs]) the work does not exist.
 */
class PlaylistNoticesWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        // The playlists kept an eye on and the folders kept in sync are looked at first: what they have new is in the same notice.
        withContext(Dispatchers.IO) { Scheduler.startMade(ctx, DailyLook.run(ctx.env), scheduled = true); tell(ctx) }
        apply(ctx)
        return Result.success()
    }

    companion object {
        internal const val WORK = "playlist-notices"
        private const val MAX_ASKED = 3
        private const val MORNING = "playlist-notices-morning"

        /** What is not told yet, told: at night it waits for the morning (a day's work can be held back for hours by Android). */
        internal fun tell(ctx: Context, now: Long = System.currentTimeMillis()) {
            val news = PlaylistNotices.untold(ctx.env, now).ifEmpty { return }
            if (PlaylistNotices.night(now)) {
                val req = OneTimeWorkRequestBuilder<PlaylistNoticesWorker>()
                    .setInitialDelay(PlaylistNotices.nextTelling(now) - now, TimeUnit.MILLISECONDS).build()
                WorkManager.getInstance(ctx).enqueueUniqueWork(MORNING, ExistingWorkPolicy.REPLACE, req)
                return
            }
            // What is asked has a notification of its own, with its answers on it: a few playlists, the others in the one notice.
            val asked = news.filter { it.kind == PlaylistNotices.Kind.AGAIN && it.news.any(PlaysAgain::asks) }.take(MAX_ASKED)
            asked.forEach { Notifications.playsAgain(ctx, it) }
            PlaylistNotices.notice(ctx.env, news - asked.toSet())?.let { Notifications.playlistNews(ctx, it) }
            PlaylistNotices.markTold(ctx.env, news.map { it.id })
        }

        /** There is something to do every day. */
        private fun needed(ctx: Context): Boolean = PlaylistNotices.untold(ctx.env).isNotEmpty() || DailyLook.has(ctx.env)

        /** The daily work on or off, in line with what there is to tell. Called again it changes nothing. Reads a file: not on the main thread. */
        fun apply(ctx: Context) {
            val wm = WorkManager.getInstance(ctx)
            if (!needed(ctx)) { wm.cancelUniqueWork(WORK); return }
            val now = System.currentTimeMillis()
            val req = PeriodicWorkRequestBuilder<PlaylistNoticesWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(PlaylistNotices.nextTelling(now) - now, TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
