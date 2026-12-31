package com.xlollx.songport.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import com.xlollx.songport.providers.*
import android.net.Uri
import com.xlollx.songport.sync.QuotaMeter
import com.xlollx.songport.providers.YouTubeProvider
import androidx.compose.material3.OutlinedTextField
import com.xlollx.songport.data.Store
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import com.xlollx.songport.auth.AuthEvents
import com.xlollx.songport.auth.AuthFlow
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Connectors, not services: the screen starts empty and the user adds one entry per account they
 * want to use ("Spotify", "Spotify 2", "Files"...), each with its own name. Several connectors of
 * the same service are separate accounts; Files allows one.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AccountsScreen(snackbar: SnackbarHostState, showAdd: Boolean, onShowAdd: (Boolean) -> Unit, onSetup: (MusicProvider) -> Unit, onManageFiles: () -> Unit = {}, onSendTo: (id: String, name: String) -> Unit = { _, _ -> }, onFilesInTools: (FilesStart) -> Unit = {}, pendingAdd: String? = null, onPendingAddTaken: () -> Unit = {}, onPendingAddLeft: () -> Unit = {}, addKind: com.xlollx.songport.providers.ServiceCatalog.Category? = null) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    // Ricalcola lo stato connesso/non connesso quando si torna dal browser (login) o dopo logout.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    // Il login loopback (Google) finisce fuori da ogni Activity: ci avvisa da qui.
    val authVersion by AuthEvents.version.collectAsState()
    LaunchedEffect(authVersion) { refresh++ }

    // The way to a service the sync editor asked for (pendingAdd) is open here: a dialog of it closed without
    // going on is said to the caller, which takes the user back to the editor.
    var forEditor by rememberSaveable { mutableStateOf(false) }
    fun leftForEditor() { if (forEditor) { forEditor = false; onPendingAddLeft() } }

    var connectFor by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    connectFor?.let { p ->
        ConnectDialog(p, onDismiss = { connectFor = null; leftForEditor() }, onOwnKey = { connectFor = null; forEditor = false; onSetup(p) }) {
            connectFor = null
            forEditor = false
            AuthFlow.start(ctx, p)
        }
    }
    // An account just added, or added before and never signed in: straight to its key page or its sign-in (ConnectPath).
    fun goOn(p: MusicProvider) {
        scope.launch {
            val (connected, configured) = withContext(Dispatchers.IO) { p.isConnected(ctx) to p.isConfigured(ctx) }
            when (ConnectPath.next(p.requiresAuth, connected, configured, app = p.installUrl != null, guide = p.setupGuide != null)) {
                ConnectPath.Next.NOTHING -> forEditor = false
                ConnectPath.Next.APP -> { forEditor = false; runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.installUrl))) } }
                ConnectPath.Next.KEY -> { forEditor = false; onSetup(p) }
                ConnectPath.Next.SIGN_IN -> connectFor = p
            }
        }
    }
    fun addFirst(service: MusicProvider) {
        val p = Providers.byId(addConnector(store, service, service.displayName)) ?: service
        com.xlollx.songport.sync.Scheduler.applyKeepAlive(ctx)
        goOn(p)
    }

    // "+": pick a service, then name the connector.
    var naming by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    // A radio is added with its station (one connector per station); Shazam once, with nothing to ask.
    var radioAdding by rememberSaveable { mutableStateOf(false) }
    fun addSpecial(service: MusicProvider): Boolean = when (service.serviceId) {
        com.xlollx.songport.sync.RadioConnectors.SERVICE -> { radioAdding = true; true }
        com.xlollx.songport.sync.RadioConnectors.SHAZAM -> { store.updateSettings { com.xlollx.songport.sync.RadioConnectors.addShazam(it) }; true }
        else -> false
    }
    if (radioAdding) RadioAddDialog(onDismiss = { radioAdding = false; leftForEditor() }) { station, name, color ->
        radioAdding = false
        forEditor = false
        store.updateSettings { com.xlollx.songport.sync.RadioConnectors.add(it, station, name, color).first }
    }
    if (showAdd) ServiceChooserDialog(
        role = com.xlollx.songport.providers.ServiceCatalog.Role.ADD,
        startKind = addKind,
        connectors = data.settings.connectors,
        // The accounts at hand, with their colour: signed in, or needing no sign-in (File).
        // Asked off the main thread: a web connector on a store build is another app.
        accounts = produceState<List<MusicProvider>?>(null, data.settings.connectors, refresh) {
            value = withContext(Dispatchers.IO) { Providers.connectors().filter { !it.requiresAuth || Connections.isConnected(ctx.env, it) } }
        }.value,
        onDismiss = { onShowAdd(false) },
        onPick = { service ->
            onShowAdd(false)
            if (addSpecial(service)) return@ServiceChooserDialog
            // The first account of a service needs no name of its own (the service's, renamable from
            // ⋮): straight to its sign-in, as the first-sync sheet does. A second one is named first.
            if (data.settings.connectors.none { Providers.byId(it)?.serviceId == service.serviceId }) addFirst(service) else naming = service
        },
    )
    // A service picked in the sync editor's chooser (or the account it asks to sign in): the same way as the "+" here,
    // and an account of it still waiting for its key or its sign-in is gone on with. In the screen's own scope:
    // taking the request changes this effect's key, which would cancel it.
    LaunchedEffect(pendingAdd) {
        val id = pendingAdd ?: return@LaunchedEffect
        onPendingAddTaken()
        val service = Providers.services().firstOrNull { it.id == id } ?: Providers.byId(id) ?: return@LaunchedEffect
        forEditor = true
        // The radio's dialog can still be closed without a station; Shazam is simply there.
        if (addSpecial(service)) { forEditor = radioAdding; return@LaunchedEffect }
        scope.launch {
            val accounts = withContext(Dispatchers.IO) {
                store.data.settings.connectors.mapNotNull { Providers.byId(it) }.filter { it.serviceId == service.serviceId }
                    .map { ConnectPath.Account(it.id, it.serviceId, ready = !it.requiresAuth || it.isConnected(ctx)) }
            }
            when (val start = ConnectPath.start(id, service.serviceId, accounts)) {
                is ConnectPath.Start.GoOn -> Providers.byId(start.id)?.let { goOn(it) }
                ConnectPath.Start.AddFirst -> addFirst(service)
                ConnectPath.Start.NameFirst -> naming = service
            }
        }
    }
    naming?.let { service ->
        val n = data.settings.connectors.count { Providers.byId(it)?.serviceId == service.serviceId } + 1
        NameDialog(
            title = stringResource(R.string.connector_add),
            initial = if (n == 1) service.displayName else "${service.displayName} $n",
            onDismiss = { naming = null; leftForEditor() },
        ) { name ->
            naming = null
            val id = addConnector(store, service, name)
            com.xlollx.songport.sync.Scheduler.applyKeepAlive(ctx)
            // Wanted by the sync editor: on to its sign-in too, not left as a card to find.
            if (forEditor) Providers.byId(id)?.let { goOn(it) }
        }
    }
    var renaming by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    renaming?.let { p ->
        NameDialog(stringResource(R.string.connector_rename), p.label(ctx), onDismiss = { renaming = null }) { name ->
            renaming = null
            store.updateSettings { s -> s.copy(connectorNames = s.connectorNames + (p.id to name)) }
        }
    }
    // ⋮ › Colour: a ring round the account's logo, wherever the account shows.
    var colouring by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    colouring?.let { p ->
        AccountColorDialog(data.settings.connectorColors[p.id], onDismiss = { colouring = null }) { key ->
            colouring = null
            store.updateSettings { s -> com.xlollx.songport.data.AccountColors.set(s, p.id, key) }
        }
    }

    fun remove(p: MusicProvider) {
        val inUse = data.syncs.any { it.source.provider == p.id || it.target.provider == p.id || it.via == p.id }
        if (inUse) {
            scope.launch { snackbar.showSnackbar(ctx.getString(R.string.account_remove_blocked)) }
            return
        }
        if (p.requiresAuth) runCatching { p.disconnect(ctx) }
        // A radio station's connector goes with its station.
        if (com.xlollx.songport.sync.RadioConnectors.isRadio(p.id)) return store.updateSettings { com.xlollx.songport.sync.RadioConnectors.remove(it, p.id) }
        store.updateSettings { s ->
            s.copy(
                connectors = s.connectors.filter { it != p.id },
                connectorNames = s.connectorNames - p.id,
                connectorColors = s.connectorColors - p.id,
                extraAccounts = if (p.slot.isEmpty()) s.extraAccounts
                else s.extraAccounts + (p.serviceId to s.extraAccounts[p.serviceId].orEmpty().filter { it != p.slot }),
            )
        }
        // Steps begun for its key and never finished: nothing left to continue.
        if (store.data.settings.connectors.none { Providers.byId(it)?.serviceId == p.serviceId }) KeyProgressStore.of(ctx).clear(p.serviceId)
        com.xlollx.songport.sync.Scheduler.applyKeepAlive(ctx)
    }

    // Reading the settings here subscribes this scope to the store: a new connector shows up at once.
    val providers = remember(data.settings.connectors, data.settings.extraAccounts, data.settings.connectorNames) {
        data.settings.connectors.mapNotNull { Providers.byId(it) }
    }
    val ownVersion by DiyChanges.version.collectAsState()
    // Services the user made: beside the accounts, never among them.
    val own = remember(ownVersion, refresh) { DiyEntries.any() }
    if (providers.isEmpty() && !own) {
        EmptyState(Icons.Filled.AccountCircle, stringResource(R.string.connectors_empty_title), stringResource(R.string.connectors_empty_body))
        return
    }
    // The search and the chips over the list. Official and Web are told apart on a store build only
    // where Trackhop Bridge is installed (AccountsFilter.chips).
    var query by rememberSaveable { mutableStateOf("") }
    var chipName by rememberSaveable { mutableStateOf(AccountChip.ALL.name) }
    val storeBuild = BuildConfig.STORE_BUILD
    val bridgeInstalled = remember(refresh) { BridgePlugin.installed(ctx) }
    val chip = AccountsFilter.effective(AccountChip.valueOf(chipName), storeBuild, bridgeInstalled)
    val filtering = query.isNotBlank() || chip != AccountChip.ALL
    // Read from the sign-ins only while a filter is on: the cards read them for themselves otherwise.
    val entries = if (!filtering) null else remember(providers, refresh) {
        providers.map { p ->
            val connected = p.requiresAuth && runCatching { p.isConnected(ctx) }.getOrDefault(false)
            AccountEntry(
                p.id, p.displayName, com.xlollx.songport.providers.Providers.customName(p.id),
                if (connected) runCatching { p.accountName(ctx) }.getOrNull() else null, p.pluginBased || p.unofficial, connected,
            )
        }
    }
    val shown = if (entries == null) providers else {
        val ids = AccountsFilter.shown(entries, query, chip, storeBuild, bridgeInstalled).mapTo(HashSet()) { it.id }
        providers.filter { it.id in ids }
    }
    // Discogs' token (1.18) is an official API's: shown with All and Official, and found by its name.
    val discogs = com.xlollx.songport.Features.v2(data.settings) && (chip == AccountChip.ALL || chip == AccountChip.OFFICIAL) &&
        (query.isBlank() || "Discogs".contains(query.trim(), ignoreCase = true))

    // A connector asked by a notification (ConnectorFocus): scrolled to (the filter let go if it hides it).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val focusAsked by ConnectorFocus.request.collectAsState()
    val keystoreTrouble = remember { com.xlollx.songport.data.TokenStore.unavailable(ctx) != null }
    val oldWebView = remember { com.xlollx.songport.platform.WebViewInfo.outdated(ctx) != null }
    LaunchedEffect(focusAsked, providers) {
        val id = focusAsked ?: return@LaunchedEffect
        if (shown.none { it.id == id }) { query = ""; chipName = AccountChip.ALL.name }
        val index = providers.indexOfFirst { it.id == id }
        // Before the cards: the intro, the keystore's banner when shown, the search.
        if (index < 0 && com.xlollx.songport.diy.DiyServices.isDiy(id)) runCatching { listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
        if (index >= 0) runCatching { listState.animateScrollToItem(index + 2 + (if (keystoreTrouble) 1 else 0) + (if (oldWebView) 1 else 0)) }
        ConnectorFocus.request.value = null
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp + LocalBottomBarInset.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "intro") { TrustBanner() }
        // The saved sign-ins could not be opened: said here, where every service would just look disconnected.
        if (keystoreTrouble) item(key = "keystore") { KeystoreBanner() }
        // An old system WebView: a notice only (web sign-ins may fail on it), with the button to its Play page.
        if (oldWebView) item(key = "webview-old") { WebViewOldNotice() }
        item(key = "search") {
            AccountsSearch(
                query = query, onQuery = { query = it },
                chips = AccountsFilter.chips(storeBuild, bridgeInstalled), chip = chip, onChip = { chipName = it.name },
            )
        }
        if (shown.isEmpty() && !discogs && !own) item(key = "no-match") {
            Text(
                stringResource(R.string.accounts_no_match), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            )
        }
        items(shown, key = { it.id }) { p ->
            key(refresh) {
                if (p.serviceId == LocalFilesProvider.serviceId) FilesCard(snackbar, onRemove = { remove(p) }, onManage = onManageFiles, onSendTo = onSendTo, onOpenInTools = onFilesInTools)
                // A source with nothing to sign in to (the charts): its name, what it is, remove.
                else if (!p.requiresAuth) PlainSourceCard(
                    p, label = p.label(ctx), onRemove = { remove(p) },
                    // A radio station: named and coloured like any account, with its station and its syncs.
                    onRename = { renaming = p }.takeIf { com.xlollx.songport.sync.RadioConnectors.isRadio(p.id) },
                    onColor = { colouring = p }.takeIf { com.xlollx.songport.sync.RadioConnectors.isRadio(p.id) },
                    syncs = com.xlollx.songport.sync.RadioConnectors.syncsOf(data.syncs, p.id).size,
                )
                else ProviderCard(
                    p = p,
                    // Read here, where the connector names are observed: the card itself is skipped
                    // when only the name changes (same provider), and a rename would not show.
                    label = p.label(ctx),
                    trouble = remember(data.reports, p.id) { lastRunTrouble(data, p) },
                    quotaUsed = if (p.serviceId == YouTubeProvider.SERVICE) QuotaMeter.used(data, YouTubeProvider.SERVICE) else null,
                    searchesUsed = if (p.serviceId == YouTubeProvider.SERVICE) QuotaMeter.searchesUsed(data, YouTubeProvider.SERVICE) else null,
                    onSetup = onSetup,
                    onConnect = { connectFor = p },
                    onRename = { renaming = p },
                    onColor = { colouring = p },
                    onRemove = { remove(p) },
                    onChanged = { refresh++ },
                    onMessage = { m -> scope.launch { snackbar.showSnackbar(m) } },
                )
            }
        }
        // 1.18: Discogs is not a place playlists go to, but its token is an account: set here too.
        if (discogs) item(key = "discogs-account") { DiscogsAccountCard() }
        if (own && (chip == AccountChip.ALL || chip == AccountChip.WEB)) DiyEntries.accounts(this, query)
    }
}

