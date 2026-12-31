package com.xlollx.songport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.LibraryAddCheck
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.DiscoverSource
import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Records
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.WishlistLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The collection and the wantlist being read and last read, kept while the app runs. */
internal object MyRecordsKept {
    val collection = KeptWork<Discogs.Collection>()
    val wants = KeptWork<Discogs.Wantlist>()
    val search = KeptWork<List<Discogs.Item>>()
    /** A write to Discogs is going on: the buttons that would send another wait. */
    var writing by mutableStateOf(false)
    /** The records added since the lists were read, by release id: a record is not added twice from a search. */
    var addedWant by mutableStateOf(emptySet<Long>())
    var addedOwn by mutableStateOf(emptySet<Long>())
}

/** Test tags: the search field, the button that opens the removal's question, and the button that answers it. */
const val RECORD_SEARCH_TAG = "recordSearch"
const val RECORD_SEARCH_CLOSE_TAG = "recordSearchClose"
const val RECORD_RESULTS_CLOSE_TAG = "recordResultsClose"
const val RECORD_RESULTS_MORE_TAG = "recordResultsMore"
const val RECORD_REMOVE_TAG = "recordRemove"
const val RECORD_REMOVE_CONFIRM_TAG = "recordRemoveConfirm"
const val WISHLIST_SHARE_TAG = "wishlistShare"

/**
 * A change to the user's Discogs lists, run outside the page (it goes on when the screen turns): [work]
 * returns the line to say. The lists shown are the kept ones afterwards, whatever happened (a run of
 * removals that stopped has still removed some), and a failure is said in the user's words.
 */
private fun writeDiscogs(ctx: android.content.Context, snackbar: SnackbarHostState, work: suspend () -> String) {
    if (MyRecordsKept.writing) return
    MyRecordsKept.writing = true
    AppWork.scope.launch {
        val env = ctx.env
        val line = try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { e.userMessage(ctx) }
        Discogs.keptCollection(env)?.let { MyRecordsKept.collection.show("discogs", it) }
        Discogs.keptWantlist(env)?.let { MyRecordsKept.wants.show("discogs", it) }
        MyRecordsKept.writing = false
        snackbar.showSnackbar(line)
    }
}

/**
 * The records bought while Discogs asked to slow down come off the wantlist once its window is over
 * ([wait], plus a second), outside the page; the lists shown follow. The next open of the wantlist
 * does it too, should this not run (the app closed meanwhile).
 */
private fun finishWantlistLater(ctx: android.content.Context, wait: Long) {
    val env = ctx.env
    AppWork.scope.launch {
        kotlinx.coroutines.delay(wait + 1_000)
        runCatching { Discogs.finishPending(env) }.onSuccess { done ->
            if (done > 0) Discogs.keptWantlist(env)?.let { MyRecordsKept.wants.show("discogs", it) }
        }
    }
}

/**
 * Back on the page after a while away (Discogs opened in the browser, a record added or removed
 * there): read anew, so the change shows without a tap on Refresh. Not within a minute of the last
 * read, so switching apps back and forth does not spend Discogs' 60 calls a minute.
 */
@Composable
private fun BackFromDiscogs(k: KeptWork<*>, read: () -> Unit) {
    // A plain holder, not state: leaving the app must not draw the page again.
    val leftAt = remember { longArrayOf(0L) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        val away = leftAt[0] > 0 && android.os.SystemClock.elapsedRealtime() - leftAt[0] >= BACK_REREAD_MS
        if (away && !k.running) read()
        onPauseOrDispose { leftAt[0] = android.os.SystemClock.elapsedRealtime() }
    }
}

/** Away at least this long, the page reads Discogs again on its return. */
private const val BACK_REREAD_MS = 60_000L

/** Test tag of the alert button of a wanted record. */
const val WANT_ALERT_TAG = "wantAlert"

/** The records shown before "Show all". */
private const val FIRST_RECORDS = 30

/**
 * Discover › My records: the user's Discogs collection (covers, Discogs' own estimate of its value,
 * "My records as a playlist") and wantlist (what is for sale and from which price, and an alert per
 * record), read with their personal token ([Discogs]). A record opens its page on Discogs.
 */
