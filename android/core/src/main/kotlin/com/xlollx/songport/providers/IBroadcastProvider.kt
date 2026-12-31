package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.HttpResponse
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.jsonArr
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.long
import com.xlollx.songport.net.obj
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.Matcher
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import java.util.concurrent.ConcurrentHashMap

/**
 * iBroadcast (https://help.ibroadcast.com/developer): the user's own cloud music locker, read and
 * written through its official JSON API. Sign-in is OAuth 2 with PKCE (oauth.ibroadcast.com); the
 * app (client_id) is one the user makes on media.ibroadcast.com › Apps › developer, so nothing
 * shared is shipped here and every account's access is its own (no client secret is needed or kept).
 *
 * The API is not REST: every call is a POST whose JSON body names a `mode`. The whole library
 * (tracks, albums, artists, playlists) comes in one answer from library.ibroadcast.com, as arrays
 * with a `map` of field positions; there is no search call, so a track is looked up in that
 * library (kept a minute in memory). Playlists are written on api.ibroadcast.com: createplaylist,
 * appendplaylist, updateplaylist (name, and the whole list of tracks to keep), playlistorder,
 * deleteplaylist, makeplaylistpublic and revokeplaylistpublic.
 */
class IBroadcastProvider(override val slot: String = "") : OAuthProvider() {
    override val serviceId = SERVICE
    override val displayName = "iBroadcast"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_api"
    override val brandColor = 0xFF1E88E5
    override val noteName = "provider_note_ibroadcast"
    override val revokeUrl = "https://media.ibroadcast.com/"
    // Written from iBroadcast's developer documentation; not yet used against a real account.
    override val beta = true
    override val canReorder: Boolean get() = true
    override val reorderWritesWhole: Boolean get() = true
    override val ordersAlone: Boolean get() = true
    override val canSetVisibility: Boolean get() = true

    override val setupGuide = SetupGuide(
        dashboardUrl = "https://media.ibroadcast.com/",
        redirectUri = Env.APP_REDIRECT_URI,
        stepUrls = listOf("https://media.ibroadcast.com/", null, null, null),
        whyName = "setup_why_ibroadcast",
        stepsArrayName = "setup_steps_ibroadcast",
        fieldLabelName = "setup_field_client_id",
    )

    /** Never shipped: each user's own app. Only a build that sets it (a private one) has a default. */
    override val defaultClientId: String get() = BuildDefaults["IBROADCAST_CLIENT_ID"]
    override val authorizeEndpoint = "https://oauth.ibroadcast.com/authorize"
    override val tokenEndpoint = "https://oauth.ibroadcast.com/token"
    override val scopes = "user.account:read user.library:read user.library:write"

    /** iBroadcast's refresh request repeats the redirect the app was registered with. */
    override fun refreshParams(ctx: Env): Map<String, String> = mapOf("redirect_uri" to redirectUri(ctx))

    override suspend fun enrichAccount(ctx: Env, t: Tokens): Tokens {
        // The name is a nicety: a status call that fails must not undo a sign-in that worked.
        val me = try {
            call(ctx, API, "status")["user"]
        } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val name = me["username"].str ?: me["email_address"].str ?: me["email"].str ?: me["name"].str
        return t.copy(userId = me["id"].str ?: "", userName = name.orEmpty())
    }

    override suspend fun probe(ctx: Env) { call(ctx, API, "status") }

    // ---- the API: one POST, a mode in the body ----

    private fun body(mode: String, params: Map<String, Any?>): JsonElement = jsonObj(
        "mode" to mode, "client" to CLIENT, "version" to VERSION, "device_name" to DEVICE, "user_agent" to USER_AGENT,
        *params.map { (k, v) -> k to v }.toTypedArray(),
    )

    /**
     * One call. The service answers 200 with `result: false` for what it refuses and
     * `authenticated: false` for an access that ran out: renewed once, then repeated.
     */
    internal suspend fun call(ctx: Env, host: String, mode: String, params: Map<String, Any?> = emptyMap()): JsonElement {
        val payload = body(mode, params).toString()
        suspend fun send(): Pair<HttpResponse, JsonElement> {
            val resp = authorized(ctx, "POST", host, Http.jsonBody(payload), mapOf("User-Agent" to USER_AGENT))
            val parsed: JsonElement = try { parseJson(resp.body) } catch (e: Exception) { kotlinx.serialization.json.JsonNull }
            return resp to parsed
        }
        var (resp, j) = send()
        if (j["authenticated"].bool == false) {
            val seen = ctx.tokens.get(id) ?: throw ProviderException(ctx.text("error_not_connected", displayName))
            if (seen.refreshToken != null) renew(ctx, seen)
            val again = send()
            resp = again.first; j = again.second
        }
        if (!resp.ok || j["result"].bool == false) {
            val msg = j["message"].str ?: resp.body.take(200)
            ctx.log(id, "$mode refused (HTTP ${resp.code}): ${msg.take(160)}")
            if (j["authenticated"].bool == false || resp.code == 401) throw ProviderException("$displayName: session expired, please reconnect", code = 401)
            throw ProviderException("$displayName: ${msg.ifBlank { "HTTP ${resp.code}" }}", code = resp.code)
        }
        return j
    }

