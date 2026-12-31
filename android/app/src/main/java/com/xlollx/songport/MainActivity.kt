package com.xlollx.songport

import com.xlollx.songport.ui.QuietButton
import com.xlollx.songport.ui.MainButton
import com.xlollx.songport.ui.SheetDialog
import com.xlollx.songport.ui.userMessage
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.FloatingActionButton
import com.xlollx.songport.providers.*
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.VerticalDivider
import com.xlollx.songport.automation.Automation
import com.xlollx.songport.ui.FitDialog
import com.xlollx.songport.ui.LocalWindowLayout
import com.xlollx.songport.ui.ProviderSaver
import com.xlollx.songport.ui.ReadableWidth
import com.xlollx.songport.ui.WindowLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.xlollx.songport.ui.LocalBottomBarInset
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.xlollx.songport.auth.AuthEvents
import com.xlollx.songport.auth.LockActivity
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.YouTubeBridgeProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.sync.EditorReturn
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.SyncWorker
import com.xlollx.songport.ui.AccountsScreen
import com.xlollx.songport.ui.Helps
import com.xlollx.songport.ui.tourTarget
import com.xlollx.songport.ui.AddTrackDialog
import com.xlollx.songport.ui.AppTopBar
import com.xlollx.songport.ui.themePage
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import com.xlollx.songport.ui.AppTheme
import com.xlollx.songport.ui.BackAwareScreen
import com.xlollx.songport.ui.TabContent
import com.xlollx.songport.ui.ThemeMode
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.text.style.TextOverflow
import com.xlollx.songport.ui.LockScreen
import com.xlollx.songport.ui.LogScreen
import com.xlollx.songport.ui.OnboardingScreen
import com.xlollx.songport.ui.PreviewScreen
import com.xlollx.songport.ui.SetupWizardScreen
import com.xlollx.songport.ui.SettingsScreen
import com.xlollx.songport.ui.SyncEditorScreen
import com.xlollx.songport.ui.TransferScreen
import com.xlollx.songport.ui.PlaylistsScreen
import com.xlollx.songport.ui.LibraryScanScreen
import com.xlollx.songport.ui.UnplayableScreen
import com.xlollx.songport.ui.SyncsScreen
import com.xlollx.songport.ui.twinOriginal
import com.xlollx.songport.ui.ToolsScreen
import com.xlollx.songport.ui.UnmatchedScreen
import com.xlollx.songport.ui.FilesScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

