package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.LibraryStars
import com.xlollx.songport.sync.NamePatterns
import com.xlollx.songport.sync.PlaylistFiles

/**
 * The File service's playlists (CSV files in the data folder) and the Tools that move playlists in
 * and out as files, as the app's Tools › File playlists and Export a playlist do: upload a file in
 * any format Trackhop reads, download one as CSV, M3U, XSPF, JSPF, WPL/ZPL or plain text, delete one, and
 * export any service's playlist the same way.
 */
internal enum class ExportFormat(private val named: String?, val ext: String, val mime: String) {
    CSV("CSV", "csv", "text/csv"),
    M3U("M3U", "m3u", "audio/x-mpegurl"),
    XSPF("XSPF", "xspf", "application/xspf+xml"),
    JSPF("JSPF (ListenBrainz)", "jspf", "application/json"),
    WPL("WPL (Windows Media Player)", "wpl", "application/vnd.ms-wpl"),
    ZPL("ZPL (Zune)", "zpl", "application/vnd.ms-wpl"),
    TEXT(null, "txt", "text/plain"),
    SOUNDIIZ(null, "json", "application/json"),
    OPML(null, "opml", "text/x-opml"),
    ;

    /** Asked each time: the name of a format is in the language of the page that shows it. */
    val label: String get() = named ?: tx("format_${name.lowercase()}")

    /** [link]: each track's page on its service (#150), for a service's playlist; File playlists have none. */
    fun encode(name: String, tracks: List<Track>, link: (Track) -> String? = { null }, from: String? = null): String = when (this) {
        CSV -> CsvCodec.encode(tracks, link, from)
        M3U -> PlaylistFiles.toM3u(tracks)
        XSPF -> PlaylistFiles.toXspf(name, tracks, link)
        JSPF -> PlaylistFiles.toJspf(name, tracks, link)
        WPL -> PlaylistFiles.toWpl(name, tracks)
        ZPL -> PlaylistFiles.toWpl(name, tracks, zune = true)
        TEXT -> PlaylistFiles.toText(tracks)
        SOUNDIIZ -> PlaylistFiles.toSoundiizJson(tracks, link)
        OPML -> PlaylistFiles.toOpml(name, tracks)
    }

    /** [tracks] in this format; for OPML the feeds the shows lack are looked up first (Apple's directory, paced). */
    fun render(env: com.xlollx.songport.platform.Env, name: String, tracks: List<Track>, link: (Track) -> String? = { null }, from: String? = null): String =
        if (this == OPML) runBlocking { encode(name, com.xlollx.songport.sync.Podcasts.withFeeds(env, tracks)) } else encode(name, tracks, link, from)

    companion object {
        /** The formats offered: OPML (podcasts) is 1.18's (Features). */
        fun offered() = entries.filter { it != OPML || Features.v2 }
        fun of(s: String?) = offered().firstOrNull { it.ext == s?.lowercase() } ?: CSV
    }
}

internal fun Web.csvFiles() = LocalFilesProvider.dir(env).listFiles { f -> f.isFile && f.extension == "csv" }.orEmpty().sortedBy { it.name.lowercase() }

