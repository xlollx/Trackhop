package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Deezer through the web player's own gateway, `www.deezer.com/ajax/gw-light.php`, the way
 * deezer.com talks to Deezer: a POST naming a method (`playlist.getSongs`, `favorite_song.add`...)
 * with a JSON body, authenticated by the session cookies (`arl`, then the `sid` the gateway hands
 * back) and by an `api_token` that `deezer.getUserData` returns as `checkForm`. The method names and
 * shapes are the ones open-source clients (deemix, deezer-py) have used for years; none of it is a
 * documented interface.
 *
 * Catalogue search goes to the public API, `api.deezer.com`, which needs no account at all: the
 * same request anyone's browser makes, and it gives the ISRC of a track looked up by ISRC.
 *
 * No Android here: the server build (server/build.gradle) compiles this file as it is, with its own
 * [WebHost] (pasted cookies). The app's is [DeezerBridge.host].
 */
class DeezerWebClient(private val host: WebHost) {

    /** [family]: a Deezer Family account (or a profile of one), whose profiles [profiles] lists. */
    class User(val id: String, val name: String?, val token: String, val lovedId: String?, val family: Boolean = false)

    /**
     * Deezer limiting the requests: an HTTP 429, or a gateway error that says so (a quota, "too many
     * requests"). [waitMs]: the pause it asked for (Retry-After), when it named one.
     */
    class Limited(message: String, val waitMs: Long? = null) : BridgeException(message)

