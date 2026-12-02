package com.xlollx.songport.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.xlollx.songport.data.AppReset
import com.xlollx.songport.data.ConfigBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › Start from scratch (Desktop's "Start from scratch", #95): what goes, a backup offered
 * first (the same .trackhop file as Backup & restore), the word [AppReset.WORD] typed, then a last
 * question; then [AppReset] deletes the app's own data only and the app opens on its first-run screen.
 * What is typed and the last question survive the screen turning.
 */
@Composable
fun StartFromScratchDialog(snackbar: SnackbarHostState, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf("") }
    var finalAsk by rememberSaveable { mutableStateOf(false) }
    var working by rememberSaveable { mutableStateOf(false) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { saveConfigBackup(ctx, uri) }
            snackbar.showSnackbar(ctx.getString(if (ok) R.string.backup_config_saved else R.string.export_not_saved))
        }
    }

    FitDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(stringResource(R.string.reset_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.reset_intro), style = MaterialTheme.typography.bodyMedium)
                listOf(R.string.reset_item_syncs, R.string.reset_item_signins, R.string.reset_item_matches).forEach {
                    Text("•  " + stringResource(it), style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(R.string.reset_not_deleted), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.reset_backup_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { save.launch(ConfigBackup.fileName()) }, modifier = Modifier.testTag("reset_backup")) { Text(stringResource(R.string.reset_backup_save)) }
                OutlinedTextField(
                    typed, { typed = it }, singleLine = true,
                    label = { Text(stringResource(R.string.reset_type, AppReset.WORD)) },
                    modifier = Modifier.testTag("reset_word"),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = AppReset.confirms(typed) && !working, onClick = { finalAsk = true }) {
                Text(stringResource(R.string.reset_continue), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(enabled = !working, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )

    if (finalAsk) AlertDialog(
        onDismissRequest = { if (!working) finalAsk = false },
        title = { Text(stringResource(R.string.reset_final_title)) },
        text = { Text(stringResource(R.string.reset_final_text)) },
        confirmButton = {
            TextButton(enabled = !working, onClick = {
                working = true
                AppReset.resetAndRestart(ctx) { why ->
                    working = false; finalAsk = false
                    scope.launch { snackbar.showSnackbar(ctx.getString(R.string.reset_failed, why)) }
                }
            }) { Text(stringResource(R.string.reset_final_confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(enabled = !working, onClick = { finalAsk = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}