/** The search over the accounts and the chips under it (All, Official, Web, Connected: those [chips] offers), one chosen. */
@Composable
private fun AccountsSearch(query: String, onQuery: (String) -> Unit, chips: List<AccountChip>, chip: AccountChip, onChip: (AccountChip) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query, onValueChange = onQuery, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (query.isEmpty()) null else { { IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.syncs_find_clear)) } } },
            label = { Text(stringResource(R.string.accounts_search)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach { c ->
                FilterChip(
                    shape = CircleShape, colors = themedChipColors(),
selected = c == chip, onClick = { onChip(c) },
                    label = {
                        Text(stringResource(when (c) {
                            AccountChip.ALL -> R.string.accounts_filter_all
                            AccountChip.OFFICIAL -> R.string.accounts_filter_official
                            AccountChip.WEB -> R.string.accounts_filter_web
                            AccountChip.CONNECTED -> R.string.accounts_filter_connected
                        }))
                    },
                )
            }
        }
    }
}

/** Accounts › ⋮ › Colour: the seven colours an account can wear round its logo, and None (the default). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AccountColorDialog(selected: String?, onDismiss: () -> Unit, onSelect: (String?) -> Unit) {
    val current = selected?.takeIf { com.xlollx.songport.data.AccountColors.hex(it) != null }
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.job_color)) },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Swatch(MaterialTheme.colorScheme.surfaceContainerHighest, stringResource(R.string.account_color_none), current == null) { onSelect(null) }
                com.xlollx.songport.data.AccountColors.ALL.forEach { (key, _) ->
                    val argb = com.xlollx.songport.data.AccountColors.argb(key) ?: return@forEach
                    Swatch(androidx.compose.ui.graphics.Color(argb), stringResource(accountColorName(key)), current == key) { onSelect(key) }
                }
            }
        },
        confirmButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** An account colour's name, for TalkBack. */
