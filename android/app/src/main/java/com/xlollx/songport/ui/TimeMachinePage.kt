package com.xlollx.songport.ui

import android.text.format.Formatter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.SongSet
import com.xlollx.songport.sync.TimeMachine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something open inside a tool's page (a playlist, a form): its name for the page's top bar, and what Back does there first. */
internal class ToolInner(val title: String, val back: () -> Unit)

/** Where a tool's page puts its [ToolInner]; the page's top bar and Back read it (ToolsScreen). */
internal val LocalToolInner = compositionLocalOf<MutableState<ToolInner?>> { mutableStateOf(null) }

/** Names what is open inside the tool's page while it is on screen. */
@Composable
internal fun ToolInside(title: String, back: () -> Unit) {
    val holder = LocalToolInner.current
    val mine = remember(title) { ToolInner(title, back) }
    DisposableEffect(mine) {
        holder.value = mine
        // The next one may have come before this one goes.
        onDispose { if (holder.value === mine) holder.value = null }
    }
}

/** A way back being taken, in the app's own scope: leaving the page neither stops it nor loses its outcome. */
internal object TimeMachineRun {
    val run = AppRun<TimeMachine.Result>()
}

/**
 * Tools › Playlist time machine (sync/TimeMachine): the playlists with versions; one opened, its
 * versions by date; a version opened, what left and came since, and the ways back.
 */
@Composable
internal fun TimeMachinePage(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // "service|playlist" of the playlist open, and the version open in it.
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var version by rememberSaveable { mutableStateOf<String?>(null) }
    var changes by remember { mutableIntStateOf(0) }
    val settings = remember { Store.get(ctx) }.state.collectAsState().value.settings
    val running by TimeMachineRun.run.running.collectAsState()
    val done by TimeMachineRun.run.finished.collectAsState()
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        TimeMachineRun.run.finished.value = null
        changes++
        // In the page's scope: clearing [finished] restarts this effect, which would cancel the snackbar.
        scope.launch {
            r.onSuccess { x ->
                val text = ctx.getString(R.string.time_machine_done, x.name, x.added, x.removed) +
                    if (x.failed.isEmpty()) "" else "\n" + ctx.getString(R.string.time_machine_failed, x.failed.take(10).joinToString(", ") + if (x.failed.size > 10) ", …" else "")
                snackbar.showSnackbar(text, duration = if (x.failed.isEmpty()) SnackbarDuration.Short else SnackbarDuration.Long)
            }.onFailure { snackbar.showSnackbar(it.userMessage(ctx)) }
        }
    }
    val heads by produceState<List<PlaylistHistory.Head>?>(null, changes, settings.historyDays) {
        value = withContext(Dispatchers.IO) { PlaylistHistory.all(ctx.env) }
    }
    val all = heads ?: return ToolLoading(stringResource(R.string.loading))
    val head = opened?.let { o -> all.firstOrNull { it.provider + "|" + it.playlistId == o } }
    if (head == null) return TimeMachineList(all, settings.historyDays) { opened = it.provider + "|" + it.playlistId; version = null }

    val provider = Providers.byId(head.provider)
    val moments by produceState<List<TimeMachine.Moment>?>(null, head) {
        value = withContext(Dispatchers.IO) { provider?.let { TimeMachine.moments(ctx.env, it, head.playlistId, head.name) }.orEmpty() }
    }
    val list = moments ?: return ToolLoading(stringResource(R.string.loading))
    val moment = version?.let { v -> list.firstOrNull { it.id == v } }
    if (moment != null && provider != null) {
        ToolInside(formatDate(moment.at)) { version = null }
        return VersionPage(head, provider, moment, list, running, changes)
    }
    ToolInside(head.name) { opened = null }
    if (PlaylistHistory.cutShort(ctx.env, head)) ToolNote(stringResource(R.string.time_machine_since, formatDate(head.versions.first().at)))
    PrefSection(provider?.label(ctx.env) ?: head.service, accent = JobColor.GREEN) {
        list.forEach { m ->
            val change = if (m.came + m.went > 0) " · " + stringResource(R.string.time_machine_change, m.came, m.went) else ""
            PrefRow(
                if (m.from == TimeMachine.From.SEEN) Icons.Filled.History else Icons.Filled.ContentCopy, formatDate(m.at),
                stringResource(R.string.time_machine_songs, m.count) + change + "\n" + stringResource(fromLabel(m.from)),
            ) { version = m.id }
        }
    }
    var forgetting by rememberSaveable(head.playlistId) { mutableStateOf(false) }
    if (forgetting) AskDialog(stringResource(R.string.time_machine_forget), head.name, stringResource(R.string.delete), { forgetting = false }) {
        scope.launch {
            withContext(Dispatchers.IO) { PlaylistHistory.delete(ctx.env, head.provider, head.playlistId) }
            opened = null; changes++
        }
    }
    TextButton(onClick = { forgetting = true }) { Text(stringResource(R.string.time_machine_forget), color = MaterialTheme.colorScheme.error) }
}