internal fun Web.fileList(sample: String = "", all: Boolean = false, updated: String? = null): String {
    val files = csvFiles()
    val sb = StringBuilder(undoCard(updated)).append(watchedFolderCard())
    if (files.isEmpty()) sb.append("""<div class="wt-none"><span class="ei">${PhoneLook.icon("folder")}</span><p>${th("web_no_playlist_files_yet")}</p></div>""")
    // Select all / None: plain links (the page works without JavaScript), the list drawn again ticked or not.
    if (files.size > 1) {
        val keep = if (sample.isEmpty()) "" else "sample=${q(sample)}"
        sb.append("""<p class="muted wt-all"><a href="/connectors/csv?${listOf("all=1", keep).filter { it.isNotEmpty() }.joinToString("&amp;")}">${th("transfer_select_all")}</a> · <a href="/connectors/csv${if (keep.isEmpty()) "" else "?$keep"}">${th("sched_none")}</a></p>""")
    }
    if (files.isNotEmpty()) sb.append(files.joinToString("", """<div class="card wt-l">""", "</div>") { f -> fileRow(f, all, updated) })
    if (files.size > 1) sb.append(
        """<form id="bulk" method="post" action="/files/bulk" class="card wt-form" onsubmit="return event.submitter.value != 'delete' || confirm('${h(Html.js(tx("web_delete_ticked_files")))}')">""" +
            """<label for="bulkf">${th("web_with_the_ticked_files")}</label><select id="bulkf" name="format">""" +
            ExportFormat.offered().joinToString("") { """<option value="${it.ext}">${h(it.label)}</option>""" } +
            """</select><p class="wt-do"><button class="secondary" name="action" value="zip">${th("web_download_as_zip")}</button> """ +
            """<button class="danger" name="action" value="delete">${th("delete")}</button></p></form>""",
    )
    val own = env.store.data.settings.fileNameLayout == "CUSTOM"
    sb.append(
        """<form method="post" action="/files" enctype="multipart/form-data" class="card wt-form"><label for="upf">${th("web_add_a_playlist_file_csv_m3u")}</label>
<input type="file" id="upf" name="file" required>
<p class="wt-do"><button>${th("web_upload")}</button></p>
<p class="muted">${th("web_a_file_can_be_as_big")}</p>
<details class="wt-how"${if (own || sample.isNotEmpty()) " open" else ""}><summary>${th("web_names_like_a_b_c_in")}</summary><select name="names" aria-label="${th("web_names_like_a_b_c_in")}">${nameLayoutOptions()}</select>
<p class="muted">${th("web_automatic_reads_them_as_artist")}</p>
<label for="ptns">${th("web_your_own_patterns")}</label>
<textarea id="ptns" name="patterns" rows="4" spellcheck="false" style="font-family:monospace">${h(env.store.data.settings.fileNamePatterns.joinToString("\n"))}</textarea>
<label for="smp">${th("files_patterns_try")}</label><input type="text" id="smp" name="sample" value="${h(sample)}" spellcheck="false">
<p class="wt-do"><button class="secondary" formaction="/files/try" formenctype="application/x-www-form-urlencoded" formnovalidate>${th("web_try_the_patterns")}</button></p>
<p class="muted">${th("web_patterns_help_1")}
${th("web_patterns_help_2")}
${th("web_patterns_help_3")}
${th("web_patterns_help_4")} <code>{artist}/{album}/{track} {title}</code> · <code>Music/{artist}/**/{year} - {album}/[Disc {disc}/]{track} {title}</code> · <code>{artist} - {album} - {track} {title}</code> · <code>{genre}/{composer}/{album}/{track} {title}</code> · <code>{title} ({artist})</code>.
${th("web_patterns_help_5", """<code>re:^(?&lt;artist&gt;.+?) _ (?&lt;title&gt;.+)$</code>""")}</p></details></form>
<form method="post" action="/files/text" class="card wt-form"><h2 class="wt-t">${th("web_paste_a_playlist")}</h2><label for="ptname">${th("editor_name")}</label><input type="text" id="ptname" name="name" maxlength="120" placeholder="${th("web_from_the_radio")}">
<label for="pttext">${th("web_one_song_per_line_artist_title")}</label><textarea id="pttext" name="text" rows="6" required placeholder="Moderat - A New Error&#10;Bonobo - Kerala"></textarea>
<p class="wt-do"><button>${th("web_save_as_a_file_playlist")}</button></p></form>${newPipeOtherApps()}""",
    )
    if (files.isNotEmpty()) sb.append(starsCard())
    return ToolLook.look(sb.append(ToolLook.about(th("web_playlists_saved_inside_trackhop_a"))).toString())
}

/** A File playlist: its box, its name and songs, and at the end all that can be done with it. */
private fun Web.fileRow(f: java.io.File, ticked: Boolean, updated: String?): String {
    val name = f.nameWithoutExtension
    val n = CsvCodec.parse(f.readText()).size
    val links = ExportFormat.offered().joinToString("") { """<a href="/files/${q(f.name)}?format=${it.ext}" download>${h(it.label)}</a>""" }
    val delete = Html.postButton("/files/${q(f.name)}", tx("delete"), "bad", fields = mapOf("action" to "delete"), confirm = tx("web_delete_a_sync_that_uses_it", name))
    // The box belongs to the "bulk" form below (a form cannot hold the row's own Delete form).
    return """<div class="wt-r"><label class="wt-f"><input type="checkbox" form="bulk" name="f:${h(f.name)}"${if (ticked) " checked" else ""} aria-label="${th("web_select", h(name))}"><span><b>${h(name)}</b><small>${th("web_tracks", n)}</small></span></label>""" +
        """<details class="mo"><summary aria-label="${th("more_actions")}: ${h(name)}">${PhoneLook.icon("more")}</summary><div class="menu"><b class="t">${h(name)}</b><a href="/syncs/new?src=csv&amp;srcPlaylist=${q(name)}">${th("files_send_to")}</a>${fileUpdateLinks(name)}""" +
        (if (name == updated) "" else undoButton(name)) + """<small>${th("web_download")}</small>$links$delete</div></details></div>"""
}

