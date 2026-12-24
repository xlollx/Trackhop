package com.xlollx.songport.providers

import com.xlollx.songport.ai.ArtistMixSource
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.XmlTokens
import kotlinx.coroutines.sync.withLock

/**
 * Last.fm without an API key (#134): since 1 December 2026 a key works only while its account has
 * Last.fm Pro, so where there is no key, or the key is refused, a user's lists are read from their
 * PUBLIC profile pages on www.last.fm, as anyone sees them without signing in: the loved tracks
 * (`/user/<name>/loved`), the most played (`/user/<name>/library/tracks?date_preset=…`), the latest
 * scrobbles (`/user/<name>/library`) and the most played artists (`/user/<name>/library/artists`).
 * Read only: loving and scrobbling stay with the API ([LastFmProvider]).
 *
 * Unofficial, so only where the unofficial sources are allowed ([enabled]: the GitHub and F-Droid
 * builds, Docker and Desktop but the Microsoft Store package). The Google Play and AppGallery builds
 * use the official API only and never ask these pages.
 * TODO(#134): in the store builds, read them through the connector plugin (as Vivaticket.reader /
 *  PluginRelay do), once the plugin knows a `lastfm.page` call. Not built yet.
 *
 * Gentle: one page at a time, [PAGE_GAP_MS] between two pages, at most [MAX_PAGES] pages a list; a
 * 429 or 403 stops the read at once with a plain message, nothing is tried again by itself. The pages
 * are parsed defensively ([parse]): a row that cannot be read is left out and counted in the log.
 *
 * Signed in on the website (the account keeps the web session, [LastFmWebLove.COOKIES]), the pages
 * are asked as that browser asks them (#238): with the session's cookies and the User-Agent the
 * sign-in ran with ([LastFmWebLove.USER_AGENT]; else this device's browser engine's, [browserUserAgent])
 * and a browser's Accept headers; the cookies the site renews on the way are kept. Without a session:
 * the browser engine's User-Agent where the platform has one, else the app's own. A page that is not
 * the list (a browser check) is said in the log with what it was ([diagnose]: code, size, title,
 * check-page markers, whether cookies went; never their values), then read once in a browser engine
 * out of sight where the platform has one ([pageReader]: the Android full build); else, or when that
 * fails too, the read stops with a plain message.
 *
 * Search (#239): with no working key, a sync's matching and the review's "search on Last.fm" ask the
 * site's own search ([search]: `/search/tracks?q=…`, its first page only), the same way as the lists
 * (session, browser identity, the page out of sight, diagnostics). One search at a time and at least
 * [PAGE_GAP_MS] apart across the whole app ([searchPace]); a 429 or 403 stops the sync's matching
 * with the plain message ([com.xlollx.songport.model.NoRetry]) and no search is asked of the site for
 * [SEARCH_REST_MS] after it.
 */
object LastFmWeb {
    const val SITE = "https://www.last.fm"
    /** Pages of one list read at most: 50 rows each. */
    const val MAX_PAGES = 20
    /** Pages of the loved list read at most (50 rows each): a whole library, 10,000 tracks. A shorter cap read only the first 1,000, so the rest looked missing and was loved again on every run. */
    const val MAX_LOVED_PAGES = 200
    /** [MAX_LOVED_PAGES], lowered by a test. */
    @Volatile internal var maxLovedPages = MAX_LOVED_PAGES
    const val PAGE_GAP_MS = 1_000L

    /** After the site refused a search (429, 403): how long no search is asked of it. */
    const val SEARCH_REST_MS = 15 * 60_000L
    /** Rows of a search kept: as many as the API's track.search gave. */
    const val SEARCH_LIMIT = 10

    /** The clock of the pacing and of what a run remembers (ms, monotonic); the tests set a fixed one. */
    @Volatile internal var clock: () -> Long = { System.nanoTime() / 1_000_000 }

    /**
     * One request at a time, the next at least [gapMs] after the end of the one before, whoever
     * asks (a sync's parallel searches, its blocks of loves, the review's search box).
     */
    class Pace(private val gapMs: Long, private val atLeast: () -> Long = { 0L }) {
        private val lock = kotlinx.coroutines.sync.Mutex()
        @Volatile private var lastAt: Long? = null
        suspend fun <T> run(block: suspend () -> T): T = lock.withLock {
            lastAt?.let { val wait = maxOf(gapMs, atLeast()) - (clock() - it); if (wait > 0) Http.pause(wait) }
            try { block() } finally { lastAt = clock() }
        }
        fun reset() { lastAt = null }
    }

    /** The pace of the site's search. */
    val searchPace = Pace(PAGE_GAP_MS, ::limitedGap)

    /** The site's code and when it refused a search; null while it has not. */
    @Volatile private var searchRefused: Pair<Int, Long>? = null
    /** When a search page was last read out of sight because the plain one was a browser check: the next ones go there at once. */
    @Volatile private var searchHiddenAt: Long? = null
    /**
     * When the site last refused this client's own requests with 406 (#2310: after a few searches
     * it answered every request so, the session's included) and a page out of sight got past it:
     * for [BLOCK_REST_MS] every read, search and love goes out of sight at once.
     */
    @Volatile private var blockedAt: Long? = null
    const val BLOCK_REST_MS = 30 * 60_000L

    /** How long a 406 ("Rate Limited") is remembered across runs and restarts (#2311): reads and searches start out of sight. */
    const val LIMITED_MEMORY_MS = 6 * 3600_000L
    private const val KV = "lastfm-web"
    private const val LIMITED_KEY = "limitedAt"
    /** The wall clock of what is kept across restarts; the tests set their own. */
    @Volatile internal var wallClock: () -> Long = { System.currentTimeMillis() }

    /**
     * The site refuses this client's requests (406) and the page out of sight is how to ask it, for
     * now: one got past it in this run, or [env] keeps a 406 of the last [LIMITED_MEMORY_MS].
     */
    fun outOfSightFirst(env: Env? = null): Boolean = enabled && (blockedAt?.let { clock() - it < BLOCK_REST_MS } == true ||
        env?.let { e -> runCatching { e.keyValues(KV)[LIMITED_KEY]?.toLongOrNull() }.getOrNull()?.let { wallClock() - it in 0 until LIMITED_MEMORY_MS } } == true)

    /** The site answered 406: kept (with [env]) so that the next runs, after a restart too, start out of sight. */
    internal fun rateLimitedNow(env: Env) { runCatching { env.keyValues(KV)[LIMITED_KEY] = wallClock().toString() } }