internal fun accountColorName(key: String): Int = when (key) {
    "red" -> R.string.color_red
    "amber" -> R.string.color_amber
    "green" -> R.string.color_green
    "blue" -> R.string.color_blue
    "purple" -> R.string.color_purple
    "pink" -> R.string.color_pink
    else -> R.string.color_teal
}

/** Accounts › Discogs: the personal token that reads the collection, the wantlist and the prices (Discover › My records). */
@Composable
private fun DiscogsAccountCard() {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    if (open) DiscogsTokenDialog { open = false }
    PageCard(shape = MaterialTheme.shapes.large, edge = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)) {
        Column(Modifier.fillMaxWidth().clickable { open = true }.padding(16.dp)) {
            Text("Discogs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.discogs_account_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(remember(open) { discogsTokenState(ctx) }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * Adds a connector of [service] named [name] and returns its id: the first connector of a service
 * takes the primary slot, the next ones a numbered slot.
 */
internal fun addConnector(store: Store, service: MusicProvider, name: String): String {
    var id = ""
    store.updateSettings { s ->
        val primaryTaken = service.serviceId in s.connectors
        val slot = if (!primaryTaken) "" else {
            val used = s.extraAccounts[service.serviceId].orEmpty()
            ((used.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 1) + 1).toString()
        }
        id = if (slot.isEmpty()) service.serviceId else "${service.serviceId}@$slot"
        s.copy(
            connectors = s.connectors + id,
            connectorNames = s.connectorNames + (id to name),
            extraAccounts = if (slot.isEmpty()) s.extraAccounts
            else s.extraAccounts + (service.serviceId to s.extraAccounts[service.serviceId].orEmpty() + slot),
        )
    }
    return id
}

/** The services offered to add, in display order: plugin-based ones only where this build may name them or a plugin is installed. */
internal fun addableServices(ctx: android.content.Context): List<MusicProvider> =
    Providers.services().filter { offeredToAdd(it, BuildConfig.PLUGIN_LINKS) { it.isConfigured(ctx) } && !(it is DeezerProvider && !it.offered(ctx.env)) }

/** [p] can be added here: not a link-only source, and a web sign-in only where this build may name it ([pluginLinks]) or its connector answers ([configured]). */
internal fun offeredToAdd(p: MusicProvider, pluginLinks: Boolean, configured: () -> Boolean): Boolean =
    !p.linkOnly && (!p.pluginBased || pluginLinks || configured())

/**
 * A key setup page's other way in, for an account the service gives no key to: Spotify without
 * Premium signs in by "Spotify (web)". Named and offered only where that route is among the
 * services this install can add ([addableServices]).
 */
internal object KeylessRoute {
    private val ROUTES = mapOf(com.xlollx.songport.providers.SpotifyProvider.SERVICE to com.xlollx.songport.providers.SpotifyBridgeProvider.SERVICE)

    fun of(provider: MusicProvider, addable: List<MusicProvider>): MusicProvider? =
        ROUTES[provider.serviceId]?.let { id -> addable.firstOrNull { it.serviceId == id } }

    fun of(ctx: android.content.Context, provider: MusicProvider): MusicProvider? =
        if (provider.serviceId !in ROUTES) null else of(provider, addableServices(ctx))
}

/** The official Deezer is kept from new users (Deezer accepts no new apps): true when this build is in that case. */
internal fun deezerOfficialWithheld(ctx: android.content.Context): Boolean =
    Providers.services().any { it is DeezerProvider && !it.offered(ctx.env) }

/** Why Deezer, or its official route, is not offered: a plain fact, nothing to tap, no other way named. */
@Composable
internal fun DeezerWhyRow(official: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(if (official) R.string.deezer_why_official_title else R.string.deezer_why_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.deezer_why_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val close = rememberDiscardGuard(name != initial, onClose = onDismiss)
    FitDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                label = { Text(stringResource(R.string.connector_name_label)) }, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(stringResource(R.string.help_connector_name)) },
            )
        },
        confirmButton = { MainButton(enabled = name.isNotBlank(), onClick = { onConfirm(name.trim()) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun TrustBanner() {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.accounts_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** The phone's secure storage did not open: the sign-ins are not lost, they cannot be read right now. */
@Composable
private fun KeystoreBanner() {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.errorContainer).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onErrorContainer)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.accounts_keystore_unavailable), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

@Composable
private fun ProviderCard(
    p: MusicProvider,
    label: String,
    quotaUsed: Long?,
    searchesUsed: Long? = null,
    onSetup: (MusicProvider) -> Unit,
    onConnect: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
    onChanged: () -> Unit,
    onColor: () -> Unit = {},
    onMessage: (String) -> Unit = {},
    /** The newest run through this connector failed because of it (its name in the error), lately. */
    trouble: Boolean = false,
) {
    val ctx = LocalContext.current
    // Letture dal token cifrato: una volta per scheda, non a ogni ridisegno (key(refresh) le rinnova).
    val configured = remember(p.id) { p.isConfigured(ctx) }
    val connected = remember(p.id) { p.isConnected(ctx) }
    val account = remember(p.id) { p.accountName(ctx) }
    // The phone's secure storage did not open: what was signed in to meanwhile is kept without encryption, and the card says so.
    // A web service answers from its own app, which may have to start first: asked off the main thread, null meanwhile.
    val known = remember(p.id) { if (!connected) false else if (p.pluginBased) null else com.xlollx.songport.data.TokenStore.unavailable(ctx) != null }
    val told by androidx.compose.runtime.produceState<Boolean?>(null, p.id) {
        if (known == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.xlollx.songport.providers.BridgePlugin.keptPlain(ctx, p) }
    }
    val plain = known ?: told
    // A web session gone for good (SoundCloud): connected on paper, but only a new sign-in brings it back.
    val expired = remember(p.id) { connected && p is SoundCloudBridgeProvider && p.sessionExpired(ctx.env) }
    // A card of the page, as a section of Tools or Settings: the pill says the state, a session gone wears the error's line.
    // The edge tells the state at a glance (owner, 12/11: keep the outline round connector cards):
    // the error tone when the session is gone, the success tone when connected, a hairline otherwise.
    // In between, amber: connected, but the newest sync through it failed on its side.
    val edge = when {
        expired -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        connected && trouble -> toneContent(Tone.Warning).copy(alpha = 0.7f)
        connected -> Tones.onSuccessContainer().copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }
    PageCard(shape = MaterialTheme.shapes.large, edge = edge) {
        // Little room for the words (a narrow phone, a large font): the state goes under the name and the
        // line on encryption above the buttons, instead of each squeezing the other.
        val tight = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 300f
        val state: @Composable () -> Unit = {
            if (expired) StatusPill(stringResource(R.string.session_expired), Tone.Error)
            else if (connected && trouble) StatusPill(stringResource(R.string.account_last_sync_failed), Tone.Warning)
            else if (connected) StatusPill(stringResource(R.string.connected), Tone.Ok, Icons.Filled.CheckCircle)
            else if (!configured) StatusPill(stringResource(R.string.not_configured), Tone.Neutral)
        }
        val encrypted: @Composable (Modifier) -> Unit = { m ->
            // Its room is there from the start; the words come with the answer.
            Row(m.alpha(if (plain == null) 0f else 1f), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (plain == true) Icons.Filled.LockOpen else Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(if (plain == true) R.string.account_plain else R.string.account_encrypted), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ServiceLogo(p, 48.dp, ring = accountRing(p.id))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        label + (if (!p.canWrite) " · " + stringResource(R.string.read_only) else "") +
                            (if (p.experimental) " · " + stringResource(R.string.experimental) else if (p.alpha) " · " + stringResource(R.string.alpha) else if (p.beta) " · " + stringResource(R.string.beta) else ""),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            expired -> stringResource(R.string.session_expired_hint)
                            connected -> stringResource(R.string.connected_as, account ?: p.displayName)
                            p.slot.isEmpty() -> stringResource(p.noteRes)
                            else -> stringResource(R.string.not_connected)
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (tight) { Spacer(Modifier.height(4.dp)); state() }
                }
                if (!tight) { Spacer(Modifier.width(8.dp)); state() }
            }
            // YouTube Music: the profile the account acts as (its own channel, or a brand account), where the connectors offer it.
            // Right after sign-in the choice is offered once, when the account has more than one profile.
            var choosingChannel by remember { mutableStateOf(false) }
            val channels = p is YouTubeBridgeProvider && connected && remember(p.id) { p.channelsSupported(ctx.env) }
            var autoChannel by remember(p.id, account) { mutableStateOf(channels && !YtmProfiles.asked(ctx, p.id, account)) }
            if (p is YouTubeBridgeProvider && (choosingChannel || autoChannel)) YtmChannelDialog(
                p, account, auto = autoChannel && !choosingChannel,
                onDismiss = { choosingChannel = false; autoChannel = false; onChanged() },
            ) { choosingChannel = false; autoChannel = false; onChanged() }
            if (channels && p is YouTubeBridgeProvider) {
                val profile = remember(p.id) { p.channelName(ctx.env) } ?: account
                val warning = remember(p.id) { YtmProfiles.warning(ctx, p.id) }
                Spacer(Modifier.height(8.dp))
                if (warning != null) PageNote(
                    stringResource(R.string.ytm_profile_card_wrong, warning.first, warning.second), tone = Tone.Warning,
                    trailing = { TextButton(onClick = { choosingChannel = true }) { Text(stringResource(R.string.ytm_profile_change)) } },
                ) else if (profile != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.ytm_profile_row, profile) + (if (remember(p.id) { p.channelName(ctx.env) } != null) " · " + stringResource(R.string.ytm_profile_brand) else ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = { choosingChannel = true }) { Text(stringResource(R.string.ytm_profile_change)) }
                }
            }
            // YouTube Music (Google API): a channel with nothing on it, said once after sign-in; only Google's chooser picks another profile.
            if (p is YouTubeProvider && connected) {
                var officialEmpty by remember(p.id, account) { mutableStateOf(YtmProfiles.officialEmpty(ctx, p.id, account)) }
                LaunchedEffect(p.id, account) {
                    if (officialEmpty == null) {
                        val empty = withContext(Dispatchers.IO) { p.looksEmpty(ctx.env) }
                        YtmProfiles.setOfficialEmpty(ctx, p.id, account, empty)
                        officialEmpty = empty
                    }
                }
                if (officialEmpty == true) {
                    Spacer(Modifier.height(8.dp))
                    PageNote(stringResource(R.string.youtube_empty_channel), tone = Tone.Warning)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { YtmProfiles.setOfficialEmpty(ctx, p.id, account, false); officialEmpty = false }) { Text(stringResource(R.string.youtube_empty_keep)) }
                        Spacer(Modifier.width(8.dp))
                        // Google's chooser comes every time: a fresh check follows the new sign-in.
                        Button(onClick = { YtmProfiles.setOfficialEmpty(ctx, p.id, account, null); onConnect() }) { Text(stringResource(R.string.sign_in_again)) }
                    }
                }
            }
            // Last.fm (#134): its last.fm website session, signed in, ended ("Sign in again") or offered, where the build has it.
            if (p is com.xlollx.songport.providers.LastFmProvider && connected) LastFmWebSection(p, onChanged, onMessage)
            // A server with two addresses (2.2): the one that answered last (nothing until one has).
            val via = remember(p.id) { (p as? com.xlollx.songport.providers.CredentialsProvider)?.takeIf { connected }?.let { c -> runCatching { c.awayAddress(ctx.env)?.let { away -> c.addressAnswered(ctx.env)?.let { it to (it == away) } } }.getOrNull() } }
            via?.let { (address, isAway) ->
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(if (isAway) R.string.account_via_away else R.string.account_via_home, address.removePrefix("https://").removePrefix("http://")),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // "Try both addresses": what each did, instead of a guess.
            if (via != null || ((p as? com.xlollx.songport.providers.CredentialsProvider)?.takeIf { connected }?.awayAddress(ctx.env) != null)) {
                val cp = p as com.xlollx.songport.providers.CredentialsProvider
                var trying by remember(p.id) { mutableStateOf(false) }
                var tried by remember(p.id) { mutableStateOf<List<String>>(emptyList()) }
                val tryScope = rememberCoroutineScope()
                TextButton(enabled = !trying, onClick = {
                    trying = true
                    tryScope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { cp.tryAddresses(ctx.env) }.getOrDefault(emptyList()) }
                        tried = r.map { com.xlollx.songport.net.ServerAddresses.line(it, stringsOf(ctx)) }
                        trying = false
                    }
                }) { Text(stringResource(R.string.account_try_both)) }
                tried.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (connected && quotaUsed != null) QuotaCard(used = quotaUsed, sharedCredentials = !p.usesOwnCredentials(ctx), searches = searchesUsed)
            // Detto una volta, dove si sceglie di usarlo: meglio qui che come sorpresa a sync finita.
            if (p.experimental || p.alpha || p.beta) {
                Spacer(Modifier.height(8.dp))
                PageNote(stringResource(if (p.experimental) p.experimentalNoteRes else if (p.alpha) R.string.alpha_note else R.string.beta_note))
            }
            if (p.hasNewWrites && connected) NewWritesSection(p)
            if (p is com.xlollx.songport.providers.CloneHeroProvider) CloneHeroFolderSection()
            else if (p.category == com.xlollx.songport.providers.ServiceCatalog.Category.GAMES) GamesFolderSection()
            else if (p is com.xlollx.songport.providers.KodiProvider) KodiFolderSection()
            if (p is com.xlollx.songport.providers.RadioProvider) TruckRadioSection()
            if (p.usesOwnCredentials(ctx)) {
                Spacer(Modifier.height(8.dp))
                // A tap opens the key's screen (the same as the menu's change-key entry): it looks like a row to tap.
                PageNote(
                    stringResource(R.string.setup_using_own), icon = Icons.Filled.Key,
                    modifier = if (p.setupGuide != null && p.slot.isEmpty()) Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button) { onSetup(p) } else Modifier,
                    trailing = if (p.setupGuide != null && p.slot.isEmpty()) ({ Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(end = 8.dp)) }) else null,
                )
            } else if (!configured && !connected) {
                Spacer(Modifier.height(8.dp))
                PageNote(stringResource(p.notConfiguredRes ?: R.string.not_configured_hint), tone = Tone.Error)
            }
            Spacer(Modifier.height(8.dp))
            // "Reconnect" at work: the session renewed on its own first.
            var reconnecting by remember(p.id) { mutableStateOf(false) }
            if (reconnecting) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.reconnect_working), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (connected && tight) encrypted(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (connected && !tight) encrypted(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                var testing by remember { mutableStateOf(false) }
                if (testing) ConnectionTestDialog(p) { testing = false }
                // Deezer Family (#82): the profile the account acts as. Asked once right after the sign-in
                // (the connectors then hold a choice), changeable later from the menu.
                var choosingProfile by remember { mutableStateOf(false) }
                var askProfiles by remember { mutableStateOf<List<DeezerBridgeProvider.Profile>?>(null) }
                var family by remember(p.id) { mutableStateOf(false) }
                if (p is DeezerBridgeProvider && connected) LaunchedEffect(p.id) {
                    val state = kotlinx.coroutines.withContext(Dispatchers.IO) { p.familyState(ctx.env) }
                    family = state.supported && state.family == true
                    if (!state.supported || state.chosen || state.family == false) return@LaunchedEffect
                    val list = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { p.profiles(ctx.env) }.getOrNull() }.orEmpty()
                    if (list.size >= 2) { family = true; askProfiles = list }
                }
                if (p is DeezerBridgeProvider) {
                    if (askProfiles != null) DeezerProfileDialog(p, firstTime = true, preloaded = askProfiles, onDismiss = { askProfiles = null }) { askProfiles = null; onChanged() }
                    if (choosingProfile) DeezerProfileDialog(p, firstTime = false, onDismiss = { choosingProfile = false }) { choosingProfile = false; onChanged() }
                }
                var startingOver by remember { mutableStateOf(false) }
                val cardScope = rememberCoroutineScope()
                if (startingOver && p is com.xlollx.songport.providers.StartsOver) FitDialog(
                    onDismissRequest = { startingOver = false },
                    title = { Text(stringResource(R.string.start_over_title, p.label(ctx))) },
                    text = { Text(stringResource(R.string.start_over_body, p.displayName)) },
                    confirmButton = {
                        MainButton(onClick = {
                            startingOver = false
                            cardScope.launch {
                                kotlinx.coroutines.withContext(Dispatchers.IO) { p.startOver(ctx.env) }
                                onMessage(ctx.getString(R.string.start_over_done, p.label(ctx)))
                                onChanged()
                            }
                        }) { Text(stringResource(R.string.start_over)) }
                    },
                    dismissButton = { QuietButton(onClick = { startingOver = false }) { Text(stringResource(R.string.cancel)) } },
                )
                val actions = listOfNotNull(
                    if (connected) MenuAction(stringResource(R.string.account_test), { testing = true }) else null,
                    // Every account, signed in or not: renewed on its own, else signed out and on to its sign-in.
                    if (p.requiresAuth) MenuAction(stringResource(R.string.account_reconnect), {
                        if (!reconnecting) {
                            reconnecting = true
                            val label = p.label(ctx)
                            cardScope.launch {
                                com.xlollx.songport.sync.SessionKeepAlive.reconnectFlow(
                                    renew = { com.xlollx.songport.sync.SessionKeepAlive.reconnect(ctx, p) },
                                    signOut = { p.disconnect(ctx) },
                                    signIn = onConnect,
                                    say = { step ->
                                        onMessage(ctx.getString(when (step) {
                                            com.xlollx.songport.sync.SessionKeepAlive.ReconnectStep.RENEWED -> R.string.reconnect_renewed
                                            com.xlollx.songport.sync.SessionKeepAlive.ReconnectStep.SIGN_IN -> R.string.reconnect_sign_in
                                            com.xlollx.songport.sync.SessionKeepAlive.ReconnectStep.OFFLINE -> R.string.reconnect_offline
                                        }, label))
                                    },
                                )
                                reconnecting = false
                                onChanged()
                            }
                        }
                    }) else null,
                    if (channels) MenuAction(stringResource(R.string.ytm_channel), { choosingChannel = true }) else null,
                    if (family) MenuAction(stringResource(R.string.deezer_profile), { choosingProfile = true }) else null,
                    if (p.setupGuide != null && p.slot.isEmpty() && configured) MenuAction(stringResource(R.string.setup_cta), { onSetup(p) }) else null,
                    if (connected && p.revokeUrl != null) MenuAction(stringResource(R.string.account_revoke, p.displayName), {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.revokeUrl)))
                    }) else null,
                    // A web connector starts over: signed out, its sites' data forgotten (connected or not:
                    // a site can remember a sign-in the connector never got, #53).
                    if (p is com.xlollx.songport.providers.StartsOver) MenuAction(stringResource(R.string.start_over), { startingOver = true }) else null,
                    MenuAction(stringResource(R.string.connector_rename), onRename),
                    MenuAction(stringResource(R.string.job_color), onColor),
                    MenuAction(stringResource(R.string.account_remove), onRemove, destructive = true),
                ).let { base ->
                    // Built-in web connectors: Google's block page, the Amazon traffic capture.
                    com.xlollx.songport.providers.BuiltIn.extraActions(ctx, p.serviceId, com.xlollx.songport.data.Store.get(ctx).data.settings.let { it.developerOptions && it.captureUnlocked }).map { (label, intent) ->
                        MenuAction(label, { ctx.startActivity(intent) })
                    } + base
                }
                OverflowMenu(actions)
                when {
                    // The dead session is cleared first (its cookie would be taken again by the sign-in), then a fresh sign-in.
                    expired -> Button(onClick = { p.disconnect(ctx); onConnect() }) { Text(stringResource(R.string.sign_in_again)) }
                    connected -> OutlinedButton(onClick = { p.disconnect(ctx); onChanged() }) { Text(stringResource(R.string.disconnect)) }
                    // Servizio che passa da un'app compagna non ancora installata: il pulsante la scarica.
                    !configured && p.installUrl != null -> Button(onClick = {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.installUrl)))
                    }) { Text(stringResource(R.string.ytm_install)) }
                    // Nessuna chiave per questo servizio: il pulsante principale porta alla procedura guidata.
                    !configured && p.setupGuide != null -> Button(onClick = { onSetup(p) }) { Text(stringResource(R.string.setup_now)) }
                    else -> Button(enabled = configured, onClick = onConnect) { Text(stringResource(R.string.connect)) }
                }
            }
        }
    }
}

