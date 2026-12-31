package com.xlollx.songport.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import com.xlollx.songport.shared.NewSyncShared
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.NwayKind
import com.xlollx.songport.shared.NwayHistory
import androidx.compose.ui.graphics.vector.ImageVector
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.EditorReturn
import com.xlollx.songport.sync.Freshness
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.text.format.DateUtils
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xlollx.songport.Notifications
import com.xlollx.songport.sync.ShazamLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.outlined.Delete
import com.xlollx.songport.R
import com.xlollx.songport.data.StoreData
import androidx.compose.material.icons.filled.Favorite
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.ScheduleOffer
import com.xlollx.songport.sync.SupportPrompt
import com.xlollx.songport.data.Store
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.model.Coverage
import com.xlollx.songport.model.FilterMode
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.SyncState
import java.util.UUID
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.xlollx.songport.sync.SyncFilter
import com.xlollx.songport.sync.SyncSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** From this many syncs on, the ideas' small card is no longer shown: the person has found their way. */
private const val IDEAS_STRIP_MAX_SYNCS = 4

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SyncsScreen(
    data: StoreData,
    onEdit: (SyncJob) -> Unit,
    onPreview: (SyncJob) -> Unit,
    onRun: (SyncJob) -> Unit,
    onRunAll: () -> Unit,
    onDelete: (SyncJob) -> Unit,
    onGoToAccounts: () -> Unit,
    onReview: (String) -> Unit = {},
    onOpenTarget: (SyncJob) -> Unit = {},
    onStats: () -> Unit = {},
    onOpenLog: () -> Unit = {},
    onTour: (() -> Unit)? = null,
    onToggleEnabled: (SyncJob) -> Unit = {},
    /** An idea for one service tapped (ServiceIdeas): its page, filled in. */
    onIdea: (Idea) -> Unit = {},
    /** A key begun and left midway (KeyProgressStore), to go on with: the service's id. */
    onContinueKey: (String) -> Unit = {},
    /** The "Did you know?" pill tapped: the widgets, shortcuts and automation page. */
    onTips: () -> Unit = {},
    /**
     * Find and filter, held by the caller: the search field is in the top bar (MainActivity), the chips
     * and the status line here. Kept across rotation there; only in use from FIND_MIN_SYNCS syncs on.
     */
    filterState: androidx.compose.runtime.MutableState<SyncFilter> = rememberSaveable(stateSaver = SyncFilterSaver) { mutableStateOf(SyncFilter()) },
    /** A group of the user's own playlists opened from its card (NwayScreen). */
    onOpenGroup: (String) -> Unit = {},
    /**
     * The syncs ticked to change several at once (#68, ui/SyncSelection): not empty = selecting. Held
     * by the caller, which hides "New sync" meanwhile; kept across a rotation there.
     */
    selectionState: androidx.compose.runtime.MutableState<Set<String>> = rememberSaveable(stateSaver = SyncSelectionSaver) { mutableStateOf(emptySet()) },
    /**
     * Selecting, with or without a sync ticked yet (2.1.1: the "Select syncs" button starts with none).
     * It ends when the user ends it (its X, back, an action that finishes it), never by itself: not
     * when the last tick is taken off, nor when a ticked sync goes. Held by the caller with the ticks.
     */
    selectModeState: androidx.compose.runtime.MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    /** What a change to several syncs has to say (done, or what went wrong): the caller's snackbar. */
    onMessage: (String) -> Unit = {},
    /** The header's "Sync all" (the previews' header): this screen puts its pill there, beside the bell and the cup. */
    headerAction: androidx.compose.runtime.MutableState<(@Composable () -> Unit)?>? = null,
    /** The search field (the caller keeps what is typed): behind a magnifier on the status line, unless [searchInBar]. */
    searchField: (@Composable (Modifier) -> Unit)? = null,
    /** A low window (a phone on its side): the field is in the bar's one row already. */
    searchInBar: Boolean = false,
    /** Set while the list is at its top (the caller's "New sync" is extended there). */
    atTop: androidx.compose.runtime.MutableState<Boolean>? = null,
    /** The caller's snackbar, for the notice of a damaged state drawn above the empty list. */
    snackbar: androidx.compose.material3.SnackbarHostState? = null,
) {
    val ctx = LocalContext.current
    // One playlist on several services (a multi sync): each group is one card, drawn like any other on
    // the sync of its source, and its other syncs are not cards. With no such group (and always
    // before 1.18) the list is the store's, as ever.
    val nwayGroups = remember(data.groups) { NwayUi.groups(data) }
    val nwayHidden = remember(data.jobs, nwayGroups, data.collections) { NwayUi.hiddenJobIds(data) }
    // The groups by the sync that stands for each, and the syncs behind a card (the filters, the counts and the search go by them all).
    val anchors = remember(data.jobs, nwayGroups) { com.xlollx.songport.shared.Nway.anchors(data) }
    val standsFor = remember(data.jobs, nwayGroups) { NwayUi.standsFor(data) }
    // What a card's buttons and menu do reaches every service of a multi sync: run, on or off, delete.
    @Suppress("NAME_SHADOWING")
    val onRun: (SyncJob) -> Unit = { j -> anchors[j.id]?.let { NwayUi.run(ctx, it) } ?: onRun(j) }
    @Suppress("NAME_SHADOWING")
    val onToggleEnabled: (SyncJob) -> Unit = { j ->
        if (anchors.containsKey(j.id)) {
            val on = !j.enabled
            val outcome = ManyChange.apply(ctx) { com.xlollx.songport.sync.BulkEdit.enabled(it, setOf(j.id), on) }
            onMessage(ManyChange.problem(ctx, outcome) ?: ctx.getString(if (on) R.string.sync_enabled_snack else R.string.sync_disabled_snack))
        } else onToggleEnabled(j)
    }
    @Suppress("NAME_SHADOWING")
    val onDelete: (SyncJob) -> Unit = { j ->
        if (anchors.containsKey(j.id)) ManyChange.problem(ctx, ManyChange.delete(ctx, setOf(j.id)))?.let(onMessage) else onDelete(j)
    }
    // A collection of shared playlists is one card too (CollectionScreen).
    val collections = remember(data.collections) { data.collections.filter { !it.leaving } }
    val stored = data
    @Suppress("NAME_SHADOWING")
    val data = if (nwayHidden.isEmpty()) data else remember(data, nwayHidden) { data.copy(jobs = data.jobs.filter { it.id !in nwayHidden }) }
    // The same count as the search's ("Search N syncs"): NwayUi.listedSyncs.
    val listedCount = remember(stored) { NwayUi.listedSyncs(stored).size }
    val running by SyncState.running.collectAsState()
    // Pause asked for, pause reached (the engine waiting), stop asked for: what each running card shows.
    val pausedSet by SyncState.paused.collectAsState()
    val parkedSet by SyncState.parked.collectAsState()
    val stoppingSet by SyncState.stopping.collectAsState()
    var filter by filterState
    // A key begun and left midway: said here, with the way back to its step.
    val keys by remember { KeyProgressStore.of(ctx).state }.collectAsState()
    val begun = KeySteps.toContinue(keys.values) { !data.settings.clientIds[it].isNullOrBlank() }
    if (data.syncs.isEmpty() && nwayGroups.isEmpty() && collections.isEmpty()) {
        // The saved syncs could not be read and the app began empty, or nothing can be saved: said here too, wherever the app opens.
        val store = remember { Store.get(ctx) }
        val damaged by store.notice.collectAsState()
        val unsaved by store.unsaved.collectAsState()
        // No sync left to select (the last ones deleted): selecting is over, and "New sync" is back.
        LaunchedEffect(Unit) { selectModeState.value = false; selectionState.value = emptySet() }
        Column(Modifier.fillMaxSize()) {
            if ((damaged != null || unsaved != null) && snackbar != null) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StateNotices(store, snackbar)
            }
            Box(Modifier.weight(1f)) { EmptySyncs(ctx, onIdea, onTour, onGoToAccounts, begun, onContinueKey) }
        }
        return
    }
    val lastRun = data.syncs.maxOfOrNull { it.lastRunEpoch } ?: 0L
    // One column on a phone, as ever; two or three side by side in a wider window, and always two on
    // a phone on its side. A grid either way, so the order, the dragging and the scrolling are the same code.
    // The minimal view: tiles in as many columns as fit (two on a phone). The cards are as big as
    // Settings says, but no bigger than the window allows (a phone on its side: two cards fit).
    val window = LocalWindowLayout.current
    val minimal = data.settings.minimalSyncs
    val cardSize = CardSize.shown(data.settings.cardSize, window)
    // How many columns the grid has now: set where its width is known, read by the drag below.
    val gridColumns = remember { androidx.compose.runtime.mutableIntStateOf(window.syncColumns) }
    val wholeRow: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val listState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // Moving a card (its menu's Move up/down): the list keeps its scroll position, so only the two
    // cards trade places. Left alone, the list would follow the card at its top by key, and a card
    // moved above it would make the whole list jump.
    val moveAnchor = remember { arrayOfNulls<Pair<Int, Int>>(1) }
    // The order as shown: starred syncs first (unless turned off in Settings › Appearance). Positions
    // (a drag, "Move to") are places in this order.
    val onTop = data.settings.favoritesOnTop
    val order = remember(data.syncs, onTop) { com.xlollx.songport.sync.Labels.favoritesFirst(data.syncs, onTop).map { it.id } }
    val lastOrder = remember { arrayOf(order) }
    SideEffect {
        if (order != lastOrder[0]) {
            moveAnchor[0]?.let { (i, o) -> listState.requestScrollToItem(i, o) }
            moveAnchor[0] = null
            lastOrder[0] = order
        }
    }
    val onMove: (SyncJob, Int, Boolean) -> Unit = { job, to, follow ->
        val from = order.indexOf(job.id)
        val here = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == job.id }?.index
        // A card moved to a position by number, to the top of the list, or up from the top of the
        // screen is followed there; otherwise the screen stays where it is.
        val followIt = here != null && from >= 0 && (follow || (from > to && (to == 0 || here == listState.firstVisibleItemIndex)))
        moveAnchor[0] = if (followIt) (here!! + (to - from)).coerceAtLeast(0) to 0
        else listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        if (nwayHidden.isEmpty()) Store.get(ctx).moveJob(job.id, com.xlollx.songport.sync.Labels.storeIndex(data.jobs, job.id, to, onTop))
        else Store.get(ctx).let { st -> st.moveJob(job.id, NwayUi.storeIndex(st.data, job.id, to)) }
    }
    // Hold a card and drag it: the order while dragging lives here, and goes to the store when the
    // card is let go (kept until the store's list shows it, so the cards never jump back meanwhile).
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    // The stretch the card held down stays in (starred or not, Labels.dragStretch): the cards of the other
    // kind do not make way for it. Let them, and a starred tile dragged to the row below showed there, then
    // jumped back to the last starred place on release, the tiles it had passed with it (10/11 report).
    var dragStretch by remember { mutableStateOf<Boolean?>(null) }
    // Whether the card held down has changed places yet, and whether the finger holding it has moved
    // (past the touch slop, on screen): a tile let go with neither opens its menu. Swaps alone were
    // not enough: a tile dragged where it cannot go (an unstarred one over the starred) never swaps,
    // and its menu opened on release, where the finger had left the tile (11/11 report).
    val swapped = remember { booleanArrayOf(false) }
    val fingerMoved = remember { booleanArrayOf(false) }
    // The tile held down in the gesture under way: its release is the end of a hold, not a tap.
    val heldTile = remember { arrayOfNulls<String>(1) }
    // The tile whose menu is open (held down), and the one opened as a whole card (tapped).
    var tileMenu by remember { mutableStateOf<String?>(null) }
    var tileOpen by rememberSaveable { mutableStateOf<String?>(null) }
    val imeUp = androidx.compose.runtime.rememberUpdatedState(androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0)
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboardCtl = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Where across the screen the tile tapped was (0 left … 1 right): its sheet grows from there (1.18).
    var tileFromX by remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    var tileLive by rememberSaveable { mutableStateOf<String?>(null) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // The store's order as it is now: the drag callbacks below can outlive the composition they were
    // made in, and an order captured then is stale once a card has moved since (a drop back to that
    // old order was taken for "no change" and the card snapped back).
    val orderNow = { Store.get(ctx).data.let { d -> com.xlollx.songport.sync.Labels.favoritesFirst(d.syncs, d.settings.favoritesOnTop).map { it.id } } }
    val reorder = rememberReorderableLazyGridState(listState) { from, to ->
        val o = (dragOrder ?: orderNow()).toMutableList()
        val a = o.indexOf(from.key as? String); val b = o.indexOf(to.key as? String)
        if (com.xlollx.songport.BuildConfig.DEBUG) android.util.Log.d("Reorder", "move ${from.key}@${from.index} -> ${to.key}@${to.index} ($a -> $b)")
        if (a >= 0 && b >= 0) {
            // A lazy list keeps its first visible item in view by key: when that item is one of the two
            // swapping (the card half under the pill at the end of the list), the list would follow it,
            // the card under the finger would jump and the drop could land back where it started.
            // Held by position instead, the list stays still and only the cards change places.
            val first = listState.firstVisibleItemIndex
            val firstRow = first until first + gridColumns.intValue
            if (from.index in firstRow || to.index in firstRow) listState.requestScrollToItem(first, listState.firstVisibleItemScrollOffset)
            o.add(b, o.removeAt(a)); dragOrder = o
            swapped[0] = true
        }
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick)
    }
    // Any change of order while nothing is dragged (a move from the menu, the store's own list after a
    // drop) ends the drag's own order: the list is the store's again.
    LaunchedEffect(order) { if (!reorder.isAnyItemDragging) dragOrder = null }
    // A sync tapped in a widget (JobFocus): scrolled to and lit up for a moment.
    val focusAsked by JobFocus.request.collectAsState()
    var flashing by remember { mutableStateOf<String?>(null) }
    // "Up to date" is checked, not assumed: each sync's source against its last run, when the list
    // shows and again after a run (FreshnessChecks).
    val toCheck = FreshnessChecks.worthChecking(data.syncs)
    LifecycleResumeEffect(toCheck.map { Triple(it.id, it.lastRunEpoch, it.sourceVersion) }) {
        FreshnessChecks.keepOnly(data.syncs.mapTo(HashSet()) { it.id })
        val check = scope.launch { FreshnessChecks.refresh(ctx.env, toCheck) }
        onPauseOrDispose { check.cancel() }
    }
    // After a sync's first good run by hand: "Keep it up to date on its own?" (ScheduleOffer). One card of this kind at a
    // time, so the contribution cards wait until it is answered: the first of them is armed in the store and comes right after.
    val offer = ScheduleOffer.open(data)
    // Songs that disappear: offered once a sync went well, until answered.
    var checkAnswered by remember { mutableStateOf(false) }
    val checkOffer = remember(data.settings.unplayableCheck, data.reports.size, checkAnswered) { !checkAnswered && com.xlollx.songport.sync.PlaylistCheck.offered(ctx.env) }
    val support = if (offer != null) null else SupportPrompt.pending(Store.get(ctx))
    // One open in ten: a small card that goes away by itself at the next open.
    val nudge = offer == null && support == null && data.settings.appOpens > 0 && SupportPrompt.nudge(Store.get(ctx))
    // Also with fewer syncs while the crowded-schedule card's "Show them" is on: its bar turns it off.
    // The search works from one sync on; the chips from FIND_MIN_SYNCS (or while "Show them" is on).
    val finder = data.syncs.isNotEmpty() || filter.ids.isNotEmpty()
    val chipsShown = data.syncs.size >= FIND_MIN_SYNCS || filter.ids.isNotEmpty()
    // A colour or a service no sync uses any more has no chip to turn it off: it is dropped.
    val effective = if (finder) filter.pruned(data.syncs, standsFor) else SyncFilter()
    val runningIds = running.keys
    val shown = remember(data.syncs, data.reports, runningIds, effective, onTop, standsFor) {
        // Starred syncs first, then the others, each in the list's own order.
        com.xlollx.songport.sync.Labels.favoritesFirst(effective.select(data.syncs, stored.reports, runningIds, data.settings.labels, standsFor) { id -> Providers.byId(id)?.let { it.label(ctx) + " " + it.displayName } ?: id }, onTop)
    }
    // Several syncs at once (#68): ticked by a long press or Select in a card's menu, then by a tap.
    var selected by selectionState
    var selectMode by selectModeState
    val selecting = selectMode || selected.isNotEmpty()
    // The last sync ticked: a hold on another ticks all those between the two, in the order shown.
    var lastTicked by rememberSaveable { mutableStateOf<String?>(null) }
    val endSelection = { selected = emptySet(); selectMode = false; lastTicked = null }
    // A sync deleted or handed over meanwhile is no longer ticked; selecting goes on (until 2.1.0 the last
    // ticked sync gone, or unticked, ended it, as if by itself).
    LaunchedEffect(data.syncs, data.handedOver) { SyncSelection.pruned(selected, stored).let { if (it != selected) selected = it } }
    // Ticked from a menu or a hold: selecting from then on, whatever happens to that tick.
    LaunchedEffect(selected.isNotEmpty()) { if (selected.isNotEmpty()) selectMode = true }
    androidx.activity.compose.BackHandler(enabled = selecting) { endSelection() }
    val tickable = remember(shown, data.handedOver, stored) { SyncSelection.tickable(stored, shown) }
    val notHere = stringResource(R.string.bulk_not_here)
    val select: (SyncJob) -> Unit = { j ->
        if (com.xlollx.songport.sync.BulkEdit.selectable(stored, j)) { selectMode = true; lastTicked = j.id; if (j.id !in selected) selected = selected + j.id } else onMessage(notHere)
    }
    // The sheet of the selection's action in hand ("schedule", "removals", "ratings", "options", "onoff", "color", "delete").
    var bulkSheet by rememberSaveable { mutableStateOf<String?>(null) }
    // Pull to refresh = sync all. The indicator stays only while the gesture and the start are under
    // way: the cards show the progress. While syncs run, the pull is off (the pill says how many).
    val pullHaptic = rememberConfirmHaptic()
    var starting by remember { mutableStateOf(false) }
    LaunchedEffect(starting) {
        if (!starting) return@LaunchedEffect
        delay(400)
        withTimeoutOrNull(1500) { SyncState.running.first { it.isNotEmpty() } }
        starting = false
    }
    val pullOff = (running.isNotEmpty() && !starting) || selecting
    // Cards or tiles: its button is at the end of the row of the pill.
    val viewToggle = data.syncs.size >= 2 || minimal
    // The row under the header: the pill (two syncs or more), the filter chips, the cards-or-tiles button.
    // The pill lives in the header now: the only row under the status line is the selection's while selecting.
    val runAllRow = selecting
    val filterLine = finder && effective.isActive
    // The pill's place in the list: right after the status line (the first item, still keyed "hero").
    val runAllIndex = 1
    // Index of the first card: the status line, the pill's row, the filter's line, then the support card and the
    // crowded-schedule card when there are any. With the filter cleared, its line is not there.
    // The collections' cards come before the syncs', with the whole list only (a search is among the syncs).
    val collectionCards = if (effective.isActive) emptyList() else collections
    val firstCardUnfiltered = (if (runAllRow) 2 else 1) + (if (offer != null || support != null || nudge) 1 else 0) + collectionCards.size
    var pillHeight by remember { mutableIntStateOf(0) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    // Pinned once the list has scrolled past its place: the cards are then passing beneath it.
    val pillPinned by remember(runAllIndex) {
        derivedStateOf { listState.firstVisibleItemIndex > runAllIndex || (listState.firstVisibleItemIndex == runAllIndex && listState.firstVisibleItemScrollOffset > 0) }
    }
    val pullGuard = remember { PullGuard() }
    SideEffect { pullGuard.blocked = pullOff }
    androidx.compose.runtime.CompositionLocalProvider(LocalSyncSelect provides select) {
    PullToRefreshBox(
        isRefreshing = starting,
        onRefresh = { if (!pullOff) { pullHaptic(); starting = true; onRunAll() } },
        modifier = Modifier.fillMaxSize(),
    ) {
        LaunchedEffect(focusAsked, shown) {
            val id = focusAsked ?: return@LaunchedEffect
            if (data.syncs.none { it.id == id }) { JobFocus.request.value = null; return@LaunchedEffect }
            // Hidden by the search or a filter: the whole list again, then the card.
            if (shown.none { it.id == id }) { filter = SyncFilter(); return@LaunchedEffect }
            kotlinx.coroutines.delay(150)
            // The syncs are the list's last items: the ones before them (summary, notes) come first.
            val index = listState.layoutInfo.totalItemsCount - shown.size + shown.indexOfFirst { it.id == id }
            runCatching { listState.animateScrollToItem(index.coerceAtLeast(0)) }
            JobFocus.request.value = null
            flashing = id
        }
        val crowdPrefs = remember { ctx.getSharedPreferences("hints", android.content.Context.MODE_PRIVATE) }
        var crowdSeen by remember { mutableStateOf(crowdPrefs.getString("seen", null)) }
        val crowd = remember(data.syncs, crowdSeen) { com.xlollx.songport.sync.Timing.crowded(data.syncs, sensitive = ::spreads)?.takeIf { !crowdDismissed(it, crowdSeen) } }
        var spreading by remember { mutableStateOf<com.xlollx.songport.sync.Timing.Crowd?>(null) }
        spreading?.let { c -> SpreadDialog(data.syncs, c) { spreading = null } }
        // "Sync all" in the header, beside the bell and the cup (two syncs or more). While syncs run it says how many,
        // and a tap brings the first running card into view; every one paused, a tap resumes them.
        val headerTally = SyncState.tally(running.keys, pausedSet, parkedSet, stoppingSet)
        val onPill: () -> Unit = {
            val firstCardNoFilter = firstCardUnfiltered + (if (crowd != null) 1 else 0)
            val firstCard = firstCardNoFilter + (if (filterLine) 1 else 0)
            val firstShown = shown.indexOfFirst { running.containsKey(it.id) }
            val firstAll = data.syncs.indexOfFirst { running.containsKey(it.id) }
            when {
                headerTally.allPaused -> com.xlollx.songport.shared.NwayPause.resumeAll()
                firstShown >= 0 -> scope.launch { listState.animateScrollToItem(firstCard + firstShown) }
                // Running, but hidden by the filter: show every card again, then go to it.
                firstAll >= 0 -> {
                    filter = SyncFilter()
                    scope.launch {
                        withTimeoutOrNull(1000) { snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > firstCardNoFilter + firstAll } }
                        listState.animateScrollToItem(firstCardNoFilter + firstAll)
                    }
                }
                else -> onRunAll()
            }
        }
        val pill: (@Composable () -> Unit)? = if (data.syncs.size >= 2 && !selecting) ({ HeaderSyncAll(headerTally, onPill) }) else null
        SideEffect { headerAction?.value = pill }
        val listAtTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 24 } }
        SideEffect { atTop?.value = listAtTop }
        DisposableEffect(headerAction) { onDispose { headerAction?.value = null } }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Measured here, the rail, the cutout and the system's bars already left out.
        val columns = if (minimal) WindowLayout.tileColumns(maxWidth.value.toInt())
            else if (window.rail) WindowLayout.cardColumns(maxWidth.value.toInt(), window.short) else 1
        SideEffect { gridColumns.intValue = columns }
        // A small card as wide as a phone on its side takes two lines: its figures go beside its name.
        val wideCards = (maxWidth - 32.dp - 12.dp * (columns - 1)) / columns >= 560.dp
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(pullGuard),
            // The last card clears the bar and the floating button, and the keyboard while a search is typed.
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 0.dp,
                // The floating "New sync" (56dp, 16dp over the bar) and a gap: the last card's ⋮ and state stay clear of it.
                bottom = maxOf(104.dp + LocalBottomBarInset.current, WindowInsets.ime.asPaddingValues().calculateBottomPadding() + 16.dp),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The status line, where the tagline's card was; the list's first item still, under the same
            // key, so every position after it (the pill's row, the first card) is what it was.
            item(key = "hero", span = wholeRow) {
                val n = data.syncs.size
                // "Your numbers" once a sync has completed: before that there is nothing to count.
                val anyRun = data.reports.any { it.ok && !it.partial }
                // A few syncs and one service: the ideas for it, small, under the header (in the same
                // item, so the list's positions stay as they are), until closed.
                val single = remember(n) { ServiceIdeas.connected(ctx).singleOrNull() }
                var stripHidden by remember { mutableStateOf(ServiceIdeas.stripDismissed(ctx)) }
                // How the syncs stand, by the tally of the running ones and the chips' own counts. A source
                // seen changed since its sync's last run (the cards' "Changes to sync") is not "all up to date".
                val tally = SyncState.tally(running.keys, pausedSet, parkedSet, stoppingSet)
                val changed = data.syncs.any { it.enabled && FreshnessChecks.stateOf(it) == Freshness.State.CHANGED }
                val summary = remember(data.syncs, data.reports, runningIds, tally, changed, standsFor) { SyncSummary.of(data.syncs, data.reports, tally, runningIds, changed, standsFor) }
                // On already (alone): a second tap takes it off again.
                val summaryShown = summary.filter.isNotEmpty() && filter == SyncFilter(statuses = summary.filter)
                // When the next sync runs by itself, for the subtitle ("4 syncs · next run 19:00").
                val nextAt = remember(data.syncs, data.dailyResume, runningIds) {
                    val now = System.currentTimeMillis()
                    data.syncs.filter { it.enabled && it.id !in runningIds }.mapNotNull { DailyResume.nextRun(data, it, now) }.filter { it > now }.minOrNull()
                }
                val counts = remember(data.syncs, data.reports, runningIds, standsFor) { SyncFilter.counts(data.syncs, data.reports, runningIds, standsFor) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnsavedNotice(Store.get(ctx))
                    // Groups alone, no sync of its own to count. The line, then the magnifier and the list's menu
                    // (what the cards show, select syncs, cards or tiles), as the previews' subtitle row.
                    if (n > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                        SyncStatusStrip(
                            summary, n, lastRun, shown = summaryShown,
                            onShow = { filter = if (summaryShown) SyncFilter() else SyncFilter(statuses = summary.filter) },
                            onStats = if (anyRun) onStats else null,
                            offline = !rememberOnline(),
                            next = nextAt?.let { nextRunShort(ctx, it) },
                            modifier = Modifier.weight(1f),
                        )
                        if (searchField != null && !searchInBar) IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.size(48.dp).testTag(SYNC_SEARCH_OPEN_TAG)) {
                            Icon(Icons.Filled.Search, stringResource(R.string.syncs_find_hint), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SyncsListMenu(
                            canSelect = tickable.size >= 2, viewToggle = viewToggle, minimal = minimal,
                            onSelect = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); selectMode = true },
                            onToggleView = { Store.get(ctx).updateSettings { it.copy(minimalSyncs = !minimal) } },
                        )
                    }
                    if (searchField != null && !searchInBar && (searchOpen || filter.query.isNotEmpty())) searchField(Modifier)
                    // The chips right under the subtitle: All, then each status with its count, the services, the labels and the tags.
                    if (chipsShown) Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag(SYNC_CHIPS_ROW_TAG),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.FilterChip(
                            selected = !effective.isActive, onClick = { filter = SyncFilter() }, shape = CircleShape, colors = themedChipColors(),
                            label = { Text(stringResource(R.string.filter_all) + " · " + n, maxLines = 1) },
                            leadingIcon = if (!effective.isActive) ({ Icon(Icons.Filled.Check, null, Modifier.size(androidx.compose.material3.FilterChipDefaults.IconSize)) }) else null,
                        )
                        SyncFinderChips(data.syncs, effective, counts, data.settings.labels, standsFor) { filter = it }
                    }
                    // Android held a scheduled sync back: said here, when the app is opened (sync/LateWatch).
                    val late = rememberLate()
                    var lateHidden by remember(late) { mutableStateOf(false) }
                    if (late != null && !lateHidden) LateRunsCard(late, data) { lateHidden = true }
                    PausedForUndo(data)
                    if (single != null && n < IDEAS_STRIP_MAX_SYNCS && !stripHidden) {
                        ServiceIdeasStrip(single, onDismiss = { ServiceIdeas.dismissStrip(ctx); stripHidden = true }, onIdea = onIdea)
                    }
                    begun?.let { b ->
                        KeyProgressCard(b, onContinue = { onContinueKey(b.service) }, onDismiss = { KeyProgressStore.of(ctx).hide(b.service) })
                    }
                    // After the first completed sync: what Trackhop does outside the app. In the same item too.
                    if (Tips.pillShown(data)) {
                        TipsPill(onOpen = onTips, onDismiss = { Store.get(ctx).updateSettings { it.copy(tipsPillDismissed = true) } })
                    }
                }
            }
            // The rows under the header: "Sync all", a pill that stays at the top while the list scrolls
            // (while syncs run it says how many, and a tap brings the first running card into view), with
            // select and cards or tiles at the row's end; the filter chips on a row of their own under it.
            // Pinned, only the pill is left.
            if (runAllRow) stickyHeader(key = "runall") {
                // While selecting, the selection's header takes the row's place (same item, so every position after it stays).
                if (selecting) SelectionHeader(
                    selected.size, SyncSelection.allShown(selected, tickable), onClose = endSelection,
                    onToggleShown = { selected = SyncSelection.toggleShown(selected, tickable) },
                    modifier = Modifier.onSizeChanged { pillHeight = it.height },
                ) else Unit
            }
            // With a filter on: how many cards are shown, and a way to clear it all. Under the row, with the list.
            if (filterLine) item(key = "filterline", span = wholeRow) { SyncFinderSummary(listedCount, shown.size) { filter = SyncFilter() } }
            // Una volta sola, dopo la prima sync grande: il momento in cui si vede quanto tempo ha fatto risparmiare.
            if (offer != null) item(key = "schedule-offer", span = wholeRow) { ScheduleOfferCard(offer, onMessage) }
            else if (checkOffer) item(key = "gone-offer", span = wholeRow) { PlaylistCheckOffer(onAnswered = { checkAnswered = true }, onMessage) }
            else if (support != null) item(key = "support", span = wholeRow) { SupportCard(support) }
            else if (nudge) item(key = "nudge", span = wholeRow) { CoffeeCard() }
            // Many syncs reaching one service at once (issue #56): said once, until the group changes.
            crowd?.let { c ->
                item(key = "crowd", span = wholeRow) {
                    CrowdCard(
                        c,
                        onDismiss = { crowdPrefs.edit().putString("seen", crowdKey(c)).apply(); crowdSeen = crowdKey(c) },
                        onShow = { filter = SyncFilter(ids = c.jobIds.toSet()) },
                        // Nothing to move (syncs every few hours only): no button that opens an empty list.
                        onSpread = if (com.xlollx.songport.sync.Timing.spread(data.syncs, c, sensitive = ::spreads).isEmpty()) null else ({ spreading = c }),
                    )
                }
            }
            items(collectionCards, key = { "collection:" + it.id }, span = { GridItemSpan(maxLineSpan) }) { c ->
                CollectionCard(c, stored, running.keys) { SharedUi.request.value = SharedUi.Request.Collection(c.id) }
            }
            if (shown.isEmpty() && data.syncs.isNotEmpty()) item(key = "nomatch", span = wholeRow) { SyncFinderEmpty { filter = SyncFilter() } }
            // Dragging works on the whole list only: with a filter, the cards between are hidden.
            // Nor while selecting: a tap ticks a card, and a hold is not a drag.
            val canDrag = !effective.isActive && shown.size >= 2 && !selecting
            val listed = dragOrder?.let { o -> shown.sortedBy { o.indexOf(it.id) } } ?: shown
            items(listed, key = { it.id }) { job -> ReorderableItem(reorder, key = job.id, enabled = canDrag && (dragStretch ?: job.favorite) == job.favorite) { isDragging ->
                val flash = remember(job.id) { androidx.compose.animation.core.Animatable(0f) }
                // Where this tile is laid out, to tell where a finger on it is on screen.
                val tileCoords = remember(job.id) { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
                LaunchedEffect(flashing) {
                    if (flashing == job.id) {
                        repeat(2) {
                            flash.animateTo(1f, androidx.compose.animation.core.tween(220))
                            flash.animateTo(0f, androidx.compose.animation.core.tween(520))
                        }
                        flashing = null
                    }
                }
                // A multi sync's card: its group, its services and how they stand, drawn by the same tile and card.
                val gc = anchors[job.id]?.let { g -> rememberGroupCard(g, stored, running) }
                // A run just over (1.18): the card pops once and its edge lights up once.
                val runningNow = if (gc != null) gc.run != null else running.containsKey(job.id)
                val rich = richMotion()
                val pop = remember(job.id) { androidx.compose.animation.core.Animatable(1f) }
                var wasRunning by remember(job.id) { mutableStateOf(runningNow) }
                LaunchedEffect(runningNow) {
                    if (rich && wasRunning && !runningNow) {
                        launch { flash.animateTo(1f, androidx.compose.animation.core.tween(220)); flash.animateTo(0f, androidx.compose.animation.core.tween(800)) }
                        pop.animateTo(1.04f, androidx.compose.animation.core.tween(140))
                        pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.35f, stiffness = 300f))
                    }
                    wasRunning = runningNow
                }
                val lift by androidx.compose.animation.core.animateDpAsState(if (isDragging) 10.dp else 0.dp, label = "lift")
                // Classic, one column: the cards are the rows of one grouped list (the gaps filled, a hairline between).
                val grouped = columns == 1 && LocalThemeStyle.cardDeco == CardDeco.TILE && !isDragging
                val at = if (grouped) listed.indexOf(job) else -1
                Box(Modifier.then(if (grouped) Modifier.groupedListRow(first = at == 0, last = at == listed.lastIndex, gap = 12.dp) else Modifier).then(
                    if (flash.value > 0f) Modifier.border(3.dp, MaterialTheme.colorScheme.primary.copy(alpha = flash.value), MaterialTheme.shapes.large) else Modifier,
                ).graphicsLayer {
                    shadowElevation = lift.toPx(); shape = RoundedCornerShape(24.dp); clip = false
                    val k = (1f + 0.03f * (lift.value / 10f)) * pop.value; scaleX = k; scaleY = k
                }.onGloballyPositioned { tileCoords[0] = it }.pointerInput(job.id, canDrag) {
                    // A card held while partly above the list's top (the one half under the pill at the
                    // end of the list) is brought into view while the finger is still, before the hold
                    // becomes a drag. Left to the drag library, the list is scrolled under the card as
                    // the drag starts and the card stays where the finger is, over the card above: the
                    // first move swapped the two, and the card dragged down came back where it was.
                    if (!canDrag) return@pointerInput
                    // Where the finger is on screen: the tile follows it while dragged, so its own
                    // coordinates hardly change.
                    fun onScreen(p: Offset) = tileCoords[0]?.takeIf { it.isAttached }?.localToRoot(p) ?: p
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val from = onScreen(down.position)
                        fingerMoved[0] = false
                        var released = false
                        // Watched in the Initial pass: known before the drag's own release handler runs.
                        val still = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis * 3 / 4) {
                            while (true) {
                                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                                if (c == null || !c.pressed) { released = true; break }
                                if ((onScreen(c.position) - from).getDistance() > viewConfiguration.touchSlop) { fingerMoved[0] = true; break }
                            }
                        } == null
                        if (still) listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == job.id }?.offset?.y?.takeIf { it < 0 }?.let { listState.dispatchRawDelta(it.toFloat()) }
                        // Followed to the release, measured from where it went down.
                        while (!released) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (!fingerMoved[0] && (onScreen(c.position) - from).getDistance() > viewConfiguration.touchSlop) fingerMoved[0] = true
                        }
                    }
                }.longPressDraggableHandle(
                    enabled = canDrag,
                    onDragStarted = {
                        swapped[0] = false
                        heldTile[0] = job.id
                        dragStretch = Store.get(ctx).data.let { d -> com.xlollx.songport.sync.Labels.dragStretch(d.jobs, job.id, d.settings.favoritesOnTop) }
                        if (com.xlollx.songport.BuildConfig.DEBUG) android.util.Log.d("Reorder", "start ${job.id} at $it")
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    },
                    onDragStopped = {
                        // A tile held and let go without moving it: its menu, as a long press elsewhere.
                        // Moved (a drag), never: the menu would show on release, where the finger left it.
                        if (minimal && !swapped[0] && !fingerMoved[0]) tileMenu = job.id
                        // A card held and let go without moving it starts a selection with it (#68).
                        else if (!minimal && !swapped[0] && !fingerMoved[0]) select(job)
                        dragStretch = null
                        // Cleared once this release has been handled everywhere (the tile's own tap included).
                        scope.launch { heldTile[0] = null }
                        val dropped = dragOrder
                        val to = dropped?.indexOf(job.id) ?: -1
                        if (com.xlollx.songport.BuildConfig.DEBUG) android.util.Log.d("Reorder", "stop ${job.id}: to=$to dropped=$dropped now=${orderNow()}")
                        if (to >= 0 && dropped != orderNow()) {
                            Store.get(ctx).data.let { d ->
                                // The drag's order holds the groups' hidden syncs too: the place handed on is among the syncs shown.
                                Store.get(ctx).moveJob(job.id, if (nwayHidden.isEmpty()) com.xlollx.songport.sync.Labels.storeIndex(d.jobs, job.id, to, d.settings.favoritesOnTop)
                                    else NwayUi.storeIndex(d, job.id, dropped.orEmpty().filter { it !in nwayHidden }.indexOf(job.id)))
                            }
                            // The store's list takes over as soon as it shows the move; at the latest, now.
                            scope.launch { kotlinx.coroutines.delay(400); if (!reorder.isAnyItemDragging) dragOrder = null }
                        } else dragOrder = null
                    },
                ).then(
                    // Where a card cannot be dragged (a search or a filter on, a single sync), a hold still starts a selection.
                    if (!canDrag && !selecting && !minimal) Modifier.pointerInput(job.id) {
                        detectTapGestures(onLongPress = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); select(job)
                        })
                    } else Modifier,
                )) {
                    // A group runs while one of its services does (or between two of them); its pause and stop are those of all its services at work.
                    val run = when {
                        gc != null -> gc.run?.let { SyncState.runOf(gc.runningIds, pausedSet, parkedSet, stoppingSet) }
                        running.containsKey(job.id) -> SyncState.runOf(job.id, pausedSet, parkedSet, stoppingSet)
                        else -> null
                    }
                    val progress = if (gc != null) gc.run?.progress else running[job.id]
                    // While selecting the card only shows: the tick over it is what a tap, and TalkBack, reach.
                    Box(if (selecting) Modifier.clearAndSetSemantics { } else Modifier) {
                    if (minimal) JobTile(
                        job, data, progress, run, menuOpen = tileMenu == job.id, onMenu = { tileMenu = if (it) job.id else null },
                        canDrag = canDrag, onOpen = {
                            // A multi sync's tile opens its page: every service and how it stands.
                            if (gc != null) { if (heldTile[0] != job.id) onOpenGroup(gc.group.id) }
                            else if (heldTile[0] != job.id) {
                                tileCoords[0]?.takeIf { it.isAttached }?.let { c ->
                                    val root = c.findRootCoordinates().size.width.toFloat()
                                    if (root > 0f) tileFromX = (c.boundsInWindow().center.x / root).coerceIn(0f, 1f)
                                }
                                // The keyboard up (the search typed in): it goes down first. A sheet opened
                                // over it was laid out above it and dropped into place once it had gone.
                                if (imeUp.value) {
                                    focusManager.clearFocus(); keyboardCtl?.hide()
                                    scope.launch {
                                        kotlinx.coroutines.withTimeoutOrNull(600) { androidx.compose.runtime.snapshotFlow { imeUp.value }.first { !it } }
                                        tileOpen = job.id
                                    }
                                } else tileOpen = job.id
                            }
                        },
                        onEdit, onPreview, onRun, onDelete, onReview, onOpenLog, onToggleEnabled, onMove, group = gc, onOpenGroup = onOpenGroup,
                    )
                    else JobCard(job, data, progress, run, onEdit, onPreview, onRun, onDelete, onReview, onOpenTarget, onOpenLog, onToggleEnabled, onMove, size = cardSize, wide = wideCards, group = gc, onOpenGroup = onOpenGroup)
                    }
                    if (selecting) SelectionTick(
                        gc?.group?.name ?: job.name.ifBlank { job.source.playlistName }, ticked = job.id in selected, tickable = job.id in tickable,
                        onToggle = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            selected = SyncSelection.toggle(selected, job.id)
                            if (job.id in selected) lastTicked = job.id
                        },
                        onNotHere = { onMessage(notHere) },
                        // Held: every sync from the last one ticked to this one, as a phone's gallery does.
                        onRange = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            selected = SyncSelection.range(selected, tickable, lastTicked, job.id)
                            lastTicked = job.id
                        },
                    )
                }
            } }
        }
        }
        // The selection's actions, above the tabs' bar; each opens its sheet, Run now starts them. With none ticked yet there is nothing to act on.
        if (selected.isNotEmpty()) SelectionBar(
            onSchedule = { bulkSheet = "schedule" }, onRemovals = { bulkSheet = "removals" }, onOnOff = { bulkSheet = "onoff" },
            onRun = {
                val before = com.xlollx.songport.sync.OfflineQueue.waiting.value
                val ids = com.xlollx.songport.sync.BulkEdit.selected(stored, selected).map { it.id }
                // A multi sync runs as a whole, a run of its own; the others together.
                val (groups, single) = ids.partition { anchors.containsKey(it) }
                groups.forEach { id -> anchors[id]?.let { NwayUi.run(ctx, it) } }
                if (single.isNotEmpty()) com.xlollx.songport.sync.Scheduler.runTogether(ctx, single)
                // No internet: they wait for it, as a single sync does.
                val waits = (com.xlollx.songport.sync.OfflineQueue.waiting.value - before).isNotEmpty()
                onMessage(if (waits) ctx.getString(R.string.offline_queued_all) else ctx.resources.getQuantityString(R.plurals.bulk_started, ids.size, ids.size))
                endSelection()
            },
            onColor = { bulkSheet = "color" }, onDelete = { bulkSheet = "delete" },
            onRatings = { bulkSheet = "ratings" }.takeIf { com.xlollx.songport.sync.BulkEdit.selected(stored, selected).any { com.xlollx.songport.sync.BulkEdit.takesRatings(it) } },
            onOptions = { bulkSheet = "options" }.takeIf { com.xlollx.songport.sync.BulkEdit.selected(stored, selected).any { com.xlollx.songport.sync.BulkEdit.takesMatching(it) } },
            onProfile = { bulkSheet = "profile" },
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = LocalBottomBarInset.current + 12.dp).widthIn(max = 560.dp),
        )
    }
    }
    // The sheet of the selection's action: what it changes is saved for all the selected syncs or for none (ManyChange).
    if (selected.isNotEmpty() && bulkSheet != null) {
        val picked = com.xlollx.songport.sync.BulkEdit.selected(stored, selected)
        val ids = picked.mapTo(LinkedHashSet()) { it.id }
        val closeSheet = { bulkSheet = null }
        fun change(n: Int = ids.size, fn: (StoreData) -> StoreData) {
            val outcome = ManyChange.apply(ctx, fn)
            onMessage(ManyChange.problem(ctx, outcome) ?: ctx.resources.getQuantityString(R.plurals.bulk_done, n, n))
            // Not saved: the sheet stays, with what was chosen, to try again.
            if (outcome != ManyChange.Outcome.NOT_SAVED) bulkSheet = null
        }
        when (bulkSheet) {
            "schedule" -> BulkScheduleSheet(data, picked, closeSheet) { c ->
                val weekday = java.time.LocalDate.now().dayOfWeek.value
                change { com.xlollx.songport.sync.BulkEdit.schedule(it, ids, c, weekday) }
            }
            "removals" -> BulkRemovalsSheet(picked, closeSheet) { mirror -> change { com.xlollx.songport.sync.BulkEdit.removals(it, ids, mirror) } }
            "ratings" -> BulkRatingsSheet(stored, picked, closeSheet) { r, stars -> change { d -> stars.entries.fold(com.xlollx.songport.sync.BulkEdit.ratings(d, ids, r)) { n, (id, yes) -> Providers.byId(id)?.let { RatingWriter.replaces(n, it, yes) } ?: n } } }
            "options" -> BulkOptionsSheet(picked, closeSheet) { c -> change { com.xlollx.songport.sync.BulkEdit.options(it, ids, c) } }
            "profile" -> ProfileSheet(stored, picked, closeSheet) { p, yes ->
                val weekday = java.time.LocalDate.now().dayOfWeek.value
                val n = com.xlollx.songport.sync.SyncProfiles.plan(stored, ids, p, yes, weekday).changed.size
                change(n) { com.xlollx.songport.sync.SyncProfiles.plan(it, ids, p, yes, weekday).after }
            }
            "onoff" -> BulkEnabledSheet(picked, closeSheet) { on -> change { com.xlollx.songport.sync.BulkEdit.enabled(it, ids, on) } }
            "color" -> BulkColorSheet(data, picked, closeSheet) { pick -> change { com.xlollx.songport.sync.BulkEdit.color(it, ids, pick) } }
            "delete" -> BulkDeleteDialog(SyncSelection.deleteNames(stored, ids), closeSheet) {
                val n = SyncSelection.deleteNames(stored, ids).size
                val outcome = ManyChange.delete(ctx, ids)
                onMessage(ManyChange.problem(ctx, outcome) ?: ctx.resources.getQuantityString(R.plurals.bulk_deleted, n, n))
                bulkSheet = null
                // Deleted: the action is over, and so is the selection (not saved: it stays, to try again).
                if (outcome != ManyChange.Outcome.NOT_SAVED) endSelection()
            }
        }
    }
    // A tile tapped: its whole card, as the list of cards shows it, in a sheet. Whatever leads to
    // another page closes the sheet first; a run, a pause or a style change stay on it.
    data.syncs.firstOrNull { it.id == tileOpen }?.takeIf { minimal }?.let { job ->
        val close = { tileOpen = null }
        ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            // The card grows out of the tile's column as the sheet comes up (1.18).
            val rich = richMotion()
            val grow = remember(job.id) { androidx.compose.animation.core.Animatable(if (rich) 0f else 1f) }
            LaunchedEffect(job.id) { grow.animateTo(1f, androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            Column(Modifier.graphicsLayer {
                val p = grow.value
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(tileFromX, 0f)
                scaleX = 0.84f + 0.16f * p; scaleY = scaleX; alpha = p
            }.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                val run = if (running.containsKey(job.id)) SyncState.runOf(job.id, pausedSet, parkedSet, stoppingSet) else null
                androidx.compose.runtime.CompositionLocalProvider(LocalSyncSelect provides { close(); select(it) }) {
                JobCard(
                    job, data, running[job.id], run,
                    onEdit = { close(); onEdit(it) }, onPreview = { close(); onPreview(it) }, onRun = onRun,
                    onDelete = { close(); onDelete(it) }, onReview = { close(); onReview(it) }, onOpenTarget = { close(); onOpenTarget(it) },
                    onOpenLog = { close(); onOpenLog() }, onToggleEnabled = onToggleEnabled, onMove = onMove, size = cardSize,
                    onLive = { close(); tileLive = job.id },
                )
                }
            }
        }
    }
    // The live view of a tile's run, in place of the tile's sheet (one sheet at a time).
    // 1.18: the sheet stays at the end of the run, with its summary.
    data.syncs.firstOrNull { it.id == tileLive }?.takeIf { running.containsKey(it.id) || com.xlollx.songport.Features.v2 }
        ?.let { job -> LiveSheet(job, onReview, onRun) { tileLive = null } }
    // The run over: nothing left to watch, and a later run of the same sync does not reopen it.
    LaunchedEffect(tileLive, running.keys) { if (!com.xlollx.songport.Features.v2 && tileLive != null && !running.containsKey(tileLive)) tileLive = null }
}

