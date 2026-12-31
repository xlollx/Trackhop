package com.xlollx.songport.server

import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.GrayjayBackup
import com.xlollx.songport.sync.NewPipeBackup
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * File playlists › Playlists for NewPipe (the app's NewPipeTool, [NewPipeBackup]): the user's own backup is
 * uploaded, the playlists ticked go into a copy, and the copy is downloaded. Not in the Microsoft
 * Store's package ([NewPipeWeb.here]), as the tool is not in the app's store builds. Playlists for Grayjay
 * ([GrayjayBackup]) is the same page, call and command without a backup.
 */
internal object NewPipeWeb {
    const val PAGE = "/tools/newpipe"
    const val GRAYJAY = "/tools/grayjay"
    fun page(grayjay: Boolean) = if (grayjay) GRAYJAY else PAGE
    fun fileName(grayjay: Boolean) = if (grayjay) "Grayjay-Trackhop.zip" else "NewPipeData-Trackhop.zip"
    /** The command line runs in a process of its own, which only has where it is installed to go by. */
    val here: Boolean get() = !ServerPlugins.storeRules && !Autostart.storePackage(System.getProperty("jpackage.app-path").orEmpty())

    /** A new file waiting for its download: a backup says what a person watched, so only in memory, for its [owner], and an hour at most. */
    class Made(val owner: String, val bytes: ByteArray, val at: Long = System.currentTimeMillis())
    private const val KEEP_MS = 60 * 60_000L
    private val made = ConcurrentHashMap<String, Made>()

    private fun forgetOld() { made.values.removeIf { System.currentTimeMillis() - it.at > KEEP_MS } }
    @Synchronized fun keep(owner: String, bytes: ByteArray): String {
        forgetOld()
        // One per person: a second export takes the first one's place. All together an eighth of the memory: the oldest go first.
        made.values.removeIf { it.owner == owner }
        while (made.isNotEmpty() && made.values.sumOf { it.bytes.size.toLong() } + bytes.size > Runtime.getRuntime().maxMemory() / 8) made.values.remove(made.values.minBy { it.at })
        return java.util.UUID.randomUUID().toString().also { made[it] = Made(owner, bytes) }
    }
    fun get(id: String?, owner: String): ByteArray? { forgetOld(); return id?.let { made[it] }?.takeIf { it.owner == owner }?.bytes }
}

/** On the page of the File playlists, as in the app: the apps whose backup it reads, and the way to put playlists in NewPipe's and Grayjay's. */
internal fun Web.newPipeOtherApps(): String = if (!NewPipeWeb.here) "" else """
<div class="card"><h3>${h(env.text("newpipe_other_apps"))}</h3><p class="muted">${h(env.text("newpipe_backups"))}</p>
<p><a href="${NewPipeWeb.PAGE}"><b>${h(env.text("newpipe_title"))}</b></a><br><span class="muted">${h(env.text("newpipe_row"))}</span></p>
<p><a href="${NewPipeWeb.GRAYJAY}"><b>${h(env.text("grayjay_title"))}</b></a><br><span class="muted">${h(env.text("grayjay_row"))}</span></p></div>"""

/** In "Which service?", when what is typed names NewPipe or Grayjay: no sync can use it, and the way to what can. "" otherwise. */
internal fun Web.newPipeRow(query: String): String = if (!NewPipeWeb.here) "" else
    (if (NewPipeBackup.named(query)) otherAppRow("NewPipe", NewPipeWeb.PAGE) else "") + (if (GrayjayBackup.named(query)) otherAppRow("Grayjay", NewPipeWeb.GRAYJAY) else "")

private fun Web.otherAppRow(name: String, page: String) =
    """<div class="who" style="padding:6px 0"><span aria-hidden="true" style="flex:none;box-sizing:border-box;width:34px;height:34px;padding:8px;border-radius:50%;background:var(--surface-2);line-height:0">${ToolIcons.svg("export")}</span><div><a href="$page"><b>$name</b></a><br><span class="muted">${h(env.text("newpipe_not_sync"))}</span></div></div>"""

private fun Web.newPipeSources(): List<MusicProvider> = Providers.connectors().filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly && it !is LocalFilesProvider } + LocalFilesProvider

private fun Web.newPipeError(e: Throwable): String = (e as? NewPipeBackup.Refused)?.let { env.text(it.reason) } ?: e.message ?: e.javaClass.simpleName

