package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.isNullish
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PublicProfile
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * Deezer API (https://developers.deezer.com). Usa il flusso OAuth "implicit" (response_type=token):
 * il token arriva nel fragment del redirect, non serve un client secret. Deezer accetta solo
 * redirect https: la pagina statica docs/deezer-redirect.html rimanda a songport://callback.
 * BETA: la registrazione di nuove app sul portale Deezer potrebbe non essere disponibile.
 */
class DeezerProvider(override val slot: String = "") : OAuthProvider() {
    override val serviceId = SERVICE
    override val loginInApp: Boolean get() = true
    override val revokeUrl = "https://www.deezer.com/account/apps"
    override val displayName = "Deezer"
    override val route: MusicProvider.Route? get() = MusicProvider.Route.OFFICIAL
    override val routeNoteName: String? get() = "route_note_api"
    override val brandColor = 0xFFA238FF
    override val noteName = "provider_note_deezer"
    override val beta = true
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsAlbums = true
    override val supportsArtists = true
    override val supportsPodcasts = true

    // Deezer stopped registering new developer apps (its community manager, October 2025): the guide
    // is for an app the user already has, which keeps working; the texts point the others to the
    // web connector. No link to the creation page, which leads nowhere now.
    override val setupGuide = SetupGuide(
        dashboardUrl = "https://developers.deezer.com/myapps",
        stepUrls = listOf("https://developers.deezer.com/myapps", "https://developers.deezer.com/myapps", null, "https://developers.deezer.com/myapps"),
        whyName = "setup_why_deezer",
        stepsArrayName = "setup_steps_deezer",
        fieldLabelName = "setup_field_app_id",
        needsRedirectUrl = true,
    )

    override val defaultClientId: String get() = BuildDefaults["DEEZER_APP_ID"]
    override val authorizeEndpoint = "https://connect.deezer.com/oauth/auth.php"
    override val tokenEndpoint = "" // non usato: flusso implicito
    override val scopes = "basic_access,manage_library,delete_library,offline_access"


    override fun redirectUri(ctx: Env): String =
        ctx.store.data.settings.deezerRedirectUrl.trim().ifEmpty { BuildDefaults["DEEZER_REDIRECT_URL"] }

    override fun isConfigured(ctx: Env) = clientId(ctx).isNotBlank() && redirectUri(ctx).startsWith("https://")

    /**
     * Whether this route is offered to add: Deezer no longer accepts new apps that use its API, so
     * only with an app id (the build's, or one the user saved) or for an account already added
     * through it. Those keep it as it was; new users are told why it is missing.
     */
    fun offered(ctx: Env): Boolean = clientId(ctx).isNotBlank() ||
        ctx.store.data.settings.connectors.any { it == SERVICE || it.startsWith("$SERVICE@") }

    override fun authUrl(ctx: Env, state: String, codeChallenge: String): String =
        authorizeEndpoint + "?" + Http.query(
            mapOf(
                "app_id" to clientId(ctx),
                "redirect_uri" to redirectUri(ctx),
                "perms" to scopes,
                "response_type" to "token",
                "state" to state,
            )
        )

    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {
        val token = params["access_token"] ?: throw ProviderException("Deezer: no access_token in redirect")
        val expires = params["expires"]?.toLongOrNull() ?: 0L
        val t = Tokens(accessToken = token, expiresAt = if (expires > 0) System.currentTimeMillis() + expires * 1000 else 0)
        keepSignIn(ctx, t) {
            val me = dz(ctx, "GET", "/user/me")
            it.copy(userId = me["id"].long?.toString() ?: "", userName = me["name"].str ?: "")
        }
    }

    override suspend fun refresh(ctx: Env, t: Tokens): Tokens {
        ctx.tokens.clear(id)
        throw ProviderException("Deezer: session expired, please reconnect")
    }

    /** Deezer's access has no refresh token: one cheap signed-in call keeps it in use (an invalid one is cleared by [dz]). */
    override suspend fun probe(ctx: Env) { dz(ctx, "GET", "/user/me") }

    /** Chiamata Deezer: token come parametro di query; gli errori arrivano come JSON `error` con HTTP 200. */
    private suspend fun dz(ctx: Env, method: String, path: String, params: Map<String, String?> = emptyMap(), allowNoData: Boolean = false): JsonElement {
        // Public playlists are readable without an account (the same requests deezer.com makes for
        // a visitor): a GET goes out without a token when none is stored. Anything else needs it.
        val t = if (method == "GET" && ctx.tokens.get(id) == null) null else tokens(ctx)
        val url = if (path.startsWith("http")) path + (t?.let { (if ('?' in path) "&" else "?") + "access_token=${Http.enc(it.accessToken)}" } ?: "")
        else "$API$path?" + Http.query(if (t == null) params else params + ("access_token" to t.accessToken))
        var attempt = 0
        while (true) {
            val resp = Http.send(method, url, mapOf("Accept" to "application/json"))
            if (!resp.ok) throw ProviderException("Deezer API ${resp.code}: ${resp.body.take(200)}")
            val j = parseJson(resp.body)
            val err = j["error"]
            if (err.isNullish) return j
            val code = err["code"].int ?: 0
            if (allowNoData && code == 800) return JsonNull
            // Error 4, "Quota limit exceeded": Deezer allows 50 requests every 5 seconds. Waiting out
            // the window is enough; a few windows in a row mean something else is wrong.
            if (code == QUOTA && attempt < QUOTA_RETRIES) { attempt++; Http.pause(QUOTA_WINDOW_MS); continue }
            if (code == 300 || code == 200) ctx.tokens.clear(id) // token non valido / permesso mancante
            throw ProviderException("Deezer: ${err["message"].str ?: err.toString()}")
        }
    }

    /**
     * The songs and artists Deezer ranks highest for the user (/user/me/charts, basic_access: the
     * sign-in already has it). A ranking with no counts, over a span Deezer does not say.
     */
    suspend fun listening(ctx: Env): com.xlollx.songport.sync.Listening.Report {
        val top = com.xlollx.songport.sync.Listening.TOP.toString()
        val tracks = com.xlollx.songport.sync.Listening.deezerTracks(dz(ctx, "GET", "/user/me/charts/tracks", mapOf("limit" to top)))
        val artists = com.xlollx.songport.sync.Listening.deezerArtists(dz(ctx, "GET", "/user/me/charts/artists", mapOf("limit" to top)))
        return com.xlollx.songport.sync.Listening.Report(tracks, artists)
    }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val me = tokens(ctx).userId
        val out = ArrayList<Playlist>()
        var url: String? = "$API/user/me/playlists?limit=100"
        var total: Int? = null
        var unreadable = 0
        while (url != null) {
            val j = dz(ctx, "GET", url)
            if (total == null) total = j["total"].int
            for (p in j["data"].arr) {
                if (p["is_loved_track"].bool == true) { total = total?.minus(1); continue } // gia' esposta come "Brani preferiti"
                out += Playlist(
                    id = p["id"].long?.toString() ?: run { unreadable++; null } ?: continue,
                    name = p["title"].str ?: "",
                    trackCount = p["nb_tracks"].int ?: -1,
                    ownedByMe = p["creator"]["id"].long?.toString() == me,
                    imageUrl = p["picture_xl"].str ?: p["picture_big"].str,
                    isPublic = p["public"].bool,
                )
            }
            url = j["next"].str
        }
        ConnectorLog.listed(ctx, this, "playlists", out.size, total, unreadable)
        return out
    }

    /** Asked without an account, as a public playlist is read. */
    override fun readsProfiles(ctx: Env): Boolean = true
    override suspend fun publicProfile(ctx: Env, id: String): PublicProfile = DeezerProfiles.read(ctx, id)

    private fun toTrack(t: JsonElement?): Track? {
        val id = t["id"].long?.toString() ?: return null
        return Track(
            id = id,
            title = t["title"].str ?: "",
            artists = listOfNotNull(t["artist"]["name"].str),
            album = t["album"]["title"].str ?: "",
            durationMs = (t["duration"].long ?: 0) * 1000,
            isrc = t["isrc"].str,
            explicit = t["explicit_lyrics"].bool,
            // Deezer says of every listed track whether the account can play it.
            available = t["readable"].bool,
        )
    }

    /** A public playlist is readable from its link with no account; the library slots need one. */
    override fun canRead(ctx: Env, playlistId: String): Boolean = isConnected(ctx) || !MusicProvider.isLibrary(playlistId)
    override val detectsUnplayable: Boolean get() = true

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        val j = dz(ctx, "GET", "/playlist/$playlistId")
        return Playlist(playlistId, j["title"].str ?: playlistId, j["nb_tracks"].int ?: -1, ownedByMe = false, description = j["description"].str.orEmpty(), imageUrl = j["picture_xl"].str ?: j["picture_big"].str)
    }

    override suspend fun playlistVersion(ctx: Env, playlistId: String): String? = when (playlistId) {
        MusicProvider.LIKED_ID -> dz(ctx, "GET", "/user/me/tracks", mapOf("limit" to "1")).let { "${it["total"].int}|${it["data"][0]["id"].long}" }
        MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID, MusicProvider.PODCASTS_ID, MusicProvider.RECENT_ID -> null
        else -> dz(ctx, "GET", "/playlist/$playlistId")["checksum"].str
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val out = ArrayList<Track>()
        var url: String? = when (playlistId) {
            MusicProvider.LIKED_ID -> "$API/user/me/tracks?limit=100"
            MusicProvider.ALBUMS_ID -> "$API/user/me/albums?limit=100"
            MusicProvider.ARTISTS_ID -> "$API/user/me/artists?limit=100"
            MusicProvider.PODCASTS_ID -> "$API/user/me/podcasts?limit=100"
            else -> "$API/playlist/$playlistId/tracks?limit=100"
        }
        // Liked songs: the total Deezer counts, and the entries it gave without an id (see likedCount).
        var total: Int? = null
        val skipped = ArrayList<Track>()
        while (url != null) {
            val j = dz(ctx, "GET", url)
            if (total == null) total = j["total"].int
            j["data"].arr.forEach { t ->
                when (playlistId) {
                    MusicProvider.ALBUMS_ID -> toAlbum(t)
                    MusicProvider.ARTISTS_ID -> toArtist(t)
                    MusicProvider.PODCASTS_ID -> toPodcast(t)
                    else -> toTrack(t)?.copy(addedAt = (t["time_add"].long ?: 0) * 1000)
                        .also { if (it == null) skipped += Track(id = "", title = t["title"].str ?: "", artists = listOfNotNull(t["artist"]["name"].str)) }
                }?.let { out += it }
            }
            url = j["next"].str
        }
        if (playlistId == MusicProvider.LIKED_ID) {
            likedRead = total?.let { LikedCount(it, skipped) }
            if (skipped.isNotEmpty()) ctx.log(id, "Liked songs: ${skipped.size} ${if (skipped.size == 1) "entry" else "entries"} without an id, not readable on Deezer: " +
                skipped.take(10).joinToString("; ") { t -> if (t.title.isNotBlank()) t.toString() else t.artists.firstOrNull()?.let { "an entry without a title by $it" } ?: "an entry without a title" } +
                if (skipped.size > 10) "; …" else "")
        }
        // Liked songs newest first, as the sync saves them (SyncEngine): the API lists them oldest first,
        // so reversed before the sort and the ones liked in the same second stay newest first.
        return if (playlistId == MusicProvider.LIKED_ID) out.asReversed().sortedByDescending { it.addedAt } else out
    }

    /** What the last listing of Liked songs counted ([tracks]); null before one, or when Deezer gave no total. */
    @Volatile private var likedRead: LikedCount? = null

    override suspend fun likedCount(ctx: Env): LikedCount? = likedRead

    /**
     * The track as Deezer has it: "no data" (error 800), no longer there; not readable by the account
     * (`readable`, the country or the rights), no longer offered. An answer without the track tells
     * nothing: an error.
     */
    override suspend fun offer(ctx: Env, trackId: String): Offer? {
        val j = try {
            dz(ctx, "GET", "/track/$trackId", allowNoData = true)
        } catch (e: ProviderException) {
            // With its status, for the sync (see SyncEngine.goneLikes): Deezer down, or its quota, ends the lookups of a run.
            val status = Regex("^Deezer API (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toInt()
                ?: if (e.message?.contains("Quota limit exceeded", ignoreCase = true) == true) 429 else 0
            throw if (status != 0 && e.code == 0) ProviderException(e.message ?: "Deezer API $status", e, status) else e
        }
        if (j is JsonNull) return Offer.UNAVAILABLE
        if (j["id"].long == null) throw ProviderException("Deezer: no track in the answer for $trackId")
        return when (j["readable"].bool) {
            true -> Offer.PLAYABLE
            false -> Offer.UNAVAILABLE
            null -> Offer.UNKNOWN
        }
    }

    /** A playlist's entries by offset, the last pages first: the tracks a sync just added are there. */
    override suspend fun findEntries(ctx: Env, playlistId: String, tracks: List<Track>, seen: (List<Track>) -> Unit): List<Track> {
        if (MusicProvider.isLibrary(playlistId)) return super.findEntries(ctx, playlistId, tracks, seen)
        return MusicProvider.entriesByOffset(tracks, 100, seen) { offset ->
            val j = dz(ctx, "GET", "$API/playlist/$playlistId/tracks?limit=100&index=$offset")
            j["data"].arr.mapNotNull { t -> toTrack(t)?.copy(addedAt = (t["time_add"].long ?: 0) * 1000) } to (j["total"].int ?: 0)
        }
    }

    /** Removal goes by track id: an entry read a while ago names the track, whichever copy. */
    override val keepsEntryIds: Boolean get() = true
    override fun entryProof(playlistId: String) = MusicProvider.EntryProof.ADDED_DATE

    private fun toAlbum(a: JsonElement?): Track? {
        val id = a["id"].long?.toString() ?: return null
        return Track(id = id, title = a["title"].str ?: "", artists = listOfNotNull(a["artist"]["name"].str), isrc = a["upc"].str, kind = Track.KIND_ALBUM)
    }

    private fun toPodcast(p: JsonElement?): Track? {
        val id = p["id"].long?.toString() ?: return null
        return Track(id = id, title = p["title"].str ?: return null, kind = Track.KIND_PODCAST)
    }

    private fun toArtist(a: JsonElement?): Track? {
        val id = a["id"].long?.toString() ?: return null
        val name = a["name"].str ?: return null
        return Track(id = id, title = name, artists = listOf(name), kind = Track.KIND_ARTIST)
    }

    override suspend fun track(ctx: Env, trackId: String): Track? = toTrack(dz(ctx, "GET", "/track/$trackId", allowNoData = true))

    override fun webSearchUrl(ctx: Env, query: String): String = "https://www.deezer.com/search/" + Http.enc(query)

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        when (track.kind) {
            Track.KIND_ALBUM -> {
                track.isrcNorm?.let { upc ->
                    val j = dz(ctx, "GET", "/album/upc:$upc", allowNoData = true)
                    toAlbum(j)?.let { return listOf(it) }
                }
                val artist = track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }
                var j = dz(ctx, "GET", "/search/album", mapOf("q" to "album:\"${Matcher.searchTitle(track.title)}\"" + (artist?.let { " $it" } ?: ""), "limit" to "5"))
                var res = j["data"].arr.mapNotNull { toAlbum(it) }
                if (res.isEmpty()) {
                    j = dz(ctx, "GET", "/search/album", mapOf("q" to listOfNotNull(artist, Matcher.searchTitle(track.title)).joinToString(" "), "limit" to "5"))
                    res = j["data"].arr.mapNotNull { toAlbum(it) }
                }
                return res
            }
            Track.KIND_ARTIST -> {
                val j = dz(ctx, "GET", "/search/artist", mapOf("q" to track.title, "limit" to "5"))
                return j["data"].arr.mapNotNull { toArtist(it) }
            }
            Track.KIND_PODCAST -> {
                val j = dz(ctx, "GET", "/search/podcast", mapOf("q" to track.title, "limit" to "5"))
                return j["data"].arr.mapNotNull { toPodcast(it) }
            }
        }
        track.isrcNorm?.let { isrc ->
            val j = dz(ctx, "GET", "/track/isrc:$isrc", allowNoData = true)
            toTrack(j)?.let { return listOf(it) }
        }
        val title = Matcher.searchTitle(track.title)
        val artist = track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }
        // Deezer's artist:"…" filter answers nothing (#46): the title filtered, the artist as plain words.
        val fielded = buildString {
            append("track:\"").append(title).append('"')
            if (!artist.isNullOrBlank()) append(' ').append(artist)
        }
        var j = dz(ctx, "GET", "/search/track", mapOf("q" to fielded, "limit" to "5"))
        var res = j["data"].arr.mapNotNull { toTrack(it) }
        if (res.isEmpty()) {
            j = dz(ctx, "GET", "/search/track", mapOf("q" to listOfNotNull(artist, title).joinToString(" "), "limit" to "5"))
            res = j["data"].arr.mapNotNull { toTrack(it) }
        }
        return res
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val j = dz(ctx, "POST", "/user/me/playlists", mapOf("title" to name))
        val id = j["id"].long?.toString() ?: throw ProviderException("Deezer: playlist not created")
        // Making a playlist takes the title only: the description is a second call, and a nicety (the playlist is made without it).
        if (description.isNotBlank()) {
            try {
                dz(ctx, "POST", "/playlist/$id", mapOf("description" to description))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ctx.log(this.id, "Deezer: description not set on the new playlist: ${e.message?.take(120)}")
            }
        }
        return Playlist(id, name, 0)
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        dz(ctx, "POST", "/playlist/$playlistId", mapOf("title" to name))
    }

    override val canSetDescription: Boolean get() = canWrite

    /** A reply with no title is not the playlist's: no description to go by (null). */
    override suspend fun playlistDescription(ctx: Env, playlistId: String): String? {
        val j = dz(ctx, "GET", "/playlist/$playlistId")
        if (j["title"].str == null) return null
        return j["description"].str.orEmpty()
    }

    override suspend fun setDescription(ctx: Env, playlistId: String, description: String) {
        dz(ctx, "POST", "/playlist/$playlistId", mapOf("description" to description))
    }

    /** Deezer takes the whole order in one call. */
    override val canReorder: Boolean get() = true
    override val reorderWritesWhole: Boolean get() = true
    override val ordersAlone: Boolean get() = true
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        dz(ctx, "POST", "/playlist/$playlistId/tracks", mapOf("order" to ordered.joinToString(",") { it.id }))
    }

    override val canSetVisibility: Boolean get() = true
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        dz(ctx, "POST", "/playlist/$playlistId", mapOf("public" to public.toString()))
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        dz(ctx, "DELETE", "/playlist/$playlistId")
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) {
            tracks.forEach { dz(ctx, "POST", "/user/me/tracks", mapOf("track_id" to it.id)) }
            return
        }
        if (playlistId == MusicProvider.ALBUMS_ID) {
            tracks.forEach { dz(ctx, "POST", "/user/me/albums", mapOf("album_id" to it.id)) }
            return
        }
        if (playlistId == MusicProvider.ARTISTS_ID) {
            tracks.forEach { dz(ctx, "POST", "/user/me/artists", mapOf("artist_id" to it.id)) }
            return
        }
        if (playlistId == MusicProvider.PODCASTS_ID) {
            tracks.forEach { dz(ctx, "POST", "/user/me/podcasts", mapOf("podcast_id" to it.id)) }
            return
        }
        tracks.chunked(50).forEach { chunk ->
            dz(ctx, "POST", "/playlist/$playlistId/tracks", mapOf("songs" to chunk.joinToString(",") { it.id }))
        }
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) {
            tracks.forEach { dz(ctx, "DELETE", "/user/me/tracks", mapOf("track_id" to it.id)) }
            return
        }
        if (playlistId == MusicProvider.ALBUMS_ID) {
            tracks.forEach { dz(ctx, "DELETE", "/user/me/albums", mapOf("album_id" to it.id)) }
            return
        }
        if (playlistId == MusicProvider.ARTISTS_ID) {
            tracks.forEach { dz(ctx, "DELETE", "/user/me/artists", mapOf("artist_id" to it.id)) }
            return
        }
        if (playlistId == MusicProvider.PODCASTS_ID) {
            tracks.forEach { dz(ctx, "DELETE", "/user/me/podcasts", mapOf("podcast_id" to it.id)) }
            return
        }
        tracks.chunked(50).forEach { chunk ->
            dz(ctx, "DELETE", "/playlist/$playlistId/tracks", mapOf("songs" to chunk.joinToString(",") { it.id }))
        }
    }

    companion object {
        const val SERVICE = "deezer"
        private const val API = "https://api.deezer.com"
        private const val QUOTA = 4
        private const val QUOTA_RETRIES = 3
        private const val QUOTA_WINDOW_MS = 5_000L
    }
}
