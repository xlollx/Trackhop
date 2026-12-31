package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.DestinationCopies
import com.xlollx.songport.sync.MovedFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal const val MOVED_ROW_TAG = "moved-files-row"

/** Songs of one list shown; the rest is a number, and is put back with the others. */
private const val MOVED_ROWS = 200

/**
 * Tools › a personal server › After tidying your files ([MovedFiles]): a copy before the files are touched, then a look at
 * what the playlists and favourites lost with them, every song shown before anything is put back.
 */
@Composable
internal fun MovedFilesPage(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val work = MovedFilesWork.running.collectAsState().value
    val changed = MovedFilesWork.changed.collectAsState().value
    val kept by produceState<Pair<List<DestinationCopies.Summary>, MovedFiles.Look?>?>(null, provider.id, changed) {
        value = withContext(Dispatchers.IO) { DestinationCopies.list(ctx.env).filter { it.provider == provider.id } to MovedFiles.last(ctx.env, provider) }
    }
    var asOf by rememberSaveable(provider.id) { mutableStateOf(0L) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable(provider.id) { mutableStateOf(false) }
    val said = MovedFilesWork.said.collectAsState().value.firstOrNull { it.provider == provider.id }
    LaunchedEffect(said) {
        if (said == null) return@LaunchedEffect
        snackbar.showSnackbar(said.text, duration = SnackbarDuration.Long)
        MovedFilesWork.said.update { it - said }
    }
    val (copies, look) = kept ?: return ToolLoading(stringResource(R.string.loading))
    fun key(p: MovedFiles.Part, s: MovedFiles.Song) = p.id + "|" + s.was.id
    // The sure ones are ticked for the person; a new look starts over.
    var picked by rememberSaveable(provider.id, look?.at) { mutableStateOf(look?.parts.orEmpty().flatMapTo(HashSet()) { p -> p.chosen.map { p.id + "|" + it } }) }
    val ticked = look?.parts.orEmpty().flatMap { p -> p.found.filter { key(p, it) in picked }.map { p to it } }
    val free = work == null
    val app = ctx.applicationContext

    if (choosing) ChoiceDialog(
        stringResource(R.string.moved_as_of), listOf(0L to stringResource(R.string.moved_as_of_last)) + copies.map { it.takenAt to formatDate(it.takenAt) }, asOf, onDismiss = { choosing = false },
    ) { asOf = it; choosing = false }
    if (asking && ticked.isNotEmpty()) AskDialog(pluralStringResource(R.plurals.moved_found, ticked.size, ticked.size), stringResource(R.string.moved_put_note), stringResource(R.string.moved_put), { asking = false }) {
        MovedFilesWork.put(app, provider, ticked.groupBy({ it.first.id }, { it.second.was.id }).mapValues { it.value.toSet() })
    }

    Text(stringResource(R.string.moved_note, provider.label(ctx)), style = MaterialTheme.typography.bodyMedium)
    PrefSection(stringResource(R.string.moved_before), accent = JobColor.TEAL) {
        PrefRow(
            Icons.Filled.ContentCopy, stringResource(R.string.moved_copy),
            copies.firstOrNull()?.let { stringResource(R.string.moved_copy_last, formatDate(it.takenAt)) } ?: stringResource(R.string.moved_copy_none), enabled = free, chevron = false,
        ) { MovedFilesWork.copy(app, provider) }
    }
    PrefSection(stringResource(R.string.moved_after), accent = JobColor.GREEN) {
        PrefRow(Icons.Filled.Search, stringResource(R.string.moved_look), enabled = free, chevron = false) { MovedFilesWork.look(app, provider, asOf) }
        if (copies.isNotEmpty()) PrefRow(Icons.Filled.DateRange, stringResource(R.string.moved_as_of), if (asOf == 0L) stringResource(R.string.moved_as_of_last) else formatDate(asOf), enabled = free) { choosing = true }
    }

    if (work != null && work.provider == provider.id) PageCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val s = work.step
            Text(
                when {
                    work.stopping -> stringResource(R.string.sync_stopping)
                    s != null -> stringResource(R.string.moved_step, playlistDisplayName(null, s.name), s.done, s.total)
                    work.kind == MovedFilesWork.Kind.PUT -> stringResource(R.string.moved_working)
                    else -> stringResource(R.string.loading)
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (s != null && s.total > 0) LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
            if (work.kind == MovedFilesWork.Kind.LOOK) OutlinedButton(enabled = !work.stopping, onClick = { MovedFilesWork.stop() }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(stringResource(R.string.sync_stop)) }
        }
    }
    if (look == null || work?.kind == MovedFilesWork.Kind.LOOK) return

    PageCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (look.found > 0) pluralStringResource(R.plurals.moved_found, look.found, look.found) else stringResource(R.string.moved_none), style = MaterialTheme.typography.titleMedium)
            Text(formatDate(look.at) + "\n" + stringResource(R.string.moved_known, look.known, look.lists), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (look.notRead.isNotEmpty()) Text(look.notRead.joinToString("\n") { "${it.name}: ${it.why}" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            if (look.found > 0) MainButton(onClick = { asking = true }, enabled = free && ticked.isNotEmpty(), modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(stringResource(R.string.moved_put) + " (${ticked.size})") }
        }
    }
    look.parts.forEach { p ->
        PageSectionTitle(playlistDisplayName(p.id, p.name, provider.id))
        Text(
            listOfNotNull(
                stringResource(R.string.moved_was, formatDate(p.at)),
                stringResource(R.string.moved_missing, p.missing.size).takeIf { p.missing.isNotEmpty() },
                stringResource(R.string.moved_taken, p.takenOut).takeIf { p.takenOut > 0 },
            ).joinToString("\n"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (p.gone) PageNote(stringResource(R.string.moved_gone))
        if (p.undoneBy.isNotEmpty()) PageNote(stringResource(R.string.time_machine_undone, p.undoneBy.joinToString(", ")), tone = Tone.Warning)
        p.found.take(MOVED_ROWS).forEach { s -> key(p, s).let { k -> MovedRow(s, k in picked, free) { on -> picked = HashSet(picked).apply { if (on) add(k) else remove(k) } } } }
        if (p.found.size > MOVED_ROWS) Text("+${p.found.size - MOVED_ROWS}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SongList(stringResource(R.string.moved_missing, p.missing.size), p.missing.map { it.was }, JobColor.RED)
    }
}

/** A lost song, and the one on the server now; ticked with a tap anywhere on it. */
@Composable
private fun MovedRow(s: MovedFiles.Song, ticked: Boolean, enabled: Boolean, onTick: (Boolean) -> Unit) = PageCard(Modifier.testTag(MOVED_ROW_TAG), selected = ticked) {
    Row(Modifier.fillMaxWidth().toggleable(ticked, enabled, Role.Checkbox, onTick).padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = ticked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        val quiet = if (ticked) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.weight(1f)) {
            Text(s.was.title, style = MaterialTheme.typography.titleSmall)
            if (s.was.artistLine.isNotBlank()) Text(s.was.artistLine, style = MaterialTheme.typography.bodySmall, color = quiet)
            val now = s.now!!
            val words = listOfNotNull(now.artistLine.ifBlank { null }, now.title, now.album.ifBlank { null }).joinToString(" · ")
            Text(if (s.possible > 1) stringResource(R.string.moved_many, s.possible, words) else stringResource(if (s.sure) R.string.moved_now else R.string.moved_maybe, words), style = MaterialTheme.typography.labelMedium, color = quiet)
        }
    }
}