/** What a sync card's pill says. */
internal enum class CardStatus {
    RUNNING, PAUSING, PAUSED, DISABLED, NEVER, ERROR, HELD_BACK, INCOMPLETE, NOT_ADDED, NOT_FOUND, TO_CHECK, EMPTY_SOURCE, OK, OFFLINE, GOES_ON,
    /** Songs that the target did not list this time are not added again yet ([SyncReport.addsWaiting]): nothing to do for the user. */
    ADDS_WAIT,
    /** Only a multi sync's: one of its exact copies waits for the user's yes before it loses the songs only it has ([NwayStatus]). */
    TO_CONFIRM,
}

/**
 * The pill for a card, the most important first. Removals on hold come before "Not found: N": a few
 * songs to look up by hand matter less than a target the sync would empty, which waits for the user.
 * A running sync says where it stands ([run]): "Pausing" while its step finishes, "Paused" once the
 * engine waits; a stop in progress still reads as running, the card's text says it is stopping.
 */
internal fun cardStatus(isRunning: Boolean, enabled: Boolean, report: SyncReport?, run: SyncState.Run? = null, radio: Boolean = false, goesOn: Boolean = false): CardStatus = when {
    isRunning && run == SyncState.Run.PAUSED -> CardStatus.PAUSED
    isRunning && run == SyncState.Run.PAUSING -> CardStatus.PAUSING
    isRunning -> CardStatus.RUNNING
    !enabled -> CardStatus.DISABLED
    report == null -> CardStatus.NEVER
    // Stopped because the internet went away: not a failure of the sync, and it runs again by itself.
    !report.ok && report.offline -> CardStatus.OFFLINE
    // Stopped by the day's limit, and it goes on by itself when that renews (DailyResume, [goesOn]).
    goesOn && report.heldBack == 0 && (report.dailyStop != null || report.ok && report.unfinished) -> CardStatus.GOES_ON
    !report.ok -> CardStatus.ERROR
    report.heldBack > 0 -> CardStatus.HELD_BACK
    report.searchInterrupted -> CardStatus.INCOMPLETE
    // Matched songs the service did not take this time (it limited the requests): a partial run,
    // never "Up to date"; the next run adds them (2.1.4).
    report.notAdded.isNotEmpty() -> CardStatus.NOT_ADDED
    report.unmatchedTracks.isNotEmpty() -> CardStatus.NOT_FOUND
    // Matches to double-check: something left to fix, as the header counts it (SyncFilter.needsFix), not "Up to date".
    report.reviewTracks.isNotEmpty() -> CardStatus.TO_CHECK
    report.addsWaiting > 0 -> CardStatus.ADDS_WAIT
    // The source listed nothing at all (no loved tracks yet, an emptied playlist): said, not a silent "+0".
    // A radio sync with nothing new on air is normal.
    !radio && report.sourceEmpty -> CardStatus.EMPTY_SOURCE
    else -> CardStatus.OK
}

/**
 * Turns the pull off while syncs run: it takes what the list leaves of a downward drag at its top,
 * so the pull-to-refresh around it never sees it. Everything else passes through untouched.
 */
private class PullGuard : NestedScrollConnection {
    var blocked = false
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (blocked && source == NestedScrollSource.UserInput && available.y > 0f) Offset(0f, available.y) else Offset.Zero
}

/**
 * The rows under the header. On top the "sync all" pill (filled and inviting when idle, a quiet progress
 * state while syncs run; [tally] null with a single sync, which has no pill) with its "?", and
 * [trailing] (select, cards or tiles) pinned at the row's end. Under it the filter [chips], a row of
 * their own from the list's side: every chip whole at rest, scrolling sideways when there are many (2.2;
 * before, they shared the pill's row and the first one started under the trailing buttons). In a low
 * window (a phone on its side) they stay on the pill's row, scrolling with it, so a card shows whole.
 *
 * The pill floats over the list: pinned, the cards scroll beneath it and show around it. A band behind it
 * (1.3.2–1.4.0, and again briefly in 1.17) was dropped both times on the owner's request. The pill
 * keeps its shadow, and the "?" beside it sits on a small raised circle of its own, so both read
 * over any card. The chips and the buttons have nothing of the kind: pinned, they fade away (the chips'
 * row keeping its room, so the list does not jump) and come back with the top of the list, where they
 * are part of the page. With the help buttons off (Settings › Appearance) the "?" and its circle are gone.
 */
/** The "?" beside Sync all: the pill, then what a sync card shows (moved here from the top bar, 12/11). */
private val CARD_HELP = arrayOf(Helps.syncAll, Helps.status, Helps.route, Helps.figures, Helps.toFix, Helps.runNow)

/** For the UI tests: the row of the filter chips, under the pill's. */
const val SYNC_CHIPS_ROW_TAG = "sync-chips-row"

@Composable
private fun RunAllRow(
    tally: SyncState.Tally?, pinned: Boolean, modifier: Modifier = Modifier,
    chips: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
    /** The pill's row's height: a card brought into view lands just under it (not under the chips' room). */
    onPillHeight: (Int) -> Unit = {},
    onClick: () -> Unit,
) {
    val haptic = rememberConfirmHaptic()
    val helpShadow by animateDpAsState(if (pinned) 4.dp else 0.dp, label = "runall-help")
    val helpOn = LocalHelpButtons.current
    // A low window (a phone on its side): the chips stay on the pill's row, between the "?" and the
    // buttons, so the first card still shows whole under the header (2.2, owner's OK 19/11).
    val inlineChips = chips != null && LocalWindowLayout.current.short
    val underChips = chips != null && !inlineChips
    Column(
        // As wide as the window, over the list's own side padding: the chips scroll from edge to edge,
        // and the pill's shadow is not cut at the scroller's side.
        modifier
            .layout { measurable, constraints ->
                val side = LIST_SIDE.roundToPx()
                val p = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * side, maxWidth = constraints.maxWidth + 2 * side))
                layout(constraints.maxWidth, p.height) { p.place(-side, 0) }
            },
    ) {
    Row(
        Modifier.fillMaxWidth().onSizeChanged { onPillHeight(it.height) }
            // Pinned, it floats over the cards on a scrim of the page's colour, so no card's text shows through under it.
            .then(if (pinned) Modifier.testTag(RUN_ALL_BAND_TAG).background(pinnedScrim()) else Modifier)
            .padding(end = if (trailing != null) 4.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val scroll = rememberScrollState()
        // Pinned, the pill (with its "?") slides to the middle of the window; back in the list it leads the row.
        var boxW by remember { mutableIntStateOf(0) }
        var pillW by remember { mutableIntStateOf(0) }
        val sidePx = with(androidx.compose.ui.platform.LocalDensity.current) { LIST_SIDE.roundToPx() }
        // Read only where the row is placed (below), so the slide moves pixels without recomposing the row.
        // One smooth progress for the slide; the distance is worked out from the pill's width at each
        // frame, so a pill that widens on the way ("Sync all now" → "1 sync running") does not jump.
        val slide by androidx.compose.animation.core.animateFloatAsState(
            if (pinned) 1f else 0f,
            androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow), label = "runall-center",
        )
        val shift = androidx.compose.runtime.remember {
            androidx.compose.runtime.derivedStateOf { if (boxW > 0 && pillW > 0) (((boxW - pillW) / 2 - sidePx).coerceAtLeast(0) * slide).toInt() else 0 }
        }
        LaunchedEffect(pinned) { if (pinned) scroll.animateScrollTo(0) }
        val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        // The scroller is only as wide as what it holds: pinned, a touch beside the pill reaches the card beneath.
        // It scrolls only when a long pill ("2 syncs running · 1 paused") and the buttons do not fit.
        Box(Modifier.weight(1f).onSizeChanged { boxW = it.width }) {
            Row(
                // The room above and below is inside the scroller, where the pill's shadow is drawn.
                Modifier.offset { androidx.compose.ui.unit.IntOffset(if (rtl) -shift.value else shift.value, 0) }
                    .horizontalScroll(scroll).padding(start = LIST_SIDE, end = if (trailing != null) 8.dp else LIST_SIDE, top = 4.dp, bottom = if (underChips) 8.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tally != null) Row(Modifier.onSizeChanged { pillW = it.width }, verticalAlignment = Alignment.CenterVertically) {
                    val runningCount = tally.total
                    val busy = runningCount > 0
                    // At rest the pill is the style's main action (Satin's label, Vinyl's black and gold).
                    val painted = !busy && themeActionBrush() != null
                    val pillColor by androidx.compose.animation.animateColorAsState(if (busy) MaterialTheme.colorScheme.secondaryContainer else themeActionContainer(), label = "runall-color")
                    val pillInk by androidx.compose.animation.animateColorAsState(if (busy) MaterialTheme.colorScheme.onSecondaryContainer else onThemeAction(), label = "runall-ink")
                    androidx.compose.material3.Surface(
                        modifier = if (painted) Modifier.themeAction(RoundedCornerShape(50)) else Modifier,
                        onClick = { if (!busy || tally.allPaused) haptic(); onClick() },
                        shape = RoundedCornerShape(50),
                        color = pillColor,
                        contentColor = pillInk,
                        shadowElevation = 6.dp,
                    ) {
                        // Its width follows the words smoothly instead of jumping when they change.
                        Row(Modifier.animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow))
                            .heightIn(min = 48.dp).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                            // All of them paused: nothing moves, so no spinner; a still pause sign, and a tap resumes them.
                            when {
                                tally.allPaused -> Icon(Icons.Filled.Pause, null, Modifier.size(20.dp))
                                busy && richMotion() -> Equalizer(MaterialTheme.colorScheme.onSecondaryContainer, 18.dp)
                                busy -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                else -> Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            val words = when {
                                tally.allPaused -> pluralStringResource(R.plurals.syncs_paused, runningCount, runningCount)
                                tally.somePaused -> stringResource(R.string.syncs_running_paused, tally.running, tally.paused)
                                busy -> pluralStringResource(R.plurals.syncs_running, runningCount, runningCount)
                                else -> stringResource(R.string.sync_all)
                            }
                            // The new words fade in over the old ones (the row's width does the rest).
                            androidx.compose.animation.Crossfade(words, label = "runall-words") { w ->
                                Text(w, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            }
                        }
                    }
                    // Its own small raised circle: over a card scrolling beneath, the "?" still reads. None with the help buttons off.
                    if (helpOn) androidx.compose.material3.Surface(
                        shape = CircleShape,
                        color = if (pinned) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                        shadowElevation = helpShadow,
                    ) { HelpButton(*CARD_HELP, label = stringResource(R.string.help_cards_title)) }
                }
                // One sync, no pill: the "?" alone leads the row, so what a card shows is still explained.
                else HelpButton(*CARD_HELP, label = stringResource(R.string.help_cards_title))
                // On its side: the chips after the "?", scrolling with it; pinned, they fade and only the pill is left.
                if (inlineChips) androidx.compose.animation.AnimatedVisibility(
                    !pinned, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)),
                ) {
                    Row(Modifier.testTag(SYNC_CHIPS_ROW_TAG), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { chips!!() }
                }
            }
        }
        if (trailing != null) androidx.compose.animation.AnimatedVisibility(
            !pinned, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)),
        ) { Box(Modifier.padding(top = 4.dp, bottom = if (underChips) 8.dp else 12.dp)) { trailing() } }
    }
    if (underChips) {
        // Pinned, the chips fade away but their row keeps its room: the header's height, and so the
        // list under it, stays put. Nothing is placed there then, so a touch reaches the card beneath.
        var chipsHeight by remember { mutableIntStateOf(0) }
        val chipsScroll = rememberScrollState()
        // Back with the top of the list, the row starts again at its first chip.
        LaunchedEffect(pinned) { if (pinned) chipsScroll.scrollTo(0) }
        Box(Modifier.fillMaxWidth().heightIn(min = with(androidx.compose.ui.platform.LocalDensity.current) { chipsHeight.toDp() })) {
            androidx.compose.animation.AnimatedVisibility(
                !pinned, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)),
            ) {
                Row(
                    Modifier.onSizeChanged { chipsHeight = it.height }.testTag(SYNC_CHIPS_ROW_TAG)
                        .horizontalScroll(chipsScroll).padding(horizontal = LIST_SIDE),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { chips() }
            }
        }
    }
    }
}

/**
 * A sync's menu, behind the card's "⋮" and a tile held down: [content] gets its actions, and the
 * dialogs they open (Move to, Style, Delete, the AI's "add tracks") live here beside it.
 */
