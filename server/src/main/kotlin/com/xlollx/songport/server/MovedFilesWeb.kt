package com.xlollx.songport.server

import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.DestinationCopies
import com.xlollx.songport.sync.MovedFiles
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/** "After tidying your files" ([MovedFiles]) at work on a server, one thing at a time: a copy, a look (it can be stopped), or songs put back. The page shows it, and what came of it once. */
internal object MovedFilesServer {
    enum class Kind { COPY, LOOK, PUT }
    class Run(val task: Tasks.Task, val kind: Kind) {
        @Volatile var step: MovedFiles.Step? = null
        @Volatile var stopping = false
        /** For the API: what a copy, or songs put back, came to. */
        @Volatile var out: JsonObject? = null
        @Volatile var why: Exception? = null
    }
    class Said(val ok: Boolean, val text: String)

    const val PATH = "/tools/moved"
    private val runs = ConcurrentHashMap<String, Run>()
    private val said = ConcurrentHashMap<String, Said>()
    private fun key(env: ServerEnv, p: MusicProvider) = env.owner + "|" + p.id
    fun page(p: MusicProvider) = "$PATH?service=${java.net.URLEncoder.encode(p.id, Charsets.UTF_8)}"
    fun running(env: ServerEnv, p: MusicProvider): Run? = runs[key(env, p)]?.takeIf { !it.task.done }
    fun said(env: ServerEnv, p: MusicProvider): Said? = said.remove(key(env, p))

    /** Null when something is at work on [p] already. */
    private fun start(env: ServerEnv, p: MusicProvider, kind: Kind, block: suspend (Run, (MovedFiles.Step) -> Unit) -> Said?): Run? = synchronized(this) {
        if (running(env, p) != null) return null
        said.remove(key(env, p))
        val ready = kotlinx.coroutines.CompletableDeferred<Run>()
        val task = Tasks.start(tx("moved_title"), page(p), { env.log("history", it) }, env.owner, env.marks) { t ->
            val run = ready.await()
            try {
                block(run) { s -> run.step = s; t.progress = tx("moved_step", s.name, s.done, s.total) }?.let { said[key(env, p)] = it; "<div class=\"card ${if (it.ok) "ok" else "err"}\">${h(it.text)}</div>" }.orEmpty()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                run.why = e
                said[key(env, p)] = Said(false, e.message ?: e.javaClass.simpleName)
                throw e
            }
        }
        Run(task, kind).also { runs[key(env, p)] = it; ready.complete(it) }
    }

    fun copy(env: ServerEnv, p: MusicProvider): Run? = start(env, p, Kind.COPY) { run, on ->
        val name = tx("moved_copy")
        val c = MovedFiles.copy(env, p) { x -> on(MovedFiles.Step(name, x.done, x.total)) }
        run.out = buildJsonObject { put("copy", c.id); put("lists", c.lists); put("songs", c.tracks); put("notRead", JsonArray(c.unread.map(::JsonPrimitive))) }
        Said(c.unread.isEmpty(), tx("moved_copied", c.lists, c.tracks) + if (c.unread.isEmpty()) "" else ". " + tx("finder_failed", c.unread.joinToString(", ")))
    }

    fun look(env: ServerEnv, p: MusicProvider, asOf: Long): Run? = start(env, p, Kind.LOOK) { _, on -> MovedFiles.look(env, p, asOf, on); null }

    /** False when no look runs there. */
    fun stop(env: ServerEnv, p: MusicProvider): Boolean {
        val run = running(env, p)?.takeIf { it.kind == Kind.LOOK } ?: return false
        run.stopping = true
        run.task.job?.cancel()
        return true
    }

    /** [picks]: as [MovedFiles.apply] takes them. */
    fun put(env: ServerEnv, p: MusicProvider, picks: Map<String, Set<String>>?): Run? = start(env, p, Kind.PUT) { run, on ->
        val r = MovedFiles.apply(env, p, picks, on)
        run.out = buildJsonObject { put("added", r.added); put("lists", r.lists); put("failed", JsonArray(r.failed.map(::JsonPrimitive))) }
        Said(r.added > 0 || r.failed.isEmpty(), tp("moved_done", r.added, r.added) + if (r.failed.isEmpty()) "" else ". " + tx("time_machine_failed", r.failed.joinToString(", ")))
    }
}

