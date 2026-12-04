package com.xlollx.songport.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.BackupExport
import com.xlollx.songport.sync.Wanted
import com.xlollx.songport.sync.WantedBuy
import com.xlollx.songport.sync.WantedFolder
import com.xlollx.songport.sync.WantedFolderExport
import androidx.lifecycle.withResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** The first entries shown: a long list is for exporting, the page stays quick. */
private const val SHOWN = 300

/**
 * Tools › Missing on my server ([Wanted]): the songs of the user's playlists that their own server
 * lacks, from what the syncs to it could not find, each once. Ticked = got it: it leaves the list
 * (shown again with "Show what I got"). By album or one line per song; exported as a file.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WantedCard(snackbar: SnackbarHostState, onlySync: String? = null, onAllSyncs: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    var byAlbum by rememberSaveable { mutableStateOf(false) }
    var showGot by rememberSaveable { mutableStateOf(false) }
    var showFolder by rememberSaveable { mutableStateOf(false) }
    // With what this device looked up since each entry was first seen: ISRCs, albums, MusicBrainz ids.
    val list = remember(data, showGot, onlySync) { Wanted.list(ctx.env, data, Wanted.Filter(sync = onlySync, withGot = showGot)) }
    // The chip adds only what was ticked as got: with none ticked it would change nothing, so it is off and says how many.
    val gotCount = remember(data) { Wanted.list(data, { null }, Wanted.Filter(withGot = true)).count { it.got } }
    val hasServer = data.syncs.any { Wanted.isServer(it.target.provider) }

    // A tick changes the list: the folder, if one is chosen, follows.
    fun mark(ids: List<String>, got: Boolean) {
        Wanted.mark(store, ids, got)
        scope.launch(Dispatchers.IO) { WantedFolderExport.run(ctx) }
    }

    val formats = listOf(Wanted.Format.CSV, Wanted.Format.SIMPLE_CSV, Wanted.Format.M3U, Wanted.Format.TEXT, Wanted.Format.JSON, Wanted.Format.LIDARR)
    val saver = rememberExportSaver("wanted", snackbar) { list.filter { !it.got } }
    // "Send this list to a folder on your server": to the Trackhop server, which writes it into its folder.
    var sending by remember { mutableStateOf(false) }
    var askLink by rememberSaveable { mutableStateOf(false) }
    var linkOpen by rememberSaveable { mutableStateOf(false) }
    if (linkOpen) ServerLocksDialog(null, onDismiss = { linkOpen = false }) { linkOpen = false; if (it != null) askLink = false }
    fun sendToServer() {
        sending = true
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { com.xlollx.songport.sync.WantedToServer.sendNow(ctx.env, store.data) }
                if (r == null) { askLink = true; return@launch }
                // Sent once by hand: the server's copy follows every sync from now on.
                if (r is com.xlollx.songport.sync.WantedToServer.Result.Sent) store.updateSettings { it.copy(wantedSendToServer = true) }
                snackbar.showSnackbar(sentText(ctx, r))
            } finally { sending = false }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.tools_wanted_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.tools_wanted_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            if (!hasServer) {
                Text(stringResource(R.string.tools_wanted_no_server), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            // Opened from one sync's not found: only its songs, with a way back to the whole list.
            onlySync?.let { id ->
                val name = data.jobs.firstOrNull { it.id == id }?.name ?: id
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.tools_wanted_only_sync, name), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onAllSyncs) { Text(stringResource(R.string.tools_wanted_all_syncs)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(selected = byAlbum, onClick = { byAlbum = !byAlbum }, label = { Text(stringResource(R.string.tools_wanted_by_album)) })
                FilterChip(selected = showGot, enabled = gotCount > 0 || showGot, onClick = { showGot = !showGot }, label = { Text(stringResource(R.string.tools_wanted_show_ticked, gotCount)) })
            }
            // The chip only brings back what was ticked as got: with nothing ticked it is off, and this says why.
            if (gotCount == 0 && !showGot && list.isNotEmpty()) {
                Text(stringResource(R.string.tools_wanted_none_ticked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.height(8.dp))
            val open = list.count { !it.got }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (open == 0) stringResource(R.string.tools_wanted_empty) else pluralStringResource(R.plurals.tools_wanted_count, open, open),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                )
                var menu by remember { mutableStateOf(false) }
                Box {
                    Button(enabled = open > 0 && saver.working == null, onClick = { menu = true }) { Text(stringResource(R.string.tools_wanted_export)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        formats.forEach { f ->
                            val label = when (f) {
                                Wanted.Format.TEXT -> stringResource(R.string.format_text)
                                Wanted.Format.SIMPLE_CSV -> stringResource(R.string.format_simple_csv)
                                Wanted.Format.LIDARR -> stringResource(R.string.tools_wanted_lidarr)
                                else -> f.name
                            }
                            DropdownMenuItem(text = { Text(label) }, onClick = {
                                menu = false
                                saver.start(f, if (f == Wanted.Format.LIDARR) "missing-on-my-server-lidarr.json" else if (f == Wanted.Format.SIMPLE_CSV) "missing-on-my-server-simple.csv" else "missing-on-my-server.${f.ext}")
                            })
                        }
                    }
                }
            }
            if (saver.working == Wanted.Format.LIDARR) Text(stringResource(R.string.tools_wanted_lidarr_working), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Same level as the export: the list sent to the Trackhop server ("Coordinate with my server"),
            // which writes it into its folder; with no server linked, said so and offered, never a phone folder instead.
            TextButton(
                onClick = { if (com.xlollx.songport.sync.ServerLink.isOn(ctx)) sendToServer() else askLink = true },
                enabled = !sending && open > 0,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
            ) { Text(stringResource(R.string.wanted_folder_pointer)) }
            Text(stringResource(R.string.wanted_folder_pointer_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (askLink) {
                Text(stringResource(R.string.server_err_off, stringResource(R.string.server_locks_title)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                TextButton(onClick = { linkOpen = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.server_locks_title)) }
            }
            // The phone's own folder (the system's picker), apart.
            TextButton(onClick = { showFolder = !showFolder }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.wanted_folder_phone)) }
            if (showFolder || data.settings.wantedFolder.isNotBlank()) { Spacer(Modifier.height(8.dp)); WantedFolderSection() }
            val locale = remember { java.util.Locale.getDefault().let { WantedBuy.qobuzLocale(it.language, it.country) } }
            val shown = list.take(SHOWN)
            if (byAlbum) Wanted.albums(shown).forEach { a ->
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        a.artist + " — " + a.album.ifBlank { stringResource(R.string.tools_wanted_no_album) },
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                    )
                    // An album row buys the album; a row with no album has nothing to search for but its songs, which have their own.
                    if (a.album.isNotBlank()) BuyMenu(WantedBuy.bandcamp(a.artist, a.album, album = true), WantedBuy.qobuz(a.artist, a.album, locale), a.wants.first().id)
                }
                a.wants.forEach { WantedRow(it, withAlbum = false, locale = locale, buy = a.album.isBlank()) { got -> mark(listOf(it.id), got) } }
            } else shown.forEach { w -> WantedRow(w, withAlbum = true, locale = locale) { got -> mark(listOf(w.id), got) } }
            if (list.size > SHOWN) Text(stringResource(R.string.preview_more, list.size - SHOWN), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** An export built whole, and how many songs it has: what the picker's answer writes. */