class MainActivity : ComponentActivity() {
    /** Leaving the app: the widgets show the syncs as they were left (added, renamed, removed). */
    override fun onStop() {
        super.onStop()
        // The saved state not read yet: nothing was changed, and asking for it here would wait for it.
        if (!begun.value) return
        com.xlollx.songport.widget.Widgets.refresh(this)
        com.xlollx.songport.automation.Automation.updateShortcuts(this)
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.xlollx.songport.ui.AppLocale.wrap(newBase))
    }

    private val messages = MutableStateFlow<String?>(null)
    private val tabRequests = MutableStateFlow(-1)
    /** A tool a notification asks to open (TOOL_*), once the Tools tab is up. */
    private val toolRequests = MutableStateFlow<String?>(null)
    /** Where a tapped notice leads (NotifTarget, encoded), until the main screen has opened it. */
    private val targetRequests = MutableStateFlow<String?>(null)
    /** Testo arrivato con "Condividi con Trackhop": contiene (si spera) il link di una playlist. */
    private val sharedText = MutableStateFlow<String?>(null)
    /** Scorciatoia "Nuova sync" dall'icona: apre subito l'editor. */
    private val newSyncRequests = MutableStateFlow(false)
    /** A run that came without our shortcut's token and with automation off ([Command]): asked with a tap first. */
    private val confirmRequests = MutableStateFlow<String?>(null)
    /** A run of our own shortcut that came while the app was locked: it starts once unlocked, not behind the lock. */
    private var afterUnlock: String? = null

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** The lock with fingerprint or PIN: at the first opening, and again after a time away ([com.xlollx.songport.auth.AppLock]); never for a turn of the phone. */
    private val locked = MutableStateFlow(false)
    private val lockLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) {
            unlockedThisProcess = true; locked.value = false
            afterUnlock?.let { afterUnlock = null; runCommand(it) }
        }
    }

    private fun requestUnlock() = lockLauncher.launch(Intent(this, LockActivity::class.java))

    /**
     * Whether the saved state is read and what brought the person here was looked at ([begin]). Until
     * then the screen is [com.xlollx.songport.ui.OpeningScreen]: with a large state the first frame
     * waited for it, seconds after the tap on the icon.
     */
    private val begun = MutableStateFlow(false)
    /** What the activity was made from, and what was asked of it before it had [begun]. */
    private var madeFrom: Bundle? = null
    private val asked = ArrayList<Intent>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // The only opening screen: the system's (a themed colour and the icon), gone with the
        // system's own exit as soon as the first frame is drawn. No exit-animation listener: on
        // Android 12+ it hands the splash view over to the app's process, and on the API 34 test
        // emulators that handover took the whole emulator down.
        installSplashScreen()
        PixelIntro.maybePlay(this, savedInstanceState)
        super.onCreate(savedInstanceState)
        val read = stateRead()
        // The opening is dark in either theme: light bars' icons over it.
        if (read) enableEdgeToEdge()
        else androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT).let { enableEdgeToEdge(it, it) }
        // Asked for after the first run that went well, or when a schedule is set: not here (see NotificationAsk).
        NotificationAsk.request = { askNotificationPermission() }
        madeFrom = savedInstanceState
        savedInstanceState?.let { b -> androidx.core.os.BundleCompat.getParcelableArrayList(b, STATE_ASKED, Intent::class.java)?.let(asked::addAll) }
        // Read already (the app was in memory): as ever, at once. Else the first frame does not wait for it.
        if (read) begin() else lifecycleScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { readState(applicationContext) }
            begin()
        }
        setContent {
            val ready by begun.collectAsState()
            if (ready) App() else com.xlollx.songport.ui.OpeningScreen()
        }
    }

    /** Back after a time away: locked again, before anything shows. At the first opening [begin] does it. */
    override fun onStart() {
        super.onStart()
        if (begun.value && !locked.value && Store.get(this).data.settings.appLock && !unlockedThisProcess) {
            locked.value = true
            requestUnlock()
        }
    }

    /** What an opening does with the saved state, once it is read: what was asked, the lock, then the app. */
    private fun begin() {
        com.xlollx.songport.auth.AppLock.hide(this)
        // Recreated (after Android closed the process, or reopened from the recent apps): the intent is the
        // one the task began with, whose notice was opened already. Not opened again, unless the activity
        // before this one was gone too soon to open it.
        val from = madeFrom
        madeFrom = null
        val restored = from != null && !from.getBoolean(STATE_NOT_BEGUN)
        NotificationAsk.begin(this, Store.get(this).data)
        handleIntent(intent, restored = restored)
        // A tab asked for but not shown yet when the activity was recreated (the text size or the
        // screen turned right after opening): the request left the intent with the first activity.
        from?.getInt(EXTRA_TAB, -1)?.let { if (it >= 0) tabRequests.value = it }
        from?.getString(EXTRA_TOOL)?.let { toolRequests.value = it }
        from?.getString(EXTRA_TARGET)?.let { targetRequests.value = it }
        from?.getString(EXTRA_CONFIRM)?.let { confirmRequests.value = it }
        // Tapped while the state was being read (a notice, a widget, a share): in the order they came.
        asked.forEach { handleIntent(it) }
        asked.clear()
        if (!restored) com.xlollx.songport.sync.SupportPrompt.opened(Store.get(this))
        if (Store.get(this).data.settings.appLock && !unlockedThisProcess) {
            locked.value = true
            // Left meanwhile: asked for on the way back, not over another app.
            lifecycleScope.launch { lifecycle.withStarted { requestUnlock() } }
        }
        begun.value = true
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) listenToRadios()
    }

    @Composable
    private fun App() {
        val settings by Store.get(this).state.collectAsState()
        val themeMode = ThemeMode.of(settings.settings.themeMode)
        // The status and navigation bar icons follow the app's theme, not only the system's:
        // Light chosen on a dark phone otherwise leaves white clock and icons on a light page.
        val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
        val appDark = when (themeMode) { ThemeMode.SYSTEM -> systemDark; ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
        val woodHeader = com.xlollx.songport.ui.ThemeStyle.of(settings.settings.themeStyle).woodBars
        // The home-screen widgets wear their style: redrawn as soon as it (or the app's) changes.
        androidx.compose.runtime.LaunchedEffect(settings.settings.widgetStyle ?: settings.settings.themeStyle) { com.xlollx.songport.widget.Widgets.refresh(this@MainActivity) }
        androidx.compose.runtime.DisposableEffect(appDark, woodHeader) {
            enableEdgeToEdge(
                // Walnut's header is wood in light mode too: light icons over it.
                statusBarStyle = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { appDark || woodHeader },
                navigationBarStyle = androidx.activity.SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { appDark },
            )
            onDispose {}
        }
        AppTheme(mode = themeMode, style = settings.settings.themeStyle, wallpaperAccents = settings.settings.wallpaperAccents, texture = settings.settings.themeTexture, fillCards = settings.settings.themeFillCards) {
            val isLocked by locked.collectAsState()
            // The window's shape (phone, phone on its side, tablet), worked out here once for every screen.
            val config = androidx.compose.ui.platform.LocalConfiguration.current
            val layout = remember(config.screenWidthDp, config.screenHeightDp) { WindowLayout.of(config.screenWidthDp, config.screenHeightDp) }
            // Locked again half way through something: the pages come back as they were left.
            val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (isLocked) LockScreen { requestUnlock() } else pages.SaveableStateProvider("app") { CompositionLocalProvider(LocalWindowLayout provides layout, com.xlollx.songport.ui.LocalHelpButtons provides settings.settings.helpButtons, com.xlollx.songport.ui.LocalAccountColors provides settings.settings.connectorColors) {
                // On its side the camera cutout and the three-button bar are at the left and right: the
                // app stays between them, on its own background (nothing to keep clear of when upright).
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                ) {
                    MainScreen(messages, tabRequests, sharedText, newSyncRequests, toolRequests, targetRequests)
                    // The guided first sync, over every screen of the app; nothing unless started.
                    com.xlollx.songport.ui.TourOverlay()
                    // "Support Trackhop" from anywhere: Ko-fi or GitHub Sponsors.
                    com.xlollx.songport.ui.SupportChooserHost()
                    // A run asked by an intent that is not ours (automation off): one tap, after the lock.
                    val confirm by confirmRequests.collectAsState()
                    confirm?.let { cmd ->
                        RunConfirm(cmd, onRun = { confirmRequests.value = null; runCommand(cmd) }, onDismiss = { confirmRequests.value = null })
                    }
                }
            } }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!begun.value) {
            // Gone before the state was read: all that was asked goes on to the next activity.
            madeFrom?.let { from -> listOf(EXTRA_TOOL, EXTRA_TARGET, EXTRA_CONFIRM).forEach { k -> from.getString(k)?.let { outState.putString(k, it) } } }
            madeFrom?.getInt(EXTRA_TAB, -1)?.let { outState.putInt(EXTRA_TAB, it) }
            outState.putBoolean(STATE_NOT_BEGUN, madeFrom?.getBoolean(STATE_NOT_BEGUN) ?: true)
            outState.putParcelableArrayList(STATE_ASKED, ArrayList(asked))
            return
        }
        tabRequests.value.let { if (it >= 0) outState.putInt(EXTRA_TAB, it) }
        toolRequests.value?.let { outState.putString(EXTRA_TOOL, it) }
        targetRequests.value?.let { outState.putString(EXTRA_TARGET, it) }
        confirmRequests.value?.let { outState.putString(EXTRA_CONFIRM, it) }
    }

    override fun onResume() {
        super.onResume()
        com.xlollx.songport.auth.AuthFlow.onAppResumed(this)
        com.xlollx.songport.sync.Unopened.opened(this)
        if (begun.value) listenToRadios()
        // Which services are signed in, read once in the background for the editors (a sign-in may have just happened elsewhere).
        com.xlollx.songport.ui.Connections.refreshAsync(com.xlollx.songport.platform.AndroidEnv.of(this)) { slow ->
            android.util.Log.d("tkh.vornelle", "slow sign-in checks (ms): $slow")
        }
    }

    /** A radio sync whose window is open listens from here if it could not start in the background. */
    private fun listenToRadios() { runCatching { com.xlollx.songport.sync.RadioPlan.refresh(this, start = true, foreground = true) } }

    override fun onPause() {
        // Signing in or out happens in other screens and apps: asked again on the way back.
        com.xlollx.songport.ui.Connections.invalidate()
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) NotificationAsk.request = null
        super.onDestroy()
    }

    /** Runs [cmd] ([Automation.Command]): what the shortcuts always did, a message and, for one sync, its card. */
    private fun runCommand(cmd: String) {
        val data = Store.get(this).data
        when {
            cmd == Automation.Command.ALL -> messages.value = getString(if (Scheduler.runNow(this, SyncWorker.ALL)) R.string.running else R.string.offline_queued_all)
            cmd.startsWith(Automation.Command.SYNC) -> {
                val id = cmd.removePrefix(Automation.Command.SYNC)
                val job = Store.get(this).job(id) ?: return
                messages.value = if (Scheduler.runNow(this, id)) getString(R.string.running) else getString(R.string.offline_queued, job.name)
                com.xlollx.songport.ui.JobFocus.request.value = id; tabRequests.value = TAB_SYNCS
            }
            // The shortcut of a multi sync: its syncs run in turn, and the Syncs list shows.
            cmd.startsWith(Automation.Command.GROUP) -> Automation.findGroup(data, cmd.removePrefix(Automation.Command.GROUP))?.let { g ->
                if (Automation.runGroup(this, g)) messages.value = getString(R.string.running)
                tabRequests.value = TAB_SYNCS
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (begun.value) handleIntent(intent) else asked += intent
    }

    private fun handleIntent(i: Intent?, restored: Boolean = false) {
        // A tapped notice (Notifications.open): where it leads, and its entry in the bell, now read.
        i?.getStringExtra(EXTRA_HISTORY_ID)?.let { id ->
            i.removeExtra(EXTRA_HISTORY_ID)
            if (!restored) runCatching { com.xlollx.songport.notify.NotifyHistory.of(filesDir).markRead(id) }
        }
        i?.getStringExtra(EXTRA_TARGET)?.let { t ->
            i.removeExtra(EXTRA_TARGET)
            val fromRecents = i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            if (!restored && !fromRecents) targetRequests.value = t
        }
        when (i?.action) {
            // "Sync all" (the launcher's shortcut) and our shortcuts of one sync: MainActivity is exported,
            // so any app can send these. Never behind the lock; at once only for our own shortcuts (their
            // token) or with automation on in Settings, as for AutomationReceiver; else asked with a tap.
            ACTION_SYNC_ALL, ACTION_RUN_SYNC -> {
                val cmd = Automation.Command.of(i.action == ACTION_SYNC_ALL, i.getStringExtra(Automation.EXTRA_SYNC), i.getStringExtra(Automation.EXTRA_GROUP))
                val token = i.getStringExtra(Automation.EXTRA_TOKEN)
                i.removeExtra(Automation.EXTRA_TOKEN)
                i.action = null
                // Made anew with the same intent (the process was closed): the question, if any, came back with the saved state.
                if (cmd != null && !restored && Automation.Command.exists(Store.get(this).data, cmd)) {
                    when {
                        !Automation.runsWithoutAsking(token, Automation.shortcutToken(this), Automation.enabled(this)) -> {
                            com.xlollx.songport.data.Diagnostics.log(this, "automation", "${cmd.substringBefore(':')} from a shortcut or another app: asked first (automation is off)")
                            confirmRequests.value = cmd
                        }
                        Store.get(this).data.settings.appLock && !unlockedThisProcess -> afterUnlock = cmd
                        else -> runCommand(cmd)
                    }
                }
            }
            ACTION_NEW_SYNC -> { newSyncRequests.value = true; i.action = null }
            // The tile "Add this song": Tools, on its page. Only a look at what plays, whoever asks for it.
            ACTION_ADD_PLAYING -> { if (!restored) { com.xlollx.songport.ui.PlayingKept.open(); tabRequests.value = TAB_TOOLS }; i.action = null }
        }
        if (i?.action == Intent.ACTION_SEND) {
            // A shared playlist's invite, sent to Trackhop from a chat: the join form, not a music link.
            i.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                // Shared playlists are 1.18's (Features): before it, an invite is plain text.
                if (com.xlollx.songport.Features.v2 && com.xlollx.songport.shared.Invite.parse(text) != null) com.xlollx.songport.ui.SharedUi.request.value = com.xlollx.songport.ui.SharedUi.Request.Join(text)
                // Of a later Trackhop: an invite or a universal link this one cannot read whole.
                else if (com.xlollx.songport.shared.Invite.newer(text) || com.xlollx.songport.sync.UniversalLink.IN_TEXT.find(text)?.let { com.xlollx.songport.sync.UniversalLink.newer(it.groupValues[1]) } == true) messages.value = getString(R.string.follow_newer)
                else sharedText.value = text
            }
            i.action = null
        }
        // A music link opened with Trackhop (the MusicLinkActivity alias, off unless the user turns it on
        // in Settings): the address is handled like a shared one. The app's own callback links stay apart.
        if (i?.action == Intent.ACTION_VIEW) {
            val url = i.dataString
            // An invite opened from trackhop.org/join (the verified App Link, or its QR code) or songport://join: the
            // join form. Trackhop's own addresses are read as that and nothing else (AppLinks): a damaged one
            // says so, it is never taken for a music link.
            val own = AppLinks.of(url)
            if (own != null) {
                // Shared playlists are 1.18's (Features): before it, the invite only opens the app.
                if (own is AppLinks.Link.Open) { if (!restored) sharedText.value = own.text }
                else if (com.xlollx.songport.Features.v2) when (own) {
                    is AppLinks.Link.Open -> Unit
                    is AppLinks.Link.Join -> com.xlollx.songport.ui.SharedUi.request.value = com.xlollx.songport.ui.SharedUi.Request.Join(own.text)
                    AppLinks.Link.Newer -> if (!restored) messages.value = getString(R.string.follow_newer)
                    AppLinks.Link.Damaged -> if (!restored) messages.value = getString(R.string.shared_link_invalid)
                }
                i.action = null
                return
            }
            if (url != null && (com.xlollx.songport.sync.TrackLinks.parse(url) != null || com.xlollx.songport.sync.PlaylistLinks.parse(url) != null)) {
                sharedText.value = url
                i.action = null
            }
        }
        // Only from this app's own screens: this one is open to other apps, which must not put words in it (#22).
        i?.getStringExtra(EXTRA_MESSAGE)?.let { if (it.isNotBlank() && i.getStringExtra(EXTRA_MESSAGE_KEY) == messageKey) messages.value = it; i.removeExtra(EXTRA_MESSAGE); i.removeExtra(EXTRA_MESSAGE_KEY) }
        // A tool asked by name (older notifications, still in the shade after an update; the UI tests): opened
        // as a notice's target, tab and page together. Its tab extra is not applied apart: that request used
        // to close the tool it had just opened (the "N tracks can no longer be played" notice opened the home).
        val legacyTool = i?.getStringExtra(EXTRA_TOOL)?.let { legacyTarget(it) }
        if (legacyTool != null) { i?.removeExtra(EXTRA_TOOL); i?.removeExtra(EXTRA_TAB); if (!restored) targetRequests.value = legacyTool.encode() }
        if (i?.hasExtra(EXTRA_TAB) == true) { tabRequests.value = i.getIntExtra(EXTRA_TAB, 0); i.removeExtra(EXTRA_TAB) }
        i?.getStringExtra(EXTRA_TOOL)?.let { toolRequests.value = it; i.removeExtra(EXTRA_TOOL) }
        // The new-version notification: only Trackhop's own release pages are opened (anyone can start this screen).
        i?.getStringExtra(EXTRA_OPEN_RELEASE)?.let { u ->
            i.removeExtra(EXTRA_OPEN_RELEASE)
            if (!restored && u.startsWith("$RELEASES_PREFIX/")) runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))) }
        }
        // A web page from a notification (a record for sale, a concert): only http(s), in the browser.
        i?.getStringExtra(EXTRA_OPEN_LINK)?.let { u ->
            i.removeExtra(EXTRA_OPEN_LINK)
            if (!restored && (u.startsWith("https://") || u.startsWith("http://"))) runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE))
            }
        }
        // A sync tapped in a widget: the Syncs tab, scrolled to its card, which lights up.
        i?.getStringExtra(EXTRA_FOCUS_JOB)?.let { com.xlollx.songport.ui.JobFocus.request.value = it; tabRequests.value = TAB_SYNCS; i.removeExtra(EXTRA_FOCUS_JOB) }
        // A one-off transfer's notification: the review of its songs not found.
        i?.getStringExtra(EXTRA_REVIEW)?.let { com.xlollx.songport.ui.ReviewFocus.request.value = it; i.removeExtra(EXTRA_REVIEW) }
        // A connector to sign in to again (its notification): the Accounts tab, scrolled to its card.
        i?.getStringExtra(EXTRA_FOCUS_CONNECTOR)?.let { com.xlollx.songport.ui.ConnectorFocus.request.value = it; tabRequests.value = TAB_ACCOUNTS; i.removeExtra(EXTRA_FOCUS_CONNECTOR) }
    }

    private fun askNotificationPermission() {
        // Refused before: Android would show its question once more, and whoever answered is not asked again.
        if (NotificationAsk.refused(this)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            NotificationAsk.done(this)
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        const val EXTRA_MESSAGE = "message"
        private const val EXTRA_MESSAGE_KEY = "messageKey"
        /** Known to this process only: what proves a message came from one of its screens. */
        private val messageKey: String = java.util.UUID.randomUUID().toString()

        /** [message] for the banner, from one of this app's screens. */
        fun withMessage(i: Intent, message: String): Intent = i.putExtra(EXTRA_MESSAGE, message).putExtra(EXTRA_MESSAGE_KEY, messageKey)
        const val EXTRA_TAB = "tab"
        const val EXTRA_TOOL = "tool"
        const val EXTRA_OPEN_RELEASE = "openRelease"
        /** A web page to open from a notification, through this screen (no implicit intent in a PendingIntent). */
        const val EXTRA_OPEN_LINK = "openLink"
        const val RELEASES_PREFIX = "https://github.com/xlollx/Trackhop/releases"
        const val RELEASES_URL = "$RELEASES_PREFIX/latest"
        const val EXTRA_FOCUS_JOB = "focusJob"
        /** A report to review (a one-off transfer's notification). */
        const val EXTRA_REVIEW = "review"
        const val EXTRA_FOCUS_CONNECTOR = "focusConnector"
        /** Where a tapped notice leads: a [com.xlollx.songport.notify.NotifTarget], encoded (NotifRoutes). */
        const val EXTRA_TARGET = "notifTarget"
        /** The notice's entry in the bell (NotifyHistory), marked read by the tap. */
        const val EXTRA_HISTORY_ID = "notifEntry"

        /** A tool asked for by name (TOOL_*), as a notice's target. */
        fun legacyTarget(tool: String): com.xlollx.songport.notify.NotifTarget? = when (tool) {
            TOOL_UNPLAYABLE -> com.xlollx.songport.notify.NotifTarget.Unplayable(null)
            TOOL_FOLLOWED -> com.xlollx.songport.notify.NotifTarget.Followed
            else -> null
        }
        const val TOOL_UNPLAYABLE = "unplayable"
        /** Not a tool: the alerts' notification asks this way for Discover › Followed artists. */
        const val TOOL_FOLLOWED = "followed"
        /** The scrims enableEdgeToEdge() puts behind three-button navigation by default. */
        private val LIGHT_SCRIM = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        private val DARK_SCRIM = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
        const val ACTION_SYNC_ALL = "com.xlollx.songport.SYNC_ALL"
        const val ACTION_NEW_SYNC = "com.xlollx.songport.NEW_SYNC"
        const val ACTION_ADD_PLAYING = "com.xlollx.songport.ADD_PLAYING"
        const val ACTION_RUN_SYNC = "com.xlollx.songport.RUN_SYNC"
        const val TAB_SYNCS = 0
        const val TAB_ACCOUNTS = 1
        const val TAB_TOOLS = 2
        /** Non e' una scheda: la notifica di esito chiede cosi' la schermata del registro. */
        const val TAB_LOG = 3
        const val TAB_SETTINGS = 4
        /** Discover: in the middle of the bar, but a new number, so the older ones keep meaning what they did. */
        const val TAB_DISCOVER = 5

        /** The app lock's answer ([AppLock.unlocked]): it lasts until the app has been away for a while. */
        var unlockedThisProcess: Boolean
            get() = com.xlollx.songport.auth.AppLock.unlocked
            set(v) { com.xlollx.songport.auth.AppLock.unlocked = v }
        /** An activity gone before it had [begun], and what it had been asked. */
        private const val STATE_NOT_BEGUN = "not_begun"
        private const val STATE_ASKED = "asked"
        /** Whether the saved state is in memory, and the reading of it; the UI tests stand in for a slow phone. */
        @Volatile internal var stateRead: () -> Boolean = { Store.isRead }
        @Volatile internal var readState: (android.content.Context) -> Unit = { Store.get(it) }
        /** A run waiting for its tap ([confirmRequests]), kept when the activity is made anew. */
        private const val EXTRA_CONFIRM = "confirm_run"

        /**
         * A notice that leads out of the app: the update's flow (Trackhop's own release page on GitHub,
         * else the build's own: Google Play's), or a web page (http(s) only), in the browser.
         */
        fun openOutside(ctx: android.content.Context, r: NotifRoute) {
            val u = r.link
            when {
                // The GitHub build's own update screen (download, check, install) before the browser.
                r.update && com.xlollx.songport.update.AppUpdates.selfInstall -> com.xlollx.songport.update.AppUpdates.open(ctx)
                r.update && u != null && u.startsWith("$RELEASES_PREFIX/") -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))) }
                r.update -> com.xlollx.songport.update.AppUpdates.open(ctx)
                u != null && (u.startsWith("https://") || u.startsWith("http://")) -> runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE))
                }
            }
        }
    }
}

@OptIn(ExperimentalHazeMaterialsApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    messages: MutableStateFlow<String?>,
    tabRequests: MutableStateFlow<Int>,
    sharedText: MutableStateFlow<String?>,
    newSyncRequests: MutableStateFlow<Boolean>,
    toolRequests: MutableStateFlow<String?> = MutableStateFlow(null),
    targetRequests: MutableStateFlow<String?> = MutableStateFlow(null),
) {
    val ctx = LocalContext.current
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    // A damaged state opens on Settings, where its notice is drawn, not on an empty Syncs tab.
    var tab by rememberSaveable { mutableIntStateOf(if (store.notice.value != null) MainActivity.TAB_SETTINGS else MainActivity.TAB_SYNCS) }
    // The sync list's find and filter: its search field is in the top bar, the chips in the list. Kept across rotation.
    val syncFilter = rememberSaveable(stateSaver = com.xlollx.songport.ui.SyncFilterSaver) { mutableStateOf(com.xlollx.songport.sync.SyncFilter()) }
    // The syncs ticked on the Syncs tab to change several at once (#68): while there are any, its bar is where "New sync" was.
    val syncSelection = rememberSaveable(stateSaver = com.xlollx.songport.ui.SyncSelectionSaver) { mutableStateOf(emptySet<String>()) }
    // Selecting, with or without a sync ticked yet: it ends when the user ends it (SyncsScreen).
    val syncSelecting = rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val snackScope = rememberCoroutineScope()
    // A sync run by hand: started, or (no internet) waiting for the connection, said in a snackbar
    // whose Cancel takes it out of the queue again. Nothing fails, nothing is in red.
    fun runOrWait(id: String, name: String?) {
        val before = com.xlollx.songport.sync.OfflineQueue.waiting.value
        if (Scheduler.runNow(ctx, id)) return
        val after = com.xlollx.songport.sync.OfflineQueue.waiting.value
        // Asked again while already waiting: Cancel still takes that sync (or every one waiting) out of the queue.
        val queued = (after - before).ifEmpty { if (id in after) setOf(id) else after }
        val msg = if (name != null) ctx.getString(R.string.offline_queued, name) else ctx.getString(R.string.offline_queued_all)
        snackScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(msg, actionLabel = ctx.getString(R.string.cancel), duration = SnackbarDuration.Long)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) queued.forEach { com.xlollx.songport.sync.OfflineQueue.cancel(ctx, it) }
        }
    }
    // Google Play build only (the other builds' StoreReview never asks): when the syncs running with the app open
    // have all ended, the review prompt is armed. It is asked later, at a calm moment (below; update/ReviewPolicy.kt).
    val syncsRunning = com.xlollx.songport.sync.SyncState.running.collectAsState().value.isNotEmpty()
    var syncsWereRunning by remember { mutableStateOf(false) }
    var reviewArmed by rememberSaveable { mutableStateOf(false) }
    // The question about notifications, after the first run that went well (NotificationAsk).
    var notifyAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(syncsRunning) {
        if (syncsRunning) syncsWereRunning = true
        else if (syncsWereRunning) {
            syncsWereRunning = false
            // Not while the welcome is on: a run that ends meanwhile arms nothing.
            if (com.xlollx.songport.update.StoreReview.enabled && store.data.settings.onboardingDone) reviewArmed = true
        }
    }
    // "Back online", once, when the connection returns while the app is open.
    val online = com.xlollx.songport.ui.rememberOnline()
    var wasOffline by remember { mutableStateOf(false) }
    LaunchedEffect(online) {
        // Opened, or back online: what was written meanwhile in the music chats.
        if (online) com.xlollx.songport.sync.MusicChatWorker.now(ctx.applicationContext)
        if (!online) wasOffline = true
        else if (wasOffline) {
            wasOffline = false
            snackbar.showSnackbar(ctx.getString(R.string.offline_back), duration = SnackbarDuration.Short)
        }
    }
    // What saving a sync does, from the editor or from a card's menu: stored, and its scheduled work
    // brought in line with it (cancelled when it is off or manual).
    fun saveJob(job: SyncJob) {
        val warning = when (val c = com.xlollx.songport.sync.JobConflicts.of(store.data.syncs, job)) {
            is com.xlollx.songport.sync.JobConflicts.Conflict.Duplicate -> ctx.getString(R.string.conflict_duplicate, c.other.name)
            is com.xlollx.songport.sync.JobConflicts.Conflict.SharedTarget -> ctx.getString(R.string.conflict_shared_target, c.others.joinToString(", ") { it.name })
            null -> null
        }
        store.upsertJob(job)
        Scheduler.apply(ctx, job)
        // Saved all the same: merging, or a copy kept on purpose, is the user's choice; it is said once.
        if (warning != null) snackScope.launch { snackbar.showSnackbar(warning, withDismissAction = true, duration = SnackbarDuration.Long) }
    }
    // The screen on top survives a rotation and a fold: jobs travel as JSON, providers by id.
    var editing by rememberSaveable(stateSaver = JobSaver) { mutableStateOf<SyncJob?>(null) }
    // A file playlist to a service: the editor opens with the file as the source and the first
    // service that can be written to as the target. From a CSV on the phone to Apple Music, the
    // way the app always promised ("import a file, then use it as a sync source").
    val sendToService: (String, String) -> Unit = { id, name ->
        // A service with an account that can take a new playlist: not the files themselves, not a
        // read-only source, not one that writes to a single fixed list (Last.fm's loved tracks).
        val target = Providers.connectors().firstOrNull {
            it.serviceId != LocalFilesProvider.serviceId && it.requiresAuth && it.canWrite && it.canCreatePlaylists && com.xlollx.songport.ui.Connections.isConnected(com.xlollx.songport.platform.AndroidEnv.of(ctx), it)
        }
        // No name yet: the editor opens as a new sync, and saving names it after the file.
        editing = newJob().copy(
            source = PlaylistRef(LocalFilesProvider.id, id, name),
            target = PlaylistRef(target?.id.orEmpty()),
        )
    }
    // An Apple Music/iTunes library being read or picked from (#67): shown wherever the person is.
    com.xlollx.songport.ui.LibraryImportHost(snackbar, onSendTo = sendToService)
    // The "↔" card whose Edit opened its original sync instead: the editor names it in a note.
    var editingTwinId by rememberSaveable { mutableStateOf<String?>(null) }
    var wizardFor by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    var unmatchedReport by rememberSaveable { mutableStateOf<String?>(null) }
    // Each tab keeps its own state (where it was scrolled to, above all) while a page covers it or
    // another tab is shown: back from a tool or a setting lands where the user left.
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var filesOpen by rememberSaveable { mutableStateOf(false) }
    var logOpen by rememberSaveable { mutableStateOf(false) }
    // Settings › How to: the offline guides.
    var howToOpen by rememberSaveable { mutableStateOf(false) }
    var transferOpen by rememberSaveable { mutableStateOf(false) }
    // The link of somebody's profile, from the news page or another app: the same page, with the playlists of that profile.
    // Taken from the link once: this screen keeps it, turned or not, and another start of the app does not open it again.
    val profileAsked by com.xlollx.songport.ui.ProfileAsked.ref.collectAsState()
    var profileOf by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(profileAsked) { profileAsked?.let { profileOf = it.service + ":" + it.id; transferOpen = true; com.xlollx.songport.ui.ProfileAsked.ref.value = null } }
    // "Trackhop in numbers", from the Tools list or the Syncs header.
    var statsOpen by rememberSaveable { mutableStateOf(false) }
    var backupOpen by rememberSaveable { mutableStateOf(false) }
    // Settings › Advanced › Show connections.
    var connectionsOpen by rememberSaveable { mutableStateOf(false) }
    // Shared playlists: opened from Tools, a card's menu or an invite link (SharedUi.request).
    var sharedOpen by rememberSaveable { mutableStateOf(false) }
    // One playlist on several services: the id of the group whose page is open.
    var nwayOpen by rememberSaveable { mutableStateOf<String?>(null) }
    // The multi-sync editor (2.1.1): the id of the group being edited; over the group's page. A new one is made on the new sync's page.
    var nwayEdit by rememberSaveable { mutableStateOf<String?>(null) }
    // The editor opened by the group page's "Add a playlist": its playlist picker open at once (read once, as it opens).
    var nwayAt by rememberSaveable { mutableStateOf<String?>(null) }
    // The new sync (its id in the editor) whose page opens as a multi sync, chosen in "New sync"'s sheet.
    var newMulti by rememberSaveable { mutableStateOf<String?>(null) }
    // "New sync": which kind, classic or multi, before its editor.
    var newSyncChooser by rememberSaveable { mutableStateOf(false) }
    val sharedAsk by com.xlollx.songport.ui.SharedUi.request.collectAsState()
    LaunchedEffect(sharedAsk) { if (sharedAsk != null) sharedOpen = true }
    // "Did you know?": widgets, shortcuts and automation (Syncs pill, Settings › Help).
    var tipsOpen by rememberSaveable { mutableStateOf(false) }
    // From that page to the automation switch in Settings.
    var focusAutomation by rememberSaveable { mutableStateOf(false) }
    var manageProvider by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    var scanProvider by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    var unplayableProvider by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    // The playlist to look through at once, when it was opened from the news about the playlists.
    var unplayablePlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    // The alerts' notification: Discover › Followed artists opens, once.
    var followedAsked by rememberSaveable { mutableStateOf(false) }
    var previewJob by rememberSaveable(stateSaver = JobSaver) { mutableStateOf<SyncJob?>(null) }
    // "See matches" of a sync, from its card's menu.
    var matchesJob by rememberSaveable(stateSaver = JobSaver) { mutableStateOf<SyncJob?>(null) }
    val matchViewAsked by com.xlollx.songport.ui.MatchViewFocus.request.collectAsState()
    LaunchedEffect(matchViewAsked) {
        val id = matchViewAsked ?: return@LaunchedEffect
        com.xlollx.songport.ui.MatchViewFocus.request.value = null
        matchesJob = store.data.jobs.firstOrNull { it.id == id }
    }
    // A sync's target playlist, opened from the track count on its card.
    var targetJob by rememberSaveable(stateSaver = JobSaver) { mutableStateOf<SyncJob?>(null) }
    // Two playlist links shared at once: "how compatible are we?" in Discover.
    // Saved, so a rotation keeps the comparison; dropped once its page is left.
    var compareLinks by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    // A tool page open in Tools: it brings its own top bar.
    var toolSubpage by remember { mutableStateOf(false) }
    // The same for a card's page in Discover.
    var discoverSubpage by remember { mutableStateOf(false) }
    var discoverHome by remember { mutableIntStateOf(0) }
    var addConnector by rememberSaveable { mutableStateOf(false) }
    // The kind of service the chooser opens on ("Your server" on the first sheet), else all the kinds.
    var addKind by rememberSaveable { mutableStateOf<String?>(null) }
    // A service picked in the sync editor's "Which service?": Accounts names it and signs in.
    var addService by rememberSaveable { mutableStateOf<String?>(null) }
    // A single track shared from a service's app: which of your playlists it goes to.
    var sharedTrack by remember { mutableStateOf<Pair<MusicProvider, com.xlollx.songport.model.Track>?>(null) }
    // A track link from any music app, headed for any connected service (ShareTrackSheet).
    // From a universal link: an album or an artist, and the song [sharedLink] is about when the link says it.
    var sharedOne by remember { mutableStateOf<com.xlollx.songport.sync.UniversalLink.Shared?>(null) }
    // From a universal link of a playlist that is sent again when it changes: what it would do, and its songs as text.
    var sharedGot by remember { mutableStateOf<Pair<com.xlollx.songport.sync.LinkUpdates.Got, String>?>(null) }
    var sharedSong by remember { mutableStateOf<com.xlollx.songport.model.Track?>(null) }
    var sharedLink by remember { mutableStateOf<Pair<String, com.xlollx.songport.sync.TrackLinks.Ref>?>(null) }
    // A link that opens on the service picked for all of them (OpenOnSheet); [asked] once more, it goes on as without one.
    var openingOn by rememberSaveable { mutableStateOf<String?>(null) }
    var openOnDone by remember { mutableStateOf<String?>(null) }

    // "New sync" with nothing to start from (FirstServices.nothingYet) would open an editor with
    // nothing to pick: first where the music is, then the offer of a first sync.
    var firstSheet by rememberSaveable { mutableStateOf(false) }
    var connectNow by rememberSaveable(stateSaver = ProviderSaver) { mutableStateOf<MusicProvider?>(null) }
    var firstSyncFor by rememberSaveable { mutableStateOf<String?>(null) }
    // The key page was opened from the first sheet: going back from it opens the sheet again.
    var pickedOnSheet by rememberSaveable { mutableStateOf(false) }
    fun openKeyPage(p: MusicProvider, onSheet: Boolean = false) { pickedOnSheet = onSheet; wizardFor = p }
    fun leaveKeyPage(back: Boolean) {
        wizardFor = null
        if (!pickedOnSheet) return
        pickedOnSheet = false
        // Behind the sheet, the tab it was opened on; left midway, the tab that offers to continue.
        tab = MainActivity.TAB_SYNCS
        if (back) { firstSyncFor = null; firstSheet = true }
    }
    var firstSyncReady by rememberSaveable { mutableStateOf<String?>(null) }
    // The sync editor, sent to Accounts to connect a service (EditorReturn): kept while it is away and taken back
    // once the service is signed in. What the user had chosen waits in tabStates; the arrival is what the editor
    // picks up, once, when it is shown again.
    var editorTrip by rememberSaveable(stateSaver = EditorTripSaver) { mutableStateOf<EditorReturn.Trip?>(null) }
    var editorArrival by rememberSaveable(stateSaver = EditorArrivalSaver) { mutableStateOf<EditorReturn.Arrival?>(null) }
    // The pages open over the tabs, read and written as one; a link from them to a tab, and Back from there (OpenPages).
    fun openPages() = com.xlollx.songport.ui.OpenPages(
        preview = previewJob, matches = matchesJob, target = targetJob?.takeIf { it.target.playlistId != null && Providers.byId(it.target.provider) != null },
        wizard = wizardFor?.id, review = unmatchedReport, files = filesOpen, log = logOpen, howTo = howToOpen, manage = manageProvider?.id, scan = scanProvider?.id,
        unplayable = unplayableProvider?.id, unplayablePlaylist = unplayablePlaylist, transfer = transferOpen, stats = statsOpen, backup = backupOpen,
        connections = connectionsOpen, shared = sharedOpen, nwayEdit = nwayEdit, nwayAt = nwayAt, nwayOpen = nwayOpen, tips = tipsOpen, editing = editing,
    )
    fun showPages(p: com.xlollx.songport.ui.OpenPages) {
        previewJob = p.preview; matchesJob = p.matches; targetJob = p.target; wizardFor = p.wizard?.let { Providers.byId(it) }; unmatchedReport = p.review
        filesOpen = p.files; logOpen = p.log; howToOpen = p.howTo; manageProvider = p.manage?.let { Providers.byId(it) }; scanProvider = p.scan?.let { Providers.byId(it) }
        unplayableProvider = p.unplayable?.let { Providers.byId(it) }; unplayablePlaylist = p.unplayablePlaylist; transferOpen = p.transfer; statsOpen = p.stats
        backupOpen = p.backup; connectionsOpen = p.connections; sharedOpen = p.shared; nwayEdit = p.nwayEdit; nwayAt = p.nwayAt; nwayOpen = p.nwayOpen; tipsOpen = p.tips; editing = p.editing
    }
    // Which page lies over which, the last opened on top.
    var pageOrder by rememberSaveable(stateSaver = PageOrderSaver) { mutableStateOf(emptyList<com.xlollx.songport.ui.Page>()) }
    var ways by rememberSaveable(stateSaver = WaysSaver) { mutableStateOf(emptyList<com.xlollx.songport.ui.Way>()) }
    fun forget(gone: List<com.xlollx.songport.ui.Way>) = gone.forEach { w ->
        w.top?.let { tabStates.removeState(PAGE_STATE + it) }
        w.pages.editing?.let { tabStates.removeState(EditorReturn.holderKey(it)) }
    }
    /** To a tab, with nothing left over it: the pages open wait for Back. [typedOnly]: only those something is being typed in do, the others close. */
    fun goTo(to: Int, typedOnly: Boolean = false) {
        val all = openPages()
        val kept = if (typedOnly) all.typedIn() else all
        if (kept.kinds.isNotEmpty()) {
            ways = ways + com.xlollx.songport.ui.Way(tab, to, kept, com.xlollx.songport.ui.PageOrder.next(pageOrder, all.kinds).filter { it in kept.kinds })
            if (ways.size > com.xlollx.songport.ui.Way.MOST) { forget(ways.take(1)); ways = ways.drop(1) }
        }
        showPages(com.xlollx.songport.ui.OpenPages())
        tab = to
    }
    /** Back to where the last link was tapped. */
    fun goBack() {
        val w = ways.lastOrNull() ?: return
        ways = ways.dropLast(1)
        showPages(w.pages); pageOrder = w.order; tab = w.tab
    }
    /** Another tab chosen by hand: nobody goes back to the pages of before. */
    fun forgetWays() { if (ways.isNotEmpty()) { val gone = ways; ways = emptyList(); forget(gone) } }
    fun leaveForAccounts(job: SyncJob, side: EditorReturn.Side?, picked: String?) {
        editorTrip = EditorReturn.Trip(
            job = job, tab = tab, side = side, picked = picked,
            signedIn = com.xlollx.songport.ui.Connections.connected(com.xlollx.songport.platform.AndroidEnv.of(ctx)).map { it.id },
        )
        editing = null
        goTo(MainActivity.TAB_ACCOUNTS)
        // The service grid, or the service the editor's own chooser picked (Accounts names it and signs in).
        if (picked != null) addService = picked else addConnector = true
        // Its sign-in is for this sync: no offer of a first one over the editor when it is back.
        firstSyncFor = null
    }
    fun returnToEditor(arrived: String?) {
        val trip = editorTrip ?: return
        editorArrival = EditorReturn.Arrival(arrived, trip.side)
        editorTrip = null
        // What lay under the editor when it left, then the editor over it.
        if (ways.lastOrNull()?.to == MainActivity.TAB_ACCOUNTS) goBack()
        editing = trip.job
        tab = trip.tab
        // What Accounts had open for the trip is over.
        addConnector = false; addService = null; wizardFor = null
    }
    // The key page left without a key: back to the editor when the service was picked there.
    fun leaveKey(back: Boolean) { leaveKeyPage(back); if (EditorReturn.backFromKey(editorTrip)) returnToEditor(null) }
    fun dropTrip() {
        editorTrip?.let { tabStates.removeState(EditorReturn.holderKey(it.job)) }
        editorTrip = null
    }
    // A notification asked for a tool: the first connected service the tool works with.
    val toolRequest by toolRequests.collectAsState()
    LaunchedEffect(toolRequest) {
        if (toolRequest == MainActivity.TOOL_UNPLAYABLE) {
            toolRequests.value = null
            goTo(MainActivity.TAB_TOOLS)
            unplayableProvider = Providers.connectors().firstOrNull { it.detectsUnplayable && com.xlollx.songport.ui.Connections.isConnected(com.xlollx.songport.platform.AndroidEnv.of(ctx), it) }
        }
        if (toolRequest == MainActivity.TOOL_FOLLOWED) {
            toolRequests.value = null
            followedAsked = true
            goTo(MainActivity.TAB_DISCOVER)
        }
    }
    // New sync › Listen on Alexa (AlexaShortcutDialog).
    var alexaShortcut by rememberSaveable { mutableStateOf(false) }
    // Settings › About › What's new: the newest release's sheet, on demand.
    var whatsNewAsked by rememberSaveable { mutableStateOf(false) }
    /** [ask]: the button itself was tapped, so which kind is asked first when there is a sync already and another kind can be made (FirstServices.asksKind); a shortcut or the tour go straight to the classic editor. */
    fun multiSyncOffered() = com.xlollx.songport.Features.v2(data.settings) && com.xlollx.songport.ui.writableServices(ctx, needsCreate = false).size >= 2
    fun anySignedIn() = com.xlollx.songport.ui.Connections.connected(com.xlollx.songport.platform.AndroidEnv.of(ctx), Providers.connectors().filter { it.requiresAuth }).isNotEmpty()
    fun startNewSync(ask: Boolean = false) {
        val env = com.xlollx.songport.platform.AndroidEnv.of(ctx)
        if (com.xlollx.songport.ui.FirstServices.nothingYet(
                signedIn = anySignedIn(),
                // File counts by its playlists, not by its card.
                keylessAdded = Providers.connectors().any { !it.requiresAuth && it.serviceId != LocalFilesProvider.serviceId },
                filePlaylists = !LocalFilesProvider.dir(env).list().isNullOrEmpty(), syncs = store.data.jobs.isNotEmpty(),
            )) firstSheet = true
        else if (com.xlollx.songport.ui.FirstServices.asksKind(ask, touring = com.xlollx.songport.ui.Tour.step.value != null, syncs = store.data.syncs.isNotEmpty()) { multiSyncOffered() || com.xlollx.songport.ui.alexaShortcutAvailable(ctx) }) newSyncChooser = true
        else editing = newJob()
    }
    if (newSyncChooser) com.xlollx.songport.ui.NewSyncChooser(
        onDismiss = { newSyncChooser = false },
        onClassic = { newSyncChooser = false; editing = newJob() },
        onMulti = if (multiSyncOffered()) ({ newSyncChooser = false; editing = newJob().also { newMulti = it.id } }) else null,
        onAlexa = if (com.xlollx.songport.ui.alexaShortcutAvailable(ctx)) ({ newSyncChooser = false; alexaShortcut = true }) else null,
    )
    if (alexaShortcut) com.xlollx.songport.ui.AlexaShortcutDialog(onDismiss = { alexaShortcut = false })
    // An idea for one service (ServiceIdeas), from the Syncs tab or the first sign-in: its page, filled in.
    var dedupeFor by rememberSaveable { mutableStateOf<String?>(null) }
    // "All tracks to fix" in a sync's review: Tools opens on Saved matches.
    var matchesAsked by rememberSaveable { mutableStateOf(false) }
    // Tools › Missing on my server asked for: "" = the whole list, else one sync's id.
    var wantedAsked by rememberSaveable { mutableStateOf<String?>(null) }
    var newsAsked by rememberSaveable { mutableStateOf(false) }
    // A ready-made playlist by rules to open filled in ("" = the page with all of them), and a song to look for in the playlists.
    var recipeAsked by rememberSaveable { mutableStateOf<String?>(null) }
    var songAsked by remember { mutableStateOf<com.xlollx.songport.model.Track?>(null) }
    var aiSetupAsked by rememberSaveable { mutableStateOf(false) }
    // Import file / Paste a list asked from the Accounts File card: done in Tools › File playlists (#85).
    var filesAsked by rememberSaveable { mutableStateOf<com.xlollx.songport.ui.FilesStart?>(null) }
    var wrappedAsked by rememberSaveable { mutableStateOf(false) }
    fun openIdea(idea: com.xlollx.songport.ui.Idea) {
        when (idea.kind) {
            com.xlollx.songport.ui.IdeaKind.BACKUP -> backupOpen = true
            com.xlollx.songport.ui.IdeaKind.DEDUPE -> { dedupeFor = idea.providerId; goTo(MainActivity.TAB_TOOLS) }
            com.xlollx.songport.ui.IdeaKind.WRAPPED -> { wrappedAsked = true; goTo(MainActivity.TAB_DISCOVER) }
            // One tap: on, and the page where what it finds will be.
            com.xlollx.songport.ui.IdeaKind.GONE -> { com.xlollx.songport.ui.setPlaylistCheck(ctx, true); newsAsked = true; goTo(MainActivity.TAB_TOOLS) }
            com.xlollx.songport.ui.IdeaKind.RECIPE -> if (idea.needsQuickRoute) { goTo(MainActivity.TAB_ACCOUNTS); addConnector = true }
                else { recipeAsked = idea.recipe?.id.orEmpty(); goTo(MainActivity.TAB_TOOLS) }
            // Discover Weekly with the official Spotify: Spotify's rule keeps it out, the quick route reads it.
            com.xlollx.songport.ui.IdeaKind.WEEKLY -> if (idea.needsQuickRoute) { goTo(MainActivity.TAB_ACCOUNTS); addConnector = true }
                else com.xlollx.songport.ui.ServiceIdeas.job(ctx, idea)?.let { goTo(MainActivity.TAB_SYNCS); editing = it }
            else -> com.xlollx.songport.ui.ServiceIdeas.job(ctx, idea)?.let { goTo(MainActivity.TAB_SYNCS); editing = it }
        }
    }
    // The sign-in comes back through the browser (a resume) or the loopback flow (AuthEvents).
    val authVersion by AuthEvents.version.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { resumes++; onPauseOrDispose { } }
    LaunchedEffect(firstSyncFor, authVersion, resumes, data.jobs.isEmpty()) {
        val id = firstSyncFor ?: return@LaunchedEffect
        if (id == ANY_SERVICE) {
            // Chosen in "See all services": whichever signs in first, while there is no sync yet.
            val first = if (data.jobs.isNotEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.xlollx.songport.ui.Connections.connected(com.xlollx.songport.platform.AndroidEnv.of(ctx), Providers.connectors().filter { it.requiresAuth }).firstOrNull()?.id
            }
            if (first != null || data.jobs.isNotEmpty()) { firstSyncFor = null; firstSyncReady = first }
            return@LaunchedEffect
        }
        if (Providers.byId(id)?.isConnected(ctx) == true) { firstSyncFor = null; firstSyncReady = id }
    }
    // Back to the editor as soon as the service it left for is signed in: a sign-in that ends in the browser, or an
    // account that needs none. Asked off the main thread: a web connector's answer can be a call to another app.
    LaunchedEffect(editorTrip, authVersion, resumes, data.settings.connectors) {
        val trip = editorTrip ?: return@LaunchedEffect
        val now = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.xlollx.songport.ui.Connections.connected(com.xlollx.songport.platform.AndroidEnv.of(ctx)).map { it.id }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A connector that cannot say: asked again at the next sign-in or resume.
            return@LaunchedEffect
        }
        EditorReturn.arrived(trip, now)?.let { returnToEditor(it) }
    }
    // The way back lasts while the user is on Accounts: another tab, or another sync's editor, lets it go.
    LaunchedEffect(tab, editing) {
        if (editorTrip != null && !EditorReturn.stillWanted(tab == MainActivity.TAB_ACCOUNTS, editing != null)) dropTrip()
    }

    val newSync by newSyncRequests.collectAsState()
    LaunchedEffect(newSync) { if (newSync) { newSyncRequests.value = false; tab = MainActivity.TAB_SYNCS; startNewSync() } }

    // Link condiviso da un'altra app: apre l'editor con l'origine gia' impostata.
    val shared by sharedText.collectAsState()
    val shareScope = rememberCoroutineScope()
    LaunchedEffect(shared) {
        val sent = shared ?: return@LaunchedEffect
        sharedText.value = null
        // Handled in the screen's own scope: clearing the text changes this effect's key, which would
        // cancel it at its first suspension (the "link received" note, a setlist download).
        shareScope.launch {
            // Any app can share any text: its runs of spaces are cut before anything here looks for names in it, off this thread.
            val text = withContext(Dispatchers.Default) { com.xlollx.songport.sync.SongsInText.tidy(sent, Int.MAX_VALUE).text }
            // A universal link: its songs are in it. One goes where a song's link does, several to the page that lists them; an album or an artist is looked up.
            val own = com.xlollx.songport.sync.UniversalLink.IN_TEXT.findAll(text).mapNotNull { com.xlollx.songport.sync.UniversalLink.parse(it.groupValues[1]) }.filter { s -> s.items.any { it.title.isNotBlank() } }.toList()
            if (own.size == 1 && own[0].kind.isNotEmpty()) { sharedOne = own[0]; return@launch }
            if (own.size == 1 && own[0].single) {
                val i = own[0].items[0]
                val song = com.xlollx.songport.sync.CsvCodec.withStableId(com.xlollx.songport.sync.CsvCodec.credited(com.xlollx.songport.model.Track(id = "", title = i.title, artists = com.xlollx.songport.sync.CsvCodec.splitArtists(i.artist), isrc = i.isrc), i.artist))
                sharedSong = song
                sharedLink = text to com.xlollx.songport.sync.TrackLinks.Ref(com.xlollx.songport.ui.OWN + "trackhop", song.id)
                return@launch
            }
            if (own.any { it.kind.isEmpty() }) {
                val songs = own.filter { it.kind.isEmpty() }.flatMap { it.items }.filter { it.title.isNotBlank() && it.change >= 0 }.joinToString("\n") { if (it.artist.isBlank()) it.title else it.artist + " - " + it.title }
                withContext(Dispatchers.IO) { com.xlollx.songport.sync.LinkUpdates.read(com.xlollx.songport.platform.AndroidEnv.of(ctx), text) }?.let { sharedGot = it to songs; return@launch }
                com.xlollx.songport.ui.SongsInTextKept.open(songs)
                goTo(MainActivity.TAB_TOOLS)
                return@launch
            }
            val links = Regex("""https?://\S+|spotify:playlist:\S+""").findAll(text).map { it.value }.filter { PlaylistLinks.parse(it) != null }.distinct().toList()
            if (links.size >= 2) { compareLinks = links[0] to links[1]; goTo(MainActivity.TAB_DISCOVER); return@launch }
            if (links.isEmpty() && com.xlollx.songport.ui.SongsInTextKept.oneLink(text)) com.xlollx.songport.sync.PublicProfiles.parse(text)?.let { com.xlollx.songport.ui.ProfileAsked.ref.value = it; return@launch }
            // One link, and a service picked to open them on.
            val kept = com.xlollx.songport.ui.SongsInTextKept
            val again = openOnDone == sent; openOnDone = null
            if (!again && com.xlollx.songport.sync.OpenOn.takes(store.data, text, store.data.settings.openOn) &&
                !withContext(Dispatchers.Default) { kept.takes(text, playlist = links.isNotEmpty()) }
            ) { openingOn = text; return@launch }
            // A discussion, several songs' links or a text that names songs here and there: the page that lists them to go through.
            // One link with a title may be a playlist a web plugin opens: asked first, as its name reads like a song.
            val plugin = if (links.isEmpty() && kept.oneLink(text) && com.xlollx.songport.sync.TrackLinks.parse(text) == null) com.xlollx.songport.sync.LinkResolver.byPlugin(ctx, text) else null
            if (withContext(Dispatchers.Default) { kept.takes(text, playlist = links.isNotEmpty() || plugin != null) }) {
                com.xlollx.songport.ui.SongsInTextKept.open(text); goTo(MainActivity.TAB_TOOLS)
                return@launch
            }
            // A service this build cannot read (SoundCloud on Google Play, unless a plugin serves it) is
            // no link it can use; a SoundCloud short link is followed to its set first.
            val soundCloud = com.xlollx.songport.sync.SoundCloudPublic
            val ref = (PlaylistLinks.parse(text)
                ?: (if (com.xlollx.songport.providers.linkProvider(ctx, soundCloud.SERVICE) != null) soundCloud.pathFromLink(text)?.let { PlaylistLinks.Ref(soundCloud.SERVICE, it) } else null))
                ?.takeIf { com.xlollx.songport.providers.linkProvider(ctx, it.providerId) != null }
            val setlist = com.xlollx.songport.sync.SetlistImport.linkIn(text)
            val trackRef = if (ref == null && setlist == null) com.xlollx.songport.sync.TrackLinks.parse(text) else null
            // Several "Artist - Title" lines shared as text become a file playlist, like a setlist.
            val lines = if (ref == null && setlist == null && trackRef == null && text.lines().count { it.isNotBlank() } >= 2)
                withContext(Dispatchers.Default) { com.xlollx.songport.sync.PlaylistFiles.parseText(text) } else emptyList()
            if (trackRef != null) {
                sharedSong = null
                sharedLink = text to trackRef
            } else if (lines.size >= 2) {
                tab = MainActivity.TAB_SYNCS
                val name = ctx.getString(R.string.share_file_name) + " " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.ROOT).format(java.util.Date())
                val id = LocalFilesProvider.importTracks(ctx, name, lines)
                editing = newJob().copy(name = name, source = PlaylistRef(provider = LocalFilesProvider.id, playlistId = id, playlistName = id))
                snackbar.showSnackbar(ctx.getString(R.string.share_text_imported, lines.size, id))
            } else if (setlist != null) {
                // A concert setlist becomes a file playlist, the source of a new sync.
                tab = MainActivity.TAB_SYNCS
                try {
                    val s = com.xlollx.songport.sync.SetlistImport.fetch(com.xlollx.songport.platform.AndroidEnv.of(ctx), setlist)
                    val id = LocalFilesProvider.importTracks(ctx, s.name, s.tracks)
                    editing = newJob().copy(name = s.name, source = PlaylistRef(provider = LocalFilesProvider.id, playlistId = id, playlistName = id))
                    snackbar.showSnackbar(ctx.getString(R.string.setlist_imported, s.tracks.size))
                } catch (e: com.xlollx.songport.sync.SetlistImport.NoKey) {
                    // No key: setlist.fm's own site opens on the link where the build has it (GitHub, F-Droid; the store builds with a connector plugin).
                    val site = com.xlollx.songport.providers.BuiltIn.setlistSite(ctx, null, setlist)
                    if (site != null) ctx.startActivity(site.second) else snackbar.showSnackbar(e.userMessage(ctx))
                } catch (e: Exception) {
                    snackbar.showSnackbar(e.userMessage(ctx))
                }
            } else if (ref == null) {
                val byPlugin = plugin ?: com.xlollx.songport.sync.LinkResolver.byPlugin(ctx, text)
                val profile = if (byPlugin == null) withContext(Dispatchers.IO) { com.xlollx.songport.sync.PublicProfiles.find(text) } else null
                if (profile != null) com.xlollx.songport.ui.ProfileAsked.ref.value = profile
                else if (byPlugin == null) snackbar.showSnackbar(ctx.getString(R.string.share_invalid))
                else {
                    tab = MainActivity.TAB_SYNCS
                    editing = newJob().copy(source = PlaylistRef(provider = byPlugin.providerId, playlistId = byPlugin.playlistId, playlistName = ""))
                    snackbar.showSnackbar(ctx.getString(R.string.share_received))
                }
            } else {
                tab = MainActivity.TAB_SYNCS
                // Link di YouTube: se il Bridge e' collegato, la sync nasce gia' su quel connettore.
                val providerId = if (ref.providerId == YouTubeProvider.SERVICE &&
                    Providers.byId(YouTubeBridgeProvider.SERVICE)?.isConnected(ctx) == true
                ) YouTubeBridgeProvider.SERVICE else ref.providerId
                editing = newJob().copy(source = PlaylistRef(provider = providerId, playlistId = ref.playlistId, playlistName = ""))
                snackbar.showSnackbar(ctx.getString(R.string.share_received))
            }
        }
    }

    val message by messages.collectAsState()
    LaunchedEffect(message) { message?.let { if (it.isNotBlank()) snackbar.showSnackbar(it); messages.value = null } }
    // Esiti dei login che non tornano da un'Activity (flusso loopback di Google).
    val authMessage by AuthEvents.message.collectAsState()
    val authUrl by AuthEvents.actionUrl.collectAsState()
    LaunchedEffect(authMessage) {
        authMessage?.let { text ->
            val url = authUrl
            AuthEvents.consume()
            if (url == null) snackbar.showSnackbar(text)
            else if (snackbar.showSnackbar(text, actionLabel = ctx.getString(R.string.auth_open_console), duration = SnackbarDuration.Indefinite, withDismissAction = true) == SnackbarResult.ActionPerformed)
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
    val reviewAsked by com.xlollx.songport.ui.ReviewFocus.request.collectAsState()
    LaunchedEffect(reviewAsked) { reviewAsked?.let { unmatchedReport = it; com.xlollx.songport.ui.ReviewFocus.request.value = null } }
    // A setlist made on setlist.fm's own site in the app: its page (Discover › Setlists) shows it.
    LaunchedEffect(com.xlollx.songport.ui.SetlistsKept.showBrowsed) { if (com.xlollx.songport.ui.SetlistsKept.showBrowsed) goTo(MainActivity.TAB_DISCOVER) }
    val requestedTab by tabRequests.collectAsState()
    LaunchedEffect(requestedTab) {
        if (requestedTab >= 0) {
            // A widget, a notification or a shortcut asked for a tab: the pages left open over the tabs
            // (How to, the log, a tool…) would hide it, so they close. The sync editor, a multi sync's
            // and a setup guide would hide it too: they wait, with what was being typed, for Back.
            newSyncChooser = false
            // Il registro non e' piu' una scheda: la notifica lo apre sopra le Opzioni, da cui si raggiunge.
            if (requestedTab == MainActivity.TAB_LOG) { goTo(MainActivity.TAB_SETTINGS, typedOnly = true); logOpen = true } else goTo(requestedTab, typedOnly = true)
            tabRequests.value = -1
        }
    }

    // A tapped notice (or its entry in the bell): its tab, and on it the page it is about, in one go
    // (NotifRoutes). The pages left open over the tabs close first, as for a tab asked for above.
    val targetAsked by targetRequests.collectAsState()
    LaunchedEffect(targetAsked) {
        val t = com.xlollx.songport.notify.NotifTarget.parse(targetAsked ?: return@LaunchedEffect)
        targetRequests.value = null
        if (t == null) return@LaunchedEffect
        val r = com.xlollx.songport.NotifRoutes.resolve(t, store.data)
        if (r.update || r.link != null) { MainActivity.openOutside(ctx, r); return@LaunchedEffect }
        newSyncChooser = false
        goTo(if (r.tab >= 0) r.tab else tab, typedOnly = true)
        r.focusJob?.let { com.xlollx.songport.ui.JobFocus.request.value = it }
        r.review?.let { unmatchedReport = it }
        r.group?.let { nwayOpen = it }
        if (r.unplayable) unplayableProvider = r.unplayableProvider?.let { Providers.byId(it) }?.takeIf { it.detectsUnplayable && com.xlollx.songport.ui.Connections.isConnected(com.xlollx.songport.platform.AndroidEnv.of(ctx), it) }
            ?: Providers.connectors().firstOrNull { it.detectsUnplayable && com.xlollx.songport.ui.Connections.isConnected(com.xlollx.songport.platform.AndroidEnv.of(ctx), it) }
        r.wanted?.let { wantedAsked = it }
        if (r.playlistNews) newsAsked = true
        r.watchedFile?.let { filesOpen = true; if (it.isNotEmpty()) com.xlollx.songport.ui.FileUpdates.watched(ctx, it) }
        if (r.followed) followedAsked = true
        if (r.hopback) wrappedAsked = true
        r.connector?.let { com.xlollx.songport.ui.ConnectorFocus.request.value = it }
        if (r.log) logOpen = true
    }

    // The guided first sync: each step brings its screen (the Syncs tab, then a new sync's editor).
    val tourStep by com.xlollx.songport.ui.Tour.step.collectAsState()
    LaunchedEffect(tourStep) {
        when (tourStep?.let { com.xlollx.songport.ui.Tour.steps[it].target }) {
            com.xlollx.songport.ui.TourTarget.NEW_SYNC -> { howToOpen = false; tab = MainActivity.TAB_SYNCS }
            com.xlollx.songport.ui.TourTarget.EDITOR_SOURCE -> if (editing == null) editing = newJob()
            else -> {}
        }
    }

    if (!data.settings.onboardingDone) {
        // A fresh install has nothing new to hear about: the welcome marks the newest "What's new" as seen.
        val newest = com.xlollx.songport.ui.WhatsNew.newestVersion
        OnboardingScreen(
            onDone = { store.updateSettings { it.copy(onboardingDone = true, whatsNewSeen = newest) } },
            onTour = { store.updateSettings { it.copy(onboardingDone = true, whatsNewSeen = newest) }; com.xlollx.songport.ui.Tour.start() },
            // The welcome ends on the choice of the first service, the sheet "New sync" opens with nothing connected.
            onConnect = { store.updateSettings { it.copy(onboardingDone = true, whatsNewSeen = newest) }; tab = MainActivity.TAB_SYNCS; firstSheet = true },
            onRestore = { store.updateSettings { it.copy(onboardingDone = true, whatsNewSeen = newest) }; tab = MainActivity.TAB_SETTINGS; backupOpen = true },
        )
        return
    }
    sharedTrack?.let { (p, t) ->
        AddTrackDialog(p, t, onClose = { sharedTrack = null }) { messages.value = it }
    }
    openingOn?.let { text ->
        com.xlollx.songport.ui.OpenOnSheet(text, onClose = { openingOn = null }, onOther = { openingOn = null; openOnDone = text; sharedText.value = text })
    }
    sharedOne?.let { com.xlollx.songport.ui.GotOneSheet(it) { sharedOne = null } }
    sharedGot?.let { (got, songs) ->
        com.xlollx.songport.ui.GotListSheet(
            got, onLook = { sharedGot = null; com.xlollx.songport.ui.SongsInTextKept.open(songs); goTo(MainActivity.TAB_TOOLS) }.takeIf { songs.isNotBlank() },
            onMessage = { shareScope.launch { snackbar.showSnackbar(it) } }, onClose = { sharedGot = null },
        )
    }
    sharedLink?.let { (text, ref) ->
        com.xlollx.songport.ui.ShareTrackSheet(
            text = text, ref = ref,
            onClose = { sharedLink = null }, known = sharedSong?.let { "trackhop" to it },
            onAdd = { p, t -> sharedLink = null; sharedTrack = p to t },
            onMessage = { messages.value = it },
            // "Sync my Shazams": the editor opens on Shazam as the source.
            onNewSync = { sharedLink = null; tab = MainActivity.TAB_SYNCS; editing = newJob().copy(shazam = true) },
            onWhere = { t -> sharedLink = null; songAsked = t; goTo(MainActivity.TAB_TOOLS) },
        )
    }
    /** A service that needs no sign-in, added to Accounts if it is not there yet. */
    fun addOnce(p: MusicProvider) {
        if (p.serviceId !in store.data.settings.connectors) com.xlollx.songport.ui.addConnector(store, p, p.displayName)
    }
    if (firstSheet) com.xlollx.songport.ui.FirstSyncSheet(
        onDismiss = { firstSheet = false },
        onPick = { service ->
            firstSheet = false
            // The same connector Accounts → add makes; one already added and not signed in is reused.
            val p = Providers.connectors().firstOrNull { it.serviceId == service.serviceId && it.requiresAuth && !it.isConnected(ctx) }
                ?: Providers.byId(com.xlollx.songport.ui.addConnector(store, service, service.displayName).also { Scheduler.applyKeepAlive(ctx) }) ?: service
            firstSyncFor = p.id
            when {
                p.isConnected(ctx) -> { firstSyncFor = null; firstSyncReady = p.id }
                !p.isConfigured(ctx) && p.installUrl != null -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(p.installUrl))) }
                // No key for it in this build: the setup guide, then its card in Accounts to sign in.
                !p.isConfigured(ctx) && p.setupGuide != null -> { tab = MainActivity.TAB_ACCOUNTS; openKeyPage(p, onSheet = true) }
                else -> connectNow = p
            }
        },
        // The chooser on the servers; a file on the page where one is imported or pasted; the charts as the source of a new sync.
        onServer = { firstSheet = false; if (!anySignedIn()) firstSyncFor = ANY_SERVICE; tab = MainActivity.TAB_ACCOUNTS; addKind = com.xlollx.songport.providers.ServiceCatalog.Category.SERVER.key; addConnector = true },
        onFile = { firstSheet = false; addOnce(LocalFilesProvider); filesAsked = com.xlollx.songport.ui.FilesStart.OPEN; tab = MainActivity.TAB_TOOLS },
        onCharts = {
            firstSheet = false
            addOnce(com.xlollx.songport.providers.ChartsProvider)
            tab = MainActivity.TAB_SYNCS
            editing = newJob().copy(source = PlaylistRef(provider = com.xlollx.songport.providers.ChartsProvider.id))
        },
        onSeeAll = { firstSheet = false; if (!anySignedIn()) firstSyncFor = ANY_SERVICE; tab = MainActivity.TAB_ACCOUNTS; addKind = null; addConnector = true },
    )
    connectNow?.let { p ->
        com.xlollx.songport.ui.ConnectDialog(p, onDismiss = { connectNow = null }, onOwnKey = { connectNow = null; tab = MainActivity.TAB_ACCOUNTS; openKeyPage(p) }) {
            connectNow = null
            com.xlollx.songport.auth.AuthFlow.start(ctx, p)
        }
    }
    firstSyncReady?.let { id ->
        val p = Providers.byId(id)
        SheetDialog(
            onDismissRequest = { firstSyncReady = null },
            title = { Text(stringResource(R.string.first_sync_ready_title)) }, card = false,
            intro = stringResource(R.string.first_sync_ready_body, p?.label(ctx) ?: id),
            text = {
                // The first service, alone: what it can do by itself, before a sync between two.
                val alone = p?.takeIf { com.xlollx.songport.ui.ServiceIdeas.connected(ctx).singleOrNull()?.id == it.id }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (alone != null) com.xlollx.songport.ui.ServiceIdeasCard(alone) { firstSyncReady = null; openIdea(it) }
                }
            },
            confirmButton = {
                MainButton(onClick = {
                    firstSyncReady = null
                    tab = MainActivity.TAB_SYNCS
                    editing = newJob().copy(source = PlaylistRef(provider = id))
                }) { Text(stringResource(R.string.first_sync_create)) }
            },
            dismissButton = { QuietButton(onClick = { firstSyncReady = null }) { Text(stringResource(R.string.support_prompt_later)) } },
        )
    }
    // One screen on top of the tabs at a time, in this order of precedence. The key names which
    // one is open, so switching animates and the predictive-back preview knows what to move.
    val preview = previewJob
    val matchesOf = matchesJob
    val wizard = wizardFor
    val unmatched = unmatchedReport
    val manage = manageProvider
    val scan = scanProvider
    val unplayable = unplayableProvider
    val current = editing
    val targetOf = targetJob
    val targetProvider = targetOf?.let { Providers.byId(it.target.provider) }
    val targetId = targetOf?.target?.playlistId
    val open = openPages()
    val order = com.xlollx.songport.ui.PageOrder.next(pageOrder, open.kinds)
    androidx.compose.runtime.SideEffect { if (pageOrder != order) pageOrder = order }
    val top = order.lastOrNull()
    val overlay: String? = top?.let { open.key(it) }
    // "What's new" after an update that brings something new: once the tabs are on screen, with no
    // page, sheet, dialog or tour step over them; then never again for that release, however it is closed.
    val whatsNew = when {
        // Asked for (Settings › About): the last few 1.x releases, each under its name, as a short changelog.
        whatsNewAsked -> com.xlollx.songport.ui.WhatsNew.releases.take(com.xlollx.songport.ui.WhatsNew.MAX_SHOWN)
        overlay == null && tourStep == null && !firstSheet && sharedLink == null && openingOn == null && sharedOne == null && sharedGot == null && sharedTrack == null &&
            connectNow == null && firstSyncReady == null -> com.xlollx.songport.ui.WhatsNew.due(data.settings)
        else -> emptyList()
    }
    if (whatsNew.isNotEmpty()) com.xlollx.songport.ui.WhatsNewSheet(whatsNew) {
        whatsNewAsked = false
        val newest = com.xlollx.songport.ui.WhatsNew.newestVersion
        if (com.xlollx.songport.ui.WhatsNew.compareVersions(store.data.settings.whatsNewSeen, newest) < 0) {
            store.updateSettings { it.copy(whatsNewSeen = newest) }
        }
    }
    // The review prompt (Google Play build), when armed above: asked only at a calm moment (ReviewPolicy.calm), back on
    // the Syncs tab with no page, sheet, dialog or first-run step over it, nothing running, nobody ticking syncs, and the
    // screen still for a few seconds. Coming back to the app counts (resumes). Whether it is due is checked as it is asked.
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val reviewCalm = com.xlollx.songport.update.ReviewPolicy.calm(com.xlollx.songport.update.ReviewPolicy.Moment(
        onSyncsTab = tab == MainActivity.TAB_SYNCS,
        pageOpen = overlay != null,
        sheetOpen = whatsNew.isNotEmpty() || notifyAsked || newSyncChooser || alexaShortcut || sharedLink != null || openingOn != null || sharedOne != null || sharedGot != null || sharedTrack != null,
        covered = !windowFocused,
        syncRunning = syncsRunning,
        firstRun = tourStep != null || firstSheet || connectNow != null || firstSyncFor != null || firstSyncReady != null,
        selecting = syncSelecting.value || syncSelection.value.isNotEmpty(),
    ))
    // The first run that went well is over: may Trackhop post notifications, and why. At a calm moment too, a little
    // before the review prompt's, which waits while this is open. Looked at for each run's report too: a run with nothing
    // to do can begin and end between two frames, and the screen never saw it running.
    LaunchedEffect(reviewCalm, resumes, data.reports.firstOrNull()?.id) {
        if (!reviewCalm) return@LaunchedEffect
        kotlinx.coroutines.delay(com.xlollx.songport.notify.NotificationAskRules.SETTLE_MS)
        if (NotificationAsk.afterRunDue(ctx, store.data)) notifyAsked = true
    }
    if (notifyAsked) SheetDialog(
        onDismissRequest = { notifyAsked = false; NotificationAsk.afterRunAnswered(ctx, yes = false) },
        title = { Text(stringResource(R.string.settings_section_notifications)) },
        text = { Text(stringResource(R.string.notif_ask_why)) },
        confirmButton = {
            MainButton(onClick = { notifyAsked = false; NotificationAsk.afterRunAnswered(ctx, yes = true) }) { Text(stringResource(R.string.bell_turn_on)) }
        },
        dismissButton = {
            QuietButton(onClick = { notifyAsked = false; NotificationAsk.afterRunAnswered(ctx, yes = false) }) { Text(stringResource(R.string.support_prompt_later)) }
        },
    )
    val reviewCalmNow = androidx.compose.runtime.rememberUpdatedState(reviewCalm)
    LaunchedEffect(reviewArmed, reviewCalm, resumes) {
        if (!reviewArmed || !reviewCalm) return@LaunchedEffect
        kotlinx.coroutines.delay(com.xlollx.songport.update.ReviewPolicy.SETTLE_MS)
        val activity = ctx as? androidx.activity.ComponentActivity ?: return@LaunchedEffect
        if (!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@LaunchedEffect
        reviewArmed = false
        com.xlollx.songport.update.StoreReview.afterSyncs(activity, store.data) { reviewCalmNow.value && activity.hasWindowFocus() }
    }
    if (overlay != null) {
        // The tabs' Scaffold (and its snackbar host) is not composed under a full-screen page: its
        // messages ("Link received: choose where to sync it.") show here, above the page's own bottom bar.
        // In a wide window a page is a readable column in the middle; with the keyboard open it ends
        // above it, so the field being typed in scrolls into view.
        Box(Modifier.fillMaxSize().imePadding()) {
        // The page the key above names, chosen here and not inside the frame it is drawn in: one that fades out stays itself
        // (BackAwareScreen). So what tells which page it is, and of what, is read here, into values.
        val unplayableList = unplayablePlaylist
        val groupEdited = nwayEdit
        val groupEditedAt = nwayAt
        val groupOpen = nwayOpen
        // Under the page's own name: Compose keeps one object for a lambda written in one place and changes it, so that two
        // pages of a kind (a review, then another's) would be one, and the one going out be drawn as the one coming in.
        val page: @Composable () -> Unit = androidx.compose.runtime.key(overlay) { when {
                top == com.xlollx.songport.ui.Page.PREVIEW && preview != null -> ({ PreviewScreen(preview, onClose = { previewJob = null }) { j -> Scheduler.runNow(ctx, j.id); previewJob = null } })
                top == com.xlollx.songport.ui.Page.MATCHES && matchesOf != null -> ({ com.xlollx.songport.ui.MatchViewScreen(matchesOf, onClose = { matchesJob = null }) })
                top == com.xlollx.songport.ui.Page.TARGET && targetOf != null && targetProvider != null && targetId != null -> ({ com.xlollx.songport.ui.PlaylistTracksScreen(
                    targetProvider, com.xlollx.songport.model.Playlist(targetId, targetOf.target.playlistName),
                    onClose = { targetJob = null }, onChanged = {},
                ) })
                top == com.xlollx.songport.ui.Page.WIZARD && wizard != null -> ({ SetupWizardScreen(wizard, onUseRoute = { service ->
                    // The key page's other route ("Spotify (web)"): its sign-in, as Accounts › + starts it,
                    // on an account of it not signed in yet, or a new one; nothing where one is signed in already.
                    wizardFor = null
                    goTo(MainActivity.TAB_ACCOUNTS)
                    val mine = Providers.connectors().filter { it.serviceId == service.serviceId }
                    if (mine.none { it.isConnected(ctx) }) {
                        connectNow = mine.firstOrNull { it.requiresAuth }
                            ?: Providers.byId(com.xlollx.songport.ui.addConnector(store, service, service.displayName).also { Scheduler.applyKeepAlive(ctx) }) ?: service
                    }
                }, onOther = {
                    wizardFor = null; firstSyncFor = null
                    // On the way from the editor, another service for the same sync: the services, not the first sheet, which begins a new one.
                    if (editorTrip != null) { addKind = null; addConnector = true } else firstSheet = true
                }, onLeave = ::leaveKey) { wizardFor = null } })
                top == com.xlollx.songport.ui.Page.REVIEW && unmatched != null -> ({ UnmatchedScreen(unmatched, onAllToFix = { matchesAsked = true; goTo(MainActivity.TAB_TOOLS) }, onWanted = { wantedAsked = it; goTo(MainActivity.TAB_TOOLS) }) { unmatchedReport = null } })
                top == com.xlollx.songport.ui.Page.FILES -> ({ FilesScreen(onClose = { filesOpen = false }, onSendTo = { id, name ->
                    filesOpen = false
                    sendToService(id, name)
                }, onSyncStarted = { filesOpen = false; goTo(MainActivity.TAB_SYNCS) }) })
                top == com.xlollx.songport.ui.Page.LOG -> ({ LogScreen(data, onClose = { logOpen = false }) { unmatchedReport = it } })
                top == com.xlollx.songport.ui.Page.HOW_TO -> ({ com.xlollx.songport.ui.HowToScreen(onClose = { howToOpen = false }) {
                    com.xlollx.songport.ui.TourOffer { com.xlollx.songport.ui.Tour.start() }
                } })
                top == com.xlollx.songport.ui.Page.MANAGE && manage != null -> ({ PlaylistsScreen(manage) { manageProvider = null } })
                top == com.xlollx.songport.ui.Page.SCAN && scan != null -> ({ LibraryScanScreen(scan) { scanProvider = null } })
                top == com.xlollx.songport.ui.Page.UNPLAYABLE && unplayable != null -> ({ UnplayableScreen(unplayable, unplayableList) { unplayableProvider = null; unplayablePlaylist = null } })
                top == com.xlollx.songport.ui.Page.TRANSFER -> ({
                    val shut = { transferOpen = false; profileOf = null }
                    TransferScreen(onClose = shut, onDone = { shut(); goTo(MainActivity.TAB_SYNCS) }, profile = remember(profileOf) { profileOf?.let { com.xlollx.songport.sync.PublicProfiles.Ref(it.substringBefore(':'), it.substringAfter(':')) } })
                })
                top == com.xlollx.songport.ui.Page.STATS -> ({ com.xlollx.songport.ui.StatsScreen(data, onClose = { statsOpen = false }) })
                top == com.xlollx.songport.ui.Page.BACKUP -> ({ com.xlollx.songport.ui.BackupScreen(onClose = { backupOpen = false }) })
                top == com.xlollx.songport.ui.Page.CONNECTIONS -> ({ com.xlollx.songport.ui.ConnectionsScreen(onClose = { connectionsOpen = false }) })
                top == com.xlollx.songport.ui.Page.SHARED -> ({ com.xlollx.songport.ui.SharedScreen(onClose = { sharedOpen = false }) })
                top == com.xlollx.songport.ui.Page.GROUP_EDIT && groupEdited != null -> ({ com.xlollx.songport.ui.NwayEditorScreen(
                    groupId = groupEdited, open = groupEditedAt,
                    onClose = { nwayEdit = null; nwayAt = null }, onDone = { nwayEdit = null; nwayAt = null; if (nwayOpen == null) tab = MainActivity.TAB_SYNCS },
                ) })
                top == com.xlollx.songport.ui.Page.GROUP && groupOpen != null -> ({ com.xlollx.songport.ui.NwayGroupScreen(
                    groupOpen, onClose = { nwayOpen = null }, onReview = { unmatchedReport = it }, onPreview = { previewJob = it },
                    onAccounts = { goTo(MainActivity.TAB_ACCOUNTS) }, onOpenLog = { logOpen = true },
                    onEdit = { nwayAt = null; nwayEdit = groupOpen },
                    onEditAt = { at -> nwayAt = at; nwayEdit = groupOpen },
                ) })
                top == com.xlollx.songport.ui.Page.TIPS -> ({ com.xlollx.songport.ui.TipsScreen(data, onClose = { tipsOpen = false }, onOpenAutomation = {
                    focusAutomation = true; goTo(MainActivity.TAB_SETTINGS)
                }) })
                top == com.xlollx.songport.ui.Page.EDITOR && current != null -> ({
                    val classic: @Composable (com.xlollx.songport.ui.NewSyncKinds?) -> Unit = { kinds ->
                        SyncEditorScreen(
                            job = current,
                            onCancel = { editing = null },
                            // To Accounts, with the service grid open or the service picked in the editor's own chooser. The
                            // editor goes with all it holds (KeptForTrip) and is back when the service is signed in.
                            onConnectService = { side -> leaveForAccounts(current, side, null) },
                            onAddService = { service, side -> leaveForAccounts(current, side, service.id) },
                            arrival = editorArrival, onArrivalTaken = { editorArrival = null },
                            twinName = editingTwinId?.let { store.job(it) }?.takeIf { it.linkedJobId == current.id }?.name,
                            kinds = kinds,
                            onSave = { job, reverse ->
                                val previous = store.job(job.id)
                                saveJob(job)
                                if (reverse != null) {
                                    saveJob(reverse)
                                } else previous?.linkedJobId?.let { old ->
                                    // Bidirezionale disattivato: la gemella non ha piu' senso.
                                    store.deleteJob(old); Scheduler.cancel(ctx, old)
                                }
                                editing = null
                                // A sync just made: what its first run would do, before it does it. Not a
                                // radio sync: its source fills while it listens, there is nothing to show yet.
                                if (previous == null && job.radio == null) previewJob = job
                            },
                        )
                    }
                    // A new sync: one page for both kinds. A saved one stays the kind it is, with no switch.
                    val editor: @Composable () -> Unit = {
                        if (current.name.isEmpty() && com.xlollx.songport.Features.v2(data.settings)) com.xlollx.songport.ui.NewSyncScreen(
                            startMulti = newMulti == current.id, onClose = { editing = null }, onDone = { editing = null; tab = MainActivity.TAB_SYNCS },
                        ) { classic(it) }
                        else classic(null)
                    }
                    // What the editor holds is kept for a trip to Accounts, each sync's in a place of its own in tabStates.
                    com.xlollx.songport.ui.KeptForTrip(tabStates, EditorReturn.holderKey(current), { editorTrip != null || ways.any { it.pages.editing?.id == current.id } }, editor)
                })
                else -> ({})
        } }
        // Left by a link, a page keeps where it was scrolled to and what was open in it for Back.
        val kept: @Composable () -> Unit = androidx.compose.runtime.key(overlay) { { com.xlollx.songport.ui.KeptForTrip(tabStates, PAGE_STATE + overlay, { ways.any { it.top == overlay } }, page) } }
        ReadableWidth { BackAwareScreen(overlay, kept) }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
        }
        return
    }

    val haze = remember { HazeState() }
    var barHeightPx by remember { mutableIntStateOf(0) }

    val tabs = listOf(
        Triple(R.string.tab_syncs, Icons.Filled.Sync, MainActivity.TAB_SYNCS),
        Triple(R.string.tab_accounts, Icons.Filled.AccountCircle, MainActivity.TAB_ACCOUNTS),
        Triple(R.string.tab_discover, Icons.Filled.AutoAwesome, MainActivity.TAB_DISCOVER),
        Triple(R.string.tab_tools, Icons.Filled.Build, MainActivity.TAB_TOOLS),
        Triple(R.string.tab_settings, Icons.Filled.Settings, MainActivity.TAB_SETTINGS),
    )

    val layout = LocalWindowLayout.current
    // At a large font size the five labels no longer fit side by side: only the
    // selected tab keeps its label, the others are their icon (still read out by name).
    val bigText = LocalDensity.current.fontScale > 1.3f
    val tabModifier: (Int) -> Modifier = { index ->
        if (index == MainActivity.TAB_ACCOUNTS) Modifier.tourTarget(com.xlollx.songport.ui.TourTarget.ACCOUNTS_TAB) else Modifier
    }
    // Tapping Discover again while a card is open goes back to the list of cards.
    val onTab: (Int) -> Unit = { index -> if (tab == index && index == MainActivity.TAB_DISCOVER) discoverHome++; if (index != tab) forgetWays(); tab = index }

    Row(Modifier.fillMaxSize()) {
    // Wider than a phone, or a phone on its side: the tabs stand at the side and leave the height to the content.
    if (layout.rail) {
        // The tab's main action at the head of the rail, as Material places it beside a rail: floating
        // over the list it covered a card's buttons on a phone on its side (1.17 report).
        NavigationRail(
            containerColor = MaterialTheme.colorScheme.surface,
            header = {
                when (tab) {
                    MainActivity.TAB_SYNCS -> FloatingActionButton(
                        onClick = { startNewSync(ask = true) },
                        modifier = Modifier.tourTarget(com.xlollx.songport.ui.TourTarget.NEW_SYNC),
                    ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.new_sync)) }
                    MainActivity.TAB_ACCOUNTS -> FloatingActionButton(onClick = { addConnector = true }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.connector_add))
                    }
                }
            },
        ) {
            // On a phone on its side with a large font the five tabs are taller than the screen: they scroll.
            Column(
                Modifier.fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                tabs.forEach { (label, icon, index) ->
                    val name = stringResource(label)
                    NavigationRailItem(
                        modifier = tabModifier(index),
                        selected = tab == index,
                        onClick = { onTab(index) },
                        icon = { Icon(icon, contentDescription = if (bigText) name else null) },
                        label = { TabLabel(name) },
                        alwaysShowLabel = !bigText,
                    )
                }
            }
        }
        VerticalDivider(thickness = Dp.Hairline, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
    // Back from Accounts, on the way to connect a service for the editor: to the editor, as it was left. Composed before
    // the tabs' own, which are asked first (a dialog, the keyboard, a selection).
    // On a tab a link led to: Back opens the pages the link was in. A tool or a Discover card the link opened does the same as it closes.
    androidx.activity.compose.BackHandler(enabled = ways.lastOrNull()?.to == tab) { goBack() }
    val toolLeft: () -> Unit = { if (ways.lastOrNull()?.to == tab) goBack() }
    androidx.activity.compose.BackHandler(enabled = editorTrip != null) { returnToEditor(null) }
    // A phone on its side: on Syncs the bar slides away as the cards scroll, so two of them fit one above the other.
    // On a tab's own page too (the Syncs search field, a tool's field): Back first closes the keyboard.
    com.xlollx.songport.ui.ImeBackHandler()
    val barScroll = androidx.compose.material3.TopAppBarDefaults.enterAlwaysScrollBehavior()
    val barSlides = layout.short && tab == MainActivity.TAB_SYNCS
    androidx.compose.runtime.LaunchedEffect(barSlides) { if (!barSlides) barScroll.state.heightOffset = 0f }
    // The sync list's search: behind a magnifier on its status line, or in the bar's one row on a low window.
    val searchField: @Composable (Modifier) -> Unit = { m ->
        // As many as the list shows as syncs (a multi sync once), the number of its "1 of N syncs" line.
        val listed = androidx.compose.runtime.remember(data) { com.xlollx.songport.ui.NwayUi.listedSyncs(data).size }
        com.xlollx.songport.ui.SyncSearchField(syncFilter.value, listed, m.widthIn(max = 520.dp).fillMaxWidth()) { f ->
            // The preview code (see PreviewCode) turns the 1.18 preview on and is not kept as a search.
            if (!BuildConfig.V2 && com.xlollx.songport.PreviewCode.matches(f.query)) {
                store.updateSettings { it.copy(preview2 = true) }
                android.widget.Toast.makeText(ctx, ctx.getString(R.string.settings_preview2) + " ✓", android.widget.Toast.LENGTH_SHORT).show()
                syncFilter.value = f.copy(query = "")
            } else syncFilter.value = f
        }
    }
    // "Sync all", put in the header by the sync list (it knows what runs).
    val syncsHeaderAction = remember { androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null) }
    // Whether the sync list is at its top: "New sync" is extended there, round while it scrolls.
    val syncsAtTop = remember { androidx.compose.runtime.mutableStateOf(true) }
    Scaffold(
        modifier = Modifier.weight(1f).then(if (barSlides) Modifier.nestedScroll(barScroll.nestedScrollConnection) else Modifier),
        topBar = {
            // An open tool shows its own bar with the way back: no tab header above it.
            if (!(tab == MainActivity.TAB_TOOLS && toolSubpage) && !(tab == MainActivity.TAB_DISCOVER && discoverSubpage)) {
                val label = tabs.firstOrNull { it.third == tab }?.first ?: R.string.app_name
                val onSyncs = tab == MainActivity.TAB_SYNCS
                // Syncs: the mark, then the search of the list from one sync on (it used to wait for five; also while
                // the crowded-schedule card's "Show them" is on, as the chips), in the width the buttons leave.
                val finder = onSyncs && data.syncs.isNotEmpty()
                // A tall window: the previews' header, the large "Syncs" title with Sync all, the bell and the cup; the search
                // is on the status line under it. A low one (a phone on its side): the mark, the search, the buttons, in one row.
                val largeHeader = onSyncs && !layout.short
                Column {
                AppTopBar(
                    if (onSyncs && !largeHeader) "" else stringResource(label), scrollBehavior = if (barSlides) barScroll else null, large = true,
                    // Clear: the page's glow goes on behind the bar, with no edge under it.
                    containerColor = Color.Transparent,
                    // No wider than reads well in a wide window; in a narrow one it is what gives way.
                    beside = if (finder && !largeHeader) ({ Box(Modifier.weight(1f).padding(end = 4.dp)) { searchField(Modifier) } }) else null,
                ) {
                    // What the parts of a sync card and of an account card mean: one "?" for each list.
                    when (tab) {
                        MainActivity.TAB_SYNCS -> {
                            syncsHeaderAction.value?.invoke()
                            // Round buttons, 48dp each at any width and font size: the bell (the notices, and the update's
                            // arrow on it whenever there is one: 2.2), then the cup. The cards' "?" lives beside Sync all, in the list (owner, 12/11).
                            com.xlollx.songport.ui.NotificationBell { targetRequests.value = it }
                            com.xlollx.songport.ui.SupportButton()
                        }
                        MainActivity.TAB_ACCOUNTS -> {
                            val topics = listOfNotNull(
                                Helps.connectors, Helps.tags, Helps.disconnect, Helps.removeAccount, Helps.test,
                                Helps.extraActions.takeIf { BridgePlugin.builtIn },
                            )
                            com.xlollx.songport.ui.HelpButton(*topics.toTypedArray(), label = stringResource(R.string.tab_accounts))
                        }
                    }
                }
                }
            }
        },
        // While syncs are selected their action bar sits where the snackbar would go: the snackbar goes above it
        // (96 dp: the bar's labels can take two lines).
        snackbarHost = { SnackbarHost(snackbar, if (tab == MainActivity.TAB_SYNCS && syncSelection.value.isNotEmpty()) Modifier.padding(bottom = 96.dp) else Modifier) },
        bottomBar = {
            // Glass: the bar is translucent and blurs the content scrolling under it (Android 12+;
            // older phones get a plain translucent surface).
            if (!layout.rail) com.xlollx.songport.ui.ThemedTabBar(
                tabs, tab, onTab, tabModifier, bigText, haze,
                Modifier.onSizeChanged { barHeightPx = it.height },
            )
        },
        floatingActionButton = {
            // With the rail the action heads the rail instead.
            if (!layout.rail) when (tab) {
                // In the style's fill; extended at the list's top, a round "+" while it scrolls.
                MainActivity.TAB_SYNCS -> if (syncSelection.value.isEmpty() && !syncSelecting.value) com.xlollx.songport.ui.ThemedNewSyncButton(
                    expanded = syncsAtTop.value, label = stringResource(R.string.new_sync),
                    modifier = Modifier.tourTarget(com.xlollx.songport.ui.TourTarget.NEW_SYNC),
                ) { startNewSync(ask = true) }
                MainActivity.TAB_ACCOUNTS -> ExtendedFloatingActionButton(
                    onClick = { addConnector = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.connector_add)) },
                    text = { Text(stringResource(R.string.connector_add)) },
                )
            }
        },
    ) { padding ->
        // With the rail there is no bar to scroll under: the lists end above the system's own bar instead.
        val barInset = if (layout.rail) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            else with(LocalDensity.current) { barHeightPx.toDp() }
        // Only the top inset: the content runs under the glass bar, and each screen pads its own list by LocalBottomBarInset.
        CompositionLocalProvider(LocalBottomBarInset provides barInset) {
            // With the keyboard open the tab ends above it, so the field being typed in scrolls into view.
            // Not the sync list: its search field is at the top, and the cards go on under the keyboard
            // as they do under the glass bar (the list pads its own end to clear it).
            // The style's page behind the bar and the content (brushed metal, grooves, the face).
            Box(Modifier.fillMaxSize().themePage().hazeSource(state = haze).padding(top = padding.calculateTopPadding()).then(if (tab == MainActivity.TAB_SYNCS) Modifier else Modifier.imePadding())) {
            // A readable column in the middle of a wide window; the sync cards get room for two columns.
            Column(Modifier.fillMaxSize()) {
            // No internet: a slim line at the top of the other tabs (the Syncs tab says it in its status line).
            com.xlollx.songport.ui.OfflineBanner(!online && (tab != MainActivity.TAB_SYNCS || data.syncs.isEmpty()))
            Box(Modifier.weight(1f)) {
            TabContent(tab) { shown -> ReadableWidth(max = layout.maxContentWidth(twoColumns = shown == MainActivity.TAB_SYNCS)) { tabStates.SaveableStateProvider(shown) { when (shown) {
                MainActivity.TAB_SYNCS -> SyncsScreen(
                    data = data,
                    snackbar = snackbar,
                    // The "↔" half of a two-way pair is edited through its original: one set of settings for both.
                    onEdit = { j ->
                        // A shared playlist's syncs are changed from their group's page.
                        val gid = com.xlollx.songport.shared.SharedGroups.sharedSide(j)
                        // A group of the user's own playlists has its page; a shared playlist, its group's.
                        // A multi sync: its editor (its page is a tap on its card away).
                        if (gid != null && store.data.groups.any { it.id == gid && com.xlollx.songport.shared.Nway.isGroup(it) }) nwayEdit = gid
                        else if (gid != null) com.xlollx.songport.ui.SharedUi.request.value = com.xlollx.songport.ui.SharedUi.Request.Open(gid)
                        else {
                            val original = twinOriginal(j, store.data.jobs)
                            editingTwinId = if (original != null) j.id else null
                            editing = original ?: j
                        }
                    },
                    onPreview = { previewJob = it },
                    // On or off from the card's menu: the same flag as the editor's "Enabled", saved the same
                    // way. A two-way pair shares it (as since 1.2.7), so both halves follow.
                    onToggleEnabled = { j ->
                        val on = !j.enabled
                        store.data.jobs.filter { it.id == j.id || it.id == j.linkedJobId || it.linkedJobId == j.id }
                            .forEach { saveJob(it.copy(enabled = on)) }
                        val msg = ctx.getString(if (on) R.string.sync_enabled_snack else R.string.sync_disabled_snack)
                        snackScope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) }
                    },
                    onRun = { runOrWait(it.id, it.name) },
                    onRunAll = { runOrWait(SyncWorker.ALL, null) },
                    onDelete = { j ->
                        store.deleteJob(j.id); Scheduler.cancel(ctx, j.id)
                        j.linkedJobId?.let { l -> store.deleteJob(l); Scheduler.cancel(ctx, l) }
                    },
                    // Only the empty tab's "Connect a service" (nothing is connected then): the same few services as "New sync"
                    // and the end of the welcome pages offer, not the whole catalogue of Accounts (which is "See all services" there).
                    onGoToAccounts = { firstSheet = true },
                    // A key begun and left midway: its page, on the step where it was.
                    onContinueKey = { service -> Providers.byId(service)?.let { p -> if (data.syncs.isEmpty()) firstSyncFor = p.id; openKeyPage(p) } },
                    onReview = { unmatchedReport = it },
                    onOpenTarget = { targetJob = it },
                    onStats = { statsOpen = true },
                    onOpenLog = { logOpen = true },
                    // Offered on the empty tab until the tour has been taken or skipped once.
                    onTour = if (!data.settings.tourDone) ({ com.xlollx.songport.ui.Tour.start() }) else null,
                    onIdea = { openIdea(it) },
                    // Opening the page counts as seen: the pill does not come back.
                    onTips = { store.updateSettings { it.copy(tipsPillDismissed = true) }; tipsOpen = true },
                    filterState = syncFilter,
                    selectionState = syncSelection,
                    selectModeState = syncSelecting,
                    onMessage = { msg -> snackScope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } },
                    onOpenGroup = { nwayOpen = it },
                    headerAction = syncsHeaderAction,
                    atTop = syncsAtTop,
                    searchField = if (data.syncs.isNotEmpty()) searchField else null,
                    searchInBar = layout.short,
                )
                MainActivity.TAB_ACCOUNTS -> AccountsScreen(snackbar, addConnector, { addConnector = it; addKind = null }, { openKeyPage(it) }, onManageFiles = { filesOpen = true }, onSendTo = sendToService,
                    onFilesInTools = { filesAsked = it; tab = MainActivity.TAB_TOOLS },
                    pendingAdd = addService, onPendingAddTaken = { addService = null }, onPendingAddLeft = { returnToEditor(null) },
                    addKind = com.xlollx.songport.providers.ServiceCatalog.Category.of(addKind))
                MainActivity.TAB_DISCOVER -> com.xlollx.songport.ui.DiscoverScreen(
                    snackbar, compareLinks = compareLinks, onCompareClosed = { compareLinks = null }, onSubpage = { discoverSubpage = it }, onLeft = toolLeft, homeRequests = discoverHome,
                    onGoToAccounts = { tab = MainActivity.TAB_ACCOUNTS }, onBackup = { backupOpen = true },
                    openWrapped = wrappedAsked, onWrappedOpened = { wrappedAsked = false },
                    openFollowed = followedAsked, onFollowedOpened = { followedAsked = false },
                    onSetUpAi = { aiSetupAsked = true; tab = MainActivity.TAB_TOOLS },
                    // "Make a shared playlist": the songs in common, as a file playlist, the source of a new sync.
                    onNewSyncFromFile = { name, id ->
                        tab = MainActivity.TAB_SYNCS
                        editing = newJob().copy(name = name, source = PlaylistRef(provider = LocalFilesProvider.id, playlistId = id, playlistName = id))
                        snackScope.launch { snackbar.showSnackbar(ctx.getString(R.string.discover_compat_shared_made)) }
                    },
                    onNewSync = { setUp ->
                        tab = MainActivity.TAB_SYNCS
                        editing = newJob().setUp()
                    },
                    onReview = { unmatchedReport = it },
                )
                MainActivity.TAB_TOOLS -> ToolsScreen(snackbar, onLeft = toolLeft, onManageFiles = { filesOpen = true }, onSendTo = sendToService, onTransfer = { transferOpen = true }, onSyncStarted = { tab = MainActivity.TAB_SYNCS }, onGoToSyncs = { tab = MainActivity.TAB_SYNCS }, onManage = { manageProvider = it }, onScan = { scanProvider = it }, onUnplayable = { unplayablePlaylist = null; unplayableProvider = it }, openRecipe = recipeAsked, onRecipeOpened = { recipeAsked = null }, openFinder = songAsked, onFinderOpened = { songAsked = null }, onReplaceGone = { p, id -> unplayablePlaylist = id; unplayableProvider = p }, onSubpage = { toolSubpage = it }, onGoToAccounts = { tab = MainActivity.TAB_ACCOUNTS }, onStats = { statsOpen = true }, onBackup = { backupOpen = true }, openDedupe = dedupeFor, onDedupeOpened = { dedupeFor = null }, openAiSetup = aiSetupAsked, onAiSetupOpened = { aiSetupAsked = false }, onReview = { unmatchedReport = it }, openMatches = matchesAsked, onMatchesOpened = { matchesAsked = false }, openFiles = filesAsked, onFilesOpened = { filesAsked = null }, openWanted = wantedAsked, onWantedOpened = { wantedAsked = null }, openNews = newsAsked, onNewsOpened = { newsAsked = false },
                    onNewSync = { setUp -> tab = MainActivity.TAB_SYNCS; editing = newJob().setUp() })
                else -> SettingsScreen(data, store, snackbar, onSetup = { openKeyPage(it) }, onOpenLog = { logOpen = true }, onHowTo = { howToOpen = true }, onBackup = { backupOpen = true }, onConnections = { connectionsOpen = true }, onWhatsNew = { whatsNewAsked = true },
                    onTips = { tipsOpen = true }, focusAutomation = focusAutomation, onAutomationFocused = { focusAutomation = false })
            } } } }
            }
            }
            }
        }
    }
    }
}

