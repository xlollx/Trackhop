package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Qobuz through play.qobuz.com's own web player: Qobuz gives API access to partners only, so the
 * quick way is the player's.
 *
 * The session is the player's user token (`X-User-Auth-Token`, 86 characters), which every call to
 * `www.qobuz.com/api.json/0.2/` carries as a header next to the player's app id (`X-App-Id`). Trackhop
 * never signs in itself: the user does, on Qobuz's page (the app reads both headers from the
 * player's requests) or pastes them (Desktop and Docker).
 *
 * What the player does, seen in a signed-in session of 04/11/2026, none of it documented:
 * - GET playlist/getUserPlaylists: the account's playlists (its own and those it follows), with `user`;
 * - GET playlist/get (extra=tracks): a playlist's tracks, each with its `playlist_track_id`;
 * - GET favorite/getUserFavorites (type=tracks): the favourite tracks, Trackhop's liked songs;
 * - GET catalog/search: tracks (and albums) for a text, an ISRC included;
 * - GET track/get: one track by id ([offer]; seen in the open-source clients, not in that session);
 * - GET album/get (extra=track_ids): an album's tracks;
 * - GET artist/get (extra=albums): an artist's albums ([editions]; from the open-source clients, not seen);
 * - POST playlist/create, addTracks, deleteTracks, update, delete; favorite/create, delete.
 * The POST bodies were not recorded: their fields are in [Form], in one place.
 * Only a few calls are signed (request_ts, request_sig: user/tracking, search/report): none used here.
 *
 * No Android here: the server build compiles this file as it is (server/build.gradle).
 */