internal class ReadyExport(val export: Wanted.Export, val songs: Int)

/**
 * The exports built and waiting for their picker's answer, by screen and format. Kept out of the
 * screen: Android may make the activity anew while the picker is open (a rotation), and the answer
 * then reaches the new one. Lost with the process: the answer then writes what is known without asking.
 */
internal object ReadyExports {
    private val ready = java.util.concurrent.ConcurrentHashMap<String, ReadyExport>()
    fun put(key: String, r: ReadyExport) { ready[key] = r }
    fun take(key: String): ReadyExport? = ready.remove(key)
    fun has(key: String): Boolean = ready.containsKey(key)
}

/** Starts a save ([start]) and says which format is being built meanwhile ([working]). */
internal class ExportSaver(val working: Wanted.Format?, val start: (Wanted.Format, String) -> Unit)

/**
 * "Export" of a list ([wants]) into a file the person picks (4/12, 0-byte Lidarr lists): the text is
 * built whole FIRST (Lidarr's artists are looked up on MusicBrainz for up to a minute), and only then
 * does the system's picker open, whose answer writes it at once. The picker makes the file, so a file
 * made before its text stayed empty for that minute: shared or opened meanwhile, or left behind when
 * the page was. The build runs in the screen's scope: leaving the screen stops it before any file
 * exists (the next export starts again, with the names found so far remembered); switching apps meanwhile
 * opens the picker on the way back. A failed build says why and opens no picker.
 */
