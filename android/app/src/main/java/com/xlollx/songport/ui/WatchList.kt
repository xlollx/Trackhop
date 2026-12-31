package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.LinkResolver
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PublicProfiles
import com.xlollx.songport.sync.WatchedPlaylists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Starting to keep an eye on a playlist reads it: done in the app's own scope, so leaving the page does not lose it. */
internal object WatchRun {
    /** What to say when it is done. */
    val run = AppRun<String>()

    fun add(ctx: Context, provider: String, playlistId: String, name: String, own: Boolean?) {
        val app = ctx.applicationContext
        run.start { app.getString(R.string.watch_on, WatchedPlaylists.add(app.env, provider, playlistId, name, own).name) }
    }

    fun addLink(ctx: Context, text: String) {
        val app = ctx.applicationContext
        run.start {
            // Somebody's profile: the page with its playlists opens.
            if (PlaylistLinks.parse(text) == null) PublicProfiles.find(text)?.let { ProfileAsked.ref.value = it; return@start "" }
            val ref = LinkResolver.resolve(app, text) ?: throw ProviderException(unreadableLinkSentence(app, text, null) ?: app.getString(R.string.link_invalid))
            val reader = WatchedPlaylists.reader(app.env, ref.providerId, ref.playlistId)
                ?: throw ProviderException(unreadableLinkSentence(app, text, ref) ?: app.getString(R.string.link_not_connected, com.xlollx.songport.providers.linkProvider(app, ref.providerId)?.displayName ?: ref.providerId))
            app.getString(R.string.watch_on, WatchedPlaylists.add(app.env, reader.id, ref.playlistId).name)
        }
    }

    fun look(ctx: Context) {
        val app = ctx.applicationContext
        run.start { WatchedPlaylists.look(app.env, all = true).let { if (it > 0) "" else app.getString(R.string.watch_nothing) } }
    }

    /** Says how it went on whichever page is open: one line each, once. */
    @Composable
    fun Outcome(snackbar: SnackbarHostState) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val done by run.finished.collectAsState()
        LaunchedEffect(done) {
            val r = done ?: return@LaunchedEffect
            run.finished.value = null
            val text = r.getOrElse { it.userMessage(ctx) }
            if (text.isNotEmpty()) scope.launch { snackbar.showSnackbar(text) }
        }
    }
}

/** A playlist's menu: "Keep an eye on it", or why not, or the way to stop. */
@Composable
internal fun WatchMenuItem(provider: MusicProvider, playlist: Playlist, onDone: () -> Unit, onSay: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val watched = remember { Store.get(ctx) }.state.collectAsState().value.settings.watched
    if (watched.any { it.provider == provider.id && it.playlistId == playlist.id }) {
        DropdownMenuItem(text = { Text(stringResource(R.string.watch_stop)) }, onClick = {
            onDone()
            val app = ctx.applicationContext
            scope.launch { withContext(Dispatchers.IO) { WatchedPlaylists.remove(app.env, provider.id, playlist.id) }; onSay(app.getString(R.string.watch_off, playlist.name)) }
        })
        return
    }
    val why = remember(watched) { WatchedPlaylists.problem(ctx.env, provider.id, playlist.id, playlist.name, playlist.ownedByMe) }
    DropdownMenuItem(
        enabled = why == null, modifier = Modifier.testTag("menu_watch"),
        text = { Column { Text(stringResource(R.string.watch_title)); if (why != null) Text(why, style = MaterialTheme.typography.bodySmall) } },
        onClick = { onDone(); WatchRun.add(ctx, provider.id, playlist.id, playlist.name, playlist.ownedByMe) },
    )
}

