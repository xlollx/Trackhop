package com.xlollx.songport.providers

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Matcher
import kotlinx.serialization.json.JsonElement

/**
 * Synology Audio Station (EXPERIMENTAL), through DSM's Web API (`/webapi/<path>.cgi?api=..&version=..&method=..`).
 *
 * What is documented: sign-in (`SYNO.API.Auth`, session `AudioStation`, `format=sid`, then `_sid` on every
 * call; Synology's DSM Login Web API guide) and the error codes of the DSM guides (100-107, 119 and
 * the sign-in ones 400-407). Audio Station's own APIs are not in a Synology guide: their names, paths,
 * versions and method lists (`Playlist`: list, getinfo, create, delete, rename, updatesongs; `Song`:
 * list, search, getinfo; `Search`: list) are what the open-source clients' API listings and the web
 * app's own traffic show. The parameters of the writing methods are the least certain: they were not
 * tried on a real NAS. So every write is read back, and one that did not take says so
 * (`synology_write_failed`) instead of claiming a sync worked.
 *
 * Two-step verification (OTP) is not supported: the app has no way to ask for a code each time, so the
 * error 403/404/406 tells the user to turn it off for the account or use a dedicated one.
 * The password is kept (encrypted, like the other servers' secrets) to sign in again when DSM ends the session.
 * Nothing is sent but to the address the user gave, home or away ([ServerAddresses]).
 */
class SynologyProvider(override val slot: String = "") : CredentialsProvider() {
    override val serviceId = SERVICE
    override val displayName = "Synology Audio Station"
    override val routeNoteName: String? get() = "route_note_server"
    override val brandColor = 0xFF0086E5
    override val noteName = "provider_note_synology"
    override val experimental = true
    override val matchesByPath = true
    override val loginForm = LoginForm(needsUrl = true, needsUser = true, needsSecret = true, hintName = "login_hint_synology")
    override val removesSingleEntry: Boolean get() = true
    override val canReorder: Boolean get() = true
    override val reorderWritesWhole: Boolean get() = true

    // ---- the API -----------------------------------------------------------------------------

    private class Api(val name: String, val path: String, val version: Int)

    private val auth = Api("SYNO.API.Auth", "auth.cgi", 3)
    private val playlist = Api("SYNO.AudioStation.Playlist", "AudioStation/playlist.cgi", 3)
    private val song = Api("SYNO.AudioStation.Song", "AudioStation/song.cgi", 3)
    private val searchApi = Api("SYNO.AudioStation.Search", "AudioStation/search.cgi", 1)

    /** The `success`/`data` envelope of an answer, or an error carrying DSM's code. */
    private fun answer(ctx: Env, resp: com.xlollx.songport.net.HttpResponse, api: Api): JsonElement {
        // A path that does not exist (Audio Station not installed) is an HTML 404, not an envelope.
        val j = runCatching { parseJson(resp.body) }.getOrNull()
        if (j == null || j["success"] == null) {
            if (resp.code == 404 || resp.code == 403 && api !== auth) throw ProviderException(ctx.text("synology_err_api"), code = 102)
            throw ProviderException("$displayName: unexpected answer (HTTP ${resp.code})")
        }
        if (j["success"].toString() == "true") return j["data"] ?: j
        throw ProviderException(errorText(ctx, j["error"]["code"].int ?: 100, api === auth), code = j["error"]["code"].int ?: 100)
    }

    private fun errorText(ctx: Env, code: Int, signIn: Boolean): String = when {
        signIn && code == 400 -> ctx.text("synology_err_credentials")
        signIn && (code == 401 || code == 402) -> ctx.text("synology_err_account")
        signIn && (code == 403 || code == 404 || code == 406) -> ctx.text("synology_err_otp")
        signIn && (code == 405 || code == 407) -> ctx.text("synology_err_blocked")
        code in SESSION_ERRORS -> ctx.text("synology_err_session")
        code in 101..104 -> ctx.text("synology_err_api")
        else -> "$displayName: error $code"
    }