private fun Web.movedServices(): List<MusicProvider> = Providers.connectors().mapNotNull { Providers.byId(it.id) }.filter { (!it.requiresAuth || it.isConnected(env)) && MovedFiles.offered(it) }
private fun movedName(id: String, name: String) = when (id) {
    MusicProvider.LIKED_ID -> tx("liked_songs"); MusicProvider.ALBUMS_ID -> tx("saved_albums"); MusicProvider.ARTISTS_ID -> tx("followed_artists"); else -> name
}

/** Songs of one list shown on the page; the rest is a number, and is put back with the others. */
private const val MOVED_ROWS = 200

/** Tools › a personal server › After tidying your files, as the app's page ([MovedFiles]). */
internal fun Web.movedFilesPage(r: Web.Req) {
    val title = tx("moved_title")
    val services = movedServices()
    val service = (r.form["service"] ?: r.query["service"])?.let { id -> services.firstOrNull { it.id == id } } ?: lastChosen(services)
        ?: return send(r.ex, 200, page(title, notice(r) + """<div class="card">${th("web_no_connected_service_can_do_this", """<a href="/connectors">""")}</div>"""))
    val back = MovedFilesServer.page(service)
    if (r.method == "POST") return movedFilesAction(r, service, back)

    val body = StringBuilder(notice(r))
    MovedFilesServer.said(env, service)?.let { body.append("""<div class="card ${if (it.ok) "ok" else "err"}" role="status">${h(it.text)}</div>""") }
    if (services.size > 1) body.append("""<nav aria-label="${th("tools_service_title")}">${serviceMarks(services, service, MovedFilesServer.PATH)}</nav>""")
    body.append("<p>${th("moved_note", h(service.label(env)))}</p>")
    val run = MovedFilesServer.running(env, service)
    if (run != null) {
        val s = run.step
        val words = when { run.stopping -> tx("sync_stopping"); s != null -> tx("moved_step", s.name, s.done, s.total); run.kind == MovedFilesServer.Kind.PUT -> tx("moved_working"); else -> tx("loading") }
        body.append("""<div class="card" role="status"><p>${h(words)}</p><progress${if (s != null && s.total > 0) """ max="${s.total}" value="${s.done}"""" else ""}></progress>""")
        if (run.kind == MovedFilesServer.Kind.LOOK && !run.stopping) body.append("""<div class="actions">${Html.postButton(MovedFilesServer.PATH, tx("sync_stop"), "secondary", mapOf("service" to service.id, "action" to "stop"))}</div>""")
        body.append("""<p class="muted">${th("web_this_page_refreshes_by_itself_you")}</p></div>""")
        return send(r.ex, 200, page(title, body.toString(), refresh = 3))
    }
    val copies = DestinationCopies.list(env).filter { it.provider == service.id }
    val look = MovedFiles.last(env, service)
    val hidden = """<input type="hidden" name="service" value="${h(service.id)}">"""
    body.append("""<h2>${th("moved_before")}</h2><form method="post" action="${MovedFilesServer.PATH}" class="card">$hidden<p class="muted">${copies.firstOrNull()?.let { th("moved_copy_last", h(Html.date(it.takenAt))) } ?: th("moved_copy_none")}</p>
<div class="actions"><button name="action" value="copy" class="secondary">${th("moved_copy")}</button></div></form>""")
    body.append("""<h2>${th("moved_after")}</h2><form method="post" action="${MovedFilesServer.PATH}" class="card">$hidden""")
    if (copies.isNotEmpty()) body.append("""<label>${th("moved_as_of")}</label><select name="asof"><option value="0">${th("moved_as_of_last")}</option>${copies.joinToString("") { """<option value="${it.takenAt}"${if (it.takenAt == look?.asOf) " selected" else ""}>${h(Html.date(it.takenAt))}</option>""" }}</select>""")
    body.append("""<div class="actions"${if (copies.isEmpty()) "" else """ style="margin-top:12px""""}><button name="action" value="look">${th("moved_look")}</button></div></form>""")
    if (look != null) movedResult(body, service, look, hidden)
    send(r.ex, 200, page(title, body.toString()))
}

