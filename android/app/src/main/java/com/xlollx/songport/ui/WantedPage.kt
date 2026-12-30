package com.xlollx.songport.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.AppTasks
import com.xlollx.songport.sync.LibraryRescan
import com.xlollx.songport.sync.ServerLink
import com.xlollx.songport.sync.Wanted
import com.xlollx.songport.sync.WantedBuy
import com.xlollx.songport.sync.WantedFolderExport
import com.xlollx.songport.sync.WantedToServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.atomic.AtomicInteger

/**
 * The ticks of the page, saved one after the other in the order they were made: finding a song's entry
 * reads the whole list again, too slow for a tap on a list of thousands. The app's, not the page's:
 * leaving the page at once loses none. The folder on the phone, if one is chosen, follows the last of them.
 */
internal object WantedTicks {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val waiting = AtomicInteger()

    fun save(ctx: android.content.Context, ids: List<String>, got: Boolean) {
        val app = ctx.applicationContext
        waiting.incrementAndGet()
        scope.launch {
            try { Wanted.mark(Store.get(app), ids, got) } finally { waiting.decrementAndGet() }
            if (waiting.get() == 0) WantedFolderExport.run(app)
        }
    }
}

/** The list as the page last read it, laid out: made off the main thread. */
private class WantedLay(
    val all: List<Wanted.Want>,
    val sections: List<Wanted.Section>,
    val plan: LibraryRescan.Plan?,
)

/**
 * Tools › Missing on my server ([Wanted]): the songs of the user's playlists that their own server lacks,
 * from what the syncs to it could not find, each once, under the sync that misses it or by album. Ticked = got
 * it. Where the list goes by itself is one row, which opens a page of its own ([WantedWherePage]).
 *
 * [onlySync]: opened from that sync, only its songs. [barHeight] is told how much of the page's end the bar
 * with "Complete" covers, for the snackbar that shows over it.
 */
