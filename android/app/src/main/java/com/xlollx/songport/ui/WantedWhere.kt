package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.xlollx.songport.platform.env
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.sync.ServerLink
import com.xlollx.songport.sync.ServerSyncs
import com.xlollx.songport.sync.Wanted
import com.xlollx.songport.sync.WantedFolder
import com.xlollx.songport.sync.WantedServerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the server said when its settings were asked for. */
private sealed class ServerRead {
    data object Loading : ServerRead()
    class Ok(val s: WantedServerSettings) : ServerRead()
    /** An answer without the folder fields: an older server, or one that keeps them from this token. */
    data object Hidden : ServerRead()
    class Failed(val text: String) : ServerRead()
}

@Composable
private fun formatLabel(f: Wanted.Format): String = when (f) {
    Wanted.Format.TEXT -> stringResource(R.string.format_text)
    Wanted.Format.SIMPLE_CSV -> stringResource(R.string.format_simple_csv)
    Wanted.Format.LIDARR -> stringResource(R.string.tools_wanted_lidarr)
    else -> f.name
}

/**
 * "Where this list goes", always shown: what the Trackhop server does with the list (read from its
 * settings, changeable here by its admin) and what this phone does. [onSendNow] sends the list
 * now; it is the card's, which also says what happened.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun WantedWhereSection(open: Int, sending: Boolean, snackbar: SnackbarHostState, onSendNow: () -> Unit, onLink: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val on = ServerLink.isOn(ctx)
    var read by remember { mutableStateOf<ServerRead>(ServerRead.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var adminOnly by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf("") }
    var formats by rememberSaveable { mutableStateOf("") }
    var perSync by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(on, reload) {
        if (!on) return@LaunchedEffect
        read = ServerRead.Loading
        read = try {
            val api = ServerLink.api(ctx)
            val json = api?.settings()
            WantedServerSettings.parse(json)?.let { ServerRead.Ok(it) } ?: ServerRead.Hidden
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            ServerRead.Failed(ServerLink.say(ctx, e))
        }
    }

    Text(stringResource(R.string.wanted_where_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    // --- the Trackhop server
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Dns, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.wanted_where_server), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
    if (!on) {
        Text(stringResource(R.string.server_err_off, stringResource(R.string.server_locks_title)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        TextButton(onClick = onLink, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.server_locks_title)) }
    } else {
        when (val r = read) {
            ServerRead.Loading -> Text(stringResource(R.string.wanted_where_loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ServerRead.Hidden -> Text(stringResource(R.string.wanted_where_hidden), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is ServerRead.Failed -> {
                Text(r.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { reload++ }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.wanted_where_retry)) }
            }
            is ServerRead.Ok -> {
                val s = r.s
                val yes = stringResource(R.string.wanted_where_yes); val no = stringResource(R.string.wanted_where_no)
                val onT = stringResource(R.string.wanted_where_on); val offT = stringResource(R.string.wanted_where_off)
                val body = MaterialTheme.typography.bodyMedium
                Text(stringResource(R.string.wanted_where_folder, s.folder.ifBlank { stringResource(R.string.wanted_where_no_folder) }), style = body)
                Text(stringResource(R.string.wanted_where_formats, if (s.formats.isEmpty()) stringResource(R.string.wanted_where_none) else WantedFolder.FORMATS.filter { it in s.formats }.joinToString(", ") { f ->
                    when (f) { Wanted.Format.TEXT -> ctx.getString(R.string.format_text); Wanted.Format.SIMPLE_CSV -> ctx.getString(R.string.format_simple_csv); Wanted.Format.LIDARR -> ctx.getString(R.string.tools_wanted_lidarr); else -> f.name }
                }), style = body)
                Text(stringResource(R.string.wanted_where_per_sync, if (s.perSync) onT else offT), style = body)
                Text(stringResource(R.string.wanted_where_lidarr, if (s.lidarrAuto) onT else offT, if (s.lidarrAddressSet) yes else no), style = body)
                if (adminOnly) {
                    Text(stringResource(R.string.wanted_server_admin_only), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                } else if (!editing) {
                    TextButton(onClick = {
                        folder = s.folder; formats = WantedFolder.formatsString(s.formats); perSync = s.perSync; editing = true
                    }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.wanted_where_change)) }
                } else {
                    val chosen = WantedFolder.parseFormats(formats)
                    OutlinedTextField(
                        value = folder, onValueChange = { folder = it }, singleLine = true, enabled = !saving,
                        label = { Text(stringResource(R.string.wanted_where_folder_label)) }, placeholder = { Text("/lists") },
                        keyboardOptions = KeyboardOptions.Default, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        WantedFolder.FORMATS.forEach { f ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = f in chosen, enabled = !saving, onCheckedChange = { c -> formats = WantedFolder.formatsString(if (c) chosen + f else chosen - f) })
                                Text(formatLabel(f), style = body)
                                Spacer(Modifier.width(8.dp))
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.wanted_folder_per_sync), style = body, modifier = Modifier.weight(1f))
                        Switch(checked = perSync, enabled = !saving, onCheckedChange = { perSync = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !saving && chosen.isNotEmpty(), onClick = {
                            saving = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { ServerLink.api(ctx)?.changeSettings(WantedServerSettings.patchBody(folder, chosen, perSync)) }
                                    editing = false; reload++
                                    snackbar.showSnackbar(ctx.getString(R.string.wanted_where_saved))
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                                    if ((e as? ServerSyncs.Failure)?.kind == ServerSyncs.Failure.Kind.FORBIDDEN) { adminOnly = true; editing = false }
                                    else snackbar.showSnackbar(ServerLink.say(ctx, e))
                                } finally { saving = false }
                            }
                        }) { Text(stringResource(R.string.wanted_where_save)) }
                        TextButton(enabled = !saving, onClick = { editing = false }) { Text(stringResource(R.string.wanted_where_cancel)) }
                    }
                }
            }
        }
        // The send itself is the phone's choice, whatever the server's settings could be read.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.wanted_where_after_sync), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.wanted_send_server_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = data.settings.wantedSendToServer, onCheckedChange = { v ->
                store.updateSettings { it.copy(wantedSendToServer = v) }
                if (v) scope.launch(Dispatchers.IO) { com.xlollx.songport.sync.WantedToServer.afterSync(ctx.env, store.data) }
            })
        }
        TextButton(enabled = !sending && open > 0, onClick = onSendNow, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.wanted_where_send_now)) }
    }

    // --- this phone
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.wanted_where_phone), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
    WantedFolderSection()
    Spacer(Modifier.height(4.dp))
}
