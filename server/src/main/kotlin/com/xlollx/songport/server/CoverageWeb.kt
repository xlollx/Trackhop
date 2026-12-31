package com.xlollx.songport.server

import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Coverage
import com.xlollx.songport.sync.LibraryTools
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/** "How much of my music is there?" ([Coverage]) at work on a server, one look at a time for each person: it goes on when the page is closed, and can be stopped and gone on with. */
internal object CoverageServer {
    class Run(val task: Tasks.Task, val from: String, val to: String) {
        @Volatile var step: Coverage.Step? = null
        @Volatile var stopping = false
    }

    const val PATH = "/tools/coverage"
    private val runs = ConcurrentHashMap<String, Run>()
    private val said = ConcurrentHashMap<String, String>()
    fun page(from: String, to: String? = null) = "$PATH?service=${java.net.URLEncoder.encode(from, Charsets.UTF_8)}" + if (to == null) "" else "&to=${java.net.URLEncoder.encode(to, Charsets.UTF_8)}"
    fun running(env: ServerEnv): Run? = runs[env.owner]?.takeIf { !it.task.done }
    /** What went wrong before anything could be looked for; said once. */
    fun said(env: ServerEnv): String? = said.remove(env.owner)

    fun words(s: Coverage.Step): String = when {
        s.waiting > 0 -> tx("progress_waiting", s.waiting)
        s.total == 0 -> tx("ai_songs_reading", s.name, s.lists, s.allLists)
        else -> tx("cover_step", s.name, s.done, s.total)
    }