private fun Web.movedResult(body: StringBuilder, service: MusicProvider, look: MovedFiles.Look, hidden: String) {
    body.append("""<form method="post" action="${MovedFilesServer.PATH}" class="ticking" id="moved-form" style="margin-bottom:16px">$hidden<input type="hidden" name="at" value="${look.at}"><div class="card" id="moved-result"><h3>${if (look.found > 0) thp("moved_found", look.found, look.found) else th("moved_none")}</h3>""")
    body.append("""<p class="muted">${h(Html.date(look.at))}<br>${th("moved_known", look.known, look.lists)}</p>""")
    if (look.notRead.isNotEmpty()) body.append("""<p class="err">${look.notRead.joinToString("<br>") { h("${it.name}: ${it.why}") }}</p>""")
    if (look.found > 0) body.append("""<p class="muted">${th("moved_put_note")}</p>""")
    body.append("</div>")
    for (p in look.parts) {
        body.append("""<div class="card"><h3>${h(movedName(p.id, p.name))}</h3><p class="muted">${th("moved_was", h(Html.date(p.at)))}""")
        if (p.takenOut > 0) body.append("<br>${th("moved_taken", p.takenOut)}")
        body.append("</p>")
        if (p.gone) body.append("""<p>${th("moved_gone")}</p>""")
        if (p.undoneBy.isNotEmpty()) body.append("""<p class="err">${th("time_machine_undone", h(p.undoneBy.joinToString(", ")))}</p>""")
        if (p.found.isNotEmpty()) body.append("<ul>")
        p.found.forEachIndexed { i, s ->
            val now = s.now!!
            val words = listOfNotNull(now.artistLine.ifBlank { null }, now.title, now.album.ifBlank { null }).joinToString(" · ")
            val value = h(p.id + "|" + s.was.id)
            val on = s.was.id in p.chosen
            if (i >= MOVED_ROWS) { if (on) body.append("""<input type="hidden" name="s" value="$value">"""); return@forEachIndexed }
            body.append("""<li><label class="check"><input type="checkbox" name="s" value="$value"${if (on) " checked" else ""}> <span><b>${h(s.was.title)}</b>${if (s.was.artistLine.isBlank()) "" else "<br>" + h(s.was.artistLine)}<br><span class="muted">${if (s.possible > 1) th("moved_many", s.possible, h(words)) else th(if (s.sure) "moved_now" else "moved_maybe", h(words))}</span></span></label></li>""")
        }
        if (p.found.isNotEmpty()) body.append("</ul>")
        if (p.found.size > MOVED_ROWS) body.append("""<p class="muted">+${p.found.size - MOVED_ROWS}</p>""")
        if (p.missing.isNotEmpty()) body.append("""<details><summary>${th("moved_missing", p.missing.size)}</summary><ul>${p.missing.take(500).joinToString("") { "<li>${h(it.was.artistLine)} – ${h(it.was.title)}</li>" }}</ul></details>""")
        body.append("</div>")
    }
    // How many are ticked, as in the app; without scripts the button says it in words.
    if (look.found > 0) body.append("""<div class="actions"><button name="action" value="put" data-put="${th("moved_put")}">${th("web_moved_put_ticked")}</button></div><script>(function(){var f=document.getElementById('moved-form'),b=f.querySelector('button[value=put]');function n(){var c=f.querySelectorAll('input[name=s]:checked,input[type=hidden][name=s]').length;b.textContent=b.dataset.put+' ('+c+')';b.disabled=!c}f.addEventListener('change',n);window.addEventListener('pageshow',n);n()})()</script>""")
    body.append("</form>")
}

