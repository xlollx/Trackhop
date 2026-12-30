package com.xlollx.songport.providers

import android.net.Uri
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.ConnectorLog.logged
import com.xlollx.songport.sync.Matcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement

/**
 * NetEase Cloud Music (网易云音乐) with an account, through music.163.com's web player, built into the
 * GitHub and F-Droid builds only (never Google Play, where a connector plugin that has it serves it).
 * The user signs in on NetEase's own page inside the app, after a notice that says NetEase suspends
 * accounts used by programs; the session is kept encrypted by the web connectors (NeteaseWebClient,
 * which also makes the writes slowly and stops at NetEase's first refusal).
 *
 * Playlists of one's own, the liked songs, saved albums and followed artists, read and written;
 * playlists renamed, put in order, deleted. Public links stay with [NeteaseProvider], which needs no
 * account. Same service id as the server's connector, so a sync means the same on both.
 */
class NeteaseBridgeProvider(override val slot: String = "") : MusicProvider, WebAccounts.Connector, StartsOver {
    override val serviceId = SERVICE
    override val displayName = if (BridgePlugin.builtIn) "NetEase Cloud Music (web)" else "NetEase Cloud Music (plugin)"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web"
    override val familyName: String get() = "NetEase Cloud Music"
    override val brandColor = BRAND
    override val noteName = "provider_note_netease_web"
    override val alpha = true
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    /** The liked songs are a playlist whose every number is listed: a shorter reading is refused. */
    override val likesComeWhole = true
    override val supportsAlbums = true
    override val supportsArtists = true
    /** Another account: where the WebView keeps profiles apart and the connectors take a slot (see [WebAccounts]). */
    override val supportsMultipleAccounts: Boolean get() = WebAccounts.allowed(STATUS)
    override val statusMethod: String get() = STATUS
    override val authDomain = "163.com"
    override val pluginBased = true
    /** One search at a time, unhurried: NetEase takes a burst for a program. */
    override val searchParallelism = 1
    override val searchSpacingMs: Long get() = 600
    /** The connectors list one NetEase playlist at a time. */
    override val readGate: String get() = SERVICE
    /** One call with the whole order; the client reads the playlist again first and keeps what is not in the order it is given. */
    override val canReorder: Boolean get() = true

    /** How this provider reaches the connectors; the tests answer in their place (an app unit test has no real Bundle). */
    internal var connectors: (Env, String, String?, Map<String, Any>) -> BridgePlugin.Answer? = { ctx, method, arg, extras ->
        BridgePlugin.call(ctx, method, arg, if (extras.isEmpty()) null else BridgePlugin.bundleOf(extras), slot)?.let { b ->
            // A session gone for good is told once ("sign in again"); a signed-in listing that answers ends that.
            com.xlollx.songport.sync.SessionKeepAlive.noticeAnswer(ctx, id, familyName, method, b)
            BridgePlugin.answer(b)
        }
    }

    /** Built in (GitHub, F-Droid), or through a connector plugin that knows it and has its sign-in (Google Play). */
    override fun isConfigured(ctx: Env): Boolean = AudiomackBridgeProvider.offered(BridgePlugin.builtIn, BridgePlugin.installed(ctx)) {
        runCatching { call(ctx, STATUS).has("connected") }.getOrDefault(false) && BridgePlugin.hasLogin(ctx, LOGIN_ACTION)
    }
    override fun isConnected(ctx: Env): Boolean = BridgePlugin.installed(ctx) && runCatching { call(ctx, STATUS).bool("connected") ?: false }.getOrDefault(false)
    override fun accountName(ctx: Env): String? = runCatching { call(ctx, STATUS).string("account") }.getOrNull()

