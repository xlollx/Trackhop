package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Concerts
import com.xlollx.songport.sync.Merch
import com.xlollx.songport.sync.Records
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * Records and merch of a playlist's artists ([Records]) on the page (Tools › Records and merch),
 * in the API (GET /api/v1/records) and, through it, the command line and MCP. Only when asked.
 * The Discogs token is optional, the server's own setting (Settings › Discogs token), kept with
 * the sign-ins and never shown again.
 */
internal object RecordTexts {
    val SLOWED get() = tx("records_slowed")
    val REFUSED get() = tx("web_discogs_refused_the_token_check_it")
    val NO_TOKEN get() = tx("web_add_your_own_discogs_token_settings")
    val ATTRIBUTION get() = tx("web_records_and_musicbrainz_links_merch", Records.ATTRIBUTION)
    val NO_MERCH get() = tx("records_merch_none")
    val SHOPS_UNREAD get() = tx("web_couldnt_read_their_shop_try_again")
    val SAME_NAME get() = tx("records_same_name")

    fun limited(shown: Int, total: Int) = tx("web_only_the_artists_the_playlist_holds", shown, total)

    fun notes(r: Records.Result): List<String> = listOfNotNull(
        SLOWED.takeIf { r.slowedDown }, REFUSED.takeIf { r.tokenRefused }, NO_TOKEN.takeIf { !r.token && r.look.records },
        limited(r.artists.size, r.total).takeIf { r.total > r.artists.size },
    )

    fun kindName(k: Records.Kind) = when (k) {
        Records.Kind.OFFICIAL -> tx("concerts_official_site")
        Records.Kind.SHOP -> tx("records_shop")
        Records.Kind.BANDCAMP -> "Bandcamp"
        Records.Kind.DOWNLOAD -> tx("web_download_store")
        Records.Kind.SOCIAL -> tx("web_social")
        Records.Kind.DISCOGS -> "Discogs"
    }

    fun forSale(rec: Records.Record): String? {
        val n = rec.forSale ?: return null
        if (n == 0 || rec.lowestPrice == null) return tx("records_not_for_sale")
        return tx("web_for_sale_from", n, String.format(Locale.ROOT, "%.2f", rec.lowestPrice), rec.currency.orEmpty()).trim()
    }

    fun sourceName(s: Merch.Source) = if (s == Merch.Source.BANDCAMP) "Bandcamp" else tx("records_shop")

    /** Where an item is sold: Bandcamp, the official shop, or the domain of the artist's own site's shop. */
    fun sourceName(i: Merch.Item) = i.shopName ?: sourceName(i.source)

    /** "35.00 GBP", or the bare amount when the shop does not say its currency. */
    fun price(i: Merch.Item): String? = i.price?.let { "${String.format(Locale.ROOT, "%.2f", it)} ${i.currency.orEmpty()}".trim() }

    /** "all", "records" or "merch" for the API and the page. */
    fun lookName(l: Records.Look) = l.name.lowercase()
}

private fun Web.canReadForRecords(p: MusicProvider) =
    (!p.requiresAuth || p.isConnected(env)) && !p.linkOnly && p.category != com.xlollx.songport.providers.ServiceCatalog.Category.LISTENING

private fun Web.readableForRecords(): List<MusicProvider> =
    (Providers.connectors() + LocalFilesProvider).distinctBy { it.id }.filter { canReadForRecords(it) }

private suspend fun Web.recordPlaylists(p: MusicProvider): List<Playlist> = p.libraryEntries(env, false) + p.playlists(env)

private suspend fun Web.recordsOf(p: MusicProvider, playlistId: String, currency: String, look: Records.Look, picked: Set<String>? = null, progress: (Int, Int) -> Unit = { _, _ -> }): Records.Result {
    val tracks = p.tracks(env, playlistId)
    // The playlist's own titles tell its artist from another of the same name.
    val r = Records.find(env, ArtistPicks.chosen(tracks, picked), currency, whole = picked == null, look = look, progress = progress, evidence = Records.evidenceOf(tracks))
    env.log("records", "${p.label(env)} / $playlistId: ${r.artists.count { !it.records.isNullOrEmpty() }} of ${r.artists.size} artists with records")
    return r
}