/** Before the ticked songs go back: how many and which, as the app asks. */
private fun Web.movedConfirm(service: MusicProvider, picks: Map<String, Set<String>>, back: String): String = buildString {
    val look = MovedFiles.last(env, service)!!
    val songs = look.parts.flatMap { p -> p.found.filter { it.was.id in picks[p.id].orEmpty() }.map { p to it } }
    append("""<form method="post" action="${MovedFilesServer.PATH}" class="card"><h3>${thp("moved_found", songs.size, songs.size)}</h3>""")
    append("""<input type="hidden" name="service" value="${h(service.id)}"><input type="hidden" name="action" value="put"><input type="hidden" name="at" value="${look.at}"><input type="hidden" name="confirmed" value="1">""")
    songs.forEach { (p, s) -> append("""<input type="hidden" name="s" value="${h(p.id + "|" + s.was.id)}">""") }
    songs.groupBy({ it.first }, { it.second }).forEach { (p, l) ->
        append("<p><b>${h(movedName(p.id, p.name))}</b></p><ul>")
        l.take(50).forEach { append("<li>${h(it.now!!.artistLine)} – ${h(it.now!!.title)}</li>") }
        append("</ul>")
        if (l.size > 50) append("""<p class="muted">…${th("web_and_more", l.size - 50)}</p>""")
    }
    append("""<p class="muted">${th("moved_put_note")}</p><div class="actions"><button>${th("moved_put")}</button> <a class="button secondary" href="${h(back)}">${th("cancel")}</a></div></form>""")
}

private fun Web.movedFilesAction(r: Web.Req, service: MusicProvider, back: String) {
    fun fail(text: String) = redirect(r.ex, "$back&err=${q(text)}")
    fun shown(run: MovedFilesServer.Run?) {
        if (run == null) return fail(tx("unplayable_step_held"))
        // Shown at once where it is quick; otherwise the page says what is being done.
        runBlocking { kotlinx.coroutines.withTimeoutOrNull(unplayableWaitMs) { run.task.job?.join() } }
        redirect(r.ex, back)
    }
    when (r.form["action"]) {
        "copy" -> shown(MovedFilesServer.copy(env, service))
        "look" -> shown(MovedFilesServer.look(env, service, r.form["asof"]?.toLongOrNull() ?: 0))
        "stop" -> { MovedFilesServer.stop(env, service); redirect(r.ex, back) }
        "put" -> {
            // Ticked on the look that is kept: a newer one may hold other songs under the same rows.
            if (r.form["at"]?.toLongOrNull() != MovedFiles.last(env, service)?.at) return fail(tx("moved_look_again"))
            val picks = r.rawForm.filter { it.first == "s" }.map { it.second }.filter { '|' in it }.groupBy({ it.substringBefore('|') }, { it.substringAfter('|') }).mapValues { it.value.toSet() }
            if (picks.isEmpty()) return fail(tx("web_tick_at_least_one_song"))
            if (r.form["confirmed"] != "1") return send(r.ex, 200, page(tx("moved_title"), movedConfirm(service, picks, back)))
            shown(MovedFilesServer.put(env, service, picks))
        }
        else -> redirect(r.ex, back)
    }
}

// ---------------------------------------------------------------- the API

private const val MOVED_BODY = "Send JSON: {\"songs\": [{\"playlist\", \"id\"}] (id: was.id) or \"all\": true (those marked sure)}."

internal fun Web.movedJson(service: MusicProvider): JsonObject = buildJsonObject {
    val run = MovedFilesServer.running(env, service)
    put("service", service.id); put("running", run != null)
    run?.let { put("task", it.task.id); it.step?.let { s -> put("now", buildJsonObject { put("name", s.name); put("done", s.done); put("total", s.total) }) } }
    put("copies", JsonArray(DestinationCopies.list(env).filter { it.provider == service.id }.map { buildJsonObject { put("id", it.id); put("at", it.takenAt); put("lists", it.lists); put("songs", it.tracks) } }))
    val look = MovedFiles.last(env, service)
    put("result", if (look == null) JsonNull else buildJsonObject {
        put("at", look.at); put("asOf", look.asOf); put("lists", look.lists); put("known", look.known); put("found", look.found); put("missing", look.missing)
        put("notRead", JsonArray(look.notRead.map { buildJsonObject { put("name", it.name); put("why", it.why) } }))
        put("playlists", JsonArray(look.parts.map { p ->
            buildJsonObject {
                put("id", p.id); put("name", movedName(p.id, p.name)); put("at", p.at); put("takenOut", p.takenOut); put("gone", p.gone); put("undoneBy", JsonArray(p.undoneBy.map(::JsonPrimitive)))
                put("songs", JsonArray(p.songs.map { s -> buildJsonObject { put("was", trackRef(s.was)); put("now", s.now?.let { trackRef(it) } ?: JsonNull); put("sure", s.sure); if (s.possible > 1) put("possible", s.possible) } }))
            }
        }))
    })
}

