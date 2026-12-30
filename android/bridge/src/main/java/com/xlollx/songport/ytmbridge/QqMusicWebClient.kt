package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * QQ Music (QQ音乐) with an account, through y.qq.com's own web player. There is no public API for a
 * person's playlists; the site's session is the account's number and its music key, in the cookies.
 *
 * One address takes every call ([API]), each named by a module and a method. The site also has a
 * signed address for some of them: the signature is made by a script the site keeps closed, and
 * Trackhop does not imitate it, so everything here goes unsigned. The public reads, the songs' data
 * and the site's suggestions were tried without an account on 30/12/2026. NOT tried: what needs an
 * account. If QQ Music takes the changes only with its signature, the reading works and every
 * change ends with [NOT_TAKEN]: each one is read back, never believed ([confirm]).
 *
 * What is particular to it:
 * - a playlist has two numbers: the public one (`tid`), which reads it and is its id here, and its
 *   place in the account (`dirId`), which the changes want; the liked songs are place 201;
 * - a page of a playlist holds 30 songs, whatever is asked;
 * - the session lasts some days. Nothing here renews it: the user signs in again.
 *
 * No Android here: the server build compiles this file as it is (server/build.gradle).
 */
class QqMusicWebClient(private val host: WebHost) {

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).addInterceptor(BrowserHeaders { host.identity }).withHook().build()

    // ---- one call

    private fun cookies(): String = host.cookies()?.takeIf { signedIn(it) } ?: throw BridgeException("not connected")

    /** One call of the site for the account, or as a visitor ([account] false). A [write] is sent once only: it may have arrived when its answer is lost. */
    private fun call(module: String, method: String, param: JsonObject, write: Boolean = false, account: Boolean = true): JsonElement? {
        val cookies = if (account) cookies() else null
        val body = buildJsonObject {
            put("comm", comm(cookies))
            putJsonObject("req_0") { put("module", module); put("method", method); put("param", param) }
        }
        val req = Request.Builder().url(API).post(body.toString().toRequestBody(JSON))
            .header("User-Agent", host.userAgent).header("Referer", "$SITE/").header("Origin", SITE).header("Accept", "application/json")
            .apply { cookies?.let { header("Cookie", it) } }.build()
        val j = send(req, write) as? JsonObject ?: throw BridgeException("QQ Music's answer has changed; Trackhop needs an update")
        val code = j["req_0"]["code"].num ?: j["code"].num ?: -1
        when {
            code == 0L -> return j["req_0"]["data"]
            code in SIGNED_OUT -> throw BridgeException(EXPIRED)
        }
        BridgeNet.log("qqmusic", "$module/$method: refused with $code")
        throw Refused(code, if (code == SAME_NAME) "QQ Music already has a playlist of yours with that name" else "QQ Music answered $code")
    }

    /** What QQ Music refused, with its [code]. */
    class Refused(val code: Long, message: String) : BridgeException(message)

    private fun send(req: Request, write: Boolean): JsonElement? {
        var attempt = 0
        while (true) {
            try {
                pace(write)
                return http.newCall(if (write) req.once() else req).execute().use { r ->
                    if (r.code == 429) throw BridgeException("QQ Music: too many requests, try again later (429)")
                    if (!r.isSuccessful) throw BridgeException("QQ Music: HTTP ${r.code}")
                    runCatching { parseJson(r.body?.string().orEmpty()) }.getOrNull()
                }
            } catch (e: java.io.IOException) {
                if (write || attempt >= 1) throw BridgeException("QQ Music unreachable: ${NetWords.of(e)}", e)
                Thread.sleep(retryWaitMs)
                attempt++
            }
        }
    }

    // ---- reading

    /** A playlist of the account with both its numbers. */
    private class Own(val tid: String, val dirId: Long, val dto: PlaylistDto)

    private fun own(): List<Own> {
        val d = call("music.musicasset.PlaylistBaseRead", "GetPlaylistByUin", buildJsonObject { put("uin", uin(cookies())) })
        val rows = d["v_playlist"].arr
        // A list cut short, taken for the whole, would make a sync believe playlists were deleted.
        if (d["bFinish"].no || ListingEnd.short(d["total"].num?.toInt() ?: 0, rows.size)) throw BridgeException("QQ Music did not answer with all of the account's playlists")
        return rows.mapNotNull { own(it) }
    }

    /** Checks the session and names the account; its number where QQ Music says no name. */
    fun probe(): String {
        own()
        val name = try {
            call("music.UserInfo.userInfoServer", "GetLoginUserInfo", JsonObject(emptyMap()))["info"]["nick"].str?.trim()
        } catch (e: BridgeException) {
            null
        }
        return name?.takeIf { it.isNotEmpty() } ?: host.account() ?: uin(cookies())
    }

    /** The account's own playlists; the liked songs are not among them ([LIKED]). */
    fun playlists(): List<PlaylistDto> = own().filter { it.dirId != LIKED_DIR }.map { it.dto }

    private fun find(playlistId: String): Own = own().let { all -> if (playlistId == LIKED) all.find { it.dirId == LIKED_DIR } else all.find { it.tid == playlistId } }
        ?: throw BridgeException(if (playlistId == LIKED) "QQ Music did not list this account's liked songs" else "QQ Music no longer has this playlist among the account's own")

    private class Song(val dto: TrackDto, val type: Long)

    private fun songs(tid: String): List<Song> {
        val out = ArrayList<Song>()
        var begin = 0
        var total: Int
        do {
            val d = call("music.srfDissInfo.aiDissInfo", "uniform_get_Dissinfo", buildJsonObject { put("disstid", tid.toLong()); put("song_begin", begin); put("song_num", PAGE); put("onlysong", 0) })
            val rows = d["songlist"].arr
            total = d["total_song_num"].num?.toInt() ?: d["dirinfo"]["songnum"].num?.toInt() ?: throw BridgeException("QQ Music's answer has changed; Trackhop needs an update")
            rows.mapNotNullTo(out) { r -> song(r)?.let { Song(it, r["type"].num ?: 0) } }
            begin += rows.size
        } while (rows.isNotEmpty() && begin < total && begin < MAX_TRACKS)
        if (ListingEnd.short(minOf(total, MAX_TRACKS), begin)) throw BridgeException("QQ Music: only $begin of the playlist's $total songs were answered")
        return out
    }

    /** The songs of a playlist (its public number), or of the liked songs ([LIKED]). */
    fun tracks(playlistId: String): List<TrackDto> = songs(if (playlistId == LIKED) find(LIKED).tid else playlistId).map { it.dto }

    /**
     * The catalogue for [query]. The site answers a search it does not want to serve with an empty
     * list and no error; then the suggestions of its search box, which every visitor gets, and
     * those songs' own data.
     */
    fun search(query: String): List<TrackDto> {
        if (query.isBlank()) return emptyList()
        val found = try {
            call("music.search.SearchCgiService", "DoSearchForQQMusicDesktop", buildJsonObject { put("query", query); put("search_type", 0); put("num_per_page", 20); put("page_num", 1) })["body"]["song"]["list"].arr
        } catch (e: Refused) {
            BridgeNet.log("qqmusic", "search refused, the search box's suggestions are read: ${e.message}")
            emptyList()
        }
        return (if (found.isNotEmpty()) found.mapNotNull { song(it) } else suggested(query)).distinctBy { it.id }
    }

    private fun suggested(query: String): List<TrackDto> {
        val url = SUGGESTIONS.toHttpUrl().newBuilder().addQueryParameter("key", query).addQueryParameter("format", "json").addQueryParameter("inCharset", "utf8").addQueryParameter("outCharset", "utf-8").build()
        val ids = send(Request.Builder().url(url).header("User-Agent", host.userAgent).header("Referer", "$SITE/").build(), write = false)["data"]["song"]["itemlist"].arr.mapNotNull { it["id"].num }
        if (ids.isEmpty()) return emptyList()
        return call("music.trackInfo.UniformRuleCtrl", "CgiGetTrackInfo", buildJsonObject { put("ids", array(ids)); put("types", array(ids.map { 0L })) }, account = false)["tracks"].arr.mapNotNull { song(it) }
    }

    // ---- writing

    fun create(name: String): PlaylistDto {
        val r = call("music.musicasset.PlaylistBaseWrite", "AddPlaylist", buildJsonObject { put("bFmtUtf8", true); put("dirName", name) }, write = true)["result"]
        val dir = r["dirId"].num
        // The answer names the playlist's place; its public number is in the account's list, where it must be anyway.
        val made = own().find { if (dir != null) it.dirId == dir else it.dto.name == name } ?: throw BridgeException(NOT_TAKEN)
        return made.dto.copy(name = name)
    }

    fun delete(playlistId: String) {
        call("music.musicasset.PlaylistBaseWrite", "DelPlaylist", buildJsonObject { put("dirId", find(playlistId).dirId) }, write = true)
        if (own().any { it.tid == playlistId }) throw BridgeException(NOT_TAKEN)
    }

    /** What an addition came to: the songs the playlist [had] already, and the ones QQ Music said yes to and does not list ([missing]). */
    class Added(val had: List<String>, val missing: List<String>)

    /** Adds [songIds], in their order, in the playlist or in the liked songs. Songs already there are left out: QQ Music keeps one of each. */
    fun add(playlistId: String, songIds: List<String>): Added {
        val p = find(playlistId)
        val before = songs(p.tid).mapTo(HashSet()) { it.dto.id }
        val (had, fresh) = songIds.distinct().partition { it in before }
        if (fresh.isEmpty()) return Added(had, emptyList())
        change("AddSonglist", p, fresh.map { it to 0L })
        val after = songs(p.tid).mapTo(HashSet()) { it.dto.id }
        return Added(had, confirm(fresh, fresh.filter { it !in after }))
    }

    /** Removes [songIds]; answers the ones QQ Music still lists. */
    fun remove(playlistId: String, songIds: List<String>): List<String> {
        val p = find(playlistId)
        val gone = songIds.toSet()
        val there = songs(p.tid).filter { it.dto.id in gone }.distinctBy { it.dto.id }
        if (there.isEmpty()) return emptyList()
        change("DelSonglist", p, there.map { it.dto.id to it.type })
        val after = songs(p.tid).mapTo(HashSet()) { it.dto.id }
        return confirm(there.map { it.dto.id }, there.map { it.dto.id }.filter { it in after })
    }

    private fun change(method: String, p: Own, songs: List<Pair<String, Long>>) = songs.chunked(WRITE_BATCH).forEach { batch ->
        call("music.musicasset.PlaylistDetailWrite", method, buildJsonObject {
            put("dirId", p.dirId)
            put("v_songInfo", buildJsonArray { batch.forEach { (id, type) -> add(buildJsonObject { put("songType", type); put("songId", id.toLong()) }) } })
        }, write = true)
    }

    /** [undone] of [asked]; none of them done is QQ Music not taking the change at all, whatever its answer said. */
    private fun confirm(asked: List<String>, undone: List<String>): List<String> {
        if (undone.isNotEmpty()) BridgeNet.log("qqmusic", "${undone.size} of ${asked.size} songs changed only in QQ Music's answer")
        if (undone.size == asked.size && asked.size > 1) throw BridgeException(NOT_TAKEN)
        return undone
    }

    companion object {
        const val SITE = "https://y.qq.com"
        /** The site's home: its "登录" opens the sign-in (a code to scan, or the QQ account) over the page. */
        const val LOGIN_URL = "https://y.qq.com/"
        private const val API = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val SUGGESTIONS = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        /** The liked songs as Trackhop names them to the connectors. */
        const val LIKED = "__liked__"
        const val EXPIRED = "the QQ Music session has ended: sign in again"
        const val NOT_TAKEN = "QQ Music answered yes and changed nothing: it may take changes only from its own app and site. Reading works. Please tell us with Report a problem"

        @Volatile internal var gapMs = 400L
        @Volatile internal var writeGapMs = 1_500L
        @Volatile internal var retryWaitMs = 2_000L
        private val paceLock = Any()
        private var lastCall = 0L

        private fun pace(write: Boolean) = synchronized(paceLock) {
            val wait = lastCall + (if (write) writeGapMs else gapMs) - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastCall = System.currentTimeMillis()
        }

        private const val LIKED_DIR = 201L
        private const val PAGE = 30
        private const val MAX_TRACKS = 10_000
        private const val WRITE_BATCH = 50
        /** The site's codes for a call without a session, or with one it no longer takes. */
        private val SIGNED_OUT = setOf(1000L, 2001L, 80030L)
        private const val SAME_NAME = 80081L

        /** The account's music key: the QQ sign-in and the WeChat one keep it under either name. */
        val KEY_COOKIES = listOf("qm_keyst", "qqmusic_key")
        /** The account's number, as the site writes it ("o0123" is 123); WeChat's is `wxuin`. */
        val UIN_COOKIES = listOf("uin", "wxuin", "p_uin")
        const val LOGIN_TYPE = "tmeLoginType"

        private fun key(cookies: String?): String? = KEY_COOKIES.firstNotNullOfOrNull { WebHost.cookieValue(cookies, it) }
        private fun number(text: String): String? = text.trim().trimStart('o').trimStart('0').takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        internal fun uin(cookies: String?): String = UIN_COOKIES.firstNotNullOfOrNull { n -> WebHost.cookieValue(cookies, n)?.let { number(it) } } ?: throw BridgeException(EXPIRED)

        /** Signed in: the music key and the account's number are both there. */
        fun signedIn(cookies: String?): Boolean = key(cookies) != null && UIN_COOKIES.any { n -> WebHost.cookieValue(cookies, n)?.let { number(it) } != null }

        /** The number the site's pages make of the key and send with it. */
        internal fun gtk(key: String): Long = key.fold(5381L) { h, c -> (h + (h shl 5) + c.code) and 0xffffffffL } and 0x7fffffffL

        /** Who is calling: the site's own page (`ct` 24, `yqq.json`), for the account of [cookies] or for nobody. */
        private fun comm(cookies: String?): JsonObject = buildJsonObject {
            put("ct", 24); put("cv", 0); put("format", "json"); put("inCharset", "utf-8"); put("outCharset", "utf-8"); put("platform", "yqq.json"); put("needNewCode", 1)
            val key = key(cookies)
            put("uin", if (key != null) uin(cookies) else "0")
            if (key != null) {
                put("g_tk", gtk(key)); put("authst", key)
                WebHost.cookieValue(cookies, LOGIN_TYPE)?.toLongOrNull()?.let { put("tmeLoginType", it) }
            }
        }

        private fun array(n: List<Long>) = JsonArray(n.map { JsonPrimitive(it) })

        /** The session in a text copied from a browser (its cookies, or a request copied as cURL), as a `Cookie` header with only what the calls need. */
        fun sessionIn(text: String): String? {
            fun value(name: String) = Regex("""(?:^|[^A-Za-z0-9_])$name\s*[=:\t]\s*"?([A-Za-z0-9%._~+/-]+)""").find(text)?.groupValues?.get(1)
            val kept = (KEY_COOKIES + UIN_COOKIES + LOGIN_TYPE).mapNotNull { n -> value(n)?.let { "$n=$it" } }.joinToString("; ")
            return kept.takeIf { signedIn(it) }
        }

        private fun own(j: JsonElement?): Own? {
            val tid = j["tid"].num?.takeIf { it > 0 }?.toString() ?: return null
            val name = j["dirName"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return Own(tid, j["dirId"].num ?: return null, PlaylistDto(tid, name, j["songNum"].num?.toInt() ?: -1, owned = true, image = picture(j["dirPicUrl"].str ?: j["picUrl"].str)))
        }

        private fun picture(url: String?): String? = url?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://") }

        /** A song as the playlists, the search and the songs' own data all give it. */
        fun song(j: JsonElement?): TrackDto? {
            val id = j["id"].num?.takeIf { it > 0 }?.toString() ?: return null
            val mid = j["mid"].str?.trim().orEmpty()
            return TrackDto(
                id = id, title = (j["name"].str ?: j["title"].str)?.trim()?.takeIf { it.isNotEmpty() } ?: return null,
                artists = j["singer"].arr.mapNotNull { it["name"].str?.trim()?.takeIf { n -> n.isNotEmpty() } },
                album = j["album"]["name"].str?.trim().orEmpty(), durationMs = (j["interval"].num ?: 0) * 1000,
                uri = if (mid.isNotEmpty()) "$SITE/n/ryqq/songDetail/$mid" else null,
                year = j["time_public"].str?.take(4)?.toIntOrNull()?.takeIf { it > 1900 },
            )
        }
    }
}

private val JsonElement?.num: Long? get() = long ?: str?.trim()?.toLongOrNull()
/** Said to be not so (false, or 0): a value not given is no "no". */
private val JsonElement?.no: Boolean get() = (this as? JsonPrimitive)?.booleanOrNull == false || num == 0L