@Composable
internal fun rememberExportSaver(key: String, snackbar: SnackbarHostState, wants: () -> List<Wanted.Want>): ExportSaver {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var working by remember { mutableStateOf<Wanted.Format?>(null) }
    val launchers = Wanted.Format.entries.associateWith { f ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(f.mime)) { uri ->
            val ready = ReadyExports.take("$key:${f.name}")
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                try {
                    // Written whole even if the page is left now: it takes no time, the text is ready.
                    val r = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                        val r = ready ?: wants().let { ReadyExport(f.exportKnown(ctx.env, it), it.size) }
                        com.xlollx.songport.data.DocumentWrite.text(ctx, uri, r.export.text)
                        r
                    }
                    snackbar.showSnackbar(ctx.getString(R.string.tools_export_done, r.songs) +
                        if (r.export.leftOut > 0) " " + ctx.getString(R.string.tools_wanted_lidarr_left_out, r.export.leftOut) else "")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    snackbar.showSnackbar(e.userMessage(ctx))
                }
            }
        }
    }
    return ExportSaver(working) { f, fileName ->
        if (working == null) {
            val w = wants()
            working = f
            scope.launch {
                try {
                    val out = withContext(Dispatchers.IO) { f.export(ctx.env, w) }
                    ReadyExports.put("$key:${f.name}", ReadyExport(out, w.size))
                    lifecycle.withResumed { launchers.getValue(f).launch(fileName) }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    snackbar.showSnackbar(e.userMessage(ctx))
                } finally { working = null }
            }
        }
    }
}

/** What a send of the list to the Trackhop server did, in words for the person. */
internal fun sentText(ctx: android.content.Context, r: com.xlollx.songport.sync.WantedToServer.Result): String = when (r) {
    is com.xlollx.songport.sync.WantedToServer.Result.Sent ->
        if (r.folder == false) ctx.getString(R.string.wanted_sent_server_no_folder, r.kept) else ctx.getString(R.string.wanted_sent_server, r.kept)
    is com.xlollx.songport.sync.WantedToServer.Result.Failed -> when (r.kind) {
        com.xlollx.songport.sync.WantedToServer.Kind.UNREACHABLE -> ctx.getString(R.string.server_err_unreachable)
        com.xlollx.songport.sync.WantedToServer.Kind.TOKEN -> ctx.getString(R.string.server_err_token, ctx.getString(R.string.server_locks_title))
        com.xlollx.songport.sync.WantedToServer.Kind.OLD -> ctx.getString(R.string.server_locks_old)
        com.xlollx.songport.sync.WantedToServer.Kind.OTHER -> ctx.getString(R.string.server_locks_refused, r.why)
    }
}

