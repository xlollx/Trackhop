package com.xlollx.songport.ui

import androidx.lifecycle.withResumed
import com.xlollx.songport.providers.*
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontWeight
import com.xlollx.songport.sync.BackupExport
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.Tools
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.platform.env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Which tool is open in its own page; null = the list. The names are ids: keep them stable (a
 * notification asks for a tool by name, see MainActivity.TOOL_UNPLAYABLE). [descRes] is the one
 * line under the tool's name in the list; each tool's page explains itself at more length.
 */
private enum class Tool(val icon: androidx.compose.ui.graphics.vector.ImageVector, val titleRes: Int, val descRes: Int, val needsService: Boolean) {
    FILES(Icons.Filled.Folder, R.string.files_title, R.string.tools_row_files, false),
    AI(Icons.Filled.AutoAwesome, R.string.ai_title, R.string.lb_row_desc, false),
    MANAGE(Icons.Filled.Edit, R.string.tools_manage_title, R.string.tools_row_manage, true),
    SCAN(Icons.Filled.ContentCopy, R.string.tools_scan_title, R.string.tools_row_scan, true),
    EXPORT(Icons.Filled.Download, R.string.tools_export_title, R.string.tools_row_export, true),
    MAKE(Icons.Filled.PlaylistAdd, R.string.tools_make_title, R.string.tools_row_make, true),
    TRANSFER(Icons.Filled.SwapHoriz, R.string.tools_transfer_title, R.string.tools_row_transfer, true),
    BACKUP(Icons.Filled.Backup, R.string.backup_title, R.string.backup_row_desc, false),
    DEDUPE(Icons.Filled.CleaningServices, R.string.tools_dedupe_title, R.string.tools_row_dedupe, true),
    // 1.18 (Features.v2), as MATCHES and LISTENED below: offered only with the release switch on.
    TWINS(Icons.Filled.FilterNone, R.string.twins_title, R.string.tools_row_twins, true),
    TIMEMACHINE(Icons.Filled.History, R.string.time_machine_title, R.string.time_machine_line, false),
    NEWS(Icons.Filled.NotificationsNone, R.string.notices_title, R.string.notices_row, false),
    RULES(Icons.Filled.FilterList, R.string.rules_label, R.string.rules_line, false),
    CHAT(Icons.AutoMirrored.Filled.Chat, R.string.chat_label, R.string.chat_line, false),
    FINDER(Icons.Filled.Search, R.string.finder_label, R.string.finder_line, false),
    /** What the connected accounts say is playing ([com.xlollx.songport.sync.PlayingNow]); the quick settings tile opens it too. */
    PLAYING(Icons.AutoMirrored.Filled.QueueMusic, R.string.play_title, R.string.play_row, false),
    STATS(Icons.Filled.Insights, R.string.stats_title, R.string.stats_row_desc, false),
    UNPLAYABLE(Icons.Filled.MusicOff, R.string.tools_unplayable_title, R.string.tools_row_unplayable, true),
    AISONGS(Icons.Filled.SmartToy, R.string.ai_songs_title, R.string.ai_songs_row, true),
    COVERAGE(Icons.Filled.TravelExplore, R.string.cover_title, R.string.cover_row, true),
    /** Only on a personal server: its songs change when their files move ([com.xlollx.songport.sync.MovedFiles]). */
    MOVED(Icons.Filled.DriveFileMove, R.string.moved_title, R.string.moved_row, true),
    MBTAGS(Icons.Filled.Sell, R.string.tools_mbtags_title, R.string.tools_row_mbtags, true),
    LYRICS(Icons.Filled.Lyrics, R.string.tools_lyrics_title, R.string.tools_row_lyrics, true),
    WANTED(Icons.Filled.Checklist, R.string.tools_wanted_title, R.string.tools_row_wanted, false),
    /** 2.2.1 (#73): not a page, the sheet "Export the songs not found" (NotFoundExport). */
    NOTFOUND(Icons.Filled.Download, R.string.not_found_title, R.string.tools_row_not_found, false),
    SERVER(Icons.Filled.Cloud, R.string.server_title, R.string.server_row_desc, false),
    SHARED(Icons.Filled.Groups, R.string.shared_title, R.string.shared_row_desc, false),
    RECENT(Icons.Filled.History, R.string.recent_transfers_title, R.string.recent_transfers_row, false),
    MATCHES(Icons.Filled.Link, R.string.saved_matches_title, R.string.tools_row_saved_matches, false),
    LISTENED(Icons.Filled.Headphones, R.string.listened_title, R.string.tools_row_listened, false),
    /** The songs a discussion or any text names ([com.xlollx.songport.sync.SongsInText]), as a File playlist. */
    TEXT(Icons.AutoMirrored.Filled.ManageSearch, R.string.songs_text_title, R.string.songs_text_row, false),
    /** Opened from [FILES], not a row of the list. Not in the store builds ([NewPipeTool.here]). */
    NEWPIPE(Icons.Filled.Archive, NewPipeTool.title, NewPipeTool.row, false);

    /** Works on the service chosen at the top of the list, in its part of it, in the order of these names (Transfer picks its own two). */
    val usesSelectedService: Boolean get() = needsService && this != TRANSFER

