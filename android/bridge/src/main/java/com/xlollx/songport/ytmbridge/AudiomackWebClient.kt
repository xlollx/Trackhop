package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Audiomack through audiomack.com's own web player. Audiomack's support says there is no public
 * API and none is given out, so the only way in is the one the site itself uses.
 *
 * Every call to `api.audiomack.com/v1` is signed with OAuth 1.0a (HMAC-SHA1 over the method, the
 * address and every parameter, the `oauth_*` ones in the address): [OAuth1]. Two things are
 * needed, and neither is in this repository:
 * - the person's own token and its secret: the site keeps them in two cookies (`otoken`, `osecret`)
 *   after sign-in, which the sign-in screen (or the pasted cookies, Desktop and Docker) hands over;
 * - the site's consumer key and secret, which are in its own scripts (`API_CONSUMER_KEY` and
 *   `API_CONSUMER_SECRET` in a chunk of `/_next/static/chunks/`): read from the loaded page at run
 *   time ([loadConsumer]), kept next to the session, and read again when the site stops accepting them.
 *
 * What the site does, from a signed-in capture of 02/12/2026 (names only) and its scripts, none of
 * it documented: GET user/playlists/page/{n}, GET playlist/{artist}/{playlist} (`results.tracks[]`),
 * GET artist/{slug}/favorites/page/{n} (the liked songs, with `duration` and `isrc`), GET livesearch,
 * POST playlist (form: title, genre, private, music_id), POST playlist/{id}/track?music_id=,
 * DELETE playlist/{id}/track (form music_id), DELETE playlist/{id}, PUT/DELETE music/{id}/favorite.
 * The other address that takes a song out is DELETE playlist/{id}/track/{music_id}: the SongMirror
 * project reports that one working and the short one refused (422), the capture has the short one: [remove].
 * A playlist's order cannot be set: PUT playlist/{id} carries the whole `music_id` list next to the
 * title and the picture, and nothing shows that it replaces the list rather than adds to it, so
 * there is no reorder. The signed calls were never tried against the live service from here (the
 * reads of public data were): what they send is in [Wire], in one place.
 *
 * No Android here: the server build compiles this file as it is (server/build.gradle).
 */
