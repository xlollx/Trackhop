package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.TrackDto
import com.xlollx.songport.ytmbridge.TunefindWebClient
import com.xlollx.songport.ytmbridge.YtmCookies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * Tunefind with an account, through the website ([TunefindWebClient], compiled from :bridge): the
 * cookies of a browser signed in to tunefind.com, pasted once. Two read-only sources, "Songs I
 * favourited on Tunefind" and "New songs from titles I follow", read again at each scheduled run.
 * Unofficial, experimental: it can stop working when the site changes.
 */
class TunefindWebServerProvider(override val slot: String = "") : CookieConnector {
    override val serviceId = SERVICE
    override val displayName = "Tunefind (web)"
    override val familyName: String get() = "Tunefind"
    override val brandColor = 0xFF1DB6A8
    override val noteName = "provider_note_tunefind_web"
    override val alpha: Boolean get() = true
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val supportsMultipleAccounts = true
    override val authDomain = "tunefind.com"
    override val searchParallelism = 1
    override val cookieSite = "tunefind.com"
    override val cookieExample = "cookie: …"

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }
    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: the site must say the cookies are signed in. */
    override suspend fun connect(ctx: Env, pasted: String, userAgent: String?) {
        val cookies = YtmCookies.header(pasted, listOf("tunefind.com"))?.takeIf { it.isNotBlank() } ?: throw ProviderException(
            "These hold no Tunefind cookies. Copy them from a browser where you are signed in to tunefind.com.",
        )
        val extra = pastedUserAgent(userAgent)?.let { mapOf(ServerWebHost.UA to it) } ?: emptyMap()
        val kv = cache(ctx)
        kv.clear()
        val account = withContext(Dispatchers.IO) {
            try {
                TunefindWebClient(ServerWebHost(ctx, id, kv, Tokens(accessToken = cookies, userName = "Tunefind", extra = extra))).probe()
            } catch (e: Exception) {
                throw if (e is BridgeException) ProviderException("$displayName: ${e.message}", e) else e
            }
        }
        ctx.tokens.set(id, Tokens(accessToken = cookies, userName = account, extra = extra))
    }

    override fun disconnect(ctx: Env) {
        ctx.tokens.clear(id)
        cache(ctx).clear()
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = listOf(
        Playlist(FAVOURITES, ctx.text("tunefind_favourites"), -1, ownedByMe = false),
        Playlist(FOLLOWING, ctx.text("tunefind_following"), -1, ownedByMe = false),
    )

    override fun canRead(ctx: Env, playlistId: String) = playlistId == FAVOURITES || playlistId == FOLLOWING

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        Playlist(playlistId, ctx.text(if (playlistId == FOLLOWING) "tunefind_following" else "tunefind_favourites"), -1, ownedByMe = false)

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> =
        io(ctx) { c -> (if (playlistId == FOLLOWING) c.newSongs() else c.favourites()).map { toTrack(it) } }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://www.tunefind.com/search?q=" + URLEncoder.encode(query, "UTF-8").replace("+", "%20")

    /** Never a destination. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_read_only", displayName))

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName("tunefind_web", slot))

    private fun toTrack(t: TrackDto) = Track(id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, links = t.links)

    private suspend fun <T> io(ctx: Env, block: (TunefindWebClient) -> T): T = withContext(Dispatchers.IO) {
        if (!isConnected(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        try {
            block(TunefindWebClient(ServerWebHost(ctx, id, cache(ctx))))
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    companion object {
        const val SERVICE = "tunefind_web"
        const val FAVOURITES = "favourites"
        const val FOLLOWING = "following"
    }
}
