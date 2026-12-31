package com.xlollx.songport.providers

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.get
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.SoundCloudPublic
import kotlinx.serialization.json.JsonElement

/**
 * SoundCloud with the user's account, through its web app's session: their sets and liked tracks become
 * sources and destinations. The same on the phone and on Desktop and Docker; how a call is made is each
 * one's.
 *
 * It is also the "soundcloud" service public links have always used: one service id, so a sync made
 * from a pasted set keeps working and the picker shows one SoundCloud. A playlist id with a slash is
 * the path of a public page ("user/sets/slug", "user/likes"): where SoundCloud's pages are read
 * without an account ([readsLinksItself]) it goes to [SoundCloudProvider], with no sign-in. Any other
 * id is a set of the account.
 *
 * Tracks arrive as SoundCloud's own track objects and are read by [SoundCloudPublic.parseTrack],
 * the public-link reader's parser: few ISRCs, so the matching uses title, artist and duration.
 * Not an official interface: it can stop working when SoundCloud changes its web app.
 */
abstract class SoundCloudAccountProvider(override val slot: String = "") : MusicProvider {
    override val serviceId = SoundCloudPublic.SERVICE
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web_only"
    override val familyName: String get() = "SoundCloud"
    override val brandColor = 0xFFFF5500
    override val noteName = "provider_note_soundcloud_account"
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsMultipleAccounts = false
    override val authDomain = "soundcloud.com"
    override val searchParallelism = 1
    /** The connectors list one SoundCloud playlist at a time. */
    override val readGate: String get() = serviceId
    override val canReorder: Boolean get() = true
    override val reorderWritesWhole: Boolean get() = true
    override val canSetVisibility: Boolean get() = true
    override val coverIsV2: Boolean get() = true

    /** Reads SoundCloud's public pages itself: the builds that carry the web connectors. */
    protected abstract val readsLinksItself: Boolean

    protected abstract suspend fun accountInfo(ctx: Env, playlistId: String): Playlist
    protected abstract suspend fun accountVersion(ctx: Env, playlistId: String): String?
    protected abstract suspend fun accountTracks(ctx: Env, playlistId: String): List<Track>
    protected abstract suspend fun find(ctx: Env, query: String): List<Track>

    /**
     * Where the service is named: the connector's name once the user added it, otherwise (a sync
     * from a pasted link) what kind of access that is, and that it is unofficial, as before.
     */
    override fun label(ctx: Env): String =
        if (Providers.connectors().any { it.id == id }) super.label(ctx) else ctx.text("soundcloud_label")

    /** A public page needs no sign-in; the account's sets and likes do. */
    override fun canRead(ctx: Env, playlistId: String): Boolean = when {
        isPage(playlistId) -> readsLinksItself || isConfigured(ctx)
        else -> isConnected(ctx)
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        if (isPage(playlistId) && readsLinksItself) SoundCloudProvider.playlistInfo(ctx, playlistId) else accountInfo(ctx, playlistId)

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? =
        if (isPage(playlistId) && readsLinksItself) SoundCloudProvider.playlistVersion(ctx, playlistId) else accountVersion(ctx, playlistId)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> =
        if (isPage(playlistId) && readsLinksItself) SoundCloudProvider.tracks(ctx, playlistId) else accountTracks(ctx, playlistId)

    override fun readsProfiles(ctx: Env): Boolean = readsLinksItself
    override suspend fun publicProfile(ctx: Env, id: String) = SoundCloudProvider.publicProfile(ctx, id)

    override fun webSearchUrl(ctx: Env, query: String): String = "${SoundCloudPublic.SITE}/search/sounds?q=${Http.enc(query)}"

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val q = listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }, Matcher.searchTitle(track.title)).joinToString(" ")
        val r = find(ctx, q)
        if (r.isNotEmpty()) return r
        return find(ctx, Matcher.searchTitle(track.title))
    }

    /** SoundCloud's track object, read exactly as the public-link reader reads it; a like's date when there is one. */
    protected fun toTrack(j: JsonElement?): Track? = SoundCloudPublic.parseTrack(j, Durations.parseInstant(j["liked_at"].str))

    companion object {
        /** The path of a public page, as a pasted link gives it, rather than a set of the account. */
        fun isPage(playlistId: String): Boolean = '/' in playlistId
    }
}