/** Asked before anything is written or deleted: what will happen, and the button that does it. */
@Composable
private fun AskDialog(title: String, text: String, action: String, onDismiss: () -> Unit, onYes: () -> Unit) = FitDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { MainButton(onClick = { onDismiss(); onYes() }) { Text(action) } },
    dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

private fun fromLabel(f: TimeMachine.From): Int = when (f) {
    TimeMachine.From.SEEN -> R.string.time_machine_from_seen
    TimeMachine.From.COPY -> R.string.time_machine_from_copy
    TimeMachine.From.BACKUP -> R.string.time_machine_from_backup
    TimeMachine.From.RUN -> R.string.time_machine_from_run
    TimeMachine.From.ORDER -> R.string.time_machine_from_order
}

@Composable
private fun TimeMachineList(all: List<PlaylistHistory.Head>, days: Int, onOpen: (PlaylistHistory.Head) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by rememberSaveable { mutableStateOf(false) }
    val used by produceState(0L, all) { value = withContext(Dispatchers.IO) { PlaylistHistory.bytes(ctx.env) } }
    val room by produceState<PlaylistHistory.Room?>(null, all) { value = withContext(Dispatchers.IO) { PlaylistHistory.full(ctx.env) } }
    @Composable fun daysLabel(n: Int) = if (n == 0) stringResource(R.string.time_machine_keep_off) else stringResource(R.string.releases_window, n)
    if (choosing) ChoiceDialog(
        stringResource(R.string.time_machine_keep), PlaylistHistory.DAY_CHOICES.map { it to daysLabel(it) }, days, onDismiss = { choosing = false },
        note = stringResource(R.string.time_machine_keep_note, Formatter.formatShortFileSize(ctx, used)),
    ) { n ->
        choosing = false
        scope.launch { withContext(Dispatchers.IO) { PlaylistHistory.setDays(ctx.env, n) } }
    }
    Text(stringResource(R.string.time_machine_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (all.isEmpty()) ToolEmpty(stringResource(R.string.time_machine_title), body = stringResource(R.string.time_machine_empty), icon = Icons.Filled.History)
    room?.takeIf { it.full }?.let { ToolNote(stringResource(R.string.time_machine_full, Formatter.formatShortFileSize(ctx, it.bytes), it.cut.size, it.refused.size)) }
    // One section for each service, the playlists that changed last first.
    all.groupBy { it.provider }.forEach { (id, heads) ->
        val provider = Providers.byId(id)
        PrefSection(provider?.label(ctx.env) ?: heads.first().service, accent = JobColor.GREEN) {
            heads.forEach { h ->
                PrefRow(null, h.name, stringResource(R.string.time_machine_versions, h.versions.size, formatDate(h.newest?.at ?: 0)), leading = { ProviderBadge(provider, 32.dp) }) { onOpen(h) }
            }
        }
    }
    PrefSection(stringResource(R.string.tools_section_safety), accent = JobColor.GREEN) {
        PrefRow(Icons.Filled.DateRange, stringResource(R.string.time_machine_keep), daysLabel(days)) { choosing = true }
    }
}

/** One version against the playlist as it is now (read once, here), or against another version; and the ways back. */
@Composable
private fun VersionPage(head: PlaylistHistory.Head, provider: com.xlollx.songport.providers.MusicProvider, moment: TimeMachine.Moment, all: List<TimeMachine.Moment>, running: Boolean, changes: Int) {
    val ctx = LocalContext.current
    var withId by rememberSaveable(moment.id) { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable(moment.id) { mutableStateOf<TimeMachine.How?>(null) }
    val other = withId?.let { id -> all.firstOrNull { it.id == id } }
    var plan by remember(moment.id) { mutableStateOf<TimeMachine.Plan?>(null) }
    var error by remember(moment.id) { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(moment.id, running, changes, tries) {
        // Read again once a way back has been taken: what is left to do is not what it was. Not on
        // [running] alone: a quick one starts and ends between two drawings, and it never looks changed.
        if (running) return@LaunchedEffect
        error = null
        try {
            plan = withContext(Dispatchers.IO) { TimeMachine.plan(ctx.env, provider, head.playlistId, head.name, moment) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }
    fun go(how: TimeMachine.How) {
        val p = plan ?: return
        val env = ctx.applicationContext.env
        TimeMachineRun.run.start { TimeMachine.restore(env, provider, p, how) }
    }
    if (choosing) ChoiceDialog(
        stringResource(R.string.time_machine_compare), listOf<Pair<String?, String>>(null to stringResource(R.string.time_machine_now)) + all.filter { it.id != moment.id }.map { it.id to formatDate(it.at) },
        withId, onDismiss = { choosing = false },
    ) { withId = it; choosing = false }
    val p = plan
    @Composable fun title(how: TimeMachine.How) = stringResource(when (how) {
        TimeMachine.How.MISSING -> R.string.time_machine_missing
        TimeMachine.How.COPY -> R.string.time_machine_copy
        TimeMachine.How.EXACT -> R.string.time_machine_exact
    })
    @Composable fun note(how: TimeMachine.How, p: TimeMachine.Plan) = when (how) {
        TimeMachine.How.MISSING -> stringResource(R.string.time_machine_missing_note)
        TimeMachine.How.COPY -> stringResource(R.string.time_machine_copy_note)
        TimeMachine.How.EXACT -> stringResource(if (p.kept) R.string.time_machine_exact_note else R.string.time_machine_exact_note_off, p.extra.size)
    }
    val how = asking
    if (how != null && p != null) AskDialog(title(how), note(how, p), stringResource(R.string.dest_restore_action), { asking = null }) { go(how) }

    PrefSection(head.name, accent = JobColor.GREEN, description = stringResource(R.string.time_machine_songs, moment.count) + " · " + stringResource(fromLabel(moment.from))) {
        PrefRow(Icons.Filled.DateRange, stringResource(R.string.time_machine_compare), other?.let { formatDate(it.at) } ?: stringResource(R.string.time_machine_now)) { choosing = true }
    }
    if (running) ToolLoading(stringResource(R.string.loading))
    if (other == null && p == null) {
        if (error != null) ToolError(error.orEmpty()) { tries++ } else if (!running) ToolLoading(stringResource(R.string.dest_restore_reading, provider.label(ctx.env)))
    }
    // Beside the drawing: thousands of names to compare on a long playlist.
    val between by produceState<Pair<String, SongSet.Difference>?>(null, moment.id, other?.id) {
        value = other?.let { o -> o.id to withContext(Dispatchers.Default) { SongSet.difference(moment.tracks, o.tracks) } }
    }
    val d = when {
        other != null -> between?.takeIf { it.first == other.id }?.second
        p != null && !p.gone && p.problem == null -> SongSet.Difference(p.extra, p.missing)
        else -> null
    }
    if (other == null && p != null) {
        if (p.gone) ToolNote(stringResource(R.string.time_machine_gone, provider.label(ctx.env)))
        p.problem?.let { why -> ToolError(why) { tries++ } }
        if (p.problem == null) p.holes?.let { PageNote(it, tone = Tone.Warning) }
        if (p.ways.any { it != TimeMachine.How.COPY }) {
            if (p.undoneBy.isNotEmpty()) ToolNote(stringResource(R.string.time_machine_undone, p.undoneBy.joinToString(", ")))
            if (p.others.isNotEmpty() && TimeMachine.How.EXACT in p.ways) ToolNote(stringResource(R.string.time_machine_others, p.others.joinToString(", ")))
        }
        if (p.ways.isNotEmpty()) PrefSection(stringResource(R.string.dest_restore_action), accent = JobColor.GREEN) {
            TimeMachine.How.entries.filter { it in p.ways }.forEach { w ->
                val icon = when (w) { TimeMachine.How.MISSING -> Icons.Filled.AddCircleOutline; TimeMachine.How.COPY -> Icons.Filled.ContentCopy; TimeMachine.How.EXACT -> Icons.Filled.Restore }
                PrefRow(icon, title(w) + if (w == TimeMachine.How.MISSING) " (${p.missing.size})" else "", note(w, p), enabled = !running) { asking = w }
            }
        }
    }
    if (d != null) {
        if (d.none) ToolNote(stringResource(R.string.time_machine_same))
        SongList(stringResource(R.string.time_machine_left, d.went.size), d.went, JobColor.RED)
        SongList(stringResource(R.string.time_machine_came, d.came.size), d.came, JobColor.BLUE)
    }
}

/** Songs under a title; past [MOST] the rest is a number. */
@Composable
internal fun SongList(title: String, songs: List<Track>, accent: JobColor) {
    if (songs.isEmpty()) return
    PrefSection(title, accent = accent) {
        songs.take(MOST).forEach { t ->
            PrefRow(null, t.title, t.artistLine)
        }
        if (songs.size > MOST) PrefBlock(indent = false) { Text("+${songs.size - MOST}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private const val MOST = 100
