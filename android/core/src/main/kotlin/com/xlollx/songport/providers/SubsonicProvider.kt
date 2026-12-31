package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistCut
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.CoverAuth
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.HttpResponse
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MusicBrainz
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * API Subsonic (http://www.subsonic.org/pages/api.jsp): copre Navidrome, Airsonic, Gonic, LMS,
 * Funkwhale e gli altri server compatibili. Nessuna registrazione, nessuna quota: solo il tuo server.
 * Autenticazione con token = md5(password + salt) per richiesta, mai la password in chiaro.
 * In alternativa, sui server OpenSubsonic che la offrono, una chiave API (estensione
 * apiKeyAuthentication: parametro `apiKey`, senza `u`, `t`, `s`).
 */
open class SubsonicProvider(override val slot: String = "") : CredentialsProvider(), PlayCounts, RatingWriter, SongMarks {
    override val serviceId = SERVICE
    override val displayName = "Subsonic / Navidrome"
    override val routeNoteName: String? get() = "route_note_server"
    override val brandColor = 0xFF2E7D32
    override val noteName = "provider_note_subsonic"
    // Out of beta (01/11/2026): used against real servers and accounts, and passing LiveServersIT.
    override val beta = false
    override val supportsLikedSongs = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsAlbums = true
    override val supportsArtists = true
    override val matchesByMbid = true
    override val matchesByPath = true
    override val loginForm = LoginForm(needsUrl = true, needsUser = true, needsSecret = true, hintName = "login_hint_subsonic", offersApiKey = true)
    // Behind an authenticating proxy (#135). Its sign-in is in the address, so Authorization stays free for a basic-auth proxy.
    override val offersExtraHeaders: Boolean get() = true

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val base = normalizeUrl(url)
        var t = Tokens(accessToken = secret, userName = user.trim(), extra = mapOf("url" to base))
        // The version this server speaks, when it refuses ours: every later call is made with it.
        // Its kind too ("navidrome", ...), which says whether it has a web search to open.
        try {
            call(ctx, "ping", emptyList(), t, onType = { ty -> t = t.copy(extra = t.extra + (TYPE to ty)) }, onVersion = { v -> t = t.copy(extra = t.extra + ("v" to v)) }, signingIn = true)
        } catch (e: ProviderException) {
            // 41 (token sign-in not supported, LDAP users) or 42 (mechanism not supported): a server that
            // takes no password from apps. When it offers keys, the user is pointed there.
            if ((e.code == 41 || e.code == 42) && APIKEY_EXTENSION in extensions(base)) throw ProviderException(ctx.text("subsonic_apikey_needed"), code = e.code)
            // No keys either (Nextcloud Music, which refuses tokens on purpose): the Subsonic API's older
            // sign-in, with the password, tried once, only over HTTPS or on the home network.
            if (e.code == 41 || e.code == 42) {
                if (!legacyAllowed(base)) throw ProviderException(ctx.text("subsonic_legacy_needs_https"), code = e.code)
                t = t.copy(extra = t.extra + (AUTH to AUTH_LEGACY))
                call(ctx, "ping", emptyList(), t, onType = { ty -> t = t.copy(extra = t.extra + (TYPE to ty)) }, onVersion = { v -> t = t.copy(extra = t.extra + ("v" to v)) }, signingIn = true)
                save(ctx, t)
                return
            }
            throw e
        }
        save(ctx, t)
    }

    /**
     * OpenSubsonic API key sign-in (opensubsonic.netlify.app/docs/extensions/apikeyauth): the server
     * must list `apiKeyAuthentication` in `getOpenSubsonicExtensions` (public, no credentials). The
     * key is then checked with `tokenInfo`, which also names the account it belongs to; each later
     * call carries `apiKey` and no `u`, `t` or `s` (sending both is error 43). The password sign-in
     * ([login]) is untouched: a connection made with it keeps the salted token.
     */
    override suspend fun loginWithApiKey(ctx: Env, url: String, apiKey: String) {
        val base = normalizeUrl(url)
        val key = apiKey.trim()
        if (key.isEmpty()) throw ProviderException(ctx.text("subsonic_apikey_invalid"))
        if (APIKEY_EXTENSION !in extensions(base)) throw ProviderException(ctx.text("subsonic_apikey_unsupported"))
        var t = Tokens(accessToken = key, extra = mapOf("url" to base, AUTH to AUTH_APIKEY))
        val info = try {
            call(ctx, "tokenInfo", emptyList(), t, onType = { ty -> t = t.copy(extra = t.extra + (TYPE to ty)) }, onVersion = { v -> t = t.copy(extra = t.extra + ("v" to v)) }, signingIn = true)
        } catch (e: ProviderException) {
            if (e.code == ERROR_INVALID_KEY) throw ProviderException(ctx.text("subsonic_apikey_invalid"), code = e.code)
            throw e
        }
        save(ctx, t.copy(userName = info["tokenInfo"]["username"].str.orEmpty()))
    }

    /** The OpenSubsonic extensions [base] lists; none for a plain Subsonic server or one that refuses the call. */
    internal suspend fun extensions(base: String): Set<String> {
        val resp = Http.send("GET", "$base/rest/getOpenSubsonicExtensions?v=$API_VERSION&c=Songport&f=json", mapOf("Accept" to "application/json"))
        if (!resp.ok) return emptySet()
        val r = runCatching { parseJson(resp.body)["subsonic-response"] }.getOrNull() ?: return emptySet()
        if (r["status"].str != "ok") return emptySet()
        return r["openSubsonicExtensions"].arr.mapNotNull { it["name"].str }.toSet()
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /**
     * The sign-in parameters of one request, a new salt each time. An API key goes alone: with it,
     * u, t and s are an error (43, conflicting mechanisms).
     */
    private fun auth(t: Tokens): List<Pair<String, String>> = when (t.extra[AUTH]) {
        AUTH_APIKEY -> listOf("apiKey" to t.accessToken)
        // A server that refuses the salted token (Nextcloud Music): the password itself, hex-encoded
        // as the Subsonic API's older sign-in has it. Only where [legacyAllowed] (HTTPS or the home network).
        AUTH_LEGACY -> listOf("u" to t.userName, "p" to legacyPassword(t.accessToken))
        else -> {
            val salt = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            listOf("u" to t.userName, "t" to md5(t.accessToken + salt), "s" to salt)
        }
    }

    /**
     * Where this server's pictures are read, with their sign-in registered ([CoverAuth]): `getCoverArt`
     * takes the same parameters as every call, added only as the picture is read, so the address a
     * playlist carries has none of them.
     */
    private fun coverBase(ctx: Env): String {
        val t = creds(ctx)
        val base = t.extra["url"] ?: ""
        val version = t.extra["v"] ?: API_VERSION
        CoverAuth.register(base) { url, _ ->
            url.newBuilder().apply { (auth(t) + listOf("v" to version, "c" to "Songport")).forEach { (k, v) -> setQueryParameter(k, v) } }.build()
        }
        return base
    }

    /** A playlist's picture: `getCoverArt` with the id the listing names (`coverArt`), null without one. */
    internal fun coverUrl(base: String, p: JsonElement?): String? =
        p["coverArt"].str?.takeIf { it.isNotBlank() }?.let { "$base/rest/getCoverArt?id=${Http.enc(it)}&size=600" }

    /** Chiamata REST Subsonic; i parametri ripetibili (songIdToAdd…) passano come lista di coppie. */
    protected suspend fun call(
        ctx: Env, method: String, params: List<Pair<String, String>>, t: Tokens = creds(ctx),
        // Connections made before 1.3.2 never stored the server's kind: the first answer records it.
        onType: (String) -> Unit = { ty -> ctx.tokens.get(id)?.let { cur -> save(ctx, cur.copy(extra = cur.extra + (TYPE to ty))) } },
        onVersion: (String) -> Unit = { v -> save(ctx, t.copy(extra = t.extra + ("v" to v))) },
        // A sign-in being made: a refusal is a wrong password, not a session gone.
        signingIn: Boolean = false,
        // Everything in the body of a POST, the sign-in too: a server or a proxy that does not read it does nothing.
        form: Boolean = false,
    ): JsonElement {
        var version = t.extra["v"] ?: API_VERSION
        while (true) {
            // "c" stays "Songport" after the rename to Trackhop: Navidrome and others register a player
            // per client name, with the admin's settings (transcoding, ...) attached to it.
            val common = auth(t) + listOf("v" to version, "c" to "Songport", "f" to "json")
            val query = (common + params).joinToString("&") { (k, v) -> "${Http.enc(k)}=${Http.enc(v)}" }
            // Every call goes as GET, writes too: a write ([WRITES]) that got a 502/503/504 may have been
            // applied behind the proxy, and sent again it adds the songs twice, removes other songs (the
            // same positions) or makes a second playlist. Only reads are tried again on those.
            val at = "${t.extra["url"]}/rest/$method"
            val resp = if (form) Http.send("POST", at, mapOf("Accept" to "application/json"), Http.jsonBody(query, "application/x-www-form-urlencoded"))
                else Http.send("GET", "$at?$query", mapOf("Accept" to "application/json"), retryServerErrors = method !in WRITES, once = method in WRITES)
            if (form) formRefusal(resp)?.let { throw it }
            checkProxy(ctx, resp)
            if (resp.code == 401 && !signingIn) throw sessionRefused(displayName)
            if (!resp.ok) throw ProviderException("$displayName: HTTP ${resp.code}")
            val r = parseJson(resp.body)["subsonic-response"] ?: throw ProviderException("$displayName: unexpected response")
            if (r["status"].str == "ok") {
                // OpenSubsonic servers name themselves in every answer; plain Subsonic ones do not.
                r["type"].str?.lowercase()?.takeIf { it.isNotBlank() && it != t.extra[TYPE] }?.let(onType)
                return r
            }
            // Error 30, "server must upgrade": an older server (Airsonic-Advanced speaks 1.15.0) refuses a
            // newer client version. Its own version is in the answer; once per call, then remembered.
            val older = olderVersion(r, version)
            if (older != null) { version = older; onVersion(older); continue }
            if (isAmpacheWrongPassword(r)) throw ProviderException(ctx.text("error_ampache_subsonic_password"))
            // 40 (wrong user or password) or 44 (invalid API key) on a call of a signed-in account:
            // the password was changed, the key or the user removed. A new sign-in is needed.
            val code = r["error"]["code"].int
            if (!signingIn && (code == ERROR_WRONG_CREDENTIALS || code == ERROR_INVALID_KEY)) throw sessionRefused(displayName)
            throw ProviderException("$displayName: ${r["error"]["message"].str ?: "error ${r["error"]["code"].int}"}", code = r["error"]["code"].int ?: 0)
        }
    }

    /** Its session renewed the way "Reconnect" and the keep-alive ask: one signed-in call, a refusal being a session gone. */
    override suspend fun keepAlive(ctx: Env): KeepAlive = KeepAlive.probe(ctx, this) { call(ctx, "ping", emptyList()) }

    internal fun toTrack(s: JsonElement?, index: Int? = null): Track? {
        val id = s["id"].str ?: return null
        return Track(
            id = id,
            title = s["title"].str ?: "",
            artists = listOfNotNull(s["artist"].str),
            album = s["album"].str ?: "",
            durationMs = (s["duration"].long ?: 0) * 1000,
            itemId = index?.toString(),
            year = s["year"].int ?: 0,
            // OpenSubsonic servers list all of a file's genres; older ones the first.
            genre = s["genres"].arr.mapNotNull { it["name"].str?.trim()?.ifEmpty { null } }.joinToString("; ").ifEmpty { s["genre"].str?.trim().orEmpty() },
            // OpenSubsonic servers (Navidrome) list the file's ISRCs; older ones a single string or nothing.
            isrc = s["isrc"].arr.firstNotNullOfOrNull { it.str } ?: s["isrc"].str,
            // The recording id the file is tagged with (OpenSubsonic, and Subsonic since 1.14).
            mbids = listOfNotNull(MusicBrainz.mbid(s["musicBrainzId"].str)),
            addedAt = com.xlollx.songport.sync.Durations.parseInstant(s["created"].str),
            // The user's own stars (1..5), where the server lists them; absent = not rated.
            rating = (s["userRating"].int ?: 0).coerceIn(0, 5),
            albumId = s["albumId"].str,
            // The file's path: the real one, or on Navidrome without "Report real path" one made of the
            // tags ("[Unknown Artist]/[Unknown Album]/file name.mp3" for an untagged file).
            path = s["path"].str?.takeIf { it.isNotBlank() },
            trackNo = s["track"].int ?: 0,
            discNo = s["discNumber"].int ?: 0,
            // OpenSubsonic servers only (Navidrome; Gonic leaves it empty in a playlist's listing).
            albumArtist = s["displayAlbumArtist"].str.orEmpty(),
        )
    }

    /** Navidrome's own web player searches songs; other Subsonic servers have no search page to link. */
    override fun webSearchUrl(ctx: Env, query: String): String? {
        val t = ctx.tokens.get(id) ?: return null
        val base = t.extra["url"] ?: return null
        return if (t.extra[TYPE] == NAVIDROME) navidromeSearchUrl(base, query) else null
    }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val me = creds(ctx).userName
        val listed = call(ctx, "getPlaylists", emptyList())["playlists"]["playlist"].arr
        val base = coverBase(ctx)
        return listed.mapNotNull { p ->
            // A key whose account the server did not name: every listed playlist counts as the user's.
            Playlist(p["id"].str ?: return@mapNotNull null, p["name"].str ?: "", p["songCount"].int ?: -1, ownedByMe = me.isBlank() || (p["owner"].str ?: me) == me,
                imageUrl = coverUrl(base, p), isPublic = p["public"].bool)
        }
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> =
        if (playlistId == MusicProvider.LIKED_ID) {
            // The day of the star, not `created`, the day the file came to the server; none where the server does not say.
            call(ctx, "getStarred2", emptyList())["starred2"]["song"].arr.mapNotNull { s -> toTrack(s)?.copy(addedAt = com.xlollx.songport.sync.Durations.parseInstant(s["starred"].str)) }
        } else if (playlistId == MusicProvider.ALBUMS_ID) {
            call(ctx, "getStarred2", emptyList())["starred2"]["album"].arr.mapNotNull { toAlbum(it) }
        } else if (playlistId == MusicProvider.ARTISTS_ID) {
            call(ctx, "getStarred2", emptyList())["starred2"]["artist"].arr.mapNotNull { toArtist(it) }
        } else {
            finishRewrite(ctx, playlistId)
            entries(ctx, playlistId).also { now -> wroteAgain(ctx, playlistId, now.map { it.id }) }
        }

    private suspend fun entries(ctx: Env, playlistId: String): List<Track> =
        call(ctx, "getPlaylist", listOf("id" to playlistId))["playlist"]["entry"].arr.mapIndexedNotNull { i, s -> toTrack(s, i) }

    /** Each song of the playlist (or of the starred ones) with its `playCount`, as the server counts it for the user. */
    override suspend fun playlistPlays(ctx: Env, playlistId: String): List<Listening.Play> {
        val songs = when {
            playlistId == MusicProvider.LIKED_ID -> call(ctx, "getStarred2", emptyList())["starred2"]["song"].arr
            MusicProvider.isLibrary(playlistId) -> return emptyList()
            else -> call(ctx, "getPlaylist", listOf("id" to playlistId))["playlist"]["entry"].arr
        }
        return songs.mapNotNull { s -> toTrack(s)?.let { Listening.subsonicPlay(s, it) } }
    }

    /**
     * The API sorts albums by plays (getAlbumList2 type=frequent, only those played), not songs: the songs of the
     * albums played, the most played first, by their own `playCount`; at most [TOP_ALBUMS] albums, one call each. All of
     * them only when the server's list ended (a page with nothing in it, or an album it says was never played).
     */
    override suspend fun topPlays(ctx: Env, n: Int, onProgress: (Int) -> Unit): Listening.Counted {
        val out = LinkedHashMap<String, Listening.Play>()
        fun read(all: Boolean) = Listening.Counted(out.values.sortedByDescending { it.plays }.take(n), all && out.size <= n)
        val albums = HashSet<String>()
        var opened = 0
        // A dated copy (PlayHistory) asks for more songs than a Hopback, once a month: from more albums, then.
        val most = if (n > Listening.MAX_PLAYED) 2 * TOP_ALBUMS else TOP_ALBUMS
        while (albums.size < most) {
            val page = call(ctx, "getAlbumList2", listOf("type" to "frequent", "size" to "${minOf(TOP_ALBUMS, most - albums.size)}", "offset" to "${albums.size}"))["albumList2"]["album"].arr
            // A server that takes no offset lists the same albums again: nothing says that they are all.
            val more = page.filter { a -> a["id"].str?.let(albums::add) == true }
            if (more.isEmpty()) return read(all = page.isEmpty())
            for (a in more) {
                if (a["playCount"].int == 0) return read(all = true)
                call(ctx, "getAlbum", listOf("id" to a["id"].str!!))["album"]["song"].arr.forEach { s ->
                    toTrack(s)?.let { Listening.subsonicPlay(s, it) }?.takeIf { it.plays > 0 }?.let { out.putIfAbsent(it.track.id, it) }
                }
                onProgress(out.size)
                if (++opened >= FEW_ALBUMS && out.size >= n) return read(all = false)
            }
        }
        return read(all = false)
    }

    override suspend fun search(ctx: Env, track: Track): List<Track> {
        when (track.kind) {
            Track.KIND_ALBUM -> {
                val q = (listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }) + Matcher.searchTitle(track.title)).joinToString(" ")
                val r = call(ctx, "search3", listOf("query" to q, "songCount" to "0", "albumCount" to "5", "artistCount" to "0"))["searchResult3"]["album"].arr.mapNotNull { toAlbum(it) }
                // Servers index album titles alone too: the artist in the query can hide a match.
                return r.ifEmpty { call(ctx, "search3", listOf("query" to Matcher.searchTitle(track.title), "songCount" to "0", "albumCount" to "5", "artistCount" to "0"))["searchResult3"]["album"].arr.mapNotNull { toAlbum(it) } }
            }
            Track.KIND_ARTIST -> return call(ctx, "search3", listOf("query" to track.title, "songCount" to "0", "albumCount" to "0", "artistCount" to "5"))["searchResult3"]["artist"].arr.mapNotNull { toArtist(it) }
        }
        val title = Matcher.searchTitle(track.title)
        val q = (listOfNotNull(track.artists.firstOrNull()?.let { Matcher.searchArtist(it) }) + title).joinToString(" ")
        suspend fun songs(query: String, count: Int) = call(ctx, "search3", listOf("query" to query, "songCount" to "$count", "albumCount" to "0", "artistCount" to "0"))["searchResult3"]["song"].arr
            .mapNotNull { toTrack(it) }
        // Navidrome answers a query that is a MusicBrainz id with the file tagged with it: the exact
        // recording, whatever its title. Another server's answer is kept only if it carries that id.
        for (mbid in track.mbids.take(MBID_QUERIES)) songs(mbid, 5).filter { mbid in it.mbids }.takeIf { it.isNotEmpty() }?.let { return it }
        // Gonic and Ampache match the query against the title alone ("metallica battery" finds nothing):
        // then the title, as written and bare, while nothing close is found, with the artist's songs first.
        val first = songs(q, 5)
        var full: String? = null
        var found = Matcher.searchByTitles(track, Matcher.titleTerms(track.title).filterNot { it.equals(q, ignoreCase = true) }, first) { term -> songs(term, TITLES).also { if (it.size >= TITLES) full = term } }
        // As many as asked for and none of them close: a title many songs have ("Everybody", #220). More of them, once.
        // Gonic does not list an artist who is only on compilations, so [artistSongs] does not find that song. Navidrome was asked by artist too.
        full?.takeIf { creds(ctx).extra[TYPE] != NAVIDROME && Matcher.bestScored(track, found, Matcher.REVIEW_THRESHOLD, Matcher.SERVER_POLICY) == null }
            ?.let { found = (found + songs(it, ARTIST_SONGS)).distinctBy { t -> t.id } }
        return if (found.size == first.size) first else Matcher.byArtist(track, found).sortedByDescending { Matcher.score(track, it, Matcher.SERVER_POLICY) }.take(5)
    }

    /**
     * One `search3` by the artist's name: Navidrome and the others that search a song's artist too answer
     * with the songs. Where only titles are searched (Gonic, Ampache), the artist it lists is opened
     * (`getArtist`), then the albums, [ARTIST_ALBUMS] at most (`getAlbum`, one call each). Gonic counts the
     * compilations among them: only the artist's songs are kept.
     */
    override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> {
        val name = names.firstOrNull() ?: return emptyList()
        suspend fun ask(query: String, songs: Int) = call(ctx, "search3", listOf("query" to query, "songCount" to "$songs", "albumCount" to "0", "artistCount" to "50"))["searchResult3"]
        fun ids(r: JsonElement?) = r["artist"].arr.filter { Matcher.isBy(names, Track(id = "", title = "", artists = listOfNotNull(it["name"].str))) }.mapNotNull { it["id"].str }
        val first = ask(name, ARTIST_SONGS)
        val songs = first["song"].arr.mapNotNull { toTrack(it) }.filter { Matcher.isBy(names, it) }
        // A song whose title does not hold the name was found by its artist: this server searches artists.
        val folded = Matcher.normalizeArtist(name)
        if (songs.any { folded !in Matcher.normalizeTitle(it.title) }) return songs
        val word = Matcher.plainWord(name)
        val artists = ids(first).ifEmpty { if (word == null || word.equals(name, ignoreCase = true)) emptyList() else ids(ask(word, 0)) }
        val albums = artists.flatMap { call(ctx, "getArtist", listOf("id" to it))["artist"]["album"].arr }.mapNotNull { it["id"].str }.distinct().take(ARTIST_ALBUMS)
        return (songs + albums.flatMap { a -> call(ctx, "getAlbum", listOf("id" to a))["album"]["song"].arr.mapNotNull { toTrack(it) }.filter { Matcher.isBy(names, it) } }).distinctBy { it.id }
    }

    /** OpenSubsonic: an empty query lists every song, a page at a time. */
    override suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit): List<Track> {
        val out = ArrayList<Track>()
        var offset = 0
        while (true) {
            val page = call(ctx, "search3", listOf("query" to "", "songCount" to "$LIBRARY_PAGE", "songOffset" to "$offset", "albumCount" to "0", "artistCount" to "0"))["searchResult3"]["song"].arr
            out += page.mapNotNull { toTrack(it) }
            offset += page.size
            onProgress(out.size)
            if (page.size < LIBRARY_PAGE) return out
        }
    }

    /**
     * Navidrome and the others read lyrics from the file's tags and from a `.lrc` or `.txt` file next
     * to it (Navidrome: LyricsPriority, ".lrc,.txt,embedded" among its defaults); the API has no call
     * that adds them.
     */
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.SIDECAR

    /**
     * Every song (search3, as [librarySongs]) with its `path`, and whether the server has lyrics for it:
     * `getLyricsBySongId` where the server lists the OpenSubsonic `songLyrics` extension, else the
     * older `getLyrics` by artist and title. One call per song. Navidrome reports the real path only
     * with Subsonic.DefaultReportRealPath (or the player's "Report real path") on.
     */
    override suspend fun lyricsSongs(ctx: Env, onProgress: (Int) -> Unit): List<LyricsSong> {
        val songs = ArrayList<JsonElement>()
        var offset = 0
        while (true) {
            val page = call(ctx, "search3", listOf("query" to "", "songCount" to "$LIBRARY_PAGE", "songOffset" to "$offset", "albumCount" to "0", "artistCount" to "0"))["searchResult3"]["song"].arr
            songs += page
            offset += page.size
            if (page.size < LIBRARY_PAGE) break
        }
        val byId = LYRICS_EXTENSION in extensions(creds(ctx).extra["url"].orEmpty())
        val out = ArrayList<LyricsSong>()
        for (s in songs) {
            val t = toTrack(s) ?: continue
            val has = if (byId) {
                call(ctx, "getLyricsBySongId", listOf("id" to t.id))["lyricsList"]["structuredLyrics"].arr
                    .any { l -> l["line"].arr.any { !it["value"].str.isNullOrBlank() } }
            } else if (t.artists.isEmpty() || t.title.isBlank()) false
            else !call(ctx, "getLyrics", listOf("artist" to t.artists.first(), "title" to t.title))["lyrics"]["value"].str.isNullOrBlank()
            out += LyricsSong(t, has, s["path"].str)
            onProgress(out.size)
        }
        return out
    }

    private fun toAlbum(a: JsonElement?): Track? {
        val id = a["id"].str ?: return null
        return Track(id = id, title = a["name"].str ?: a["album"].str ?: "", artists = listOfNotNull(a["artist"].str), kind = Track.KIND_ALBUM)
    }

    private fun toArtist(a: JsonElement?): Track? {
        val id = a["id"].str ?: return null
        val name = a["name"].str ?: return null
        return Track(id = id, title = name, artists = listOf(name), kind = Track.KIND_ARTIST)
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val r = call(ctx, "createPlaylist", listOf("name" to name))
        val id = r["playlist"]["id"].str
            ?: call(ctx, "getPlaylists", emptyList())["playlists"]["playlist"].arr.lastOrNull { it["name"].str == name }?.get("id").str
            ?: throw ProviderException("$displayName: playlist not created")
        return Playlist(id, name, 0)
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) {
            tracks.chunked(50).forEach { chunk -> call(ctx, "star", chunk.map { "id" to it.id }) }
            return
        }
        if (playlistId == MusicProvider.ALBUMS_ID) {
            tracks.chunked(50).forEach { chunk -> call(ctx, "star", chunk.map { "albumId" to it.id }) }
            return
        }
        if (playlistId == MusicProvider.ARTISTS_ID) {
            tracks.chunked(50).forEach { chunk -> call(ctx, "star", chunk.map { "artistId" to it.id }) }
            return
        }
        // After the rest of a list left short, not in the middle of it.
        finishRewrite(ctx, playlistId)
        tracks.chunked(100).forEach { chunk ->
            call(ctx, "updatePlaylist", listOf("playlistId" to playlistId) + chunk.map { "songIdToAdd" to it.id })
            wroteAgain(ctx, playlistId, chunk.map { it.id })
        }
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        call(ctx, "updatePlaylist", listOf("playlistId" to playlistId, "name" to name))
    }

    override val canSetVisibility: Boolean get() = true
    override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) {
        call(ctx, "updatePlaylist", listOf("playlistId" to playlistId, "public" to public.toString()))
    }

    /** `setRating` takes a song's id and an album's alike (rating 0 = none, 1..5). */
    override suspend fun setSongRating(ctx: Env, songId: String, stars: Int): Boolean {
        call(ctx, "setRating", listOf("id" to songId, "rating" to "${stars.coerceIn(0, 5)}"))
        return true
    }

    override suspend fun albumRating(ctx: Env, albumId: String): Int =
        (call(ctx, "getAlbum", listOf("id" to albumId))["album"]["userRating"].int ?: 0).coerceIn(0, 5)

    override suspend fun setAlbumRating(ctx: Env, albumId: String, stars: Int): Boolean {
        call(ctx, "setRating", listOf("id" to albumId, "rating" to "${stars.coerceIn(0, 5)}"))
        return true
    }

    override suspend fun song(ctx: Env, songId: String): Track? =
        toTrack(call(ctx, "getSong", listOf("id" to songId))["song"])

    // ---- stars and plays carried from or to another server (SongMarks). `scrobble` is the only call about plays:
    // it says that a song was played, and is no way to set a count.

    override val setsStars: Boolean get() = takesRatings

    private fun marked(s: JsonElement?): SongMarks.Marked? = toTrack(s)?.let { SongMarks.Marked(it, it.rating, s["playCount"].int ?: 0) }
    private fun markedAlbum(a: JsonElement?): SongMarks.Marked? = toAlbum(a)?.let { SongMarks.Marked(it, (a["userRating"].int ?: 0).coerceIn(0, 5), a["playCount"].int ?: 0) }

    override suspend fun markedSongs(ctx: Env, onProgress: (Int) -> Unit): List<SongMarks.Marked> = SongMarks.paged(LIBRARY_PAGE, onProgress) { start ->
        call(ctx, "search3", listOf("query" to "", "songCount" to "$LIBRARY_PAGE", "songOffset" to "$start", "albumCount" to "0", "artistCount" to "0"))["searchResult3"]["song"].arr.map { marked(it) }
    }

    override suspend fun markedAlbums(ctx: Env): List<SongMarks.Marked> = SongMarks.paged(LIBRARY_PAGE, {}) { start ->
        call(ctx, "getAlbumList2", listOf("type" to "alphabeticalByName", "size" to "$LIBRARY_PAGE", "offset" to "$start"))["albumList2"]["album"].arr.map { markedAlbum(it) }
    }

    override suspend fun marked(ctx: Env, id: String, album: Boolean): SongMarks.Marked =
        (if (album) markedAlbum(call(ctx, "getAlbum", listOf("id" to id))["album"]) else marked(call(ctx, "getSong", listOf("id" to id))["song"])) ?: throw ProviderException("$displayName: $id is not in the library")

    override suspend fun markStars(ctx: Env, id: String, stars: Int) { setSongRating(ctx, id, stars) }

    override val losesIds: Boolean get() = true

    /** `getScanStatus`: Navidrome adds `lastScan`, the end of its last scan; other servers leave it out (null). */
    override suspend fun lastScan(ctx: Env): Long? =
        scanTime(call(ctx, "getScanStatus", emptyList())["scanStatus"]["lastScan"].str)

    override val canStartScan: Boolean get() = true

    /** `startScan` (Subsonic 1.15): error 50, "not authorized", is an account that is no administrator. */
    override suspend fun startScan(ctx: Env): Boolean = try {
        call(ctx, "startScan", emptyList())
        true
    } catch (e: ProviderException) {
        if (e.code == ERROR_NOT_AUTHORIZED) false else throw e
    }

    override suspend fun scanRunning(ctx: Env): Boolean? = call(ctx, "getScanStatus", emptyList())["scanStatus"]["scanning"].bool

    /** "2025-11-26T20:15:03.123456789Z" or with an offset, as epoch ms; null when missing or unreadable. */
    internal fun scanTime(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        return runCatching { java.time.OffsetDateTime.parse(s.trim()).toInstant().toEpochMilli() }.getOrNull()?.takeIf { it > 0 }
    }

    /** `getSong` for each id: error 70, "data not found", is a song the server no longer has. */
    override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> {
        val lost = LinkedHashSet<String>()
        for (id in ids) {
            try { call(ctx, "getSong", listOf("id" to id)) } catch (e: ProviderException) { if (e.code == ERROR_NOT_FOUND) lost += id else throw e }
        }
        return lost
    }

    /**
     * `createPlaylist` with the playlist's id replaces its whole list of songs (Navidrome, Gonic,
     * Airsonic), entries whose song is gone included. An address holds about [REPLACE_FIRST] songs: a
     * longer list goes in one POST where the server says it takes forms (OpenSubsonic's formPost:
     * Navidrome; Gonic 0.23 does not say so), and in parts elsewhere ([rewriteInParts]).
     */
    override suspend fun replaceTracks(ctx: Env, playlistId: String, tracks: List<Track>): Boolean {
        if (MusicProvider.isLibrary(playlistId)) return false
        val ids = tracks.map { it.id }
        val pending = ctx.keyValues(REWRITES)
        val key = "$id|$playlistId"
        rewriting(key).withLock {
            // Whatever an earlier rewrite left to finish, this list takes its place.
            if (ids.size <= REPLACE_FIRST || replacedByForm(ctx, playlistId, ids)) {
                if (ids.size <= REPLACE_FIRST) createWith(ctx, playlistId, ids)
                if (!pending[key].isNullOrEmpty()) pending[key] = ""
            } else rewriteInParts(ctx, playlistId, ids)
        }
        return true
    }

    private suspend fun createWith(ctx: Env, playlistId: String, ids: List<String>, form: Boolean = false) {
        call(ctx, "createPlaylist", listOf("playlistId" to playlistId) + ids.map { "songId" to it }, form = form)
    }

    /**
     * The whole list in one POST, then read back: an "ok" may be for a part of the form, and a failure may
     * come from what stands before a server that wrote it all. False when the playlist is still not [ids],
     * to be written in parts: this server, or what stands before it, takes no such form.
     */
    private suspend fun replacedByForm(ctx: Env, playlistId: String, ids: List<String>): Boolean {
        if (FORM_EXTENSION !in extensions(creds(ctx).extra["url"].orEmpty())) return false
        var failure: Exception? = null
        try {
            createWith(ctx, playlistId, ids, form = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FormRefused) {
            ctx.log(id, "a playlist of ${ids.size} songs not taken in one call (${e.message}): written in parts")
            return false
        } catch (e: FormFailed) {
            failure = ProviderException(e.message.orEmpty())
        } catch (e: ProviderException) {
            // The server's own answer (a song it no longer has, a playlist of someone else's), or a pause it asks for.
            throw e
        } catch (e: Exception) {
            failure = e
        }
        var now = listedIds(ctx, playlistId)
        var looks = 0
        // Not there yet after a failure: the server may still be writing it.
        while (now != ids && (now == null || failure != null) && looks < REWRITE_RETRIES) {
            Http.pause(REWRITE_PAUSE_MS * ++looks)
            now = listedIds(ctx, playlistId)
        }
        if (now == ids) return true
        if (now == null) {
            // Not readable: the server's word stands, whichever it was. A form is written whole or not at all.
            failure?.let { throw it }
            ctx.log(id, "a playlist of ${ids.size} songs written in one call could not be read back")
            return true
        }
        ctx.log(id, "a playlist of ${ids.size} songs sent in one call (${failure?.message ?: "answered ok"}) reads back as ${now.size}: written in parts")
        return false
    }

    /**
     * What in [resp] says that nothing was read of a form ([FormRefused]), null for an answer to it: a proxy
     * that lets no POST through; a redirect, which drops the body and with it the sign-in (error 10 or 40)
     * and the answer's format; more songs than the server takes at once (0). A refusal of the playlist or
     * of a song (50, 70) is an answer: in parts it would be the same, with the list cut. A server error says
     * nothing either way ([FormFailed]).
     */
    private fun formRefusal(resp: HttpResponse): Exception? {
        if (resp.code in 400..499 && resp.code != 429 || resp.code == 501) return FormRefused("HTTP ${resp.code}")
        if (resp.code >= 500) return FormFailed("$displayName: HTTP ${resp.code}")
        if (!resp.ok) return null
        val r = runCatching { parseJson(resp.body)["subsonic-response"] }.getOrNull() ?: return FormRefused("no Subsonic answer")
        val code = if (r["status"].str == "ok") return null else r["error"]["code"].int ?: 0
        return if (code in FORM_UNREAD) FormRefused("error $code") else null
    }

    /** How long a stop waits for a list being written in parts; past it the next read puts the rest back. Shorter in tests. */
    internal var stopGraceMs = 20_000L

    /**
     * A stop asked while a list is written in parts ([run]: the job it stops). It lets the list be
     * finished while all goes well, for [stopGraceMs] at most: nothing is waited for or tried again.
     */
    private inner class Stopping(private val run: Job?) {
        private var since = 0L
        fun asked(): Boolean = run?.isActive == false
        /** Asked, and too long ago to go on. */
        fun over(): Boolean {
            if (!asked()) return false
            if (since == 0L) since = System.nanoTime()
            return System.nanoTime() - since >= stopGraceMs * 1_000_000
        }
        /** What the playlist lists; null when it cannot be read, or at once when the stop is asked. */
        suspend fun listed(ctx: Env, playlistId: String): List<String>? =
            try { if (run == null) listedIds(ctx, playlistId) else withContext(run) { listedIds(ctx, playlistId) } } catch (_: CancellationException) { null }
    }

    /**
     * [ids] written over the playlist by a server that takes them [REPLACE_FIRST] at a time: the first
     * replace the list, the others follow. In between the playlist is short, so what is being written is
     * kept ([Rewrite]) until it is all there, a step that fails is taken up again from what the server
     * holds, and one that still fails (or a stop, see [Stopping]) is a [PlaylistCut]: the rest goes back
     * before the playlist is read next ([finishRewrite]), the app closed in between or not.
     */
    private suspend fun rewriteInParts(ctx: Env, playlistId: String, ids: List<String>) {
        val stop = Stopping(currentCoroutineContext()[Job])
        withContext(NonCancellable) {
            val pending = ctx.keyValues(REWRITES)
            val key = "$id|$playlistId"
            val first = ids.take(REPLACE_FIRST)
            val rewrite = Rewrite(System.currentTimeMillis(), held = 0, step = first.size, ids)
            pending[key] = rewrite.kept()
            var failures = 0
            while (true) {
                try {
                    createWith(ctx, playlistId, first)
                    break
                } catch (e: Exception) {
                    // Refused by the server itself (a song it no longer has, a playlist of someone else's): nothing written.
                    if (e is ProviderException && e.code != 0) { pending[key] = ""; throw e }
                    val now = stop.listed(ctx, playlistId)
                    if (now == first) break
                    // The same list written over itself again does no harm.
                    if (!stop.asked() && ++failures <= REWRITE_RETRIES) { Http.pause(REWRITE_PAUSE_MS * failures); continue }
                    // Not written: the playlist is as it was. Not even readable: the next read settles it.
                    if (now != null) pending[key] = ""
                    throw e
                }
            }
            appendRest(ctx, playlistId, rewrite.copy(held = first.size), first.size, stop)
            pending[key] = ""
        }
    }

    /** The songs of [rewrite] from [from] on added to the playlist, which holds those before them. */
    private suspend fun appendRest(ctx: Env, playlistId: String, rewrite: Rewrite, from: Int, stop: Stopping) {
        val pending = ctx.keyValues(REWRITES)
        val ids = rewrite.ids
        var there = from
        // The entries the playlist lists: fewer than [there] once a song the server no longer has is left out.
        var held = rewrite.held
        // Up to here the songs go one at a time: the server refused them together for one it no longer has.
        var singly = 0
        var failures = 0
        // [known]: the playlist holds [held] entries for sure, no step is on its way.
        fun cut(why: String?, known: Boolean): Nothing {
            if (known) pending["$id|$playlistId"] = rewrite.copy(held = held, step = 0).kept()
            ctx.log(id, "a playlist written again was left at $there of ${ids.size} songs: ${why?.take(160)}")
            throw PlaylistCut(there, ids.size, ctx.text("error_playlist_cut", displayName, there, ids.size))
        }
        while (there < ids.size) {
            val chunk = ids.subList(there, minOf(there + if (there < singly) 1 else REPLACE_FIRST, ids.size))
            if (stop.over()) cut("stopped", known = true)
            pending["$id|$playlistId"] = rewrite.copy(held = held, step = chunk.size).kept()
            try {
                call(ctx, "updatePlaylist", listOf("playlistId" to playlistId) + chunk.map { "songIdToAdd" to it })
                there += chunk.size
                held += chunk.size
            } catch (e: Exception) {
                // Written or not before it failed? What the playlist holds says it; not known, nothing more is sent.
                var now = stop.listed(ctx, playlistId)
                while (now == null && !stop.asked() && failures < REWRITE_RETRIES) { Http.pause(REWRITE_PAUSE_MS * ++failures); now = stop.listed(ctx, playlistId) }
                if (now != null && e is ProviderException && e.code == ERROR_NOT_FOUND) {
                    if (chunk.size == 1) there++ else singly = there + chunk.size
                    continue
                }
                now?.let { writtenOf(ids, it) }?.let { there = it; held = now.size }
                if (there == ids.size) break
                if (now == null || stop.asked() || ++failures > REWRITE_RETRIES) cut(e.message, known = now != null)
                Http.pause(REWRITE_PAUSE_MS * failures)
            }
        }
    }

    /** The song ids the playlist lists now, null when it cannot be read. */
    private suspend fun listedIds(ctx: Env, playlistId: String): List<String>? =
        try { entries(ctx, playlistId).map { it.id } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    /**
     * A list [rewriteInParts] left short (the server gone half way, the app closed) gets the rest of its
     * songs before it is read or added to, so nothing is worked out from a part of it: while the rest
     * cannot go back, the read fails. Only a list still as the rewrite left it ([Rewrite.leftAt]), for
     * [FINISH_DAYS]: changed by someone in the meantime, it is theirs and stays as it is. The songs it
     * never got back are then kept apart ([neverWritten]): a sync must not take them for removed.
     */
    private suspend fun finishRewrite(ctx: Env, playlistId: String) {
        val pending = ctx.keyValues(REWRITES)
        val key = "$id|$playlistId"
        if (pending[key].isNullOrEmpty()) return
        rewriting(key).withLock {
            val saved = pending[key]?.takeIf { it.isNotEmpty() } ?: return
            val rewrite = Rewrite.read(saved)
            val now = entries(ctx, playlistId).map { it.id }
            val there = rewrite?.leftAt(now, System.currentTimeMillis())
            if (rewrite == null || there == null) {
                val missing = rewrite?.missingFrom(now).orEmpty()
                // Before the journal goes: closed in between, the next read does the same again.
                if (missing.isNotEmpty()) pending[key + MISSING] = (neverWritten(ctx, playlistId) + missing).joinToString("\n")
                ctx.log(id, "a playlist whose rewrite was cut lists ${now.size} songs now, not what was left there: kept as it is" +
                    if (missing.isEmpty()) "" else "; ${missing.size} songs never written back are not taken for removed")
            } else if (there < rewrite.ids.size) {
                ctx.log(id, "a playlist left at $there of ${rewrite.ids.size} songs: the rest put back")
                val stop = Stopping(currentCoroutineContext()[Job])
                withContext(NonCancellable) { appendRest(ctx, playlistId, rewrite.copy(held = now.size), there, stop) }
            }
            pending[key] = ""
        }
    }

    override fun neverWritten(ctx: Env, playlistId: String): Set<String> =
        ctx.keyValues(REWRITES)["$id|$playlistId$MISSING"].orEmpty().split('\n').filterTo(LinkedHashSet()) { it.isNotEmpty() }

    /** [ids] are on the playlist: from now on one that is missing was taken off. */
    private suspend fun wroteAgain(ctx: Env, playlistId: String, ids: List<String>) {
        if (neverWritten(ctx, playlistId).isEmpty()) return
        rewriting("$id|$playlistId").withLock {
            val missing = neverWritten(ctx, playlistId)
            val left = missing - ids.toSet()
            if (left.size < missing.size) ctx.keyValues(REWRITES)["$id|$playlistId$MISSING"] = left.joinToString("\n")
        }
    }

    /**
     * A list being written in parts, as [REWRITES] keeps it: when it began, the entries the playlist
     * [held] before the step on its way and the songs of that [step], and the whole list of [ids]. With
     * nothing held the step is the first, which replaces what was there: not known to have been made.
     */
    internal data class Rewrite(val since: Long, val held: Int, val step: Int, val ids: List<String>) {
        fun kept(): String = (listOf("$since $held $step") + ids).joinToString("\n")

        /** The place in [ids] to go on from when the playlist lists [now], null when that is not what the rewrite left. */
        fun leftAt(now: List<String>, at: Long): Int? {
            if (at - since !in 0..FINISH_DAYS * 24 * 3_600_000L) return null
            if (held == 0) return step.takeIf { now == ids.take(step) }
            return if (now.size == held || now.size == held + step) writtenOf(ids, now) else null
        }

        /**
         * The songs never written, of a list left short and then changed: [now] is what it lists. The step
         * on its way was made when half of its songs or more are there (some may be taken off since, or put
         * back by hand). The first one replaces the list: not made, the songs after it are there as before.
         */
        fun missingFrom(now: List<String>): Set<String> {
            val listed = now.toHashSet()
            fun mostly(songs: List<String>) = songs.isNotEmpty() && songs.count { it in listed } * 2 >= songs.size
            val written = when {
                held == 0 -> if (mostly(ids.drop(step))) return emptySet() else step
                mostly(ids.drop(held).take(step)) -> held + step
                else -> held
            }
            return ids.drop(written).toSet() - ids.take(written).toSet() - listed
        }

        companion object {
            fun read(saved: String): Rewrite? {
                val lines = saved.split('\n')
                val (since, held, step) = lines[0].split(' ').map { it.toLongOrNull() ?: return null }.takeIf { it.size == 3 } ?: return null
                return Rewrite(since, held.toInt(), step.toInt(), lines.drop(1))
            }
        }
    }

    /**
     * The Subsonic API has no move: the playlist is written back whole in the wanted order, as
     * [replaceTracks] writes it, copies included (#96).
     */
    override val canReorder: Boolean get() = true
    override val reorderWritesWhole: Boolean get() = true
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        replaceTracks(ctx, playlistId, ordered)
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        call(ctx, "deletePlaylist", listOf("id" to playlistId))
    }

    override val removesSingleEntry: Boolean get() = true
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (playlistId == MusicProvider.LIKED_ID) {
            tracks.chunked(50).forEach { chunk -> call(ctx, "unstar", chunk.map { "id" to it.id }) }
            return
        }
        if (playlistId == MusicProvider.ALBUMS_ID) {
            tracks.chunked(50).forEach { chunk -> call(ctx, "unstar", chunk.map { "albumId" to it.id }) }
            return
        }
        if (playlistId == MusicProvider.ARTISTS_ID) {
            tracks.chunked(50).forEach { chunk -> call(ctx, "unstar", chunk.map { "artistId" to it.id }) }
            return
        }
        // Rimozione per posizione, tutti in una chiamata: the playlist is read again first, and each song
        // is taken where it is now (EntryPositions), not where the run read it long ago.
        if (tracks.none { it.itemId != null }) return
        val indexes = EntryPositions.now(EntryPositions.ids(tracks(ctx, playlistId)), tracks)
        if (indexes.isEmpty()) return
        call(ctx, "updatePlaylist", listOf("playlistId" to playlistId) + indexes.map { "songIndexToRemove" to indexToRemove(it) })
    }

    /** How a position to remove is written: [removalIndex], for Ampache; Koel takes only the plain number. */
    protected open fun indexToRemove(index: Int): String = removalIndex(index.toString())

    /** A POST the server, or a proxy before it, does not take: nothing was read of it. */
    private class FormRefused(message: String) : Exception(message)

    /** A POST answered with a server error: written or not, only the playlist can say. */
    private class FormFailed(message: String) : Exception(message)

    companion object {
        const val SERVICE = "subsonic"
        /** An artist's songs one search asks for, and the albums opened on a server that searches titles only. */
        private const val ARTIST_SONGS = 500
        private const val ARTIST_ALBUMS = 30
        /** The songs one search by title alone asks for. */
        private const val TITLES = 20
        /** OpenSubsonic's extension of the servers that read a call's parameters from a form. */
        internal const val FORM_EXTENSION = "formPost"
        /** The answers of a server that read nothing of a form, or takes fewer songs at once. */
        private val FORM_UNREAD = setOf(0, 10, ERROR_WRONG_CREDENTIALS, 41, 42, ERROR_INVALID_KEY)
        /** The playlists being written in parts, by account and id: a [Rewrite], "" once it is all there. */
        internal const val REWRITES = "subsonic_rewrites"
        /** After a playlist's key in [REWRITES]: its [neverWritten] songs, a line each. */
        internal const val MISSING = "|missing"
        /** A failed step of a list written in parts is tried again this many times, a little later each time. */
        private const val REWRITE_RETRIES = 3
        private const val REWRITE_PAUSE_MS = 2_000L
        /** A list left short is finished for this long: a sync that runs once a week still finds it. */
        private const val FINISH_DAYS = 8
        /** One at a time per playlist: a read never takes a list being written for one left half way. */
        private val rewrites = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
        private fun rewriting(key: String): Mutex = rewrites.getOrPut(key) { Mutex() }

        /**
         * How far [ids], written in order, got when the playlist lists [now]: the place after the last
         * one there (songs the server hides are passed over), or null when [now] is no part of them.
         */
        internal fun writtenOf(ids: List<String>, now: List<String>): Int? {
            var i = 0
            for (n in now) {
                while (i < ids.size && ids[i] != n) i++
                if (i == ids.size) return null
                i++
            }
            return i
        }

        /** Calls that change something and must not go twice (star, unstar and setRating land the same way twice). */
        internal val WRITES = setOf("createPlaylist", "updatePlaylist", "deletePlaylist", "scrobble", "savePlayQueue", "createShare", "updateShare", "deleteShare")
        const val API_VERSION = "1.16.1"
        /** Where the server's kind is kept in the account's extras, as its answers give it ("navidrome"). */
        internal const val TYPE = "type"
        /** How the connection signs its calls: absent for the salted token, [AUTH_APIKEY] for a key. */
        internal const val AUTH = "auth"
        internal const val AUTH_APIKEY = "apikey"
        /** The password sent as such (hex), for a server that refuses tokens (Nextcloud Music). */
        internal const val AUTH_LEGACY = "legacy"

        /** The older sign-in's password parameter: "enc:" and the password's UTF-8 bytes in hex. */
        internal fun legacyPassword(password: String): String =
            "enc:" + password.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }

        /**
         * Whether the password may travel at all: over HTTPS, or to a server on this machine or the home
         * network (where a Nextcloud often runs on plain HTTP). Never over plain HTTP across the internet.
         */
        internal fun legacyAllowed(base: String): Boolean {
            val uri = runCatching { java.net.URI(base) }.getOrNull() ?: return false
            if (uri.scheme.equals("https", true)) return true
            val host = uri.host?.lowercase() ?: return false
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
            val ip = host.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 } ?: return false
            return ip[0] == 10 || ip[0] == 127 || (ip[0] == 192 && ip[1] == 168) || (ip[0] == 172 && ip[1] in 16..31) || (ip[0] == 100 && ip[1] in 64..127)
        }
        internal const val APIKEY_EXTENSION = "apiKeyAuthentication"
        /** OpenSubsonic's structured lyrics (getLyricsBySongId). */
        internal const val LYRICS_EXTENSION = "songLyrics"
        /** OpenSubsonic error 44: the API key is not valid. */
        private const val ERROR_INVALID_KEY = 44
        private const val ERROR_WRONG_CREDENTIALS = 40
        /** Subsonic error 70: the requested data was not found (a song id the server no longer has). */
        internal const val ERROR_NOT_FOUND = 70
        private const val ERROR_NOT_AUTHORIZED = 50
        /** The songs `createPlaylist` takes at once when a playlist is written anew; the rest are added after. */
        private const val REPLACE_FIRST = 100
        internal const val NAVIDROME = "navidrome"
        /** An ISRC is rarely more than a couple of recordings: that many searches by id, then the title. */
        private const val MBID_QUERIES = 2
        private const val LIBRARY_PAGE = 500
        /** The albums played most whose songs are read: each one is one call. As many as `getAlbumList2` lists at once. */
        internal const val TOP_ALBUMS = 500

        /**
         * Navidrome's web UI (react-admin, hash routing, served under /app) on its songs list filtered by
         * [query]: the "title" filter is the list's search box, a full-text search over title, artist and album.
         */
        internal fun navidromeSearchUrl(base: String, query: String): String =
            "$base/app/#/song?filter=" + Http.enc(JsonObject(mapOf("title" to JsonPrimitive(query))).toString())

        /**
         * Ampache drops every query parameter whose value is "0" (PHP truthiness), so the first entry
         * could not be removed there; "00" reads as 0 everywhere (Go, Java, Python, PHP).
         */
        internal fun removalIndex(index: String): String = if (index == "0") "00" else index

        /**
         * Error 40 from a server that says it is Ampache: Ampache checks the md5+salt token against the
         * user's separate "Subsonic password" (or API key), never the account password, so the account
         * password is refused even when it is right.
         */
        internal fun isAmpacheWrongPassword(r: JsonElement?): Boolean =
            r["error"]["code"].int == 40 && r["type"].str.equals("ampache", ignoreCase = true)

        /** The version to retry with when [r] is the "server must upgrade" refusal of a call made with [sent]. */
        internal fun olderVersion(r: JsonElement?, sent: String): String? =
            r["version"].str?.takeIf { r["error"]["code"].int == 30 && it.isNotBlank() && it != sent }
    }
}
