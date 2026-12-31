package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.Button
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.Coverage
import com.xlollx.songport.sync.LibraryTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat

internal const val COVERAGE_SHARE_TAG = "coverage-share"

/**
 * Tools › a service › How much of my music is there? ([Coverage]): its songs looked for on another service, before
 * anybody moves. Said as the estimate it is, with its date, what is in doubt and what is missing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoveragePage(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val work = CoverageWork.running.collectAsState().value
    val changed = CoverageWork.changed.collectAsState().value
    val targets = remember(provider.id) { Coverage.targets(ctx.env, provider, Providers.connectors()) }
    val looks by produceState<List<Coverage.Look>?>(null, provider.id, changed) { value = withContext(Dispatchers.IO) { Coverage.all(ctx.env, provider.id) } }
    var lists by remember(provider.id) { mutableStateOf<List<Playlist>?>(null) }
    var toId by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }
    // Null: all of them.
    var chosenId by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(provider.id) {
        lists = try { withContext(Dispatchers.IO) { LibraryTools.unplayableTargets(ctx.env, provider) } } catch (e: CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(e.userMessage(ctx)); emptyList() }
    }
    val said = CoverageWork.said.collectAsState().value
    LaunchedEffect(said) { if (said != null) { snackbar.showSnackbar(said, duration = SnackbarDuration.Long); CoverageWork.said.value = null } }

    Text(stringResource(R.string.cover_note, provider.label(ctx)), style = MaterialTheme.typography.bodyMedium)
    if (targets.isEmpty()) return PageNote(stringResource(R.string.cover_none))
    val mine = work?.takeIf { it.from == provider.id }
    val to = targets.firstOrNull { it.id == (mine?.to ?: toId) } ?: targets.firstOrNull { it.id == looks?.firstOrNull()?.to } ?: targets.first()

    PageSectionTitle(stringResource(R.string.cover_where))
    ServiceTiles(targets.map { t -> ServiceTile(t.id, t.label(ctx), t, detail = looks?.firstOrNull { it.to == t.id && it.songs > 0 }?.let { "${it.percent}%" }) }, to.id, { if (work == null) toId = it })

    val look = looks?.firstOrNull { it.to == to.id }
    val all = stringResource(R.string.ai_songs_all)
    val chosen = lists?.firstOrNull { it.id == chosenId }
    if (mine != null) PageCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val s = mine.step
            Text(
                when {
                    mine.stopping -> stringResource(R.string.sync_stopping)
                    s == null -> stringResource(R.string.loading)
                    s.waiting > 0 -> stringResource(R.string.progress_waiting, s.waiting)
                    s.total == 0 -> stringResource(R.string.ai_songs_reading, playlistDisplayName(null, s.name), s.lists, s.allLists)
                    else -> stringResource(R.string.cover_step, playlistDisplayName(null, s.name), s.done, s.total)
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (s != null && s.allLists > 0) LinearProgressIndicator(progress = { (s.lists + if (s.total > 0) s.done.toFloat() / s.total else 0f) / s.allLists }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.cover_slow), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(enabled = !mine.stopping, onClick = { CoverageWork.stop() }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(stringResource(R.string.sync_stop)) }
        }
    } else {
        PlaylistChoice(
            stringResource(R.string.editor_playlist), lists, chosen, provider, onPick = { chosenId = it.id }, title = chosen?.let { playlistDisplayName(it.id, it.name, provider.id) } ?: all,
            first = { close -> item("all") { PickerRow(all, onClick = { chosenId = null; close() }, selected = chosen == null) { PlaylistThumb(all, null, 48.dp, icon = Icons.Filled.LibraryMusic) } } },
        )
        val half = look?.takeIf { it.ended == 0L && it.playlist == chosen?.id }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (half != null) OutlinedButton(enabled = work == null, onClick = { CoverageWork.look(app, provider, to, chosen?.id, anew = true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_songs_start_again)) }
            Button(enabled = work == null && !lists.isNullOrEmpty(), onClick = { CoverageWork.look(app, provider, to, chosen?.id, anew = false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (half != null) R.string.connect_continue else R.string.cover_start))
            }
        }
        if (look == null) Text(stringResource(R.string.cover_slow), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (look == null) return

    val nf = NumberFormat.getIntegerInstance(discoverLocale(ctx))
    PageCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(provider.label(ctx) + " · " + (look.playlist?.let { playlistDisplayName(it, look.playlistName, provider.id) } ?: all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (look.songs == 0) Text(stringResource(R.string.cover_nothing), style = MaterialTheme.typography.bodyMedium)
            else {
                Text(stringResource(if (look.ended > 0) R.string.cover_share else R.string.cover_so_far, "${look.percent}%", to.label(ctx)), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(COVERAGE_SHARE_TAG))
                LinearProgressIndicator(progress = { look.found.size.toFloat() / look.songs }, modifier = Modifier.fillMaxWidth())
                Text(
                    listOfNotNull(
                        stringResource(R.string.cover_count, nf.format(look.found.size), nf.format(look.songs)),
                        stringResource(R.string.cover_doubts, look.doubts.size).takeIf { look.doubts.isNotEmpty() },
                        stringResource(R.string.cover_missing, look.missing.size).takeIf { look.missing.isNotEmpty() },
                        stringResource(R.string.cover_left, look.left.size).takeIf { look.left.isNotEmpty() },
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(stringResource(R.string.cover_estimate, formatDate(maxOf(look.ended, look.at))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (look.ended == 0L && mine == null) Text(
                stringResource(R.string.ai_songs_half, look.parts.size, look.lists) + if (look.stopped.isEmpty()) "" else "\n" + look.stopped,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (look.notRead.isNotEmpty()) Text(look.notRead.map { "${playlistDisplayName(null, it.name)}: ${it.why}" }.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            if (look.missing.isNotEmpty()) OutlinedButton(onClick = {
                scope.launch {
                    val id = withContext(Dispatchers.IO) { LocalFilesProvider.importTracks(ctx.env, ctx.getString(R.string.cover_file_name, to.label(ctx)), look.missing) }
                    snackbar.showSnackbar(ctx.getString(R.string.cover_saved, id, look.missing.size), duration = SnackbarDuration.Long)
                }
            }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(stringResource(R.string.cover_save)) }
        }
    }
    val short = look.byPlaylist()
    if (short.isNotEmpty() && look.playlist == null) PrefSection(stringResource(R.string.cover_by_playlist), accent = JobColor.ORANGE) {
        short.take(COVER_LISTS).forEach { (name, not, of) -> PrefRow(null, playlistDisplayName(null, name), stringResource(R.string.cover_of_list, not, of)) }
        if (short.size > COVER_LISTS) PrefBlock(indent = false) { Text("+${short.size - COVER_LISTS}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    SongList(stringResource(R.string.cover_missing, look.missing.size), look.missing, JobColor.RED)
    if (look.doubts.isNotEmpty()) PrefSection(stringResource(R.string.cover_doubts, look.doubts.size), accent = JobColor.ORANGE, description = stringResource(R.string.cover_doubts_note)) {
        look.doubts.take(COVER_DOUBTS).forEach { d ->
            PrefRow(null, listOf(d.song.artistLine, d.song.title).filter { it.isNotBlank() }.joinToString(" – "), stringResource(R.string.cover_there, listOf(d.found.artistLine, d.found.title).filter { it.isNotBlank() }.joinToString(" – ")))
        }
        if (look.doubts.size > COVER_DOUBTS) PrefBlock(indent = false) { Text("+${look.doubts.size - COVER_DOUBTS}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private const val COVER_LISTS = 20
private const val COVER_DOUBTS = 100
