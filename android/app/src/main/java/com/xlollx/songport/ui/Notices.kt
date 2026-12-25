package com.xlollx.songport.ui

import android.content.Context
import android.content.Intent
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Progress
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.label
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.AppTasks
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.Tools
import com.xlollx.songport.sync.Unfinished
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** A notice in the colours of something that went wrong, with its buttons under the text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoticeBox(title: String?, text: String, error: Boolean, buttons: @Composable () -> Unit) {
    val ground = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val ink = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(ground).padding(14.dp)) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ink)
            Spacer(Modifier.height(4.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = ink)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { buttons() }
    }
}

/**
 * The state could not be written (a full phone): what is on the screen is kept only until the app closes. On the Syncs
 * tab and at the top of Settings until a write succeeds; the store tries again by itself (FileStore).
 */
@Composable
fun UnsavedNotice(store: Store) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val unsaved by store.unsaved.collectAsState()
    var busy by remember { mutableStateOf(false) }
    if (unsaved == null) return
    NoticeBox(title = stringResource(R.string.store_unsaved_title), text = stringResource(R.string.store_unsaved_text), error = true) {
        Button(onClick = { freeUpSpace(ctx) }) { Text(stringResource(R.string.store_unsaved_free)) }
        TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch { withContext(Dispatchers.IO) { store.flush() }; busy = false }
        }) { Text(stringResource(R.string.net_try_again)) }
    }
}

/** The phone's own page to free space, or its storage settings where there is none. */
private fun freeUpSpace(ctx: Context) {
    listOf(StorageManager.ACTION_MANAGE_STORAGE, Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
        .any { page -> runCatching { ctx.startActivity(Intent(page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
}

/**
 * At the top of Settings (where the notification about it opens the app): the saved syncs and
 * settings could not be read and the app started empty, with the last good copy to go back to when
 * there is one. Restoring happens only on the person's tap, after a confirmation: a sync deleted
 * since the copy would run again. Also what the app finished by itself at this start (a song put
 * back after "Remove duplicates" was cut short) and a shared playlist whose state could not be read.
 */
@Composable
fun StateNotices(store: Store, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val notice by store.notice.collectAsState()
    var confirm by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    UnsavedNotice(store)
    notice?.let { n ->
        val at = n.goodCopyAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
        NoticeBox(
            title = stringResource(R.string.store_damaged_title),
            text = listOfNotNull(
                if (n.damaged || at == null) stringResource(R.string.store_damaged_text) else null,
                at?.let { stringResource(R.string.store_good_copy_text, it) },
            ).joinToString("\n\n"),
            error = true,
        ) {
            if (at != null) Button(enabled = !busy, onClick = { confirm = true }) { Text(stringResource(R.string.store_good_copy_restore)) }
            TextButton(enabled = !busy, onClick = { store.dismissNotice() }) { Text(stringResource(R.string.notice_dismiss)) }
        }
        if (confirm && at != null) FitDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.store_good_copy_restore)) },
            text = { Text(stringResource(R.string.store_good_copy_confirm, at)) },
            confirmButton = {
                MainButton(onClick = {
                    confirm = false
                    busy = true
                    val app = ctx.applicationContext
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { store.restoreGoodCopy() }.getOrDefault(false) }
                        if (ok) {
                            // The syncs that came back get their schedules again, as at a start of the app.
                            runCatching { Scheduler.applyAll(app) }
                            snackbar.showSnackbar(app.getString(R.string.store_good_copy_restored, store.data.jobs.size))
                        } else snackbar.showSnackbar(app.getString(R.string.store_good_copy_failed))
                        busy = false
                    }
                }) { Text(stringResource(R.string.backup_config_restore_action)) }
            },
            dismissButton = { QuietButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    val putBack by AppTasks.putBack.collectAsState()
    putBack?.let { text ->
        NoticeBox(title = stringResource(R.string.tools_dedupe_title), text = text, error = false) {
            TextButton(onClick = { AppTasks.putBack.value = null }) { Text(stringResource(R.string.ok)) }
        }
    }

    // Shared playlists whose saved state could not be read (kept aside, read again from the group).
    var seen by remember { mutableIntStateOf(0) }
    val unreadable = remember(seen) { SharedGroups.unreadable.keys.toList() }
    for (id in unreadable) {
        val name = store.data.groups.firstOrNull { it.id == id }?.name ?: id
        NoticeBox(title = null, text = stringResource(R.string.shared_state_unreadable, name), error = true) {
            TextButton(onClick = { SharedGroups.unreadable.remove(id); seen++ }) { Text(stringResource(R.string.ok)) }
        }
    }
}

/** One "Continue" at a time, in the app's own scope: leaving Tools does not stop it. */
private val continuing = AppRun<Pair<String, Int>>()
/** Which half-made playlist [continuing] is filling (service and playlist): its card alone shows the progress. */
private val continuingKey = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

/**
 * On the Tools tab: the playlists a tool made on a service and could not fill to the end (the app
 * closed, the page left, the connection gone). Continue adds only the tracks that are missing;
 * Dismiss leaves the playlist as it is.
 */
@Composable
fun HalfMadeCards(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by continuing.running.collectAsState()
    val runningKey by continuingKey.collectAsState()
    val done by continuing.finished.collectAsState()
    var version by remember { mutableIntStateOf(0) }
    var progress by remember { mutableStateOf<Progress?>(null) }
    val entries = remember(version, running) { runCatching { Tools.halfMade(ctx) }.getOrDefault(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        continuing.finished.value = null
        version++
        // In the screen's scope: clearing [finished] restarts this effect, which would cancel the snackbar.
        scope.launch {
            r.onSuccess { (name, added) -> snackbar.showSnackbar(ctx.getString(R.string.half_made_done, name, added)) }
                .onFailure { snackbar.showSnackbar(it.userMessage(ctx)) }
        }
    }
    for (entry in entries) {
        val service = Providers.byId(entry.provider)?.label(ctx) ?: entry.provider
        NoticeBox(title = null, text = stringResource(R.string.half_made_text, entry.name, service, entry.tracks.size), error = false) {
            val key = entry.provider + "|" + entry.playlistId
            Button(enabled = !running, onClick = {
                val app = ctx.applicationContext
                progress = null
                continuingKey.value = key
                if (!continuing.start { entry.name to Tools.continueHalfMade(app, entry) { progress = it }.added }) continuingKey.value = runningKey
            }) { Text(stringResource(R.string.connect_continue)) }
            TextButton(enabled = !running, onClick = { runCatching { Tools.forgetHalfMade(ctx, entry) }; version++ }) { Text(stringResource(R.string.notice_dismiss)) }
            // Only on the card being continued: the others just wait (their buttons off).
            if (running && runningKey == key) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                progress?.let { Text(stringResource(R.string.tools_progress_make, it.done, it.total), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
