package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.Relay
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Public playlists (歌单) of Migu Music (咪咕音乐), read the way music.migu.cn's own pages read them:
 * no account, no key, no signature, two plain calls (the playlist, and its songs [PAGE] at a time).
 * The host sets no rules for robots; Trackhop says who it is ([USER_AGENT]) and reads only the
 * playlist the person pasted, a call a second at most. Not an official interface: when the site
 * changes this stops working until Trackhop is updated, and it says so ([Changed]). Read-only, from
 * a pasted link. Songs carry a length and no ISRC.
 */
object MiguPublic {
    const val SERVICE = "migu"
    const val SITE = "https://music.migu.cn"
    private const val API = "https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist"
    const val USER_AGENT = "Trackhop (reads the public Migu Music playlist a person pasted; not a crawler)"
    const val PAGE = 50
    private const val MAX_PAGES = 200
    private const val OK = "000000"

    /** The playlist is private, deleted, or never existed. */
    class NotPublic : Exception("not public")
    /** The site no longer answers the way this reads it. */
    class Changed(detail: String) : Exception(detail)

    private val HEADERS = mapOf("User-Agent" to USER_AGENT, "Accept" to "application/json")
    private val pacer = Pacer(1000)

    /** A song as the site lists it, or null without an id or a title. */
    fun parseTrack(j: JsonElement?): Track? {
        val id = listOf("songId", "contentId").firstNotNullOfOrNull { k -> j[k].str?.takeIf { it.isNotBlank() } } ?: return null
        val title = j["songName"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return Track(
            id = id,
            title = title,
            artists = j["singerList"].arr.mapNotNull { it["name"].str?.trim()?.takeIf { n -> n.isNotEmpty() } }.distinct(),
            album = j["album"].str.orEmpty().trim(),
            durationMs = (j["duration"].long ?: 0) * 1000,
        )
    }

    /** The data of an answer; null when it says the call went well and has none (a playlist that isn't there). */
    fun data(code: Int, body: String): JsonObject? {
        if (code !in 200..299) throw Changed("app.c.nf.migu.cn HTTP $code")
        val j = runCatching { parseJson(body) }.getOrElse { throw Changed("not JSON") }
        if (j["code"].str != OK) throw Changed("code ${j["code"].str.orEmpty().take(20)}")
        return j["data"] as? JsonObject
    }

    fun playlistOf(data: JsonObject, id: String): Playlist = Playlist(
        id = id,
        name = data["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: id,
        trackCount = data["musicNum"].int ?: 0,
        ownedByMe = false,
        description = data["summary"].str.orEmpty().trim(),
        imageUrl = data["imgItem"]["img"].str?.takeIf { it.startsWith("http") }?.replaceFirst("http://", "https://"),
        isPublic = true,
    )

    // ---- Network ---------------------------------------------------------------------------

    private suspend fun call(path: String): JsonObject? {
        val r = pacer.paced { Relay.send("GET", "$API/$path", HEADERS, maxRateLimitRetries = 1) }
        return data(r.code, r.body)
    }

    private suspend fun detail(id: String): JsonObject = call("v2.0?playlistId=${Http.enc(id)}") ?: throw NotPublic()

    suspend fun info(id: String): Playlist = playlistOf(detail(id), id)

    /** The [songs] given, and how many the site counts and did not give ([missing]). */
    class Listed(val songs: List<Track>, val missing: Int)

    suspend fun tracks(id: String): Listed {
        // The songs' call answers an empty list for a playlist that isn't there: only the other one tells it from an empty one.
        val listed = read { page -> call("song/v2.0?pageNo=$page&pageSize=$PAGE&playlistId=${Http.enc(id)}") }
        if (listed.songs.isEmpty() && listed.missing == 0) detail(id)
        return listed
    }

    /** Every page while they bring songs and the count is not reached. */
    internal suspend fun read(page: suspend (Int) -> JsonObject?): Listed {
        val rows = ArrayList<JsonElement>()
        var total = 0
        for (n in 1..MAX_PAGES) {
            val d = page(n) ?: break
            if ("songList" !in d) { if ((d["totalCount"].int ?: 0) > 0 || "totalCount" !in d) throw Changed("no songs") else break }
            total = maxOf(total, d["totalCount"].int ?: 0)
            val got = d["songList"].arr
            rows += got
            if (got.isEmpty() || rows.size >= total) break
        }
        return Listed(rows.mapNotNull { parseTrack(it) }, (total - rows.size).coerceAtLeast(0))
    }

    /** Changes when the playlist does: the site's own stamp and count. */
    suspend fun version(id: String): String? = detail(id).let { d -> listOfNotNull(d["publishTime"].str, d["musicNum"].str) }.joinToString("/").ifBlank { null }
}