    // ---- the library ----

    /** One field of an array-with-a-map row ("name" of an album, "tracks" of a playlist), null when the map lacks it. */
    private class Table(val rows: Map<String, List<JsonElement>>, val pos: Map<String, Int>) {
        fun field(row: List<JsonElement>, name: String): JsonElement? = pos[name]?.let { row.getOrNull(it) }
    }

    private fun table(j: JsonElement?): Table {
        val o = j.obj ?: return Table(emptyMap(), emptyMap())
        val pos = o["map"].obj?.mapNotNull { (k, v) -> v.int?.let { k to it } }?.toMap().orEmpty()
        val rows = o.entries.filter { it.key != "map" }.mapNotNull { (k, v) -> (v as? kotlinx.serialization.json.JsonArray)?.let { k to it.toList() } }.toMap()
        return Table(rows, pos)
    }

    internal class PlaylistRow(val id: String, val name: String, val trackIds: List<String>, val description: String, val system: Boolean, val publicId: String?)

    internal class Library(val tracks: Map<String, Track>, val playlists: Map<String, PlaylistRow>) {
        /** Tracks by their title as the matcher folds it (and bare), for the search a locker without one needs. */
        val byTitle: Map<String, List<Track>> by lazy {
            val m = HashMap<String, MutableList<Track>>()
            for (t in tracks.values) {
                for (k in listOf(Matcher.searchTitle(t.title), Matcher.plainTitle(t.title)).map { it.lowercase() }.distinct()) m.getOrPut(k) { ArrayList() } += t
            }
            m
        }
    }

    internal fun parseLibrary(root: JsonElement?): Library {
        val j = root["library"] ?: root
        val artists = table(j["artists"]).let { t -> t.rows.mapValues { (_, r) -> t.field(r, "name").str.orEmpty() } }
        val at = table(j["albums"])
        val albums = at.rows.mapValues { (_, r) -> at.field(r, "name").str.orEmpty() }
        val tt = table(j["tracks"])
        val tracks = LinkedHashMap<String, Track>()
        for ((id, r) in tt.rows) {
            if (tt.field(r, "trashed").bool == true) continue
            val artist = artists[tt.field(r, "artist_id").str]?.takeIf { it.isNotBlank() }
            val album = at.rows[tt.field(r, "album_id").str]
            tracks[id] = Track(
                id = id,
                title = tt.field(r, "title").str.orEmpty(),
                artists = listOfNotNull(artist),
                album = albums[tt.field(r, "album_id").str].orEmpty(),
                durationMs = (tt.field(r, "length").long ?: 0) * 1000,
                year = tt.field(r, "year").int ?: 0,
                addedAt = Durations.parseInstant(tt.field(r, "uploaded_on").str),
                trackNo = tt.field(r, "track").int ?: 0,
                discNo = album?.let { at.field(it, "disc").int } ?: 0,
                albumArtist = album?.let { artists[at.field(it, "artist_id").str] }.orEmpty(),
            )
        }
        val pt = table(j["playlists"])
        val playlists = LinkedHashMap<String, PlaylistRow>()
        for ((id, r) in pt.rows) {
            playlists[id] = PlaylistRow(
                id = id,
                name = pt.field(r, "name").str.orEmpty(),
                trackIds = pt.field(r, "tracks").arr.mapNotNull { it.str },
                description = pt.field(r, "description").str.orEmpty(),
                system = pt.field(r, "system_created").bool == true,
                publicId = pt.field(r, "public_id").str?.takeIf { it.isNotBlank() },
            )
        }
        return Library(tracks, playlists)
    }

    /** The library kept when it was read less than [maxAge] ago, else read again: a listing wants it as it is now, a search does not. */
    private suspend fun library(ctx: Env, maxAge: Long = CACHE_MS): Library {
        val key = ctx.dataDir.absolutePath + "|" + id
        if (!MusicProvider.readsFresh()) cache[key]?.takeIf { clock() - it.first < maxAge }?.let { return it.second }
        val lib = parseLibrary(call(ctx, LIBRARY, "library"))
        cache[key] = clock() to lib
        return lib
    }

    private fun forget(ctx: Env) { cache.remove(ctx.dataDir.absolutePath + "|" + id) }

    override suspend fun playlists(ctx: Env): List<Playlist> =
        library(ctx, LISTING_MS).playlists.values.map {
            // The ones iBroadcast makes itself (thumbs up, recently played…) can be read, not written.
            Playlist(it.id, it.name, it.trackIds.size, ownedByMe = !it.system, description = it.description, isPublic = it.publicId != null)
        }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val lib = library(ctx, LISTING_MS)
        val p = lib.playlists[playlistId] ?: throw ProviderException("$displayName: playlist not found", code = 404)
        return p.trackIds.mapNotNull { lib.tracks[it] }
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist =
        library(ctx, LISTING_MS).playlists[playlistId]?.let { Playlist(it.id, it.name, it.trackIds.size, ownedByMe = !it.system, description = it.description, isPublic = it.publicId != null) }
            ?: Playlist(playlistId, playlistId)

