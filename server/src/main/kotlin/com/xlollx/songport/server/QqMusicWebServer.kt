package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.ConnectorLog.logged
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.QqMusicProvider
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.QqMusicWebClient
import com.xlollx.songport.ytmbridge.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * QQ Music (QQ音乐) with an account, through y.qq.com's web player ([QqMusicWebClient], compiled from
 * :bridge), signed in with the site's cookies: the window of a browser, or pasted. Playlists of one's
 * own and the liked songs, read and written; no reorder, no rename. Whether QQ Music takes the changes
 * nobody has tried: each is read back. Unofficial: it can stop working when the site changes.
 */
class QqMusicWebServerProvider(override val slot: String = "") : CookieConnector {
    override val serviceId = SERVICE
    override val displayName = "QQ Music (web)"
    override val familyName: String get() = "QQ Music"
    override val brandColor = QqMusicProvider.brandColor
    override val noteName = "provider_note_qqmusic_web"
    override val alpha: Boolean get() = true
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    /** Another account: its own session, kv file and caches (see [ServerWebHost]). */
    override val supportsMultipleAccounts = true
    override val authDomain = "qq.com"
    /** One search at a time, unhurried: a search may take three calls. */
    override val searchParallelism = 1
    override val searchSpacingMs: Long get() = 400
    override val canRenamePlaylists: Boolean get() = false
    override val canDeletePlaylists: Boolean get() = canWrite
    override val cookieSite = "y.qq.com"
    override val cookieExample = "uin=…; qm_keyst=…"
    override val pasteLabel get() = tx("web_qqmusic_session")
    override val pasteHelp get() = """<p class="muted">${th("web_qqmusic_steps")}</p>"""

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }

    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: the site must list the account's playlists. */
    override suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?) {
        val all = QqMusicWebClient.KEY_COOKIES.firstNotNullOfOrNull { pastedCookies(pasted, listOf("qq.com"), it) } ?: pasted
        // Only the cookies the calls need are kept, whatever of qq.com came with them.
        val cookies = QqMusicWebClient.sessionIn(all) ?: throw ProviderException(tx("web_qqmusic_no_session"))
        val probe = Tokens(accessToken = cookies, userName = "QQ Music", extra = browser?.extra().orEmpty())
        val kv = cache(ctx)
        kv.clear()
        val account = withContext(Dispatchers.IO) {
            try {
                QqMusicWebClient(ServerWebHost(ctx, id, kv, probe)).probe()
            } catch (e: Exception) {
                kv.clear()
                throw if (e is BridgeException) ProviderException("$displayName: ${e.message}", e) else e
            }
        }
        ctx.tokens.set(id, probe.copy(userName = account))
    }

    /** The twice-daily keep-alive and "Reconnect": one signed-in call (the account's playlists). */
    override suspend fun keepAlive(ctx: Env): com.xlollx.songport.providers.KeepAlive =
        com.xlollx.songport.providers.KeepAlive.probe(ctx, this) { io(ctx) { it.probe() } }

    override fun disconnect(ctx: Env) {
        ctx.tokens.clear(id)
        cache(ctx).clear()
        BrowserEngine.forget(ctx.dataDir, id)
    }

    override suspend fun playlists(ctx: Env): List<Playlist> =
        io(ctx) { c -> c.playlists().map { Playlist(it.id, it.name, it.count, ownedByMe = it.owned, description = it.description, imageUrl = it.image) } }.logged(ctx, this, "playlists")

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = io(ctx) { c ->
        c.tracks(playlistId).map { toTrack(it) }
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://y.qq.com/n/ryqq/search?w=" + URLEncoder.encode(query, "UTF-8").replace("+", "%20") + "&t=song"

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        suspend fun ask(q: String) = io(ctx) { c -> c.search(q).map { toTrack(it) } }
        val r = ask(listOfNotNull(Matcher.searchTitle(track.title), track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }).joinToString(" "))
        return r.ifEmpty { ask(Matcher.searchTitle(track.title)) }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx) { c -> c.create(name).let { Playlist(it.id, it.name, 0) } }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { io(ctx) { c -> c.delete(playlistId) } }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { addTracksReportingPresent(ctx, playlistId, tracks) }

    /** The songs there already are said, not added again (QQ Music keeps one of each); the ones it accepts and does not list are refused ones. */
    override suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        if (tracks.isEmpty()) return emptySet()
        val a = io(ctx) { c -> c.add(playlistId, tracks.map { it.id }) }
        if (a.missing.isNotEmpty()) throw TracksRefused(a.missing.associateWith { ctx.text("qqmusic_not_taken") }, a.had.toSet())
        return a.had.toSet()
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val kept = removeTracksReportingKept(ctx, playlistId, tracks)
        if (kept.isNotEmpty()) throw ProviderException(ctx.text("removal_still_listed", displayName))
    }

    /** The songs QQ Music still lists after the removal: read back by the client. */
    override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> =
        if (tracks.isEmpty()) emptySet() else io(ctx) { c -> c.remove(playlistId, tracks.map { it.id }) }.toSet()

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName(SERVICE, slot))

    private fun toTrack(t: TrackDto) = Track(
        id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, uri = t.uri,
        year = t.year ?: 0,
    )

    private suspend fun <T> io(ctx: Env, block: (QqMusicWebClient) -> T): T = withContext(Dispatchers.IO) {
        if (!isConnected(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        try {
            block(QqMusicWebClient(ServerWebHost(ctx, id, cache(ctx))))
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    companion object {
        const val SERVICE = "qqmusic_web"
    }
}
