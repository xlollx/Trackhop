package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.Features
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.NtfyServer
import com.xlollx.songport.shared.PlaylistFollow
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.ServerLocks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Whether a playlist's universal link lets whoever opens it follow the playlist ([PlaylistFollow], #268). */
@Stable
internal class FollowState(val provider: MusicProvider?, val playlist: Playlist?, val name: String) {
    /** In this link: off each time, also when others follow the playlist already. The link is then a key to it. */
    var on by mutableStateOf(false)
    /** Turned on for the first time: what it means and how the songs travel, asked before anything is sent. */
    var asking by mutableStateOf(false)
    var stopping by mutableStateOf(false)
    /** What lets others follow it, once it was turned on. */
    var group by mutableStateOf<SharedGroup?>(null)
    var offered by mutableStateOf(false)
}

@Composable
internal fun rememberFollow(provider: MusicProvider?, playlist: Playlist?, name: String): FollowState {
    val data by Store.get(LocalContext.current).state.collectAsState()
    val state = remember(provider?.id, playlist?.id) { FollowState(provider, playlist, name) }
    state.offered = provider != null && playlist != null && Features.v2(data.settings) && PlaylistFollow.canOffer(provider, playlist)
    state.group = if (state.offered) PlaylistFollow.of(data, provider!!.id, playlist!!.id) else null
    return state
}

/** The invitation the link carries; "" for none. */
@Composable
internal fun followInvitation(state: FollowState): String {
    val ctx = LocalContext.current
    val group = state.group?.takeIf { state.on } ?: return ""
    return remember(group) { PlaylistFollow.invitation(ctx.env, group) }
}

/** "Let others get it on their own service": the switch, what the link then is, and the way to stop. */
@Composable
internal fun FollowChoice(state: FollowState) {
    if (!state.offered) return
    Column(Modifier.testTag("follow"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SwitchRow(stringResource(R.string.follow_switch), stringResource(R.string.follow_switch_desc), state.on && state.group != null) { v ->
            if (v && state.group == null) state.asking = true else state.on = v
        }
        if (state.on && state.group != null) InviteSecretNote(stringResource(R.string.follow_key_note))
        if (state.group != null) QuietButton(onClick = { state.stopping = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("follow_stop")) { Text(stringResource(R.string.follow_stop)) }
    }
}

/** What [FollowChoice] asks: shown in place of the sheet it is in, or over its page. True while one is open. */
@Composable
internal fun FollowDialogs(state: FollowState, onMessage: (String) -> Unit): Boolean {
    val ctx = LocalContext.current
    if (state.asking) FollowStartDialog(state, onDismiss = { state.asking = false }) {
        state.asking = false; state.on = true
        onMessage(ctx.getString(R.string.follow_started))
    }
    state.group?.takeIf { state.stopping }?.let { g ->
        StopFollowDialog(g, onDismiss = { state.stopping = false }) { state.stopping = false; state.on = false; onMessage(ctx.getString(R.string.follow_stopped)) }
    }
    return state.asking || state.stopping
}

/** Before the first link: in plain words what whoever has it can do, what the server in between sees, and how to stop. */
@Composable
private fun FollowStartDialog(state: FollowState, onDismiss: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var myName by rememberSaveable { mutableStateOf("") }
    var transport by rememberSaveable { mutableStateOf(Invite.NTFY) }
    var server by rememberSaveable { mutableStateOf(DEFAULT_NTFY_SERVER) }
    val signIn = remember { NtfySignIn() }
    val cloud = rememberCloudWay()
    val myServer = remember { ServerLocks.config(ctx.env)?.address }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = when (transport) { Invite.SERVER -> true; Invite.CLOUD -> cloud.missing(transport) == null; else -> NtfyServer.valid(server) && signIn.ready }
    val close = rememberDiscardGuard(myName.isNotBlank() || server != DEFAULT_NTFY_SERVER || signIn.typed, onClose = onDismiss)
    SheetDialog(
        onDismissRequest = close, closable = !busy, modifier = Modifier.testTag("follow_start"),
        title = { Text(stringResource(R.string.follow_start_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (t in listOf(R.string.follow_know_read, R.string.follow_know_write, R.string.follow_know_stop)) Text(stringResource(t), style = MaterialTheme.typography.bodyMedium)
                TransportChoice(transport, { transport = it }, server, { server = it }, myServer?.let { NtfyServer.hostOf(it) }, signIn, cloud, follow = true) {}
                OutlinedTextField(
                    myName, { myName = it.take(40) }, label = { Text(stringResource(R.string.follow_your_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(stringResource(R.string.follow_your_name_desc)) },
                )
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
                error?.let { FormError(it) }
            }
        },
        confirmButton = {
            MainButton(enabled = !busy && ready, onClick = {
                val p = state.provider ?: return@MainButton
                val pl = state.playlist ?: return@MainButton
                busy = true; error = null
                scope.launch {
                    val made = withContext(Dispatchers.IO) {
                        runCatching {
                            val at = when (transport) { Invite.SERVER -> myServer!!; Invite.CLOUD -> cloud.ready(ctx.env, transport); else -> server }
                            PlaylistFollow.open(ctx.env, PlaylistRef(p.id, pl.id, state.name.ifBlank { pl.name }), p.displayName, myName.trim(), transport, at, signIn.auth.takeIf { transport == Invite.NTFY }, if (transport == Invite.CLOUD) cloud.file else "")
                        }
                    }
                    busy = false
                    made.onSuccess { g -> startFollow(ctx, g, listOf(g.twinId, g.jobId)); onDone() }.onFailure { error = it.userMessage(ctx) }
                }
            }) { Text(stringResource(R.string.follow_start)) }
        },
        dismissButton = { QuietButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Why a form was not taken: brought into sight, its end is often below the keyboard. */
@Composable
internal fun FormError(text: String) {
    val seen = remember { BringIntoViewRequester() }
    LaunchedEffect(text) { withFrameNanos { }; seen.bringIntoView() }
    Text(text, Modifier.bringIntoViewRequester(seen), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

/** The pair of syncs of [g] scheduled, and run now in [order]. */
private fun startFollow(ctx: android.content.Context, g: SharedGroup, order: List<String>) {
    order.forEach { id -> ctx.env.store.job(id)?.let { Scheduler.apply(ctx, it) } }
    Scheduler.runInSequence(ctx, order)
}

/** Stops sharing a playlist others follow ([SharedGroup.createdHere]), or following one: asked first. */
@Composable
internal fun StopFollowDialog(group: SharedGroup, onDismiss: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = stringResource(if (group.createdHere) R.string.follow_stop else R.string.follow_leave)
    var busy by remember { mutableStateOf(false) }
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(stringResource(if (group.createdHere) R.string.follow_stop_confirm else R.string.follow_leave_confirm)) },
        confirmButton = {
            MainButton(danger = true, enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    // Not saved: still shared, with its key; said, not a crash.
                    withContext(Dispatchers.IO) { runCatching { SharedGroups.leave(ctx.env, group) } }
                        .onSuccess { ids -> ids.forEach { Scheduler.cancel(ctx, it) }; onDone() }
                        .onFailure { android.widget.Toast.makeText(ctx, it.userMessage(ctx), android.widget.Toast.LENGTH_LONG).show(); onDismiss() }
                }
            }) { Text(title) }
        },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
