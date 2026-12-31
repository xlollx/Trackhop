package com.xlollx.songport.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.PickedFolders
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.BackupExport
import com.xlollx.songport.sync.ServerLink
import com.xlollx.songport.sync.ServerLocks
import com.xlollx.songport.sync.ServerSyncs
import com.xlollx.songport.sync.Wanted
import com.xlollx.songport.sync.WantedFolder
import com.xlollx.songport.sync.WantedFolderExport
import com.xlollx.songport.sync.WantedServerSettings
import com.xlollx.songport.sync.WantedToServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the server said when its settings were asked for. */
internal sealed class ServerRead {
    data object Loading : ServerRead()
    class Ok(val s: WantedServerSettings) : ServerRead()
    /** An answer without the folder fields: an older server, or one that keeps them from this token. */
    data object Hidden : ServerRead()
    class Failed(val text: String) : ServerRead()
}

/** The Trackhop server's settings of the list, read once for the page and for "Where the list goes". [folder]: its folder ("": none), as it was the last time while it is being read; null when it was never said. */
internal class WantedServer(val read: ServerRead, val folder: String?, val reload: () -> Unit)

@Composable
internal fun rememberWantedServer(linked: Boolean): WantedServer {
    val ctx = LocalContext.current
    val kept = remember { ctx.env.keyValues("wanted_server") }
    var read by remember { mutableStateOf<ServerRead>(ServerRead.Loading) }
    var folder by remember { mutableStateOf(kept["folder"]?.takeIf { kept["known"] == "true" }) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(linked, reload) {
        if (!linked) return@LaunchedEffect
        // Read again after a change: what was there stays on screen meanwhile.
        if (read !is ServerRead.Ok) read = ServerRead.Loading
        read = try {
            WantedServerSettings.parse(ServerLink.api(ctx)?.settings())?.let { ServerRead.Ok(it) } ?: ServerRead.Hidden
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            ServerRead.Failed(ServerLink.say(ctx, e))
        }
        when (val r = read) {
            is ServerRead.Ok -> { folder = r.s.folder; kept["folder"] = r.s.folder; kept["known"] = "true" }
            ServerRead.Hidden -> { folder = null; kept["known"] = "" }
            else -> {}
        }
    }
    return WantedServer(read, folder) { reload++ }
}

@Composable
internal fun formatLabel(f: Wanted.Format): String = when (f) {
    Wanted.Format.TEXT -> stringResource(R.string.format_text)
    Wanted.Format.SIMPLE_CSV -> stringResource(R.string.format_simple_csv)
    Wanted.Format.LIDARR -> stringResource(R.string.tools_wanted_lidarr)
    else -> f.name
}

private const val LIDARR = "Lidarr"

/** The formats in one line, by their short names. */
@Composable
private fun formatsLine(on: Set<Wanted.Format>): String = WantedFolder.FORMATS.filter { it in on }.map {
    when (it) { Wanted.Format.SIMPLE_CSV -> stringResource(R.string.wanted_simple_csv); Wanted.Format.LIDARR -> LIDARR; else -> formatLabel(it) }
}.joinToString(", ").ifEmpty { stringResource(R.string.wanted_where_none) }

/**
 * "Where the list goes", opened from Missing on my server: what the Trackhop server does with it (read from its
 * settings, changed here by its admin), when this phone sends it, and the folder this phone saves it to. [open]: how
 * many songs there are to send; [onSend] sends now, saying what happened unless told quietly.
 */
@Composable
internal fun WantedWherePage(
    server: WantedServer, linked: Boolean, last: WantedToServer.Last?, open: Int, sending: Boolean, snackbar: SnackbarHostState,
    onSend: (quietly: Boolean) -> Unit, onLink: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val settings = store.state.collectAsState().value.settings
    var adminOnly by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // "folder" or "formats": what is being changed on the server.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    // The switch just turned, until the server's answer says the same.
    var perSyncNow by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(server.read) { perSyncNow = null }

    fun save(folder: String, formats: Set<Wanted.Format>, perSync: Boolean) {
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { ServerLink.api(ctx)?.changeSettings(WantedServerSettings.patchBody(folder, formats, perSync)) }
                editing = null; server.reload()
                snackbar.showSnackbar(ctx.getString(R.string.wanted_where_saved))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                editing = null; perSyncNow = null
                if ((e as? ServerSyncs.Failure)?.kind == ServerSyncs.Failure.Kind.FORBIDDEN) adminOnly = true
                else snackbar.showSnackbar(ServerLink.say(ctx, e))
            } finally { saving = false }
        }
    }

    ReadableWidth {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp + LocalBottomBarInset.current),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            PrefSection(stringResource(R.string.wanted_where_server)) {
                if (!linked) {
                    PrefRow(null, stringResource(R.string.server_locks_title), stringResource(R.string.server_err_off, stringResource(R.string.server_locks_title)), onClick = onLink)
                    return@PrefSection
                }
                // The send itself is the phone's choice, whether or not the server's settings could be read.
                val said = last?.failed?.let { sentText(ctx, it) } ?: last?.takeIf { it.sentAt > 0 }?.let { sentWhen(ctx, it.sentAt).replaceFirstChar { c -> c.uppercase() } }
                PrefSwitch(null, stringResource(R.string.wanted_where_after_sync), said ?: stringResource(R.string.wanted_send_server_desc), settings.wantedSendToServer) { v ->
                    store.updateSettings { it.copy(wantedSendToServer = v) }
                    if (v && !sending) onSend(true)
                }
                when (val r = server.read) {
                    ServerRead.Loading -> PrefRow(null, stringResource(R.string.wanted_where_loading), trailing = { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) })
                    ServerRead.Hidden -> PrefRow(null, stringResource(R.string.wanted_folder_row), stringResource(R.string.wanted_where_hidden))
                    is ServerRead.Failed -> PrefRow(null, stringResource(R.string.wanted_where_retry), r.text, onClick = server.reload)
                    is ServerRead.Ok -> {
                        val s = r.s
                        val free = !adminOnly && !saving
                        PrefRow(null, stringResource(R.string.wanted_folder_row), s.folder.ifBlank { stringResource(R.string.wanted_where_no_folder) }, Modifier.testTag("wanted_server_folder"), onClick = { editing = "folder" }.takeIf { free })
                        PrefRow(null, stringResource(R.string.wanted_formats_row), formatsLine(s.formats), Modifier.testTag("wanted_server_formats"), onClick = { editing = "formats" }.takeIf { free })
                        // With no format chosen yet, the server takes the change with the usual one.
                        PrefSwitch(null, stringResource(R.string.wanted_folder_per_sync), null, perSyncNow ?: s.perSync, enabled = free) { perSyncNow = it; save(s.folder, s.formats.ifEmpty { setOf(Wanted.Format.CSV) }, it) }
                        if (adminOnly) PrefBlock(indent = false) { PageNote(stringResource(R.string.wanted_server_admin_only)) }
                        // Its address and key are typed on the server's own page, which keeps the key.
                        PrefRow(
                            null, LIDARR,
                            stringResource(when { !s.lidarrAddressSet -> R.string.not_connected; s.lidarrAuto -> R.string.wanted_lidarr_itself; else -> R.string.wanted_lidarr_by_hand }),
                            onClick = { ServerLocks.config(ctx.env)?.let { openUrl(ctx, it.address.trimEnd('/') + "/tools/wanted#lidarr") } },
                        )
                        if (editing == "folder") FolderDialog(s.folder, saving, { editing = null }) { save(it, s.formats.ifEmpty { setOf(Wanted.Format.CSV) }, s.perSync) }
                        if (editing == "formats") FormatsDialog(s.formats, saving, { editing = null }) { save(s.folder, it, s.perSync) }
                    }
                }
                PrefRow(
                    null, stringResource(R.string.wanted_where_send_now), enabled = !sending && open > 0, chevron = false,
                    leading = {
                        if (sending) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.Refresh, null, tint = if (open > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    },
                    onClick = { onSend(false) },
                )
            }
            WantedPhoneSection()
        }
    }
}

