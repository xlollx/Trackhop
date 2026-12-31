package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LinkUpdates
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.Signature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Outlives the sheet that a tap closes. */
private val keeping = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Whether a playlist's changes are offered to be told to who got its link ([LinkUpdates], "Update by message"). */
@Stable
internal class LinkUpdateState(private val ctx: Context, val provider: String?, val playlistId: String?, val name: String) {
    val offered = provider != null && playlistId != null && LinkUpdates.canTell(provider, playlistId)
    var sent by mutableStateOf<LinkUpdates.Sent?>(null)
    /** What the links on screen are, once they are made. */
    var message by mutableStateOf<LinkUpdates.Message?>(null)
    /** The service did not list the playlist whole: no link of it until it does ([LinkUpdates.whole]). */
    var notWhole by mutableStateOf(false)
    var reads by mutableIntStateOf(0)

    /** One of the links went to an app, or was copied: from here on what changes is counted from it. */
    fun handed() { val m = message ?: return; keeping.launch { LinkUpdates.commit(ctx.env, m) } }
}

@Composable
internal fun rememberLinkUpdate(provider: String?, playlistId: String?, name: String): LinkUpdateState {
    val app = LocalContext.current.applicationContext
    val state = remember(provider, playlistId) { LinkUpdateState(app, provider, playlistId, name) }
    LaunchedEffect(state) { if (state.offered) state.sent = withContext(Dispatchers.IO) { LinkUpdates.of(app.env, provider!!, playlistId!!) } }
    return state
}

/** In place of the links, where the service did not list the whole playlist ([LinkUpdateState.notWhole]). */
@Composable
internal fun LinkNotWhole(state: LinkUpdateState) {
    val ctx = LocalContext.current
    ToolError(stringResource(R.string.linkup_not_whole, Providers.byId(state.provider.orEmpty())?.label(ctx.env).orEmpty()), onRetry = { state.reads++ })
}

/** "Offer to tell them when it changes": off until turned on, for this playlist alone. */
@Composable
internal fun LinkUpdateChoice(state: LinkUpdateState) {
    if (!state.offered) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    SwitchRow(stringResource(R.string.linkup_switch), stringResource(R.string.linkup_switch_desc), state.sent != null, modifier = Modifier.testTag("link_update")) { on ->
        scope.launch {
            state.sent = withContext(Dispatchers.IO) {
                if (on) LinkUpdates.start(ctx.env, state.provider!!, state.playlistId!!, state.name) else { LinkUpdates.stop(ctx.env, state.provider!!, state.playlistId!!); null }
            }
        }
    }
}

