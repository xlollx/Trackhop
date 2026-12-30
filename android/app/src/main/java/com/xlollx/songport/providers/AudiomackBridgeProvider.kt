package com.xlollx.songport.providers

import com.xlollx.songport.providers.ConnectorLog.logged
import android.net.Uri
import android.os.Bundle
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Matcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement

/**
 * Audiomack with an account, through audiomack.com's web player, built into the GitHub and F-Droid
 * builds only (never Google Play, where a connector plugin that has it serves it): Audiomack's
 * support says it has no public API and gives none out. The user signs in on Audiomack's own page
 * inside the app; the page's session is kept encrypted by the web connectors (AudiomackWebClient).
 *
 * Playlists of one's own and the favourites (as liked songs), read and written: playlists created
 * and deleted, songs added and removed. No reorder (see the client) and no rename. The search gives
 * no ISRC (the favourites do): matching by title, artist and length.
 *
 * Not an official route: Audiomack's terms do not allow it and it can stop working when the site
 * changes. The sign-in screen shows the notice first.
 */
class AudiomackBridgeProvider(override val slot: String = "") : MusicProvider, WebAccounts.Connector, StartsOver {
    override val serviceId = SERVICE
    override val displayName = if (BridgePlugin.builtIn) "Audiomack (web)" else "Audiomack (plugin)"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.EASY
    override val routeNoteName: String? get() = "route_note_web"
    override val familyName: String get() = "Audiomack"
    override val brandColor = BRAND
    override val noteName = "provider_note_audiomack_web"
    override val alpha = true
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    /** Another account: where the WebView keeps profiles apart and the connectors take a slot (see [WebAccounts]). */
    override val supportsMultipleAccounts: Boolean get() = WebAccounts.allowed(STATUS)
    override val statusMethod: String get() = STATUS
    override val authDomain = "audiomack.com"
    override val pluginBased = true
    override val searchParallelism = 2
    /** The connectors list one Audiomack playlist at a time. */
    override val readGate: String get() = SERVICE
    /** The site's own page has no way to rename a playlist a client can use: deleting is there, renaming is not. */
    override val canRenamePlaylists: Boolean get() = false
    override val canDeletePlaylists: Boolean get() = canWrite

    /** Built in (GitHub, F-Droid), or through a connector plugin that knows it (Google Play): [offered]. */
    override fun isConfigured(ctx: Env): Boolean =
        offered(BridgePlugin.builtIn, BridgePlugin.installed(ctx)) {
            // A plugin that answers the status call but has no sign-in screen for it (its manifest lags behind) is not offered.
            runCatching { call(ctx, "audiomack.status").containsKey("connected") }.getOrDefault(false) && BridgePlugin.hasLogin(ctx, LOGIN_ACTION)
        }
    override fun isConnected(ctx: Env): Boolean =
        BridgePlugin.installed(ctx) && runCatching { call(ctx, "audiomack.status").getBoolean("connected", false) }.getOrDefault(false)
    override fun accountName(ctx: Env): String? = runCatching { call(ctx, "audiomack.status").getString("account") }.getOrNull()

