package com.xlollx.songport.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.xlollx.songport.sync.SongPages
import com.xlollx.songport.platform.env
import com.xlollx.songport.R
import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.ai.config
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.trackUrl
import com.xlollx.songport.providers.webSearch
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.SongParts
import com.xlollx.songport.sync.ToFix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** The tag of a row of the To fix list, before its [ToFix.Item.key]: for the flow tests' swipes. */
const val TO_FIX_ROW_TAG = "to-fix-row:"

/**
 * A choice is saved at once, then each sync's playlist is written: that goes on here when the page
 * is left meanwhile (a playlist not reached is added by the sync's next run anyway).
 */
private val toFixWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** The test tag of the To fix list's search. */
const val TO_FIX_FIND_TAG = "to-fix-find"

/** The search and the filters of a long To fix list: the words, why a row waits (with how many), one sync or service. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ToFixFilters(
    words: String, onWords: (String) -> Unit, why: ToFix.Why?, onWhy: (ToFix.Why?) -> Unit, only: String?, onOnly: (String?) -> Unit,
    counts: Map<ToFix.Why, Int>, groups: List<Pair<String, String>>, everything: String,
) {
    androidx.compose.material3.OutlinedTextField(
        value = words, onValueChange = onWords, singleLine = true, label = { Text(stringResource(R.string.to_fix_find)) },
        modifier = Modifier.fillMaxWidth().testTag(TO_FIX_FIND_TAG),
    )
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // One sync or service alone has nothing to choose.
        if (groups.size > 1) {
            var open by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.Box {
                androidx.compose.material3.FilterChip(
                    selected = only != null, onClick = { open = true },
                    label = { Text(groups.firstOrNull { it.first == only }?.second ?: everything, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) },
                )
                androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    (listOf<Pair<String?, String>>(null to everything) + groups).forEach { (id, name) ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onOnly(id) })
                    }
                }
            }
        }
        for (w in ToFix.Why.entries) {
            val n = counts[w] ?: 0
            if (n > 0 || w == why) androidx.compose.material3.FilterChip(selected = w == why, onClick = { onWhy(w.takeIf { it != why }) }, label = { Text("${stringResource(whyName(w))} ($n)") })
        }
    }
}

private fun whyName(w: ToFix.Why): Int = when (w) {
    ToFix.Why.SUGGESTED -> R.string.to_fix_why_suggested
    ToFix.Why.NOTHING -> R.string.to_fix_why_nothing
    ToFix.Why.UNCERTAIN -> R.string.to_fix_why_check
    ToFix.Why.REFUSED -> R.string.to_fix_why_refused
}

/**
 * Saved matches › To fix (2.1, issue #69): every track not found or matched loosely, from all the
 * syncs, in one list ([ToFix]), grouped by sync or by service. Accept, Later and Search by hand are
 * buttons on each row; swiping right and left is a shortcut for the first two. A choice holds for
 * every sync that has the track.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToFixTab(all: List<ToFix.Item>, snackbar: SnackbarHostState, onOpenFiles: (() -> Unit)? = null, onSeeSaved: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val engine = remember { SyncEngine(ctx) }
    val scope = rememberCoroutineScope()
    var byService by rememberSaveable { mutableStateOf(false) }
    var shown by rememberSaveable { mutableIntStateOf(TO_FIX_PAGE) }
    // The search and the filters, on a long list: what is chosen, ticked and counted below is what they leave.
    var words by rememberSaveable { mutableStateOf("") }
    var why by rememberSaveable { mutableStateOf<ToFix.Why?>(null) }
    var only by rememberSaveable { mutableStateOf<String?>(null) }
    val asked = words.isNotBlank() || why != null || only != null
    val items = remember(all, words, why, only, byService) {
        if (!asked) all else ToFix.matching(all, words, why, sync = only.takeIf { !byService }, service = only.takeIf { byService })
    }
    var searching by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    // "Export the songs not found" (#73): composed even when closed, for the file pickers' answers.
    var exporting by rememberSaveable { mutableStateOf(false) }
    NotFoundExport(exporting, { exporting = false }, snackbar, onOpenFiles)
    // Rows ticked to act on together (a long press starts it); those fixed meanwhile drop out.
    var picked by remember { mutableStateOf(setOf<String>()) }
    var removingPicked by remember { mutableStateOf<List<ToFix.Item>?>(null) }
    val selection = items.mapNotNullTo(LinkedHashSet()) { it.key.takeIf { k -> k in picked } }
    val (pickedAccept, pickedLeft) = ToFix.ticked(items, selection)

    fun nameOf(family: String) = serviceName(family, ctx)

    /**
     * [work] for each of [rows], one after another, going on if the page is left; then one line for
     * all of them ([summary] of how many went through), with the syncs not written now.
     */
    fun applyAll(rows: List<ToFix.Item>, ignored: Boolean, summary: (Int) -> String, work: suspend (ToFix.Item) -> ToFix.Outcome) {
        picked = emptySet()
        val result = toFixWrites.async {
            val failed = ArrayList<String>()
            var errors = 0
            for (item in rows) try { failed += work(item).failed } catch (e: CancellationException) { throw e } catch (e: Exception) { errors++ }
            failed.distinct() to errors
        }
        scope.launch {
            val (failed, errors) = try { result.await() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList<String>() to rows.size }
            val parts = listOfNotNull(
                summary(rows.size - errors),
                if (failed.isNotEmpty()) ctx.getString(if (ignored) R.string.to_fix_ignore_partial else R.string.to_fix_partial, failed.joinToString(", ")) else null,
                if (errors > 0) ctx.getString(R.string.error_generic) else null,
            )
            snackbar.showSnackbar(parts.joinToString(" · "), duration = if (parts.size > 1) SnackbarDuration.Long else SnackbarDuration.Short)
        }
    }
    fun acceptPicked() {
        val left = pickedLeft.size
        applyAll(pickedAccept, ignored = false, summary = { n ->
            listOfNotNull(
                ctx.resources.getQuantityString(R.plurals.to_fix_bulk_accepted, n, n),
                if (left > 0) ctx.resources.getQuantityString(R.plurals.to_fix_bulk_no_suggestion, left, left) else null,
            ).joinToString(" · ")
        }) { item -> engine.fixEverywhere(item, item.suggestion!!) }
    }
    fun ignoreAll(rows: List<ToFix.Item>) =
        applyAll(rows, ignored = true, summary = { n -> ctx.resources.getQuantityString(R.plurals.to_fix_bulk_ignored, n, n) }) { engine.ignoreEverywhere(it) }
    fun laterPicked() {
        val rows = items.filter { it.key in selection }
        picked = emptySet()
        rows.forEach { ToFix.later(store, it) }
        scope.launch {
            val undo = snackbar.showSnackbar(
                ctx.resources.getQuantityString(R.plurals.to_fix_bulk_later, rows.size, rows.size),
                actionLabel = ctx.getString(R.string.unplayable_undo), duration = SnackbarDuration.Short,
            )
            if (undo == SnackbarResult.ActionPerformed) rows.forEach { ToFix.undoLater(store, it) }
        }
    }

    // The selection's bar stands in for the page's; what can be done with the ticked rows goes under the page.
    OfferToolSelection(
        if (selection.isEmpty()) null else ToolSelection(
            count = selection.size, onClear = { picked = emptySet() },
            onSelectAll = { picked = items.mapTo(HashSet()) { it.key } }.takeIf { selection.size < items.size },
            bottom = {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
                    FlowRow(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            val rows = items.filter { it.key in selection }
                            // A wrong match leaves the playlists: asked first, as for one row.
                            if (rows.any { it.kind == ToFix.Kind.UNCERTAIN }) removingPicked = rows else ignoreAll(rows)
                        }) { Text(stringResource(R.string.unmatched_ignore)) }
                        TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = { laterPicked() }) { Text(stringResource(R.string.to_fix_later)) }
                        FilledTonalButton(enabled = pickedAccept.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), onClick = { acceptPicked() }) {
                            Text(stringResource(R.string.to_fix_accept_suggestions, pickedAccept.size))
                        }
                    }
                }
            },
        ),
    )
    removingPicked?.let { rows ->
        val targets = rows.filter { it.kind == ToFix.Kind.UNCERTAIN }.flatMap { it.places }
            .mapNotNull { p -> data.jobs.firstOrNull { it.id == p.jobId }?.let { Providers.byId(it.target.provider) } }
        val dstName = targets.map { it.displayName }.distinct().joinToString(", ").ifEmpty { nameOf(rows.first().targetService) }
        val removes = targets.any { it.canRemoveTracks }
        FitDialog(
            onDismissRequest = { removingPicked = null },
            title = { Text(stringResource(R.string.review_discard_title, dstName)) },
            text = { Text(stringResource(if (removes) R.string.review_discard_body else R.string.review_discard_body_kept, dstName)) },
            confirmButton = { MainButton(onClick = { removingPicked = null; ignoreAll(rows) }) { Text(stringResource(R.string.review_discard)) } },
            dismissButton = { QuietButton(onClick = { removingPicked = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (all.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusMark(Icons.Filled.Check, Tone.Ok, size = 88.dp)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.to_fix_empty_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.to_fix_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = onSeeSaved, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.to_fix_see_saved)) }
        }
        return
    }

    fun say(text: String) { scope.launch { snackbar.showSnackbar(text) } }

    /** The write goes on if the page is left; what it did is said here while the page is still open. */
    fun apply(item: ToFix.Item, ignored: Boolean, work: suspend () -> ToFix.Outcome) {
        val result = toFixWrites.async { work() }
        scope.launch {
            val outcome = try { result.await() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(e.message?.ifBlank { null } ?: ctx.getString(R.string.error_generic)); return@launch
            }
            val failed = outcome.failed.distinct().joinToString(", ")
            when {
                failed.isNotEmpty() -> snackbar.showSnackbar(ctx.getString(if (ignored) R.string.to_fix_ignore_partial else R.string.to_fix_partial, failed), duration = SnackbarDuration.Long)
                ignored -> snackbar.showSnackbar(ctx.getString(R.string.saved_matches_marked_absent, nameOf(item.targetService)))
                outcome.syncs.size > 1 -> snackbar.showSnackbar(ctx.resources.getQuantityString(R.plurals.to_fix_done, outcome.syncs.size, outcome.syncs.size))
            }
        }
    }
    fun fix(item: ToFix.Item, chosen: Track) = apply(item, ignored = false) { engine.fixEverywhere(item, chosen) }
    fun ignore(item: ToFix.Item) = apply(item, ignored = true) { engine.ignoreEverywhere(item) }
    fun later(item: ToFix.Item) {
        ToFix.later(store, item)
        scope.launch {
            val undo = snackbar.showSnackbar(ctx.getString(R.string.to_fix_later_done), actionLabel = ctx.getString(R.string.unplayable_undo), duration = SnackbarDuration.Short)
            if (undo == SnackbarResult.ActionPerformed) ToFix.undoLater(store, item)
        }
    }

    // What the list is about, then how it is grouped.
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)) { append(stringResource(R.string.to_fix_once)) }
                    append(" ")
                    append(stringResource(R.string.to_fix_once_body))
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.to_fix_swipe_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val group = stringResource(R.string.to_fix_group)
    val bySync = stringResource(R.string.to_fix_by_sync)
    val byServiceName = stringResource(R.string.to_fix_by_service)
    val groupStyle = MaterialTheme.typography.bodySmall
    val choiceStyle = MaterialTheme.typography.labelLarge
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val groupedBy: @Composable () -> Unit = { Text(group, style = groupStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    val choices: @Composable (Modifier) -> Unit = { m -> TwoChoices(bySync, byServiceName, secondChosen = byService, onChoose = { byService = it; only = null; shown = TO_FIX_PAGE }, modifier = m) }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Beside its words only where both choices then read whole on one line; else under them, on the whole width.
        val beside = remember(maxWidth, group, bySync, byServiceName, groupStyle, choiceStyle, density) {
            val left = maxWidth - with(density) { measurer.measure(group, groupStyle).size.width.toDp() } - 10.dp
            left > 0.dp && measurer.fitChoices(listOf(bySync, byServiceName), left, choiceStyle, density).whole
        }
        if (beside) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { groupedBy(); choices(Modifier.weight(1f)) }
        else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) { groupedBy(); choices(Modifier) }
    }

    if (all.size >= ToFix.SEARCH_FROM || asked) ToFixFilters(
        words, { words = it; shown = TO_FIX_PAGE }, why, { why = it; shown = TO_FIX_PAGE }, only, { only = it; shown = TO_FIX_PAGE },
        counts = remember(all) { all.groupingBy { ToFix.why(it) }.eachCount() },
        groups = remember(all, byService) { if (byService) ToFix.byService(all, ::nameOf).map { it.id to it.name } else all.flatMap { it.places }.distinctBy { it.jobId }.map { it.jobId to it.jobName } },
        everything = stringResource(if (byService) R.string.to_fix_all_services else R.string.tools_wanted_all_syncs),
    )
    if (items.isEmpty()) {
        Text(stringResource(R.string.to_fix_none_match), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { words = ""; why = null; only = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.to_fix_clear)) }
        return
    }

    val notFound = remember(data.jobs, data.reports) { notFoundCount(data) }
    if (notFound > 0) OutlinedButton(onClick = { exporting = true }, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.not_found_export_button, notFound))
    }

    /** Where a track comes from: through a multi sync, the group's source service (its hub is no service); null when not known. */
    fun sourceOf(item: ToFix.Item): MusicProvider? =
        if (item.source != com.xlollx.songport.shared.SharedProvider.ID) providerOf(item.source, ctx = ctx)
        else data.jobs.firstOrNull { it.id == item.places.first().jobId }?.let { NwayUi.sourceOf(data, it) }?.let { providerOf(com.xlollx.songport.data.FileStore.family(it), ctx = ctx) }
    fun jobOf(item: ToFix.Item) = data.jobs.firstOrNull { it.id == item.places.first().jobId }
    fun targetOf(item: ToFix.Item): MusicProvider? = jobOf(item)?.let { Providers.byId(it.target.provider) }
    // The song on the service it comes from, to hear it before choosing (#266).
    fun pageOf(item: ToFix.Item): SongPages.Page? = jobOf(item)?.let { SongPages.ofSource(ctx.env, it, item.track) }
    // Many that may be another version are one line, not a row each (unless rows are being ticked).
    val whys = remember(items) {
        items.associateWith { item ->
            val job = data.jobs.firstOrNull { it.id == item.places.first().jobId }
            item.suggestion?.let { s -> job?.let { MatchExplain.ofReview(data, it, MatchReview(item.track, s, item.score), engine.matchPolicy(it)) } }.orEmpty()
        }
    }
    val gathered = remember(whys) { MatchExplain.gathered(whys.filterKeys { it.kind == ToFix.Kind.UNCERTAIN }) }
    var lookEach by rememberSaveable { mutableStateOf(false) }
    val listed = if (lookEach || selection.isNotEmpty()) items else items.filter { it !in gathered }
    // One song that is several tracks on the other service, as the search recognised it: one choice, over the list as it is with no filter.
    val offers = remember(data.partsOffers, data.reports, data.jobs) { com.xlollx.songport.sync.PartsOffers.all(data) }
    if (!asked && selection.isEmpty()) offers.forEach { (job, o) ->
        androidx.compose.runtime.key(o.key) {
            OfferCard(o, Providers.byId(job.target.provider)?.displayName ?: job.target.provider, onTake = { if (!toFixWrites.async { engine.takeOffer(o.key) }.await()) say(ctx.getString(R.string.parts_offer_gone)) },
                onRefuse = { engine.refuseOffer(o.key) }, onError = { say(it.ifBlank { ctx.getString(R.string.error_generic) }) })
        }
    }
    if (gathered.isNotEmpty()) MaybeTwoCard(gathered.size, open = listed.size == items.size, onOpen = { lookEach = true }) {
        applyAll(gathered.toList(), ignored = false, summary = { n -> ctx.resources.getQuantityString(R.plurals.to_fix_bulk_accepted, n, n) }) { item -> engine.fixEverywhere(item, item.suggestion!!) }
    }
    var telling by remember { mutableStateOf<ToFix.Item?>(null) }
    fun copies(item: ToFix.Item) = item.places.mapNotNull { p -> data.jobs.firstOrNull { it.id == p.jobId } }.flatMap(engine::copiesBetween).distinctBy { it.id }
    fun twoSongs(item: ToFix.Item) { if (copies(item).isNotEmpty()) telling = item else engine.twoSongs(item) }
    telling?.let { i -> TwoSongsAsk(i.track, i.suggestion!!, copies(i), { telling = null }) { telling = null; engine.twoSongs(i) } }
    val groups = if (byService) ToFix.byService(listed, ::nameOf) else ToFix.bySync(listed)
    var left = shown
    for (group in groups) {
        if (left <= 0) break
        val rows = group.items.take(left)
        left -= rows.size
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (byService) FamilyLogo(group.id, nameOf(group.id), 24.dp)
            else data.jobs.firstOrNull { it.id == group.id }?.let { job ->
                Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
                    // A multi sync's: the group's source service, not its hub; none when it is not known.
                    NwayUi.sourceOf(data, job)?.let { from ->
                        ServiceLogo(Providers.byId(from), 24.dp)
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 2.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ServiceLogo(Providers.byId(job.target.provider), 24.dp)
                }
            }
            Text(
                if (byService) stringResource(R.string.to_fix_on_service, group.name) else group.name,
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(pluralStringResource(R.plurals.card_tracks, group.items.size, group.items.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        for (item in rows) {
            androidx.compose.runtime.key(item.key) {
                ToFixRow(
                    item = item, sourceProvider = sourceOf(item), targetName = nameOf(item.targetService), showSyncs = byService,
                    why = whys[item].orEmpty(), page = { pageOf(item) }, openTrack = { t -> targetOf(item)?.trackUrl(ctx, t.id) },
                    onTwoSongs = { twoSongs(item) }.takeIf { item.kind == ToFix.Kind.UNCERTAIN && MatchExplain.maybeTwo(whys[item].orEmpty()) },
                    selected = (item.key in selection).takeIf { selection.isNotEmpty() },
                    onTick = { picked = if (item.key in selection) selection - item.key else selection + item.key },
                    onAccept = { item.suggestion?.let { fix(item, it) } }, onLater = { later(item) }, onSearch = { searching = item.key },
                    onIgnore = { if (item.kind == ToFix.Kind.UNCERTAIN) removing = item.key else ignore(item) },
                )
            }
        }
    }
    if (listed.size > shown) TextButton(onClick = { shown += TO_FIX_PAGE }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.saved_matches_more) + " · " + stringResource(R.string.preview_more, listed.size - shown))
    }

    // Search by hand, over the list, on the service the track is missing on.
    items.firstOrNull { it.key == searching }?.let { item ->
        val job = jobOf(item)
        val dst = job?.let { Providers.byId(it.target.provider) }
        val dstName = dst?.displayName ?: nameOf(item.targetService)
        val ai = remember { AiClient.config(ctx)?.takeIf { it.complete } }
        val language = remember { java.util.Locale.getDefault().getDisplayLanguage(java.util.Locale.ENGLISH) }
        ModalBottomSheet(onDismissRequest = { searching = null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.to_fix_search_on, dstName), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOfNotNull(item.track.title, item.track.artistLine.ifBlank { null }, stringResource(R.string.to_fix_from, item.places.joinToString(" · ") { it.jobName })).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                    remember(item.key) { pageOf(item) }?.let { OpenSongButton(it.url, openSongLabel(it)) }
                }
                if (job == null || dst == null) Text(stringResource(R.string.error_generic), style = MaterialTheme.typography.bodyMedium)
                else MatchSearch(
                    initialQuery = if (item.track.artists.isEmpty()) item.track.title else "${item.track.artistLine} - ${item.track.title}",
                    targetName = dstName, pickLabel = stringResource(R.string.review_use_this),
                    search = { q -> engine.searchOnTarget(job, q, item.track) },
                    onPick = { t -> searching = null; fix(item, t) },
                    onPickSeveral = if (SongParts.offered(job)) { l -> searching = null; apply(item, ignored = false) { engine.fixEverywhere(item, l) } } else null, songMs = item.track.durationMs,
                    onError = { m -> say(m.ifBlank { ctx.getString(R.string.error_generic) }) }, autoSearch = true,
                    webSearchUrl = remember(dst) { dst.webSearch(ctx) }, openTrack = { t -> dst.trackUrl(ctx, t.id) },
                    askAi = ai?.let { cfg -> { cands -> AiClient.suggestMatch(cfg, item.track, cands, dstName, language) } },
                    extraActions = { busy ->
                        if (item.kind == ToFix.Kind.NOT_FOUND) TextButton(enabled = !busy, onClick = { searching = null; ignore(item) }) { Text(stringResource(R.string.to_fix_ignore)) }
                        TextButton(onClick = { searching = null }) { Text(stringResource(R.string.cancel)) }
                    },
                )
                if (job != null && dst != null && item.kind == ToFix.Kind.NOT_FOUND && com.xlollx.songport.sync.MusicBrainz.neededBy(job.target.provider)) AddToMusicBrainz(item.track, dstName)
            }
        }
    }

    // A wrong match with no other wanted: it leaves the playlists, so it is asked first (as in a sync's own review).
    items.firstOrNull { it.key == removing }?.let { item ->
        val targets = item.places.mapNotNull { p -> data.jobs.firstOrNull { it.id == p.jobId }?.let { Providers.byId(it.target.provider) } }
        val dstName = targets.firstOrNull()?.displayName ?: nameOf(item.targetService)
        val removes = targets.any { it.canRemoveTracks }
        FitDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.review_discard_title, dstName)) },
            text = { Text(stringResource(if (removes) R.string.review_discard_body else R.string.review_discard_body_kept, dstName)) },
            confirmButton = { MainButton(onClick = { removing = null; ignore(item) }) { Text(stringResource(R.string.review_discard)) } },
            dismissButton = { QuietButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Rows drawn at a time, as in the Saved tab. */
private const val TO_FIX_PAGE = 60

/**
 * One track: what it is, where it comes from, the song proposed for it (or that none was found),
 * and the three things to do. Swiping the card right accepts (opens the search where nothing is
 * proposed), left sets it aside: the same as the buttons, which are always there.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ToFixRow(
    item: ToFix.Item, sourceProvider: MusicProvider?, targetName: String, showSyncs: Boolean,
    /** Ticked or not while rows are being selected (no swipe, no buttons: a tap ticks it); null when they are not. */
    selected: Boolean?, onTick: () -> Unit,
    onAccept: () -> Unit, onLater: () -> Unit, onSearch: () -> Unit, onIgnore: () -> Unit,
    /** Why the song proposed is to check, under it. */
    why: List<MatchExplain.Note> = emptyList(),
    /** The two may be two songs: says that they are; null where it is not offered. */
    onTwoSongs: (() -> Unit)? = null,
    /** Where the song is opened on its own service, and the one proposed on its: in the row's menu. */
    page: () -> SongPages.Page? = { null }, openTrack: (Track) -> String? = { null },
) {
    val ctx = LocalContext.current
    val suggestion = item.suggestion
    val whole = rememberWholeText(item.key)
    val right by rememberUpdatedState(if (suggestion != null) onAccept else onSearch)
    val left by rememberUpdatedState(onLater)
    // The card always comes back: an accepted or set-aside row leaves the list by itself, and one that
    // opened the search stays under it.
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { to ->
        when (to) {
            SwipeToDismissBoxValue.StartToEnd -> right()
            SwipeToDismissBoxValue.EndToStart -> left()
            SwipeToDismissBoxValue.Settled -> Unit
        }
        false
    })
    SwipeToDismissBox(
        state = swipe, modifier = Modifier.fillMaxWidth().clip(ToolCardShape).testTag(TO_FIX_ROW_TAG + item.key), gesturesEnabled = selected == null,
        // What the swipe does, in an icon and a word under the card: not colour alone.
        backgroundContent = {
            val accepting = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val later = swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Row(
                Modifier.fillMaxSize().background(if (accepting) toneBackground(Tone.Ok) else MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 22.dp).clearAndSetSemantics {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, if (later) Alignment.End else Alignment.Start),
            ) {
                val fg = if (accepting) toneContent(Tone.Ok) else MaterialTheme.colorScheme.onSurface
                if (accepting) {
                    Icon(if (suggestion != null) Icons.Filled.Check else Icons.Filled.Search, null, tint = fg)
                    Text(stringResource(if (suggestion != null) R.string.to_fix_accept else R.string.to_fix_search_by_hand), color = fg, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                } else if (later) {
                    Text(stringResource(R.string.to_fix_later), color = fg, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Icon(Icons.Filled.Schedule, null, tint = fg)
                }
            }
        },
    ) {
        PageCard(selected = selected == true) {
            // A long press starts the selection with this row; while selecting, a tap ticks it. Else a tap shows whole what is cut.
            Column(
                Modifier.combinedClickable(
                    onClick = { if (selected != null) onTick() else if (whole.offered) whole.open = !whole.open }, onLongClick = onTick,
                    onClickLabel = when {
                        selected != null -> stringResource(R.string.files_select)
                        whole.offered -> stringResource(if (whole.open) R.string.hide_details else R.string.show_details)
                        else -> null
                    },
                    onLongClickLabel = stringResource(R.string.files_select),
                ).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 10.dp),
            ) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selected != null) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Checkbox(checked = selected, onCheckedChange = null) }
                    else TrackTile()
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        CutText(item.track.title, whole, style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Not known: no mark rather than an empty one.
                            if (sourceProvider != null) {
                                ServiceLogo(sourceProvider, 14.dp, Modifier.clearAndSetSemantics {})
                                Spacer(Modifier.width(6.dp))
                            }
                            CutText(item.track.artistLine, whole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (selected == null) Box {
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_actions)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            page()?.let { p -> DropdownMenuItem(text = { Text(openSongLabel(p)) }, onClick = { menu = false; openSong(ctx, p.url) }) }
                            suggestion?.let(openTrack)?.let { url -> DropdownMenuItem(text = { Text(stringResource(R.string.search_open_in, targetName)) }, onClick = { menu = false; openSong(ctx, url) }) }
                            DropdownMenuItem(
                                text = { Text(stringResource(if (item.kind == ToFix.Kind.UNCERTAIN) R.string.to_fix_remove_match else R.string.to_fix_ignore)) },
                                onClick = { menu = false; onIgnore() },
                            )
                            if (onTwoSongs != null) DropdownMenuItem(text = { Text(stringResource(R.string.review_two_songs)) }, onClick = { menu = false; onTwoSongs() })
                        }
                    }
                }
                Column(Modifier.padding(end = 8.dp)) {
                    // In several syncs, and which ones where the list is not grouped by them.
                    if (item.places.size > 1 || showSyncs) FlowRow(
                        Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.places.size > 1) Row(
                            Modifier.clip(RoundedCornerShape(50)).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Filled.Layers, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(pluralStringResource(R.plurals.to_fix_in_syncs, item.places.size, item.places.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        if (showSyncs || item.places.size > 1) Text(
                            stringResource(R.string.to_fix_from, item.places.joinToString(" · ") { it.jobName }),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (suggestion != null) {
                        Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.ArrowDownward, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(stringResource(R.string.to_fix_suggested_on, targetName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            TrackTile()
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                CutText(suggestion.title, whole, style = MaterialTheme.typography.titleSmall)
                                CutText(
                                    listOfNotNull(suggestion.artistLine.ifBlank { null }, suggestion.album.ifBlank { null }).joinToString(" · "),
                                    whole, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                reasonsText(why)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary) }
                            }
                            Spacer(Modifier.width(8.dp))
                            StatusPill(stringResource(R.string.review_score, (item.score * 100).toInt()), Tone.Warning)
                        }
                    } else if (item.rejected != null) {
                        // "Refused by X": X had the song and refused it when it was added; its answer under it.
                        Column(Modifier.padding(top = 6.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StatusPill(stringResource(R.string.to_fix_refused_by, targetName), Tone.Warning, Icons.Filled.DoNotDisturbOn)
                            Text(item.rejected.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        // "Not found on X": X was asked and its results were not it; "X returned nothing": not one result at all.
                        Row(Modifier.padding(top = 6.dp, bottom = 6.dp)) {
                            if (item.unavailable) StatusPill(stringResource(R.string.review_unavailable, targetName), Tone.Warning, Icons.Filled.PublicOff)
                            else StatusPill(stringResource(if (item.absent) R.string.to_fix_returned_nothing else R.string.to_fix_not_found_on, targetName), if (item.absent) Tone.Warning else Tone.Neutral, Icons.Filled.SearchOff)
                        }
                    }
                    if (selected == null) FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
                        if (suggestion != null) {
                            TextButton(onClick = onSearch, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.to_fix_search_by_hand)) }
                            TextButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.to_fix_later)) }
                            FilledTonalButton(onClick = onAccept, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.to_fix_accept))
                            }
                        } else {
                            TextButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.to_fix_later)) }
                            FilledTonalButton(onClick = onSearch, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.to_fix_search_by_hand))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A track's mark where there is no cover to show. */
@Composable
private fun TrackTile() {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.MusicNote, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How many tracks wait, beside the tab's name; nothing when none does. */
@Composable
internal fun ToFixCount(n: Int) {
    if (n <= 0) return
    Box(
        Modifier.heightIn(min = 22.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(java.text.NumberFormat.getIntegerInstance().format(n), style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer, maxLines = 1)
    }
}
