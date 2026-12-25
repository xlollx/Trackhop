package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.LibraryRescan
import com.xlollx.songport.sync.Wanted
import com.xlollx.songport.sync.WantedBuy
import com.xlollx.songport.sync.WantedFolder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId

/**
 * "Missing on my server" ([Wanted]) on the page (Tools) and in the API: the tracks of the user's
 * streaming playlists that their own server lacks, one per line, by album or not, ticked when got,
 * downloaded as JSON, CSV, simple CSV, M3U, text or Lidarr's Custom List.
 */
internal fun Web.wantedList(query: Map<String, String>, withGot: Boolean): List<Wanted.Want> {
    val since = query["since"]?.takeIf { it.isNotBlank() }?.let { Wanted.parseSince(it) ?: throw IllegalArgumentException("\"since\" is a date (2026-11-01), a span back (24h, 7d, 2w) or epoch milliseconds.") } ?: 0
    val scope = Wanted.Scope.of(query["scope"]) ?: throw IllegalArgumentException("\"scope\" is servers (the default: Missing on my server) or all (the songs not found on every service).")
    return Wanted.list(env, env.store.data, Wanted.Filter(query["sync"], query["service"], since, withGot, scope, query["on"]))
}

/**
 * "Save as File playlist" (issue #73): the list [query] asks for (as GET /wanted reads it) as a new
 * File playlist named [name]. Only ever File: never a playlist on the service the songs are missing on.
 */
internal fun Web.wantedToFilePlaylist(query: Map<String, String>, name: String?): Pair<com.xlollx.songport.model.Playlist, Int> {
    val list = wantedList(query, withGot = false)
    if (list.isEmpty()) throw IllegalArgumentException(tx("web_nothing_to_save_no_song_is"))
    val pl = kotlinx.coroutines.runBlocking { Wanted.saveAsFilePlaylist(env, name ?: "", list) }
    return pl to list.size
}

/** Why [folder] cannot take the list's files (the page's and the API's checks), or null when it can. */
internal fun Web.wantedFolderProblem(folder: String): String? {
    if (!env.may(Permissions.FOLDERS)) return tx("web_folders_on_the_server_are_not")
    return WantedFolderServer.wantedProblem(folder, env.dataDir, docker = WantedFolderServer.dockerCheck()) ?: sharedRootProblem(folder)
}

/**
 * "Read my library again and complete the playlists" ([LibraryRescan]), as a background task: the servers of the
 * ticked songs read their files again, then the syncs that missed those songs run. Null while one is under way.
 */
internal fun Web.startRescan(): Tasks.Task? {
    val plan = LibraryRescan.plan(env.store.data) ?: throw IllegalArgumentException(tx("web_tick_the_songs_you_got_first"))
    fun label(id: String) = Providers.byId(id)?.label(env) ?: id
    return Tasks.startOnce(Texts.t("wanted_rescan_button"), "/tools/wanted", { env.log("wanted", it) }, env.owner, env.marks) { task ->
        val done = LibraryRescan.run(env, plan.servers) { task.progress = Texts.t("wanted_rescan_working", label(it)) }
        val n = runner.startAll(LibraryRescan.ready(env, plan))
        done.joinToString("") { """<div class="card${if (it.result == LibraryRescan.Result.FAILED) " err" else ""}">${h(it.text(env, label(it.server)))}</div>""" } +
            """<div class="card ok">${h(Texts.plural("wanted_rescan_syncs", n, n))} <a href="/">${h(Texts.t("tab_syncs"))}</a></div>"""
    }
}

/** [format]'s file now: Lidarr's list answers at once with the artists known, the rest being looked up in the background. */
private fun Web.exportNow(format: Wanted.Format, list: List<Wanted.Want>): Wanted.Export =
    if (format == Wanted.Format.LIDARR) WantedFolderServer.lidarrNow(env, list) else kotlinx.coroutines.runBlocking { format.export(env, list) }

