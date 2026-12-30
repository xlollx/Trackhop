package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * NetEase Cloud Music (网易云音乐) with an account, through music.163.com's own web player. There is no
 * public API for a person's playlists; the site's session is its `MUSIC_U` cookie.
 *
 * The addresses, their fields and the envelope the site puts around a signed-in call ([Envelope])
 * come from NeteaseCloudMusicApi and its successor api-enhanced (MIT, Copyright (c) 2013-2022
 * Binaryify; the licence's text is in the NOTICE file). The public reads, and that the envelope is
 * accepted, were tried without an account on 30/12/2026. NOT tried: everything that needs an account,
 * the writes above all. What they send is in [Wire], in one place.
 *
 * NetEase suspends accounts it takes for programs. So: one call at a time, the writes far apart
 * ([writeGapMs]) and in the batches a person makes by ticking songs, and at its first word of risk
 * control ([RISK]) every call of that account stops for a while ([hold]). Nothing here gets around
 * such a check: no other address, device or token is made up, and no check is answered.
 *
 * What is particular to it:
 * - the liked songs are one of the account's playlists (`specialType` 5), read and written as such;
 * - a playlist holds a song once: one it already has makes it refuse the whole batch (502);
 * - it puts new songs at the top. Trackhop's playlists grow at the end, so [add] sets the order once
 *   after its songs, never in the liked songs, where the newest first is what a person expects.
 *
 * No Android here: the server build compiles this file as it is (server/build.gradle).
 */
class NeteaseWebClient(private val host: WebHost) {

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).addInterceptor(BrowserHeaders { host.identity }).withHook().build()

    // ---- one call

    private fun cookies(): String = host.cookies()?.takeIf { signedIn(it) } ?: throw BridgeException("not connected")

    /** A signed-in call of the site, in its envelope. A [write] is sent once only: it may have arrived when its answer is lost. */
    private fun call(path: String, body: JsonObject, write: Boolean = false, allowed: Set<Long> = emptySet()): JsonElement {
        val cookies = cookies()
        val csrf = WebHost.cookieValue(cookies, CSRF_COOKIE).orEmpty()
        val sealed = Envelope.seal(JsonObject(body + ("csrf_token" to JsonPrimitive(csrf))).toString())
        val req = Request.Builder().url("$SITE/weapi/$path?csrf_token=$csrf")
            .post(FormBody.Builder().add("params", sealed.params).add("encSecKey", sealed.key).build())
            .header("Cookie", cookies)
        return answer(path, req, write, allowed)
    }

    /** A public read, the way the site's older pages make it: no envelope and no account, so a search is never the account's doing. */
    private fun open(path: String, form: List<Pair<String, String>>): JsonElement =
        answer(path, Request.Builder().url("$SITE/api/$path").post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()), write = false)

    private fun answer(path: String, b: Request.Builder, write: Boolean, allowed: Set<Long> = emptySet()): JsonElement {
        stopIfHeld()
        val req = b.header("User-Agent", host.userAgent).header("Referer", "$SITE/").header("Origin", SITE).header("Accept", "application/json, text/plain, */*").build()
        val (status, text) = send(req, write)
        val j = runCatching { parseJson(text) }.getOrNull() as? JsonObject
        val code = j["code"].num ?: status.toLong()
        if (code == 200L && j != null || code in allowed) return j ?: JsonObject(emptyMap())
        if (code in RISK || status in RISK_STATUS) {
            held[scope()] = System.currentTimeMillis() + holdMs
            BridgeNet.log("netease", "$path: refused with $code, NetEase's risk control: no call of this account for ${holdMs / 60_000} minutes")
            throw BridgeException("$SLOW ($code)")
        }
        if (code == 301L) throw BridgeException(EXPIRED)
        BridgeNet.log("netease", "$path: refused with $code")
        throw Refused(code, "NetEase Cloud Music " + when (code) {
            401L -> "does not let this account open or change it (401)"
            404L -> "no longer has it (404)"
            else -> "answered $code" + (j["message"].str ?: j["msg"].str)?.trim()?.takeIf { it.isNotEmpty() }?.let { ": ${it.take(120)}" }.orEmpty()
        })
    }

    /** What NetEase refused, with its [code]. */
    class Refused(val code: Long, message: String) : BridgeException(message)

    private fun send(req: Request, write: Boolean): Pair<Int, String> {
        var attempt = 0
        while (true) {
            try {
                pace(write)
                return http.newCall(if (write) req.once() else req).execute().use { it.code to it.body?.string().orEmpty() }
            } catch (e: java.io.IOException) {
                if (write || attempt >= 1) throw BridgeException("NetEase Cloud Music unreachable: ${NetWords.of(e)}", e)
                Thread.sleep(retryWaitMs)
                attempt++
            }
        }
    }

    private fun scope() = host.cacheScope

    private fun stopIfHeld() {
        val left = (held[scope()] ?: return) - System.currentTimeMillis()
        if (left <= 0) held.remove(scope()) else throw BridgeException(SLOW)
    }

    // ---- the account

    /** Checks the session and names the account; the site answers a visitor too, with no profile. */
    fun probe(): String {
        val j = call("nuser/account/get", JsonObject(emptyMap()))
        val uid = (j["profile"]["userId"].num ?: j["account"]["id"].num)?.takeIf { j["profile"] is JsonObject } ?: throw BridgeException(EXPIRED)
        host.put(UID, uid.toString())
        return j["profile"]["nickname"].str?.trim()?.takeIf { it.isNotEmpty() } ?: host.account() ?: "NetEase Cloud Music"
    }

    private fun uid(): String = host.get(UID) ?: run { probe(); host.get(UID) } ?: throw BridgeException("NetEase Cloud Music did not say which account this is")

    // ---- reading

    /** The account's playlists, its own and the ones it follows; the liked songs are not among them ([liked]). */
    fun playlists(): List<PlaylistDto> {
        val uid = uid()
        val out = LinkedHashMap<String, PlaylistDto>()
        var offset = 0
        while (offset < MAX_LISTED) {
            val j = call("user/playlist", Wire.playlists(uid, offset))
            val page = j["playlist"].arr
            for (p in page) {
                val id = p["id"].num?.toString() ?: continue
                if (p["specialType"].num == LIKED_TYPE && p["creator"]["userId"].num?.toString() == uid) { host.put(LIKED_ID, id); continue }
                out.putIfAbsent(id, playlist(p, uid) ?: continue)
            }
            offset += page.size
            if (page.isEmpty() || j["more"].bool != true) break
        }
        return out.values.toList()
    }

    private fun likedId(): String = host.get(LIKED_ID) ?: run { playlists(); host.get(LIKED_ID) } ?: throw BridgeException("NetEase Cloud Music did not list this account's liked songs")

    private fun real(playlistId: String) = if (playlistId == LIKED) likedId() else playlistId

    private class Entry(val id: String, val at: Long?)

    /** Every song of the playlist by its number, in its order: the site always lists them all, the songs' own data only for a few. */
    private fun entries(playlistId: String): List<Entry> {
        val p = call("v6/playlist/detail", Wire.detail(real(playlistId)))["playlist"] as? JsonObject ?: throw BridgeException("NetEase Cloud Music: the playlist's answer has changed; Trackhop needs an update")
        val all = p["trackIds"].arr.mapNotNull { t -> t["id"].num?.let { Entry(it.toString(), t["at"].num?.takeIf { at -> at > 0 }) } }
        val counted = p["trackCount"].num?.toInt() ?: 0
        // A list cut short read as the whole would make a sync take the missing songs for removed.
        if (ListingEnd.short(counted, all.size)) throw BridgeException("NetEase Cloud Music: only ${all.size} of the playlist's $counted songs were answered")
        return all
    }

    /** The songs of a playlist, or of the liked songs ([LIKED]). */
    fun tracks(playlistId: String): List<TrackDto> {
        val entries = entries(playlistId)
        val songs = HashMap<String, TrackDto>()
        entries.map { it.id }.distinct().chunked(DETAIL_BATCH).forEach { ids ->
            call("v3/song/detail", Wire.songs(ids))["songs"].arr.mapNotNull { song(it) }.forEach { songs[it.id] = it }
        }
        val out = entries.mapNotNull { e -> songs[e.id]?.copy(addedAt = e.at) }
        if (out.size < entries.size) {
            BridgeNet.log("netease", "playlist: ${entries.size - out.size} of ${entries.size} songs have no data any more")
            if (ListingEnd.short(entries.size, out.size)) throw BridgeException("NetEase Cloud Music: only ${out.size} of the playlist's ${entries.size} songs were described")
        }
        return out
    }

    fun liked(): List<TrackDto> = tracks(LIKED)

    /** The saved albums ([artists] false) or the followed artists, whole. */
    fun library(artists: Boolean): List<TrackDto> {
        val out = LinkedHashMap<String, TrackDto>()
        var offset = 0
        var total: Int? = null
        while (offset < MAX_LISTED) {
            val j = call(if (artists) "artist/sublist" else "album/sublist", Wire.page(offset))
            val page = j["data"].arr
            j["count"].num?.let { total = it.toInt() }
            page.mapNotNull { if (artists) artist(it) else album(it) }.forEach { out.putIfAbsent(it.id, it) }
            offset += page.size
            if (page.isEmpty() || j["hasMore"].bool != true) break
        }
        total?.let { if (ListingEnd.short(it, offset)) throw BridgeException("NetEase Cloud Music: only $offset of the $it ${if (artists) "artists" else "albums"} were answered") }
        return out.values.toList()
    }

    /** The catalogue for [query]: songs, albums ("album") or artists ("artist"). Without the account. */
    fun search(query: String, kind: String? = null): List<TrackDto> {
        if (query.isBlank()) return emptyList()
        val r = open("cloudsearch/pc", Wire.search(query, when (kind) { "album" -> 10; "artist" -> 100; else -> 1 }))["result"]
        return when (kind) {
            "album" -> r["albums"].arr.mapNotNull { album(it) }
            "artist" -> r["artists"].arr.mapNotNull { artist(it) }
            else -> r["songs"].arr.mapNotNull { song(it) }
        }.distinctBy { it.id }
    }

    // ---- writing

    /** A new playlist, private unless [public]; its [description] is a second write, and only a wish. */
    fun create(name: String, description: String = "", public: Boolean = false): PlaylistDto {
        val j = call("playlist/create", Wire.create(name, public), write = true)
        val id = (j["id"].num ?: j["playlist"]["id"].num)?.toString() ?: throw BridgeException("NetEase Cloud Music created the playlist but did not say which it is")
        if (description.isNotBlank()) try {
            call("playlist/desc/update", Wire.describe(id, description), write = true)
        } catch (e: BridgeException) {
            BridgeNet.log("netease", "the new playlist has no description: ${e.message}")
        }
        return PlaylistDto(id = id, name = j["playlist"]["name"].str?.takeIf { it.isNotBlank() } ?: name, count = 0, description = description)
    }

    /** What an addition came to: the songs the playlist [had] already, and the ones NetEase said yes to and does not list ([missing]). */
    class Added(val had: List<String>, val missing: List<String>)

    /**
     * Adds [songIds] at the end of the playlist, in their order (see the head of this file); in the
     * liked songs they go where NetEase puts them. Songs already there are left out beforehand: one
     * of them would make it refuse the rest.
     */
    fun add(playlistId: String, songIds: List<String>): Added {
        val wanted = songIds.distinct()
        val before = entries(playlistId).map { it.id }
        val had = before.toSet().let { b -> wanted.filterTo(LinkedHashSet()) { it in b } }
        val fresh = wanted.filter { it !in had }
        if (fresh.isEmpty()) return Added(had.toList(), emptyList())
        val pid = real(playlistId)
        fresh.chunked(WRITE_BATCH).forEach { had += addBatch(pid, it) }
        val after = entries(playlistId).map { it.id }
        val there = after.toSet()
        if (playlistId != LIKED) {
            val order = before.filter { it in there } + fresh.filter { it in there && it !in before }
            if (order != after && order.size == after.size) try {
                setOrder(pid, order)
            } catch (e: Refused) {
                // The songs are in: their place is not worth failing the addition for.
                BridgeNet.log("netease", "the new songs stay where NetEase put them: ${e.message}")
            }
        }
        val missing = fresh.filter { it !in there }
        if (missing.isNotEmpty()) BridgeNet.log("netease", "${missing.size} of ${fresh.size} songs were accepted and are not in the playlist")
        return Added(had.toList(), missing)
    }

    /** One batch; the ones NetEase says are there already (it refuses a whole batch for one of them, so the batch is halved until it is alone). */
    private fun addBatch(pid: String, ids: List<String>): List<String> {
        val code = manipulate(pid, "add", ids)["code"].num
        if (code != ALREADY_IN) return emptyList()
        if (ids.size == 1) return ids
        return ids.chunked((ids.size + 1) / 2).flatMap { addBatch(pid, it) }
    }

    fun remove(playlistId: String, songIds: List<String>) {
        val pid = real(playlistId)
        songIds.distinct().chunked(WRITE_BATCH).forEach { manipulate(pid, "del", it) }
    }

    /**
     * Puts [ordered] in that order. The whole list is what the site sends for it, so it is read just
     * before: a song not in [ordered] keeps its place, one no longer there is not sent.
     */
    fun reorder(playlistId: String, ordered: List<String>) {
        val now = entries(playlistId).map { it.id }
        val there = now.toSet()
        val next = ordered.distinct().filter { it in there }
        val moved = next.toSet()
        val it = next.iterator()
        val order = now.map { id -> if (id in moved) it.next() else id }
        if (order != now) setOrder(real(playlistId), order)
    }

    private fun setOrder(pid: String, ids: List<String>) { manipulate(pid, "update", ids) }

    /** The site's one call for a playlist's songs. NetEase now and then refuses a batch with 512 and takes it with its songs named twice (as api-enhanced does): sent so, once. */
    private fun manipulate(pid: String, op: String, ids: List<String>): JsonElement {
        val allowed = if (op == "add") setOf(ALREADY_IN) else emptySet()
        return try {
            call(MANIPULATE, Wire.songsOf(pid, op, ids), write = true, allowed = allowed)
        } catch (e: Refused) {
            if (e.code != 512L || op == "update") throw e
            call(MANIPULATE, Wire.songsOf(pid, op, ids + ids), write = true, allowed = allowed)
        }
    }

    /** Saves albums or follows artists ([on]), or the opposite, one by one as the site does. */
    fun keep(ids: List<String>, artists: Boolean, on: Boolean) = ids.distinct().forEach { id ->
        call((if (artists) "artist/" else "album/") + if (on) "sub" else "unsub", if (artists) Wire.artist(id) else Wire.album(id), write = true)
    }

    fun rename(playlistId: String, name: String) { call("playlist/update/name", Wire.rename(playlistId, name), write = true) }

    fun delete(playlistId: String) { call("playlist/remove", Wire.delete(playlistId), write = true) }

    /** What each call carries, in the site's own field names. */
    object Wire {
        fun playlists(uid: String, offset: Int) = buildJsonObject { put("uid", uid); put("limit", LIST_PAGE); put("offset", offset); put("includeVideo", true) }
        fun detail(id: String) = buildJsonObject { put("id", id); put("n", 0); put("s", 0) }
        fun songs(ids: List<String>) = buildJsonObject { put("c", ids.joinToString(",", "[", "]") { """{"id":$it}""" }) }
        fun page(offset: Int) = buildJsonObject { put("limit", LIST_PAGE); put("offset", offset); put("total", true) }
        fun search(query: String, type: Int) = listOf("s" to query, "type" to "$type", "limit" to "20", "offset" to "0")
        /** 10 is the site's private playlist, 0 one anybody can open. */
        fun create(name: String, public: Boolean) = buildJsonObject { put("name", name); put("privacy", if (public) "0" else "10"); put("type", "NORMAL") }
        fun describe(id: String, text: String) = buildJsonObject { put("id", id); put("desc", text) }
        fun rename(id: String, name: String) = buildJsonObject { put("id", id); put("name", name) }
        fun delete(id: String) = buildJsonObject { put("ids", "[$id]") }
        /** [op]: "add", "del", or "update" for the whole list in a new order. */
        fun songsOf(pid: String, op: String, ids: List<String>) = buildJsonObject {
            put("op", op); put("pid", pid); put("trackIds", ids.joinToString(",", "[", "]") { "\"$it\"" }); put("imme", "true")
        }
        fun album(id: String) = buildJsonObject { put("id", id) }
        fun artist(id: String) = buildJsonObject { put("artistId", id); put("artistIds", "[$id]") }
    }

    /**
     * How the site wraps what a signed-in page sends: the JSON encrypted twice with AES (a fixed key,
     * then one made for the call), and the call's key encrypted for the site with its public RSA key.
     * Not a protection of the account: every visitor's page does it, with these same values. Ported
     * from NeteaseCloudMusicApi's util/crypto.js (MIT, Copyright (c) 2013-2022 Binaryify).
     */
    object Envelope {
        class Sealed(val params: String, val key: String)

        private const val FIXED = "0CoJUm6Qyw8W8jud"
        private const val IV = "0102030405060708"
        private const val LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private val EXPONENT = BigInteger.valueOf(65537)
        private val MODULUS = BigInteger(
            "e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ec" +
                "bda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7", 16,
        )
        private val rng = SecureRandom()

        /** A key for one call; the tests put a known one here, to read what was sent. */
        @Volatile internal var newKey: () -> String = ::random
        internal fun random(): String = buildString { repeat(16) { append(LETTERS[rng.nextInt(LETTERS.length)]) } }

        fun seal(json: String, own: String = newKey()): Sealed {
            val key = BigInteger(1, own.reversed().toByteArray(Charsets.US_ASCII)).modPow(EXPONENT, MODULUS).toString(16).padStart(256, '0')
            return Sealed(aes(aes(json, FIXED), own), key)
        }

        private fun aes(text: String, key: String): String {
            val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.US_ASCII), "AES"), IvParameterSpec(IV.toByteArray(Charsets.US_ASCII)))
            return Base64.getEncoder().encodeToString(c.doFinal(text.toByteArray(Charsets.UTF_8)))
        }
    }

    companion object {
        const val SITE = "https://music.163.com"
        /** The site opens its sign-in window (a code to scan, the phone number, an e-mail) over this page. */
        const val LOGIN_URL = "https://music.163.com/#/login"
        /** The cookie that is the session, and the one whose value goes with every call. */
        const val SESSION_COOKIE = "MUSIC_U"
        const val CSRF_COOKIE = "__csrf"
        /** The liked songs as Trackhop names them to the connectors. */
        const val LIKED = "__liked__"
        /** Kept with the session: the account's number, and that of its liked songs' playlist. */
        const val UID = "uid"
        const val LIKED_ID = "likedId"
        const val EXPIRED = "the NetEase Cloud Music session has ended: sign in again"
        const val SLOW = "NetEase Cloud Music asks this account to slow down (too many requests): Trackhop makes no more calls for half an hour. Open its app or site: it may ask you to confirm that it is you"

        /** Between two reads, and between two writes: a person's pace, not a program's. */
        @Volatile internal var gapMs = 600L
        @Volatile internal var writeGapMs = 4_000L
        @Volatile internal var retryWaitMs = 2_000L
        @Volatile internal var holdMs = 30 * 60_000L
        private val paceLock = Any()
        private var lastCall = 0L
        private var lastWrite = 0L

        private fun pace(write: Boolean) = synchronized(paceLock) {
            val due = maxOf(lastCall + gapMs, if (write) lastWrite + writeGapMs else 0L)
            val wait = due - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastCall = System.currentTimeMillis()
            if (write) lastWrite = lastCall
        }

        /** Until when each account makes no call, after NetEase's risk control spoke. */
        private val held = ConcurrentHashMap<String, Long>()
        internal fun release() = held.clear()

        private const val MANIPULATE = "playlist/manipulate/tracks"
        private const val LIST_PAGE = 100
        private const val MAX_LISTED = 5_000
        private const val DETAIL_BATCH = 500
        private const val WRITE_BATCH = 50
        private const val LIKED_TYPE = 5L
        private const val ALREADY_IN = 502L
        /** The site's codes for "too often", "this looks like a program" and "a check is needed first". */
        private val RISK = setOf(405L, 406L, 429L, 460L, 462L, -405L, -447L, -460L, -462L, 8821L, 50000005L)
        private val RISK_STATUS = setOf(403, 429)

        /** Signed in: the session cookie is there (a visitor's page has others). */
        fun signedIn(cookies: String?): Boolean = WebHost.cookieValue(cookies, SESSION_COOKIE) != null

        /** The session in a text copied from a browser (its cookies, a request copied as cURL, or the cookie's value alone), as a `Cookie` header. */
        fun sessionIn(text: String): String? {
            val t = text.trim()
            fun value(name: String) = Regex("""(?:^|[^A-Za-z0-9_])$name\s*[=:\t]\s*"?([A-Za-z0-9%._~+/-]+)""").find(t)?.groupValues?.get(1)
            val session = value(SESSION_COOKIE) ?: t.takeIf { Regex("[A-Za-z0-9%._-]{80,}").matches(it) } ?: return null
            return listOfNotNull("$SESSION_COOKIE=$session", value(CSRF_COOKIE)?.let { "$CSRF_COOKIE=$it" }).joinToString("; ")
        }

        fun playlist(p: JsonElement?, uid: String): PlaylistDto? {
            val id = p["id"].num?.toString() ?: return null
            return PlaylistDto(
                id = id, name = p["name"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null, count = p["trackCount"].num?.toInt() ?: -1,
                owned = p["creator"]["userId"].num?.toString() == uid, description = p["description"].str.orEmpty(), image = picture(p["coverImgUrl"].str),
            )
        }

        /** NetEase names its pictures with http; the same address answers with https. */
        private fun picture(url: String?): String? = url?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://") }

        private fun names(j: JsonElement?): List<String> = j.arr.mapNotNull { it["name"].str?.trim()?.takeIf { n -> n.isNotEmpty() } }

        private fun year(ms: Long?): Int? = ms?.takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).year }

        /** A song as the playlists, the songs' own data and the search all give it (`ar`, `al`, `dt`). */
        fun song(j: JsonElement?): TrackDto? {
            val id = j["id"].num?.toString() ?: return null
            return TrackDto(
                id = id, title = j["name"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null, artists = names(j["ar"]),
                album = j["al"]["name"].str?.trim().orEmpty(), durationMs = j["dt"].num ?: 0, uri = "$SITE/song?id=$id", year = year(j["publishTime"].num),
                // The site marks explicit songs with this bit.
                explicit = j["mark"].num?.let { it and 0x100000L != 0L },
                // Set when the song is no longer licensed: listed, greyed out (as the public links read it).
                available = if (j["noCopyrightRcmd"] is JsonObject) false else null,
            )
        }

        fun album(j: JsonElement?): TrackDto? {
            val id = j["id"].num?.toString() ?: return null
            return TrackDto(
                id = id, title = j["name"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null,
                artists = names(j["artists"]).ifEmpty { listOfNotNull(j["artist"]["name"].str?.trim()?.takeIf { it.isNotEmpty() }) },
                kind = "album", uri = "$SITE/album?id=$id", year = year(j["publishTime"].num), addedAt = j["subTime"].num?.takeIf { it > 0 },
            )
        }

        fun artist(j: JsonElement?): TrackDto? {
            val id = j["id"].num?.toString() ?: return null
            val name = j["name"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return TrackDto(id = id, title = name, artists = listOf(name), kind = "artist", uri = "$SITE/artist?id=$id")
        }
    }
}

private val JsonElement?.num: Long? get() = long ?: str?.trim()?.toLongOrNull()
private val JsonElement?.bool: Boolean? get() = (this as? JsonPrimitive)?.booleanOrNull