    /**
     * A run of likes: [done] went in, [left] did not, in their order; [why] is Deezer's answer that
     * stopped it (null when all went in), in words, without ids or tokens.
     */
    class Liked(val done: List<String>, val left: List<String>, val why: String?)

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).addInterceptor(BrowserHeaders { host.identity }).withHook().build()
    // ---- session

    /**
     * The session's cookies (in the app the WebView's jar while it still holds the sign-in, see
     * [DeezerBridge.host]), with the gateway's own `sid` (set by its answers to this client) on top,
     * so the token and the session it was issued to travel together.
     */
    private fun cookies(): String {
        var c = host.cookies() ?: throw BridgeException("not connected")
        // A chosen Family profile: the sign-in Deezer handed out for it, and the cookie the player sets for it.
        host.get(PROFILE)?.let { want ->
            host.get(ARL)?.let { c = withCookie(c, "arl", it) }
            c = withCookie(c, "familyUserId", want)
        }
        return host.get("sid")?.let { withCookie(c, "sid", it) } ?: c
    }

    /**
     * Who is signed in, with the gateway token. Cached ten minutes; a refused token fetches it again.
     *
     * On a Deezer Family account with a chosen profile ([setProfile]) every new session is moved to
     * that profile before anything else (the way the player switches: `user.loginMulti`, then
     * `deezer.userAutolog`), and Deezer must then name that profile: otherwise nothing is done, so
     * no call ever reads or writes the account holder's library in its place.
     */
    fun user(refresh: Boolean = false): User {
        if (!refresh) cachedUsers[host.cacheScope]?.let { (at, u) -> if (System.currentTimeMillis() - at < 600_000) return u }
        var user = userData()
        val want = host.get(PROFILE)
        if (user.family && want == null) {
            // Not moved yet: the session is the account holder's own, as signed in.
            host.put(HOLDER, user.id)
            host.put(HOLDER_NAME, user.name)
        }
        if (user.family || want != null) host.put(FAMILY, "1") else host.put(FAMILY, "0")
        if (want != null && user.id != want) {
            switchTo(want, user.token)
            user = userData()
            if (user.id != want) {
                BridgeNet.log("deezer", "family profile: Deezer stayed on another profile after the switch")
                throw BridgeException(PROFILE_REFUSED)
            }
            BridgeNet.log("deezer", "family profile: session moved to the chosen profile")
        }
        cachedUsers[host.cacheScope] = System.currentTimeMillis() to user
        return user
    }

    private fun userData(): User {
        val r = gw("deezer.getUserData", jsonObj(), retry = false)
        val u = r["USER"]
        val id = u["USER_ID"].str?.takeIf { it.isNotBlank() && it != "0" } ?: throw BridgeException(EXPIRED)
        val token = r["checkForm"].str?.takeIf { it.isNotBlank() } ?: throw BridgeException("Deezer did not hand out a gateway token: sign out of Deezer and sign in again")
        val family = truthy(u["MULTI_ACCOUNT"]["ENABLED"])
        return User(id, u["BLOG_NAME"].str?.takeIf { it.isNotBlank() } ?: u["FIRSTNAME"].str, token, u["LOVEDTRACKS_ID"].str, family)
    }

    /** Moves this session to profile [id] of the Family account, with the gateway token of the session as it is. */
    private fun switchTo(id: String, token: String) {
        try {
            val r = gw("user.loginMulti", jsonObj("account_id" to num(id)), retry = false, token = token)
            keepArl(r)
            keepArl(gw("deezer.userAutolog", jsonObj(), retry = false, token = token))
        } catch (e: BridgeException) {
            if (isFatal(e) || e is Limited) throw e
            // Not the gateway's text (an answer's body, its error values): the kind of failure only.
            BridgeNet.log("deezer", "family profile: switch refused (${e.javaClass.simpleName})")
            throw BridgeException(PROFILE_REFUSED, e)
        }
    }

    /** A sign-in handed back in an answer's body (an `arl` field), kept for the chosen profile. */
    private fun keepArl(r: JsonElement?) {
        val o = r as? JsonObject ?: return
        o.entries.firstOrNull { it.key.equals("arl", true) }?.value?.str?.let { if (validArl(it)) host.put(ARL, it) }
    }

    // ---- Family profiles

    /**
     * The profiles of the Deezer Family account this session belongs to that its holder may act as
     * (`deezer.getChildAccounts`, those Deezer marks EXTRA_FAMILY.IS_LOGGABLE_AS), the holder first,
     * the one the calls are made as marked. Empty for an account that is not a Family one. A profile
     * session may not list its family: the list seen from the holder's is used then.
     */
    fun profiles(): List<ProfileDto> {
        val me = user()
        if (!me.family && host.get(PROFILE) == null) return emptyList()
        val r = runCatching { gw("deezer.getChildAccounts", jsonObj()) }.getOrElse { e ->
            if (e is BridgeException && (isFatal(e) || e is Limited)) throw e
            null
        }
        val listed = (if (r is JsonArray) r.arr else r["data"].arr).mapNotNull { c ->
            if (!truthy(c["EXTRA_FAMILY"]["IS_LOGGABLE_AS"])) return@mapNotNull null
            val id = c["USER_ID"].str?.takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
            ProfileDto(id, c["BLOG_NAME"].str?.takeIf { it.isNotBlank() } ?: c["FIRSTNAME"].str?.takeIf { it.isNotBlank() } ?: id, picture(c["USER_PICTURE"].str))
        }
        val children = if (listed.isNotEmpty()) listed.also { host.put(PROFILES, json.encodeToString(it)) }
        else host.get(PROFILES)?.let { runCatching { json.decodeFromString<List<ProfileDto>>(it) }.getOrNull() }.orEmpty()
        val holder = host.get(HOLDER)
        val all = buildList {
            if (holder != null && children.none { it.id == holder }) add(ProfileDto(holder, host.get(HOLDER_NAME) ?: holder))
            addAll(children)
        }
        val current = host.get(PROFILE) ?: holder ?: me.id
        return all.map { it.copy(holder = it.id == holder, selected = it.id == current) }
    }

    /**
     * Makes this account's calls as Family profile [id] (null: as the session signed in, the holder's
     * own) and checks that Deezer moved there; when it does not, the choice before stays and the
     * refusal is thrown. Kept with the session: every new one is moved there again ([user]).
     */
    fun setProfile(id: String?): User {
        val want = id?.trim()?.takeIf { it.isNotEmpty() }
        val before = host.get(PROFILE)
        fun reset() { host.put("sid", null); cachedUsers.remove(host.cacheScope) }
        host.put(PROFILE, want)
        reset()
        try {
            return user(refresh = true)
        } catch (e: Exception) {
            host.put(PROFILE, before)
            reset()
            throw e
        }
    }

    /** The profile chosen for this account; null when none was (the session's own). */
    fun chosenProfile(): String? = host.get(PROFILE)

    // ---- the gateway

    /** One gateway call; its `results`. A stale token is renewed once; a signed-out session says so plainly. */
    fun gw(method: String, args: JsonObject, retry: Boolean = true, token: String? = null): JsonElement? {
        val token = token ?: if (method == "deezer.getUserData") "null" else user().token
        val url = GW.toHttpUrl().newBuilder()
            .addQueryParameter("method", method).addQueryParameter("input", "3")
            .addQueryParameter("api_version", "1.0").addQueryParameter("api_token", token).build()
        val req = Request.Builder().url(url).post(args.toString().toRequestBody(JSON))
            .header("Cookie", cookies())
            .header("User-Agent", host.userAgent)
            .header("Accept", "*/*").header("Accept-Language", "en-US,en;q=0.9")
            .header("Content-Type", "application/json")
            .header("Origin", ORIGIN).header("Referer", "$ORIGIN/")
            .build()
        val resp = send(req, again = method !in WRITES)
        resp.setCookies.forEach { c ->
            val pair = c.substringBefore(';')
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', "").trim()
            if (name == "sid") value.takeIf { it.isNotEmpty() }?.let { host.put("sid", it) }
            // A Family profile's session: Deezer may hand out a new sign-in with it, the one to keep using.
            if (name == "arl" && host.get(PROFILE) != null && validArl(value)) host.put(ARL, value)
        }
        if (resp.code == 401 || resp.code == 403) {
            // A refused gateway token or short session (sid): both are asked for again once from the
            // account's lasting sign-in (its arl cookie), as the player does, before "sign in again".
            if (retry && method != "deezer.getUserData") {
                cachedUsers.remove(host.cacheScope)
                host.put("sid", null)
                val again = runCatching { gw(method, args, retry = false) }
                BridgeNet.log("deezer", "session refused (HTTP ${resp.code}); access renewed and the call made again: ${if (again.isSuccess) "ok" else "failed"}")
                return again.getOrThrow()
            }
            throw BridgeException(EXPIRED)
        }
        if (resp.code == 429) throw Limited("Deezer asks to slow down (429): try again in a few minutes", resp.retryAfterMs)
        if (resp.code !in 200..299) throw BridgeException("Deezer $method: HTTP ${resp.code} ${resp.text.take(160)}")
        val j = runCatching { parseJson(resp.text) }.getOrNull() ?: throw BridgeException("Deezer $method: unreadable answer")
        val error = errorOf(j["error"])
        if (error != null) {
            val keys = (j["error"] as? JsonObject)?.keys.orEmpty()
            if (retry && (keys.any { it in TOKEN_ERRORS } || error.contains("CSRF", true))) {
                cachedUsers.remove(host.cacheScope)
                BridgeNet.log("deezer", "gateway token refused; access renewed and the call made again")
                return gw(method, args, retry = false)
            }
            if (keys.any { it in AUTH_ERRORS } || keys.any { it in TOKEN_ERRORS }) throw BridgeException(EXPIRED)
            if (isLimit(keys, error)) throw Limited("Deezer $method: too many requests (${keys.joinToString(",").ifEmpty { "limit" }})")
            throw BridgeException("Deezer $method: ${error.take(300)}")
        }
        return j["results"]
    }

    private class Resp(val code: Int, val text: String, val setCookies: List<String>, val retryAfterMs: Long? = null)

    /**
     * One exchange, made [again] once on a transport error (a network switching between Wi-Fi and
     * mobile data). Not a write: its answer may be what was lost, and sent twice it would make a
     * second playlist, or add the songs again.
     */
    private fun send(req: Request, again: Boolean = true): Resp {
        var attempt = 0
        while (true) {
            try {
                http.newCall(if (again) req else req.once()).execute().use { r ->
                    val after = r.header("Retry-After")?.trim()?.toLongOrNull()?.coerceIn(1, MAX_LIMIT_WAIT_S)?.times(1000)
                    return Resp(r.code, r.body?.string() ?: "", r.headers("Set-Cookie"), after)
                }
            } catch (e: java.io.IOException) {
                if (!again || attempt >= 1) throw BridgeException("Deezer unreachable: ${NetWords.of(e)}", e)
                Thread.sleep(1_500)
                attempt++
            }
        }
    }

    // ---- reads

    /** The user's playlists, own and followed, without the "Loved tracks" one (that is the liked slot). */
    fun libraryPlaylists(): List<PlaylistDto> {
        val me = user()
        val r = gw("deezer.pageProfile", jsonObj("USER_ID" to me.id, "tab" to "playlists", "nb" to MAX_PLAYLISTS))
        val tab = r["TAB"]["playlists"] ?: throw BridgeException("Deezer deezer.pageProfile: no playlists in the answer (keys ${keys(r)})")
        return tab["data"].arr.mapNotNull { p ->
            val id = p["PLAYLIST_ID"].str ?: return@mapNotNull null
            if (id == me.lovedId) return@mapNotNull null
            val owner = p["PARENT_USER_ID"].str
            PlaylistDto(id, p["TITLE"].str ?: "", listable(id, p["NB_SONG"].num?.toInt()), owned = owner == null || owner == me.id, description = p["DESCRIPTION"].str.orEmpty(),
                image = playlistPicture(p))
        }
    }

    private fun page(id: String): JsonElement? =
        gw("deezer.pagePlaylist", jsonObj("PLAYLIST_ID" to id, "lang" to "en", "nb" to 0, "start" to 0, "tab" to 0, "tags" to true, "header" to true))

    fun playlistInfo(id: String): PlaylistDto {
        val d = page(id)["DATA"] ?: throw BridgeException("Deezer: playlist $id not found")
        val me = runCatching { user().id }.getOrNull()
        return PlaylistDto(id, d["TITLE"].str ?: id, listable(id, d["NB_SONG"].num?.toInt()), owned = me != null && d["PARENT_USER_ID"].str == me, description = d["DESCRIPTION"].str.orEmpty(),
            image = playlistPicture(d))
    }

    /** A sign that changes with the content: the playlist's checksum, or the liked list's. */
    fun version(id: String): String? = when {
        id == LIKED -> gw("song.getFavoriteIds", jsonObj("nb" to 1, "start" to 0)).let { r ->
            r["checksum"].str ?: "${r["total"].num}|${r["data"][0]["SNG_ID"].str}"
        }
        id.startsWith("__") -> null
        else -> page(id)["DATA"]["CHECKSUM"].str
    }

    /**
     * The songs Deezer counts for playlist [id] ([counted], its NB_SONG; -1 when it gave none) that a
     * listing can hold: the account's own uploads are counted there and never listed ([song]), so a
     * playlist with one would always look a song short to Trackhop, whose two-way removals then wait
     * for ever. How many the last listing of the playlist left out is kept with the session.
     */
    private fun listable(id: String, counted: Int?): Int {
        if (counted == null) return -1
        return maxOf(0, counted - (host.get(UPLOADS + id)?.toIntOrNull() ?: 0))
    }

    fun playlistTracks(id: String): List<TrackDto> {
        val out = ArrayList<TrackDto>()
        var broken = 0
        var uploads = 0
        var start = 0
        var rounds = 0
        var total: Int? = null
        var emptyAt: Int? = null
        while (true) {
            val r = gw("playlist.getSongs", jsonObj("PLAYLIST_ID" to id, "nb" to -1, "start" to start))
            val data = r["data"].arr
            total = r["total"].num?.toInt() ?: total
            for (s in data) song(s)?.let { out += it } ?: run { if (isCatalogSong(s)) broken++ else if (isUpload(s)) uploads++ }
            if (start == 0 && out.isEmpty() && data.isEmpty() && (r == null || (total ?: 0) > 0)) unexpected("playlist.getSongs", r)
            if (data.isEmpty()) { emptyAt = start; break }
            start += data.size
            // nb=-1 has always meant "all of them"; should it ever be capped, the rest is asked for.
            if (total == null || start >= total || ++rounds >= 50) break
        }
        // Stopped before the songs Deezer counts (uploads and unreadable ones among those seen): a page
        // that came back empty. Handed over as whole, a mirror sync would remove what it held. A count
        // a little above what comes is no lost page ([ListingEnd]): that listing goes through.
        total?.let { if (ListingEnd.cut(it, start, emptyAt)) throw BridgeException("Deezer playlist.getSongs: listed $start of the $it songs it counts: try again in a while") }
        checkReadable("playlist.getSongs", out.size, broken)
        val kept = host.get(UPLOADS + id)?.toIntOrNull() ?: 0
        if (uploads != kept) host.put(UPLOADS + id, uploads.takeIf { it > 0 }?.toString())
        return out
    }

    fun likedTracks(): List<TrackDto> = liked().tracks

    /**
     * Favourite tracks, newest first: their ids, then their details in batches. With Deezer's own
     * count of them and the favourites it gave no details for ([LikedRead]): songs it no longer has,
     * and the account's uploads.
     */
    fun liked(): LikedRead {
        val ids = ArrayList<JsonElement>()
        var total = 0
        var r: JsonElement?
        // One call has always given them all; past its size (MAX_LIKED) the rest is asked for, so
        // that a long list is never one cut at its oldest ten thousand.
        val known = HashSet<String>()
        var rounds = 0
        // The entries received, which is what Deezer's count and the next start are of: an id sent twice
        // is one favourite here and two there.
        var received = 0
        var emptyAt: Int? = null
        while (true) {
            r = gw("song.getFavoriteIds", jsonObj("nb" to MAX_LIKED, "start" to received))
            val data = r["data"].arr
            // Only what is new: an answer that ignores the start would repeat the first one for ever.
            val fresh = data.filter { f -> f["SNG_ID"].str?.let { known.add(it) } ?: true }
            total = r["total"].num?.toInt() ?: total
            if (fresh.isEmpty()) { emptyAt = received; break }
            ids += fresh
            received += data.size
            if (received >= total || ++rounds >= 50) break
        }
        // Newest first, as the sync expects: the gateway lists them oldest first, so reversed; then by the
        // date of the like when every one has it, the same second's kept reversed. In this list the date is
        // DATE_FAVORITE (seen 2026-11), not the DATE_ADD of a playlist's songs.
        val favs = ids.mapNotNull { f -> f["SNG_ID"].str?.let { it to (f["DATE_FAVORITE"].num ?: f["DATE_ADD"].num) } }.asReversed()
            .let { l -> if (l.all { it.second != null }) l.sortedByDescending { it.second } else l }
        if (favs.isEmpty()) {
            if (total > 0 || r == null) unexpected("song.getFavoriteIds", r)
            return LikedRead(emptyList(), total)
        }
        // The count as the listing's own: an id that came twice is counted twice by Deezer, once here.
        val counted = total - (received - ids.size)
        // Stopped before the favourites Deezer counts: a page that came back empty or repeated, not a
        // shorter list. A count a little above what comes goes through ([ListingEnd]), with the count:
        // Trackhop's removals wait on a listing short of it.
        if (ListingEnd.cut(total, received, emptyAt)) throw BridgeException("Deezer song.getFavoriteIds: listed $received of the $total favourites it counts: try again in a while")
        val byId = HashMap<String, JsonElement>()
        favs.map { it.first }.chunked(BATCH).forEach { chunk ->
            gw("song.getListData", jsonObj("SNG_IDS" to chunk))["data"].arr.forEach { s -> s["SNG_ID"].str?.let { byId[it] = s } }
        }
        val skipped = ArrayList<TrackDto>()
        val out = favs.mapNotNull { (id, added) -> song(byId[id], added?.times(1000)) ?: run { skipped += TrackDto(id = id, title = byId[id]["SNG_TITLE"].str.orEmpty()); null } }
        checkReadable("song.getListData", out.size, skipped.size)
        return LikedRead(out, counted, skipped)
    }

    /** Catalogue search through the public API: by ISRC first when there is one, then by text. */
    fun search(query: String, isrc: String?): List<TrackDto> {
        isrc?.trim()?.uppercase()?.takeIf { it.length >= 10 }?.let { code ->
            catalog("$API/track/isrc:$code")?.let { catalogTrack(it) }?.let { return listOf(it) }
        }
        if (query.isBlank()) return emptyList()
        val url = "$API/search".toHttpUrl().newBuilder().addQueryParameter("q", query).addQueryParameter("limit", "10").build().toString()
        return catalog(url)["data"].arr.mapNotNull { catalogTrack(it) }
    }

    /** One track of the public catalogue (with its ISRC), or null when Deezer has none by that id. */
    fun track(id: String): TrackDto? = catalog("$API/track/$id")?.let { catalogTrack(it) }

    /**
     * A GET on the public API. Its errors come as JSON with HTTP 200: 800 is "no data" (null here),
     * 4 is its quota (50 requests in 5 seconds), waited out at most twice.
     */
    private fun catalog(url: String): JsonElement? {
        var attempt = 0
        while (true) {
            val req = Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", host.userAgent).build()
            val resp = send(req)
            if (resp.code !in 200..299) throw BridgeException("Deezer catalogue: HTTP ${resp.code}")
            val j = parseJson(resp.text)
            val err = j["error"] ?: return j
            when (err["code"].num) {
                800L -> return null
                4L -> if (attempt < 2) { attempt++; Thread.sleep(quotaWaitMs); continue }
            }
            throw BridgeException("Deezer catalogue: ${err["message"].str ?: err.toString()}")
        }
    }

    // ---- writes

    /** A new playlist, private: syncing a private list must not publish it. */
    fun createPlaylist(name: String, description: String): PlaylistDto {
        val r = gw("playlist.create", jsonObj("title" to name, "description" to description, "status" to STATUS_PRIVATE, "songs" to emptyList<Any>()))
        val id = r.str?.takeIf { it.isNotBlank() && it != "0" } ?: r["PLAYLIST_ID"].str ?: throw BridgeException("Deezer: playlist not created")
        return PlaylistDto(id, name, 0, owned = true, description = description)
    }

    fun addToPlaylist(id: String, songIds: List<String>) {
        songIds.chunked(BATCH_WRITE).forEach { chunk ->
            gw("playlist.addSongs", jsonObj("playlist_id" to num(id), "songs" to chunk.map { listOf(num(it), 0) }, "offset" to -1))
        }
    }

    /** By track id: every copy of it leaves the playlist (Deezer keeps one copy per track anyway). */
    fun removeFromPlaylist(id: String, songIds: List<String>) {
        songIds.distinct().chunked(BATCH_WRITE).forEach { chunk ->
            gw("playlist.deleteSongs", jsonObj("playlist_id" to num(id), "songs" to chunk.map { listOf(num(it), 0) }))
        }
    }

    fun renamePlaylist(id: String, name: String) {
        gw("playlist.update", jsonObj("playlist_id" to num(id), "title" to name))
    }

    fun deletePlaylist(id: String) {
        gw("playlist.delete", jsonObj("playlist_id" to num(id)))
    }

    /**
     * Favourite tracks, one call each as the player does (the gateway's `favorite_song.add` takes one
     * SNG_ID; no batch form is known), [pauseMs] apart.
     *
     * [patient] (an app that takes back what is left, Trackhop 2.1.4 on): Deezer limiting the requests
     * ([Limited]) is waited out (its Retry-After, else [limitWaitMs], doubling) at most [LIMIT_RETRIES]
     * times in the whole call and [limitBudgetMs] in all, the pace halving from the first; past
     * that, the call stops and hands back what is left. Another refusal of one song once some went in
     * stops it the same way. A session gone (sign in again) or the network lost is thrown as it is:
     * an error, never "to add next run".
     *
     * Not [patient] (an older app, which tries a refused block again song by song): the first refusal
     * is thrown at once, without waiting, as the Bridge always did.
     */
    fun like(songIds: List<String>, on: Boolean, patient: Boolean = true): Liked {
        val method = if (on) "favorite_song.add" else "favorite_song.remove"
        val done = ArrayList<String>(songIds.size)
        var pause = pauseMs
        var waits = 0
        var waited = 0L
        for ((i, s) in songIds.withIndex()) {
            if (i > 0) Thread.sleep(pause)
            while (true) {
                try {
                    gw(method, jsonObj("SNG_ID" to num(s)))
                    done += s
                    break
                } catch (e: BridgeException) {
                    if (!patient || isFatal(e)) throw e
                    fun left(why: String): Liked {
                        BridgeNet.log("deezer", "favourites: stopped after ${done.size} of ${songIds.size} ($waits waits, ${waited / 1000} s), ${songIds.size - i} left for the next run: ${why.take(160)}")
                        return Liked(done, songIds.subList(i, songIds.size).toList(), why)
                    }
                    if (e !is Limited) {
                        if (done.isEmpty()) throw e
                        return left(e.message ?: "refused")
                    }
                    val wait = e.waitMs ?: (limitWaitMs shl waits)
                    if (waits >= LIMIT_RETRIES || waited + wait > limitBudgetMs) return left("Deezer limited the requests (${e.message})")
                    waits++
                    waited += wait
                    BridgeNet.log("deezer", "favourites: Deezer limited the requests after ${done.size} of ${songIds.size}; waiting ${wait / 1000} s ($waits of $LIMIT_RETRIES)")
                    Thread.sleep(wait)
                    pause = (pause * 2).coerceIn(pauseMs, MAX_PAUSE_MS)
                }
            }
        }
        return Liked(done, emptyList(), null)
    }

    /** A session gone or the network lost: said as an error, whatever was liked before it. */
    private fun isFatal(e: BridgeException): Boolean {
        val m = e.message.orEmpty()
        return e.cause is java.io.IOException || m == EXPIRED || m == "not connected" || m.startsWith("Deezer did not hand out")
    }

    // ---- shapes

    /** A song of the gateway; null for anything else and for the user's own uploads (negative ids, not in the catalogue). */
    private fun song(s: JsonElement?, addedAt: Long? = null): TrackDto? {
        if (s == null || s["__TYPE__"].str?.let { it != "song" } == true) return null
        val id = s["SNG_ID"].str ?: return null
        if (id.startsWith("-") || id == "0") return null
        val base = s["SNG_TITLE"].str ?: return null
        // "Song" + "(Live)": the version is what tells a live take from the studio one.
        val version = s["VERSION"].str?.trim()?.takeIf { it.isNotEmpty() && !base.contains(it, ignoreCase = true) }
        val artists = s["ARTISTS"].arr.mapNotNull { it["ART_NAME"].str }.ifEmpty { listOfNotNull(s["ART_NAME"].str) }
        val explicit = (s["EXPLICIT_TRACK_CONTENT"]["EXPLICIT_LYRICS_STATUS"].num ?: s["EXPLICIT_LYRICS"].num)?.let { it == 1L }
        return TrackDto(
            id = id, title = if (version != null) "$base $version" else base, artists = artists,
            album = s["ALB_TITLE"].str.orEmpty(), durationMs = (s["DURATION"].num ?: 0) * 1000,
            explicit = explicit, addedAt = addedAt ?: s["DATE_ADD"].num?.times(1000),
            year = (s["PHYSICAL_RELEASE_DATE"].str ?: s["DIGITAL_RELEASE_DATE"].str)?.take(4)?.toIntOrNull()?.takeIf { it in 1000..2999 },
            isrc = s["ISRC"].str?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private fun isCatalogSong(s: JsonElement?): Boolean = s["SNG_ID"].str?.let { !it.startsWith("-") } == true

    /** One of the account's own uploads: a negative id, which [song] leaves out. */
    private fun isUpload(s: JsonElement?): Boolean = s["SNG_ID"].str?.startsWith("-") == true

    private fun catalogTrack(t: JsonElement?): TrackDto? {
        if (t["type"].str?.let { it != "track" } == true) return null
        val id = t["id"].str ?: return null
        val title = t["title"].str ?: return null
        val artists = t["contributors"].arr.mapNotNull { it["name"].str }.ifEmpty { listOfNotNull(t["artist"]["name"].str) }
        return TrackDto(
            id = id, title = title, artists = artists, album = t["album"]["title"].str.orEmpty(),
            durationMs = (t["duration"].num ?: 0) * 1000, explicit = t["explicit_lyrics"].bool,
            available = t["readable"].bool, year = t["release_date"].str?.take(4)?.toIntOrNull()?.takeIf { it in 1000..2999 },
            isrc = t["isrc"].str?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    /**
     * A listing where many entries could not be read is a shape the parser no longer understands,
     * not a shorter playlist: handing it over would make a mirror sync remove what it could not read.
     */
    private fun checkReadable(method: String, parsed: Int, broken: Int) {
        if (broken > 10 && broken * 5 > parsed + broken) throw BridgeException("Deezer $method: $broken of ${parsed + broken} tracks could not be read, the answer's shape has changed")
    }

    private fun unexpected(method: String, r: JsonElement?): Nothing =
        throw BridgeException("Deezer $method: nothing readable in the answer (keys ${keys(r)})")

    private fun keys(e: JsonElement?) = (e as? JsonObject)?.keys?.joinToString(",") ?: e?.javaClass?.simpleName ?: "null"

    companion object {
        const val ORIGIN = "https://www.deezer.com"
        const val GW = "https://www.deezer.com/ajax/gw-light.php"
        const val API = "https://api.deezer.com"
        const val LIKED = "__liked__"
        /** What the person reads when the session is gone: no app named, the same text in every build. */
        const val EXPIRED = "the Deezer web session has expired: sign out of Deezer and sign in again"
        /** The chosen Family profile could not be reached: said instead of acting as another profile. */
        const val PROFILE_REFUSED = "Deezer did not switch to the chosen Family profile: choose it again from the account's menu, or try later"
        /**
         * What is kept with the session for Family profiles: the chosen profile's id, the sign-in Deezer
         * handed out for it, the holder's id and name, the family's profiles as last listed, whether
         * the account is a Family one ("1"/"0", unknown until the first look). A new sign-in forgets them.
         */
        const val PROFILE = "familyProfile"
        const val ARL = "familyArl"
        const val HOLDER = "familyHolder"
        const val HOLDER_NAME = "familyHolderName"
        const val PROFILES = "familyProfiles"
        const val FAMILY = "family"
        val FAMILY_KEYS = listOf(PROFILE, ARL, HOLDER, HOLDER_NAME, PROFILES, FAMILY)
        /** The gateway's writes: never sent a second time after a lost answer ([send]). */
        private val WRITES = setOf("playlist.create", "playlist.addSongs", "playlist.deleteSongs", "playlist.update", "playlist.delete", "favorite_song.add", "favorite_song.remove")
        /** Kept with the session, by playlist id: how many of the account's uploads its last listing left out ([listable]). */
        private const val UPLOADS = "uploads:"
        private const val STATUS_PRIVATE = 1
        private const val MAX_PLAYLISTS = 2000
        private const val MAX_LIKED = 10_000
        private const val BATCH = 500
        private const val BATCH_WRITE = 100
        private val JSON = "application/json".toMediaType()
        private val TOKEN_ERRORS = setOf("VALID_TOKEN_REQUIRED", "INVALID_CSRF_TOKEN")
        private val AUTH_ERRORS = setOf("NEED_USER_AUTH_REQUIRED", "USER_AUTH_REQUIRED", "GATEWAY_ERROR_AUTH")
        /** How many times a limit is waited out in one call of likes, all songs together, and for how long at most in all. */
        const val LIMIT_RETRIES = 3
        @Volatile var limitBudgetMs = 90_000L
        private const val MAX_LIMIT_WAIT_S = 120L
        /** After a limit the likes go twice as far apart, up to this. */
        private const val MAX_PAUSE_MS = 2_000L

        /** A gateway error that is Deezer limiting the requests: a quota, "too many requests", a rate limit. */
        fun isLimit(keys: Collection<String>, message: String): Boolean =
            keys.any { k -> k.contains("QUOTA", true) || k.contains("TOO_MANY", true) || k.contains("RATE_LIMIT", true) } ||
                message.contains("too many", true) || message.contains("rate limit", true) || message.contains("quota", true)
        /** The signed-in user of each account (by [WebHost.cacheScope]): one per session, never another's. */
        private val cachedUsers = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, User>>()
        /** Pauses: the public API's quota window, the gap between one-by-one writes (likes). Shortened by the tests. */
        @Volatile var quotaWaitMs = 5_000L
        @Volatile var pauseMs = 250L
        /** The first wait when Deezer limits the likes and names no pause (doubled at each try). Shortened by the tests. */
        @Volatile var limitWaitMs = 10_000L

        /** Forgets the account's cached user and token ([scope]: its host's [WebHost.cacheScope]): after a sign-out, or a sign-in to another account. */
        fun forget(scope: String = "") { cachedUsers.remove(scope) }

        /** The gateway's `error`: an empty array or object when all is well, a map of codes to messages when not. */
        fun errorOf(e: JsonElement?): String? = when (e) {
            null, JsonNull -> null
            is JsonObject -> if (e.isEmpty()) null else e.entries.joinToString("; ") { (k, v) -> "$k: ${v.str ?: v.toString()}" }
            is JsonArray -> if (e.isEmpty()) null else e.joinToString("; ") { it.str ?: it.toString() }
            is JsonPrimitive -> e.str?.takeIf { it.isNotBlank() && it != "false" }
        }

        /** [cookies] with [name] set to [value], replacing what was there. */
        fun withCookie(cookies: String, name: String, value: String): String =
            (cookies.split(';').map { it.trim() }.filter { it.isNotEmpty() && it.substringBefore('=') != name } + "$name=$value").joinToString("; ")

        /** Ids go out as numbers, the way the player sends them. */
        private fun num(id: String): Any = id.toLongOrNull() ?: id

        /** A flag the gateway sends as true, 1 or "1". */
        private fun truthy(e: JsonElement?): Boolean = e.str?.trim()?.lowercase() in setOf("true", "1")

        /** A real sign-in cookie, not an emptied or "deleted" one. */
        private fun validArl(v: String): Boolean = v.length >= 32 && !v.equals("deleted", true)

        /**
         * A playlist's picture from the gateway's PLAYLIST_PICTURE (an image id) and PICTURE_TYPE
         * ("playlist" for its own, "cover" for an album's), on the same image server as the profiles'.
         */
        fun playlistPicture(p: JsonElement?): String? {
            val hash = p["PLAYLIST_PICTURE"].str?.trim()?.takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() } } ?: return null
            val type = p["PICTURE_TYPE"].str?.trim()?.takeIf { it.isNotEmpty() && it.all { c -> c.isLetter() } } ?: "playlist"
            return "https://cdn-images.dzcdn.net/images/$type/$hash/500x500-000000-80-0-0.jpg"
        }

        /** A profile picture's address from the gateway's USER_PICTURE (an image id); null without one. */
        fun picture(hash: String?): String? = hash?.trim()?.takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() } }
            ?.let { "https://cdn-images.dzcdn.net/images/user/$it/100x100-000000-80-0-0.jpg" }

        private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}

/** A number the gateway may send as a number or as a string ("215"). */
private val JsonElement?.num: Long? get() = long ?: str?.trim()?.toLongOrNull()
private val JsonElement?.bool: Boolean? get() = (this as? JsonPrimitive)?.booleanOrNull
