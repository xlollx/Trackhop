package com.xlollx.songport.ui

import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.ui.platform.testTag
import com.xlollx.songport.providers.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import kotlinx.coroutines.flow.update
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.SongSearch
import kotlinx.coroutines.launch

/**
 * The tracks of one playlist on a service, to see them and take some out: a search box narrows the list by
 * title, artist or album; each row can be ticked, and a row's menu ticks every track by the same
 * artist or from the same album. One confirmation, then one removal call for the whole selection.
 * Where the service lets no app remove tracks the list is only to look at: nothing to tick.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistTracksScreen(provider: MusicProvider, playlist: Playlist, onClose: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    // Selection by position: the same track can sit in a playlist twice.
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var confirming by remember { mutableStateOf(false) }
    // The removal runs outside this screen (see [Removals]): leaving it does not stop it, coming back shows how far it is.
    val removalKey = Removals.key(provider, playlist.id)
    val run = Removals.state.collectAsState().value[removalKey]
    val busy = run != null && !run.finished
    androidx.compose.runtime.DisposableEffect(removalKey) { Removals.watch(removalKey, 1); onDispose { Removals.watch(removalKey, -1) } }
    val scope = rememberCoroutineScope()
    // Likes just taken off: Amazon Music may go on listing them for some seconds, and here they are gone.
    var unliked by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(run?.finished) {
        if (run?.finished != true) return@LaunchedEffect
        val said = run.error?.let { ctx.getString(R.string.removal_not_done, run.failed, it) } ?: ctx.getString(R.string.tracks_removed, run.done)
        // Shown from the screen's scope: clearing the run restarts this effect, which would take the message with it.
        scope.launch { snackbar.showSnackbar(said) }
        if (provider.likesArePlaylist && provider.isLikes(playlist.id)) unliked = unliked + run.gone
        Removals.clear(removalKey)
        onChanged(); version++
    }
    // Saved albums, followed artists, podcasts: "items", not tracks.
    val library = MusicProvider.isLibrary(playlist.id)
    // The likes a service keeps as a playlist (Amazon Music): a song goes out by its heart.
    val likes = !library && provider.isLikes(playlist.id)
    val removable = provider.canRemoveTracks && provider.canWrite
    ScreenBackHandler(onClose)

    LaunchedEffect(version) {
        tracks = null; error = null; selected = emptySet()
        tracks = try { provider.tracks(ctx, playlist.id).filter { it.id !in unliked } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx); emptyList() }
    }

    val all = tracks.orEmpty()
    LaunchedEffect(all) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { all.forEach(SongSearch::text) } }
    val shown = remember(all, query) { if (query.isBlank()) all.indices.toList() else SongSearch.find(all.map(SongSearch::text), query) }

    if (confirming) {
        val n = selected.size
        FitDialog(
            onDismissRequest = { confirming = false },
            title = { Text(if (library) stringResource(R.string.library_remove_n, n) else pluralStringResource(R.plurals.tracks_remove_n, n, n)) },
            text = { Text(if (likes) stringResource(R.string.likes_remove_confirm, n, provider.label(ctx), playlist.name) else stringResource(if (library) R.string.library_remove_confirm else R.string.tracks_remove_confirm, n, playlist.name, provider.label(ctx))) },
            confirmButton = {
                MainButton(danger = true, onClick = {
                    confirming = false
                    Removals.start(ctx.applicationContext, provider, playlist, selected.sorted().map { all[it] })
                    selected = emptySet()
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { QuietButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    PutBackResults(snackbar) { version++ }

    // The playlist itself in order, on its service.
    var ordering by rememberSaveable { mutableStateOf(false) }
    if (ordering) OrderPlaylistPage(provider, playlist, onChanged = { onChanged(); version++ }) { ordering = false }
    OrderOutcome(snackbar) { version++ }

    ThemedScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ThemedTopAppBar(
                title = { Text(if (likes) "\u2665 ${playlist.name}" else playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                actions = {
                    if (busy) CircularProgressIndicator(Modifier.padding(end = 16.dp).width(20.dp))
                    else if (selected.isNotEmpty()) TextButton(onClick = { confirming = true }) {
                        Text(if (library) stringResource(R.string.library_remove_n, selected.size) else pluralStringResource(R.plurals.tracks_remove_n, selected.size, selected.size), color = MaterialTheme.colorScheme.error)
                    } else if (!library && !likes && provider.canWrite) IconButton(onClick = { ordering = true }, modifier = Modifier.testTag(ORDER_OPEN_TAG)) {
                        Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.order_title))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().overOnTap(snackbar)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(stringResource(if (library) R.string.library_search else R.string.tracks_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.syncs_find_clear)) } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // While loading there is nothing to count yet: "0 of 0" would read as an empty playlist.
                    if (tracks == null) stringResource(R.string.loading) else stringResource(R.string.tracks_shown, shown.size, all.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                if (removable && shown.isNotEmpty()) {
                    val allShownSelected = shown.all { it in selected }
                    TextButton(onClick = { selected = if (allShownSelected) selected - shown.toSet() else selected + shown }) {
                        Text(stringResource(if (allShownSelected) R.string.tracks_unselect_shown else R.string.tracks_select_shown))
                    }
                }
            }
            likesNote(provider, playlist.id, playlist.name)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
            }
            // On YouTube Music an artist followed is a channel subscribed: said before removing one.
            if (removable && playlist.id == MusicProvider.ARTISTS_ID && provider is YouTubeBridgeProvider) Text(
                stringResource(R.string.library_ytm_artists_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (run != null && !run.finished) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                // One step per item (or a few) on the library lists; a playlist goes in one call: no share to show.
                if (run.stepped) {
                    WorkBar({ run.done.toFloat() / run.total.coerceAtLeast(1) }, Modifier.fillMaxWidth())
                    Text(stringResource(R.string.library_removing, run.done, run.total, run.done * 100 / run.total.coerceAtLeast(1)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                } else WorkBar(null, Modifier.fillMaxWidth())
                Text(stringResource(R.string.library_removing_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val rich = richMotion()
            // A key that stays with the entry across a reload: its id, and which copy of it (a track can be there twice).
            val rowKeys = remember(all) { val seen = HashMap<String, Int>(); all.map { t -> val n = seen.merge(t.id, 1, Int::plus)!!; "${t.id}#$n" } }
            when {
                tracks == null -> SkeletonRows(14)
                error != null && isNetText(ctx, error) -> NetErrorState(error, onRetry = { version++ })
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                all.isEmpty() -> Text(stringResource(if (library) R.string.library_none else R.string.tracks_none), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (query.isBlank()) item(key = "own-notices") { Column(Modifier.fillMaxWidth()) { PlaylistOwnNotices(provider, playlist, snackbar) } }
                    itemsIndexed(shown, key = { _, i -> rowKeys.getOrElse(i) { "$i" } }) { _, i ->
                        val t = all[i]
                        val checked = i in selected
                        val whole = rememberWholeText()
                        Row(
                            // Rows that go after a removal slide out, the others move up (1.18).
                            (if (rich) Modifier.animateItem() else Modifier).fillMaxWidth()
                                .wholeText(whole, enabled = !busy || !removable, onTap = if (removable) ({ selected = if (checked) selected - i else selected + i }) else null)
                                .padding(start = if (removable) 8.dp else 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (removable) Checkbox(checked = checked, enabled = !busy, onCheckedChange = { selected = if (it) selected + i else selected - i })
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                CutText(t.title, whole, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                                val sub = listOf(t.artistLine, t.album).filter { it.isNotBlank() && it != t.title }.joinToString(" · ")
                                if (sub.isNotEmpty()) CutText(sub, whole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val artist = t.artists.firstOrNull().orEmpty()
                            // Share it, its album or its artist; and selection helpers (nothing goes before "Remove" is confirmed):
                            // in the followed artists each row is the artist itself, so there is nothing to add.
                            val helps = removable && playlist.id != MusicProvider.ARTISTS_ID
                            if (t.kind != Track.KIND_PODCAST && t.title.isNotBlank() || helps && (artist.isNotBlank() || t.album.isNotBlank())) {
                                var menu by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(enabled = !busy, onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_actions)) }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        ShareOneItems(t) { menu = false }
                                        if (helps && artist.isNotBlank()) {
                                            val a = Matcher.normalizeArtist(artist)
                                            DropdownMenuItem(text = { Text(stringResource(R.string.tracks_select_artist, artist)) }, onClick = {
                                                menu = false
                                                selected = selected + all.indices.filter { j -> all[j].artists.any { Matcher.normalizeArtist(it) == a } }
                                            })
                                        }
                                        if (helps && t.album.isNotBlank()) {
                                            val al = Matcher.normalizeTitle(t.album)
                                            DropdownMenuItem(text = { Text(stringResource(R.string.tracks_select_album, t.album)) }, onClick = {
                                                menu = false
                                                selected = selected + all.indices.filter { j -> Matcher.normalizeTitle(all[j].album) == al }
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Removals from a list that carry on when its screen is left (the screen's own scope ended them
 * there): one at a time per list, with how far they got. The library lists go a few items per call,
 * so the share done can be shown; a playlist goes in one call, as before.
 */