class AudiomackWebClient(private val host: WebHost) {

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).addInterceptor(BrowserHeaders { host.identity }).withHook().build()

    private class Answer(val code: Int, val body: String) {
        val json: JsonElement? by lazy { runCatching { parseJson(body) }.getOrNull() }
    }

    // ---- the session and the site's own values

    private fun tokens(): Pair<String, String> = sessionIn(host.cookies())?.let { it.token to it.secret } ?: throw BridgeException("not connected")

    /** The site's consumer key and secret: kept values, else read from the site now. */
    private fun consumer(): Pair<String, String> {
        val key = host.get(CONSUMER_KEY)?.takeIf { it.isNotBlank() }
        val secret = host.get(CONSUMER_SECRET)?.takeIf { it.isNotBlank() }
        return if (key != null && secret != null) key to secret else loadConsumer()
    }

    /** Reads the consumer key and secret from the site's loaded scripts and keeps them; the same scripts as the page loads. */
    internal fun loadConsumer(): Pair<String, String> {
        val html = fetchPage(SITE + "/")
        val chunks = scriptsIn(html)
        for (path in chunks) {
            val js = runCatching { fetchPage(SITE + path) }.getOrNull() ?: continue
            val found = consumerIn(js) ?: continue
            host.put(CONSUMER_KEY, found.first); host.put(CONSUMER_SECRET, found.second); host.put(CONSUMER_AT, System.currentTimeMillis().toString())
            BridgeNet.log("audiomack", "the site's request values read from its scripts (${chunks.indexOf(path) + 1} of ${chunks.size} read)")
            return found
        }
        throw BridgeException("Audiomack changed its site: its request values were not found in its scripts; Trackhop needs an update")
    }

    private fun fetchPage(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", host.userAgent).header("Accept", "text/html,application/javascript,*/*").header("Referer", "$SITE/").build()
        pace()
        return try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw BridgeException("Audiomack HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
        } catch (e: java.io.IOException) {
            throw BridgeException("Audiomack unreachable: ${NetWords.of(e)}", e)
        }
    }

    /** Whether the values kept are old enough that a refusal may be theirs (the site changed them) and not the session's. */
    private fun consumerStale(): Boolean = (host.get(CONSUMER_AT)?.toLongOrNull() ?: 0L) < System.currentTimeMillis() - CONSUMER_TTL_MS

    // ---- one signed call

    /**
     * [query] goes in the address, [form] in the body (for a write that has one); both are signed
     * with the `oauth_*` parameters, which the address carries. [again]: a read that did not get
     * through is asked once more; a write never is (it may have arrived). [refusals]: the HTTP codes
     * the caller looks at itself, answered instead of thrown.
     */
    private fun call(
        method: String, path: String, query: List<Pair<String, String>> = emptyList(), form: List<Pair<String, String>> = emptyList(),
        again: Boolean = false, refusals: Set<Int> = emptySet(),
    ): Answer {
        var refreshed = false
        while (true) {
            val (ck, cs) = consumer()
            val (token, secret) = tokens()
            val answer = send(request(method, path, query, form, ck, cs, token, secret), again)
            if (unauthorized(answer)) {
                // The site's own values may have changed: read them once more (not when just read), then it is the session.
                if (!refreshed && consumerStale()) {
                    refreshed = true
                    val before = ck to cs
                    if (loadConsumer() != before) continue
                }
                throw BridgeException(EXPIRED)
            }
            if (answer.code == 429) throw BridgeException("Audiomack asks to slow down (429): try again in a few minutes")
            if (answer.code !in 200..299 && answer.code !in refusals) throw BridgeException(refusal(answer))
            return answer
        }
    }

    private fun refusal(a: Answer): String = "Audiomack HTTP ${a.code}" + problemIn(a.json)

    private fun request(method: String, path: String, query: List<Pair<String, String>>, form: List<Pair<String, String>>, ck: String, cs: String, token: String, secret: String): Request {
        val base = API + path
        val oauth = OAuth1.params(ck, token, OAuth1.nonce(), System.currentTimeMillis() / 1000)
        val signature = OAuth1.sign(method, base, query + form + oauth, cs, secret)
        // A read carries everything in its address; a write its form in the body, next to the address's own parameters.
        val inUrl = query + oauth + (OAuth1.SIGNATURE to signature)
        val url = base + "?" + inUrl.joinToString("&") { (k, v) -> OAuth1.pct(k) + "=" + OAuth1.pct(v) }
        val b = Request.Builder().url(url)
            .header("User-Agent", host.userAgent).header("Origin", SITE).header("Referer", "$SITE/").header("Accept", "application/json, text/plain, */*")
        return when (method) {
            "GET" -> b.get().build()
            "DELETE" -> if (form.isEmpty()) b.delete().build() else b.delete(formBody(form)).build()
            else -> b.method(method, formBody(form)).build()
        }
    }

    private fun formBody(form: List<Pair<String, String>>) =
        form.joinToString("&") { (k, v) -> OAuth1.pct(k) + "=" + OAuth1.pct(v) }.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType())

    /** The site's "not signed in": HTTP 401, or its own error code 1038 ("Unauthorized"). */
    private fun unauthorized(a: Answer): Boolean = a.code == 401 || a.json["errorcode"].num == 1038L

    private fun send(req: Request, again: Boolean): Answer {
        var attempt = 0
        while (true) {
            try {
                pace()
                return http.newCall(if (again) req else req.once()).execute().use { Answer(it.code, it.body?.string().orEmpty()) }
            } catch (e: java.io.IOException) {
                if (!again || attempt >= 1) throw BridgeException("Audiomack unreachable: ${NetWords.of(e)}", e)
                Thread.sleep(retryWaitMs)
                attempt++
            }
        }
    }

    private fun get(path: String, query: List<Pair<String, String>> = emptyList()): JsonElement {
        val a = call("GET", path, query, again = true)
        return a.json as? JsonObject ?: throw BridgeException("Audiomack answered something that is not JSON")
    }

    // ---- reading

    /** The account's own url slug (what the favourites are listed under), read once and kept. */
    private fun slug(): String {
        host.get(SLUG)?.let { return it }
        val me = userIn(get("/user")) ?: throw BridgeException("Audiomack did not say which account this is")
        val s = me["url_slug"].str?.takeIf { it.isNotBlank() } ?: throw BridgeException("Audiomack did not say which account this is")
        host.put(SLUG, s)
        return s
    }

    /** Checks the session: the account's own page; its name where it gives one. */
    fun probe(): String {
        val me = userIn(get("/user"))
        me["url_slug"].str?.takeIf { it.isNotBlank() }?.let { host.put(SLUG, it) }
        return accountIn(me) ?: host.account() ?: "Audiomack"
    }

    /**
     * A listing of [path]/page/{n}, a page at a time until one comes back empty (or says nothing new).
     * [whole]: a later page with no results in it is an error, not the end (a list whose missing end
     * a sync would take for removals: the favourites).
     */
    private fun <T> paged(path: String, parse: (JsonElement?) -> T?, key: (T) -> String, whole: Boolean = false): List<T> {
        val out = LinkedHashMap<String, T>()
        var page = 1
        while (page <= MAX_PAGES) {
            val j = get("$path/page/$page", listOf("limit" to "$PAGE"))
            // The end is a page with nothing in its results. A later page with no results at all is an
            // answer about something else: taken for the end, what comes after it would look removed.
            if (whole && page > 1 && (j as? JsonObject)?.containsKey("results") != true) throw BridgeException("Audiomack: page $page of $path has no results in it: try again in a while")
            val items = j["results"].arr.mapNotNull(parse)
            val before = out.size
            items.forEach { out.putIfAbsent(key(it), it) }
            // An answer that ignores the page would repeat the first one for ever.
            if (items.isEmpty() || out.size == before) break
            page++
        }
        return out.values.toList()
    }

    /** The account's own playlists; each is remembered with its address (see [tracks]). */
    fun playlists(): List<PlaylistDto> {
        val raw = LinkedHashMap<String, JsonElement>()
        val me = lazy { slug() }
        val out = paged("/user/playlists", { p -> parsePlaylist(p)?.also { raw.putIfAbsent(it.id, p!!) } }, { it.id })
        out.forEach { d -> remember(d.id, ownerOf(raw[d.id]) ?: me.value, raw[d.id]["url_slug"].str) }
        return out
    }

    /** A playlist's songs: by its number (its address is looked up among the account's playlists) or as `artist/playlist`. */
    fun tracks(playlistId: String): List<TrackDto> {
        val (owner, name) = address(playlistId)
        val j = get("/playlist/${pathPart(owner)}/${pathPart(name)}")
        val p = j["results"] ?: j
        val songs = p["tracks"].arr.mapNotNull { parseSong(it) }
        val listed = p["track_count"].num?.toInt() ?: 0
        // A short list read as the whole would make the engine treat the missing songs as removed: stop instead.
        if (listed > songs.size) {
            BridgeNet.log("audiomack", "playlist: ${songs.size} songs answered of the $listed it lists")
            throw BridgeException("Audiomack: only ${songs.size} of the playlist's $listed songs were answered")
        }
        return songs
    }

    /** The liked songs: the favourites of the account's own page. */
    fun liked(): List<TrackDto> = paged("/artist/${pathPart(slug())}/favorites", { parseSong(it) }, { it.id }, whole = true)

    /** The catalogue's songs for [query] (the search also lists albums, playlists and artists: only songs are kept). */
    fun search(query: String, max: Int = 10): List<TrackDto> {
        if (query.isBlank()) return emptyList()
        return parseSearch(get("/livesearch", Wire.search(query))).take(max)
    }

    // ---- writing

    /** A new playlist; [firstSong]: the site makes one from a song, which may be what the service wants. */
    fun create(name: String, public: Boolean = false, firstSong: String? = null): PlaylistDto {
        val j = call("POST", "/playlist", form = Wire.create(name, public, firstSong)).json
        val p = j["results"] ?: j
        val id = p["id"].str?.takeIf { it.isNotBlank() } ?: throw BridgeException("Audiomack created the playlist but did not say which it is")
        (p["artist"]["url_slug"].str ?: host.get(SLUG))?.let { o -> p["url_slug"].str?.let { remember(id, o, it) } }
        return PlaylistDto(id = id, name = p["title"].str?.takeIf { it.isNotBlank() } ?: name, count = 0)
    }

    /** Songs added one by one: what the site does (the address names the song), and what it is known to accept. */
    fun add(playlistId: String, songIds: List<String>) {
        val pid = pid(playlistId)
        songIds.forEach { call("POST", "/playlist/$pid/track", query = listOf("music_id" to it)) }
    }

    /**
     * Takes [songIds] out of the playlist, every copy of each, and answers the ones it still lists afterwards.
     *
     * The site has had two addresses for it (see the head of this file): the song's own first, the
     * other only where that one is refused as an address or as a form (404, 405, 422), never after a yes.
     * The playlist is then read back: a song that is there twice may lose one copy a call.
     */
    fun remove(playlistId: String, songIds: List<String>): List<String> {
        val pid = pid(playlistId)
        val wanted = songIds.distinct()
        var inForm = false
        /** Null once the song is out, else why both ways refused it. */
        fun takeOut(song: String): String? {
            fun ask(form: Boolean) =
                if (form) call("DELETE", "/playlist/$pid/track", form = listOf("music_id" to song), refusals = OTHER_WAY)
                else call("DELETE", "/playlist/$pid/track/${pathPart(song)}", refusals = OTHER_WAY)
            val first = ask(inForm)
            if (first.code !in OTHER_WAY) return null
            val second = ask(!inForm)
            if (second.code !in OTHER_WAY) { inForm = !inForm; return null }
            return refusal(first)
        }
        var gone: Set<String> = emptySet()
        for (song in wanted) {
            if (song in gone) continue
            val why = takeOut(song) ?: continue
            // Refused both ways: a song that had already left is no failure, any other is, and the rest is not asked for.
            val listed = tracks(playlistId).mapTo(HashSet()) { it.id }
            if (song in listed) throw BridgeException(why)
            gone = wanted.toSet() - listed
        }
        var left = stillListed(playlistId, wanted) ?: return emptyList()
        while (left.isNotEmpty()) {
            left.distinct().forEach { takeOut(it) }
            val now = stillListed(playlistId, wanted) ?: break
            val stuck = now.size >= left.size
            left = now
            // Nothing went this time: Audiomack says yes and keeps them.
            if (stuck) break
        }
        return left.distinct()
    }

    /** The entries of the playlist, copies included, that are one of [songIds]; null when it cannot be read just now (the removals were answered). */
    private fun stillListed(playlistId: String, songIds: List<String>): List<String>? = try {
        val ids = songIds.toSet()
        tracks(playlistId).map { it.id }.filter { it in ids }
    } catch (e: BridgeException) {
        BridgeNet.log("audiomack", "the playlist could not be read back after a removal: ${e.message}")
        null
    }

    fun delete(playlistId: String) { call("DELETE", "/playlist/${pid(playlistId)}") }

    /** Favourites are Trackhop's liked songs. */
    fun like(songIds: List<String>, on: Boolean) = songIds.forEach { call(if (on) "PUT" else "DELETE", "/music/${pathPart(it)}/favorite") }

    /** The number the writes want. A listing names it; `artist/playlist` (a link) is looked up. */
    private fun pid(playlistId: String): String {
        if (playlistId.all(Char::isDigit)) return playlistId
        val (owner, name) = address(playlistId)
        val j = get("/playlist/${pathPart(owner)}/${pathPart(name)}")
        return (j["results"] ?: j)["id"].str?.takeIf { it.isNotBlank() } ?: throw BridgeException("Audiomack: the playlist has no id")
    }

    private fun address(playlistId: String): Pair<String, String> {
        if ('/' in playlistId) return playlistId.substringBefore('/') to playlistId.substringAfter('/')
        slugs[scoped(playlistId)]?.let { return it }
        playlists()
        return slugs[scoped(playlistId)] ?: throw BridgeException("Audiomack: the playlist was not found among your playlists")
    }

    private fun scoped(id: String) = "${host.cacheScope}:$id"
    private fun remember(id: String, owner: String?, slug: String?) { if (owner != null && slug != null) slugs[scoped(id)] = owner to slug }

    /** The path segment of a slug or id: a slug is letters, digits and dashes, anything else is encoded. */
    private fun pathPart(s: String) = OAuth1.pct(s)

    /**
     * What the signed calls send. The addresses and field names are the site's own (its capture of
     * 02/12/2026); the writes were not tried from here. A capture that shows otherwise is fixed here.
     */
    object Wire {
        /** What the site makes a playlist with when it has no genre to give: Audiomack's own "other". */
        const val GENRE = "other"

        fun search(query: String) = listOf("q" to query, "show" to "music", "limit" to "20", "page" to "1")

        fun create(name: String, public: Boolean, firstSong: String?): List<Pair<String, String>> =
            listOfNotNull("title" to name, "genre" to GENRE, "private" to if (public) "no" else "yes", firstSong?.let { "music_id" to it })
    }

    /** The two cookies that are the session. */
    class Session(val token: String, val secret: String)

    /**
     * OAuth 1.0a (RFC 5849): HMAC-SHA1 over the method, the address without its query and every
     * parameter (the query's, the form body's and the `oauth_*` ones), each percent-encoded as the
     * RFC says, sorted, and joined. The token's secret is the second half of the key; without a
     * token (a call before sign-in) the key ends with an empty one.
     */
    object OAuth1 {
        const val SIGNATURE = "oauth_signature"
        private val rng = SecureRandom()
        private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

        /** RFC 3986's unreserved characters stay, everything else is %XX (a space is %20, never +). */
        fun pct(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

        fun nonce(length: Int = 32): String = buildString { repeat(length) { append(ALPHABET[rng.nextInt(ALPHABET.length)]) } }

        fun params(consumerKey: String, token: String?, nonce: String, timestamp: Long): List<Pair<String, String>> = listOfNotNull(
            "oauth_consumer_key" to consumerKey, "oauth_signature_method" to "HMAC-SHA1", "oauth_timestamp" to timestamp.toString(),
            "oauth_nonce" to nonce, "oauth_version" to "1.0", token?.let { "oauth_token" to it },
        )

        /** The parameters as the base string has them: encoded, sorted by name then value, `name=value` joined by `&` (RFC 5849 3.4.1.3.2). */
        fun normalized(params: List<Pair<String, String>>): String =
            params.map { (k, v) -> pct(k) to pct(v) }.sortedWith(compareBy({ it.first }, { it.second })).joinToString("&") { (k, v) -> "$k=$v" }

        /** The signature base string (RFC 5849 3.4.1): METHOD&url&parameters, the last two encoded. */
        fun baseString(method: String, url: String, params: List<Pair<String, String>>): String =
            method.uppercase() + "&" + pct(url) + "&" + pct(normalized(params.filter { it.first != SIGNATURE }))

        /** The signature (Base64 of the HMAC-SHA1), not yet encoded for an address. */
        fun sign(method: String, url: String, params: List<Pair<String, String>>, consumerSecret: String, tokenSecret: String?): String {
            val mac = Mac.getInstance("HmacSHA1")
            mac.init(SecretKeySpec((pct(consumerSecret) + "&" + pct(tokenSecret.orEmpty())).toByteArray(Charsets.UTF_8), "HmacSHA1"))
            return java.util.Base64.getEncoder().encodeToString(mac.doFinal(baseString(method, url, params).toByteArray(Charsets.UTF_8)))
        }
    }

    companion object {
        /** Calls one after another, at least this far apart, however many syncs read Audiomack at once. */
        @Volatile internal var gapMs = 400L
        /** The wait before a read that did not get through is asked again; the tests make it short. */
        @Volatile internal var retryWaitMs = 1_500L
        private val paceLock = Any()
        private var lastCall = 0L

        private fun pace() = synchronized(paceLock) {
            val wait = lastCall + gapMs - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastCall = System.currentTimeMillis()
        }

        const val SITE = "https://audiomack.com"
        const val LOGIN_URL = "https://audiomack.com/login"
        const val API_HOST = "api.audiomack.com"
        private const val API = "https://api.audiomack.com/v1"
        private const val PAGE = 50
        private const val MAX_PAGES = 200
        private const val MAX_SCRIPTS = 80
        /** What a removal's address answers when it is not the one Audiomack takes: the other is asked then. */
        private val OTHER_WAY = setOf(404, 405, 422)
        /** The site's own values are read again after this long when it refuses a call (they may have changed). */
        private const val CONSUMER_TTL_MS = 60 * 60 * 1000L

        /** The cookies that hold the session, as the site names them. */
        const val TOKEN_COOKIE = "otoken"
        const val SECRET_COOKIE = "osecret"
        const val CONSUMER_KEY = "consumerKey"; const val CONSUMER_SECRET = "consumerSecret"; const val CONSUMER_AT = "consumerAt"
        const val SLUG = "slug"
        const val EXPIRED = "the Audiomack session has ended: sign in again"

        /** Playlist number → (the account's slug, the playlist's slug), as the account's listing gave them (what a read needs). */
        private val slugs = ConcurrentHashMap<String, Pair<String, String>>()

        /** Forgets the playlist addresses learned (the tests start from none). */
        internal fun forgetAddresses() = slugs.clear()

        private fun decoded(v: String): String = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)

        /** The session in [cookies] (a `Cookie` header): both cookies, or null. */
        fun sessionIn(cookies: String?): Session? {
            val t = WebHost.cookieValue(cookies, TOKEN_COOKIE)?.let(::decoded)?.takeIf { it.isNotBlank() } ?: return null
            val s = WebHost.cookieValue(cookies, SECRET_COOKIE)?.let(::decoded)?.takeIf { it.isNotBlank() } ?: return null
            return Session(t, s)
        }

        /** The scripts the page loads, as paths (the chunks that are not the page's own first: the site's shared values are in one of those). */
        fun scriptsIn(html: String): List<String> =
            Regex("""/_next/static/[^"'\\\s<>]+\.js""").findAll(html).map { it.value }.distinct().sortedBy { "/app/" in it }.take(MAX_SCRIPTS).toList()

        /** The consumer key and secret in one of the site's scripts (`API_CONSUMER_KEY:"…",API_CONSUMER_SECRET:"…"`), or null. */
        fun consumerIn(js: String): Pair<String, String>? {
            val key = Regex("""API_CONSUMER_KEY\s*:\s*"([^"]{3,100})"""").find(js)?.groupValues?.get(1) ?: return null
            val secret = Regex("""API_CONSUMER_SECRET\s*:\s*"([^"]{8,200})"""").find(js)?.groupValues?.get(1) ?: return null
            return key to secret
        }

        /** The site's own words for a refusal, for the end of a message; "" when it gave none. */
        fun problemIn(j: JsonElement?): String =
            listOf(j["message"].str, j["error"].str, j["error_description"].str).firstOrNull { !it.isNullOrBlank() }?.let { ": ${it.take(120)}" }.orEmpty()

        /** The account's own object in the answer of `user`: wrapped in `results`, in `user`, or the answer itself. */
        fun userIn(j: JsonElement?): JsonElement? = listOf(j["results"], j["user"], j).firstOrNull { it["url_slug"].str != null || it["name"].str != null }

        /** The account's name as the page gives it; never an address. */
        fun accountIn(me: JsonElement?): String? =
            listOf("name", "screen_name", "url_slug").firstNotNullOfOrNull { me[it].str?.trim()?.takeIf { s -> s.isNotEmpty() && '@' !in s } }

        fun parsePlaylist(p: JsonElement?): PlaylistDto? {
            val id = p["id"].str?.takeIf { it.isNotBlank() } ?: return null
            val name = p["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return PlaylistDto(id = id, name = name, count = p["track_count"].num?.toInt() ?: -1,
                image = (p["image"].str ?: p["image_base"].str)?.takeIf { it.startsWith("https://") })
        }

        /** The slug of the account a playlist object belongs to (`artist.url_slug`). */
        private fun ownerOf(p: JsonElement?): String? = p["artist"]["url_slug"].str?.takeIf { it.isNotBlank() }

        /**
         * One song, of a playlist, the favourites or the search: `id`, `title`, `artist` (and
         * `featuring`, by commas), `album`, `duration` (seconds, as text), `isrc`, `explicit` ("yes"/"no"),
         * `released` (a Unix time), `url_slug` and `uploader.url_slug` for its page. Something that says
         * it is an album, a playlist or an artist is not one.
         */
        fun parseSong(j: JsonElement?): TrackDto? {
            if (j["type"].str.let { it != null && !it.equals("song", ignoreCase = true) }) return null
            val id = j["id"].str?.takeIf { it.isNotBlank() } ?: return null
            val title = j["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val artists = (listOfNotNull(j["artist"].str) + j["featuring"].str.orEmpty().split(','))
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val page = j["url_slug"].str?.takeIf { it.isNotBlank() }?.let { s -> (j["uploader"]["url_slug"].str ?: j["artist_slug"].str)?.takeIf { it.isNotBlank() }?.let { "$SITE/$it/song/$s" } }
            return TrackDto(
                id = id, title = title, artists = artists,
                album = j["album"].str.orEmpty().trim(),
                durationMs = (j["duration"].num ?: 0) * 1000,
                uri = page,
                explicit = when (j["explicit"].str?.lowercase()) { "yes", "true", "1" -> true; "no", "false", "0" -> false; else -> null },
                year = j["released"].num?.takeIf { it > 0 }?.let { java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneOffset.UTC).year }?.takeIf { it in 1000..2999 },
                isrc = j["isrc"].str?.trim()?.takeIf { it.isNotEmpty() },
            )
        }

        /** The songs of a search (`results[]` mixes songs, albums, playlists and artists). */
        fun parseSearch(j: JsonElement?): List<TrackDto> = j["results"].arr.mapNotNull { parseSong(it) }.distinctBy { it.id }
    }
}

/** A number Audiomack may send as a number or as a string ("191"). */
private val JsonElement?.num: Long? get() = long ?: str?.trim()?.toLongOrNull()