@Composable
internal fun WantedPage(
    snackbar: SnackbarHostState, onlySync: String?, onAllSyncs: () -> Unit, onGoToSyncs: () -> Unit,
    where: Boolean, onWhere: (Boolean) -> Unit, barHeight: (Dp) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    var byAlbum by rememberSaveable { mutableStateOf(false) }
    var showGot by rememberSaveable { mutableStateOf(false) }
    // Ticked or unticked here: shown at once, and left where they are until the list is changed or left, not to pull the next one under the finger.
    val ticks = remember { mutableStateMapOf<String, Boolean>() }
    var kept by remember(showGot, onlySync) { mutableStateOf(emptySet<String>()) }
    val lay by produceState<WantedLay?>(null, data.jobs, data.reports, data.wanted, data.wantedImports, onlySync, byAlbum, showGot, kept) {
        value = withContext(Dispatchers.Default) {
            // With what this device looked up since each entry was first seen: ISRCs, albums, MusicBrainz ids.
            val all = Wanted.list(ctx.env, data, Wanted.Filter(sync = onlySync, withGot = true)).distinctBy { it.id }
            WantedLay(all, Wanted.sections(all.filter { it.got == showGot || it.id in kept }, data, byAlbum, onlySync), LibraryRescan.plan(data))
        }
    }
    val all = lay?.all.orEmpty()
    // What the store says by now needs no saying over.
    LaunchedEffect(lay) { all.forEach { if (ticks[it.id] == it.got) ticks.remove(it.id) } }
    fun got(w: Wanted.Want) = ticks[w.id] ?: w.got
    val gotCount = all.count { got(it) }
    val open = all.size - gotCount
    fun mark(ws: List<Wanted.Want>, got: Boolean) {
        val ids = ws.filter { got(it) != got }.map { it.id }
        if (ids.isEmpty()) return
        ids.forEach { ticks[it] = got }
        kept = kept + ids
        WantedTicks.save(ctx, ids, got)
    }

    // --- where it goes: the Trackhop server and this phone
    var linkOpen by rememberSaveable { mutableStateOf(false) }
    if (linkOpen) ServerLocksDialog(null, onDismiss = { linkOpen = false }) { linkOpen = false }
    val linked = remember(linkOpen) { ServerLink.isOn(ctx) }
    val server = rememberWantedServer(linked)
    var sending by remember { mutableStateOf(false) }
    // [quietly]: turned on, the first list goes at once; the row says when.
    fun send(quietly: Boolean) {
        sending = true
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { WantedToServer.sendNow(ctx.env, store.data) }
                if (r == null) linkOpen = true else if (!quietly) snackbar.showSnackbar(sentText(ctx, r))
            } finally { sending = false }
        }
    }
    val last = remember(sending, data.reports, data.settings.wantedSendToServer, linked) { WantedToServer.last(ctx.env) }

    // --- the bar at the bottom
    val running by AppTasks.rescan.running.collectAsState()
    val done by AppTasks.rescan.finished.collectAsState()
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        AppTasks.rescan.finished.value = null
        // In the page's scope: clearing [finished] restarts this effect, which would cancel the snackbar (it was never seen).
        scope.launch { snackbar.showSnackbar(r.getOrElse { it.userMessage(ctx) }, duration = SnackbarDuration.Long) }
    }
    val plan = lay?.plan
    val barShown = !where && (plan != null || running)
    var bar by remember { mutableStateOf(0.dp) }
    val covered = if (barShown) bar else 0.dp
    LaunchedEffect(covered) { barHeight(covered) }
    DisposableEffect(Unit) { onDispose { barHeight(0.dp) } }

    // Android may make the page anew while the system's picker is open: the export's answer is waited for in both pages.
    val saver = rememberExportSaver("wanted", snackbar) { all.filter { !got(it) } }
    val listState = rememberLazyListState()
    val bottom = LocalBottomBarInset.current

    if (where) {
        ToolInside(stringResource(R.string.wanted_where_title)) { onWhere(false) }
        WantedWherePage(server, linked, last, open, sending, snackbar, onSend = { send(quietly = it) }, onLink = { linkOpen = true })
        return
    }

    val servers = data.syncs.filter { Wanted.isServer(it.target.provider) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = WindowLayout.READABLE_CONTENT).fillMaxSize().testTag("wanted_list"), state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + bottom + covered),
        ) {
            val whereRow: LazyListScope.() -> Unit = {
                item(key = "where") { WantedWhereRow(linked, server, last, Modifier.padding(vertical = 8.dp)) { onWhere(true) } }
            }
            when {
                lay == null -> item(key = "reading") { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                servers.isEmpty() && all.isEmpty() -> {
                    item(key = "empty") { WantedEmpty(Icons.Outlined.Dns, stringResource(R.string.wanted_none_title), stringResource(R.string.tools_wanted_no_server), onGoToSyncs) }
                }
                servers.none { it.enabled } && all.isEmpty() && onlySync == null -> {
                    whereRow()
                    item(key = "empty") { WantedEmpty(Icons.Outlined.PowerSettingsNew, stringResource(R.string.wanted_off_title), stringResource(R.string.wanted_off_body), onGoToSyncs) }
                }
                else -> {
                    // Opened from one sync's not found: only its songs, with a way back to the whole list.
                    onlySync?.let { id ->
                        item(key = "only") {
                            PageNote(stringResource(R.string.tools_wanted_only_sync, data.syncs.firstOrNull { it.id == id }?.name ?: id), Modifier.padding(bottom = 4.dp)) {
                                TextButton(onClick = onAllSyncs) { Text(stringResource(R.string.tools_wanted_all_syncs)) }
                            }
                        }
                    }
                    if (all.isNotEmpty()) item(key = "count") { WantedCount(open, gotCount, saver) }
                    whereRow()
                    if (all.isNotEmpty()) item(key = "chips") {
                        WantedChips(open, gotCount, showGot, byAlbum, onGot = { showGot = it }, onAlbum = { byAlbum = it })
                    }
                    val sections = lay!!.sections
                    if (sections.isEmpty()) item(key = "nothing") {
                        if (showGot && all.isNotEmpty()) WantedNothing(null, stringResource(R.string.tools_wanted_none_ticked))
                        else WantedNothing(Icons.Filled.Check, stringResource(R.string.tools_wanted_empty))
                    }
                    sections.forEach { s ->
                        item(key = s.key, contentType = "heading") { WantedHeading(s, s.rows.map { it.want }.all { got(it) }) { on -> mark(s.rows.map { it.want }, on) } }
                        itemsIndexed(s.rows, key = { _, r -> "song:" + r.want.id }, contentType = { _, _ -> "song" }) { i, r ->
                            WantedSong(r, s.album, got(r.want), first = i == 0, last = i == s.rows.lastIndex) { on -> mark(listOf(r.want), on) }
                        }
                    }
                }
            }
        }
        if (barShown) {
            val density = LocalDensity.current
            WantedBar(
                plan, running,
                Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = bottom + 12.dp).widthIn(max = 560.dp)
                    .onSizeChanged { bar = with(density) { it.height.toDp() } + 12.dp },
            )
        }
    }
}

