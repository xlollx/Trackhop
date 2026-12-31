package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.AppBackup
import com.xlollx.songport.sync.ItunesLibrary
import com.xlollx.songport.sync.LibraryFilter
import kotlinx.serialization.json.put
import java.io.File
import java.io.InputStream
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Big playlist files on Desktop and Docker (#67): the upload is written to disk as it arrives, then
 * read a piece at a time, whatever its format; an Apple Music/iTunes library offers its playlists to
 * pick from. The only limit is the space left on the disk.
 */
object LibraryUploads {
    /** What one upload may take on disk; the free space is checked too. */
    const val MAX_UPLOAD = 2_000_000_000L
    private const val KEEP_MS = 60 * 60 * 1000L
    private const val KEEP_FREE = 200_000_000L

    class Pending(val owner: String, val fileName: String, val library: ItunesLibrary, val at: Long = System.currentTimeMillis()) {
        /** The filter playlists made on the page ("To add"), saved with the ticked ones (#92). */
        val filters = java.util.concurrent.CopyOnWriteArrayList<Pair<String, LibraryFilter>>()
    }

    private val pending = ConcurrentHashMap<String, Pending>()
    private val random = SecureRandom()

    fun dir(env: ServerEnv) = File(env.dataDir, "uploads")

    /** How much this upload may write: [MAX_UPLOAD], less when the disk has less to spare. */
    fun budget(dir: File): Long {
        dir.mkdirs()
        // Leftovers of an upload cut short: gone after an hour.
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > KEEP_MS }?.forEach { it.delete() }
        return minOf(MAX_UPLOAD, (dir.usableSpace - KEEP_FREE).coerceAtLeast(0))
    }

    /** A library read from [file]: the file is deleted either way. */
    fun readLibrary(file: File, liked: String = tx("liked_songs")): ItunesLibrary = try {
        if (AppBackup.isOne { file.inputStream() }) AppBackup.read({ file.inputStream() }, liked)
        else file.inputStream().buffered().use { read(it) }
    } finally { file.delete() }

    fun read(input: InputStream): ItunesLibrary =
        ItunesLibrary.read(input.reader(Charsets.UTF_8).buffered(64 * 1024).also { r ->
            // A BOM in front of the XML is not part of it.
            r.mark(1); if (r.read() != '﻿'.code) r.reset()
        })

    /** True when [file] has playlists to pick from: it starts like an Apple plist, or is the backup of a music app for Android. */
    fun isLibrary(file: File): Boolean = file.inputStream().use { s ->
        ItunesLibrary.looksLike(String(s.readNBytes(4096), Charsets.UTF_8))
    } || AppBackup.isOne { file.inputStream() }

    fun keep(p: Pending): String {
        val now = System.currentTimeMillis()
        pending.entries.removeIf { now - it.value.at > KEEP_MS }
        // A few at a time for each user: a library holds its songs' names in memory until it is used.
        pending.entries.filter { it.value.owner == p.owner }.sortedBy { it.value.at }.dropLast(2).forEach { pending.remove(it.key) }
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        pending[token] = p
        return token
    }

    fun get(token: String, owner: String): Pending? = pending[token]?.takeIf { it.owner == owner && System.currentTimeMillis() - it.at <= KEEP_MS }
    fun drop(token: String) { pending.remove(token) }

    private val adding: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** True for the one request that may add from [token] now; a second click while it runs gets false. [release] after. */
    fun claim(token: String): Boolean = adding.add(token)
    fun release(token: String) { adding.remove(token) }

    /** The playlists [names] of [lib] (all of the person's own when empty) saved as files; with [whole], the whole library too. */
    fun add(env: ServerEnv, lib: ItunesLibrary, fileName: String, picked: List<ItunesLibrary.Playlist>, whole: Boolean, out: MutableList<Pair<String, Int>> = ArrayList(), filters: List<Pair<String, LibraryFilter>> = emptyList()): List<Pair<String, Int>> {
        for (p in picked) {
            val tracks = lib.tracksOf(p)
            if (tracks.isEmpty()) continue
            out += LocalFilesProvider.importTracks(env, p.name, lib, tracks) to tracks.size
        }
        for ((name, f) in filters) {
            val tracks = lib.filter(f)
            if (tracks.isEmpty()) continue
            out += LocalFilesProvider.importTracks(env, name, lib, tracks) to tracks.size
        }
        if (whole) lib.asOneList().takeIf { it.isNotEmpty() }?.let { out += LocalFilesProvider.importTracks(env, baseName(fileName), lib, it) to it.size }
        return out
    }

    fun baseName(fileName: String) = fileName.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').ifBlank { tx("editor_section_library") }
}