/**
 * "Copy stars for the whole library" (#102): the stars of every rated song in the files go to a
 * server that takes ratings, with no playlist made there (core LibraryStars, as in the app).
 */
private fun Web.starsCard(): String {
    val targets = LibraryStars.targets(env, Providers.connectors())
    val head = """<h2 class="wt-t">${th("library_stars_title")}</h2><p class="muted">${th("library_stars_body")}</p>"""
    if (targets.isEmpty()) return """<div class="card wt-form">$head<p class="muted">${th("library_stars_none")}</p></div>"""
    return """<form method="post" action="/files/stars" class="card wt-form">$head<label for="starsTo">${th("library_stars_to")}</label><select id="starsTo" name="target">""" +
        targets.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" } +
        """</select><label class="check"><input type="checkbox" name="computed"> ${th("editor_copy_computed_ratings")} <span class="muted">${th("web_a_song_you_never_rated_takes")}</span></label>${starsKept(targets, targets.mapTo(HashSet()) { LibraryStars.jobId(it.id) })}
<p class="wt-do"><button>${th("library_stars_go")}</button></p></form>"""
}

/** The form of [starsCard]: the stars-only sync to the server picked, saved (the same one each time) and started. */
internal fun Web.libraryStars(r: Web.Req) {
    val target = LibraryStars.targets(env, Providers.connectors()).firstOrNull { it.id == r.form["target"] }
        ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_pick_a_server_that_takes_star"))}")
    val job = LibraryStars.job(
        env.store.job(LibraryStars.jobId(target.id)), target, r.form["computed"] == "on",
        name = tx("library_stars_sync_name"), sourceName = tx("library_stars_source"), targetName = "★ ${tx("web_stars_only_no_playlist")}",
    )
    saveStarsKept(r.form.filterKeys { it.endsWith("-${target.id}") })
    env.store.upsertJob(job)
    runner.start(job)
    redirect(r.ex, "/syncs/${q(job.id)}")
}

/** "Paste a playlist": the text's lines as a File playlist (PlaylistFiles.parseText, with the user's own patterns). The file's name and its songs. */
internal fun Web.importText(name: String, text: String): Pair<String, Int> {
    val tracks = PlaylistFiles.parseText(text, NamePatterns.compileAll(env.store.data.settings.fileNamePatterns))
    if (tracks.isEmpty()) throw IllegalArgumentException(tx("web_no_songs_found_one_per_line"))
    val n = name.trim().ifEmpty { "${tx("web_pasted")} " + java.time.LocalDateTime.now().withNano(0).withSecond(0).toString().replace('T', ' ') }
    val id = LocalFilesProvider.importTracks(env, n, tracks)
    env.log("files", "pasted $id: ${tracks.size} tracks")
    return id to tracks.size
}

internal fun Web.pasteText(r: Web.Req) {
    // A list pasted under the name of one that is here: that one may be what it is for.
    r.form["name"]?.trim()?.takeIf { it.isNotEmpty() }?.let { n ->
        val tracks = PlaylistFiles.parseText(r.form["text"].orEmpty(), NamePatterns.compileAll(env.store.data.settings.fileNamePatterns))
        if (tracks.isEmpty()) null else nameTaken(n, n) { com.xlollx.songport.sync.FileUpdate.Read(tracks) }
    }?.let { return redirect(r.ex, it) }
    val (id, n) = runCatching { importText(r.form["name"].orEmpty(), r.form["text"].orEmpty()) }.getOrElse { return redirect(r.ex, "/connectors/csv?err=${q(it.message ?: tx("web_error"))}") }
    redirect(r.ex, "/connectors/csv?ok=${q(tp("web_saved_songs", n, id, n))}")
}

/** One of [csvFiles], by its exact name: nothing else in the data folder can be asked for. */
internal fun Web.download(r: Web.Req, name: String) {
    val f = csvFiles().firstOrNull { it.name == name } ?: return send(r.ex, 404, errorPage(404))
    val format = ExportFormat.of(r.query["format"])
    val text = if (format == ExportFormat.CSV) f.readText() else format.render(env, f.nameWithoutExtension, CsvCodec.parse(f.readText()))
    attachment(r, "${f.nameWithoutExtension}.${format.ext}", text, format.mime)
}

