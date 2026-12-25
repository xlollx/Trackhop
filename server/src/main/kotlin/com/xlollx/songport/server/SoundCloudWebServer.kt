package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.ConnectorLog.logged
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.LikedCount
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.SoundCloudAccountProvider
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.PlaylistDto
import com.xlollx.songport.ytmbridge.SessionTurn
import com.xlollx.songport.ytmbridge.SoundCloudBridge
import com.xlollx.songport.ytmbridge.SoundCloudHost
import com.xlollx.songport.ytmbridge.SoundCloudRenewal
import com.xlollx.songport.ytmbridge.SoundCloudWebClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Whether a public link on this service is a source with nothing connected: the link-only ones, and SoundCloud, which takes an account too. */
internal val MusicProvider.opensPublicLinks: Boolean get() = linkOnly || this is SoundCloudAccountProvider

/**
 * SoundCloud with an account, on Desktop and Docker: the app's own code for the connector
 * ([SoundCloudAccountProvider]), the calls ([SoundCloudWebClient]) and the rules of the renewal
 * ([SoundCloudRenewal]), compiled from :bridge. Public links are read without a sign-in, as before.
 *
 * SoundCloud's token lasts about an hour and only its own page renews it: with a browser here the site
 * is opened in the sign-in's profile, in an ordinary window with nothing attached, at most once an hour
 * of use and twice a day; without one a pasted session ends with its token.
 */
