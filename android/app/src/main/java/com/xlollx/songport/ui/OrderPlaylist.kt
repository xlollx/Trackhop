package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.PlaylistOrder
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** For the UI tests: the way in, an order's chip (its name after it), the page's button, the way back, the switch that pauses the syncs, the yes of the question. */
internal const val ORDER_OPEN_TAG = "order-open"
internal const val ORDER_BY_TAG = "order-by-"
internal const val ORDER_GO_TAG = "order-go"
internal const val ORDER_UNDO_TAG = "order-undo"
internal const val ORDER_PAUSE_TAG = "order-pause"
internal const val ORDER_YES_TAG = "order-yes"

/** A playlist being put in order, in the app's own scope: leaving the page neither stops it nor loses how it went. */
internal object OrderRun {
    /** How it went, in words; [key]: the playlist's. */
    class Outcome(val key: String, val lines: List<String>, val done: Boolean)

    val run = AppRun<Outcome>()
    /** The playlist's own page, while it is open: it says the outcome itself, and stays with it. */
    var shownOn: String? = null

    fun key(p: MusicProvider, playlistId: String) = p.id + "\u0000" + playlistId
}

/** On a page with playlists: how it went, for a playlist whose own page was left meanwhile. */
@Composable
internal fun OrderOutcome(snackbar: SnackbarHostState, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val done by OrderRun.run.finished.collectAsState()
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        if (OrderRun.shownOn != null) return@LaunchedEffect
        OrderRun.run.finished.value = null
        onDone()
        scope.launch { snackbar.showSnackbar(r.fold({ it.lines.joinToString("\n") }, { it.userMessage(ctx) }), duration = SnackbarDuration.Long) }
    }
}

