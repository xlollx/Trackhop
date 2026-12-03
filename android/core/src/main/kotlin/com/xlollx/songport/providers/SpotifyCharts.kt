package com.xlollx.songport.providers

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.serialization.json.JsonElement

/**
 * Spotify's own charts (charts.spotify.com) as one more provider of the Charts source, read with the
 * signed-in Spotify (web) session. Unofficial like that connector, so only where it exists: the
 * GitHub and F-Droid app and Desktop/Docker. Google Play never sets a [reader], and [ChartsProvider]
 * then lists nothing of this.
 *
 * The platform brings the [Reader] (the app through the built-in connectors, the server through its
 * Spotify (web) cookies); what is asked and parsed is here. The entries carry `trackMetadata.trackUri`:
 * the tracks are Spotify's own ids, so a sync into Spotify is exact and any other service matches
 * them as usual.
 *
 * The site wants each account to accept its terms once (`/auth/v0/userprofile/onboarding` answers 404
 * until then). That is never done silently: the person turns the source on in Services, Charts after
 * reading what it means ([acceptTerms]); without that the charts are not read (a [TERMS_NEEDED] error).
 */
object SpotifyCharts {
    /** The playlist id of a Spotify chart in [ChartsProvider]: this and the chart's alias. */
    const val PREFIX = "spchart:"

    /** What the platform can do against charts.spotify.com for this user; every call is the signed-in session's. */
    interface Reader {
        /** A Spotify (web) account is connected here and this build may use it for charts. */
        fun available(ctx: Env): Boolean
        /** The raw JSON of `/auth/v1/overview/{country}` (a two-letter code or GLOBAL). */
        suspend fun overview(ctx: Env, country: String): String
        /** The raw JSON of `/auth/v0/charts/{alias}/latest`. */
        suspend fun chart(ctx: Env, alias: String): String
        /** False when the site answers 404 to the onboarding GET (the account has not used it). */
        suspend fun onboarded(ctx: Env): Boolean
        /** The site's POST of the signed terms; only called after [acceptTerms]. */
        suspend fun accept(ctx: Env)
    }

    /** Set at start by the builds that have the Spotify (web) session; null on Google Play. */
    @Volatile var reader: Reader? = null

    /**
     * The reader a build installs: [make]'s where the Spotify (web) connector is built in ([builtIn]: the GitHub and
     * F-Droid app; Desktop and Docker unless official routes only), none on Google Play, even with a connector plugin.
     */
    fun readerFor(builtIn: Boolean, make: () -> Reader): Reader? = if (builtIn) make() else null

    /** [ProviderException.code] of "the person has to accept charts.spotify.com's terms first" (the message is worded for them). */
    const val TERMS_NEEDED = 451
    private fun termsNeeded(ctx: Env) = ProviderException(ctx.text("charts_spotify_needs_terms"), code = TERMS_NEEDED)

    // ---- the person's choices, kept per user in the key-value store

    private fun kv(ctx: Env) = ctx.keyValues("spotify_charts")
    fun enabled(ctx: Env): Boolean = kv(ctx)["enabled"] == "1"
    fun setEnabled(ctx: Env, on: Boolean) { kv(ctx)["enabled"] = if (on) "1" else "0" }
    fun termsAccepted(ctx: Env): Boolean = kv(ctx)["terms"] == "1"
    /** The person agreed to the site's terms in Trackhop: the source is on, and the first-visit step may be sent. */
    fun acceptTerms(ctx: Env) { kv(ctx)["terms"] = "1"; setEnabled(ctx, true) }
    /** The country of the charts offered (a code, or GLOBAL); the user's own where the site has it, else GLOBAL. */
    fun country(ctx: Env): String = kv(ctx)["country"]?.takeIf { it == GLOBAL || it.matches(Regex("[A-Z]{2}")) } ?: ""
    fun setCountry(ctx: Env, code: String) { kv(ctx)["country"] = code.uppercase() }

    /** Offered here and now: the build has the reader, the account is connected, the person turned it on. */
    fun offered(ctx: Env): Boolean = reader?.let { it.available(ctx) && enabled(ctx) } == true

