package com.xlollx.songport.server

import com.xlollx.songport.providers.ConnectorLog.logged
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.ytmbridge.AudiomackWebClient
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * Audiomack with an account, through audiomack.com's own web player ([AudiomackWebClient], compiled
 * from :bridge): Audiomack has no public API. Signed in with the two cookies the site keeps after
 * sign-in (`otoken` and `osecret`), pasted once from a browser signed in to Audiomack; the site's own
 * values for signing requests are read from its scripts by the client. Playlists of one's own and the
 * favourites (as liked songs), read and written; no reorder, no rename. Unofficial: against
 * Audiomack's terms, and it can stop working when the site changes.
 */
class AudiomackWebServerProvider(override val slot: String = "") : CookieConnector {
    override val serviceId = SERVICE
    override val displayName = "Audiomack (web)"
    override val familyName: String get() = "Audiomack"
    override val brandColor = 0xFFFFA200
    override val noteName = "provider_note_audiomack_web"
    override val alpha: Boolean get() = true
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    /** Another account: its own session, kv file and caches (see [ServerWebHost]). */
    override val supportsMultipleAccounts = true
    override val authDomain = "audiomack.com"
    override val searchParallelism = 2
    override val canRenamePlaylists: Boolean get() = false
    override val canDeletePlaylists: Boolean get() = canWrite
    override val cookieSite = "audiomack.com"
    override val cookieExample = "otoken=…; osecret=…"
    override val pasteLabel = "Audiomack's session (the otoken and osecret cookies)"
    override val pasteHelp = """<p class="muted">In a desktop browser signed in to <code>audiomack.com</code>, open the developer tools (F12), then <b>Application</b> (<b>Storage</b> in Firefox) › <b>Cookies</b> › <code>https://audiomack.com</code>, and copy the <code>otoken</code> and <code>osecret</code> cookies as <code>otoken=…; osecret=…</code>. The <code>cookie:</code> header of any request to the site, a cookies.txt or a cookie-editor JSON export work too. They are as good as your password; signing out of Audiomack in that browser ends them: paste fresh ones then.</p>"""

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }

    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: the session must read the account's own page. */
    override suspend fun connect(ctx: Env, pasted: String, userAgent: String?) {
        val cookies = pastedCookies(pasted, DOMAINS, AudiomackWebClient.TOKEN_COOKIE)?.takeIf { AudiomackWebClient.sessionIn(it) != null } ?: throw ProviderException(
            "These cookies hold no signed-in Audiomack session (the otoken and osecret cookies are both needed). Copy them from a browser where you are signed in to audiomack.com.",
        )
        val extra = pastedUserAgent(userAgent)?.let { mapOf(ServerWebHost.UA to it) } ?: emptyMap()
        val probe = Tokens(accessToken = cookies, userName = "Audiomack", extra = extra)
        val kv = cache(ctx)
        // The values kept for the last session (the account's slug) go; the site's own may stay, they are not the account's.
        kv[AudiomackWebClient.SLUG] = ""
        val account = withContext(Dispatchers.IO) {
            try {
                AudiomackWebClient(ServerWebHost(ctx, id, kv, probe)).probe()
            } catch (e: Exception) {
                kv.clear()
                throw if (e is BridgeException) ProviderException("$displayName: ${e.message}", e) else e
            }
        }
        ctx.tokens.set(id, probe.copy(userName = account))
    }

    /** The twice-daily keep-alive and "Reconnect": one signed-in call (the account's own page). */
    override suspend fun keepAlive(ctx: Env): com.xlollx.songport.providers.KeepAlive =
        com.xlollx.songport.providers.KeepAlive.probe(ctx, this) { io(ctx) { it.probe() } }

    override fun disconnect(ctx: Env) {
        ctx.tokens.clear(id)
        cache(ctx).clear()
    }

    override suspend fun playlists(ctx: Env): List<Playlist> =
        io(ctx) { c -> c.playlists().map { Playlist(it.id, it.name, it.count, imageUrl = it.image) } }.logged(ctx, this, "playlists")

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> =
        io(ctx) { c -> (if (playlistId == MusicProvider.LIKED_ID) c.liked() else c.tracks(playlistId)).map { toTrack(it) } }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://audiomack.com/search?q=" + URLEncoder.encode(query, "UTF-8").replace("+", "%20")

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val q = listOfNotNull(Matcher.searchTitle(track.title), track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }).joinToString(" ")
        val r = io(ctx) { c -> c.search(q).map { toTrack(it) } }
        if (r.isNotEmpty()) return r
        return io(ctx) { c -> c.search(Matcher.searchTitle(track.title)).map { toTrack(it) } }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx) { c -> c.create(name).let { Playlist(it.id, it.name, 0) } }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { io(ctx) { c -> c.delete(playlistId) } }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        io(ctx) { c -> if (playlistId == MusicProvider.LIKED_ID) c.like(tracks.map { it.id }, on = true) else c.add(playlistId, tracks.map { it.id }) }
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        io(ctx) { c -> if (playlistId == MusicProvider.LIKED_ID) c.like(tracks.map { it.id }, on = false) else c.remove(playlistId, tracks.map { it.id }) }
    }

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName("audiomack_web", slot))

    private fun toTrack(t: TrackDto) = Track(
        id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, isrc = t.isrc,
        uri = t.uri, explicit = t.explicit, year = t.year ?: 0,
    )

    private suspend fun <T> io(ctx: Env, block: (AudiomackWebClient) -> T): T = withContext(Dispatchers.IO) {
        if (!isConnected(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        try {
            block(AudiomackWebClient(ServerWebHost(ctx, id, cache(ctx))))
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            val why = if (e.message == AudiomackWebClient.EXPIRED) EXPIRED else e.message ?: e.javaClass.simpleName
            throw ProviderException("$displayName: $why", e)
        }
    }

    companion object {
        const val SERVICE = "audiomack_web"
        private val DOMAINS = listOf("audiomack.com")
        const val EXPIRED = "the Audiomack session has ended: paste fresh cookies in Services, Audiomack (web), and sign in again"
    }
}