@Composable
private fun JobMenuHost(
    job: SyncJob, data: StoreData,
    onEdit: (SyncJob) -> Unit, onPreview: (SyncJob) -> Unit, onDelete: (SyncJob) -> Unit,
    onToggleEnabled: (SyncJob) -> Unit, onMove: (SyncJob, Int, Boolean) -> Unit,
    /** The multi sync this card stands for: its menu is a sync's own, and what it does reaches every service of the group. */
    group: GroupCard? = null,
    /** A multi sync's page: what its card's Preview opens (a group is previewed service by service there). */
    onOpenGroup: (String) -> Unit = {},
    /** A small card, which has no run button of its own (the previews' compact row): Run now first in its menu. */
    onRun: (() -> Unit)? = null,
    content: @Composable (List<MenuAction>) -> Unit,
) {
    val ctx = LocalContext.current
    // Open across a turn of the phone, with what was being chosen (the dialogs keep theirs too).
    var colorOpen by rememberSaveable { mutableStateOf(false) }
    var moveToOpen by rememberSaveable { mutableStateOf(false) }
    if (moveToOpen) {
        val total = data.syncs.size
        val now = com.xlollx.songport.sync.Labels.favoritesFirst(data.syncs, data.settings.favoritesOnTop).indexOfFirst { it.id == job.id } + 1
        var typed by rememberSaveable { mutableStateOf(now.toString()) }
        val wanted = typed.toIntOrNull()?.takeIf { it in 1..total }
        val close = rememberDiscardGuard(typed != now.toString()) { moveToOpen = false }
        FitDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.sync_menu_move_to)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.move_to_now, now, total), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { v -> typed = v.filter { it.isDigit() }.take(4) },
                        label = { Text(stringResource(R.string.move_to_label, total)) },
                        singleLine = true,
                        isError = typed.isNotEmpty() && wanted == null,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                MainButton(enabled = wanted != null && wanted != now, onClick = {
                    moveToOpen = false
                    onMove(job, wanted!! - 1, true)
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { QuietButton(onClick = { moveToOpen = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    // A two-way sync is one sync to the user: both halves take the colour, its style and the star.
    val halves = { d: com.xlollx.songport.data.StoreData -> d.jobs.filter { it.id == job.id || it.id == job.linkedJobId || it.linkedJobId == job.id }.mapTo(HashSet()) { it.id } }
    if (colorOpen) JobStyleDialog(
        group?.group?.name ?: job.name.ifBlank { job.source.playlistName }, job.label ?: job.color, data.settings.labels, onDismiss = { colorOpen = false },
    ) { pick, labelName, recolor ->
        Store.get(ctx).update { d -> com.xlollx.songport.sync.Labels.styled(d, halves(d), pick, labelName, recolor) }
    }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var extendOpen by rememberSaveable { mutableStateOf(false) }
    // A shared playlist's syncs are made and changed from its group. A multi sync is the user's own: its card has a sync's whole menu.
    val sharedGroup = if (group != null) null else com.xlollx.songport.shared.SharedGroups.sharedSide(job)
    if (extendOpen) AiExtendDialog(job) { extendOpen = false }
    // Handed over to the user's server (Coordinate with my server): it runs there; taken back here to change it.
    val onServer = data.handedOver[job.id] != null
    val serverOn = remember(data.handedOver) { com.xlollx.songport.sync.ServerLink.isOn(ctx) }
    // Sharing a sync and handing one over are 1.18's (Features): a sync already shared or on the server keeps its way back.
    val v2 = com.xlollx.songport.Features.v2(data.settings)
    var handOverOpen by rememberSaveable { mutableStateOf(false) }
    if (handOverOpen) HandOverDialog(job, back = onServer) { handOverOpen = false }
    // Trackhop Community, only once its plugin is added.
    var reportOpen by rememberSaveable { mutableStateOf(false) }
    if (reportOpen) CommunityDialog(CommunityPage.report(job.id)) { reportOpen = false }
    content(
        listOfNotNull(
            // Several syncs at once (#68): this one ticked, the others by a tap. First and set apart (2.1.1), so
            // that selecting from a tile, where a hold opens this menu, is one tap away.
            LocalSyncSelect.current?.takeIf { !onServer && sharedGroup == null }?.let { sel ->
                MenuAction(stringResource(R.string.files_select), { sel(job) }, icon = Icons.Outlined.CheckCircle, subtitle = stringResource(R.string.bulk_select_hint), highlighted = true)
            },
            onRun?.let { MenuAction(stringResource(R.string.run_now), it, icon = Icons.Outlined.PlayCircle) },
            if (job.aiPrompt != null) MenuAction(stringResource(R.string.ai_extend), { extendOpen = true }, icon = Icons.Outlined.AutoAwesome) else null,
            // A multi sync: its page, never the preview of one of its syncs alone (whose Run would run that one only).
            // Not while it runs, as on its page: its syncs are at work.
            if (group != null) MenuAction(stringResource(R.string.preview), { onOpenGroup(group.group.id) }, enabled = group.run == null, icon = Icons.Outlined.Visibility)
            else MenuAction(stringResource(R.string.preview), { onPreview(job) }, icon = Icons.Outlined.Visibility),
            // On the server: changed only once taken back. A shared playlist's syncs are made and changed from its group; anything else can become one.
            if (onServer) null
            else sharedGroup?.let { gid -> MenuAction(stringResource(R.string.shared_open_group), { SharedUi.request.value = SharedUi.Request.Open(gid) }, icon = Icons.Outlined.Groups) }
                ?: MenuAction(stringResource(R.string.edit), { onEdit(job) }, enabled = group?.run == null, icon = Icons.Outlined.Edit),
            if (v2 && !onServer && sharedGroup == null && group == null && SharedUi.canShare(job)) MenuAction(stringResource(R.string.shared_share_from_sync), {
                SharedUi.request.value = SharedUi.Request.Create(job.target, job.target.playlistName.ifBlank { job.name })
            }, icon = Icons.Outlined.GroupAdd) else null,
            // Its songs one by one, with their matches; a multi sync's, one of its playlists at a time.
            if (job.radio == null) MenuAction(stringResource(R.string.match_view_menu), { MatchViewFocus.request.value = job.id }, icon = Icons.Outlined.SwapHoriz) else null,
            if (onServer) null
            else if (job.enabled) MenuAction(stringResource(R.string.sync_menu_disable), { onToggleEnabled(job) }, icon = Icons.Outlined.PauseCircle)
            else MenuAction(stringResource(R.string.sync_menu_enable), { onToggleEnabled(job) }, icon = Icons.Outlined.PlayCircle),
            if (onServer) MenuAction(stringResource(R.string.server_bring_back), { handOverOpen = true }, icon = Icons.Outlined.CloudDownload)
            // A multi sync goes whole, its group and all its syncs (ServerLink.handOver).
            else if (v2 && serverOn && sharedGroup == null && group?.run == null) MenuAction(stringResource(R.string.server_handover), { handOverOpen = true }, icon = Icons.Outlined.Cloud)
            else null,
            MenuAction(
                stringResource(if (job.favorite) R.string.sync_menu_unfavorite else R.string.sync_menu_favorite),
                { Store.get(ctx).update { d -> halves(d).let { ids -> d.copy(jobs = d.jobs.map { if (it.id in ids) it.copy(favorite = !job.favorite) else it }) } } },
                icon = if (job.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
            ),
            // The card's colour and its label's name; each style wears the colour in a way of its own.
            MenuAction(stringResource(R.string.job_style), { colorOpen = true }, icon = Icons.Outlined.Palette),
            // The order is the list's, Sync all's and the widgets': cards are dragged (held), or put
            // at a position typed as a number.
            // Many syncs: a position typed as a number, quicker than many taps on the arrows.
            if (data.syncs.size >= 2) MenuAction(stringResource(R.string.sync_menu_move_to), { moveToOpen = true }, icon = Icons.Outlined.Numbers) else null,
            if (communityActive()) MenuAction(stringResource(R.string.community_report), { reportOpen = true }, icon = Icons.Outlined.BugReport) else null,
            if (sharedGroup == null) MenuAction(stringResource(R.string.delete), { confirmDelete = true }, destructive = true, icon = Icons.Outlined.Delete) else null,
        ),
    )
    if (confirmDelete) {
        FitDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_confirm_title)) },
            // A multi sync goes with all its services' syncs; the playlists stay.
            text = { Text(stringResource(if (group != null) R.string.nway_delete_confirm else R.string.delete_confirm_text)) },
            confirmButton = { MainButton(onClick = { confirmDelete = false; onDelete(job) }) { Text(stringResource(R.string.yes)) } },
            dismissButton = { QuietButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.no)) } },
        )
    }
}

/** [statusInfo] for a multi sync's card: while it runs, which service and where it stands; at rest, [NwayStatus]. */
@Composable
private fun groupStatusInfo(g: GroupCard, run: SyncState.Run?, onPreview: (SyncJob) -> Unit, onReview: (String) -> Unit, onOpen: () -> Unit): CardStatusInfo {
    val r = g.run
    if (r != null) return when (run) {
        SyncState.Run.PAUSED -> CardStatusInfo(stringResource(R.string.sync_paused), Tone.Warning, Icons.Filled.Pause)
        SyncState.Run.PAUSING -> CardStatusInfo(stringResource(R.string.pill_pausing), Tone.Accent, Icons.Filled.Pause)
        else -> CardStatusInfo(groupRunText(r), Tone.Accent, Icons.Filled.Sync, live = true)
    }
    val s = g.status
    val text = groupStatusText(s)
    // One service: straight to where it is settled. Several: the group's page, which lists them.
    val one = s.about.singleOrNull()
    return when (s.status) {
        CardStatus.DISABLED -> CardStatusInfo(stringResource(R.string.disabled), Tone.Neutral, null)
        CardStatus.NEVER -> CardStatusInfo(text, Tone.Neutral, null)
        CardStatus.ERROR -> CardStatusInfo(text, Tone.Error, Icons.Filled.Warning, onClick = onOpen)
        CardStatus.OFFLINE -> CardStatusInfo(text, Tone.Neutral, Icons.Filled.CloudOff)
        CardStatus.GOES_ON -> CardStatusInfo(text, Tone.Neutral, Icons.Filled.Schedule)
        // The preview lists the songs that would go and takes the yes. Before the first run there is nothing to list: the page asks.
        CardStatus.HELD_BACK, CardStatus.TO_CONFIRM -> CardStatusInfo(text, Tone.Warning, Icons.Filled.Warning) { if (one != null && s.last > 0) onPreview(one.job) else onOpen() }
        CardStatus.INCOMPLETE, CardStatus.NOT_ADDED -> CardStatusInfo(text, Tone.Warning, Icons.Filled.Warning, onClick = onOpen)
        CardStatus.NOT_FOUND -> {
            // Which target left them: straight to the only one, else a short list by target.
            val lacking = s.members.filter { it.notFound > 0 && it.notFoundReport != null }
            var breakdown by remember { mutableStateOf(false) }
            if (breakdown) NotFoundBreakdown(lacking, { breakdown = false }) { breakdown = false; onReview(it) }
            CardStatusInfo(text, Tone.Warning, Icons.Filled.Warning) {
                val single = lacking.singleOrNull()?.notFoundReport
                when {
                    single != null -> onReview(single.id)
                    lacking.size > 1 -> breakdown = true
                    else -> one?.report?.let { onReview(it.id) } ?: onOpen()
                }
            }
        }
        CardStatus.TO_CHECK -> CardStatusInfo(text, Tone.Warning, Icons.Filled.Warning) { one?.report?.let { onReview(it.id) } ?: onOpen() }
        else -> CardStatusInfo(text, Tone.Ok, Icons.Filled.CheckCircle)
    }
}

/** A multi sync's songs not found, by target: each leads to its own list to fix. */
@Composable
private fun NotFoundBreakdown(members: List<NwayStatus.Member>, onDismiss: () -> Unit, onReview: (String) -> Unit) {
    val ctx = LocalContext.current
    SheetDialog(
        onDismissRequest = onDismiss,
        title = { Text(toFixText(members.sumOf { it.notFound }, members.sumOf { it.refused }, null)) },
        text = {
            Column {
                members.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable { m.notFoundReport?.let { onReview(it.id) } }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ServiceLogo(Providers.byId(m.provider), 28.dp)
                        Text(Providers.byId(m.provider)?.label(ctx) ?: m.provider, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(toFixText(m.notFound, m.refused, nwayService(m.provider)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        },
        confirmButton = { MainButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

/**
 * What a sync's card (and its tile) says about it: [cardStatus] in a few words, with its tone and
 * icon. A run without errors can still leave something for the user: the status says what, and a
 * tap leads where it is handled.
 */
@Composable
private fun statusInfo(
    job: SyncJob, report: SyncReport?, run: SyncState.Run?,
    onPreview: (SyncJob) -> Unit, onReview: (String) -> Unit, onOpenLog: () -> Unit, onRun: (SyncJob) -> Unit,
    group: GroupCard? = null, onOpenGroup: (String) -> Unit = {},
): CardStatusInfo {
    val haptic = rememberConfirmHaptic()
    // A multi sync handed over (all its syncs are): the server runs it.
    if (group != null && group.run == null && Store.get(LocalContext.current).state.collectAsState().value.handedOver[job.id] != null)
        return CardStatusInfo(stringResource(R.string.server_on_server), Tone.Accent, Icons.Filled.Cloud)
    // A multi sync: the most serious state of its services, by the same order, and the service it is about.
    if (group != null) return groupStatusInfo(group, run, onPreview, onReview) { onOpenGroup(group.group.id) }
    // Handed over: the server runs it, whatever this phone last did.
    if (run == null && Store.get(LocalContext.current).state.collectAsState().value.handedOver[job.id] != null)
        return CardStatusInfo(stringResource(R.string.server_on_server), Tone.Accent, Icons.Filled.Cloud)
    // Run by hand without internet: it waits for the connection (OfflineQueue), it has not failed.
    val waiting by com.xlollx.songport.sync.OfflineQueue.waiting.collectAsState()
    if (run == null && com.xlollx.songport.sync.OfflineQueue.isWaiting(job.id, job.enabled, waiting))
        return CardStatusInfo(stringResource(R.string.pill_waiting_network), Tone.Neutral, Icons.Filled.CloudOff)
    // 1.18: a preview going on with its page closed: how far, then "ready", a tap away.
    val previews by Previews.state.collectAsState()
    val preview = Previews.of(previews[job.id], job)?.takeIf { run == null && com.xlollx.songport.Features.v2 && it.error == null && (report == null || report.startedEpoch < it.at) }
    if (preview != null) return if (preview.working) {
        val p = preview.progress
        val text = if (p != null && p.step == com.xlollx.songport.model.Progress.Step.MATCHING && p.total > 0)
            stringResource(R.string.pill_preview_n, p.done, p.total) else stringResource(R.string.pill_preview)
        CardStatusInfo(text, Tone.Accent, Icons.Filled.Visibility, live = true, onClick = { onPreview(job) })
    } else CardStatusInfo(stringResource(R.string.pill_preview_ready), Tone.Accent, Icons.Filled.Visibility, onClick = { onPreview(job) })
    val goesOn = DailyResume.active(Store.get(LocalContext.current).state.collectAsState().value, job.id) != null
    return when (cardStatus(run != null, job.enabled, report, run, radio = job.radio != null, goesOn = goesOn)) {
        CardStatus.GOES_ON -> CardStatusInfo(stringResource(R.string.resume_pill), Tone.Accent, Icons.Filled.Schedule)
        CardStatus.RUNNING -> CardStatusInfo(stringResource(R.string.pill_running), Tone.Accent, Icons.Filled.Sync, live = true)
        CardStatus.PAUSING -> CardStatusInfo(stringResource(R.string.pill_pausing), Tone.Accent, Icons.Filled.Pause)
        CardStatus.PAUSED -> CardStatusInfo(stringResource(R.string.sync_paused), Tone.Warning, Icons.Filled.Pause)
        CardStatus.DISABLED -> CardStatusInfo(stringResource(R.string.disabled), Tone.Neutral, null)
        CardStatus.NEVER -> CardStatusInfo(stringResource(R.string.pill_never), Tone.Neutral, null)
        CardStatus.ERROR -> CardStatusInfo(stringResource(R.string.pill_error), Tone.Error, Icons.Filled.Warning)
        CardStatus.OFFLINE -> CardStatusInfo(stringResource(R.string.pill_stopped_offline), Tone.Neutral, Icons.Filled.CloudOff)
        CardStatus.HELD_BACK, CardStatus.TO_CONFIRM -> CardStatusInfo(stringResource(R.string.pill_held_back), Tone.Warning, Icons.Filled.Warning) { onPreview(job) }
        CardStatus.INCOMPLETE -> CardStatusInfo(stringResource(R.string.pill_incomplete), Tone.Warning, Icons.Filled.Warning, onClick = onOpenLog)
        CardStatus.NOT_ADDED -> CardStatusInfo(stringResource(R.string.pill_not_added, report!!.notAdded.size), Tone.Warning, Icons.Filled.Warning, onClick = onOpenLog)
        // The songs not found, and apart from them those the target found and refused when added.
        CardStatus.NOT_FOUND -> CardStatusInfo(toFixText(report!!.unmatchedTracks.size, report.refusedTracks.size, nwayService(job.target.provider)), Tone.Warning, Icons.Filled.Warning) { onReview(report.id) }
        CardStatus.TO_CHECK -> CardStatusInfo(toCheckText(report!!.reviewTracks.size), Tone.Warning, Icons.Filled.Warning) { onReview(report.id) }
        CardStatus.ADDS_WAIT -> CardStatusInfo(stringResource(R.string.adds_waiting, report!!.addsWaiting), Tone.Neutral, Icons.Filled.Schedule, onClick = onOpenLog)
        CardStatus.EMPTY_SOURCE -> CardStatusInfo(stringResource(R.string.pill_source_empty), Tone.Warning, Icons.Filled.Info)
        // Up to date only once checked: the source seen unchanged since the last run. Changed:
        // a tap runs it. Not checkable (no version from the service, offline) or not checked
        // yet: when it last ran, without the tick.
        CardStatus.OK -> when (FreshnessChecks.stateOf(job)) {
            Freshness.State.CURRENT -> CardStatusInfo(stringResource(R.string.pill_ok), Tone.Ok, Icons.Filled.CheckCircle)
            Freshness.State.CHANGED -> CardStatusInfo(stringResource(R.string.pill_changed), Tone.Accent, Icons.Filled.Sync) { haptic(); onRun(job) }
            else -> CardStatusInfo(
                // Under a minute "0 min. ago" reads oddly: "Just ran" instead.
                if (System.currentTimeMillis() - job.lastRunEpoch < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.pill_just_ran)
                else stringResource(R.string.pill_last_run, relativeTime(job.lastRunEpoch)),
                Tone.Neutral, Icons.Filled.Schedule,
            )
        }
    }
}

/**
 * A sync's card, in the [size] the list shows (Settings › Card size, capped on a phone on its side):
 * LARGE as it always was; MEDIUM tighter, with shorter figures; SMALL with its figures in one row
 * of small marks and its status, schedule and buttons on one line.
 */
@Composable
private fun JobCard(
    job: SyncJob, data: StoreData, progress: Progress?, run: SyncState.Run?,
    onEdit: (SyncJob) -> Unit, onPreview: (SyncJob) -> Unit, onRun: (SyncJob) -> Unit, onDelete: (SyncJob) -> Unit,
    onReview: (String) -> Unit = {}, onOpenTarget: (SyncJob) -> Unit = {}, onOpenLog: () -> Unit = {},
    onToggleEnabled: (SyncJob) -> Unit = {},
    onMove: (SyncJob, Int, Boolean) -> Unit = { _, _, _ -> },
    size: CardSize = CardSize.LARGE,
    /** A small card with room to spare (a phone on its side, one column): its figures beside its name, two lines in all. */
    wide: Boolean = false,
    /** Set where the card is itself in a sheet: a tap on the running card hands the live view over, rather than stacking a second sheet. */
    onLive: (() -> Unit)? = null,
    /** A multi sync: the card stands for the group, with its name, all its services and their state; a tap opens its page. */
    group: GroupCard? = null, onOpenGroup: (String) -> Unit = {},
) = JobMenuHost(job, data, onEdit, onPreview, onDelete, onToggleEnabled, onMove, group, onOpenGroup, onRun = if (size == CardSize.SMALL) ({ onRun(job) }) else null) { menu ->
    val ctx = LocalContext.current
    val isRunning = run != null
    val large = size == CardSize.LARGE
    val small = size == CardSize.SMALL
    var listOpen by remember { mutableStateOf<StatList?>(null) }
    listOpen?.let { l -> StatListSheet(l) { listOpen = null } }
    var liveOpen by rememberSaveable { mutableStateOf(false) }
    if (liveOpen && (isRunning || com.xlollx.songport.Features.v2)) LiveSheet(job, onReview, onRun) { liveOpen = false }
    val handed = data.handedOver[job.id]
    // Handed over: what the server did, not what this phone did before. A multi sync: its services' runs are on its page.
    val report = if (handed != null || group != null) null else data.reports.firstOrNull { it.id == job.lastReportId }
    val src = Providers.byId(group?.sourceProvider ?: job.via ?: job.source.provider)
    val dst = Providers.byId(group?.targetProvider ?: job.target.provider)
    val title = group?.group?.name ?: job.name.ifBlank { job.source.playlistName }
    // The syncs at work: the card's own, or those of the group's services being synced now.
    val runIds = if (group != null) group.runningIds else listOf(job.id)
    val srcName = playlistDisplayName(job.source.playlistId, job.source.playlistName, job.source.provider)
    val dstName = job.target.playlistName.ifBlank { stringResource(R.string.editor_new_playlist) }
    val haptic = rememberConfirmHaptic()
    // The last run's figures: each opens what it counts (the tracks added, removed, not found, the playlist).
    // A multi sync: its runs, each its services' reports added up (NwayHistory); the figures are its last run's.
    val groupRuns = if (group == null) null else remember(data.reports, group.members) { NwayHistory.runs(data.reports, group.members) }
    val shown = if (group != null) groupRuns?.lastOrNull() else report
    val statsShown = run == null && shown != null && shown.ok
    // A multi sync's lists: its last run's reports, one per sync, put together song by song in the sheet.
    val groupLists = if (group == null) null else remember(data.reports, group.members) {
        NwayHistory.batches(data.reports, group.members).lastOrNull()?.let { GroupRunLists(it, group.members) }
    }
    // Its songs, each counted once ("1 song added on 6 services"); and, on the cards with no figures, what the last run changed.
    val spreads = groupLists?.let { rememberSpreads(it.batch, it.members) }
    val change = if (large || run != null || handed != null) null else lastChange(report, groupLists?.batch, groupLists?.members)
    val onAdded = { listOpen = StatList(StatList.Kind.ADDED, shown!!, groupLists) }
    val onRemoved = { listOpen = StatList(StatList.Kind.REMOVED, shown!!, groupLists) }
    // A multi sync's not found and its playlist: its page, where each service leads to its own.
    val onNotFound = {
        if (group != null) onOpenGroup(group.group.id)
        else if (shown!!.unmatchedTracks.isNotEmpty() || shown.reviewTracks.isNotEmpty()) onReview(shown.id)
        else listOpen = StatList(StatList.Kind.NOT_FOUND, shown)
    }
    val onTracks = if (group != null) ({ onOpenGroup(group.group.id) }) else if (job.target.playlistId != null) ({ onOpenTarget(job) }) else null
    // "In playlist": a multi sync counts its source (what every service holds), when known.
    val groupSize = if (group != null) groupTracks(group.group, group.status.last) ?: shown?.sourceCount else null
    val marksBeside = small && wide && statsShown
    Card(
        // While running, a tap opens the live list of tracks processed so far.
        Modifier.fillMaxWidth().classicLift(MaterialTheme.shapes.large).testTag(JOB_CARD_TAG).animateContentSize().clickable(enabled = isRunning || group != null) {
            if (group != null) onOpenGroup(group.group.id) else if (onLive != null) onLive() else liveOpen = true
        },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = jobContainer(job.color)),
        // Satin: a crisp short shadow under the plate, as if milled from a block.
        elevation = CardDefaults.cardElevation(defaultElevation = if (LocalThemeStyle.cardDeco == CardDeco.SATIN) 2.dp else 0.dp),
    ) {
        val accent = jobAccent(job.color)
        // A coloured sync wears its colour on its controls too, as a gradient.
        val controls = jobControlBrush(job.color)
        val ink = jobInk(job.color)
        // Walnut's wood ends take 10dp on each side.
        val side = (if (large) 20.dp else 16.dp) + (if (LocalThemeStyle.cardDeco == CardDeco.WOOD) 4.dp else 0.dp)
        // On a low window (a phone on its side) a small card keeps the tighter spacing, so two still fit one above the other.
        val low = LocalWindowLayout.current.short
        val vertical = when (size) { CardSize.LARGE -> 20.dp; CardSize.MEDIUM -> 16.dp; CardSize.SMALL -> if (low) 12.dp else 14.dp }
        // The style decides how the colour is worn: Satin as its anodised strip, the others on their
        // picture (the record's label, Classic's tile, Walnut's lamp), not as a band.
        val deco = LocalThemeStyle.cardDeco
        val bandStyle = CardAccent.CLASSIC
        val band = accent.takeIf { deco == CardDeco.SATIN }
        Column(
            Modifier.syncSurface(job.color, plate = true)
                .cardAccent(bandStyle, band)
                .padding(start = bandStyle.startPadding(side, band), end = side, top = vertical, bottom = vertical),
        ) {
            // Shown as a word under the name, or as a badge on the logos.
            val statusOnLogos = Store.get(ctx).state.collectAsState().value.settings.cardStatusPlace == "badge"
            val status = statusInfo(job, report, run, onPreview, onReview, onOpenLog, onRun, group, onOpenGroup)
            // The status in words, in the sync's ink (4.5:1 on the card) as the previews have it, red for what failed,
            // grey for a sync turned off or paused.
            val stateInk = when {
                status.tone == Tone.Error -> MaterialTheme.colorScheme.error
                status.tone == Tone.Warning -> Tones.warning()
                !job.enabled || run == SyncState.Run.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> ink ?: MaterialTheme.colorScheme.primary
            }
            val barColor = accent ?: MaterialTheme.colorScheme.primary
            val pct = progress?.percent
            // Where the playlist stands, as the previews draw it: what the target holds of the source (x / y)
            // after the last run, or the run's share while it runs.
            // A multi sync: a song missing on several of its services is one song.
            val cover = if (groupSize == null) shown?.coverage else shown?.sourceCount?.takeIf { it > 0 }?.let { Coverage(groupSize, it, spreads?.notFound?.songs ?: 0) }
            val have = groupSize ?: shown?.inTarget
            val restFraction = cover?.fraction
            // More than the source has (a sync that keeps every song): how many, not a share.
            // Nothing said by a run that failed before it read them.
            val inPlaylist = have?.takeIf { it > 0 || cover != null }?.let { "$it " + stringResource(R.string.stat_in_playlist) }
            // At rest the bar is coverage, not progress: said so ("81% matched · 938 of 1151").
            val coverage = when {
                cover == null -> inPlaylist
                cover.holdsMore -> inPlaylist + " · " + stringResource(R.string.editor_source) + " " + cover.source
                else -> stringResource(R.string.coverage_matched, cover.percent, cover.held, cover.source)
            }
            val runFraction: Float? = if (run != null) group?.run?.fraction ?: pct?.let { it / 100f } else null
            val logo = when (size) { CardSize.LARGE -> 36.dp; CardSize.MEDIUM -> 34.dp; CardSize.SMALL -> 32.dp }
            val stateStyle = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
            val stateLine: @Composable (Modifier) -> Unit = { mod -> Row(mod, verticalAlignment = Alignment.CenterVertically) {
                val m = Modifier.weight(1f, fill = false)
                Text(
                    status.text, m.then(if (status.onClick != null) Modifier.clickable(onClick = status.onClick) else Modifier),
                    style = stateStyle,
                    // What a multi sync asks of the user, with its service, is read whole: on a second line with large text.
                    // Never at the usual size, nor on a small card: a multi sync's card is as tall as a classic one's.
                    color = stateInk, maxLines = if (group != null && status.onClick != null && !small && LocalDensity.current.fontScale > 1.3f) 2 else 1, overflow = TextOverflow.Ellipsis,
                )
                change?.let { LastChangeText(it, ink ?: MaterialTheme.colorScheme.primary, stateStyle) }
            } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The badge hangs off the logos' corner: the room it takes is reserved.
                val overhang = if (statusOnLogos) 6.dp else 0.dp
                Box {
                    when {
                        // Vinyl: the sync is a record, its progress (or what the target holds) a ring on the edge.
                        deco == CardDeco.RECORD -> RecordDisc(
                            barColor, runFraction ?: restFraction, Modifier.padding(end = overhang, bottom = overhang),
                            size = if (small) 40.dp else 52.dp, dim = run == SyncState.Run.PAUSED, running = run != null, targets = group?.members?.drop(1)?.map { Providers.byId(it.playlist.provider) }.orEmpty(),
                            // The source's logo is the label; the target's on the corner (a multi sync: its first target).
                            source = src, target = dst,
                        )
                        // Classic: the colour fills the icon square.
                        deco == CardDeco.TILE -> IconTile(job.color, dst, 30.dp, Modifier.padding(end = overhang, bottom = overhang), multi = group != null, source = src, targets = group?.members?.drop(1)?.map { Providers.byId(it.playlist.provider) }.orEmpty())
                        // A multi sync: all its services (the source first), as many as the card's size has room for.
                        group != null -> GroupLogos(group.members, group.run, logo - 4.dp, max = if (large) 5 else GROUP_LOGOS_MAX, modifier = Modifier.padding(end = overhang, bottom = overhang))
                        // The source, its target on the corner.
                        else -> Box(Modifier.padding(end = overhang, bottom = overhang).size(logo + 6.dp)) {
                            ProviderBadge(src, logo, accountRing(src?.id))
                            Box(Modifier.align(Alignment.BottomEnd).border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)) { ProviderBadge(dst, logo * 0.58f, accountRing(dst?.id)) }
                        }
                    }
                    if (statusOnLogos) StatusBadge(status, Modifier.align(Alignment.BottomEnd))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Walnut: the sync's colour is a lit pilot lamp before its name.
                        if (deco == CardDeco.WOOD && accent != null) { PilotLamp(accent); Spacer(Modifier.width(6.dp)) }
                        JobMarks(job, ink, shared = group == null)
                        val nameStyle = when {
                            deco == CardDeco.TILE -> MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp)
                            small -> MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp)
                            else -> MaterialTheme.typography.titleMedium
                        }
                        Text(title, style = nameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // A multi sync: what it does in one plain line ("3 playlists always equal"). Its services are in the row
                    // of logos under it; where that row is not there (a small card, a run), the line has the arrow.
                    if (group != null) NwayCardLine(group.members, arrow = small || run != null, if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall, 
                        // With large text its words need a third line.
                        lines = if (small || run != null) 1 else if (LocalDensity.current.fontScale > 1.3f) 3 else 2)
                    // The route under the name (on a small card too), then on a small card its state, in the sync's colour.
                    else Text(
                        // A small card: the services alone, as the previews' compact row ("Spotify → Deezer · Two-way").
                        if (small && job.radio == null) (sharedLabel(job.source.provider) ?: src?.label(ctx) ?: job.source.provider) +
                            " → " + (sharedLabel(job.target.provider) ?: dst?.label(ctx) ?: job.target.provider) +
                            (if (job.linkedJobId != null) " · " + stringResource(R.string.editor_bidirectional) else "") else
                        // A radio sync's source is its station, not the File playlist that keeps what it heard.
                        (job.radio?.let { r -> (src?.takeIf { job.via != null }?.label(ctx)?.takeIf { it != r.station } ?: stringResource(R.string.editor_source_radio)) + " · " + r.station }
                            ?: ((sharedLabel(job.source.provider) ?: src?.label(ctx) ?: job.source.provider).let { if (job.source.link != null) stringResource(R.string.source_link_label, it) else it } + " · " + srcName)) +
                            (if (job.linkedJobId != null) "  ↔  " else "  →  ") +
                            (sharedLabel(job.target.provider) ?: dst?.label(ctx) ?: job.target.provider) + " · " + dstName,
                        style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (small && !statusOnLogos) stateLine(Modifier)
                    // The state is on the logos: what the last run changed still has its words.
                    else if (statusOnLogos) change?.let { LastChangeText(it, ink ?: MaterialTheme.colorScheme.primary, stateStyle, after = false) }
                    // Its label's name and its tags: what the search and the filters go by. Not on a small card.
                    val groups = remember(job.label, job.tags, data.settings.labels) {
                        (listOf(com.xlollx.songport.sync.Labels.name(job, data.settings.labels)) + job.tags.map { tagText(it.key, it.value) }).filter { it.isNotEmpty() }.joinToString(" · ")
                    }
                    if (groups.isNotEmpty() && !small) Text(groups, style = MaterialTheme.typography.bodySmall, color = ink ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (small) {
                    // A small card: a short bar with the count under it, then the run button and the menu.
                    Spacer(Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (deco != CardDeco.RECORD) {
                            if (run != null) runFraction?.let { SyncBar(it, barColor, Modifier.width(56.dp), paused = run == SyncState.Run.PAUSED, moving = true) }
                            else if (restFraction != null) CoverageMeter(restFraction, barColor, coverage ?: "", Modifier.width(56.dp))
                        }
                        val c = if (run != null) pct?.let { "$it%" } else cover?.takeIf { !it.holdsMore }?.let { stringResource(R.string.coverage_short, it.percent) } ?: inPlaylist
                        if (c != null) Text(c, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            modifier = if (onTracks != null && run == null) Modifier.clickable(onClick = onTracks) else Modifier)
                    }
                    Spacer(Modifier.width(4.dp))
                    if (!statusOnLogos) StatusMark(status, stateInk, chevron = deco == CardDeco.TILE)
                    OverflowMenu(menu, enabled = !isRunning, container = jobMenuContainer(job.color), iconTint = ink ?: MaterialTheme.colorScheme.onSurfaceVariant, title = title)
                } else if (!statusOnLogos) {
                    // The state's mark on the card's end (Classic: the row's chevron); a mark that acts is a button.
                    Spacer(Modifier.width(8.dp))
                    StatusMark(status, stateInk, chevron = deco == CardDeco.TILE)
                }
            }
            if (run != null) {
                // Pause and stop act between steps (see SyncState.checkpoint): while a step finishes
                // the card says the request is taken ("Pausing after this step…"), and only once the
                // engine waits does it read "Paused", with a bar that stands still.
                val paused = run == SyncState.Run.PAUSED || run == SyncState.Run.PAUSING
                val stopping = run == SyncState.Run.STOPPING
                // Vinyl: the ring on the record is the bar.
                if (deco != CardDeco.RECORD && !small) {
                    Spacer(Modifier.height(if (large) 12.dp else 10.dp))
                    if (run == SyncState.Run.PAUSED) SyncBar((pct ?: 0) / 100f, barColor, Modifier.fillMaxWidth().testTag(PAUSED_BAR_TAG), paused = true)
                    // A multi sync: the bar over the whole run, the logo of the service being synced right beside it.
                    else if (group?.run != null) GroupWorkBar(group.run, Modifier.fillMaxWidth(), logo = if (large) 20.dp else 16.dp)
                    else WorkBar(pct?.let { p -> { p / 100f } }, Modifier.fillMaxWidth(), color = barColor)
                }
                if (!small && !statusOnLogos) { Spacer(Modifier.height(6.dp)); stateLine(Modifier) }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        (group?.run?.let { groupRunText(it) + " · " } ?: "") + when (run) {
                            SyncState.Run.STOPPING -> stringResource(R.string.sync_stopping) + " · "
                            SyncState.Run.PAUSING -> stringResource(R.string.sync_pausing) + " · "
                            SyncState.Run.PAUSED -> stringResource(R.string.sync_paused) + " · "
                            SyncState.Run.RUNNING -> ""
                        } + progressText(progress) + (pct?.let { " · $it%" } ?: ""),
                        style = MaterialTheme.typography.labelLarge, color = stateInk, modifier = Modifier.weight(1f),
                    )
                    IconButton(enabled = !stopping, modifier = Modifier.size(48.dp), onClick = {
                        // A multi sync: the whole of its run, whichever of its syncs is at work by now.
                        if (group != null) com.xlollx.songport.shared.NwayPause.run { if (paused) resume(ctx.env, group.group.id) else pause(ctx.env, group.group.id) }
                        else runIds.forEach { if (paused) SyncState.resume(it) else SyncState.pause(it) }
                    }) {
                        Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, stringResource(if (paused) R.string.sync_resume else R.string.sync_pause))
                    }
                    IconButton(enabled = !stopping, modifier = Modifier.size(48.dp), onClick = { if (group != null) com.xlollx.songport.sync.Scheduler.stopGroup(ctx, group.group.id) else runIds.forEach { SyncState.stop(it) } }) { Icon(Icons.Filled.Stop, stringResource(R.string.sync_stop)) }
                }
            } else if (!small) {
                if (group != null) {
                    // A multi sync: each playlist with its service, how it stands (a tick, its run, or what it lacks) and which way its songs go.
                    Spacer(Modifier.height(12.dp))
                    GroupRoute(group, ink, onOpenTarget = { if (it.target.playlistId != null) onOpenTarget(it) else onOpenGroup(group.group.id) }, onReview = onReview) { onOpenGroup(group.group.id) }
                } else if (restFraction != null && deco != CardDeco.RECORD) {
                    Spacer(Modifier.height(12.dp))
                    // As tall as a multi sync's target row, so the two cards keep one height.
                    Row(Modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                        CoverageMeter(restFraction, barColor, coverage ?: "", Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Text(coverage ?: "", style = MaterialTheme.typography.bodySmall.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = if (onTracks != null) Modifier.clickable(onClick = onTracks) else Modifier)
                    }
                }
                if (!statusOnLogos) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        stateLine(Modifier.weight(1f, fill = false))
                        // Vinyl: no bar, so the count goes at the end of the state's line.
                        if (deco == CardDeco.RECORD && coverage != null && group == null) {
                            Spacer(Modifier.weight(1f))
                            Text(coverage, style = MaterialTheme.typography.bodySmall.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = if (onTracks != null) Modifier.clickable(onClick = onTracks) else Modifier)
                        }
                    }
                }
                // A large card: the last run's figures, each opening what it counts, then the last runs.
                if (large && statsShown) {
                    Spacer(Modifier.height(12.dp))
                    RunFigures(shown!!, ink, onAdded, onRemoved, onNotFound, onTracks, have, ofGroup = group != null, spreads = spreads)
                    val history = groupRuns ?: data.reports.filter { it.jobId == job.id && !it.partial }.sortedBy { it.startedEpoch }.takeLast(10)
                    if (history.size >= 2) {
                        Spacer(Modifier.height(12.dp))
                        val historyLabel = pluralStringResource(R.plurals.stat_history, history.size, history.size, history.count { !it.ok })
                        // Settings › Card style › Past runs: the previews' ten blocks for "bars", the chart, the dots or the words otherwise.
                        val historyStyle = RunHistoryStyle.of(data.settings.runHistoryStyle)
                        if (historyStyle == RunHistoryStyle.BARS) HistoryStrip(history, barColor, historyLabel, square = deco == CardDeco.TILE || deco == CardDeco.WOOD)
                        else RunHistory(history, historyStyle, barColor, historyLabel)
                    }
                } else if (report != null && !statsShown) {
                    // Without the figures (the new look off, or a run that failed): the run in a sentence.
                    Spacer(Modifier.height(4.dp))
                    Text(Notifications.summary(ctx, report), style = MaterialTheme.typography.bodySmall,
                        color = if (report.ok || report.netError != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!report.ok && report.netError == null && !small && communityActive()) {
                        var reportOpen by rememberSaveable { mutableStateOf(false) }
                        TextButton(onClick = { reportOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.community_report)) }
                        if (reportOpen) CommunityDialog(CommunityPage.report(job.id)) { reportOpen = false }
                    }
                }
            }
            if (run == null) DailyResumeNote(data, if (group != null) com.xlollx.songport.shared.Nway.jobsOf(data, group.group.id) else listOf(job))
            // Brani da sistemare a mano: raggiungibili appena la ricerca e' finita, anche mentre la
            // sync sta ancora aggiungendo, e dopo, finche' ne restano. A small card leads there from
            // its "not found" state instead.
            val mine = report?.takeIf { it.jobId == job.id }
            val toFix = mine?.let { it.unmatchedTracks.size + it.reviewTracks.size } ?: 0
            val wideButton = Modifier.fillMaxWidth().let { m -> controls?.let { m.clip(ButtonDefaults.shape).background(it) } ?: m }
            val wideColors = if (controls != null) ButtonDefaults.filledTonalButtonColors(containerColor = Color.Transparent, contentColor = ink ?: Color.Unspecified)
                else ButtonDefaults.filledTonalButtonColors()
            if (toFix > 0 && report != null && !small && job.enabled) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { onReview(report.id) }, modifier = wideButton, colors = wideColors) {
                    Icon(Icons.Filled.Build, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(reviewLabel(mine?.notFoundTracks?.size ?: 0, mine?.reviewTracks?.size ?: 0, mine?.refusedTracks?.size ?: 0))
                }
            }
            // Turned off, it asks for nothing: in that place is the way to turn it on (its figures still open what they count).
            if (!job.enabled && run == null && handed == null && group == null && !small) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { onToggleEnabled(job) }, modifier = wideButton, colors = wideColors) {
                    Icon(Icons.Outlined.PlayCircle, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.bell_turn_on))
                }
            }
            if (handed != null && run == null) ServerCardStatus(handed.serverId, small)
            // A radio sync while it listens: what is on air (or that it waits for Wi-Fi, or what went wrong).
            if (job.radio != null) RadioCardStatus(job)
            if (!small) {
                val lastRun = group?.status?.last ?: job.lastRunEpoch
                val last = if (lastRun > 0) formatDate(lastRun) else stringResource(R.string.last_run_never)
                // When it runs, and when it ran: a clock and one gliding line.
                val scheduleText = (handed?.let { stringResource(R.string.server_runs_there) }
                    ?: job.scheduledOn?.takeIf { !job.enabled }?.let { stringResource(R.string.job_scheduled_on, it) }
                    ?: stringResource(R.string.job_waits_plugin).takeIf { job.enabled && com.xlollx.songport.plugins.PluginNeeds.held(ctx.env, job) }
                    ?: job.radio?.let { radioWindowLabel(ctx, it) } ?: timingLabel(job)) +
                    (if (job.archive) " · " + stringResource(R.string.job_archive_badge) else if (job.mirrorRemovals && job.linkedJobId == null) " · " + stringResource(R.string.editor_mirror) else "") + " · " + last +
                    (report?.ratingsSet?.takeIf { it > 0 }?.let { " · " + pluralStringResource(R.plurals.ratings_set, it, it) } ?: "")
                Spacer(Modifier.height(if (large) 12.dp else 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Schedule, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(scheduleText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (!large) {
                        Spacer(Modifier.width(8.dp))
                        SmallRunButton(isRunning, controls, ink) { haptic(); onRun(job) }
                        OverflowMenu(menu, enabled = !isRunning, container = jobMenuContainer(job.color), iconTint = ink ?: MaterialTheme.colorScheme.onSurfaceVariant, title = title)
                    }
                }
                if (large) {
                    // A large card: Preview (a multi sync: Open group) and Run now, as in the previews, then the menu.
                    Spacer(Modifier.height(12.dp))
                    LargeCardButtons(
                        group = group != null, isRunning = isRunning,
                        onFirst = { if (group != null) onOpenGroup(group.group.id) else onPreview(job) }, onRun = { haptic(); onRun(job) },
                    ) { OverflowMenu(menu, enabled = !isRunning, container = jobMenuContainer(job.color), iconTint = ink ?: MaterialTheme.colorScheme.onSurfaceVariant, title = title) }
                }
            }
        }
    }
}

/**
 * On the card of a sync the day's limit stopped (sync/DailyResume): that it goes on by itself and when, with the way
 * to say no; or, for one that does not, the way to let it. [jobs]: the one sync, or those of a multi sync.
 */
@Composable
private fun DailyResumeNote(data: StoreData, jobs: List<SyncJob>) {
    val states = jobs.mapNotNull { j -> DailyResume.state(data, j)?.let { j.id to it } }
    if (states.isEmpty()) return
    val ctx = LocalContext.current
    val going = states.filter { it.second.on }
    Spacer(Modifier.height(8.dp))
    Text(
        if (going.isNotEmpty()) stringResource(R.string.resume_line, nextRunShort(ctx, going.minOf { it.second.at })) else stringResource(R.string.resume_off_line),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TextButton(
        onClick = { com.xlollx.songport.sync.Scheduler.setResume(ctx, (going.ifEmpty { states }).map { it.first }, on = going.isEmpty()) },
        modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 0.dp),
    ) { Text(stringResource(if (going.isNotEmpty()) R.string.resume_stop else R.string.resume_on)) }
}

/**
 * How a large card's two buttons share their row: the first arrangement whose words are whole, from the
 * previews' equal halves down to the first button as its icon alone. [padding] at each end of a button, in dp.
 */
internal enum class CardButtons(val padding: Int, val icons: Boolean, val firstAsIcon: Boolean) {
    HALVES(24, true, false), OWN_WIDTHS(24, true, false), SNUG(12, true, false), WORDS(12, false, false),
    FIRST_AS_ICON(24, true, true), FIRST_AS_ICON_WORDS(12, false, true);

    /** Whether words [first] and [run] dp wide fit in [width] dp ([firstIcon]: the first button has an icon beside its words). */
    fun fits(width: Float, first: Float, firstIcon: Boolean, run: Float): Boolean {
        val icon = if (icons) ICON else 0
        val b = run + 2 * padding + icon
        val a = if (firstAsIcon) ICON_BUTTON.toFloat() else first + 2 * padding + if (firstIcon) icon else 0
        return if (this == HALVES) maxOf(a, b) <= width / 2 else a + b <= width
    }

    companion object {
        /** A button's icon and the space after it. */
        const val ICON = 24
        const val ICON_BUTTON = 48

        /**
         * The arrangement and which of [runs] (the run button's words, the preferred first) it shows. A shorter
         * wording is taken before a tighter row only in the halves. Nothing fits (a very large text): the last
         * arrangement, whose words go on a second line.
         */
        fun of(width: Float, first: Float, firstIcon: Boolean, runs: List<Float>): Pair<CardButtons, Int> {
            runs.indices.firstOrNull { HALVES.fits(width, first, firstIcon, runs[it]) }?.let { return HALVES to it }
            for (i in runs.indices) entries.firstOrNull { it.fits(width, first, firstIcon, runs[i]) }?.let { return it to i }
            return FIRST_AS_ICON_WORDS to 0
        }
    }
}

/** A large card's row: Preview (a multi sync: Open group) and Run now, as in the previews, then its [menu]. */
@Composable
private fun LargeCardButtons(group: Boolean, isRunning: Boolean, onFirst: () -> Unit, onRun: () -> Unit, menu: @Composable () -> Unit) {
    val runLabel = stringResource(R.string.run_now)
    val first = stringResource(if (group) R.string.nway_open_group else R.string.preview)
    // "Sync now" gives way to a shorter wording where the button is narrow.
    val runs = if (group) listOf(stringResource(R.string.shared_sync_now), stringResource(R.string.shortcut_sync_all_short)) else listOf(runLabel)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    // One dp over: what rounding to whole pixels may take.
    fun wide(text: String) = with(density) { measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toDp().value + 1f }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The menu's button and the two gaps aside.
        val room = maxWidth.value - CardButtons.ICON_BUTTON - 2 * 8
        val (shape, said) = CardButtons.of(room, wide(first), firstIcon = !group, runs.map { wide(it) })
        val padding = PaddingValues(horizontal = shape.padding.dp, vertical = 8.dp)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            val half = if (shape == CardButtons.HALVES) Modifier.weight(1f, fill = false) else Modifier
            if (shape.firstAsIcon) FilledTonalIconButton(onClick = onFirst, enabled = group || !isRunning) {
                Icon(if (group) Icons.Filled.FolderOpen else Icons.Filled.Visibility, first, Modifier.size(20.dp))
            } else FilledTonalButton(onClick = onFirst, enabled = group || !isRunning, modifier = half, contentPadding = padding) {
                if (!group && shape.icons) { Icon(Icons.Filled.Visibility, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                Text(first, maxLines = 1)
            }
            Button(
                onClick = onRun, enabled = !isRunning, contentPadding = padding,
                modifier = (if (shape.firstAsIcon) Modifier.weight(1f, fill = false) else half).semantics { contentDescription = runLabel }.then(if (!isRunning) Modifier.themeAction(ButtonDefaults.shape) else Modifier),
                colors = if (!isRunning) themedButtonColors() else ButtonDefaults.buttonColors(),
            ) {
                if (shape.icons) { Icon(if (group) Icons.Filled.Sync else Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
                val last = shape == CardButtons.FIRST_AS_ICON_WORDS
                Text(runs[said], maxLines = if (last) 2 else 1, softWrap = last, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            menu()
        }
    }
}

/** The run button of a small or medium card: the sync's colour as a gradient on a tonal disc. */
@Composable
private fun SmallRunButton(isRunning: Boolean, controls: Brush?, ink: Color?, onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick, enabled = !isRunning,
        modifier = Modifier.size(40.dp).let { m -> controls?.let { m.clip(CircleShape).background(it, alpha = if (isRunning) 0.4f else 1f) } ?: m },
        colors = if (controls != null) IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Transparent, contentColor = ink ?: Color.Unspecified, disabledContainerColor = Color.Transparent)
        else IconButtonDefaults.filledTonalIconButtonColors(),
    ) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.run_now), Modifier.size(22.dp)) }
}