/** One thing on sale in an artist's shop; "format" (Vinyl, CD, Cassette) for a record, null for other goods. */
private fun shopItemJson(i: Merch.Item): JsonObject = buildJsonObject {
    put("title", i.title); put("type", i.type); put("format", i.format?.let { JsonPrimitive(it.label) } ?: JsonNull)
    put("source", RecordTexts.sourceName(i))
    put("image", i.image); put("price", i.price?.let { JsonPrimitive(it) } ?: JsonNull)
    put("currency", i.currency?.let { JsonPrimitive(it) } ?: JsonNull); put("url", i.url)
}

internal fun recordsJson(r: Records.Result): JsonObject = buildJsonObject {
    put("artistsInPlaylist", r.total)
    put("artistsLookedUp", r.artists.size)
    put("discogsToken", r.token)
    put("tokenRefused", r.tokenRefused)
    put("slowedDown", r.slowedDown)
    put("currency", r.currency)
    put("kind", RecordTexts.lookName(r.look))
    put("notes", JsonArray(RecordTexts.notes(r).map { JsonPrimitive(it) }))
    put("artists", JsonArray(r.artists.map { a ->
        buildJsonObject {
            put("artist", a.artist)
            put("records", a.records?.let { list ->
                JsonArray(list.map { rec ->
                    buildJsonObject {
                        put("title", rec.title); put("year", rec.year?.let { JsonPrimitive(it) } ?: JsonNull)
                        put("formats", JsonArray(rec.formats.map { JsonPrimitive(it.label) }))
                        put("url", rec.url)
                        if (rec.forSale != null) {
                            put("forSale", rec.forSale); put("lowestPrice", rec.lowestPrice?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("currency", rec.currency?.let { JsonPrimitive(it) } ?: JsonNull); put("sellUrl", rec.sellUrl)
                        }
                    }
                })
            } ?: JsonNull)
            put("discogsPage", a.discogsPage)
            put("links", JsonArray(a.links.map { l -> buildJsonObject { put("kind", RecordTexts.kindName(l.kind)); put("site", l.label); put("url", l.url) } }))
            put("searches", JsonArray(a.searches.map { s -> buildJsonObject { put("site", s.site ?: tx("accounts_filter_web")); put("url", s.url) } }))
            put("shopRecords", a.shopRecords?.let { list -> JsonArray(list.map { shopItemJson(it) }) } ?: JsonNull)
            put("merch", a.merch?.let { list -> JsonArray(list.map { shopItemJson(it) }) } ?: JsonNull)
            put("shopsUnread", a.shopsUnread)
            put("shopsBusy", a.shopsBusy)
            put("sameName", a.sameName)
        }
    }))
    put("attribution", RecordTexts.ATTRIBUTION)
}

/** GET /api/v1/records?service=&playlist=&currency=&kind= */
internal fun Web.apiRecords(method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("records") || method != "GET") return false
    val able = readableForRecords()
    val asked = query["service"] ?: query["connector"]
    val p = if (asked != null) Providers.byId(asked)?.takeIf { canReadForRecords(it) } ?: return true.also { error(404, "No connected service \"$asked\": see GET /api/v1/services.") }
        else able.singleOrNull() ?: return true.also { error(400, "Say which service: ?service= one of ${able.joinToString(", ") { it.id }}.") }
    val wanted = query["playlist"]?.trim()?.takeIf { it.isNotEmpty() } ?: return true.also { error(400, "Say which playlist: ?playlist= its id or name (GET /api/v1/services/${p.id}/playlists).") }
    val currency = query["currency"]?.uppercase()?.let { c -> c.takeIf { it in Records.CURRENCIES } ?: return true.also { error(400, "\"currency\" is one of ${Records.CURRENCIES.sorted().joinToString(", ")}.") } }
        ?: Records.currencyFor()
    val look = query["kind"]?.let { k -> Records.Look.of(k) ?: return true.also { error(400, "\"kind\" is one of all, records, merch.") } } ?: Records.Look.ALL
    val r = runCatching {
        runBlocking {
            val lists = recordPlaylists(p)
            val pl = lists.firstOrNull { it.id == wanted } ?: lists.filter { it.name.equals(wanted, ignoreCase = true) }.singleOrNull()
                ?: return@runBlocking null
            recordsOf(p, pl.id, currency, look, ArtistPicks.of(emptyList(), query["artists"]))
        }
    }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
        ?: return true.also { error(404, "No playlist \"$wanted\" on ${p.label(env)} (or more than one with that name: use its id).") }
    json(200, recordsJson(r))
    return true
}

