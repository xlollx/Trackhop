package com.xlollx.songport.platform

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.providers.MusicProvider
import java.io.File

/**
 * What the engine needs from the platform it runs on: the Android app implements it with its
 * Context, the server build with its data folder. Connectors and the sync engine receive it where
 * they used to receive an Android Context.
 */
interface Env {
    /** The app's private folder: the store, playlist files, logs. */
    val dataDir: File

    /** Jobs, reports, caches and settings. */
    val store: FileStore

    /** Access tokens and server credentials, kept encrypted where the platform can. */
    val tokens: TokenVault

    /** The OAuth redirect this platform receives sign-ins on. */
    val redirectUri: String

    /** A user-facing text, by its name in strings.xml, in the user's language. */
    fun text(name: String, vararg args: Any): String

    /** The form of the user-facing plural [name] for [count], in the user's language; [args] fill it as in [text]. */
    fun plural(name: String, count: Int, vararg args: Any): String = text(name, *args)

    /** One line in the diagnostic log. */
    fun log(tag: String, message: String)

    /** Whether an address that came from somebody else (an invitation, a word on a group's channel) may be called from here: on a server of several people, not that server itself. */
    fun mayCall(address: String): Boolean = true

    /** Starts the sign-in of [provider] the way [mode] says (browser, credentials form...). */
    fun startAuth(provider: MusicProvider, mode: AuthMode)

    /** A small persistent string map, by name: caches that outlive the process (the ISRC answers...). */
    fun keyValues(name: String): KeyValues

    /**
     * [raw] image bytes as a square JPEG (the centre of the image, as [com.xlollx.songport.sync.Covers.square]
     * cuts it) of [minSide] to [maxSide] px and at most [maxBytes] bytes, or null when the image
     * can't be decoded or never fits.
     */
    fun squareJpeg(raw: ByteArray, minSide: Int, maxSide: Int, maxBytes: Int): ByteArray?

    /**
     * Who else to agree with before writing to a playlist: the user's own Trackhop server when the
     * app is set to coordinate with it ([com.xlollx.songport.sync.ServerLocks]); null otherwise.
     */
    val targetCoordinator: com.xlollx.songport.sync.TargetCoordinator? get() = null

    /**
     * Where the game connectors (osu!, Beat Saber) write their files: the folder of the settings ([com.xlollx.songport.data.Settings.gamesFolder],
     * the phone's picker or a folder of the server); null when none is chosen or it cannot be written.
     */
    fun gamesSink(): com.xlollx.songport.sync.WantedFolder.Sink? = null

    /**
     * Where Kodi's playlists are written as .m3u files ([com.xlollx.songport.data.Settings.kodiFolder]: Kodi's
     * playlists/music folder, shared with this device); null when none is chosen or it cannot be written.
     */
    fun kodiSink(): com.xlollx.songport.sync.WantedFolder.Sink? = null

    /** The Clone Hero / YARG songs folder of the settings, read only; null when none is chosen or it cannot be read. */
    fun songsSource(): com.xlollx.songport.providers.CloneHeroProvider.Source? = null

    /** The File playlists' watched folder ([com.xlollx.songport.data.Settings.watchedFolder]), read only; null when none is chosen or it cannot be read. */
    fun watchedSource(): com.xlollx.songport.sync.FolderWatch.Source? = null

    /** The engine runs on the user's server (Docker, Desktop), not on the phone: "no internet" is the server's. */
    val onServer: Boolean get() = false

    companion object {
        /** The redirect of the Android app, also the one shown in the setup guides. */
        const val APP_REDIRECT_URI = "songport://callback"
    }
}

/** How a connector signs in. */
enum class AuthMode {
    /** OAuth in the browser (or the in-app sign-in page), back on [Env.redirectUri]. */
    BROWSER,
    /** OAuth with a loopback redirect, for a Google "installed app" client of the user's own. */
    LOOPBACK,
    /** A form for server address, user and password (Subsonic, Jellyfin, Plex). */
    CREDENTIALS,
    /** Apple's MusicKit sign-in, which hands over a music user token. */
    MUSICKIT,
}

/**
 * Credentials and endpoints fixed at build time (client ids, the Deezer redirect page...), set by
 * the platform at start. A missing key reads as "".
 */
object BuildDefaults {
    @Volatile var values: Map<String, String> = emptyMap()
    operator fun get(key: String): String = values[key].orEmpty()
    /** True in the app, whose keys are the build's: the same for everybody who typed none of their own. On a server a key given to it is its owner's. */
    @Volatile var shared: Boolean = false
}

/** A persistent string map; writes may be applied in the background. */
interface KeyValues {
    operator fun get(key: String): String?
    operator fun set(key: String, value: String)
    val size: Int
    /** The keys there are now, for the stores a backup takes whole; empty where they cannot be listed. */
    val keys: Set<String> get() = emptySet()
    fun clear()
}