/** The state's mark at a card's end: its icon in the state's colour (Classic: a chevron); one that acts is a button. */
@Composable
private fun StatusMark(info: CardStatusInfo, tint: Color, chevron: Boolean) {
    val click = info.onClick
    Box(
        Modifier.size(32.dp).clip(CircleShape)
            .then(if (click != null) Modifier.clickable(onClickLabel = info.text, onClick = click) else Modifier)
            .semantics { contentDescription = info.text },
        contentAlignment = Alignment.Center,
    ) {
        when {
            info.live && richMotion() -> Equalizer(tint, 16.dp)
            chevron -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
            else -> Icon(info.icon ?: Icons.Filled.CheckCircle, null, tint = tint, modifier = Modifier.size(20.dp))
        }
    }
}

/** The last run's figures as one quiet line of words, each opening what it counts (the preview's card has no tiles). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RunFigures(
    r: SyncReport, ink: Color?, onAdded: () -> Unit, onRemoved: () -> Unit, onNotFound: () -> Unit, onTracks: (() -> Unit)?,
    size: Int?, ofGroup: Boolean,
    /** A multi sync: its songs and on how many services, rather than one song counted once for each. */
    spreads: RunSpreads? = null,
) {
    @Composable
    fun Figure(value: String, label: String, tint: Color, onClick: (() -> Unit)?) {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 3.dp, vertical = 2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(value, style = MaterialTheme.typography.titleSmall.merge(TabularNumbers), color = tint)
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    @Composable
    fun Spread(text: androidx.compose.ui.text.AnnotatedString, onClick: () -> Unit) = Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 3.dp, vertical = 4.dp),
    )
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (spreads != null && spreads.added.songs > 0) Spread(addedSpread(spreads.added, ink ?: MaterialTheme.colorScheme.primary), onAdded)
        else Figure(if (r.added > 0) "+${r.added}" else "0", stringResource(R.string.stat_added), ink ?: MaterialTheme.colorScheme.primary, onAdded.takeIf { r.added > 0 })
        if (spreads != null && spreads.removed.songs > 0) Spread(removedSpread(spreads.removed, removedTint()), onRemoved)
        else Figure(if (r.removed > 0) "−${r.removed}" else "0", stringResource(R.string.stat_removed), muted, onRemoved.takeIf { r.removed > 0 })
        if (spreads != null && spreads.notFound.songs > 0) Spread(notFoundSpread(spreads.notFound, MaterialTheme.colorScheme.error), onNotFound)
        else Figure("${r.unmatched.size}", stringResource(R.string.stat_not_found), if (r.unmatched.isNotEmpty()) MaterialTheme.colorScheme.error else muted, onNotFound.takeIf { r.unmatched.isNotEmpty() })
        if (size != null) Figure("$size", stringResource(if (ofGroup) R.string.stat_tracks else R.string.stat_in_playlist), muted, onTracks)
    }
}

/** A target at rest whose state says nothing of its songs not found: the chip adds them. */
private val RESTING_OK = setOf(CardStatus.OK, CardStatus.TO_CHECK, CardStatus.EMPTY_SOURCE)

/** A multi sync in one line on its card, with the arrow of its kind; a screen reader hears which playlist does what. */
@Composable
private fun NwayCardLine(members: List<com.xlollx.songport.shared.Nway.Member>, arrow: Boolean, style: androidx.compose.ui.text.TextStyle, lines: Int) {
    val line = nwayLine(members)
    val said = line + ". " + nwaySaid(members)
    Row(Modifier.clearAndSetSemantics { contentDescription = said }, verticalAlignment = Alignment.CenterVertically) {
        if (arrow) {
            Icon(nwayArrow(NwayKind.of(members)), null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
        }
        Text(line, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

/** For the UI tests: the row of a multi sync's playlists on its card. */
internal const val GROUP_ROUTE_TAG = "group-route"

/** How many of a multi sync's playlists its card shows before "+N": two lines of them on a phone 360 dp wide. */
private const val GROUP_ROUTE_MAX = 6

/**
 * A multi sync's playlists on its card, each a chip with its service and a tick, its run's ring or
 * what it lacks, with → before one that only receives and ⇄ between those that update each other.
 * On two lines at most, an arrow always on the line of the chip it leads to.
 */
@Composable
private fun GroupRoute(group: GroupCard, ink: Color?, onOpenTarget: (SyncJob) -> Unit, onReview: (String) -> Unit, onOpenGroup: () -> Unit) {
    val targets = group.status.members.sortedBy { !it.member.main }
    val shown = if (targets.size > GROUP_ROUTE_MAX) targets.take(GROUP_ROUTE_MAX - 1) else targets
    val ctx = LocalContext.current
    val tone = ink ?: MaterialTheme.colorScheme.onSurface
    val chip: @Composable (String, () -> Unit, @Composable () -> Unit) -> Unit = { cd, onClick, content ->
        androidx.compose.material3.Surface(
            onClick = onClick, shape = RoundedCornerShape(50), color = tone.copy(alpha = 0.08f), contentColor = tone,
            border = androidx.compose.foundation.BorderStroke(androidx.compose.ui.unit.Dp.Hairline, tone.copy(alpha = 0.18f)),
            modifier = Modifier.heightIn(min = 32.dp).semantics { contentDescription = cd },
        ) {
            Row(Modifier.padding(start = 4.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        }
    }
    FlowRow(Modifier.testTag(GROUP_ROUTE_TAG), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), maxLines = 2) {
        shown.forEachIndexed { i, m -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // Said by the line above, not once more by every arrow.
            if (i > 0 && (m.member.main || shown[i - 1].member.main)) Icon(if (m.member.main) Icons.Filled.SwapHoriz else Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp), tint = ink ?: MaterialTheme.colorScheme.primary)
            val name = Providers.byId(m.provider)?.label(ctx) ?: m.provider
            val now = group.run?.atWork.orEmpty().any { it.member == m.member }
            val fraction = if (now) group.run?.fraction else null
            val words = when {
                now -> name
                m.notFound > 0 && m.status in RESTING_OK -> name + " · " + toFixText(m.notFound, m.refused, name)
                m.count > 0 && m.status == CardStatus.NOT_FOUND -> name + " · " + toFixText(m.count, m.refusedCount, name)
                m.status == CardStatus.OK -> name + " · " + stringResource(R.string.status_all_ok)
                else -> name
            }
            // A target with songs to fix: its To fix list, not the playlist.
            val fix = (if (m.status == CardStatus.NOT_FOUND) m.report else m.notFoundReport)?.takeIf { (m.count > 0 || m.notFound > 0) && (it.unmatchedTracks.isNotEmpty() || it.reviewTracks.isNotEmpty()) }
            chip(words, { if (fix != null && !now) onReview(fix.id) else onOpenTarget(m.member.down) }) {
                ServiceLogo(Providers.byId(m.provider), 24.dp)
                when {
                    now -> CircularProgressIndicator(progress = { fraction ?: 0f }, modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ink ?: MaterialTheme.colorScheme.primary)
                    (m.count > 0 && m.status == CardStatus.NOT_FOUND) || (m.notFound > 0 && m.status in RESTING_OK) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Filled.Warning, null, Modifier.size(14.dp), tint = Tones.warning())
                        Text("${if (m.status == CardStatus.NOT_FOUND) m.count else m.notFound}", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = Tones.warning(), maxLines = 1)
                    }
                    m.count > 0 -> Text("${m.count}", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), maxLines = 1)
                    m.status == CardStatus.OK -> Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = ink ?: MaterialTheme.colorScheme.primary)
                    else -> Icon(Icons.Filled.Remove, null, Modifier.size(16.dp))
                }
            }
        } }
        if (shown.size < targets.size) chip(stringResource(R.string.nway_open_group), onOpenGroup) {
            Text("+${targets.size - shown.size}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/**
 * On the card of a sync handed over to the user's server: its last run there, as last read (read
 * once when missing), and the way to review what it left.
 */
@Composable
private fun ServerCardStatus(serverId: String, small: Boolean) {
    val ctx = LocalContext.current
    val known by com.xlollx.songport.sync.ServerLink.known.collectAsState()
    LaunchedEffect(serverId) { if (serverId !in known) com.xlollx.songport.sync.ServerLink.refreshSoon(ctx) }
    val s = known[serverId] ?: return
    var reviewing by remember { mutableStateOf<String?>(null) }
    reviewing?.let { ServerReviewSheet(it) { reviewing = null; com.xlollx.songport.sync.ServerLink.refreshSoon(ctx, force = true) } }
    val last = s.last ?: return
    Spacer(Modifier.height(if (small) 6.dp else 8.dp))
    Text(
        if (last.ok) stringResource(R.string.server_last_result, relativeTime(last.started.takeIf { it > 0 } ?: s.lastRun ?: 0), last.added, last.removed)
        else stringResource(R.string.server_last_failed, last.error.orEmpty()),
        style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        color = if (last.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    // The server counts the songs its target refused when added apart from the not found (an older one: none).
    val toFix = last.notFound + last.rejected + last.toCheck
    if (toFix > 0) {
        Spacer(Modifier.height(6.dp))
        FilledTonalButton(onClick = { reviewing = last.id }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Build, null, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(reviewLabel(last.notFound, last.toCheck, last.rejected))
        }
    }
}

/** A card's pill for matches to double-check and nothing not found: "1 to check". */
@Composable
internal fun toCheckText(n: Int): String = pluralStringResource(R.plurals.widget_to_check, n, n)

/**
 * The review button: both counts when there are both, so it adds up with the card's "not found"; with
 * songs the target refused when added ([refused], not among [notFound]) the whole to fix.
 */
@Composable
internal fun reviewLabel(notFound: Int, toCheck: Int, refused: Int = 0): String =
    if (notFound > 0 && toCheck > 0 && refused == 0) stringResource(R.string.review_summary, notFound, toCheck)
    else stringResource(R.string.review_now, notFound + toCheck + refused)

/** The small marks before a sync's name: written by an AI, every Shazam, a radio, starred. */
@Composable
private fun JobMarks(job: SyncJob, ink: Color?, size: androidx.compose.ui.unit.Dp = 16.dp, star: Boolean = true, shared: Boolean = true) {
    // Written by the user's AI: a small spark before the name, and "add tracks" in the menu.
    if (job.aiPrompt != null) {
        Icon(Icons.Filled.AutoAwesome, stringResource(R.string.ai_badge_desc), Modifier.size(size), tint = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.width(4.dp))
    }
    // Every song the user Shazams: Shazam's mark, in the same place.
    if (job.shazam) {
        Icon(ShazamGlyph, stringResource(R.string.shazam_badge_desc), Modifier.size(size), tint = shazamTint())
        Spacer(Modifier.width(4.dp))
    }
    // The songs a radio plays: a radio, tinted like the AI's spark.
    if (job.radio != null) {
        Icon(Icons.Filled.Radio, stringResource(R.string.radio_badge_desc), Modifier.size(size), tint = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.width(4.dp))
    }
    // One half of a shared playlist: a group's mark.
    // Not a multi sync: its row of logos already says it is one, and it is no one else's.
    if (shared && com.xlollx.songport.shared.SharedGroups.sharedSide(job) != null) {
        Icon(Icons.Filled.Groups, stringResource(R.string.shared_badge), Modifier.size(size), tint = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.width(4.dp))
    }
    // Starred: first in the list, and under "Favourites" in the filters.
    if (star && job.favorite) {
        Icon(Icons.Filled.Star, stringResource(R.string.favorite_badge_desc), Modifier.size(size), tint = ink ?: MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.width(4.dp))
    }
}

/**
 * A sync in the minimal view: a small tile in a grid with its services, its name and its status,
 * wearing its colour as its card does, and a button to run it. A tap opens its whole card; held
 * down (and let go without moving) it opens the card's menu, as the "⋮" does.
 */
@Composable
private fun JobTile(
    job: SyncJob, data: StoreData, progress: Progress?, run: SyncState.Run?,
    menuOpen: Boolean, onMenu: (Boolean) -> Unit, canDrag: Boolean, onOpen: () -> Unit,
    onEdit: (SyncJob) -> Unit, onPreview: (SyncJob) -> Unit, onRun: (SyncJob) -> Unit, onDelete: (SyncJob) -> Unit,
    onReview: (String) -> Unit, onOpenLog: () -> Unit, onToggleEnabled: (SyncJob) -> Unit, onMove: (SyncJob, Int, Boolean) -> Unit,
    /** A multi sync: the tile stands for the group, with its name, its services (which one is being synced) and their state. */
    group: GroupCard? = null, onOpenGroup: (String) -> Unit = {},
) = JobMenuHost(job, data, onEdit, onPreview, onDelete, onToggleEnabled, onMove, group, onOpenGroup) { menu ->
    val ctx = LocalContext.current
    val isRunning = run != null
    val report = data.reports.firstOrNull { it.id == job.lastReportId }
    val status = statusInfo(job, report, run, onPreview, onReview, onOpenLog, onRun, group, onOpenGroup)
    val ink = jobInk(job.color)
    val controls = jobControlBrush(job.color)
    val haptic = rememberConfirmHaptic()
    // What the last run changed, until the next one: this phone's run, not a server's.
    val lastBatch = if (group == null) null else remember(data.reports, group.members) { NwayHistory.batches(data.reports, group.members).lastOrNull() }
    val change = if (isRunning || data.handedOver[job.id] != null) null else lastChange(report.takeIf { group == null }, lastBatch, group?.members)
    // With very large text the tile has room for the state's mark and the change, not for the state's words too: the mark says them.
    val crowded = change != null && LocalDensity.current.fontScale > 1.5f
    val name = group?.group?.name ?: job.name.ifBlank { job.source.playlistName }
    val openLabel = stringResource(R.string.tile_open)
    val moreLabel = stringResource(R.string.more_actions)
    Box {
        Card(
            Modifier.fillMaxWidth().classicLift(MaterialTheme.shapes.large).testTag(JOB_TILE_TAG)
                // Held down: with a whole list a hold is the start of a drag (the menu opens if the tile is let go
                // where it was); with a filter on nothing is dragged, and the hold opens the menu at once.
                .then(
                    if (canDrag) Modifier.clickable(onClickLabel = openLabel, onClick = onOpen)
                    else Modifier.combinedClickable(onClickLabel = openLabel, onClick = onOpen, onLongClickLabel = moreLabel, onLongClick = { haptic(); onMenu(true) }),
                )
                .semantics { customActions = listOf(CustomAccessibilityAction(moreLabel) { onMenu(true); true }) },
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = jobContainer(job.color)),
        ) {
            // A multi sync: its source and its first target.
            val src = Providers.byId(group?.sourceProvider ?: job.via ?: job.source.provider)
            val dst = Providers.byId(group?.targetProvider ?: job.target.provider)
            val accent = jobAccent(job.color)
            val deco = LocalThemeStyle.cardDeco
            val bandStyle = CardAccent.CLASSIC
            val band = accent.takeIf { deco == CardDeco.SATIN }
            // Three fixed bands, at the same height on every tile: the services and the run button on top,
            // the name (two lines kept, so a short one leaves the space under it, never above), then the status
            // and the next run. The text keeps clear of the edge and of the colour's band.
            Column(
                Modifier.syncSurface(job.color, plate = true)
                    .cardAccent(bandStyle, band, tile = true)
                    .padding(start = bandStyle.startPadding(18.dp, band), end = 12.dp, top = 12.dp, bottom = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // A multi sync: its services overlapping, three circles at most (two and "+N"), a little
                    // smaller past two so that they fit beside the button; the one being synced wears a ring.
                    if (deco == CardDeco.RECORD) RecordDisc(
                        if (job.enabled && report != null && !report.ok && report.netError == null) MaterialTheme.colorScheme.error else accent ?: MaterialTheme.colorScheme.primary,
                        if (isRunning) progress?.percent?.let { it / 100f }
                        else report?.coverage?.fraction,
                        size = 34.dp, source = src, target = dst, dim = run == SyncState.Run.PAUSED, running = isRunning, targets = group?.members?.drop(1)?.map { Providers.byId(it.playlist.provider) }.orEmpty(),
                    )
                    else if (deco == CardDeco.TILE) IconTile(job.color, dst, 30.dp, multi = group != null, source = src, targets = group?.members?.drop(1)?.map { Providers.byId(it.playlist.provider) }.orEmpty())
                    else if (group != null) GroupLogos(group.members, group.run, if (group.members.size > 2) 24.dp else 28.dp, max = 2, modifier = Modifier.height(30.dp))
                    else Box(Modifier.width(46.dp).height(30.dp)) {
                        ProviderBadge(src, 28.dp, accountRing(src?.id))
                        Box(Modifier.align(Alignment.CenterEnd)) { ProviderBadge(dst, 28.dp, accountRing(dst?.id)) }
                    }
                    // A multi sync: one way, or its playlists update each other.
                    if (group != null) Icon(nwayArrow(NwayKind.of(group.members)), nwayLine(group.members), Modifier.padding(start = 4.dp).size(16.dp), tint = ink ?: MaterialTheme.colorScheme.onSurfaceVariant)
                    // The sync's marks (a shared playlist, a radio…) beside its services, so the name,
                    // the status and the next run all start on the same edge.
                    Spacer(Modifier.width(6.dp))
                    JobMarks(job, ink, size = 16.dp, star = false, shared = group == null)
                    Spacer(Modifier.weight(1f))
                    // Running: the tile says how far it is; the button would only be greyed.
                    FilledTonalIconButton(
                        onClick = { haptic(); onRun(job) }, enabled = !isRunning,
                        modifier = Modifier.size(48.dp).padding(4.dp).let { m -> controls?.let { m.clip(CircleShape).background(it, alpha = if (isRunning) 0.4f else 1f) } ?: m },
                        colors = if (controls != null) IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Transparent, contentColor = ink ?: Color.Unspecified, disabledContainerColor = Color.Transparent,
                        ) else IconButtonDefaults.filledTonalIconButtonColors(),
                    ) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.run_now), Modifier.size(20.dp)) }
                }
                Spacer(Modifier.height(10.dp))
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(toneBackground(status.tone)), contentAlignment = Alignment.Center) {
                        if (status.live && richMotion()) Equalizer(toneContent(status.tone), 10.dp)
                        else Icon(status.icon ?: Icons.Filled.Info, if (crowded) status.text else null, tint = toneContent(status.tone), modifier = Modifier.size(11.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    val pct = progress?.percent
                    // A long status ("Waiting for internet") glides rather than being cut.
                    if (!crowded) Text(
                        // A multi sync says which service, where the run stands and its step, in this one line
                        // ("TIDAL · 3 of 6 · Reading target playlist…"): the tile keeps the height of any other.
                        status.text + (if (isRunning && pct != null && group == null) " · $pct%" else "") +
                            (group?.run?.progress?.takeIf { status.live }?.let { " · " + progressText(it) } ?: ""),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    change?.let { LastChangeText(it, ink ?: addedTint(), MaterialTheme.typography.labelMedium, after = !crowded) }
                }
                // When it runs next, in short: only for a sync that runs by itself.
                // Already due (late, about to start): nothing to say.
                val next = remember(job, data.dailyResume, isRunning) { if (isRunning) null else System.currentTimeMillis().let { now -> DailyResume.nextRun(data, job, now)?.takeIf { it > now } } }
                // One line kept for every tile, so the tiles of a row are as tall as each other:
                // the progress while it runs, else when it runs next, else nothing.
                Spacer(Modifier.height(4.dp))
                // A starred sync shows its star in the tile's bottom corner.
                Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Text(
                        if (!isRunning && next != null && job.radio == null) stringResource(R.string.tile_next_run, nextRunShort(ctx, next)) else "",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, minLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    // A multi sync at work: the bar with the small logo of the service being synced, as tall as the line.
                    if (group?.run != null) {
                        val line = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }.coerceAtMost(16.dp)
                        GroupWorkBar(group.run, Modifier.fillMaxWidth().height(line).padding(end = 6.dp), logo = line)
                    } else if (isRunning) {
                        val pct = progress?.percent
                        WorkBar(pct?.let { p -> { p / 100f } }, Modifier.fillMaxWidth().padding(end = 6.dp), color = jobAccent(job.color) ?: MaterialTheme.colorScheme.primary)
                    }
                }
                if (job.favorite) Icon(Icons.Filled.Star, stringResource(R.string.favorite_badge_desc), Modifier.size(16.dp), tint = ink ?: MaterialTheme.colorScheme.tertiary)
                }
            }
        }
        // A multi sync's menu opens while it runs too, as at rest: Select works, Edit and Preview wait for the run
        // (JobMenuHost). One of its services' live view alone would not be the group's.
        OverflowDropdown(menuOpen && (!isRunning || group != null), { onMenu(false) }, menu, jobMenuContainer(job.color), ink ?: MaterialTheme.colorScheme.onSurfaceVariant, name)
        // While a classic sync runs the menu stays shut, as on the card: a hold shows the run live instead (it did nothing before).
        if (menuOpen && isRunning && group == null) LiveSheet(job) { onMenu(false) }
        // The run ending under the live view closes it, rather than turning it into the menu.
        LaunchedEffect(isRunning) { if (!isRunning && menuOpen && group == null) onMenu(false) }
    }
}

