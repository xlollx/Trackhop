package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Concerts
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * Concerts of a playlist's artists ([Concerts]) on the page (Tools › Concerts), in the API
 * (GET /api/v1/concerts) and, through it, the command line and MCP. Only when asked: nothing runs
 * on a schedule. The Ticketmaster key is the server's own setting (Settings), or the container's
 * TICKETMASTER_API_KEY; without one, MusicBrainz's dates alone.
 */
internal object ConcertTexts {
    val QUOTA get() = tx("web_todays_ticketmaster_limit_is")
    val REFUSED get() = tx("web_ticketmaster_refused_the_key_check")
    val NO_KEY get() = tx("web_ticketmaster_needs_your_own_free")
    val GAP_IT get() = tx("web_in_italy_concerts_sold_only_on")
    val GAP get() = tx("concerts_coverage")
    val UNOFFICIAL get() = tx("concerts_sources_unofficial")
    /** Only where a browser of the app's own reads TicketOne's pages: the iPhone, as Android. */
    val TICKETONE get() = tx("concerts_sources_ticketone")

    /** Where a date's tickets are, as its link says. */
    fun tickets(s: Concerts.Source, url: String = ""): String = when (s) {
        Concerts.Source.TICKETMASTER -> tx("concerts_on_ticketmaster")
        Concerts.Source.SITE -> Concerts.siteName(url).ifEmpty { s.label }
        Concerts.Source.VIVATICKET -> tx("concerts_on_vivaticket")
        Concerts.Source.TICKETONE -> tx("concerts_on_ticketone")
        Concerts.Source.SPOTIFY -> tx("web_on_spotify_unofficial")
        else -> s.label
    }

    /** Some dates come from an unofficial ticket site (Spotify's are told by [spotify]). */
    fun unofficial(r: Concerts.Result) = r.artists.any { a -> a.events.any { e -> e.source.unofficialSite || e.alsoOn.any { it.source.unofficialSite } } }

    /** Spotify (web)'s dates, read with the user's own sign-in (Features.v2). */
    val SPOTIFY get() = tx("web_spotifys_dates_are_read_with_your")

    fun spotify(r: Concerts.Result) = r.artists.any { a -> a.events.any { e -> e.source == Concerts.Source.SPOTIFY || e.alsoOn.any { it.source == Concerts.Source.SPOTIFY } } }

    fun ticketOne(r: Concerts.Result) = r.artists.any { a -> a.events.any { e -> e.source == Concerts.Source.TICKETONE || e.alsoOn.any { it.source == Concerts.Source.TICKETONE } } }

    private val Concerts.Source.unofficialSite: Boolean get() = unofficial && this != Concerts.Source.SPOTIFY && this != Concerts.Source.TICKETONE

    fun limited(shown: Int, total: Int) = tx("web_only_the_artists_the_playlist_holds", shown, total)

    /** The notes a result comes with, in the order they matter. */
    fun notes(r: Concerts.Result): List<String> = listOfNotNull(
        QUOTA.takeIf { r.quotaHit }, REFUSED.takeIf { r.keyRefused }, NO_KEY.takeIf { !r.ticketmaster },
        limited(r.artists.size, r.total).takeIf { r.total > r.artists.size },
        if (Concerts.ticketOneGap(r.country) && !r.ticketOneRead) GAP_IT else GAP,
    )
}

private const val UI_COUNTRY = "concertsCountry"

/** The country the page starts from: the last one chosen here, else the server's language's. */
private fun Web.startCountry(): String =
    Concerts.country(env.keyValues("ui")[UI_COUNTRY]) ?: Concerts.defaultCountry(null, null, Locale.getDefault())

private fun Web.canReadForConcerts(p: MusicProvider) =
    (!p.requiresAuth || p.isConnected(env)) && !p.linkOnly && p.category != com.xlollx.songport.providers.ServiceCatalog.Category.LISTENING

/** The services a playlist can come from: the connected ones, and File. */
private fun Web.readableForConcerts(): List<MusicProvider> =
    (Providers.connectors() + LocalFilesProvider).distinctBy { it.id }.filter { canReadForConcerts(it) }

