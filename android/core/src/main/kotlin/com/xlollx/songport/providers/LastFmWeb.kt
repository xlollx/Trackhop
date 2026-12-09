package com.xlollx.songport.providers

import com.xlollx.songport.ai.ArtistMixSource
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.XmlTokens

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
 * Gentle: one page at a time, [PAGE_GAP_MS] between two pages, at most [MAX_PAGES] pages a list, the
 * app's own User-Agent; a 429 or 403 (or a page that is not the list: a browser check) stops the read
 * at once with a plain message, nothing is tried again by itself. The pages are parsed defensively
 * ([parse]): a row that cannot be read is left out and counted in the log.
 */
object LastFmWeb {
    const val SITE = "https://www.last.fm"
    /** Pages of one list read at most: 50 rows each. */
    const val MAX_PAGES = 20
    const val PAGE_GAP_MS = 1_000L

    /** On where the unofficial sources are allowed: set at start by those builds only. */
    @Volatile var enabled: Boolean = false

    /** One row of a chart list: a track (or, on the artists page, an artist in [title] with [artist] empty). */
    data class Row(val title: String, val artist: String, val url: String, val plays: Int = 0)

    /** One page as read: its rows, the rows left out, and the last page the pagination names (1 when none). */
    data class Page(val rows: List<Row>, val unreadable: Int, val lastPage: Int)

    /** The page was not the list: a browser check, a sign-in, another layout. */
    class NotAList : Exception("not a list page")

    /** The period names of the library pages, for Last.fm's periods (Listening.lastFmPeriod). */
    fun datePreset(period: String): String = when (period) {
        "7day" -> "LAST_7_DAYS"; "1month" -> "LAST_30_DAYS"; "3month" -> "LAST_90_DAYS"
        "6month" -> "LAST_180_DAYS"; "12month" -> "LAST_365_DAYS"; else -> "ALL"
    }

    // ------------------------------------------------------------------ reading

    /** The loved tracks, every page up to [MAX_PAGES]. */
    suspend fun loved(env: Env, p: MusicProvider, user: String): List<Track> =
        tracks(env, p, "loved tracks", userPath(user, "loved"), user, Int.MAX_VALUE)

    /** The most played tracks of [period] (Last.fm's period names), at most [limit]. */
    suspend fun topTracks(env: Env, p: MusicProvider, user: String, period: String, limit: Int): List<Track> =
        topPlays(env, p, user, period, limit).map { it.track }

    /** The latest scrobbles, the most recent first, at most [limit] (the one playing now is not one). */
    suspend fun recent(env: Env, p: MusicProvider, user: String, limit: Int): List<Track> =
        tracks(env, p, "recent tracks", userPath(user, "library"), user, limit, distinct = true)

