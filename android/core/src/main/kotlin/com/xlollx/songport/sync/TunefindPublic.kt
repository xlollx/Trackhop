package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.net.Relay
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/**
 * The songs of a TV show, an episode, a season, a film or a game, as Tunefind lists them, read
 * from the page the site itself shows to anyone (no account, no key). Not an official interface:
 * when the site changes this stops working until Trackhop is updated, and it says so ([Changed]).
 *
 * What the site allows (robots.txt, read 2026-12-02): `/api-request/` is closed to every crawler,
 * so it is NOT used here; the pages themselves are open to a client that names itself, which
 * this one does ([USER_AGENT]). It reads only the pages the person pasted, one page every
 * [GAP_MS] ms at most, each kept [TTL_MS] ms, and a show with no songs of its own reads its
 * seasons and episodes (at most [MAX_PAGES] pages). The site's terms page could not be read from
 * a script (a bot check), so they are not quoted: the person who pastes the link is the one
 * reading the page, and Trackhop keeps nothing of it but the songs of the playlist it makes.
 *
 * An id here is the page's path ("show/<id>/season-2/<episode>", "movie/<id>", "game/<id>"). The
 * page's data is the `apiData` of its Remix loader: songs with name, artists, durationMs and the
 * storeLinks that point at the very song on Spotify, Apple Music and the like ([Track.links]).
 */
object TunefindPublic {
    const val SERVICE = "tunefind"
    const val SITE = "https://www.tunefind.com"
    const val USER_AGENT = "Trackhop (reads the public Tunefind page a person pasted; one page every 2 s; not a crawler)"
    private const val GAP_MS = 2_000L
    private const val TTL_MS = 10 * 60_000L
    private const val MAX_PAGES = 60
    private const val MAX_TRACKS = 5_000

    /** The page is not public, or never existed. */
    class NotPublic : Exception("not public")
    /** The site no longer answers the way this reads it. */
    class Changed(detail: String) : Exception(detail)
    /** The site's bot check or a rate limit turned the request away. */
    class Blocked(detail: String) : Exception(detail)

    private val SEG = "[A-Za-z0-9_.%~-]+"
    private val PATH = Regex("""^(?:show|movie|game)/$SEG(?:/$SEG){0,2}$""")
    private val HEADERS = mapOf("User-Agent" to USER_AGENT, "Accept" to "text/html,application/json;q=0.9", "Accept-Language" to "en-US,en;q=0.8")
    private val pacer = Pacer(GAP_MS)
    private val cache = ConcurrentHashMap<String, Pair<Long, JsonElement>>()

    /** The page's path of a Tunefind address, or null for anything else (the site's other pages, the API). */
    fun pathOf(link: String): String? {
        val m = Regex("""tunefind\.com/((?:show|movie|game)/[^\s?#]+)""", RegexOption.IGNORE_CASE).find(link) ?: return null
        val p = m.groupValues[1].trimEnd('/')
        return p.takeIf { PATH.matches(it) }
    }

    // ---- reading what the page carries ---------------------------------------------------------

    /** The JSON object that follows [marker] in [html], by braces (strings respected), or null. */
    fun objectAfter(html: String, marker: String): String? {
        val at = html.indexOf(marker).takeIf { it >= 0 } ?: return null
        val start = html.indexOf('{', at + marker.length).takeIf { it >= 0 } ?: return null
        var depth = 0
        var inString = false
        var i = start
        while (i < html.length) {
            val c = html[i]
            if (inString) {
                if (c == '\\') i++ else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> if (--depth == 0) return html.substring(start, i + 1)
            }
            i++
        }
        return null
    }

    /** The first `apiData` object anywhere in [j] (the loader's route id is not needed). */
    fun apiDataOf(j: JsonElement?): JsonElement? = when (j) {
        is JsonObject -> j["apiData"]?.takeIf { it is JsonObject } ?: j.values.firstNotNullOfOrNull { apiDataOf(it) }
        is JsonArray -> j.firstNotNullOfOrNull { apiDataOf(it) }
        else -> null
    }

    /** The page's `apiData`, from the page's HTML (`window.__remixContext = {...}`) or a loader's JSON. */
    fun apiDataIn(body: String): JsonElement? {
        val text = body.trimStart()
        val json = if (text.startsWith("{")) text else objectAfter(body, "__remixContext") ?: return null
        return apiDataOf(runCatching { parseJson(json) }.getOrNull())
    }