/**
 * A tab's name under its icon, or beside it. Five tabs leave a long word ("Einstellungen") little room: it
 * shrinks to fit. Where not even its smallest size fits (large text), the icon stays alone and the name is
 * only read out: never a piece of a word. [before]: the space to the icon at its side, gone with the name.
 */
@Composable
internal fun TabLabel(name: String, before: Dp = 0.dp) {
    // Its letters no farther apart than they are wide: the room goes to the name.
    val style = androidx.compose.material3.LocalTextStyle.current.copy(letterSpacing = 0.sp)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val smallest = remember(name, style, measurer) { measurer.measure(name, style.copy(fontSize = TAB_LABEL_MIN), softWrap = false, maxLines = 1).size.width }
    var fits by remember { mutableStateOf(true) }
    Box(
        Modifier.testTag(TAB_NAME_TAG).layout { label, room ->
            fits = smallest + before.roundToPx() <= room.maxWidth
            val placed = label.measure(room)
            layout(if (fits) placed.width else 0, if (fits) placed.height else 0) { placed.place(0, 0) }
        }.drawWithContent { if (fits) drawContent() }.padding(start = before),
    ) { com.xlollx.songport.ui.FittedLine(name, style, minSize = TAB_LABEL_MIN) }
}

private val TAB_LABEL_MIN = 8.sp
internal const val TAB_NAME_TAG = "tab_name"