internal fun Web.attachment(r: Web.Req, fileName: String, text: String, mime: String) {
    named(r, fileName)
    send(r.ex, 200, text, mime)
}

/** The same with a text made on disk ([file], deleted once sent). */
internal fun Web.attachment(r: Web.Req, fileName: String, file: java.io.File, mime: String) {
    named(r, fileName)
    sendFile(r.ex, file, "$mime; charset=utf-8")
}

private fun Web.named(r: Web.Req, fileName: String) {
    val ascii = fileName.replace(Regex("[^A-Za-z0-9._ ()-]"), "_")
    r.ex.responseHeaders.set("Content-Disposition", "attachment; filename=\"$ascii\"; filename*=UTF-8''${q(fileName).replace("+", "%20")}")
}

/** The ticked files of the list: deleted, or downloaded together as a .zip in one format. */
internal fun Web.bulkFiles(r: Web.Req) {
    val names = r.form.filter { (k, v) -> k.startsWith("f:") && v.isNotEmpty() }.keys.map { it.removePrefix("f:") }.toSet()
    val files = csvFiles().filter { it.name in names }
    if (files.isEmpty()) return redirect(r.ex, "/connectors/csv?err=${q(tx("web_tick_the_files_first"))}")
    when (r.form["action"]) {
        "delete" -> {
            files.forEach { LocalFilesProvider.delete(env, it.nameWithoutExtension) }
            env.log("files", "deleted ${files.size} files")
            redirect(r.ex, "/connectors/csv?ok=${q(tx("web_deleted_files", files.size))}")
        }
        "zip" -> {
            val bytes = zipOf(files, ExportFormat.of(r.form["format"]))
            r.ex.responseHeaders.set("Content-Disposition", "attachment; filename=\"Trackhop playlists.zip\"")
            sendBytes(r.ex, 200, bytes, "application/zip")
        }
        else -> redirect(r.ex, "/connectors/csv")
    }
}

internal fun Web.fileAction(r: Web.Req, name: String) {
    val f = csvFiles().firstOrNull { it.name == name } ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_no_such_file"))}")
    when (r.form["action"]) {
        "delete" -> { LocalFilesProvider.delete(env, f.nameWithoutExtension); redirect(r.ex, "/connectors/csv?ok=${q(tx("web_deleted_3", f.nameWithoutExtension))}") }
        "undo" -> undoFileUpdate(r, f.nameWithoutExtension)
        else -> redirect(r.ex, "/connectors/csv")
    }
}

/** The choices for "A - B - C" names (#49), the saved one selected. */
private fun Web.nameLayoutOptions(): String {
    val saved = PlaylistFiles.NameLayout.of(env.store.data.settings.fileNameLayout)
    return listOf(
        PlaylistFiles.NameLayout.AUTO to tx("files_names_auto"),
        PlaylistFiles.NameLayout.ARTIST_TITLE to tx("files_names_two"),
        PlaylistFiles.NameLayout.ARTIST_ALBUM_TITLE to tx("files_names_three"),
        PlaylistFiles.NameLayout.CUSTOM to tx("web_your_own_patterns"),
    ).joinToString("") { (v, label) -> """<option value="${v.name}"${if (v == saved) " selected" else ""}>${h(label)}</option>""" }
}

/** The patterns in the form, saved when they all compile, tried on the sample line: what each field reads. */
internal fun Web.tryPatterns(r: Web.Req) {
    val lines = r.form["patterns"].orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
    val sample = r.form["sample"].orEmpty().trim()
    val back = "/connectors/csv?sample=${q(sample)}"
    lines.forEachIndexed { i, l ->
        NamePatterns.compile(l).exceptionOrNull()?.let { return redirect(r.ex, "$back&err=${q(tx("web_pattern_on_line", i + 1, it.message))}") }
    }
    env.store.updateSettings { it.copy(fileNamePatterns = lines) }
    if (sample.isEmpty()) return redirect(r.ex, "$back&ok=${q(tx("web_patterns_saved_write_a_line_to"))}")
    val read = NamePatterns.read(sample, NamePatterns.compileAll(lines))
        ?: return redirect(r.ex, "$back&err=${q(tx("web_no_pattern_reads_this_line_it"))}")
    // Composer, genre and year only when the pattern reads one of them (#92), as in the app.
    val more = if (read.composer.isEmpty() && read.genre.isEmpty() && read.year == 0) ""
        else " · ${tx("files_patterns_result_more", read.composer.ifEmpty { "–" }, read.genre.ifEmpty { "–" }, if (read.year > 0) read.year else "–")}"
    redirect(r.ex, "$back&ok=${q(tx("web_artist_album_title", read.artist.ifEmpty { "–" }, read.album.ifEmpty { "–" }, read.title, more))}")
}

