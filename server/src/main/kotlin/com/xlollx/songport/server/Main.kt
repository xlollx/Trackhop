package com.xlollx.songport.server

import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.EmbyProvider
import com.xlollx.songport.providers.FunkwhaleProvider
import com.xlollx.songport.providers.IBroadcastProvider
import com.xlollx.songport.providers.KoelProvider
import com.xlollx.songport.providers.SynologyProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.ListenBrainzProvider
import com.xlollx.songport.providers.KkboxProvider
import com.xlollx.songport.providers.LibreFmProvider
import com.xlollx.songport.providers.MalojaProvider
import com.xlollx.songport.providers.LyrionProvider
import com.xlollx.songport.providers.MopidyProvider
import com.xlollx.songport.providers.KodiProvider
import com.xlollx.songport.providers.AlbumsGeneratorProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.AnghamiProvider
import com.xlollx.songport.providers.GaanaProvider
import com.xlollx.songport.providers.JioSaavnProvider
import com.xlollx.songport.providers.NeteaseProvider
import com.xlollx.songport.providers.QqMusicProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Providers.Factory
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.YouTubeProvider
import com.xlollx.songport.providers.connectors
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * The connectors a server can use: the official APIs, the personal servers, YouTube Music, Spotify
 * and Deezer with cookies pasted from a browser (unofficial: [CookieConnector]), and public
 * SoundCloud, NetEase Cloud Music and QQ Music public links as read-only sources (unofficial too:
 * [SoundCloudWebServerProvider], [NeteaseProvider], [QqMusicProvider]). Apple Music's official route signs in
 * with MusicKit JS in an Android WebView and exists only on the phone; here it is its web player's
 * session ([AppleWebServerProvider]).
 *
 * [officialOnly] (the Microsoft Store's package, like the app's Play build) leaves the unofficial
 * ones out: the official APIs, the personal servers, Last.fm, ListenBrainz and files remain.
 */
fun installServerConnectors(officialOnly: Boolean = false) {
    // TikTok's page is read only where unofficial sources are allowed (not the Microsoft Store package).
    com.xlollx.songport.sync.TikTokShare.enabled = !officialOnly
    // Concerts: Vivaticket's dates in Italy, read from its site (unofficial too).
    com.xlollx.songport.sync.Vivaticket.enabled = !officialOnly
    // Last.fm without a working API key (#134): the public profile pages, read only (unofficial too).
    com.xlollx.songport.providers.LastFmWeb.enabled = !officialOnly
    // Apple Music removals by writing the whole list (an undocumented endpoint): not in the Microsoft Store's package.
    com.xlollx.songport.providers.AppleMusicProvider.fullListWrites = !officialOnly
    if (!officialOnly) com.xlollx.songport.sync.TikTokShare.recognizer = ServerAudio.recognizer
    // Spotify's own charts in the Charts source (the Spotify (web) session; unofficial, so not in the Microsoft Store's package).
    com.xlollx.songport.providers.SpotifyCharts.reader = com.xlollx.songport.providers.SpotifyCharts.readerFor(!officialOnly) { SpotifyChartsServer }
    // Web plugins: the Microsoft Store's package reads the store list and adds only its plugins, like the app's Play build.
    ServerPlugins.storeRules = officialOnly
    com.xlollx.songport.plugins.PluginsSwitch.storeBuild = officialOnly
    installServerConnectorsOnly(officialOnly)
}

/**
 * The connectors of the modules on the class path ([com.xlollx.songport.providers.ConnectorModule]),
 * unofficial all of them. The Microsoft Store's package has no such module (packaging/msix/build.ps1).
 */
private fun moduleConnectors(): List<Factory> =
    com.xlollx.songport.providers.ConnectorModule::class.java.let { java.util.ServiceLoader.load(it, it.classLoader) }.toList()
        // As the app does at its start: a site of theirs is one Trackhop has already.
        .also { com.xlollx.songport.diy.DiyGuide.added = it.flatMap { m -> m.sites } }.connectors()