    private suspend fun signIn(ctx: Env, base: String, user: String, password: String): String {
        val resp = Http.send(
            "POST", "$base/webapi/${auth.path}",
            mapOf("Accept" to "application/json"),
            // POST, so the password is never in an address that a log or a proxy would keep.
            Http.form(mapOf("api" to auth.name, "version" to "${auth.version}", "method" to "login", "account" to user, "passwd" to password, "session" to SESSION, "format" to "sid")),
        )
        return answer(ctx, resp, auth)["sid"].str?.takeIf { it.isNotBlank() } ?: throw ProviderException("$displayName: no session id")
    }

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val base = normalizeUrl(url)
        val u = user.trim()
        val sid = signIn(ctx, base, u, secret)
        val t = Tokens(accessToken = secret, userName = u, extra = mapOf("url" to base, SID to sid))
        save(ctx, t)
        // Signed in is not allowed in: an account without the Audio Station privilege, or no Audio Station, shows here.
        try { call(ctx, playlist, "list", mapOf("library" to "all", "offset" to "0", "limit" to "1")) } catch (e: ProviderException) { ctx.tokens.clear(id); throw e }
    }

    /**
     * One API call. A session DSM has ended (105, 106, 107, 119) is renewed once with the kept password
     * and the call made again. Reads go as GET, writes as POST (a list of song ids does not fit an address).
     */
    private suspend fun call(ctx: Env, api: Api, method: String, params: Map<String, String> = emptyMap(), write: Boolean = false): JsonElement {
        var t = creds(ctx)
        val base = t.extra["url"].orEmpty()
        var renewed = false
        while (true) {
            val all = mapOf("api" to api.name, "version" to "${api.version}", "method" to method) + params + ("_sid" to t.extra[SID].orEmpty())
            val resp = if (write) Http.send("POST", "$base/webapi/${api.path}", mapOf("Accept" to "application/json"), Http.form(all))
            else Http.send("GET", "$base/webapi/${api.path}?${Http.query(all)}", mapOf("Accept" to "application/json"))
            try {
                return answer(ctx, resp, api)
            } catch (e: ProviderException) {
                if (e.code !in SESSION_ERRORS || renewed) throw e
                renewed = true
                val sid = signIn(ctx, base, t.userName, t.accessToken)
                t = t.copy(extra = t.extra + (SID to sid))
                save(ctx, t)
            }
        }
    }

    // ---- reading -----------------------------------------------------------------------------

    internal fun toTrack(s: JsonElement?, index: Int? = null): Track? {
        val id = s["id"].str?.takeIf { it.isNotBlank() } ?: return null
        val tag = s["additional"]["song_tag"]
        val artist = tag["artist"].str?.takeIf { it.isNotBlank() } ?: tag["album_artist"].str?.takeIf { it.isNotBlank() }
        return Track(
            id = id,
            title = s["title"].str?.takeIf { it.isNotBlank() } ?: tag["title"].str ?: "",
            artists = listOfNotNull(artist),
            album = tag["album"].str ?: "",
            durationMs = (s["additional"]["song_audio"]["duration"].long ?: 0) * 1000,
            itemId = index?.toString(),
            year = tag["year"].int ?: 0,
            genre = tag["genre"].str?.trim().orEmpty(),
            // "/music/Artist/Album/01 Song.flac": the file, which a source's own path can be matched to.
            path = s["path"].str?.takeIf { it.isNotBlank() },
            trackNo = tag["track"].int ?: 0,
            discNo = tag["disc"].int ?: 0,
            albumArtist = tag["album_artist"].str.orEmpty(),
        )
    }

    /** Only a normal playlist of the user's own can be written; shared and smart ones are read. */
    internal fun toPlaylist(p: JsonElement?): Playlist? {
        val pid = p["id"].str ?: return null
        val mine = (p["library"].str ?: "personal") == "personal" && (p["type"].str ?: "normal") == "normal"
        return Playlist(pid, p["name"].str ?: "", -1, ownedByMe = mine)
    }

    override suspend fun playlists(ctx: Env): List<Playlist> =
        call(ctx, playlist, "list", mapOf("library" to "all", "offset" to "0", "limit" to "100000", "sort_by" to "name"))["playlists"].arr.mapNotNull { toPlaylist(it) }

    private suspend fun entries(ctx: Env, playlistId: String): List<Track> {
        val d = call(ctx, playlist, "getinfo", mapOf("id" to playlistId, "library" to "all", "offset" to "0", "limit" to "100000", "additional" to "songs,songs_song_tag,songs_song_audio"))
        return d["playlists"][0]["additional"]["songs"].arr.mapIndexedNotNull { i, s -> toTrack(s, i) }
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        if (MusicProvider.isLibrary(playlistId)) return emptyList()
        return entries(ctx, playlistId)
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        if (track.kind != "") return emptyList()
        val q = (listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }) + Matcher.searchTitle(track.title)).joinToString(" ")
        suspend fun songs(query: String, count: Int) =
            call(ctx, searchApi, "list", mapOf("keyword" to query, "offset" to "0", "limit" to "$count", "additional" to "song_tag,song_audio"))["songs"].arr.mapNotNull { toTrack(it) }
        // Audio Station may match a keyword against the title only: then the title as written and bare.
        val first = songs(q, 5)
        val found = Matcher.searchByTitles(track, Matcher.titleTerms(track.title).filterNot { it.equals(q, ignoreCase = true) }, first) { songs(it, 20) }
        return if (found.size == first.size) first else Matcher.byArtist(track, found).sortedByDescending { Matcher.score(track, it, Matcher.SERVER_POLICY) }.take(5)
    }

    // ---- writing -----------------------------------------------------------------------------

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val d = try {
            call(ctx, playlist, "create", mapOf("library" to "personal", "name" to name), write = true)
        } catch (e: ProviderException) { throw writeFailed(ctx, e) }
        val pid = d["id"].str
            ?: playlists(ctx).lastOrNull { it.name == name && it.ownedByMe }?.id
            ?: throw ProviderException(ctx.text("synology_write_failed"))
        return Playlist(pid, name, 0)
    }

    /**
     * The playlist's whole list of songs, written in one call (`updatesongs`, from the first position to the
     * end), then read back: a count that is not the one written is a write that did not take.
     */
    private suspend fun writeSongs(ctx: Env, playlistId: String, ids: List<String>) {
        try {
            call(ctx, playlist, "updatesongs", mapOf("id" to playlistId, "library" to "personal", "offset" to "0", "limit" to "-1", "songs" to ids.joinToString(",")), write = true)
        } catch (e: ProviderException) { throw writeFailed(ctx, e) }
        if (entries(ctx, playlistId).size != ids.size) throw ProviderException(ctx.text("synology_write_failed"))
    }

    /** A refusal of a write: the answer says what, then the user is told it may be this connector's, not theirs. */
    private fun writeFailed(ctx: Env, e: ProviderException): ProviderException =
        if (e.code in 100..104 || e.code == 0) ProviderException(ctx.text("synology_write_failed"), e, e.code) else e

    /** The songs to write back: Audio Station gives no count to hold the listing against. */
    private suspend fun whole(ctx: Env, playlistId: String): List<Track> = com.xlollx.songport.sync.WholeList.twice(ctx, this) { entries(ctx, playlistId) }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        writeSongs(ctx, playlistId, whole(ctx, playlistId).map { it.id } + tracks.map { it.id })
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        val current = whole(ctx, playlistId)
        // By position where it is known, where that song is now (EntryPositions), else every entry of that song.
        val positions = EntryPositions.now(EntryPositions.ids(current), tracks).toSet()
        val byId = tracks.filter { it.itemId == null }.mapTo(HashSet()) { it.id }
        val kept = current.filter { s -> s.itemId?.toIntOrNull() !in positions && s.id !in byId }
        if (kept.size == current.size) return
        writeSongs(ctx, playlistId, kept.map { it.id })
    }

    override suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean {
        if (MusicProvider.isLibrary(playlistId)) return false
        writeSongs(ctx, playlistId, tracks.map { it.id })
        return true
    }

    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        replaceTracks(ctx, playlistId, ordered)
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        try {
            call(ctx, playlist, "rename", mapOf("id" to playlistId, "new_name" to name), write = true)
        } catch (e: ProviderException) { throw writeFailed(ctx, e) }
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        try {
            call(ctx, playlist, "delete", mapOf("id" to playlistId), write = true)
        } catch (e: ProviderException) { throw writeFailed(ctx, e) }
    }

    /** `Song.getinfo`: a song known by its id alone (a pasted link, the matches cache). */
    override suspend fun track(ctx: Env, trackId: String): Track? =
        toTrack(call(ctx, song, "getinfo", mapOf("id" to trackId, "additional" to "song_tag,song_audio"))["songs"][0])

    companion object {
        const val SERVICE = "synology"
        /** The session name DSM files the sign-in under (Security › Account › "Signed-in devices"). */
        const val SESSION = "AudioStation"
        internal const val SID = "sid"
        /** 105 no permission, 106 session timed out, 107 interrupted by a duplicate login, 119 session id not found. */
        internal val SESSION_ERRORS = setOf(105, 106, 107, 119)
    }
}