class QobuzWebClient(private val host: WebHost) {

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).addInterceptor(BrowserHeaders { host.identity }).withHook().build()

    private fun token(): String = host.get(TOKEN) ?: throw Failed("not connected", 401)

    /** The app id the player was seen with; the one it had on 04/11/2026 until then. */
    private fun appId(): String = host.get(APP_ID)?.takeIf { it.isNotBlank() } ?: DEFAULT_APP_ID

    /** [signed]: the session goes along; a search sends it only when there is one (the catalogue needs just the app id). */
    private fun request(path: String, params: Map<String, String> = emptyMap(), signed: Boolean = true): Request.Builder {
        val url = API + path + if (params.isEmpty()) "" else "?" + params.entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val b = Request.Builder().url(url)
            .header("User-Agent", host.userAgent).header("Origin", SITE).header("Referer", "$SITE/").header("Accept", "application/json")
            .header("X-App-Id", appId())
        (if (signed) token() else host.get(TOKEN))?.let { b.header("X-User-Auth-Token", it) }
        return b
    }

    /** Qobuz's site turned a call away before the API saw it (a 403 that is not the API's JSON): it passes again later. */
    private class Refused(message: String) : Exception(message)

    /** Qobuz refused the session (401): nothing was done, so the call can be made again once it is renewed. */
    private class SessionRefused : Exception(EXPIRED)

    /**
     * A call Qobuz did not answer, in its words where it gave some (the message, as always), with
     * [status]: the HTTP status, or the API's own `code` when a 200 says it failed; 401 for a session
     * ended. A lookup tells a track not found by it ([offer]); a sync ends its lookups on a session
     * ended, a limit (429) or Qobuz down (5xx).
     */
    class Failed(message: String, val status: Int) : BridgeException(message)

    /**
     * [make]'s request, read. A refused session (401) is renewed once without the person
     * ([WebHost.renewSession]: the player's own session, read again in a hidden page) and the call
     * made again with the new one; refused again, or not renewed, it is [EXPIRED]: sign in again.
     * A 401 means Qobuz did nothing, so a write is safe to send again too.
     */
    private fun exchange(make: () -> Request): JsonElement {
        val sent = host.get(TOKEN)
        try {
            return read(make())
        } catch (e: SessionRefused) {
            if (sent == null || !host.renewSession(sent)) throw Failed(EXPIRED, 401)
        }
        return try {
            read(make()).also { BridgeNet.log("qobuz", "session refused (401); access renewed and the call made again: ok") }
        } catch (e: SessionRefused) {
            BridgeNet.log("qobuz", "session refused (401); access renewed and the call made again: refused again")
            throw Failed(EXPIRED, 401)
        }
    }

    private fun read(req: Request): JsonElement {
        pace()
        val (code, body, server) = http.newCall(req).execute().use { Triple(it.code, it.body?.string().orEmpty(), it.header("Server")) }
        if (code == 401) throw SessionRefused()
        if (code == 429) throw Failed("Qobuz asks to slow down (429): try again in a few minutes", 429)
        val j = runCatching { parseJson(body) }.getOrNull()
        // The API's own word for a refused session, whatever the HTTP status it came with.
        if (problemIn(j) == EXPIRED) throw SessionRefused()
        if (code == 403 && problemIn(j) == null) {
            // Seen from 07/11/2026 (issue #56): a 403 now and then, several syncs in a row, then fine again.
            val page = body.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(80)
            throw Refused("Qobuz HTTP 403 (" + listOfNotNull(server?.let { "server $it" }, page.takeIf { it.isNotEmpty() }).joinToString(": ").ifEmpty { "empty answer" } + ")")
        }
        if (code !in 200..299) throw Failed(problemIn(j) ?: "Qobuz HTTP $code", code)
        if (j == null) throw BridgeException("Qobuz answered something that is not JSON")
        problemIn(j)?.let { throw Failed(it, j["code"].num?.toInt() ?: 0) }
        return j
    }

    /** A read: refused by the site, it is asked again after [retryWaitsMs] (a read changes nothing, so asking twice is safe). */
    private fun get(path: String, params: Map<String, String> = emptyMap(), signed: Boolean = true): JsonElement {
        var attempt = 0
        while (true) {
            try {
                return exchange { request(path, params, signed).get().build() }
            } catch (e: Refused) {
                val wait = retryWaitsMs.getOrNull(attempt++) ?: throw BridgeException("${e.message}, ${attempt} times: Qobuz's site refused the calls, the next sync tries again")
                BridgeNet.log("qobuz", "${e.message}, asking again in ${wait / 1000} s")
                Thread.sleep(wait)
            }
        }
    }

    /** A write, as a form: the way the open-source clients post to the same API. Never sent twice: a refused write is reported. */
    private fun post(path: String, form: Map<String, String>): JsonElement {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return try { exchange { request(path).post(body).build() } } catch (e: Refused) { throw BridgeException(e.message ?: "Qobuz HTTP 403") }
    }

    /** Every item of a paged listing ({limit, offset, total, items}), the listing found by [section] in each answer. */
    private fun all(path: String, params: Map<String, String>, section: (JsonElement) -> JsonElement?, first: JsonElement? = null): List<JsonElement> =
        counted(path, params, section, first).first

    /**
     * [all], with the total the last page gave (null when none did). Each page starts where the items
     * read so far end, whatever it held: a short page does not end the listing while the total says
     * more; an empty one does, as does a page with no total (then only the first is read).
     */
    private fun counted(path: String, params: Map<String, String>, section: (JsonElement) -> JsonElement?, first: JsonElement? = null): Pair<List<JsonElement>, Int?> {
        val out = ArrayList<JsonElement>()
        var page = first ?: get(path, params + mapOf("offset" to "0", "limit" to "$PAGE"))
        var n = 0
        var said: Int? = null
        while (true) {
            val s = section(page)
            val items = s["items"].arr
            out += items
            said = s["total"].num?.toInt() ?: said
            val total = s["total"].num?.toInt() ?: out.size
            if (items.isEmpty() || out.size >= total || ++n >= MAX_PAGES) break
            page = get(path, params + mapOf("offset" to "${out.size}", "limit" to "$PAGE"))
        }
        return out to said
    }

    // ---- reading

    private fun userPlaylists(): Pair<JsonElement, List<JsonElement>> {
        val first = get("playlist/getUserPlaylists", mapOf("offset" to "0", "limit" to "$PAGE"))
        return first to all("playlist/getUserPlaylists", emptyMap(), { it["playlists"] }, first)
    }

    /** The account's playlists, its own and the ones it follows (those marked not owned). */
    fun playlists(): List<PlaylistDto> {
        val (first, items) = userPlaylists()
        val me = first["user"]["id"].str
        return items.mapNotNull { parsePlaylist(it, me) }
    }

    fun tracks(playlistId: String): List<TrackDto> =
        all("playlist/get", mapOf("playlist_id" to playlistId, "extra" to "tracks"), { it["tracks"] }).mapNotNull { parseTrack(it) }

    /**
     * The entries of [playlistId] holding [trackIds], read from the end, where a sync adds its tracks:
     * a short page for the total (and the first entries), then the last [FIND_PAGE] entries, then
     * back towards the start a [PAGE] at a time, stopping as soon as each wanted track has turned up.
     * Reads only, paced and asked again like every read.
     */
    fun findEntries(playlistId: String, trackIds: Set<String>): List<TrackDto> {
        val params = mapOf("playlist_id" to playlistId, "extra" to "tracks")
        val missing = HashSet(trackIds)
        val out = ArrayList<TrackDto>()
        fun read(offset: Int, limit: Int): Int {
            val s = get("playlist/get", params + mapOf("offset" to "$offset", "limit" to "$limit"))["tracks"]
            for (t in s["items"].arr.mapNotNull { parseTrack(it) }) if (t.id in trackIds) { out += t; missing -= t.id }
            return s["total"].num?.toInt() ?: 0
        }
        val total = read(0, FIND_PAGE)
        var end = total
        var size = FIND_PAGE
        while (missing.isNotEmpty() && end > FIND_PAGE) {
            val start = maxOf(FIND_PAGE, end - size)
            read(start, end - start)
            end = start
            size = PAGE
        }
        return out
    }

    fun liked(): List<TrackDto> = favourites().tracks

    /**
     * The favourite tracks, Trackhop's liked songs, with what Qobuz counts ([Favourites.total],
     * `tracks.total`) and the entries it gave that cannot be read ([Favourites.skipped]): no id or no
     * title. A whole listing is the tracks and the skipped entries together.
     */
    fun favourites(): Favourites {
        val (items, total) = counted("favorite/getUserFavorites", mapOf("type" to "tracks"), { it["tracks"] })
        val tracks = ArrayList<TrackDto>()
        val skipped = ArrayList<TrackDto>()
        for (item in items) parseTrack(item)?.let { tracks += it } ?: run { skipped += unreadable(item) }
        return Favourites(tracks, total, skipped)
    }

    /** See [favourites]. */
    class Favourites(val tracks: List<TrackDto>, val total: Int?, val skipped: List<TrackDto>)

    /**
     * The catalogue's tracks: by ISRC first when there is one (the search takes the code as its text;
     * only results that carry that very ISRC are kept), then by [query].
     */
    fun search(query: String, isrc: String? = null, max: Int = 10): List<TrackDto> {
        isrc?.trim()?.uppercase()?.takeIf { it.length >= 10 }?.let { code ->
            val hits = searchTracks(code, max).filter { it.isrc.equals(code, ignoreCase = true) }
            if (hits.isNotEmpty()) return hits
        }
        if (query.isBlank()) return emptyList()
        return searchTracks(query, max)
    }

    private fun searchTracks(query: String, max: Int): List<TrackDto> =
        parseSearch(get("catalog/search", mapOf("query" to query, "offset" to "0", "limit" to "$max"), signed = false)).take(max)

    /**
     * Qobuz's word now on the track [trackId], by its own lookup of one track (GET track/get, not
     * signed: the session and the app id go along, as with every read here), for a sync that finds a
     * favourite gone from the list: see [offerIn]. Not found ([GONE]: 404, or 410 and 451 should
     * Qobuz ever say them) is [Offered.UNAVAILABLE]. Asked once: the site turning the call away (a 403
     * that is not the API's, which a listing asks again after a wait, see [get]) fails at once, as
     * Qobuz unavailable for now (503), and the sync looks the track up on its next run.
     */
    fun offer(trackId: String): Offered {
        val j = try {
            exchange { request("track/get", mapOf("track_id" to trackId)).get().build() }
        } catch (e: Refused) {
            throw Failed("${e.message}: Qobuz's site refused the lookup, the next sync looks again", 503)
        } catch (e: Failed) {
            if (e.status in GONE) return Offered.UNAVAILABLE
            throw e
        }
        return offerIn(j) ?: throw BridgeException("Qobuz: no track in the answer for $trackId")
    }

    /** A track as Qobuz's lookup finds it ([offer]). */
    enum class Offered { PLAYABLE, UNAVAILABLE, UNKNOWN }

    /** An album's tracks, with the album's title and artist where the tracks leave them out. */
    fun album(albumId: String): List<TrackDto> = parseAlbum(get("album/get", mapOf("album_id" to albumId, "extra" to "track_ids")))

    /**
     * Albums that may hold the songs of an album under other ids (18/12/2026: Architects' "the
     * classic symptoms of a broken spirit", whose tracks the catalogue's search gives only under the
     * ids of an edition Qobuz does not offer in the account's country, refused when added; the
     * edition it plays never comes up in a track search). Each as an album row ([TrackDto.kind]
     * "album": its id, title, artist, year, [TrackDto.available] its `streamable`), from:
     * - the albums a catalog/search for [query] lists next to its tracks (`albums.items`);
     * - where [trackId] (a refused track) is given, the albums of its artist (artist/get,
     *   extra=albums); that track's own album (track/get says which) comes last.
     * NOT VERIFIED against a recorded session: the player was seen calling catalog/search, but its
     * `albums` part was not read then; artist/get with extra=albums is what the open-source clients
     * call. Either part failing or answering nothing leaves the other's; both failing, the search's
     * error is thrown. All the rows go back: the caller keeps what matches (few albums are read) and
     * reads it with [album].
     */
    fun editions(query: String, trackId: String? = null): Editions {
        val lost = trackId?.let { id -> runCatching { get("track/get", mapOf("track_id" to id)) } }
        val j = lost?.getOrNull()
        val own = j["album"]["id"].str
        val artistId = (j["album"]["artist"]["id"].num ?: j["performer"]["id"].num)?.toString()
        val out = LinkedHashMap<String, TrackDto>()
        fun take(items: JsonElement?): Int = items.arr.mapNotNull { parseAlbumRow(it) }.onEach { out.putIfAbsent(it.id, it) }.size
        val searched = if (query.isBlank()) null else runCatching {
            take(get("catalog/search", mapOf("query" to query, "offset" to "0", "limit" to "10"), signed = false)["albums"]["items"])
        }
        val byArtist = if (artistId == null) null else runCatching {
            take(get("artist/get", mapOf("artist_id" to artistId, "extra" to "albums", "offset" to "0", "limit" to "100"))["albums"]["items"])
        }
        if (out.isEmpty()) searched?.exceptionOrNull()?.let { throw it }
        // The refused track's own album last, not left out: Qobuz may list the song there under a
        // playable id too (the refused id itself the caller never takes).
        val rows = out.values.partition { it.id != own }.let { (others, mine) -> others + mine }
        fun said(r: Result<Int>?) = when { r == null -> "not asked"; r.isSuccess -> "${r.getOrNull()} albums"; else -> "failed (${r.exceptionOrNull()?.message?.take(60)})" }
        val said = "refused track " + when {
            lost == null -> "not given"
            j == null -> "not read (${lost.exceptionOrNull()?.message?.take(60)})"
            else -> "on album ${own ?: "?"}, artist ${artistId ?: "?"}"
        } + "; search: ${said(searched)}; artist's albums: ${said(byArtist)}"
        return Editions(rows, said, own)
    }

    /**
     * [editions]' answer: the album rows, the refused track's own album last, what each step gave
     * (for the log), and that own album's id ([own], null when not read), read last by the app too.
     */
    class Editions(val albums: List<TrackDto>, val said: String, val own: String? = null)

    /** Checks the session: reads the playlists; the account name, when the answer gives one. */
    fun probe(): String = accountIn(get("playlist/getUserPlaylists", mapOf("offset" to "0", "limit" to "50"))) ?: host.account() ?: "Qobuz"

    // ---- writing

    fun create(name: String, description: String = "", public: Boolean = false): PlaylistDto {
        val j = post("playlist/create", mapOf(Form.NAME to name, Form.DESCRIPTION to description, Form.IS_PUBLIC to public.toString(), Form.IS_COLLABORATIVE to "false"))
        val id = j["id"].str ?: throw BridgeException("Qobuz did not create the playlist")
        return PlaylistDto(id = id, name = j["name"].str ?: name, count = 0, description = description)
    }

    fun add(playlistId: String, trackIds: List<String>) =
        trackIds.chunked(CHUNK).forEach { post("playlist/addTracks", mapOf(Form.PLAYLIST_ID to playlistId, Form.TRACK_IDS to it.joinToString(","), Form.NO_DUPLICATE to "true")) }

    /**
     * Removes by entry: Qobuz deletes a playlist's `playlist_track_id`s, not track ids. [entryIds] are
     * those the listing gave (null where unknown); a track without one has every copy of it removed,
     * its entries read from the playlist.
     */
    fun remove(playlistId: String, trackIds: List<String>, entryIds: List<String?> = emptyList()) {
        val known = entryIds.filterNotNull().filter { it.isNotBlank() }
        val unknown = trackIds.filterIndexed { i, _ -> entryIds.getOrNull(i).isNullOrBlank() }.toSet()
        val looked = if (unknown.isEmpty()) emptyList() else tracks(playlistId).filter { it.id in unknown }.mapNotNull { it.setVideoId }
        (known + looked).distinct().chunked(CHUNK).forEach {
            post("playlist/deleteTracks", mapOf(Form.PLAYLIST_ID to playlistId, Form.PLAYLIST_TRACK_IDS to it.joinToString(",")))
        }
    }

    /** Favourite tracks are Trackhop's liked songs. */
    fun like(trackIds: List<String>, on: Boolean) =
        trackIds.chunked(CHUNK).forEach { post(if (on) "favorite/create" else "favorite/delete", mapOf(Form.TRACK_IDS to it.joinToString(","))) }

    fun rename(playlistId: String, name: String) { post("playlist/update", mapOf(Form.PLAYLIST_ID to playlistId, Form.NAME to name)) }

    fun setPublic(playlistId: String, public: Boolean) { post("playlist/update", mapOf(Form.PLAYLIST_ID to playlistId, Form.IS_PUBLIC to public.toString())) }

    fun delete(playlistId: String) { post("playlist/delete", mapOf(Form.PLAYLIST_ID to playlistId)) }

    /**
     * The fields of the POST forms. NOT captured yet (the player's request bodies were not recorded
     * on 04/11/2026): these are the names the open-source Qobuz clients (streamrip, qobuz-dl) send to
     * the same API. A capture that shows otherwise is fixed here, one line each.
     */
    object Form {
        const val PLAYLIST_ID = "playlist_id"
        const val NAME = "name"
        const val DESCRIPTION = "description"
        const val IS_PUBLIC = "is_public"
        const val IS_COLLABORATIVE = "is_collaborative"
        /** Comma-separated track ids (addTracks, favorite/create and favorite/delete). */
        const val TRACK_IDS = "track_ids"
        /** Comma-separated entry ids (deleteTracks): each item's `playlist_track_id`, not its track id. */
        const val PLAYLIST_TRACK_IDS = "playlist_track_ids"
        const val NO_DUPLICATE = "no_duplicate"
    }

    companion object {
        /** Waits before asking again a read the site refused; the tests make them short. */
        @Volatile internal var retryWaitsMs = longArrayOf(15_000, 45_000)

        /** Calls one after another, at least this far apart, however many syncs read Qobuz at once (they used to start together at the scheduled time). */
        @Volatile internal var gapMs = 400L
        private val paceLock = Any()
        private var lastCall = 0L

        private fun pace() = synchronized(paceLock) {
            val wait = lastCall + gapMs - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastCall = System.currentTimeMillis()
        }

        const val SITE = "https://play.qobuz.com"
        const val LOGIN_URL = "https://play.qobuz.com/login"
        const val API_HOST = "www.qobuz.com"
        private const val API = "https://www.qobuz.com/api.json/0.2/"
        /** The web player's app id as seen on 04/11/2026: used until the sign-in has seen the current one. */
        const val DEFAULT_APP_ID = "798273057"
        private const val PAGE = 500
        /** The first pages [findEntries] reads: the total, and the end of the playlist. */
        private const val FIND_PAGE = 50
        private const val CHUNK = 50
        private const val MAX_PAGES = 100
        /** The statuses of a track that is not there ([offer]). */
        private val GONE = setOf(404, 410, 451)
        const val TOKEN = "userAuthToken"; const val APP_ID = "appId"
        const val EXPIRED = "the Qobuz session has ended: sign in again"

        /** A user token as the player sends it: 86 characters seen, letters, digits, '-' and '_'. */
        private const val TOKEN_CHARS = """[A-Za-z0-9_\-]{40,200}"""
        private val TOKEN_HEADER = Regex("""(?i)x-user-auth-token["']?\s*[:=]\s*["']?($TOKEN_CHARS)""")
        private val TOKEN_PARAM = Regex("""(?i)[?&"]user_auth_token["']?\s*[=:]\s*["']?($TOKEN_CHARS)""")
        private val TOKEN_ALONE = Regex("""^$TOKEN_CHARS$""")
        private val APP_HEADER = Regex("""(?i)x-app-id["']?\s*[:=]\s*["']?(\d{6,12})""")
        private val APP_PARAM = Regex("""(?i)[?&"]app_id["']?\s*[=:]\s*["']?(\d{6,12})""")

        /**
         * The session in [text]: the user token, with the app id when [text] shows it. What is pasted
         * can be a request copied from the developer tools (as cURL, as fetch, or its headers), an
         * address with `user_auth_token=`, or the token alone; null without a token.
         */
        fun sessionIn(text: String?): Pair<String, String?>? {
            val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val token = TOKEN_HEADER.find(t)?.groupValues?.get(1) ?: TOKEN_PARAM.find(t)?.groupValues?.get(1)
                ?: t.takeIf { TOKEN_ALONE.matches(it) } ?: return null
            val app = APP_HEADER.find(t)?.groupValues?.get(1) ?: APP_PARAM.find(t)?.groupValues?.get(1)
            return token to app
        }

        /** The session a player request to [url] carries in its [headers] (any case), or null. */
        fun sessionOf(url: String, headers: Map<String, String>?): Pair<String, String?>? {
            val u = runCatching { java.net.URI(url) }.getOrNull() ?: return null
            if (u.host != API_HOST || u.path?.startsWith("/api.json/") != true || headers == null) return null
            fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.trim()
            val token = header("X-User-Auth-Token")?.takeIf { TOKEN_ALONE.matches(it) } ?: return null
            return token to header("X-App-Id")?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
        }

        /** Qobuz's refusals: `{"status":"error","code":401,"message":"User authentication is required."}`. */
        fun problemIn(j: JsonElement?): String? {
            if (j["status"].str != "error") return null
            val msg = j["message"].str ?: "refused"
            return if (j["code"].num == 401L) EXPIRED else "Qobuz: $msg"
        }

        /** The account's name as the playlists' answer gives it: its `user`, else the owner of one of its own playlists. */
        fun accountIn(j: JsonElement?): String? {
            val u = j["user"]
            listOf("display_name", "name", "login").firstNotNullOfOrNull { u[it].str?.trim()?.takeIf { s -> s.isNotEmpty() } }?.let { return it }
            val me = u["id"].str ?: return null
            return j["playlists"]["items"].arr.firstOrNull { it["owner"]["id"].str == me }["owner"]["name"].str?.takeIf { it.isNotBlank() }
        }

        fun parsePlaylist(p: JsonElement?, me: String?): PlaylistDto? {
            val id = p["id"].str ?: return null
            val name = p["name"].str ?: return null
            val owner = p["owner"]["id"].str
            return PlaylistDto(
                id = id, name = name, count = p["tracks_count"].num?.toInt() ?: -1,
                // Followed playlists come in the same list: readable, not writable.
                owned = me == null || owner == null || owner == me,
                description = p["description"].str.orEmpty(),
                image = imageOf(p),
            )
        }

        /**
         * A playlist's picture: the first of the album covers Qobuz shows for it (`images300`, then
         * the smaller and larger lists), else its wide picture (`image_rectangle`, cut square on screen).
         */
        fun imageOf(p: JsonElement?): String? =
            listOf("images300", "images150", "images", "image_rectangle").flatMap { k -> p[k].let { v -> v.arr.ifEmpty { listOfNotNull(v) } } }
                .firstNotNullOfOrNull { it.str?.takeIf { u -> u.startsWith("https://") } }

        /** One track of any listing (search, playlist, favourites, album); [album] and [albumArtist] fill what an album's tracks leave out. */
        fun parseTrack(j: JsonElement?, album: String? = null, albumArtist: String? = null, albumYear: Int? = null): TrackDto? {
            val id = j["id"].str?.takeIf { it.isNotBlank() } ?: return null
            val base = j["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            // "Song" + "Live": the version is what tells a live take or a remix from the studio one.
            val version = j["version"].str?.trim()?.takeIf { it.isNotEmpty() && !base.contains(it.trim('(', ')'), ignoreCase = true) }
            val title = when {
                version == null -> base
                version.startsWith("(") || version.startsWith("[") -> "$base $version"
                else -> "$base ($version)"
            }
            val a = j["album"]
            return TrackDto(
                id = id, title = title,
                artists = listOfNotNull((j["performer"]["name"].str ?: a["artist"]["name"].str ?: albumArtist)?.trim()?.takeIf { it.isNotEmpty() }),
                album = (a["title"].str ?: album).orEmpty().trim(),
                durationMs = (j["duration"].num ?: 0) * 1000,
                setVideoId = j["playlist_track_id"].str,
                explicit = j["parental_warning"].bool,
                year = (a["release_date_original"].str ?: j["release_date_original"].str)?.take(4)?.toIntOrNull()?.takeIf { it in 1000..2999 } ?: albumYear,
                available = j["streamable"].bool,
                isrc = j["isrc"].str?.trim()?.takeIf { it.isNotEmpty() },
            )
        }

        /** An entry [parseTrack] cannot read (no id or no title), with what it has: to be named, never synced. */
        fun unreadable(j: JsonElement?): TrackDto = TrackDto(
            id = j["id"].str?.trim().orEmpty(), title = j["title"].str?.trim().orEmpty(),
            artists = listOfNotNull((j["performer"]["name"].str ?: j["album"]["artist"]["name"].str)?.trim()?.takeIf { it.isNotEmpty() }),
            album = j["album"]["title"].str?.trim().orEmpty(),
        )

        fun parseSearch(j: JsonElement?): List<TrackDto> = j["tracks"]["items"].arr.mapNotNull { parseTrack(it) }

        /**
         * What a track/get answer [j] says of its track: [Offered.UNAVAILABLE] where Qobuz no longer
         * shows it (`displayable` false) or does not stream it (`streamable` false); [Offered.PLAYABLE]
         * where it streams it; [Offered.UNKNOWN] where the answer does not say (`streamable` missing or
         * not a yes or no). Buying it (`purchasable`) or its sample (`previewable`, `sampleable`) is not
         * playing it. Null when [j] is no track (no id). The flags are those of the catalogue's tracks
         * in its listings ([parseTrack] reads `streamable` too); this answer was not recorded.
         */
        fun offerIn(j: JsonElement?): Offered? {
            if (j["id"].str.isNullOrBlank()) return null
            if (j["displayable"].bool == false) return Offered.UNAVAILABLE
            return when (j["streamable"].bool) {
                true -> Offered.PLAYABLE
                false -> Offered.UNAVAILABLE
                null -> Offered.UNKNOWN
            }
        }

        /**
         * An album of a search or an artist's discography as a row ([TrackDto.kind] "album"): its id,
         * its title (with its version, "Deluxe", in brackets), its artist, year and length, and
         * whether Qobuz streams it ([TrackDto.available], its `streamable`). Null without id or title.
         */
        fun parseAlbumRow(j: JsonElement?): TrackDto? {
            val id = j["id"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val base = j["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val version = j["version"].str?.trim()?.takeIf { it.isNotEmpty() && !base.contains(it.trim('(', ')'), ignoreCase = true) }
            return TrackDto(
                id = id, title = if (version == null) base else "$base ($version)",
                artists = listOfNotNull(j["artist"]["name"].str?.trim()?.takeIf { it.isNotEmpty() }),
                durationMs = (j["duration"].num ?: 0) * 1000,
                kind = "album",
                year = j["release_date_original"].str?.take(4)?.toIntOrNull()?.takeIf { it in 1000..2999 },
                available = j["streamable"].bool,
            )
        }

        fun parseAlbum(j: JsonElement?): List<TrackDto> {
            val year = j["release_date_original"].str?.take(4)?.toIntOrNull()
            return j["tracks"]["items"].arr.mapNotNull { parseTrack(it, j["title"].str, j["artist"]["name"].str, year) }
        }
    }
}

/** A number Qobuz may send as a number or as a string. */
private val JsonElement?.num: Long? get() = long ?: str?.trim()?.toLongOrNull()
private val JsonElement?.bool: Boolean? get() = (this as? JsonPrimitive)?.booleanOrNull