/** POST /files with a multipart form: the file onto disk first (see [LibraryUploads]). */
internal fun Web.uploadToDisk(ex: HttpExchange, type: String) {
    val dir = LibraryUploads.dir(env)
    val budget = LibraryUploads.budget(dir)
    ex.requestHeaders.getFirst("Content-Length")?.toLongOrNull()?.let {
        if (it > budget + MultipartToDisk.MAX_FIELD) return redirect(ex, "/connectors/csv?err=${q(tx("web_this_file_is_too_big_for"))}")
    }
    val parts = try {
        MultipartToDisk.read(type, ex.requestBody, dir, budget)
    } catch (e: MultipartToDisk.TooLarge) {
        return redirect(ex, "/connectors/csv?err=${q(tx("web_this_file_is_too_big_for"))}")
    } catch (e: Exception) {
        // Cut short (the browser closed, the network dropped): what arrived is deleted, nothing is added.
        return runCatching { redirect(ex, "/connectors/csv?err=${q(tx("web_the_upload_stopped_before_the_end"))}") }.getOrElse { }
    }
    val file = parts.files["file"]
    // The answer is worked out first and sent only once the upload is off the disk: whoever reads it
    // (a browser, a script, a test) never finds the file still there. Sent from inside, the page could
    // arrive before the delete below, and on Windows a check of the folder found the file (2.1.1).
    val to = try {
        if (file == null) parts.fields["update"]?.let { updateNotChosen(it, parts.empty["file"]) } ?: "/connectors/csv?err=${q(tx("web_choose_a_file"))}"
        else nameChoiceRefused(parts.fields)
            ?: parts.fields["update"]?.let { updateUploaded(it, file.name, file.file) }
            ?: if (LibraryUploads.isLibrary(file.file)) addLibrary(file)
            else plainName(file.name).let { n -> nameTaken(LocalFilesProvider.nameOf(n), n) { id -> com.xlollx.songport.sync.FileUpdate.read(env, id, n, env.text("liked_songs")) { file.file.inputStream() } } }
                ?: file.file.inputStream().use { importUploaded(file.name, it) }
    } finally {
        // Every part that came as a file, not only the one used.
        parts.files.values.forEach { it.file.delete() }
    }
    redirect(ex, to)
}

/** An uploaded Apple Music/iTunes library: added whole when small, else kept to pick from. @return the page to go to. */
private fun Web.addLibrary(file: MultipartToDisk.DiskFile): String {
    val lib = runCatching { LibraryUploads.readLibrary(file.file, env.text("liked_songs")) }
        .getOrElse { return "/connectors/csv?err=${q(tx("web_nothing_added_from", file.name, djWords(it) ?: it.message ?: tx("web_it_could_not_be_read")))}" }
    if (!lib.worthPicking) {
        val songs = lib.asOneList()
        if (songs.isNotEmpty()) nameTaken(LibraryUploads.baseName(file.name), plainName(file.name)) { lib.forUpdate(songs) }?.let { return it }
        val added = LibraryUploads.add(env, lib, file.name, emptyList(), whole = true)
        val n = added.sumOf { it.second }
        if (n == 0) return "/connectors/csv?err=${q(tx("web_no_tracks_found_in", file.name))}"
        env.log("files", "imported ${file.name}: $n tracks")
        return "/connectors/csv?ok=${q(tx("web_added_tracks", file.name, n, lib.leftOutWhy.text()?.let { " $it" } ?: ""))}"
    }
    val token = LibraryUploads.keep(LibraryUploads.Pending(env.owner, file.name, lib))
    return "/files/library?t=$token"
}