    /** False when the chosen service cannot do what the tool needs. */
    fun availableOn(p: MusicProvider): Boolean = when (this) {
        MAKE -> p.canCreatePlaylists
        DEDUPE -> p.canRemoveTracks
        UNPLAYABLE -> p.detectsUnplayable
        MOVED -> com.xlollx.songport.sync.MovedFiles.offered(p)
        MBTAGS -> p.matchesByMbid
        LYRICS -> p.lyricsSupport != LyricsSupport.NONE
        else -> true
    }
}

/**
 * Strumenti, in two parts. First the service, picked once, and under its name the tools that work on it; with no
 * service connected, one card says so, names them and points to Accounts. Then those that work on every service,
 * grouped by what you want to do: see your music, move and copy it, create, keep it safe.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(snackbar: SnackbarHostState, onLeft: () -> Unit = {}, onManageFiles: () -> Unit = {}, onSendTo: (id: String, name: String) -> Unit = { _, _ -> }, onTransfer: () -> Unit = {}, onSyncStarted: () -> Unit = {}, onGoToSyncs: () -> Unit = {}, onManage: (MusicProvider) -> Unit = {}, onScan: (MusicProvider) -> Unit = {}, onUnplayable: (MusicProvider) -> Unit = {}, openRecipe: String? = null, onRecipeOpened: () -> Unit = {}, openFinder: Track? = null, onFinderOpened: () -> Unit = {}, onReplaceGone: (MusicProvider, playlistId: String) -> Unit = { _, _ -> }, onSubpage: (Boolean) -> Unit = {}, onGoToAccounts: () -> Unit = {}, onStats: () -> Unit = {}, onBackup: () -> Unit = {}, openDedupe: String? = null, onDedupeOpened: () -> Unit = {}, openAiSetup: Boolean = false, onAiSetupOpened: () -> Unit = {}, onReview: (reportId: String) -> Unit = {}, openMatches: Boolean = false, onMatchesOpened: () -> Unit = {}, openFiles: FilesStart? = null, onFilesOpened: () -> Unit = {}, openWanted: String? = null, onWantedOpened: () -> Unit = {}, openNews: Boolean = false, onNewsOpened: () -> Unit = {}, onNewSync: (com.xlollx.songport.model.SyncJob.() -> com.xlollx.songport.model.SyncJob) -> Unit = {}) {
    val ctx = LocalContext.current
    val storeData = remember { com.xlollx.songport.data.Store.get(ctx) }.state.collectAsState().value
    // Not at every recomposition: asking each connector reads the Keystore (or calls the plugin, on the stores' builds).
    val connected = remember(storeData.settings.connectors) { Connections.connected(ctx.env, Providers.connectors().filter { it.requiresAuth }) }
    var selectedId by rememberSaveable { mutableStateOf(connected.firstOrNull()?.id) }
    val provider = connected.firstOrNull { it.id == selectedId } ?: connected.firstOrNull()
    // Saved: a rotation or a fold keeps the open tool on screen.
    var open by rememberSaveable { mutableStateOf<Tool?>(null) }
    // "Clean up duplicates" from an idea on the Syncs tab: the tool, on that service.
    LaunchedEffect(openDedupe) {
        val id = openDedupe ?: return@LaunchedEffect
        if (connected.any { it.id == id }) { selectedId = id; open = Tool.DEDUPE }
        onDedupeOpened()
    }
    // The Roast without an AI: the generator, on its AI setup.
    LaunchedEffect(openAiSetup) {
        if (!openAiSetup) return@LaunchedEffect
        AiDraft.setupAsked = true; open = Tool.AI
        onAiSetupOpened()
    }
    // Import file / Paste a list from the Accounts File card: File playlists, which begins it (#85).
    LaunchedEffect(openFiles) { if (openFiles != null) open = Tool.FILES }
    // Missing on my server, from a sync's not found or a notice: on that sync ("" = all of them).
    var wantedSync by rememberSaveable { mutableStateOf<String?>(null) }
    // Its page "Where the list goes", open.
    var wantedWhere by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openWanted) {
        val id = openWanted ?: return@LaunchedEffect
        wantedSync = id.ifEmpty { null }; wantedWhere = false; open = Tool.WANTED
        onWantedOpened()
    }
    // News about your playlists, from its notice or the bell.
    LaunchedEffect(openNews) {
        if (!openNews) return@LaunchedEffect
        open = Tool.NEWS
        onNewsOpened()
    }
    // A ready-made playlist by rules, from an idea; "" = the page with all of them.
    LaunchedEffect(openRecipe) {
        if (openRecipe == null) return@LaunchedEffect
        open = Tool.RULES
        if (openRecipe.isEmpty()) onRecipeOpened()
    }
    // Where is this song?, from a song shared to the app.
    LaunchedEffect(openFinder) { if (openFinder != null) open = Tool.FINDER }
    // "All tracks to fix" from a sync's review: Saved matches, on its To fix tab.
    LaunchedEffect(openMatches) {
        if (!openMatches) return@LaunchedEffect
        open = Tool.MATCHES
        onMatchesOpened()
    }
    // A text shared from another app that names songs: the page that lists them.
    val textAsked by SongsInTextKept.request.collectAsState()
    LaunchedEffect(textAsked) {
        if (!textAsked) return@LaunchedEffect
        SongsInTextKept.request.value = false
        open = Tool.TEXT
    }
    // "Add this song", from its quick settings tile. Taken by the screen that is on top: one being closed for the new one left it with nothing.
    val playingAsked by PlayingKept.request.collectAsState()
    val screen = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(playingAsked) {
        if (playingAsked) screen.withResumed {
            PlayingKept.request.value = false
            open = Tool.PLAYING
        }
    }
    val hasOneOffs = storeData.jobs.any { it.oneOff }
    val hasServerSync = storeData.syncs.any { com.xlollx.songport.sync.Wanted.isServer(it.target.provider) }
    val serverOn = remember { com.xlollx.songport.sync.ServerLink.isOn(ctx) }
    // The release switch: Shared playlists and My server are 1.18's (Features). Groups and syncs on the
    // server that a test build made stay reachable.
    val v2 = com.xlollx.songport.Features.v2(storeData.settings)
    val hasGroups = storeData.groups.any { !com.xlollx.songport.shared.Nway.isGroup(it) } || storeData.collections.isNotEmpty()
    val hasHandedOver = storeData.handedOver.isNotEmpty()
    // The list's position, kept while a tool's page is open: back lands on the tool just used.
    val listScroll = rememberScrollState()

    val current = open
    fun close() { if (open == Tool.NEWPIPE) open = Tool.FILES else { open = null; onLeft() } }
    // "Export the songs not found" (#73), from its row in the list: composed even when closed, for the file pickers' answers.
    var exporting by rememberSaveable { mutableStateOf(false) }
    val notFound = remember(storeData.jobs, storeData.reports) { notFoundCount(storeData) }
    NotFoundExport(exporting && current == null, { exporting = false }, snackbar) { open = Tool.FILES }
    // A tool's page has its own top bar with the way back: the tab's "Tools" header steps aside,
    // so there is one header, not two stacked.
    DisposableEffect(current != null) {
        onSubpage(current != null)
        onDispose { onSubpage(false) }
    }
    if (current != null) {
        // The tool's own page: its card, full width, with a snackbar of its own (the tab's is behind us).
        val local = remember { SnackbarHostState() }
        // Rows ticked on the tool's page: its selection bar stands in for the tool's own.
        val selection = remember(current) { mutableStateOf<ToolSelection?>(null) }
        // A playlist or a form open inside the tool's page: Back leaves that first.
        val inner = remember(current) { mutableStateOf<ToolInner?>(null) }
        var barHeight by remember(current) { mutableStateOf(0.dp) }
        fun leave() { inner.value?.back?.invoke() ?: close() }
        BackHandler { leave() }
        // Nested in the tab, which keeps the status-bar inset (no second gap); the end of the page
        // clears the glass bottom bar.
        ThemedScaffold(
            // Above the glass bottom bar, which the page runs under: a snackbar there would be hidden by it. And above a page's own bar.
            snackbarHost = { SnackbarHost(local, Modifier.padding(bottom = LocalBottomBarInset.current + barHeight)) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                val picked = selection.value
                if (picked != null) SelectionTopBar(picked, windowInsets = WindowInsets(0, 0, 0, 0))
                else ThemedTopAppBar(
                    // One line in a bar of one height: large text makes it smaller, never cut in two.
                    title = { FittedLine(inner.value?.title ?: stringResource(current.titleRes), LocalTextStyle.current, minSize = 11.sp) },
                    navigationIcon = { IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
                    // Saved matches: what changing, accepting a proposal and ignoring do, as in a sync's review.
                    actions = { if (current == Tool.MATCHES) HelpButton(Helps.change, Helps.proposal, Helps.ignore, label = stringResource(R.string.help_review_title))
                        if (current == Tool.WANTED) HelpButton(Helps.wanted)
                        if (current == Tool.DEDUPE) HelpButton(Helps.dedupe)
                        if (current == Tool.EXPORT) HelpButton(Helps.export)
                        if (current == Tool.MAKE) HelpButton(Helps.make) },
                    windowInsets = WindowInsets(0, 0, 0, 0),
                )
            },
            // What the ticked rows can be given, above the glass bottom bar the page runs under.
            bottomBar = { selection.value?.bottom?.let { bar -> Box(Modifier.padding(bottom = LocalBottomBarInset.current)) { bar() } } },
        ) { padding ->
            androidx.compose.runtime.CompositionLocalProvider(LocalToolSelection provides selection, LocalToolInner provides inner) {
                // A list of thousands: lazy, so it scrolls by itself.
                if (current == Tool.WANTED) Box(Modifier.padding(padding)) {
                    WantedPage(local, wantedSync, { wantedSync = null }, onGoToSyncs = onGoToSyncs, where = wantedWhere, onWhere = { wantedWhere = it }, barHeight = { barHeight = it })
                } else Column(
                    // Each page from its top: one tool can open another (File playlists, Playlists for NewPipe).
                    Modifier.padding(padding).then(if (current == Tool.NEWS) Modifier.overOnTap(local) else Modifier).verticalScroll(androidx.compose.runtime.key(current) { rememberScrollState() })
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + LocalBottomBarInset.current),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // After tidying your files: only the servers with the person's own files, and one of them also when another service is chosen for the tools.
                    val forTool = if (current == Tool.MOVED) connected.filter { current.availableOn(it) } else connected
                    val on = provider?.takeIf { it in forTool } ?: forTool.firstOrNull()
                    if (current.needsService && on != null && forTool.size > 1) {
                        ServicePicker(forTool, on.id, { selectedId = it })
                    }
                    when (current) {
                        Tool.FILES -> {
                            FilesCard(local, onManage = onManageFiles, onSendTo = onSendTo, start = openFiles, onStarted = onFilesOpened)
                            NewPipeTool.OtherApps { open = Tool.NEWPIPE }
                        }
                        Tool.AI -> AiPlaylistCard(local, onSyncStarted)
                        Tool.EXPORT -> provider?.let { ExportCard(it, local) }
                        Tool.MAKE -> provider?.let { MakePlaylistCard(it, local, onSyncStarted, onGoToAccounts) }
                        Tool.BACKUP -> Unit
                        Tool.DEDUPE -> provider?.let { DedupeCard(it, local) }
                        Tool.MBTAGS -> provider?.let { MbTagsCard(it, local) }
                        Tool.LYRICS -> provider?.let { LyricsCard(it, local) }
                        Tool.SERVER -> ServerSyncsPage(local)
                        Tool.RECENT -> RecentTransfersPage(onReview)
                        Tool.MATCHES -> SavedMatchesPage(local) { open = Tool.FILES }
                        Tool.TIMEMACHINE -> TimeMachinePage(local)
                        Tool.NEWS -> PlaylistNoticesPage(local) { e -> Providers.byId(e.provider)?.let { onReplaceGone(it, e.playlistId) } }
                        Tool.RULES -> RulesPage(local, onNewSync, openRecipe?.ifEmpty { null }, onRecipeOpened)
                        Tool.FINDER -> SongFinderPage(local, openFinder, onFinderOpened)
                        Tool.PLAYING -> PlayingPage(local, onGoToAccounts)
                        Tool.CHAT -> MusicChatPage(local, onNewSync, onSyncStarted)
                        Tool.TWINS -> provider?.let { PlaylistTwinsPage(it, local) }
                        Tool.AISONGS -> provider?.let { AiSongsPage(it, local) }
                        Tool.COVERAGE -> provider?.let { CoveragePage(it, local) }
                        Tool.MOVED -> on?.let { MovedFilesPage(it, local) }
                        Tool.LISTENED -> MarkListenedPage(connected, local, onGoToAccounts)
                        Tool.TEXT -> SongsInTextPage(local, onSendTo)
                        Tool.NEWPIPE -> NewPipeTool.Page(connected, local)
                        else -> {}
                    }
                }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(listScroll)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + LocalBottomBarInset.current),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // A playlist a tool made and could not fill to the end (the app closed, the page left): Continue.
        HalfMadeCards(snackbar)
        // The service the playlist tools work on, chosen once, in plain sight, and those tools under its name.
        val onService = Tool.entries.filter { t ->
            t.usesSelectedService && when (t) {
                Tool.TWINS -> v2
                // Only for who has a personal server: nobody else has files to tag, or songs without lyrics to fill.
                Tool.MOVED -> connected.any { com.xlollx.songport.sync.MovedFiles.offered(it) }
                Tool.MBTAGS -> connected.any { it.matchesByMbid }
                Tool.LYRICS -> v2 && connected.any { it.lyricsSupport != LyricsSupport.NONE }
                else -> true
            }
        }
        if (provider == null) {
            PrefSection(stringResource(R.string.tools_service_title)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.empty_tools_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.empty_tools_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // What a service brings, by name: said here once, not as a greyed row each.
                    Text(onService.map { stringResource(it.titleRes) }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onGoToAccounts, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.AccountCircle, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.tools_go_accounts))
                    }
                }
            }
        } else {
            PrefSection(stringResource(R.string.tools_service_title), description = stringResource(R.string.tools_service_hint)) {
                ServicePicker(connected, provider.id, { selectedId = it }, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PartTitle(provider.label(ctx), provider)
                PrefSection(null) {
                    onService.forEach { t ->
                        ToolRow(t, provider) {
                            when (t) {
                                Tool.MANAGE -> onManage(provider)
                                Tool.SCAN -> onScan(provider)
                                Tool.UNPLAYABLE -> onUnplayable(provider)
                                else -> open = t
                            }
                        }
                    }
                }
            }
        }

        // The rest works on every service, whichever is chosen above.
        PartTitle(stringResource(R.string.saved_matches_all_services))
        PrefSection(stringResource(R.string.tools_section_music), accent = JobColor.BLUE, description = stringResource(R.string.tools_section_music_desc)) {
            ToolRow(Tool.FINDER, provider) { open = Tool.FINDER }
            ToolRow(Tool.PLAYING, provider) { open = Tool.PLAYING }
            ToolRow(Tool.STATS, provider) { onStats() }
            // Only for who syncs to a server of their own (Navidrome, Jellyfin, Plex…): the songs it still lacks.
            if (hasServerSync) ToolRow(Tool.WANTED, provider) { wantedSync = null; wantedWhere = false; open = Tool.WANTED }
            // Every service's songs not found, as a file or a File playlist.
            if (notFound > 0) ToolRow(Tool.NOTFOUND, provider) { exporting = true }
            // Only with "Coordinate with my server" set: the server's syncs, run and reviewed from here.
            if (serverOn && (v2 || hasHandedOver)) ToolRow(Tool.SERVER, provider) { open = Tool.SERVER }
            // 1.18 (Features): listens Last.fm or ListenBrainz never saw, marked by hand.
            if (v2) ToolRow(Tool.LISTENED, provider) { open = Tool.LISTENED }
        }

        // Every build: web plugins are data only (Trackhop reads their answers, never runs their code). The store builds
        // read a list of their own: see AppPlugins. Not there at all until plugins are switched on.
        if (com.xlollx.songport.plugins.PluginsSwitch.shown) {
            var pluginsOpen by rememberSaveable { mutableStateOf(false) }
            PrefSection(stringResource(R.string.plugins24_title), accent = JobColor.PINK, description = stringResource(R.string.plugins24_section_desc)) {
                PrefRow(Icons.Filled.Extension, stringResource(R.string.plugins24_open), stringResource(R.string.plugins24_open_desc)) { pluginsOpen = true }
            }
            if (pluginsOpen) PluginsDialog { pluginsOpen = false }
        }

        PrefSection(stringResource(R.string.tools_section_move), accent = JobColor.TEAL, description = stringResource(R.string.tools_section_move_desc)) {
            ToolRow(Tool.TRANSFER, provider) { onTransfer() }
            ToolRow(Tool.RULES, provider) { open = Tool.RULES }
            ToolRow(Tool.CHAT, provider) { open = Tool.CHAT }
            ToolRow(Tool.FILES, provider) { open = Tool.FILES }
            ToolRow(Tool.TEXT, provider) { open = Tool.TEXT }
            // The one-off transfers (a setlist to a playlist): not syncs, kept a week for their review.
            if (hasOneOffs) ToolRow(Tool.RECENT, provider) { open = Tool.RECENT }
            // 1.18 (Features): what Trackhop remembers across all syncs, fixed once for all of them.
            if (v2) ToolRow(Tool.MATCHES, provider) { open = Tool.MATCHES }
        }

        PrefSection(stringResource(R.string.tools_section_share), accent = JobColor.PINK, description = stringResource(R.string.tools_section_share_desc)) {
            ToolRow(Tool.AI, provider) { open = Tool.AI }
            if (v2 || hasGroups) ToolRow(Tool.SHARED, provider, beta = true) { SharedUi.request.value = SharedUi.Request.List }
        }

        PrefSection(stringResource(R.string.tools_section_safety), accent = JobColor.GREEN, description = stringResource(R.string.tools_section_safety_desc)) {
            ToolRow(Tool.BACKUP, provider) { onBackup() }
            ToolRow(Tool.TIMEMACHINE, provider) { open = Tool.TIMEMACHINE }
            ToolRow(Tool.NEWS, provider) { open = Tool.NEWS }
        }
    }
}

/** The name of one of the list's two parts: the chosen service, with its logo, or all of them. */
@Composable
private fun PartTitle(text: String, service: MusicProvider? = null) {
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (service != null) {
            Box(Modifier.clearAndSetSemantics {}) { ProviderBadge(service, 28.dp, accountRing(service.id)) }
            Spacer(Modifier.width(10.dp))
        }
        WholeWords(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    }
}

