package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.LiveOneWebClient
import com.xlollx.songport.ytmbridge.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * LiveOne (formerly Slacker Radio) through liveone.com's web player ([LiveOneWebClient], compiled from
 * :bridge): no public API, no developer key. Signed in with the player's refresh token, pasted once
 * from the browser's storage; Trackhop renews the session from it as the player does.
 *
 * A free account has one list of its own, its presets: shown here as the liked songs, read whole and
 * added to. Playlists of one's own need a paid plan and are not handled yet; removing from the
 * presets is not either (the call is not known). Unofficial: it can stop working when the player changes.
 */
class LiveOneWebServerProvider(override val slot: String = "") : CookieConnector {
    override val serviceId = SERVICE
    override val displayName = "LiveOne (web)"
    override val familyName: String get() = "LiveOne"
    override val brandColor = 0xFFE4002B
    override val noteName = "provider_note_liveone"
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    /** Another account: its own cookies, kv file and caches (see [ServerWebHost]). */
    override val supportsMultipleAccounts = true
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val authDomain = "liveone.com"
    override val searchParallelism = 2
    override val cookieSite = "www.liveone.com"
    override val cookieExample = "{\"id\":\"…\",\"refresh_token\":\"eyJ…\", …} (the slackerUser entry)"
    override val pasteLabel get() = tx("web_liveones_refresh_token")
    override val pasteHelp get() = """<p class="muted">${th("web_in_a_desktop_browser_signed_in_5", """<a href="https://trackhop.org/guide/docker#liveone-unofficial">""")}</p>"""

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }

    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: the token must renew into a session that reads the presets. */
    override suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?) {
        val token = LiveOneWebClient.tokenIn(pasted) ?: throw ProviderException(
            tx("web_this_holds_no_liveone_token_copy"),
        )
        LiveOneWebClient.problemWith(token)?.let { throw ProviderException(tx("web_copy_the_whole_slackeruser_entry", displayName, it)) }
        val account = LiveOneWebClient.accountOf(token) ?: throw ProviderException(tx("web_this_token_names_no_liveone_account"))
        val kv = cache(ctx)
        kv.clear()
        kv[LiveOneWebClient.REFRESH] = token
        val probe = Tokens(accessToken = "refresh", userId = account, userName = "LiveOne $account",
            extra = browser?.extra().orEmpty())
        withContext(Dispatchers.IO) {
            try {
                LiveOneWebClient(ServerWebHost(ctx, id, kv, probe)).apply { wsToken(renew = true); presets() }
            } catch (e: Exception) {
                kv.clear()
                throw if (e is BridgeException) ProviderException("$displayName: ${e.message}", e) else e
            }
        }
        ctx.tokens.set(id, probe)
    }

    /** The twice-daily keep-alive and "Reconnect": one signed-in call (the session renewed from its refresh token, as the player does (the token rotates)). */
    override suspend fun keepAlive(ctx: Env): com.xlollx.songport.providers.KeepAlive =
        com.xlollx.songport.providers.KeepAlive.probe(ctx, this) { io(ctx) { it.wsToken(renew = true) } }

    override fun disconnect(ctx: Env) {
        ctx.tokens.clear(id)
        cache(ctx).clear()
        BrowserEngine.forget(ctx.dataDir, id)
    }

    /** No playlists of one's own on a free account: the presets are the liked songs. */
    override suspend fun playlists(ctx: Env): List<Playlist> = emptyList()

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (playlistId != MusicProvider.LIKED_ID) throw ProviderException(tx("web_only_the_presets_liked_songs_can", displayName))
        return io(ctx) { c -> c.presets().map { toTrack(it) } }
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://www.liveone.com/search?q=" + URLEncoder.encode(query, "UTF-8").replace("+", "%20")

    /**
     * A search that fails is counted as "not found" by the engine without a word: the first few
     * failures of a process go to the log, so a sync with many not found shows whether LiveOne refused.
     */
    override suspend fun search(ctx: Env, track: Track): List<Track> = try {
        searchOnce(ctx, track)
    } catch (e: Exception) {
        if (e !is kotlinx.coroutines.CancellationException && searchErrors.incrementAndGet() <= 5) ctx.log("liveone", "search failed for \"${track.title}\": ${e.message}")
        throw e
    }

    private suspend fun searchOnce(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val q = listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }, Matcher.searchTitle(track.title)).joinToString(" ")
        val r = io(ctx, needsSession = false) { c -> c.search(q).map { toTrack(it) } }
        if (r.isNotEmpty()) return r
        return io(ctx, needsSession = false) { c -> c.search(Matcher.searchTitle(track.title)).map { toTrack(it) } }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        throw ProviderException(tx("web_playlists_of_your_own_need_liveones", displayName))

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (playlistId != MusicProvider.LIKED_ID) throw ProviderException(tx("web_only_the_presets_liked_songs_can_2", displayName))
        io(ctx) { c -> c.addPresets(tracks.map { it.id }) }
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isNotEmpty()) throw ProviderException(tx("web_removing_from_the_presets_is_not", displayName))
    }

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName("liveone_web", slot))

    private fun toTrack(t: TrackDto) = Track(id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs)

    private suspend fun <T> io(ctx: Env, needsSession: Boolean = true, block: (LiveOneWebClient) -> T): T = withContext(Dispatchers.IO) {
        if (needsSession && !isConnected(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        try {
            block(LiveOneWebClient(ServerWebHost(ctx, id, cache(ctx))))
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    companion object {
        private val searchErrors = java.util.concurrent.atomic.AtomicInteger()
        const val SERVICE = "liveone_web"
    }
}