class SoundCloudWebServerProvider(slot: String = "") : SoundCloudAccountProvider(slot), CookieConnector {
    override val displayName = "SoundCloud (web)"
    override val cookieSite = "soundcloud.com"
    override val cookieExample = "oauth_token=…"
    override val readsLinksItself = true

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }

    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: SoundCloud must name the account. */
    override suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?) {
        val cookies = pastedCookies(pasted, DOMAINS, TOKEN) ?: throw ProviderException(ctx.text("soundcloud_web_no_session"))
        val extra = browser?.extra().orEmpty()
        // What was kept for the last session goes: its account, its host, the pages that renewed nothing.
        val kv = cache(ctx)
        kv.clear()
        val name = withContext(Dispatchers.IO) {
            try {
                SoundCloudWebClient(Host(ctx, Tokens(accessToken = cookies, extra = extra))).me(refresh = true).second
            } catch (e: BridgeException) {
                kv.clear()
                throw ProviderException("$displayName: ${e.message}", e)
            }
        }
        turn(ctx).next { ctx.tokens.set(id, Tokens(accessToken = cookies, userName = name ?: displayName, extra = extra)) }
        // The age of a token from the sign-in is known; a pasted one's is not.
        if (EngineSessions.signIn(ctx, id)?.step == EngineSessions.Step.CHECKING) Host(ctx).put("tokenAt", System.currentTimeMillis().toString())
    }

    override fun disconnect(ctx: Env) {
        turn(ctx).next { ctx.tokens.clear(id); cache(ctx).clear() }
        SoundCloudRenewal.forget()
        BrowserEngine.forget(ctx.dataDir, id)
    }

    /** The twice-daily keep-alive and "Reconnect": the site's session renewed, then one signed-in call. */
    override suspend fun keepAlive(ctx: Env): KeepAlive {
        if (!isConnected(ctx)) return KeepAlive.NOT_SIGNED_IN
        withContext(Dispatchers.IO) { SoundCloudRenewal.keepAlive(Host(ctx)) }
        return KeepAlive.probe(ctx, this) { io(ctx) { it.me(refresh = true) } }
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = io(ctx) { c -> c.libraryPlaylists().map(::playlist) }.logged(ctx, this, "playlists")
    override suspend fun accountInfo(ctx: Env, playlistId: String): Playlist = io(ctx) { playlist(it.playlistInfo(playlistId)) }
    override suspend fun accountVersion(ctx: Env, playlistId: String): String? = io(ctx) { it.version(playlistId) }
    override suspend fun accountTracks(ctx: Env, playlistId: String): List<Track> = io(ctx) { c ->
        if (playlistId != MusicProvider.LIKED_ID) return@io c.tracks(playlistId).mapNotNull(::toTrack)
        val likes = c.likedCounted()
        likedRead = likes.total?.let { n -> LikedCount(n, likes.skipped.map { Track(id = it.id, title = it.title, artists = it.artists) }) }
        likes.tracks.mapNotNull(::toTrack)
    }

    /** What the last listing of Liked songs counted; null before one, or where SoundCloud gave no count. */
    @Volatile private var likedRead: LikedCount? = null
    override suspend fun likedCount(ctx: Env): LikedCount? = likedRead

    override suspend fun find(ctx: Env, query: String): List<Track> = io(ctx) { c -> c.search(query).mapNotNull(::toTrack) }
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = io(ctx) { playlist(it.createPlaylist(name, description)) }
    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) = io(ctx) { it.rename(playlistId, name) }
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) = io(ctx) { it.setPublic(playlistId, public) }
    override val canSetCover: Boolean get() = true
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) = io(ctx) { it.setArtwork(playlistId, jpeg) }
    override suspend fun deletePlaylist(ctx: Env, playlistId: String) = io(ctx) { it.delete(playlistId) }
    /** A set is written whole: one call with every id, so a sync adds its tracks in one go. */
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { if (tracks.isNotEmpty()) io(ctx) { c -> c.add(playlistId, tracks.map { it.id }) } }
    /** By track id: every copy of a track leaves the set. */
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { if (tracks.isNotEmpty()) io(ctx) { c -> c.remove(playlistId, tracks.map { it.id }.distinct()) } }
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        if (ordered.map { it.id } != current.map { it.id }) io(ctx) { c -> c.reorder(playlistId, ordered.map { it.id }) }
    }

    private fun playlist(p: PlaylistDto) = Playlist(p.id, p.name, p.count, ownedByMe = p.owned, description = p.description, imageUrl = p.image)

    private suspend fun <T> io(ctx: Env, block: (SoundCloudWebClient) -> T): T = withContext(Dispatchers.IO) {
        if (!isConnected(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        try { block(SoundCloudWebClient(Host(ctx))) } catch (e: BridgeException) { throw ProviderException("$displayName: ${e.message}", e) }
    }

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName("soundcloud_web", slot))
    private fun turn(ctx: Env): SessionTurn = TURNS.getOrPut(ServerWebHost.scope(ctx, id)) { SessionTurn() }

    /** The session in tokens.json, renewed by the site itself in the browser. [fixed]: one still being checked, never renewed. */
    private inner class Host(private val ctx: Env, private val fixed: Tokens? = null) : ServerWebHost(ctx, id, cache(ctx), fixed), SoundCloudHost {
        override val turn: SessionTurn get() = turn(ctx)
        /** The token stays in the cookies, in tokens.json: not a second time among the cached values. */
        override fun put(key: String, value: String?) { if (key != "oauthToken") super.put(key, value) }
        override fun saveCookies(cookies: String) { ctx.tokens.get(id)?.let { ctx.tokens.set(id, it.copy(accessToken = cookies)) } }
        override fun openSite(old: String?): SoundCloudRenewal.Page {
            if (fixed != null) return none("a session is not renewed while it is checked")
            val site = WebSites.of(SERVICE)!!
            val seen = EngineSessions.reopen(ctx, id, site, cookies()) ?: return none("there is no browser here to renew it with")
            // Every answer of the site writes a cookie: none at all means it never answered, which says nothing of the session.
            if (seen.before == seen.after) return none("the page did not load")
            val jar = site.session(seen.after)
            val found = SoundCloudRenewal.newToken(null, mapOf(SoundCloudBridge.SITE to jar), old, mapOf(SoundCloudBridge.SITE to SoundCloudBridge.oauthToken(site.session(seen.before))))
            return SoundCloudRenewal.Page(found, jar, SoundCloudRenewal.RENEWED_NOTHING.takeIf { found == null })
        }
        private fun none(why: String) = SoundCloudRenewal.Page(null, null, why)
    }

    companion object {
        const val SERVICE = com.xlollx.songport.sync.SoundCloudPublic.SERVICE
        private const val TOKEN = "oauth_token"
        private val DOMAINS = listOf("soundcloud.com")
        private val TURNS = ConcurrentHashMap<String, SessionTurn>()
    }
}
