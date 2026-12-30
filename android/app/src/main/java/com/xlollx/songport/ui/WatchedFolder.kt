package com.xlollx.songport.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.PickedFolders
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.BackupExport
import com.xlollx.songport.sync.FolderWatch
import com.xlollx.songport.sync.FolderWatch.Why
import com.xlollx.songport.sync.WatchedFolderRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The watched folder (#267, [FolderWatch]) at the top of the File playlists: one line that opens, with what each file
 * waits for. The folder is looked at when the page opens and when it is chosen; [onChanged] after a playlist changed.
 */
@Composable
internal fun WatchedFolderCard(snackbar: SnackbarHostState, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val folder = store.state.collectAsState().value.settings.watchedFolder
    val imports by LibraryImport.imported.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    var looking by remember { mutableStateOf(false) }
    // Read again after each look and each answer.
    var looked by remember { mutableStateOf(0) }
    var seen by remember { mutableStateOf<FolderWatch.State?>(null) }
    var lost by remember { mutableStateOf(false) }
    LaunchedEffect(folder, imports, looked) {
        withContext(Dispatchers.IO) { FolderWatch.state(ctx.env) to (folder.isNotBlank() && ctx.env.watchedSource() == null) }.let { (s, l) -> seen = s; lost = l || s.lost > 0 }
    }
    suspend fun look(say: Boolean) {
        if (looking) return
        looking = true
        try {
            val r = WatchedFolderRun.look(ctx)
            if (r != null && (r.added.isNotEmpty() || r.updated.isNotEmpty())) onChanged()
            looked++
            if (say && r != null) {
                val asks = withContext(Dispatchers.IO) { FolderWatch.state(ctx.env).files.values.count { it.why?.asks == true } }
                scope.launch { snackbar.showSnackbar(ctx.getString(R.string.fwatch_looked, r.added.size, r.updated.size, asks)) }
            }
        } finally { looking = false }
    }
    LaunchedEffect(folder) { if (folder.isNotBlank()) look(say = false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (FolderWatch.writesIn(store.data.settings, uri.toString())) {
            scope.launch { snackbar.showSnackbar(ctx.getString(R.string.fwatch_own)) }
            return@rememberLauncherForActivityResult
        }
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        PickedFolders.changing(ctx) { store.updateSettings { it.copy(watchedFolder = uri.toString()) } }
        open = true
    }

    val files = seen?.takeIf { it.folder == folder && folder.isNotBlank() }?.files.orEmpty()
    val asks = files.values.count { it.why?.asks == true }
    Card(Modifier.fillMaxWidth().padding(bottom = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.fwatch_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    if (folder.isBlank()) stringResource(R.string.wanted_folder_none) else BackupExport.folderLabel(folder),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (lost || asks > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        }
        // What waits for an answer shows without opening the card.
        if (open || lost || asks > 0) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            if (open) Text(
                stringResource(R.string.fwatch_desc) + if (folder.isBlank()) "" else " " + stringResource(R.string.fwatch_phone),
                style = MaterialTheme.typography.bodySmall, color = quiet,
            )
            if (lost) Text(stringResource(R.string.fwatch_lost), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (open && folder.isNotBlank()) {
                val lines = listOfNotNull(
                    stringResource(R.string.fwatch_following, files.values.count { it.id.isNotEmpty() && it.why != Why.GONE && it.why != Why.DELETED }),
                    files.values.count { it.why == null && it.done != it.seen && it.missing == 0L }.takeIf { it > 0 }?.let { stringResource(R.string.fwatch_waiting, it) },
                    seen?.more?.takeIf { it > 0 }?.let { stringResource(R.string.fwatch_more, it) },
                )
                Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodyMedium)
            }
            for ((name, f) in files.entries.sortedByDescending { it.value.why?.asks == true }) {
                val asked = f.why?.asks == true
                if (!asked && !open) continue
                Text(FolderWatch.words(ctx.env, name, f) ?: continue, style = MaterialTheme.typography.bodyMedium)
                if (asked) TextButton(onClick = { FileUpdates.watched(ctx, name) }) { Text(stringResource(R.string.fileup_look)) }
            }
            if (open) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { pick.launch(null) }) { Text(stringResource(R.string.wanted_folder_pick)) }
                    if (folder.isNotBlank()) TextButton(onClick = { scope.launch { look(say = true) } }, enabled = !looking) { Text(stringResource(R.string.notices_check_now)) }
                }
                if (folder.isNotBlank()) TextButton(onClick = { PickedFolders.changing(ctx) { store.updateSettings { it.copy(watchedFolder = "") } } }) { Text(stringResource(R.string.games_folder_stop)) }
            }
        }
    }
}
