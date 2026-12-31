package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import kotlinx.serialization.json.JsonElement

/**
 * What Last.fm and Libre.fm (GNU FM) share: both speak the Audioscrobbler 2.0 API. The "loved" tracks
 * of a user (public profile, the user name is enough) and their recent tracks are sources; signed in
 * with the password too (#51), Loved tracks is also a target: Trackhop loves and unloves tracks for
 * the user (track.love / track.unlove). The password is sent once, to auth.getMobileSession, and only
 * the session key the service gives back is kept. Signed calls carry an api_sig ([signature]).
 *
 * The service itself (its name, address, key, how the session is asked for) is the subclass's:
 * [LastFmProvider], [LibreFmProvider].
 */
abstract class AudioscrobblerProvider(override val slot: String = "") : CredentialsProvider(), NowPlaying {
    /** The API's address (ends with a slash). */
    protected abstract val base: String
    /** The start of the names of the strings that say the service's own name (lastfm_loved_desc, librefm_loved_desc…). */
    protected abstract val prefix: String
    // A target only for Loved tracks, and only once signed in with the password (see [canLove]):
    // these services have no playlists to make.
    override val canWrite = true
    override val canCreatePlaylists = false
    override val canRemoveTracks = true
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    // Loved and unloved by the documented track.love and track.unlove, and listed whole ([tracks]): both ways.
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsRecent = true

    /** The API key sent with every call. */
    protected abstract fun apiKey(ctx: Env): String
    /** The key's shared secret, for the signature of signed calls. */
    protected abstract fun sharedSecret(ctx: Env): String
    /** The parameters that ask for a session (auth.getMobileSession) for [user] and [password]. */
    protected abstract fun sessionParams(user: String, password: String): Map<String, String>
    /** The message of a signed call that needs a secret the user has not given; null when none is needed. */
    protected open fun noSecretMessage(ctx: Env): String? = null

    /**
     * What to say when the service refused the API key itself ([code]: its error, null when the answer
     * held none; [http]: the HTTP status), or null when this answer is no such refusal. Libre.fm takes
     * any key: never. Last.fm since 1 December 2026: a key whose account has no Last.fm Pro ([LastFmProvider]).
     */
    protected open fun keyRefusal(ctx: Env, code: Int?, http: Int, message: String? = null): ProviderException? = null

    /** The refusal already met by the key in use, when it is not worth asking again; null to ask. */
    protected open fun knownRefusal(ctx: Env): ProviderException? = null

    /** The session key, when the account was signed in with its password: loving tracks needs it. */
    protected fun session(ctx: Env): String? = ctx.tokens.get(id)?.extra?.get(SESSION)?.takeIf { it.isNotBlank() }

    /** True when Trackhop can love and unlove tracks for this account. */
    open fun canLove(ctx: Env) = session(ctx) != null

    /** Only the loved tracks can be written, and only once signed in with the password ([canLove]). */
    override fun limits(ctx: Env, playlistId: String?): PlaylistLimits = when {
        playlistId != MusicProvider.LIKED_ID -> PlaylistLimits(write = Why.LIST_NOT_WRITABLE)
        !canLove(ctx) -> PlaylistLimits(write = Why.NEEDS_SIGN_IN)
        else -> PlaylistLimits.NONE
    }

    override fun isConfigured(ctx: Env) = apiKey(ctx).isNotBlank()

    protected suspend fun call(ctx: Env, params: Map<String, String>): JsonElement {
        val key = apiKey(ctx)
        if (key.isBlank()) throw ProviderException(ctx.text("not_configured"))
        knownRefusal(ctx)?.let { throw it }
        val resp = Http.send("GET", "$base?" + Http.query(params + mapOf("api_key" to key, "format" to "json")))
        val j = runCatching { parseJson(resp.body) }.getOrElse { if (resp.ok) throw it else kotlinx.serialization.json.JsonNull }
        keyRefusal(ctx, j["error"].int, resp.code, j["message"].str)?.let { throw it }
        j["error"].int?.let { throw ProviderException("$displayName: ${j["message"].str ?: "error $it"}") }
        if (!resp.ok) throw ProviderException("$displayName: HTTP ${resp.code}")
        return j
    }