/** The first sync is offered for whichever service signs in first (the first sheet's "See all services" and server). */
private const val ANY_SERVICE = "*"

/** A sync job in the saved instance state, as the JSON the store already writes. */
private val JobSaver = Saver<SyncJob?, String>(
    save = { it?.let { j -> com.xlollx.songport.net.json.encodeToString(SyncJob.serializer(), j) } },
    restore = { runCatching { com.xlollx.songport.net.json.decodeFromString(SyncJob.serializer(), it) }.getOrNull() },
)

/** Which page lies over which, and the ways back from the links of the full pages, in the saved instance state. */
private val PageOrderSaver = Saver<List<com.xlollx.songport.ui.Page>, String>(save = { com.xlollx.songport.ui.PageOrder.encode(it) }, restore = { com.xlollx.songport.ui.PageOrder.decode(it) })
private val WaysSaver = Saver<List<com.xlollx.songport.ui.Way>, String>(save = { com.xlollx.songport.ui.Way.encode(it) }, restore = { com.xlollx.songport.ui.Way.decode(it) })

/** Where a full page's own saved state is kept, by the page's name. */
private const val PAGE_STATE = "page:"

/** The sync editor's trip to Accounts in the saved instance state, as JSON. */
private val EditorTripSaver = Saver<EditorReturn.Trip?, String>(
    save = { it?.let { t -> EditorReturn.encodeTrip(t) } },
    restore = { EditorReturn.decodeTrip(it) },
)

