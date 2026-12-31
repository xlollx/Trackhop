package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.KeptFolder
import com.xlollx.songport.sync.PlaylistFolders
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.WholeAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * All of [from] to [to] ([WholeAccount]): how many playlists and songs, about how long, and the ways, before anything is made.
 * [onStarted] gets what to say.
 */
@Composable
internal fun WholeAccountSheet(from: MusicProvider, to: MusicProvider, schedule: Schedule, onClose: () -> Unit, onStarted: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<Result<WholeAccount.Plan>?>(null) }
    var removals by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val ways = remember { FolderWays(to) }
    // Kept is every day, where Manual was chosen.
    val every = if (schedule == Schedule.MANUAL) Schedule.DAILY else schedule
    LaunchedEffect(Unit) {
        plan = try { Result.success(withContext(Dispatchers.IO) { WholeAccount.plan(ctx.env, from, to) }) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    }
    val p = plan?.getOrNull()
    SheetDialog(
        onDismissRequest = onClose, modifier = Modifier.testTag("whole_sheet"),
        title = { Text(stringResource(R.string.whole_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.transfer_confirm_route, from.label(ctx), to.label(ctx)), style = MaterialTheme.typography.titleSmall)
                val failed = plan?.exceptionOrNull()
                when {
                    failed != null -> Text(failed.userMessage(ctx), color = MaterialTheme.colorScheme.error)
                    p == null -> { Text(stringResource(R.string.loading)); WorkBar(null, Modifier.fillMaxWidth()) }
                    else -> {
                        if (p.empty) Text(stringResource(R.string.whole_nothing))
                        if (p.playlists.isNotEmpty()) Text(
                            pluralStringResource(R.plurals.collection_playlists_n, p.playlists.size, p.playlists.size) + " \u00b7 " + pluralStringResource(R.plurals.library_songs, p.songs, "%,d".format(p.songs)),
                            Modifier.testTag("whole_sum"), style = MaterialTheme.typography.titleMedium,
                        )
                        if (p.library.isNotEmpty()) Text(stringResource(R.string.whole_also, p.library.joinToString(", ") { it.name }))
                        if (!p.empty) Text(stringResource(R.string.whole_time, WholeAccount.words(ctx.env, p.ms)))
                        if (p.had > 0) Text(pluralStringResource(R.plurals.whole_had, p.had, p.had), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.editor_schedule) + ": " + scheduleLabel(every).let { if (every != schedule) stringResource(R.string.schedule_needed, it) else it })
                        p.playlists.firstOrNull { it.folders.isNotEmpty() }?.let { FolderWaysTicks(ways, to, it, whole = false) }
                        if (to.canRemoveTracks) Tick("whole_removals", stringResource(R.string.whole_removals), stringResource(R.string.whole_removals_desc), removals) { removals = it }
                    }
                }
            }
        },
        confirmButton = {
            MainButton(enabled = p != null && !busy, onClick = {
                busy = true
                scope.launch {
                    val made = withContext(Dispatchers.IO) { WholeAccount.start(ctx.env, from, to, p!!, every, ways.placing, removals) }
                    if (made != null) Scheduler.startMade(ctx.applicationContext, made.second)
                    onStarted(if (made == null) ctx.getString(R.string.folder_full, FolderSyncs.MAX) else ctx.getString(R.string.whole_started))
                }
            }, modifier = Modifier.testTag("whole_start")) { Text(stringResource(R.string.whole_start)) }
        },
        dismissButton = { QuietButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Takes [k] back in the app's own scope ([FolderRun]): the copies are read and saved before they are deleted, which goes on if the page is left. */
private fun takeBack(ctx: Context, k: KeptFolder, copies: Boolean) = FolderRun.run.start {
    val app = ctx.applicationContext
    val t = WholeAccount.takeBack(app.env, k.id, copies) { app.getString(R.string.twins_deleted_copy, it) }
    if (t.syncs.isNotEmpty()) ManyChange.problem(app, ManyChange.delete(app, t.syncs))?.let { return@start it }
    WholeAccount.words(app.env, t)
}

/** Stop alone, or stop and take it all back: both here. [onStop] stops. */
@Composable
internal fun WholeStopSheet(k: KeptFolder, onClose: () -> Unit, onStop: () -> Unit) {
    val ctx = LocalContext.current
    val n = remember(k) { WholeAccount.syncs(ctx.env, k).size }
    val stay = remember(k) { WholeAccount.words(ctx.env, WholeAccount.staying(ctx.env, k)) }
    var copies by remember { mutableStateOf(false) }
    val to = Providers.byId(k.target)
    SheetDialog(
        onDismissRequest = onClose, modifier = Modifier.testTag("whole_stop"),
        title = { Text(stringResource(R.string.whole_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.whole_stop_desc))
                Text(stringResource(R.string.whole_take_back), style = MaterialTheme.typography.titleSmall)
                Text(pluralStringResource(R.plurals.whole_take_back_desc, n, n))
                if (to?.canDeletePlaylists == true) Tick("whole_copies", stringResource(R.string.whole_copies), (listOf(stringResource(R.string.whole_copies_desc)) + stay).joinToString("\n"), copies) { copies = it }
            }
        },
        // Stopping is the safe way: filled. Taking it back deletes: red words, as on the page.
        confirmButton = { MainButton(onClick = { onClose(); onStop() }, modifier = Modifier.testTag("whole_stop_only")) { Text(stringResource(R.string.folder_stop)) } },
        dismissButton = { QuietButton(onClick = { onClose(); takeBack(ctx, k, copies) }, modifier = Modifier.testTag("whole_back"), danger = true) { Text(stringResource(R.string.whole_take_back)) } },
    )
}