private suspend fun Web.playlistsOf(p: MusicProvider): List<Playlist> = p.libraryEntries(env, false) + p.playlists(env)

/** Looks the playlist's artists up: what the page's task and the API both run. */
private suspend fun Web.concertsOf(p: MusicProvider, playlistId: String, country: String, picked: Set<String>? = null, progress: (Int, Int) -> Unit = { _, _ -> }): Concerts.Result {
    val artists = ArtistPicks.chosen(p.tracks(env, playlistId), picked)
    // Spotify (web) is asked too where this person has it connected (Features.v2): foreground only.
    val r = SpotifyConcertsServer.asking(env) { Concerts.find(env, artists, country, whole = picked == null, progress = progress) }
    env.log("concerts", "${p.label(env)} / $playlistId in ${r.country}: ${r.artists.count { it.events.isNotEmpty() }} of ${r.artists.size} artists with dates")
    return r
}

internal fun concertsJson(r: Concerts.Result): JsonObject = buildJsonObject {
    put("country", r.country)
    put("artistsInPlaylist", r.total)
    put("artistsLookedUp", r.artists.size)
    put("ticketmaster", r.ticketmaster)
    put("ownKey", r.ownKey)
    put("quotaReached", r.quotaHit)
    put("keyRefused", r.keyRefused)
    put("notes", JsonArray(ConcertTexts.notes(r).map { JsonPrimitive(it) }))
    put("artists", JsonArray(r.artists.map { a ->
        buildJsonObject {
            put("artist", a.artist)
            put("events", JsonArray(a.events.map { e ->
                buildJsonObject {
                    put("date", e.date); put("time", e.time?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("city", e.city); put("venue", e.venue); put("country", e.country)
                    put("name", e.name); put("url", e.url); put("source", e.source.label); put("unofficial", e.source.unofficial)
                    put("alsoOn", JsonArray(e.alsoOn.map { l -> buildJsonObject { put("source", l.source.label); put("url", l.url); put("unofficial", l.source.unofficial) } }))
                }
            }))
            put("searches", JsonArray(a.searches.map { l ->
                buildJsonObject { put("site", l.site ?: tx("concerts_official_site")); put("url", l.url) }
            }))
        }
    }))
    put("attribution", (if (r.ticketmaster) tx("web_concert_data_from_ticketmaster_and") else tx("web_concert_data_from_musicbrainz")) +
        (if (ConcertTexts.unofficial(r)) " " + ConcertTexts.UNOFFICIAL else "") + (if (ConcertTexts.ticketOne(r)) " " + ConcertTexts.TICKETONE else "") + (if (ConcertTexts.spotify(r)) " " + ConcertTexts.SPOTIFY else ""))
}

/** GET /api/v1/concerts?service=&playlist=&country= */
internal fun Web.apiConcerts(method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("concerts") || method != "GET") return false
    val able = readableForConcerts()
    val asked = query["service"] ?: query["connector"]
    val p = if (asked != null) Providers.byId(asked)?.takeIf { canReadForConcerts(it) } ?: return true.also { error(404, "No connected service \"$asked\": see GET /api/v1/services.") }
        else able.singleOrNull() ?: return true.also { error(400, "Say which service: ?service= one of ${able.joinToString(", ") { it.id }}.") }
    val wanted = query["playlist"]?.trim()?.takeIf { it.isNotEmpty() } ?: return true.also { error(400, "Say which playlist: ?playlist= its id or name (GET /api/v1/services/${p.id}/playlists).") }
    val country = query["country"]?.let { Concerts.country(it) ?: return true.also { _ -> error(400, "\"country\" is a two-letter country code: IT, US, DE...") } } ?: startCountry()
    val r = runCatching {
        runBlocking {
            val lists = playlistsOf(p)
            val pl = lists.firstOrNull { it.id == wanted } ?: lists.filter { it.name.equals(wanted, ignoreCase = true) }.singleOrNull()
                ?: return@runBlocking null
            concertsOf(p, pl.id, country, ArtistPicks.of(emptyList(), query["artists"]))
        }
    }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
        ?: return true.also { error(404, "No playlist \"$wanted\" on ${p.label(env)} (or more than one with that name: use its id).") }
    json(200, concertsJson(r))
    return true
}

