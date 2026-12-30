package com.xlollx.songport.ui

import com.xlollx.songport.providers.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.model.UnplayableFix
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.Tools
import com.xlollx.songport.sync.Unplayable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the user decided for one dead entry; nothing happens until "Apply". */
private sealed class Decision {
    class Replace(val with: Track) : Decision()
    object Remove : Decision()
    object Skip : Decision()
}

/**
 * Tracks a service lists but can no longer play, playlist by playlist, each with a playable
 * version proposed by the sync's own matching: accept it, search another, remove the entry or
 * skip it, then apply everything in one go. The originals are kept, so the change can be undone.
 * With [playlistId] (from the news about the playlists) that one is looked through at once.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UnplayableScreen(provider: MusicProvider, playlistId: String? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val engine = remember { SyncEngine(ctx) }
    val policy = remember { MatchPolicy() }
    var lists by remember(provider.id) { mutableStateOf<List<Playlist>?>(null) }
    // null = every playlist of the service.
    var chosen by remember(provider.id) { mutableStateOf<Playlist?>(null) }
    var scan by remember(provider.id) { mutableStateOf<LibraryTools.UnplayableScan?>(null) }
    var scanning by remember { mutableStateOf<String?>(null) }
    // How many times what the page shows was asked anew.
    var runs by remember { mutableIntStateOf(0) }
    // Goes on when the page is left: a page opened meanwhile shows it too.
    val working = UnplayableWork.running.collectAsState().value[provider.id]
    var confirm by remember { mutableStateOf(false) }
    val proposals = remember(provider.id) { mutableStateMapOf<String, LibraryTools.Proposal?>() }
    val decisions = remember(provider.id) { mutableStateMapOf<String, Decision>() }
    var openKey by remember { mutableStateOf<String?>(null) }
    // The one playlist looked at, whose last fix can be undone from here.
    var one by remember(provider.id) { mutableStateOf<String?>(null) }
    var undoable by remember(provider.id) { mutableStateOf<UnplayableFix?>(null) }
    val ended by UnplayableWork.ended.collectAsState()
    LaunchedEffect(one, working == null, ended) { undoable = if (working != null) null else one?.let { Tools.lastUnplayableFix(ctx, provider, it) } }
    BackHandler { onClose() }

    LaunchedEffect(provider.id) {
        if (!provider.detectsUnplayable) return@LaunchedEffect
        lists = try { Tools.unplayableTargets(ctx, provider) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            snackbar.showSnackbar(e.userMessage(ctx)); emptyList()
        }
    }

    fun keyOf(pl: Playlist, e: UnplayableEntry) = pl.id + "|" + e.key

    /** One proposal per entry, searched in the background; a sure one is accepted beforehand. */
    suspend fun propose(playlist: Playlist, entries: List<UnplayableEntry>) = entries.forEach { e ->
        val k = keyOf(playlist, e)
        val p = try { Tools.proposeReplacement(ctx, provider, e, policy) } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { null }
        proposals[k] = p
        if (p?.sure == true && k !in decisions) decisions[k] = Decision.Replace(p.track)
    }

    fun runScan() {
        val targets = chosen?.let { listOf(it) } ?: lists ?: return
        val run = ++runs
        scanning = ""
        scan = null
        proposals.clear(); decisions.clear(); openKey = null
        scope.launch {
            val r = try { Tools.scanUnplayable(ctx, provider, targets) { scanning = it } } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(e.userMessage(ctx)); null
            }
            scanning = null
            // An undo asked meanwhile: what was read is of before it.
            if (run != runs) return@launch
            scan = r
            one = targets.singleOrNull()?.id
            r?.found?.forEach { propose(it.playlist, it.entries) }
        }
    }

    // Once: back from another app or turned, the page stays as it was left.
    var started by rememberSaveable(provider.id, playlistId) { mutableStateOf(false) }
    LaunchedEffect(lists) {
        val one = lists?.firstOrNull { it.id == playlistId } ?: return@LaunchedEffect
        if (!started) { started = true; chosen = one; runScan() }
    }

    fun undo(fix: UnplayableFix) {
        if (!UnplayableWork.undo(ctx, fix)) return
        // What it says of the fix before, with its own "Undo", is over.
        snackbar.currentSnackbarData?.dismiss()
        // The old entries are back: what the page shows is of before.
        runs++
        scan = null
        proposals.clear(); decisions.clear(); openKey = null
    }
    PutBackResults(snackbar, onUndo = { undo(it) })

    /** "Keep it, don't ask again": out of the list, and not in the next one either. */
    fun leave(playlist: Playlist, e: UnplayableEntry) {
        LibraryTools.leaveUnplayable(ctx.env, provider, playlist.id, e, playlist.name, proposals[keyOf(playlist, e)]?.track)
        decisions.remove(keyOf(playlist, e)); openKey = null
        val r = scan ?: return
        // The answer is about the song: another copy of it in the same playlist goes with it.
        val (out, rest) = r.found.first { it.playlist.id == playlist.id }.entries.partition { it.track.id == e.track.id }
        out.forEach { decisions.remove(keyOf(playlist, it)) }
        scan = r.copy(
            found = r.found.mapNotNull { u -> if (u.playlist.id != playlist.id) u else if (rest.isEmpty()) null else u.copy(entries = rest) },
            fine = r.fine + LibraryTools.Unplayables(playlist, out),
        )
    }

    fun apply() {
        val r = scan ?: return
        snackbar.currentSnackbarData?.dismiss()
        UnplayableWork.start(provider.id, undoing = false) { onProgress ->
            var replaced = 0
            var removed = 0
            var atEnd = false
            var still = 0
            var lastFix: UnplayableFix? = null
            // What is done, playlist by playlist: whatever stops the rest, it is not asked of the service again.
            val done = HashSet<String>()
            val again = ArrayList<LibraryTools.Unplayables>()
            var toDo = 0
            // Why the service stopped, and what it said of a song it refused.
            var why: Exception? = null
            var refusal: Exception? = null
            try {
                for (u in r.found) {
                    fun key(e: UnplayableEntry) = keyOf(u.playlist, e)
                    val replace = u.entries.mapNotNull { e -> (decisions[key(e)] as? Decision.Replace)?.let { e to it.with } }
                    val removeOnly = u.entries.filter { e -> decisions[key(e)] is Decision.Remove }
                    val asked = replace.map { it.first } + removeOnly
                    // It has stopped on a playlist before this one: the others wait with it.
                    if (why != null) { toDo += asked.size; continue }
                    val res = try { Tools.applyUnplayable(ctx, provider, u.playlist, replace, removeOnly, onProgress, offered = removeOnly.mapNotNull { e -> proposals[key(e)]?.let { e.track.id to it.track.id } }.toMap()) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        why = e; toDo += asked.size
                        continue
                    }
                    replaced += res.replaced; removed += res.removed; atEnd = atEnd || res.atEnd
                    if (res.fix != null) lastFix = res.fix
                    toDo += res.toDo
                    if (res.stopped) why = res.why else refusal = res.why ?: refusal
                    val left = (res.left + res.refused + res.stays).toSet()
                    asked.filter { it !in left }.forEach { done += key(it) }
                    // Its new version is in: only taking the old entry out is left. A refused version is to be chosen again.
                    res.stays.forEach { decisions[key(it)] = Decision.Remove }
                    res.refused.forEach { decisions.remove(key(it)); proposals[key(it)] = null }
                    // What went in does not play either: to be chosen for, as what the check found.
                    if (res.unplayable.isNotEmpty()) again += LibraryTools.Unplayables(u.playlist, res.unplayable)
                    still += res.unplayable.size
                }
            } finally {
                done.forEach { decisions.remove(it) }
                // What is left to look at: the entries skipped, without a decision, or not done, and those that came of it.
                (scan ?: r).let { now ->
                    scan = now.copy(found = now.found.mapNotNull { u ->
                        val rest = u.entries.filter { e -> keyOf(u.playlist, e) !in done } + again.filter { it.playlist.id == u.playlist.id }.flatMap { it.entries }
                        if (rest.isEmpty()) null else u.copy(entries = rest.distinctBy { it.key }.sortedBy { it.index })
                    })
                }
                if (toDo == 0) decisions.clear()
            }
            again.forEach { a -> a.entries.forEach { proposals.remove(keyOf(a.playlist, it)) } }
            if (again.isNotEmpty()) scope.launch { again.forEach { propose(it.playlist, it.entries) } }
            one = r.found.singleOrNull()?.playlist?.id
            val reason = (why ?: refusal)?.userMessage(ctx).orEmpty()
            val fix = lastFix
            PutBacks.say(
                if (fix == null && toDo > 0) PutBacks.Done(reason, null) else PutBacks.Done(
                    listOf(
                        if (toDo > 0) ctx.getString(R.string.unplayable_to_do, toDo, reason).trim() else "",
                        LibraryTools.atEndNote(ctx.env, provider, atEnd),
                        if (still > 0) ctx.getString(R.string.unplayable_still, provider.displayName, still) else "",
                    ).fold(ctx.getString(R.string.unplayable_done, replaced, removed), UnplayableWork::said),
                    fix.takeIf { r.found.size == 1 },
                ),
            )
        }
    }

    val decided = decisions.values.count { it !is Decision.Skip }
    val toReplace = decisions.values.count { it is Decision.Replace }
    val toRemove = decisions.values.count { it is Decision.Remove }

    if (confirm) {
        FitDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.unplayable_confirm_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.unplayable_confirm_body, toReplace, toRemove))
                    if (!provider.canRemoveTracks) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.unplayable_no_removal, provider.displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = { MainButton(onClick = { confirm = false; apply() }) { Text(stringResource(R.string.unplayable_apply, decided)) } },
            dismissButton = { QuietButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    ThemedScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ThemedTopAppBar(
                title = { Text(stringResource(R.string.unplayable_title, provider.label(ctx)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                actions = { HelpButton(Helps.unplayable) },
            )
        },
        bottomBar = {
            val a = working
            if (decided > 0 || a != null) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                    if (a != null) {
                        CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(workText(a), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }); Spacer(Modifier.width(12.dp))
                    }
                    if (decided > 0) Button(enabled = a == null && scanning == null, onClick = { confirm = true }) { Text(stringResource(R.string.unplayable_apply, decided)) }
                }
            }
        },
    ) { padding ->
        if (!provider.detectsUnplayable) {
            Text(stringResource(R.string.unplayable_unsupported, provider.displayName), modifier = Modifier.padding(padding).padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@ThemedScaffold
        }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(stringResource(R.string.tools_unplayable_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                val items = lists
                if (items == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.loading)) }
                } else {
                    run {
                        val all = stringResource(R.string.unplayable_all_playlists)
                        PlaylistChoice(
                            stringResource(R.string.editor_playlist), items, chosen, provider, onPick = { chosen = it }, title = chosen?.name ?: all,
                            first = { close -> item("all") { PickerRow(all, onClick = { chosen = null; close() }, selected = chosen == null) { PlaylistThumb(all, null, 48.dp, icon = androidx.compose.material.icons.Icons.Filled.LibraryMusic) } } },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        val s = scanning
                        if (s != null) {
                            CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.unplayable_scanning, s), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        } else Spacer(Modifier.weight(1f))
                        val fix = undoable
                        if (fix != null && scanning == null) {
                            TextButton(enabled = working == null, onClick = { undo(fix) }) { Text(stringResource(R.string.unplayable_undo_last, fix.swaps.size)) }
                            Spacer(Modifier.width(8.dp))
                        }
                        OutlinedButton(enabled = scanning == null && working == null && items.isNotEmpty(), onClick = { runScan() }) { Text(stringResource(R.string.unplayable_scan)) }
                    }
                }
            }
            val r = scan
            if (r != null) {
                item {
                    if (r.count == 0) Text(pluralStringResource(R.plurals.unplayable_none_in, r.playlists, r.playlists), style = MaterialTheme.typography.bodyMedium)
                    else {
                        // Two counts, each with its own plural: the tracks, then the playlists they are in.
                        val tracks = pluralStringResource(R.plurals.unplayable_tracks_count, r.count, r.count)
                        Text(pluralStringResource(R.plurals.unplayable_found_in, r.found.size, tracks, r.found.size), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.unplayable_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (r.fine.isNotEmpty()) FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.unplayable_fine, r.fine.sumOf { it.entries.size }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(enabled = working == null, onClick = {
                            LibraryTools.askAgain(ctx.env, provider, r.fine)
                            scan = r.copy(fine = emptyList(), found = (r.found + r.fine).groupBy { it.playlist.id }.values.map { l -> l[0].copy(entries = l.flatMap { it.entries }.sortedBy { it.index }) })
                            scope.launch { r.fine.forEach { propose(it.playlist, it.entries) } }
                        }) { Text(stringResource(R.string.unplayable_fine_again)) }
                    }
                    r.failed.forEach { Text("${it.name}: ${it.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
                r.found.forEach { u ->
                    item(key = "pl-" + u.playlist.id) {
                        Text(u.playlist.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(u.entries, key = { keyOf(u.playlist, it) }) { e ->
                        val k = keyOf(u.playlist, e)
                        val proposal = proposals[k]
                        val searched = k in proposals
                        val decision = decisions[k]
                        CollapsibleRow(
                            track = e.track, expanded = openKey == k, onToggle = { openKey = if (openKey == k) null else k },
                            trailing = { ReasonPill(e.reason) },
                            below = {
                                Spacer(Modifier.height(6.dp))
                                if (remember(k) { LibraryTools.putInByTrackhop(ctx.env, provider, e) })
                                    Text(stringResource(R.string.unplayable_put_in, provider.displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 6.dp))
                                when (decision) {
                                    is Decision.Replace -> Text(stringResource(R.string.unplayable_decided_replace, decision.with.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    is Decision.Remove -> Text(stringResource(R.string.unplayable_decided_remove), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    is Decision.Skip -> Text(stringResource(R.string.unplayable_skip), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    null -> when {
                                        !searched -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.unplayable_searching), style = MaterialTheme.typography.bodySmall) }
                                        proposal == null -> Text(stringResource(R.string.unplayable_no_proposal), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        else -> Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                if (e.relinked != null) stringResource(R.string.unplayable_relinked, proposal.track.toString())
                                                else stringResource(R.string.unplayable_proposal, proposal.track.toString(), (proposal.score * 100).toInt()),
                                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            FilledTonalButton(onClick = { decisions[k] = Decision.Replace(proposal.track) }) { Text(stringResource(R.string.review_use_this)) }
                                        }
                                    }
                                }
                            },
                        ) {
                            MatchSearch(
                                initialQuery = if (!e.named) "" else if (e.track.artists.isEmpty()) e.track.title else "${e.track.artistLine} - ${e.track.title}",
                                targetName = provider.label(ctx),
                                pickLabel = stringResource(R.string.review_use_this),
                                search = { q -> engine.searchOn(provider, u.playlist.id, policy, q, e.track) },
                                onPick = { t -> decisions[k] = Decision.Replace(t); openKey = null },
                                onError = { msg -> scope.launch { snackbar.showSnackbar(msg.ifBlank { ctx.getString(R.string.error_generic) }) } },
                                autoSearch = false,
                                webSearchUrl = remember(provider) { provider.webSearch(ctx) },
                                extraActions = { busy ->
                                    if (provider.canRemoveTracks) TextButton(enabled = !busy, onClick = { decisions[k] = Decision.Remove; openKey = null }) { Text(stringResource(R.string.unplayable_remove_only)) }
                                    TextButton(enabled = !busy, onClick = { decisions[k] = Decision.Skip; openKey = null }) { Text(stringResource(R.string.unplayable_skip)) }
                                    TextButton(enabled = !busy && working == null, onClick = { leave(u.playlist, e) }) { Text(stringResource(R.string.unplayable_keep)) }
                                    if (decision != null) TextButton(enabled = !busy, onClick = { decisions.remove(k); openKey = null }) { Text(stringResource(R.string.unplayable_undecide)) }
                                },
                            )
                        }
                    }
                }
                // What is still undecided, all at once: the entries already decided stay as they are.
                val undecided = r.found.flatMap { u -> u.entries.map { keyOf(u.playlist, it) } }.filter { it !in decisions }
                if (undecided.isNotEmpty()) item(key = "undecided") {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pluralStringResource(R.plurals.unplayable_undecided, undecided.size, undecided.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (provider.canRemoveTracks) {
                            Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(enabled = working == null, onClick = { undecided.forEach { decisions[it] = Decision.Remove }; openKey = null }) { Text(stringResource(R.string.unplayable_remove_all)) }
                        }
                        Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(enabled = working == null, onClick = { undecided.forEach { decisions[it] = Decision.Skip }; openKey = null }) { Text(stringResource(R.string.unplayable_skip_all)) }
                    }
                }
            }
        }
    }
}

/** Why the service refuses the entry, in a word; nothing when it did not say. */
@Composable
private fun ReasonPill(reason: String) {
    // An entry's state inside a list: a dot. Still there under other terms: a warning; gone: an error.
    val (res, tone) = when (reason) {
        Unplayable.REASON_MARKET -> R.string.unplayable_reason_market to Tone.Warning
        Unplayable.REASON_PRODUCT -> R.string.unplayable_reason_product to Tone.Warning
        Unplayable.REASON_EXPLICIT -> R.string.unplayable_reason_explicit to Tone.Warning
        Unplayable.REASON_PRIVATE -> R.string.unplayable_reason_private to Tone.Error
        Unplayable.REASON_DELETED -> R.string.unplayable_reason_deleted to Tone.Error
        else -> R.string.unplayable_reason_unknown to Tone.Neutral
    }
    StatusDot(stringResource(res), tone)
    Spacer(Modifier.width(6.dp))
}
