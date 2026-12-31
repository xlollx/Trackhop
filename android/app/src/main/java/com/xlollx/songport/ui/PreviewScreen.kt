package com.xlollx.songport.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.ui.text.font.FontWeight
import com.xlollx.songport.providers.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import com.xlollx.songport.shared.Nway
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.text.style.TextDecoration
import com.xlollx.songport.sync.Blocklist
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncPlan
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.sync.QuotaMeter
import com.xlollx.songport.sync.ServiceReads
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update

/** The yes for an exact copy with no song to list (for the UI tests). */
internal const val PREVIEW_EXACT_TAG = "preview-exact"

/**
 * Cosa farebbe la sync, prima di farla: gia' presenti, da aggiungere, da rimuovere, non trovati,
 * e gli abbinamenti incerti da confermare o cambiare sul posto. Per YouTube mostra anche quanta
 * quota giornaliera costerebbe. Si esegue solo dopo aver visto tutto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(job: SyncJob, onClose: () -> Unit, onRun: (SyncJob) -> Unit) {
    val ctx = LocalContext.current
    val engine = remember { SyncEngine(ctx) }
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // What the blocklist catches shows at once as not added; the sync leaves those out when it runs.
    val blocked = remember(data.settings.blocklist, job.blocklistMode, job.aiFilterMode) { Blocklist.checker(data.settings, job) }
    val blacklist: (Track, Boolean) -> Unit = { t, artistOnly -> blacklistTrack(ctx, store, scope, snackbar, t, artistOnly) }
    var plan by remember { mutableStateOf<SyncPlan?>(null) }
    var progress by remember { mutableStateOf<Progress?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmRemovals by remember { mutableStateOf(false) }
    var confirmShrink by remember { mutableStateOf(false) }
    var askExact by rememberSaveable { mutableStateOf(false) }
    // The last run stopped because the copy of the destination it needed first could not be made (sync/DestinationCopies).
    var confirmNoCopy by remember { mutableStateOf(false) }
    // Another sync reading the same connector, which lists one playlist at a time: said, not a silent spinner.
    var waitingFor by remember { mutableStateOf<ServiceReads.Reader?>(null) }
    ScreenBackHandler(onClose)

    // Without internet the preview cannot read the playlists: it says so at once (no spinner waiting
    // out the retries) and reads them as soon as the connection is back, or on Try again.
    val online = rememberOnline()
    var attempt by remember { mutableStateOf(0) }
    // 1.18: the preview goes on when the page is left ([Previews]); the card says how far it is.
    val background = com.xlollx.songport.Features.v2
    val runs by Previews.state.collectAsState()
    // The sync as stored now: a run since the page was opened (card, widget, schedule) is seen here.
    val current = data.jobs.firstOrNull { it.id == job.id } ?: job
    val bgRun = Previews.of(runs[job.id], current)?.takeIf { background }
    LaunchedEffect(bgRun) {
        bgRun ?: return@LaunchedEffect
        progress = bgRun.progress; waitingFor = bgRun.waitingFor
        bgRun.plan?.let { plan = it }
        if (bgRun.error != null) error = bgRun.error
    }
    LaunchedEffect(job.id, attempt, online) {
        if (plan != null) return@LaunchedEffect
        if (!online && com.xlollx.songport.sync.OfflineQueue.needsInternet(job)) { error = ctx.getString(R.string.net_offline); return@LaunchedEffect }
        error = null
        if (background) { Previews.start(ctx.applicationContext, current, again = attempt > 0); return@LaunchedEffect }
        try { plan = engine.plan(job, { progress = it }, createTarget = false, interactive = true, onWait = { waitingFor = it }) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }

    val dst = Providers.byId(job.target.provider)
    val dstName = dst?.displayName ?: job.target.provider
    val p = plan
    // A song let in or told apart here gives the run something to do, whatever the plan read before it.
    var chose by rememberSaveable { mutableStateOf(false) }
    var which by rememberSaveable { mutableStateOf<String?>(null) }
    val hasWork = p != null && (chose || p.toAdd.isNotEmpty() || p.toRemove.isNotEmpty() || job.target.playlistId == null)
    val copyFailed = current.lastReportId?.let { id -> data.reports.firstOrNull { it.id == id } }?.copyFailed == true
    // Into Liked songs a removal is an unlike: the counts and the confirmation say so.
    val unlikes = job.target.playlistId == MusicProvider.LIKED_ID

    ThemedScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ThemedTopAppBar(
                title = { Text(stringResource(R.string.preview_title, job.name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                actions = { HelpButton(Helps.preview, Helps.previewRun, label = stringResource(R.string.preview)) },
            )
        },
        // Run now stays in reach under a long list; the confirmations it depends on sit above it.
        bottomBar = {
            if (p != null && hasWork) Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = {
                        if (p.removalsNeedConfirmation && confirmRemovals) store.confirmRemovals(job.id, p.toRemove.map { it.id })
                        if (p.targetShrunkFrom > 0 && confirmShrink) store.confirmTargetShrink(job.id)
                        if (copyFailed && confirmNoCopy) com.xlollx.songport.sync.DestinationCopies.confirmWithoutCopy(com.xlollx.songport.platform.AndroidEnv.of(ctx), job.id)
                        Previews.clear(job.id)
                        onRun(job)
                    },
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 52.dp).themeAction(ButtonDefaults.shape),
                    colors = themedButtonColors(),
                ) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.run_now))
                }
            }
        },
    ) { padding ->
        // A readable column, centred in a wide window (a tablet, a phone on its side).
        Box(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = WindowLayout.READABLE_CONTENT).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RouteCard(job, newTarget = job.target.playlistId == null)
            when {
                error != null && isNetText(ctx, error) -> Surface(Modifier.fillMaxWidth(), shape = ToolCardShape, color = MaterialTheme.colorScheme.surfaceContainer) {
                    NetErrorState(error, onRetry = { attempt++ })
                }
                error != null -> Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, shape = ToolCardShape, color = MaterialTheme.colorScheme.errorContainer) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(12.dp))
                        Text(error!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                    }
                }
                p == null -> PlanSteps(progress, waitingFor)
                else -> {
                    // The plan in figures, as on the card after a run.
                    val figures = buildList<@Composable (Modifier) -> Unit> {
                        add { m -> Stat("+${p.toAdd.count { !blocked.blocks(it) }}", stringResource(R.string.preview_tile_add), m, tint = MaterialTheme.colorScheme.primary) }
                        if (job.mirrorRemovals || job.twoWayRemovals) add { m ->
                            Stat(
                                "−${p.toRemove.size}", stringResource(if (unlikes) R.string.preview_tile_unlike else R.string.preview_tile_remove), m,
                                tint = if (p.removalsNeedConfirmation) MaterialTheme.colorScheme.error else null,
                            )
                        }
                        add { m -> Stat("${p.alreadyPresent}", stringResource(R.string.preview_tile_present), m) }
                        add { m -> Stat("${p.unmatched.size}", stringResource(R.string.stat_not_found), m, tint = if (p.unmatched.isNotEmpty()) MaterialTheme.colorScheme.tertiary else null) }
                    }
                    // With a large font four tiles in a row cut their words short: two rows of two then.
                    val perRow = if (LocalDensity.current.fontScale > 1.15f) 2 else figures.size
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        figures.chunked(perRow).forEach { row ->
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { it(Modifier.weight(1f)) }
                                // An odd one out keeps the width of its fellows.
                                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (!hasWork) PageCard {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusMark(Icons.Filled.Check, Tone.Ok)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.preview_nothing), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        }
                    }
                    // An exact copy to confirm with no song to list: the next run does it, unless its playlist counts more than it lists ([Nway.countsMore], 0 when not). Null until known.
                    val nothingListed = current.unconfirmedExact && !p.removalsNeedConfirmation
                    val counts by produceState<Int?>(null, p, nothingListed) { value = if (nothingListed) withContext(Dispatchers.IO) { Nway.countsMore(ctx.env, current, p.targetCount) } ?: 0 else null }
                    // What else is worth knowing before running: each on its own line, the warnings first.
                    // The two that count songs open them: which ones, and what can be said of each.
                    val sameNote = p.sharing.takeIf { it.isNotEmpty() }?.let { l -> stringResource(R.string.note_shared_songs, l.sumOf { it.sources.size - 1 }, dstName) }?.takeIf { it in p.notes }
                    val infos = buildList {
                        if (p.removalsNeedConfirmation) add(stringResource(if (unlikes) R.string.preview_unlike_warning else R.string.preview_remove_warning, p.toRemove.size, p.targetCount) to true)
                        if (p.uncertain.isNotEmpty()) add(stringResource(R.string.preview_uncertain, p.uncertain.size) to false)
                        if (p.ignored > 0 && p.keptOut.isEmpty()) add(stringResource(R.string.preview_ignored, p.ignored) to false)
                        p.notes.forEach { if (it != sameNote) add(it to false) }
                        // "To confirm" led here, and what is its own is only out of this list for another reason: to review, or counted and not listed.
                        if (nothingListed) counts?.let { n -> add((if (n == 0) stringResource(R.string.nway_confirm_nothing) else stringResource(R.string.nway_confirm_counts_more, dst?.displayName ?: current.target.provider, n, p.targetCount)) to false) }
                        // The day's limit already ran out while looking: the run goes on by itself after it (DailyResume).
                        if (p.dailyStop != null && job.enabled) add(stringResource(R.string.resume_preview) to false)
                    }
                    if (infos.isNotEmpty() || p.keptOut.isNotEmpty() || sameNote != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (p.keptOut.isNotEmpty()) WhichNote(stringResource(R.string.preview_ignored, p.ignored)) { which = "ignored" }
                        if (sameNote != null) WhichNote(sameNote) { which = "same" }
                        infos.forEach { (text, warn) -> PageNote(text, tone = if (warn) Tone.Error else Tone.Neutral, icon = if (warn) Icons.Filled.Warning else null) }
                    }
                    if (which == "ignored") IgnoredSheet(current, p, { chose = true }) { which = null }
                    if (which == "same") SharingSheet(current, p, engine, { chose = true }) { which = null }
                    // Such a playlist would wait for ever: the yes is given here, after the question that the multi sync's page asks.
                    if (nothingListed && (counts ?: 0) > 0) OutlinedButton(onClick = { askExact = true }, modifier = Modifier.testTag(PREVIEW_EXACT_TAG)) { Text(stringResource(R.string.spread_confirm)) }
                    if (askExact) NwayExactConfirm(listOf(nwayService(current.target.provider) + " · " + playlistDisplayName(current.target.playlistId, current.target.playlistName, dst?.serviceId)), onDismiss = { askExact = false }) {
                        askExact = false
                        store.update { Nway.agreed(it, job.id) }
                    }
                    if (dst?.serviceId == YouTubeProvider.SERVICE) {
                        PageCard {
                            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 12.dp)) {
                                QuotaCard(
                                    used = QuotaMeter.used(data, YouTubeProvider.SERVICE),
                                    searches = QuotaMeter.searchesUsed(data, YouTubeProvider.SERVICE),
                                    sharedCredentials = !dst.usesOwnCredentials(ctx),
                                    estimate = QuotaMeter.estimateAdd(p.toAdd.size),
                                )
                            }
                        }
                    }
                    if (hasWork && (p.removalsNeedConfirmation || p.targetShrunkFrom > 0 || copyFailed)) PageCard(edge = MaterialTheme.colorScheme.error.copy(alpha = 0.5f)) {
                        Column(Modifier.padding(vertical = 4.dp)) {
                        // The one place large removals are confirmed: a deliberate tick, then Run now.
                        // Unticked, the run adds as usual and holds the removals back again.
                        if (p.removalsNeedConfirmation) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value = confirmRemovals, role = Role.Checkbox, onValueChange = { confirmRemovals = it }).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = confirmRemovals, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                                Text(stringResource(if (unlikes) R.string.preview_unlike_confirm else R.string.preview_remove_confirm, p.toRemove.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                HelpButton(Helps.removals)
                            }
                            // A source that renews itself (daylist, Blend, Discover Weekly): one tap says so, and these removals need no tick any more.
                            if (com.xlollx.songport.sync.ChangingPlaylists.offerFollows(current, Providers.byId(current.source.provider)?.serviceId)) {
                                TextButton(
                                    onClick = {
                                        store.upsertJob(current.copy(followsChanges = true))
                                        Previews.clear(job.id)
                                        plan = p.copy(removalsNeedConfirmation = false)
                                        scope.launch { snackbar.showSnackbar(ctx.getString(R.string.preview_follows_done)) }
                                    },
                                    modifier = Modifier.padding(start = 8.dp),
                                ) { Text(stringResource(R.string.preview_follows_offer)) }
                                Text(stringResource(R.string.preview_follows_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                        // The target lists far fewer tracks than the last run left (see the note above): a
                        // run stops unless this is ticked, as a listing read in part would add everything again.
                        if (p.targetShrunkFrom > 0) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value = confirmShrink, role = Role.Checkbox, onValueChange = { confirmShrink = it }).padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = confirmShrink, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    // Emptied in part by a library change: the rebuild also puts it back in the source's order.
                                    when {
                                        !p.targetEmptied -> stringResource(R.string.preview_shrunk_confirm, p.targetCount, p.targetShrunkFrom)
                                        p.targetCount > 0 -> stringResource(R.string.preview_rebuild_part_confirm)
                                        else -> stringResource(R.string.preview_rebuild_confirm)
                                    },
                                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        // The copy of the destination a big change needs first could not be made: the run
                        // stops again unless this is ticked, and then goes ahead without it, this once.
                        if (copyFailed) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value = confirmNoCopy, role = Role.Checkbox, onValueChange = { confirmNoCopy = it }).padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = confirmNoCopy, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                                Text(stringResource(R.string.preview_copy_failed_confirm, dstName), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    }
                    if (p.uncertain.isNotEmpty()) {
                        PageSectionTitle(stringResource(R.string.review_section_uncertain, p.uncertain.size), accent = JobColor.PURPLE) { HelpButton(Helps.uncertain) }
                        var openReview by remember { mutableStateOf<String?>(null) }
                        val webSearch = remember(dst) { dst?.webSearch(ctx) }
                        val whys = remember(p.uncertain) { p.uncertain.associateWith { com.xlollx.songport.sync.MatchExplain.ofReview(store.data, job, it, engine.matchPolicy(job)) } }
                        val gathered = remember(whys) { com.xlollx.songport.sync.MatchExplain.gathered(whys) }
                        var lookEach by remember { mutableStateOf(false) }
                        if (gathered.isNotEmpty()) MaybeTwoCard(gathered.size, open = lookEach, onOpen = { lookEach = true }) {
                            gathered.forEach { engine.rematchInPlan(job, it, it.chosen) }
                            plan = p.copy(uncertain = p.uncertain - gathered).also { Previews.settled(job.id, it) }
                        }
                        p.uncertain.filter { lookEach || it !in gathered }.forEach { review ->
                            var menu by remember { mutableStateOf(false) }
                            Box {
                            ReviewRow(
                                review = review, dstName = dstName, onLongPress = { menu = true },
                                expanded = openReview == review.source.id,
                                onToggle = { openReview = if (openReview == review.source.id) null else review.source.id },
                                onKeep = {
                                    // Settled here: remembered, so the run does not ask again.
                                    engine.rematchInPlan(job, review, review.chosen)
                                    plan = p.copy(uncertain = p.uncertain - review).also { Previews.settled(job.id, it) }
                                },
                                search = { q -> engine.searchOnTarget(job, q, review.source) },
                                webSearchUrl = webSearch,
                                onReplace = { chosen ->
                                    engine.rematchInPlan(job, review, chosen)
                                    plan = p.copy(
                                        uncertain = p.uncertain - review,
                                        toAdd = p.toAdd.filter { it.id != review.chosen.id } + chosen,
                                    ).also { Previews.settled(job.id, it) }
                                },
                                onReplaceSeveral = if (!com.xlollx.songport.sync.SongParts.offered(job)) null else { chosen ->
                                    engine.rematchInPlan(job, review, chosen)
                                    plan = p.copy(
                                        uncertain = p.uncertain - review,
                                        toAdd = p.toAdd.filter { t -> t.id != review.chosen.id && chosen.none { it.id == t.id } } + chosen,
                                    ).also { Previews.settled(job.id, it) }
                                },
                                onError = { m -> scope.launch { snackbar.showSnackbar(m.ifBlank { ctx.getString(R.string.error_generic) }) } },
                                why = whys[review].orEmpty(),
                            )
                            BlacklistMenu(menu, { menu = false }, review.source) { artistOnly -> blacklist(review.source, artistOnly) }
                            }
                        }
                    }
                    TrackList(stringResource(R.string.preview_add, p.toAdd.count { !blocked.blocks(it) }), p.toAdd, MaterialTheme.colorScheme.primary, blocked = blocked, onBlacklist = blacklist)
                    TrackList(stringResource(if (unlikes) R.string.preview_unlike else R.string.preview_remove, p.toRemove.size), p.toRemove, MaterialTheme.colorScheme.error)
                    TrackList(stringResource(R.string.preview_unmatched, p.unmatched.size), p.unmatched, MaterialTheme.colorScheme.tertiary, blocked = blocked, onBlacklist = blacklist)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        }
    }
}

/** From where to where: each side's service mark and playlist; a target still to make says so. */
@Composable
private fun RouteCard(job: SyncJob, newTarget: Boolean) {
    val ctx = LocalContext.current
    PageCard(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(job.source, job.target).forEachIndexed { i, ref ->
                val provider = Providers.byId(ref.provider)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProviderBadge(provider, 40.dp, accountRing(provider?.id))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ref.playlistName.ifBlank { job.name }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(provider?.label(ctx) ?: ref.provider, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (i == 0) Icon(Icons.Filled.ArrowDownward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp).size(20.dp))
            }
            if (newTarget) PageNote(stringResource(R.string.preview_target_new), tone = Tone.Accent)
        }
    }
}