/** When a sync runs next, short: the time today, else the day and the time ("Sat 09:00"). */
internal fun nextRunShort(ctx: android.content.Context, at: Long): String {
    val today = DateUtils.isToday(at)
    return DateUtils.formatDateTime(
        ctx, at,
        DateUtils.FORMAT_SHOW_TIME or (if (today) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY),
    )
}

/** The "Select syncs" button of the row under the header (for the UI tests). */
const val SELECT_SYNCS_TAG = "select-syncs"

/** The tiles of the minimal view (for the UI tests). */
const val JOB_TILE_TAG = "job-tile"

/** A sync's card (for the UI tests). */
const val JOB_CARD_TAG = "job-card"

/** For the UI tests: the sync editor's Two-way switch. */
const val EDITOR_TWO_WAY_TAG = "editor-two-way"

/** The pinned Sync-all pill's background and where it ends (for the UI tests); the fade under it, inside a card's padding. */
const val RUN_ALL_BAND_TAG = "run-all-band"
val PILL_FADE = 10.dp

/** The sync list's padding at each side. */
private val LIST_SIDE = 16.dp

/** "3 days ago", "5 min ago": how long since [epoch], in the user's language. */
internal fun relativeTime(epoch: Long, now: Long = System.currentTimeMillis()): String =
    DateUtils.getRelativeTimeSpanString(epoch, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()

/** The still, greyed bar of a paused card (for the UI tests). */
internal const val PAUSED_BAR_TAG = "paused-bar"

/** A status pill that leads somewhere: the warning icon, and a tap target as tall as a button. */
@Composable
private fun ActionPill(text: String, tone: Tone, icon: ImageVector = Icons.Filled.Warning, onClick: () -> Unit) {
    StatusPill(
        text, tone, icon,
        Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick),
    )
}

/**
 * The original sync of [job]'s two-way pair when [job] is the "↔" half the editor made, else null.
 * Pairs saved before the [SyncJob.twin] flag are told apart by the name the editor gave the twin.
 */
fun twinOriginal(job: SyncJob, jobs: List<SyncJob>): SyncJob? {
    val other = job.linkedJobId?.let { id -> jobs.firstOrNull { it.id == id } } ?: return null
    if (other.twin) return null
    return other.takeIf { job.twin || job.name == other.name + " ↔" }
}

/** Live view of a running sync: what was searched, found, taken from the cache or not found. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveSheet(job: SyncJob, onReview: (String) -> Unit = {}, onRun: (SyncJob) -> Unit = {}, onDismiss: () -> Unit) {
    if (com.xlollx.songport.Features.v2) { LiveSheet2(job, onReview, onRun, onDismiss); return }
    val all by SyncState.items.collectAsState()
    val running by SyncState.running.collectAsState()
    val items = all[job.id].orEmpty()
    val progress = running[job.id]
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.live_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                HelpButton(Helps.cached)
            }
            Text(progressText(progress), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Why the menu did not open: a hold on a running sync lands here (11/11 report).
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp).padding(top = 1.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.live_menu_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            if (items.isEmpty()) Text(stringResource(R.string.live_empty), style = MaterialTheme.typography.bodyMedium)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(items.size) { i ->
                    val it = items[i]
                    Row(verticalAlignment = Alignment.Top) {
                        val (icon, tint) = when (it.outcome) {
                            SyncState.Outcome.FOUND -> Icons.Filled.CheckCircle to Tones.onSuccessContainer()
                            SyncState.Outcome.CACHED -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.onSurfaceVariant
                            SyncState.Outcome.NOT_FOUND -> Icons.Filled.Warning to MaterialTheme.colorScheme.error
                            SyncState.Outcome.ADDED -> Icons.Filled.CheckCircle to Tones.onSuccessContainer()
                            SyncState.Outcome.ADD_FAILED -> Icons.Filled.Warning to MaterialTheme.colorScheme.error
                            SyncState.Outcome.REMOVED -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 1.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(it.source, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when (it.outcome) {
                                    SyncState.Outcome.FOUND -> stringResource(R.string.live_found, it.result ?: "")
                                    SyncState.Outcome.CACHED -> stringResource(R.string.live_cached, it.result ?: "")
                                    SyncState.Outcome.NOT_FOUND -> stringResource(R.string.live_not_found)
                                    SyncState.Outcome.ADDED -> stringResource(R.string.live_added)
                                    SyncState.Outcome.ADD_FAILED -> stringResource(R.string.live_add_failed, it.result ?: "")
                                    SyncState.Outcome.REMOVED -> stringResource(R.string.live_removed)
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** What the 1.18 sheet's chips filter by. */
private enum class LiveFilter { ADDED, FOUND, REVIEW, NOT_FOUND, REMOVED }

private fun liveFilterOf(it: SyncState.LiveItem): LiveFilter = when {
    it.uncertain -> LiveFilter.REVIEW
    it.outcome == SyncState.Outcome.ADDED -> LiveFilter.ADDED
    it.outcome == SyncState.Outcome.REMOVED -> LiveFilter.REMOVED
    it.outcome == SyncState.Outcome.NOT_FOUND || it.outcome == SyncState.Outcome.ADD_FAILED -> LiveFilter.NOT_FOUND
    else -> LiveFilter.FOUND
}

/**
 * 1.18's "Sync activity": the sync's name and services, a wave bar with the share done and the time
 * left, figures that filter the list, the song being looked for with its cover, short rows (the
 * problems first, "Found:" only when it reads otherwise), the explanations behind "?", and at the
 * end what the run did, with Review and Try again.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LiveSheet2(job: SyncJob, onReview: (String) -> Unit, onRun: (SyncJob) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val all by SyncState.items.collectAsState()
    val running by SyncState.running.collectAsState()
    val data by store.state.collectAsState()
    val isRunning = running.containsKey(job.id)
    val items = all[job.id].orEmpty()
    val progress = running[job.id]
    var filter by rememberSaveable(job.id) { mutableStateOf<LiveFilter?>(null) }
    var info by rememberSaveable { mutableStateOf(false) }
    val src = Providers.byId(job.source.provider)
    val dst = Providers.byId(job.target.provider)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(job.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ServiceLogo(src, 18.dp, ring = accountRing(src?.id))
                        Text("→", color = muted, style = MaterialTheme.typography.bodySmall)
                        ServiceLogo(dst, 18.dp, ring = accountRing(dst?.id))
                        Text(
                            listOf(src?.displayName ?: job.source.provider, dst?.displayName ?: job.target.provider).joinToString(" → ") { com.xlollx.songport.sync.Wrapped.brandName(it) },
                            style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { info = !info }) {
                    Icon(Icons.AutoMirrored.Filled.HelpOutline, stringResource(R.string.live_help))
                }
            }
            if (info) androidx.compose.material3.Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.live_info), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    if (isRunning) Text(stringResource(R.string.live_menu_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            if (isRunning) {
                LiveProgress(progress)
                LiveChips(items.groupingBy { liveFilterOf(it) }.eachCount(), filter) { filter = if (filter == it) null else it }
                items.firstOrNull()?.let { now ->
                    androidx.compose.material3.Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            now.track?.let { TrackCover(it, job.source.provider, 44.dp) }
                                ?: Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(now.track?.title ?: now.source, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(now.track?.artists?.firstOrNull(), progressText(progress)).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (richMotion()) Equalizer(MaterialTheme.colorScheme.primary, 16.dp)
                        }
                    }
                }
                if (items.isEmpty()) Text(stringResource(R.string.live_empty), style = MaterialTheme.typography.bodyMedium)
                // The problems first: what is not found or to review is what the user may act on.
                val order = listOf(LiveFilter.NOT_FOUND, LiveFilter.REVIEW, LiveFilter.ADDED, LiveFilter.FOUND, LiveFilter.REMOVED)
                val shown = items.filter { filter == null || liveFilterOf(it) == filter }.sortedBy { order.indexOf(liveFilterOf(it)) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(shown.size) { i ->
                        val it = shown[i]
                        val group = liveFilterOf(it)
                        if (filter == null && (i == 0 || liveFilterOf(shown[i - 1]) != group))
                            Text(liveFilterLabel(group), style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        LiveRow(it, group)
                    }
                }
            } else {
                // The run is over: what it did, and the two ways on.
                val report = data.reports.firstOrNull { it.jobId == job.id && !it.partial && !it.stopped }
                if (report == null) Text(stringResource(R.string.live_empty), style = MaterialTheme.typography.bodyMedium)
                else LiveSummary(job, report, onReview = { onDismiss(); onReview(report.id) }, onRetry = {
                    store.forgetMisses(job, report.notFoundTracks.map { it.id })
                    onDismiss(); onRun(job)
                })
            }
        }
    }
}

@Composable
private fun liveFilterLabel(f: LiveFilter): String = stringResource(
    when (f) {
        LiveFilter.ADDED -> R.string.nf_added
        LiveFilter.FOUND -> R.string.live_chip_found
        LiveFilter.REVIEW -> R.string.nf_review
        LiveFilter.NOT_FOUND -> R.string.nf_unmatched
        LiveFilter.REMOVED -> R.string.nf_removed
    },
)

@Composable
private fun liveFilterTint(f: LiveFilter): Color = when (f) {
    LiveFilter.ADDED, LiveFilter.FOUND -> Tones.onSuccessContainer()
    LiveFilter.REVIEW -> MaterialTheme.colorScheme.tertiary
    LiveFilter.NOT_FOUND -> MaterialTheme.colorScheme.error
    LiveFilter.REMOVED -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** The wave bar with the share done and, while matching, about how long is left. */
