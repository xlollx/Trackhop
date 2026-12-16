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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.PlaylistOps
import com.xlollx.songport.sync.Tools
import kotlinx.coroutines.launch

private enum class Op(val labelRes: Int) {
    COPY(R.string.tools_make_copy), MERGE(R.string.tools_make_merge), SPLIT(R.string.tools_make_split),
    SORT(R.string.tools_make_sort), GROUP(R.string.tools_make_group), SHUFFLE(R.string.tools_make_shuffle),
}

/** How Split cuts: every N tracks, or into named parts by artist, album or chosen tracks. */
private enum class SplitMode(val labelRes: Int) {
    SIZE(R.string.tools_make_split_every), ARTIST(R.string.tools_make_by_artist), ALBUM(R.string.tools_make_by_album), SONG(R.string.tools_make_split_by_track),
}

/** Everything the result depends on: a preview is shown (and reused by Create) only while these stay the same. */
private data class MakeInputs(
    val op: Op, val playlists: List<String>, val dropDuplicates: Boolean, val splitMode: SplitMode, val splitSize: String,
    val partsCount: Int, val restAsPart: Boolean, val assign: Map<String, Int>, val partNames: List<String>,
    val sortKey: PlaylistOps.SortKey, val thenKey: PlaylistOps.SortKey?, val groupKey: PlaylistOps.GroupKey, val name: String,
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
fun MakePlaylistCard(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lists by remember(provider.id) { mutableStateOf<List<Playlist>?>(null) }
    var op by remember(provider.id) { mutableStateOf(Op.COPY) }
    // Per unire ne servono piu' di una; per il resto la prima e' quella che conta.
    var picked by remember(provider.id) { mutableStateOf<List<Playlist>>(emptyList()) }
    // What was typed and chosen survives a rotation.
    var name by rememberSaveable(provider.id) { mutableStateOf("") }
    var nameEdited by rememberSaveable(provider.id) { mutableStateOf(false) }
    var dropDuplicates by rememberSaveable { mutableStateOf(true) }
    var splitSize by rememberSaveable { mutableStateOf("50") }
    var sortKey by remember { mutableStateOf(PlaylistOps.SortKey.ARTIST) }
    var thenKey by remember { mutableStateOf<PlaylistOps.SortKey?>(null) }
    var groupKey by remember { mutableStateOf(PlaylistOps.GroupKey.ARTIST) }
    var splitMode by remember { mutableStateOf(SplitMode.SIZE) }
    var partsCount by rememberSaveable { mutableStateOf(2) }
    var restAsPart by rememberSaveable { mutableStateOf(true) }
    // Which part each artist, album or track (by its position) goes to: one part each, so no track lands twice.
    var assign by remember(provider.id) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var partNames by remember(provider.id) { mutableStateOf(List(5) { "" }) }
    var filter by remember { mutableStateOf("") }
    // The tracks read so far, by playlist id: the pickers and the preview read them once, Create reuses them.
    var loaded by remember(provider.id) { mutableStateOf<Map<String, List<Track>>>(emptyMap()) }
    var preview by remember(provider.id) { mutableStateOf<MakePreview?>(null) }
    var previewing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Progress?>(null) }

    LaunchedEffect(provider.id) {
        lists = try {
            val base = provider.playlists(ctx)
            if (provider.supportsLikedSongs) listOf(Playlist(MusicProvider.LIKED_ID, ctx.getString(R.string.liked_songs))) + base else base
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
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
    val byPicks = op == Op.SPLIT && splitMode != SplitMode.SIZE
    // The parts the user fills; with the rest as a part, the last one is "everything else".
    val pickedParts = partsCount - if (restAsPart) 1 else 0
    val inputs = MakeInputs(
        op, picked.map { it.id }, dropDuplicates, splitMode, splitSize, partsCount, restAsPart, assign.filterValues { it <= pickedParts },
        partNames.take(pickedParts), sortKey, thenKey, groupKey, shownName.trim(),
    )

    // Split by artist, album or tracks needs the playlist's tracks for the lists to pick from.
    LaunchedEffect(first?.id, byPicks) {
        val pl = first ?: return@LaunchedEffect
        if (byPicks && loaded[pl.id] == null) {
            try { loaded = loaded + (pl.id to provider.tracks(ctx, pl.id)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(e.userMessage(ctx)) }
        }
    }

    suspend fun tracksOf(pl: Playlist): List<Track> = loaded[pl.id] ?: provider.tracks(ctx, pl.id).also { loaded = loaded + (pl.id to it) }

    /** What [i] makes from [sources]: pure functions of PlaylistOps, so the preview is exactly what Create makes. */
    fun plan(i: MakeInputs, sources: List<List<Track>>): List<Pair<String, List<Track>>> = when (i.op) {
        Op.COPY -> listOf(i.name to sources.first())
        Op.MERGE -> listOf(i.name to PlaylistOps.merge(sources, i.dropDuplicates))
        Op.SPLIT -> if (i.splitMode == SplitMode.SIZE) PlaylistOps.split(sources.first(), i.splitSize.toInt()).mapIndexed { n, part ->
            ctx.getString(R.string.tools_make_part_name, i.name, n + 1) to part
        } else {
            val k = i.partsCount - if (i.restAsPart) 1 else 0
            val parts = (1..k).map { n ->
                val keys = i.assign.filterValues { it == n }.keys
                PlaylistOps.Part(
                    i.partNames.getOrNull(n - 1)?.trim()?.ifEmpty { null } ?: ctx.getString(R.string.tools_make_part_name, i.name, n),
                    artists = if (i.splitMode == SplitMode.ARTIST) keys else emptySet(),
                    albums = if (i.splitMode == SplitMode.ALBUM) keys else emptySet(),
                    songs = if (i.splitMode == SplitMode.SONG) keys.mapNotNull { it.toIntOrNull() }.toSet() else emptySet(),
                )
            }
            PlaylistOps.splitInto(sources.first(), parts, if (i.restAsPart) ctx.getString(R.string.tools_make_rest_name, i.name) else null).parts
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
                        IconButton(onClick = { picked = picked.filterIndexed { j, _ -> j != i }; if (i == 0) assign = emptyMap() }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.delete)) }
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
                Op.MERGE -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = dropDuplicates, onCheckedChange = { dropDuplicates = it })
                    Text(stringResource(R.string.tools_make_drop_duplicates))
                }
                Op.SPLIT -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SplitMode.entries.forEach { m -> FilterChip(selected = splitMode == m, onClick = { if (splitMode != m) { splitMode = m; assign = emptyMap(); filter = "" } }, label = { Text(stringResource(m.labelRes)) }) }
                    }
                    if (splitMode == SplitMode.SIZE) OutlinedTextField(
                        value = splitSize, onValueChange = { v -> splitSize = v.filter { it.isDigit() }.take(4) },
                        label = { Text(stringResource(R.string.tools_make_split_size)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                    ) else SplitPicker(
                        tracks = first?.let { loaded[it.id] }, mode = splitMode, partsCount = partsCount, onPartsCount = { partsCount = it },
                        restAsPart = restAsPart, onRestAsPart = { restAsPart = it }, partNames = partNames, onPartName = { n, v -> partNames = partNames.toMutableList().also { l -> l[n] = v } },
                        assign = assign, onAssign = { key, part -> assign = if (part == null) assign - key else assign + (key to part) },
                        filter = filter, onFilter = { filter = it },
                    )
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
            OutlinedTextField(
                value = shownName, onValueChange = { name = it; nameEdited = true },
                label = { Text(stringResource(R.string.editor_new_playlist_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            val ready = picked.isNotEmpty() && shownName.isNotBlank() && (op != Op.MERGE || picked.size >= 2) &&
                (op != Op.SPLIT || if (splitMode == SplitMode.SIZE) (splitSize.toIntOrNull() ?: 0) > 0 else pickedParts >= 1 && inputs.assign.isNotEmpty())
            val shown = preview?.takeIf { it.inputs == inputs }
            if (shown != null) {
                Spacer(Modifier.height(4.dp))
                BeforeAfter(shown.before, shown.after)
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                if (busy || previewing) {
                    CircularProgressIndicator(Modifier.size(18.dp))
                    if (busy) progress?.let { Text(stringResource(R.string.tools_progress_make, it.done, it.total), style = MaterialTheme.typography.bodySmall) }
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
                    busy = true
                    val i = inputs
                    val chosen = picked
                    // What the preview showed, when nothing changed since: exactly that is made.
                    val ready0 = preview?.takeIf { it.inputs == i }
                    scope.launch {
                        try {
                            val parts = ready0?.after ?: plan(i, chosen.map { tracksOf(it) })
                            if (parts.isEmpty()) throw IllegalStateException(ctx.getString(R.string.tools_make_preview_none))
                            var added = 0
                            var failed = 0
                            for ((n, tracks) in parts) {
                                val r = Tools.createWith(ctx, provider, n, com.xlollx.songport.sync.Signature.forNew(ctx.env), tracks) { progress = it }
                                added += r.added; failed += r.failed.size
                            }
                            val done = if (parts.size == 1) ctx.getString(R.string.tools_make_done, parts.first().first, added)
                            else ctx.getString(R.string.tools_make_done_parts, parts.size, added)
                            snackbar.showSnackbar(done + (if (failed > 0) " · " + ctx.getString(R.string.tools_make_failed, failed) else ""))
                            preview = null
                            lists = null
                            lists = try { provider.playlists(ctx) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                            snackbar.showSnackbar(e.userMessage(ctx))
                        }
                        busy = false
                    }
                }) { Text(stringResource(R.string.tools_make_run)) }
            }
        }
    }
}

/**
 * The pickers of a split by artist, album or tracks: how many parts (2-5), their names, whether the
 * tracks in no part become the last one, and a part for each artist, album or track. One part each,
 * so a track can never land in two.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SplitPicker(
    tracks: List<Track>?, mode: SplitMode, partsCount: Int, onPartsCount: (Int) -> Unit, restAsPart: Boolean, onRestAsPart: (Boolean) -> Unit,
    partNames: List<String>, onPartName: (Int, String) -> Unit, assign: Map<String, Int>, onAssign: (String, Int?) -> Unit,
    filter: String, onFilter: (String) -> Unit,
) {
    Text(stringResource(R.string.tools_make_parts), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (2..5).forEach { n -> FilterChip(selected = partsCount == n, onClick = { onPartsCount(n) }, label = { Text("$n") }) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = restAsPart, onCheckedChange = onRestAsPart)
        Text(stringResource(R.string.tools_make_rest_part), style = MaterialTheme.typography.bodyMedium)
    }
    if (!restAsPart) Text(stringResource(R.string.tools_make_rest_stays), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val k = partsCount - if (restAsPart) 1 else 0
    (1..k).forEach { n ->
        OutlinedTextField(
            value = partNames[n - 1], onValueChange = { onPartName(n - 1, it) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tools_make_part_field, n)) },
        )
    }
    if (tracks == null) {
        Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.loading)) }
        return
    }
    Text(stringResource(R.string.tools_make_pick_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // The rows: key (what the part is picked by) and the text shown.
    val rows: List<Pair<String, String>> = when (mode) {
        SplitMode.ARTIST -> PlaylistOps.valuesOf(tracks, PlaylistOps.GroupKey.ARTIST).map { (v, n) -> v to "$v · $n" }
        SplitMode.ALBUM -> PlaylistOps.valuesOf(tracks, PlaylistOps.GroupKey.ALBUM).map { (v, n) -> v to "$v · $n" }
        else -> tracks.mapIndexed { i, t -> "$i" to "${i + 1}. ${t.title} · ${t.artists.joinToString(", ")}" }
    }
    if (rows.size > 12) OutlinedTextField(value = filter, onValueChange = onFilter, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tools_make_filter)) })
    val matching = if (filter.isBlank()) rows else rows.filter { it.second.contains(filter.trim(), ignoreCase = true) }
    val limit = 80
    matching.take(limit).forEach { (key, text) ->
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..k).forEach { n ->
                    val on = assign[key] == n
                    FilterChip(selected = on, onClick = { onAssign(key, if (on) null else n) }, label = { Text(partNames[n - 1].trim().ifEmpty { "$n" }, maxLines = 1) })
                }
            }
        }
    }
    if (matching.size > limit) Text(stringResource(R.string.tools_make_more, matching.size - limit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !showAfter, onClick = { showAfter = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.tools_make_before)) }
                    SegmentedButton(selected = showAfter, onClick = { showAfter = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.tools_make_after)) }
                }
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
            Text("${i + 1}. ${t.title} · ${t.artists.firstOrNull().orEmpty()}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (tracks.size > shown.size) Text(stringResource(R.string.tools_make_more, tracks.size - shown.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