    /**
     * A signed write or session call: POST, with api_sig as the Audioscrobbler API wants it (see [signature]). An
     * ended session (error 9) is dropped, so the account reads as read-only again and says how to
     * love tracks; a rate limit (29) or a busy service (16) is waited out once.
     */
    protected suspend fun signedCall(ctx: Env, params: Map<String, String>, retry: Boolean = true): JsonElement {
        val key = apiKey(ctx)
        if (key.isBlank()) throw ProviderException(ctx.text("not_configured"))
        val secret = sharedSecret(ctx)
        if (secret.isBlank()) throw ProviderException(noSecretMessage(ctx) ?: ctx.text("not_configured"))
        knownRefusal(ctx)?.let { throw it }
        val all = params + ("api_key" to key)
        val body = all + mapOf("api_sig" to signature(all, secret), "format" to "json")
        val resp = Http.send("POST", base, body = Http.form(body))
        val j = runCatching { parseJson(resp.body) }.getOrElse { if (resp.ok) throw it else kotlinx.serialization.json.JsonNull }
        keyRefusal(ctx, j["error"].int, resp.code, j["message"].str)?.let { throw it }
        when (val code = j["error"].int) {
            null -> Unit
            9 -> {
                ctx.tokens.get(id)?.let { t -> save(ctx, t.copy(extra = t.extra - SESSION)) }
                throw ProviderException(ctx.text("${prefix}_session_expired"))
            }
            16, 29 -> {
                if (!retry) throw ProviderException("$displayName: ${j["message"].str ?: "error $code"}")
                Http.pause(BACKOFF_MS)
                return signedCall(ctx, params, retry = false)
            }
            else -> throw ProviderException("$displayName: ${j["message"].str ?: "error $code"}")
        }
        if (!resp.ok) throw ProviderException("$displayName: HTTP ${resp.code}")
        return j
    }