/** GET /files/library?t=…: the playlists of an uploaded library, to tick. */
internal fun Web.libraryPage(r: Web.Req) {
    val token = r.query["t"].orEmpty()
    val p = LibraryUploads.get(token, env.owner)
        ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_that_library_is_no_longer_here"))}")
    if (r.query["count"] == "1") return filterCount(r, p)
    val lib = p.library
    val sb = StringBuilder()
    sb.append(notice(r)).append("""<h1>${h(p.fileName)}</h1>
${lib.leftOutWhy.text()?.let { """<p class="muted">${h(it)}</p>""" } ?: ""}
<p class="muted">${th("web_tracks", "%,d".format(lib.trackCount))} · ${th("web_playlists_tick_the_ones_to_add", lib.choices.size)}
${if (lib.choices.size > 1) """ <a href="/files/library?t=${q(token)}&amp;sel=all">${th("transfer_select_all")}</a> · <a href="/files/library?t=${q(token)}&amp;sel=none">${th("sched_none")}</a>""" else ""}</p>
<form method="post" action="/files/library" class="card"><input type="hidden" name="t" value="${h(token)}">""")
    // Shown again by "Show matches" or after a playlist was queued: the ticks and the filter fields come back as they were.
    val params = rawParams(r)
    val again = params.any { it.first == "f" }
    val tickedBefore = params.filter { it.first == "p" }.mapNotNull { it.second.toIntOrNull() }.toSet()
    fun row(i: Int, pl: ItunesLibrary.Playlist, on: Boolean) =
        """<label class="check"><input type="checkbox" name="p" value="$i"${if (if (again) i in tickedBefore else on) " checked" else ""}> ${h(pl.name)} <span class="muted">${"%,d".format(pl.size)}${if (pl.kind == ItunesLibrary.Kind.SMART) " · smart" else ""}</span></label>"""
    val choices = lib.choices
    // Select all / None (links): every playlist ticked, the smart ones too, or none; otherwise your own ones.
    val sel = r.query["sel"]
    val own = choices.withIndex().filter { it.value.kind == ItunesLibrary.Kind.USER }
    val smart = choices.withIndex().filter { it.value.kind == ItunesLibrary.Kind.SMART }
    var folder: String? = null
    for ((i, pl) in own) {
        if (pl.folder != folder) { folder = pl.folder; if (folder != null) sb.append("<p class=\"muted\"><b>${th("web_folder")} · ${h(folder)}</b></p>") }
        sb.append(row(i, pl, sel != "none"))
    }
    if (smart.isNotEmpty()) {
        sb.append("<p class=\"muted\"><b>${th("library_smart")}</b></p>")
        smart.forEach { (i, pl) -> sb.append(row(i, pl, sel == "all")) }
    }
    sb.append("""<p class="muted"><b>${th("library_all_at_once")}</b></p>
<label class="check"><input type="checkbox" name="whole" value="1"${if (again && params.any { it.first == "whole" }) " checked" else ""}> ${th("library_whole")} <span class="muted">${"%,d".format(lib.trackCount)}</span></label>""")
    namesHere(p).takeIf { it.isNotEmpty() }?.let { here ->
        sb.append("""<label class="check"><input type="checkbox" name="same" value="1"${if (params.any { it.first == "same" }) " checked" else ""}> ${th("fileup_same_names", h(here.take(5).joinToString(", ") + if (here.size > 5) "…" else ""))}</label>""")
    }
    sb.append(filterCard(token, p, params))
    val n = p.filters.size
    sb.append("""<p><button>${th("web_add_the_ticked_playlists")}${if (n > 0) " ${th("web_and_the_to_add", n)}" else ""}</button> <a href="/connectors/csv">${th("cancel")}</a></p>
<p class="muted">${th("web_the_library_is_kept_here_for")}</p></form>""")
    send(r.ex, 200, page(tx("collection_add_playlists"), sb.toString()))
}