/** What the system's picker offers as a playlist file. */
internal val PLAYLIST_FILES = arrayOf(
    "text/*", "text/csv", "text/comma-separated-values", "text/plain",
    "application/json", "application/xml", "text/xml",
    "audio/x-mpegurl", "application/vnd.apple.mpegurl", "application/octet-stream",
)

/** What the File card in Accounts asks of Tools › File playlists, where importing and pasting live (#85); OPEN: the page alone, both on it (the first sheet's file row). */
enum class FilesStart { IMPORT, PASTE, OPEN }

/**
 * File playlists: import, paste, export, delete. Shown in Tools always and in Accounts when the File
 * connector is added. Importing and pasting happen only in Tools: the Accounts card ([onOpenInTools]
 * set) has no picker of its own and sends the person there, where [start] begins the asked action.
 * (#85: the Accounts card's own picker lost the picked file, its card re-keyed when the app resumed.)
 */
@Composable
internal fun FilesCard(
    snackbar: SnackbarHostState,
    onRemove: (() -> Unit)? = null,
    onManage: () -> Unit = {},
    onSendTo: (id: String, name: String) -> Unit = { _, _ -> },
    onOpenInTools: ((FilesStart) -> Unit)? = null,
    start: FilesStart? = null,
    onStarted: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    val libraryImports by LibraryImport.imported.collectAsState()
    LaunchedEffect(version, libraryImports) { lists = withContext(Dispatchers.IO) { LocalFilesProvider.playlists(ctx) } }

    // "Send to a service" right after the import: the list is there, where should it go?
    fun offerSend(id: String, name: String, tracks: Int, leftOut: com.xlollx.songport.sync.ItunesLibrary.LeftOut = com.xlollx.songport.sync.ItunesLibrary.LeftOut()) {
        scope.launch {
            val res = snackbar.showSnackbar(
                message = ctx.getString(R.string.csv_imported, tracks) + (LibraryImport.leftOutText(ctx, leftOut)?.let { "\n" + it } ?: ""),
                actionLabel = ctx.getString(R.string.files_send_to),
                duration = SnackbarDuration.Long,
            )
            if (res == SnackbarResult.ActionPerformed) onSendTo(id, name)
        }
    }

    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    val importLauncher = if (onOpenInTools != null) null
    else rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingImport = uri }
    fun launchImport() = importLauncher?.launch(PLAYLIST_FILES)
    LaunchedEffect(pendingImport) {
        val uri = pendingImport ?: return@LaunchedEffect
        pendingImport = null
        // In the card's scope: clearing pendingImport restarts this effect, which would cancel the import.
        scope.launch {
            // An Apple Music/iTunes library: read a piece at a time, then its playlists to pick (#67).
            val name = withContext(Dispatchers.IO) { displayName(ctx, uri) }
            if (withContext(Dispatchers.IO) { LibraryImport.isLibrary(ctx, uri) }) {
                LibraryImport.start(ctx, uri, name)
                return@launch
            }
            // Any other file of some size (or of a size not said): read the same way, with its progress.
            val size = withContext(Dispatchers.IO) { LibraryImport.size(ctx, uri) }
            if (size < 0 || size > LibraryImport.SMALL_FILE) {
                LibraryImport.startFile(ctx, uri, name)
                return@launch
            }
            // One named as a playlist that is here: update that one, or make a new one (#267)?
            if (withContext(Dispatchers.IO) { runCatching { LibraryImport.asksFirst(ctx.applicationContext, uri, name) }.getOrDefault(false) }) return@launch
            var leftOut = com.xlollx.songport.sync.ItunesLibrary.LeftOut()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // A small one: the same reading, a piece at a time, without the progress. Bytes, not
                    // a UTF-8 reader: a BOM or a Windows-1252 .m3u decodes as written.
                    val input = ctx.contentResolver.openInputStream(uri) ?: error(ctx.getString(R.string.library_cannot_open))
                    input.use { LocalFilesProvider.importStream(ctx, name, com.xlollx.songport.sync.PlaylistFiles.reader(it), onLeftOut = { n -> leftOut = n }) }
                }
            }
            onMain {
                result.onSuccess { pl ->
                    version++
                    offerSend(pl.id, pl.name, pl.trackCount.coerceAtLeast(0), leftOut)
                }.onFailure {
                    // Cut short: nothing was added, said in the person's language.
                    snackbar.showSnackbar(if (it is com.xlollx.songport.sync.ItunesLibrary.Incomplete) ctx.getString(R.string.file_incomplete) else it.userMessage(ctx))
                }
            }
        }
    }

    // How "A - B - C" names in imported files are read (#49).
    var namesOpen by rememberSaveable { mutableStateOf(false) }
    var patternsOpen by rememberSaveable { mutableStateOf(false) }
    if (patternsOpen) {
        val store = remember { Store.get(ctx) }
        FilePatternsDialog(
            initial = store.state.value.settings.fileNamePatterns,
            onDismiss = { patternsOpen = false },
            onSave = { lines ->
                patternsOpen = false
                store.updateSettings { it.copy(fileNameLayout = com.xlollx.songport.sync.PlaylistFiles.NameLayout.CUSTOM.name, fileNamePatterns = lines) }
                scope.launch { snackbar.showSnackbar(ctx.getString(R.string.files_names_saved)) }
            },
        )
    }
    if (namesOpen) {
        val store = remember { Store.get(ctx) }
        val settings by store.state.collectAsState()
        ChoiceDialog(
            title = stringResource(R.string.files_names),
            options = listOf(
                com.xlollx.songport.sync.PlaylistFiles.NameLayout.AUTO to stringResource(R.string.files_names_auto),
                com.xlollx.songport.sync.PlaylistFiles.NameLayout.ARTIST_TITLE to stringResource(R.string.files_names_two),
                com.xlollx.songport.sync.PlaylistFiles.NameLayout.ARTIST_ALBUM_TITLE to stringResource(R.string.files_names_three),
                com.xlollx.songport.sync.PlaylistFiles.NameLayout.CUSTOM to stringResource(R.string.files_names_custom),
            ),
            selected = com.xlollx.songport.sync.PlaylistFiles.NameLayout.of(settings.settings.fileNameLayout),
            onDismiss = { namesOpen = false },
            onSelect = { v ->
                namesOpen = false
                // Own patterns: chosen once they are written (and editable each time it is picked).
                if (v == com.xlollx.songport.sync.PlaylistFiles.NameLayout.CUSTOM) { patternsOpen = true; return@ChoiceDialog }
                store.updateSettings { it.copy(fileNameLayout = v.name) }
                scope.launch { snackbar.showSnackbar(ctx.getString(R.string.files_names_saved)) }
            },
        )
    }

    var pasteOpen by rememberSaveable { mutableStateOf(false) }
    // Asked from the Accounts card: the import or the paste, begun here once.
    LaunchedEffect(start) {
        when (start ?: return@LaunchedEffect) {
            FilesStart.IMPORT -> launchImport()
            FilesStart.PASTE -> pasteOpen = true
            FilesStart.OPEN -> {}
        }
        onStarted()
    }
    if (pasteOpen) PasteListDialog(
        onDismiss = { pasteOpen = false },
        onImport = { name, text ->
            pasteOpen = false
            scope.launch {
                try {
                    val link = com.xlollx.songport.sync.SetlistImport.linkIn(text)
                    val pl = if (link != null) {
                        val s = com.xlollx.songport.sync.SetlistImport.fetch(com.xlollx.songport.platform.AndroidEnv.of(ctx), link)
                        val id = withContext(Dispatchers.IO) { LocalFilesProvider.importTracks(ctx, if (name.isBlank()) s.name else name, s.tracks) }
                        Playlist(id, id, s.tracks.size)
                    } else if (withContext(Dispatchers.IO) { pastedOver(ctx, name, text) }) return@launch
                    else withContext(Dispatchers.IO) { LocalFilesProvider.importFileAsPlaylist(ctx, "$name.txt", text) }
                    onMain {
                        version++
                        // A pasted list, like an imported file, can go straight to a service.
                        offerSend(pl.id, pl.name, pl.trackCount.coerceAtLeast(0))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: com.xlollx.songport.sync.SetlistImport.NoKey) {
                    // No key: setlist.fm's own site opens on the link where the build has it (GitHub, F-Droid; the store builds with a connector plugin).
                    val site = com.xlollx.songport.providers.BuiltIn.setlistSite(ctx, null, com.xlollx.songport.sync.SetlistImport.linkIn(text))
                    onMain { if (site != null) ctx.startActivity(site.second) else snackbar.showSnackbar(e.userMessage(ctx)) }
                } catch (e: Exception) {
                    onMain { snackbar.showSnackbar(e.userMessage(ctx)) }
                }
            }
        },
    )

    PageCard(shape = MaterialTheme.shapes.large, edge = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProviderBadge(LocalFilesProvider, 48.dp)
                Spacer(Modifier.width(12.dp))
                Text(LocalFilesProvider.label(ctx), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                OverflowMenu(listOfNotNull(
                    MenuAction(stringResource(R.string.files_names), { namesOpen = true }),
                    onRemove?.let { MenuAction(stringResource(R.string.account_remove), it, destructive = true) },
                ))
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(LocalFilesProvider.noteRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // On the page of the File playlists it is under "Other apps", with the way back to NewPipe.
            if (NewPipeTool.here && onOpenInTools != null) Text(stringResource(NewPipeTool.backups), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // The how-to only while there is nothing yet: once files exist, the list speaks for itself.
            if (lists.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                PageNote(stringResource(R.string.csv_playlists_hint))
            }
            Spacer(Modifier.height(10.dp))
            if (lists.isEmpty()) Text(stringResource(R.string.csv_empty), style = MaterialTheme.typography.bodyMedium)
            // The playlists live on their own screen: here only how many there are and a way in.
            if (lists.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.files_summary, lists.size, lists.sumOf { it.trackCount.coerceAtLeast(0) }),
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = onManage) { Text(stringResource(R.string.files_manage)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            // Wraps where the two do not fit side by side (a narrow phone, a large font).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                // Without a playlist there is no Manage yet: the way to the folder that can bring the first ones (#267).
                if (lists.isEmpty()) TextButton(onClick = onManage) { Text(stringResource(R.string.fwatch_title)) }
                TextButton(onClick = { onOpenInTools?.invoke(FilesStart.PASTE) ?: run { pasteOpen = true } }) { Text(stringResource(R.string.paste_list)) }
                Button(onClick = { onOpenInTools?.invoke(FilesStart.IMPORT) ?: launchImport() }) {
                    Text(stringResource(R.string.csv_import))
                }
            }
        }
    }
}

/** A list pasted under the name of a playlist that is here: [FileUpdates] asks which of the two it is for (#267). */
private fun pastedOver(ctx: android.content.Context, name: String, text: String): Boolean {
    val id = LocalFilesProvider.namesake(ctx.env, LocalFilesProvider.nameOf("$name.txt")) ?: return false
    val s = ctx.env.store.data.settings
    val tracks = com.xlollx.songport.sync.PlaylistFiles.parseText(text, com.xlollx.songport.sync.NamePatterns.compileAll(s.fileNamePatterns))
    if (tracks.isEmpty()) return false
    FileUpdates.ask(ctx.applicationContext, id, listOf(FileUpdates.Item(id, com.xlollx.songport.sync.FileUpdate.Read(tracks))), exists = true)
    return true
}

/** A connector with no account (the charts): nothing to connect, only what it is. */
@Composable
private fun PlainSourceCard(p: MusicProvider, label: String, onRemove: () -> Unit, onRename: (() -> Unit)? = null, onColor: (() -> Unit)? = null, syncs: Int = 0) {
    val ctx = LocalContext.current
    val station = (p as? com.xlollx.songport.providers.RadioProvider)?.station(ctx.env)
    PageCard(shape = MaterialTheme.shapes.large, edge = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProviderBadge(p, 48.dp, ring = accountRing(p.id))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    // A radio: its station (and where from), and how many syncs listen to it; Shazam: its syncs.
                    val line = listOfNotNull(
                        station?.let { listOf(p.displayName, it.station, it.country).filter { s -> s.isNotBlank() }.joinToString(" · ") },
                        syncs.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.stats_n_syncs, it, it) },
                    ).joinToString(" · ")
                    if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OverflowMenu(listOfNotNull(
                    onRename?.let { MenuAction(stringResource(R.string.connector_rename), it) },
                    onColor?.let { MenuAction(stringResource(R.string.job_color), it) },
                    MenuAction(stringResource(R.string.account_remove), onRemove, destructive = true),
                ))
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(p.noteRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (p === com.xlollx.songport.providers.ChartsProvider) SpotifyChartsOptions()
            if (p is com.xlollx.songport.providers.CloneHeroProvider) CloneHeroCardFolder()
        }
    }
}

