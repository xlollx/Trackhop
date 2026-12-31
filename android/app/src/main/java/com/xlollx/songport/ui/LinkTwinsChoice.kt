package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LinkTwins
import com.xlollx.songport.sync.UniversalLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which playlists a universal link carries besides the songs (#268): this one's own address and the same playlist on the other services. */
@Stable
internal class LinkTwinsState {
    /** Null while the services are asked who can open them. */
    var all by mutableStateOf<List<LinkTwins.Candidate>?>(null)
    var on by mutableStateOf(true)
    /** The services the user took out. */
    var out by mutableStateOf(emptySet<String>())
    val chosen: List<LinkTwins.Twin> get() = if (!on) emptyList() else all.orEmpty().filter { it.fits && it.twin.service !in out }.map { it.twin }
}

/** The state for [playlistId] of [providerId], asked for when it changes; [playlistId] null: nothing picked yet. */
@Composable
internal fun rememberLinkTwins(providerId: String?, playlistId: String?): LinkTwinsState {
    val ctx = LocalContext.current
    val state = remember(providerId, playlistId) { LinkTwinsState() }
    LaunchedEffect(state) {
        state.all = if (providerId == null || playlistId == null) emptyList() else try {
            withContext(Dispatchers.IO) { LinkTwins.candidates(ctx.env, providerId, playlistId) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { ctx.env.log("link", "the playlist's other places not read: ${e.message?.take(120)}"); emptyList() }
    }
    return state
}

/** The playlist's links with what [state] carries and the invitation to [follow] it, one of a playlist sent again when it changes with [update], made off the main thread; null until its songs are read and it is known who can open the others (a link shared at once would miss them). */
@Composable
internal fun rememberLinks(name: String, tracks: List<Track>?, state: LinkTwinsState, follow: String = "", update: LinkUpdateState? = null): List<UniversalLink.Built>? {
    val ctx = LocalContext.current
    val chosen = state.chosen
    val ready = tracks != null && state.all != null
    var made by remember(tracks, state) { mutableStateOf<List<UniversalLink.Built>?>(null) }
    val sent = update?.sent
    // Numbered and signed, a link says which songs left: only of a listing known to be whole.
    var whole by remember(tracks, state, sent?.id, update?.reads) { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(name, tracks, state, chosen, ready, follow, sent, update?.reads) {
        if (tracks != null && ready) made = withContext(Dispatchers.Default) {
            if (sent != null) update.notWhole = false
            if (sent != null && whole == null) whole = withContext(Dispatchers.IO) { com.xlollx.songport.sync.LinkUpdates.whole(ctx.env, sent) }
            update?.notWhole = sent != null && whole == null
            if (sent != null && whole == null) return@withContext null
            val m = sent?.let { com.xlollx.songport.sync.LinkUpdates.prepare(ctx.env, it, whole, chosen) }
            update?.message = m
            m?.links(follow) ?: UniversalLink.buildParts(name, tracks, twins = chosen, follow = follow)
        }
    }
    return made
}

/**
 * The switch "with the playlists on other services" and, under it, each one with who can open it. One
 * that nobody else can open stays out, with a button that opens it: only on the user's tap, one by one.
 */
@Composable
internal fun LinkTwinsChoice(state: LinkTwinsState, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all = state.all ?: return ToolLoading(stringResource(R.string.link_twins_looking))
    if (all.isEmpty()) return
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.testTag("link_twins"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SwitchRow(
            if (all.size == 1) stringResource(R.string.link_twins_switch_one, all[0].twin.name) else stringResource(R.string.link_twins_switch),
            stringResource(R.string.link_twins_switch_desc), state.on,
        ) { state.on = it }
        if (state.on) all.forEach { c ->
            val service = c.twin.service
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .toggleable(value = c.fits && service !in state.out, enabled = c.fits && !busy, role = Role.Checkbox) { v -> state.out = if (v) state.out - service else state.out + service }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The row is the control: the box only shows it.
                Checkbox(checked = c.fits && service !in state.out, onCheckedChange = null, enabled = c.fits, modifier = Modifier.padding(horizontal = 8.dp))
                ServiceLogo(service, Providers.byId(c.providerId)?.brandColor, c.twin.name, 28.dp, Modifier.clearAndSetSemantics {})
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.twin.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when (c.reach) {
                            LinkTwins.Reach.EVERYONE -> stringResource(R.string.link_twins_everyone)
                            LinkTwins.Reach.LINK -> stringResource(R.string.link_twins_by_link)
                            LinkTwins.Reach.NOBODY -> stringResource(R.string.link_twins_private)
                            LinkTwins.Reach.UNKNOWN -> stringResource(R.string.link_twins_unknown, c.twin.name)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (c.canOpen) QuietButton(
                enabled = !busy, modifier = Modifier.padding(start = 48.dp, bottom = 6.dp).heightIn(min = 48.dp).testTag("link_twins_open_$service"),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val now = withContext(Dispatchers.IO) { LinkTwins.open(ctx.env, c) }
                            state.all = state.all?.map { if (it.twin.service == service) now else it }
                            onMessage(ctx.getString(if (c.byLinkOnly) R.string.link_twins_opened_by_link else R.string.link_twins_opened_public, c.twin.name))
                        } catch (e: CancellationException) { throw e } catch (e: Exception) { onMessage(e.userMessage(ctx)) }
                        busy = false
                    }
                },
            ) { Text(stringResource(if (c.byLinkOnly) R.string.link_twins_make_by_link else R.string.link_twins_make_public, c.twin.name)) }
        }
    }
}