/** The query of the request as sent, with repeated names (the genres ticked). */
private fun rawParams(r: Web.Req): List<Pair<String, String>> =
    r.rawForm.ifEmpty {
        (r.ex.requestURI.rawQuery ?: "").split('&').filter { it.isNotEmpty() }.map { kv ->
            val i = kv.indexOf('=')
            java.net.URLDecoder.decode(if (i < 0) kv else kv.substring(0, i), Charsets.UTF_8) to java.net.URLDecoder.decode(if (i < 0) "" else kv.substring(i + 1), Charsets.UTF_8)
        }
    }

/** The filter the fields of the card say ([params]: g, yf, yt, stars, top, plays, months, q, bf, bt); a message when a field is not a number or a range goes backwards. */
internal fun filterOf(params: List<Pair<String, String>>): Pair<LibraryFilter, String?> {
    fun v(k: String) = params.lastOrNull { it.first == k }?.second.orEmpty().trim()
    fun range(a: String, b: String) = if (a.isEmpty() && b.isEmpty()) null else "$a-$b"
    return try {
        LibraryFilter.parse(
            year = range(v("yf"), v("yt")), rating = v("stars"), mostPlayed = v("top"), playedAtLeast = v("plays"),
            addedMonths = v("months"), artist = v("q"), bpm = range(v("bf"), v("bt")),
        ).copy(genres = params.filter { it.first == "g" }.map { it.second.trim() }.filter { it.isNotEmpty() }.toSet()) to null
    } catch (e: IllegalArgumentException) { LibraryFilter() to e.message }
}

