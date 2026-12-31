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
    val body = StringBuilder(ToolLook.STYLE).append(notice(r)).append("""<div class="wt">""")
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
        val exports = if (count.open == 0 && !got) "" else ToolLook.exports(WANTED_FORMATS.map { (f, label) -> link(format = f.name.lowercase()) to label })
        body.append(ToolLook.top(count.open, count.line, exports))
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
        body.append("""<div class="chips wt-chips">""")
        body.append(ToolLook.chip(!got, link(ticked = false), count.openChip, "wt-open")).append(ToolLook.chip(got, link(ticked = true), count.gotChip, "wt-got"))
        body.append(ToolLook.chip(byAlbum, link(albums = !byAlbum), tx("tools_wanted_by_album"))).append("</div>")
    }
    val list = all.filter { it.got == got }
    if (list.isEmpty()) {
        body.append(if (got && all.isNotEmpty()) """<p class="wt-none muted">${th("tools_wanted_none_ticked")}</p>""" else ToolLook.allGood(tx("tools_wanted_empty")))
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
    val body = StringBuilder(ToolLook.STYLE).append(notice(r)).append("""<div class="wt">""")
    fun row(id: String, icon: String, name: String, line: String, wrong: Boolean, card: String) =
        if (card.isEmpty()) "" else ToolLook.fold(id, icon, name, line, card, open = r.query["open"] == id || wrong, wrong = wrong)
    val problem = WantedFolderServer.problem(env)?.takeIf { s.wantedFolder.isNotBlank() }
    val formats = WantedFolder.parseFormats(s.wantedFolderFormats)
    val folder = if (s.wantedFolder.isBlank()) tx("wanted_where_no_folder") else s.wantedFolder + " · " + FOLDER_LABELS.filterKeys { it in formats }.values.joinToString(", ")
    body.append(row("folder", "folder", tx("wanted_folder_title"), problem ?: folder, problem != null, wantedFolderCard()))
    if (env.may(Permissions.API)) {
        val c = LidarrSettings.read(env)
        val state = tx(when { !c.configured -> "not_connected"; c.auto -> "wanted_lidarr_itself"; else -> "wanted_lidarr_by_hand" })
        body.append(row("lidarr", "list", "Lidarr", state, false, lidarrCard(sync)))
    }
    body.append("</div>").append(ToolLook.OPEN)
    send(r.ex, 200, page(tx("wanted_where_title"), body.toString()))
}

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
    val body = StringBuilder(ToolLook.STYLE).append(notice(r)).append("""<div class="wt">""")
    val about = """<p class="muted wt-foot">${th("web_the_songs_your_syncs_last_runs", """<a href="/tools/wanted">""")}</p></div>"""
    if (services.isEmpty()) return send(r.ex, 200, page(title, body.append(ToolLook.allGood(tx("web_nothing_missing_your_syncs_found"))).append(about).toString()))
    fun link(service: String = on, format: String? = null) =
        "/tools/notfound" + listOfNotNull(service.takeIf { it.isNotEmpty() }?.let { "on=${q(it)}" }, format?.let { "format=$it" }).joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    val name = if (on.isEmpty()) tx("web_stats_chart_not_found") else tx("to_fix_not_found_on", label(on))
    body.append(ToolLook.top(list.size, name, ToolLook.exports(WANTED_FORMATS.map { (f, l) -> link(format = f.name.lowercase()) to l })))
    // Where they are missing: links (GET), so a download keeps the choice.
    if (services.size > 1 || on.isNotEmpty()) {
        val all = if (on.isEmpty()) list.size else Wanted.list(env.store.data, filter = Wanted.Filter(scope = Wanted.Scope.ALL)).size
        body.append("""<div class="chips wt-chips wt-many" role="group" aria-label="${th("not_found_missing_on")}">""").append(ToolLook.chip(on.isEmpty(), link(""), tx("web_all_services", all)))
        services.forEach { (id, n) -> body.append(ToolLook.chip(id == on, link(id), "${label(id)} ($n)")) }
        body.append("</div>")
    }
    val save = """<form method="post" action="/tools/notfound" class="card wt-form"><input type="hidden" name="on" value="${h(on)}"><label for="wt-name">${th("not_found_playlist_name")}</label><input type="text" id="wt-name" name="name" value="${h(name)}" required maxlength="200"><p class="wt-do"><button>${th("web_lidarr_save")}</button></p></form>"""
    body.append(ToolLook.fold("save", "folder", tx("not_found_save_playlist"), tp("not_found_playlist_hint", list.size, list.size), save))
    body.append("""<div class="card wt-l">""")
    list.forEach { w -> body.append(ToolLook.song(w.title, listOfNotNull(w.artistLine.takeIf { it.isNotBlank() }, w.album.takeIf { it.isNotBlank() }, tx("web_from_2", w.syncs.joinToString(", ") { it.syncName })).joinToString(" · "))) }
    body.append("</div>").append(about)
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
        val own = WantedFolderServer.dataFolder(env.dataDir).path
        // An iPhone shows nobody the app's own folder.
        val reach = Auth.appRedirect == null
        append("""<form method="post" action="/tools/wanted" class="card wt-form" id="folder"><input type="hidden" name="action" value="folder"><h3>${th("wanted_folder_title")}</h3>""")
        append("""<p>${th("wanted_where_footer")}</p>""")
        if (problem != null) append("""<p class="err" role="alert">${h(problem)}</p>""")
        if (FolderPick.chooser != null) append(FolderPick.field(th("web_folder"), s.wantedFolder, "/lists", env))
        else append("""<label for="wt-folder">${th("web_folder")}</label><input type="text" id="wt-folder" name="folder" value="${h(s.wantedFolder)}" placeholder="/lists">""")
        append("""<label id="wt-formats">${th("web_formats")}</label><div class="wt-ticks" role="group" aria-labelledby="wt-formats">""")
        WantedFolder.FORMATS.forEach { f -> append("""<label class="check inline"><input type="checkbox" name="format" value="${f.name.lowercase()}"${if (f in on) " checked" else ""}> ${h(FOLDER_LABELS.getValue(f))}</label>""") }
        append("</div>")
        if (WantedFolderServer.lookingUp(env)) append("""<p class="muted">${th("web_artists_are_being_looked_up_on")}</p>""")
        append("""<label class="check"><input type="checkbox" name="persync"${if (s.wantedFolderPerSync) " checked" else ""}> <span>${th("web_one_file_per_sync_too_trackhop")}</span></label>""")
        append("""<p class="wt-do"><button>${th("web_lidarr_save")}</button>${if (reach) """<button class="secondary" name="usedata" value="1" formaction="/tools/wanted" formnovalidate>${th("web_use_trackhops_data_folder")}</button>""" else ""}</p>""")
        if (reach) append("""<p class="wt-path">${th("web_on_the_host_inside_your_trackhop", h(own))}</p>""")
        append(ToolLook.more(
            "${th("web_wanted_folder_1")} ${th("web_leave_it_empty_to_stop")}",
            if (edition == Html.Edition.DESKTOP) "" else th("web_wanted_folder_2"),
            th("web_the_first_time_artists_are_looked"),
        ))
        append("</form>")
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
    redirect(r.ex, "/tools/wanted/where?open=folder&ok=${q("${tx("web_saved_the_files_are_in", FolderPick.label(folder), host)} " + if (files.isEmpty()) tx("web_no_file_yet_the_list_is") else tx("web_written", files.joinToString(", ")))}#folder")
}
