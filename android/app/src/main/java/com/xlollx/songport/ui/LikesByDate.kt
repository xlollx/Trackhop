package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.KeptMerge
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.Timing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Under a sync from Liked songs to those of [to]: whether [to] takes the day of a like, and the way that has
 * them by date on any service, a playlist of all the likes, made and started in one tap ([KeptMerge.likesByDate]).
 * [inOrder]: the likes keep their order there (Spotify, only one at a time).
 */
@Composable
internal fun LikesByDate(to: MusicProvider, inOrder: Boolean) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val takes by produceState<Boolean?>(null, to.id) { value = withContext(Dispatchers.IO) { to.takesLikeDates(ctx.env) } }
    var made by rememberSaveable(to.id) { mutableStateOf<String?>(null) }
    var problem by remember(to.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().testTag("likes_by_date")) {
        when (takes) {
            true -> Text(stringResource(R.string.likes_date_taken, to.displayName), style = MaterialTheme.typography.bodyMedium, color = quiet)
            false -> if (inOrder) Text(stringResource(R.string.likes_date_not_taken, to.displayName), style = MaterialTheme.typography.bodyMedium, color = quiet)
            null -> {}
        }
        if (!to.canWrite || !to.canCreatePlaylists) return@Column
        Spacer(Modifier.height(8.dp))
        made?.let { id -> remember(id) { Store.get(ctx).job(id) } }?.let { job ->
            return@Column NoticeBox(title = job.name, text = KeptMerge.likesSaid(ctx.env, job, timingLabel(job)), error = false) {}
        }
        Text(stringResource(R.string.likes_date_make_desc, to.displayName), style = MaterialTheme.typography.bodyMedium, color = quiet)
        FilledTonalButton(enabled = !busy, modifier = Modifier.testTag("likes_by_date_make"), onClick = {
            busy = true; problem = null
            scope.launch {
                try {
                    val job = withContext(Dispatchers.IO) { KeptMerge.likesByDate(app.env, to, "") { Timing.apply(it, KeptMerge.EVERY, null, emptyList()) } }
                    Scheduler.apply(app, job)
                    Scheduler.runNow(app, job.id)
                    made = job.id
                } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.userMessage(ctx) } finally { busy = false }
            }
        }) { Text(stringResource(R.string.recipe_all_likes_title)) }
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}