/** On the news page: the playlists the user keeps an eye on, how the last look at each went, and the way to add one or stop. */
@Composable
internal fun WatchList(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val watched = remember { Store.get(ctx) }.state.collectAsState().value.settings.watched
    val busy by WatchRun.run.running.collectAsState()
    val news by PlaylistNotices.changes.collectAsState()
    val looks by produceState(emptyMap<Pair<String, String>, WatchedPlaylists.Look>(), watched, busy, news) { value = withContext(Dispatchers.IO) { WatchedPlaylists.looks(ctx.env).associateBy { it.ref } } }
    var adding by rememberSaveable { mutableStateOf(false) }
    WatchRun.Outcome(snackbar)
    if (adding) WatchDialog { adding = false }
    PrefSection(
        stringResource(R.string.watch_one), Modifier.testTag("watch_list"), accent = JobColor.TEAL,
        description = if (watched.isEmpty()) stringResource(R.string.watch_desc) else stringResource(R.string.watch_count, watched.size, WatchedPlaylists.MAX),
    ) {
        watched.forEach { w ->
            val p = Providers.byId(w.provider)
            val l = looks[w.ref]
            val how = when {
                l == null -> null
                l.failing > 0 -> stringResource(R.string.watch_failing, formatDate(l.failing), l.why)
                l.at > 0 -> stringResource(R.string.watch_last, formatDate(l.at))
                else -> null
            }
            PrefRow(null, playlistDisplayName(w.playlistId, w.name, w.provider), listOfNotNull(p?.label(ctx.env) ?: w.provider, how).joinToString("\n"), leading = { ProviderBadge(p) }, chevron = false, trailing = {
                IconButton(onClick = {
                    scope.launch { withContext(Dispatchers.IO) { WatchedPlaylists.remove(ctx.env, w.provider, w.playlistId) }; snackbar.showSnackbar(ctx.getString(R.string.watch_off, w.name)) }
                }) { Icon(Icons.Filled.Close, stringResource(R.string.watch_stop) + ": " + w.name) }
            })
        }
        if (busy) PrefBlock(indent = false) { WorkBar(null, Modifier.fillMaxWidth()) }
        PrefRow(Icons.Filled.Add, stringResource(if (watched.isEmpty()) R.string.watch_one else R.string.watch_add), if (watched.size >= WatchedPlaylists.MAX) stringResource(R.string.watch_full, WatchedPlaylists.MAX) else stringResource(R.string.watch_add_desc), Modifier.testTag("watch_add"), enabled = !busy && watched.size < WatchedPlaylists.MAX, chevron = false) { adding = true }
        if (watched.isNotEmpty()) PrefRow(Icons.Filled.Refresh, stringResource(R.string.watch_look), enabled = !busy, chevron = false) { WatchRun.look(ctx) }
    }
}

/** A link, or a service and one of its lists: the user's and the ones they follow. What cannot be watched says why in its row. */
@Composable
internal fun WatchDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val services = remember { Providers.connectors().filter { it.requiresAuth && it.isConnected(ctx.env) && !it.linkOnly && !com.xlollx.songport.sync.RadioConnectors.isRadio(it.id) && it.id != com.xlollx.songport.sync.RadioConnectors.SHAZAM } }
    var link by rememberSaveable { mutableStateOf("") }
    var service by rememberSaveable { mutableStateOf(services.firstOrNull()?.id) }
    var lists by remember(service) { mutableStateOf<List<Playlist>?>(null) }
    var error by remember(service) { mutableStateOf<String?>(null) }
    LaunchedEffect(service) {
        val p = service?.let { Providers.byId(it) } ?: return@LaunchedEffect
        try { lists = withContext(Dispatchers.IO) { p.playlists(ctx.env) }.sortedBy { it.ownedByMe } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }
    SheetDialog(
        onDismissRequest = onClose, changed = link.isNotBlank(), modifier = Modifier.testTag("watch_dialog"),
        title = { Text(stringResource(R.string.watch_one)) },
        intro = stringResource(R.string.watch_desc),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth().testTag("watch_link"), label = { Text(stringResource(R.string.watch_link)) }, singleLine = true)
                if (link.isBlank() && services.isNotEmpty()) {
                    ServicePicker(services, service, { service = it })
                    // Said before one is chosen, not after.
                    service?.let { WatchedPlaylists.limit(ctx.env, it) }?.let { ToolNote(it) }
                    val l = lists?.let { foundAmong(it, service) }
                    when {
                        error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                        l == null -> ToolLoading(stringResource(R.string.loading))
                        else -> l.forEach { pl ->
                            val why = remember(service, pl.id) { WatchedPlaylists.problem(ctx.env, service.orEmpty(), pl.id, pl.name, pl.ownedByMe) }
                            PrefRow(null, pl.name, why, enabled = why == null, chevron = false) { WatchRun.add(ctx, service.orEmpty(), pl.id, pl.name, pl.ownedByMe); onClose() }
                        }
                    }
                }
            }
        },
        confirmButton = { if (link.isNotBlank()) MainButton(onClick = { WatchRun.addLink(ctx, link); onClose() }) { Text(stringResource(R.string.watch_title)) } },
        dismissButton = { QuietButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