/**
 * One tool in the list: icon, name, one line of what it does. With no service for a tool that needs
 * one, or one that cannot do it, the row is dimmed and says why instead.
 */
@Composable
private fun ToolRow(tool: Tool, provider: MusicProvider?, beta: Boolean = false, onClick: () -> Unit) {
    val reason: String? = when {
        !tool.needsService -> null
        provider == null -> stringResource(R.string.tools_none)
        !tool.availableOn(provider) -> stringResource(R.string.tools_unavailable_on, provider.displayName)
        else -> null
    }
    PrefRow(
        tool.icon,
        stringResource(tool.titleRes),
        reason ?: stringResource(tool.descRes),
        enabled = reason == null,
        badge = if (beta) { { StatusPill(stringResource(R.string.beta), Tone.Neutral) } } else null,
        onClick = onClick,
    )
}

/** Una playlist qualsiasi del servizio diventa un file CSV o M3U scelto dal selettore di sistema. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportCard(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lists by remember(provider.id) { mutableStateOf<List<Playlist>?>(null) }
    var selected by remember(provider.id) { mutableStateOf<Playlist?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingFormat by remember { mutableStateOf<LocalFilesProvider.Export?>(null) }
    // OPML: the feeds looked up so far, of how many (Apple's directory is asked a show at a time).
    var lookups by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    LaunchedEffect(provider.id) {
        lists = try {
            val base = provider.playlists(ctx)
            provider.libraryEntries(ctx, asTarget = false) + base
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            snackbar.showSnackbar(e.userMessage(ctx))
            emptyList()
        }
    }

    fun write(uri: Uri?) {
        val pl = selected
        val fmt = pendingFormat
        pendingFormat = null
        if (uri == null || pl == null || fmt == null) return
        busy = true
        scope.launch {
            try {
                val tracks = provider.tracks(ctx, pl.id)
                val (text, noFeed) = LocalFilesProvider.encodeLooked(ctx.env, fmt, pl.name, tracks, link = { provider.trackUrl(ctx.env, it.id) }, from = com.xlollx.songport.data.FileStore.family(provider.id)) { done, total -> lookups = done to total }
                withContext(Dispatchers.IO) {
                    com.xlollx.songport.data.DocumentWrite.text(ctx, uri, text)
                }
                snackbar.showSnackbar(if (noFeed > 0) ctx.getString(R.string.opml_feeds_missing, noFeed) else ctx.getString(R.string.tools_export_done, tracks.size))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(e.userMessage(ctx))
            }
            lookups = null
            busy = false
        }
    }
    val export = rememberPlaylistExporter { uri, _ -> write(uri) }

    val pl = selected
    var formats by remember { mutableStateOf(false) }
    PlaylistChoice(stringResource(R.string.editor_playlist), lists, pl, provider, onPick = { selected = it })
    Box(Modifier.fillMaxWidth()) {
        ToolButton(stringResource(R.string.tools_export_save), enabled = pl != null, busy = busy) { formats = true }
        DropdownMenu(expanded = formats, onDismissRequest = { formats = false }) {
            ExportMenuItems(LocalFilesProvider.Export.forShows(LocalFilesProvider.Export.isShows(pl?.id))) { fmt -> formats = false; pendingFormat = fmt; export(fmt, pl!!.name) }
        }
    }
    lookups?.let { (done, total) -> ToolProgress(stringResource(R.string.opml_finding_feeds, done, total)) }
    ToolAbout(stringResource(R.string.tools_export_desc))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DedupeCard(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lists by remember(provider.id) { mutableStateOf<List<Playlist>?>(null) }
    var selected by remember(provider.id) { mutableStateOf<Playlist?>(null) }
    var groups by remember(provider.id) { mutableStateOf<List<List<Track>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Progress?>(null) }

    LaunchedEffect(provider.id) {
        lists = try { provider.playlists(ctx).filter { it.ownedByMe } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }

    if (!provider.canRemoveTracks) PageNote(stringResource(R.string.error_no_removals, provider.displayName), tone = Tone.Error)
    else {
        val pl = selected
        val g = groups
        val extras = g?.sumOf { it.size - 1 } ?: 0
        PlaylistChoice(stringResource(R.string.editor_playlist), lists, pl, provider, onPick = { selected = it; groups = null })
        ToolButton(stringResource(R.string.tools_dedupe_scan), enabled = pl != null, busy = busy, quiet = extras > 0) {
            busy = true
            scope.launch {
                groups = try { Tools.findDuplicates(ctx, provider, pl!!.id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    snackbar.showSnackbar(e.userMessage(ctx)); null
                }
                busy = false
            }
        }
        if (busy) progress?.let { ToolProgress(stringResource(R.string.tools_progress_dedupe, it.done, it.total)) }
        if (g != null && g.isEmpty()) ToolNothing(Icons.Filled.Check, stringResource(R.string.tools_dedupe_none))
        else if (g != null) {
            ToolCount(extras, stringResource(R.string.tools_dedupe_found, g.size, extras)) {
                Button(enabled = !busy && pl != null, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val n = Tools.removeDuplicates(ctx, provider, pl!!.id) { progress = it }
                            groups = null
                            // The button is ready again at once: the line says it is done, the wheel would say it is not.
                            scope.launch { snackbar.showSnackbar(ctx.getString(R.string.tools_dedupe_done, n)) }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                            snackbar.showSnackbar(e.userMessage(ctx))
                        }
                        busy = false; progress = null
                    }
                }) { Text(stringResource(R.string.tools_dedupe_remove, extras)) }
            }
            ToolRows(g.take(10), if (g.size > 10) stringResource(R.string.preview_more, g.size - 10) else null) { grp, first, last ->
                val t = grp.first()
                ToolSong(t.title, t.artists.joinToString(", "), first, last) { StatusPill("×${grp.size}", Tone.Neutral) }
            }
        }
    }
    ToolAbout(stringResource(R.string.tools_dedupe_desc))
}

/**
 * The songs of a personal server whose files carry no MusicBrainz tag: a sync finds those by title
 * only. A count, the first of them, and where to learn tagging with Picard; the files are never touched.
 */
