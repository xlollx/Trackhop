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
import com.xlollx.songport.chat.ChatDiary
import com.xlollx.songport.chat.ChatToGroup
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * The user's own Telegram chats ([MusicChats]) on the phone: their bots are asked what is new about once
 * an hour, when the app is opened and after every sync; the songs found start the chats' syncs, and the
 * song diary is looked at. Telegram keeps a message for a day only, so this waits for nothing but the
 * network. Without a chat the work does not exist.
 */
class MusicChatWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!MusicChats.active(ctx.env)) { apply(ctx); return Result.success() }
        turn(ctx)
        withContext(Dispatchers.IO) { ChatDiary.run(ctx.env) }
        return Result.success()
    }

    companion object {
        internal const val WORK = "music-chat"
        private const val NOW = "music-chat-now"
        private fun network() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** The hourly reading on or off, in line with the chats. Called again it changes nothing. */
        fun apply(ctx: Context) {
            val wm = WorkManager.getInstance(ctx)
            if (!MusicChats.active(ctx.env)) { wm.cancelUniqueWork(WORK); return }
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<MusicChatWorker>(1, TimeUnit.HOURS).setConstraints(network()).build())
        }

        /** Read now, in the background: the app was opened, or a sync has ended. */
        fun now(ctx: Context) {
            if (!MusicChats.active(ctx.env)) return
            WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<MusicChatWorker>().setConstraints(network()).build())
        }

        /**
         * One turn: what is new in the chats, the syncs it asks for (each a work of its own, as a scheduled
         * run), and the answers. [waitS]: how long a bot may wait for a message to come, while its page is on
         * screen. True when every bot answered.
         */
        suspend fun turn(ctx: Context, waitS: Int = 0): Boolean = withContext(Dispatchers.IO) {
            val env = ctx.env
            var all = true
            for (t in MusicChats.readers(env).values) if (!MusicChats.pollBot(env, t, waitS, force = waitS > 0)) all = false
            // The bot has just answered, so the network is there: they start at once, but one that asks for Wi-Fi waits for it.
            MusicChats.takeRuns(env) { it in SyncState.running.value }.forEach { if (it.wifiOnly) GroupNewsWorker.run(ctx, it.id, true) else Scheduler.runInSequence(ctx, listOf(it.id), key = it.id, scheduled = true) }
            MusicChats.answer(env)
            all
        }

        /** After a run of any sync: what it did with a chat's songs is answered there before the worker ends. */
        suspend fun afterRun(ctx: Context, job: SyncJob, report: SyncReport) {
            if (MusicChats.all(ctx.env).isEmpty()) return
            withContext(Dispatchers.IO) { MusicChats.afterRun(ctx.env, job, report); MusicChats.answer(ctx.env) }
            // The chat feeds a shared playlist: its songs go on to the group now.
            ChatToGroup.onward(ctx.env, job, report).forEach { if (it.wifiOnly) GroupNewsWorker.run(ctx, it.id, true) else Scheduler.runInSequence(ctx, listOf(it.id), key = it.id, scheduled = true) }
            now(ctx)
        }
    }
}