/** Tools › Concerts: a service, a playlist and a country, then the dates as a background task. */
internal fun Web.concertsPage(r: Web.Req) {
    val title = tx("alerts_chip_concerts")
    val params = if (r.method == "POST") r.form else r.query
    val body = StringBuilder(notice(r))
    val able = readableForConcerts()
    if (able.isEmpty()) {
        body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val about = ToolLook.about(th("web_the_upcoming_concerts_of_a_2", keyLine()))
    val service = params["service"]?.let { id -> able.firstOrNull { it.id == id } }
    if (service == null) {
        val opts = able.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append(ToolLook.look("""<form method="get" action="/tools/concerts" class="card wt-form"><label>${th("editor_provider")}</label><select name="service">$opts</select><p class="wt-do"><button>${th("diy_next")}</button></p></form>$about"""))
        return send(r.ex, 200, page(title, body.toString()))
    }
    val lists = runCatching { runBlocking { playlistsOf(service) } }
        .getOrElse { return send(r.ex, 200, page(title, """<div class="card err">${h(it.message)}</div>""")) }
    val playlist = params["playlist"]?.let { id -> lists.firstOrNull { it.id == id } }
    if (r.method == "POST" && playlist != null) {
        val picked = pickedArtists(r)
        val country = Concerts.country(params["country"]) ?: startCountry()
        env.keyValues("ui")[UI_COUNTRY] = country
        val task = Tasks.start(title, "/tools/concerts?service=${q(service.id)}&playlist=${q(playlist.id)}", { env.log("concerts", it) }, env.owner, env.marks) { t ->
            t.progress = tx("web_reading_the_playlist")
            val res = concertsOf(service, playlist.id, country, picked) { done, total -> t.progress = tx("web_artist_of", minOf(done + 1, total), total) }
            concertsHtml(playlist.name, res)
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val here = Language.locale
    val chosen = startCountry()
    val countries = Locale.getISOCountries().map { it to Locale("", it).getDisplayCountry(here) }.sortedBy { it.second }
        .joinToString("") { (c, n) -> """<option value="$c"${if (c == chosen) " selected" else ""}>${h(n)}</option>""" }
    val opts = lists.joinToString("") { p -> """<option value="${h(p.id)}"${if (p.id == playlist?.id) " selected" else ""}>${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
    body.append(ToolLook.look("""<form method="post" action="/tools/concerts" class="card wt-form"><input type="hidden" name="service" value="${h(service.id)}">
<label>${th("web_playlist_on", h(service.label(env)))}</label><select name="playlist" data-find>$opts</select>
<label>${th("charts_spotify_country")}</label><select name="country">$countries</select>
${artistPickFields(r, service, playlist?.id)}
<p class="wt-do"><button>${th("concerts_find")}</button> <a class="button secondary" href="/tools/concerts">${th("web_another_service")}</a></p></form>$about"""))
    send(r.ex, 200, page(title, body.toString()))
}

private fun Web.keyLine(): String = when {
    Concerts.ownKey(env) != null -> tx("web_ticketmaster_your_own_key")
    Concerts.key(env) != null -> tx("web_ticketmaster_the_key_given_to_this")
    else -> """${th("web_no_ticketmaster_key_musicbrainz", """<a href="/settings#ticketmaster">""")}"""
}

/** The result of a search, as the task's page shows it. */
private fun concertsHtml(playlist: String, r: Concerts.Result): String = ToolLook.look(buildString {
    append("""<p class="muted wt-all">${h(playlist)} · ${h(Locale("", r.country).getDisplayCountry(Language.locale))}</p>""")
    append("""<div class="card wt-t1">""")
    ConcertTexts.notes(r).forEach { append("""<p class="muted">${h(it)}</p>""") }
    if (r.quotaHit || r.keyRefused || !r.ticketmaster || r.total > r.artists.size) append("""<p><a href="/settings#ticketmaster">${th("concerts_key_title")}</a></p>""")
    append("</div>")
    val (dated, without) = r.artists.partition { it.events.isNotEmpty() }
    if (dated.isEmpty()) append("""<div class="wt-none"><p>${th("concerts_none_found")}</p></div>""")
    dated.forEach { a ->
        append("""<div class="wt-h"><h2 class="wt-t">${h(a.artist)}</h2></div><div class="card wt-l">""")
        a.events.forEach { e ->
            val where = listOf(e.city, e.venue).filter { it.isNotBlank() }.joinToString(" · ")
            // A date without a web link (none given, or not http/https) says its source as plain text.
            val source = (if (e.url.isBlank()) h(e.source.label) else """<a href="${h(e.url)}" rel="noopener noreferrer" target="_blank">${h(ConcertTexts.tickets(e.source, e.url))}</a>""") +
                e.alsoOn.joinToString("") { l -> """ · <a href="${h(l.url)}" rel="noopener noreferrer" target="_blank">${h(ConcertTexts.tickets(l.source, l.url))}</a>""" }
            append("""<div class="wt-s"><b>${h(e.date)}${e.time?.let { " " + h(it) } ?: ""}</b><small>${h(where)}</small><small>$source</small></div>""")
        }
        append("</div>")
    }
    if (without.isNotEmpty()) {
        append("""<div class="wt-h"><div><h2 class="wt-t">${thp("concerts_no_dates", without.size, without.size)}</h2><small>${th("web_search_the_ticket_sites_yourself")}</small></div></div><div class="card wt-l">""")
        without.forEach { a ->
            append("""<div class="wt-s"><b>${h(a.artist)}</b><small>""")
            append(a.searches.joinToString(" · ") { l -> """<a href="${h(l.url)}" rel="noopener noreferrer" target="_blank">${h(l.site ?: tx("concerts_official_site"))}</a>""" })
            append("</small></div>")
        }
        append("</div>")
    }
    append("""<p class="muted wt-foot">${if (r.ticketmaster) th("web_concert_data_from_ticketmaster_and") else th("web_concert_data_from_musicbrainz")}</p>""")
    if (ConcertTexts.unofficial(r)) append("""<p class="muted wt-foot">${h(ConcertTexts.UNOFFICIAL)}</p>""")
    if (ConcertTexts.ticketOne(r)) append("""<p class="muted wt-foot">${h(ConcertTexts.TICKETONE)}</p>""")
    if (ConcertTexts.spotify(r)) append("""<p class="muted wt-foot">${h(ConcertTexts.SPOTIFY)}</p>""")
})

/** Settings › Ticketmaster key: the card, and its form's handling. */
internal fun Web.ticketmasterKeyCard(): String {
    val own = Concerts.ownKey(env) != null
    val state = when {
        own -> tx("web_your_own_key_is_saved")
        Concerts.key(env) != null -> tx("web_using_the_key_given_to_this")
        else -> th("web_no_key_concerts_shows_musicbrainz")
    }
    return """<form method="post" action="/settings" class="card" id="ticketmaster"><input type="hidden" name="action" value="ticketmaster"><h3>${th("concerts_key_title")}</h3>
<p class="muted">${th("web_for_tools_concerts_free_make_an", """<a href="${Concerts.KEY_URL}" rel="noopener noreferrer" target="_blank">""", state)}</p>
<label>${th("concerts_key_field")}</label><input name="key" autocomplete="off" placeholder="${if (own) th("web_updater_token_kept") else ""}">
<p class="actions"><button>${th("web_lidarr_save")}</button>${if (own) """ <button name="remove" value="1" class="secondary">${th("remove")}</button>""" else ""}</p></form>"""
}

internal fun Web.saveTicketmasterKey(form: Map<String, String>) {
    when {
        form["remove"] == "1" -> Concerts.saveKey(env, "")
        !form["key"].isNullOrBlank() -> Concerts.saveKey(env, form["key"]!!)
    }
}
