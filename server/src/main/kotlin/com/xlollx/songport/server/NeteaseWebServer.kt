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
import com.xlollx.songport.providers.NeteaseProvider
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.NeteaseWebClient
import com.xlollx.songport.ytmbridge.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * NetEase Cloud Music (网易云音乐) with an account, through music.163.com's web player
 * ([NeteaseWebClient], compiled from :bridge), signed in with the site's `MUSIC_U` cookie: the window
 * of a browser, or pasted. Playlists of one's own, liked songs, saved albums and followed artists,
 * read and written. NetEase suspends accounts it takes for programs, which [RiskNotice] says before
 * the first sign-in. Unofficial: it can stop working when the site changes.
 */
class NeteaseWebServerProvider(override val slot: String = "") : CookieConnector {
    override val serviceId = SERVICE
    override val displayName = "NetEase Cloud Music (web)"
    override val familyName: String get() = "NetEase Cloud Music"
    override val brandColor = NeteaseProvider.brandColor
    override val noteName = "provider_note_netease_web"
    override val alpha: Boolean get() = true
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsAlbums = true
    override val supportsArtists = true
    /** Another account: its own session, kv file and caches (see [ServerWebHost]). */
    override val supportsMultipleAccounts = true
    override val authDomain = "163.com"
    /** One search at a time, unhurried: NetEase takes a burst for a program. */
    override val searchParallelism = 1
    override val searchSpacingMs: Long get() = 600
    override val canReorder: Boolean get() = true
    override val cookieSite = "music.163.com"
    override val cookieExample = "MUSIC_U=…; __csrf=…"
    override val pasteLabel get() = tx("web_netease_session")
    override val pasteHelp get() = """<p class="muted">${th("web_netease_steps")}</p>"""
    override val riskName get() = "web_netease_risk"

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = ctx.tokens.get(id)?.accessToken?.isNotBlank() == true
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }

    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: the site must say whose account it is. */
    override suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?) {
        val all = pastedCookies(pasted, listOf("163.com"), NeteaseWebClient.SESSION_COOKIE) ?: pasted
        // Only the two cookies the calls need are kept, whatever came with them.
        val cookies = NeteaseWebClient.sessionIn(all) ?: throw ProviderException(tx("web_netease_no_session"))
        val probe = Tokens(accessToken = cookies, userName = "NetEase Cloud Music", extra = browser?.extra().orEmpty())
        val kv = cache(ctx)
        kv.clear()
        val account = withContext(Dispatchers.IO) {
            try {
                NeteaseWebClient(ServerWebHost(ctx, id, kv, probe)).probe()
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
        RiskNotice.withdraw(ctx, this)
        BrowserEngine.forget(ctx.dataDir, id)
    }

    override suspend fun playlists(ctx: Env): List<Playlist> =
        io(ctx) { c -> c.playlists().map { Playlist(it.id, it.name, it.count, ownedByMe = it.owned, description = it.description, imageUrl = it.image) } }.logged(ctx, this, "playlists")

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = io(ctx) { c ->
        when (playlistId) {
            MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID -> c.library(artists = playlistId == MusicProvider.ARTISTS_ID)
            else -> c.tracks(playlistId)
        }.map { toTrack(it) }
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://music.163.com/#/search/m/?s=" + URLEncoder.encode(query, "UTF-8").replace("+", "%20")

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        val kind = when (track.kind) { "" -> null; Track.KIND_ALBUM -> "album"; Track.KIND_ARTIST -> "artist"; else -> return emptyList() }
        suspend fun ask(q: String) = io(ctx, needsSession = false) { c -> c.search(q, kind).map { toTrack(it) } }
        if (kind == "artist") return ask(track.title)
        val r = ask(listOfNotNull(Matcher.searchTitle(track.title), track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }).joinToString(" "))
        return r.ifEmpty { ask(Matcher.searchTitle(track.title)) }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx) { c -> c.create(name, description).let { Playlist(it.id, it.name, 0, description = description) } }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) { io(ctx) { c -> c.rename(playlistId, name) } }
    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { io(ctx) { c -> c.delete(playlistId) } }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { addTracksReportingPresent(ctx, playlistId, tracks) }

    /** The songs there already are said, not added again (NetEase keeps one of each); the ones it accepts and does not list are refused ones. */
    override suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> {
        if (tracks.isEmpty()) return emptySet()
        val ids = tracks.map { it.id }
        if (MusicProvider.libraryKind(playlistId) != null) { io(ctx) { c -> c.keep(ids, artists = playlistId == MusicProvider.ARTISTS_ID, on = true) }; return emptySet() }
        val a = io(ctx) { c -> c.add(playlistId, ids) }
        if (a.missing.isNotEmpty()) throw TracksRefused(a.missing.associateWith { ctx.text("netease_not_taken") }, a.had.toSet())
        return a.had.toSet()
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val ids = tracks.map { it.id }
        io(ctx) { c -> if (MusicProvider.libraryKind(playlistId) != null) c.keep(ids, artists = playlistId == MusicProvider.ARTISTS_ID, on = false) else c.remove(playlistId, ids) }
    }

    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { io(ctx) { c -> c.reorder(playlistId, ordered.map { it.id }) } }

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName(SERVICE, slot))

    private fun toTrack(t: TrackDto) = Track(
        id = t.id, title = t.title, artists = t.artists, album = t.album, durationMs = t.durationMs, uri = t.uri,
        explicit = t.explicit, available = t.available, year = t.year ?: 0, addedAt = t.addedAt ?: 0,
        kind = when (t.kind) { "album" -> Track.KIND_ALBUM; "artist" -> Track.KIND_ARTIST; else -> "" },
    )

    private suspend fun <T> io(ctx: Env, needsSession: Boolean = true, block: (NeteaseWebClient) -> T): T = withContext(Dispatchers.IO) {
        if (needsSession && !isConnected(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        try {
            block(NeteaseWebClient(ServerWebHost(ctx, id, cache(ctx))))
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    companion object {
        const val SERVICE = "netease_web"
    }
}

/**
 * A connector whose sign-in may cost more than with the others ([CookieConnector.riskName]): said in
 * plain words before any way to sign in is shown, and asked again after a sign-out. The answer stays
 * on this server, in no report and no backup.
 */
internal object RiskNotice {
    private fun kept(env: Env, p: MusicProvider): KeyValues = env.keyValues("risk_notice_${p.serviceId}")
    fun asks(env: Env, p: MusicProvider): Boolean = p is CookieConnector && p.riskName != null && !p.isConnected(env) && kept(env, p)["day"].isNullOrEmpty()
    fun accept(env: Env, p: MusicProvider) { if ((p as? CookieConnector)?.riskName != null) kept(env, p)["day"] = java.time.LocalDate.now().toString() }
    fun withdraw(env: Env, p: MusicProvider) = kept(env, p).clear()
}