object Removals {
    data class Run(val done: Int, val total: Int, val stepped: Boolean, val failed: Int = 0, val error: String? = null, val finished: Boolean = false, /** At the end: the ids that went. */ val gone: Set<String> = emptySet())

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private val watchers = java.util.concurrent.ConcurrentHashMap<String, Int>()
    val state = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Run>>(emptyMap())

    fun key(p: MusicProvider, listId: String) = p.id + "\u0000" + listId
    fun watch(key: String, delta: Int) { watchers.merge(key, delta, Int::plus) }
    fun clear(key: String) = state.update { it - key }
    private fun set(key: String, run: Run) = state.update { it + (key to run) }

    /**
     * [items] taken out [step] at a time with [remove], which answers the ids that stayed. Only what
     * went is counted as removed. Once the service asks to slow down nothing more is asked of it.
     */
    internal suspend fun steps(items: List<Track>, step: Int, words: (Exception) -> String, stillListed: () -> String, onStep: (Run) -> Unit, remove: suspend (List<Track>) -> Set<String>): Run {
        var done = 0; var failed = 0; var error: String? = null
        val gone = HashSet<String>()
        for (chunk in items.chunked(step)) {
            var limited = false
            try {
                val kept = remove(chunk)
                chunk.mapNotNullTo(gone) { t -> t.id.takeIf { it !in kept } }
                if (kept.isNotEmpty()) { failed += chunk.count { it.id in kept }; error = stillListed() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: com.xlollx.songport.model.RemovalsLimited) {
                limited = true
                val stay = e.left + e.kept
                chunk.mapNotNullTo(gone) { t -> t.id.takeIf { it !in stay } }
                failed += chunk.count { it.id in stay } + (items.size - done - chunk.size)
                error = e.why
            } catch (e: Exception) {
                failed += chunk.size; error = words(e)
            }
            if (limited) break
            done += chunk.size
            onStep(Run(done, items.size, step < items.size, failed))
        }
        return Run(items.size - failed, items.size, step < items.size, failed, error, finished = true, gone = gone)
    }

    fun start(app: android.content.Context, p: MusicProvider, list: Playlist, items: List<Track>) {
        val key = key(p, list.id)
        if (items.isEmpty() || state.value[key]?.finished == false) return
        // At most about fifty calls: one item each for a short list, a few each for a long one.
        // The likes a service keeps as a playlist take one request a song: ten at a time.
        val step = when {
            MusicProvider.isLibrary(list.id) -> maxOf(1, items.size / 50)
            p.isLikes(list.id) -> 10
            else -> items.size
        }
        set(key, Run(0, items.size, stepped = step < items.size))
        scope.launch {
            val end = steps(items, step, { it.userMessage(app) }, { app.getString(R.string.removal_still_listed, p.label(app)) }, { set(key, it) }) { chunk ->
                // What the service still lists after the removal was not removed (Amazon Music says it).
                if (p.likesArePlaylist) p.removeTracksReportingKept(app.env, list.id, chunk) else { p.removeTracks(app, list.id, chunk); emptySet() }
            }
            if ((watchers[key] ?: 0) > 0) { set(key, end); return@launch }
            // Nobody on the screen: said once, and nothing left to show.
            clear(key)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                val text = list.name + ": " + (end.error?.let { app.getString(R.string.removal_not_done, end.failed, it) } ?: app.getString(R.string.tracks_removed, end.done))
                android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}