/**
 * What the preview is doing while it works it out: reading the source, reading the target, matching
 * the tracks; the step under way turns, the ones done are ticked, matching fills a bar as it goes.
 */
@Composable
private fun PlanSteps(progress: Progress?, waitingFor: ServiceReads.Reader? = null) {
    val step = when (progress?.step) {
        null, Progress.Step.FETCH_SOURCE -> 0
        Progress.Step.CREATE_TARGET, Progress.Step.FETCH_TARGET -> 1
        Progress.Step.WAITING, Progress.Step.NETWORK_RETRY -> -1
        else -> 2
    }
    // A pause asked by the service keeps the step it came in.
    var last by remember { mutableStateOf(0) }
    val current = if (step < 0) last else step.also { last = it }
    PageCard {
        Column(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(
                stringResource(R.string.progress_fetch_source),
                stringResource(R.string.progress_fetch_target),
                if (current == 2 && progress != null && progress.total > 0) stringResource(R.string.progress_matching, progress.done, progress.total) else stringResource(R.string.preview_step_match),
            ).forEachIndexed { i, label ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        when {
                            i < current -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                            i == current -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp)
                            else -> Box(Modifier.size(18.dp).border(2.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        label, style = MaterialTheme.typography.bodyMedium,
                        color = if (i > current) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (i == 2 && current == 2) progress?.percent?.let { pc ->
                    WorkBar({ pc / 100f }, Modifier.fillMaxWidth().padding(start = 36.dp))
                }
            }
            if (waitingFor != null) PageNote(stringResource(R.string.preview_waiting_read, waitingFor.jobName, waitingFor.service), tone = Tone.Accent)
            if (progress?.step == Progress.Step.WAITING) Text(
                stringResource(R.string.progress_waiting, (progress.total - progress.done).coerceAtLeast(0)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (progress?.step == Progress.Step.NETWORK_RETRY) Text(
                stringResource(R.string.progress_network_retry, progress.label.orEmpty(), (progress.total - progress.done).coerceAtLeast(0), progress.attempt, progress.attempts),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun progressLabel(p: Progress): String = when (p.step) {
    Progress.Step.MATCHING -> stringResource(R.string.progress_matching, p.done, p.total)
    Progress.Step.FETCH_TARGET -> stringResource(R.string.progress_fetch_target)
    else -> stringResource(R.string.progress_fetch_source)
}

/** One list of the plan in a card: a coloured mark, title and artist per track; the first few, then all on a tap. */
@Composable
private fun TrackList(title: String, tracks: List<Track>, accent: Color, first: Int = 8, blocked: Blocklist.Checker? = null, onBlacklist: ((Track, Boolean) -> Unit)? = null) {
    if (tracks.isEmpty()) return
    var all by remember(tracks) { mutableStateOf(false) }
    PageCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 4.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(accent))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            }
            Spacer(Modifier.height(6.dp))
            (if (all) tracks.take(500) else tracks.take(first)).forEach { t ->
                var menu by remember { mutableStateOf(false) }
                val out = blocked?.blocks(t) == true
                val whole = rememberWholeText(t.id)
                // The menu shows the song it is about whole.
                val ask = { whole.open = true; menu = true }
                Box {
                    Column(
                        Modifier.fillMaxWidth()
                            .then(if (onBlacklist != null) Modifier.combinedClickable(
                                // A tap opens the blacklist menu too, with its name: the long press alone was found by no one (and by no screen reader).
                                onClickLabel = stringResource(R.string.blacklist_menu), onLongClickLabel = stringResource(R.string.blacklist_menu),
                                onClick = ask, onLongClick = ask,
                            ) else Modifier.wholeText(whole))
                            .padding(horizontal = 16.dp, vertical = 5.dp).semantics(mergeDescendants = true) {},
                    ) {
                        CutText(
                            t.title, whole, style = MaterialTheme.typography.bodyMedium,
                            textDecoration = if (out) TextDecoration.LineThrough else null,
                            color = if (out) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                        )
                        val sub = listOf(t.artistLine, t.album).filter { it.isNotBlank() }.joinToString(" · ")
                        if (sub.isNotEmpty()) CutText(sub, whole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (out) Text(stringResource(R.string.blacklist_skipped), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (onBlacklist != null) BlacklistMenu(menu, { menu = false }, t) { artistOnly -> onBlacklist(t, artistOnly) }
                }
            }
            if (!all && tracks.size > first) TextButton(onClick = { all = true }, modifier = Modifier.padding(start = 4.dp).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.preview_more, tracks.size - first))
            }
        }
    }
}

/**
 * 1.18: previews that go on when their page is left, one per sync: the page shows the latest when it
 * opens again, the sync's card says how far it is ("Preview 6/83") and, once done, that it is ready.
 * A finished one is kept for half an hour; a changed sync, Try again or Run now start afresh.
 */
object Previews {
    data class Run(
        val job: SyncJob, val progress: Progress? = null, val waitingFor: ServiceReads.Reader? = null,
        val plan: SyncPlan? = null, val error: String? = null, val at: Long = System.currentTimeMillis(),
    ) {
        val working: Boolean get() = plan == null && error == null
    }

    private const val KEEP_MS = 30 * 60_000L

    /** [runs] without those over for more than [KEEP_MS]: opened again, they would be made anew anyway. */
    internal fun recent(runs: Map<String, Run>, now: Long): Map<String, Run> = runs.filterValues { it.working || now - it.at < KEEP_MS }

    /** [run] previews [job] as it is now: same lists, same matching and removals (a new colour changes nothing). A plan made before the sync last ran is of no use: that run changed the lists. */
    fun of(run: Run?, job: SyncJob): Run? = run?.takeIf {
        val a = it.job
        !(it.plan != null && job.lastRunEpoch > it.at) &&
        a.source == job.source && a.target == job.target && a.policy == job.policy && a.mirrorRemovals == job.mirrorRemovals &&
            a.twoWayRemovals == job.twoWayRemovals && a.ignoredSourceIds == job.ignoredSourceIds && a.keepOrder == job.keepOrder &&
            a.blocklistMode == job.blocklistMode && a.aiFilterMode == job.aiFilterMode
    }
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private val tasks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    val state = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Run>>(emptyMap())

    private fun update(id: String, f: (Run) -> Run) = state.update { m -> m[id]?.let { m + (id to f(it)) } ?: m }

    /** A match settled in the page: kept in the plan, so it is not "to review" again when the page reopens. */
    fun settled(id: String, plan: SyncPlan) = update(id) { if (it.plan != null) it.copy(plan = plan) else it }

    fun clear(id: String) { tasks.remove(id)?.cancel(); state.update { it - id } }

    fun start(app: android.content.Context, job: SyncJob, again: Boolean = false) {
        val now = state.value[job.id]
        val fresh = of(now, job) != null && now != null && (now.working || (now.plan != null && System.currentTimeMillis() - now.at < KEEP_MS))
        if (fresh && !(again && now?.error != null)) return
        clear(job.id)
        // The other syncs' previews made too long ago to be shown go too: each holds two whole playlists.
        state.update { recent(it, System.currentTimeMillis()) + (job.id to Run(job)) }
        tasks[job.id] = scope.launch {
            try {
                val plan = SyncEngine(app).plan(
                    job, { p -> update(job.id) { it.copy(progress = p) } }, createTarget = false, interactive = true,
                    onWait = { w -> update(job.id) { it.copy(waitingFor = w) } },
                )
                update(job.id) { it.copy(plan = plan, at = System.currentTimeMillis()) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                update(job.id) { it.copy(error = e.userMessage(app), at = System.currentTimeMillis()) }
            }
        }
    }
}