@Composable
private fun LiveProgress(p: Progress?) {
    val pct = p?.percent
    // The time left from the pace so far: measured from when the sheet first saw a share.
    val seen = remember { mutableStateOf<Pair<Long, Int>?>(null) }
    if (pct != null && seen.value == null) seen.value = System.currentTimeMillis() to pct
    val eta = seen.value?.let { (at, from) ->
        val done = (pct ?: 0) - from
        if (done < 3) null else ((System.currentTimeMillis() - at) * (100 - (pct ?: 0)) / done / 60_000L)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(pct?.let { "$it%" } ?: progressText(p), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            eta?.let {
                Text(
                    if (it < 1) stringResource(R.string.nf_under_minute) else stringResource(R.string.live_eta, it),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        WorkBar(pct?.let { v -> { v / 100f } }, Modifier.fillMaxWidth())
    }
}

/** The figures as chips: a tap shows only those songs, a second tap all of them again. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LiveChips(counts: Map<LiveFilter, Int>, selected: LiveFilter?, onPick: (LiveFilter) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LiveFilter.entries.filter { (counts[it] ?: 0) > 0 }.forEach { f ->
            FilterChip(
                selected = selected == f, onClick = { onPick(f) },
                label = { Text("${liveFilterLabel(f)} ${counts[f]}") },
                leadingIcon = { Box(Modifier.size(8.dp).clip(CircleShape).background(liveFilterTint(f))) },
            )
        }
    }
}

@Composable
private fun LiveRow(it: SyncState.LiveItem, group: LiveFilter) {
    val whole = rememberWholeText(it.source)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().wholeText(whole).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = when (group) {
            LiveFilter.NOT_FOUND -> Icons.Filled.Warning
            LiveFilter.REVIEW -> Icons.Filled.Info
            else -> Icons.Filled.CheckCircle
        }
        Icon(icon, null, tint = liveFilterTint(group), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            CutText(it.source, whole, style = MaterialTheme.typography.bodyMedium)
            // "Found:" only when it reads otherwise: the same title twice says nothing.
            val second = when {
                it.outcome == SyncState.Outcome.ADD_FAILED -> stringResource(R.string.live_add_failed, it.result ?: "")
                it.differs && (it.outcome == SyncState.Outcome.FOUND || it.outcome == SyncState.Outcome.CACHED) -> stringResource(R.string.live_found, it.result ?: "")
                else -> null
            }
            second?.let { t -> CutText(t, whole, style = MaterialTheme.typography.bodySmall, color = muted) }
        }
    }
}

/** The end of the run in the sheet: done or stopped, the figures, the songs not found, Review and Try again. */
@Composable
private fun LiveSummary(job: SyncJob, r: SyncReport, onReview: () -> Unit, onRetry: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusMark(if (r.ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, if (r.ok) Tone.Ok else Tone.Error)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (r.ok) stringResource(R.string.live_done_title, job.name) else stringResource(R.string.nf_title_failed, job.name),
                style = MaterialTheme.typography.titleMedium,
            )
            val minutes = r.durationMs / 60_000
            Text(
                listOf(relativeTime(r.startedEpoch), if (minutes < 1) stringResource(R.string.nf_under_minute) else stringResource(R.string.nf_minutes, minutes)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
        }
    }
    r.error?.let { Text(com.xlollx.songport.notify.Notify.errorText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    // The songs the target refused when added are no "not found": listed apart, with its answer.
    val notFound = r.notFoundTracks
    val refused = r.refusedTracks
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            "+${r.added}" to R.string.nf_added, "${r.reviewTracks.size}" to R.string.nf_review,
            "${notFound.size}" to R.string.nf_unmatched, "−${r.removed}" to R.string.nf_removed,
        ).forEach { (n, label) -> Stat(n, stringResource(label), Modifier.weight(1f)) }
    }
    if (r.ratingsSet > 0) Text(pluralStringResource(R.plurals.ratings_set, r.ratingsSet, r.ratingsSet), style = MaterialTheme.typography.bodySmall, color = muted)
    if (notFound.isNotEmpty()) {
        Text(stringResource(R.string.nf_unmatched), style = MaterialTheme.typography.labelSmall, color = muted)
        Column {
            notFound.take(8).forEach { t ->
                LiveRow(SyncState.LiveItem(listOfNotNull(t.artists.firstOrNull(), t.title).joinToString(" – "), null, SyncState.Outcome.NOT_FOUND, t), LiveFilter.NOT_FOUND)
            }
            if (notFound.size > 8) Text(stringResource(R.string.nf_and_more, notFound.size - 8), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
    if (refused.isNotEmpty()) {
        val service = nwayService(job.target.provider)
        Text(stringResource(R.string.review_section_refused, service, refused.size), style = MaterialTheme.typography.labelSmall, color = muted)
        Column {
            refused.take(8).forEach { t ->
                val whole = rememberWholeText(t.id)
                CutText(listOfNotNull(t.artists.firstOrNull(), t.title).joinToString(" – "), whole, Modifier.fillMaxWidth().wholeText(whole), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.review_refused_reason, service, r.rejected[t.id].orEmpty()), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (refused.size > 8) Text(stringResource(R.string.nf_and_more, refused.size - 8), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
    val toReview = r.reviewTracks.size + r.unmatchedTracks.size
    if (toReview > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Searched again: the songs not found; one the target refused was found, and is added again by any run.
        if (notFound.isNotEmpty()) OutlinedButton(onClick = onRetry, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.live_retry_n, notFound.size), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(onClick = onReview, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.live_review_n, toReview), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun progressText(p: Progress?): String = when (p?.step) {
    null -> stringResource(R.string.running)
    Progress.Step.FETCH_SOURCE -> stringResource(R.string.progress_fetch_source)
    Progress.Step.CREATE_TARGET -> stringResource(R.string.progress_create_target)
    Progress.Step.FETCH_TARGET -> stringResource(R.string.progress_fetch_target)
    Progress.Step.MATCHING -> stringResource(R.string.progress_matching, p?.done ?: 0, p?.total ?: 0) + (p?.label?.let { " · $it" } ?: "")
    Progress.Step.WAITING -> stringResource(R.string.progress_waiting, ((p?.total ?: 0) - (p?.done ?: 0)).coerceAtLeast(0))
    Progress.Step.NETWORK_RETRY -> stringResource(R.string.progress_network_retry, p?.label.orEmpty(), ((p?.total ?: 0) - (p?.done ?: 0)).coerceAtLeast(0), p?.attempt ?: 0, p?.attempts ?: 0)
    Progress.Step.ADDING -> stringResource(R.string.progress_adding, p?.total ?: 0) + (p?.label?.let { " · $it" } ?: "")
    Progress.Step.REMOVING -> stringResource(R.string.progress_removing, p?.total ?: 0) + (p?.label?.let { " · $it" } ?: "")
    Progress.Step.BACKUP -> stringResource(R.string.tools_progress_backup, p?.done ?: 0, p?.total ?: 0)
    Progress.Step.DEDUPE -> stringResource(R.string.tools_progress_dedupe, p?.done ?: 0, p?.total ?: 0)
    Progress.Step.ORDERING -> stringResource(R.string.unplayable_step_move)
    Progress.Step.HELD -> stringResource(R.string.unplayable_step_held)
}

// ---------------------------------------------------------------------------------------------
// Editor
// ---------------------------------------------------------------------------------------------

private sealed class Loaded {
    object Loading : Loaded()
    data class Ok(val items: List<Playlist>) : Loaded()
    /** [network]: the connection failed, not the service: the picker says it calmly and loads again once online. */
    data class Failed(val message: String, val network: Boolean = false) : Loaded()
}

/** A playlist in the saved instance state, as JSON. */
internal val PlaylistSaver = androidx.compose.runtime.saveable.Saver<Playlist?, String>(
    save = { it?.let { p -> com.xlollx.songport.net.json.encodeToString(Playlist.serializer(), p) } },
    restore = { runCatching { com.xlollx.songport.net.json.decodeFromString(Playlist.serializer(), it) }.getOrNull() },
)

/** The editions of an album a sync may prefer, and on YouTube the song or its video, with their names ([com.xlollx.songport.sync.SameSong]). */
@Composable internal fun editionChoices() = listOf(
    com.xlollx.songport.model.MatchPolicy.ANY to stringResource(R.string.edition_any), com.xlollx.songport.model.MatchPolicy.ORIGINAL to stringResource(R.string.edition_original),
    com.xlollx.songport.model.MatchPolicy.DELUXE to stringResource(R.string.edition_deluxe),
)
@Composable internal fun mediaChoices() = listOf(
    com.xlollx.songport.model.MatchPolicy.ANY to stringResource(R.string.edition_any), com.xlollx.songport.model.MatchPolicy.SONG to stringResource(R.string.media_song),
    com.xlollx.songport.model.MatchPolicy.VIDEO to stringResource(R.string.media_video),
)

/** One of those choices in a sync's editor: "As in Settings" (null, with what that is now), then [choices]. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PreferredChips(title: Int, about: Int, choices: List<Pair<String, String>>, chosen: String?, inSettings: String, onChoose: (String?) -> Unit) {
    HelpLabel(stringResource(title)) { }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val now = choices.firstOrNull { it.first == inSettings } ?: choices.first()
        (listOf<Pair<String?, String>>(null to stringResource(R.string.choice_as_settings, now.second)) + choices).forEach { (v, text) ->
            FilterChip(selected = chosen == v, onClick = { onChoose(v) }, label = { Text(text) }, modifier = Modifier.testTag("preferred_${v ?: "settings"}"))
        }
    }
    Text(stringResource(about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The matching rules in the saved instance state, as JSON. */
private val PolicySaver = androidx.compose.runtime.saveable.Saver<com.xlollx.songport.model.MatchPolicy, String>(
    save = { com.xlollx.songport.net.json.encodeToString(com.xlollx.songport.model.MatchPolicy.serializer(), it) },
    restore = { runCatching { com.xlollx.songport.net.json.decodeFromString(com.xlollx.songport.model.MatchPolicy.serializer(), it) }.getOrNull() },
)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SyncEditorScreen(
    job: SyncJob, onCancel: () -> Unit,
    /**
     * To Accounts to connect a service, for the [EditorReturn.Side] the user was choosing (null: asked from the page). What the
     * editor holds goes with it and it is shown again, as left, once the service is signed in (MainActivity, EditorReturn).
     */
    onConnectService: (EditorReturn.Side?) -> Unit = {}, twinName: String? = null,
    /** A service picked in "Which service?" (the Connect tile): Accounts takes it from there, to name and sign in. */
    onAddService: (MusicProvider, EditorReturn.Side) -> Unit = { _, side -> onConnectService(side) },
    /** Back from that trip: the service signed in meanwhile, to pick up once ([onArrivalTaken] says it was). */
    arrival: EditorReturn.Arrival? = null, onArrivalTaken: () -> Unit = {},
    /** The page of a new sync, with the switch to a multi sync at its top ([NewSyncScreen]); null: this kind alone. */
    kinds: NewSyncKinds? = null,
    onSave: (SyncJob, SyncJob?) -> Unit,
) {
    val ctx = LocalContext.current
    val saveHaptic = rememberConfirmHaptic()
    val isNew = job.name.isEmpty()
    // Solo i connettori aggiunti nella scheda Account: uno tolto di li' non deve piu' essere
    // scegliibile, anche se il token o la sessione nell'app plugin sono ancora validi. I servizi gia'
    // usati dal job che si sta modificando restano nell'elenco per non cambiarlo di nascosto.
    // Who is signed in, from the answers read in the background (Connections), asked once for a new sync's
    // page: its switch asks no connector again. Kept with the list, so the count below needs no call.
    val signedIn = kinds?.signedIn ?: remember { Connections.connected(ctx.env) }
    val available = remember(signedIn) {
        (signedIn + listOfNotNull(Providers.byId(job.source.provider), Providers.byId(job.target.provider))).distinctBy { it.id }
    }

    // Saved, so a rotation or a fold keeps what was chosen (the job itself travels as JSON).
    var name by rememberSaveable { mutableStateOf(job.name) }
    var srcProvider by rememberSaveable { mutableStateOf(job.source.provider.ifEmpty { available.firstOrNull { !com.xlollx.songport.sync.RadioConnectors.isRadio(it.id) && it.id != com.xlollx.songport.sync.RadioConnectors.SHAZAM }?.id ?: "" }) }
    var srcPlaylist by rememberSaveable(stateSaver = PlaylistSaver) { mutableStateOf<Playlist?>(job.source.playlistId?.let { Playlist(it, job.source.playlistName) }) }
    // A pasted link is a source of its own: the field stays, the service's playlist list does not.
    var linkMode by rememberSaveable { mutableStateOf(job.source.link != null) }
    var linkText by rememberSaveable { mutableStateOf(job.source.link ?: "") }
    // A link typed in a service's search is another service's (#163): the link's field takes it and reads it at once.
    val linkNow = remember { mutableStateOf(false) }
    // Every song the user Shazams: the source is the playlist the Shazam app fills on Spotify or
    // Apple Music, looked up among the connected accounts instead of picked from a list.
    var shazamMode by rememberSaveable { mutableStateOf(job.shazam) }
    var shazamLookup by remember { mutableStateOf<ShazamLookup>(ShazamLookup.Looking) }
    var shazamTry by remember { mutableIntStateOf(0) }
    // Written by the AI: the source is the AI's own list, kept in a file; nothing to pick.
    val aiSource = job.aiPrompt != null && job.source.provider == com.xlollx.songport.providers.LocalFilesProvider.id
    // The songs a radio plays: the station, its days and hours. The source, a File playlist, is made on saving.
    var radioMode by rememberSaveable { mutableStateOf(job.radio != null) }
    var radioStation by rememberSaveable { mutableStateOf(job.radio?.station ?: "") }
    var radioStream by rememberSaveable { mutableStateOf(job.radio?.stream ?: "") }
    var radioHome by rememberSaveable { mutableStateOf(job.radio?.homepage ?: "") }
    // As "1,2,3": a list of days kept across a rotation.
    var radioDays by rememberSaveable { mutableStateOf((job.radio?.days ?: (1..7).toList()).joinToString(",")) }
    var radioStart by rememberSaveable { mutableIntStateOf(job.radio?.startMinute ?: RADIO_DEFAULT_START) }
    var radioEnd by rememberSaveable { mutableIntStateOf(job.radio?.endMinute ?: RADIO_DEFAULT_END) }
    var radioSaving by remember { mutableStateOf(false) }
    // The radio connector (one per station, Accounts) the sync listens through.
    var radioVia by rememberSaveable { mutableStateOf(job.via?.takeIf { com.xlollx.songport.sync.RadioConnectors.isRadio(it) }) }
    val radioName = radioStation.trim().takeIf { radioMode && it.isNotEmpty() }?.let { stringResource(R.string.radio_sync_name, it) }
    val editorScope = rememberCoroutineScope()
    // With a single service there is nowhere else to write to: a file on the phone always is, so a
    // first sync is possible before a second service is connected.
    val writers = available.filter { it.canWrite }
    val writable = writers.let { w ->
        if (w.size < 2 && w.none { it.id == com.xlollx.songport.providers.LocalFilesProvider.id }) w + com.xlollx.songport.providers.LocalFilesProvider else w
    }
    val loginServices = remember(signedIn) { signedIn.count { it.requiresAuth } }
    // A new sync with no target given starts with none: the user chooses where it writes (owner
    // 12/11, "the target is always already filled in"). Filled in only where there is no choice to
    // make: a single place to write to, or the File kept inside Trackhop beside a single service.
    val onlyTarget = when {
        writable.size == 1 -> writable[0].id
        writable.size > writers.size -> com.xlollx.songport.providers.LocalFilesProvider.id
        else -> ""
    }
    var dstProvider by rememberSaveable { mutableStateOf(job.target.provider.ifEmpty { onlyTarget }) }
    var createNew by rememberSaveable { mutableStateOf(job.target.playlistId == null) }
    var dstPlaylist by rememberSaveable(stateSaver = PlaylistSaver) { mutableStateOf<Playlist?>(job.target.playlistId?.let { Playlist(it, job.target.playlistName) }) }
    var newName by rememberSaveable { mutableStateOf(if (job.target.playlistId == null) job.target.playlistName else "") }
    // A new Shazam sync checks every hour: a song Shazamed in the morning is there by lunch.
    var schedule by rememberSaveable { mutableStateOf(if (isNew && job.shazam) Schedule.HOURLY else job.schedule) }
    // The timing (sync/Timing): how often, at what time, on which days.
    var everyM by rememberSaveable { mutableStateOf(if (isNew && job.shazam) 60 else com.xlollx.songport.sync.Timing.interval(job)) }
    var atStr by rememberSaveable { mutableStateOf(job.at ?: "09:00") }
    var daysCsv by rememberSaveable { mutableStateOf((job.days.ifEmpty { listOfNotNull(legacyWeeklyDay(job) ?: java.time.LocalDate.now().dayOfWeek.value.takeIf { !isNew && com.xlollx.songport.sync.Timing.interval(job) >= 10080 }) }).joinToString(",")) }
    // The saved schedule this sync is linked to (Settings › Schedules), and which of "Saved schedules | Set by hand" is shown.
    var scheduleId by rememberSaveable { mutableStateOf(job.scheduleId) }
    // A new sync opens on the saved schedules once there are some (none picked: manual, as a new sync always was).
    var scheduleSaved by rememberSaveable { mutableStateOf(job.scheduleId != null || (isNew && !job.shazam && Store.get(ctx).data.settings.savedSchedules.isNotEmpty())) }
    var mirror by rememberSaveable { mutableStateOf(job.mirrorRemovals) }
    var keepOrder by rememberSaveable { mutableStateOf(job.keepOrder) }
    var follows by rememberSaveable { mutableStateOf(job.followsChanges) }
    // Keep every track (an archive): never removes, adds only what is new; Mirror, its "changes by
    // itself" and the order are then out of the question, and hidden.
    var archive by rememberSaveable { mutableStateOf(job.archive) }
    // A source named before its id is known (an idea: "Discover Weekly"): picked from the list once it loads.
    var pickByName by rememberSaveable { mutableStateOf(job.source.playlistId == null && job.source.playlistName.isNotBlank()) }
    var wifiOnly by rememberSaveable { mutableStateOf(job.wifiOnly) }
    var enabled by rememberSaveable { mutableStateOf(job.enabled) }
    // What the colour picker holds: a ready colour, a saved label, or a colour of the user's own.
    var color by rememberSaveable { mutableStateOf(job.label ?: job.color) }
    val storeNow = remember { Store.get(ctx).data }
    var tagDraft by rememberSaveable(stateSaver = TagDraftSaver) { mutableStateOf(TagDraft(job.tags.toList())) }
    var accentStyle by rememberSaveable { mutableStateOf(job.accentStyle) }
    var bidirectional by rememberSaveable { mutableStateOf(job.linkedJobId != null) }
    // In a pair: a track removed on one side leaves the other too (off unless turned on).
    var twoWayRemovals by rememberSaveable { mutableStateOf(job.twoWayRemovals) }
    // A playlist file (an iTunes library's) towards a server that takes ratings: its stars are copied too.
    var copyRatings by rememberSaveable { mutableStateOf(job.copyRatings) }
    // The source's cover goes to the target, where the target takes one.
    var copyCover by rememberSaveable { mutableStateOf(job.copyCover) }
    // The user's own files in a Spotify playlist: looked for on the other service, when asked.
    var ownFiles by rememberSaveable { mutableStateOf(job.ownFiles) }
    // The target's description goes on following the source's, when asked.
    var followDescription by rememberSaveable { mutableStateOf(job.followDescription) }
    // With it: a song never rated takes the stars iTunes derived from its album (#80).
    var copyComputed by rememberSaveable { mutableStateOf(job.copyComputedRatings) }
    // Whether the stars given on the target may change (StarsKept): null = as it is set for that account.
    var replaceStars by rememberSaveable(dstProvider) { mutableStateOf<Boolean?>(null) }
    var policy by rememberSaveable(stateSaver = PolicySaver) { mutableStateOf(job.policy) }
    var matchingOpen by rememberSaveable { mutableStateOf(job.policy != com.xlollx.songport.model.MatchPolicy()) }
    // Filters: this sync's own choice for the blocklist and "Skip known AI artists" (FOLLOW = as Settings has them).
    var blocklistMode by rememberSaveable { mutableStateOf(job.blocklistMode) }
    var aiFilterMode by rememberSaveable { mutableStateOf(job.aiFilterMode) }
    var blocklistDialog by rememberSaveable { mutableStateOf(false) }
    // A new sync started from a profile (ui/SyncProfiles), and the yes to the removals it brings.
    var profileId by rememberSaveable { mutableStateOf<String?>(null) }
    var profileRemovals by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // Everything the user can change, as one line: back or the arrow with a line other than the one
    // the editor opened with asks "Discard changes?". What the editor fills in by itself (a playlist
    // found by its name, liked songs as the target, Shazam's playlist) moves the starting line along.
    fun shape() = listOf(
        name, srcProvider, srcPlaylist?.id, linkMode, linkText, shazamMode, radioMode, radioStation, radioStream, radioHome, radioDays,
        radioStart, radioEnd, dstProvider, createNew, dstPlaylist?.id, newName, schedule, everyM, atStr, daysCsv, scheduleId.takeIf { scheduleSaved }, mirror, keepOrder, follows,
        archive, wifiOnly, enabled, color, tagDraft.all, accentStyle, bidirectional, twoWayRemovals, policy, copyRatings, copyComputed, copyCover, ownFiles, followDescription, blocklistMode, aiFilterMode, replaceStars,
    ).joinToString("\u0001")
    // Both are playlists, the target's service lets a description be changed, and this is not the "↔" half: the first one leads.
    fun describes() = !radioMode && !job.starsOnly && com.xlollx.songport.shared.SharedGroups.sharedSide(job) == null && com.xlollx.songport.sync.DescriptionFollow.offered(
        Providers.byId(srcProvider), if (linkMode) null else srcPlaylist?.id, Providers.byId(dstProvider), if (createNew) null else dstPlaylist?.id, half = job.twin && job.linkedJobId != null)
    // Read without being observed: what the other kind left is written just below, and must not make the page be composed twice.
    var opened by rememberSaveable { mutableStateOf(androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { shape() }) }
    // What the editor proposed for the source and target it says: once, not again each time the page is shown.
    var proposed by rememberSaveable { mutableStateOf("") }
    fun ends() = srcPlaylist?.id.orEmpty() + "\u0001" + dstProvider
    // The two ends as a multi sync would have them. A link, Shazam, a radio or a file has no place there: held here.
    val byItself = createNew && dstProvider == onlyTarget && job.target.provider.isEmpty()
    fun shared(): NewSyncShared {
        val from = srcPlaylist?.takeIf { p ->
            !linkMode && !shazamMode && !radioMode && !aiSource && p.id.isNotBlank() && srcProvider != LocalFilesProvider.id && signedIn.any { it.id == srcProvider } &&
                NwayEdit.canBeSource(srcProvider, p.id, ctx.env, equal = false)
        }?.let { NewSyncShared.End(srcProvider, it.id, it.name.ifBlank { if (NwayEdit.isLiked(it.id)) ctx.getString(R.string.liked_songs) else "" }, it.trackCount, if (it.ownedByMe) null else false) }
        val writes = dstProvider.isNotEmpty() && dstProvider != LocalFilesProvider.id && signedIn.any { it.id == dstProvider }
        val to = when {
            !writes || byItself -> null
            createNew -> NewSyncShared.End(dstProvider, null, owned = true).takeIf { Providers.byId(dstProvider)?.canCreatePlaylists == true }
            else -> dstPlaylist?.let { NewSyncShared.End(dstProvider, it.id, it.name.ifBlank { if (NwayEdit.isLiked(it.id)) ctx.getString(R.string.liked_songs) else "" }, it.trackCount) }
        }?.takeIf { NwayEdit.Mode.KEEP in NwayEdit.modes(it.item, ctx.env) }
        return NewSyncShared(
            name, color, tagDraft.carried(), NewSyncShared.Timing(everyM, atStr, daysCsv, scheduleId, scheduleSaved), wifiOnly, from, to,
            sourceHeld = from == null && (srcPlaylist != null || linkMode || shazamMode || radioMode || pickByName),
            targetHeld = to == null && (dstPlaylist != null || (createNew && dstProvider.isNotEmpty() && !byItself)),
        ).let { s -> if (!radioMode) s else s.copy(timing = NewSyncShared.Timing(saved = s.timing.saved), wifiOnly = false) }
    }
    val shownWith = takenOver(kinds, NewSyncShared(timing = NewSyncShared.Timing(saved = Store.get(ctx).data.settings.savedSchedules.isNotEmpty())), ::shared) { s ->
        val mine = shared()
        name = s.name; color = s.color; tagDraft = tagDraftOf(s.tags)
        if (s.wifiOnly != mine.wifiOnly) wifiOnly = s.wifiOnly
        if (s.timing != mine.timing) s.timing.let {
            everyM = it.every; schedule = com.xlollx.songport.sync.Timing.legacy(it.every); atStr = it.at; daysCsv = it.days; scheduleId = it.scheduleId; scheduleSaved = it.saved
        }
        s.source?.takeIf { !it.same(mine.source) }?.let {
            srcProvider = it.provider; srcPlaylist = Playlist(it.playlistId.orEmpty(), it.name, it.count, ownedByMe = it.owned != false)
            linkMode = false; shazamMode = false; radioMode = false; pickByName = false
        }
        s.target?.takeIf { !it.same(mine.target) }?.let {
            dstProvider = it.provider; createNew = it.playlistId == null
            dstPlaylist = it.playlistId?.let { id -> Playlist(id, it.name, it.count) }
        }
        // Both ends chosen by the user: no other target is proposed for them.
        if (dstProvider.isNotEmpty()) proposed = ends()
    }
    /** Runs [fill] (the editor filling something in) without counting it as the user's change. */
    fun filling(fill: () -> Unit) { val clean = shape() == opened; fill(); if (clean) opened = shape() }
    val leave = rememberDiscardGuard(shape() != opened || kinds?.unsaved == true, onClose = onCancel)
    ScreenBackHandler(leave)

    var srcLists by remember { mutableStateOf<Loaded>(Loaded.Loading) }
    var dstLists by remember { mutableStateOf<Loaded>(Loaded.Loading) }

    // "Try again" in the picker asks the service once more.
    var srcReload by remember { mutableIntStateOf(0) }
    var dstReload by remember { mutableIntStateOf(0) }
    // Clone Hero has no account to sign in to: its error is a missing songs folder, chosen here and the list loaded again.
    val pickSrcFolder = rememberCloneHeroFolderPicker { srcReload++ }
    // A list that failed for the connection loads again by itself once it is back.
    val editorOnline = rememberOnline()
    LaunchedEffect(editorOnline) {
        if (!editorOnline) return@LaunchedEffect
        if ((srcLists as? Loaded.Failed)?.network == true) srcReload++
        if ((dstLists as? Loaded.Failed)?.network == true) dstReload++
    }
    LaunchedEffect(srcProvider, srcReload) {
        srcLists = Loaded.Loading
        srcLists = loadPlaylists(ctx, srcProvider, forTarget = false)
    }
    LaunchedEffect(dstProvider, dstReload) {
        dstLists = Loaded.Loading
        dstLists = loadPlaylists(ctx, dstProvider, forTarget = true)
    }
    // Synology Audio Station as the target is experimental (an undocumented interface): said once, confirmed, before it is written to.
    var synologyAck by remember { mutableStateOf(Store.get(ctx).data.settings.synologyWriteAck) }
    val dstIsSynology = Providers.byId(dstProvider)?.serviceId == com.xlollx.songport.providers.SynologyProvider.SERVICE
    if (dstIsSynology && !synologyAck) {
        SheetDialog(
            onDismissRequest = {}, closable = false,
            title = { Text(stringResource(R.string.synology_write_warning_title)) },
            text = { Text(stringResource(R.string.synology_write_warning_body)) },
            confirmButton = {
                MainButton(onClick = {
                    Store.get(ctx).updateSettings { it.copy(synologyWriteAck = true) }
                    synologyAck = true
                }) { Text(stringResource(R.string.synology_write_understand)) }
            },
            dismissButton = {
                // A target just chosen is let go; an existing sync keeps its own, and is asked again next time.
                QuietButton(onClick = { if (job.target.provider != dstProvider) { dstProvider = ""; dstPlaylist = null } else onCancel() }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    // The pickers' sheets: the services and what each offers, opened from the Source and Target fields.
    var srcSheet by rememberSaveable { mutableStateOf(false) }
    var dstSheet by rememberSaveable { mutableStateOf(false) }
    // "Which service?" from the Connect tile, for the source or the target (Role's name), the same chooser as Accounts › Add.
    // Liked songs to a service that can like: propose "liked songs" as the target instead of a new playlist.
    // Not on the same account: liked songs into the same liked songs would be one list synced onto itself.
    // A Spotify-made source (daylist, Blend, Discover Weekly…) or a chart: a new sync that mirrors it starts with "The source renews itself" on.
    val srcRenews = srcPlaylist?.let { com.xlollx.songport.sync.ChangingPlaylists.autoFollows(Providers.byId(srcProvider)?.serviceId, it.id) || com.xlollx.songport.sync.RuleRecipes.renews(ctx.env, PlaylistRef(srcProvider, it.id)) } == true
    var renewed by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(srcPlaylist?.id) { if (renewed != srcPlaylist?.id) { renewed = srcPlaylist?.id; if (isNew && mirror && !archive && !bidirectional && srcRenews) follows = true } }
    LaunchedEffect(srcPlaylist?.id, dstProvider) {
        if (proposed == ends()) return@LaunchedEffect
        proposed = ends()
        val dstObj = Providers.byId(dstProvider)
        val sid = srcPlaylist?.id
        if (MusicProvider.isLibrary(sid) && dstProvider != srcProvider && dstObj?.supportsLibrary(sid, asTarget = true) == true && dstPlaylist == null) filling {
            createNew = false
            dstPlaylist = Playlist(sid!!, srcPlaylist?.name ?: "")
        }
    }
    LaunchedEffect(srcLists) {
        if (!pickByName || srcProvider != job.source.provider) return@LaunchedEffect
        val items = (srcLists as? Loaded.Ok)?.items ?: return@LaunchedEffect
        pickByName = false
        val wanted = job.source.playlistName.trim()
        items.firstOrNull { it.name.trim().equals(wanted, ignoreCase = true) }?.let { if (srcPlaylist == null) filling { srcPlaylist = it } }
    }
    // Job creato da un link condiviso: l'id c'e', il nome ancora no.
    LaunchedEffect(Unit) {
        val sp = srcPlaylist
        if (sp != null && sp.name.isBlank() && !MusicProvider.isLibrary(sp.id)) {
            val p = Providers.byId(srcProvider)
            if (p != null) srcPlaylist = runCatching { p.playlistInfo(ctx, sp.id) }.getOrElse { Playlist(sp.id, p.displayName) }
        }
    }

    // Shazam as the source: its playlist, once found (null: looked up by the effect below).
    fun useShazam(playlist: Playlist? = null) {
        if (!shazamMode && isNew) { schedule = Schedule.HOURLY; everyM = 60; mirror = false }
        shazamMode = true
        linkMode = false
        radioMode = false
        srcPlaylist = playlist
    }
    // A radio as the source: listened to on Wi-Fi unless the user says otherwise, run by its window, never mirrored.
    fun useRadio() {
        if (!radioMode && isNew) { schedule = Schedule.MANUAL; everyM = 0; mirror = false; wifiOnly = true; bidirectional = false; keepOrder = false }
        radioMode = true
        linkMode = false
        shazamMode = false
        srcPlaylist = null
    }
    // A radio connector as the source: its station, then the days and hours.
    fun useRadioConnector(id: String) {
        val st = Store.get(ctx).data.settings.radioStations[id] ?: return
        radioVia = id
        radioStation = st.station
        radioStream = st.stream
        radioHome = st.homepage.orEmpty()
        useRadio()
    }
    // A source tile or account picked: a radio station and Shazam are syncs of their own kind.
    fun pickSource(id: String, sheet: Boolean = false) {
        when {
            com.xlollx.songport.sync.RadioConnectors.isRadio(id) -> { useRadioConnector(id); srcSheet = false }
            id == com.xlollx.songport.sync.RadioConnectors.SHAZAM -> { if (!shazamMode) useShazam(); srcSheet = false }
            else -> { srcProvider = id; srcPlaylist = null; linkMode = false; shazamMode = false; radioMode = false; if (sheet) srcSheet = true }
        }
    }
    val ownSite = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { srcReload++ }
    // A service of this sync that asks to sign in: straight to it when it is not signed in. One whose session the service
    // refused is still among those signed in, and only its card can sign it in again: the services, as before.
    fun signInTo(p: MusicProvider?, side: EditorReturn.Side) =
        if (p != null && p.requiresAuth && signedIn.none { it.id == p.id }) onAddService(p, side) else onConnectService(side)
    var chooserFor by rememberSaveable { mutableStateOf<String?>(null) }
    // Picking a service leaves the editor with the chooser still open on its step, and that step is kept with the rest:
    // a new turn each time, so that the next one opens on the kinds of service.
    var chooserTurn by rememberSaveable { mutableIntStateOf(0) }
    chooserFor?.let { which -> androidx.compose.runtime.key(chooserTurn) {
        val role = ServiceCatalog.Role.valueOf(which)
        ServiceChooserDialog(
            role = role,
            connectors = Store.get(ctx).data.settings.connectors,
            // "Your accounts": what this sync can use now; one that cannot be a target stays, greyed, saying so.
            accounts = (available + listOfNotNull(Providers.byId(LocalFilesProvider.id))).distinctBy { it.id },
            onDismiss = { chooserFor = null },
            onPick = { chooserFor = null; chooserTurn++; onAddService(it, if (role == ServiceCatalog.Role.TARGET) EditorReturn.Side.TARGET else EditorReturn.Side.SOURCE) },
            onAccount = { p ->
                chooserFor = null
                if (role == ServiceCatalog.Role.TARGET) { dstProvider = p.id; dstPlaylist = null; dstSheet = true }
                else pickSource(p.id, sheet = true)
            },
        )
    } }
    // Back from connecting a service: it is picked for the end of the sync the user was choosing, or for the one still
    // empty; what they had chosen stays as it was left. With nothing to put it on, it is simply among the accounts now.
    LaunchedEffect(arrival) {
        val a = arrival ?: return@LaunchedEffect
        onArrivalTaken()
        val p = a.id?.let { Providers.byId(it) } ?: return@LaunchedEffect
        val place = EditorReturn.place(
            a.side, p.canWrite,
            EditorReturn.Choices(
                sourceChosen = srcProvider.isNotEmpty() || linkMode || shazamMode || radioMode,
                targetFree = EditorReturn.targetFree(
                    dstProvider, connected = signedIn.any { it.id == dstProvider }, playlistChosen = dstPlaylist != null,
                    createNew = createNew, nameTyped = newName.isNotBlank(),
                ),
            ),
        )
        // From a picker, as picking an account in it does: its sheet opens on the new service's playlists.
        val fromPicker = a.side != null
        filling {
            when (place) {
                EditorReturn.Place.SOURCE ->
                    // The service of the source asked to sign in again: its playlist stays, and the sheet shows the list again.
                    if (p.id == srcProvider && srcPlaylist != null) srcSheet = true else pickSource(p.id, sheet = fromPicker)
                EditorReturn.Place.TARGET ->
                    if (p.id == dstProvider && !createNew) dstSheet = true
                    else { dstProvider = p.id; dstPlaylist = null; createNew = true; dstSheet = fromPicker }
                EditorReturn.Place.NONE -> {}
            }
            // As a new editor does where there is nothing to choose: the File beside a single service is the target.
            if (dstProvider.isEmpty() && onlyTarget.isNotEmpty()) dstProvider = onlyTarget
        }
    }
    // Looks for Shazam's playlist on every connected Spotify and Apple Music account, the source's own first.
    LaunchedEffect(shazamMode, shazamTry) {
        if (!shazamMode) return@LaunchedEffect
        shazamLookup = ShazamLookup.Looking
        // Off the main thread: an account with no fresh answer is asked now (the connectors app, the encrypted store).
        val hosts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            (listOfNotNull(Providers.byId(srcProvider)) + Providers.connectors())
                .filter { ShazamLibrary.canHost(it.serviceId) && Connections.isConnected(ctx.env, it) }.distinctBy { it.id }
        }
        val errors = ArrayList<String>()
        for (p in hosts) {
            val l = loadPlaylists(ctx, p.id, forTarget = false)
            if (l is Loaded.Failed) errors += p.label(ctx) + ": " + l.message
            val found = (l as? Loaded.Ok)?.items?.let { ShazamLibrary.find(it) } ?: continue
            filling { srcProvider = p.id; srcPlaylist = found }
            shazamLookup = ShazamLookup.Found
            return@LaunchedEffect
        }
        shazamLookup = ShazamLookup.Missing(hostConnected = hosts.isNotEmpty(), errors = errors)
    }

    // Save, from the bottom bar: the same checks and the same jobs as before the cards.
    fun saveRadio() {
        if (radioSaving) return
        val station = radioStation.trim()
        val stream = radioStream.trim()
        val dp = dstPlaylist
        if (station.isEmpty() || stream.isEmpty() || dstProvider.isEmpty() || (!createNew && dp == null)) {
            error = ctx.getString(R.string.editor_error_incomplete)
            return
        }
        val days = radioDays.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.distinct().sorted()
        if (days.isEmpty()) {
            error = ctx.getString(R.string.radio_window_no_day)
            return
        }
        val radio = com.xlollx.songport.model.RadioSource(station, stream, radioHome.trim().ifEmpty { null }, days, radioStart, radioEnd)
        val defaultName = ctx.getString(R.string.radio_sync_name, station)
        val target = if (createNew) PlaylistRef(dstProvider, null, newName.ifBlank { defaultName }) else PlaylistRef(dstProvider, dp!!.id, dp.name)
        radioSaving = true
        editorScope.launch {
            try {
                val files = com.xlollx.songport.providers.LocalFilesProvider
                // The songs heard are kept in a File playlist of their own, as on the server: the sync's source.
                val source = job.source.takeIf { job.radio != null && it.provider == files.id && it.playlistId != null }
                    ?: files.createPlaylist(ctx, "Radio - $station", "").let { PlaylistRef(files.id, it.id, it.name) }
                saveHaptic()
                onSave(
                    job.copy(
                        name = name.ifBlank { defaultName }, source = source, target = target,
                        schedule = Schedule.MANUAL, mirrorRemovals = false, wifiOnly = wifiOnly, enabled = enabled, policy = policy,
                        keepOrder = false, color = pickedColor(color, storeNow.settings.labels), label = pickedLabel(color), tags = tagDraft.all, accentStyle = accentStyle, radio = radio, shazam = false, linkedJobId = null, archive = false,
                        via = radioVia,
                    ),
                    null,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage(ctx)
            } finally {
                radioSaving = false
            }
        }
    }

    fun save() {
        if (radioMode) return saveRadio()
        val sp = srcPlaylist
        val dp = dstPlaylist
        if (srcProvider.isEmpty() || dstProvider.isEmpty() || sp == null || (!createNew && dp == null)) {
            error = ctx.getString(R.string.editor_error_incomplete)
            return
        }
        // Two playlists of the same account are fine (an archive of Discover Weekly); one playlist onto itself is not.
        if (srcProvider == dstProvider && !createNew && dp?.id == sp.id) {
            error = ctx.getString(R.string.error_same_playlist)
            return
        }
        val srcName = sp.name
        // A link whose name could not be read yet: the run reads it and names the new playlist after it.
        val target = if (createNew) PlaylistRef(dstProvider, null, newName.ifBlank { if (linkMode) "" else srcName })
        else PlaylistRef(dstProvider, dp!!.id, dp.name)
        val source = PlaylistRef(srcProvider, sp.id, srcName, link = linkText.trim().takeIf { linkMode && it.isNotBlank() })
        // Linked to a saved schedule (still there): its timing, and the link. Otherwise the timing set by hand, its own.
        val linkedTo = if (scheduleSaved && !radioMode) com.xlollx.songport.sync.Schedules.find(Store.get(ctx).data, scheduleId) else null
        fun timed(j: SyncJob): SyncJob = if (linkedTo != null) com.xlollx.songport.sync.Schedules.link(j, linkedTo)
            else com.xlollx.songport.sync.Timing.apply(j, everyM, atStr, daysCsv.split(",").mapNotNull { it.trim().toIntOrNull() }).copy(scheduleId = null)
        val main = job.copy(
            name = name.ifBlank { srcName },
            source = source,
            target = target,
            schedule = schedule, mirrorRemovals = mirror && !archive, wifiOnly = wifiOnly, enabled = enabled, policy = policy,
            keepOrder = keepOrder && !archive, color = pickedColor(color, storeNow.settings.labels), label = pickedLabel(color), tags = tagDraft.all, accentStyle = accentStyle, followsChanges = mirror && follows && !archive,
            blocklistMode = blocklistMode, aiFilterMode = aiFilterMode,
            archive = archive, shazam = shazamMode && !linkMode,
            copyCover = copyCover, ownFiles = ownFiles && com.xlollx.songport.sync.OwnFiles.offered(srcProvider, dstProvider, bidirectional && !createNew),
            followDescription = followDescription && describes(),
            copyRatings = copyRatings && !linkMode && RatingWriter.offered(Providers.byId(srcProvider), Providers.byId(dstProvider)),
            copyComputedRatings = copyComputed && copyRatings && !linkMode && RatingWriter.offered(Providers.byId(srcProvider), Providers.byId(dstProvider)),
            // "Copy stars for the whole library" (#102) stays stars-only while it writes no playlist.
            starsOnly = job.starsOnly && createNew && copyRatings && RatingWriter.offered(Providers.byId(srcProvider), Providers.byId(dstProvider)),
        ).let { timed(it) }
        // The other half of the pair takes only what the two share (schedule, rules, the two playlists
        // swapped); its name, ignore list, reports and order setting stay its own. A pair never removes.
        val partner = job.linkedJobId?.let { Store.get(ctx).job(it) }
        val reverse = if (bidirectional && !createNew && dp != null) {
            if (partner != null) {
                val moved = partner.source != target || partner.target != source
                partner.copy(
                    // Renamed with this sync only when it carries the name the editor gave it.
                    name = if (partner.name == "${job.name} ↔") "${main.name} ↔" else partner.name,
                    // Pairs saved before the flag existed get it here.
                    twin = partner.twin || partner.name == "${job.name} ↔",
                    source = target, target = source,
                    schedule = schedule, mirrorRemovals = false, wifiOnly = wifiOnly, enabled = enabled, policy = policy,
                    linkedJobId = job.id, color = main.color, label = main.label, tags = main.tags, favorite = main.favorite, accentStyle = accentStyle, twoWayRemovals = twoWayRemovals && !archive,
                    sourceVersion = if (moved) null else partner.sourceVersion,
                    targetVersion = if (moved) null else partner.targetVersion,
                ).let { timed(it) }
            } else SyncJob(
                id = UUID.randomUUID().toString(),
                name = "${main.name} ↔",
                source = target,
                target = source,
                schedule = schedule, mirrorRemovals = false, wifiOnly = wifiOnly, enabled = enabled, policy = policy,
                linkedJobId = job.id, color = main.color, label = main.label, tags = main.tags, favorite = main.favorite, accentStyle = accentStyle, twoWayRemovals = twoWayRemovals && !archive, twin = true,
            ).let { timed(it) }
        } else null
        val removals = reverse != null && twoWayRemovals && !archive
        if (main.copyRatings) replaceStars?.let { yes -> Providers.byId(dstProvider)?.let { p -> Store.get(ctx).update { d -> RatingWriter.replaces(d, p, yes) } } }
        // Turned off: what the pair had in common is forgotten, so turning it on again starts afresh.
        if (!removals) Store.get(ctx).dropPairState(job)
        saveHaptic()
        onSave(main.copy(linkedJobId = reverse?.id, twoWayRemovals = removals), reverse)
    }

    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { Text(stringResource(if (isNew) R.string.editor_title_new else R.string.editor_title_edit)) },
                navigationIcon = { IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cancel)) } },
            )
        },
        // Save stays in reach at the bottom whatever the length of the form. On a phone on its side
        // the keyboard and this bar together would leave no room for the field being typed in: the
        // bar steps aside while the keyboard is open.
        bottomBar = {
            if (!(LocalWindowLayout.current.short && WindowInsets.isImeVisible)) androidx.compose.material3.Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.cancel)) }
                        Button(onClick = { save() }, modifier = Modifier.weight(1f).height(52.dp).tourTarget(TourTarget.EDITOR_SAVE)) { Text(stringResource(R.string.save)) }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(kinds?.scroll ?: rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Opened from the "↔" card: its settings follow this sync, so this is where they change.
            if (twinName != null) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(
                        stringResource(R.string.editor_twin_note, twinName), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(16.dp),
                    )
                }
            }
            // The other kind of sync, one tap away and back: also once it was shown, whatever is connected.
            if (isNew && kinds != null && (loginServices >= 2 || kinds.left != null)) KindChoice(multi = false) { kinds.change(shared(), shownWith(), shape() != opened || kinds.unsaved) }
            // Nothing to sync from yet, or only one service to sync between: say so, with the way to connect one.
            if (loginServices == 0) {
                ConnectServiceCard(stringResource(R.string.no_connected_providers), { onConnectService(null) })
            } else if (loginServices == 1) {
                ConnectServiceCard(stringResource(R.string.editor_one_service_hint), { onConnectService(null) }, help = Helps.oneService)
            }
            EditorStep(1, stringResource(R.string.editor_source), Modifier.tourTarget(TourTarget.EDITOR_SOURCE), help = { HelpButton(Helps.library, Helps.link, label = stringResource(R.string.editor_source)) }) {
                if (aiSource) {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.AutoAwesome, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(stringResource(R.string.editor_source_ai), style = MaterialTheme.typography.titleSmall)
                                job.aiPrompt?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                Text(stringResource(R.string.editor_source_ai_desc, job.source.playlistName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else if (job.radio != null) {
                    // A radio sync stays one: its station is shown, its days and hours change below.
                    RadioStationCard(radioStation, radioStream, onChange = null)
                } else {
                    // Il servizio di un link incollato puo' non essere fra quelli collegati (playlist pubblica).
                    // I file locali sono un'origine come le altre: un CSV importato sul telefono e' una
                    // lista da cui leggere, e l'app lo promette ("importa un file, poi usalo come
                    // origine della sync"). Senza questo non si poteva scegliere "File" come origine.
                    // The web plugins last: a source only, never among the accounts or the targets.
                    val ownVersion by DiyChanges.version.collectAsState()
                    val fromPlugins = remember(ownVersion) { Providers.pluginSourcesOffered() + Providers.diySourcesOffered() }
                    val srcProviders = (available + listOfNotNull(Providers.byId(srcProvider), Providers.byId(LocalFilesProvider.id)) + fromPlugins).distinctBy { it.id }
                    val srcObj = Providers.byId(srcProvider)
                    // One field: what the sync reads. Its sheet has the services, the link, Shazam and the radio.
                    when {
                        radioMode -> PlaylistField(
                            stringResource(R.string.editor_source_radio), (radioVia?.let { Providers.byId(it)?.label(ctx) } ?: radioStation).takeIf { radioStream.isNotEmpty() }?.ifBlank { radioStream },
                            stringResource(R.string.radio_search), onClick = { srcSheet = true },
                            subtitle = radioStream.takeIf { it.isNotEmpty() },
                            thumb = { PlaylistThumb(radioStation.takeIf { radioStream.isNotEmpty() }, null, 48.dp, icon = Icons.Filled.Radio) },
                        )
                        shazamMode -> PlaylistField(
                            stringResource(R.string.editor_playlist), stringResource(R.string.editor_source_shazam), "", onClick = { srcSheet = true },
                            subtitle = srcPlaylist?.let { playlistWhere(srcObj, it) }, provider = srcObj.takeIf { srcPlaylist != null },
                            thumb = { Icon(ShazamGlyph, null, Modifier.size(48.dp), tint = shazamTint()) },
                        )
                        else -> PlaylistField(
                            stringResource(R.string.editor_playlist), srcPlaylist?.let { playlistDisplayName(it.id, it.name, srcProvider) },
                            stringResource(if (linkMode) R.string.link_paste else R.string.editor_choose_playlist), onClick = { srcSheet = true },
                            subtitle = srcPlaylist?.let { listOfNotNull(playlistWhere(srcObj, it).takeIf { w -> w.isNotEmpty() } ?: srcProvider, stringResource(R.string.editor_source_link).takeIf { linkMode }).joinToString(" · ") },
                            provider = srcObj.takeIf { srcPlaylist != null },
                            thumb = { PlaylistThumb(srcPlaylist?.let { it.name.ifBlank { it.id } }, srcPlaylist?.id, 48.dp, imageUrl = srcPlaylist?.imageUrl, icon = Icons.Filled.Link.takeIf { linkMode && srcPlaylist == null }) },
                        )
                    }
                    if (srcSheet) PickerSheet(stringResource(R.string.editor_source), onDismiss = { srcSheet = false }) {
                        // Not a list to choose from: the radio's stations, the link's field (Shazam: nothing more).
                        val other: (@Composable () -> Unit)? = when {
                            radioMode -> ({
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    // A station's connector: the station is the connector's; another station is another tile above.
                                    if (radioVia != null) RadioStationCard(radioStation, radioStream, onChange = null)
                                    else if (radioStream.isEmpty()) RadioStationPicker { st ->
                                        radioStation = st.name
                                        radioStream = st.stream
                                        radioHome = st.homepage
                                        srcSheet = false
                                    } else RadioStationCard(radioStation, radioStream) { radioStream = ""; radioStation = ""; radioHome = "" }
                                }
                            })
                            shazamMode -> ({})
                            linkMode -> ({
                                LinkImportField(initial = linkText, keep = true, resolveNow = linkNow) { providerId, playlist, text ->
                                    srcProvider = providerId
                                    srcPlaylist = playlist
                                    linkText = text
                                    srcSheet = false
                                }
                            })
                            else -> null
                        }
                        PlaylistRows(
                            (srcLists as? Loaded.Ok)?.items, (srcLists as? Loaded.Failed)?.message, srcObj, srcPlaylist?.id,
                            onPick = { srcPlaylist = it; srcSheet = false },
                            recentIds = remember(srcProvider) { recentPlaylistIds(ctx, srcProvider) },
                            onRetry = { srcReload++ },
                            onSignIn = if (srcObj is com.xlollx.songport.providers.CloneHeroProvider) ({ pickSrcFolder() })
                            // One the user made: its own site, then the list again.
                            else if (com.xlollx.songport.diy.DiyServices.isDiy(srcProvider)) DiyEntries.signIn(ctx, srcProvider)?.let { site -> { ownSite.launch(site) } }
                            else ({ srcSheet = false; signInTo(srcObj, EditorReturn.Side.SOURCE) }).takeUnless { com.xlollx.songport.plugins.PluginSources.isPlugin(srcProvider) },
                            signInLabel = if (srcObj is com.xlollx.songport.providers.CloneHeroProvider) R.string.clonehero_folder_choose else R.string.sign_in_again,
                            networkError = (srcLists as? Loaded.Failed)?.network == true,
                            // A link of another service typed in the search: pick that service as the source (#163), the link in the link's field.
                            pasted = PastedLink(srcObj?.serviceId) { pastedLink ->
                                linkMode = true; shazamMode = false; radioMode = false; srcPlaylist = null
                                linkText = pastedLink
                                linkNow.value = true
                            },
                            header = {
                                // The radio stations and Shazam are accounts like the others (2.2): picked, they make a radio or Shazam sync.
                                ProviderPicker(srcProviders, when { linkMode -> ""; shazamMode -> com.xlollx.songport.sync.RadioConnectors.SHAZAM; radioMode -> radioVia.orEmpty(); else -> srcProvider }, link = true, linkSelected = linkMode,
                                    onLink = { if (!linkMode) { linkMode = true; shazamMode = false; radioMode = false; srcPlaylist = null } },
                                    // Until there is a station or Shazam in Accounts, their tiles: a station picked here becomes one (the store adds it).
                                    shazam = srcProviders.none { it.id == com.xlollx.songport.sync.RadioConnectors.SHAZAM }, shazamSelected = shazamMode && srcProviders.none { it.id == com.xlollx.songport.sync.RadioConnectors.SHAZAM },
                                    onShazam = { if (!shazamMode) useShazam(); srcSheet = false },
                                    radio = srcProviders.none { com.xlollx.songport.sync.RadioConnectors.isRadio(it.id) }, radioSelected = radioMode && radioVia == null,
                                    onRadio = { radioVia = null; radioStream = ""; radioStation = ""; radioHome = ""; useRadio() },
                                    onConnect = { srcSheet = false; chooserFor = ServiceCatalog.Role.SOURCE.name },
                                ) { pickSource(it) }
                            },
                            other = other,
                        )
                    }
                    if (radioMode) {
                        // The station is in the field above; it is chosen and changed in its sheet.
                    } else if (shazamMode) {
                        ShazamSource(
                            shazamLookup, srcProvider, srcPlaylist,
                            onRetry = { shazamTry++ },
                            onConnect = { onConnectService(null) },
                        )
                    } else if (linkMode) {
                        // The link is pasted in the sheet; the playlist it leads to is in the field above.
                    } else {
                        (srcLists as? Loaded.Failed)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
                        // A Spotify chart renews itself daily or weekly, as the chart's recurrence says: a new sync follows it.
                        val chartSchedule = com.xlollx.songport.providers.SpotifyCharts.scheduleFor(srcPlaylist?.id)
                        var charted by rememberSaveable { mutableStateOf<String?>(null) }
                        if (chartSchedule != null) LaunchedEffect(srcPlaylist?.id) { if (isNew && charted != srcPlaylist?.id) { charted = srcPlaylist?.id; schedule = chartSchedule; everyM = chartSchedule.minutes.toInt() } }
                        // A playlist that changes by itself (Discover Weekly, a daylist, a chart): replace or keep everything, said here.
                        val changing = srcPlaylist?.let { com.xlollx.songport.sync.ChangingPlaylists.isSelfChanging(Providers.byId(srcProvider)?.serviceId, it.name) } == true
                        if (changing) ChangesChoice(
                            replace = mirror && !archive, archive = archive,
                            onReplace = { archive = false; mirror = true; follows = true; bidirectional = false },
                            onArchive = { archive = true; mirror = false; follows = false; keepOrder = false },
                        )
                        // Spotify's own playlists through the official connection: empty by Spotify's rule, said plainly.
                        if (Providers.byId(srcProvider)?.serviceId == "spotify" && com.xlollx.songport.sync.ChangingPlaylists.madeBySpotify(srcPlaylist?.name)) {
                            SpotifyOwnPlaylistNote(quickRoute = com.xlollx.songport.providers.BridgePlugin.installed(ctx), onConnect = { onConnectService(EditorReturn.Side.SOURCE) })
                        }
                        // The playlist Shazam fills on Spotify or Apple Music: one tap makes this a Shazam sync.
                        val shazam = (srcLists as? Loaded.Ok)?.items?.takeIf { ShazamLibrary.canHost(Providers.byId(srcProvider)?.serviceId.orEmpty()) }?.let { ShazamLibrary.find(it) }
                        if (shazam != null) {
                            androidx.compose.material3.AssistChip(
                                onClick = { useShazam(shazam) },
                                label = { Text(stringResource(R.string.shazam_editor_suggest, shazam.name)) },
                                leadingIcon = { Icon(ShazamGlyph, null, Modifier.size(18.dp), tint = shazamTint()) },
                            )
                        }
                    }
                }
            }

            EditorStep(2, stringResource(R.string.editor_target), Modifier.tourTarget(TourTarget.EDITOR_TARGET), help = { HelpButton(Helps.target, Helps.liked, label = stringResource(R.string.editor_target)) }) {
                val dstObj = Providers.byId(dstProvider)
                val canCreate = dstObj?.canCreatePlaylists != false
                if (!canCreate && createNew) createNew = false
                // One field: where the sync writes. A new playlist shows the name it will get.
                val newTitle = newName.ifBlank { radioName ?: srcPlaylist?.let { playlistDisplayName(it.id, it.name) }.orEmpty() }.ifBlank { stringResource(R.string.editor_new_playlist) }
                // No service chosen yet: the field is empty, as the Source's is ("+" and "Choose…").
                val noTarget = dstProvider.isEmpty()
                PlaylistField(
                    stringResource(R.string.editor_playlist), if (noTarget) null else if (createNew) newTitle else dstPlaylist?.let { playlistDisplayName(it.id, it.name) },
                    stringResource(R.string.editor_choose_playlist), onClick = { dstSheet = true },
                    subtitle = if (noTarget) null else if (createNew) dstObj?.label(ctx) ?: dstProvider else playlistWhere(dstObj, dstPlaylist).ifEmpty { dstProvider },
                    provider = dstObj,
                    thumb = { if (createNew && !noTarget) NewPlaylistThumb(48.dp) else PlaylistThumb(dstPlaylist?.let { it.name.ifBlank { it.id } }, dstPlaylist?.id, 48.dp, imageUrl = dstPlaylist?.imageUrl) },
                )
                if (dstSheet) PickerSheet(stringResource(R.string.editor_target), onDismiss = { dstSheet = false }) {
                    // Until a service is tapped in the strip, the strip alone: no list, no "new playlist".
                    PlaylistRows(
                        (dstLists as? Loaded.Ok)?.items?.filter { it.ownedByMe }, (dstLists as? Loaded.Failed)?.message, dstObj,
                        dstPlaylist?.id.takeIf { !createNew },
                        onPick = { createNew = false; dstPlaylist = it; dstSheet = false },
                        recentIds = remember(dstProvider) { recentPlaylistIds(ctx, dstProvider) },
                        onRetry = { dstReload++ }, onSignIn = { dstSheet = false; signInTo(Providers.byId(dstProvider), EditorReturn.Side.TARGET) },
                        networkError = (dstLists as? Loaded.Failed)?.network == true,
                        first = if (canCreate) ({
                            item("new") {
                                PickerRow(stringResource(R.string.editor_new_playlist), onClick = { createNew = true; dstSheet = false }, selected = createNew) { NewPlaylistThumb(48.dp) }
                            }
                        }) else null,
                        header = { ProviderPicker(writable, dstProvider, onConnect = { dstSheet = false; chooserFor = ServiceCatalog.Role.TARGET.name }) { dstProvider = it; dstPlaylist = null } },
                        other = if (noTarget) ({}) else null,
                    )
                }
                // The switch, the new playlist's name and its hint wait for a service: they belong to one.
                if (!noTarget) SwitchRow(stringResource(R.string.editor_new_playlist), null, createNew, enabled = canCreate, help = { HelpButton(Helps.newPlaylist) }) { createNew = it }
                if (!canCreate && dstObj != null) {
                    Text(stringResource(R.string.error_create_unsupported, dstObj.displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (noTarget) {
                    // Nothing below the field until a service is chosen.
                } else if (createNew) {
                    OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.editor_new_playlist_name)) },
                        placeholder = { Text(radioName ?: srcPlaylist?.let { playlistDisplayName(it.id, it.name) } ?: "") },
                        supportingText = { Text(stringResource(R.string.editor_new_playlist_name_hint)) })
                } else {
                    (dstLists as? Loaded.Failed)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
                }
            }

            EditorStep(3, stringResource(R.string.editor_step_options)) {
                if (isNew && !radioMode) ProfileChooser(
                    storeNow, profileId, profileRemovals, mirror,
                    onUse = { p ->
                        profileId = p.id; profileRemovals = false
                        com.xlollx.songport.sync.SyncProfiles.timing(storeNow, p)?.let { t ->
                            scheduleId = com.xlollx.songport.sync.SyncProfiles.schedule(storeNow, p)?.id; scheduleSaved = scheduleId != null
                            everyM = t.everyMinutes; schedule = com.xlollx.songport.sync.Timing.legacy(t.everyMinutes); atStr = t.at ?: "09:00"; daysCsv = t.days.joinToString(",")
                        }
                        p.wifiOnly?.let { wifiOnly = it }
                        // Removing waits for its tick; what removes less is done at once.
                        p.changes?.let { c -> archive = c == com.xlollx.songport.sync.ProfileChanges.ARCHIVE; mirror = false; follows = false; if (archive) keepOrder = false }
                        if (p.renews == false) follows = false
                        p.keepOrder?.let { keepOrder = it && !archive }
                        policy = p.matching.applyTo(policy)
                        p.blocklist?.let { blocklistMode = it }; p.aiFilter?.let { aiFilterMode = it }
                        p.copyCover?.let { copyCover = it }
                        p.ratings?.let { copyRatings = it != com.xlollx.songport.sync.BulkEdit.Ratings.OFF; copyComputed = it == com.xlollx.songport.sync.BulkEdit.Ratings.ALL }
                    },
                    onRemovals = { p, yes ->
                        profileRemovals = yes
                        if (p.changes == com.xlollx.songport.sync.ProfileChanges.MIRROR) { mirror = yes; if (yes) { archive = false; bidirectional = false } }
                        if (p.renews == true) follows = yes
                    },
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.editor_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(radioName ?: srcPlaylist?.let { playlistDisplayName(it.id, it.name) } ?: "") })
                Text(stringResource(R.string.job_color), style = MaterialTheme.typography.labelLarge)
                JobColorPicker(color, storeNow.settings.labels) { color = it }
                TagsEditor(tagDraft, storeNow.syncs) { tagDraft = it }
                // A radio sync runs by its window: days and hours instead of a schedule, and no
                // removals, two-way or reordering (its source only grows).
                if (radioMode) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RadioWindowPicker(
                        days = radioDays.split(',').mapNotNull { it.trim().toIntOrNull() },
                        start = radioStart, end = radioEnd,
                        onDays = { radioDays = it.joinToString(",") }, onStart = { radioStart = it }, onEnd = { radioEnd = it },
                    )
                    RadioAlarmHint()
                } else Column(Modifier.tourTarget(TourTarget.EDITOR_SCHEDULE), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HelpLabel(stringResource(R.string.editor_schedule)) { HelpButton(Helps.schedule) }
                    // A saved schedule picked from the library (the sync is linked to it), or the timing set by hand as ever.
                    SchedulePicker(
                        scheduleId, scheduleSaved, job.id,
                        hand = com.xlollx.songport.sync.Schedules.spec(everyM, atStr, daysCsv.split(",").mapNotNull { it.trim().toIntOrNull() }),
                        onTab = { scheduleSaved = it }, onPick = { scheduleId = it },
                        onDetach = { t ->
                            // Its own copy of the schedule's timing, set by hand from here on.
                            everyM = t.everyMinutes; schedule = com.xlollx.songport.sync.Timing.legacy(t.everyMinutes)
                            atStr = t.at ?: "09:00"; daysCsv = t.days.joinToString(",")
                            scheduleId = null; scheduleSaved = false
                        },
                    ) {
                        // I chip vanno a capo da soli, quante righe servono per lo schermo.
                        TimingPicker(everyM, atStr, daysCsv,
                            onEvery = { everyM = it; schedule = com.xlollx.songport.sync.Timing.legacy(it) },
                            onAt = { atStr = it }, onDays = { daysCsv = it })
                        if (everyM > 0 || daysCsv.isNotBlank()) {
                            // A sync at a time of day waits for that time; one by interval starts soon after saving.
                            Text(stringResource(if (everyM >= 1440 || daysCsv.isNotBlank()) R.string.editor_schedule_desc_timed else R.string.editor_schedule_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                // Two-way and Mirror removals don't go together: a track added on the target could be
                // removed by this sync before the reverse one copies it back.
                if (!radioMode) {
                    if (bidirectional && mirror) mirror = false
                    SwitchRow(
                        stringResource(R.string.editor_changes_archive), stringResource(R.string.editor_archive_desc), archive,
                        modifier = Modifier.testTag("editor_archive"),
                    ) { archive = it; if (it) { mirror = false; follows = false; keepOrder = false } }
                    // An archive never removes: the removal switches would only say what it does not do.
                    if (!archive) SwitchRow(
                        stringResource(R.string.editor_mirror),
                        stringResource(if (bidirectional) R.string.editor_mirror_two_way else R.string.editor_mirror_desc),
                        mirror, enabled = !bidirectional,
                        modifier = Modifier.tourTarget(TourTarget.EDITOR_MIRROR),
                        // Towards Liked songs, mirroring means unliking: said where the switch is.
                        help = { if (MusicProvider.isLibrary(dstPlaylist?.id) && !createNew) HelpButton(Helps.mirror, Helps.liked, label = stringResource(R.string.editor_mirror)) else HelpButton(Helps.mirror) },
                    ) { mirror = it; if (it && isNew && srcRenews && !bidirectional) follows = true }
                    // Into Liked songs a removal is an unlike, of everything liked there that the source lacks:
                    // said in plain words under the switch, not only behind the "?".
                    if (mirror && !archive && !createNew && dstPlaylist?.id == MusicProvider.LIKED_ID) {
                        Text(
                            stringResource(R.string.editor_mirror_liked_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    // A source that renews itself (daylist, Discover Weekly): its big turnovers are not mistakes.
                    if (mirror && !bidirectional && !archive) {
                        SwitchRow(stringResource(R.string.editor_follows), stringResource(R.string.editor_follows_desc), follows) { follows = it }
                    }
                    // Liked songs on a service that orders them by the second of saving (Spotify): the
                    // switch decides between one a second, in order, and batches at full speed.
                    val likedSpacing = if (!createNew && dstPlaylist?.id == MusicProvider.LIKED_ID) Providers.byId(dstProvider)?.addSpacingMs(MusicProvider.LIKED_ID) ?: 0 else 0
                    // TIDAL's and YouTube's moves are 1.18's (Features.reorderOn).
                    if ((Providers.byId(dstProvider)?.let { com.xlollx.songport.Features.reorderOn(it) } == true || likedSpacing > 0) && !archive) {
                        SwitchRow(stringResource(R.string.editor_keep_order), stringResource(R.string.editor_keep_order_desc), keepOrder, help = { HelpButton(Helps.keepOrder) }) { keepOrder = it }
                        if (likedSpacing > 0) Text(
                            stringResource(if (keepOrder) R.string.editor_keep_order_liked_slow else R.string.editor_keep_order_liked_fast),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (keepOrder) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // YouTube's moves cost quota: when the day's is short, the order is left as it is.
                        if (keepOrder && Providers.byId(dstProvider)?.let { it.serviceId == com.xlollx.songport.providers.YouTubeProvider.SERVICE && com.xlollx.songport.Features.reorderOn(it) } == true) Text(
                            stringResource(R.string.editor_keep_order_quota),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val dstProviderObj = Providers.byId(dstProvider)
                    if (dstProviderObj != null && !createNew && !archive && srcPlaylist?.id == MusicProvider.LIKED_ID && dstPlaylist?.id == MusicProvider.LIKED_ID) LikesByDate(dstProviderObj, inOrder = keepOrder || likedSpacing <= 0)
                    if (mirror && !archive && dstProviderObj != null && !dstProviderObj.canRemoveTracks) {
                        Text(
                            stringResource(R.string.editor_mirror_unsupported, dstProviderObj.displayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (dstProviderObj != null && com.xlollx.songport.Features.coversOn(dstProviderObj)) SwitchRow(
                        stringResource(R.string.editor_copy_cover), stringResource(R.string.editor_copy_cover_desc, dstProviderObj.label(ctx)), copyCover,
                    ) { copyCover = it }
                    else if (dstProviderObj != null) PictureToSave(Providers.byId(srcProvider), srcPlaylist, dstProviderObj, if (createNew) null else dstPlaylist?.id)
                    if (describes()) SwitchRow(
                        stringResource(R.string.editor_follow_description), stringResource(R.string.editor_follow_description_desc), followDescription,
                        modifier = Modifier.testTag("editor_follow_description"),
                    ) { followDescription = it }
                    // Which side the files are on: their songs are looked for on the other.
                    if (dstProviderObj != null && com.xlollx.songport.sync.OwnFiles.offered(srcProvider, dstProvider, bidirectional && !createNew)) SwitchRow(
                        stringResource(R.string.editor_own_files),
                        stringResource(R.string.editor_own_files_desc, (if (com.xlollx.songport.data.FileStore.service(srcProvider) == "spotify") dstProviderObj else Providers.byId(srcProvider) ?: dstProviderObj).label(ctx)), ownFiles,
                    ) { ownFiles = it }
                    // Stars set in iTunes, kept in the playlist file: copied to a server that takes ratings.
                    if (!linkMode && RatingWriter.offered(Providers.byId(srcProvider), dstProviderObj)) SwitchRow(
                        stringResource(R.string.editor_copy_ratings), stringResource(R.string.editor_copy_ratings_desc, dstProviderObj!!.label(ctx)), copyRatings,
                    ) { copyRatings = it }
                    if (copyRatings && !linkMode && RatingWriter.offered(Providers.byId(srcProvider), dstProviderObj)) SwitchRow(
                        stringResource(R.string.editor_copy_computed_ratings), stringResource(R.string.editor_copy_computed_ratings_desc), copyComputed,
                    ) { copyComputed = it }
                    if (copyRatings && !linkMode && RatingWriter.offered(Providers.byId(srcProvider), dstProviderObj)) StarsKept(storeNow, dstProviderObj, setOf(job.id), replaceStars ?: RatingWriter.replaces(storeNow, dstProviderObj!!)) { replaceStars = it }
                    // Bidirezionale: crea la sync gemella al contrario, senza rimozioni (niente cancellazioni a ping-pong).
                    val srcObj = Providers.byId(srcProvider)
                    // A public link or someone else's playlist can be read, not written: nothing to send back to.
                    val srcOwned = srcPlaylist?.ownedByMe == true && srcObj != null && Connections.isConnected(ctx.env, srcObj)
                    // Not into Shazam's own playlist: Shazam alone writes there.
                    val biPossible = !shazamMode && !createNew && srcObj?.canWrite == true && srcOwned &&
                        srcObj.supportsLibrary(srcPlaylist?.id, asTarget = true) &&
                        dstProviderObj?.supportsLibrary(dstPlaylist?.id, asTarget = false) == true
                    // Liked songs whose list leaves some likes out (YouTube Music): a like it does not show would read
                    // as an unlike, and the other side would lose that song. Not offered for a new pair; a pair saved
                    // before stays, and the engine removes nothing on that listing (SyncEngine, MusicProvider.hidesLikes).
                    val likesHiddenBy = listOf(srcObj to srcPlaylist?.id, dstProviderObj to dstPlaylist?.id)
                        .firstOrNull { (p, id) -> MusicProvider.hidesLikes(p, id) }?.first
                    val keptPair = biPossible && likesHiddenBy != null && job.linkedJobId != null
                    val biAllowed = biPossible && likesHiddenBy == null
                    if (!biAllowed && !keptPair && bidirectional) bidirectional = false
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.editor_bidirectional))
                            Text(
                                when {
                                    keptPair -> stringResource(R.string.editor_bidirectional_likes_kept, likesHiddenBy!!.label(ctx))
                                    biPossible && likesHiddenBy != null -> stringResource(R.string.editor_bidirectional_likes_hidden, likesHiddenBy.label(ctx))
                                    else -> stringResource(
                                        when {
                                            biAllowed -> R.string.editor_bidirectional_desc
                                            srcPlaylist != null && !srcOwned -> R.string.editor_bidirectional_not_owned
                                            else -> R.string.editor_bidirectional_unavailable
                                        },
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HelpButton(Helps.twoWay)
                        Switch(checked = bidirectional, enabled = biAllowed || keptPair, onCheckedChange = { bidirectional = it }, modifier = Modifier.testTag(EDITOR_TWO_WAY_TAG))
                    }
                    // With Two-way: removals travel too, told from additions by what both sides had after the last run.
                    if (bidirectional && (biAllowed || keptPair) && !archive) SwitchRow(
                        stringResource(R.string.editor_two_way_removals), stringResource(R.string.editor_two_way_removals_desc), twoWayRemovals,
                        modifier = Modifier.testTag("editor_two_way_removals"),
                    ) { twoWayRemovals = it }
                }
                SwitchRow(stringResource(R.string.editor_wifi_only), stringResource(if (radioMode) R.string.radio_wifi_desc else R.string.editor_wifi_only_desc), wifiOnly) { wifiOnly = it }
                SwitchRow(stringResource(R.string.editor_enabled), null, enabled, help = { HelpButton(Helps.enabled) }) { enabled = it }

                // How candidates are chosen: folded, because the defaults suit most syncs.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { matchingOpen = !matchingOpen }) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.policy_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.policy_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (matchingOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (matchingOpen) {
                    HelpLabel(stringResource(R.string.policy_strictness)) { HelpButton(Helps.strictness) }
                    // I chip vanno a capo: in alcune lingue tre etichette non stanno su una riga.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(-1 to R.string.policy_loose, 0 to R.string.policy_normal, 1 to R.string.policy_strict).forEach { (v, res) ->
                            FilterChip(selected = policy.strictness == v, onClick = { policy = policy.copy(strictness = v) }, label = { Text(stringResource(res)) })
                        }
                    }
                    Text(stringResource(R.string.policy_strictness_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HelpLabel(stringResource(R.string.policy_explicit)) { HelpButton(Helps.explicit) }
                    // I chip vanno a capo: in alcune lingue tre etichette non stanno su una riga.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0 to R.string.policy_explicit_any, 1 to R.string.policy_explicit_yes, -1 to R.string.policy_explicit_clean).forEach { (v, res) ->
                            FilterChip(selected = policy.explicit == v, onClick = { policy = policy.copy(explicit = v) }, label = { Text(stringResource(res)) })
                        }
                    }
                    // "Only clean" / "Only explicit": the preference above made a rule (MatchPolicy.explicitOnly).
                    if (policy.explicit != 0) SwitchRow(
                        stringResource(R.string.policy_explicit_only), stringResource(R.string.policy_explicit_only_desc), policy.explicitOnly,
                        modifier = Modifier.testTag("policy_explicit_only"),
                    ) { policy = policy.copy(explicitOnly = it) }
                    SwitchRow(stringResource(R.string.policy_same_album), stringResource(R.string.policy_same_album_desc), policy.sameAlbum, help = { HelpButton(Helps.sameAlbum) }) { policy = policy.copy(sameAlbum = it) }
                    SwitchRow(stringResource(R.string.policy_studio), stringResource(R.string.policy_studio_desc), policy.studioOnly) { policy = policy.copy(studioOnly = it) }
                    // #81: artists each service writes otherwise (周杰倫, Jay Chou): title, length and album decide.
                    SwitchRow(
                        stringResource(R.string.policy_artists_differ), stringResource(R.string.policy_artists_differ_desc), policy.artistsMayDiffer,
                        modifier = Modifier.testTag("policy_artists_differ"),
                    ) { policy = policy.copy(artistsMayDiffer = it) }
                    // Among tracks that are the same recording (sync/SameSong).
                    val preferred = Store.get(ctx).state.collectAsState().value.settings
                    PreferredChips(R.string.policy_edition, R.string.policy_edition_desc, editionChoices(), policy.edition, preferred.edition) { policy = policy.copy(edition = it) }
                    if (Providers.byId(dstProvider)?.hasVideos == true)
                        PreferredChips(R.string.policy_media, R.string.policy_media_desc, mediaChoices(), policy.media, preferred.media) { policy = policy.copy(media = it) }
                }

                // Filters: what this sync leaves out, over Settings' own (the blocklist, known AI artists).
                val settingsNow by Store.get(ctx).state.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.FilterAlt, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column {
                        Text(stringResource(R.string.filters_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.filters_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FilterModeRow(
                    stringResource(R.string.filter_blocklist), blocklistMode, "editor_filter_blocklist",
                    if (settingsNow.settings.blocklist.isEmpty()) stringResource(R.string.filter_follow_blocklist_off)
                    else stringResource(R.string.filter_follow_blocklist_on, settingsNow.settings.blocklist.size),
                ) { blocklistMode = it }
                if (blocklistMode == FilterMode.ON && settingsNow.settings.blocklist.isEmpty()) {
                    TextButton(onClick = { blocklistDialog = true }, modifier = Modifier.testTag("editor_filter_blocklist_link")) {
                        Text(stringResource(R.string.filter_blocklist_empty_link))
                    }
                }
                if (blocklistDialog) BlocklistDialog(Store.get(ctx), settingsNow.settings.blocklist) { blocklistDialog = false }
                FilterModeRow(
                    stringResource(R.string.filter_ai), aiFilterMode, "editor_filter_ai",
                    stringResource(if (settingsNow.settings.skipAiArtists) R.string.filter_follow_ai_on else R.string.filter_follow_ai_off),
                ) { aiFilterMode = it }
                if (aiFilterMode == FilterMode.ON) LaunchedEffect(Unit) { runCatching { com.xlollx.songport.sync.AiArtists.ensure(Store.get(ctx)) } }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Under a source that changes by itself: what the target does with each new version, as two plain
 * choices. Neither is chosen until the user picks one (or the sync already had one).
 */
@Composable
private fun ChangesChoice(replace: Boolean, archive: Boolean, onReplace: () -> Unit, onArchive: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("changes_choice"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(14.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.editor_changes_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(stringResource(R.string.editor_changes_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            listOf(
                Triple(replace, R.string.editor_changes_replace to R.string.editor_changes_replace_desc, onReplace),
                Triple(archive, R.string.editor_changes_archive to R.string.editor_changes_archive_desc, onArchive),
            ).forEach { (selected, texts, onClick) ->
                Row(
                    Modifier.fillMaxWidth().testTag(if (texts.first == R.string.editor_changes_archive) "changes_archive" else "changes_replace").heightIn(min = 48.dp).selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.RadioButton(selected = selected, onClick = null)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(texts.first), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(stringResource(texts.second), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

/**
 * The official Spotify connection cannot read the playlists Spotify makes (Discover Weekly, Release
 * Radar, daylist) since February 2026: Spotify's rule, not an error. Where this phone can connect
 * Spotify by the quick route, the way there.
 */
@Composable
internal fun SpotifyOwnPlaylistNote(quickRoute: Boolean, onConnect: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("spotify_own_note"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.spotify_own_playlists_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
            if (quickRoute) {
                Text(stringResource(R.string.spotify_own_playlists_quick), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                FilledTonalButton(onClick = onConnect, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.empty_syncs_cta_accounts)) }
            }
        }
    }
}

/** A note at the top of the editor with the way to connect a service. */
@Composable
private fun ConnectServiceCard(text: String, onConnect: () -> Unit, help: HelpTopic? = null) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.End)) {
                if (help != null) HelpButton(help, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                FilledTonalButton(onClick = onConnect) { Text(stringResource(R.string.empty_syncs_cta_accounts)) }
            }
        }
    }
}

/** One of the editor's three steps: a numbered card (source, target, options). */
@Composable
internal fun EditorStep(
    number: Int, title: String, modifier: Modifier = Modifier, help: (@Composable () -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    // The multi form's card ([NwayBlock]): the two are a tap apart on "New sync".
    PageCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Text(number.toString(), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                if (help != null) help()
            }
            content()
        }
    }
}

/** An editor label with its "?" at the end of the line. */
@Composable
private fun HelpLabel(text: String, help: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        help()
    }
}

/** Where the editor's search for Shazam's playlist stands. */
private sealed class ShazamLookup {
    object Looking : ShazamLookup()
    object Found : ShazamLookup()
    /** Not on any connected account; [hostConnected] false: no Spotify or Apple Music connected at all. */
    data class Missing(val hostConnected: Boolean, val errors: List<String>) : ShazamLookup()
}

/**
 * The source of a Shazam sync: Shazam's playlist once found, with the service it is on and its
 * size; otherwise how to have Shazam keep one (its settings › connect Spotify or Apple Music), a
 * "Check again", and the way to connect one of those two here when neither is.
 */
@Composable
private fun ShazamSource(lookup: ShazamLookup, providerId: String, playlist: Playlist?, onRetry: () -> Unit, onConnect: () -> Unit) {
    val ctx = LocalContext.current
    when {
        lookup is ShazamLookup.Looking -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.shazam_source_looking), style = MaterialTheme.typography.bodyMedium)
        }
        // Found, or (when it could not be looked up now) the one an existing sync already reads.
        playlist != null -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                Icon(ShazamGlyph, null, Modifier.size(24.dp), tint = shazamTint())
                Spacer(Modifier.width(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.shazam_source_title), style = MaterialTheme.typography.titleSmall)
                    val service = Providers.byId(providerId)?.label(ctx) ?: providerId
                    val count = playlist.trackCount.takeIf { it >= 0 }?.let { pluralStringResource(R.plurals.card_tracks, it, it) }
                    Text(stringResource(R.string.shazam_source_found, playlist.name, service) + (count?.let { " ($it)" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.shazam_source_found_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        else -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(ShazamGlyph, null, Modifier.size(24.dp), tint = shazamTint())
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.shazam_howto_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Text(stringResource(R.string.shazam_howto_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                val hostConnected = (lookup as? ShazamLookup.Missing)?.hostConnected == true
                if (!hostConnected) {
                    Text(stringResource(R.string.shazam_howto_connect), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.shazam_howto_retry)) }
                    if (!hostConnected) FilledTonalButton(onClick = onConnect) { Text(stringResource(R.string.empty_syncs_cta_accounts)) }
                }
            }
        }
    }
    (lookup as? ShazamLookup.Missing)?.errors?.forEach {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

private suspend fun loadPlaylists(ctx: android.content.Context, providerId: String, forTarget: Boolean): Loaded {
    val p = Providers.byId(providerId) ?: return Loaded.Ok(emptyList())
    // Servizio non collegato (es. playlist pubblica da link): niente elenco, nessun errore.
    if (!p.isConnected(ctx)) return Loaded.Ok(emptyList())
    return try {
        val lists = p.playlists(ctx)
        // "Brani preferiti": come origine dove il servizio li espone, come destinazione dove si possono scrivere.
        Loaded.Ok(p.libraryEntries(ctx, asTarget = forTarget) + lists)
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
        Loaded.Failed(e.userMessage(ctx), network = com.xlollx.songport.net.NetError.isNetwork(e))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ProviderPicker(
    available: List<MusicProvider>, selected: String,
    link: Boolean = false, linkSelected: Boolean = false, onLink: () -> Unit = {},
    shazam: Boolean = false, shazamSelected: Boolean = false, onShazam: () -> Unit = {},
    radio: Boolean = false, radioSelected: Boolean = false, onRadio: () -> Unit = {},
    onConnect: (() -> Unit)? = null,
    onSelect: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val connectLabel = stringResource(R.string.connect)
    // A row of tiles that scrolls: with several accounts and personal servers there can be many.
    val linkLabel = stringResource(R.string.editor_source_link)
    val shazamLabel = stringResource(R.string.editor_source_shazam)
    val radioLabel = stringResource(R.string.editor_source_radio)
    val tiles = available.map { ServiceTile(it.id, it.label(ctx), it) } +
        (if (link) listOf(ServiceTile(LINK_KEY, linkLabel, icon = Icons.Filled.Link)) else emptyList()) +
        (if (shazam) listOf(ServiceTile(SHAZAM_KEY, shazamLabel, icon = ShazamGlyph, brandColor = ServiceMarks.SHAZAM_COLOR)) else emptyList()) +
        (if (radio) listOf(ServiceTile(RADIO_KEY, radioLabel, icon = Icons.Filled.Radio)) else emptyList()) +
        // Last, the way to another service: Accounts.
        (if (onConnect != null) listOf(ServiceTile(CONNECT_KEY, connectLabel, icon = Icons.Filled.Add, action = true)) else emptyList())
    val current = when { linkSelected -> LINK_KEY; shazamSelected -> SHAZAM_KEY; radioSelected -> RADIO_KEY; else -> selected }
    ServiceTiles(tiles, current, { key -> when (key) { LINK_KEY -> onLink(); SHAZAM_KEY -> onShazam(); RADIO_KEY -> onRadio(); CONNECT_KEY -> onConnect?.invoke(); else -> onSelect(key) } })
}

/** The "from a link" tile among the services. */
private const val LINK_KEY = "link:"
private const val SHAZAM_KEY = "shazam:"
private const val RADIO_KEY = "radio:"
private const val CONNECT_KEY = "connect:"

/** The picture of a playlist that does not exist yet: a "+" on the target's green. */
@Composable
internal fun NewPlaylistThumb(size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 5)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2FB67A), Color(0xFF0E7C56)))),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(size * 0.5f)) }
}

/**
 * Campo per incollare il link di una playlist pubblica e usarla come origine. [resolveNow]: another place
 * (the source's search) handed the link over, to be read at once as if "Use link" were tapped (#163).
 */
@Composable
private fun LinkImportField(initial: String = "", keep: Boolean = false, resolveNow: androidx.compose.runtime.MutableState<Boolean>? = null, onResolved: (String, Playlist, String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // A link pasted and not looked up yet is still there after a rotation.
    var text by rememberSaveable { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // A link of a service this build cannot read says so as it is pasted, before "Use link" has nothing to say but "not recognised" (#163).
    val unreadable = rememberUnreadableLink(text)

    fun use() {
        error = null
        busy = true
        scope.launch {
            // Short share links (open.spotify.com/s/…) are followed to the playlist first.
            val ref = com.xlollx.songport.sync.LinkResolver.resolve(ctx, text)
            // A Spotify link opens with whichever Spotify route is connected, web or official.
            val provider = ref?.let { r ->
                val named = com.xlollx.songport.providers.linkProvider(ctx, r.providerId)
                named?.takeIf { it.canRead(ctx, r.playlistId) }
                    ?: Providers.connectors().firstOrNull { it.familyName == named?.familyName && it.canRead(ctx, r.playlistId) }
                    ?: named
            }
            if (ref == null || provider == null) {
                // A service this build cannot read is named, not "not recognised".
                error = unreadableLinkSentence(ctx, text, ref) ?: ctx.getString(R.string.link_invalid)
            } else if (!provider.canRead(ctx, ref.playlistId)) {
                error = ctx.getString(R.string.link_not_connected, provider.displayName)
            } else {
                // No name when the service will not say yet: the run fills it in. A
                // link-only source has nothing else to go on: its error (a private set) shows here.
                val got = runCatching { provider.playlistInfo(ctx, ref.playlistId) }
                val failed = got.exceptionOrNull()?.takeIf { provider.reportsLinkErrors(ref.playlistId) && it !is kotlinx.coroutines.CancellationException }
                if (failed != null) {
                    error = failed.message ?: ctx.getString(R.string.error_generic)
                } else {
                    val info = got.getOrElse { Playlist(ref.playlistId, "", ownedByMe = false) }
                    val pasted = text.trim()
                    if (!keep) text = ""
                    onResolved(provider.id, info, pasted)
                }
            }
            busy = false
        }
    }
    LaunchedEffect(Unit) {
        if (resolveNow != null && resolveNow.value) {
            resolveNow.value = false
            // The field may come back with what it held the last time the sheet showed it: the link handed over is the one to read.
            text = initial
            if (text.isNotBlank()) use()
        }
    }

    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; error = null },
            label = { Text(stringResource(R.string.link_paste)) },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(enabled = !busy && text.isNotBlank(), onClick = { use() }) { Text(stringResource(R.string.link_use)) }
        }
        if (busy) Text(stringResource(R.string.link_resolving), style = MaterialTheme.typography.bodySmall)
        (error ?: unreadable)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** The periodic coffee card: two lines, two buttons, gone at the next open whatever is tapped. */
@Composable
private fun CoffeeCard() {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Favorite, null, tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.support_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.support_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { SupportPrompt.closeNudge(store) }) { Text(stringResource(R.string.support_prompt_later)) }
                    TextButton(onClick = {
                        openSupport(ctx)
                        SupportPrompt.closeNudge(store)
                    }) { Text(stringResource(R.string.support_row)) }
                }
            }
        }
    }
}

/** La richiesta di contributo: cosa ha appena fatto l'app, perche' e' gratis, un tocco per offrire un caffe'. */
private fun crowdKey(c: com.xlollx.songport.sync.Timing.Crowd) = c.service + ":" + c.jobIds.sorted().joinToString(",")

/** "Got it" holds for that service while its crowd is no larger: run times of syncs every few hours drift, and the group with them. */
private fun crowdDismissed(c: com.xlollx.songport.sync.Timing.Crowd, seen: String?): Boolean {
    val service = seen?.substringBefore(':', "") ?: return false
    return service == c.service && c.jobIds.size <= seen.substringAfter(':').split(',').count { it.isNotEmpty() }
}

/** The services where many syncs at once can be turned away (MusicProvider.spreadSchedules). */
private fun spreads(id: String): Boolean = Providers.byId(id)?.spreadSchedules == true

/** Several syncs reach one service at the same time: why that can fail, and two ways out. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CrowdCard(crowd: com.xlollx.songport.sync.Timing.Crowd, onDismiss: () -> Unit, onShow: () -> Unit, onSpread: (() -> Unit)?) {
    val name = Providers.byId(crowd.service)?.displayName ?: crowd.service
    val ink = MaterialTheme.colorScheme.onSecondaryContainer
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Schedule, null, Modifier.size(20.dp), tint = ink)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.crowd_title, name, crowd.at), style = MaterialTheme.typography.titleMedium, color = ink)
            }
            Text(stringResource(R.string.crowd_body), style = MaterialTheme.typography.bodyMedium, color = ink)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End), verticalArrangement = Arrangement.Center) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_got_it), color = ink) }
                TextButton(onClick = onShow) { Text(stringResource(R.string.crowd_show), color = ink) }
                if (onSpread != null) FilledTonalButton(onClick = onSpread) { Text(stringResource(R.string.crowd_spread)) }
            }
        }
    }
}

/** The new times, one row per sync, old one struck through: nothing changes until Confirm. */
@Composable
private fun SpreadDialog(jobs: List<com.xlollx.songport.model.SyncJob>, crowd: com.xlollx.songport.sync.Timing.Crowd, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val times = remember(jobs, crowd) { com.xlollx.songport.sync.Timing.spread(jobs, crowd, sensitive = ::spreads) }
    val group = jobs.filter { it.id in crowd.jobIds }
    val name = Providers.byId(crowd.service)?.displayName ?: crowd.service
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.spread_title, name)) },
        // A list of its own: it scrolls, under the line above it.
        scroll = false,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.spread_body), style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(group, key = { it.id }) { j ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(j.name.ifBlank { j.source.playlistName }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                            val new = times[j.id]
                            // A sync every few hours keeps its rhythm: it shows it, marked as staying.
                            if (new == null) Text(
                                stringResource(R.string.spread_stays, if (com.xlollx.songport.sync.Timing.timed(j)) j.at.orEmpty() else timingLabel(j)),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            )
                            else {
                                Text(j.at.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
                                Text(" → ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(new, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MainButton(onClick = {
                val store = Store.get(ctx)
                jobs.filter { it.id in times }.forEach { j ->
                    val moved = j.copy(at = times.getValue(j.id))
                    store.upsertJob(moved)
                    com.xlollx.songport.sync.Scheduler.apply(ctx, moved)
                }
                onDismiss()
            }) { Text(stringResource(R.string.spread_confirm)) }
        },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * "Keep it up to date on its own?", under a sync's first good run by hand (sync/ScheduleOffer): one tap
 * on Every day or Every week schedules it, "No thanks" closes it for good. A card in the list, not a
 * dialog: nothing waits on it and the rest of the screen works as it did.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ScheduleOfferCard(job: SyncJob, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val weekday = java.time.LocalDate.now().dayOfWeek.value
    // What each choice makes of the sync, worked out by the very change a tap makes: its timing in words, for the confirmation.
    val daily = timingLabel(remember(job) { ScheduleOffer.accepted(StoreData(jobs = listOf(job)), job.id, ScheduleOffer.DAILY, weekday).jobs.first() })
    val weekly = timingLabel(remember(job, weekday) { ScheduleOffer.accepted(StoreData(jobs = listOf(job)), job.id, ScheduleOffer.WEEKLY, weekday).jobs.first() })
    fun accept(every: Int, timing: String) {
        val outcome = ManyChange.apply(ctx) { ScheduleOffer.accepted(it, job.id, every, weekday) }
        onMessage(ManyChange.problem(ctx, outcome) ?: ctx.getString(R.string.schedule_offer_done, timing))
    }
    val goesOn = DailyResume.active(store.state.collectAsState().value, job.id) != null
    // A neutral card, the choices as filled buttons: a tonal button would be the card's own colour on a tinted one.
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Schedule, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                // Read out when it appears, without taking the focus.
                Text(
                    stringResource(R.string.schedule_offer_title), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                )
            }
            Text(
                stringResource(if (goesOn) R.string.schedule_offer_body_resume else R.string.schedule_offer_body, job.name.ifBlank { job.source.playlistName }),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { store.update { ScheduleOffer.answered(it, job.id) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.schedule_offer_no))
                }
                Button(onClick = { accept(ScheduleOffer.DAILY, daily) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.alerts_daily)) }
                Button(onClick = { accept(ScheduleOffer.WEEKLY, weekly) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.alerts_weekly)) }
            }
        }
    }
}

@Composable
private fun SupportCard(report: com.xlollx.songport.model.SyncReport) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val count = remember(report.added) { java.text.NumberFormat.getIntegerInstance().format(report.added) }
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.support_prompt_title, count), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(stringResource(R.string.support_prompt_body, report.jobName), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { SupportPrompt.close(store) }) {
                    Text(stringResource(R.string.support_prompt_later), color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = {
                    openSupport(ctx)
                    SupportPrompt.close(store)
                }) {
                    Icon(Icons.Filled.Favorite, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.support_row))
                }
            }
        }
    }
}

/**
 * The last run in numbers: added, removed, not found, and the playlist's size, large enough to
 * read at a glance; under them the last runs as a strip of marks (filled: ok, red: failed), oldest
 * on the left, so a sync that keeps failing shows before anyone opens the log.
 */
@Composable
private fun RunStats(
    color: String?, r: SyncReport, history: List<SyncReport>,
    onAdded: () -> Unit, onRemoved: () -> Unit, onNotFound: () -> Unit, onTracks: (() -> Unit)?,
    /** A medium card: shorter tiles, closer to the run history. */
    compact: Boolean = false,
    /** The playlist's size when the card knows it otherwise (a multi sync: its source's). */
    inPlaylist: Int? = null,
    /** A multi sync: the last tile counts the songs all its playlists have. */
    ofGroup: Boolean = false,
) {
    val brush = jobControlBrush(color)
    val ink = jobInk(color)
    // Each figure opens what it counts: the tracks added, removed or not found, or the playlist itself.
    // Equal heights: a label that needs two lines (German, large fonts) doesn't make its tile taller than the rest.
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat(if (r.added > 0) "+${r.added}" else "0", stringResource(R.string.stat_added), Modifier.weight(1f), brush, ink ?: MaterialTheme.colorScheme.primary, onAdded.takeIf { r.added > 0 }, compact = compact)
        Stat(if (r.removed > 0) "−${r.removed}" else "0", stringResource(R.string.stat_removed), Modifier.weight(1f), brush, onClick = onRemoved.takeIf { r.removed > 0 }, compact = compact)
        Stat("${r.unmatched.size}", stringResource(R.string.stat_not_found), Modifier.weight(1f), brush, if (r.unmatched.isNotEmpty()) MaterialTheme.colorScheme.tertiary else null, onNotFound.takeIf { r.unmatched.isNotEmpty() }, compact = compact)
        // The tile opens the synced playlist, so it counts that one: what it held before the run, plus
        // and minus this run's changes. A source that replaces its songs (a daylist) without Mirror
        // removals leaves the target larger than the source: +43 on 50 reads 93, not 50.
        val size = inPlaylist ?: r.inTarget
        // Apart from this run's figures: a thin rule, then the playlist's size in an outlined tile.
        androidx.compose.material3.VerticalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
        Stat("$size", stringResource(if (ofGroup) R.string.stat_tracks else R.string.stat_in_playlist), Modifier.weight(1f), onClick = onTracks, outlined = true, compact = compact)
    }
    if (history.size >= 2) {
        Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
        val style = RunHistoryStyle.of(Store.get(LocalContext.current).state.collectAsState().value.settings.runHistoryStyle)
        RunHistory(history, style, ink ?: MaterialTheme.colorScheme.primary,
            pluralStringResource(R.plurals.stat_history, history.size, history.size, history.count { !it.ok }))
    }
}

@Composable
internal fun Stat(value: String, label: String, modifier: Modifier, brush: Brush? = null, tint: Color? = null, onClick: (() -> Unit)? = null, outlined: Boolean = false, compact: Boolean = false) {
    val line = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp))
            .let {
                when {
                    // A state, not a result: no fill, a dashed outline.
                    outlined -> it.drawBehind {
                        val stroke = 1.5.dp.toPx()
                        drawRoundRect(
                            line, topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx() - stroke / 2),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                        )
                    }
                    brush != null -> it.background(brush)
                    else -> it.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                }
            }
            .let { if (onClick != null) it.clickable(onClickLabel = label, onClick = onClick) else it }
            .padding(vertical = if (compact) 6.dp else 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // A long figure ("+1150", "12345") shrinks to fit its tile instead of losing its last digits.
        val ink = tint ?: MaterialTheme.colorScheme.onSurface
        val big = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall
        androidx.compose.foundation.text.BasicText(
            value,
            style = big.copy(fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center),
            maxLines = 1,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = big.fontSize, stepSize = 1.sp),
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/**
 * A small card's figures: one row of small marks, each an icon and a number (added, removed, not
 * found, then the playlist's size apart, outlined), read out with its words. Each opens what it
 * counts, as the large card's tiles do.
 */
@Composable
private fun SmallStats(
    color: String?, r: SyncReport, onAdded: () -> Unit, onRemoved: () -> Unit, onNotFound: () -> Unit, onTracks: (() -> Unit)?,
    modifier: Modifier = Modifier.fillMaxWidth(),
    inPlaylist: Int? = null,
    ofGroup: Boolean = false,
) {
    val brush = jobControlBrush(color)
    val ink = jobInk(color)
    val size = inPlaylist ?: r.inTarget
    val line = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    @Composable
    fun Mark(icon: ImageVector, value: Int, label: String, modifier: Modifier, tint: Color? = null, onClick: (() -> Unit)?, outlined: Boolean = false) {
        val shape = RoundedCornerShape(10.dp)
        Row(
            modifier.height(28.dp).clip(shape)
                .let { if (outlined) it.border(1.dp, line, shape) else if (brush != null) it.background(brush) else it.background(MaterialTheme.colorScheme.surfaceContainerHigh) }
                .let { if (onClick != null) it.clickable(onClickLabel = label, onClick = onClick) else it }
                .semantics(mergeDescendants = true) { contentDescription = "$value $label" }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, Modifier.size(14.dp), tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Text("$value", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = tint ?: MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Mark(Icons.Filled.Add, r.added, stringResource(R.string.stat_added), Modifier.weight(1f), if (r.added > 0) ink ?: MaterialTheme.colorScheme.primary else null, onAdded.takeIf { r.added > 0 })
        Mark(Icons.Filled.Remove, r.removed, stringResource(R.string.stat_removed), Modifier.weight(1f), onClick = onRemoved.takeIf { r.removed > 0 })
        Mark(Icons.Filled.SearchOff, r.unmatched.size, stringResource(R.string.stat_not_found), Modifier.weight(1f), if (r.unmatched.isNotEmpty()) MaterialTheme.colorScheme.tertiary else null, onNotFound.takeIf { r.unmatched.isNotEmpty() })
        Mark(Icons.AutoMirrored.Filled.QueueMusic, size, stringResource(if (ofGroup) R.string.stat_tracks else R.string.stat_in_playlist), Modifier.weight(1.3f), onClick = onTracks, outlined = true)
    }
}

/** Which list a figure on the card opens, from which run; [group]: a multi sync's run, its added and removed listed song by song. */
private data class StatList(val kind: Kind, val report: SyncReport, val group: GroupRunLists? = null) {
    enum class Kind { ADDED, REMOVED, NOT_FOUND }
}

/** The tracks behind a figure: what the last run added, removed or could not find. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatListSheet(list: StatList, onDismiss: () -> Unit) {
    val r = list.report
    val (title, lines, total) = when (list.kind) {
        StatList.Kind.ADDED -> Triple(stringResource(R.string.stat_list_added), r.addedTracks.map { it.toString() }, r.added)
        StatList.Kind.REMOVED -> Triple(stringResource(R.string.stat_list_removed), r.removedTracks.map { it.toString() }, r.removed)
        StatList.Kind.NOT_FOUND -> Triple(stringResource(R.string.stat_list_not_found), r.unmatched, r.unmatched.size)
    }
    // A multi sync: one row per song over its targets, not once per target.
    val group = list.group
    if (group != null && list.kind != StatList.Kind.NOT_FOUND) return GroupStatListSheet(title, r, group, list.kind == StatList.Kind.ADDED, onDismiss)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(formatDate(r.startedEpoch), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            // Reports from before this list existed only kept the count.
            if (lines.isEmpty()) Text(stringResource(R.string.stat_list_unavailable), style = MaterialTheme.typography.bodyMedium)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(lines.size) { i -> Text(lines[i], style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (lines.isNotEmpty() && total > lines.size) item {
                    Text(stringResource(R.string.stat_list_more, total - lines.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}


/** What a sync's card says about it: a few words, their tone, an icon, and what a tap does (if anything). */
private class CardStatusInfo(val text: String, val tone: Tone, val icon: ImageVector?, val live: Boolean = false, val onClick: (() -> Unit)? = null)

@Composable
private fun StatusChip(info: CardStatusInfo) {
    val click = info.onClick
    if (click != null) ActionPill(info.text, info.tone, info.icon ?: Icons.Filled.Warning, click)
    else if (info.live && richMotion()) StatusPill(info.text, info.tone, leading = { Equalizer(toneContent(info.tone), 13.dp) })
    else StatusPill(info.text, info.tone, info.icon)
}

/** The status as a small badge on the services' logos: its icon in its tone; a tap acts, or says the words. */
@Composable
private fun StatusBadge(info: CardStatusInfo, modifier: Modifier) {
    // A tap shows the status in a small bubble over the badge; it goes after a few seconds or a tap elsewhere.
    var tip by remember { mutableStateOf(false) }
    LaunchedEffect(tip) { if (tip) { delay(3000); tip = false } }
    Box(modifier) {
        Box(
            Modifier.size(20.dp).clip(CircleShape).background(toneBackground(info.tone))
                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                .clickable(onClickLabel = info.text) { info.onClick?.invoke() ?: run { tip = true } }
                .semantics { contentDescription = info.text },
            contentAlignment = Alignment.Center,
        ) {
            if (info.live && richMotion()) Equalizer(toneContent(info.tone), 11.dp)
            else Icon(info.icon ?: Icons.Filled.Info, null, tint = toneContent(info.tone), modifier = Modifier.size(12.dp))
        }
        if (tip) BubbleOver(info.text) { tip = false }
    }
}

/**
 * A small bubble above its parent (below when there is no room), its tip on the parent's centre even
 * when the bubble is pushed in from the screen's edge. Material's tooltip put the tip off the badge.
 */
@Composable
private fun BubbleOver(text: String, onDismiss: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { 2.dp.roundToPx() }
    val margin = with(density) { 8.dp.roundToPx() }
    var tipX by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var below by remember { mutableStateOf(false) }
    val place = remember {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val mid = anchorBounds.center.x
                val x = (mid - popupContentSize.width / 2).coerceIn(margin, maxOf(margin, windowSize.width - popupContentSize.width - margin))
                val above = anchorBounds.top - popupContentSize.height - gap
                below = above < 0
                tipX = (mid - x).toFloat()
                return androidx.compose.ui.unit.IntOffset(x, if (below) anchorBounds.bottom + gap else above)
            }
        }
    }
    val bg = MaterialTheme.colorScheme.inverseSurface
    androidx.compose.ui.window.Popup(popupPositionProvider = place, onDismissRequest = onDismiss, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        Box(
            Modifier.drawBehind {
                val c = 6.dp.toPx()
                val r = 8.dp.toPx()
                val top = if (below) c else 0f
                val bottom = if (below) size.height else size.height - c
                drawRoundRect(bg, topLeft = Offset(0f, top), size = Size(size.width, bottom - top), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
                val x = tipX.coerceIn(r, size.width - r)
                val path = androidx.compose.ui.graphics.Path().apply {
                    if (below) { moveTo(x - c, c); lineTo(x, 0f); lineTo(x + c, c) } else { moveTo(x - c, bottom); lineTo(x, size.height); lineTo(x + c, bottom) }
                    close()
                }
                drawPath(path, bg)
            }.padding(top = if (below) 6.dp else 0.dp, bottom = if (below) 0.dp else 6.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.inverseOnSurface)
        }
    }
}

/** The Syncs tab with no sync yet: what to do first, by whether a service is connected. */
@Composable
private fun EmptySyncs(ctx: android.content.Context, onIdea: (Idea) -> Unit, onTour: (() -> Unit)?, onGoToAccounts: () -> Unit, begun: KeyProgress?, onContinueKey: (String) -> Unit) {
    val anyConnected = remember { Connections.connected(ctx.env, Providers.connectors().filter { it.requiresAuth }).isNotEmpty() }
    // With a service connected: what one service alone can do, a tap away, under the usual words.
    val primary = remember { ServiceIdeas.connected(ctx).firstOrNull() }
    if (anyConnected && primary != null) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 100.dp + LocalBottomBarInset.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.Sync, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.empty_syncs_title), style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(
                stringResource(R.string.empty_syncs_body_connected), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (begun != null) KeyProgressCard(begun, onContinue = { onContinueKey(begun.service) }, onDismiss = { KeyProgressStore.of(ctx).hide(begun.service) })
            ServiceIdeasCard(primary, onIdea = onIdea)
            if (onTour != null) TextButton(onClick = onTour, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.tour_offer)) }
        }
    } else if (begun != null) {
        // Nothing connected yet and a key left midway: where it was, and on from there.
        EmptyState(
            Icons.Filled.Sync, stringResource(R.string.empty_syncs_title), keyProgressLine(begun),
            stringResource(R.string.connect_continue), { onContinueKey(begun.service) },
            secondaryLabel = stringResource(R.string.key_connect_other), onSecondary = onGoToAccounts,
        )
    } else if (anyConnected) {
        EmptyState(
            Icons.Filled.Sync, stringResource(R.string.empty_syncs_title), stringResource(R.string.empty_syncs_body_connected),
            secondaryLabel = stringResource(R.string.tour_offer), onSecondary = onTour,
        )
    } else {
        EmptyState(
            Icons.Filled.Sync, stringResource(R.string.empty_syncs_title), stringResource(R.string.empty_syncs_body),
            stringResource(R.string.empty_syncs_cta_accounts), onGoToAccounts,
            secondaryLabel = stringResource(R.string.tour_offer), onSecondary = onTour,
        )
    }
}