    /** The most played tracks of [period] with their scrobbles, for the Wrapped. */
    suspend fun topPlays(env: Env, p: MusicProvider, user: String, period: String, limit: Int): List<Listening.Play> =
        rows(env, p, "top tracks", userPath(user, "library/tracks") + "?date_preset=${datePreset(period)}", user, limit)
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
        get(env, userPath(user, ""), user)
        return true
    }

    private suspend fun tracks(env: Env, p: MusicProvider, what: String, path: String, user: String, limit: Int, distinct: Boolean = false): List<Track> {
        val ts = rows(env, p, what, path, user, limit).map(::track)
        return if (distinct) ts.distinctBy { it.id } else ts
    }

    /** A track as the API gives it when it has no MusicBrainz id: its page is its id (the same in both). */
    private fun track(r: Row) = Track(id = r.url.ifEmpty { "${r.title}|${r.artist}" }, title = r.title, artists = listOfNotNull(r.artist.takeIf { it.isNotEmpty() }))

    /** Every row of a list, page after page (gently), up to [limit] rows and [MAX_PAGES] pages; the counts go to the log. */
    private suspend fun rows(env: Env, p: MusicProvider, what: String, path: String, user: String, limit: Int): List<Row> {
        val out = ArrayList<Row>()
        var unreadable = 0
        var page = 1
        var last = 1
        while (true) {
            if (page > 1) Http.pause(PAGE_GAP_MS)
            val sep = if ('?' in path) '&' else '?'
            val html = get(env, if (page == 1) path else "$path${sep}page=$page", user)
            val parsed = try { parse(html, user) } catch (_: NotAList) {
                runCatching { env.log(p.id, "web: $what page $page is not the list (a browser check?): stopped") }
                throw ProviderException(env.text("lastfm_web_unreadable"))
            }
            out += parsed.rows
            unreadable += parsed.unreadable
            last = maxOf(last, parsed.lastPage)
            if (parsed.rows.isEmpty() || out.size >= limit || page >= last || page >= MAX_PAGES) break
            page++
        }
        val kept = out.take(limit)
        ConnectorLog.listed(env, p, "web $what ($page page(s))", kept.size, unreadable = unreadable)
        return kept
    }

    private fun userPath(user: String, rest: String) = "/user/${Http.enc(user.trim())}" + if (rest.isEmpty()) "" else "/$rest"

    /** One page, or a [ProviderException] that says why not; never tried again by itself. */
    private suspend fun get(env: Env, path: String, user: String): String {
        val r = Http.send(
            "GET", SITE + path,
            mapOf("User-Agent" to ArtistMixSource.userAgent, "Accept" to "text/html", "Accept-Language" to "en"),
            maxRateLimitRetries = 0, retryServerErrors = false,
        )
        return when {
            r.ok -> r.body
            r.code == 404 -> throw ProviderException(env.text("lastfm_web_no_user", user.trim()), code = 404)
            r.code == 429 || r.code == 403 -> {
                runCatching { env.log(LastFmProvider.SERVICE, "web: the site answered ${r.code}: stopped") }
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
    private val PAGE = Regex("""href="[^"]*[?&](?:amp;)?page=(\d+)""", RegexOption.IGNORE_CASE)
    private val TRACK_HREF = Regex("""^/music/([^/?#]+)/_/([^/?#]+)""")

    /**
     * The rows of a chart-list page (loved, library, top tracks, top artists). A row without a
     * readable name is counted in [Page.unreadable]; the one playing now is skipped. A page with no
     * chart list is an empty list only when it is plainly [user]'s profile (nothing loved yet), and
     * [NotAList] otherwise (a browser check, another layout).
     */
    fun parse(html: String, user: String): Page {
        if (!html.contains("chartlist", ignoreCase = true)) {
            val profile = html.contains("/user/${Http.enc(user.trim())}", ignoreCase = true) || html.contains("/user/${user.trim()}", ignoreCase = true)
            if (!profile || html.contains("Client Challenge", ignoreCase = true)) throw NotAList()
            return Page(emptyList(), 0, 1)
        }
        var bad = 0
        val rows = ROW.findAll(html).mapNotNull { m ->
            if (NOW.containsMatchIn(m.value.substringBefore('>') + ">")) return@mapNotNull null
            row(m.groupValues[1]) ?: run { bad++; null }
        }.toList()
        val last = PAGE.findAll(html).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 1
        return Page(rows, bad, last)
    }

    private fun row(tr: String): Row? {
        val nameLink = NAME.find(tr)?.groupValues?.get(1)?.let { LINK.find(it) } ?: return null
        val attrs = XmlTokens.attributes(nameLink.groupValues[1])
        val href = attrs["href"].orEmpty()
        val title = (attrs["title"] ?: text(nameLink.groupValues[2])).trim().ifEmpty { return null }
        val fromHref = TRACK_HREF.find(href)
        val artist = ARTIST.find(tr)?.groupValues?.get(1)?.let { LINK.find(it) }?.let { a -> (XmlTokens.attributes(a.groupValues[1])["title"] ?: text(a.groupValues[2])).trim() }
            ?: fromHref?.groupValues?.get(1)?.let(::pathName)
            ?: ""
        val url = when {
            href.startsWith("/") -> SITE + href
            href.startsWith("https://") -> href
            else -> ""
        }
        val plays = COUNT.find(tr)?.groupValues?.get(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        return Row(title, artist, url, plays)
    }

    private fun text(html: String) = XmlTokens.unescape(TAG.replace(html, "")).replace(Regex("\\s+"), " ")

    /** A name as Last.fm writes it in its paths: "+" for a space, the rest percent-encoded. */
    private fun pathName(s: String): String = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s).trim()
}
