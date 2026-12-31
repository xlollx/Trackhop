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
 * - GET /api-request/me: `authenticated`, `userName` (probe only: it carries no titles);
 * - GET /user/me?_data=routes/user.me: `tabs.user-follows.media[]` (the followed titles: slug such
 *   as "show/<name>", title) and `tabs.songs-user-favorites[]` (the favourite songs);
 * - GET /api-request/media-details?slug=&page=&itemsPerPage=: a title's `apiData` (`songs[]` with
 *   name, artists, durationMs, storeLinks; `children[]`, its seasons or episodes).
 * The site's robots.txt closes `/api-request/` to crawlers: this is the app acting for the person
 * signed in, never a crawl, and it reads only the titles that person follows.
 *
 * No Android here: the server build compiles this file as it is (server/build.gradle).
 */
class TunefindWebClient(private val host: WebHost) {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).addInterceptor(BrowserHeaders { host.identity }).withHook().build()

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

    /** The signed-in user's page data: the followed titles and favourite songs live under `tabs`. */
    private fun userMe(): JsonElement {
        val me = get("/user/me", listOf("_data" to "routes/user.me"))
        if (me["tabs"] !is JsonObject && me["user"] !is JsonObject) throw BridgeException(EXPIRED)
        return me
    }

    private fun followed(): List<Title> = titlesIn(userMe())

    /** "Songs I favourited": the account's own favourites list, in one call. */
    fun favourites(): List<TrackDto> {
        val out = LinkedHashMap<String, TrackDto>()
        userMe()["tabs"]["songs-user-favorites"].arr.mapNotNull { songIn(it["song"] ?: it) }.forEach { out.putIfAbsent(it.id, it) }
        if (out.isEmpty()) throw BridgeException(NO_FAVOURITES)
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
        const val NO_FAVOURITES = "Tunefind: no favourite songs were found in your account (favourite a song on tunefind.com first)"
        const val MAX_TITLES = 30
        const val LATEST = 2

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

        /** The followed titles of a /user/me answer: `tabs.user-follows.media[]` {slug "show/<name>", title}. */
        fun titlesIn(me: JsonElement?): List<Title> =
            me["tabs"]["user-follows"]["media"].arr.mapNotNull { e ->
                val slug = e["slug"].str?.trim()?.trimStart('/')?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Title(slug, e["title"].str ?: e["name"].str ?: slug)
            }.distinctBy { it.slug }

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
