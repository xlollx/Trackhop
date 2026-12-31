package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.providers.roleOf
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.NwayPlaces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** For the UI tests: a service's row on "Add a playlist", the row of a new playlist, and one of the sync's own playlists where the start is chosen. */
fun nwayServiceTag(provider: String) = "nway-service-$provider"
const val NWAY_NEW_PLAYLIST_TAG = "nway-new-playlist"
fun nwayInSyncTag(index: Int) = "nway-in-sync-$index"

/** A service's playlists as the page shows them: read, or why not. */
private class PickedLists(val items: List<Playlist> = emptyList(), val error: String? = null, val network: Boolean = false)

/**
 * "Add a playlist" of a multi sync (2.5.0), and its other choices of a playlist: first the services,
 * in groups by what their playlists can do there (NwayPlaces) with the reason for those that cannot,
 * then the playlists of the one tapped. Back goes from the playlists to the services.
 *
 * [starting]: the playlist "Copy from one" starts from. The ones in the sync already come first
 * ([inSync], by their place in the editor's list), then the services that can give. [equal]: the
 * sync keeps its playlists equal, so which services can is what the groups say. [taken]: the
 * playlists already in, which cannot be there twice. [newName]: the name a new playlist gets.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun NwayPicker(
    title: String, starting: Boolean, equal: Boolean, taken: List<NwayEdit.Item>, newName: String, onDismiss: () -> Unit,
    inSync: List<IndexedValue<NwayEdit.Item>> = emptyList(), startNow: NwayEdit.Item? = null, onInSync: (Int) -> Unit = {},
    onPick: (NwayEdit.Item) -> Unit,
) {
    val ctx = LocalContext.current
    val spots = remember { NwayPlaces.of(ctx.env, Connections.connected(ctx.env)) }
    var serviceId by rememberSaveable { mutableStateOf<String?>(null) }
    val service = serviceId?.let { Providers.byId(it) }
    var lists by remember { mutableStateOf<PickedLists?>(null) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(serviceId, again) {
        lists = null
        val p = service ?: return@LaunchedEffect
        lists = withContext(Dispatchers.IO) {
            runCatching {
                val liked = p.libraryEntries(ctx.env, asTarget = !starting).filter { it.id == MusicProvider.LIKED_ID }
                PickedLists((liked + p.playlists(ctx.env).filter { !MusicProvider.isLibrary(it.id) }).once())
            }.getOrElse { e -> PickedLists(error = e.userMessage(ctx), network = isNetText(ctx, e.userMessage(ctx))) }
        }
    }
    // Read here, not only inside the page: its window is a composition of its own, made a moment later, and a
    // load that ends in between would change a state nothing has read yet, which Compose does not report.
    val loaded = lists
    val back = { if (serviceId != null) serviceId = null else onDismiss() }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ThemedScaffold(
                topBar = {
                    ThemedTopAppBar(
                        title = { MultiTitle(service?.label(ctx.env) ?: title) },
                        navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                    )
                },
                bottomBar = {
                    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(52.dp)) { Text(stringResource(R.string.cancel)) }
                        }
                    }
                },
            ) { padding ->
                if (service == null) Column(
                    Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (starting) StartServices(spots, inSync, startNow, onInSync) { serviceId = it }
                    else AddServices(spots, equal) { serviceId = it }
                } else Column(Modifier.padding(padding).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val inAlready = stringResource(R.string.nway_in_sync)
                    val name = service.label(ctx.env)
                    // What each list can do is roleOf's to say: one that cannot be here is shown greyed, with why.
                    val roles = remember(loaded, service.id) { loaded?.items.orEmpty().associate { it.id to roleOf(ctx.env, service, it) } }
                    fun why(p: Playlist): String? =
                        if (taken.any { it.provider == service.id && it.playlistId == p.id }) inAlready
                        else roles.getValue(p.id).let { if (starting) it.noGive else it.noReceive }?.text(ctx.env, name)
                    // One that can only receive on a service whose others can be equal (Liked songs): its row says so before it is chosen.
                    val equalHere = !starting && equal && spots.any { it.provider.id == service.id && it.place == NwayPlaces.Place.EQUAL }
                    fun onlyReceives(p: Playlist): String? = if (equalHere) roles.getValue(p.id).noEqual?.text(ctx.env, name) else null
                    val (free, off) = loaded?.items.orEmpty().partition { why(it) == null && onlyReceives(it) == null }
                    fun picked(p: Playlist) = onPick(NwayEdit.Item(service.id, p.id, p.name, p.trackCount, owned = p.ownedByMe))
                    PlaylistRows(
                        if (loaded == null) null else free, loaded?.error, service, null,
                        onPick = { picked(it) },
                        recentIds = remember(service.id) { recentPlaylistIds(ctx, service.id) },
                        onRetry = { again++ }, networkError = loaded?.network == true,
                        first = {
                            // A new, empty playlist has nothing to give the others: never the one the sync starts from.
                            if (!starting && service.canCreatePlaylists) item("new") {
                                PickerRow(
                                    if (newName.isBlank()) stringResource(R.string.nway_new_playlist) else stringResource(R.string.nway_new_playlist_named, newName),
                                    onClick = { onPick(NwayEdit.Item(service.id, null, "", 0, owned = true)) }, Modifier.testTag(NWAY_NEW_PLAYLIST_TAG),
                                ) { NewPlaylistThumb(48.dp) }
                            }
                            items(off.filter { why(it) == null }, key = { "receives:" + it.id }) { p ->
                                PickerRow(playlistDisplayName(p.id, p.name, service.serviceId).removePrefix("♥ "), onClick = { picked(p) }, subtitle = onlyReceives(p)) { PlaylistThumb(p.name, p.id, 48.dp, imageUrl = p.imageUrl) }
                            }
                        },
                        last = { cannot(off.filter { why(it) != null }, service) { why(it) } },
                    )
                }
            }
        }
    }
}

/** The playlists of a service that cannot be taken, greyed, each with its reason. */
private fun LazyListScope.cannot(off: List<Playlist>, service: MusicProvider, why: (Playlist) -> String?) {
    if (off.isEmpty()) return
    item("cannot") { PickerSectionTitle(stringResource(R.string.nway_cant_here)) }
    items(off, key = { "off:" + it.id }) { p ->
        PickerRow(
            playlistDisplayName(p.id, p.name, service.serviceId).removePrefix("♥ "), onClick = {}, Modifier.alpha(0.6f), enabled = false,
            subtitle = why(p),
        ) { PlaylistThumb(p.name, p.id, 48.dp, imageUrl = p.imageUrl) }
    }
}

