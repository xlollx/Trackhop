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
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Public playlists of LINE MUSIC, read the way music.line.me's own web player reads them: no
 * account, no token, one call (`api2/playlist/<id>.v2`) that answers anybody with the whole list.
 * The site has no robots.txt; Trackhop says who it is ([USER_AGENT]) and reads only the playlist
 * the person pasted. Not an official interface: when the site changes this stops working until
 * Trackhop is updated, and it says so ([Changed]). Read-only, from a pasted link.
 *
 * The answer names title, artists, album and release date, no length and no ISRC. A playlist it does
 * not have, or does not show, sends to the site's "not found" page.
 */
object LineMusicPublic {
    const val SERVICE = "linemusic"
    const val SITE = "https://music.line.me"
    const val USER_AGENT = "Trackhop (reads the public LINE MUSIC playlist a person pasted; not a crawler)"

    /** The playlist is private, deleted, or never existed. */
    class NotPublic : Exception("not public")
    /** The site no longer answers the way this reads it. */
    class Changed(detail: String) : Exception(detail)

    private val HEADERS = mapOf("User-Agent" to USER_AGENT, "Accept" to "application/json")
    private val pacer = Pacer(1000)

    /** A song as the site lists it, or null without an id or a title. */
    fun parseTrack(j: JsonElement?): Track? {
        val id = j["trackId"].str?.takeIf { it.isNotBlank() } ?: return null
        val title = j["trackTitle"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return Track(
            id = id,
            title = title,
            artists = j["artists"].arr.mapNotNull { it["artistName"].str?.trim()?.takeIf { n -> n.isNotEmpty() } }.distinct(),
            album = j["album"]["albumTitle"].str.orEmpty().trim(),
            uri = "$SITE/webapp/track/$id",
            // False for a song the site lists and no longer plays.
            available = j["isStreaming"].bool != false,
            explicit = j["isExplicit"].bool,
            year = j["album"]["releaseDate"].str?.take(4)?.toIntOrNull()?.takeIf { it in 1000..2999 } ?: 0,
        )
    }

    /** The playlist inside an answer, or null when there is none. */
    fun playlist(answer: JsonElement): JsonObject? = answer["response"]["result"]["playlist"] as? JsonObject

    fun tracksOf(playlist: JsonObject): List<Track> = playlist["tracks"].arr.mapNotNull { parseTrack(it) }

    /** Songs the playlist counts and the answer does not list: none was ever seen, a sync must know if it happens. */
    fun missing(playlist: JsonObject): Int = ((playlist["tracksTotalCount"].int ?: 0) - playlist["tracks"].arr.size).coerceAtLeast(0)

    fun playlistOf(playlist: JsonObject, id: String): Playlist = Playlist(
        id = id,
        name = playlist["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: id,
        trackCount = playlist["tracksTotalCount"].int ?: playlist["tracks"].arr.size,
        ownedByMe = false,
        description = playlist["desc"].str.orEmpty().trim(),
        imageUrl = playlist["image"]["baseImageUrl"].str?.takeIf { it.startsWith("https://") },
        isPublic = true,
    )

    /** Reads [body], the answer to a call that ended on [url] with [code]. */
    fun read(code: Int, url: String?, body: String): JsonObject {
        // A list it does not have or show: sent to /webapp/404, a page and not JSON.
        if (code in 300..399 || code == 404 || url?.contains("/webapp/404") == true) throw NotPublic()
        if (code !in 200..299) throw Changed("music.line.me HTTP $code")
        val j = runCatching { parseJson(body) }.getOrElse { throw Changed("not JSON") }
        val p = playlist(j) ?: throw Changed("no playlist")
        if (p["isPublic"].bool == false) throw NotPublic()
        if ("tracks" !in p) throw Changed("no tracks")
        return p
    }

    // ---- Network ---------------------------------------------------------------------------

    private suspend fun fetch(id: String): JsonObject {
        val r = pacer.paced { Relay.send("GET", "$SITE/api2/playlist/${Http.enc(id)}.v2", HEADERS, maxRateLimitRetries = 1) }
        return read(r.code, r.url, r.body)
    }

    suspend fun info(id: String): Playlist = playlistOf(fetch(id), id)

    class Listed(val songs: List<Track>, val missing: Int)

    suspend fun tracks(id: String): Listed = fetch(id).let { Listed(tracksOf(it), missing(it)) }

    /** Changes when the playlist does: the site's own update stamp. */
    suspend fun version(id: String): String? = fetch(id)["updateTime"].str?.takeIf { it.isNotBlank() }
}