internal fun Web.upload(r: Web.Req) {
    val file = r.files["file"] ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_choose_a_file"))}")
    nameChoiceRefused(r.form)?.let { return redirect(r.ex, it) }
    redirect(r.ex, importUploaded(file.name, file.bytes.inputStream()))
}

/**
 * The choice of how names are read, from the upload form: kept for the next upload, as the app keeps
 * it; bad patterns are refused, with why. The page that says why when it is refused, else null.
 */
internal fun Web.nameChoiceRefused(form: Map<String, String>): String? {
    form["patterns"]?.let { raw ->
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        lines.forEachIndexed { i, l ->
            NamePatterns.compile(l).exceptionOrNull()?.let { return "/connectors/csv?err=${q(tx("web_pattern_on_line", i + 1, it.message))}" }
        }
        env.store.updateSettings { it.copy(fileNamePatterns = lines) }
    }
    form["names"]?.let { PlaylistFiles.NameLayout.of(it).name }?.let { v ->
        if (v == "CUSTOM" && env.store.data.settings.fileNamePatterns.isEmpty()) return "/connectors/csv?err=${q(tx("web_write_at_least_one_pattern_under"))}"
        env.store.updateSettings { it.copy(fileNameLayout = v) }
    }
    return null
}

/**
 * A playlist file of any format and size added as one file, read from [input] a piece at a time
 * (#67). One that is cut short or cannot be read adds nothing, and the page says why.
 * @return the page to go to, which says what was added or why nothing was.
 */
internal fun Web.importUploaded(fileName: String, input: java.io.InputStream): String {
    val name = fileName.substringAfterLast('/').substringAfterLast('\\')
    var leftOut = com.xlollx.songport.sync.ItunesLibrary.LeftOut()
    val n = runCatching { LocalFilesProvider.importStream(env, name, PlaylistFiles.reader(input), onLeftOut = { leftOut = it }).trackCount }
        .getOrElse { return "/connectors/csv?err=${q(tx("web_nothing_added_from", name, it.message ?: tx("web_could_not_read_the_file")))}" }
    if (n == 0) return "/connectors/csv?err=${q(tx("web_no_tracks_found_in", name))}"
    env.log("files", "imported $name: $n tracks")
    val skipped = leftOut.text()?.let { " $it" } ?: ""
    return "/connectors/csv?ok=${q(tx("web_added_tracks", name, n, skipped))}"
}

// ------------------------------------------------------------------ tools

internal fun Web.tools(r: Web.Req, rest: List<String>) {
    when (rest.firstOrNull()) {
        null -> toolsIndex(r)
        "export" -> exportTool(r)
        "task" -> taskPage(r, rest.getOrNull(1).orEmpty())
        "interrupted" -> interruptedDismiss(r)
        "halfmade" -> halfMadeAction(r)
        "backup", "dedupe", "unplayable", "mbtags" -> toolPage(r, rest[0])
        "ai" -> aiTool(r)
        "stats" -> statsPage(r)
        "statistics" -> statisticsPage(r)
        "api" -> if (rest.getOrNull(1) == "recipes") apiRecipesPage(r) else apiPage(r)
        "config" -> configPage(r)
        "lyrics" -> lyricsPage(r)
        // Discover's pages of 1.18: not found until the release switch is on (Features).
        "releases" -> if (Features.v2) releasesTool(r) else notFound(r)
        "wanted" -> if (rest.getOrNull(1) == "where") wantedWherePage(r) else wantedPage(r)
        "devicelogs" -> deviceLogsPage(r)
        "notfound" -> notFoundPage(r)
        "plex" -> plexPage(r, rest.drop(1))
        "concerts" -> if (Features.v2) concertsPage(r) else notFound(r)
        "setlists" -> if (Features.v2) setlistsPage(r) else notFound(r)
        "records" -> if (Features.v2) recordsPage(r) else notFound(r)
        "transfers" -> transfersPage(r)
        "copies" -> destinationCopiesPage(r, rest.drop(1))
        "timemachine" -> timeMachinePage(r)
        "rules" -> rulesPage(r, rest.drop(1))
        "telegram" -> chatPage(r, rest.drop(1))
        "where" -> songFinderPage(r)
        "scan" -> scanPage(r)
        "coverage" -> coveragePage(r)
        "playing" -> playingPage(r)
        "moved" -> movedFilesPage(r)
        "aisongs" -> if (rest.getOrNull(1) == "report") aiSongsReportTo(r) else aiSongsPage(r)
        "twins" -> twinsPage(r)
        "addlink" -> addLinkPage(r)
        "openlink" -> openLinkPage(r)
        "songs" -> songsInTextPage(r)
        "newpipe" -> if (NewPipeWeb.here) newPipePage(r) else notFound(r)
        "roast" -> roastPage(r)
        "vanished" -> vanishedPage(r)
        "overlap" -> overlapPage(r)
        "compat" -> compatPage(r)
        "listened" -> listenedPage(r)
        "lifetime" -> lifetimePage(r, rest.drop(1))
        "myrecords" -> myRecordsPage(r)
        "venues" -> venuesPage(r)
        "shared" -> sharedPage(r, rest.drop(1))
        "diary" -> diaryPage(r)
        else -> if (!v2Tool(r, rest)) notFound(r)
    }
}

