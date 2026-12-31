package com.xlollx.songport.providers

import com.xlollx.songport.platform.Env
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.CoverAuth
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.jsonObj
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MusicBrainz
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Jellyfin (https://api.jellyfin.org): server personale, nessuna registrazione, nessuna quota. */
open class JellyfinProvider(override val slot: String = "") : CredentialsProvider(), PlayCounts, SongMarks {
    override val serviceId = SERVICE
    override val displayName = "Jellyfin"
    override val routeNoteName: String? get() = "route_note_server"
    override val brandColor = 0xFF00A4DC
    override val noteName = "provider_note_jellyfin"
    // Out of beta (01/11/2026): used against real servers and accounts, and passing LiveServersIT.
    override val beta = false
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override val supportsAlbums = true
    override val supportsArtists = true
    override val matchesByMbid = true
    override val matchesByPath = true
    // A Jellyfin user may have no password (the server allows it, as its public demo does): may stay empty.
    override val loginForm = LoginForm(needsUrl = true, needsUser = true, needsSecret = true, hintName = "login_hint_jellyfin", secretOptional = true)

    // Behind an authenticating proxy (#135): any header but the ones its sign-in travels in.
    override val offersExtraHeaders: Boolean get() = true
    override val ownHeaders: Set<String> get() = setOf("Authorization", "X-Emby-Authorization", "X-Emby-Token", "X-MediaBrowser-Token")

    // Client stays "Songport" after the rename to Trackhop: an identifier, not a name the user reads.
    private fun authHeader(token: String?, device: String) =
        "MediaBrowser Client=\"Songport\", Device=\"Android\", DeviceId=\"$device\", Version=\"1.0\"" +
            (token?.let { ", Token=\"$it\"" } ?: "")

    /** The headers of every call: Jellyfin's "Authorization: MediaBrowser …" (Emby overrides it). */
    protected open fun headers(token: String?, device: String): Map<String, String> =
        mapOf("Authorization" to authHeader(token, device), "Accept" to "application/json")

    /**
     * The DeviceId every sign-in before 2.3 sent, the same on every phone and server: Jellyfin ends the
     * sessions of a user on the same DeviceId at each new sign-in, so a phone and a Docker signed in to
     * the same user threw each other out. Kept for those sign-ins (their token is filed under it) until
     * the next one, which gets its own ([newDeviceId]).
     */
    protected open val legacyDeviceId: String get() = "songport-android"

    /**
     * The DeviceId of a new sign-in: this installation's own id ([ConfigBackup.deviceId], random,
     * never copied by a backup), and the account slot, so two devices or two accounts never share one.
     */
    protected fun newDeviceId(ctx: Env): String =
        "songport-" + com.xlollx.songport.data.ConfigBackup.deviceId(ctx) + if (slot.isEmpty()) "" else "-$slot"

    /** The DeviceId [t] was signed in with: its own, or the old shared one for a sign-in made before 2.3. */
    protected fun deviceOf(t: Tokens): String = t.extra[DEVICE] ?: legacyDeviceId

    /** A signed-in call the server refused (401): the token is no longer valid there, a new sign-in is needed. */
    protected fun signInRefused(): ProviderException = sessionRefused(displayName)

    /** Its session renewed the way "Reconnect" and the keep-alive ask: one signed-in call, a 401 being a session gone. */
    override suspend fun keepAlive(ctx: Env): KeepAlive = KeepAlive.probe(ctx, this) { playlists(ctx) }

    /** Where the API lives under the server's address (Emby: under /emby). */
    protected open fun apiRoot(base: String): String = base

    override suspend fun login(ctx: Env, url: String, user: String, secret: String) {
        val base = normalizeUrl(url)
        val device = newDeviceId(ctx)
        val resp = Http.send(
            "POST", "${apiRoot(base)}/Users/AuthenticateByName",
            headers(null, device),
            Http.jsonBody(jsonObj("Username" to user.trim(), "Pw" to secret).toString()),
        )
        checkProxy(ctx, resp)
        if (!resp.ok) throw ProviderException("$displayName: login failed (HTTP ${resp.code})")
        val j = parseJson(resp.body)
        val token = j["AccessToken"].str ?: throw ProviderException("$displayName: no token")
        save(ctx, Tokens(accessToken = token, userId = j["User"]["Id"].str ?: "", userName = user.trim(), extra = mapOf("url" to base, DEVICE to device)))
    }

    /**
     * Quick Connect (#45): sign in with a short code approved from a device that is already signed in,
     * with no password. For servers behind single sign-on, where the password is not a Jellyfin one.
     * Emby has no Quick Connect.
     */
    open val supportsQuickConnect: Boolean get() = true

    /** [device]: the DeviceId the code was asked with, which its sign-in keeps (Jellyfin ties the two). */
    class QuickConnect(val base: String, val secret: String, val code: String, val device: String = "", val headers: String? = null)

    /**
     * Asks the server for a code to approve. Throws with a clear message when Quick Connect is off.
     * [extraHeaders]: those of the form (#135), sent from the first request and kept with the sign-in; null keeps the account's.
     */
    suspend fun quickConnectStart(ctx: Env, url: String, extraHeaders: String? = null): QuickConnect {
        val base = com.xlollx.songport.net.TypedAddress.resolve(url)
        return try { quickConnectAt(ctx, base, extraHeaders) } catch (e: java.io.IOException) { throw sayNoHttps(ctx, base, e) }
    }

    private suspend fun quickConnectAt(ctx: Env, base: String, extraHeaders: String?): QuickConnect {
        val root = apiRoot(base)
        val device = newDeviceId(ctx)
        useHeaders(ctx, base, null, extraHeaders)
        val enabled = Http.send("GET", "$root/QuickConnect/Enabled", headers(null, device))
        checkProxy(ctx, enabled)
        if (enabled.ok && enabled.body.trim().equals("false", ignoreCase = true)) throw ProviderException(ctx.text("jellyfin_qc_off"))
        // POST since Jellyfin 10.9; 10.8 answered GET.
        var resp = Http.send("POST", "$root/QuickConnect/Initiate", headers(null, device))
        if (resp.code == 404 || resp.code == 405) resp = Http.send("GET", "$root/QuickConnect/Initiate", headers(null, device))
        checkProxy(ctx, resp)
        if (resp.code == 401 || resp.code == 403 || resp.code == 404) throw ProviderException(ctx.text("jellyfin_qc_off"))
        if (!resp.ok) throw ProviderException("$displayName: Quick Connect failed (HTTP ${resp.code})")
        val j = parseJson(resp.body)
        val secret = j["Secret"].str ?: throw ProviderException("$displayName: Quick Connect failed (no secret)")
        val code = j["Code"].str ?: throw ProviderException("$displayName: Quick Connect failed (no code)")
        return QuickConnect(base, secret, code, device, extraHeaders)
    }

    /** True once the code is approved and the sign-in saved; false while the server still waits. */
    suspend fun quickConnectPoll(ctx: Env, qc: QuickConnect): Boolean {
        val root = apiRoot(qc.base)
        val device = qc.device.ifEmpty { newDeviceId(ctx) }
        useHeaders(ctx, qc.base, null, qc.headers)
        val r = Http.send("GET", "$root/QuickConnect/Connect?Secret=${Http.enc(qc.secret)}", headers(null, device))
        checkProxy(ctx, r)
        if (r.code == 404) throw ProviderException(ctx.text("jellyfin_qc_expired"))
        if (!r.ok) throw ProviderException("$displayName: Quick Connect failed (HTTP ${r.code})")
        if (parseJson(r.body)["Authenticated"].bool != true) return false
        val a = Http.send(
            "POST", "$root/Users/AuthenticateWithQuickConnect", headers(null, device),
            Http.jsonBody(jsonObj("Secret" to qc.secret).toString()),
        )
        if (!a.ok) throw ProviderException("$displayName: login failed (HTTP ${a.code})")
        val j = parseJson(a.body)
        val token = j["AccessToken"].str ?: throw ProviderException("$displayName: no token")
        save(ctx, Tokens(accessToken = token, userId = j["User"]["Id"].str ?: "", userName = j["User"]["Name"].str ?: "", extra = mapOf("url" to qc.base, DEVICE to device)))
        if (qc.headers != null) setExtraHeaders(ctx, qc.headers)
        return true
    }

    protected suspend fun api(ctx: Env, method: String, path: String, body: JsonElement? = null): JsonElement {
        val t = creds(ctx)
        val resp = Http.send(
            method, "${apiRoot(t.extra["url"] ?: "")}$path",
            headers(t.accessToken, deviceOf(t)),
            body?.let { Http.jsonBody(it.toString()) },
        )
        checkProxy(ctx, resp)
        if (resp.code == 401) throw signInRefused()
        if (!resp.ok) throw ProviderException("$displayName API ${resp.code}: ${resp.body.take(200)}", code = resp.code)
        return parseJson(resp.body)
    }

    protected fun uid(ctx: Env) = creds(ctx).userId

    // ---- routes: Jellyfin's documented ones, the per-user ones as the fallback

    /**
     * Jellyfin's OpenAPI spec dropped the per-user routes in 10.9 (`/Users/{userId}/Items`,
     * `/Users/{userId}/Items/{itemId}`, `/Users/{userId}/FavoriteItems/{itemId}`) for `/Items?userId=`,
     * `/Items/{itemId}?userId=` and `/UserFavoriteItems/{itemId}?userId=`, and says a route not in the
     * spec should not be used. Those come first; the older ones stay as the fallback for a server
     * that refuses them (Jellyfin 10.8 has no `/UserFavoriteItems`). Emby documents only the per-user
     * routes (dev.emby.media), so it asks them first, and the Jellyfin ones second.
     */
    protected open val userRoutesFirst: Boolean get() = false

    /** Route kinds a server refused in Jellyfin's documented form, by server: the older one is asked straight away. */
    private val olderRoutesOnly: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * [documented] or [older] (paths under the API root) in the order this server takes them. A
     * refusal of the route itself (400, 404, 405) tries the other; when that fails too, the first
     * error is the one reported. With [emptyTriesOther], an empty `Items` list asks the other route
     * as well, and its answer is kept when it lists something.
     */
    private suspend fun routed(ctx: Env, kind: String, method: String, documented: String, older: String, emptyTriesOther: Boolean = false): JsonElement {
        val key = "$kind@" + (creds(ctx).extra["url"] ?: "")
        if (!userRoutesFirst && key in olderRoutesOnly) return api(ctx, method, older)
        val (first, second) = if (userRoutesFirst) older to documented else documented to older
        val answer = try {
            api(ctx, method, first)
        } catch (e: ProviderException) {
            if (e.code !in ROUTE_REFUSED) throw e
            val other = try { api(ctx, method, second) } catch (e2: ProviderException) { throw e }
            if (!userRoutesFirst) {
                olderRoutesOnly += key
                ctx.log(serviceId, "$method ${first.substringBefore('?')} refused (${e.code}): the older route from now on")
            }
            return other
        }
        if (emptyTriesOther && answer["Items"].arr.isEmpty()) {
            runCatching { api(ctx, method, second) }.getOrNull()?.takeIf { it["Items"].arr.isNotEmpty() }?.let { return it }
        }
        return answer
    }

    /** The user's items matching [query] (no leading '&'): `GET /Items?userId=`, or `/Users/{userId}/Items`. */
    private suspend fun userItems(ctx: Env, query: String): JsonElement {
        val u = uid(ctx)
        return routed(ctx, "items", "GET", "/Items?userId=$u&$query", "/Users/$u/Items?$query", emptyTriesOther = true)
    }

    /** One item as the user sees it: `GET /Items/{itemId}?userId=`, or `/Users/{userId}/Items/{itemId}`. */
    private suspend fun userItem(ctx: Env, itemId: String): JsonElement {
        val u = uid(ctx)
        return routed(ctx, "item", "GET", "/Items/$itemId?userId=$u", "/Users/$u/Items/$itemId")
    }

    /** Marks or unmarks a favourite: `/UserFavoriteItems/{itemId}?userId=`, or `/Users/{userId}/FavoriteItems/{itemId}`. */
    private suspend fun favourite(ctx: Env, method: String, itemId: String) {
        val u = uid(ctx)
        routed(ctx, "favourite", method, "/UserFavoriteItems/$itemId?userId=$u", "/Users/$u/FavoriteItems/$itemId")
    }

    /** The search page of the server's own web client, where the user finds the track and copies its link. */
    override fun webSearchUrl(ctx: Env, query: String): String? =
        ctx.tokens.get(id)?.extra?.get("url")?.let { searchUrl(it, query) }

    private fun toTrack(i: JsonElement?): Track? {
        val id = i["Id"].str ?: return null
        return Track(
            id = id,
            title = i["Name"].str ?: "",
            artists = i["Artists"].arr.mapNotNull { it.str }.ifEmpty { listOfNotNull(i["AlbumArtist"].str) },
            album = i["Album"].str ?: "",
            durationMs = (i["RunTimeTicks"].long ?: 0) / 10_000,
            itemId = i["PlaylistItemId"].str,
            year = i["ProductionYear"].int ?: 0,
            genre = i["Genres"].arr.mapNotNull { it.str?.trim()?.ifEmpty { null } }.joinToString("; "),
            addedAt = com.xlollx.songport.sync.Durations.parseInstant(i["DateCreated"].str),
            // Jellyfin 10.9+ keeps the file's recording id in MusicBrainzRecording; MusicBrainzTrack is
            // the track of one release there, and the recording on Emby and older servers. Either one
            // says the file is tagged; only a recording id can equal the one a search asks for.
            mbids = listOfNotNull(MusicBrainz.mbid(i["ProviderIds"]["MusicBrainzRecording"].str), MusicBrainz.mbid(i["ProviderIds"]["MusicBrainzTrack"].str)).distinct(),
            // The file, where asked for ([SONG_FIELDS]): the same file as a library's song is that song (#103).
            path = i["Path"].str?.takeIf { it.isNotBlank() },
            // In every song's answer, asked for or not (Jellyfin 12.4, Emby 4.10); the disc only for a file that has that tag.
            trackNo = i["IndexNumber"].int ?: 0,
            discNo = i["ParentIndexNumber"].int ?: 0,
            albumArtist = i["AlbumArtist"].str.orEmpty(),
        )
    }

    /** The query filter that asks the server for the items tagged with one of [mbids], where it has one (Emby). */
    protected open fun mbidFilter(mbids: List<String>): String? = null

    override suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit): List<Track> {
        val out = ArrayList<Track>()
        var offset = 0
        while (true) {
            val page = userItems(ctx, "IncludeItemTypes=Audio&Recursive=true&Fields=ProviderIds&StartIndex=$offset&Limit=$LIBRARY_PAGE")["Items"].arr
            out += page.mapNotNull { toTrack(it) }
            offset += page.size
            onProgress(out.size)
            if (page.size < LIBRARY_PAGE) return out
        }
    }

    /**
     * Jellyfin 10.9 and newer keep lyrics as the song's own (`HasLyrics` on every song) and take new
     * ones through the API: `POST /Audio/{itemId}/Lyrics?fileName=` with the text as text/plain, for an
     * account with the lyrics-management permission (administrators have it).
     */
    override val lyricsSupport: LyricsSupport get() = LyricsSupport.SERVER_API

    /** The fields asked for each song of the lyrics report (the path; Emby also its streams). */
    protected open val lyricsFields: String get() = "Path"

    /** Whether the server has lyrics for song [i]; null where it does not say (Jellyfin before 10.9). */
    protected open fun itemHasLyrics(i: JsonElement?): Boolean? = i["HasLyrics"].bool

    override suspend fun lyricsSongs(ctx: Env, onProgress: (Int) -> Unit): List<LyricsSong> {
        val out = ArrayList<LyricsSong>()
        var told = false
        var offset = 0
        while (true) {
            val page = userItems(ctx, "IncludeItemTypes=Audio&Recursive=true&Fields=$lyricsFields&StartIndex=$offset&Limit=$LIBRARY_PAGE")["Items"].arr
            for (i in page) {
                val t = toTrack(i) ?: continue
                val has = itemHasLyrics(i)
                if (has != null) told = true
                out += LyricsSong(t, has == true, i["Path"].str)
            }
            offset += page.size
            onProgress(out.size)
            if (page.size < LIBRARY_PAGE) break
        }
        // A server that never says (older than 10.9) has no lyrics in its API: not a library without lyrics.
        if (out.isNotEmpty() && !told) throw ProviderException(ctx.text("lyrics_error_old_jellyfin"))
        return out
    }

    /**
     * `GET /Audio/{itemId}/Lyrics` first: lyrics there (200) are kept and nothing is sent. Else the text
     * goes to `POST /Audio/{itemId}/Lyrics`, named .lrc (synced) or .txt (plain): Jellyfin reads the
     * format from the name's extension and saves the file as the library's settings say.
     */
    override suspend fun saveLyrics(ctx: Env, track: Track, text: String, synced: Boolean): Boolean {
        val t = creds(ctx)
        val root = apiRoot(t.extra["url"] ?: "")
        val now = Http.send("GET", "$root/Audio/${Http.enc(track.id)}/Lyrics", headers(t.accessToken, deviceOf(t)))
        if (now.ok) return false
        if (now.code != 404) throw ProviderException("$displayName: lyrics not checked (HTTP ${now.code})", code = now.code)
        val name = "${track.id}." + if (synced) "lrc" else "txt"
        val resp = Http.send(
            "POST", "$root/Audio/${Http.enc(track.id)}/Lyrics?fileName=${Http.enc(name)}",
            headers(t.accessToken, deviceOf(t)), Http.jsonBody(text, "text/plain; charset=utf-8"),
        )
        if (!resp.ok) throw ProviderException("$displayName: lyrics not saved (HTTP ${resp.code}${if (resp.code == 401 || resp.code == 403) ", an account allowed to manage lyrics is needed" else ""})", code = resp.code)
        return true
    }

    override suspend fun playlists(ctx: Env): List<Playlist> {
        val items = userItems(ctx, "IncludeItemTypes=Playlist&Recursive=true&Fields=ChildCount")["Items"].arr
        val root = coverRoot(ctx)
        return items.mapNotNull { p -> Playlist(p["Id"].str ?: return@mapNotNull null, p["Name"].str ?: "", p["ChildCount"].int ?: -1, imageUrl = coverUrl(root, p)) }
    }

    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist {
        val p = userItem(ctx, playlistId)
        return Playlist(playlistId, p["Name"].str ?: playlistId, p["ChildCount"].int ?: -1, imageUrl = coverUrl(coverRoot(ctx), p))
    }

    /**
     * Where this server's pictures are read, with the sign-in registered for them ([CoverAuth]): the
     * same headers as every call, so a server that asks for a sign-in on images too gets one, and
     * the token never goes in the picture's address.
     */
    private fun coverRoot(ctx: Env): String {
        val t = creds(ctx)
        val root = apiRoot(t.extra["url"] ?: "")
        CoverAuth.register(root, CoverAuth.headers(headers(t.accessToken, deviceOf(t)) - "Accept"))
        return root
    }

    /**
     * [item]'s Primary picture, where the server lists one among its `ImageTags` (a playlist's own,
     * or the collage Jellyfin makes of its albums); its tag in the address, so a new picture is a new
     * address. `maxWidth`/`maxHeight`: both servers take them, and send a picture no larger.
     */
    internal fun coverUrl(root: String, item: JsonElement?): String? {
        val id = item["Id"].str ?: return null
        val tag = item["ImageTags"]["Primary"].str ?: return null
        return "$root/Items/${Http.enc(id)}/Images/Primary?tag=${Http.enc(tag)}&maxWidth=600&maxHeight=600&quality=90"
    }

    /**
     * The favourites of [query], page after page as [librarySongs] reads the library: a single page of
     * [favouritesPage] left the rest out, and a sync with removals took them for removed. Where the
     * server says how many there are (`TotalRecordCount`), a page shorter than asked is not the last
     * while it counts more (a server or a proxy that gives fewer a page than asked), and a listing
     * that ends before them is an error, not a list with the rest removed; one a couple of entries
     * under the count goes through ([listingCut]): a count that is off, not a page lost.
     */
    private suspend fun favourites(ctx: Env, query: String): List<JsonElement> {
        val out = ArrayList<JsonElement>()
        val seen = HashSet<String>()
        var offset = 0
        while (true) {
            val j = userItems(ctx, "$query&StartIndex=$offset&Limit=$favouritesPage")
            val page = j["Items"].arr
            val total = j["TotalRecordCount"].int
            // A server that ignored StartIndex sends the first page again: stop there.
            val again = page.isNotEmpty() && !seen.add(page.first()["Id"].str ?: "")
            if (!again) {
                out += page
                offset += page.size
                if (page.isNotEmpty() && (page.size >= favouritesPage || (total != null && offset < total))) continue
            }
            // Ended on an empty page (or the first one again) before the server's count.
            if (total != null && offset < total && listingCut(total, offset, emptyAt = offset)) throw ProviderException("$displayName listed $offset of the $total favourites it counts: try again in a while")
            return out
        }
    }

    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
        val items = when (playlistId) {
            MusicProvider.LIKED_ID -> favourites(ctx, "Filters=IsFavorite&IncludeItemTypes=Audio&Recursive=true&Fields=$SONG_FIELDS")
            MusicProvider.ALBUMS_ID -> favourites(ctx, "Filters=IsFavorite&IncludeItemTypes=MusicAlbum&Recursive=true")
            MusicProvider.ARTISTS_ID -> favourites(ctx, "Filters=IsFavorite&IncludeItemTypes=MusicArtist&Recursive=true")
            else -> api(ctx, "GET", "/Playlists/$playlistId/Items?UserId=${uid(ctx)}&Fields=$SONG_FIELDS")["Items"].arr
        }
        return when (playlistId) {
            MusicProvider.ALBUMS_ID -> items.mapNotNull { toAlbum(it) }
            MusicProvider.ARTISTS_ID -> items.mapNotNull { toArtist(it) }
            else -> items.mapNotNull { toTrack(it) }
        }
    }

    /** Each song of the playlist (or of the favourites) with its `UserData.PlayCount` for the signed-in user. */
    override suspend fun playlistPlays(ctx: Env, playlistId: String): List<Listening.Play> {
        val answer = when {
            playlistId == MusicProvider.LIKED_ID -> favourites(ctx, "Filters=IsFavorite&IncludeItemTypes=Audio&Recursive=true&EnableUserData=true")
            MusicProvider.isLibrary(playlistId) -> return emptyList()
            else -> api(ctx, "GET", "/Playlists/$playlistId/Items?UserId=${uid(ctx)}&EnableUserData=true")["Items"].arr
        }
        return answer.mapNotNull { i -> toTrack(i)?.let { Listening.jellyfinPlay(i, it) } }
    }

    /** The songs played, sorted by the server itself (SortBy=PlayCount; the name keeps songs with as many plays in one order), a page at a time. */
    override suspend fun topPlays(ctx: Env, n: Int, onProgress: (Int) -> Unit): Listening.Counted = playedPages(n, LIBRARY_PAGE, onProgress) { start, size ->
        userItems(ctx, "IncludeItemTypes=Audio&Recursive=true&Filters=IsPlayed&SortBy=PlayCount,SortName&SortOrder=Descending&EnableUserData=true&StartIndex=$start&Limit=$size")["Items"].arr
            .map { i -> toTrack(i)?.let { Listening.jellyfinPlay(i, it) } }
    }

    // ---- stars and plays carried from or to another server (SongMarks): `UserData`, whose Rating goes from 0 to 10

    override val setsStars: Boolean get() = true
    override val starsUnseen: Boolean get() = true
    override val setsPlays: Boolean get() = true

    private fun marked(i: JsonElement?, album: Boolean): SongMarks.Marked? = (if (album) toAlbum(i) else toTrack(i))?.let {
        val rating = i["UserData"]["Rating"].str?.toDoubleOrNull() ?: 0.0
        SongMarks.Marked(it, if (rating <= 0) 0 else Math.round(rating / 2).toInt().coerceIn(1, 5), i["UserData"]["PlayCount"].int ?: 0)
    }

    override suspend fun markedSongs(ctx: Env, onProgress: (Int) -> Unit): List<SongMarks.Marked> = SongMarks.paged(LIBRARY_PAGE, onProgress) { start ->
        userItems(ctx, "IncludeItemTypes=Audio&Recursive=true&SortBy=SortName&EnableUserData=true&Fields=$SONG_FIELDS&StartIndex=$start&Limit=$LIBRARY_PAGE")["Items"].arr.map { marked(it, false) }
    }

    override suspend fun markedAlbums(ctx: Env): List<SongMarks.Marked> = SongMarks.paged(LIBRARY_PAGE, {}) { start ->
        userItems(ctx, "IncludeItemTypes=MusicAlbum&Recursive=true&SortBy=SortName&EnableUserData=true&StartIndex=$start&Limit=$LIBRARY_PAGE")["Items"].arr.map { marked(it, true) }
    }

    override suspend fun marked(ctx: Env, id: String, album: Boolean): SongMarks.Marked =
        marked(userItem(ctx, id), album) ?: throw ProviderException("$displayName: $id is not in the library")

    override suspend fun markStars(ctx: Env, id: String, stars: Int) { userData(ctx, id, "Rating" to stars.coerceIn(1, 5) * 2) }

    /** With `Played`, without which Jellyfin leaves a song out of the ones most played. */
    override suspend fun markPlays(ctx: Env, id: String, plays: Int) { userData(ctx, id, "PlayCount" to plays, "Played" to true) }

    /** `POST /UserItems/{itemId}/UserData?userId=` (Jellyfin 10.9 and newer): only the fields sent change. The answer is what the server now has. */
    private suspend fun userData(ctx: Env, itemId: String, vararg fields: Pair<String, Any>) {
        val now = api(ctx, "POST", "/UserItems/$itemId/UserData?userId=${uid(ctx)}", jsonObj(*fields))
        for ((k, v) in fields) if (v is Int && now[k].str?.toDoubleOrNull() != v.toDouble()) throw ProviderException("$displayName: $k was not kept")
    }

    override val searchesTitleOnly: Boolean get() = true

    override val scoresAllOfArtist: Boolean get() = true

    /** For a sync, which adds the artist's songs itself, read once in a run ([artistSongs]). */
    override suspend fun searchFor(ctx: Env, track: Track, playlistId: String?): List<Track> = search(ctx, track, withArtist = false)
    override suspend fun search(ctx: Env, track: Track): List<Track> = search(ctx, track, withArtist = true)

    private suspend fun search(ctx: Env, track: Track, withArtist: Boolean): List<Track> {
        when (track.kind) {
            // Jellyfin's search term matches names: the album title alone finds the album, the artist filters after.
            Track.KIND_ALBUM -> return api(ctx, "GET", "/Items?UserId=${uid(ctx)}&searchTerm=${Http.enc(Matcher.searchTitle(track.title))}&IncludeItemTypes=MusicAlbum&Recursive=true&Limit=8")["Items"].arr
                .mapNotNull { toAlbum(it) }
            Track.KIND_ARTIST -> return api(ctx, "GET", "/Items?UserId=${uid(ctx)}&searchTerm=${Http.enc(track.title)}&IncludeItemTypes=MusicArtist&Recursive=true&Limit=5")["Items"].arr
                .mapNotNull { toArtist(it) }
        }
        // The search term matches names only ("Metallica Battery" finds nothing): the title, then the artist's songs first.
        suspend fun find(term: String) = api(ctx, "GET", "/Items?UserId=${uid(ctx)}&searchTerm=${Http.enc(term)}&IncludeItemTypes=Audio&Recursive=true&Limit=25&Fields=$SONG_FIELDS")["Items"].arr
            .mapNotNull { toTrack(it) }
        // Emby finds an item by the id it is tagged with: the exact recording, whatever its title. The
        // answer is checked (a server that ignores the filter lists anything), and a refusal is no error.
        if (track.mbids.isNotEmpty()) mbidFilter(track.mbids)?.let { filter ->
            val tagged = try {
                api(ctx, "GET", "/Items?UserId=${uid(ctx)}&$filter&IncludeItemTypes=Audio&Recursive=true&Limit=25&Fields=$SONG_FIELDS")["Items"].arr.mapNotNull { toTrack(it) }
            } catch (e: ProviderException) { emptyList() }
            tagged.filter { c -> c.mbids.any { it in track.mbids } }.takeIf { it.isNotEmpty() }?.let { return it }
        }
        // Jellyfin 10.8 does not fold accents: "energie" misses "Énergie". The title as written, then.
        // "Oxygene, Pt. 4" against "Oxygène (Part IV)" (#57): the bare title, the scoring picks the part.
        var found = Matcher.searchByTitles(track) { find(it) }
        // Nothing close by name: the library may name the piece another way than the source does (a
        // title in another language, other punctuation), so the artist's own songs are scored too (#57).
        if (withArtist && track.artists.isNotEmpty() && found.none { Matcher.score(track, it, Matcher.SERVER_POLICY) >= Matcher.DEFAULT_THRESHOLD }) {
            val ids = found.mapTo(HashSet()) { it.id }
            found = found + artistSongs(ctx, Matcher.artistNames(track.artists.first())).filter { ids.add(it.id) }
        }
        // The closest first: a search by the bare title brings every part of the piece, the right one may be the sixth.
        return Matcher.byArtist(track, found).sortedByDescending { Matcher.score(track, it, Matcher.SERVER_POLICY) }.take(5)
    }

    /** The songs of the library's artist named like one of [names]; none when there is no such artist or the server refuses. */
    override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> = try {
        var ids = emptyList<String>()
        for (name in names.flatMap { listOf(it) + Matcher.otherApostrophes(it) }) if (ids.isEmpty()) ids = artistIds(ctx, name, Matcher.normalizeArtist(name))
        if (ids.isEmpty()) emptyList()
        else api(ctx, "GET", "/Items?UserId=${uid(ctx)}&ArtistIds=${ids.joinToString(",")}&IncludeItemTypes=Audio&Recursive=true&Limit=$ARTIST_SONGS&Fields=$SONG_FIELDS")["Items"].arr
            .mapNotNull { toTrack(it) }
    } catch (e: ProviderException) { emptyList() }

    /**
     * The library's artists named [name]. `GET /Artists` is deprecated in Jellyfin 12.0: the artists
     * are asked as items of type MusicArtist first, and `/Artists` stays the fallback when that
     * finds none or is refused (an older server, Emby).
     */
    private suspend fun artistIds(ctx: Env, name: String, want: String): List<String> {
        if (want.isEmpty()) return emptyList()
        fun named(j: JsonElement?) = j["Items"].arr.filter { Matcher.normalizeArtist(it["Name"].str ?: "") == want }.mapNotNull { it["Id"].str }
        val byItems = try {
            named(api(ctx, "GET", "/Items?userId=${uid(ctx)}&searchTerm=${Http.enc(name)}&IncludeItemTypes=MusicArtist&Recursive=true&Limit=10"))
        } catch (e: ProviderException) { emptyList() }
        if (byItems.isNotEmpty()) return byItems
        return named(api(ctx, "GET", "/Artists?UserId=${uid(ctx)}&searchTerm=${Http.enc(name)}&Limit=10"))
    }

    private fun toAlbum(i: JsonElement?): Track? {
        val id = i["Id"].str ?: return null
        val artists = i["AlbumArtists"].arr.mapNotNull { it["Name"].str }.ifEmpty { listOfNotNull(i["AlbumArtist"].str) }
        return Track(id = id, title = i["Name"].str ?: "", artists = artists, kind = Track.KIND_ALBUM)
    }

    private fun toArtist(i: JsonElement?): Track? {
        val id = i["Id"].str ?: return null
        val name = i["Name"].str ?: return null
        return Track(id = id, title = name, artists = listOf(name), kind = Track.KIND_ARTIST)
    }

    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
        val j = api(ctx, "POST", "/Playlists", jsonObj("Name" to name, "Ids" to emptyList<String>(), "UserId" to uid(ctx), "MediaType" to "Audio"))
        return Playlist(j["Id"].str ?: throw ProviderException("$displayName: playlist not created"), name, 0)
    }

    override suspend fun renamePlaylist(ctx: Env, playlistId: String, name: String) {
        try {
            api(ctx, "POST", "/Playlists/$playlistId", jsonObj("Name" to name))
        } catch (e: ProviderException) {
            // Before 10.9 there is no playlist update: the item itself is written back, renamed, whole.
            if (e.message?.contains(" 404") != true && e.message?.contains(" 405") != true) throw e
            val item = userItem(ctx, playlistId).jsonObject
            api(ctx, "POST", "/Items/$playlistId", JsonObject(item + ("Name" to JsonPrimitive(name))))
        }
    }

    override suspend fun deletePlaylist(ctx: Env, playlistId: String) {
        api(ctx, "DELETE", "/Items/$playlistId")
    }

    override val losesIds: Boolean get() = true

    /**
     * The later of the end of the last "Scan media library" task (`GET /ScheduledTasks`, key
     * RefreshLibrary: administrators only) and the newest song's DateCreated (what a real-time watch
     * adds without that task). Null when the server tells neither.
     */
    override suspend fun lastScan(ctx: Env): Long? {
        val task = runCatching {
            api(ctx, "GET", "/ScheduledTasks?isHidden=false").arr.filter { it["Key"].str == "RefreshLibrary" }
                .maxOfOrNull { com.xlollx.songport.sync.Durations.parseInstant(it["LastExecutionResult"]["EndTimeUtc"].str) } ?: 0L
        }.getOrDefault(0L)
        val newest = runCatching {
            com.xlollx.songport.sync.Durations.parseInstant(
                userItems(ctx, "IncludeItemTypes=Audio&Recursive=true&SortBy=DateCreated&SortOrder=Descending&Limit=1&Fields=DateCreated")["Items"].arr.firstOrNull()["DateCreated"].str,
            )
        }.getOrDefault(0L)
        return maxOf(task, newest).takeIf { it > 0 }
    }

    override val canStartScan: Boolean get() = true

    /** `POST /Library/Refresh`, the "Scan all libraries" of its dashboard: administrators only (403). The same on Emby. */
    override suspend fun startScan(ctx: Env): Boolean = try {
        api(ctx, "POST", "/Library/Refresh")
        true
    } catch (e: ProviderException) {
        if (e.code == 403) false else throw e
    }

    /** The state of the "Scan media library" task (Idle, Running, Cancelling). */
    override suspend fun scanRunning(ctx: Env): Boolean? =
        api(ctx, "GET", "/ScheduledTasks?isHidden=false").arr.firstOrNull { it["Key"].str == "RefreshLibrary" }["State"].str?.let { it != "Idle" }

    /** The items the server still lists among [ids], asked in one call: the others are gone. An answer without its list, or with a part of it, says nothing. */
    override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        val answer = userItems(ctx, "Ids=${ids.joinToString(",") { Http.enc(it) }}")
        val items = answer["Items"] as? kotlinx.serialization.json.JsonArray
        if (items == null || items.size < (answer["TotalRecordCount"].long ?: 0)) throw ProviderException("$displayName: unexpected answer (${items?.size ?: "no"} items of ${answer["TotalRecordCount"].long ?: "?"})")
        val known = items.mapNotNullTo(HashSet()) { it["Id"].str?.replace("-", "")?.lowercase() }
        return ids.filterTo(LinkedHashSet()) { it.replace("-", "").lowercase() !in known }
    }

    override val canSetCover: Boolean get() = true
    override val coverIsV2: Boolean get() = true

    /**
     * The playlist's Primary image: the JPEG base64-encoded as the body, as Jellyfin's and Emby's
     * image upload take it (`POST /Items/{id}/Images/Primary`). Both servers keep it to
     * administrators: another account is refused, and the sync goes on without the cover.
     */
    override suspend fun setPlaylistCover(ctx: Env, playlistId: String, jpeg: ByteArray) {
        val t = creds(ctx)
        val resp = Http.send(
            "POST", "${apiRoot(t.extra["url"] ?: "")}/Items/$playlistId/Images/Primary",
            headers(t.accessToken, deviceOf(t)),
            Http.jsonBody(java.util.Base64.getEncoder().encodeToString(jpeg), "image/jpeg"),
        )
        if (!resp.ok) throw ProviderException("$displayName: cover not set (HTTP ${resp.code}${if (resp.code == 403) ", an administrator account is needed" else ""})")
    }

    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (MusicProvider.isLibrary(playlistId)) {
            // Favourites work the same for songs, albums and artists.
            tracks.forEach { favourite(ctx, "POST", it.id) }
            return
        }
        tracks.chunked(50).forEach { chunk ->
            api(ctx, "POST", "/Playlists/$playlistId/Items?Ids=${chunk.joinToString(",") { it.id }}&UserId=${uid(ctx)}")
        }
    }

    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
        if (MusicProvider.isLibrary(playlistId)) {
            tracks.forEach { favourite(ctx, "DELETE", it.id) }
            return
        }
        val gone = tracks.mapNotNull { it.itemId }
        // Jellyfin 10.9+ gives every copy of a song the same entry id, and deleting it drops them all:
        // when a copy has to stay, the list is written back whole.
        if (keptAfterRemoving(tracks(ctx, playlistId), gone) != null) {
            val whole = com.xlollx.songport.sync.WholeList.twice(ctx, this) { tracks(ctx, playlistId) }
            keptAfterRemoving(whole, gone)?.let { kept ->
                api(ctx, "POST", "/Playlists/$playlistId", jsonObj("Ids" to kept.map { it.id }))
                return
            }
        }
        gone.chunked(50).forEach { chunk ->
            api(ctx, "DELETE", "/Playlists/$playlistId/Items?EntryIds=${chunk.joinToString(",")}")
        }
    }

    /**
     * `POST /Playlists/{playlistId}/Items/{itemId}/Move/{newIndex}` (Jellyfin and Emby): one entry,
     * named by the entry id the playlist lists it with, taken out and put back at the new index. The
     * moves are worked out on those entry ids. Jellyfin 10.9+ gives every copy of a song the same entry
     * id, and the server moves the first copy: with copies in the playlist, the order is written back
     * whole instead (`POST /Playlists/{id}` with the ordered ids, as [removeTracks] does).
     */
    override val canReorder: Boolean get() = true
    override val reorderWritesWhole: Boolean get() = true
    override fun orderDropsUnlisted(current: List<Track>): Boolean = current.mapTo(HashSet()) { it.itemId ?: it.id }.size != current.size
    override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) {
        val keys = current.map { it.itemId ?: it.id }
        if (orderDropsUnlisted(current)) {
            api(ctx, "POST", "/Playlists/$playlistId", jsonObj("Ids" to ordered.map { it.id }))
            return
        }
        // Each move as the server makes it: out at [from], then in at [to] of the shorter list.
        val list = keys.toMutableList()
        for ((from, to) in com.xlollx.songport.sync.Reorder.moves(keys, ordered.map { it.itemId ?: it.id })) {
            val entry = list.removeAt(from)
            list.add(to, entry)
            api(ctx, "POST", "/Playlists/$playlistId/Items/${Http.enc(entry)}/Move/$to")
        }
    }

    companion object {
        /** How a server says it has no such route: the other form is tried then. */
        private val ROUTE_REFUSED = setOf(400, 404, 405)
        const val SERVICE = "jellyfin"
        /** Where a sign-in keeps the DeviceId it was made with. */
        const val DEVICE = "device"
        /** The most songs of one artist read when a title search found nothing close. */
        private const val ARTIST_SONGS = 2000
        /** What a song is read with: its MusicBrainz ids and its file's path (#103). */
        private const val SONG_FIELDS = "ProviderIds,Path,Genres"
        private const val LIBRARY_PAGE = 500
        /** The favourites read per page (what a single read took before). */
        internal var favouritesPage = 5000

        /**
         * jellyfin-web's search page with [query] filled in. The web client lives under /web with hash
         * routing; since 10.9 its routes drop ".html" (#/search; "search.html" only redirects, deprecated),
         * and 10.8 is past its end of life.
         */
        internal fun searchUrl(base: String, query: String): String = "$base/web/#/search?query=" + Http.enc(query)

        /**
         * The entries left once [gone] (entry ids, one per copy to remove) are removed, or null when
         * deleting those entry ids removes exactly them. With shared ids the first copies stay.
         */
        internal fun keptAfterRemoving(entries: List<Track>, gone: List<String>): List<Track>? {
            val toDrop = gone.groupingBy { it }.eachCount().toMutableMap()
            if (toDrop.all { (id, n) -> entries.count { it.itemId == id } <= n }) return null
            return entries.asReversed().filter { e ->
                val left = e.itemId?.let { toDrop[it] } ?: 0
                if (left > 0) toDrop[e.itemId!!] = left - 1
                left == 0
            }.asReversed()
        }
    }
}