/**
 * "This phone": the folder the list is also saved to (the system's picker, kept across restarts), the formats and
 * "one file per sync". What is chosen is in the settings, so it is still there after the screen is made anew.
 */
@Composable
private fun WantedPhoneSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val s = store.state.collectAsState().value.settings
    val formats = remember(s.wantedFolderFormats) { WantedFolder.parseFormats(s.wantedFolderFormats) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    fun rewrite() { scope.launch(Dispatchers.IO) { WantedFolderExport.run(ctx) } }
    // The folder picked is the watched one (#267): nothing of ours is written there.
    var watched by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            watched = com.xlollx.songport.sync.FolderWatch.isWatched(store.data.settings, uri.toString())
            if (watched) return@rememberLauncherForActivityResult
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            PickedFolders.changing(ctx) { store.updateSettings { it.copy(wantedFolder = uri.toString()) } }
            rewrite()
        }
    }
    val lost = remember(s.wantedFolder) { WantedFolderExport.problem(ctx, s.wantedFolder) }
    val chosen = s.wantedFolder.isNotBlank()
    PrefSection(stringResource(R.string.wanted_where_phone), footer = stringResource(R.string.wanted_where_footer)) {
        PrefRow(null, stringResource(R.string.wanted_folder_title), if (chosen) BackupExport.folderLabel(s.wantedFolder) else stringResource(R.string.wanted_phone_hint), onClick = { pick.launch(null) })
        if (watched) PrefBlock(indent = false) { PageNote(stringResource(R.string.fwatch_is_watched), tone = Tone.Error) }
        if (chosen) {
            lost?.let { PrefBlock(indent = false) { PageNote(it, tone = Tone.Error) } }
            PrefRow(null, stringResource(R.string.wanted_formats_row), formatsLine(formats), Modifier.testTag("wanted_phone_formats"), onClick = { choosing = true })
            PrefSwitch(null, stringResource(R.string.wanted_folder_per_sync), null, s.wantedFolderPerSync) { on -> store.updateSettings { it.copy(wantedFolderPerSync = on) }; rewrite() }
            PrefRow(null, stringResource(R.string.wanted_folder_stop), chevron = false, onClick = { PickedFolders.changing(ctx) { store.updateSettings { it.copy(wantedFolder = "") } } })
        }
    }
    if (choosing) FormatsDialog(formats, false, { choosing = false }) { next ->
        store.updateSettings { it.copy(wantedFolderFormats = WantedFolder.formatsString(next)) }
        rewrite(); choosing = false
    }
}

