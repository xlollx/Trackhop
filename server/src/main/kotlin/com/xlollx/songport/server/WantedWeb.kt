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
    WatchedFolderServer.taken(env, folder)?.let { return it }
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

/**
 * Tools › Missing on my server, as the app's page (ui/WantedPage.kt): the songs first, each once under the sync
 * that misses it or by album, a tick at a tap; where the list goes by itself is one row, which opens a page of its
 * own ([wantedWherePage]). Every button works without JavaScript; with it a tick does not load the page again.
 */
internal fun Web.wantedPage(r: Web.Req) {
    val title = tx("web_lidarr_page_title")
    if (r.method == "POST" && r.form["action"] == "folder") return wantedFolderSave(r)
    if (r.method == "POST" && r.form["action"]?.startsWith("lidarr-") == true) return lidarrAction(r)
    if (r.method == "POST" && r.form["action"] == "rescan") {
        val task = runCatching { startRescan() }.getOrElse { return redirect(r.ex, "/tools/wanted?err=${q(it.message ?: tx("web_error"))}") }
        return redirect(r.ex, if (task == null) "/tools/wanted?err=${q(tx("web_your_server_is_already_being_asked"))}" else "/tools/task/${q(task.id)}")
    }
    if (r.method == "POST") return wantedTick(r)
    // The songs ticked as got, instead of those to get. A download with it holds both, as it always did.
    val got = r.query["all"] == "true"
    val byAlbum = r.query["view"] == "albums"
    val sync = r.query["sync"].orEmpty()
    val all = runCatching { wantedList(r.query, true) }.getOrElse { return redirect(r.ex, "/tools/wanted?err=${q(it.message ?: tx("web_lidarr_wrong_request"))}") }
    r.query["format"]?.let { f ->
        val format = Wanted.Format.of(f) ?: Wanted.Format.CSV
        val name = when (format) { Wanted.Format.LIDARR -> "missing-on-my-server-lidarr.json"; Wanted.Format.SIMPLE_CSV -> "missing-on-my-server-simple.csv"; else -> "missing-on-my-server.${format.ext}" }
        val out = exportNow(format, if (got) all else all.filter { !it.got })
        if (format == Wanted.Format.LIDARR) r.ex.responseHeaders.add("X-Artists-Left-Out", out.leftOut.toString()).also { r.ex.responseHeaders.add("X-Artists-Looked-Up-In-Background", WantedFolderServer.lookingUp(env).toString()) }
        return attachment(r, name, out.text, format.mime)
    }
    val servers = env.store.data.jobs.filter { Wanted.isServer(it.target.provider) }
    val body = StringBuilder(WANTED_STYLE).append(notice(r)).append("""<div class="wt">""")
    fun empty(icon: String, head: String, text: String) =
        """<div class="wt-empty"><span class="ei">${PhoneLook.icon(icon)}</span><b>${h(head)}</b><p>${h(text)}</p><a class="button" href="/">${th("wanted_go_syncs")}</a></div>"""
    fun done() = send(r.ex, 200, page(title, body.append("</div>").append(OLD_PLACES).toString()))
    if (servers.isEmpty() && all.isEmpty()) {
        body.append(wantedWhereRow(sync)).append(empty("sync", tx("wanted_none_title"), tx("web_none_of_your_syncs_goes_to")))
        return done()
    }
    if (servers.none { it.enabled } && all.isEmpty() && sync.isEmpty()) {
        body.append(wantedWhereRow(sync)).append(empty("pause", tx("wanted_off_title"), tx("wanted_off_body")))
        return done()
    }
    // The choices are links (GET): the filter is part of the address, so a download keeps it.
    val kept = listOf("sync", "service", "since").mapNotNull { k -> r.query[k]?.takeIf { it.isNotEmpty() }?.let { k to it } }
    fun link(albums: Boolean = byAlbum, ticked: Boolean = got, format: String? = null) =
        "/tools/wanted" + (listOfNotNull("view=albums".takeIf { albums }, "all=true".takeIf { ticked }) + kept.map { (k, v) -> "$k=${q(v)}" } + listOfNotNull(format?.let { "format=$it" })).joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    val hidden = kept.joinToString("") { (k, v) -> """<input type="hidden" name="$k" value="${h(v)}">""" } +
        (if (byAlbum) """<input type="hidden" name="view" value="albums">""" else "") + if (got) """<input type="hidden" name="all" value="true">""" else ""
    val count = WantedCount.of(this, all)

    if (all.isNotEmpty()) {
        val formats = WANTED_FORMATS.joinToString("") { (f, label) -> """<a href="${h(link(format = f.name.lowercase()))}" download>${h(label)}</a>""" }
        body.append("""<div class="wt-top"><div><b class="wt-n" id="wt-n">${count.open}</b><span id="wt-s">${h(count.line)}</span></div>""")
        body.append(if (count.open == 0 && !got) "" else """<details class="mo wt-ex"><summary class="button">$DOWNLOAD<span>${th("csv_export")}</span></summary><div class="menu"><b class="t">${th("csv_export")}</b>$formats</div></details>""")
        body.append("</div>")
    }
    body.append(wantedWhereRow(sync))
    if (servers.size > 1 || sync.isNotEmpty()) {
        val opts = """<option value="">${th("web_stats_all_syncs")}</option>""" + servers.joinToString("") { j -> """<option value="${h(j.id)}"${if (j.id == sync || j.name.equals(sync, ignoreCase = true)) " selected" else ""}>${h(j.name)}</option>""" }
        body.append("""<form method="get" action="/tools/wanted" class="wt-pick"><select name="sync" aria-label="${th("web_stats_sync")}" onchange="this.form.submit()">$opts</select>""")
        if (byAlbum) body.append("""<input type="hidden" name="view" value="albums">""")
        if (got) body.append("""<input type="hidden" name="all" value="true">""")
        body.append("""<noscript><button class="secondary">${th("web_stats_show")}</button></noscript></form>""")
    }
    if (all.isNotEmpty()) {
        fun chip(id: String, on: Boolean, href: String, label: String) = """<a class="chip${if (on) " on" else ""}"$id href="${h(href)}"${if (on) " aria-current=\"true\"" else ""}>${h(label)}</a>"""
        body.append("""<div class="chips wt-chips">""")
        body.append(chip(""" id="wt-open"""", !got, link(ticked = false), count.openChip)).append(chip(""" id="wt-got"""", got, link(ticked = true), count.gotChip))
        body.append(chip("", byAlbum, link(albums = !byAlbum), tx("tools_wanted_by_album"))).append("</div>")
    }
    val list = all.filter { it.got == got }
    if (list.isEmpty()) {
        body.append(if (got && all.isNotEmpty()) """<p class="wt-none muted">${th("tools_wanted_none_ticked")}</p>""" else """<div class="wt-none"><span class="ei good">${PhoneLook.icon("check")}</span><p>${th("tools_wanted_empty")}</p></div>""")
    } else {
        body.append("""<form id="wanted" method="post" action="/tools/wanted">$hidden""")
        val loc = java.util.Locale.getDefault().let { WantedBuy.qobuzLocale(it.language, it.country) }
        Wanted.sections(list, env.store.data, byAlbum, sync).forEach { body.append(wantedSection(it, loc)) }
        body.append("</form>")
    }
    // The bar is always in the page, hidden until a song that can be asked for is ticked: the script shows it.
    body.append("""<form method="post" action="/tools/wanted" class="wt-bar" id="wt-bar"${if (count.bar == null) " hidden" else ""}><div><b id="wt-b">${h(count.bar.orEmpty())}</b><small>${th("wanted_complete_desc")}</small></div><button name="action" value="rescan">${PhoneLook.icon("sync")}<span>${th("wanted_complete")}</span></button></form>""")
    body.append("""<p class="muted wt-foot">${th("web_the_tracks_of_your_playlists_that_2")} ${th("web_the_songs_not_found_on_every", """<a href="/tools/notfound">""")}</p>""")
    if (list.isNotEmpty()) body.append(TICK_SCRIPT)
    done()
}

/** The page's numbers in words, for the page and for the answer to a tick made with the script. */
private class WantedCount(val open: Int, val line: String, val openChip: String, val gotChip: String, val bar: String?) {
    companion object {
        fun of(web: Web, all: List<Wanted.Want>): WantedCount {
            val got = all.count { it.got }
            val open = all.size - got
            val songs = LibraryRescan.plan(web.env.store.data)?.songs
            return WantedCount(open, Texts.plural("wanted_hero", open, got), tx("wanted_chip_open", open), tx("wanted_chip_got", got), songs?.let { Texts.plural("wanted_ticked", it, it) })
        }
    }
}

/** A tick, one taken back, or a whole group's: by the ids sent ("id", "tick", "untick"), or by the group's button ("group", its key). */
private fun Web.wantedTick(r: Web.Req) {
    val asked = r.form.filterKeys { it == "sync" || it == "service" || it == "since" }
    val gotPage = r.form["all"] == "true"
    val group = r.form["group"]
    val ids = if (group == null) r.rawForm.filter { it.first == "id" || it.first == "tick" || it.first == "untick" }.map { it.second }
        else runCatching { wantedList(asked, true) }.getOrDefault(emptyList()).filter { it.got == gotPage }
            .let { Wanted.sections(it, env.store.data, r.form["view"] == "albums", r.form["sync"]) }.firstOrNull { it.key == group }?.rows.orEmpty().map { it.want.id }
    val got = if (group != null) !gotPage else r.form["untick"] == null && r.form["action"] != "untick"
    val n = Wanted.mark(env.store, ids, got)
    if (n > 0) WantedFolderServer.run(env)
    if (r.ex.requestHeaders.getFirst("Accept").orEmpty().startsWith("application/json")) {
        val c = WantedCount.of(this, runCatching { wantedList(asked, true) }.getOrDefault(emptyList()))
        return send(r.ex, 200, buildJsonObject { put("n", c.open.toString()); put("s", c.line); put("open", c.openChip); put("got", c.gotChip); put("b", c.bar.orEmpty()) }.toString(), "application/json")
    }
    val back = "/tools/wanted?" + (listOf("view", "all") + asked.keys).mapNotNull { k -> r.form[k]?.takeIf { it.isNotEmpty() }?.let { "$k=${q(it)}&" } }.joinToString("")
    redirect(r.ex, "${back}ok=${q(if (got) tx("web_ticked_got_them", n) else tx("web_back_on_the_list", n))}")
}

private fun wantedDay(d: java.time.LocalDate): String = d.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(Language.locale))

/** A heading and its songs. A song: the tick with its title and artist, and at the end where to buy it, with what is known of it. */
private fun Web.wantedSection(s: Wanted.Section, loc: String): String = buildString {
    val album = s.album
    // Plain search links to the stores, in the browser: no affiliate parameter, nothing sent from here.
    fun buy(name: String, bandcamp: String, qobuz: String, about: String = "") =
        """<details class="mo"><summary aria-label="${th("wanted_buy")}: ${h(name)}"><i class="wt-cart"></i></summary><div class="menu"><b class="t">${h(name)}</b><a href="${h(bandcamp)}" target="_blank" rel="noopener noreferrer">${th("wanted_buy_bandcamp")}</a><a href="${h(qobuz)}" target="_blank" rel="noopener noreferrer">${th("wanted_buy_qobuz")}</a>$about</div></details>"""
    val heading = if (album != null) h(album.artist) + " — " + (if (album.album.isBlank()) th("tools_wanted_no_album") else h(album.album)) else th("wanted_from", h(s.sync!!.syncName))
    append("""<section class="wt-g"><div class="wt-h"><div><h2 class="wt-t">$heading</h2><small>${h(Texts.plural("wanted_group", s.rows.size, s.rows.size, wantedDay(s.since)))}</small></div>""")
    if (s.rows.size > 1) {
        val all = th("review_select_all"); val none = th("review_clear_selection")
        append("""<button class="link" name="group" value="${h(s.key)}" data-all="$all" data-none="$none">${if (s.rows.all { it.want.got }) none else all}</button>""")
    }
    if (album != null && album.album.isNotBlank()) append(buy("${album.artist} — ${album.album}", WantedBuy.bandcamp(album.artist, album.album, album = true), WantedBuy.qobuz(album.artist, album.album, loc)))
    append("""</div><div class="card wt-l">""")
    s.rows.forEach { row ->
        val w = row.want
        val names = row.syncs.joinToString(", ") { it.syncName }
        val line = listOfNotNull(
            w.artistLine.takeIf { it.isNotBlank() && it != album?.artist },
            w.album.takeIf { album == null && it.isNotBlank() },
            names.takeIf { it.isNotEmpty() }?.let { tx(if (album == null) "wanted_also" else "wanted_from", it) },
            row.since?.let { tx("wanted_since", wantedDay(it)) },
        ).joinToString(" · ")
        val services = w.syncs.map { it.source }.distinct().joinToString(", ") { Providers.byId(it)?.label(env) ?: it }
        val about = listOfNotNull(
            services.takeIf { it.isNotEmpty() }?.let { h(it) },
            w.durationMs.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60_000, it / 1000 % 60) },
            w.isrc?.let { th("web_isrc", h(it)) },
        ).joinToString(" · ")
        append("""<div class="wt-r"><button class="wt-c" name="${if (w.got) "untick" else "tick"}" value="${h(w.id)}" role="checkbox" aria-checked="${w.got}"><i></i><span><b>${h(w.title)}</b>${if (line.isEmpty()) "" else "<small>${h(line)}</small>"}</span></button>""")
        // An album's songs are bought with it, from its heading; there they only say what is known of them.
        append(buy(w.toString(), WantedBuy.bandcamp(w), WantedBuy.qobuz(w, loc), "<small>$about</small>" + w.recordingMbid?.let { """<a href="https://musicbrainz.org/recording/$it" target="_blank" rel="noopener noreferrer">MusicBrainz</a>""" }.orEmpty()))
        append("</div>")
    }
    append("</div></section>")
}

/** What the row says, and whether something is wrong with it. */
private fun Web.wantedWhereLine(): Triple<String, String, Boolean> {
    val s = env.store.data.settings
    val folder = s.wantedFolder.trim().takeIf { it.isNotEmpty() && env.may(Permissions.FOLDERS) }
    val lidarr = if (env.may(Permissions.API)) LidarrSettings.read(env).let { it.auto && it.configured } else false
    val problem = folder?.let { WantedFolderServer.problem(env) }
    val written = folder?.let { WantedFolderServer.writtenAt(env) }?.let { at ->
        val t = java.time.Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        val time = t.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        tx("web_wanted_written", if (t.toLocalDate() == java.time.LocalDate.now()) time else wantedDay(t.toLocalDate()) + ", " + time)
    }
    return when {
        problem != null -> Triple(tx("wanted_where_title"), problem, true)
        folder == null && !lidarr -> Triple(tx("wanted_where_title"), tx("web_wanted_not_set"), false)
        else -> Triple(tx("web_wanted_itself"), listOfNotNull(folder ?: "Lidarr", tx("wanted_every_sync"), written, tx("web_wanted_lidarr_too").takeIf { folder != null && lidarr }).joinToString(" · "), false)
    }
}

private fun Web.wantedWhereRow(sync: String): String {
    if (!env.may(Permissions.FOLDERS) && !env.may(Permissions.API)) return ""
    val (head, line, wrong) = wantedWhereLine()
    return """<a class="card wt-w${if (wrong) " bad" else ""}" id="wt-w" href="/tools/wanted/where${if (sync.isEmpty()) "" else "?sync=${q(sync)}"}">${PhoneLook.icon("folder")}<span><b>${h(head)}</b><small>${h(line)}</small></span></a>"""
}

/**
 * "Where the list goes", opened from Missing on my server: the folder on this server and Lidarr, each a row that says how it
 * stands and opens in place to its form (the forms post to /tools/wanted, as they always did), and the address Lidarr reads the list from.
 */
internal fun Web.wantedWherePage(r: Web.Req) {
    if (r.method == "POST") return wantedPage(r)
    val s = env.store.data.settings
    val sync = r.query["sync"].orEmpty()
    val body = StringBuilder(WANTED_STYLE).append(notice(r)).append("""<div class="wt">""")
    fun row(id: String, icon: String, name: String, line: String, wrong: Boolean, card: String) = if (card.isEmpty()) "" else
        """<details class="wt-set" data-of="$id"${if (r.query["open"] == id || wrong) " open" else ""}><summary class="card wt-w${if (wrong) " bad" else ""}">${PhoneLook.icon(icon)}<span><b>${h(name)}</b><small>${h(line)}</small></span></summary>$card</details>"""
    val problem = WantedFolderServer.problem(env)?.takeIf { s.wantedFolder.isNotBlank() }
    val formats = WantedFolder.parseFormats(s.wantedFolderFormats)
    val folder = if (s.wantedFolder.isBlank()) tx("wanted_where_no_folder") else s.wantedFolder + " · " + FOLDER_LABELS.filterKeys { it in formats }.values.joinToString(", ")
    body.append(row("folder", "folder", tx("wanted_folder_title"), problem ?: folder, problem != null, wantedFolderCard()))
    if (env.may(Permissions.API)) {
        val c = LidarrSettings.read(env)
        val state = tx(when { !c.configured -> "not_connected"; c.auto -> "wanted_lidarr_itself"; else -> "wanted_lidarr_by_hand" })
        val address = Api.listKey(env)?.let { key -> """<p class="card muted">${th("web_lidarr_settings_import_lists_custom", h(env.baseUrl.trimEnd('/')), key)}</p>""" }.orEmpty()
        body.append(row("lidarr", "list", "Lidarr", state, false, lidarrCard(sync) + address))
    }
    body.append("""<p class="muted wt-foot">${th("wanted_where_footer")}</p></div>""").append(WHERE_SCRIPT)
    send(r.ex, 200, page(tx("wanted_where_title"), body.toString()))
}

private const val DOWNLOAD = """<svg class="mi" aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path fill="currentColor" d="M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z"/></svg>"""

private const val CART = "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M7 18a2 2 0 100 4 2 2 0 000-4zM1 2v2h2l3.6 7.59-1.35 2.45A2 2 0 007 17h12v-2H7.42l1.1-2h7.45c.75 0 1.41-.41 1.75-1.03L21.7 4.96A1 1 0 0020 4H5.21l-.94-2zm16 16a2 2 0 100 4 2 2 0 000-4z'/%3E%3C/svg%3E\")"

/** The page's own styles, on the colours and shapes of the person's look (LookCss.kt); a menu is the pages' own (SyncCards.kt). */
private const val WANTED_STYLE = """<style>
.wt-top{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:8px 16px;margin:4px 4px 14px}.wt-top>div{min-width:0}.wt-top>div>span{display:block;color:var(--ink-2);font-size:15px}
.wt-n{display:block;font-size:46px;line-height:1.1;font-weight:800;color:var(--link)}
.wt .wt-ex>summary{width:auto!important;height:auto!important;min-height:44px;gap:8px;padding:0 18px;color:var(--accent-ink)}.wt .wt-ex>summary:hover{filter:none}.wt .wt-ex>summary .mi{width:20px;height:20px}
.wt .wt-w{display:flex;align-items:center;gap:14px;min-height:64px;box-sizing:border-box;margin:0 0 12px;padding:10px 14px!important;color:var(--ink);text-decoration:none;cursor:pointer;list-style:none}.wt-w::-webkit-details-marker{display:none}
.wt-w>.mi{flex:none;width:40px!important;height:40px!important;box-sizing:border-box;padding:10px;border-radius:50%;background:var(--sel-flat);color:var(--sel-ink)}.wt-w>span{flex:1;min-width:0;overflow-wrap:anywhere}.wt-w b{display:block;font-weight:600;font-size:16px}.wt-w small{display:block;font-size:14px;color:var(--ink-2)}.wt-w.bad small{color:var(--err)}
.wt .wt-w::after{content:"";display:block;position:static;flex:none;width:9px;height:9px;margin:0 6px;border:solid var(--ink-3);border-width:2px 2px 0 0;transform:rotate(45deg)}[dir=rtl] .wt .wt-w::after{transform:rotate(-135deg)}.wt-set>.wt-w::after{transform:rotate(135deg)}.wt-set[open]>.wt-w::after{transform:rotate(-45deg)}
.wt-set #folder>h3{display:none}
.wt-pick{margin:0 0 4px;display:flex;gap:8px}.wt-pick select{flex:1;min-width:0}
.wt-chips{margin:12px 0 4px}.wt-chips .chip{min-height:36px;padding:0 14px;box-sizing:border-box}.wt-chips .chip:last-child{margin-inline-start:auto}
.wt-h{display:flex;align-items:center;gap:8px;margin:18px 4px 8px}.wt-h>div{flex:1;min-width:0}.wt .wt-t{margin:0!important;font-size:15px!important;line-height:1.35!important;font-weight:600;color:var(--ink)!important;overflow-wrap:anywhere}.wt .wt-t::before{display:none!important}.wt-h small{color:var(--ink-3);font-size:13px}.wt-h .link{flex:none;min-height:44px;padding:0 4px;text-decoration:none;font-weight:600;font-size:14px}
.wt .wt-l{padding:0!important;margin-bottom:0}
.wt-r{display:flex;align-items:center;padding-inline-end:6px}.wt-r+.wt-r{border-top:1px solid var(--line)}
.wt .wt-c{flex:1;display:flex;align-items:center;gap:14px;min-width:0;min-height:60px;margin:0;padding:8px 0 8px 14px!important;border:0;border-radius:0!important;background:none!important;box-shadow:none!important;color:var(--ink)!important;font:inherit;text-align:start;overflow-wrap:anywhere}
.wt-c>i{flex:none;position:relative;width:24px;height:24px;box-sizing:border-box;border:2px solid var(--ink-3);border-radius:50%}.wt-c>span{flex:1;min-width:0}.wt-c b{display:block;font-weight:500;font-size:16px}.wt-c small{display:block;font-size:14px;color:var(--ink-2)}
.wt-c[aria-checked=true]>i{background:var(--link);border-color:var(--link)}.wt-c[aria-checked=true]>i::after{content:"";position:absolute;left:6px;top:2px;width:6px;height:11px;box-sizing:border-box;border:solid var(--bg);border-width:0 2px 2px 0;transform:rotate(45deg)}.wt-c[aria-checked=true] b{color:var(--ink-3);text-decoration:line-through}
.wt-c:focus-visible{outline:3px solid var(--link);outline-offset:-3px}
.wt-cart{display:block;width:22px;height:22px;background:currentColor;-webkit-mask:$CART center/22px no-repeat;mask:$CART center/22px no-repeat}
.wt .menu small{display:block;padding:8px 18px;color:var(--ink-3)}
.wt-bar{position:sticky;z-index:25;bottom:16px;max-height:45vh;overflow:auto;display:flex;flex-wrap:wrap;align-items:center;gap:10px 14px;margin:20px 0 0;padding:12px 12px 12px 18px;border-radius:24px;background:var(--surface-2);color:var(--ink);box-shadow:0 8px 30px rgba(0,0,0,.35)}.wt-bar[hidden]{display:none}
.wt-bar>div{flex:1 1 160px;min-width:0}.wt-bar b,.wt-bar small{display:block}.wt-bar small{font-size:13px;color:var(--ink-2)}.wt-bar button{display:flex;align-items:center;justify-content:center;gap:8px;min-height:44px;margin-inline-start:auto}.wt-bar .mi{width:20px;height:20px}
.wt-empty,.wt-none{display:flex;flex-direction:column;align-items:center;gap:10px;padding:32px 20px;text-align:center}.wt-empty b{font-size:19px}.wt-empty p,.wt-none p{margin:0;color:var(--ink-2)}.wt .ei{display:flex;align-items:center;justify-content:center;width:72px;height:72px;border-radius:50%;background:var(--accent-2);color:var(--accent-2-ink)}.wt .ei .mi{width:34px!important;height:34px!important}
.wt-foot{margin:20px 4px 0;font-size:13px}
@media (max-width:599px),(min-width:600px) and (max-width:960px) and (max-height:480px) and (pointer:coarse){.wt-bar{bottom:calc(88px + env(safe-area-inset-bottom))}}
@media (min-width:600px) and (max-width:960px) and (max-height:480px) and (pointer:coarse){.wt-bar{bottom:calc(10px + env(safe-area-inset-bottom))}}
</style>"""

/** A tick stays where it is, struck through, and the numbers follow; one after the other, as the server is asked. Refused or not answered: the page again, as it is there. */
private const val TICK_SCRIPT = """<script>(function(){var f=document.getElementById('wanted'),q=Promise.resolve();
function put(i,t){document.getElementById(i).textContent=t}
function show(c,on){c.setAttribute('aria-checked',on);c.name=on?'untick':'tick'}
function group(s){var a=s.querySelector('.wt-h .link');if(a)a.textContent=s.querySelector('.wt-c[aria-checked=false]')?a.getAttribute('data-all'):a.getAttribute('data-none')}
function save(cs,on){var b=['action='+(on?'tick':'untick')];cs.forEach(function(c){show(c,on);b.push('id='+encodeURIComponent(c.value))});
['sync','service','since'].forEach(function(n){var e=f.querySelector('input[name='+n+']');if(e)b.push(n+'='+encodeURIComponent(e.value))});
q=q.then(function(){return fetch(f.getAttribute('action'),{method:'POST',credentials:'same-origin',headers:{'Content-Type':'application/x-www-form-urlencoded','Accept':'application/json'},body:b.join('&')})})
.then(function(r){if(!r.ok)throw 0;return r.json()}).then(function(j){put('wt-n',j.n);put('wt-s',j.s);put('wt-open',j.open);put('wt-got',j.got);if(j.b)put('wt-b',j.b);document.getElementById('wt-bar').hidden=!j.b}).catch(function(){location.reload()})}
f.addEventListener('click',function(e){var c=e.target.closest('.wt-c'),g=e.target.closest('.wt-h .link'),s=e.target.closest('.wt-g');if(!c&&!g)return;e.preventDefault();
if(c)save([c],c.getAttribute('aria-checked')!=='true');else{var on=!!s.querySelector('.wt-c[aria-checked=false]');save([].filter.call(s.querySelectorAll('.wt-c'),function(x){return x.getAttribute('aria-checked')!==String(on)}),on)}group(s)})})()</script>"""

/** An address kept from before "Where the list goes" was a page of its own (/tools/wanted#folder, #lidarr) still leads there. */
private const val OLD_PLACES = """<script>(function(){var h=location.hash,w=document.getElementById('wt-w');if(w&&(h==='#folder'||h==='#lidarr'))location.replace(w.href+h)})()</script>"""

/** The row an address names (#folder, #lidarr) is open. */
private const val WHERE_SCRIPT = """<script>(function(){function o(){var d=document.querySelector('.wt-set[data-of="'+location.hash.slice(1).replace(/[^a-z]/g,'')+'"]');if(d){d.open=true;d.scrollIntoView()}}o();addEventListener('hashchange',o)})()</script>"""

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
    body.append("""<p class="muted">${th("web_download")} ${WANTED_FORMATS.joinToString(" · ") { (f, l) -> """<a href="${h(link(f.name.lowercase()))}" download>${h(l)}</a>""" }}</p>""")
    val name = if (on.isEmpty()) tx("web_stats_chart_not_found") else tx("to_fix_not_found_on", label(on))
    body.append("""<form method="post" action="/tools/notfound" class="row"><input type="hidden" name="on" value="${h(on)}"><label>${th("not_found_save_playlist")} <input name="name" value="${h(name)}" required maxlength="200"></label> <button>${th("web_lidarr_save")}</button></form></div>""")
    body.append("""<div class="card"><p>${th("web_tracks_3", list.size)}</p>""")
    list.forEach { w ->
        val bits = listOfNotNull(w.album.takeIf { it.isNotBlank() }?.let { h(it) }, th("web_from_2", w.syncs.joinToString(", ") { h(it.syncName) }))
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
        append("""<p class="muted">${th("web_wanted_folder_1")} ${if (edition == Html.Edition.DESKTOP) "" else th("web_wanted_folder_2") + " "}${th("web_leave_it_empty_to_stop")}</p>""")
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
        wantedFolderProblem(folder)?.let { return redirect(r.ex, "/tools/wanted/where?open=folder&err=${q(it)}#folder") }
        if (formats.isEmpty()) return redirect(r.ex, "/tools/wanted/where?open=folder&err=${q(tx("web_tick_at_least_one_format"))}#folder")
    }
    env.store.updateSettings { it.copy(wantedFolder = folder, wantedFolderFormats = formats.ifEmpty { it.wantedFolderFormats }, wantedFolderPerSync = if (useData) it.wantedFolderPerSync else r.form["persync"] != null) }
    WantedFolderServer.run(env)
    if (folder.isEmpty()) return redirect(r.ex, "/tools/wanted/where?open=folder&ok=${q(tx("web_saved_the_list_is_no_longer"))}#folder")
    WantedFolderServer.problem(env)?.let { return redirect(r.ex, "/tools/wanted/where?open=folder&err=${q(it)}#folder") }
    val files = WantedFolderServer.filesIn(folder)
    val host = if (useData) " ${tx("web_on_the_host_inside_your_trackhop_2")}" else ""
    redirect(r.ex, "/tools/wanted/where?open=folder&ok=${q("${tx("web_saved_the_files_are_in", folder, host)} " + if (files.isEmpty()) tx("web_no_file_yet_the_list_is") else tx("web_written", files.joinToString(", ")))}#folder")
}