    override fun startAuth(ctx: Env) = BridgePlugin.startLogin(ctx, LOGIN_ACTION, slot)
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) { /* the sign-in screen keeps the session itself */ }
    override fun disconnect(ctx: Env) { runCatching { call(ctx, "audiomack.disconnect") } }

    // Start over: the Bridge forgets the session and the sites' data; an older one only signs out.
    override fun startOver(ctx: Env) { runCatching { call(ctx, "audiomack.reset") }.onFailure { disconnect(ctx) } }

    override suspend fun playlists(ctx: Env): List<Playlist> = io(ctx, "audiomack.playlists") { j ->
        j.arr.mapNotNull { p -> p["id"].str?.let { Playlist(it, p["name"].str ?: "", p["count"]?.long?.toInt() ?: -1, imageUrl = BridgeImages.of(p)) } }.logged(ctx, this, "playlists", j.arr.size)
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val id = if (playlistId == MusicProvider.LIKED_ID) LIKED else playlistId
        val out = ArrayList<Track>()
        val same = BridgePlugin.OneListing()
        var offset: Int? = 0
        while (offset != null) {
            val b = call(ctx, "audiomack.tracks", id, BridgePlugin.page(offset!!, MusicProvider.readsFresh() && !same.restarted))
            if (same.changed(offset!!, b)) { out.clear(); offset = 0; continue }
            out += parseJson(b.getString("json") ?: "[]").arr.mapNotNull { toTrack(it) }
            offset = if (b.containsKey("next")) b.getInt("next") else null
        }
        out
    }

    override fun webSearchUrl(ctx: Env, query: String): String = "https://audiomack.com/search?q=" + Uri.encode(query)

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val q = listOfNotNull(Matcher.searchTitle(track.title), track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }).joinToString(" ")
        val r = io(ctx, "audiomack.search", q) { j -> j.arr.mapNotNull { toTrack(it) } }
        if (r.isNotEmpty()) return r
        return io(ctx, "audiomack.search", Matcher.searchTitle(track.title)) { j -> j.arr.mapNotNull { toTrack(it) } }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist =
        io(ctx, "audiomack.create", null, Bundle().apply { putString("name", name) }) { j ->
            j["id"].str?.let { Playlist(it, name, 0) } ?: throw ProviderException("Audiomack: playlist not created")
        }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        withContext(Dispatchers.IO) { call(ctx, "audiomack.delete", playlistId) }
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { write(ctx, "audiomack.add", playlistId, tracks) }

    /** What Audiomack still lists is an error here: who calls this wants every song gone. */
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (removeTracksReportingKept(ctx, playlistId, tracks).isNotEmpty()) throw ProviderException(ctx.text("removal_still_listed", displayName))
    }

    /** The songs the playlist, read again, still lists after Audiomack said it removed them ("kept"; an older Bridge says nothing). */
    override suspend fun removeTracksReportingKept(ctx: Env, playlistId: String, tracks: List<Track>): Set<String> =
        write(ctx, "audiomack.remove", playlistId, tracks)

    /** In chunks, so a long list shows its progress in the log; the ids each answer names as "kept". */
    private suspend fun write(ctx: Env, method: String, playlistId: String, tracks: List<Track>): Set<String> {
        val id = if (playlistId == MusicProvider.LIKED_ID) LIKED else playlistId
        return withContext(Dispatchers.IO) {
            tracks.chunked(25).flatMapTo(LinkedHashSet()) { chunk ->
                call(ctx, method, id, Bundle().apply { putStringArray("ids", chunk.map { it.id }.toTypedArray()) }).getStringArray("kept").orEmpty().toList()
            }
        }
    }

    private fun toTrack(j: JsonElement?): Track? {
        val id = j["id"].str ?: return null
        return Track(
            id = id,
            title = j["title"].str ?: return null,
            artists = j["artists"].arr.mapNotNull { it.str },
            album = j["album"].str ?: "",
            durationMs = j["durationMs"].long ?: 0,
            isrc = j["isrc"].str,
            uri = j["uri"].str,
            explicit = j["explicit"].bool,
            year = j["year"].long?.toInt() ?: 0,
        )
    }

    private suspend fun <T> io(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null, map: (JsonElement?) -> T): T =
        withContext(Dispatchers.IO) { map(parseJson(call(ctx, method, arg, extras).getString("json") ?: "")) }

    private fun call(ctx: Env, method: String, arg: String? = null, extras: Bundle? = null): Bundle {
        if (!BridgePlugin.installed(ctx)) throw ProviderException(ctx.text("error_not_connected", displayName))
        val b = try {
            BridgePlugin.call(ctx, method, arg, extras, slot)
        } catch (e: Exception) {
            throw ProviderException("$displayName: ${e.message ?: e.javaClass.simpleName}")
        } ?: throw ProviderException("$displayName: no answer")
        // A session gone for good is told once ("sign in again"); a signed-in listing that answers ends that.
        com.xlollx.songport.sync.SessionKeepAlive.noticeAnswer(ctx, id, familyName, method, b)
        b.getString("error")?.let { throw ProviderException("$displayName: $it") }
        return b
    }

    companion object {
        const val SERVICE = "audiomack_web"
        const val LOGIN_ACTION = "com.xlollx.songport.ytmbridge.AUDIOMACK_LOGIN"
        /** The status call of this service, which says whether the connectors take extra accounts. */
        const val STATUS = "audiomack.status"
        /** Audiomack's orange. */
        const val BRAND = 0xFFFFA200
        /** The liked songs as the connectors name them. */
        private const val LIKED = "__liked__"

        /**
         * Whether this build offers the service: built in (GitHub, F-Droid), or, where nothing is built
         * in (Google Play), only through an installed connector plugin that [answers] for it. Never
         * on Google Play by itself: without a plugin there is nothing to offer.
         */
        fun offered(builtIn: Boolean, pluginInstalled: Boolean, answers: () -> Boolean): Boolean =
            (builtIn || pluginInstalled) && answers()
    }
}