@Composable
private fun MbTagsCard(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember(provider.id) { mutableStateOf<LibraryTools.MbidTags?>(null) }
    var busy by remember { mutableStateOf(false) }
    var read by remember { mutableStateOf(0) }

    val picard: @Composable () -> Unit = { OutlinedButton(onClick = { openUrl(ctx, LibraryTools.PICARD_GUIDE) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.tools_mbtags_picard)) } }
    if (!provider.matchesByMbid) PageNote(stringResource(R.string.tools_unavailable_on, provider.displayName), tone = Tone.Error)
    else {
        val r = result
        val some = r != null && r.total > 0 && r.untagged.isNotEmpty()
        ToolButton(stringResource(R.string.tools_mbtags_scan), enabled = true, busy = busy, quiet = r != null) {
            busy = true; read = 0
            scope.launch {
                result = try { Tools.untaggedSongs(ctx, provider) { read = it } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    snackbar.showSnackbar(e.userMessage(ctx)); null
                }
                busy = false
            }
        }
        if (busy) ToolProgress(stringResource(R.string.tools_mbtags_progress, read))
        if (r != null && !some) ToolNothing(if (r.total == 0) null else Icons.Filled.Check, if (r.total == 0) stringResource(R.string.tools_mbtags_empty) else stringResource(R.string.tools_mbtags_all, r.total))
        if (r != null && some) {
            ToolCount(r.untagged.size, line(stringResource(R.string.tools_mbtags_result, r.untagged.size, r.total))) { picard() }
            ToolRows(r.untagged.take(30), if (r.untagged.size > 30) stringResource(R.string.preview_more, r.untagged.size - 30) else null) { t, first, last -> ToolSong(t.title, t.artists.joinToString(", "), first, last) }
        } else picard()
    }
    ToolAbout(stringResource(R.string.tools_mbtags_desc))
}