/** What the editor picks up on coming back from that trip, as JSON. */
private val EditorArrivalSaver = Saver<EditorReturn.Arrival?, String>(
    save = { it?.let { a -> EditorReturn.encodeArrival(a) } },
    restore = { EditorReturn.decodeArrival(it) },
)

private fun newJob() = SyncJob(
    id = UUID.randomUUID().toString(),
    name = "",
    source = PlaylistRef(provider = ""),
    target = PlaylistRef(provider = ""),
)

/** "Run every sync now?" (or one sync, or a multi sync) for a run that came from outside, with automation off. */
@Composable
private fun RunConfirm(cmd: String, onRun: () -> Unit, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val data = Store.get(ctx).data
    val title = when {
        cmd == Automation.Command.ALL -> androidx.compose.ui.res.stringResource(R.string.shortcut_sync_all_long)
        cmd.startsWith(Automation.Command.SYNC) -> data.jobs.firstOrNull { it.id == cmd.removePrefix(Automation.Command.SYNC) }?.name
        else -> Automation.findGroup(data, cmd.removePrefix(Automation.Command.GROUP))?.name
    }?.let { if (cmd == Automation.Command.ALL) it else androidx.compose.ui.res.stringResource(R.string.automation_shortcut_run, it) }
    if (title == null) { androidx.compose.runtime.LaunchedEffect(cmd) { onDismiss() }; return }
    FitDialog(
        onDismissRequest = onDismiss,
        title = { androidx.compose.material3.Text(title) },
        confirmButton = {
            MainButton(onClick = onRun) {
                androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(if (cmd == Automation.Command.ALL) R.string.sync_all else R.string.run_now))
            }
        },
        dismissButton = {
            QuietButton(onClick = onDismiss) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(R.string.cancel)) }
        },
    )
}