internal fun Web.newPipePage(r: Web.Req, grayjay: Boolean = false) {
    val title = env.text(if (grayjay) "grayjay_title" else "newpipe_title"); val page = NewPipeWeb.page(grayjay)
    r.query["get"]?.let { id ->
        val bytes = NewPipeWeb.get(id, env.owner) ?: return redirect(r.ex, "$page?err=${q(tx("web_that_file_is_no_longer_kept"))}")
        r.ex.responseHeaders.set("Content-Disposition", "attachment; filename=\"${NewPipeWeb.fileName(grayjay)}\"")
        return sendBytes(r.ex, 200, bytes, "application/zip")
    }
    val sources = newPipeSources()
    val source = (r.form["service"] ?: r.query["service"])?.let { id -> sources.firstOrNull { it.id == id } }
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${h(env.text(if (grayjay) "grayjay_intro" else "newpipe_intro"))}</p><p>${h(env.text(if (grayjay) "grayjay_steps" else "newpipe_steps")).replace("\n", "<br>")}</p>${if (grayjay) "" else "<p>${h(env.text("newpipe_keep"))}</p>"}""")
    if (source == null) {
        val opts = sources.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append("""<form method="get" action="$page" class="card"><label for="ns">${th("transfer_from")}</label><select id="ns" name="service">$opts</select><p><button>${th("diy_next")}</button></p></form>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val back = "$page?service=${q(source.id)}"
    val lists = runCatching { runBlocking { source.playlists(env) } }.getOrElse { return redirect(r.ex, "$page?err=${q(it.message ?: tx("web_error"))}") }
    if (r.method == "POST") {
        val backup = if (grayjay) null else r.files["backup"]?.bytes ?: return redirect(r.ex, "$back&err=${q(env.text("newpipe_choose"))}")
        val chosen = lists.filter { r.form["pl:${it.id}"] == "on" }.ifEmpty { return redirect(r.ex, "$back&err=${q(env.text("newpipe_playlists"))}") }
        // A file that is not a backup is said here, at once.
        if (backup != null) runCatching { NewPipeBackup.playlists { ByteArrayInputStream(backup) } }.onFailure { return redirect(r.ex, "$back&err=${q(newPipeError(it))}") }
        val task = Tasks.start(title, back, { env.log(if (grayjay) "grayjay" else "newpipe", it) }, env.owner, env.marks) { t ->
            val out = ByteArrayOutputStream()
            backup?.let { NewPipeBackup.room(4L * it.size) }
            val o = export(source, chosen, backup, out) { name, n, all -> t.progress = env.text("newpipe_progress", name, n, all) }
            newPipeResult(o, if (o.added.isEmpty()) null else NewPipeWeb.keep(env.owner, out.toByteArray()), back, grayjay)
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    if (NewPipeBackup.searcher(env) == null) body.append("""<div class="card"><p>${h(env.text(if (grayjay) "grayjay_no_youtube" else "newpipe_no_youtube"))}</p></div>""")
    body.append("""<form method="post" action="$page"${if (grayjay) "" else """ enctype="multipart/form-data""""} class="card"><input type="hidden" name="service" value="${h(source.id)}">
${if (grayjay) "" else """<label for="nb">${h(env.text("newpipe_choose"))}</label><input id="nb" type="file" name="backup" accept=".zip,application/zip" required>"""}
<p><strong>${h(env.text("newpipe_playlists"))}</strong> <span class="muted">${h(source.label(env))}</span></p>""")
    for (p in lists) body.append("""<label class="check"><input type="checkbox" name="pl:${h(p.id)}"> ${h(p.name)}${if (p.trackCount >= 0) """ <span class="muted">${p.trackCount}</span>""" else ""}</label>""")
    body.append("""<p><button>${h(env.text("newpipe_make"))}</button> <a class="button secondary" href="$page">${h(env.text("nav_back"))}</a></p></form>""")
    send(r.ex, 200, page(title, body.toString()))
}

/** The file with [chosen] in it, into [out]: a copy of [backup] for NewPipe, one of its own for Grayjay. */
private suspend fun Web.export(source: MusicProvider, chosen: List<com.xlollx.songport.model.Playlist>, backup: ByteArray?, out: ByteArrayOutputStream, progress: (String, Int, Int) -> Unit = { _, _, _ -> }): NewPipeBackup.Outcome =
    if (backup == null) GrayjayBackup.export(env, source, chosen, out, progress = progress) else NewPipeBackup.export(env, source, chosen, { ByteArrayInputStream(backup) }, out, progress = progress)

private fun Web.newPipeResult(o: NewPipeBackup.Outcome, file: String?, back: String, grayjay: Boolean): String {
    val sb = StringBuilder("""<div class="card">""")
    if (file == null) sb.append("""<p>${h(env.text("newpipe_none"))}</p>""")
    o.added.forEach { sb.append("""<p>${h(env.text("newpipe_added", it.name, it.songs))}</p>""") }
    o.stopped?.let { sb.append("""<p class="err">${h(env.text("newpipe_stopped", it))}</p>""") }
    val left = o.left.values.flatten()
    if (left.isNotEmpty()) sb.append("""<details><summary>${h(env.text("newpipe_left", left.size))}</summary><ul>${left.joinToString("") { "<li>${h(it.toString())}</li>" }}</ul></details>""")
    if (file != null) sb.append("""<p><a class="button" href="${NewPipeWeb.page(grayjay)}?get=${q(file)}">${h(env.text("newpipe_save"))}</a></p><p class="muted">${h(env.text(if (grayjay) "grayjay_steps" else "newpipe_keep")).replace("\n", "<br>")}</p>""")
    return sb.append("""<p><a href="${h(back)}">${h(env.text("nav_back"))}</a></p></div>""").toString()
}

/** The largest backup the API takes, as the page. */
private const val MAX_BACKUP = 20_000_000

/**
 * POST /tools/newpipe?service=…&playlist=…: the backup as the body; the answer has the new one, in base64,
 * or with keep=true the name it is kept under for an hour: GET /tools/newpipe/{file}. /tools/grayjay takes no body.
 */
internal fun Web.apiNewPipe(ex: HttpExchange, method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    val grayjay = rest.take(2) == listOf("tools", "grayjay")
    if (!grayjay && rest.take(2) != listOf("tools", "newpipe") || !NewPipeWeb.here) return false
    if (method == "GET" && rest.size == 3) {
        val bytes = NewPipeWeb.get(rest[2], env.owner) ?: return true.also { error(404, "No such file, or no longer kept (an hour, and one at a time): make it again.") }
        return true.also { sendBytes(ex, 200, bytes, "application/zip") }
    }
    if (method != "POST" || rest.size != 2) return false
    val query = parsePairs(ex.requestURI.rawQuery ?: "")
    val ask = query.firstOrNull { it.first == "service" }?.second.orEmpty()
    val source = newPipeSources().firstOrNull { it.id == ask } ?: return true.also { error(404, "No connected service \"$ask\": see GET /api/v1/services.") }
    val names = query.filter { it.first == "playlist" }.map { it.second }
    if (names.isEmpty()) return true.also { error(400, "\"playlist\" is needed in the address (an id or a name), once for each playlist.") }
    val backup = if (grayjay) null else ex.requestBody.readNBytes(MAX_BACKUP + 1)
    if (backup != null && backup.size > MAX_BACKUP) return true.also { error(413, "Backups up to ${MAX_BACKUP / 1_000_000} MB.") }
    val lists = runCatching { runBlocking { source.playlists(env) } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
    val chosen = names.map { n ->
        lists.firstOrNull { it.id == n } ?: lists.filter { it.name.equals(n, ignoreCase = true) }.singleOrNull()
            ?: return true.also { error(404, "No playlist \"$n\" there, or more than one of that name: use its id.") }
    }.distinctBy { it.id }
    val out = ByteArrayOutputStream()
    val keep = query.any { it.first == "keep" && it.second == "true" }
    // In base64 inside JSON the file is held several times over.
    val o = runCatching { backup?.let { NewPipeBackup.room((if (keep) 4L else 12L) * it.size) }; runBlocking { export(source, chosen, backup, out) } }
        .getOrElse { return true.also { _ -> error(if (it is NewPipeBackup.Refused) 400 else 502, newPipeError(it)) } }
    json(200, buildJsonObject {
        put("added", JsonArray(o.added.map { buildJsonObject { put("name", it.name); put("songs", it.songs) } }))
        put("leftOut", JsonArray(o.left.flatMap { (list, songs) -> songs.map { t -> buildJsonObject { put("playlist", list); put("artist", t.artistLine); put("title", t.title) } } }))
        o.stopped?.let { put("stopped", it) }
        if (o.added.isNotEmpty() && keep) put("file", NewPipeWeb.keep(env.owner, out.toByteArray()))
        else if (o.added.isNotEmpty()) put("backup", JsonPrimitive(java.util.Base64.getEncoder().encodeToString(out.toByteArray())))
    })
    return true
}