/** The pinned Sync-all row's scrim: the page's colour, fading out at its lower edge. */
@Composable
private fun pinnedScrim(): Brush {
    val page = LocalThemeLook.current.tokens.pageTop?.takeIf { LocalThemeLook.current.material != Material.NONE } ?: MaterialTheme.colorScheme.background
    return Brush.verticalGradient(0f to page, 0.75f to page.copy(alpha = 0.94f), 1f to page.copy(alpha = 0f))
}

/** A large card's last runs as the previews draw them: a label, then ten equal blocks (a failed run red, the rest still to come). */
@Composable
private fun HistoryStrip(history: List<SyncReport>, color: Color, label: String, square: Boolean) {
    val runs = history.takeLast(10)
    val shape = RoundedCornerShape(if (square) 2.dp else 4.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0 until 10) {
                val r = runs.getOrNull(i)
                Box(
                    Modifier.weight(1f).height(if (square) 12.dp else 16.dp).clip(shape)
                        .background(when { r == null -> MaterialTheme.colorScheme.surfaceContainerHighest; r.ok -> color.copy(alpha = 0.85f); else -> MaterialTheme.colorScheme.error }),
                )
            }
        }
    }
}

/** The header's "Sync all": a round button beside the bell and the cup; at work, a ring with how many run. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HeaderSyncAll(tally: SyncState.Tally, onClick: () -> Unit) {
    val haptic = rememberConfirmHaptic()
    val runningCount = tally.total
    val busy = runningCount > 0
    val painted = !busy && themeActionBrush() != null
    val words = when {
        tally.allPaused -> pluralStringResource(R.plurals.syncs_paused, runningCount, runningCount)
        tally.somePaused -> stringResource(R.string.syncs_running_paused, tally.running, tally.paused)
        busy -> pluralStringResource(R.plurals.syncs_running, runningCount, runningCount)
        else -> stringResource(R.string.sync_all)
    }
    // A round button the size of the bell and the cup: its words for TalkBack and on a long press.
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(words) } },
        state = androidx.compose.material3.rememberTooltipState(),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).testTag(HEADER_SYNC_ALL_TAG)
                .clickable(role = Role.Button, onClickLabel = words) { if (!busy || tally.allPaused) haptic(); onClick() }
                .semantics { contentDescription = words },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier.size(40.dp).then(if (painted) Modifier.themeAction(CircleShape) else Modifier),
                shape = CircleShape,
                color = if (busy) MaterialTheme.colorScheme.secondaryContainer else themeActionContainer(),
                contentColor = if (busy) MaterialTheme.colorScheme.onSecondaryContainer else onThemeAction(),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when {
                        tally.allPaused -> Icon(Icons.Filled.Pause, null, Modifier.size(20.dp))
                        busy -> {
                            CircularProgressIndicator(Modifier.fillMaxSize().padding(3.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.primary)
                            Text("$runningCount", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                        else -> Icon(Icons.Filled.Sync, null, Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

/** The header's Sync all, and the list's ⋮ and magnifier (for the UI tests). */
const val HEADER_SYNC_ALL_TAG = "header-sync-all"
const val SYNCS_MENU_TAG = "syncs-menu"
const val SYNC_SEARCH_OPEN_TAG = "sync-search-open"