/** How many songs are to get, how many are got, and Export; under one another where a large text leaves no room. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WantedCount(open: Int, got: Int, saver: ExportSaver) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Text("$open", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(pluralStringResource(R.plurals.wanted_hero, open, got), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                Button(enabled = open > 0 && saver.working == null, onClick = { menu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    if (saver.working != null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.FileDownload, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.csv_export))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    EXPORTS.forEach { f ->
                        DropdownMenuItem(text = { Text(formatLabel(f)) }, onClick = { menu = false; saver.start(f, f.fileName) })
                    }
                }
            }
        }
        if (saver.working == Wanted.Format.LIDARR) Text(
            stringResource(R.string.tools_wanted_lidarr_working), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

private val EXPORTS = listOf(Wanted.Format.CSV, Wanted.Format.SIMPLE_CSV, Wanted.Format.M3U, Wanted.Format.TEXT, Wanted.Format.JSON, Wanted.Format.LIDARR)

private val Wanted.Format.fileName get() = when (this) {
    Wanted.Format.LIDARR -> "missing-on-my-server-lidarr.json"
    Wanted.Format.SIMPLE_CSV -> "missing-on-my-server-simple.csv"
    else -> "missing-on-my-server.$ext"
}

/** The one row that says whether the list goes anywhere by itself, or what is wrong; it opens the page with all of it. */
@Composable
private fun WantedWhereRow(linked: Boolean, server: WantedServer, last: WantedToServer.Last?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val s = remember { Store.get(ctx) }.state.collectAsState().value.settings
    val lost by produceState<String?>(null, s.wantedFolder) { value = withContext(Dispatchers.IO) { WantedFolderExport.problem(ctx, s.wantedFolder) } }
    val itself = linked && s.wantedSendToServer
    val phone = s.wantedFolder.isNotBlank()
    val wrong = if (linked) last?.failed?.let { sentText(ctx, it) } ?: lost else lost
    val line = wrong ?: listOfNotNull(
        server.folder?.takeIf { linked }?.let { it.ifBlank { stringResource(R.string.wanted_where_no_folder) } },
        if (!linked) null else stringResource(if (itself) R.string.wanted_every_sync else R.string.wanted_by_hand),
        last?.takeIf { linked && it.sentAt > 0 }?.let { sentWhen(ctx, it.sentAt) },
        if (phone) stringResource(if (linked) R.string.wanted_phone_too else R.string.wanted_where_phone) + ": " + com.xlollx.songport.sync.BackupExport.folderLabel(s.wantedFolder) else null,
    ).joinToString(" · ").ifEmpty { stringResource(R.string.wanted_not_set) }
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(LocalThemeLook.current.tokens.card).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 12.dp).testTag("wanted_where"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrefIcon(Icons.Outlined.Dns, danger = wrong != null)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(if (itself) R.string.wanted_goes else R.string.wanted_where_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = if (wrong != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "sent today 09:11", or with the day when it was another. */
internal fun sentWhen(ctx: android.content.Context, at: Long): String {
    val time = DateUtils.formatDateTime(ctx, at, DateUtils.FORMAT_SHOW_TIME)
    return if (DateUtils.isToday(at)) ctx.getString(R.string.wanted_sent_today, time)
    else ctx.getString(R.string.wanted_sent_on, DateUtils.formatDateTime(ctx, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH) + ", " + time)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WantedChips(open: Int, got: Int, showGot: Boolean, byAlbum: Boolean, onGot: (Boolean) -> Unit, onAlbum: (Boolean) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !showGot, onClick = { onGot(false) }, label = { Text(stringResource(R.string.wanted_chip_open, open)) }, modifier = Modifier.testTag("wanted_open"))
            FilterChip(selected = showGot, onClick = { onGot(true) }, label = { Text(stringResource(R.string.wanted_chip_got, got)) }, modifier = Modifier.testTag("wanted_got"))
        }
        FilterChip(selected = byAlbum, onClick = { onAlbum(!byAlbum) }, label = { Text(stringResource(R.string.tools_wanted_by_album)) })
    }
}

private fun day(d: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(d)

/** The sync or the album the songs under it are of, how many and since when; "Select all" where there are several, and an album's own shop button. */
@Composable
private fun WantedHeading(s: Wanted.Section, all: Boolean, onAll: (Boolean) -> Unit) {
    val album = s.album
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            Text(
                if (album != null) album.artist + " — " + album.album.ifBlank { stringResource(R.string.tools_wanted_no_album) } else stringResource(R.string.wanted_from, s.sync!!.syncName),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            )
            Text(pluralStringResource(R.plurals.wanted_group, s.rows.size, s.rows.size, day(s.since)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (s.rows.size > 1) TextButton(onClick = { onAll(!all) }) { Text(stringResource(if (all) R.string.review_clear_selection else R.string.review_select_all), textAlign = TextAlign.End) }
        // An album's row buys the album; one with no album has nothing to search for but its songs, which have their own.
        if (album != null && album.album.isNotBlank()) BuyMenu({ WantedBuy.bandcamp(album.artist, album.album, album = true) }, { WantedBuy.qobuz(album.artist, album.album, qobuzLocale()) }, album.wants.first().id)
    }
}

private fun qobuzLocale() = java.util.Locale.getDefault().let { WantedBuy.qobuzLocale(it.language, it.country) }

/** One song: a tap ticks it as got, a long press shows whole what its lines (two each, for the syncs it is also for) cut. The first and the last of a group are the ends of its card. */
@Composable
private fun WantedSong(r: Wanted.Row, album: Wanted.Album?, got: Boolean, first: Boolean, last: Boolean, onTick: (Boolean) -> Unit) {
    val w = r.want
    val whole = rememberWholeText(w.id)
    val from = r.syncs.joinToString(", ") { it.syncName }
    val details = listOfNotNull(
        // An album's songs are its artist's, but on an album of many.
        w.artistLine.takeIf { it.isNotBlank() && it != album?.artist },
        w.album.takeIf { album == null && it.isNotBlank() },
        from.takeIf { it.isNotEmpty() }?.let { stringResource(if (album == null) R.string.wanted_also else R.string.wanted_from, it) },
        r.since?.let { stringResource(R.string.wanted_since, day(it)) },
    ).joinToString(" · ")
    Column(Modifier.clip(rowShape(first, last)).background(LocalThemeLook.current.tokens.card)) {
        if (!first) HorizontalDivider(Modifier.padding(start = 54.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Row(
            Modifier.fillMaxWidth().semantics { toggleableState = ToggleableState(got) }.wholeText(whole, role = Role.Checkbox) { onTick(!got) }
                .heightIn(min = 60.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (got) Icons.Filled.CheckCircle else Icons.Outlined.Circle, null, Modifier.size(26.dp),
                tint = if (got) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                CutText(
                    w.title, whole, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                    color = if (got) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (got) TextDecoration.LineThrough else null, lines = 2,
                )
                if (details.isNotEmpty()) CutText(details, whole, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, lines = 2)
            }
            if (album == null || album.album.isBlank()) BuyMenu({ WantedBuy.bandcamp(w) }, { WantedBuy.qobuz(w, qobuzLocale()) }, w.id)
        }
    }
}

@Composable
private fun rowShape(first: Boolean, last: Boolean): Shape {
    val none = CornerSize(0.dp)
    val card = MaterialTheme.shapes.large
    return when {
        first && last -> card
        first -> card.copy(bottomStart = none, bottomEnd = none)
        last -> card.copy(topStart = none, topEnd = none)
        else -> RectangleShape
    }
}

/** A small cart icon: its menu opens the store's search page in the browser (plain links, nothing sent from here). */
@Composable
private fun BuyMenu(bandcamp: () -> String, qobuz: () -> String, key: String) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("wanted_buy_$key")) {
            Icon(Icons.Default.ShoppingCart, contentDescription = stringResource(R.string.wanted_buy), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.wanted_buy_bandcamp)) }, onClick = { open = false; openUrl(ctx, bandcamp()) })
            DropdownMenuItem(text = { Text(stringResource(R.string.wanted_buy_qobuz)) }, onClick = { open = false; openUrl(ctx, qobuz()) })
        }
    }
}