private fun Web.notFound(r: Web.Req) = send(r.ex, 404, errorPage(404))

private fun Web.exportTool(r: Web.Req) {
    val readable = Providers.connectors().filter { (!it.requiresAuth || it.isConnected(env)) && it !is LocalFilesProvider && !it.linkOnly }
    // Downloads are GETs; saving into File changes something, so it is a POST (the form's second button).
    val params = if (r.method == "POST") r.form else r.query
    val service = params["service"]?.let { id -> readable.firstOrNull { it.id == id } }
    val body = StringBuilder(notice(r))
    if (readable.isEmpty()) {
        body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
        return send(r.ex, 200, page(tx("tools_export_title"), body.toString()))
    }
    if (service == null) {
        val opts = readable.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append(ToolLook.look("""<form method="get" action="/tools/export" class="card wt-form"><label>${th("transfer_from")}</label><select name="service">$opts</select><p class="wt-do"><button>${th("diy_next")}</button></p></form>"""))
        return send(r.ex, 200, page(tx("tools_export_title"), body.toString()))
    }
    val lists = runCatching { runBlocking { service.libraryEntries(env, false) + service.playlists(env) } }
    lists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(service.label(env))}: ${h(it.message)}</div>""") }
    val playlistId = params["playlist"]
    val playlist = playlistId?.let { id -> lists.getOrNull()?.firstOrNull { it.id == id } }
    if (playlist != null) {
        // Only playlists the service listed: an id is never typed in.
        val tracks = runCatching { runBlocking { service.tracks(env, playlist.id) } }
            .getOrElse { return redirect(r.ex, "/tools/export?service=${q(service.id)}&err=${q(it.message ?: tx("web_error"))}") }
        if (r.method == "POST" && params["to"] == "file") {
            val id = LocalFilesProvider.importTracks(env, playlist.name, tracks)
            return redirect(r.ex, "/connectors/csv?ok=${q(tx("web_saved_into_file_as_tracks", playlist.name, id, tracks.size))}")
        }
        val format = ExportFormat.of(params["format"])
        return attachment(r, "${playlist.name}.${format.ext}", format.render(env, playlist.name, tracks, { service.trackUrl(env, it.id) }, com.xlollx.songport.data.FileStore.family(service.id)), format.mime)
    }
    val opts = lists.getOrDefault(emptyList()).joinToString("") { p -> """<option value="${h(p.id)}">${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
    val formats = ExportFormat.offered().joinToString("") { """<option value="${it.ext}">${h(it.label)}</option>""" }
    body.append(
        ToolLook.look("""<form method="get" action="/tools/export" class="card wt-form"><input type="hidden" name="service" value="${h(service.id)}">
<label>${th("web_playlist_on", h(service.label(env)))}</label><select name="playlist" data-find required>$opts</select>
<label>${th("web_format")}</label><select name="format">$formats</select>
<p class="wt-do"><button>${th("bell_update_download")}</button> <button class="secondary" name="to" value="file" formmethod="post">${th("web_save_into_file")}</button> <a class="button secondary" href="/tools/export">${th("nav_back")}</a></p></form>"""),
    )
    send(r.ex, 200, page(tx("tools_export_title"), body.toString()))
}