    private fun clean(s: String?): String = s.orEmpty().replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()

    /** A song as the page lists it, or null without a name. */
    fun parseSong(j: JsonElement?): Track? {
        val title = clean(j["name"].str ?: j["title"].str).takeIf { it.isNotEmpty() } ?: return null
        val artists = j["artists"].arr.mapNotNull { clean(it["name"].str ?: it.str).takeIf { n -> n.isNotEmpty() } }
            .ifEmpty { listOfNotNull(clean(j["artist"].str).takeIf { it.isNotEmpty() }) }
        val links = j["storeLinks"].arr.mapNotNull { it["url"].str?.takeIf { u -> u.startsWith("http") } }
        val id = j["id"].str?.takeIf { it.isNotBlank() } ?: "tf:" + (title + "|" + artists.firstOrNull().orEmpty()).lowercase()
        return Track(id = id, title = title, artists = artists, album = clean(j["album"]["name"].str ?: j["album"].str), durationMs = j["durationMs"].long ?: 0, links = links)
    }

    fun songsOf(apiData: JsonElement?): List<Track> = apiData["songs"].arr.mapNotNull { parseSong(it) }

    /** The pages of the seasons or episodes this page lists, as paths; each must lie under the same title. */
    fun childPaths(apiData: JsonElement?, path: String): List<String> {
        val title = path.split('/').take(2).joinToString("/")
        return apiData["children"].arr.mapNotNull { c ->
            val raw = c["url"].str ?: c["path"].str ?: c["href"].str ?: return@mapNotNull null
            pathOf(if (raw.startsWith("http")) raw else "tunefind.com/" + raw.removePrefix("/"))
        }.filter { it.startsWith("$title/") || it == title }.filter { it != path }.distinct()
    }

    fun nameOf(apiData: JsonElement?, path: String): String =
        clean(apiData["name"].str ?: apiData["title"].str ?: apiData["info"]["title"].str).ifEmpty { path.substringAfterLast('/').replace('-', ' ') }

    fun playlistOf(apiData: JsonElement?, path: String, count: Int = songsOf(apiData).size): Playlist =
        Playlist(id = path, name = nameOf(apiData, path), trackCount = count, ownedByMe = false, isPublic = true,
            imageUrl = (apiData["image"].str ?: apiData["imageUrl"].str)?.takeIf { it.startsWith("http") })

    // ---- network ---------------------------------------------------------------------------------

    private suspend fun page(path: String): JsonElement {
        val now = System.currentTimeMillis()
        cache[path]?.takeIf { now - it.first < TTL_MS }?.let { return it.second }
        if (!PATH.matches(path)) throw NotPublic()
        val r = pacer.paced { Relay.send("GET", "$SITE/$path", HEADERS, maxRateLimitRetries = 0) }
        when {
            r.code == 404 || r.code == 410 -> throw NotPublic()
            r.code == 403 || r.code == 429 || r.code == 503 -> throw Blocked("tunefind.com HTTP ${r.code}")
            !r.ok -> throw Changed("tunefind.com HTTP ${r.code}")
        }
        val data = apiDataIn(r.body) ?: throw Changed("no apiData")
        cache[path] = now to data
        return data
    }

    private class Walk(var pages: Int = 0)

    private suspend fun collect(path: String, depth: Int, walk: Walk, out: MutableList<Track>) {
        walk.pages++
        val data = page(path)
        val own = songsOf(data)
        if (own.isNotEmpty()) { out += own; return }
        if (depth <= 0) return
        for (child in childPaths(data, path)) {
            if (walk.pages >= MAX_PAGES || out.size >= MAX_TRACKS) break
            // A child the site no longer has is only skipped: the rest of the show is still a playlist.
            try { collect(child, depth - 1, walk, out) } catch (_: NotPublic) {}
        }
    }

    /** The songs of the page [path] (or, for a show or a season, of its episodes), each song once. */
    suspend fun tracks(path: String): List<Track> {
        val out = ArrayList<Track>()
        collect(path, depth = 2, walk = Walk(), out = out)
        return out.distinctBy { it.id }.take(MAX_TRACKS)
    }

    suspend fun info(path: String): Playlist = playlistOf(page(path), path)

    /** Changes when the list of songs does. */
    suspend fun version(path: String): String? = tracks(path).joinToString(",") { it.id }.hashCode().toString()
}
