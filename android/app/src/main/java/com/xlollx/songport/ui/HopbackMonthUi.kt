package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/** The playlists being made of Hopbacks' songs: not the page's, so leaving it (or turning the phone) loses nothing. */
internal object HopbackSend {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** By Hopback: the one-off transfer last started from it. */
    var sent by mutableStateOf<Map<String, String>>(emptyMap())
    /** The Hopback whose playlist is being prepared, and why the last one was not. */
    var preparing by mutableStateOf<String?>(null)
    var error by mutableStateOf<Pair<String, String>?>(null)
}

/** Under a Hopback's story: its month next to the one before, its songs as a playlist, and the way to the listens of a lifetime. */
@Composable
internal fun HopbackMore(w: Wrapped.Saved, onReview: (String) -> Unit, onLifetime: () -> Unit) {
    HopbackBefore(w)
    HopbackSongs(w, onReview)
    if (com.xlollx.songport.Features.v2) ToolLink(DiscoverCard.LIFETIME, stringResource(R.string.hopback_to_lifetime), onLifetime)
}

/** Only where the service counted every play of both months ([HopbackMonth.change]). */
@Composable
private fun HopbackBefore(w: Wrapped.Saved) {
    val change = remember(w) { HopbackMonth.change(w) } ?: return
    val nf = NumberFormat.getIntegerInstance(discoverLocale(LocalContext.current))
    ToolSection(stringResource(R.string.hopback_vs_title)) {
        Text(
            stringResource(R.string.hopback_vs_plays, nf.format(change.plays), nf.format(change.before), HopbackMonth.sign(change.more) + nf.format(kotlin.math.abs(change.more))),
            style = MaterialTheme.typography.bodyLarge,
        )
        change.topBefore?.let { Text(stringResource(R.string.hopback_vs_artist, it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun HopbackSongs(w: Wrapped.Saved, onReview: (String) -> Unit) {
    val ctx = LocalContext.current
    val read by produceState<Pair<String, List<Track>>?>(null, w.id) { value = w.id to withContext(Dispatchers.IO) { HopbackMonth.songs(ctx.env, w.id) } }
    val songs = read?.takeIf { it.first == w.id }?.second ?: return
    if (songs.isEmpty()) {
        if (HopbackMonth.tooOld(w, songs)) ToolNote(stringResource(R.string.hopback_songs_old))
        return
    }
    ToolSection(stringResource(R.string.hopback_songs_title), hint = pluralStringResource(R.plurals.hopback_songs_desc, songs.size, songs.size)) {
        val services = remember { Providers.connectors().filter { it.requiresAuth && it.isConnected(ctx.env) && it.canWrite && it.canCreatePlaylists } }
        if (services.isEmpty()) { Text(stringResource(R.string.no_connected_providers), style = MaterialTheme.typography.bodySmall); return@ToolSection }
        var picked by rememberSaveable { mutableStateOf<String?>(null) }
        // One service only: nothing to pick.
        val to = services.firstOrNull { it.id == picked } ?: services.singleOrNull()
        ServicePicker(services, to?.id, onSelect = { picked = it })
        val busy = HopbackSend.preparing == w.id
        ToolPrimaryButton(stringResource(R.string.setlists_make_go), onClick = { to?.let { makePlaylist(ctx, w, songs, it.id) } }, icon = Icons.AutoMirrored.Filled.PlaylistAdd, enabled = to != null && !busy, busy = busy)
        HopbackSend.error?.takeIf { it.first == w.id }?.let { ToolError(it.second) }
        HopbackSend.sent[w.id]?.let { id -> TransferSummary(id, onReview) { HopbackSend.sent = HopbackSend.sent - w.id } }
    }
}

/** "Hopback · Last month · 30 Dec 2026", as the server names it. */
internal fun hopbackPlaylistName(ctx: android.content.Context, w: Wrapped.Saved): String = listOfNotNull(
    ctx.getString(R.string.discover_wrapped_title), Listening.Period.of(w.period)?.let { periodLabel(ctx, it) },
    DateFormat.getDateInstance(DateFormat.MEDIUM, discoverLocale(ctx)).format(Date(w.madeAt)),
).joinToString(" · ")

private fun makePlaylist(ctx: android.content.Context, w: Wrapped.Saved, songs: List<Track>, service: String) {
    if (HopbackSend.preparing != null) return
    val app = ctx.applicationContext
    val name = hopbackPlaylistName(ctx, w)
    HopbackSend.preparing = w.id; HopbackSend.error = null
    HopbackSend.scope.launch {
        try {
            HopbackSend.sent = HopbackSend.sent + (w.id to sendOnce(app, name, songs, PlaylistRef(service)))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            HopbackSend.error = w.id to e.userMessage(app)
        } finally { HopbackSend.preparing = null }
    }
}

/** The songs of Hopbacks no longer in the history go: when the page opens, so that a delete just undone keeps its own. */
@Composable
internal fun PruneHopbackSongs() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { HopbackMonth.prune(ctx.env) } }
}

/** The way from one Discover tool to another: its icon and name, and what is there. */
@Composable
internal fun ToolLink(to: DiscoverCard, text: String, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = ToolCardShape, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(to.mark, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(to.titleRes), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
