package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.DestinationCopies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A restore of a copy, in the app's own scope: leaving the screen neither stops it nor loses its outcome. */
object DestinationRestore {
    val run = AppRun<DestinationCopies.Restored>()
}

/**
 * Tools › Backup, "Copies before big syncs" (sync/DestinationCopies): how many copies of each
 * service are kept, and the copies, newest first; one tapped opens its restore.
 */
@Composable
fun DestinationCopiesSection(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val keep = data.settings.destinationCopies
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val copies by produceState(emptyList<DestinationCopies.Summary>(), version, keep, data.reports.size) {
        value = withContext(Dispatchers.IO) { DestinationCopies.list(ctx.env) }
    }
    var keepOpen by rememberSaveable { mutableStateOf(false) }
    // The copy whose restore is open, by id: kept when Android makes the activity anew.
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val done by DestinationRestore.run.finished.collectAsState()
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        DestinationRestore.run.finished.value = null
        // In the screen's scope: clearing [finished] restarts this effect, which would cancel the snackbar.
        scope.launch {
            r.onSuccess { res ->
                val text = ctx.getString(R.string.dest_restore_done, res.lists, res.tracks) +
                    if (res.failed.isNotEmpty()) "\n" + ctx.getString(R.string.dest_restore_some_failed, res.failed.joinToString(", ")) else ""
                snackbar.showSnackbar(text, duration = if (res.failed.isNotEmpty()) SnackbarDuration.Long else SnackbarDuration.Short)
            }.onFailure { snackbar.showSnackbar(it.userMessage(ctx)) }
        }
    }
    if (keepOpen) ChoiceDialog(
        stringResource(R.string.dest_copies_keep),
        DestinationCopies.KEEP_CHOICES.map { it to keepLabel(it) },
        keep,
        onDismiss = { keepOpen = false },
    ) { n ->
        keepOpen = false
        DestinationCopies.setKeep(ctx.env, n)
    }

    PrefSection(
        stringResource(R.string.dest_copies_section), accent = JobColor.ORANGE,
        description = stringResource(R.string.dest_copies_desc, DestinationCopies.BIG_CHANGES),
    ) {
        PrefRow(Icons.Filled.Inventory2, stringResource(R.string.dest_copies_keep), keepLabel(keep)) { keepOpen = true }
        // The other copies this number is for: one of the playlist alone, before every sync that changes it (sync/RunCopies).
        if (keep > 0) PrefBlock(indent = false) {
            Text(stringResource(R.string.dest_copies_runs, keep), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (copies.isEmpty()) PrefBlock {
            Text(stringResource(R.string.dest_copies_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        copies.forEach { c ->
            PrefRow(
                Icons.Filled.History, "${c.service} · ${formatDate(c.takenAt)}",
                stringResource(R.string.dest_copy_row_desc, c.reason, c.lists, c.tracks),
            ) { opened = c.id }
        }
    }
    opened?.let { id ->
        copies.firstOrNull { it.id == id }?.let { c ->
            DestinationRestoreDialog(c, onDismiss = { opened = null }, onDeleted = { opened = null; version++ })
        }
    }
}

@Composable
private fun keepLabel(n: Int): String = if (n <= 0) stringResource(R.string.dest_copies_off) else n.toString()

/** What restoring one list does, in words. */
@Composable
private fun itemLine(item: DestinationCopies.Item): String = when (item.action) {
    DestinationCopies.Action.ADD_MISSING -> stringResource(R.string.dest_restore_add, item.name, item.count)
    DestinationCopies.Action.RECREATE -> stringResource(R.string.dest_restore_recreate, item.name, item.count)
    DestinationCopies.Action.COPY -> stringResource(R.string.dest_restore_copy, item.name, item.newName, item.count)
    DestinationCopies.Action.SAME -> item.name
}

/**
 * The restore of [summary]: the copy compared with the service as it is now (only additions), each
 * list to put back ticked and untickable, then Restore; or the copy deleted.
 */
@Composable
fun DestinationRestoreDialog(summary: DestinationCopies.Summary, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by DestinationRestore.run.running.collectAsState()
    var loaded by remember(summary.id) { mutableStateOf<Pair<DestinationCopies.Copy, List<DestinationCopies.Item>>?>(null) }
    var error by remember(summary.id) { mutableStateOf<String?>(null) }
    // The lists the person unticked, one id a line: kept when the activity is made anew.
    var unticked by rememberSaveable(summary.id) { mutableStateOf("") }
    val off = unticked.split('\n').filter { it.isNotEmpty() }.toSet()
    LaunchedEffect(summary.id) {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val provider = Providers.byId(summary.provider) ?: throw IllegalStateException(summary.service)
                val copy = DestinationCopies.load(ctx.env, summary.id) ?: throw IllegalStateException(summary.id)
                copy to DestinationCopies.preview(ctx.env, provider, copy)
            }
        }
        r.onSuccess { loaded = it }.onFailure { error = ctx.getString(R.string.dest_restore_failed, summary.service, it.userMessage(ctx)) }
    }
    val todo = loaded?.second?.filter { it.action != DestinationCopies.Action.SAME }.orEmpty()
    val chosen = todo.map { it.id }.filter { it !in off }.toSet()
    SheetDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dest_restore_title, summary.service)) },
        intro = stringResource(R.string.dest_restore_intro, formatDate(summary.takenAt)),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val l = loaded
                when {
                    error != null -> Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    l == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.dest_restore_reading, summary.service), style = MaterialTheme.typography.bodySmall)
                    }
                    todo.isEmpty() -> Text(stringResource(R.string.dest_restore_nothing), style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        todo.forEach { item ->
                            val on = item.id !in off
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = on, role = Role.Checkbox, onValueChange = { tick ->
                                    unticked = (if (tick) off - item.id else off + item.id).joinToString("\n")
                                }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = on, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text(itemLine(item), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            }
                        }
                        val same = l.second.count { it.action == DestinationCopies.Action.SAME }
                        if (same > 0) Text(stringResource(R.string.dest_restore_same, same), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { DestinationCopies.delete(ctx.env, summary.id) }
                        onDeleted()
                    }
                }, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.dest_restore_delete), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            MainButton(enabled = loaded != null && chosen.isNotEmpty() && !running, onClick = {
                val (copy, items) = loaded ?: return@MainButton
                val provider = Providers.byId(summary.provider) ?: return@MainButton
                val app = ctx.applicationContext
                DestinationRestore.run.start { DestinationCopies.restore(app.env, provider, copy, items, chosen) }
                onDismiss()
            }) { Text(stringResource(R.string.dest_restore_action)) }
        },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
