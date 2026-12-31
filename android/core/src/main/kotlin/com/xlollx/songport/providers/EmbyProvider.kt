package com.xlollx.songport.providers

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import kotlinx.serialization.json.JsonElement
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.get
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env

/**
 * Emby (https://dev.emby.media): a personal server, like Jellyfin, which started as its fork and still
 * shares most of its API. The differences: the API lives under /emby, the client identifies itself in
 * X-Emby-Authorization with the token in X-Emby-Token, a playlist is created from query parameters,
 * and the web client has its own routes.
 */
class EmbyProvider(slot: String = "") : JellyfinProvider(slot) {
    override val serviceId = SERVICE
    override val displayName = "Emby"
    override val brandColor = 0xFF52B54B
    override val noteName = "provider_note_emby"
    override val beta = true
    override val supportsQuickConnect: Boolean get() = false
    override val loginForm = LoginForm(needsUrl = true, needsUser = true, needsSecret = true, hintName = "login_hint_emby", secretOptional = true)

    // Emby's sign-in travels in its own headers, not in Authorization (left to a basic-auth proxy).
    override val ownHeaders: Set<String> get() = setOf("X-Emby-Authorization", "X-Emby-Token", "X-MediaBrowser-Token")

    override fun headers(token: String?, device: String): Map<String, String> = embyHeaders(token, device)

    // Every Emby sign-in before 2.3 sent this one, on every device.
    override val legacyDeviceId: String get() = LEGACY_DEVICE

    override fun apiRoot(base: String): String = embyRoot(base)

    // Emby documents the per-user routes (/Users/{UserId}/Items, .../Items/{Id}, .../FavoriteItems/{Id}).
    override val userRoutesFirst: Boolean get() = true

    // Its own call for them takes a song's whole user data, not one field of it, and was never tried: read only.
    override val setsStars: Boolean get() = false
    override val setsPlays: Boolean get() = false

    override fun webSearchUrl(ctx: Env, query: String): String? =
        ctx.tokens.get(id)?.extra?.get("url")?.let { embySearchUrl(it, query) }

    override fun mbidFilter(mbids: List<String>): String =
        "AnyProviderIdEquals=" + Http.enc(mbids.take(2).flatMap { listOf("MusicBrainzTrack.$it", "MusicBrainzRecording.$it") }.joinToString(","))

    /**
     * Emby reads lyrics from the file and from a text file next to it (emby.media, Music Lyrics); its
     * API (Emby.SDK's OpenAPI, 4.10) has no call that adds them. A song's lyrics are among its media
     * streams, as subtitles.
     */
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.SIDECAR

    override val lyricsFields: String get() = "Path,MediaStreams"

    override fun itemHasLyrics(i: JsonElement?): Boolean = i["MediaStreams"].arr.any { it["Type"].str == "Subtitle" }

    override suspend fun saveLyrics(ctx: Env, track: Track, text: String, synced: Boolean): Boolean =
        throw ProviderException("$displayName: lyrics cannot be added through its API")

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val j = api(ctx, "POST", "/Playlists?Name=${Http.enc(name)}&MediaType=Audio&UserId=${uid(ctx)}")
        return Playlist(j["Id"].str ?: throw ProviderException("$displayName: playlist not created"), name, 0)
    }

    companion object {
        const val SERVICE = "emby"

        const val LEGACY_DEVICE = "trackhop"

        internal fun embyHeaders(token: String?, device: String = LEGACY_DEVICE): Map<String, String> = buildMap {
            put("X-Emby-Authorization", "MediaBrowser Client=\"Trackhop\", Device=\"Trackhop\", DeviceId=\"$device\", Version=\"1.0\"" +
                (token?.let { ", Token=\"$it\"" } ?: ""))
            token?.let { put("X-Emby-Token", it) }
            put("Accept", "application/json")
        }

        /** Emby answers its API under /emby; an address already ending there is kept as it is. */
        internal fun embyRoot(base: String): String = base.trimEnd('/').let { if (it.endsWith("/emby", ignoreCase = true)) it else "$it/emby" }

        /** Emby's web client search with [query] filled in. */
        internal fun embySearchUrl(base: String, query: String): String =
            base.trimEnd('/').removeSuffix("/emby") + "/web/index.html#!/search?query=" + Http.enc(query)
    }
}