    /**
     * Reads the profile; with a password, also asks the service for a session
     * (auth.getMobileSession, [sessionParams]) and keeps only its key, never the password.
     */
    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val name = call(ctx, mapOf("method" to "user.getinfo", "user" to user.trim()))["user"]["name"].str
            ?: throw ProviderException("$displayName: user not found")
        if (secret.isEmpty()) return save(ctx, Tokens(accessToken = name, userName = name))
        val s = signedCall(ctx, mapOf("method" to "auth.getMobileSession") + sessionParams(user.trim(), secret), retry = false)["session"]
        val sk = s["key"].str ?: throw ProviderException("$displayName: no session")
        val sessionName = s["name"].str ?: name
        save(ctx, Tokens(accessToken = sessionName, userName = sessionName, extra = mapOf(SESSION to sk)))
    }

    /** These services have no playlists: what they keep per user, named and explained as the service calls it. */
    override fun libraryEntries(ctx: Env, asTarget: Boolean): List<Playlist> = if (asTarget) listOf(
        // Offered even before the password is given, saying it is needed: the way to find out.
        Playlist(MusicProvider.LIKED_ID, ctx.text("lastfm_loved"), description = ctx.text(if (canLove(ctx)) "${prefix}_loved_target_desc" else "${prefix}_needs_password")),
    ) else listOf(
        Playlist(MusicProvider.LIKED_ID, ctx.text("lastfm_loved"), description = ctx.text("${prefix}_loved_desc")),
        Playlist(MusicProvider.RECENT_ID, ctx.text("recently_played"), description = ctx.text("${prefix}_recent_desc")),
    )

    /** Nothing to list: the loved and recent tracks are library entries. */
    override suspend fun playlists(ctx: Env): List<Playlist> = emptyList()

    /** The entry of the latest plays marked `nowplaying`: not a play yet, and it has no date. */
    private fun isPlaying(t: JsonElement) = t["@attr"]["nowplaying"].str == "true"

    private fun heard(t: JsonElement): Track? {
        val title = t["name"].str ?: return null
        val artist = t["artist"]["#text"].str ?: t["artist"]["name"].str
        return Track(
            id = t["mbid"].str?.takeIf { it.isNotBlank() } ?: t["url"].str ?: "$title|$artist",
            title = title, artists = listOfNotNull(artist), album = t["album"]["#text"].str ?: "",
            addedAt = (t["date"]["uts"].str?.toLongOrNull() ?: 0) * 1000,
        )
    }

    override suspend fun nowPlaying(ctx: Env): List<Playing> {
        val j = call(ctx, mapOf("method" to "user.getrecenttracks", "user" to creds(ctx).userName, "limit" to "1"))
        return list(j["recenttracks"]["track"]).filter(::isPlaying).mapNotNull { t -> heard(t)?.let { Playing(it) } }
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val user = creds(ctx).userName
        if (playlistId == MusicProvider.RECENT_ID) {
            val j = call(ctx, mapOf("method" to "user.getrecenttracks", "user" to user, "limit" to "200"))
            return list(j["recenttracks"]["track"]).mapNotNull { t -> if (isPlaying(t)) null else heard(t) }.distinctBy { it.id }
        }
        if (playlistId != MusicProvider.LIKED_ID) return emptyList()
        val out = LinkedHashSet<Track>()
        // Loved entries with no name to read: not listed, and counted all the same ([LikedCount.skipped]).
        val skipped = LinkedHashSet<Track>()
        var page = 1
        var more: Boolean
        var total: Int? = null
        forgetCount()
        do {
            val j = call(ctx, mapOf("method" to "user.getlovedtracks", "user" to user, "limit" to PAGE.toString(), "page" to page.toString()))
            // An answer that is no list of loved tracks is not an empty one: every love would look taken back.
            val root = j["lovedtracks"] as? kotlinx.serialization.json.JsonObject ?: throw ProviderException("$displayName: an answer without the loved tracks")
            val pages = root["@attr"]["totalPages"].str?.toIntOrNull()
            total = root["@attr"]["total"].str?.toIntOrNull() ?: total
            val entries = list(root["track"])
            for (t in entries) {
                val title = t["name"].str?.takeIf { it.isNotBlank() }
                val artist = t["artist"]["name"].str
                if (title == null) skipped += Track(id = trackId(t, "", artist).takeIf { it != "|$artist" }.orEmpty(), title = "", artists = listOfNotNull(artist))
                else out += Track(id = trackId(t, title, artist), title = title, artists = listOfNotNull(artist), addedAt = (t["date"]["uts"].str?.toLongOrNull() ?: 0) * 1000)
            }
            // Without the number of pages, a full page may have another after it.
            more = if (pages != null) page < pages else entries.size >= PAGE
            // An empty page with others after it, and no count to tell what it left out: not the list.
            if (more && entries.isEmpty() && total == null) throw ProviderException("$displayName: page $page of the loved tracks came back empty")
            page++
        } while (more && (page <= maxLovedPages || nearlyAll(total, out.size + skipped.size)))
        // More loved tracks than are read: the ones read go on with the count of them all ([likedCount]),
        // so a sync adds from them and removes nothing for the ones past the stop. With no count that
        // says so, a list cut here would pass for the whole one: not synced.
        if (more) {
            if (total == null || !com.xlollx.songport.sync.answeredShort(total, out.size + skipped.size)) throw ProviderException("$displayName: more than ${maxLovedPages * PAGE} loved tracks, and only that many can be read: a list cut there is not synced")
            ctx.log(id, "Loved tracks: ${out.size} of $total read, the most that are: nothing is removed for the rest")
        } else if (total != null && total > out.size + skipped.size) {
            // A page that came short, or the list changed while it was read page after page.
            ctx.log(id, "Loved tracks: ${out.size + skipped.size} of $total listed: nothing is removed for the rest")
        }
        if (total != null && (skipped.isNotEmpty() || total > out.size)) lovedCount = LikedCount(total, skipped.toList())
        return out.toList()
    }

    /** The count of the loved tracks when the last reading of them was not the whole list, or left entries out (see [tracks]); null for a whole one. */
    @Volatile private var lovedCount: LikedCount? = null

    /** The loved tracks are being read again, here or another way (Last.fm's public pages): what the last reading counted is over. */
    protected fun forgetCount() { lovedCount = null }

    /** The reading ended before the list did, which holds about [total]. */
    protected fun countCut(total: Int) { lovedCount = LikedCount(total, emptyList()) }

    /** Only for a list short of the service's own count, or with entries that could not be read: a two-way sync removes nothing for those. */
    override suspend fun likedCount(ctx: Env): LikedCount? = lovedCount

    protected suspend fun <T> extra(block: suspend () -> T): T? =
        try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

    /** Last.fm's JSON comes from its XML: a list of one arrives as the object itself, not an array of one. */
    protected fun list(e: JsonElement?): List<JsonElement> = if (e is kotlinx.serialization.json.JsonObject) listOf(e) else e.arr

    /** The same id a track has in the loved list: its MusicBrainz id, else its page, else its names. */
    private fun trackId(t: JsonElement, title: String, artist: String?): String =
        t["mbid"].str?.takeIf { it.isNotBlank() } ?: t["url"].str ?: "$title|$artist"

    /**
     * Last.fm's own spelling of a track (track.search): what loving it should name, so the loved list
     * and its ids match what the search gave.
     */
    override suspend fun search(ctx: Env, track: Track): List<Track> {
        val artist = track.artists.firstOrNull().orEmpty()
        val params = mapOf("method" to "track.search", "track" to track.title, "limit" to "10") + (if (artist.isNotEmpty()) mapOf("artist" to artist) else emptyMap())
        return list(call(ctx, params)["results"]["trackmatches"]["track"]).mapNotNull { t ->
            val title = t["name"].str ?: return@mapNotNull null
            val by = t["artist"].str ?: t["artist"]["name"].str
            Track(id = trackId(t, title, by), title = title, artists = listOfNotNull(by))
        }
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = unsupported(ctx)

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = love(ctx, playlistId, tracks, "track.love")
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = love(ctx, playlistId, tracks, "track.unlove")

    /** Loves or unloves each track, gently paced (Last.fm asks clients to stay well under five calls a second). */
    private suspend fun love(ctx: Env, playlistId: String, tracks: List<Track>, method: String) {
        if (playlistId != MusicProvider.LIKED_ID) unsupported(ctx)
        val sk = session(ctx) ?: throw ProviderException(ctx.text("${prefix}_needs_password"))
        tracks.forEachIndexed { i, t ->
            if (i > 0) Http.pause(LOVE_SPACING_MS)
            signedCall(ctx, mapOf("method" to method, "track" to t.title, "artist" to t.artists.firstOrNull().orEmpty(), "sk" to sk))
        }
    }

    companion object {
        private const val SESSION = "sk"
        /** The services of this API: their Loved tracks list is called so ([R.string.lastfm_loved] in the app). */
        val SERVICES = setOf("lastfm", "librefm")
        private const val LOVE_SPACING_MS = 300L
        /** The pages of loved tracks read at most, two hundred tracks a page: a hundred thousand, far above a real list, so that a reading always ends. */
        @Volatile internal var maxLovedPages = 500
        /** The loved tracks asked for in a page. */
        private const val PAGE = 200
        private const val BACKOFF_MS = 5_000L
        /** The session key's place in the account's sign-in ([Tokens.extra]). */
        internal const val SESSION_KEY = SESSION

        /**
         * The Audioscrobbler api_sig: the md5 of every parameter but format and callback, sorted by name, as
         * name and value one after the other, then the shared secret (last.fm/api/authspec).
         */
        fun signature(params: Map<String, String>, secret: String): String {
            val text = params.filterKeys { it != "format" && it != "callback" }.toSortedMap().entries.joinToString("") { it.key + it.value } + secret
            return java.security.MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }
    }
}