/** The folder on the server, typed; empty: the server saves the list nowhere. */
@Composable
private fun FolderDialog(folder: String, saving: Boolean, onClose: () -> Unit, onSave: (String) -> Unit) {
    var typed by rememberSaveable { mutableStateOf(folder) }
    SheetDialog(
        onClose, title = { Text(stringResource(R.string.wanted_where_folder_label)) }, changed = typed != folder,
        confirmButton = { MainButton(enabled = !saving, onClick = { onSave(typed.trim()) }) { Text(stringResource(R.string.wanted_where_save)) } },
        dismissButton = { QuietButton(onClose, enabled = !saving) { Text(stringResource(R.string.wanted_where_cancel)) } },
    ) {
        OutlinedTextField(typed, { typed = it }, singleLine = true, enabled = !saving, label = { Text(stringResource(R.string.wanted_folder_row)) }, placeholder = { Text("/lists") }, modifier = Modifier.fillMaxWidth())
    }
}

/** The files the list is saved as. At least one stays: a folder with no format would hold nothing. */
@Composable
private fun FormatsDialog(formats: Set<Wanted.Format>, saving: Boolean, onClose: () -> Unit, onSave: (Set<Wanted.Format>) -> Unit) {
    var picked by rememberSaveable { mutableStateOf(WantedFolder.formatsString(formats)) }
    val chosen = WantedFolder.parseFormats(picked)
    SheetDialog(
        onClose, title = { Text(stringResource(R.string.wanted_formats_row)) }, changed = chosen != formats,
        confirmButton = { MainButton(enabled = !saving && chosen.isNotEmpty(), onClick = { onSave(chosen) }) { Text(stringResource(R.string.wanted_where_save)) } },
        dismissButton = { QuietButton(onClose, enabled = !saving) { Text(stringResource(R.string.wanted_where_cancel)) } },
    ) {
        Column {
            WantedFolder.FORMATS.forEach { f ->
                val on = f in chosen
                Row(
                    Modifier.fillMaxWidth().toggleable(on, enabled = !saving, role = Role.Checkbox) { picked = WantedFolder.formatsString(if (it) chosen + f else chosen - f) }.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(on, null, enabled = !saving)
                    Spacer(Modifier.width(12.dp))
                    Text(formatLabel(f), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** What a send of the list to the Trackhop server did, in words for the person. */
internal fun sentText(ctx: android.content.Context, r: WantedToServer.Result): String = when (r) {
    is WantedToServer.Result.Sent ->
        if (r.folder == false) ctx.getString(R.string.wanted_sent_server_no_folder, r.kept) else ctx.getString(R.string.wanted_sent_server, r.kept)
    is WantedToServer.Result.Failed -> when (r.kind) {
        WantedToServer.Kind.UNREACHABLE -> ctx.getString(R.string.server_err_unreachable)
        WantedToServer.Kind.TOKEN -> ctx.getString(R.string.server_err_token, ctx.getString(R.string.server_locks_title))
        WantedToServer.Kind.OLD -> ctx.getString(R.string.server_locks_old)
        WantedToServer.Kind.OTHER -> ctx.getString(R.string.server_locks_refused, r.why)
    }
}