/** /services/{service}/moved: a copy to make first, a look at what the lists lost with the files, and the way back. */
internal fun Web.apiMovedFiles(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.size !in 3..4 || rest[0] != "services" || rest[2] != "moved") return false
    val what = rest.getOrNull(3)
    if (what == null && method !in setOf("GET", "POST") || what != null && (method != "POST" || what !in setOf("copy", "stop", "apply"))) return false
    val service = movedServices().firstOrNull { it.id == rest[1] } ?: return true.also { error(404, "No connected personal server whose songs change with their files (Navidrome and the like, Jellyfin, Emby, Plex) with that id.") }
    fun busy() = error(409, "Something is already running on that server: see GET /services/${service.id}/moved.")
    fun waited(run: MovedFilesServer.Run?) {
        if (run == null) return busy()
        runBlocking { run.task.job?.join() }
        run.out?.let { json(200, it) } ?: error(502, run.why?.message ?: run.task.error ?: "stopped")
    }
    when (what) {
        null -> if (method == "GET") json(200, movedJson(service)) else {
            val b = body()
            val asOf = b?.get("asOf")?.let { v -> (v as? JsonPrimitive)?.content?.toLongOrNull() ?: return true.also { error(400, "Send JSON: {\"asOf\"?: a date in milliseconds, as copies[].at}.") } } ?: 0
            val run = MovedFilesServer.look(env, service, asOf) ?: return true.also { busy() }
            json(202, buildJsonObject { put("task", run.task.id) })
        }
        "stop" -> if (MovedFilesServer.stop(env, service)) json(200, buildJsonObject { put("stopped", true) }) else error(409, "No look is running on that server.")
        "copy" -> waited(MovedFilesServer.copy(env, service))
        "apply" -> {
            val b = body() ?: return true.also { error(400, MOVED_BODY) }
            if (MovedFiles.last(env, service) == null) return true.also { error(409, "Nothing was looked at yet: POST /services/${service.id}/moved first.") }
            val picks = if (b.flag("all") == true) null
                else (b["songs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { s -> (s.text("playlist") ?: return@mapNotNull null) to (s.text("id") ?: return@mapNotNull null) }
                    .groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }.ifEmpty { return true.also { error(400, MOVED_BODY) } }
            waited(MovedFilesServer.put(env, service, picks))
        }
    }
    return true
}

/** Their lines in the API's description. */
internal val MOVED_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/services/{service}/moved", "Tools", "After tidying your files, on a personal server (Navidrome and the like, Jellyfin, Emby, Plex): copies (the dated copies of its lists) and result, what the last look found: playlists (the favourites too) with at (the version they are read from), songs (was: the song as it was; now: the same song on the server today, null when it is not there; sure; possible: how many files could be it, when more than one, now being the closest and sure false), takenOut (songs somebody took out, left alone), gone (the playlist itself is no longer there) and undoneBy (syncs that would take the songs out again)."),
    ApiDocs.Call("POST", "/services/{service}/moved", "Tools", "Look now (a background task: GET /tasks/{task}) for the songs the lists lost because their files were renamed, moved or converted; it only reads. asOf: go by the lists as they were on that day (copies[].at), instead of just before the files moved.", body = "{\"asOf\"?}"),
    ApiDocs.Call("POST", "/services/{service}/moved/stop", "Tools", "Stop the look that runs."),
    ApiDocs.Call("POST", "/services/{service}/moved/copy", "Tools", "Before the files are touched: a dated copy of every playlist and of the favourites, kept here (GET /copies). Nothing is written on the server."),
    ApiDocs.Call("POST", "/services/{service}/moved/apply", "Tools", "Put songs of the last look back, in their old places where that can be told: songs (id: was.id), or all (those marked sure, of playlists still there). Nothing is removed; how the lists were just before stays in the time machine.", body = "{\"songs\": [{\"playlist\", \"id\"}] or \"all\": true}"),
)
