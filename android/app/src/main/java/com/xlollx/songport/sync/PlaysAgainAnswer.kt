package com.xlollx.songport.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xlollx.songport.Notifications
import com.xlollx.songport.net.NetError
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.label
import com.xlollx.songport.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** The "Yes" and "No" of the notification about songs that play again ([Notifications.playsAgain]), for the very songs it named. */
class PlaysAgainAnswer : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val provider = intent.getStringExtra(PROVIDER) ?: return
        val playlist = intent.getStringExtra(PLAYLIST) ?: return
        val ids = intent.getStringArrayExtra(SONGS)?.toList().orEmpty().ifEmpty { return }
        Notifications.againAnswered(context, provider, playlist)
        val app = context.applicationContext
        if (intent.action == YES) return PlaysAgainWorker.start(app, provider, playlist, intent.getStringExtra(NAME).orEmpty(), ids)
        val pending = goAsync()
        Thread { try { PlaysAgain.no(app.env, provider, playlist, ids) } finally { pending?.finish() } }.start()
    }

    companion object {
        const val YES = "com.xlollx.songport.sync.AGAIN_YES"
        const val NO = "com.xlollx.songport.sync.AGAIN_NO"
        internal const val PROVIDER = "provider"
        internal const val PLAYLIST = "playlist"
        internal const val NAME = "name"
        internal const val SONGS = "songs"

        /** Its address makes each playlist's answers intents of their own. */
        internal fun intent(ctx: Context, action: String, provider: String, playlistId: String, name: String, ids: List<String>): Intent =
            Intent(ctx, PlaysAgainAnswer::class.java).setAction(action).setData(Uri.fromParts("trackhop-again", "$provider/$playlistId", null))
                .putExtra(PROVIDER, provider).putExtra(PLAYLIST, playlistId).putExtra(NAME, name).putExtra(SONGS, ids.toTypedArray())
    }
}

/** A yes given on the notification: the playlist is changed once there is a connection, and what came of it is said in the notification's place. */
class PlaysAgainWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val id = inputData.getString(PlaysAgainAnswer.PROVIDER) ?: return Result.success()
        val playlist = inputData.getString(PlaysAgainAnswer.PLAYLIST) ?: return Result.success()
        val songs = inputData.getStringArray(PlaysAgainAnswer.SONGS)?.toList().orEmpty()
        return if (answer(ctx, id, playlist, inputData.getString(PlaysAgainAnswer.NAME).orEmpty(), songs, again = runAttemptCount < TRIES - 1)) Result.success() else Result.retry()
    }

    companion object {
        private const val TRIES = 3

        /** False: no network, to be tried [again]. */
        internal suspend fun answer(ctx: Context, id: String, playlist: String, name: String, songs: List<String>, again: Boolean): Boolean {
            val provider = Providers.byId(id) ?: return true
            val text = try {
                withContext(Dispatchers.IO) { PlaysAgain.yes(ctx.env, provider, playlist, songs) }.words(ctx.env, provider.label(ctx)) { it.userMessage(ctx) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (NetError.isNetwork(e) && again) return false
                e.userMessage(ctx)
            }
            Notifications.playsAgainDone(ctx, id, playlist, name, text)
            return true
        }

        internal fun start(ctx: Context, provider: String, playlistId: String, name: String, ids: List<String>) {
            val req = OneTimeWorkRequestBuilder<PlaysAgainWorker>()
                .setInputData(workDataOf(PlaysAgainAnswer.PROVIDER to provider, PlaysAgainAnswer.PLAYLIST to playlistId, PlaysAgainAnswer.NAME to name, PlaysAgainAnswer.SONGS to ids.toTypedArray()))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("plays-again-$provider-$playlistId", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}
