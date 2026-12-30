package com.xlollx.songport.ui

import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.data.Store
import com.xlollx.songport.sync.ChangingPlaylists
import com.xlollx.songport.sync.KeptMerge
import com.xlollx.songport.sync.PlaylistOps
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.Timing
import com.xlollx.songport.sync.SearchText
import com.xlollx.songport.sync.Tools
import kotlinx.coroutines.launch

private enum class Op(val labelRes: Int) {
    COPY(R.string.tools_make_copy), MERGE(R.string.tools_make_merge), SPLIT(R.string.tools_make_split),
    SORT(R.string.tools_make_sort), GROUP(R.string.tools_make_group), SHUFFLE(R.string.tools_make_shuffle),
}

/**
 * How Split cuts, asked as one question with its answer spelled out on each choice: one playlist per
 * artist or per album (ticked from the ones in the playlist), the songs the user picks for each part,
 * or every N songs.
 */
private enum class SplitMode(val titleRes: Int, val descRes: Int) {
    ARTIST(R.string.tools_make_split_artist, R.string.tools_make_split_artist_desc),
    ALBUM(R.string.tools_make_split_album, R.string.tools_make_split_album_desc),
    SONG(R.string.tools_make_split_songs, R.string.tools_make_split_songs_desc),
    SIZE(R.string.tools_make_split_size_title, R.string.tools_make_split_size_desc),
}

/** Everything the result depends on: a preview is shown (and reused by Create) only while these stay the same. */
private data class MakeInputs(
    val op: Op, val playlists: List<String>, val dropDuplicates: Boolean, val splitMode: SplitMode?, val splitSize: String,
    /** A split by artist, album or songs: the parts with their final names, and the rest's name when it is one more playlist. */
    val splitParts: List<PlaylistOps.Part>, val restName: String?,
    val sortKey: PlaylistOps.SortKey, val thenKey: PlaylistOps.SortKey?, val groupKey: PlaylistOps.GroupKey, val name: String,
    /** A merge kept up to date (sync/KeptMerge): each song once. */
    val keep: Boolean = false,
)

/** One playlist of a split being chosen: [key] keeps its typed name while the picks change around it. */
private class PlannedPart(val key: String, val defaultName: String, val part: PlaylistOps.Part)

/** The playlists being created: the page may be left meanwhile. */
private val making = MakeRun()

/** A choice of the page in the saved state, as JSON: it survives a rotation and another tab opened for a moment. */
private inline fun <reified T : Any> kept() = androidx.compose.runtime.saveable.Saver<T, String>(
    save = { com.xlollx.songport.net.json.encodeToString(it) },
    restore = { runCatching { com.xlollx.songport.net.json.decodeFromString<T>(it) }.getOrNull() },
)

/** A preview: the lists as they are and the result, each with a name. */
private class MakePreview(val inputs: MakeInputs, val before: List<Pair<String, List<Track>>>, val after: List<Pair<String, List<Track>>>)