    /** A 406 got past out of sight: the next requests go there at once ([outOfSightFirst]). */
    internal fun blocked() { blockedAt = clock() }

    /** The first pause after the site said "Rate Limited" (406), doubled at each one after, up to [RATE_PAUSE_MAX_MS]. */
    const val RATE_PAUSE_MS = 3_000L
    const val RATE_PAUSE_MAX_MS = 30_000L
    @Volatile private var limitedTimes = 0
    @Volatile private var limitedAt: Long? = null

    /**
     * The site limited the requests (a 406, "Last.fm - Rate Limited", or a page out of sight that did
     * not load): a pause before the next one, longer each time (3 s, 6 s, 12 s… at most 30 s), and
     * from now on at least [RATE_PAUSE_MS] between two requests ([limitedGap]) for a while.
     */
    internal suspend fun slowDown(env: Env, why: String) {
        if (limitedAt?.let { clock() - it >= BLOCK_REST_MS } == true) limitedTimes = 0
        val n = ++limitedTimes
        limitedAt = clock()
        val ms = minOf(RATE_PAUSE_MS shl minOf(n - 1, 4), RATE_PAUSE_MAX_MS)
        runCatching { env.log(LastFmProvider.SERVICE, "web: $why: waiting ${ms / 1000}s before the next request") }
        Http.pause(ms)
    }

    /** The gap between two requests while the site limits them (see [slowDown]); 0 otherwise. */
    fun limitedGap(): Long = if (limitedAt?.let { clock() - it < BLOCK_REST_MS } == true) RATE_PAUSE_MS else 0L

    /** The page out of sight was closed by Android (its renderer stopped, most often for memory). */
    class PageGone(message: String = "the page out of sight was closed by Android") : java.io.IOException(message)

    /** The page out of sight answered 404: nothing there (a track Last.fm does not know). */
    class PageMissing(message: String = "the site answered 404") : java.io.IOException(message)

    /** What a run remembers forgotten (the tests, between two). */
    internal fun forgetRun() {
        searchPace.reset(); LastFmWebLove.pace.reset(); searchRefused = null; searchHiddenAt = null; blockedAt = null
        limitedTimes = 0; limitedAt = null
        wallClock = { System.currentTimeMillis() }
        LastFmProvider.refusedOwnKey = null
    }

    /** On where the unofficial sources are allowed: set at start by those builds only. */
    @Volatile var enabled: Boolean = false

    /** This device's browser engine's own User-Agent, where the platform has one (Android full: the WebView's); null elsewhere. */
    @Volatile var browserUserAgent: () -> String? = { null }

    /**
     * A page of the site read in a browser engine out of sight (Android full: a hidden WebView), with
     * the session's [cookies] (null: none) and [userAgent] (null: the engine's own); it waits until
     * [ready] says the page's HTML is the list (or a time limit). Null where the platform has none.
     */
    fun interface PageReader {
        suspend fun read(url: String, cookies: String?, userAgent: String?, ready: (String) -> Boolean): Hidden?
    }

    /** What a [PageReader] saw: the page's HTML, and the site's cookies after it (null when it had none to give). */
    class Hidden(val html: String, val cookies: String?)

    /** Set at start by the builds that have one (and [enabled]); never in the store builds. */
    @Volatile var pageReader: PageReader? = null

    /** What a page out of sight answered a request its own script sent ([HiddenPage.post]): the HTTP code and the body. */
    class Posted(val code: Int, val body: String)

    /** A page of the site open out of sight, whose script sends requests as the site's own do (a real browser's). */
    interface HiddenPage {
        /**
         * A same-origin `fetch()` POST from the page, as the site's script sends it (a form, with
         * X-Requested-With and the page's CSRF token, added by the page when [fields] has none).
         */
        suspend fun post(url: String, fields: Map<String, String>): Posted
    }

    /**
     * Writes out of sight (Android full: a hidden WebView): opens [url] with the session's [cookies]
     * and [userAgent], runs [block] with the page and closes it. Answers the site's cookies after it
     * (null when none). Throws when the page could not be opened; [block]'s exceptions go through.
     */
    fun interface PageWriter {
        suspend fun open(url: String, cookies: String, userAgent: String?, block: suspend (HiddenPage) -> Unit): String?
    }

    /** Set at start by the builds that have one (and [enabled]); never in the store builds. */
    @Volatile var pageWriter: PageWriter? = null

    /** The browser identity a read goes out with: the web session's [cookies] (null: none) and [userAgent]. */
    class Session(val cookies: String?, val userAgent: String?)

    /** One answer of the site as [get] read it: what the diagnostics say about a page that is not the list. */
    class Fetched(val code: Int, val body: String, val cookiesSent: Boolean)

    /** One row of a chart list: a track (or, on the artists page, an artist in [title] with [artist] empty). */
    data class Row(val title: String, val artist: String, val url: String, val plays: Int = 0)

    /**
     * One page as read: its rows, the rows left out, and the last page the pagination names (1 when
     * none); [shape] the first row left out as the log may say it (classes and attribute names only).
     */
    data class Page(val rows: List<Row>, val unreadable: Int, val lastPage: Int, val shape: String? = null)

    /** The page was not the list: a browser check, a sign-in, another layout. */
    class NotAList : Exception("not a list page")

    /** The period names of the library pages, for Last.fm's periods (Listening.lastFmPeriod). */
    fun datePreset(period: String): String = when (period) {
        "7day" -> "LAST_7_DAYS"; "1month" -> "LAST_30_DAYS"; "3month" -> "LAST_90_DAYS"
        "6month" -> "LAST_180_DAYS"; "12month" -> "LAST_365_DAYS"; else -> "ALL"
    }

    // ------------------------------------------------------------------ search

