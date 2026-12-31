package com.xlollx.songport.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.MultiMatches
import com.xlollx.songport.sync.MatchView
import com.xlollx.songport.sync.SavedMatches
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat

const val MATCH_VIEW_ROW_TAG = "match_view_row_"
/** A multi sync's playlist to look at, by the id of the sync that brings the songs to it. */
const val MATCH_VIEW_LIST_TAG = "match_view_list_"

/**
 * "See matches" (2.3), from a sync's menu: its songs one by one, the song on the source and the one
 * matched to it on the target, with how it was matched. All from what the app keeps ([MatchView]):
 * opening it asks no service. The playlist can be read once, by a tap, to list every song of it,
 * those no run has reported included. A row's menu changes the match (the Saved matches sheet's own
 * search), forgets it, blacklists the song or searches it on the target's site.
 *
 * A multi sync ([MultiMatches]) shows one of its playlists at a time, chosen at the top; its songs are all listed at once,
 * and the read only gives the names of those on that playlist.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MatchViewScreen(start: SyncJob, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val group = remember(data.groups, start) { MultiMatches.groupOf(data, start) }
    val lists = remember(data.jobs, group) { group?.let { MultiMatches.members(ctx.env, it) }.orEmpty() }
    var chosenList by rememberSaveable(start.id) { mutableStateOf(start.id) }
    val member = lists.firstOrNull { it.down.id == chosenList } ?: lists.firstOrNull()
    val job = member?.down ?: start
    var filter by rememberSaveable { mutableStateOf(MatchView.Filter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    var changeKey by rememberSaveable { mutableStateOf<String?>(null) }
    var kept by remember { mutableStateOf(SavedMatchesKept.names) }
    var members by remember(job.id) { mutableStateOf<Set<String>?>(SavedMatchesKept.members[job.id]) }
    // A multi sync's playlists read for their songs' names.
    var named by remember { mutableStateOf(emptySet<String>()) }
    var reading by remember { mutableStateOf(false) }
    ScreenBackHandler(onClose)

    // The multi sync's own list, on this device: null while it is read, empty when it cannot be.
    val songs by produceState<List<Track>?>(null, group?.id) { value = group?.let { g -> withContext(Dispatchers.IO) { MultiMatches.songs(ctx.env, g) }.orEmpty() } }
    val known by produceState<Pair<String, MultiMatches.Known>?>(null, member, data.pairStates, data.ignoredTracks, data.matchCache, data.reports) {
        value = member?.let { m -> withContext(Dispatchers.IO) { m.down.id to MultiMatches.known(ctx.env, m) } }
    }
    LaunchedEffect(job.id, songs) {
        songs?.takeIf { it.isNotEmpty() }?.let { l -> l.mapTo(LinkedHashSet()) { it.id }.let { SavedMatchesKept.members += job.id to it; members = it } }
    }
    val names = remember(data, kept, songs) { SavedMatches.names(data) + kept + MultiMatches.names(songs.orEmpty()) }
    LaunchedEffect(names) { withContext(Dispatchers.Default) { names.values.forEach(com.xlollx.songport.sync.SongSearch::text) } }
    val looking = group != null && (songs == null || known?.first != job.id)
    val rows = remember(data, names, members, known, looking) {
        if (looking) emptyList() else MatchView.rows(data, job, names, members, there = known?.second?.there.orEmpty(), out = known?.second?.out.orEmpty())
    }
    val shown = remember(rows, filter, query) { MatchView.select(rows, filter, query) }
    val num = remember { NumberFormat.getIntegerInstance() }
    val src = Providers.byId(job.source.provider)
    val dst = Providers.byId(job.target.provider)
    val dstName = dst?.displayName ?: job.target.provider
    val dstConnected = dst?.takeIf { !it.requiresAuth || it.isConnected(ctx.env) }

    // The one network read, asked for: the playlists' songs, named, and which ones the source lists.
    fun read() {
        if (reading) return
        reading = true
        scope.launch {
            val n = HashMap(SavedMatchesKept.names)
            var list: List<String>? = null
            for ((ref, isSource) in listOf(job.source to true, job.target to false)) {
                val id = ref.playlistId ?: continue
                val p = Providers.byId(ref.provider)?.takeIf { !it.requiresAuth || it.isConnected(ctx.env) } ?: continue
                val tracks = try { p.tracks(ctx.env, id) } catch (e: CancellationException) { throw e } catch (e: Exception) { continue }
                tracks.forEach { n[SavedMatches.nameKey(FileStore.family(p.id), it.id)] = it }
                if (isSource) list = tracks.map { it.id }.distinct()
            }
            SavedMatchesKept.names = n
            if (list != null) { SavedMatchesKept.members = SavedMatchesKept.members + (job.id to LinkedHashSet(list)); members = LinkedHashSet(list) }
            kept = n
            named = named + job.id
            reading = false
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Column { Text(stringResource(R.string.match_view_title), maxLines = 1); Text(listOfNotNull(group?.name ?: job.name.ifBlank { job.source.playlistName }, dstName.takeIf { group != null && lists.size < 2 }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (lists.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                lists.forEach { m ->
                    // Two playlists of one service are told apart by their names.
                    val twin = lists.count { it.playlist.provider == m.playlist.provider } > 1
                    FilterChip(
                        selected = m.down.id == job.id, onClick = { chosenList = m.down.id; openKey = null; changeKey = null },
                        label = { Text(nwayMember(m) + m.playlist.playlistName.takeIf { twin && it.isNotBlank() }?.let { " · $it" }.orEmpty()) },
                        leadingIcon = { ServiceLogo(Providers.byId(m.playlist.provider), 20.dp) },
                        modifier = Modifier.testTag(MATCH_VIEW_LIST_TAG + m.down.id),
                    )
                }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.saved_matches_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.syncs_find_clear)) } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    MatchView.Filter.ALL to R.string.saved_matches_all, MatchView.Filter.NOT_FOUND to R.string.saved_matches_not_found,
                    MatchView.Filter.TO_REVIEW to R.string.nf_review, MatchView.Filter.LOW to R.string.match_view_low,
                ).forEach { (f, label) ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(stringResource(label) + "  " + num.format(MatchView.count(rows, f))) })
                }
            }
            // Without the playlist read, the rows are what is remembered between the two services.
            val unnamed = group != null && job.id !in named && dstConnected != null && rows.any { it.state == MatchView.State.MATCHED && it.target?.title.isNullOrBlank() }
            if (if (group != null) unnamed else members == null) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (group != null) stringResource(R.string.match_view_names, dstName) else stringResource(R.string.match_view_partial, src?.displayName ?: job.source.provider, dstName),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (reading) CircularProgressIndicator(Modifier.padding(horizontal = 12.dp).size(18.dp), strokeWidth = 2.dp)
                else TextButton(onClick = ::read, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.match_view_read)) }
            }
            when {
                looking -> Unit
                rows.isEmpty() -> Text(stringResource(R.string.match_view_empty), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(24.dp))
                shown.isEmpty() -> Text(stringResource(R.string.saved_matches_no_results), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(24.dp))
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(shown, key = { it.key }) { row ->
                        MatchViewRow(
                            row, dstName, onChange = { changeKey = row.key; openKey = row.key },
                            onForget = { SavedMatches.forget(store, row.entry); scope.launch { snackbar.showSnackbar(ctx.getString(R.string.saved_matches_forgotten)) } },
                            onBlacklist = { artistOnly -> blacklistTrack(ctx, store, scope, snackbar, row.source, artistOnly) },
                            searchUrl = dstConnected?.webSearchUrl(ctx.env, listOf(row.source.artistLine, row.source.title).filter { it.isNotBlank() }.joinToString(" ")),
                            onOpen = if (row.there) null else ({ openKey = row.key; changeKey = null }),
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
    rows.firstOrNull { it.key == openKey }?.let { row ->
        MatchSheet(
            row.entry, names, snackbar, startChanging = changeKey == row.key,
            onName = { k, t -> kept = kept + (k to t); SavedMatchesKept.names = SavedMatchesKept.names + (k to t) },
            onChosen = { MatchView.clearReview(store, job, row.source.id) },
        ) { openKey = null; changeKey = null }
    }
}

@Composable
private fun MatchViewRow(
    row: MatchView.Row, dstName: String, onChange: () -> Unit, onForget: () -> Unit, onBlacklist: (artistOnly: Boolean) -> Unit,
    searchUrl: String?, onOpen: (() -> Unit)?,
) {
    val ctx = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var menu by remember { mutableStateOf(false) }
    val whole = rememberWholeText()
    var blacklist by remember { mutableStateOf(false) }
    val url = searchUrl
    val sourceLine = row.source.takeIf { it.title.isNotBlank() }?.let { listOfNotNull(it.title, it.artistLine.ifBlank { null }).joinToString(" · ") }
        ?: stringResource(R.string.saved_matches_song_on, serviceName(row.entry.source, ctx, row.source.id))
    Row(
        Modifier.fillMaxWidth().testTag(MATCH_VIEW_ROW_TAG + row.source.id).wholeText(whole, onTap = onOpen).heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            CutText(sourceLine, whole, style = MaterialTheme.typography.bodyMedium)
            val to = when (row.state) {
                MatchView.State.NOT_FOUND -> stringResource(R.string.saved_matches_none_found)
                MatchView.State.IGNORED -> stringResource(R.string.saved_matches_ignored_line)
                MatchView.State.NOT_SEARCHED -> stringResource(R.string.match_view_not_searched)
                else -> row.target?.takeIf { it.title.isNotBlank() }?.let { listOfNotNull(it.title, it.artistLine.ifBlank { null }).joinToString(" · ") } ?: dstName
            }
            CutText("→ $to", whole, style = MaterialTheme.typography.bodySmall, color = muted)
            row.lengths?.let { (here, there) ->
                Text(stringResource(R.string.match_view_lengths, com.xlollx.songport.sync.Durations.format(here), com.xlollx.songport.sync.Durations.format(there)), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        Spacer(Modifier.width(8.dp))
        val how = row.how
        when {
            row.state == MatchView.State.NOT_FOUND -> StatusPill(stringResource(R.string.saved_matches_tag_not_found), Tone.Warning)
            row.state == MatchView.State.TO_REVIEW -> StatusPill(stringResource(R.string.nf_review) + (row.percent?.let { " $it%" } ?: ""), Tone.Warning)
            row.state == MatchView.State.MATCHED && how != null -> StatusPill(
                when (how) {
                    MatchView.How.MANUAL -> stringResource(R.string.match_view_how_manual)
                    MatchView.How.ISRC -> stringResource(R.string.match_view_how_isrc)
                    MatchView.How.PATH -> stringResource(R.string.match_view_how_path)
                    MatchView.How.EXACT -> stringResource(R.string.match_view_how_exact)
                    MatchView.How.FUZZY -> stringResource(R.string.match_view_how_fuzzy, row.percent ?: 0)
                },
                if (how == MatchView.How.MANUAL) Tone.Accent else if (row.low) Tone.Warning else Tone.Neutral,
            )
        }
        androidx.compose.foundation.layout.Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_actions)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (!row.there) DropdownMenuItem(text = { Text(stringResource(R.string.match_view_change)) }, onClick = { menu = false; onChange() })
                if (row.entry.keys.isNotEmpty()) DropdownMenuItem(text = { Text(stringResource(R.string.match_view_forget)) }, onClick = { menu = false; onForget() })
                if (row.source.title.isNotBlank()) DropdownMenuItem(text = { Text(stringResource(R.string.match_view_blacklist)) }, onClick = { menu = false; blacklist = true })
                if (url != null) DropdownMenuItem(text = { Text(stringResource(R.string.match_view_search_on, dstName)) }, onClick = {
                    menu = false
                    openSong(ctx, url)
                })
            }
            BlacklistMenu(blacklist, { blacklist = false }, row.source) { artistOnly -> onBlacklist(artistOnly) }
        }
    }
}