/** GET /api/v1/wanted (the list, in a format), POST /api/v1/wanted/got (tick or untick entries) and /wanted/rescan ([startRescan]). */
internal fun Web.apiWanted(ex: HttpExchange, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    when {
        rest == listOf("wanted") && method == "GET" -> {
            val format = Wanted.Format.of(query["format"]) ?: return true.also { error(400, "\"format\" is json, csv, simple, m3u, text or lidarr.") }
            val list = runCatching { wantedList(query, query["all"] == "true") }.getOrElse { return true.also { _ -> error(400, it.message ?: "Wrong request.") } }
            if (format != Wanted.Format.JSON) return true.also {
                val out = exportNow(format, list)
                // Lidarr reads the body alone: how many artists stay out (no MusicBrainz id) is said beside it.
                if (format == Wanted.Format.LIDARR) ex.responseHeaders.add("X-Artists-Left-Out", out.leftOut.toString()).also { ex.responseHeaders.add("X-Artists-Looked-Up-In-Background", WantedFolderServer.lookingUp(env).toString()) }
                send(ex, 200, out.text, format.mime)
            }
            json(200, buildJsonObject {
                put("count", list.size)
                if (query["group"] == "album") put("albums", JsonArray(Wanted.albums(list).map { a ->
                    buildJsonObject { put("artist", a.artist); put("album", a.album); put("tracks", Wanted.json(a.wants)) }
                }))
                else put("tracks", Wanted.json(list))
            })
        }
        rest == listOf("wanted", "file-playlist") && method == "POST" -> {
            val b = apiJson(ex) ?: return true.also { error(400, "Send JSON: {\"name\": \"Not found on Spotify\", \"scope\": \"all\", \"on\": \"spotify\"}.") }
            val asked = listOf("scope", "on", "sync", "service", "since").mapNotNull { k -> b.text(k)?.let { k to it } }.toMap()
            val (pl, n) = runCatching { wantedToFilePlaylist(asked, b.text("name")) }.getOrElse { return true.also { _ -> error(400, it.message ?: "Wrong request.") } }
            json(200, buildJsonObject {
                put("playlist", buildJsonObject { put("service", com.xlollx.songport.providers.LocalFilesProvider.id); put("id", pl.id); put("name", pl.name) })
                put("count", n)
            })
        }
        // The phone's own missing list ("Send to my Trackhop server"): replaces what the app sent before, merged into the list like any entry.
        rest == listOf("wanted", "import") && method == "POST" -> {
            val b = apiJson(ex) ?: return true.also { error(400, "Send JSON (at most 2 MB): {\"tracks\": [{\"title\", \"artists\": [], \"album\"?, \"durationMs\"?, \"isrc\"?}]}.") }
            val arr = b["tracks"] as? JsonArray ?: return true.also { error(400, "\"tracks\" is the list of missing tracks: [{\"title\", \"artists\": [..]}].") }
            if (arr.size > Wanted.MAX_IMPORT) return true.also { error(413, "Too many tracks: at most ${Wanted.MAX_IMPORT} at a time.") }
            val tracks = arr.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val title = o.text("title") ?: return@mapNotNull null
                val artists = (o["artists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { a -> a.isNotEmpty() } } ?: listOfNotNull(o.text("artist"))
                com.xlollx.songport.model.Track(id = "import", title = title, artists = artists, album = o.text("album").orEmpty(), durationMs = (o["durationMs"] as? JsonPrimitive)?.longOrNull ?: 0, isrc = o.text("isrc"))
            }
            val origin = Wanted.originOf(b.text("device"))
            val kept = Wanted.importFrom(env.store, origin, tracks)
            WantedFolderServer.run(env)
            // Whether it goes into a folder here: the app says where it went, or that one is to be chosen on this page.
            val folder = env.store.data.settings.wantedFolder.isNotBlank() && env.may(Permissions.FOLDERS)
            json(200, buildJsonObject { put("origin", origin); put("received", arr.size); put("kept", kept); put("folder", folder) })
        }
        // Send the missing songs' albums to the person's own Lidarr (LidarrWeb.kt): off until its address and key are saved.
        rest.take(2) == listOf("wanted", "lidarr") -> return apiLidarr(ex, method, rest, json, error)
        rest == listOf("wanted", "rescan") && method == "POST" -> {
            val task = runCatching { startRescan() }.getOrElse { return true.also { _ -> error(400, it.message ?: "Wrong request.") } }
                ?: return true.also { error(409, "Your server is already being asked: wait for that run to end.") }
            json(202, buildJsonObject { put("task", task.id) })
        }
        rest == listOf("wanted", "got") && method == "POST" -> {
            val b = apiJson(ex) ?: return true.also { error(400, "Send JSON: {\"ids\": [...], \"got\": true}.") }
            val ids = (b["ids"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: return true.also { error(400, "\"ids\" is the list of entry ids (GET /api/v1/wanted).") }
            val changed = Wanted.mark(env.store, ids, b.flag("got") ?: true)
            if (changed > 0) WantedFolderServer.run(env)
            json(200, buildJsonObject { put("changed", changed) })
        }
        else -> return false
    }
    return true
}

private val WANTED_FORMATS get() = listOf(Wanted.Format.CSV to "CSV", Wanted.Format.SIMPLE_CSV to tx("web_simple_csv"), Wanted.Format.M3U to "M3U", Wanted.Format.TEXT to tx("format_text"), Wanted.Format.JSON to "JSON", Wanted.Format.LIDARR to tx("web_lidarr_list"))

/** Tools › Missing on my server. */
internal fun Web.wantedPage(r: Web.Req) {
    val title = tx("web_lidarr_page_title")
    if (r.method == "POST" && r.form["action"] == "folder") return wantedFolderSave(r)
    if (r.method == "POST" && r.form["action"]?.startsWith("lidarr-") == true) return lidarrAction(r)
    if (r.method == "POST" && r.form["action"] == "rescan") {
        val task = runCatching { startRescan() }.getOrElse { return redirect(r.ex, "/tools/wanted?err=${q(it.message ?: "Error")}") }
        return redirect(r.ex, if (task == null) "/tools/wanted?err=${q(tx("web_your_server_is_already_being_asked"))}" else "/tools/task/${q(task.id)}")
    }
    if (r.method == "POST") {
        val ids = r.rawForm.filter { it.first == "id" }.map { it.second }
        val got = r.form["action"] != "untick"
        val n = Wanted.mark(env.store, ids, got)
        if (n > 0) WantedFolderServer.run(env)
        val back = "/tools/wanted?" + listOfNotNull(r.form["view"]?.let { "view=${q(it)}" }, r.form["all"]?.let { "all=${q(it)}" }, r.form["sync"]?.takeIf { it.isNotEmpty() }?.let { "sync=${q(it)}" }).joinToString("&")
        return redirect(r.ex, "$back&ok=${q(if (got) tx("web_ticked_got_them", n) else tx("web_back_on_the_list", n))}")
    }
    val all = r.query["all"] == "true"
    val list = runCatching { wantedList(r.query, all) }.getOrElse { return redirect(r.ex, "/tools/wanted?err=${q(it.message ?: tx("web_lidarr_wrong_request"))}") }
    r.query["format"]?.let { f ->
        val format = Wanted.Format.of(f) ?: Wanted.Format.CSV
        val name = when (format) { Wanted.Format.LIDARR -> "missing-on-my-server-lidarr.json"; Wanted.Format.SIMPLE_CSV -> "missing-on-my-server-simple.csv"; else -> "missing-on-my-server.${format.ext}" }
        val out = exportNow(format, list)
        if (format == Wanted.Format.LIDARR) r.ex.responseHeaders.add("X-Artists-Left-Out", out.leftOut.toString()).also { r.ex.responseHeaders.add("X-Artists-Looked-Up-In-Background", WantedFolderServer.lookingUp(env).toString()) }
        return attachment(r, name, out.text, format.mime)
    }
    val byAlbum = r.query["view"] == "albums"
    val sync = r.query["sync"].orEmpty()
    val servers = env.store.data.jobs.filter { Wanted.isServer(it.target.provider) }
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p class="muted">${th("web_the_tracks_of_your_playlists_that_2")}</p>""")
    if (servers.isEmpty() && env.store.data.wantedImports.isEmpty()) {
        body.append("""<p>${th("web_none_of_your_syncs_goes_to")}</p></div>""")
        body.append(wantedFolderCard())
        body.append(lidarrCard(sync))
        return send(r.ex, 200, page(title, body.toString()))
    }
    // The choices are links (GET): the filter is part of the address, so a download keeps it.
    fun link(view: String? = r.query["view"], showAll: Boolean = all, s: String = sync, format: String? = null, tick: String? = null) =
        "/tools/wanted?" + listOfNotNull(view?.let { "view=${q(it)}" }, "all=$showAll".takeIf { showAll }, s.takeIf { it.isNotEmpty() }?.let { "sync=${q(it)}" }, format?.let { "format=$it" }, tick?.let { "tick=${q(it)}" }).joinToString("&")
    val opts = """<option value="">${th("web_stats_all_syncs")}</option>""" + servers.joinToString("") { j -> """<option value="${h(j.id)}"${if (j.id == sync) " selected" else ""}>${h(j.name)}</option>""" }
    body.append("""<form method="get" action="/tools/wanted" class="row"><select name="sync" aria-label="${th("web_stats_sync")}">$opts</select>""")
    if (byAlbum) body.append("""<input type="hidden" name="view" value="albums">""")
    if (all) body.append("""<input type="hidden" name="all" value="true">""")
    body.append("""<button class="secondary">${th("web_stats_show")}</button></form>""")
    body.append("""<p>${if (byAlbum) """<a href="${h(link(view = null))}">${th("web_one_line_per_track")}</a>""" else """<a href="${h(link(view = "albums"))}">${th("tools_make_sort_album")}</a>"""} · """)
    // Only the ones ticked as got are added: with none ticked there is nothing to show, so no link, only the count.
    val ticked = runCatching { wantedList(r.query, true).count { it.got } }.getOrDefault(0)
    body.append(when {
        all -> """<a href="${h(link(showAll = false))}">${th("web_hide_ticked_ones", ticked)}</a>"""
        ticked > 0 -> """<a href="${h(link(showAll = true))}">${th("web_show_ticked_ones_too", ticked)}</a>"""
        else -> """<span class="muted">${th("web_show_ticked_ones_too_0_nothing")}</span>"""
    })
    body.append("""</p><p class="muted">${th("web_download")} ${WANTED_FORMATS.joinToString(" · ") { (f, label) -> """<a href="${h(link(format = f.name.lowercase()))}" download>$label</a>""" }}</p>""")
    if (env.may(Permissions.FOLDERS)) body.append("""<p><a href="#folder"><b>${th("wanted_folder_pointer")}</b></a> <span class="muted">· ${th("web_the_list_can_be_saved_automatically")}</span></p>""")
    Api.listKey(env)?.takeIf { env.may(Permissions.API) }?.let { key ->
        body.append("""<p class="muted">${th("web_lidarr_settings_import_lists_custom", h(env.baseUrl.trimEnd('/')), key)}</p>""")
    }
    body.append("</div>")
    if (LibraryRescan.plan(env.store.data) != null) body.append("""<form method="post" action="/tools/wanted" class="card"><p>${h(Texts.t("wanted_rescan_desc"))}</p><p><button name="action" value="rescan">${h(Texts.t("wanted_rescan_button"))}</button></p></form>""")
    body.append(wantedFolderCard())
    body.append(lidarrCard(sync))
    body.append("""<p class="muted">${th("web_the_songs_not_found_on_every", """<a href="/tools/notfound">""")}</p>""")
    if (list.isEmpty()) {
        body.append("""<div class="card ok">${th("web_nothing_missing")}${if (all) "" else " ${th("web_or_you_got_it_all")}"}.</div>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val zone = ZoneId.systemDefault()
    // Select all / None and an album's All: plain links (the page works without JavaScript). "tick" is
    // "all", or the id of one entry: its album's rows come ticked (an id names one entry, so one album).
    val tick = r.query["tick"].orEmpty()
    val tickedAlbum = if (byAlbum && tick.isNotEmpty() && tick != "all") Wanted.albums(list).firstOrNull { a -> a.wants.any { it.id == tick } } else null
    fun ticked(w: Wanted.Want) = !w.got && (tick == "all" || tickedAlbum?.wants?.contains(w) == true)
    val loc = java.util.Locale.getDefault().let { WantedBuy.qobuzLocale(it.language, it.country) }
    // Plain search links to the stores, in the browser: no affiliate parameter, nothing sent from here.
    fun buy(bandcamp: String, qobuz: String) = """<span class="muted">${th("web_buy_on_bandcamp", """<a href="${h(bandcamp)}" target="_blank" rel="noopener noreferrer">""")} · <a href="${h(qobuz)}" target="_blank" rel="noopener noreferrer">${th("whats_new_111_qobuz_title")}</a></span>"""
    fun row(w: Wanted.Want, withAlbum: Boolean, withBuy: Boolean = true): String {
        val from = w.syncs.joinToString(", ") { h(it.syncName) }
        val services = w.syncs.map { it.source }.distinct().joinToString(", ") { Providers.byId(it)?.label(env) ?: it }
        val bits = listOfNotNull(
            w.album.takeIf { withAlbum && it.isNotBlank() }?.let { h(it) },
            w.durationMs.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60_000, it / 1000 % 60) },
            w.isrc?.let { tx("web_isrc", h(it)) },
            w.recordingMbid?.let { """<a href="https://musicbrainz.org/recording/$it">MusicBrainz</a>""" },
            tx("web_from_4", h(services), from),
            tx("stats_card_since", Instant.ofEpochMilli(w.firstSeen).atZone(zone).toLocalDate()),
            buy(WantedBuy.bandcamp(w), WantedBuy.qobuz(w, loc)).takeIf { withBuy },
        )
        return """<label class="check"><input type="checkbox" form="wanted" name="id" value="${h(w.id)}"${if (w.got) " disabled" else if (ticked(w)) " checked" else ""}> <span><b>${h(w.artistLine)}</b> — ${h(w.title)}${if (w.got) " ✓" else ""}<br><span class="muted">${bits.joinToString(" · ")}</span></span></label>"""
    }
    body.append("""<form id="wanted" method="post" action="/tools/wanted">""")
    r.query["view"]?.let { body.append("""<input type="hidden" name="view" value="${h(it)}">""") }
    if (all) body.append("""<input type="hidden" name="all" value="true">""")
    if (sync.isNotEmpty()) body.append("""<input type="hidden" name="sync" value="${h(sync)}">""")
    body.append("""<p>${th("web_tracks_3", list.size)} <button name="action" value="tick">${th("web_got_the_ticked_ones")}</button></p></form>""")
    if (list.count { !it.got } > 1) body.append("""<p class="muted"><a href="${h(link(tick = "all"))}">${th("review_select_all")}</a> · <a href="${h(link())}">${th("sched_none")}</a></p>""")
    if (byAlbum) Wanted.albums(list).forEachIndexed { i, a ->
        val open = a.wants.filter { !it.got }
        val pick = if (open.size > 1) """ <a href="${h(link(tick = open.first().id))}#album-$i" class="muted">${th("accounts_filter_all")}</a>""" else ""
        body.append("""<div class="card" id="album-$i"><h3>${h(a.artist)} — ${if (a.album.isBlank()) "<span class=\"muted\">${th("web_no_album")}</span>" else h(a.album)} <span class="muted">${a.wants.size}</span>$pick</h3>""")
        if (a.album.isNotBlank()) body.append("<p>${buy(WantedBuy.bandcamp(a.artist, a.album, album = true), WantedBuy.qobuz(a.artist, a.album, loc))}</p>")
        a.wants.forEach { body.append(row(it, withAlbum = false, withBuy = a.album.isBlank())) }
        body.append("</div>")
    } else {
        body.append("""<div class="card">""")
        list.forEach { body.append(row(it, withAlbum = true)) }
        body.append("</div>")
    }
    if (all && list.any { it.got }) {
        body.append("""<div class="card"><p class="muted">${th("web_put_back_on_the_list_what")}</p><form method="post" action="/tools/wanted">""")
        if (all) body.append("""<input type="hidden" name="all" value="true">""")
        list.filter { it.got }.forEach { w -> body.append("""<label class="check"><input type="checkbox" name="id" value="${h(w.id)}"> ${h(w.toString())}</label>""") }
        body.append("""<p><button class="secondary" name="action" value="untick">${th("web_not_got_after_all")}</button></p></form></div>""")
    }
    send(r.ex, 200, page(title, body.toString()))
}

/**
 * Tools › Songs not found (issue #73): what every sync's last run could not find, on any service or
 * on one, downloaded in the formats of Missing on my server or saved as a new File playlist to sync
 * on anywhere (never a playlist on the service the songs are missing on). Works without JavaScript.
 */
internal fun Web.notFoundPage(r: Web.Req) {
    val title = tx("web_songs_not_found")
    if (r.method == "POST") {
        val on = r.form["on"].orEmpty()
        val back = "/tools/notfound" + (if (on.isEmpty()) "?" else "?on=${q(on)}&")
        val (pl, n) = runCatching { wantedToFilePlaylist(mapOf("scope" to "all", "on" to on), r.form["name"]) }
            .getOrElse { return redirect(r.ex, back + "err=${q(it.message ?: tx("web_lidarr_wrong_request"))}") }
        return redirect(r.ex, back + "ok=${q(tx("web_saved_tracks_in_the_file_playlist", n, pl.name))}")
    }
    val services = Wanted.missingOn(env.store.data)
    val on = r.query["on"].orEmpty().takeIf { s -> services.any { it.first == s } }.orEmpty()
    val list = Wanted.list(env, env.store.data, Wanted.Filter(scope = Wanted.Scope.ALL, on = on.ifEmpty { null }))
    fun label(id: String) = Providers.all().firstOrNull { it.serviceId == id }?.displayName ?: id
    r.query["format"]?.let { f ->
        val format = Wanted.Format.of(f) ?: Wanted.Format.CSV
        val base = if (on.isEmpty()) "songs-not-found" else "songs-not-found-on-$on"
        val out = exportNow(format, list)
        if (format == Wanted.Format.LIDARR) r.ex.responseHeaders.add("X-Artists-Left-Out", out.leftOut.toString()).also { r.ex.responseHeaders.add("X-Artists-Looked-Up-In-Background", WantedFolderServer.lookingUp(env).toString()) }
        return attachment(r, when (format) { Wanted.Format.LIDARR -> "$base-lidarr.json"; Wanted.Format.SIMPLE_CSV -> "$base-simple.csv"; else -> "$base.${format.ext}" }, out.text, format.mime)
    }
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p class="muted">${th("web_the_songs_your_syncs_last_runs", """<a href="/tools/wanted">""")}</p>""")
    if (services.isEmpty()) {
        body.append("""<p>${th("web_nothing_missing_your_syncs_found")}</p></div>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val all = if (on.isEmpty()) list.size else Wanted.list(env.store.data, filter = Wanted.Filter(scope = Wanted.Scope.ALL)).size
    val opts = """<option value="">${th("web_all_services", all)}</option>""" + services.joinToString("") { (id, n) -> """<option value="${h(id)}"${if (id == on) " selected" else ""}>${h(label(id))} ($n)</option>""" }
    body.append("""<form method="get" action="/tools/notfound" class="row"><label>${th("not_found_missing_on")} <select name="on">$opts</select></label> <button class="secondary">${th("web_stats_show")}</button></form>""")
    fun link(format: String) = "/tools/notfound?" + listOfNotNull(on.takeIf { it.isNotEmpty() }?.let { "on=${q(it)}" }, "format=$format").joinToString("&")
    body.append("""<p class="muted">${th("web_download")} ${WANTED_FORMATS.joinToString(" · ") { (f, l) -> """<a href="${h(link(f.name.lowercase()))}" download>$l</a>""" }}</p>""")
    val name = if (on.isEmpty()) tx("web_stats_chart_not_found") else tx("to_fix_not_found_on", label(on))
    body.append("""<form method="post" action="/tools/notfound" class="row"><input type="hidden" name="on" value="${h(on)}"><label>${th("not_found_save_playlist")} <input name="name" value="${h(name)}" required maxlength="200"></label> <button>${th("web_lidarr_save")}</button></form></div>""")
    body.append("""<div class="card"><p>${th("web_tracks_3", list.size)}</p>""")
    list.forEach { w ->
        val bits = listOfNotNull(w.album.takeIf { it.isNotBlank() }?.let { h(it) }, tx("web_from_2", w.syncs.joinToString(", ") { h(it.syncName) }))
        body.append("""<p><b>${h(w.artistLine)}</b> — ${h(w.title)}<br><span class="muted">${bits.joinToString(" · ")}</span></p>""")
    }
    body.append("</div>")
    send(r.ex, 200, page(title, body.toString()))
}

private val FOLDER_LABELS get() = mapOf(Wanted.Format.CSV to "CSV", Wanted.Format.SIMPLE_CSV to tx("web_simple_csv"), Wanted.Format.M3U to "M3U", Wanted.Format.TEXT to tx("format_text"), Wanted.Format.JSON to "JSON", Wanted.Format.LIDARR to tx("web_lidarr_list"))

/** "Also save to a folder": the folder, the formats and one file per sync. Only for who may use folders on the server. */
private fun Web.wantedFolderCard(): String {
    if (!env.may(Permissions.FOLDERS)) return ""
    val s = env.store.data.settings
    val on = WantedFolder.parseFormats(s.wantedFolderFormats)
    val problem = WantedFolderServer.problem(env)
    return buildString {
        append("""<form method="post" action="/tools/wanted" class="card" id="folder"><input type="hidden" name="action" value="folder"><h3>${th("wanted_folder_title")}</h3>""")
        append("""<p class="muted">After every sync that changes the list (and when Trackhop starts), the list is written to this folder of the server, to import it more easily: <code>trackhop-missing.csv</code>, <code>trackhop-missing-simple.csv</code>, <code>.m3u</code>, <code>.txt</code>, <code>.json</code> and <code>trackhop-missing-lidarr.json</code>. A file Trackhop did not make is never overwritten. ${if (edition == Html.Edition.DESKTOP) "" else "With Docker, the easiest is Trackhop's data folder (button above): nothing to add. Or mount a volume for it (<code>- /srv/music-lists:/lists</code> under the trackhop service's volumes, then <code>docker compose up -d</code>) and write <code>/lists</code> here. "}Leave it empty to stop.</p>""")
        if (problem != null) append("""<p class="err" role="alert">${h(problem)}</p>""")
        val own = WantedFolderServer.dataFolder(env.dataDir).path
        append("""<p><button name="usedata" value="1" formaction="/tools/wanted" formnovalidate>${th("web_use_trackhops_data_folder")}</button> <span class="muted">${th("web_on_the_host_inside_your_trackhop", h(own))}</span></p>""")
        append("""<label>${th("web_folder")}</label><input type="text" name="folder" value="${h(s.wantedFolder)}" placeholder="/lists">""")
        append("<label>${th("web_formats")}</label>")
        WantedFolder.FORMATS.forEach { f -> append("""<label class="check inline"><input type="checkbox" name="format" value="${f.name.lowercase()}"${if (f in on) " checked" else ""}> ${h(FOLDER_LABELS.getValue(f))}</label>""") }
        if (WantedFolderServer.lookingUp(env)) append("""<p class="muted">${th("web_artists_are_being_looked_up_on")}</p>""")
        append("""<p class="muted">${th("web_the_first_time_artists_are_looked")}</p>""")
        append("""<label class="check"><input type="checkbox" name="persync"${if (s.wantedFolderPerSync) " checked" else ""}> ${th("web_one_file_per_sync_too_trackhop")}</label>""")
        append("""<p><button>${th("web_lidarr_save")}</button></p></form>""")
    }
}

/** Saves the "Also save to a folder" form, then writes the files once. */
private fun Web.wantedFolderSave(r: Web.Req) {
    if (!env.may(Permissions.FOLDERS)) return send(r.ex, 403, page(tx("web_lidarr_page_title"), NOT_ALLOWED))
    val useData = r.form["usedata"] != null
    val folder = if (useData) WantedFolderServer.dataFolder(env.dataDir).path else r.form["folder"].orEmpty().trim()
    val formats = if (useData && r.rawForm.none { it.first == "format" }) WantedFolder.formatsString(WantedFolder.parseFormats(env.store.data.settings.wantedFolderFormats.ifBlank { "csv" })) else WantedFolder.formatsString(WantedFolder.parseFormats(r.rawForm.filter { it.first == "format" }.joinToString(",") { it.second }))
    if (folder.isNotEmpty()) {
        wantedFolderProblem(folder)?.let { return redirect(r.ex, "/tools/wanted?err=${q(it)}#folder") }
        if (formats.isEmpty()) return redirect(r.ex, "/tools/wanted?err=${q(tx("web_tick_at_least_one_format"))}#folder")
    }
    env.store.updateSettings { it.copy(wantedFolder = folder, wantedFolderFormats = formats.ifEmpty { it.wantedFolderFormats }, wantedFolderPerSync = if (useData) it.wantedFolderPerSync else r.form["persync"] != null) }
    WantedFolderServer.run(env)
    if (folder.isEmpty()) return redirect(r.ex, "/tools/wanted?ok=${q(tx("web_saved_the_list_is_no_longer"))}#folder")
    WantedFolderServer.problem(env)?.let { return redirect(r.ex, "/tools/wanted?err=${q(it)}#folder") }
    val files = WantedFolderServer.filesIn(folder)
    val host = if (useData) " ${tx("web_on_the_host_inside_your_trackhop_2")}" else ""
    redirect(r.ex, "/tools/wanted?ok=${q("${tx("web_saved_the_files_are_in", folder, host)} " + if (files.isEmpty()) tx("web_no_file_yet_the_list_is") else tx("web_written", files.joinToString(", ")))}#folder")
}