/**
 * "Nuova playlist da…": copia, unione, divisione, ordinamento, mescolamento. Sempre in una playlist
 * nuova sullo stesso servizio, cosi' gli id dei brani restano validi (niente ricerca) e l'originale
 * non cambia.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MakePlaylistCard(provider: MusicProvider, snackbar: SnackbarHostState, onSyncStarted: () -> Unit = {}, onGoToAccounts: () -> Unit = {}) {
    val ctx = LocalContext.current
    // For what goes on after the page: the app's own context, in the app's language.
    val app = remember(ctx) { AppLocale.wrap(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var lists by remember(provider.id) { mutableStateOf<List<Playlist>?>(null) }
    var op by rememberSaveable(provider.id) { mutableStateOf(Op.COPY) }
    // Per unire ne servono piu' di una; per il resto la prima e' quella che conta.
    var picked by rememberSaveable(provider.id, stateSaver = kept<List<Playlist>>()) { mutableStateOf<List<Playlist>>(emptyList()) }
    // What was typed and chosen survives a rotation and a look at another tab.
    var name by rememberSaveable(provider.id) { mutableStateOf("") }
    var nameEdited by rememberSaveable(provider.id) { mutableStateOf(false) }
    var dropDuplicates by rememberSaveable { mutableStateOf(true) }
    // Merge › Keep it up to date: how often, and what becomes of the songs that leave the playlists merged.
    var keep by rememberSaveable { mutableStateOf(false) }
    var keepAll by rememberSaveable { mutableStateOf(false) }
    var every by rememberSaveable { mutableStateOf(KeptMerge.EVERY) }
    var at by rememberSaveable { mutableStateOf("09:00") }
    var days by rememberSaveable { mutableStateOf("") }
    // The sync just made this way, said until it is dismissed.
    var kept by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }
    var splitSize by rememberSaveable { mutableStateOf("50") }
    var sortKey by rememberSaveable { mutableStateOf(PlaylistOps.SortKey.ARTIST) }
    var thenKey by rememberSaveable { mutableStateOf<PlaylistOps.SortKey?>(null) }
    var groupKey by rememberSaveable { mutableStateOf(PlaylistOps.GroupKey.ARTIST) }
    // Split: nothing chosen at first, so the first thing asked is how to split.
    var splitMode by rememberSaveable { mutableStateOf<SplitMode?>(null) }
    var restAsPart by rememberSaveable { mutableStateOf(true) }
    // By artist or album: the parts, each the artists (or albums) in it; one each unless put together.
    var picks by rememberSaveable(provider.id, stateSaver = kept<List<List<String>>>()) { mutableStateOf<List<List<String>>>(emptyList()) }
    // The playlist and way the picks were made for: a new one gets the top ones ticked again.
    var picksFor by rememberSaveable(provider.id) { mutableStateOf("") }
    // By songs: the positions in each part, and the part the ticks go to.
    var songParts by rememberSaveable(provider.id, stateSaver = kept<List<List<Int>>>()) { mutableStateOf(listOf<List<Int>>(emptyList())) }
    var filling by rememberSaveable { mutableStateOf(0) }
    // Names typed over the proposed ones, by part key ("v:queen", "s:0", "rest").
    var partNames by rememberSaveable(provider.id, stateSaver = kept<Map<String, String>>()) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var filter by remember { mutableStateOf("") }
    var showAll by remember { mutableStateOf(false) }
    // The tracks read so far, by playlist id: the pickers and the preview read them once, Create reuses them.
    var loaded by remember(provider.id) { mutableStateOf<Map<String, List<Track>>>(emptyMap()) }
    var preview by remember(provider.id) { mutableStateOf<MakePreview?>(null) }
    var previewing by remember { mutableStateOf(false) }
    val busy = making.busy

    // Read again when a creation ends: what it made is in the list.
    LaunchedEffect(provider.id, busy) {
        if (busy && lists != null) return@LaunchedEffect
        lists = try {
            val base = provider.playlists(ctx)
            if (provider.supportsLikedSongs) listOf(Playlist(MusicProvider.LIKED_ID, ctx.getString(R.string.liked_songs))) + base else base
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { lists ?: emptyList() }
    }
    DisposableEffect(Unit) { making.watch(1); onDispose { making.watch(-1) } }
    LaunchedEffect(making.end) {
        val end = making.end ?: return@LaunchedEffect
        making.end = null
        if (end.made) preview = null
        // In the page's scope: clearing the end restarts this effect, which would cancel the snackbar.
        // (Stopped half way on this service: the note above the buttons says it, and stays.)
        if (making.left?.provider != provider.id) scope.launch { snackbar.showSnackbar(end.text) }
    }

    // Nome proposto: cambia con l'operazione e la playlist finche' l'utente non lo tocca.
    val first = picked.firstOrNull()
    val suggested = when {
        first == null -> ""
        op == Op.COPY -> stringResource(R.string.tools_make_copy_suffix, first.name)
        op == Op.MERGE -> stringResource(R.string.tools_make_merge_default)
        op == Op.SPLIT -> first.name
        op == Op.SORT -> stringResource(R.string.tools_make_sorted_suffix, first.name)
        op == Op.GROUP -> stringResource(R.string.tools_make_grouped_suffix, first.name)
        else -> stringResource(R.string.tools_make_shuffled_suffix, first.name)
    }
    val shownName = if (nameEdited) name else suggested
    val keeps = op == Op.MERGE && keep
    val byPicks = op == Op.SPLIT && splitMode != null && splitMode != SplitMode.SIZE
    val base = shownName.trim()
    val firstTracks = first?.let { loaded[it.id] }

    // Split needs the playlist's songs: for the examples, the lists to tick and the live counts.
    LaunchedEffect(first?.id, op == Op.SPLIT) {
        val pl = first ?: return@LaunchedEffect
        if (op == Op.SPLIT && loaded[pl.id] == null) {
            try { loaded = loaded + (pl.id to provider.tracks(ctx, pl.id)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(e.userMessage(ctx)) }
        }
    }
    // A new playlist or a new way to split starts from a sensible split: the biggest artists or albums ticked.
    LaunchedEffect(first?.id, splitMode, firstTracks != null) {
        val tracks = firstTracks ?: return@LaunchedEffect
        val mode = splitMode ?: return@LaunchedEffect
        // The songs are ticked by their place: on a playlist changed meanwhile (read again, back on the page) they start over.
        val key = "${first?.id}|$mode" + if (mode == SplitMode.SONG) "|" + tracks.map { it.id }.hashCode() else ""
        if (picksFor == key) return@LaunchedEffect
        picksFor = key
        picks = when (mode) {
            SplitMode.ARTIST -> PlaylistOps.defaultPicks(PlaylistOps.ranked(tracks, PlaylistOps.GroupKey.ARTIST), restAsPart).map { listOf(it) }
            SplitMode.ALBUM -> PlaylistOps.defaultPicks(PlaylistOps.ranked(tracks, PlaylistOps.GroupKey.ALBUM), restAsPart).map { listOf(it) }
            else -> emptyList()
        }
        songParts = listOf(emptyList()); filling = 0; partNames = emptyMap(); filter = ""; showAll = false
    }

    // The split as chosen right now: its parts with their names (typed or proposed).
    val planned: List<PlannedPart> = when (splitMode) {
        SplitMode.ARTIST, SplitMode.ALBUM -> picks.map { values ->
            val key = "v:" + values.first().trim().lowercase()
            val default = stringResource(R.string.tools_make_part_named, base, values.joinToString(" & "))
            val shown = partNames[key]?.trim()?.ifEmpty { null } ?: default
            PlannedPart(key, default, PlaylistOps.Part(shown, artists = if (splitMode == SplitMode.ARTIST) values.toSet() else emptySet(), albums = if (splitMode == SplitMode.ALBUM) values.toSet() else emptySet()))
        }
        SplitMode.SONG -> songParts.mapIndexed { n, songs ->
            val key = "s:$n"
            val default = stringResource(R.string.tools_make_part_name, base, n + 1)
            PlannedPart(key, default, PlaylistOps.Part(partNames[key]?.trim()?.ifEmpty { null } ?: default, songs = songs.toSet()))
        }
        else -> emptyList()
    }
    val restDefault = stringResource(R.string.tools_make_rest_name, base)
    val restName = if (byPicks && restAsPart) partNames["rest"]?.trim()?.ifEmpty { null } ?: restDefault else null
    // Where each song goes right now (-1: in no part), for the counts next to every part and the rest.
    val places = remember(firstTracks, planned.map { it.part }) { firstTracks?.let { PlaylistOps.placeOf(it, planned.map { p -> p.part }) } }
    val partCounts = planned.indices.map { n -> places?.count { it == n } ?: 0 }
    val restCount = places?.count { it < 0 } ?: 0

    val inputs = MakeInputs(
        op, picked.map { it.id }, dropDuplicates, splitMode, splitSize, if (byPicks) planned.map { it.part } else emptyList(), restName,
        sortKey, thenKey, groupKey, base, keeps,
    )

    suspend fun tracksOf(pl: Playlist): List<Track> = loaded[pl.id] ?: provider.tracks(app, pl.id).also { loaded = loaded + (pl.id to it) }

    /** What [i] makes from [sources]: pure functions of PlaylistOps, so the preview is exactly what Create makes. */
    fun plan(i: MakeInputs, sources: List<List<Track>>): List<Pair<String, List<Track>>> = when (i.op) {
        Op.COPY -> listOf(i.name to sources.first())
        Op.MERGE -> listOf(i.name to if (i.keep) KeptMerge.songs(sources) else PlaylistOps.merge(sources, i.dropDuplicates))
        Op.SPLIT -> when (i.splitMode) {
            null -> emptyList()
            SplitMode.SIZE -> PlaylistOps.split(sources.first(), i.splitSize.toInt()).mapIndexed { n, part ->
                app.getString(R.string.tools_make_part_name, i.name, n + 1) to part
            }
            else -> PlaylistOps.splitInto(sources.first(), i.splitParts, i.restName).parts
        }
        Op.SORT -> listOf(i.name to (i.thenKey?.let { PlaylistOps.sort(sources.first(), i.sortKey, it) } ?: PlaylistOps.sort(sources.first(), i.sortKey)))
        Op.GROUP -> listOf(i.name to PlaylistOps.group(sources.first(), i.groupKey))
        Op.SHUFFLE -> listOf(i.name to PlaylistOps.shuffle(sources.first()))
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.tools_make_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                HelpButton(Helps.make)
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.tools_make_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!provider.canWrite || !provider.canCreatePlaylists) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.tools_make_cannot_create, provider.displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                return@Column
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Op.entries.forEach { o ->
                    FilterChip(selected = op == o, onClick = { op = o; if (o != Op.MERGE) picked = picked.take(1) }, label = { Text(stringResource(o.labelRes)) })
                }
            }
            Spacer(Modifier.height(10.dp))
            val items = lists
            if (items == null) {
                Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.loading)) }
            } else {
                // Le playlist scelte, con la croce per toglierle (solo nell'unione ce n'e' piu' di una).
                picked.forEachIndexed { i, pl ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, style = MaterialTheme.typography.bodyMedium)
                            if (pl.trackCount >= 0) Text(stringResource(R.string.tracks_count, pl.trackCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { picked = picked.filterIndexed { j, _ -> j != i } }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.delete)) }
                    }
                }
                if (picked.isEmpty() || op == Op.MERGE) {
                    PlaylistChoice(
                        stringResource(if (picked.isEmpty()) R.string.editor_playlist else R.string.tools_make_add_playlist),
                        items.filter { p -> picked.none { it.id == p.id } }, null, provider, onPick = { picked = picked + it },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            when (op) {
                Op.MERGE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Kept up to date it holds each song once: the tick is on, and not a choice.
                    TickRow(stringResource(R.string.tools_make_drop_duplicates), null, dropDuplicates || keep, enabled = !keep) { dropDuplicates = it }
                    TickRow(stringResource(R.string.merge_keep), stringResource(R.string.merge_keep_desc), keep, Modifier.testTag("merge_keep")) { keep = it }
                    if (keep) {
                        if (provider.serviceId == "spotify" && picked.any { ChangingPlaylists.madeBySpotify(it.name) }) {
                            SpotifyOwnPlaylistNote(quickRoute = com.xlollx.songport.providers.BridgePlugin.installed(ctx), onConnect = onGoToAccounts)
                        }
                        if (provider.canRemoveTracks) TwoAnswers(
                            stringResource(R.string.merge_keep_now) to stringResource(R.string.merge_keep_now_desc),
                            stringResource(R.string.merge_keep_all) to stringResource(R.string.merge_keep_all_desc), second = keepAll,
                        ) { keepAll = it }
                        else Text(stringResource(R.string.merge_keep_no_removals, provider.displayName), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.merge_keep_often), style = MaterialTheme.typography.titleSmall)
                        TimingPicker(every, at, days, onEvery = { every = it }, onAt = { at = it }, onDays = { days = it }, manual = false)
                    }
                }
                Op.SPLIT -> if (first != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The one question first: how to split, each answer with what it makes.
                    Text(stringResource(R.string.tools_make_split_by), style = MaterialTheme.typography.titleSmall)
                    val topArtist = firstTracks?.let { PlaylistOps.ranked(it, PlaylistOps.GroupKey.ARTIST).firstOrNull()?.first }
                    val topAlbum = firstTracks?.let { PlaylistOps.ranked(it, PlaylistOps.GroupKey.ALBUM).firstOrNull()?.first }
                    SplitMode.entries.forEach { m ->
                        val example = when (m) {
                            SplitMode.ARTIST -> topArtist?.let { stringResource(R.string.tools_make_part_named, first.name, it) }
                            SplitMode.ALBUM -> topAlbum?.let { stringResource(R.string.tools_make_part_named, first.name, it) }
                            else -> null
                        }
                        SplitChoice(
                            icon = when (m) { SplitMode.ARTIST -> Icons.Outlined.Person; SplitMode.ALBUM -> Icons.Outlined.Album; SplitMode.SONG -> Icons.Outlined.Checklist; SplitMode.SIZE -> Icons.Outlined.ContentCut },
                            title = stringResource(m.titleRes), desc = stringResource(m.descRes),
                            example = example?.let { stringResource(R.string.tools_make_split_eg, it) },
                            selected = splitMode == m, onClick = { splitMode = m },
                        )
                    }
                    val mode = splitMode
                    if (mode == SplitMode.SIZE) OutlinedTextField(
                        value = splitSize, onValueChange = { v -> splitSize = v.filter { it.isDigit() }.take(4) },
                        label = { Text(stringResource(R.string.tools_make_split_size)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                    ) else if (mode != null && firstTracks == null) {
                        Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.loading)) }
                    } else if (mode != null && firstTracks != null) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        val cap = PlaylistOps.maxPicks(restAsPart)
                        if (mode == SplitMode.SONG) SongPicker(
                            tracks = firstTracks, parts = songParts, filling = filling.coerceIn(0, songParts.lastIndex), onFilling = { filling = it },
                            canAdd = songParts.size < cap, onAdd = { songParts = songParts + listOf(emptyList()); filling = songParts.lastIndex },
                            onRemove = { n ->
                                songParts = songParts.filterIndexed { j, _ -> j != n }
                                // The typed names follow their parts down one place.
                                partNames = partNames.filterKeys { !it.startsWith("s:") } + partNames.mapNotNull { (k, v) ->
                                    val j = k.removePrefix("s:").takeIf { k.startsWith("s:") }?.toIntOrNull() ?: return@mapNotNull null
                                    if (j == n) null else (if (j > n) "s:${j - 1}" else k) to v
                                }
                                filling = filling.coerceAtMost(songParts.lastIndex)
                            },
                            onToggle = { pos ->
                                val at = filling.coerceIn(0, songParts.lastIndex)
                                val inHere = pos in songParts[at]
                                songParts = songParts.mapIndexed { j, l -> if (j == at) (if (inHere) l - pos else l + pos) else l - pos }
                            },
                            filter = filter, onFilter = { filter = it },
                        ) else {
                            val values = PlaylistOps.ranked(firstTracks, if (mode == SplitMode.ARTIST) PlaylistOps.GroupKey.ARTIST else PlaylistOps.GroupKey.ALBUM)
                            val ticked = picks.flatten().map { it.trim().lowercase() }.toSet()
                            ValuePicker(
                                title = stringResource(if (mode == SplitMode.ARTIST) R.string.tools_make_pick_artists else R.string.tools_make_pick_albums),
                                cap = cap, values = values, ticked = ticked, atCap = picks.size >= cap,
                                onToggle = { v, on ->
                                    val k = v.trim().lowercase()
                                    picks = if (on) picks + listOf(listOf(v)) else picks.map { p -> p.filter { it.trim().lowercase() != k } }.filter { it.isNotEmpty() }
                                },
                                filter = filter, onFilter = { filter = it }, showAll = showAll, onShowAll = { showAll = it },
                            )
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        // The songs no part took: said in so many words, with how many they are.
                        // (With the rest left out, the choice stays in view, so it can always be taken back.)
                        if (restCount == 0 && restAsPart) Text(stringResource(R.string.tools_make_rest_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else {
                            Text(stringResource(R.string.tools_make_rest_title, restCount), style = MaterialTheme.typography.titleSmall)
                            RadioRow(stringResource(R.string.tools_make_rest_keep), restAsPart) { restAsPart = true }
                            RadioRow(stringResource(R.string.tools_make_rest_drop, first.name), !restAsPart) { restAsPart = false }
                        }
                    }
                }
                Op.SORT -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            PlaylistOps.SortKey.ARTIST to R.string.tools_make_sort_artist,
                            PlaylistOps.SortKey.TITLE to R.string.tools_make_sort_title,
                            PlaylistOps.SortKey.ALBUM to R.string.tools_make_sort_album,
                            PlaylistOps.SortKey.YEAR to R.string.tools_make_sort_year,
                            PlaylistOps.SortKey.ADDED to R.string.tools_make_sort_added,
                            PlaylistOps.SortKey.DURATION to R.string.tools_make_sort_duration,
                            PlaylistOps.SortKey.REVERSE to R.string.tools_make_sort_reverse,
                        ).forEach { (k, res) -> FilterChip(selected = sortKey == k, onClick = { sortKey = k; if (thenKey == k || k == PlaylistOps.SortKey.REVERSE) thenKey = null }, label = { Text(stringResource(res)) }) }
                    }
                    // A second level: among the tracks equal on the first key; equal on both, they keep their order.
                    if (sortKey != PlaylistOps.SortKey.REVERSE) {
                        Text(stringResource(R.string.tools_make_then), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(selected = thenKey == null, onClick = { thenKey = null }, label = { Text(stringResource(R.string.tools_make_then_none)) })
                            listOf(
                                PlaylistOps.SortKey.ARTIST to R.string.tools_make_sort_artist,
                                PlaylistOps.SortKey.ALBUM to R.string.tools_make_sort_album,
                                PlaylistOps.SortKey.TITLE to R.string.tools_make_sort_title,
                                PlaylistOps.SortKey.YEAR to R.string.tools_make_sort_year,
                                PlaylistOps.SortKey.ADDED to R.string.tools_make_sort_added,
                                PlaylistOps.SortKey.DURATION to R.string.tools_make_sort_duration,
                            ).filter { it.first != sortKey }.forEach { (k, res) -> FilterChip(selected = thenKey == k, onClick = { thenKey = k }, label = { Text(stringResource(res)) }) }
                        }
                    }
                }
                Op.GROUP -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(PlaylistOps.GroupKey.ARTIST to R.string.tools_make_by_artist, PlaylistOps.GroupKey.ALBUM to R.string.tools_make_by_album)
                        .forEach { (k, res) -> FilterChip(selected = groupKey == k, onClick = { groupKey = k }, label = { Text(stringResource(res)) }) }
                }
                else -> {}
            }
            Spacer(Modifier.height(8.dp))
            // A split by picks names each playlist in its summary below; the rest have one name here.
            if (!byPicks) OutlinedTextField(
                value = shownName, onValueChange = { name = it; nameEdited = true },
                label = { Text(stringResource(if (op == Op.SPLIT) R.string.tools_make_split_base_name else R.string.editor_new_playlist_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            // Why Create is not ready yet, in one line; null when it is.
            val size = splitSize.toIntOrNull() ?: 0
            val why: String? = when {
                op != Op.SPLIT || first == null || splitMode == null -> null
                splitMode == SplitMode.SIZE -> if (size > 0) null else stringResource(R.string.tools_make_split_size)
                firstTracks == null -> null
                planned.isEmpty() -> stringResource(R.string.tools_make_need_one)
                planned.size > PlaylistOps.maxPicks(restAsPart) -> stringResource(R.string.tools_make_too_many, PlaylistOps.MAX_PARTS)
                !PlaylistOps.canSplit(planned.size, restAsPart) -> stringResource(R.string.tools_make_need_two)
                else -> planned.indices.firstOrNull { partCounts[it] == 0 }?.let { stringResource(R.string.tools_make_need_songs, planned[it].part.name) }
            }
            val ready = picked.isNotEmpty() && shownName.isNotBlank() && (op != Op.MERGE || picked.size >= 2) &&
                (op != Op.SPLIT || splitMode != null && why == null && (splitMode == SplitMode.SIZE || firstTracks != null))
            // The plain result of a split, live: what will be created, each with its name and size.
            if (op == Op.SPLIT && firstTracks != null && splitMode != null && (splitMode == SplitMode.SIZE && size > 0 || byPicks && planned.isNotEmpty())) {
                val rows: List<Triple<String?, String, Int>> = if (splitMode == SplitMode.SIZE) firstTracks.chunked(size).mapIndexed { n, l -> Triple(null, stringResource(R.string.tools_make_part_name, base, n + 1), l.size) }
                else planned.mapIndexed { n, p -> Triple(p.key, p.defaultName, partCounts[n]) } + if (restAsPart && restCount > 0) listOf(Triple("rest", restDefault, restCount)) else emptyList()
                SplitSummary(
                    rows = rows, names = partNames, onName = { k, v -> partNames = partNames + (k to v) },
                    // By artist or album, a part can take in another's artists (several in one playlist) and give them back.
                    together = if (splitMode == SplitMode.ARTIST || splitMode == SplitMode.ALBUM) picks else null,
                    onTogether = { from, into -> picks = picks.mapIndexed { j, p -> if (j == into) p + picks[from] else p }.filterIndexed { j, _ -> j != from } },
                    onApart = { n -> if (picks.size - 1 + picks[n].size <= PlaylistOps.maxPicks(restAsPart)) picks = picks.take(n) + picks[n].map { listOf(it) } + picks.drop(n + 1) },
                    shownName = { row -> partNames[row.first ?: ""]?.trim()?.ifEmpty { null } ?: row.second },
                )
                Spacer(Modifier.height(6.dp))
            }
            if (why != null) {
                Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
            }
            val shown = preview?.takeIf { it.inputs == inputs }
            if (shown != null) {
                Spacer(Modifier.height(4.dp))
                BeforeAfter(shown.before, shown.after)
                Spacer(Modifier.height(10.dp))
            }
            // Creates what [next] gives in the app's scope: leaving the page, or turning the screen, doesn't stop it half way.
            fun make(next: suspend () -> MakePlan) = making.start(
                next, create = { n, tracks, onProgress -> Tools.createWith(app, provider, n, com.xlollx.songport.sync.Signature.forNew(app.env), tracks, onProgress) },
                done = { p ->
                    (if (p.parts.size == 1) app.getString(R.string.tools_make_done, p.parts.first().first, p.added) else app.getString(R.string.tools_make_done_parts, p.parts.size, p.added)) +
                        (if (p.failed > 0) " · " + app.getString(R.string.tools_make_failed, p.failed) else "")
                },
                problem = { it.userMessage(app) },
                partly = { p -> app.getString(R.string.tools_make_partly, p.made, p.parts.size) },
                away = { android.widget.Toast.makeText(app, it, android.widget.Toast.LENGTH_LONG).show() },
            )
            // Made and kept up to date: what was done, and where it is changed.
            kept?.let { id -> remember(id) { Store.get(ctx).job(id) } }?.let { job ->
                NoticeBox(title = job.name, text = KeptMerge.said(ctx.env, job, timingLabel(job)), error = false) {
                    Button(onClick = onSyncStarted) { Text(stringResource(R.string.tab_syncs)) }
                    TextButton(onClick = { kept = null }) { Text(stringResource(R.string.notice_dismiss)) }
                }
                Spacer(Modifier.height(10.dp))
            }
            // Stopped after some of its playlists: how many are there, why, and the others on a tap.
            val left = making.left?.takeIf { it.provider == provider.id }
            if (left != null) {
                NoticeBox(title = stringResource(R.string.tools_make_partly, left.made, left.parts.size), text = left.stopped.orEmpty(), error = false) {
                    Button(onClick = { make { left } }) { Text(stringResource(R.string.connect_continue)) }
                    TextButton(onClick = { making.left = null }) { Text(stringResource(R.string.notice_dismiss)) }
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                if (busy || previewing) {
                    CircularProgressIndicator(Modifier.size(18.dp))
                    if (busy) making.progress?.let { Text(stringResource(R.string.tools_progress_make, it.done, it.total), style = MaterialTheme.typography.bodySmall) }
                }
                // Preview: the list as it is next to the result, nothing created yet.
                OutlinedButton(enabled = !busy && !previewing && ready && op != Op.COPY, onClick = {
                    previewing = true
                    val i = inputs
                    val chosen = picked
                    scope.launch {
                        try {
                            val sources = chosen.map { tracksOf(it) }
                            preview = MakePreview(i, chosen.zip(sources).map { (pl, t) -> pl.name to t }, plan(i, sources))
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                            snackbar.showSnackbar(e.userMessage(ctx))
                        }
                        previewing = false
                    }
                }) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tools_make_preview))
                }
                Button(enabled = !busy && !previewing && ready, onClick = {
                    if (keeps) {
                        try {
                            val job = KeptMerge.make(app.env, provider, base, picked, keepAll || !provider.canRemoveTracks) {
                                Timing.apply(it, every, at, days.split(",").mapNotNull { d -> d.trim().toIntOrNull() })
                            }
                            Scheduler.apply(app, job)
                            Scheduler.runNow(app, job.id)
                            // Done: the form is ready for another, and nothing is made twice by a second tap.
                            kept = job.id; picked = emptyList(); keep = false; nameEdited = false; name = ""; preview = null
                            focus.clearFocus()
                        } catch (e: Exception) { scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) } }
                        return@Button
                    }
                    val i = inputs
                    val chosen = picked
                    // What the preview showed, when nothing changed since: exactly that is made.
                    val ready0 = preview?.takeIf { it.inputs == i }
                    // The same choices as a creation stopped half way: it goes on from there, instead of making its first playlists again.
                    make {
                        left?.takeIf { it.inputs == i } ?: MakePlan(provider.id, i, ready0?.after ?: plan(i, chosen.map { tracksOf(it) })).also {
                            if (it.parts.isEmpty()) throw IllegalStateException(app.getString(R.string.tools_make_preview_none))
                        }
                    }
                }) {
                    val n = when {
                        op != Op.SPLIT || !ready || firstTracks == null -> 0
                        splitMode == SplitMode.SIZE -> firstTracks.chunked(size.coerceAtLeast(1)).size
                        else -> partCounts.count { it > 0 } + if (restAsPart && restCount > 0) 1 else 0
                    }
                    Text(if (n > 1) pluralStringResource(R.plurals.tools_make_run_n, n, n) else stringResource(R.string.tools_make_run))
                }
            }
        }
    }
}

