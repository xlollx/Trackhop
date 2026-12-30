package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.Relay
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Public playlists of AWA, read from the page anybody opens (s.awa.fm/playlist/<id>): no account, no
 * token, one page a time, which carries its own data as JSON (Next.js's `__NEXT_DATA__`). The site
 * has no robots.txt; Trackhop says who it is ([USER_AGENT]) and reads only the page the person
 * pasted. Not an official interface: when the site changes this stops working until Trackhop is
 * updated, and it says so ([Changed]). Read-only, from a pasted link.
 *
 * A page lists the first 200 songs of a playlist and says how many it has: the others cannot be
 * read, and are counted ([Listed.missing]). Songs carry a length and no ISRC.
 */
object AwaPublic {
    const val SERVICE = "awa"
    const val SITE = "https://s.awa.fm"
    const val USER_AGENT = "Trackhop (reads the public AWA playlist a person pasted; not a crawler)"

    /** The playlist is private, deleted, or never existed. */
    class NotPublic : Exception("not public")
    /** The site no longer answers the way this reads it. */
    class Changed(detail: String) : Exception(detail)

    private val HEADERS = mapOf("User-Agent" to USER_AGENT, "Accept" to "text/html")
    private val DATA = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
    private val pacer = Pacer(1000)

    /** A song as the page lists it, or null without an id or a title. */
    fun parseTrack(j: JsonElement?): Track? {
        val id = j["id"].str?.takeIf { it.isNotBlank() } ?: return null
        val title = j["name"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return Track(
            id = id,
            title = title,
            artists = listOfNotNull(j["artist"]["name"].str?.trim()?.takeIf { it.isNotEmpty() }),
            album = j["album"]["name"].str.orEmpty().trim(),
            durationMs = (j["playbackTime"].long ?: 0) * 1000,
            uri = "$SITE/track/$id",
            available = j["isDeleted"].bool != true,
        )
    }

    fun tracksOf(playlist: JsonObject): List<Track> = playlist["tracks"].arr.mapNotNull { parseTrack(it) }

    /** Songs the playlist has and the page does not list: those after the first 200. */
    fun missing(playlist: JsonObject): Int = ((playlist["stat"]["tracks"].int ?: 0) - playlist["tracks"].arr.size).coerceAtLeast(0)

    fun playlistOf(playlist: JsonObject, id: String): Playlist = Playlist(
        id = id,
        name = playlist["name"].str?.trim()?.takeIf { it.isNotEmpty() } ?: id,
        trackCount = playlist["stat"]["tracks"].int ?: playlist["tracks"].arr.size,
        ownedByMe = false,
        description = playlist["description"].str.orEmpty().trim(),
        imageUrl = playlist["version"].long?.let { "https://pimg.awa.io/playlist/${Http.enc(id)}/344.v$it.jpg" },
        isPublic = true,
    )

    /** The playlist [id] in [page], the answer with [code]. The page holds related playlists too: only the one asked for is read. */
    fun read(code: Int, page: String, id: String): JsonObject {
        if (code == 404) throw NotPublic()
        if (code !in 200..299) throw Changed("s.awa.fm HTTP $code")
        val data = DATA.find(page)?.groupValues?.get(1) ?: throw Changed("no data in the page")
        val j = runCatching { parseJson(data) }.getOrElse { throw Changed("not JSON") }
        val p = j["props"]["pageProps"]["dehydrated"]["context"]["dispatcher"]["stores"]["PlaylistStore"]["playlist"]["map"][id] as? JsonObject
            ?: throw Changed("no playlist")
        if ("tracks" !in p) throw Changed("no tracks")
        return p
    }

    // ---- Network ---------------------------------------------------------------------------

    private suspend fun fetch(id: String): JsonObject {
        val r = pacer.paced { Relay.send("GET", "$SITE/playlist/${Http.enc(id)}", HEADERS, maxRateLimitRetries = 1) }
        return read(r.code, r.body, id)
    }

    suspend fun info(id: String): Playlist = playlistOf(fetch(id), id)

    class Listed(val songs: List<Track>, val missing: Int)

    suspend fun tracks(id: String): Listed = fetch(id).let { Listed(tracksOf(it), missing(it)) }

    /** Changes when the playlist does: the site's own version stamp. */
    suspend fun version(id: String): String? = fetch(id).let { it["version"].str ?: it["updatedAt"].str }?.takeIf { it.isNotBlank() }
}
