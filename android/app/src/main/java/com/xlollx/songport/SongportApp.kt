package com.xlollx.songport

import com.xlollx.songport.providers.*
import android.app.Application
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.launch

/** The notice shown when the saved syncs could not be read at the start. */
private const val STORE_NOTICE_ID = 4290

class SongportApp : Application() {
    // The language chosen in the app, also for what the application context writes on Android 8-12:
    // notifications, widgets, the quick tile (13+ has it from the system, and wrap returns base there).
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.xlollx.songport.ui.AppLocale.wrap(base))
    }

    /** The app left the screen (or Android asks for memory): see [AppMemory]. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) AppMemory.releaseSoon()
    }

    override fun onCreate() {
        super.onCreate()
        // Why the app last closed, in the diagnostics log (Settings › Help): the first thing a report needs.
        com.xlollx.songport.data.CrashLog.install(this)
        // The app lock asks again after a time away, and keeps the pages out of the recent apps.
        com.xlollx.songport.auth.AppLock.install(this)
        // The release switch: the 1.18 features in a 1.18 build, or on this device with Preview upcoming features on.
        com.xlollx.songport.Features.build = BuildConfig.V2
        // Apple Music removals by writing the whole list (undocumented): GitHub and F-Droid only, not the stores' builds.
        com.xlollx.songport.providers.AppleMusicProvider.fullListWrites = !BuildConfig.STORE_BUILD
        // Web plugins: not in the stores' builds, whose list has none yet.
        com.xlollx.songport.plugins.PluginsSwitch.storeBuild = BuildConfig.STORE_BUILD
        com.xlollx.songport.Features.preview = { com.xlollx.songport.data.Store.get(this).data.settings.preview2 }
        // The engine's platform: build-time credentials, resource names, and the connectors this build offers.
        com.xlollx.songport.platform.BuildDefaults.values = com.xlollx.songport.platform.AndroidEnv.buildDefaults()
        com.xlollx.songport.platform.BuildDefaults.shared = true
        com.xlollx.songport.platform.Res.init(this)
        // MusicBrainz asks every client to name itself, with its version and a contact.
        com.xlollx.songport.ai.ArtistMixSource.userAgent = "Trackhop/${BuildConfig.VERSION_NAME} ( https://trackhop.org )"
        com.xlollx.songport.sync.LrcLib.userAgent = "Trackhop/${BuildConfig.VERSION_NAME} (https://github.com/xlollx/Trackhop)"
        com.xlollx.songport.providers.installConnectors()
        com.xlollx.songport.plugins.AppPlugins.installSources(this)
        // Shared playlists reach their group's folder through the system's folder picker.
        com.xlollx.songport.sync.SafFolder.install(this)
        // Notification channels: their secrets with the sign-ins, encrypted with the Keystore (TokenStore).
        com.xlollx.songport.notify.Notify.secretsInVault = true
        // News about the user's playlists, whoever finds it: the day's notice sees to it (from the thread that found it).
        com.xlollx.songport.sync.PlaylistNotices.onPut = { com.xlollx.songport.sync.PlaylistNoticesWorker.apply(this) }
        // Songs that do not play, kept or taken out: the weekly look is there for them too.
        com.xlollx.songport.sync.PlaysAgain.onKept = { runCatching { com.xlollx.songport.sync.Scheduler.applyUnplayable(this) } }
        // Gemini Nano, where the phone has it: an AI without a key for the Roast and the generator.
        com.xlollx.songport.ai.NanoAi.init()
        // TikTok's pages: read here by the full build; on Google Play only through a connector plugin (BuiltIn.onAppStart).
        // The connections log (hosts only) starts before anything talks to the network.
        com.xlollx.songport.net.HostLog.init(this)
        // Whether there is internet now: the offline banner, runs that wait for it, the engine's plain words.
        com.xlollx.songport.net.Connectivity.start(this)
        // A personal server with a home and an away address: on Wi-Fi the home one first, on mobile data the away one (2.2).
        com.xlollx.songport.net.ServerAddresses.onWifi = {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null -> null
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> true
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> false
                else -> null
            }
        }
        // Both addresses of a personal server that did not answer: each try, in the sync log.
        com.xlollx.songport.net.ServerAddresses.log = { com.xlollx.songport.data.Diagnostics.log(this, "server", it) }
        // A home server's own certificate, which the person looked at and trusted: before anything talks to it.
        com.xlollx.songport.net.OwnCerts.start(com.xlollx.songport.platform.AndroidEnv.of(this))
        com.xlollx.songport.sync.OfflineQueue.init(this)
        // The web connectors' extra accounts ask the connectors whether they can be added: from anywhere, with the app.
        com.xlollx.songport.providers.WebAccounts.app = this
        com.xlollx.songport.providers.BuiltIn.onAppStart(this, com.xlollx.songport.net.HostLog.interceptor)
        // Concerts: the tour dates on Spotify's artist pages, where the Spotify (web) connector is connected (unofficial);
        // a date is placed in a country by the UTC offsets that country uses (Android's time zone data).
        com.xlollx.songport.sync.SpotifyConcerts.reader = com.xlollx.songport.providers.SpotifyBridgeProvider.concertsReader(this)
        // Spotify's own charts in the Charts source: only with the built-in connectors, never on Google Play.
        com.xlollx.songport.providers.SpotifyCharts.reader = com.xlollx.songport.providers.SpotifyCharts.readerFor(com.xlollx.songport.providers.BridgePlugin.builtIn) { com.xlollx.songport.providers.SpotifyBridgeProvider.chartsReader(this) }
        com.xlollx.songport.sync.ArtistAlerts.feed = com.xlollx.songport.providers.SpotifyBridgeProvider.whatsNewFeed(this)
        // Merch and Concerts: the artists' own sites, found beyond MusicBrainz (Wikidata; their Spotify page where
        // the Spotify (web) connector is connected) and read for their shop and their dates.
        com.xlollx.songport.sync.ArtistSites.enabled = true
        com.xlollx.songport.sync.ArtistSites.spotify = com.xlollx.songport.providers.SpotifySites.reader(this)
        com.xlollx.songport.sync.SpotifyConcerts.zones = { country ->
            android.icu.util.TimeZone.getAvailableIDs(country).mapNotNull { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
        }
        // The sync cards' last "up to date" checks, so a card opens with them (FreshnessChecks).
        com.xlollx.songport.ui.FreshnessChecks.init(this)
        Notifications.ensureChannel(this)
        // The saved state itself off the main thread, one step after the other (AppStart): this runs at every
        // start of the process, before the first screen and before any alarm or broadcast is answered.
        AppStart.current.begin(
            listOf(
                "the saved syncs" to ::readStore,
                // "Remove duplicates" cut short between taking a song's copies out and putting one back (the
                // app killed, the phone off): the song goes back in its playlist now, and the person is told.
                "songs to put back" to { com.xlollx.songport.sync.AppTasks.resumePutBacks(this) },
                // A collection being left when the app last closed: finished now, before its syncs are scheduled again.
                "collections" to { com.xlollx.songport.ui.CollectionUi.recover(this) },
                // Riallinea i lavori periodici alla configurazione salvata (idempotente).
                "schedules" to { Scheduler.applyAll(this, atStart = true) },
                // Scheduled runs that Android starts long after their time: the Syncs page says it (LateRunsCard).
                "late syncs" to { com.xlollx.songport.sync.LateWatch.start(this) },
                // "Missing on my server" saved or sent elsewhere follows the syncs turned off and on.
                "missing list" to {
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
                        runCatching { com.xlollx.songport.sync.WantedFolderExport.follow(this@SongportApp) }
                            .onFailure { com.xlollx.songport.data.Diagnostics.log(this@SongportApp, "wanted-folder", "no longer followed: ${com.xlollx.songport.data.CrashLog.describe(it)}") }
                    }
                },
            ),
        ) { step, e -> com.xlollx.songport.data.Diagnostics.log(this, "start", "$step: ${com.xlollx.songport.data.CrashLog.describe(e)}") }
    }

    /**
     * The saved syncs were there but could not be read (FileStore.damagedCopy): the app started
     * empty and says so, with the unreadable file kept aside, instead of quietly losing them.
     */
    private fun readStore() {
        com.xlollx.songport.data.Store.get(this).damagedCopy?.let {
            com.xlollx.songport.data.Diagnostics.log(this, "store", "store.json could not be read: started empty, the unreadable file is kept as ${it.name}")
            Notifications.notice(this, STORE_NOTICE_ID, getString(R.string.store_damaged_title), getString(R.string.store_damaged_text))
        }
    }
}