/** The services of "Add a playlist": who can be kept equal, who only receives and why, who is of no use here and why. */
@Composable
private fun AddServices(spots: List<NwayPlaces.Spot>, equal: Boolean, onService: (String) -> Unit) {
    val can = spots.filter { it.place == NwayPlaces.Place.EQUAL }
    val receive = spots.filter { it.place == NwayPlaces.Place.RECEIVES }
    if (can.isEmpty() && receive.isEmpty()) Text(stringResource(R.string.shared_no_services), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
    // With "Copy from one" everyone added receives: one group, the reason still said.
    val first = if (equal) can else can + receive
    if (first.isNotEmpty()) NwayBlock(stringResource(if (equal) R.string.nway_can_equal else R.string.nway_can_receive)) { first.forEach { ServiceRow(it) { onService(it.provider.id) } } }
    if (equal && receive.isNotEmpty()) NwayBlock(stringResource(R.string.nway_only_receive)) { receive.forEach { ServiceRow(it) { onService(it.provider.id) } } }
    NwayBlock(stringResource(R.string.nway_cant_here)) {
        // The user's own accounts that are only read, by name; charts, radio and the like together.
        val (own, others) = spots.filter { it.place == NwayPlaces.Place.NOT_HERE }.partition { it.provider.requiresAuth }
        own.forEach { ServiceRow(it, null) }
        val why = stringResource(if (equal) R.string.nway_why_read_only else R.string.nway_why_read_only_start)
        if (others.isNotEmpty() || own.isEmpty()) PrefRow(Icons.Filled.Radio, stringResource(R.string.nway_charts_radio), why, enabled = false)
        PrefRow(Icons.Filled.Person, stringResource(R.string.nway_friends_playlist), Why.NOT_YOURS.text(LocalContext.current.env, ""), enabled = false)
    }
}

/** Where "Copy from one" starts: one of the sync's own playlists, or another of a service that can give. */
@Composable
private fun StartServices(spots: List<NwayPlaces.Spot>, inSync: List<IndexedValue<NwayEdit.Item>>, now: NwayEdit.Item?, onInSync: (Int) -> Unit, onService: (String) -> Unit) {
    val give = spots.filter { it.gives }
    if (give.isEmpty()) Text(stringResource(R.string.shared_no_services), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
    if (inSync.isNotEmpty()) {
        NwayBlock(stringResource(R.string.nway_in_sync)) {
            inSync.forEach { (i, item) ->
                PrefRow(null, nwayTitle(item), nwayService(item.provider), Modifier.testTag(nwayInSyncTag(i)), leading = { NwayLogo(Providers.byId(item.provider)) }) { onInSync(i) }
            }
            if (now != null) Text(
                stringResource(R.string.nway_start_swap, nwayService(now.provider)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
    if (give.isNotEmpty()) NwayBlock(stringResource(if (inSync.isEmpty()) R.string.nway_starts_here else R.string.nway_other_playlist)) {
        give.forEach { s -> ServiceRow(s.copy(why = null)) { onService(s.provider.id) } }
    }
}

@Composable
private fun ServiceRow(spot: NwayPlaces.Spot, onClick: (() -> Unit)?) {
    val ctx = LocalContext.current
    PrefRow(
        null, spot.provider.label(ctx.env), spot.why?.text(ctx.env, spot.provider.label(ctx.env)), Modifier.testTag(nwayServiceTag(spot.provider.id)), enabled = onClick != null,
        leading = { NwayLogo(spot.provider, enabled = onClick != null) }, onClick = onClick,
    )
}