@Composable
internal fun MyRecordsPage(snackbar: SnackbarHostState, onNewSync: (SyncJob.() -> SyncJob) -> Unit) {
    val ctx = LocalContext.current
    var tokenOpen by rememberSaveable { mutableStateOf(false) }
    if (tokenOpen) DiscogsTokenDialog { tokenOpen = false }
    val hasToken = remember(tokenOpen) { Records.token(ctx.env) != null }
    if (!hasToken) {
        ToolEmpty(stringResource(R.string.myrecords_need_token)) { OutlinedButton(onClick = { tokenOpen = true }) { Text(stringResource(R.string.records_token_title)) } }
        return
    }
    var tab by rememberSaveable { mutableStateOf(0) }
    RecordSearch(snackbar)
    ToolSegmented(listOf(stringResource(R.string.myrecords_tab_collection), stringResource(R.string.myrecords_tab_wantlist)), tab) { tab = it }
    if (tab == 0) CollectionTab(snackbar, onNewSync) else WantlistTab(snackbar)
    // Discogs' terms: its data with this line, linking to it.
    Text(
        Records.ATTRIBUTION, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { openUrl(ctx, "https://www.discogs.com/") }.padding(vertical = 4.dp),
    )
    Text(stringResource(R.string.myrecords_no_buy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = { tokenOpen = true }) { Text(stringResource(R.string.records_token_title)) }
}

/** Reads with [work], saying a failure in the user's words. */
private fun <T> readDiscogs(ctx: android.content.Context, work: KeptWork<T>, key: String = "discogs", read: suspend ((Int, Int) -> Unit) -> T) {
    work.start(key) { progress ->
        try { read(progress) } catch (e: CancellationException) { throw e } catch (e: Exception) { throw Exception(e.userMessage(ctx)) }
    }
}

@Composable
private fun <T> ReadState(work: KeptWork<T>, onRetry: () -> Unit) {
    if (work.running) ToolLoading(stringResource(R.string.myrecords_reading), progress = work.progress?.takeIf { it.second > 1 }?.let { it.first.toFloat() / it.second })
    work.error?.let { ToolError(it.ifBlank { stringResource(R.string.error_generic) }, onRetry = { work.error = null; onRetry() }) }
}

/**
 * Find a record on Discogs (artist and title, or a barcode) and put it on the wantlist or in the
 * collection. A record already in one says so instead of offering it again: the collection takes a
 * second copy of a record it has, which is not what a second tap means.
 */
@Composable
private fun RecordSearch(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val env = ctx.env
    val k = MyRecordsKept.search
    var text by rememberSaveable { mutableStateOf("") }
    // The results close with the X (or when the field is emptied) and open again with the next search.
    var closed by rememberSaveable { mutableStateOf(false) }
    // Only the first few results show until the user asks for all of them: the own lists stay near.
    var expanded by rememberSaveable { mutableStateOf(false) }
    fun go() { if (text.isNotBlank() && !k.running) { closed = false; expanded = false; readDiscogs(ctx, k, key = text.trim()) { Discogs.search(env, text) } } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { text = it.take(80); if (text.isEmpty()) closed = true }, singleLine = true,
            label = { Text(stringResource(R.string.myrecords_search_label)) },
            trailingIcon = if (text.isEmpty()) null else ({
                IconButton(onClick = { text = ""; closed = true }, modifier = Modifier.testTag(RECORD_SEARCH_CLOSE_TAG)) {
                    Icon(Icons.Filled.Close, stringResource(R.string.chooser_clear_search))
                }
            }),
            supportingText = { Text(stringResource(R.string.myrecords_search_note)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go() }),
            modifier = Modifier.weight(1f).testTag(RECORD_SEARCH_TAG),
        )
        TextButton(onClick = { go() }, enabled = text.isNotBlank() && !k.running) { Text(stringResource(R.string.myrecords_search_go)) }
    }
    ReadState(k) { go() }
    if (closed || text.isBlank()) return
    val found = k.result?.takeIf { !k.running } ?: return
    if (found.isEmpty()) { Text(stringResource(R.string.myrecords_search_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    val own = MyRecordsKept.collection.result
    val want = MyRecordsKept.wants.result
    val ownIds = remember(own, MyRecordsKept.addedOwn) { ((own ?: Discogs.keptCollection(env))?.items.orEmpty().map { it.id } + MyRecordsKept.addedOwn).toSet() }
    val wantIds = remember(want, MyRecordsKept.addedWant) { ((want ?: Discogs.keptWantlist(env))?.items.orEmpty().map { it.id } + MyRecordsKept.addedWant).toSet() }
    val images = remember { discoverImagesOn(ctx) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.myrecords_results_for, text.trim()), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { text = ""; closed = true }, modifier = Modifier.testTag(RECORD_RESULTS_CLOSE_TAG)) {
                    Icon(Icons.Filled.Close, stringResource(R.string.chooser_clear_search))
                }
            }
            val shown = if (expanded) found else found.take(3)
            shown.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider()
                Row(Modifier.fillMaxWidth().clickable { openUrl(ctx, item.url) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RecordCover(item, 48.dp, images)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(listOf(item.title, item.artist).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        val sub = listOfNotNull(item.year?.toString(), item.formats.firstOrNull()).joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Two icon buttons on the row itself: filled and disabled when the record is already there.
                    val inWant = item.id in wantIds
                    IconButton(enabled = !inWant && !MyRecordsKept.writing, onClick = {
                        val line = ctx.getString(R.string.myrecords_added_want, item.title)
                        writeDiscogs(ctx, snackbar) { Discogs.addToWantlist(env, item); MyRecordsKept.addedWant += item.id; line }
                    }) {
                        Icon(if (inWant) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, stringResource(if (inWant) R.string.myrecords_have_want else R.string.myrecords_add_want),
                            tint = if (inWant) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val inOwn = item.id in ownIds
                    IconButton(enabled = !inOwn && !MyRecordsKept.writing, onClick = {
                        val line = ctx.getString(R.string.myrecords_added_collection, item.title)
                        writeDiscogs(ctx, snackbar) { Discogs.addToCollection(env, item); MyRecordsKept.addedOwn += item.id; line }
                    }) {
                        Icon(if (inOwn) Icons.Filled.LibraryAddCheck else Icons.Filled.LibraryAdd, stringResource(if (inOwn) R.string.myrecords_have_collection else R.string.myrecords_add_collection),
                            tint = if (inOwn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (found.size > 3) {
                HorizontalDivider()
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().testTag(RECORD_RESULTS_MORE_TAG)) {
                    Text(if (expanded) stringResource(R.string.myrecords_show_less) else stringResource(R.string.myrecords_results_all, found.size))
                }
            }
        }
    }
}

/** A record's cover, or a plain tile where pictures are off or it has none. */
@Composable
private fun RecordCover(item: Discogs.Item, side: Dp, images: Boolean) {
    if (images && item.thumb.isNotBlank()) DiscoverImage(item.thumb, side, side)
    else Box(Modifier.size(side).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Text("💿") }
}

/**
 * The question before records come off a list: how many, which (the first few by name) and what
 * stays. Nothing is taken off without the answer, and only what is listed here.
 */
@Composable
private fun RemoveDialog(items: List<Discogs.Item>, fromCollection: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(if (fromCollection) R.plurals.myrecords_remove_collection_title else R.plurals.myrecords_remove_wantlist_title, items.size, items.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items.take(5).forEach { Text("• " + listOf(it.title, it.artist).filter { s -> s.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium) }
                if (items.size > 5) Text(stringResource(R.string.myrecords_remove_more, items.size - 5), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(if (fromCollection) R.string.myrecords_remove_collection_text else R.string.myrecords_remove_wantlist_text),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { MainButton(danger = true, onClick = onConfirm, modifier = Modifier.testTag(RECORD_REMOVE_CONFIRM_TAG)) { Text(stringResource(R.string.remove)) } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** "Select" and, once some are picked, the button that asks to remove them. */
@Composable
private fun SelectBar(selecting: Boolean, picked: Int, onSelecting: (Boolean) -> Unit, onShare: (() -> Unit)? = null, onRemove: () -> Unit) {
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onSelecting(!selecting) }) { Text(stringResource(if (selecting) R.string.myrecords_select_done else R.string.myrecords_select)) }
        if (selecting && picked > 0) OutlinedButton(enabled = !MyRecordsKept.writing, onClick = onRemove, modifier = Modifier.testTag(RECORD_REMOVE_TAG)) {
            Text(pluralStringResource(R.plurals.myrecords_remove_n, picked, picked))
        }
        // The whole list, or the records ticked.
        if (onShare != null && (!selecting || picked > 0)) TextButton(onClick = onShare, modifier = Modifier.testTag(WISHLIST_SHARE_TAG)) { Text(stringResource(R.string.wishlist_share)) }
    }
}

@Composable
private fun CollectionTab(snackbar: SnackbarHostState, onNewSync: (SyncJob.() -> SyncJob) -> Unit) {
    val ctx = LocalContext.current
    val env = ctx.env
    val k = MyRecordsKept.collection
    fun read(refresh: Boolean) = readDiscogs(ctx, k) { Discogs.collection(env, refresh, it) }
    // Opened again: what was kept at once, then read anew only when older than Discogs allows.
    LaunchedEffect(Unit) {
        if (k.running) return@LaunchedEffect
        if (k.result == null) Discogs.keptCollection(env)?.let { k.show("discogs", it) }
        read(false)
    }
    ReadState(k) { read(true) }
    val c = k.result ?: return
    BackFromDiscogs(k) { read(true) }
    if (c.items.isEmpty()) { ToolEmpty(stringResource(R.string.myrecords_empty_collection), action = { if (!k.running) TextButton(onClick = { read(true) }) { Text(stringResource(R.string.diary_refresh)) } }); return }
    c.value?.let { v ->
        Surface(Modifier.fillMaxWidth(), shape = ToolCardShape, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.myrecords_value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(v.minimum + " – " + v.maximum, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (v.median.isNotBlank()) Text(stringResource(R.string.myrecords_value_median, v.median), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    var all by rememberSaveable { mutableStateOf(false) }
    val images = remember { discoverImagesOn(ctx) }
    // The copies picked, by instance (a record held twice is two copies); only ones still in the list count.
    var selecting by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val chosen = c.items.filter { it.instance in picked }
    SelectBar(selecting, chosen.size, { selecting = it; if (!it) picked = emptyList() }) { asking = true }
    if (asking && chosen.isNotEmpty()) RemoveDialog(chosen, fromCollection = true, onDismiss = { asking = false }) {
        asking = false; picked = emptyList()
        writeDiscogs(ctx, snackbar) { Discogs.removeFromCollection(env, chosen).let { ctx.resources.getQuantityString(R.plurals.myrecords_removed, it.size, it.size) } }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth > 560.dp) 5 else 3
        val gap = 8.dp
        val side = (maxWidth - gap * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (if (all) c.items else c.items.take(FIRST_RECORDS)).chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) { row.forEach { item ->
                    RecordTile(item, side, images, selecting, item.instance in picked) {
                        if (selecting) picked = if (item.instance in picked) picked - item.instance else picked + item.instance else openUrl(ctx, item.url)
                    }
                } }
            }
        }
    }
    if (!all && c.items.size > FIRST_RECORDS) TextButton(onClick = { all = true }) { Text(stringResource(R.string.myrecords_results_all, c.items.size)) }
    Text(
        pluralStringResource(R.plurals.myrecords_count, c.items.size, c.items.size) + " · " + stringResource(R.string.myrecords_prices_note),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val name = stringResource(R.string.discover_myrecords_title)
    ToolPrimaryButton(stringResource(R.string.myrecords_playlist), onClick = {
        onNewSync { copy(name = name, source = PlaylistRef(DiscoverSource.SERVICE, DiscoverSource.RECORDS, name), schedule = Schedule.DAILY) }
    })
    Text(stringResource(R.string.myrecords_playlist_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!k.running) TextButton(onClick = { read(true) }) { Text(stringResource(R.string.diary_refresh)) }
}

/** A record's cover (a plain tile where pictures are off or it has none), its title and artist; a tap opens it on Discogs, or picks it while selecting. */
@Composable
private fun RecordTile(item: Discogs.Item, side: Dp, images: Boolean, selecting: Boolean, picked: Boolean, onTap: () -> Unit) {
    Column(Modifier.width(side).clickable(onClick = onTap)) {
        Box {
            RecordCover(item, side, images)
            if (selecting) Checkbox(checked = picked, onCheckedChange = { onTap() }, modifier = Modifier.align(Alignment.TopStart))
        }
        Text(item.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WantlistTab(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val env = ctx.env
    val store = Store.get(ctx)
    val alerts = store.state.collectAsState().value.settings.discogsWantAlerts
    val k = MyRecordsKept.wants
    val currency = remember { Records.currencyFor(ctx.resources.configuration.locales[0]) }
    fun read(refresh: Boolean) = readDiscogs(ctx, k) { Discogs.wantlist(env, currency, store.data.settings.discogsWantAlerts.keys, refresh, it) }
    LaunchedEffect(Unit) {
        if (k.running) return@LaunchedEffect
        if (k.result == null) Discogs.keptWantlist(env)?.let { k.show("discogs", it) }
        read(false)
    }
    // The record whose alert is being set, by its id: kept when the activity is made anew.
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    ReadState(k) { read(true) }
    val w = k.result ?: return
    BackFromDiscogs(k) { read(true) }
    if (w.items.isEmpty()) { ToolEmpty(stringResource(R.string.myrecords_empty_wantlist), action = { if (!k.running) TextButton(onClick = { read(true) }) { Text(stringResource(R.string.diary_refresh)) } }); return }
    val images = remember { discoverImagesOn(ctx) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val chosen = w.items.filter { it.id in picked }
    var sharing by rememberSaveable { mutableStateOf(false) }
    SelectBar(selecting, chosen.size, { selecting = it; if (!it) picked = emptyList() }, onShare = { sharing = true }) { asking = true }
    if (sharing) ShareWishlistDialog(if (selecting) chosen else w.items, onDismiss = { sharing = false }) { snackbar.showSnackbar(it) }
    if (asking && chosen.isNotEmpty()) RemoveDialog(chosen, fromCollection = false, onDismiss = { asking = false; if (!selecting) picked = emptyList() }) {
        asking = false; picked = emptyList()
        writeDiscogs(ctx, snackbar) {
            val gone = try { Discogs.removeFromWantlist(env, chosen) } finally {
                // An alert on a record no longer wanted would go on telling about its copies.
                val names = Discogs.keptWantlist(env)?.items.orEmpty().map { it.id }.toSet()
                val dropped = chosen.filter { it.id !in names }.map { it.id.toString() }.toSet()
                if (dropped.isNotEmpty()) store.updateSettings { s -> s.copy(discogsWantAlerts = s.discogsWantAlerts - dropped) }
            }
            ctx.resources.getQuantityString(R.plurals.myrecords_removed, gone.size, gone.size)
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            w.items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider()
                val alert = alerts[item.id.toString()]
                val m = w.markets[item.id.toString()]
                Row(Modifier.fillMaxWidth().clickable {
                    if (selecting) picked = if (item.id in picked) picked - item.id else picked + item.id else openUrl(ctx, item.sellUrl)
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selecting) Checkbox(checked = item.id in picked, onCheckedChange = { picked = if (it) picked + item.id else picked - item.id })
                    RecordCover(item, 48.dp, images)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(listOf(item.title, item.artist).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        val lines = listOfNotNull(
                            m?.let { if (it.forSale > 0 && it.lowest != null) stringResource(R.string.myrecords_from, price(it.lowest!!, it.currency), it.forSale) else stringResource(R.string.records_not_for_sale) },
                            alert?.below?.let { stringResource(R.string.myrecords_alert_below_line, price(it, currency)) },
                            stringResource(R.string.myrecords_alert_new_line).takeIf { alert?.newCopy == true },
                        )
                        if (lines.isNotEmpty()) Text(lines.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!selecting) IconButton(enabled = !MyRecordsKept.writing, onClick = {
                        val line = ctx.getString(R.string.myrecords_bought_done, item.title)
                        val later = ctx.getString(R.string.myrecords_bought_pending, item.title)
                        writeDiscogs(ctx, snackbar) {
                            val b = Discogs.bought(env, item)
                            // Discogs asked to slow down before it came off the wantlist: done once its window is over.
                            if (b.wantlistPending) { finishWantlistLater(ctx, b.retryAfterMs); later } else line
                        }
                    }) { Icon(Icons.Filled.Check, stringResource(R.string.myrecords_bought), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (!selecting) IconButton(enabled = !MyRecordsKept.writing, onClick = { picked = listOf(item.id); asking = true }) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.remove), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { editing = item.id }, modifier = Modifier.testTag(WANT_ALERT_TAG)) {
                        Icon(if (alert?.any == true) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone, stringResource(R.string.myrecords_alert_title),
                            tint = if (alert?.any == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (w.items.size > w.markets.size) Text(stringResource(R.string.myrecords_market_some, Discogs.MARKET_SHOWN), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!k.running) TextButton(onClick = { read(true) }) { Text(stringResource(R.string.diary_refresh)) }
    w.items.firstOrNull { it.id == editing }?.let { item ->
        WantAlertDialog(item, alerts[item.id.toString()], currency, onDismiss = { editing = null }) { alert ->
            store.updateSettings { s -> s.copy(discogsWantAlerts = if (alert.any) s.discogsWantAlerts + (item.id.toString() to alert) else s.discogsWantAlerts - item.id.toString()) }
            // The daily look runs for the wantlist too, with nobody followed.
            Scheduler.applyArtistAlerts(ctx)
            editing = null
        }
    }
}

/** Wanted records as a link to trackhop.org/wishlist, to send to whoever asks what to give ([WishlistLink]). */
@Composable
internal fun ShareWishlistDialog(items: List<Discogs.Item>, onDismiss: () -> Unit, onMessage: suspend (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val own = stringResource(R.string.wishlist_name)
    var name by rememberSaveable { mutableStateOf("") }
    val label = name.trim().ifEmpty { own }
    val links by produceState(emptyList<WishlistLink.Built>(), items, label) { value = withContext(Dispatchers.Default) { WishlistLink.build(label, items.map(WishlistLink::of)) } }
    SheetDialog(
        onDismissRequest = onDismiss, modifier = Modifier.testTag("share_wishlist"),
        title = { Text(stringResource(R.string.wishlist_title)) },
        intro = stringResource(R.string.wishlist_desc),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(WishlistLink.MAX_FIELD) }, singleLine = true, label = { Text(stringResource(R.string.wishlist_name_label)) }, placeholder = { Text(own) }, modifier = Modifier.fillMaxWidth())
                if (links.isNotEmpty()) Text(
                    if (links.size > 1) stringResource(R.string.wishlist_parts, links.size) else stringResource(R.string.wishlist_ready, links[0].included),
                    style = MaterialTheme.typography.bodyMedium,
                )
                links.forEach { b ->
                    if (b.parts > 1) Text(stringResource(R.string.wishlist_part, b.part, b.parts, b.first, b.last), style = MaterialTheme.typography.titleSmall)
                    val called = if (b.parts > 1) stringResource(R.string.discover_link_part_name, label, b.part, b.parts) else label
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { shareText(ctx, ctx.getString(R.string.discover_link_message, called, b.url)) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.discover_link_share)) }
                        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(b.url)); scope.launch { onMessage(ctx.getString(R.string.discover_link_copied)) } }) { Text(stringResource(R.string.discover_link_copy)) }
                    }
                }
            }
        },
        // Sharing is what this sheet is for: the way out is the quiet one.
        confirmButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.ai_done_close)) } },
    )
}

/** A wanted record's alert: a new copy for sale, a price below an amount. Saved with none of the two, the alert is off. */
@Composable
private fun WantAlertDialog(item: Discogs.Item, current: Discogs.WantAlert?, currency: String, onDismiss: () -> Unit, onSave: (Discogs.WantAlert) -> Unit) {
    val ctx = LocalContext.current
    var newCopy by rememberSaveable(item.id) { mutableStateOf(current?.newCopy == true) }
    var below by rememberSaveable(item.id) { mutableStateOf(current?.below?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }.orEmpty()) }
    SheetDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.myrecords_alert_title) + " · " + item.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth().clickable { newCopy = !newCopy }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.myrecords_alert_new), modifier = Modifier.weight(1f))
                    Switch(checked = newCopy, onCheckedChange = { newCopy = it })
                }
                Text(stringResource(R.string.myrecords_alert_below))
                OutlinedTextField(
                    value = below, onValueChange = { v -> below = v.filter { it.isDigit() || it == '.' || it == ',' }.take(9) }, singleLine = true,
                    label = { Text(stringResource(R.string.myrecords_alert_amount, currency)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.myrecords_alert_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { openUrl(ctx, item.sellUrl) }) { Text(stringResource(R.string.myrecords_open)) }
            }
        },
        confirmButton = { MainButton(onClick = { onSave(Discogs.WantAlert(newCopy, below.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 })) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
