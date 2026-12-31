package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.UnplayableFix
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.PlaylistCheck
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaysAgain
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.SwapBack
import com.xlollx.songport.sync.UnplayableWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The switch for songs that disappear or are swapped, on or off with the work behind it. */
internal fun setPlaylistCheck(ctx: Context, on: Boolean) {
    PlaylistCheck.set(ctx.env, on)
    Scheduler.applyUnplayable(ctx)
}

/** Where what the look finds is: "Tools › News about your playlists". */
@Composable
internal fun newsPlace(): String = stringResource(R.string.tab_tools) + " › " + stringResource(R.string.notices_title)

/** The one switch, wherever people meet it: Settings, the page of the news, a playlist's own page, the end of "Unplayable tracks". */
@Composable
internal fun PlaylistCheckSwitch() {
    val ctx = LocalContext.current
    val data by remember { Store.get(ctx).state }.collectAsState()
    PrefSwitch(Icons.Filled.MusicOff, stringResource(R.string.notices_switch), stringResource(R.string.notices_switch_desc), data.settings.unplayableCheck) { setPlaylistCheck(ctx, it) }
}

/** The switches of all the playlists' news, with the last look and one to make now. */
@Composable
internal fun ColumnScope.PlaylistNoticeSettings() {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    PlaylistCheckSwitch()
    if (data.settings.unplayableCheck) {
        val looking by UnplayableWorker.progress.collectAsState()
        val last by produceState<PlaylistCheck.Last?>(null, looking == null) { value = withContext(Dispatchers.IO) { PlaylistCheck.last(ctx.env) } }
        PrefBlock {
            looking?.let { Text(stringResource(R.string.notices_checking, it), style = MaterialTheme.typography.bodySmall) } ?: last?.let { l ->
                Text(
                    listOfNotNull(
                        stringResource(R.string.notices_last, formatDate(l.at)),
                        if (l.later > 0) pluralStringResource(R.plurals.notices_later, l.later, l.later) else null,
                        if (l.failed > 0) pluralStringResource(R.plurals.notices_not_read, l.failed, l.failed) else null,
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { Scheduler.checkPlaylistsNow(ctx) }, Modifier.heightIn(min = 48.dp).testTag("notices_check_now"), enabled = looking == null) {
                Text(stringResource(R.string.notices_check_now))
            }
        }
    }
    AgainSettings(data.settings.playsAgain) { v ->
        store.updateSettings { it.copy(playsAgain = v) }
        Scheduler.applyUnplayable(ctx, ask = v)
    }
    PrefSwitch(null, stringResource(R.string.notices_watch_switch), null, data.settings.watchNotices) { v -> store.updateSettings { it.copy(watchNotices = v) } }
}

/** Once, after the first sync that went well: shall Trackhop tell when a song disappears? One tap, or a "no" that lasts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistCheckOffer(onAnswered: () -> Unit, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val done = stringResource(R.string.notices_offer_on, newsPlace())
    Card(Modifier.fillMaxWidth().testTag("gone_offer"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.MusicOff, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.notices_offer_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
            }
            Text(stringResource(R.string.notices_offer_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { PlaylistCheck.decline(ctx.env); onAnswered() }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.notices_offer_no)) }
                Button(onClick = { setPlaylistCheck(ctx, true); onAnswered(); onMessage(done) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.notices_offer_yes)) }
            }
        }
    }
}

/** On a playlist's own page: what there is to say of this one, else the switch, where its service can tell. */
@Composable
internal fun ColumnScope.PlaylistOwnNotices(provider: MusicProvider, playlist: Playlist, snackbar: SnackbarHostState) {
    if (!provider.detectsUnplayable || !playlist.ownedByMe || MusicProvider.libraryKind(playlist.id) != null) return
    val ctx = LocalContext.current
    val changes by PlaylistNotices.changes.collectAsState()
    val mine by produceState<List<PlaylistNotices.Entry>?>(null, changes) {
        value = withContext(Dispatchers.IO) { PlaylistNotices.entries(ctx.env).filter { it.provider == provider.id && it.playlistId == playlist.id && it.kind != PlaylistNotices.Kind.WATCHED } }
    }
    val all = mine ?: return
    PlaylistCheckSwitch()
    for (e in all) {
        PrefBlock(indent = false) { Text(PlaylistNotices.words(ctx.env, e.kind, e.counts).joinToString(", "), style = MaterialTheme.typography.titleSmall) }
        when (e.kind) {
            PlaylistNotices.Kind.SWAPPED -> SwappedRows(e, snackbar)
            PlaylistNotices.Kind.AGAIN -> AgainRows(e)
            else -> GoneRows(e, snackbar, onReplace = null)
        }
    }
}

/**
 * "Put mine back" at work: it writes on the service, so it goes on when the page is left, and what came
 * of it is said on whichever of these pages is open then.
 */
internal object PutBacks {
    /** [fixes]: what its "Undo" undoes, a playlist each; none, no such button. */
    class Done(val text: String, val fixes: List<UnplayableFix> = emptyList()) {
        constructor(text: String, fix: UnplayableFix?) : this(text, listOfNotNull(fix))
        @Volatile var shown = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The songs being put back, as [key]s. */
    val running = MutableStateFlow<Set<String>>(emptySet())
    val done = MutableStateFlow<List<Done>>(emptyList())

    fun key(e: PlaylistNotices.Entry, p: PlaylistNotices.Pair) = e.provider + "|" + e.playlistId + "|" + p.was.id

    fun start(app: Context, provider: MusicProvider, e: PlaylistNotices.Entry, pair: PlaylistNotices.Pair) {
        work(app, setOf(key(e, pair))) {
            val r = SwapBack.run(app.env, provider, e.playlistId, e.name, pair)
            Done(r.words(app.env, pair, provider.label(app.env)) { it.userMessage(app) }, r.fix)
        }
    }

    /** The "Yes" to songs that play again ([PlaysAgain]). */
    fun again(app: Context, provider: MusicProvider, e: PlaylistNotices.Entry, pairs: List<PlaylistNotices.Pair>) {
        Notifications.againAnswered(app, e.provider, e.playlistId)
        work(app, pairs.mapTo(HashSet()) { key(e, it) }) {
            val r = PlaysAgain.yes(app.env, provider, e.playlistId, pairs.map { it.was.id })
            Done(r.words(app.env, provider.label(app.env)) { it.userMessage(app) }, r.fix)
        }
    }

    private fun work(app: Context, keys: Set<String>, block: suspend () -> Done) {
        if (keys.any { it in running.value }) return
        running.update { it + keys }
        scope.launch {
            val said = try { block() } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { Done(x.userMessage(app), null) } finally { running.update { it - keys } }
            done.update { it + said }
        }
    }

    fun undo(app: Context, fixes: List<UnplayableFix>) {
        UnplayableWork.undo(app, fixes)
    }

    fun say(done: Done) = this.done.update { it + done }
}

/**
 * What came of the songs put back or replaced, one after the other, each with its way back ([onUndo]). [onChanged]: the playlist is no longer as it was read.
 * Once shown it goes with the page it was shown on, or with a tap on something else ([overOnTap]); turned or drawn anew, the page keeps it.
 */
@Composable
internal fun PutBackResults(snackbar: SnackbarHostState, onUndo: ((List<UnplayableFix>) -> Unit)? = null, onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    val undo by rememberUpdatedState(onUndo ?: { PutBacks.undo(ctx.applicationContext, it) })
    val first = PutBacks.done.collectAsState().value.firstOrNull()
    LaunchedEffect(first) {
        if (first == null) return@LaunchedEffect
        if (!first.shown) { first.shown = true; onChanged() }
        val shown = snackbar.showSnackbar(first.text, actionLabel = if (first.fixes.isEmpty()) null else ctx.getString(R.string.unplayable_undo), duration = SnackbarDuration.Long)
        if (shown == SnackbarResult.ActionPerformed) undo(first.fixes)
        PutBacks.done.update { it - first }
    }
    DisposableEffect(Unit) {
        onDispose { if ((ctx as? android.app.Activity)?.isChangingConfigurations != true) PutBacks.done.update { l -> l.filterNot { it.shown } } }
    }
}

/** A tap on the page puts away the line [snackbar] shows, and does what it does; a finger that scrolls leaves it. */
internal fun Modifier.overOnTap(snackbar: SnackbarHostState): Modifier = pointerInput(snackbar) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val line = snackbar.currentSnackbarData ?: return@awaitEachGesture
        if (waitForUpOrCancellation(PointerEventPass.Initial) != null) line.dismiss()
    }
}