    /**
     * Last.fm's own spelling of [artist]'s [title] (#2311): first the track's page itself,
     * `/music/<artist>/_/<title>` (its canonical address names the track as the site does), and
     * when the site has no such page (404), or no artist is known, its search page (first page, at
     * most [SEARCH_LIMIT] tracks). The tracks have the ids the loved list gives (their pages), so a
     * track found is the loved one. Nothing found is an empty list. A refusal (429, 403) or a page
     * that is not what was asked stops with the plain message, as a [com.xlollx.songport.model.NoRetry].
     */
    suspend fun search(env: Env, p: MusicProvider, user: String, artist: String, title: String): List<Track> {
        val a = artist.trim().replace(Regex("\\s+"), " ")
        val t = title.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return emptyList()
        if (a.isNotEmpty()) {
            val page = searchPage(env, p, user, "track page", trackPath(a, t), missingOk = true, parse = ::parseTrack)
            if (page != null) return page.rows.map(::track)
        }
        val q = listOf(a, t).filter { it.isNotEmpty() }.joinToString(" ")
        val page = searchPage(env, p, user, "search", "$SEARCH_PATH?q=${Http.enc(q)}", missingOk = true, hint = { structure(it, q) }, parse = ::parseSearch)
            ?: return emptyList()
        if (page.unreadable > 0) runCatching { env.log(p.id, "web search: ${page.unreadable} result row(s) unreadable") }
        return page.rows.filter { TRACK_HREF.containsMatchIn(it.url.removePrefix(SITE)) && it.artist.isNotEmpty() }
            .take(SEARCH_LIMIT).map(::track).distinctBy { it.id }
    }

    /** A track's page as Last.fm writes its address: names with "+" for a space, the rest percent-encoded ("AC%2FDC", "%26", "%3F", "%2B"). */
    fun trackPath(artist: String, title: String): String = "/music/${pathEnc(artist)}/_/${pathEnc(title)}"

    private fun pathEnc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    /**
     * One page of the matching ([path]), paced with the other searches: asked plainly, or out of sight
     * where the site refuses this client or showed a browser check. Null when the site has no such
     * page ([missingOk]: a 404). [hint] says, for a page that is not what was asked, what it held.
     */
    private suspend fun searchPage(
        env: Env, p: MusicProvider, user: String, what: String, path: String, missingOk: Boolean,
        hint: ((String) -> String)? = null, parse: (String) -> Page,
    ): Page? {
        val s = session(env, p)
        // Refused a short while ago: not asked again, said at once (no wait for the pace either).
        fun resting() = searchRefused?.let { (code, at) ->
            if (clock() - at < SEARCH_REST_MS) throw ProviderException(env.text("lastfm_web_refused", code), com.xlollx.songport.model.NoRetry(), code)
        }
        resting()
        return try {
            searchPace.run {
                resting()
                val hiddenAt = searchHiddenAt
                if (pageReader != null && ((hiddenAt != null && clock() - hiddenAt < SEARCH_REST_MS) || outOfSightFirst(env))) {
                    readHidden(env, p, s, what, 1, path, user, hint = hint, parse = parse)
                } else {
                    val f = try { get(env, path, user, s, p, what, missingOk = missingOk) } catch (e: ProviderException) {
                        if (e.code == 429 || e.code == 403) {
                            searchRefused = e.code to clock()
                            runCatching { env.log(p.id, "web search: refused (${e.code}): no search asked of the site for ${SEARCH_REST_MS / 60_000} min") }
                        }
                        throw e
                    }
                    when {
                        f.code == 404 -> throw ProviderException("not found", code = 404)
                        f.code == BLOCKED -> {
                            // Refused as a client (406): asked once out of sight, then everything goes there for a while.
                            slowDown(env, "$what refused (406)")
                            readHidden(env, p, s, what, 1, path, user, refused = BLOCKED, hint = hint, parse = parse).also { blocked() }
                        }
                        else -> try { parse(f.body) } catch (_: NotAList) {
                            diagnose(env, p, what, 1, f, user)
                            hint?.let { h -> runCatching { env.log(p.id, "web: $what page structure: ${h(f.body)}") } }
                            readHidden(env, p, s, what, 1, path, user, hint = hint, parse = parse).also { searchHiddenAt = clock() }
                        }
                    }
                }
            }
        } catch (e: ProviderException) {
            if (e.code == 404 && missingOk) return null
            if (e.code == BLOCKED) searchRefused = BLOCKED to clock()
            throw ProviderException(e.message ?: env.text("lastfm_web_unreadable"), com.xlollx.songport.model.NoRetry(), e.code)
        }
    }

    /**
     * The track a track's page is about: its canonical address (else og:url), with the page's own
     * header for the names (`header-new-title`, the artist's `header-new-crumb`; else the address's).
     * [NotAList] when the page names no track (a browser check, another page).
     */
    fun parseTrack(html: String): Page {
        if (challengeMarkers(html).isNotEmpty()) throw NotAList()
        val heading = H1_TITLE.find(html)?.groupValues?.get(1)?.let(::text)?.trim()?.takeIf { it.isNotEmpty() }
        val crumb = CRUMB.find(html)
        val crumbName = crumb?.groupValues?.get(2)?.let(::text)?.trim()?.takeIf { it.isNotEmpty() }
        val address = listOf(CANONICAL, OG_URL).firstNotNullOfOrNull { re ->
            re.findAll(html).firstNotNullOfOrNull { m -> XmlTokens.attributes(m.value.removePrefix("<link").removePrefix("<meta").removeSuffix(">").removeSuffix("/")).let { it["href"] ?: it["content"] } }
        }?.let { XmlTokens.unescape(it).removePrefix(SITE).substringBefore('?').substringBefore('#').trimEnd('/') }
        val m = address?.let { TRACK_PATH.matchEntire(it) }
        val path = m?.value ?: run {
            // No address of a track: the header's artist link and title, when the page has both.
            val artistHref = crumb?.let { XmlTokens.attributes(it.groupValues[1])["href"] }?.removePrefix(SITE)?.takeIf { ARTIST_PATH.matches(it) } ?: throw NotAList()
            "$artistHref/_/${pathEnc(heading ?: throw NotAList())}"
        }
        val parts = TRACK_PATH.matchEntire(path) ?: throw NotAList()
        val title = heading ?: pathName(parts.groupValues[2])
        val artist = crumbName ?: pathName(parts.groupValues[1])
        return Page(listOf(Row(title, artist, SITE + path)), 0, 1)
    }

    /**
     * The tracks of a search page: its chart rows where it has them; else every link to a track's page
     * (`/music/<artist>/_/<track>`) outside the site's header, menus and footer, once each, named by
     * the link (its title, else its text) and the artist by its address. None and the page does not
     * say "no results": [NotAList] (a browser check, a layout that hides them).
     */
    fun parseSearch(html: String): Page {
        if (challengeMarkers(html).isNotEmpty()) throw NotAList()
        if (html.contains("chartlist", ignoreCase = true)) {
            val c = chart(html)
            if (c.rows.isNotEmpty()) return c.copy(lastPage = 1)
        }
        val links = trackLinks(html)
        if (links.isNotEmpty()) return Page(links, 0, 1)
        if (NO_RESULTS.containsMatchIn(html)) return Page(emptyList(), 0, 1)
        throw NotAList()
    }

