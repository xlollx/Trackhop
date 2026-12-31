package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.DjExport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Tools › For your DJ program (the app's DjPage, [DjExport]): a playlist as a rekordbox XML, a Serato crate or a
 * Traktor .nml, made only of the person's own files, with the list of the songs that have none.
 */
private const val DJ_PAGE = "/tools/dj"

/** What the look for the files found, kept in memory for an hour so the file can be made for one program after another. */
internal object DjKept {
    private const val KEEP_MS = 60 * 60 * 1000L
    private class Kept(val owner: String, val found: DjExport.Found, val service: String, val at: Long = System.currentTimeMillis())
    private val kept = java.util.concurrent.ConcurrentHashMap<String, Kept>()
    private val random = java.security.SecureRandom()

    fun keep(owner: String, found: DjExport.Found, service: String): String {
        val now = System.currentTimeMillis()
        kept.entries.removeIf { now - it.value.at > KEEP_MS }
        // The last few of each person.
        kept.entries.filter { it.value.owner == owner }.sortedBy { it.value.at }.dropLast(4).forEach { kept.remove(it.key) }
        return ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }.also { kept[it] = Kept(owner, found, service) }
    }

    /** The service the playlist is on: where "Change" goes back to. */
    fun service(id: String): String = kept[id]?.service.orEmpty()

    fun get(id: String?, owner: String): DjExport.Found? = id?.let { kept[it] }?.takeIf { it.owner == owner && System.currentTimeMillis() - it.at <= KEEP_MS }?.found
}

/** What a playlist can be taken from: File always, added to the services or not. */
private fun Web.djSources() = (Providers.connectors() + LocalFilesProvider).mapNotNull { Providers.byId(it.id) }.distinctBy { it.id }.filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }

/** The files of the songs of [playlist] (its id or name) on [p]; IllegalArgumentException for what the caller got wrong. */
private suspend fun Web.djLook(p: MusicProvider, playlist: String, servers: List<MusicProvider>, onProgress: (Int, Int) -> Unit = { _, _ -> }): DjExport.Found {
    val all = p.libraryEntries(env, false) + p.playlists(env)
    val pl = all.firstOrNull { it.id == playlist } ?: all.filter { it.name.equals(playlist, ignoreCase = true) }.singleOrNull() ?: throw IllegalArgumentException(tx("web_has_no_playlist", p.label(env), playlist))
    return DjExport.look(env, pl.name, p, p.tracks(env, pl.id), servers, onProgress = onProgress)
}

/** What went wrong while making the file, in the person's language. */
private fun Web.djWrong(e: Throwable): String = when (e) {
    is DjExport.Nothing -> env.text("dj_none")
    is IllegalArgumentException -> if (e.message == DjExport.Folders.NOT_A_FOLDER) env.text("dj_bad_folder") else e.message ?: tx("web_error")
    else -> e.message ?: tx("web_error")
}

