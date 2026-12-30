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
 * QQ Music (QQ音乐) with an account, through y.qq.com's web player, built into the GitHub and F-Droid
 * builds only (never Google Play, where a connector plugin that has it serves it). The user signs in on
 * the site's own page inside the app, with QQ or WeChat; the session is kept encrypted by the web
 * connectors (QqMusicWebClient).
 *
 * Playlists of one's own and the liked songs, read and written; playlists created and deleted. No
 * reorder and no rename. Whether QQ Music takes the changes without its page's signature nobody has
 * tried: each one is read back, and one it did not make is said. Public links stay with
 * [QqMusicProvider], which needs no account. Same service id as the server's connector.
 */
class QqMusicBridgeProvider(override val slot: String = "") : MusicProvider, WebAccounts.Connector, StartsOver {
    override val serviceId = SERVICE
    override val displayName = if (BridgePlugin.builtIn) "QQ Music (web)" else "QQ Music (plugin)"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web"
    override val familyName: String get() = "QQ Music"
    override val brandColor = BRAND
    override val noteName = "provider_note_qqmusic_web"
    override val alpha = true
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    /** The liked songs are a playlist that says how many it has: a shorter reading is refused. */
    override val likesComeWhole = true
    /** Another account: where the WebView keeps profiles apart and the connectors take a slot (see [WebAccounts]). */
    override val supportsMultipleAccounts: Boolean get() = WebAccounts.allowed(STATUS)
    override val statusMethod: String get() = STATUS
    override val authDomain = "qq.com"
    override val pluginBased = true
    /** One search at a time, unhurried: a search may take three calls. */
    override val searchParallelism = 1
    override val searchSpacingMs: Long get() = 400
    /** The connectors list one QQ Music playlist at a time. */
    override val readGate: String get() = SERVICE
    override val canRenamePlaylists: Boolean get() = false
    override val canDeletePlaylists: Boolean get() = canWrite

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
    override fun disconnect(ctx: Env) { runCatching { call(ctx, "qqmusic.disconnect") } }
    override fun startOver(ctx: Env) { runCatching { call(ctx, "qqmusic.reset") }.onFailure { disconnect(ctx) } }

    override suspend fun playlists(ctx: Env): List<Playlist> = io(ctx, "qqmusic.playlists") { j ->
        j.arr.mapNotNull { p ->
            p["id"].str?.let { Playlist(it, p["name"].str ?: "", p["count"]?.long?.toInt() ?: -1, ownedByMe = p["owned"].bool != false, description = p["description"].str.orEmpty(), imageUrl = BridgeImages.of(p)) }
        }.logged(ctx, this, "playlists", j.arr.size)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val out = ArrayList<Track>()
        val same = BridgePlugin.OneListing()
        var offset: Int? = 0
        while (offset != null) {
            val a = call(ctx, "qqmusic.tracks", playlistId, BridgePlugin.pageValues(offset!!, MusicProvider.readsFresh() && !same.restarted))
            if (same.changed(offset!!, a.int(BridgePlugin.LISTING))) { out.clear(); offset = 0; continue }
            out += parseJson(a.string("json") ?: "[]").arr.mapNotNull { toTrack(it) }
            offset = a.int("next")
        }
        out
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://y.qq.com/n/ryqq/search?w=" + Uri.encode(query) + "&t=song"

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        suspend fun ask(q: String) = io(ctx, "qqmusic.search", q) { j -> j.arr.mapNotNull { toTrack(it) } }
        val r = ask(listOfNotNull(Matcher.searchTitle(track.title), track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }).joinToString(" "))
        return r.ifEmpty { ask(Matcher.searchTitle(track.title)) }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx, "qqmusic.create", null, mapOf("name" to name)) { j ->
            j["id"].str?.let { Playlist(it, name, 0) } ?: throw ProviderException("$displayName: playlist not created")
        }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) { withContext(Dispatchers.IO) { call(ctx, "qqmusic.delete", playlistId) } }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { addTracksReportingPresent(ctx, playlistId, tracks) }

    /** The songs there already are said, not added again (QQ Music keeps one of each); the ones it accepts and does not list are refused ones. */
    override suspend fun addTracksReportingPresent(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> = withContext(Dispatchers.IO) {
        val present = LinkedHashSet<String>()
        val missing = LinkedHashSet<String>()
        tracks.chunked(CHUNK).forEach { chunk ->
            val a = call(ctx, "qqmusic.add", playlistId, mapOf("ids" to chunk.map { it.id }.toTypedArray()))
            present += a.strings("present")
            missing += a.strings("missing")
        }
        if (missing.isNotEmpty()) throw TracksRefused(missing.associateWith { ctx.text("qqmusic_not_taken") }, present)
        present
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val kept = removeTracksReportingKept(ctx, playlistId, tracks)
        if (kept.isNotEmpty()) throw ProviderException(ctx.text("removal_still_listed", displayName))
    }

    /** The songs QQ Music still lists after the removal: read back by the connectors. */
    override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> = withContext(Dispatchers.IO) {
        tracks.chunked(CHUNK).flatMapTo(LinkedHashSet()) { chunk -> call(ctx, "qqmusic.remove", playlistId, mapOf("ids" to chunk.map { it.id }.toTypedArray())).strings("kept") }
    }

    private fun toTrack(j: JsonElement?): Track? = Track(
        id = j["id"].str ?: return null,
        title = j["title"].str ?: return null,
        artists = j["artists"].arr.mapNotNull { it.str },
        album = j["album"].str ?: "",
        durationMs = j["durationMs"].long ?: 0,
        uri = j["uri"].str,
        year = j["year"].long?.toInt() ?: 0,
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
        const val SERVICE = "qqmusic_web"
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.QQMUSIC_LOGIN"
        /** The status call of this service, which says whether the connectors take extra accounts. */
        const val STATUS = "qqmusic.status"
        /** QQ Music's green, as [QqMusicProvider] has it. */
        val BRAND = QqMusicProvider.brandColor
        /** What one call to the connectors writes: one batch of the client's. */
        private const val CHUNK = 50
    }
}