    /** No search call exists: the locker's own library, by title, then the artist and the matcher decide. */
    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind.isNotEmpty()) return emptyList()
        val lib = library(ctx)
        val found = LinkedHashMap<String, Track>()
        for (term in Matcher.titleTerms(track.title)) lib.byTitle[term.trim().lowercase()]?.forEach { found.putIfAbsent(it.id, it) }
        if (found.isEmpty()) return emptyList()
        return Matcher.byArtist(track, found.values.toList()).sortedByDescending { Matcher.score(track, it, Matcher.SERVER_POLICY) }.take(5)
    }

    /** Of the library already in memory: no request. */
    override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> = library(ctx).tracks.values.filter { Matcher.isBy(names, it) }

    // ---- writing ----

    private fun ids(tracks: List<Track>): List<Long> = tracks.mapNotNull { it.id.toLongOrNull() }

    private fun editable(ctx: Env, lib: Library, playlistId: String): PlaylistRow {
        val p = lib.playlists[playlistId] ?: throw ProviderException("$displayName: playlist not found", code = 404)
        if (p.system) throw ProviderException(ctx.text("error_manage_unsupported", displayName))
        return p
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val j = call(ctx, API, "createplaylist", mapOf("name" to name, "description" to description, "make_public" to false, "tracks" to jsonArr(emptyList())))
        forget(ctx)
        val id = j["playlist_id"].str ?: throw ProviderException("$displayName: playlist not created")
        return Playlist(id, name, 0, description = description, isPublic = false)
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        // A track already in the playlist is not added again: the service says so for us.
        ids(tracks).chunked(ADD_CHUNK).forEach { chunk ->
            call(ctx, API, "appendplaylist", mapOf("playlist_id" to playlistId.toLongOrNull(), "tracks" to jsonArr(chunk)))
        }
        forget(ctx)
    }

    /** `updateplaylist` takes the whole list of tracks to keep: the playlist as read now, less the removed ones. */
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val lib = kotlinx.coroutines.withContext(MusicProvider.FreshRead) { library(ctx) }
        val p = editable(ctx, lib, playlistId)
        val gone = tracks.mapTo(HashSet()) { it.id }
        val keep = p.trackIds.filter { it !in gone }
        if (keep.size == p.trackIds.size) return
        call(ctx, API, "updateplaylist", mapOf("playlist_id" to playlistId.toLongOrNull(), "tracks" to jsonArr(keep.mapNotNull { it.toLongOrNull() })))
        forget(ctx)
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        call(ctx, API, "updateplaylist", mapOf("playlist_id" to playlistId.toLongOrNull(), "name" to name))
        forget(ctx)
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        call(ctx, API, "deleteplaylist", mapOf("playlist_id" to playlistId.toLongOrNull()))
        forget(ctx)
    }

    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        call(ctx, API, if (public) "makeplaylistpublic" else "revokeplaylistpublic", mapOf("playlist_id" to playlistId.toLongOrNull()))
        forget(ctx)
    }

    /** The songs of a playlist that are not in the library now are not listed; the order is written with them after the others. */
    override fun orderDropsUnlisted(current: List<Track>): Boolean = false

    /** `playlistorder` sets the playlist's track listing to the given order. */
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        val given = ordered.mapTo(HashSet()) { it.id }
        val unlisted = library(ctx).playlists[playlistId]?.trackIds.orEmpty().filter { it !in given }.mapNotNull { it.toLongOrNull() }
        call(ctx, API, "playlistorder", mapOf("playlist_id" to playlistId.toLongOrNull(), "tracks" to jsonArr(ids(ordered) + unlisted)))
        forget(ctx)
    }

    override fun disconnect(ctx: Env) {
        forget(ctx)
        super.disconnect(ctx)
    }

    companion object {
        const val SERVICE = "ibroadcast"
        internal const val API = "https://api.ibroadcast.com/"
        internal const val LIBRARY = "https://library.ibroadcast.com/"
        /** What iBroadcast lists for the app in the account's devices, and sends as `client`. */
        private const val CLIENT = "trackhop"
        private const val VERSION = "1.0"
        private const val DEVICE = "Trackhop"
        private const val USER_AGENT = "Trackhop/1.0 (+https://trackhop.org)"
        private const val CACHE_MS = 60_000L
        /** How old a library may be for a playlist's tracks and count: a change made since the last sync is seen. */
        private const val LISTING_MS = 15_000L
        private const val ADD_CHUNK = 200
        private val cache = ConcurrentHashMap<String, Pair<Long, Library>>()

        /** For tests: the time the age of a kept library is told by. */
        internal var clock: () -> Long = System::currentTimeMillis

        /** For tests: forget every kept library. */
        internal fun clearCaches() = cache.clear()
    }
}