/** "Make playlists from your library" (#92): the fields, how many songs match now, a name, and the queue ("To add"). */
private fun Web.filterCard(token: String, p: LibraryUploads.Pending, params: List<Pair<String, String>>): String {
    val lib = p.library
    val (filter, problem) = filterOf(params)
    fun v(k: String) = h(params.lastOrNull { it.first == k }?.second.orEmpty())
    val chosen = filter.genres.map { it.lowercase() }.toSet()
    val sb = StringBuilder("""<div class="card" id="filters"><h2 style="margin-top:0">${th("library_filter_title")}</h2>
<p class="muted">${th("library_filter_hint")}</p>""")
    val genres = lib.genres().take(40)
    if (genres.isNotEmpty()) {
        sb.append("<label>${th("library_filter_genre")}</label><p>")
        genres.forEach { (g, n) -> sb.append("""<label class="check inline"><input type="checkbox" name="g" value="${h(g)}"${if (g.lowercase() in chosen) " checked" else ""}> ${h(g)} <span class="muted">${"%,d".format(n)}</span></label> """) }
        sb.append("</p>")
    }
    fun num(name: String, label: String) = """<div><label>$label</label><input type="text" inputmode="numeric" name="$name" value="${v(name)}"></div>"""
    sb.append("""<input type="hidden" name="f" value="1">
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(200px,1fr));gap:0 14px">
<div><label>${th("library_filter_year")}</label><span class="pair"><input type="text" inputmode="numeric" name="yf" value="${v("yf")}" placeholder="${th("web_from")}"> &nbsp;–&nbsp; <input type="text" inputmode="numeric" name="yt" value="${v("yt")}" placeholder="${th("web_to")}"></span></div>
<div><label>${th("library_filter_rating")}</label><select name="stars">${(0..5).joinToString("") { n -> """<option value="${if (n == 0) "" else n}"${if (filter.minStars == n) " selected" else ""}>${if (n == 0) th("filter_tag_any") else "★".repeat(n) + " ($n)"}</option>""" }}</select></div>
${num("top", tx("library_filter_most_played"))}${num("plays", tx("library_filter_min_plays"))}${num("months", tx("library_filter_added"))}
<div><label>${th("library_filter_artist")}</label><input type="text" name="q" value="${v("q")}"></div>
<div><label>${th("library_filter_bpm")}</label><span class="pair"><input type="text" inputmode="numeric" name="bf" value="${v("bf")}" placeholder="${th("web_from")}"> &nbsp;–&nbsp; <input type="text" inputmode="numeric" name="bt" value="${v("bt")}" placeholder="${th("web_to")}"></span></div>
</div>""")
    val name = params.lastOrNull { it.first == "name" }?.second?.takeIf { it.isNotBlank() } ?: filter.suggestedName()
    val (count, examples) = if (filter.isEmpty || problem != null) 0 to emptyList() else lib.preview(filter, 3)
    sb.append("""<p class="count" id="fcount"><b>${when {
        problem != null -> h(problem)
        filter.isEmpty -> th("web_set_at_least_one_filter_to")
        count == 0 -> th("web_no_song_matches_these_filters")
        else -> th("web_songs_match", "%,d".format(count))
    }}</b></p><p class="muted" id="fex">${if (examples.isEmpty()) "" else "${th("web_for_example_list")} " + examples.joinToString(", ") { h(it) }}</p>
<label>${th("paste_list_name")}</label><input type="text" name="name" value="${h(name)}" id="fname">
<p><button class="secondary" formaction="/files/library#filters" formmethod="get">${th("web_show_how_many_match")}</button>
 <button class="secondary" formaction="/files/library/filter" formmethod="post">${th("library_filter_add")}</button></p>""")
    if (p.filters.isNotEmpty()) {
        sb.append("""<p class="muted"><b>${th("web_to_add", p.filters.size)}</b></p>""")
        p.filters.forEachIndexed { i, (n, f) ->
            sb.append("""<div class="row"><span>${h(n)} <span class="muted">${th("web_songs", "%,d".format(lib.preview(f, 0).first))}</span></span><button class="link" formaction="/files/library/filter?remove=$i" formmethod="post">${th("web_updater_remove")}</button></div>""")
        }
    }
    // The count follows the fields as they are typed.
    sb.append("""</div><script>(function(){var f=document.getElementById('filters');if(!f||!window.fetch)return;var form=f.closest('form'),c=document.getElementById('fcount'),x=document.getElementById('fex'),n=document.getElementById('fname'),T=0,edited=false;
n.addEventListener('input',function(){edited=true});
f.addEventListener('input',function(e){if(e.target===n)return;clearTimeout(T);T=setTimeout(function(){var q=new URLSearchParams(new FormData(form));q.delete('p');q.delete('whole');q.delete('name');q.set('count','1');
fetch('/files/library?'+q).then(function(r){return r.json()}).then(function(j){c.textContent=j.text;x.textContent=j.examples;if(!edited)n.value=j.name}).catch(function(){})},250)})})()</script>""")
    return sb.toString()
}

/** POST /files/library/filter: the filter of the card added to "To add" (or, with ?remove=N, one taken off). */
internal fun Web.libraryFilter(r: Web.Req) {
    val token = r.form["t"].orEmpty()
    val p = LibraryUploads.get(token, env.owner)
        ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_that_library_is_no_longer_here"))}")
    val back = "/files/library?t=${q(token)}&f=1" + r.rawForm.filter { it.first == "p" || it.first == "whole" || it.first == "same" }.joinToString("") { "&${it.first}=${q(it.second)}" }
    val remove = r.query["remove"]?.toIntOrNull()
    if (remove != null) {
        runCatching { p.filters.removeAt(remove) }
        return redirect(r.ex, "$back#filters")
    }
    val (filter, problem) = filterOf(r.rawForm)
    val name = r.form["name"]?.trim().orEmpty().ifEmpty { filter.suggestedName() }
    val err = when {
        problem != null -> problem
        filter.isEmpty -> tx("web_set_at_least_one_filter_first")
        p.library.preview(filter, 0).first == 0 -> tx("web_no_song_matches_these_filters")
        else -> null
    }
    if (err != null) return redirect(r.ex, "$back&err=${q(err)}#filters")
    p.filters += name to filter
    redirect(r.ex, "$back#filters")
}

