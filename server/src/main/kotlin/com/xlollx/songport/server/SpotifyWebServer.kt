package com.xlollx.songport.server

import com.xlollx.songport.providers.ConnectorLog.logged
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.LikedCount
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.OwnFile
import com.xlollx.songport.sync.OwnFiles
import com.xlollx.songport.sync.Reorder
import com.xlollx.songport.sync.SpotifyConcerts
import com.xlollx.songport.ytmbridge.BridgeException
import com.xlollx.songport.ytmbridge.OwnFileDto
import com.xlollx.songport.ytmbridge.PlaylistDto
import com.xlollx.songport.ytmbridge.RemoveItem
import com.xlollx.songport.ytmbridge.SpotifyWebClient
import com.xlollx.songport.ytmbridge.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * Spotify without a developer key on the server: the app's own web client (SpotifyWebClient, compiled
 * from :bridge), signed in with the cookies of a browser where the user is signed in to
 * open.spotify.com. Everything goes through the web player's backend, as in the app.
 *
 * The bearer is read from the player page fetched with the cookies (its `session` block), the
 * first of the app's ways to get it; since the page stopped carrying it, from the web player itself
 * run in the browser (BrowserEngine: Desktop's own browser, or a Chromium next to Docker),
 * where there is one. A page that answers as a visitor means the cookies have ended. Unofficial, like the
 * app's connector: Spotify's terms do not allow it and it can stop working when the player changes.
 *
 * Same service id and the same mapping as the app's connector (SpotifyBridgeProvider and the
 * Bridge's `spotify.*` methods), so a sync means the same thing on both.
 */
class SpotifyWebServerProvider(override val slot: String = "") : CookieConnector {
    override val serviceId = SERVICE
    override val displayName = "Spotify (web)"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web"
    override val familyName: String get() = "Spotify"
    override val brandColor = 0xFF1DB954
    override val noteName = "provider_note_spotify_bridge"
    override val alpha: Boolean get() = true
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsAlbums = true
    override val supportsArtists = true
    /** Another account: its own cookies, kv file and caches (see [ServerWebHost]). */
    override val supportsMultipleAccounts = true
    override val canReorder = true
    override val canSetVisibility = true
    override val detectsUnplayable = true
    override val authDomain = "spotify.com"
    /** The player's gateway is quick to say 429 to bursts: two searches at a time, as in the app. */
    override val searchParallelism = 2
    override val cookieSite = "open.spotify.com"
    override val cookieExample = "sp_dc=…; sp_key=…; sp_t=…"

    override fun isConfigured(ctx: Env): Boolean = true
    override fun isConnected(ctx: Env): Boolean = session(ctx) != null
    override fun accountName(ctx: Env): String? = ctx.tokens.get(id)?.userName?.takeIf { it.isNotBlank() }

    /** Signing in is pasting cookies in the web page. */
    override fun startAuth(ctx: Env) = ctx.startAuth(this, AuthMode.CREDENTIALS)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}

    /** Checked before saving: the page must hand out a signed-in bearer, and the account page names who it is. */
    override suspend fun connect(ctx: Env, pasted: String, browser: BrowserIdentity?) {
        val cookies = pastedCookies(pasted, DOMAINS, "sp_dc") ?: throw ProviderException(
            tx("web_these_cookies_hold_no_signed_in_3"),
        )
        val probe = Tokens(accessToken = cookies, extra = browser?.extra().orEmpty())
        val kv = cache(ctx)
        val (userId, name) = withContext(Dispatchers.IO) {
            // A new session: what the last one left (the page, the account id, the client token) goes.
            forget(ctx, kv)
            try {
                val host = Host(ctx, kv, probe)
                host.bearer()
                SpotifyWebClient(host).profile()
            } catch (e: Exception) {
                forget(ctx, kv)
                throw if (e is BridgeException) ProviderException("$displayName: ${e.message}", e) else e
            }
        }
        ctx.tokens.set(id, probe.copy(userId = userId.orEmpty(), userName = name.orEmpty()))
    }

    /** The twice-daily keep-alive and "Reconnect": one signed-in call (the player page read with the cookies: a signed-out visitor is a session gone). */
    override suspend fun keepAlive(ctx: Env): com.xlollx.songport.providers.KeepAlive =
        com.xlollx.songport.providers.KeepAlive.probe(ctx, this) { io(ctx) { c -> if (c.page().isAnonymous) throw BridgeException(EXPIRED) } }

    override fun disconnect(ctx: Env) {
        ctx.tokens.clear(id)
        forget(ctx, cache(ctx))
        BrowserEngine.forget(ctx.dataDir, id)
    }

    override suspend fun playlists(ctx: Env): List<Playlist> = io(ctx) { c -> c.libraryPlaylists().map { toPlaylist(it) } }.logged(ctx, this, "playlists")

    override val readsFolders: Boolean get() = true

    override suspend fun playlistFolders(ctx: Env): com.xlollx.songport.providers.MusicProvider.FolderMap = io(ctx) { c -> c.libraryFolders() }.let { f ->
        com.xlollx.songport.providers.MusicProvider.FolderMap(f.of.mapValues { (_, l) -> l.map { com.xlollx.songport.model.PlaylistFolder(it.id, it.name) } }, f.whole)
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = io(ctx) { c -> toPlaylist(c.playlistInfo(playlistId)) }

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = io(ctx) { c -> c.version(playlistId) }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = io(ctx) { c ->
        when (playlistId) {
            MusicProvider.LIKED_ID -> c.liked().also { l ->
                likedRead = l.total?.let { LikedCount(it, l.skipped.map { s -> toTrack(s) }) }
                ownFiles[playlistId] = files(l.files)
            }.tracks
            MusicProvider.ALBUMS_ID -> c.libraryItems("album")
            MusicProvider.ARTISTS_ID -> c.libraryItems("artist")
            else -> c.playlist(playlistId).also { p -> ownFiles[playlistId] = files(p.files) }.tracks
        }.map { toTrack(it) }
    }

    /** The user's own files of each playlist, as its last listing gave them ([tracks]). */
    private val ownFiles = java.util.concurrent.ConcurrentHashMap<String, List<OwnFile>>()

    override fun ownFiles(playlistId: String): List<OwnFile> = ownFiles[playlistId].orEmpty()

    private fun files(read: List<OwnFileDto>): List<OwnFile> = read.mapNotNull { f ->
        OwnFiles.track(f.uri, f.title, f.artists, f.album, f.durationMs, f.addedAt ?: 0)?.let { OwnFile(it, f.before) }
    }

    /** What the last listing of Liked songs counted ([tracks]): the service's total and the entries it listed that could not be read; null before one, or when it gave no total. */
    @Volatile private var likedRead: LikedCount? = null

    override suspend fun likedCount(ctx: Env): LikedCount? = likedRead

    /** Reads only until the tracks turn up, from the end of the playlist where a sync adds them. */
    override suspend fun findEntries(ctx: Env, playlistId: String, tracks: List<Track>, seen: (List<Track>) -> Unit): List<Track> {
        if (MusicProvider.isLibrary(playlistId)) return super.findEntries(ctx, playlistId, tracks, seen)
        val ids = tracks.mapTo(HashSet()) { it.id }
        return io(ctx) { c -> c.findEntries(playlistId, ids).map { toTrack(it) } }.also(seen)
    }

    override suspend fun track(ctx: Env, trackId: String): Track? = io(ctx) { c -> c.track(trackId)?.let { toTrack(it) } }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://open.spotify.com/search/" + URLEncoder.encode(query, "UTF-8").replace("+", "%20")

    /**
     * What the user plays most in [period], as the player's profile page ranks it (the app's
     * `spotify.top`): a ranking, no counts. For the Wrapped and the poster (Features.v2).
     */
    suspend fun listening(ctx: Env, period: Listening.Period): Listening.Report {
        val range = Listening.spotifyWebRange(period) ?: throw ProviderException(tx("web_no_top_songs_for", displayName, period.key))
        return io(ctx) { c ->
            val top = c.top(range)
            Listening.Report(tracks = top.tracks.map { Listening.Play(toTrack(it)) }, artists = top.artists.filter { it.isNotBlank() }.map { Listening.ArtistPlays(it) })
        }
    }

    /** [artist]'s upcoming dates on their Spotify page; empty when the player's search finds no artist of that name. For Concerts (SpotifyConcertsServer). */
    suspend fun concertDates(ctx: Env, artist: String): List<SpotifyConcerts.Date> = io(ctx) { c ->
        val uri = c.artistUri(artist) ?: return@io emptyList()
        c.concerts(uri).map { SpotifyConcerts.Date(it.uri, it.title, it.start, it.city, it.venue, it.country) }
    }

    /** One concert's own page (venue, city, country); null when it holds no concert. */
    suspend fun concertDetails(ctx: Env, uri: String): SpotifyConcerts.Date? = io(ctx) { c ->
        c.concert(uri)?.let { SpotifyConcerts.Date(it.uri, it.title, it.start, it.city, it.venue, it.country) }
    }

    override fun rehydrate(track: Track): Track = track.copy(uri = track.uri ?: uriOf(track))

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        val kind = when (track.kind) { Track.KIND_ALBUM -> "album"; Track.KIND_ARTIST -> "artist"; Track.KIND_PODCAST -> return emptyList(); else -> null }
        val q = when (kind) {
            "artist" -> track.title
            else -> listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }, Matcher.searchTitle(track.title)).joinToString(" ")
        }
        val r = io(ctx) { c -> c.search(q, kind).map { toTrack(it) } }
        if (r.isNotEmpty() || kind != null) return r
        // The plain title, when artist and title together found nothing (features, remixes).
        return io(ctx) { c -> c.search(Matcher.searchTitle(track.title), kind).map { toTrack(it) } }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx) { c -> toPlaylist(c.createPlaylist(name, description)) }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) { io(ctx) { it.renamePlaylist(playlistId, name) } }

    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        val moves = Reorder.moves(current.map { it.id }, ordered.map { it.id })
        if (moves.isEmpty()) return
        io(ctx) { it.moveListed(playlistId, moves.map { (from, to) -> from to Reorder.insertBefore(from, to) }, current.map { t -> t.id }) }
    }

    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) { io(ctx) { it.setPublic(playlistId, public) } }

    override val canSetCover = true
    override val coverIsV2 = true
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) { io(ctx) { it.setCover(playlistId, jpeg) } }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { io(ctx) { it.deletePlaylist(playlistId) } }

    /** The gap between two liked songs: a little over a second, so each gets its own second (#34). */
    @Volatile var likedSpacingMs = 1_050L
    @Volatile private var lastLikedSave = 0L
    override fun addSpacingMs(playlistId: String): Long = if (playlistId == MusicProvider.LIKED_ID) likedSpacingMs else 0

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        OwnFiles.refuse(tracks, displayName)
        if (tracks.isEmpty()) return
        // Liked songs: one per call, a second apart, oldest first, or Spotify shuffles those saved in
        // the same second (issue #34). Only when the job keeps the order.
        if (playlistId == MusicProvider.LIKED_ID && MusicProvider.addsInOrder()) {
            for (t in tracks) {
                val wait = lastLikedSave + likedSpacingMs - System.currentTimeMillis()
                if (wait > 0) kotlinx.coroutines.delay(wait)
                io(ctx) { c -> c.addToLibrary(listOf(uriOf(t))) }
                lastLikedSave = System.currentTimeMillis()
            }
            return
        }
        val uris = tracks.map { uriOf(it) }
        io(ctx) { c -> if (playlistId in LIBRARY) c.addToLibrary(uris) else c.addToPlaylist(playlistId, uris) }
    }

    /** Entries go by a lasting id (or the track's own): one read a few minutes ago names the same entry, or none. */
    override val keepsEntryIds: Boolean get() = true
    override fun entryProof(playlistId: String) = MusicProvider.EntryProof.ADDED_DATE

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        OwnFiles.refuse(tracks, displayName)
        if (tracks.isEmpty()) return
        io(ctx) { c ->
            // Library entries go by uri; playlist entries by their uid, which the client looks up when missing.
            if (playlistId in LIBRARY) c.removeFromLibrary(tracks.map { uriOf(it) })
            else c.removeFromPlaylist(playlistId, tracks.map { RemoveItem(it.id, it.itemId) })
        }
    }

    // ------------------------------------------------------------------ plumbing

    private fun session(ctx: Env): Tokens? = ctx.tokens.get(id)?.takeIf { it.accessToken.isNotBlank() }

    private fun cache(ctx: Env): KeyValues = ctx.keyValues(ServerWebHost.kvName("spotify_web", slot))

    /** Drops what the client keeps for this account's session: its cached values and its player page (process-wide, under this account's scope). */
    private fun forget(ctx: Env, kv: KeyValues) {
        kv.clear()
        SpotifyWebClient.dropPage(ServerWebHost.scope(ctx, id))
    }

    private fun uriOf(t: Track): String = t.uri ?: when (t.kind) {
        Track.KIND_ALBUM -> "spotify:album:${t.id}"
        Track.KIND_ARTIST -> "spotify:artist:${t.id}"
        Track.KIND_PODCAST -> "spotify:show:${t.id}"
        else -> "spotify:track:${t.id}"
    }

    private fun toPlaylist(p: PlaylistDto) = Playlist(p.id, p.name, p.count, ownedByMe = p.owned, description = p.description, imageUrl = p.image)

    /** The same fields the app reads from the Bridge's answer. */
    private fun toTrack(t: TrackDto): Track = Track(
        id = t.id,
        title = t.title,
        artists = t.artists,
        album = t.album,
        durationMs = t.durationMs,
        itemId = t.setVideoId,
        uri = t.uri ?: "spotify:track:${t.id}",
        explicit = t.explicit,
        addedAt = t.addedAt ?: 0,
        year = t.year ?: 0,
        kind = when (t.kind) { "album" -> Track.KIND_ALBUM; "artist" -> Track.KIND_ARTIST; else -> "" },
        available = t.available,
        artistIds = t.artistIds,
    )

    /** A blocking client call off the caller's thread, its failure worded as the app words it. */
    internal suspend fun <T> io(ctx: Env, block: (SpotifyWebClient) -> T): T = withContext(Dispatchers.IO) {
        if (session(ctx) == null) throw ProviderException(ctx.text("error_not_connected", displayName))
        try {
            block(SpotifyWebClient(Host(ctx, cache(ctx))))
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /**
     * The bearer from the player page only: the page is fetched with the cookies (and cached a few
     * minutes by the client), and fetched again when its bearer is about to end or was refused.
     */
    private inner class Host(private val env: Env, kv: KeyValues, fixed: Tokens? = null) : ServerWebHost(env, id, kv, fixed), SpotifyWebClient.Host {
        override fun bearer(): String {
            val client = SpotifyWebClient(this)
            var page = client.page()
            if (page.accessToken != null && page.expiresAt - 90_000 < System.currentTimeMillis()) {
                SpotifyWebClient.dropPage(cacheScope)
                page = client.page()
            }
            if (page.isAnonymous) throw BridgeException(EXPIRED)
            page.accessToken?.let { return it }
            // The page no longer carries it (Spotify's change, 11/2026): the web player, run in the hidden
            // browser where there is one (BrowserEngine), hands it out as in the app.
            engineBearer()?.let { return it }
            // Said plainly, with the way that works meanwhile.
            throw ProviderException(env.text(UNAVAILABLE), BridgeException(NO_TOKEN))
        }

        /** The player's token from the browser, kept until a minute and a half before its end; null without the engine. */
        private fun engineBearer(): String? {
            if (!EngineSessions.maySeed(env, id)) return null
            // One player at a time per account: parallel searches wait for the first one's token.
            synchronized(engineTurn.computeIfAbsent(cacheScope) { Any() }) {
                val now = System.currentTimeMillis()
                get(ENGINE_TOKEN)?.let { t -> if ((get(ENGINE_TOKEN_END)?.toLongOrNull() ?: 0) - 90_000 > now) return t }
                // A player that gave nothing is left alone for a while, longer each time: 1, 5, then 30 minutes.
                engineFailed[cacheScope]?.let { (at, times) -> if (now - at < PAUSES[minOf(times, PAUSES.size) - 1]) return null }
                val cookies = cookies() ?: return null
                val seen = SpotifyPlayerToken.capture(env, id, cookies) ?: return null
                if (seen.anonymous) throw BridgeException(EXPIRED)
                seen.clientToken?.let { SpotifyWebClient(this).rememberClientToken(it, now + 13L * 24 * 3600_000) }
                seen.appVersion?.let { put("appVersion", it) }
                val t = seen.token ?: run { engineFailed.compute(cacheScope) { _, was -> now to (was?.second ?: 0) + 1 }; return null }
                engineFailed.remove(cacheScope)
                put(ENGINE_TOKEN, t.value)
                put(ENGINE_TOKEN_END, t.expiresAt.toString())
                return t.value
            }
        }

        override fun bearerRefused() {
            SpotifyWebClient.dropPage(cacheScope)
            put(ENGINE_TOKEN, null)
        }
    }

    companion object {
        const val SERVICE = "spotify_bridge"
        /** The hidden player's token and its end, in the account's kv. */
        private const val ENGINE_TOKEN = "engineBearer"
        private const val ENGINE_TOKEN_END = "engineBearerEnd"
        /** When the player last gave nothing, and how many times in a row. */
        private val engineFailed = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()
        private val PAUSES = longArrayOf(60_000, 5 * 60_000, 30 * 60_000)
        private val engineTurn = java.util.concurrent.ConcurrentHashMap<String, Any>()
        private val DOMAINS = listOf("spotify.com")
        private val LIBRARY = setOf(MusicProvider.LIKED_ID, MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID)
        const val EXPIRED = "the cookies have expired (open.spotify.com answers as a signed-out visitor): paste fresh ones in Services, Spotify (web)"
        /**
         * Whether Spotify (web) can sign in from Desktop and Docker: not since Spotify's change of 11/2026, its
         * player page carries no token. The one place that says it: while false nobody is sent there from
         * Spotify's own page, and its page and its card in the chooser say [UNAVAILABLE] first. Connecting stays possible.
         */
        @Volatile var worksHere = false
        /** What Desktop and Docker say while the player page carries no token (strings.xml). */
        const val UNAVAILABLE = "web_spotify_web_unavailable"
        const val NO_TOKEN = "open.spotify.com sent no access token with its page (Spotify may have changed the page; the app's hidden browser has other ways to get one, the server has not)"
    }
}
