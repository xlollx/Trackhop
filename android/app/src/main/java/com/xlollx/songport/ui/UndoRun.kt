package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AfterPutBack
import com.xlollx.songport.sync.RunMoment
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.TimeMachine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** For the UI tests: the button on a run's row, the page's own button, the switch that pauses the syncs. */
internal const val UNDO_RUN_TAG = "undo-run"
internal const val UNDO_RUN_GO_TAG = "undo-run-go"
internal const val UNDO_RUN_PAUSE_TAG = "undo-run-pause"
internal const val UNDO_LEFT_TAG = "undo-left-paused"

/** What the playlist of [report]'s run was before it ([RunMoment]); null until read, and where there is nothing to go back to. */
@Composable
internal fun rememberBefore(report: SyncReport?, job: SyncJob?): RunMoment.Before? {
    val ctx = LocalContext.current
    val before by produceState<RunMoment.Before?>(null, report?.id, report?.partial, report?.added, job?.target) {
        value = if (report == null || job == null || report.added + report.removed == 0) null
            else withContext(Dispatchers.IO) { runCatching { RunMoment.before(ctx.env, report, job) }.getOrNull() }
    }
    return before
}

/** On a run's row: "Before this sync…", which opens [UndoRunPage]; where the run could keep no copy and nothing older is left, a line that says so. */
@Composable
internal fun UndoRunButton(report: SyncReport?, job: SyncJob?, modifier: Modifier = Modifier) {
    val before = rememberBefore(report, job) ?: return
    if (report == null || job == null) return
    if (before.id == null) return PageNote(RunMoment.words(LocalContext.current.env, before, ::formatDate).joinToString(" "), modifier)
    var open by rememberSaveable(report.id) { mutableStateOf(false) }
    // Its words can take three lines: the usual round ends would cut their corners.
    TextButton(onClick = { open = true }, shape = MaterialTheme.shapes.small, modifier = modifier.heightIn(min = 48.dp).testTag(UNDO_RUN_TAG)) { Text(stringResource(R.string.undo_run_title) + "…") }
    if (open) UndoRunPage(report, job, before) { open = false }
}