/** One answer to "Split by": a big row with its icon, what it does and, when known, an example from this playlist. */
@Composable
private fun SplitChoice(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, desc: String, example: String?, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (example != null) Text(example, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RadioButton(selected = selected, onClick = null)
        }
    }
}

/** A tick with its name and, under it, what it does. */
@Composable
private fun TickRow(title: String, desc: String?, checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (desc != null) Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One of two answers, each with its name and what it does. */
@Composable
private fun TwoAnswers(first: Pair<String, String>, other: Pair<String, String>, second: Boolean, onSecond: (Boolean) -> Unit) {
    Column(Modifier.selectableGroup()) {
        listOf(first to false, other to true).forEach { (texts, value) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = second == value, role = Role.RadioButton) { onSecond(value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = second == value, onClick = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(texts.first, style = MaterialTheme.typography.bodyLarge)
                    Text(texts.second, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun RadioRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * The artists (or albums) of the playlist, the biggest first, each with its songs: ticking one makes
 * it a playlist of its own. Up to [cap] are ticked; the rest of the list folds away under "Show all".
 */
@Composable
private fun ValuePicker(
    title: String, cap: Int, values: List<Pair<String, Int>>, ticked: Set<String>, atCap: Boolean, onToggle: (String, Boolean) -> Unit,
    filter: String, onFilter: (String) -> Unit, showAll: Boolean, onShowAll: (Boolean) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.tools_make_pick_cap, cap), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val few = 8
    if (showAll && values.size > 12) OutlinedTextField(value = filter, onValueChange = onFilter, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tools_make_filter)) })
    val shown = when {
        !showAll -> values.filterIndexed { i, (v, _) -> i < few || v.trim().lowercase() in ticked }
        else -> SearchText.filter(values, filter) { it.first }
    }
    val limit = 80
    shown.take(limit).forEach { (v, n) ->
        val on = v.trim().lowercase() in ticked
        val enabled = on || !atCap
        Row(
            Modifier.fillMaxWidth().toggleable(value = on, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle(v, it) }).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = on, onCheckedChange = null, enabled = enabled)
            Spacer(Modifier.width(8.dp))
            Text(v, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(pluralStringResource(R.plurals.tools_make_n_songs, n, n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (shown.size > limit) Text(stringResource(R.string.tools_make_more, shown.size - limit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (values.size > few) TextButton(onClick = { onShowAll(!showAll) }) {
        Text(if (showAll) stringResource(R.string.tools_make_show_less) else stringResource(R.string.tools_make_show_all, values.size))
    }
}

/**
 * The songs to share out by hand: one part is filled at a time (its chip selected, said again above
 * the list), a tick puts a song in it, and a song already in another part says which, and moves here.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SongPicker(
    tracks: List<Track>, parts: List<List<Int>>, filling: Int, onFilling: (Int) -> Unit, canAdd: Boolean, onAdd: () -> Unit, onRemove: (Int) -> Unit,
    onToggle: (Int) -> Unit, filter: String, onFilter: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        parts.forEachIndexed { n, songs ->
            FilterChip(selected = filling == n, onClick = { onFilling(n) }, label = { Text(stringResource(R.string.tools_make_part_chip, n + 1, songs.size)) })
        }
        if (canAdd) TextButton(onClick = onAdd) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.tools_make_add_part))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.tools_make_tick_for, filling + 1), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        if (parts.size > 1) TextButton(onClick = { onRemove(filling) }) { Text(stringResource(R.string.tools_make_remove_part, filling + 1)) }
    }
    if (tracks.size > 12) OutlinedTextField(value = filter, onValueChange = onFilter, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tools_make_filter)) })
    val where = HashMap<Int, Int>().apply { parts.forEachIndexed { n, l -> l.forEach { put(it, n) } } }
    val matching = SearchText.filter(tracks.withIndex().toList(), filter) { (_, t) -> "${t.title} ${t.artists.joinToString(" ")}" }
    val limit = 80
    matching.take(limit).forEach { (i, t) ->
        val at = where[i]
        val whole = rememberWholeText(i)
        Row(
            Modifier.fillMaxWidth().semantics { toggleableState = ToggleableState(at == filling) }.wholeText(whole, role = Role.Checkbox) { onToggle(i) }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = at == filling, onCheckedChange = null)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                CutText("${i + 1}. ${t.title}", whole, style = MaterialTheme.typography.bodyMedium)
                CutText(t.artists.joinToString(", "), whole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (at != null && at != filling) Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Text(stringResource(R.string.tools_make_in_part, at + 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
    if (matching.size > limit) Text(stringResource(R.string.tools_make_more, matching.size - limit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * "This will create 3 playlists": each with its name, which can be typed over ([Triple.first] is
 * the key the name is kept by; null: not editable), and its songs. By artist or album, a part's menu
 * puts it together with another or splits it apart again.
 */
@Composable
private fun SplitSummary(
    rows: List<Triple<String?, String, Int>>, names: Map<String, String>, onName: (String, String) -> Unit,
    together: List<List<String>>?, onTogether: (from: Int, into: Int) -> Unit, onApart: (Int) -> Unit, shownName: (Triple<String?, String, Int>) -> String,
) {
    val made = rows.count { it.third > 0 }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(pluralStringResource(R.plurals.tools_make_will_create, made, made), style = MaterialTheme.typography.titleSmall)
            rows.forEachIndexed { n, row ->
                val (key, default, count) = row
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (key == null) Text(default, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else OutlinedTextField(
                        value = names[key] ?: default, onValueChange = { onName(key, it) }, singleLine = true, modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(pluralStringResource(R.plurals.tools_make_n_songs, count, count), style = MaterialTheme.typography.bodySmall,
                        color = if (count == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (together != null && n < together.size && (together.size > 1 || together[n].size > 1)) {
                        var open by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.tools_make_part_menu, shownName(row))) }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                together.indices.filter { it != n }.forEach { j ->
                                    DropdownMenuItem(text = { Text(stringResource(R.string.tools_make_together, shownName(rows[j]))) }, onClick = { open = false; onTogether(n, j) })
                                }
                                if (together[n].size > 1) DropdownMenuItem(text = { Text(stringResource(R.string.tools_make_apart)) }, onClick = { open = false; onApart(n) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Before | after": side by side on a wide screen, one at a time with a toggle on a phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BeforeAfter(before: List<Pair<String, List<Track>>>, after: List<Pair<String, List<Track>>>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) { Text(stringResource(R.string.tools_make_before), style = MaterialTheme.typography.titleSmall); PreviewLists(before) }
                Column(Modifier.weight(1f)) { Text(stringResource(R.string.tools_make_after), style = MaterialTheme.typography.titleSmall); PreviewLists(after) }
            }
        } else {
            var showAfter by rememberSaveable { mutableStateOf(true) }
            Column {
                TwoChoices(stringResource(R.string.tools_make_before), stringResource(R.string.tools_make_after), secondChosen = showAfter, onChoose = { showAfter = it })
                Spacer(Modifier.height(6.dp))
                PreviewLists(if (showAfter) after else before)
            }
        }
    }
}

/** Named lists of tracks, at most a few hundred rows in all (the rest counted), inside the scrolling page. */
@Composable
private fun PreviewLists(groups: List<Pair<String, List<Track>>>) {
    if (groups.isEmpty()) { Text(stringResource(R.string.tools_make_preview_none), style = MaterialTheme.typography.bodySmall); return }
    var budget = 300
    groups.forEach { (name, tracks) ->
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.tools_make_preview_tracks, name, tracks.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        HorizontalDivider()
        val shown = tracks.take(budget.coerceAtLeast(0))
        budget -= shown.size
        shown.forEachIndexed { i, t ->
            val whole = rememberWholeText(i)
            CutText("${i + 1}. ${t.title} · ${t.artists.firstOrNull().orEmpty()}", whole, Modifier.wholeText(whole), style = MaterialTheme.typography.bodySmall)
        }
        if (tracks.size > shown.size) Text(stringResource(R.string.tools_make_more, tracks.size - shown.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