/**
 * "Put in order": the playlist itself, on its service, by title, artist, album, date added, year or tempo, or shuffled
 * ([PlaylistOrder]). What can be done and the first songs of the new order come before anything is written; the
 * button asks once more, and names the syncs that would put another order back. An order made here can be taken back.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun OrderPlaylistPage(provider: MusicProvider, playlist: Playlist, onChanged: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val env = ctx.env
    val service = provider.label(env)
    val key = remember(provider.id, playlist.id) { OrderRun.key(provider, playlist.id) }
    val running by OrderRun.run.running.collectAsState()
    val finished by OrderRun.run.finished.collectAsState()
    var changes by remember { mutableIntStateOf(0) }
    var look by remember { mutableStateOf<PlaylistOrder.Look?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // What was chosen is still so after a rotation.
    var by by rememberSaveable { mutableStateOf<PlaylistOrder.By?>(null) }
    var backwards by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf<Long?>(null) }
    val drawn = rememberSaveable { kotlin.random.Random.nextLong() }
    var asking by rememberSaveable { mutableStateOf(false) }
    var undoing by rememberSaveable { mutableStateOf(false) }
    var said by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var sure by rememberSaveable { mutableStateOf(true) }
    androidx.compose.runtime.DisposableEffect(key) { OrderRun.shownOn = key; onDispose { if (OrderRun.shownOn == key) OrderRun.shownOn = null } }
    LaunchedEffect(finished) {
        val r = finished ?: return@LaunchedEffect
        OrderRun.run.finished.value = null
        said = r.fold({ it.lines }, { listOf(it.userMessage(ctx)) })
        sure = r.getOrNull()?.done == true
        // What was on the page is the list of before: read again, then shown.
        look = null
        onChanged(); changes++
    }
    LaunchedEffect(running, changes) {
        if (running) return@LaunchedEffect
        error = null
        try {
            look = withContext(Dispatchers.IO) { PlaylistOrder.look(env, provider, playlist) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx); look = null }
    }
    val l = look
    // A shuffle that stopped goes on with its own number, also when the page was closed meanwhile.
    val seed = asked ?: l?.seed ?: drawn
    val plan = remember(l, by, backwards, seed) { by?.let { l?.plan(env, it, backwards, seed) } }
    fun start(block: suspend () -> PlaylistOrder.Result, undone: Boolean) {
        val app = ctx.applicationContext
        said = emptyList()
        OrderRun.run.start {
            val store = Store.get(app)
            val was = store.data
            // Also when it is cut short: the syncs turned off stay off once a song may have moved.
            val r = try { block() } finally { if (store.data.jobs != was.jobs) Scheduler.applyChanges(app, was, store.data) }
            OrderRun.Outcome(key, PlaylistOrder.words(app.env, r, undone), r.done)
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold(
                topBar = {
                    ThemedTopAppBar(
                        title = { Text(stringResource(R.string.order_title)) },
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
                                Text(playlist.name, style = MaterialTheme.typography.titleLarge)
                                val songs = l?.now?.size?.takeIf { it > 0 } ?: playlist.trackCount
                                Text(service + if (songs >= 0) " · " + stringResource(R.string.tracks_count, songs) else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(stringResource(R.string.order_about, service), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        said.forEachIndexed { i, line -> PageNote(line, tone = if (sure) Tone.Ok else if (i == 0) Tone.Warning else Tone.Neutral) }
                        when {
                            running -> ToolLoading(stringResource(R.string.order_running))
                            error != null -> ToolError(error.orEmpty()) { changes++ }
                            l == null -> ToolLoading(stringResource(R.string.loading))
                        }
                        if (l != null && error == null) {
                            l.problem?.let {
                                PageNote(it, tone = Tone.Warning)
                                PageNote(stringResource(R.string.order_instead, stringResource(R.string.tools_make_title)))
                            }
                            l.undo?.let { u ->
                                PrefSection(null, accent = JobColor.GREEN) {
                                    PrefRow(Icons.Filled.Restore, stringResource(R.string.order_undo, formatDate(u.at)), stringResource(R.string.order_undo_desc), Modifier.testTag(ORDER_UNDO_TAG), enabled = !running) { undoing = true; asking = true }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                PlaylistOrder.By.entries.forEach { o ->
                                    FilterChip(
                                        selected = by == o, onClick = { by = o }, enabled = l.problem == null && o !in l.off && !running,
                                        label = { Text(PlaylistOrder.label(env, o)) }, modifier = Modifier.testTag(ORDER_BY_TAG + o.name),
                                    )
                                }
                            }
                            l.off.values.distinct().forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        if (plan != null && l?.problem == null && !running && error == null) {
                            if (plan.by == PlaylistOrder.By.SHUFFLE) PrefSection(null, accent = JobColor.BLUE) {
                                PrefRow(Icons.Filled.Shuffle, stringResource(R.string.order_again), chevron = false) { asked = kotlin.random.Random.nextLong() }
                            } else PrefSection(null, accent = JobColor.BLUE) {
                                PrefSwitch(Icons.Filled.SwapVert, stringResource(R.string.order_backwards), stringResource(R.string.order_backwards_desc), backwards) { backwards = it }
                            }
                            plan.problem?.let { PageNote(it, tone = Tone.Warning) }
                            if (plan.problem == null && plan.moves == 0) PageNote(stringResource(R.string.order_same), tone = Tone.Ok)
                            PrefSection(stringResource(R.string.order_first), accent = JobColor.BLUE, footer = listOfNotNull(
                                if (plan.moves > 0) stringResource(R.string.order_moves, plan.moves, l!!.now.size) else null,
                                if (plan.unknown > 0) stringResource(R.string.order_unknown, plan.unknown) else null,
                                if (provider.movesCostQuota) stringResource(R.string.order_moves_left, service, PlaylistOrder.movesLeft(env, provider)) else null,
                            ).joinToString("\n").ifEmpty { null }) {
                                plan.wanted.take(PlaylistOrder.PREVIEW).forEachIndexed { i, t ->
                                    PrefRow(null, "${i + 1}. ${t.title}", PlaylistOrder.detail(t, plan.by, ::formatDate))
                                }
                            }
                            l?.syncs?.forEach { PageNote(PlaylistOrder.words(env, it), tone = if (it.effect == PlaylistOrder.Effect.ADDS) Tone.Neutral else Tone.Warning) }
                            MainButton(onClick = { undoing = false; asking = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(ORDER_GO_TAG), enabled = plan.ready) {
                                Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.order_title))
                            }
                        }
                    }
                }
            }
        }
    }
    // After the page: when both are made anew together, the question is the one on top.
    if (asking && l != null && !running && (if (undoing) l.undo != null else plan?.ready == true)) OrderAsk(l, service, undoing, onDismiss = { asking = false }) { pause ->
        val chosen = plan
        if (undoing) start({ PlaylistOrder.undo(ctx.applicationContext.env, l, pause) }, undone = true)
        else if (chosen != null) start({ PlaylistOrder.run(ctx.applicationContext.env, chosen, pause) }, undone = false)
    }
}

/** Asked before a song moves: what happens, and the syncs that would undo it, with the way to pause them first (yes, unless the person says no). */
@Composable
private fun OrderAsk(l: PlaylistOrder.Look, service: String, undo: Boolean, onDismiss: () -> Unit, onYes: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val concerned = l.syncs.filter { it.effect != PlaylistOrder.Effect.ADDS }
    val canPause = concerned.any { it.toPause }
    var pause by rememberSaveable { mutableStateOf(true) }
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (undo) stringResource(R.string.order_undo, l.undo?.let { formatDate(it.at) }.orEmpty()) else stringResource(R.string.order_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (undo) stringResource(R.string.order_undo_desc) else stringResource(R.string.order_confirm, service))
                concerned.forEach { PageNote(PlaylistOrder.words(ctx.env, it), tone = Tone.Warning) }
                if (canPause) Row(
                    Modifier.fillMaxWidth().toggleable(pause, role = Role.Switch) { pause = it }.testTag(ORDER_PAUSE_TAG).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.undo_pause), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.undo_pause_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = pause, onCheckedChange = null)
                }
            }
        },
        confirmButton = { MainButton(onClick = { onDismiss(); onYes(pause && canPause) }, modifier = Modifier.testTag(ORDER_YES_TAG)) { Text(stringResource(if (undo) R.string.dest_restore_action else R.string.order_title)) } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