/**
 * The time machine at the moment just before a run: what would come back and what would go, read from the
 * service now and before anything is written, then the button, which asks once more and says what the
 * syncs of this playlist would do next, with the way to pause them.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun UndoRunPage(report: SyncReport, job: SyncJob, before: RunMoment.Before, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val ref = remember(report.id) { RunMoment.playlist(report, job) }
    val provider = Providers.byId(ref.provider)
    val playlistId = ref.playlistId
    if (provider == null || playlistId == null) return
    val name = playlistDisplayName(playlistId, ref.playlistName, provider.serviceId)
    val running by TimeMachineRun.run.running.collectAsState()
    val done by TimeMachineRun.run.finished.collectAsState()
    var changes by remember { mutableIntStateOf(0) }
    var plan by remember { mutableStateOf<TimeMachine.Plan?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var asking by rememberSaveable { mutableStateOf<TimeMachine.How?>(null) }
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        TimeMachineRun.run.finished.value = null
        changes++
        scope.launch {
            r.onSuccess { x ->
                val text = listOfNotNull(
                    ctx.getString(R.string.time_machine_done, x.name, x.added, x.removed),
                    if (x.paused.isEmpty()) null else ctx.getString(R.string.undo_paused, x.paused.joinToString(", ")),
                    if (x.failed.isEmpty()) null else ctx.getString(R.string.time_machine_failed, x.failed.take(10).joinToString(", ") + if (x.failed.size > 10) ", …" else ""),
                ).joinToString("\n")
                snackbar.showSnackbar(text, duration = if (x.failed.isEmpty() && x.paused.isEmpty()) SnackbarDuration.Short else SnackbarDuration.Long)
            }.onFailure { snackbar.showSnackbar(it.userMessage(ctx)) }
        }
    }
    LaunchedEffect(running, changes) {
        if (running) return@LaunchedEffect
        error = null
        try {
            plan = withContext(Dispatchers.IO) {
                val moment = TimeMachine.moment(ctx.env, provider, playlistId, ref.playlistName, before.id.orEmpty()) ?: throw IllegalStateException(ctx.getString(R.string.time_machine_cannot))
                TimeMachine.plan(ctx.env, provider, playlistId, ref.playlistName, moment)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }
    val p = plan
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                topBar = {
                    ThemedTopAppBar(
                        title = { Text(stringResource(R.string.undo_run_title)) },
                        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                    )
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.widthIn(max = WindowLayout.READABLE_CONTENT).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProviderBadge(provider, 40.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleLarge)
                                Text(report.jobName + " · " + formatDate(report.startedEpoch), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        RunMoment.words(ctx.env, before, ::formatDate).forEach { PageNote(it, tone = if (before.own) Tone.Neutral else Tone.Warning) }
                        if (running) ToolLoading(stringResource(R.string.loading))
                        else if (p == null) {
                            if (error != null) ToolError(error.orEmpty()) { changes++ } else ToolLoading(stringResource(R.string.dest_restore_reading, provider.label(ctx.env)))
                        }
                        if (p != null) UndoPlan(p, provider.label(ctx.env), running, onRetry = { changes++ }) { asking = it }
                    }
                }
            }
        }
    }
    // After the page: when both are made anew together, the question is the one on top.
    val how = asking
    if (how != null && p != null) UndoAsk(p, how, provider.id, onDismiss = { asking = null }) { pause ->
        val app = ctx.applicationContext
        TimeMachineRun.run.start {
            val store = Store.get(app)
            val was = store.data
            TimeMachine.restore(app.env, provider, p, how, pause).also { if (it.paused.isNotEmpty()) Scheduler.applyChanges(app, was, store.data) }
        }
    }
}

@Composable
private fun UndoPlan(p: TimeMachine.Plan, service: String, running: Boolean, onRetry: () -> Unit, onPick: (TimeMachine.How) -> Unit) {
    if (p.gone) ToolNote(stringResource(R.string.time_machine_gone, service))
    p.problem?.let { why -> ToolError(why) { onRetry() } }
    if (p.problem == null) p.holes?.let { PageNote(it, tone = Tone.Warning) }
    val same = p.problem == null && !p.gone && p.missing.isEmpty() && p.extra.isEmpty()
    when {
        TimeMachine.How.EXACT in p.ways -> {
            Text(stringResource(R.string.undo_since), style = MaterialTheme.typography.bodyMedium)
            MainButton(onClick = { onPick(TimeMachine.How.EXACT) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(UNDO_RUN_GO_TAG), enabled = !running) {
                Icon(Icons.Filled.Restore, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.undo_run))
            }
        }
        same -> ToolNote(stringResource(R.string.time_machine_same))
        !p.gone && p.problem == null && p.holes == null -> ToolNote(stringResource(R.string.time_machine_cannot))
    }
    if (p.problem == null && !p.gone) {
        SongList(stringResource(R.string.undo_added, p.missing.size), p.missing, JobColor.BLUE)
        // "To take out" only where something can be.
        val out = TimeMachine.How.EXACT in p.ways
        SongList(stringResource(if (out) R.string.undo_removed else R.string.time_machine_came, p.extra.size), p.extra, if (out) JobColor.RED else JobColor.TEAL)
    }
    val others = listOf(TimeMachine.How.MISSING, TimeMachine.How.COPY).filter { it in p.ways && !(same && it == TimeMachine.How.COPY) }
    if (others.isNotEmpty()) PrefSection(stringResource(R.string.undo_other_ways), accent = JobColor.GREEN) {
        others.forEach { w ->
            if (w == TimeMachine.How.MISSING) PrefRow(Icons.Filled.AddCircleOutline, stringResource(R.string.time_machine_missing) + " (${p.missing.size})", stringResource(R.string.time_machine_missing_note), enabled = !running) { onPick(w) }
            else PrefRow(Icons.Filled.ContentCopy, stringResource(R.string.time_machine_copy), stringResource(R.string.time_machine_copy_note), enabled = !running) { onPick(w) }
        }
    }
}

/** Asked before anything is written: how many songs come and go, what the syncs would do next, and whether to pause them first (yes, unless the person says no). */
@Composable
private fun UndoAsk(p: TimeMachine.Plan, how: TimeMachine.How, provider: String, onDismiss: () -> Unit, onYes: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val data by Store.get(ctx).state.collectAsState()
    val syncs = remember(data.jobs, how) { if (how == TimeMachine.How.COPY) emptyList() else AfterPutBack.syncs(ctx.env, provider, p.playlistId, adds = p.missing.isNotEmpty()) }
    val byItself = syncs.any { it.byItself }
    var pause by rememberSaveable { mutableStateOf(true) }
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(when (how) { TimeMachine.How.EXACT -> R.string.undo_run; TimeMachine.How.MISSING -> R.string.time_machine_missing; TimeMachine.How.COPY -> R.string.time_machine_copy })) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when (how) {
                        TimeMachine.How.EXACT -> stringResource(R.string.undo_added, p.missing.size) + "\n" + stringResource(R.string.undo_removed, p.extra.size)
                        TimeMachine.How.MISSING -> stringResource(R.string.undo_added, p.missing.size) + "\n" + stringResource(R.string.time_machine_missing_note)
                        TimeMachine.How.COPY -> stringResource(R.string.time_machine_copy_note)
                    },
                )
                if (how == TimeMachine.How.EXACT && !p.kept) Text(stringResource(R.string.time_machine_exact_note_off, p.extra.size))
                syncs.forEach { PageNote(AfterPutBack.words(ctx.env, it), tone = Tone.Warning) }
                if (byItself) Row(
                    Modifier.fillMaxWidth().toggleable(pause, role = Role.Switch) { pause = it }.testTag(UNDO_RUN_PAUSE_TAG).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.undo_pause), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.undo_pause_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = pause, onCheckedChange = null)
                }
                // What this phone cannot see: the same playlist synced by a server or another phone.
                if (how != TimeMachine.How.COPY) Text(stringResource(R.string.undo_other_devices), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { MainButton(onClick = { onDismiss(); onYes(pause && byItself) }) { Text(stringResource(R.string.dest_restore_action)) } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * On the Syncs page: the syncs still off since a playlist was put back, also when the app was closed half way.
 * It stays until each is on again, or the person says to leave them so ([AfterPutBack.left]).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun PausedForUndo(data: com.xlollx.songport.data.StoreData) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by TimeMachineRun.run.running.collectAsState()
    val left = remember(data, running) { AfterPutBack.left(data) }
    fun answer(on: Boolean, at: Long) {
        val app = ctx.applicationContext
        scope.launch(Dispatchers.IO) {
            val store = Store.get(app)
            val was = store.data
            AfterPutBack.answer(app.env, on, at)
            if (on) Scheduler.applyChanges(app, was, store.data)
        }
    }
    left.forEach { (p, n) ->
        androidx.compose.material3.Card(
            Modifier.fillMaxWidth().testTag(UNDO_LEFT_TAG),
            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(AfterPutBack.words(ctx.env, p, n), style = MaterialTheme.typography.bodyMedium)
                androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = { answer(false, p.at) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.undo_left_off)) }
                    TextButton(onClick = { answer(true, p.at) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.undo_left_on)) }
                }
            }
        }
    }
}