/** GET /files/library?count=1&…: how many songs the filter gives now, as JSON (the page's live count). */
private fun Web.filterCount(r: Web.Req, p: LibraryUploads.Pending) {
    val (filter, problem) = filterOf(rawParams(r))
    val (n, examples) = if (filter.isEmpty || problem != null) 0 to emptyList() else p.library.preview(filter, 3)
    val text = when {
        problem != null -> problem
        filter.isEmpty -> tx("web_set_at_least_one_filter_to")
        n == 0 -> tx("web_no_song_matches_these_filters")
        else -> tx("web_songs_match", "%,d".format(n))
    }
    send(r.ex, 200, kotlinx.serialization.json.buildJsonObject {
        put("text", text); put("name", filter.suggestedName()); put("examples", if (examples.isEmpty()) "" else "${tx("web_for_example_list")} " + examples.joinToString(", "))
    }.toString(), "application/json")
}

/** POST /files/library: the ticked playlists saved as files. */
internal fun Web.libraryAdd(r: Web.Req) {
    val token = r.form["t"].orEmpty()
    val p = LibraryUploads.get(token, env.owner)
        ?: return redirect(r.ex, "/connectors/csv?err=${q(tx("web_that_library_is_no_longer_here"))}")
    val picked = r.rawForm.filter { it.first == "p" }.mapNotNull { it.second.toIntOrNull() }.distinct().mapNotNull { p.library.choices.getOrNull(it) }
    val whole = r.form["whole"] == "1"
    if (picked.isEmpty() && !whole && p.filters.isEmpty()) return redirect(r.ex, "/files/library?t=${q(token)}&err=${q(tx("web_tick_at_least_one_playlist_or"))}")
    // One adding at a time from this library: a double click does not save every playlist twice.
    if (!LibraryUploads.claim(token)) return redirect(r.ex, "/connectors/csv?err=${q(tx("web_those_playlists_are_already_being"))}")
    val added = ArrayList<Pair<String, Int>>()
    // "Update the playlists of the same name already here": those go to the page that shows what would change; the others are added now.
    val same = LinkedHashMap<String, com.xlollx.songport.sync.FileUpdate.Read>()
    fun kept(name: String, songs: () -> List<com.xlollx.songport.model.Track>): Boolean {
        val id = if (r.form["same"] == "1") LocalFilesProvider.namesake(env, name) else null
        if (id == null || id in same) return false
        same[id] = p.library.forUpdate(songs().ifEmpty { return false })
        return true
    }
    try {
        val fresh = picked.filterNot { pl -> kept(pl.name) { p.library.tracksOf(pl) } }
        val filters = p.filters.filterNot { (name, f) -> kept(name) { p.library.filter(f) } }
        val all = whole && !kept(LibraryUploads.baseName(p.fileName)) { p.library.asOneList() }
        val failed = runCatching { LibraryUploads.add(env, p.library, p.fileName, fresh, all, added, filters) }.exceptionOrNull()
        if (failed != null) {
            // Kept for another try: the ones already added stay, the rest can be ticked again.
            val done = if (added.isEmpty()) tx("web_nothing_was_added") else tx("web_added_then_it_stopped", added.joinToString(", ") { it.first })
            return redirect(r.ex, "/files/library?t=${q(token)}&err=${q("$done: ${failed.message ?: tx("web_could_not_write_the_file")}.")}")
        }
        LibraryUploads.drop(token)
    } finally {
        LibraryUploads.release(token)
    }
    if (added.isNotEmpty() || same.isEmpty()) env.log("files", "imported ${added.size} playlists from ${p.fileName}")
    val names = added.joinToString(", ") { it.first }
    val said = "ok=${q(if (added.size == 1) tp("web_added_tracks_2", added[0].second, names, added[0].second) else tx("web_added_playlists", added.size, names))}"
    if (same.isEmpty()) return redirect(r.ex, "/connectors/csv?$said")
    val t = FileUpdates.keep(FileUpdates.Pending(env.owner, plainName(p.fileName), same.map { (id, read) -> FileUpdates.Item(id, read) }, exists = false))
    redirect(r.ex, "/files/update?t=$t${if (added.isEmpty()) "" else "&$said"}")
}