/** Tools › Records and merch: a service and a playlist, then the records as a background task. */
internal fun Web.recordsPage(r: Web.Req) {
    val title = tx("web_records_and_merch")
    val params = if (r.method == "POST") r.form else r.query
    val body = StringBuilder(notice(r))
    val able = readableForRecords()
    if (able.isEmpty()) {
        body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val tokenLine = if (Records.token(env) != null) tx("web_discogs_your_own_token") else """${th("web_no_discogs_token_records_without", """<a href="/settings#discogs">""")}"""
    val about = ToolLook.about(th("web_the_cds_vinyl_and_cassettes_of_2", tokenLine))
    val service = params["service"]?.let { id -> able.firstOrNull { it.id == id } }
    if (service == null) {
        val opts = able.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append(ToolLook.look("""<form method="get" action="/tools/records" class="card wt-form"><label>${th("editor_provider")}</label><select name="service">$opts</select><p class="wt-do"><button>${th("diy_next")}</button></p></form>$about"""))
        return send(r.ex, 200, page(title, body.toString()))
    }
    val lists = runCatching { runBlocking { recordPlaylists(service) } }
        .getOrElse { return send(r.ex, 200, page(title, """<div class="card err">${h(it.message)}</div>""")) }
    val playlist = params["playlist"]?.let { id -> lists.firstOrNull { it.id == id } }
    val look = Records.Look.of(params["kind"]) ?: Records.Look.ALL
    if (r.method == "POST" && playlist != null) {
        val picked = pickedArtists(r)
        val task = Tasks.start(title, "/tools/records?service=${q(service.id)}&playlist=${q(playlist.id)}&kind=${RecordTexts.lookName(look)}", { env.log("records", it) }, env.owner, env.marks) { t ->
            t.progress = tx("web_reading_the_playlist")
            val res = recordsOf(service, playlist.id, Records.currencyFor(), look, picked) { done, total -> t.progress = tx("web_artist_of", minOf(done + 1, total), total) }
            recordsHtml(playlist.name, res)
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val opts = lists.joinToString("") { p -> """<option value="${h(p.id)}"${if (p.id == playlist?.id) " selected" else ""}>${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
    body.append(ToolLook.look("""<form method="post" action="/tools/records" class="card wt-form"><input type="hidden" name="service" value="${h(service.id)}">
<label>${th("web_playlist_on", h(service.label(env)))}</label><select name="playlist" data-find>$opts</select>
${artistPickFields(r, service, playlist?.id)}
<label>${th("web_stats_show")}</label><select name="kind">${Records.Look.entries.joinToString("") { l -> """<option value="${RecordTexts.lookName(l)}"${if (l == look) " selected" else ""}>${when (l) { Records.Look.ALL -> th("accounts_filter_all"); Records.Look.RECORDS -> th("records_kind_records"); Records.Look.MERCH -> th("records_kind_merch") }}</option>""" }}</select>
<p class="wt-do"><button>${th("records_find")}</button> <a class="button secondary" href="/tools/records">${th("web_another_service")}</a></p></form>$about"""))
    send(r.ex, 200, page(title, body.toString()))
}

private fun a(url: String, text: String) = """<a href="${h(url)}" rel="noopener noreferrer" target="_blank">${h(text)}</a>"""

/** The result, as the task's page shows it. */
private fun recordsHtml(playlist: String, r: Records.Result): String = ToolLook.look(buildString {
    append("""<p class="muted wt-all">${h(playlist)}</p>""")
    val notes = RecordTexts.notes(r)
    if (notes.isNotEmpty()) {
        append("""<div class="card wt-t1">""")
        notes.forEach { append("""<p class="muted">${h(it)}</p>""") }
        if (r.look.records) append("""<p><a href="/settings#discogs">${th("records_token_title")}</a></p>""")
        append("</div>")
    }
    r.artists.forEach { ar ->
        append("""<div class="wt-h"><h2 class="wt-t">${h(ar.artist)}</h2></div><div class="card wt-l">""")
        if (ar.sameName) append("""<p class="muted wt-s">${h(RecordTexts.SAME_NAME)}</p>""")
        val recs = ar.records
        if (r.look.records) when {
            recs == null -> append("""<p class="muted wt-s">${if (r.slowedDown) th("records_not_asked") else th("records_discogs_down")}</p>""")
            recs.isEmpty() -> append("""<p class="muted wt-s">${th("records_none")}</p>""")
            else -> {
                recs.forEach { rec ->
                    val what = listOfNotNull(rec.year?.toString()).plus(rec.formats.map { it.label }).joinToString(" · ")
                    append("""<div class="wt-s"><b>${a(rec.url, rec.title)}</b><small>${h(what)}""")
                    RecordTexts.forSale(rec)?.let { s -> append(" · ").append(if (rec.forSale!! > 0) a(rec.sellUrl, s) else h(s)) }
                    append("</small></div>")
                }
                append("""<p class="muted wt-s">${a(ar.discogsPage, Records.ATTRIBUTION)}</p>""")
            }
        }
        fun shopItems(items: List<Merch.Item>) {
            items.forEach { i ->
                val what = listOfNotNull(i.type.takeIf { it.isNotBlank() }, RecordTexts.price(i), RecordTexts.sourceName(i)).joinToString(" · ")
                append("""<div class="wt-s"><b>${a(i.url, i.title)}</b><small>${h(what)}</small></div>""")
            }
        }
        ar.shopRecords?.takeIf { it.isNotEmpty() }?.let { items -> append("""<p class="wt-s muted">${th("web_records_in_their_shops")}</p>"""); shopItems(items) }
        ar.merch?.let { items ->
            append("""<p class="wt-s muted">${th("web_merch")}</p>""")
            if (items.isEmpty()) append("""<p class="muted wt-s">${if (ar.shopsUnread) RecordTexts.SHOPS_UNREAD else RecordTexts.NO_MERCH}</p>""") else shopItems(items)
        }
        if (ar.links.isNotEmpty()) append("""<p class="wt-s">${th("web_official_pages")} """).append(Records.shownLinks(ar.links).joinToString(" · ") { l ->
            a(l.url, l.label.ifEmpty { if (l.kind == Records.Kind.SHOP) tx("records_shop") else tx("concerts_official_site") })
        }).append("</p>")
        append("""<p class="wt-s">${th("web_search_the_shops")} """).append(ar.searches.joinToString(" · ") { s -> a(s.url, s.site ?: tx("accounts_filter_web")) }).append("</p></div>")
    }
    append("""<p class="muted">${h(RecordTexts.ATTRIBUTION)}</p>""")
})

/** Settings › Discogs token: the card, and its form's handling. */
internal fun Web.discogsTokenCard(): String {
    val own = Records.token(env) != null
    return """<form method="post" action="/settings" class="card" id="discogs"><input type="hidden" name="action" value="discogs"><h3>${th("records_token_title")}</h3>
<p class="muted">${if (own) th("web_optional_for_tools_records_and", """<a href="${Records.TOKEN_URL}" rel="noopener noreferrer" target="_blank">""") else th("web_optional_for_tools_records_and_2", """<a href="${Records.TOKEN_URL}" rel="noopener noreferrer" target="_blank">""")}</p>
<label>${th("records_token_field")}</label><input name="token" autocomplete="off" placeholder="${if (own) th("web_updater_token_kept") else ""}">
<p class="actions"><button>${th("web_lidarr_save")}</button>${if (own) """ <button name="remove" value="1" class="secondary">${th("remove")}</button>""" else ""}</p></form>"""
}

internal fun Web.saveDiscogsToken(form: Map<String, String>) {
    when {
        form["remove"] == "1" -> Records.saveToken(env, "")
        !form["token"].isNullOrBlank() -> Records.saveToken(env, form["token"]!!)
    }
}