/** One song: tick to say it is got; under it the album, where it comes from and since when. */
@Composable
private fun WantedRow(w: Wanted.Want, withAlbum: Boolean, locale: String, buy: Boolean = true, onTick: (Boolean) -> Unit) {
    val since = remember(w.firstSeen) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(w.firstSeen)) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = w.got, onCheckedChange = onTick)
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(w.toString(), style = MaterialTheme.typography.bodyMedium)
            val details = listOfNotNull(w.album.takeIf { withAlbum && it.isNotBlank() }, stringResource(R.string.tools_wanted_from, w.syncs.joinToString(", ") { it.syncName }, since))
            Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (buy) BuyMenu(WantedBuy.bandcamp(w), WantedBuy.qobuz(w, locale), w.id)
    }
}

/** A small cart icon: its menu opens the store's search page in the browser (plain links, nothing sent from here). */
@Composable
private fun BuyMenu(bandcamp: String, qobuz: String, key: String) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("wanted_buy_$key")) {
            Icon(Icons.Default.ShoppingCart, contentDescription = stringResource(R.string.wanted_buy), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.wanted_buy_bandcamp)) }, onClick = { open = false; openUrl(ctx, bandcamp) })
            DropdownMenuItem(text = { Text(stringResource(R.string.wanted_buy_qobuz)) }, onClick = { open = false; openUrl(ctx, qobuz) })
        }
    }
}

/**
 * "Also save to a folder": the folder (the system's picker, kept across restarts), the formats and
 * "one file per sync". What is chosen is in the settings, so it is still there after the screen is made anew.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WantedFolderSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val settings by store.state.collectAsState()
    val s = settings.settings
    val formats = remember(s.wantedFolderFormats) { WantedFolder.parseFormats(s.wantedFolderFormats) }
    fun rewrite() { scope.launch(Dispatchers.IO) { WantedFolderExport.run(ctx) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            store.updateSettings { it.copy(wantedFolder = uri.toString()) }
            rewrite()
        }
    }
    val lost = remember(s.wantedFolder) { WantedFolderExport.problem(ctx, s.wantedFolder) }
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.wanted_folder_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.wanted_folder_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (s.wantedFolder.isBlank()) stringResource(R.string.wanted_folder_none) else BackupExport.folderLabel(s.wantedFolder),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { pick.launch(null) }) { Text(stringResource(R.string.wanted_folder_pick)) }
        }
        if (s.wantedFolder.isNotBlank()) {
            lost?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                WantedFolder.FORMATS.forEach { f ->
                    val label = when (f) {
                        Wanted.Format.TEXT -> stringResource(R.string.format_text)
                        Wanted.Format.SIMPLE_CSV -> stringResource(R.string.format_simple_csv)
                        Wanted.Format.LIDARR -> stringResource(R.string.tools_wanted_lidarr)
                        else -> f.name
                    }
                    FilterChip(selected = f in formats, onClick = {
                        // At least one stays: a folder with no format would write nothing.
                        val next = if (f in formats) formats - f else formats + f
                        if (next.isNotEmpty()) { store.updateSettings { it.copy(wantedFolderFormats = WantedFolder.formatsString(next)) }; rewrite() }
                    }, label = { Text(label) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.wanted_folder_per_sync), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = s.wantedFolderPerSync, onCheckedChange = { on -> store.updateSettings { it.copy(wantedFolderPerSync = on) }; rewrite() })
            }
            TextButton(onClick = { store.updateSettings { it.copy(wantedFolder = "") } }) { Text(stringResource(R.string.wanted_folder_stop)) }
        }
        // Only with "Coordinate with my server" set up: the phone's list also goes to the Trackhop server, which has its own folder.
        val coordinated = remember { runCatching { com.xlollx.songport.sync.ServerLocks.config(ctx.env) }.getOrNull() != null }
        if (coordinated) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.wanted_send_server), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.wanted_send_server_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = s.wantedSendToServer, onCheckedChange = { on ->
                    store.updateSettings { it.copy(wantedSendToServer = on) }
                    if (on) scope.launch(Dispatchers.IO) { com.xlollx.songport.sync.WantedToServer.afterSync(ctx.env, store.data) }
                })
            }
        }
    }
}