    const val GLOBAL = "GLOBAL"

    // ---- what the site answers

    data class Chart(val alias: String, val title: String, val section: String, val recurrence: String, val city: String, val country: String)
    data class Overview(val countries: List<Pair<String, String>>, val charts: List<Chart>)
    data class Entries(val title: String, val recurrence: String, val tracks: List<Track>)

    /**
     * `/auth/v1/overview/{COUNTRY}`: countryFilters[{code, readableName}] and sections[{title, charts[{chartMetadata}]}].
     * The charts of songs only: an album chart (its entries are albums) is left out, as a sync takes songs.
     */
    fun parseOverview(body: String): Overview {
        val j = parseJson(body)
        val countries = j["countryFilters"].arr.mapNotNull { c ->
            val code = c["code"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            code to (c["readableName"].str?.trim()?.takeIf { it.isNotEmpty() } ?: code)
        }
        val seen = HashSet<String>()
        val charts = j["sections"].arr.flatMap { s ->
            val section = s["title"].str?.trim().orEmpty()
            s["charts"].arr.mapNotNull { c -> chartOf(c["chartMetadata"], section) }
        }.filter { seen.add(it.alias) }
        return Overview(countries, charts)
    }

    private fun chartOf(m: JsonElement?, section: String): Chart? {
        val alias = m["alias"].str?.takeIf { it.matches(ALIAS) } ?: return null
        val type = m["entityType"].str.orEmpty()
        if (isAlbumChart(alias, type)) return null
        val d = m["dimensions"]
        return Chart(
            alias = alias, title = m["readableTitle"].str?.trim()?.takeIf { it.isNotEmpty() } ?: alias, section = section,
            recurrence = d["recurrence"].str.orEmpty().ifEmpty { recurrenceOf(alias) },
            city = d["city"].str.orEmpty(), country = d["country"].str.orEmpty(),
        )
    }

    private val ALIAS = Regex("[a-z0-9][a-z0-9_-]{0,100}")
    private fun isAlbumChart(alias: String, entityType: String) = alias.startsWith("album") || entityType.contains("album", ignoreCase = true)

    /** The chart's recurrence when the answer does not say: its alias ends with it ("regional-it-daily"). */
    private fun recurrenceOf(alias: String) = if (alias.endsWith("-weekly")) "WEEKLY" else if (alias.endsWith("-daily")) "DAILY" else ""

    /**
     * `/auth/v0/charts/{alias}/latest`: displayChart.chartMetadata and entries[{chartEntryData, trackMetadata}],
     * in rank order. A song without a Spotify track uri, or one the site marks as lacking required fields, is left out.
     */
    fun parseChart(body: String): Entries {
        val j = parseJson(body)
        val meta = j["displayChart"]["chartMetadata"]
        val tracks = j["entries"].arr.mapNotNull { e ->
            if (e["missingRequiredFields"]?.toString() == "true") return@mapNotNull null
            val t = e["trackMetadata"]
            val uri = t["trackUri"].str?.takeIf { it.startsWith("spotify:track:") } ?: return@mapNotNull null
            val id = uri.removePrefix("spotify:track:").takeIf { it.matches(Regex("[A-Za-z0-9]+")) } ?: return@mapNotNull null
            val title = t["trackName"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Track(
                id = id, title = title, uri = uri,
                artists = t["artists"].arr.mapNotNull { a -> (a["name"].str ?: a.str)?.trim()?.takeIf { it.isNotEmpty() } },
                year = t["releaseDate"].str?.take(4)?.toIntOrNull() ?: 0,
            )
        }.distinctBy { it.id }
        val alias = meta["alias"].str.orEmpty()
        return Entries(
            title = meta["readableTitle"].str?.trim().orEmpty(),
            recurrence = meta["dimensions"]["recurrence"].str.orEmpty().ifEmpty { recurrenceOf(alias) },
            tracks = tracks,
        )
    }

    /** How often a sync from a chart is worth running: the chart renews itself once a week or once a day. */
    fun schedule(recurrence: String?, alias: String? = null): Schedule {
        val r = recurrence.orEmpty().ifEmpty { alias?.let { recurrenceOf(it) }.orEmpty() }
        return if (r.equals("WEEKLY", ignoreCase = true)) Schedule.WEEKLY else Schedule.DAILY
    }

    /** The schedule for a chart's playlist id in [ChartsProvider], null for any other. */
    fun scheduleFor(playlistId: String?): Schedule? =
        playlistId?.takeIf { it.startsWith(PREFIX) }?.let { schedule(null, it.removePrefix(PREFIX)) }

    fun isChart(playlistId: String) = playlistId.startsWith(PREFIX)
    fun alias(playlistId: String): String = playlistId.removePrefix(PREFIX).also { require(it.matches(ALIAS)) { "chart" } }

    // ---- through the reader, with a day's memory of the overviews

    private val overviews = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Overview>>()
    /** Tests: forget what was listed. */
    internal fun forget() { overviews.clear() }

    private suspend fun overviewOf(ctx: Env, r: Reader, country: String): Overview {
        val key = ctx.dataDir.path + "|" + country
        overviews[key]?.let { (at, o) -> if (System.currentTimeMillis() - at < 6 * 3_600_000L && o.charts.isNotEmpty()) return o }
        return parseOverview(r.overview(ctx, country)).also { overviews[key] = System.currentTimeMillis() to it }
    }

    /** The countries the site has charts for (name by code), from the world overview. Empty when not offered. */
    suspend fun countries(ctx: Env): List<Pair<String, String>> {
        val r = reader?.takeIf { it.available(ctx) } ?: return emptyList()
        return runCatching { overviewOf(ctx, r, GLOBAL).countries }.getOrDefault(emptyList())
    }

    /** The country whose charts are listed: the person's choice, else [fallback] (the user's own) if the site has it, else GLOBAL. */
    suspend fun chosenCountry(ctx: Env, fallback: String): String {
        country(ctx).takeIf { it.isNotEmpty() }?.let { return it }
        val own = fallback.uppercase()
        return if (own.matches(Regex("[A-Z]{2}")) && countries(ctx).any { it.first == own }) own else GLOBAL
    }

    /**
     * The charts to list: the world's and the chosen country's, in the site's order, named "Section · title"
     * where the site's sections differ. Nothing unless [offered]; a failure (the session ended, the site changed) lists nothing
     * and is logged, so the other charts stay.
     */
    suspend fun playlists(ctx: Env, fallbackCountry: String): List<Playlist> {
        if (!offered(ctx)) return emptyList()
        val r = reader ?: return emptyList()
        return try {
            val cc = chosenCountry(ctx, fallbackCountry)
            val lists = listOf(cc, GLOBAL).distinct().map { overviewOf(ctx, r, it) }
            lists.flatMap { it.charts }.distinctBy { it.alias }.map { c ->
                Playlist(PREFIX + c.alias, ctx.text("charts_spotify_name", chartName(c)), -1)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            ctx.log("charts", "Spotify charts not listed: ${e.message ?: e.javaClass.simpleName}")
            emptyList()
        }
    }

    internal fun chartName(c: Chart): String =
        if (c.section.isBlank() || c.title.contains(c.section, ignoreCase = true)) c.title else "${c.section} · ${c.title}"

    /** The chart's name as listed (from the overviews read), else its alias: no call of its own. */
    fun nameOf(playlistId: String): String {
        val alias = alias(playlistId)
        return overviews.values.firstNotNullOfOrNull { (_, o) -> o.charts.firstOrNull { it.alias == alias } }?.let { chartName(it) } ?: alias
    }

    /** A chart's songs. Throws [termsNeeded] until the person agreed to the site's terms and the site wants them. */
    suspend fun tracks(ctx: Env, playlistId: String): Entries {
        val r = reader?.takeIf { it.available(ctx) } ?: throw ProviderException(ctx.text("charts_spotify_unavailable"), code = 404)
        val alias = alias(playlistId)
        if (!enabled(ctx)) throw termsNeeded(ctx)
        if (!r.onboarded(ctx)) {
            if (!termsAccepted(ctx)) throw termsNeeded(ctx)
            r.accept(ctx)
        }
        return parseChart(r.chart(ctx, alias))
    }
}