/** A sentence written to stand before a list ("…:"), said on its own. */
private fun line(text: String) = text.trimEnd(':', '\uFF1A', ' ', '\u00A0', '\u202F')

/** Songs looked up on LRCLIB per press: about one request a second, so a minute or two. */
private const val LYRICS_BATCH = 50

/**
 * Tools › Synced lyrics (1.18): the songs of a personal server without lyrics; on a server that takes
 * lyrics through its API (Jellyfin), their lyrics looked up on LRCLIB a batch at a time, shown, and
 * added once the user says so. Where the server reads files next to the music, Desktop or Docker adds
 * them; Mopidy has no lyrics at all. Lyrics already there are never changed.
 */
@Composable
private fun LyricsCard(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember(provider.id) { mutableStateOf<com.xlollx.songport.sync.SyncedLyrics.Report?>(null) }
    var proposals by remember(provider.id) { mutableStateOf<List<com.xlollx.songport.sync.SyncedLyrics.Proposal>?>(null) }
    var lookedUp by remember(provider.id) { mutableStateOf(0) }
    val session = remember(provider.id) { com.xlollx.songport.sync.LrcLib.Run() }
    var busy by remember { mutableStateOf(false) }
    var read by remember { mutableStateOf(0) }
    var looking by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var savedLine by remember(provider.id) { mutableStateOf<String?>(null) }
    val support = provider.lyricsSupport
    val name = provider.displayName

    fun failed(e: Exception) = scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) }

    val r = report
    val found = proposals
    val missing = r?.missing.orEmpty()
    val toSave = found.orEmpty().filter { it.text != null }
    if (support == LyricsSupport.NONE) PageNote(stringResource(R.string.tools_unavailable_on, name), tone = Tone.Error)
    else if (support == LyricsSupport.UNSUPPORTED) PageNote(stringResource(R.string.tools_lyrics_unsupported, name), tone = Tone.Error)
    else {
        ToolButton(stringResource(R.string.tools_mbtags_scan), enabled = true, busy = busy, quiet = r != null) {
            busy = true; read = 0; proposals = null; lookedUp = 0; savedLine = null
            scope.launch {
                report = try { com.xlollx.songport.sync.SyncedLyrics.report(ctx.env, provider) { read = it } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    failed(e); null
                }
                busy = false
            }
        }
        if (busy) ToolProgress(looking?.let { (done, all) -> stringResource(R.string.tools_lyrics_looking, done, all) } ?: stringResource(R.string.tools_mbtags_progress, read))
        // What this server allows, or where the songs' names go: before the look-up, not after a list.
        when (support) {
            LyricsSupport.REPORT_ONLY -> PageNote(stringResource(R.string.tools_lyrics_report_only, name))
            LyricsSupport.SIDECAR -> PageNote(stringResource(R.string.tools_lyrics_files_only, name))
            else -> PageNote(stringResource(R.string.tools_lyrics_privacy))
        }
        savedLine?.let { PageNote(it, tone = Tone.Ok, icon = Icons.Filled.Check) }
        // Looked up a batch at a time: the first beside the number of songs, the next under what this one found.
        val lookUp: @Composable (quiet: Boolean) -> Unit = { quiet ->
            if (support == LyricsSupport.SERVER_API && missing.isNotEmpty() && lookedUp < missing.size) {
                ToolButton(
                    if (lookedUp == 0) stringResource(R.string.tools_lyrics_lookup) else stringResource(R.string.tools_lyrics_lookup_next, minOf(LYRICS_BATCH, missing.size - lookedUp)),
                    enabled = !busy, quiet = quiet,
                ) {
                    val batch = missing.drop(lookedUp).take(LYRICS_BATCH)
                    busy = true; looking = 0 to batch.size; savedLine = null
                    scope.launch {
                        try {
                            proposals = com.xlollx.songport.sync.SyncedLyrics.lookUp(batch, session) { looking = it to batch.size }
                            lookedUp += batch.size
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed(e) }
                        busy = false; looking = null
                    }
                }
            }
        }
        if (r != null && missing.isEmpty()) ToolNothing(if (r.total == 0) null else Icons.Filled.Check, if (r.total == 0) stringResource(R.string.tools_mbtags_empty) else stringResource(R.string.tools_lyrics_all, r.total))
        else if (r != null && found == null) {
            ToolCount(missing.size, line(stringResource(R.string.tools_lyrics_result, missing.size, r.total)))
            lookUp(false)
            ToolRows(missing.take(30), if (missing.size > 30) stringResource(R.string.preview_more, missing.size - 30) else null) { m, first, last -> ToolSong(m.track.title, m.track.artists.joinToString(", "), first, last) }
        }
        if (found != null) {
            val synced = found.count { it.kind == com.xlollx.songport.sync.SyncedLyrics.Kind.SYNCED }
            val plain = found.count { it.kind == com.xlollx.songport.sync.SyncedLyrics.Kind.PLAIN }
            ToolCount(synced + plain, stringResource(R.string.tools_lyrics_found, synced, plain, found.size - synced - plain))
            if (support == LyricsSupport.SERVER_API && toSave.isNotEmpty()) ToolButton(stringResource(R.string.tools_lyrics_save, toSave.size), enabled = !busy) {
                busy = true
                scope.launch {
                    try {
                        val s = com.xlollx.songport.sync.SyncedLyrics.save(ctx.env, provider, toSave)
                        savedLine = ctx.getString(R.string.tools_lyrics_saved, s.saved, s.kept, s.failed)
                        proposals = null
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed(e) }
                    busy = false
                }
            }
            lookUp(true)
            ToolRows(found) { p, first, last ->
                val (kind, tone) = when (p.kind) {
                    com.xlollx.songport.sync.SyncedLyrics.Kind.SYNCED -> R.string.tools_lyrics_kind_synced to Tone.Ok
                    com.xlollx.songport.sync.SyncedLyrics.Kind.PLAIN -> R.string.tools_lyrics_kind_plain to Tone.Accent
                    com.xlollx.songport.sync.SyncedLyrics.Kind.NONE -> R.string.tools_lyrics_kind_none to Tone.Neutral
                    com.xlollx.songport.sync.SyncedLyrics.Kind.ERROR -> R.string.tools_lyrics_kind_error to Tone.Warning
                }
                // Under the artist, not beside the title: some of these are long, and a large text would leave the title no room.
                ToolSong(p.song.track.title, p.song.track.artists.joinToString(", "), first, last, under = { StatusPill(stringResource(kind), tone) })
            }
        }
    }
    ToolAbout(stringResource(R.string.tools_lyrics_desc))
}