    /** Null when a look runs already. */
    fun look(env: ServerEnv, from: MusicProvider, to: MusicProvider, playlist: String?, anew: Boolean): Run? = synchronized(this) {
        if (running(env) != null) return null
        said.remove(env.owner)
        val ready = kotlinx.coroutines.CompletableDeferred<Run>()
        val task = Tasks.start(tx("cover_title"), page(from.id, to.id), { env.log("overlap", it) }, env.owner, env.marks) { t ->
            val run = ready.await()
            try { Coverage.look(env, from, to, playlist, anew) { s -> run.step = s; t.progress = words(s) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { said[env.owner] = e.message ?: e.javaClass.simpleName; throw e }
            ""
        }
        Run(task, from.id, to.id).also { runs[env.owner] = it; ready.complete(it) }
    }

    /** False when none runs. */
    fun stop(env: ServerEnv): Boolean {
        val run = running(env) ?: return false
        run.stopping = true
        run.task.job?.cancel()
        return true
    }
}

private fun Web.coverSources(): List<MusicProvider> = Providers.connectors().mapNotNull { Providers.byId(it.id) }.filter { (!it.requiresAuth || it.isConnected(env)) && Coverage.readable(it) }
private fun Web.coverTargets(from: MusicProvider): List<MusicProvider> = Coverage.targets(env, from, Providers.connectors().mapNotNull { Providers.byId(it.id) })
private fun coverName(id: String, name: String) = if (id == MusicProvider.LIKED_ID) tx("liked_songs") else name

/** Songs of one list shown on the page; the API and the File playlist have them all. */
private const val COVER_ROWS = 500

/** Tools › a service › How much of my music is there?, as the app's page ([Coverage]). */
internal fun Web.coveragePage(r: Web.Req) {
    val title = tx("cover_title")
    val services = coverSources()
    val from = (r.form["service"] ?: r.query["service"])?.let { id -> services.firstOrNull { it.id == id } } ?: lastChosen(services)
        ?: return send(r.ex, 200, page(title, notice(r) + """<div class="card">${th("web_no_connected_service_can_do_this", """<a href="/connectors">""")}</div>"""))
    val targets = coverTargets(from)
    val run = CoverageServer.running(env)
    val mine = run?.takeIf { it.from == from.id }
    val looks = Coverage.all(env, from.id)
    val to = targets.firstOrNull { it.id == (r.form["to"] ?: r.query["to"] ?: mine?.to) } ?: targets.firstOrNull { it.id == looks.firstOrNull()?.to } ?: targets.firstOrNull()
    if (r.method == "POST") {
        val back = CoverageServer.page(from.id, to?.id)
        fun fail(text: String) = redirect(r.ex, "$back&err=${q(text)}")
        return when (r.form["action"]) {
            "look", "again" -> if (to == null) fail(tx("cover_none")) else {
                val started = CoverageServer.look(env, from, to, r.form["playlist"]?.ifEmpty { null }, anew = r.form["action"] == "again") ?: return fail(tx("unplayable_step_held"))
                // Shown at once where it is quick; otherwise the page says how far it is.
                runBlocking { kotlinx.coroutines.withTimeoutOrNull(unplayableWaitMs) { started.task.job?.join() } }
                redirect(r.ex, back)
            }
            "stop" -> { CoverageServer.stop(env); redirect(r.ex, back) }
            "save" -> {
                val missing = to?.let { Coverage.last(env, from.id, it.id) }?.missing.orEmpty()
                if (missing.isEmpty()) return redirect(r.ex, back)
                val id = LocalFilesProvider.importTracks(env, tx("cover_file_name", to!!.label(env)), missing)
                redirect(r.ex, "$back&ok=${q(tx("cover_saved", id, missing.size))}")
            }
            else -> redirect(r.ex, back)
        }
    }

    val body = StringBuilder(notice(r))
    CoverageServer.said(env)?.let { body.append("""<div class="card err" role="status">${h(it)}</div>""") }
    if (services.size > 1) body.append("""<nav aria-label="${th("tools_service_title")}">${serviceMarks(services, from, CoverageServer.PATH)}</nav>""")
    body.append("<p>${th("cover_note", h(from.label(env)))}</p>")
    if (to == null) return send(r.ex, 200, page(title, body.append("""<div class="card">${th("cover_none")} <a href="/connectors">${th("tab_accounts")}</a></div>""").toString()))
    val hidden = """<input type="hidden" name="service" value="${h(from.id)}">"""
    val look = looks.firstOrNull { it.to == to.id }
    if (mine != null) {
        val s = mine.step
        val share = s?.takeIf { it.allLists > 0 }?.let { ((it.lists + if (it.total > 0) it.done.toDouble() / it.total else 0.0) * 1000 / it.allLists).toInt() }
        body.append("""<h2>${h(to.label(env))}</h2><div class="card" role="status"><p>${h(if (mine.stopping) tx("sync_stopping") else s?.let(CoverageServer::words) ?: tx("loading"))}</p><progress${if (share != null) """ max="1000" value="$share"""" else ""}></progress><p class="muted">${th("cover_slow")}</p>""")
        if (!mine.stopping) body.append("""<div class="actions">${Html.postButton(CoverageServer.PATH, tx("sync_stop"), "secondary", mapOf("service" to from.id, "to" to to.id, "action" to "stop"))}</div>""")
        body.append("""<p class="muted">${th("web_this_page_refreshes_by_itself_you")}</p></div>""")
        look?.let { coverResult(body, from, to, it, hidden, working = true) }
        return send(r.ex, 200, page(title, body.toString(), refresh = 3))
    }
    val lists = runCatching { runBlocking { LibraryTools.unplayableTargets(env, from) } }.getOrElse { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>"""); emptyList() }
    val half = look?.takeIf { it.ended == 0L }
    val on = half?.playlist ?: r.query["playlist"]
    body.append("""<form method="post" action="${CoverageServer.PATH}" class="card">$hidden<label>${th("cover_where")}</label><select name="to">${targets.joinToString("") { t -> """<option value="${h(t.id)}"${if (t.id == to.id) " selected" else ""}>${h(t.label(env))}${looks.firstOrNull { it.to == t.id && it.songs > 0 }?.let { " · ${it.percent}%" }.orEmpty()}</option>""" }}</select>
<label>${th("editor_playlist")}</label><select name="playlist" data-find><option value="">${th("ai_songs_all")}</option>${lists.joinToString("") { """<option value="${h(it.id)}"${if (it.id == on) " selected" else ""}>${h(coverName(it.id, it.name))}</option>""" }}</select>
<p class="muted">${th("cover_slow")}</p><div class="actions"><button name="action" value="look">${th(if (half != null) "connect_continue" else "cover_start")}</button>${if (half != null) """ <button name="action" value="again" class="secondary">${th("ai_songs_start_again")}</button>""" else ""}</div></form>""")
    // The other services looked at: their pages, to compare.
    val others = looks.filter { l -> l.to != to.id && l.songs > 0 && targets.any { it.id == l.to } }
    if (others.isNotEmpty()) body.append("""<p>${others.joinToString(" · ") { l -> """<a href="${h(CoverageServer.page(from.id, l.to))}">${h(targets.first { it.id == l.to }.label(env))} ${l.percent}%</a>""" }}</p>""")
    look?.let { coverResult(body, from, to, it, hidden, working = false) }
    send(r.ex, 200, page(title, body.toString()))
}

private fun Web.coverResult(body: StringBuilder, from: MusicProvider, to: MusicProvider, look: Coverage.Look, hidden: String, working: Boolean) {
    val nf = java.text.NumberFormat.getIntegerInstance(Language.locale)
    body.append("""<div class="card" id="cover-share"><p class="muted">${h(from.label(env))} · ${h(look.playlist?.let { coverName(it, look.playlistName) } ?: tx("ai_songs_all"))}</p>""")
    if (look.songs == 0) body.append("<p>${th("cover_nothing")}</p>") else {
        body.append("""<p style="font-size:24px;line-height:1.25;font-weight:700;margin:4px 0">${th(if (look.ended > 0) "cover_share" else "cover_so_far", "${look.percent}%", h(to.label(env)))}</p><progress max="${look.songs}" value="${look.found.size}" aria-hidden="true"></progress>""")
        body.append("<p>${th("cover_count", nf.format(look.found.size), nf.format(look.songs))}")
        if (look.doubts.isNotEmpty()) body.append("<br>${th("cover_doubts", look.doubts.size)}")
        if (look.missing.isNotEmpty()) body.append("<br>${th("cover_missing", look.missing.size)}")
        if (look.left.isNotEmpty()) body.append("<br>${th("cover_left", look.left.size)}")
        body.append("</p>")
    }
    body.append("""<p class="muted">${th("cover_estimate", h(Html.date(maxOf(look.ended, look.at))))}</p>""")
    if (look.ended == 0L && !working) body.append("""<p>${th("ai_songs_half", look.parts.size, look.lists)}${if (look.stopped.isEmpty()) "" else "<br>" + h(look.stopped)}</p>""")
    if (look.notRead.isNotEmpty()) body.append("""<p class="err">${look.notRead.joinToString("<br>") { h("${it.name}: ${it.why}") }}</p>""")
    if (look.missing.isNotEmpty() && !working) body.append("""<form method="post" action="${CoverageServer.PATH}" class="actions">$hidden<input type="hidden" name="to" value="${h(to.id)}"><button name="action" value="save" class="secondary">${th("cover_save")}</button></form>""")
    body.append("</div>")
    if (working) return
    val short = look.byPlaylist()
    if (short.isNotEmpty() && look.playlist == null) body.append("""<details class="card"><summary>${th("cover_by_playlist")}</summary><ul>${short.take(COVER_ROWS).joinToString("") { (name, not, of) -> "<li><b>${h(coverName(name, name))}</b><br><span class=\"muted\">${th("cover_of_list", not, of)}</span></li>" }}</ul></details>""")
    fun song(t: com.xlollx.songport.model.Track) = listOf(t.artistLine, t.title).filter { it.isNotBlank() }.joinToString(" – ")
    if (look.missing.isNotEmpty()) body.append("""<details class="card" open><summary>${th("cover_missing", look.missing.size)}</summary><ul>${look.missing.take(COVER_ROWS).joinToString("") { "<li>${h(song(it))}</li>" }}</ul>${if (look.missing.size > COVER_ROWS) """<p class="muted">+${look.missing.size - COVER_ROWS}</p>""" else ""}</details>""")
    if (look.doubts.isNotEmpty()) body.append("""<details class="card"><summary>${th("cover_doubts", look.doubts.size)}</summary><p class="muted">${th("cover_doubts_note")}</p><ul>${look.doubts.take(COVER_ROWS).joinToString("") { "<li>${h(song(it.song))}<br><span class=\"muted\">${th("cover_there", h(song(it.found)))}</span></li>" }}</ul>${if (look.doubts.size > COVER_ROWS) """<p class="muted">+${look.doubts.size - COVER_ROWS}</p>""" else ""}</details>""")
}

// ---------------------------------------------------------------- the API

private fun Web.coverJson(look: Coverage.Look, whole: Boolean): JsonObject = buildJsonObject {
    put("to", look.to); put("playlist", look.playlist?.let { JsonPrimitive(it) } ?: JsonNull); put("at", look.at); put("ended", look.ended); put("estimate", true)
    put("songs", look.songs); put("found", look.found.size); put("inDoubt", look.doubts.size); put("missing", look.missing.size); put("blocklisted", look.left.size)
    put("percent", look.percent); put("percentAtMost", look.percentAtMost)
    put("playlistsRead", look.parts.size); put("playlists", look.lists)
    if (look.stopped.isNotEmpty()) put("stopped", look.stopped)
    if (look.renews > 0) put("renews", look.renews)
    if (!whole) return@buildJsonObject
    put("notRead", JsonArray(look.notRead.map { buildJsonObject { put("name", it.name); put("why", it.why) } }))
    put("missingSongs", JsonArray(look.missing.map { trackRef(it) }))
    put("doubts", JsonArray(look.doubts.map { buildJsonObject { put("song", trackRef(it.song)); put("there", trackRef(it.found)) } }))
    put("byPlaylist", JsonArray(look.byPlaylist().map { (name, not, of) -> buildJsonObject { put("name", coverName(name, name)); put("notFound", not); put("songs", of) } }))
}

/** /services/{service}/coverage[/{to}]: how much of this service's music another one has. */
internal fun Web.apiCoverage(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.size !in 3..4 || rest[0] != "services" || rest[2] != "coverage") return false
    val what = rest.getOrNull(3)
    if (method !in setOf("GET", "POST") || method == "POST" && what != null && what != "stop") return false
    val from = coverSources().firstOrNull { it.id == rest[1] } ?: return true.also { error(404, "No service with that id whose playlists can be read.") }
    val run = CoverageServer.running(env)?.takeIf { it.from == from.id }
    when {
        method == "GET" && what == null -> json(200, buildJsonObject {
            put("service", from.id); put("running", run != null)
            run?.let { put("task", it.task.id); put("lookingOn", it.to); it.step?.let { s -> put("now", buildJsonObject { put("name", s.name); put("done", s.done); put("total", s.total); put("lists", s.lists); put("allLists", s.allLists) }) } }
            put("targets", JsonArray(coverTargets(from).map { JsonPrimitive(it.id) }))
            put("results", JsonArray(Coverage.all(env, from.id).map { coverJson(it, whole = false) }))
        })
        method == "GET" -> Coverage.last(env, from.id, what!!)?.let { json(200, coverJson(it, whole = true)) } ?: error(404, "Not looked at yet: POST /services/${from.id}/coverage with {\"to\": \"$what\"}.")
        what == "stop" -> if (run != null && CoverageServer.stop(env)) json(200, buildJsonObject { put("stopped", true) }) else error(409, "No look is running for that service.")
        else -> {
            val b = body() ?: return true.also { error(400, COVER_BODY) }
            val to = coverTargets(from).firstOrNull { it.id == b.text("to") } ?: return true.also { error(400, "$COVER_BODY to: another connected service, one of targets in GET /services/${from.id}/coverage.") }
            val started = CoverageServer.look(env, from, to, b.text("playlist"), anew = b.flag("again") == true) ?: return true.also { error(409, "A look is already running: see GET /services/{service}/coverage.") }
            json(202, buildJsonObject { put("task", started.task.id) })
        }
    }
    return true
}

private const val COVER_BODY = "Send JSON: {\"to\": \"<service>\", \"playlist\"?, \"again\"?: true}."

/** Their lines in the API's description. */
internal val COVERAGE_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/services/{service}/coverage", "Tools", "How much of this service's music other services have, before anybody moves: targets (the connected services that can be asked) and results, one for each looked at: songs, found, inDoubt (perhaps another version), missing, percent (found for sure) and percentAtMost. An estimate, as of ended (0: not finished, see stopped)."),
    ApiDocs.Call("GET", "/services/{service}/coverage/{to}", "Tools", "One of them whole: missingSongs, doubts (song, and what is there) and byPlaylist (the playlists that would lose songs)."),
    ApiDocs.Call("POST", "/services/{service}/coverage", "Tools", "Look for the songs of the playlists and liked songs (or of one playlist) on another service, as a sync's preview does: a background task (GET /tasks/{task}) at the pace that service allows. Nothing is written on either. One that was stopped goes on where it was, unless again is true.", body = "{\"to\", \"playlist\"?, \"again\"?: true}"),
    ApiDocs.Call("POST", "/services/{service}/coverage/stop", "Tools", "Stop the look; what was found stays."),
)