private fun installServerConnectorsOnly(officialOnly: Boolean) = Providers.install(
    listOfNotNull(
        Factory(SpotifyProvider.SERVICE) { SpotifyProvider(it) },
        Factory(SpotifyWebServerProvider.SERVICE) { SpotifyWebServerProvider(it) }.takeUnless { officialOnly },
        // Its sign-in needs a window that shows MusicKit's page: the iPhone app has one.
        Factory(com.xlollx.songport.providers.AppleMusicProvider.SERVICE) { com.xlollx.songport.providers.AppleMusicProvider(it) }.takeIf { appleKeyOffered() },
        Factory(AppleWebServerProvider.SERVICE) { AppleWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(YouTubeProvider.SERVICE) { YouTubeProvider(it) },
        Factory(YtmServerProvider.SERVICE) { YtmServerProvider(it) }.takeUnless { officialOnly },
        Factory(TidalProvider.SERVICE) { TidalProvider(it) },
        Factory(IBroadcastProvider.SERVICE) { IBroadcastProvider(it) },
        Factory(DeezerProvider.SERVICE) { DeezerProvider(it) },
        Factory(DeezerWebServerProvider.SERVICE) { DeezerWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(com.xlollx.songport.providers.JamendoProvider.SERVICE) { com.xlollx.songport.providers.JamendoProvider(it) },
        Factory(com.xlollx.songport.providers.AudiusProvider.SERVICE) { com.xlollx.songport.providers.AudiusProvider(it) },
        Factory(LiveOneWebServerProvider.SERVICE) { LiveOneWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(AnghamiWebServerProvider.SERVICE) { AnghamiWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(QobuzWebServerProvider.SERVICE) { QobuzWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(GaanaWebServerProvider.SERVICE) { GaanaWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(AudiomackWebServerProvider.SERVICE) { AudiomackWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(AmazonWebServerProvider.SERVICE) { AmazonWebServerProvider(it) }.takeUnless { officialOnly },
        // Public links read without a sign-in, as before 2.6, and the account's own sets and likes with one.
        Factory(SoundCloudWebServerProvider.SERVICE) { SoundCloudWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(TunefindWebServerProvider.SERVICE) { TunefindWebServerProvider(it) }.takeUnless { officialOnly },
        Factory(SubsonicProvider.SERVICE) { SubsonicProvider(it) },
        Factory(KoelProvider.SERVICE) { KoelProvider(it) },
        Factory(FunkwhaleProvider.SERVICE) { FunkwhaleProvider(it) },
        Factory(SynologyProvider.SERVICE) { SynologyProvider(it) },
        Factory(JellyfinProvider.SERVICE) { JellyfinProvider(it) },
        Factory(EmbyProvider.SERVICE) { EmbyProvider(it) },
        Factory(PlexProvider.SERVICE) { PlexProvider(it) },
        Factory(LyrionProvider.SERVICE) { LyrionProvider(it) },
        Factory(MopidyProvider.SERVICE) { MopidyProvider(it) },
        Factory(KodiProvider.SERVICE) { KodiProvider(it) },
        Factory(MalojaProvider.SERVICE) { MalojaProvider(it) },
        Factory(LastFmProvider.SERVICE) { LastFmProvider(it) },
        Factory(LibreFmProvider.SERVICE) { LibreFmProvider(it) },
        Factory(ListenBrainzProvider.SERVICE) { ListenBrainzProvider(it) },
        Factory(AlbumsGeneratorProvider.SERVICE) { AlbumsGeneratorProvider(it) },
        Factory(com.xlollx.songport.providers.OsuProvider.SERVICE) { com.xlollx.songport.providers.OsuProvider(it) },
        Factory(com.xlollx.songport.providers.BeatSaberProvider.SERVICE) { com.xlollx.songport.providers.BeatSaberProvider(it) },
        Factory(com.xlollx.songport.providers.CloneHeroProvider.SERVICE) { com.xlollx.songport.providers.CloneHeroProvider(it) },
        Factory(KkboxProvider.SERVICE) { KkboxProvider(it) },
        // A radio station, one connector per station (2.2): titles the station sends, so on every build.
        Factory(com.xlollx.songport.sync.RadioConnectors.SERVICE) { com.xlollx.songport.providers.RadioProvider(it) },
    ) + (if (officialOnly) emptyList() else moduleConnectors()),
    singletons = listOfNotNull(
        LocalFilesProvider,
        // Apple Music's and Deezer's public charts: official feeds, so on every build.
        com.xlollx.songport.providers.ChartsProvider,
        // Every song the user Shazams, from Shazam's playlist on Spotify (2.2): official, so on every build.
        com.xlollx.songport.providers.ShazamProvider,
        // A playlist file kept online, from its link (2.2): no service involved, so on every build.
        com.xlollx.songport.providers.PlaylistUrlProvider,
        NeteaseProvider.takeUnless { officialOnly },
        AnghamiProvider.takeUnless { officialOnly },
        QqMusicProvider.takeUnless { officialOnly },
        JioSaavnProvider.takeUnless { officialOnly },
        GaanaProvider.takeUnless { officialOnly },
        com.xlollx.songport.providers.TunefindProvider.takeUnless { officialOnly },
    ),
)

/** The settings, from the environment (what `docker run -e` sets). */
class Config(
    env: Map<String, String>,
    defaultDataDir: String = "/data",
    defaultPort: Int = 8080,
    defaultHost: String = "127.0.0.1",
) {
    val dataDir = File(env["SONGPORT_DATA"]?.takeIf { it.isNotBlank() } ?: defaultDataDir)
    val port = env["SONGPORT_PORT"]?.toIntOrNull() ?: defaultPort
    /** Where the browser reaches this server: OAuth sign-ins come back to <url>/callback. */
    val baseUrl = (env["SONGPORT_URL"]?.takeIf { it.isNotBlank() } ?: "http://$defaultHost:$port").trimEnd('/')
    val password = env["SONGPORT_PASSWORD"]?.takeIf { it.isNotEmpty() }
    /** Without [password]: the names the pages answer to besides IP addresses and local names (Web.localName): [baseUrl]'s host and SONGPORT_HOSTS (separated by commas). */
    val extraHosts: Set<String> = (env["SONGPORT_HOSTS"].orEmpty().split(',', ' ') + baseUrl.substringAfter("://", "").substringBefore('/'))
        .map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    /**
     * The user name that goes with [password]: set, the browser's sign-in asks for exactly this one
     * (otherwise any name will do, as before); with [multiUser], the admin's name instead of "admin".
     */
    val user = env["SONGPORT_USER"]?.trim()?.takeIf { it.isNotEmpty() }
    val locale = env["SONGPORT_LOCALE"]
    /** Several people, each with their own services and syncs (MultiUser.kt): needs SONGPORT_PASSWORD, the admin's. */
    val multiUser = env["SONGPORT_MULTIUSER"]?.trim()?.lowercase() in setOf("1", "true", "yes", "on")
    /** SONGPORT_OAUTH=false: AI assistants cannot sign in with OAuth here, whatever each person's switch says (OAuth.kt). */
    val oauthAllowed = env["SONGPORT_OAUTH"]?.trim()?.lowercase() !in setOf("0", "false", "no", "off")

    /** Keys given to the container instead of being typed in the page (same names as the app's build). */
    val buildDefaults: Map<String, String> = buildMap {
        for (k in listOf("SPOTIFY_CLIENT_ID", "TIDAL_CLIENT_ID", "DEEZER_APP_ID", "GOOGLE_CLIENT_ID", "LASTFM_API_KEY", "LASTFM_SHARED_SECRET", "TICKETMASTER_API_KEY", "SETLISTFM_API_KEY")) {
            env[k]?.takeIf { it.isNotBlank() }?.let { put(k, it.trim()) }
        }
        put("DEEZER_REDIRECT_URL", env["DEEZER_REDIRECT_URL"]?.takeIf { it.isNotBlank() } ?: "$baseUrl/callback")
    }
}

fun main() {
    System.setProperty("java.awt.headless", "true")
    val config = Config(System.getenv())
    Lyrics.configure(System.getenv())
    Updates.configure(config.dataDir, serverVersion(), Html.Edition.SERVER, System.getenv())
    if (config.multiUser) {
        if (config.password != null) { MultiUser.serve(config, System.getenv()); return }
        println("SONGPORT_MULTIUSER needs SONGPORT_PASSWORD, the admin's password: starting for one person.")
    }
    val app = launch(config, Html.Edition.SERVER, iphoneLine = true)
    app.web.start(config.port)
    app.started(config.password == null)
}

/** The server's own version ("0.7.0"), as its releases are tagged; "dev" outside a build. */
fun serverVersion(): String = Config::class.java.getResourceAsStream("/songport-version.txt")?.use { String(it.readBytes()).trim() } ?: "dev"

/** The engine set up on [config]'s data folder, not yet serving: [web] is started by the caller. */
class Launched(val env: ServerEnv, val runner: Runner, val web: Web, val version: String, private val config: Config, private val edition: Html.Edition) {
    /** What saves the data when the process ends ([started]); taken back by [stop]. */
    internal var onExit: Thread? = null
        private set

    /**
     * Stops it for good while the process goes on (a shared server: a person removed, or their
     * Trackhop started again with new permissions on the same folder). Its scheduler, its runs and its
     * tools stop and are waited for, [STOP_WAIT_MS] at most (a call to a service that does not answer
     * is not); then its last state is saved and its store closed ([com.xlollx.songport.data.FileStore.close]).
     * Nothing of it is left for the end of the process: saving again then would write the state of
     * today's stop over whatever the folder holds by then.
     */
    fun stop() {
        onExit?.let { hook -> runCatching { Runtime.getRuntime().removeShutdownHook(hook) }; LocalKey.stop() }
        onExit = null
        try {
            runner.stop()
            val tools = Tasks.stop(env.owner)
            runBlocking { withTimeoutOrNull(STOP_WAIT_MS) { runner.ended(); tools.joinAll() } }
        } finally {
            env.store.close()
        }
    }

    /** Once the pages are served on [port]: the scheduler, the command line's key, the first log line, the data saved on exit. */
    fun started(warnNoPassword: Boolean, port: Int = config.port) {
        ServerCommunity.noteWhoIsHere(env)
        runner.startScheduler()
        resumePutBacks(env)
        runCatching { LocalKey.write(config.dataDir, port) }.onFailure { env.log("server", "no key for the command line: ${it.message}") }
        env.log("server", "${edition.product} $version${if (edition.stage.isNotEmpty()) " (${edition.stage.uppercase()}: keep a copy of the data folder)" else ""}, data in ${config.dataDir.absolutePath}" + if (warnNoPassword) " (no password: set SONGPORT_PASSWORD if others can reach this port)" else "")
        onExit = Thread { env.store.flush() }.also { Runtime.getRuntime().addShutdownHook(it) }
    }

    companion object {
        /** How long [stop] waits for the runs under way to wind down before it closes the store without them. */
        internal var STOP_WAIT_MS = 10_000L
    }
}

fun launch(
    config: Config, edition: Html.Edition, onQuit: (() -> Unit)? = null, onShow: (() -> Unit)? = null, officialOnly: Boolean = false,
    account: Html.Account? = null, sharedRoot: File? = null, permissions: Set<String>? = null, iphoneLine: Boolean = false,
): Launched {
    // The release switch (TRACKHOP_PREVIEW_2), before the engine asks it.
    Features.init()
    config.dataDir.mkdirs()
    Log.init(config.dataDir)
    fun resource(name: String) = Config::class.java.getResourceAsStream(name)?.use { String(it.readBytes()).trim() }
    // The server's own version, then the app version whose engine it runs.
    val version = serverVersion() + (resource("/engine-version.txt")?.let { " (engine $it)" } ?: "")

    BuildDefaults.values = config.buildDefaults
    // MusicBrainz asks every client to name itself, with its version and a contact.
    com.xlollx.songport.ai.ArtistMixSource.userAgent = "Trackhop/${serverVersion()} ( https://trackhop.org )"
    com.xlollx.songport.sync.LrcLib.userAgent = "Trackhop/${serverVersion()} (https://github.com/xlollx/Trackhop)"
    // Merch and Concerts: the artists' own sites, found beyond MusicBrainz (Wikidata) and read for their shop and dates.
    com.xlollx.songport.sync.ArtistSites.enabled = true
    installServerConnectors(officialOnly)
    // The web connectors' browser (docs/desktop-webengine.md): Desktop's own Chrome or Edge, the browser container of Docker.
    RemoteBrowser.ownNames = (config.extraHosts + runCatching { java.net.URI(config.baseUrl).host }.getOrNull()).filterNotNull().map { it.lowercase() }.toSet()
    BrowserEngine.configure(edition, System.getenv(), officialOnly, java.awt.GraphicsEnvironment.isHeadless(), config.dataDir, sharedRoot ?: config.dataDir)
    // A personal server's two addresses that both failed: each try, in the log.
    com.xlollx.songport.net.ServerAddresses.log = { Log.add("server", it) }
    val updated = File(config.dataDir, "store.json").exists()
    ServerLocksWeb.desktop = edition == Html.Edition.DESKTOP
    val env = ServerEnv(config.dataDir, Strings.load(config.locale), config.baseUrl, permissions, !config.locale.isNullOrBlank()).apply { outsideOnly = sharedRoot != null }
    if (iphoneLine && !officialOnly) IphoneLine.atStart(env, updated)
    Welcome.atStart(env, updated)
    WhatsNew.atStart(env, updated)
    ServerPlugins.installSources(env, edition)
    env.log("browser", BrowserEngine.place?.let { "sign-in in the browser: ${it.name}" } ?: "no browser for signing in (${BrowserEngine.missing ?: "off"}): the web connectors take pasted sessions")
    (BrowserEngine.place as? RemoteBrowser)?.greet { env.log("browser", it) }
    ServerDiy.install(env, officialOnly)
    // A first start: the services the server offers are not listed until the user adds them, as in the app.
    if (!env.store.data.settings.connectorsInit) env.store.updateSettings { it.copy(connectorsInit = true) }

    env.notWritable()?.let { env.log("storage", "Trackhop cannot save: $it") }
    // What the last stop cut short (a sync run by hand, a long tool): said, never started again.
    runCatching { RunMarks.afterRestart(env) }.onFailure { env.log("server", "the runs interrupted by the restart could not be read: ${it.message}") }

    val runner = Runner(env, edition)
    val web = Web(env, runner, Auth(env), config.password, version, edition, onQuit, onShow, account, sharedRoot, config.user)
    web.extraHosts = config.extraHosts
    web.oauth.allowed = config.oauthAllowed
    return Launched(env, runner, web, version, config, edition)
}

/**
 * "Remove duplicates" cut short between taking a song's copies out and putting one back (the server
 * stopped right then): at the next start the song goes back in its playlist, in the background, and
 * the log and the Tools page say which. What cannot be reached now stays for the start after.
 */
internal fun resumePutBacks(env: ServerEnv): Thread = kotlin.concurrent.thread(name = "put-back", isDaemon = true) {
    runCatching {
        val r = kotlinx.coroutines.runBlocking { com.xlollx.songport.sync.LibraryTools.resumePutBacks(env) }
        if (r.back.isNotEmpty()) {
            val names = r.back.joinToString(", ") { com.xlollx.songport.sync.LibraryTools.songName(it) }
            env.startNote = "Removing duplicates was interrupted last time. Put back in its playlist: $names"
            env.log("dedupe", "interrupted last time: put back $names")
        }
    }.onFailure { env.log("dedupe", "what was left to put back could not be looked at: ${it.message}") }
}