/**
 * Spotify's own charts in the Charts source (charts.spotify.com, read with the Spotify (web) sign-in): only
 * where this build has the session for it (never Google Play). Turning it on shows what it means, including
 * the site's terms, which are accepted for the person only if they agree here; "Not now" leaves it off.
 */
@Composable
private fun SpotifyChartsOptions() {
    val ctx = LocalContext.current
    val env = ctx.env
    val reader = com.xlollx.songport.providers.SpotifyCharts.reader ?: return
    val sc = com.xlollx.songport.providers.SpotifyCharts
    var connected by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(sc.enabled(env)) }
    var asking by remember { mutableStateOf(false) }
    var countries by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var country by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(on) {
        withContext(Dispatchers.IO) {
            connected = reader.available(env)
            if (connected && on) {
                countries = sc.countries(env)
                country = sc.chosenCountry(env, com.xlollx.songport.providers.ChartsProvider.country())
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.charts_spotify_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(if (connected) R.string.charts_spotify_hint else R.string.charts_spotify_no_account),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.Switch(
            checked = on, enabled = connected || on,
            onCheckedChange = { want -> if (want) asking = true else { sc.setEnabled(env, false); on = false } },
        )
    }
    if (on && countries.isNotEmpty()) {
        Box {
            TextButton(onClick = { menu = true }) {
                Text(stringResource(R.string.charts_spotify_country) + ": " + (if (country == sc.GLOBAL) stringResource(R.string.charts_spotify_global) else countries.firstOrNull { it.first == country }?.second ?: country))
            }
            androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                (listOf(sc.GLOBAL to stringResource(R.string.charts_spotify_global)) + countries.filter { it.first != sc.GLOBAL }).forEach { (code, name) ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(name) }, onClick = { sc.setCountry(env, code); country = code; menu = false })
                }
            }
        }
    }
    if (asking) SheetDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.charts_spotify_terms_title)) },
        text = { Text(stringResource(R.string.charts_spotify_terms_body)) },
        confirmButton = { MainButton(onClick = { sc.acceptTerms(env); on = true; asking = false }) { Text(stringResource(R.string.charts_spotify_terms_accept)) } },
        dismissButton = { QuietButton(onClick = { asking = false }) { Text(stringResource(R.string.charts_spotify_terms_decline)) } },
    )
}

