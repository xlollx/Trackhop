package com.xlollx.songport.ui

import com.xlollx.songport.providers.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.KeptKind
import com.xlollx.songport.sync.PlaylistFolders
import com.xlollx.songport.sync.PublicProfile
import com.xlollx.songport.sync.PublicProfiles
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Trasferimento in blocco: molte playlist di un servizio verso un altro. Ogni playlist diventa una
 * sync normale (destinazione "da creare", stesso nome), cosi' resta in Sync per rieseguirla o
 * programmarla; le sync partono una dopo l'altra in un solo lavoro, per non far scattare i limiti
 * dei servizi tutte insieme. Una playlist che ha gia' una sync verso quel servizio non ne riceve
 * un'altra: si riesegue quella.
 *
 * With [profile], the source is that public profile: its playlists alone, all ticked, and the ones made later if it is followed.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TransferScreen(onClose: () -> Unit, onDone: () -> Unit, profile: PublicProfiles.Ref? = null) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    ScreenBackHandler(onClose)

    var opened by remember(profile) { mutableStateOf<Pair<MusicProvider, PublicProfile>?>(null) }
    // Come nell'editor: i connettori collegati, piu' "File" (sempre disponibile) come destinazione.
    val connected = remember { Connections.connected(com.xlollx.songport.platform.AndroidEnv.of(ctx)) }
    val sources = connected.filter { it.requiresAuth }
    val targets = (connected + LocalFilesProvider).distinctBy { it.id }.filter { it.canWrite && it.canCreatePlaylists }.filter { profile == null || opened?.first?.id != it.id }
    var srcId by remember { mutableStateOf(sources.firstOrNull()?.id ?: "") }
    var dstId by remember { mutableStateOf(targets.firstOrNull { it.id != srcId }?.id ?: "") }
    val src = if (profile != null) opened?.first else sources.firstOrNull { it.id == srcId }
    val dst = targets.firstOrNull { it.id == dstId }

    var lists by remember { mutableStateOf<List<Playlist>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var schedule by remember { mutableStateOf(Schedule.MANUAL) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }

    var folder by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(profile, if (profile == null) srcId else "", reload) {
        lists = null; error = null; checked = emptySet(); folder = null
        if (profile != null) {
            try {
                val (p, of) = withContext(Dispatchers.IO) { PublicProfiles.open(com.xlollx.songport.platform.AndroidEnv.of(ctx), profile) }
                opened = p to of; srcId = p.id
                if (dstId == p.id) dstId = targets.firstOrNull { it.id != p.id }?.id ?: ""
                lists = of.playlists; checked = of.playlists.map { it.id }.toSet()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx); lists = emptyList() }
            return@LaunchedEffect
        }
        val p = src ?: return@LaunchedEffect
        try {
            val base = p.playlists(ctx)
            val all = (p.libraryEntries(ctx, asTarget = false) + base).once()
            lists = all
            // Where the service has folders: the list is there meanwhile, and the ticks already given stay.
            lists = com.xlollx.songport.sync.PlaylistFolders.inFolders(com.xlollx.songport.platform.AndroidEnv.of(ctx), p, all)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx); lists = emptyList() }
    }

    // Sync gia' esistenti da questa origine verso la destinazione scelta, per playlist.
    val existing = remember(srcId, dstId, store.data.syncs) {
        store.data.syncs.filter { it.source.provider == srcId && it.target.provider == dstId && it.source.playlistId != null }
            .associateBy { it.source.playlistId!! }
    }

    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { Text(stringResource(if (profile != null) R.string.profile_title else R.string.transfer_title)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                actions = { HelpButton(Helps.transfer) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            if (profile == null) {
                Text(stringResource(R.string.transfer_from), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                ServiceChips(sources, srcId) { srcId = it }
                Spacer(Modifier.height(10.dp))
            } else opened?.let { (p, of) ->
                PrefRow(null, of.name, p.label(ctx) + " \u00b7 " + pluralStringResource(R.plurals.collection_playlists_n, of.playlists.size, of.playlists.size) + "\n" + stringResource(R.string.profile_lists, of.name), Modifier.testTag("profile_head"), leading = { ProviderBadge(p) }, chevron = false)
            }
            Text(stringResource(R.string.transfer_to), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            ServiceChips(targets, dstId) { dstId = it }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.editor_schedule), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Schedule.entries.forEach { s -> FilterChip(selected = schedule == s, onClick = { schedule = s }, label = { Text(scheduleLabel(s)) }) }
            }
            Spacer(Modifier.height(10.dp))
            if (profile == null && src != null && dst != null && srcId != dstId) {
                if (account) WholeAccountSheet(src, dst, schedule, { account = false }) { said -> account = false; scope.launch { snackbar.showSnackbar(said); onDone() } }
            }

            val all = lists
            when {
                srcId == dstId && srcId.isNotEmpty() -> Text(stringResource(R.string.transfer_same_service), color = MaterialTheme.colorScheme.error)
                all == null -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.width(20.dp).height(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.loading)) }
                error != null && isNetText(ctx, error) -> NetErrorState(error, onRetry = { reload++ })
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                all.isEmpty() -> Text(stringResource(R.string.transfer_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    val groups = remember(all) { PlaylistFolders.groups(all) }
                    val only = groups.firstOrNull { it.id == folder }
                    val seen = only?.playlists ?: all
                    val fits = { pl: Playlist -> dst?.supportsLibrary(pl.id, asTarget = true) != false }
                    val kept = remember(srcId, store.data.settings.keptFolders) { store.data.settings.keptFolders.filter { it.provider == srcId }.map { it.folderId }.toSet() }
                    if (groups.isNotEmpty() && profile == null) FolderChips(groups, only?.id) { folder = it }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { checked = checked + seen.filter(fits).map { it.id } }) { Text(stringResource(R.string.transfer_select_all)) }
                        TextButton(onClick = { checked = emptySet() }) { Text(stringResource(R.string.transfer_select_none)) }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        // In the list, to scroll away with it: a small screen has little room above it.
                        if (profile == null && src != null && dst != null && only == null) item(key = "whole:account") {
                            PrefRow(null, stringResource(R.string.whole_title), stringResource(R.string.whole_desc, src.label(ctx)), Modifier.testTag("whole_account")) { account = true }
                        }
                        // A profile is no folder among others: its name is above.
                        for ((g, inside) in if (profile != null) listOf(null to seen) else PlaylistFolders.shelves(seen)) {
                        // The folders around the one shown are not headings of their own.
                        if (g != null && (only == null || g.path.size >= only.path.size)) item(key = "folder:" + g.id) {
                            val inIt = g.playlists.filter(fits).map { it.id }
                            FolderHead(g, g.path.size > (only?.path?.size ?: 1), inIt.count { it in checked }, inIt.size, g.id in kept) { on -> checked = if (on) checked + inIt else checked - inIt.toSet() }
                        }
                        items(inside, key = { it.id }) { pl ->
                            val on = pl.id in checked
                            val allowed = fits(pl)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(start = if (profile != null) 0.dp else (16 * pl.folders.size).dp).clickable(enabled = allowed) { checked = if (on) checked - pl.id else checked + pl.id },
                            ) {
                                Checkbox(checked = on && allowed, enabled = allowed, onCheckedChange = { checked = if (it) checked + pl.id else checked - pl.id })
                                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                    Text(pl.name, style = MaterialTheme.typography.bodyMedium)
                                    val detail = listOfNotNull(
                                        if (pl.trackCount >= 0) stringResource(R.string.tracks_count, pl.trackCount) else null,
                                        if (pl.id in existing) stringResource(R.string.transfer_existing) else null,
                                        if (!allowed) stringResource(R.string.transfer_unsupported, dst?.label(ctx) ?: "") else null,
                                    ).joinToString(" · ")
                                    if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        if (busy) { CircularProgressIndicator(Modifier.width(20.dp).height(20.dp)); Spacer(Modifier.width(8.dp)) }
                        Button(enabled = !busy && checked.isNotEmpty() && dst != null && src != null && srcId != dstId, onClick = { confirm = true }) {
                            Text(pluralStringResource(R.plurals.transfer_run, checked.size, checked.size))
                        }
                    }
                    // Second step: nothing is created until the summary is confirmed (05/11: syncs left on
                    // Manual had to be fixed one by one after they had all started).
                    if (confirm && src != null && dst != null) {
                        val chosen = all.filter { it.id in checked && dst.supportsLibrary(it.id, asTarget = true) }
                        val reused = chosen.count { it.id in existing }
                        val fresh = chosen.size - reused
                        var startNow by remember { mutableStateOf(true) }
                        val ways = remember(dstId) { FolderWays(dst, profile != null) }
                        // All of it is ticked; a folder inside one that is comes with it.
                        val whole = groups.filter { g -> g.playlists.all { it.id in checked } }.let { w -> w.filter { g -> w.none { it.id != g.id && it.path.size < g.path.size && g.path.any { f -> f.id == it.id } } } }
                        // A profile is followed also without the playlists left out: only what comes later is new.
                        val keep = ways.keep && (whole.isNotEmpty() || profile != null)
                        val every = if (keep && schedule == Schedule.MANUAL) Schedule.DAILY else schedule
                        SheetDialog(
                            onDismissRequest = { confirm = false },
                            title = { Text(stringResource(R.string.transfer_confirm_title)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(stringResource(R.string.transfer_confirm_route, src.label(ctx), dst.label(ctx)), style = MaterialTheme.typography.titleSmall)
                                    if (fresh > 0) Text("• " + pluralStringResource(R.plurals.transfer_confirm_new, fresh, fresh))
                                    if (reused > 0) Text("• " + pluralStringResource(if (startNow) R.plurals.transfer_confirm_rerun else R.plurals.transfer_confirm_kept, reused, reused))
                                    if (fresh > 0) {
                                        Text("• " + stringResource(R.string.editor_schedule) + ": " + scheduleLabel(every).let { if (every != schedule) stringResource(R.string.schedule_needed, it) else it })
                                        Text("• " + stringResource(R.string.transfer_confirm_adds_only, dst.label(ctx)))
                                    }
                                    chosen.firstOrNull { it.folders.isNotEmpty() }?.let { FolderWaysTicks(ways, dst, it, whole.isNotEmpty() || profile != null) }
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { startNow = !startNow }) {
                                        Checkbox(checked = startNow, onCheckedChange = { startNow = it })
                                        Text(stringResource(R.string.transfer_confirm_start_now))
                                    }
                                }
                            },
                            confirmButton = {
                                MainButton(enabled = startNow || fresh > 0 || keep, onClick = {
                                    confirm = false
                                    busy = true
                                    val run = startNow
                                    scope.launch {
                                        val ids = chosen.map { pl ->
                                            val job = existing[pl.id] ?: SyncJob(
                                                id = UUID.randomUUID().toString(),
                                                name = pl.name,
                                                source = PlaylistRef(provider = srcId, playlistId = pl.id, playlistName = pl.name),
                                                // Liked songs, albums and artists go to the same library slot on the target.
                                                target = if (MusicProvider.isLibrary(pl.id)) PlaylistRef(provider = dstId, playlistId = pl.id, playlistName = pl.name) else PlaylistFolders.target(dst, pl, ways.placing),
                                                schedule = every,
                                            ).also { store.upsertJob(it); Scheduler.apply(ctx, it) }
                                            job.id
                                        }
                                        val full = keep && if (opened != null) FolderSyncs.keep(com.xlollx.songport.platform.AndroidEnv.of(ctx), srcId, opened!!.second.shelf, dstId, every, ways.placing, all.map { it.id }, kind = KeptKind.PROFILE) == null
                                            else whole.any { g -> FolderSyncs.keep(com.xlollx.songport.platform.AndroidEnv.of(ctx), srcId, g.path, dstId, every, ways.placing, g.playlists.map { it.id }) == null }
                                        if (run) {
                                            Scheduler.runInSequence(ctx, ids)
                                            snackbar.showSnackbar(ctx.getString(R.string.transfer_started, ids.size))
                                        } else {
                                            snackbar.showSnackbar(ctx.getString(R.string.transfer_created, fresh))
                                        }
                                        if (full) snackbar.showSnackbar(ctx.getString(R.string.folder_full, FolderSyncs.MAX))
                                        busy = false
                                        onDone()
                                    }
                                }) { Text(stringResource(if (startNow) R.string.transfer_confirm_create_start else R.string.transfer_confirm_create)) }
                            },
                            dismissButton = { QuietButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ServiceChips(available: List<MusicProvider>, selected: String, onSelect: (String) -> Unit) {
    val ctx = LocalContext.current
    ServicePicker(available, selected, onSelect)
}