/** On the news about playlists: what changed since the link was sent, and the message ready for the person's own app. */
@Composable
internal fun ColumnScope.SentRows(e: PlaylistNotices.Entry) {
    val ctx = LocalContext.current
    val m by produceState<Pair<LinkUpdates.Message, List<String>>?>(null, e.came, e.went) {
        value = withContext(Dispatchers.IO) { LinkUpdates.of(ctx.env, e.provider, e.playlistId)?.let { LinkUpdates.prepare(ctx.env, it) }?.let { it to it.texts() } }
    }
    NoticeSongs(stringResource(R.string.notices_came_list), e.came, e.more('c'))
    NoticeSongs(stringResource(R.string.notices_went_list), e.went, e.more('w'))
    m?.let { (message, texts) ->
        PrefBlock(indent = false) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                texts.forEachIndexed { i, text ->
                    FilledTonalButton(onClick = { val app = ctx.applicationContext; keeping.launch { LinkUpdates.commit(app.env, message) }; shareText(ctx, text) }, Modifier.heightIn(min = 48.dp).testTag("sent_tell_${e.id}")) {
                        Text(stringResource(R.string.linkup_tell) + if (texts.size > 1) " (${i + 1}/${texts.size})" else "")
                    }
                }
                Text(stringResource(R.string.linkup_tell_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * What a link of a playlist that is sent again when it changes would do here: a copy of one's own, or the update
 * of the copy that is there. Nothing happens before the person says so. [onLook]: only its songs, as any other link.
 */
@Composable
internal fun GotListSheet(got: LinkUpdates.Got, onLook: (() -> Unit)?, onMessage: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val made = remember { MadePlaylist() }
    val services = remember { Providers.connectors().filter { it.requiresAuth && it.isConnected(ctx.env) && it.canWrite && it.canCreatePlaylists } }
    var to by rememberSaveable { mutableStateOf(LinkUpdates.service(ctx.env, services.map { it.id })) }
    fun act(block: suspend () -> List<com.xlollx.songport.model.SyncJob>) {
        busy = true; error = null
        scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { block() } }
            busy = false
            done.onSuccess { jobs -> Scheduler.runInSequence(app, jobs.map { it.id }); onMessage(ctx.getString(if (jobs.isEmpty()) R.string.linkup_same else R.string.linkup_working, got.name)); onClose() }.onFailure { error = it.userMessage(ctx) }
        }
    }
    SheetDialog(
        onDismissRequest = onClose, closable = !busy, modifier = Modifier.testTag("got_list"),
        title = { Text(if (got is LinkUpdates.Got.Update) stringResource(R.string.linkup_update_title, got.name) else got.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (got) {
                    is LinkUpdates.Got.New -> {
                        Text(stringResource(R.string.linkup_new_desc, got.tracks.size), style = MaterialTheme.typography.bodyMedium)
                        if (services.isEmpty()) Text(stringResource(R.string.no_connected_providers), style = MaterialTheme.typography.bodyMedium)
                        else { Text(stringResource(if (to == null) R.string.linkup_choose else R.string.shared_service), style = MaterialTheme.typography.labelLarge); ServicePicker(services, to, onSelect = { to = it }) }
                    }
                    is LinkUpdates.Got.Update -> if (got.onlyOrder) Text(stringResource(R.string.linkup_order_only)) else {
                        Text(stringResource(R.string.linkup_update_count, got.add.size, got.remove.size), style = MaterialTheme.typography.titleMedium)
                        GotSongs(stringResource(R.string.notices_came_list), got.add)
                        GotSongs(stringResource(R.string.notices_went_list), got.remove)
                        Text(stringResource(R.string.linkup_update_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is LinkUpdates.Got.Same -> Text(stringResource(R.string.linkup_same, got.name))
                    is LinkUpdates.Got.Missing -> Text(stringResource(R.string.linkup_missing, got.name))
                    is LinkUpdates.Got.Part -> Text(stringResource(R.string.linkup_part, got.have, got.of))
                    is LinkUpdates.Got.TooLong -> Text(stringResource(R.string.linkup_too_long, got.name, got.of, LinkUpdates.MAX_PARTS))
                }
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
                error?.let { FormError(it) }
            }
        },
        confirmButton = {
            when {
                got is LinkUpdates.Got.New -> MainButton(enabled = !busy && to != null, onClick = {
                    val p = services.firstOrNull { it.id == to } ?: return@MainButton
                    act {
                        val target = made.reuse(p.id, got.name) { Signature.forNew(app.env).let { d -> p.createPlaylist(app.env, got.name, d).also { Signature.noteCreated(app.env, p, it.id, d) } }.let { PlaylistRef(p.id, it.id, it.name) } }
                        LinkUpdates.keep(app.env, got, target)
                    }
                }) { Text(stringResource(R.string.linkup_new)) }
                got is LinkUpdates.Got.Update -> MainButton(enabled = !busy, onClick = { act { LinkUpdates.apply(app.env, got) } }) { Text(stringResource(R.string.bell_update_update)) }
                else -> MainButton(onClick = onClose) { Text(stringResource(R.string.ok)) }
            }
        },
        dismissButton = {
            if (onLook != null && got !is LinkUpdates.Got.Update && got !is LinkUpdates.Got.Same) QuietButton(onClick = onLook, enabled = !busy) { Text(stringResource(R.string.linkup_look)) }
            else if (got is LinkUpdates.Got.Update) QuietButton(onClick = onClose, enabled = !busy) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** The first songs of a list, and how many more there are. */
@Composable
internal fun GotSongs(title: String, songs: List<Track>) {
    if (songs.isEmpty()) return
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        songs.take(8).forEach { Text(it.toString(), style = MaterialTheme.typography.bodyMedium) }
        if (songs.size > 8) Text(stringResource(R.string.notices_more, songs.size - 8), style = MaterialTheme.typography.bodySmall)
    }
}