/** Writing to [p] that was never tried on a real account: what it means, and the switch that lets it ([com.xlollx.songport.providers.NewWrites]). */
@Composable
private fun NewWritesSection(p: MusicProvider) {
    val env = LocalContext.current.env
    var on by remember(p.id) { mutableStateOf(com.xlollx.songport.providers.NewWrites.allowed(env, p)) }
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = androidx.compose.ui.semantics.Role.Switch) { on = it; com.xlollx.songport.providers.NewWrites.allow(env, p, it) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.new_writes_title, p.displayName), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.new_writes_note, p.displayName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        androidx.compose.material3.Switch(checked = on, onCheckedChange = null)
    }
}

internal fun displayName(ctx: android.content.Context, uri: Uri): String {
    ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0) ?: "playlist"
    }
    return uri.lastPathSegment ?: "playlist"
}

/** Un blocco di testo "Artista - Titolo" per riga diventa una playlist da file. */
@Composable
internal fun PasteListDialog(onDismiss: () -> Unit, onImport: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    val close = rememberDiscardGuard(name.isNotBlank() || text.isNotBlank(), onClose = onDismiss)
    SheetDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.paste_list)) },
        intro = stringResource(R.string.paste_list_hint),
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(stringResource(R.string.paste_list_name)) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 5, maxLines = 10, label = { Text(stringResource(R.string.paste_list_text)) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { MainButton(enabled = text.isNotBlank(), onClick = { onImport(name.ifBlank { "playlist" }, text) }) { Text(stringResource(R.string.import_action)) } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Whether the newest run of a sync through [p] (as source or target), in the last three days,
 * failed with [p] named in its error: the connector, not the other side, was the problem.
 */
internal fun lastRunTrouble(data: com.xlollx.songport.data.StoreData, p: MusicProvider): Boolean {
    val jobs = data.syncs.filter { it.source.provider == p.id || it.target.provider == p.id }.map { it.id }.toSet()
    if (jobs.isEmpty()) return false
    val last = data.reports.filter { it.jobId in jobs && !it.stopped }.maxByOrNull { it.startedEpoch } ?: return false
    if (System.currentTimeMillis() - last.startedEpoch > 3 * 24 * 3600_000L) return false
    val err = last.error ?: return false
    return err.contains(p.displayName, ignoreCase = true)
}

/** The folder the game connectors (osu!, Beat Saber) write their playlists to, picked once with the system's picker and kept across restarts. */
@Composable
private fun GamesFolderSection() {
    val ctx = LocalContext.current
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    val folder = store.state.collectAsState().value.settings.gamesFolder
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            com.xlollx.songport.data.PickedFolders.changing(ctx) { store.updateSettings { it.copy(gamesFolder = uri.toString()) } }
        }
    }
    val lost = remember(folder) { com.xlollx.songport.sync.WantedFolderExport.problem(ctx, folder) }
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.games_folder_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.games_folder_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (folder.isBlank()) stringResource(R.string.wanted_folder_none) else com.xlollx.songport.sync.BackupExport.folderLabel(folder),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { pick.launch(null) }) { Text(stringResource(R.string.wanted_folder_pick)) }
    }
    Text(stringResource(R.string.games_folder_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    lost?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (folder.isNotBlank()) TextButton(onClick = { com.xlollx.songport.data.PickedFolders.changing(ctx) { store.updateSettings { it.copy(gamesFolder = "") } } }) { Text(stringResource(R.string.games_folder_stop)) }
}

/** Kodi's playlists/music folder, where the playlists made here are written as .m3u, picked once with the system's picker and kept across restarts. */
@Composable
private fun KodiFolderSection() {
    val ctx = LocalContext.current
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    val folder = store.state.collectAsState().value.settings.kodiFolder
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            com.xlollx.songport.data.PickedFolders.changing(ctx) { store.updateSettings { it.copy(kodiFolder = uri.toString()) } }
        }
    }
    val lost = remember(folder) { com.xlollx.songport.sync.WantedFolderExport.problem(ctx, folder) }
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.kodi_folder_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.kodi_folder_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (folder.isBlank()) stringResource(R.string.wanted_folder_none) else com.xlollx.songport.sync.BackupExport.folderLabel(folder),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { pick.launch(null) }) { Text(stringResource(R.string.wanted_folder_pick)) }
    }
    Text(stringResource(R.string.kodi_folder_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    lost?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (folder.isNotBlank()) TextButton(onClick = { com.xlollx.songport.data.PickedFolders.changing(ctx) { store.updateSettings { it.copy(kodiFolder = "") } } }) { Text(stringResource(R.string.kodi_folder_stop)) }
}

/** On the Clone Hero card: the chosen folder's name with Change folder, or Choose folder while none is set. */
@Composable
private fun CloneHeroCardFolder() {
    val ctx = LocalContext.current
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    val folder = store.state.collectAsState().value.settings.cloneHeroFolder
    val pick = rememberCloneHeroFolderPicker()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(
            if (folder.isBlank()) stringResource(R.string.wanted_folder_none) else com.xlollx.songport.sync.BackupExport.folderLabel(folder),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = pick) { Text(stringResource(if (folder.isBlank()) R.string.clonehero_folder_choose else R.string.clonehero_folder_change)) }
    }
    Text(stringResource(R.string.clonehero_folder_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The system's folder picker for the Clone Hero / YARG songs folder (read permission kept); returns what opens it. [onPicked] runs after the choice is saved. */
@Composable
internal fun rememberCloneHeroFolderPicker(onPicked: () -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            com.xlollx.songport.data.PickedFolders.changing(ctx) { store.updateSettings { it.copy(cloneHeroFolder = uri.toString()) } }
            onPicked()
        }
    }
    return { pick.launch(null) }
}

/** The Clone Hero / YARG songs folder, picked once with the system's picker; only read. */
@Composable
private fun CloneHeroFolderSection() {
    val ctx = LocalContext.current
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    val folder = store.state.collectAsState().value.settings.cloneHeroFolder
    val pick = rememberCloneHeroFolderPicker()
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.clonehero_folder_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.clonehero_folder_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (folder.isBlank()) stringResource(R.string.wanted_folder_none) else com.xlollx.songport.sync.BackupExport.folderLabel(folder),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = pick) { Text(stringResource(R.string.wanted_folder_pick)) }
    }
    Text(stringResource(R.string.clonehero_folder_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (folder.isNotBlank()) TextButton(onClick = { com.xlollx.songport.data.PickedFolders.changing(ctx) { store.updateSettings { it.copy(cloneHeroFolder = "") } } }) { Text(stringResource(R.string.games_folder_stop)) }
}

/** The stations of the radio connectors as live_streams.sii for Euro Truck Simulator 2 and American Truck Simulator, into the games folder. */
@Composable
internal fun TruckRadioSection() {
    val ctx = LocalContext.current
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    var said by remember { mutableStateOf("") }
    GamesFolderSection()
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.truck_radio_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.truck_radio_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = {
        val sink = ctx.env.gamesSink()
        said = if (sink == null) ctx.getString(R.string.games_folder_missing)
        else com.xlollx.songport.sync.TruckRadio.write(sink, store.data.settings.radioStations.values)
            ?.let { ctx.getString(R.string.truck_radio_done, it) } ?: ctx.getString(R.string.truck_radio_none)
    }) { Text(stringResource(R.string.truck_radio_button)) }
    if (said.isNotEmpty()) Text(said, style = MaterialTheme.typography.bodySmall)
}