/**
 * Tools › Recent transfers: the one-off transfers ([com.xlollx.songport.sync.OneOffs]), the newest
 * first: where they went, when, what they did, the review of the songs not found, and Delete (the
 * playlist made or added to stays as it is). Each goes by itself once reviewed or after a week.
 */
@Composable
private fun RecentTransfersPage(onReview: (String) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    LaunchedEffect(Unit) { store.dropOldOneOffs() }
    val data by store.state.collectAsState()
    val list = com.xlollx.songport.sync.OneOffs.recent(data)
    if (list.isEmpty()) ToolNothing(Icons.Filled.History, stringResource(R.string.recent_transfers_none))
    list.forEach { job -> TransferCard(job, job.lastReportId?.let { r -> data.reports.firstOrNull { it.id == r } }, onReview) { store.deleteJob(job.id) } }
    ToolAbout(stringResource(R.string.recent_transfers_intro))
}

/** One transfer: where it went and when, how it ended, its review where a song needs one, and the way out of the list. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TransferCard(job: com.xlollx.songport.model.SyncJob, report: com.xlollx.songport.model.SyncReport?, onReview: (String) -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val to = Providers.byId(job.target.provider)
    val where = to?.label(ctx) ?: job.target.provider
    val at = android.text.format.DateUtils.getRelativeTimeSpanString(job.createdEpoch, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
    PageCard(shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProviderBadge(to, 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(job.name, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text("$where · $at", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (report == null) Text(stringResource(R.string.setlists_adding, where), style = MaterialTheme.typography.bodyMedium)
            else {
                report.error?.let { PageNote(it, tone = Tone.Error) }
                Text(setlistsSummaryText(com.xlollx.songport.sync.Setlists.summary(report), where), style = MaterialTheme.typography.bodyMedium)
            }
            val toFix = report?.let { com.xlollx.songport.sync.OneOffs.toReview(it) } ?: 0
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), itemVerticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.delete)) }
                if (toFix > 0) FilledTonalButton(onClick = { onReview(report!!.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.review_now, toFix)) }
            }
        }
    }
}