/**
 * "Complete" ([LibraryRescan]): there once a song missing on a server that can be asked is ticked as got. The run
 * is the app's ([AppTasks.rescan]): it goes on when the page is left, and the bar says how it stands.
 */
@Composable
private fun WantedBar(plan: LibraryRescan.Plan?, running: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val now by AppTasks.rescanning.collectAsState()
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHighest, tonalElevation = 6.dp, shadowElevation = 8.dp) {
        if (running || plan == null) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(14.dp))
                Text(now, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("wanted_rescanning"))
            }
            return@Surface
        }
        val words: @Composable (Modifier) -> Unit = { m ->
            Column(m.semantics(mergeDescendants = true) {}) {
                Text(pluralStringResource(R.plurals.wanted_ticked, plan.songs, plan.songs), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.wanted_complete_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val button: @Composable (Modifier) -> Unit = { m ->
            Button(onClick = { AppTasks.rescan(ctx, plan) }, modifier = m.heightIn(min = 48.dp).testTag("wanted_rescan")) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.wanted_complete))
            }
        }
        // Side by side, or one under the other where the words would be left a narrow column.
        if (LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 300f) Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { words(Modifier); button(Modifier.fillMaxWidth()) }
        else Row(Modifier.padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) { words(Modifier.weight(1f)); Spacer(Modifier.width(12.dp)); button(Modifier) }
    }
}

/** Nothing to show because of the syncs: what to do, and the way to them. */
@Composable
private fun WantedEmpty(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onGoToSyncs: () -> Unit) =
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { EmptyState(icon, title, body, stringResource(R.string.wanted_go_syncs), onGoToSyncs) }

/** Nothing in this view: said where the songs would be. */
@Composable
private fun WantedNothing(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: String) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) StatusMark(icon, Tone.Ok, size = 64.dp)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = if (icon != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