/** The list's menu on its status line: what the cards show (the "?"), select syncs, cards or tiles. */
@Composable
private fun SyncsListMenu(canSelect: Boolean, viewToggle: Boolean, minimal: Boolean, onSelect: () -> Unit, onToggleView: () -> Unit) {
    val help = LocalHelpButtons.current
    if (!help && !canSelect && !viewToggle) return
    var open by remember { mutableStateOf(false) }
    var helpOpen by rememberSaveable { mutableStateOf(false) }
    val helpName = stringResource(R.string.help_cards_title)
    val helpCd = stringResource(R.string.help_cd, helpName)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp).testTag(SYNCS_MENU_TAG)) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.syncs_menu), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (help) androidx.compose.material3.DropdownMenuItem(
                text = { Text(helpName) }, onClick = { open = false; helpOpen = true },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.HelpOutline, null) },
                modifier = Modifier.semantics { contentDescription = helpCd },
            )
            if (canSelect) androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.bulk_select_syncs)) }, onClick = { open = false; onSelect() },
                leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) }, modifier = Modifier.testTag(SELECT_SYNCS_TAG),
            )
            if (viewToggle) androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(if (minimal) R.string.syncs_view_cards else R.string.syncs_view_tiles)) }, onClick = { open = false; onToggleView() },
                leadingIcon = { Icon(if (minimal) Icons.Filled.ViewAgenda else Icons.Filled.GridView, null) },
            )
        }
    }
    if (helpOpen) HelpSheet(helpName, CARD_HELP.toList()) { helpOpen = false }
}


/** One filter's three-way choice in the sync editor: follow Settings (with what it says now), always, never. */
@Composable
private fun FilterModeRow(title: String, mode: FilterMode, tag: String, followNow: String, onPick: (FilterMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        RadioRows(
            listOf(FilterMode.FOLLOW to R.string.filter_follow, FilterMode.ON to R.string.filter_always, FilterMode.OFF to R.string.filter_never),
            mode, Modifier.testTag(tag), tagOf = { "${tag}_${it.name.lowercase()}" }, onPick = onPick,
        )
        if (mode == FilterMode.FOLLOW) Text(followNow, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
