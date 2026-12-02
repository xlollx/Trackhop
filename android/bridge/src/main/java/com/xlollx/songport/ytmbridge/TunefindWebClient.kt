package com.xlollx.songport.ytmbridge

import com.xlollx.songport.ytmbridge.BridgeNet.withHook
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Tunefind's signed-in extras, through the site's own web app with the person's own session (the
 * cookies of a sign-in on tunefind.com; the site has no interface for apps): the songs of the
 * titles the person follows and the songs they favourited. Alpha: what is known is the shape of a
 * user's capture (names only), see the tests; where the site names things otherwise this says so
 * ([BridgeException]) instead of guessing.
 *
 * What it reads, always with the person's cookies and at most one request every [gapMs] ms:
 * - GET /api-request/me: `authenticated`, `userName`, and the titles followed (a list of objects
 *   with a `slug`, under the first of [TITLE_LISTS] the answer has);
 * - GET /api-request/media-details?slug=&page=&itemsPerPage=: a title's `apiData` (`songs[]` with
 *   name, artists, durationMs, storeLinks; `children[]`, its seasons or episodes);
 * - GET /api-request/media-details/personalized?slug=: `titleFollow`, `songFavorites[]`, `songVotes[]`.
 * The site's robots.txt closes `/api-request/` to crawlers: this is the app acting for the person
 * signed in, never a crawl, and it reads only the titles that person follows.
 *
 * No Android here: the server build compiles this file as it is (server/build.gradle).
 */
