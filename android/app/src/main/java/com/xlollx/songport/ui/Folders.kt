package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.FolderPlacing
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.PlaylistFolders
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The folders of the pickers' playlists, kept a moment: a sheet opened again does not ask the service again. */
internal object FolderShelf {
    private const val KEEP = 120_000L
    private val read = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<String, List<PlaylistFolder>>>>()

    suspend fun inFolders(ctx: Context, p: MusicProvider, lists: List<Playlist>): List<Playlist> {
        if (!p.readsFolders) return lists
        val now = System.currentTimeMillis()
        val of = read[p.id]?.takeIf { now - it.first < KEEP }?.second
            ?: withContext(Dispatchers.IO) { PlaylistFolders.inFolders(ctx.env, p, lists) }.filter { it.folders.isNotEmpty() }.associate { it.id to it.folders }.also { read[p.id] = now to it }
        return if (of.isEmpty()) lists else lists.map { l -> of[l.id]?.let { l.copy(folders = it) } ?: l }
    }

    fun clear() = read.clear()
}

/** [items] of [provider] with the folders they are in, once it has said them: the list is there meanwhile. */
@Composable
internal fun withFolders(items: List<Playlist>?, provider: MusicProvider?): List<Playlist>? {
    val ctx = LocalContext.current
    if (items == null || provider == null || !provider.readsFolders) return items
    val there by produceState(items, items, provider.id) { value = items; value = FolderShelf.inFolders(ctx, provider, items) }
    return there
}

/** One folder at a time, or all: on one line, however many there are. [selected]: a folder's id. */
@Composable
internal fun FolderChips(groups: List<PlaylistFolders.Group>, selected: String?, modifier: Modifier = Modifier, onSelect: (String?) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()).testTag("folder_chips"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(stringResource(R.string.folder_all)) })
        groups.forEach { g -> FilterChip(selected = selected == g.id, onClick = { onSelect(g.id) }, label = { Text(g.name) }, leadingIcon = { Icon(Icons.Filled.Folder, null, Modifier.size(18.dp)) }) }
    }
}