    private fun trackLinks(html: String): List<Row> {
        val body = SITE_CHROME.replace(html, " ")
        val out = LinkedHashMap<String, Row>()
        for (a in LINK.findAll(body)) {
            val attrs = XmlTokens.attributes(a.groupValues[1])
            val href = XmlTokens.unescape(attrs["href"].orEmpty()).removePrefix(SITE).substringBefore('?').substringBefore('#')
            val m = TRACK_PATH.matchEntire(href) ?: continue
            val url = SITE + m.value
            if (url in out) continue
            val title = (attrs["title"]?.let(XmlTokens::unescape) ?: text(a.groupValues[2])).trim().ifEmpty { pathName(m.groupValues[2]) }
            out[url] = Row(title, pathName(m.groupValues[1]), url)
        }
        return out.values.toList()
    }

    /**
     * What a page that is not the results held, for the log (#2311): how many links to a track's
     * page, the first class names that speak of results, tracks, charts or search, and whether the
     * query is in it. Never a cookie's value.
     */
    fun structure(html: String, query: String): String {
        val links = LINK.findAll(html).count { a -> TRACK_PATH.matchEntire(XmlTokens.attributes(a.groupValues[1])["href"].orEmpty().removePrefix(SITE).substringBefore('?')) != null }
        val classes = CLASS_ATTR.findAll(html).flatMap { it.groupValues[1].split(Regex("\\s+")).asSequence() }
            .filter { c -> c.isNotBlank() && STRUCTURE_WORDS.containsMatchIn(c) }.distinct().take(15).toList()
        val asked = query.isNotBlank() && (html.contains(query, ignoreCase = true) || html.contains(query.replace("&", "&amp;"), ignoreCase = true))
        return "track links $links, classes: ${classes.ifEmpty { listOf("none") }.joinToString(" ")}, query in the page: ${if (asked) "yes" else "no"}"
    }

    // ------------------------------------------------------------------ reading

    /** The loved tracks, every page up to [MAX_LOVED_PAGES]; [past] is told about how many are on the pages after that, when there are any. */
    suspend fun loved(env: Env, p: MusicProvider, user: String, past: (Int) -> Unit = {}, leftOut: (Int) -> Unit = {}): List<Track> =
        tracks(env, p, "loved tracks", userPath(user, "loved"), user, Int.MAX_VALUE, maxPages = maxLovedPages, past = past, leftOut = leftOut)

    /** The most played tracks of [period] (Last.fm's period names), at most [limit]. */
    suspend fun topTracks(env: Env, p: MusicProvider, user: String, period: String, limit: Int, leftOut: (Int) -> Unit = {}): List<Track> =
        topPlays(env, p, user, period, limit, leftOut).map { it.track }

    /** The latest scrobbles, the most recent first, at most [limit] (the one playing now is not one). */
    suspend fun recent(env: Env, p: MusicProvider, user: String, limit: Int): List<Track> =
        tracks(env, p, "recent tracks", userPath(user, "library"), user, limit, distinct = true)

    /** The most played tracks of [period] with their scrobbles, for the Wrapped. */
    suspend fun topPlays(env: Env, p: MusicProvider, user: String, period: String, limit: Int, leftOut: (Int) -> Unit = {}): List<Listening.Play> =
        rows(env, p, "top tracks", userPath(user, "library/tracks") + "?date_preset=${datePreset(period)}", user, limit, leftOut = leftOut)
            .map { Listening.Play(track(it), it.plays) }

    /** The most played artists of [period] with their scrobbles, for the Wrapped. */
    suspend fun topArtists(env: Env, p: MusicProvider, user: String, period: String, limit: Int): List<Listening.ArtistPlays> =
        rows(env, p, "top artists", userPath(user, "library/artists") + "?date_preset=${datePreset(period)}", user, limit)
            .map { Listening.ArtistPlays(it.title, it.plays) }

    /**
     * Whether [user] has a public profile: true, or a [ProviderException] saying why not (no such
     * user, the site refused). One request.
     */
    suspend fun checkUser(env: Env, user: String): Boolean {
        val f = get(env, userPath(user, ""), user, Session(null, null), what = "profile check")
        if (f.code == BLOCKED) throw ProviderException(env.text("lastfm_web_refused", BLOCKED), code = BLOCKED)
        return true
    }

    /** The web session of [p]'s account, where it has one (a [LastFmProvider] signed in on the site). */
    fun session(env: Env, p: MusicProvider): Session {
        val lf = p as? LastFmProvider ?: return Session(null, null)
        val cookies = lf.webCookies(env) ?: return Session(null, null)
        return Session(cookies, lf.webUserAgent(env))
    }

    /**
     * The browser identity of a signed-in request (reads, love/unlove, the keep-alive): the sign-in's
     * User-Agent [sessionUa], else this device's browser engine's, else desktop Chrome's.
     */
    fun sessionUserAgent(sessionUa: String?): String = sessionUa?.takeIf { it.isNotBlank() } ?: engineUserAgent() ?: Http.DESKTOP_UA

    /** The device's language first, then English, as a browser set to it asks ("it-IT,it;q=0.9,en-US;q=0.8,en;q=0.7"). */
    fun acceptLanguage(locale: java.util.Locale = java.util.Locale.getDefault()): String {
        val lang = locale.language.takeIf { it.isNotBlank() && it != "und" } ?: return "en-US,en;q=0.9"
        val tag = locale.toLanguageTag().takeIf { it.isNotBlank() && it != "und" } ?: lang
        if (lang == "en") return if (tag == "en") "en-US,en;q=0.9" else "$tag,en;q=0.9"
        val own = if (tag != lang) "$tag,$lang;q=0.9" else lang
        return "$own,en-US;q=0.8,en;q=0.7"
    }