internal fun Web.djPage(r: Web.Req, rest: List<String>) {
    if (rest.firstOrNull() == "file") return djFile(r)
    val title = env.text("dj_title")
    val sources = djSources()
    val servers = DjExport.servers(env)
    val asked = sources.firstOrNull { it.id == (r.form["service"] ?: r.query["service"]) }
    if (r.method == "POST" && asked != null) {
        val ask = servers.filter { r.form["ask.${it.id}"] == "on" }
        val task = Tasks.start(title, "$DJ_PAGE?service=${q(asked.id)}", { env.log("files", it) }, env.owner, env.marks) { t ->
            val found = djLook(asked, r.form["playlist"].orEmpty(), ask) { n, all -> t.progress = env.text("dj_looking", n, all) }
            djResult(DjKept.keep(env.owner, found, asked.id), found)
        }
        // Mostly a moment: the answer is shown at once then, not a page that waits.
        runBlocking { kotlinx.coroutines.withTimeoutOrNull(unplayableWaitMs) { task.job?.join() } }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val body = StringBuilder(notice(r))
    DjKept.get(r.query["t"], env.owner)?.let { return send(r.ex, 200, page(title, body.append(djResult(r.query.getValue("t"), it, r.query)).toString())) }
    body.append("""<p class="muted">${h(env.text("dj_about"))}</p>""")
    // As in the app: the services side by side, the chosen one's playlists under them.
    val p = asked ?: lastChosen(sources) ?: return send(r.ex, 200, page(title, body.append("""<div class="card">${th("web_no_connected_service_can_do_this", """<a href="/connectors">""")}</div>""").toString()))
    if (sources.size > 1) body.append("""<nav aria-label="${th("tools_service_title")}">${serviceMarks(sources, p, DJ_PAGE)}</nav><script>(function(){var u=document.querySelector('.ts'),a=u&&u.querySelector('.on');if(a)u.scrollLeft=a.offsetLeft-u.offsetLeft-u.clientWidth/2+a.offsetWidth/2})()</script>""")
    val lists = runCatching { runBlocking { p.libraryEntries(env, false) + p.playlists(env) } }.getOrElse { return send(r.ex, 200, page(title, body.append("""<div class="card err">${h(it.message)}</div>""").toString())) }
    val opts = lists.joinToString("") { """<option value="${h(it.id)}">${h(it.name)}</option>""" }
    body.append("""<form method="post" action="$DJ_PAGE" class="card"><input type="hidden" name="service" value="${h(p.id)}">
<label for="dp">${th("web_playlist_on", h(p.label(env)))}</label><select id="dp" name="playlist" data-find>$opts</select>""")
    for (s in servers) if (s.id != p.id) body.append("""<label class="check"><input type="checkbox" name="ask.${h(s.id)}" checked> <span>${h(env.text("dj_ask", s.label(env)))}</span></label>""")
    body.append("""<p><button>${h(env.text("dj_look"))}</button></p></form>""")
    send(r.ex, 200, page(title, body.toString()))
}

private val DJ_STYLE = "<style>.dj-top{display:flex;gap:12px;align-items:baseline;justify-content:space-between}.dj h3:not(:first-of-type){margin-top:22px}@supports selector(:has(a)){" +
    DjExport.Format.entries.joinToString("") { ".dj:not(:has(input[value=${it.id}]:checked)) .dj-${it.id}{display:none}" } + "}</style>"

/** What was found: how many songs have a file, the choice of the program, and the songs without. [was]: what the form held, when it comes back with a mistake. */
private fun Web.djResult(token: String, found: DjExport.Found, was: Map<String, String> = emptyMap()): String {
    val sb = StringBuilder(DJ_STYLE)
    fun t(name: String, vararg a: Any) = h(env.text(name, *a))
    sb.append("""<div class="card"><div class="dj-top"><h3>${h(found.name)}</h3><a href="$DJ_PAGE?service=${q(DjKept.service(token))}">${th("share_sheet_change")}</a></div><p>${t("dj_counts", found.withFile, found.songs.size - found.withFile)}</p>""")
    if (found.inPart > 0) sb.append("""<p>${t("dj_part", found.inPart)}</p>""")
    if (found.withFile < found.songs.size && DjExport.servers(env).any { it.serviceId == "subsonic" }) sb.append("""<p class="muted">${t("dj_navidrome")}</p>""")
    if (found.withFile + found.inPart == 0) sb.append("""<p>${t("dj_none")}</p><p><a class="button" href="/connectors/csv">${t("files_title")}</a></p></div>""")
    else {
        val now = DjExport.Format.of(was["format"]) ?: DjExport.Format.REKORDBOX
        sb.append("""</div><form method="get" action="$DJ_PAGE/file" class="card dj"><input type="hidden" name="t" value="${h(token)}"><h3>${t("dj_program")}</h3>""")
        for (f in DjExport.Format.entries) sb.append("""<label class="check"><input type="radio" name="format" value="${f.id}"${if (f == now) " checked" else ""}> <span>${f.label}</span></label>""")
        for (f in DjExport.Format.entries) sb.append("""<p class="muted dj-${f.id}">${t("dj_how_${f.id}")}</p>""")
        sb.append("""<h3>${t("dj_folders")}</h3><p class="muted">${t("dj_folders_about")}</p>
<label for="df">${t("dj_from")}</label><input id="df" type="text" name="from" value="${h(was["from"] ?: found.commonFolder().takeIf { found.inPart == 0 }.orEmpty())}" autocapitalize="off" spellcheck="false">
<label for="dt">${t("dj_to")}</label><input id="dt" type="text" name="to" value="${h(was["to"].orEmpty())}" autocapitalize="off" spellcheck="false" aria-describedby="dth"><p class="muted" id="dth">${t("dj_to_hint")}</p>
<div class="dj-traktor"><label for="dd">${t("dj_disk")}</label><input id="dd" type="text" name="disk" value="${h(was["disk"] ?: DjExport.MAC_DISK)}" aria-describedby="ddh"><p class="muted" id="ddh">${t("dj_disk_about")}</p></div>
<p><button>${t("dj_save")}</button></p></form>""")
    }
    val without = found.songs.filter { !it.whole }.map { it.track }
    if (without.isNotEmpty()) sb.append(if (found.withFile + found.inPart == 0) "" else """<details class="card"><summary>${t("dj_without")}: ${without.size}</summary><ul>${without.joinToString("") { "<li>${h(djLine(it))}</li>" }}</ul></details>""")
    return sb.toString()
}

private fun djLine(t: Track) = if (t.artists.isEmpty()) t.title else "${t.artistLine} – ${t.title}"

/** GET /tools/dj/file: the .zip for one program; what is wrong goes back to the page, with what was written. */
private fun Web.djFile(r: Web.Req) {
    val found = DjKept.get(r.query["t"], env.owner) ?: return send(r.ex, 404, page(env.text("dj_title"), """<div class="card">${th("web_this_run_is_no_longer_kept", """<a href="/tools">""")}</div>"""))
    val format = DjExport.Format.of(r.query["format"]) ?: DjExport.Format.REKORDBOX
    val made = try {
        DjExport.make(found, format, DjExport.Folders(r.query["from"].orEmpty(), r.query["to"].orEmpty()), r.query["disk"].orEmpty())
    } catch (e: Exception) {
        val back = listOf("t", "format", "from", "to", "disk").mapNotNull { k -> r.query[k]?.let { "$k=${q(it)}" } }.joinToString("&")
        return redirect(r.ex, "$DJ_PAGE?$back&err=${q(djWrong(e))}")
    }
    env.log("files", "for ${format.label}, ${made.name}: ${made.inside} songs with a file, ${made.without.size} without")
    attachment(r.ex, "${made.name} (${format.label}).zip", made.zip(env.text("dj_without")), "application/zip")
}

/**
 * POST /tools/dj: where the files of a playlist's songs are ("look", the counts, the songs without one); with
 * "format" the .zip for that program, its counts in the headers. "look" from an earlier answer saves asking again.
 */
internal fun Web.apiDj(ex: HttpExchange, method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("tools", "dj") || method != "POST") return false
    val b = body() ?: return true.also { error(400, "Send JSON: {\"service\", \"playlist\", \"servers\"?, \"format\"?, \"from\"?, \"to\"?, \"disk\"?} or {\"look\", \"format\", …}.") }
    val format = b.text("format")?.let { f -> DjExport.Format.of(f) ?: return true.also { error(400, "\"format\" is rekordbox, serato or traktor.") } }
    val had = b.text("look")
    val found: DjExport.Found
    val id: String
    if (had != null) {
        found = DjKept.get(had, env.owner) ?: return true.also { error(404, "That look is no longer kept (they are for an hour): send service and playlist again.") }
        id = had
    } else {
        val service = b.text("service").orEmpty()
        val p = djSources().firstOrNull { it.id == service } ?: return true.also { error(400, "\"service\" is the id of a connected service, or csv for File playlists.") }
        val playlist = b.text("playlist")?.takeIf { it.isNotBlank() } ?: return true.also { error(400, "\"playlist\" is needed: its id or name.") }
        val mine = DjExport.servers(env)
        val asked = (b["servers"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
        asked?.firstOrNull { a -> mine.none { it.id == a } }?.let { a -> return true.also { error(400, "$a is no connected server that says where files are; there are: ${mine.joinToString { it.id }.ifEmpty { "none" }}.") } }
        found = runCatching { runBlocking { djLook(p, playlist, if (asked == null) mine else mine.filter { it.id in asked }) } }
            .getOrElse { return true.also { _ -> error(if (it is IllegalArgumentException) 400 else 502, it.message ?: tx("web_error")) } }
        id = DjKept.keep(env.owner, found, p.id)
    }
    if (format == null) {
        json(200, buildJsonObject {
            put("look", id); put("playlist", found.name); put("songs", found.songs.size); put("withFile", found.withFile); put("inPart", found.inPart); put("folder", found.commonFolder())
            put("without", JsonArray(found.songs.filter { !it.whole }.map { s -> buildJsonObject { put("artist", s.track.artistLine); put("title", s.track.title); if (s.path != null) put("pathInPart", s.path) } }))
        })
        return true
    }
    val made = try {
        DjExport.make(found, format, DjExport.Folders(b.text("from").orEmpty(), b.text("to").orEmpty()), b.text("disk").orEmpty())
    } catch (e: IllegalArgumentException) { return true.also { error(if (e is DjExport.Nothing) 409 else 400, e.message ?: tx("web_error")) } }
    ex.responseHeaders.set("X-Trackhop-With-File", made.inside.toString())
    ex.responseHeaders.set("X-Trackhop-Without-File", made.without.size.toString())
    attachment(ex, "${made.name} (${format.label}).zip", made.zip("Songs without a file"), "application/zip")
    return true
}