/** A folder's heading over its playlists: its tick is all of theirs, the folders inside too. */
@Composable
internal fun FolderHead(g: PlaylistFolders.Group, under: Boolean, ticked: Int, of: Int, kept: Boolean, onTick: (Boolean) -> Unit) {
    val all = of > 0 && ticked == of
    val what = stringResource(R.string.transfer_folder_tick, g.name)
    Row(
        Modifier.fillMaxWidth().padding(start = (16 * (g.path.size - 1)).dp).clickable(enabled = of > 0, role = Role.Checkbox) { onTick(!all) }.testTag("folder_${g.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(if (all) ToggleableState.On else if (ticked > 0) ToggleableState.Indeterminate else ToggleableState.Off, { onTick(!all) }, Modifier.semantics { contentDescription = what }, enabled = of > 0)
        Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(g.heading(under), style = MaterialTheme.typography.titleSmall)
            Text(
                listOfNotNull(pluralStringResource(R.plurals.collection_playlists_n, g.playlists.size, g.playlists.size), stringResource(R.string.transfer_folder_kept).takeIf { kept }).joinToString(" \u00b7 "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The profile whose link was pasted or shared ([com.xlollx.songport.sync.PublicProfiles]): the page to copy playlists opens on it. */
internal object ProfileAsked {
    val ref = kotlinx.coroutines.flow.MutableStateFlow<com.xlollx.songport.sync.PublicProfiles.Ref?>(null)
}

/** How the copies of playlists in folders go, and whether later ones follow: what the sheet before a transfer asks. [profile]: following is what its link was pasted for. */
internal class FolderWays(to: MusicProvider, val profile: Boolean = false) {
    var placing by mutableStateOf(if (to.makesFolders) FolderPlacing.FOLDER else FolderPlacing.NONE)
    var keep by mutableStateOf(profile)
}

/** [example]: one of the playlists ticked that is in a folder; [whole]: whether all of some folder is ticked. */
@Composable
internal fun FolderWaysTicks(ways: FolderWays, to: MusicProvider, example: Playlist, whole: Boolean) {
    fun place(p: FolderPlacing, on: Boolean) { ways.placing = if (on) p else FolderPlacing.NONE }
    if (to.makesFolders) Tick("folder_put", stringResource(R.string.transfer_folder_put), null, ways.placing == FolderPlacing.FOLDER) { place(FolderPlacing.FOLDER, it) }
    Tick("folder_prefix", stringResource(R.string.transfer_folder_prefix), stringResource(R.string.transfer_folder_prefix_desc, PlaylistFolders.path(example.folders) + " / " + example.name), ways.placing == FolderPlacing.PREFIX) { place(FolderPlacing.PREFIX, it) }
    if (whole) Tick("folder_keep", stringResource(if (ways.profile) R.string.profile_keep else R.string.transfer_folder_keep), stringResource(if (ways.profile) R.string.profile_keep_desc else R.string.transfer_folder_keep_desc), ways.keep) { ways.keep = it }
}

@Composable
internal fun Tick(tag: String, text: String, about: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(text)
            if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------ on the page of the playlists' news

/** The look asked by hand and the answers: in the app's own scope, so leaving the page does not lose the syncs they make. */
internal object FolderRun {
    val run = AppRun<String>()

    private fun start(ctx: Context, said: (Context, Int) -> String, make: suspend (Context) -> List<SyncJob>) {
        val app = ctx.applicationContext
        run.start {
            val made = make(app)
            Scheduler.startMade(app, made)
            said(app, made.size)
        }
    }

    fun look(ctx: Context) = start(ctx, { app, n -> FolderSyncs.found(app.env, n) }) { FolderSyncs.look(it.env, all = true) }
    fun answer(ctx: Context, ids: List<String>, yes: Boolean) = start(ctx, { app, n -> if (n == 0) "" else app.resources.getQuantityString(R.plurals.folder_new, n, n) }) { app -> ids.flatMap { FolderSyncs.answer(app.env, it, yes) } }
}

/** The playlists that came to a folder; those that wait have their two answers under them. */
@Composable
internal fun ColumnScope.FolderRows(e: PlaylistNotices.Entry) {
    val ctx = LocalContext.current
    val busy by FolderRun.run.running.collectAsState()
    val ask = e.kind == PlaylistNotices.Kind.FOLDER_ASK
    if (ask) PrefBlock(indent = false) { Text(stringResource(R.string.folder_wait_desc), style = MaterialTheme.typography.bodySmall) }
    var open by rememberSaveable(e.id) { mutableStateOf(false) }
    if (!ask || open || e.came.size <= FolderSyncs.NAMES) NoticeSongs(null, e.came, e.more('c'))
    else {
        NoticeSongs(null, e.came.take(FolderSyncs.NAMES), 0)
        PrefBlock(indent = false) { TextButton(onClick = { open = true }, Modifier.testTag("folder_wait_more")) { Text(stringResource(R.string.notices_more, e.came.size - FolderSyncs.NAMES + e.more('c'))) } }
    }
    if (!ask) return
    val asked by produceState(emptyList<com.xlollx.songport.sync.KeptFolder>(), e, busy) {
        value = withContext(Dispatchers.IO) {
            val waiting = FolderSyncs.looks(ctx.env).filter { it.waiting.isNotEmpty() }.mapTo(HashSet()) { it.id }
            FolderSyncs.list(ctx.env).filter { it.id in waiting && it.provider == e.provider && it.folderId == e.playlistId }
        }
    }
    // Kept to more than one service: an answer for each.
    asked.forEach { k ->
        PrefBlock(indent = false) {
            if (asked.size > 1) Text(Providers.byId(k.target)?.label(ctx.env) ?: k.target, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton(enabled = !busy, onClick = { FolderRun.answer(ctx, listOf(k.id), true) }, modifier = Modifier.testTag("folder_yes_${k.id}")) { Text(stringResource(R.string.folder_wait_yes)) }
                TextButton(enabled = !busy, onClick = { FolderRun.answer(ctx, listOf(k.id), false) }, modifier = Modifier.testTag("folder_no_${k.id}")) { Text(stringResource(R.string.folder_wait_no)) }
            }
        }
    }
}

/** The folders kept in sync, how the last look at each went, and the way to stop; nothing where there is none. */
@Composable
internal fun FolderList(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val kept = remember { Store.get(ctx) }.state.collectAsState().value.settings.keptFolders
    val busy by FolderRun.run.running.collectAsState()
    val done by FolderRun.run.finished.collectAsState()
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        FolderRun.run.finished.value = null
        val text = r.getOrElse { it.userMessage(ctx) }
        if (text.isNotEmpty()) scope.launch { snackbar.showSnackbar(text) }
    }
    val news by PlaylistNotices.changes.collectAsState()
    val looks by produceState(emptyMap<String, FolderSyncs.Look>(), kept, busy, news) { value = withContext(Dispatchers.IO) { FolderSyncs.looks(ctx.env).associateBy { it.id } } }
    fun stop(k: com.xlollx.songport.sync.KeptFolder) { scope.launch { withContext(Dispatchers.IO) { FolderSyncs.stop(ctx.env, k.id) }; snackbar.showSnackbar(ctx.getString(R.string.folder_stopped, k.name)) } }
    var stopping by remember { mutableStateOf<com.xlollx.songport.sync.KeptFolder?>(null) }
    stopping?.let { k -> WholeStopSheet(k, { stopping = null }) { stop(k) } }
    if (kept.isEmpty()) return
    PrefSection(stringResource(R.string.folder_kept_title), Modifier.testTag("folder_list"), accent = JobColor.TEAL, description = stringResource(R.string.folder_kept_desc)) {
        kept.forEach { k ->
            val p = Providers.byId(k.provider)
            val l = looks[k.id]
            val all = k.kind == com.xlollx.songport.sync.KeptKind.ACCOUNT
            val how = when {
                l == null -> null
                l.failing > 0 -> stringResource(R.string.watch_failing, formatDate(l.failing), l.why)
                l.at > 0 -> stringResource(R.string.watch_last, formatDate(l.at))
                else -> null
            }
            val route = (p?.label(ctx.env) ?: k.provider) + " \u2192 " + (Providers.byId(k.target)?.label(ctx.env) ?: k.target)
            PrefRow(null, if (all) stringResource(R.string.whole_title) else k.name, listOfNotNull(route, how).joinToString("\n"), leading = { ProviderBadge(p) }, chevron = false, trailing = {
                IconButton(enabled = !busy, onClick = { if (all) stopping = k else stop(k) }, modifier = Modifier.testTag("folder_stop_${k.id}")) { Icon(Icons.Filled.Close, stringResource(R.string.folder_stop) + ": " + k.name) }
            })
        }
        if (busy) PrefBlock(indent = false) { WorkBar(null, Modifier.fillMaxWidth()) }
        PrefRow(Icons.Filled.Refresh, stringResource(R.string.watch_look), modifier = Modifier.testTag("folder_look"), enabled = !busy, chevron = false) { FolderRun.look(ctx) }
    }
}