    override fun startAuth(ctx: Env) = BridgePlugin.startLogin(ctx, LOGIN_ACTION, slot)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) { /* the sign-in screen keeps the session itself */ }
    override fun disconnect(ctx: Env) { runCatching { call(ctx, "netease.disconnect") } }
    override fun startOver(ctx: Env) { runCatching { call(ctx, "netease.reset") }.onFailure { disconnect(ctx) } }

    override suspend fun playlists(ctx: Env): List<Playlist> = io(ctx, "netease.playlists") { j ->
        j.arr.mapNotNull { p ->
            p["id"].str?.let { Playlist(it, p["name"].str ?: "", p["count"]?.long?.toInt() ?: -1, ownedByMe = p["owned"].bool != false, description = p["description"].str.orEmpty(), imageUrl = BridgeImages.of(p)) }
        }.logged(ctx, this, "playlists", j.arr.size)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val out = ArrayList<Track>()
        val same = BridgePlugin.OneListing()
        var offset: Int? = 0
        while (offset != null) {
            val a = call(ctx, "netease.tracks", playlistId, BridgePlugin.pageValues(offset!!, MusicProvider.readsFresh() && !same.restarted))
            if (same.changed(offset!!, a.int(BridgePlugin.LISTING))) { out.clear(); offset = 0; continue }
            out += parseJson(a.string("json") ?: "[]").arr.mapNotNull { toTrack(it) }
            offset = a.int("next")
        }
        out
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://music.163.com/#/search/m/?s=" + Uri.encode(query)

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        val kind = when (track.kind) { "" -> null; Track.KIND_ALBUM -> "album"; Track.KIND_ARTIST -> "artist"; else -> return emptyList() }
        suspend fun ask(q: String) = io(ctx, "netease.search", q, listOfNotNull(kind?.let { "kind" to it }).toMap()) { j -> j.arr.mapNotNull { toTrack(it) } }
        if (kind == "artist") return ask(track.title)
        val r = ask(listOfNotNull(Matcher.searchTitle(track.title), track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }).joinToString(" "))
        return r.ifEmpty { ask(Matcher.searchTitle(track.title)) }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx, "netease.create", null, mapOf("name" to name, "description" to description)) { j ->
            j["id"].str?.let { Playlist(it, name, 0, description = description) } ?: throw ProviderException("$displayName: playlist not created")
        }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) { withContext(Dispatchers.IO) { call(ctx, "netease.rename", playlistId, mapOf("name" to name)) } }
    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { withContext(Dispatchers.IO) { call(ctx, "netease.delete", playlistId) } }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { addTracksReportingPresent(ctx, playlistId, tracks) }

    /** The songs there already are said, not added again (NetEase keeps one of each); the ones it accepts and does not list are refused ones. */
    override suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> = withContext(Dispatchers.IO) {
        val present = LinkedHashSet<String>()
        val missing = LinkedHashSet<String>()
        tracks.chunked(CHUNK).forEach { chunk ->
            val a = call(ctx, "netease.add", playlistId, mapOf("ids" to chunk.map { it.id }.toTypedArray()))
            present += a.strings("present")
            missing += a.strings("missing")
        }
        if (missing.isNotEmpty()) throw TracksRefused(missing.associateWith { ctx.text("netease_not_taken") }, present)
        present
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = withContext(Dispatchers.IO) {
        tracks.chunked(CHUNK).forEach { chunk -> call(ctx, "netease.remove", playlistId, mapOf("ids" to chunk.map { it.id }.toTypedArray())) }
    }

    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        withContext(Dispatchers.IO) { call(ctx, "netease.reorder", playlistId, mapOf("ids" to ordered.map { it.id }.toTypedArray())) }
    }

    private fun toTrack(j: JsonElement?): Track? = Track(
        id = j["id"].str ?: return null,
        title = j["title"].str ?: return null,
        artists = j["artists"].arr.mapNotNull { it.str },
        album = j["album"].str ?: "",
        durationMs = j["durationMs"].long ?: 0,
        uri = j["uri"].str,
        explicit = j["explicit"].bool,
        addedAt = j["addedAt"].long ?: 0,
        year = j["year"].long?.toInt() ?: 0,
        available = j["available"].bool,
        kind = when (j["kind"].str) { "album" -> Track.KIND_ALBUM; "artist" -> Track.KIND_ARTIST; else -> "" },
    )

    private suspend fun <T> io(ctx: Env, method: String, arg: String? = null, extras: Map<String, Any> = emptyMap(), map: (JsonElement?) -> T): T =
        withContext(Dispatchers.IO) { map(parseJson(call(ctx, method, arg, extras).string("json") ?: "")) }

    private fun call(ctx: Env, method: String, arg: String? = null, extras: Map<String, Any> = emptyMap()): BridgePlugin.Answer {
        val a = try {
            connectors(ctx, method, arg, extras)
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}")
        } ?: throw ProviderException(if (BridgePlugin.installed(ctx)) "$displayName: no answer" else ctx.text("error_not_connected", displayName))
        a.string("error")?.let { throw ProviderException("$displayName: $it") }
        return a
    }

    companion object {
        const val SERVICE = "netease_web"
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.NETEASE_LOGIN"
        /** The status call of this service, which says whether the connectors take extra accounts. */
        const val STATUS = "netease.status"
        /** NetEase Cloud Music's red, as [NeteaseProvider] has it. */
        val BRAND = NeteaseProvider.brandColor
        /** What one call to the connectors writes: one batch of the client's. */
        private const val CHUNK = 50
    }
}