class TunefindWebClient(private val host: WebHost) {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).withHook().build()

    private fun cookies(): String = host.cookies()?.takeIf { it.isNotBlank() } ?: throw BridgeException("not connected")

    private fun get(path: String, params: List<Pair<String, String>> = emptyList()): JsonElement {
        val url = SITE + path + if (params.isEmpty()) "" else "?" + params.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
        val req = Request.Builder().url(url).get()
            .header("User-Agent", host.userAgent).header("Cookie", cookies()).header("Referer", "$SITE/").header("Accept", "application/json, text/plain, */*").build()
        val (code, body) = try {
            pace()
            http.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: java.io.IOException) {
            throw BridgeException("Tunefind unreachable: ${NetWords.of(e)}", e)
        }
        if (code == 401) throw BridgeException(EXPIRED)
        if (code == 403 || code == 429) throw BridgeException("Tunefind asked to slow down or checked the browser ($code): try again later, or sign in again")
        if (code !in 200..299) throw BridgeException("Tunefind HTTP $code")
        return runCatching { parseJson(body) }.getOrNull()?.takeIf { it is JsonObject } ?: throw BridgeException("Tunefind answered something that is not JSON")
    }

    /** Checks the session; the account's name. */
    fun probe(): String {
        val me = get("/api-request/me")
        if (me["authenticated"].bool != true) throw BridgeException(EXPIRED)
        return me["userName"].str?.takeIf { it.isNotBlank() } ?: host.account() ?: "Tunefind"
    }

    private fun followed(): List<Title> {
        val me = get("/api-request/me")
        if (me["authenticated"].bool != true) throw BridgeException(EXPIRED)
        return titlesIn(me)
    }

    /** "Songs I favourited": the favourites the site keeps for each title followed, each song once. */
    fun favourites(): List<TrackDto> {
        val titles = followed().take(MAX_TITLES)
        if (titles.isEmpty()) throw BridgeException(NO_TITLES)
        val out = LinkedHashMap<String, TrackDto>()
        for (t in titles) {
            val p = get("/api-request/media-details/personalized", listOf("slug" to t.slug))
            p["songFavorites"].arr.mapNotNull { songIn(it["song"] ?: it) }.forEach { out.putIfAbsent(it.id, it) }
        }
        return out.values.toList()
    }

    /** "New songs from titles I follow": the songs of the latest [LATEST] episodes of each (a film or a game: its own). */
    fun newSongs(): List<TrackDto> {
        val titles = followed().take(MAX_TITLES)
        if (titles.isEmpty()) throw BridgeException(NO_TITLES)
        val out = LinkedHashMap<String, TrackDto>()
        for (t in titles) {
            val data = details(t.slug)
            val own = songsIn(data)
            val songs = if (own.isNotEmpty()) own else childSlugs(data).takeLast(LATEST).flatMap { songsIn(details(it)) }
            songs.forEach { out.putIfAbsent(it.id, it) }
        }
        return out.values.toList()
    }

    private fun details(slug: String): JsonElement =
        get("/api-request/media-details", listOf("slug" to slug, "page" to "1", "itemsPerPage" to "100")).let { it["apiData"] ?: it }

    class Title(val slug: String, val name: String)

    companion object {
        const val SITE = "https://www.tunefind.com"
        const val LOGIN_URL = "https://www.tunefind.com/sign-in"
        const val EXPIRED = "Tunefind: sign in again"
        const val NO_TITLES = "Tunefind: no followed titles were found in your account (follow a show, film or game on tunefind.com first)"
        /** A person's followed titles read and the episodes asked for each: modest on purpose. */
        const val MAX_TITLES = 30
        const val LATEST = 2
        /** The keys the answer of /api-request/me may list followed titles under (the capture shows none: tolerant). */
        val TITLE_LISTS = listOf("followedTitles", "titleFollows", "follows", "following", "titles")

        @Volatile internal var gapMs = 1_500L
        private val paceLock = Any()
        private var lastCall = 0L
        private fun pace() = synchronized(paceLock) {
            val wait = lastCall + gapMs - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastCall = System.currentTimeMillis()
        }

        /** The Cookie header's jar says a signed-in session may exist: anything but empty (the site's cookie names are not known). */
        fun hasCookies(jar: String?): Boolean = !jar.isNullOrBlank()

        fun titlesIn(me: JsonElement?): List<Title> {
            val list = TITLE_LISTS.firstNotNullOfOrNull { k -> me[k].takeIf { it is JsonArray } ?: me["user"][k].takeIf { it is JsonArray } }.arr
            return list.mapNotNull { e ->
                val t = e["title"] ?: e
                val slug = (t["slug"].str ?: e["slug"].str ?: e["titleSlug"].str)?.trim('/')?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Title(slug, t["name"].str ?: t["title"].str ?: slug)
            }.distinctBy { it.slug }
        }

        private fun clean(s: String?): String = s.orEmpty().replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()

        /** A song as the site lists it (name, artists[{name}], durationMs, storeLinks[{store, url}]), or null without a name. */
        fun songIn(j: JsonElement?): TrackDto? {
            val title = clean(j["name"].str ?: j["title"].str).takeIf { it.isNotEmpty() } ?: return null
            val artists = j["artists"].arr.mapNotNull { clean(it["name"].str ?: it.str).takeIf { n -> n.isNotEmpty() } }
            val id = j["id"].str?.takeIf { it.isNotBlank() } ?: ("tf:" + (title + "|" + artists.firstOrNull().orEmpty()).lowercase())
            return TrackDto(id = id, title = title, artists = artists, durationMs = j["durationMs"].long ?: 0,
                links = j["storeLinks"].arr.mapNotNull { it["url"].str?.takeIf { u -> u.startsWith("http") } })
        }

        fun songsIn(data: JsonElement?): List<TrackDto> = data["songs"].arr.mapNotNull { songIn(it) }

        /** The slugs of a title's seasons or episodes, in the order the site lists them. */
        fun childSlugs(data: JsonElement?): List<String> =
            data["children"].arr.mapNotNull { c -> (c["slug"].str ?: c["path"].str ?: c["url"].str)?.trim('/')?.takeIf { it.isNotEmpty() } }
    }
}

private val JsonElement?.bool: Boolean? get() = (this as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()