    private fun engineUserAgent(): String? = runCatching { browserUserAgent() }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * The headers of a page read: a browser's where a browser identity is known, else the app's own.
     * As a browser: what its navigation to the page sends (#2310), from a page of the site ([referer]):
     * the HTML Accept, the device's languages, Upgrade-Insecure-Requests and the Sec-Fetch-* of a
     * same-origin navigation. No client hints (sec-ch-ua): wrong ones would say more than none.
     */
    fun headers(s: Session, referer: String? = null): Map<String, String> {
        val ua = if (s.cookies != null) sessionUserAgent(s.userAgent) else s.userAgent ?: engineUserAgent()
        val h = LinkedHashMap<String, String>()
        if (ua == null) {
            h["User-Agent"] = ArtistMixSource.userAgent; h["Accept"] = "text/html"; h["Accept-Language"] = "en"
        } else {
            h["User-Agent"] = ua
            h["Accept"] = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            h["Accept-Language"] = acceptLanguage()
            h["Upgrade-Insecure-Requests"] = "1"
            h["Sec-Fetch-Dest"] = "document"
            h["Sec-Fetch-Mode"] = "navigate"
            h["Sec-Fetch-Site"] = if (referer != null) "same-origin" else "none"
            h["Sec-Fetch-User"] = "?1"
            referer?.let { h["Referer"] = it }
        }
        s.cookies?.let { h["Cookie"] = it }
        return h
    }

    private suspend fun tracks(
        env: Env, p: MusicProvider, what: String, path: String, user: String, limit: Int, distinct: Boolean = false, maxPages: Int = MAX_PAGES,
        past: (Int) -> Unit = {}, leftOut: (Int) -> Unit = {},
    ): List<Track> {
        val ts = rows(env, p, what, path, user, limit, maxPages, past, leftOut).map(::track)
        return if (distinct) ts.distinctBy { it.id } else ts
    }

    /** A track as the API gives it when it has no MusicBrainz id: its page is its id (the same in both). */
    private fun track(r: Row) = Track(id = r.url.ifEmpty { "${r.title}|${r.artist}" }, title = r.title, artists = listOfNotNull(r.artist.takeIf { it.isNotEmpty() }))

    /**
     * Every row of a list, page after page (gently), up to [limit] rows and [MAX_PAGES] pages; the
     * counts go to the log. A page that is not the list is said ([diagnose]) and read once out of
     * sight ([pageReader]) where there is one; once that worked, the list's next pages are read there too.
     *
     * The list comes back as far as it could be read, and [leftOut] is told how many rows it lacks
     * ([MusicProvider.leftOut]): the rows the pages showed and no name could be read from, and, when
     * a page the list named came back with none, the rows of the pages from there on (as many each
     * as the first page showed). Not the rows past [limit] or [maxPages]: the list ends there, and
     * [past] is told about how many the pages after [maxPages] hold.
     */
    private suspend fun rows(
        env: Env, p: MusicProvider, what: String, path: String, user: String, limit: Int, maxPages: Int = MAX_PAGES,
        past: (Int) -> Unit = {}, leftOut: (Int) -> Unit = {},
    ): List<Row> {
        val out = ArrayList<Row>()
        val s = session(env, p)
        var unreadable = 0
        var page = 1
        var last = 1
        var perPage = 0
        var pagesLost = 0
        // Refused as a client a short while ago (406): out of sight at once.
        var hidden = outOfSightFirst(env) && pageReader != null
        while (true) {
            if (page > 1) Http.pause(maxOf(PAGE_GAP_MS, limitedGap()))
            val sep = if ('?' in path) '&' else '?'
            val pagePath = if (page == 1) path else "$path${sep}page=$page"
            val parsed = if (hidden) readHidden(env, p, s, what, page, pagePath, user) else {
                val f = get(env, pagePath, user, s, p, what)
                if (f.code == BLOCKED) {
                    // Refused as a client (406): this page once out of sight, the rest of the list there too.
                    slowDown(env, "$what refused (406)")
                    readHidden(env, p, s, what, page, pagePath, user, refused = BLOCKED).also { hidden = true; blocked() }
                } else try { parse(f.body, user) } catch (_: NotAList) {
                    diagnose(env, p, what, page, f, user)
                    readHidden(env, p, s, what, page, pagePath, user).also { hidden = true }
                }
            }
            out += parsed.rows
            unreadable += parsed.unreadable
            // Rows found against rows read (16/12: "0 listed, 49 unreadable" said nothing of why): the
            // first page always, any page that left rows out with the shape of the first one left out.
            val found = parsed.rows.size + parsed.unreadable
            if (found > 0 && (page == 1 || parsed.unreadable > 0)) runCatching {
                env.log(p.id, "web $what page $page: $found rows found, ${parsed.rows.size} read" + (parsed.shape?.let { "; first row left out: $it" } ?: ""))
            }
            last = maxOf(last, parsed.lastPage)
            if (page == 1) perPage = found
            if (parsed.rows.isEmpty()) {
                // The list stops at a page with no row read: short of the pages after it, and of this one
                // when it showed no row at all (the rows it showed and could not read are counted above).
                pagesLost = minOf(last, maxPages) - page + if (found == 0 && page > 1) 1 else 0
                if (pagesLost > 0) runCatching { env.log(p.id, "web $what page $page of $last gave no row: the list is short of $pagesLost page(s)") }
            }
            if (parsed.rows.isEmpty() || out.size >= limit || page >= last || page >= maxPages) break
            page++
        }
        if (page >= maxPages && last > page && out.size < limit) past((last - page) * maxOf(perPage, 1))
        val kept = out.take(limit)
        ConnectorLog.listed(env, p, "web $what ($page page(s))" + if (hidden) " out of sight" else "", kept.size, unreadable = unreadable)
        leftOut(unreadable + minOf(pagesLost * maxOf(perPage, 1), limit - out.size).coerceAtLeast(0))
        return kept
    }

    /** [pagePath] read by the [pageReader], or the plain stop where there is none or it is not the list there either. */
    private suspend fun readHidden(
        env: Env, p: MusicProvider, s: Session, what: String, page: Int, pagePath: String, user: String,
        /** The code the site refused the plain request with (406), said as that refusal when out of sight cannot help; 0: a check page. */
        refused: Int = 0,
        hint: ((String) -> String)? = null,
        parse: (String) -> Page = { parse(it, user) },
    ): Page {
        fun stop(why: String): Nothing {
            runCatching { env.log(p.id, "web: $what page $page $why: stopped") }
            if (refused != 0) throw ProviderException(env.text("lastfm_web_refused", refused), code = refused)
            throw ProviderException(env.text("lastfm_web_unreadable"))
        }
        val reader = pageReader?.takeIf { enabled } ?: stop(if (refused != 0) "was refused ($refused) and there is no page out of sight here" else "is not the list (a browser check?)")
        // Said once while everything goes out of sight, not for every page.
        if (!outOfSightFirst(env)) runCatching { env.log(p.id, "web: $what page $page: read in a page out of sight instead") }
        var gone = false
        suspend fun once(): Hidden? = try {
            reader.read(SITE + pagePath, s.cookies, s.userAgent) { html -> runCatching { parse(html) }.isSuccess }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            gone = e is PageGone
            throw e
        }
        val h = try { once() } catch (first: Exception) {
            if (first is kotlinx.coroutines.CancellationException) throw first
            // Nothing at that address (a track's page Last.fm does not have): not found, not a failure.
            if (first is PageMissing) throw ProviderException("not found", code = 404)
            // Not loaded (a time limit, the site's limit, Android closing it): waited out and tried once more.
            slowDown(env, "$what page $page did not load out of sight (${first.message ?: first.javaClass.simpleName})")
            try { once() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                if (gone) {
                    runCatching { env.log(p.id, "web: $what page $page: the page out of sight was closed by Android again: stopped") }
                    throw ProviderException(env.text("web_page_crashed"))
                }
                stop("could not be read out of sight (${e.message ?: e.javaClass.simpleName})")
            }
        } ?: stop("could not be read out of sight")
        if (s.cookies != null) h.cookies?.let { c -> (p as? LastFmProvider)?.keepCookies(env, LastFmWebSession.merge(s.cookies, setCookies(c))) }
        return try { parse(h.html) } catch (_: NotAList) {
            diagnose(env, p, "$what (out of sight)", page, Fetched(0, h.html, s.cookies != null), user)
            hint?.let { f -> runCatching { env.log(p.id, "web: $what (out of sight) page structure: ${f(h.html)}") } }
            stop("is not the list out of sight either")
        }
    }

    /** A jar's `Cookie` header as Set-Cookie lines, to be folded into the stored ones by [LastFmWebSession.merge]. */
    private fun setCookies(header: String): List<String> = LastFmWebSession.cookieHeader(header).split("; ").filter { '=' in it }

    /**
     * What a page that is not the list was, in the log: the HTTP code (0: read out of sight), its size,
     * its title (the user's name in it written `<user>`), the check-page markers found, and whether
     * the session's cookies went. Never a cookie's value.
     */
    fun diagnose(env: Env, p: MusicProvider, what: String, page: Int, f: Fetched, user: String) {
        runCatching { env.log(p.id, "web: $what page $page is not the list: ${diagnostics(f, user)}") }
    }

    /** The words of [diagnose]. */
    fun diagnostics(f: Fetched, user: String): String {
        val title = TITLE.find(f.body)?.groupValues?.get(1)?.let(::text)?.trim().orEmpty()
            .let { t -> user.trim().takeIf { it.isNotEmpty() }?.let { t.replace(it, "<user>", ignoreCase = true) } ?: t }.take(80)
        val markers = challengeMarkers(f.body)
        return (if (f.code > 0) "HTTP ${f.code}" else "out of sight") + ", ${f.body.length} chars, title \"$title\", " +
            "check-page markers: ${markers.ifEmpty { listOf("none") }.joinToString()}, cookies sent: ${if (f.cookiesSent) "yes" else "no"}"
    }

    /**
     * One line for an answer of the site that is not a 2xx (#2310), whatever asked it ([what]: the
     * request's kind): the code, the body's size and title, the marks of a firewall or a check page,
     * the answer's Server and whether CF-RAY, Via or X-Served-By came, and what went: whether cookies
     * did (never their values), the User-Agent's kind and the Accept.
     */
    fun failure(what: String, code: Int, body: String, answer: okhttp3.Headers?, sent: Map<String, String>, user: String): String {
        val title = TITLE.find(body)?.groupValues?.get(1)?.let(::text)?.trim().orEmpty()
            .let { t -> user.trim().takeIf { it.isNotEmpty() }?.let { t.replace(it, "<user>", ignoreCase = true) } ?: t }.take(80)
        val marks = wafMarkers(body)
        val server = answer?.get("Server")?.replace(Regex("[^\\w./ -]"), "")?.take(40)
        val came = listOf("CF-RAY", "Via", "X-Served-By", "X-Cache").filter { answer?.get(it) != null }
        val ua = sent["User-Agent"].orEmpty()
        val uaKind = when {
            ua.isEmpty() -> "none"
            ua == ArtistMixSource.userAgent -> "the app's"
            ua == Http.DESKTOP_UA -> "desktop Chrome"
            "; wv)" in ua -> "Android WebView"
            else -> "browser"
        } + (CHROME.find(ua)?.let { " (${it.value})" } ?: "")
        return "web $what: HTTP $code, ${body.length} chars, title \"$title\", firewall/check marks: ${marks.ifEmpty { listOf("none") }.joinToString()}, " +
            "server: ${server ?: "not said"}, headers: ${came.ifEmpty { listOf("none") }.joinToString()}; " +
            "sent: cookies ${if (sent["Cookie"].isNullOrEmpty()) "no" else "yes"}, ua $uaKind, accept \"${sent["Accept"].orEmpty()}\""
    }

    /** The marks of a firewall or a check page in [html]: [challengeMarkers] and the usual firewall words. */
    fun wafMarkers(html: String): List<String> = challengeMarkers(html) + WAF.filter { html.contains(it, ignoreCase = true) }

    /** The marks of a browser check found in [html] (Last.fm's "Client Challenge", Cloudflare's `cf-` ones). */
    fun challengeMarkers(html: String): List<String> = CHALLENGE.filter { html.contains(it, ignoreCase = true) }

    private fun userPath(user: String, rest: String) = "/user/${Http.enc(user.trim())}" + if (rest.isEmpty()) "" else "/$rest"

    /**
     * One page, or a [ProviderException] that says why not; never tried again by itself. The session's
     * renewed cookies are kept. Any answer but a 2xx is said in one line ([failure]). A 406 (the site
     * refusing this client, #2310) comes back as a page with code [BLOCKED], for the caller to ask it
     * out of sight.
     */
    private suspend fun get(env: Env, path: String, user: String, s: Session, p: MusicProvider? = null, what: String = "profile", missingOk: Boolean = false): Fetched {
        val sent = headers(s, referer = if (path.startsWith(SEARCH_PATH) || path.startsWith("/music/")) "$SITE/" else null)
        val r = Http.send("GET", SITE + path, sent, maxRateLimitRetries = 0, retryServerErrors = false)
        if (r.code == BLOCKED) rateLimitedNow(env)
        // A track's page the site does not have is the usual "not found": no line for it.
        if (missingOk && r.code == 404) return Fetched(404, "", s.cookies != null)
        if (!r.ok) runCatching { env.log(LastFmProvider.SERVICE, failure("$what GET", r.code, r.body, r.headers, sent, user)) }
        if (s.cookies != null && p is LastFmProvider) {
            val renewed = r.headers.values("Set-Cookie")
            if (renewed.isNotEmpty()) runCatching { p.keepCookies(env, LastFmWebSession.merge(s.cookies, renewed)) }
        }
        return when {
            r.ok -> Fetched(r.code, r.body, s.cookies != null)
            // A browser check answered with a 403 (Cloudflare's way): a page that is not the list, not a refusal.
            r.code == 403 && challengeMarkers(r.body).isNotEmpty() -> Fetched(r.code, r.body, s.cookies != null)
            r.code == BLOCKED -> Fetched(r.code, r.body, s.cookies != null)
            r.code == 404 -> throw ProviderException(env.text("lastfm_web_no_user", user.trim()), code = 404)
            r.code == 429 || r.code == 403 -> {
                runCatching { env.log(LastFmProvider.SERVICE, "web: the site answered ${r.code}: stopped (${diagnostics(Fetched(r.code, r.body, s.cookies != null), user)})") }
                throw ProviderException(env.text("lastfm_web_refused", r.code), code = r.code)
            }
            else -> throw ProviderException("Last.fm (web): HTTP ${r.code}", code = r.code)
        }
    }

    // ------------------------------------------------------------------ parsing

    private val ROW = Regex("""<tr\b[^>]*\bchartlist-row\b[^>]*>(.*?)</tr>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val NOW = Regex("""<tr\b[^>]*now-scrobbling""", RegexOption.IGNORE_CASE)
    private fun cell(name: String) = Regex("""<td\b[^>]*class="[^"]*\b$name\b[^"]*"[^>]*>(.*?)</td>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val NAME = cell("chartlist-name")
    private val ARTIST = cell("chartlist-artist")
    private val LINK = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val COUNT = Regex("""chartlist-count-bar-value[^>]*>\s*([\d.,\s  ]+)""", RegexOption.IGNORE_CASE)
    private val TAG = Regex("<[^>]+>")
    /** An opening tag with the track's data in it (the row's own, its play link's). */
    private val DATA_ATTR = Regex("""<[a-z]+\b[^>]*\bdata-(?:track|artist)-[a-z]+\s*=[^>]*>""", RegexOption.IGNORE_CASE)
    /** The user's library's way to a track's page: `/user/<name>/library/music/…` is `/music/…`. */
    private val LIBRARY_PREFIX = Regex("""^/user/[^/]+/library(?=/music/)""")
    private val CELL_CLASS = Regex("""<td\b[^>]*\bclass\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val OPEN_TAG = Regex("""<[a-z][a-z0-9]*\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val QUOTED = Regex(""""[^"]*"|'[^']*'""")
    private val ATTR_NAME = Regex("""([a-zA-Z_:][-\w:.]*)\s*=""")
    private val PAGE = Regex("""href="[^"]*[?&](?:amp;)?page=(\d+)""", RegexOption.IGNORE_CASE)
    private val TRACK_HREF = Regex("""^/music/([^/?#]+)/_/([^/?#]+)""")
    private const val SEARCH_PATH = "/search/tracks"
    /** The search page's word for nothing found (its "no data" box, or the sentence). */
    private val TRACK_PATH = Regex("""/music/([^/?#]+)/_/([^/?#]+)""")
    private val ARTIST_PATH = Regex("""/music/[^/?#]+""")
    private val CANONICAL = Regex("""<link\b[^>]*\brel\s*=\s*["']canonical["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val OG_URL = Regex("""<meta\b[^>]*\bproperty\s*=\s*["']og:url["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val H1_TITLE = Regex("""<h1\b[^>]*class="[^"]*\bheader-new-title\b[^"]*"[^>]*>(.*?)</h1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CRUMB = Regex("""<a\b([^>]*\bheader-new-crumb\b[^>]*)>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    /** The site's own header, menus, footer and scripts: never results. */
    private val SITE_CHROME = Regex("""<(header|nav|footer|script)\b[^>]*>.*?</\1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CLASS_ATTR = Regex("""\bclass\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val STRUCTURE_WORDS = Regex("result|track|chart|search", RegexOption.IGNORE_CASE)
    private val NO_RESULTS = Regex("""no-data-message|didn['’]t return any results|No results""", RegexOption.IGNORE_CASE)
    private val TITLE = Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val A_TAG = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
    /** The signed-in visitor's own links in the site's header and its menu: on every page, so never a sign of [user]'s profile. */
    private val OWN_NAV = Regex("""class\s*=\s*["'][^"']*\b(?:auth-link|auth-dropdown[\w-]*|user-nav[\w-]*|masthead[\w-]*)|data-analytics-label\s*=\s*["']profile["']""", RegexOption.IGNORE_CASE)
    /** Check pages: Last.fm's own ("Client Challenge", seen 9/12/2026) and Cloudflare's. */
    private val WAF = listOf("Access denied", "Not Acceptable", "Request blocked", "Request unsuccessful", "akamai", "Reference #", "Incapsula", "Sucuri", "Varnish", "Fastly error", "cloudflare")
    private val CHROME = Regex("""Chrome/\d+""")
    /** The site refusing this client (406 Not Acceptable): asked out of sight instead. */
    const val BLOCKED = 406
    private val CHALLENGE = listOf("Client Challenge", "challenge-platform", "cf-chl", "cf-browser-verification", "cf-turnstile", "cf_chl_opt", "Just a moment...")

    /**
     * The rows of a chart-list page (loved, library, top tracks, top artists). A row without a
     * readable name is counted in [Page.unreadable]; the one playing now is skipped. A page with no
     * chart list is an empty list only when it is plainly [user]'s profile (nothing loved yet), and
     * [NotAList] otherwise (a browser check, another layout).
     */
    fun parse(html: String, user: String): Page {
        if (!html.contains("chartlist", ignoreCase = true)) {
            if (challengeMarkers(html).isNotEmpty() || !profile(html, user)) throw NotAList()
            return Page(emptyList(), 0, 1)
        }
        return chart(html)
    }

    /** The rows of the chart list(s) of [html], the one playing now skipped, and the last page named. */
    private fun chart(html: String): Page {
        var bad = 0
        var shape: String? = null
        val rows = ROW.findAll(html).mapNotNull { m ->
            val open = m.value.substringBefore('>') + ">"
            if (NOW.containsMatchIn(open)) return@mapNotNull null
            // A row with no name cell and no track's name is no track (an ad's or a spacer's): skipped, not unreadable.
            if (!NAME.containsMatchIn(m.groupValues[1]) && !m.value.contains("data-track-name", ignoreCase = true)) return@mapNotNull null
            row(open, m.groupValues[1]) ?: run { bad++; if (shape == null) shape = shape(m.value); null }
        }.toList()
        val last = PAGE.findAll(html).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 1
        return Page(rows, bad, last, shape)
    }

    /**
     * What a row left out is made of, for the log: its cells' classes and the names of the attributes
     * in it (`data-track-name`, `title`...), never a value (no name, no address).
     */
    internal fun shape(tr: String): String {
        val cells = CELL_CLASS.findAll(tr).map { it.groupValues[1].trim().split(Regex("\\s+")).first() }.distinct().toList()
        // The values out first: only the names are said.
        val attrs = OPEN_TAG.findAll(tr).flatMap { ATTR_NAME.findAll(QUOTED.replace(it.groupValues[1], " ")).map { a -> a.groupValues[1].lowercase() } }.distinct().sorted().toList()
        return "cells: ${cells.ifEmpty { listOf("none") }.joinToString(" ")}; attributes: ${attrs.ifEmpty { listOf("none") }.joinToString(" ")}"
    }

    /**
     * Plainly [user]'s profile page: a link to `/user/<name>` that is not the signed-in visitor's own
     * link in the site's header (signed in, every page has that one), or the page's "no data" message.
     */
    private fun profile(html: String, user: String): Boolean {
        val names = setOf(Http.enc(user.trim()), user.trim()).joinToString("|") { Regex.escape(it) }
        val href = Regex("""href\s*=\s*["'](?:https://www\.last\.fm)?(?:/[a-z]{2}(?:-[a-z]{2})?)?/user/(?:$names)(?:[/?#][^"']*)?["']""", RegexOption.IGNORE_CASE)
        return html.contains("no-data-message", ignoreCase = true) ||
            A_TAG.findAll(html).any { m -> !OWN_NAV.containsMatchIn(m.value) && href.containsMatchIn(m.value) }
    }

    /**
     * One row ([open] its `<tr …>` tag, [tr] what it holds), read by what says the most and changes the
     * least (16/12: the name cell's first link came to carry no name, and every row was left out). The
     * title: the track's own data attribute (`data-track-name`, on the row or its play link, as every
     * chart list has had it), else the name cell's first link that names something (its title, else its
     * text), else the row's first link to the track's page, else the name in that page's address. The
     * artist: its cell's link, else `data-artist-name`, else the track's address. The address is the
     * track's page on the site (`/music/<artist>/_/<track>`, the user's library's `/user/<name>/library/music/…`
     * taken back to it: the id the loved list gives too); the name link's own on the artists' list.
     * Null when nothing names it (a row with no link and no data: left out, counted).
     */
    private fun row(open: String, tr: String): Row? {
        val whole = open + tr
        fun data(name: String) = DATA_ATTR.findAll(whole).firstNotNullOfOrNull { m ->
            XmlTokens.attributes(m.value)[name]?.trim()?.takeIf { it.isNotEmpty() }
        }
        val links = LINK.findAll(tr).map { XmlTokens.attributes(it.groupValues[1]) to it.groupValues[2] }.toList()
        fun named(attrs: Map<String, String>, inner: String) = attrs["title"]?.trim()?.takeIf { it.isNotEmpty() } ?: text(inner).trim().takeIf { it.isNotEmpty() }
        val nameCell = NAME.find(tr)?.groupValues?.get(1)
        val nameLinks = nameCell?.let { c -> LINK.findAll(c).map { XmlTokens.attributes(it.groupValues[1]) to it.groupValues[2] }.toList() }.orEmpty()
        val nameLink = nameLinks.firstOrNull { (a, inner) -> named(a, inner) != null }
        // The track's page (the user's library's address taken back to the site's): the name cell's link
        // to it as before (the same ids), else the row's first link to it, else its data.
        val trackLink = links.firstOrNull { (a, _) -> trackPath(a["href"]) != null }
        val path = nameLinks.firstNotNullOfOrNull { (a, _) -> trackPath(a["href"]) } ?: trackPath(trackLink?.first?.get("href")) ?: trackPath(data("data-track-url"))
        val title = data("data-track-name")
            ?: nameLink?.let { (a, inner) -> named(a, inner) }
            ?: trackLink?.let { (a, inner) -> named(a, inner) }
            ?: path?.let { TRACK_PATH.matchEntire(it)?.groupValues?.get(2)?.let(::pathName) }
            ?: return null
        val artist = ARTIST.find(tr)?.groupValues?.get(1)?.let { LINK.find(it) }?.let { a -> named(XmlTokens.attributes(a.groupValues[1]), a.groupValues[2]) }
            ?: data("data-artist-name")
            ?: path?.let { TRACK_PATH.matchEntire(it)?.groupValues?.get(1)?.let(::pathName) }
            ?: ""
        // No track's page (the artists' list): the name link's own address, as before.
        val href = nameLink?.first?.get("href") ?: nameLinks.firstOrNull()?.first?.get("href") ?: ""
        val url = when {
            path != null -> SITE + path
            href.startsWith("/") -> SITE + href
            href.startsWith("https://") -> href
            else -> ""
        }
        val plays = COUNT.find(tr)?.groupValues?.get(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        return Row(title, artist, url, plays)
    }

    /** `/music/<artist>/_/<track>` from a link to a track's page, the site's or the user's library's; null for any other. */
    private fun trackPath(href: String?): String? {
        val h = XmlTokens.unescape(href ?: return null).removePrefix(SITE).substringBefore('?').substringBefore('#')
            .replace(LIBRARY_PREFIX, "")
        return TRACK_PATH.matchEntire(h)?.value
    }

    private fun text(html: String) = XmlTokens.unescape(TAG.replace(html, "")).replace(Regex("\\s+"), " ")

    /** A name as Last.fm writes it in its paths: "+" for a space, the rest percent-encoded. */
    private fun pathName(s: String): String = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s).trim()
}
