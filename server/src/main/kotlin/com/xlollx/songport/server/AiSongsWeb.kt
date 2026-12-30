package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Progress
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.AiArtists
import com.xlollx.songport.sync.AiSongs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * "AI-made songs" at work on a service, one thing at a time: a look, that can be stopped and gone on with, or a change to
 * its playlists. The page shows it, and what came of it once.
 */
internal object AiSongsServer {
    class Run(val task: Tasks.Task, val look: Boolean) {
        @Volatile var step: AiSongs.Step? = null
        @Volatile var stopping = false
    }
    /** What came of a change: [ok], or not. */
    class Said(val ok: Boolean, val text: String)

    private val runs = ConcurrentHashMap<String, Run>()
    private val said = ConcurrentHashMap<String, Said>()
    private fun key(env: ServerEnv, service: MusicProvider) = env.owner + "|" + service.id

    fun page(service: MusicProvider) = "/tools/aisongs?service=${java.net.URLEncoder.encode(service.id, Charsets.UTF_8)}"
    fun running(env: ServerEnv, service: MusicProvider): Run? = runs[key(env, service)]?.takeIf { !it.task.done }
    fun said(env: ServerEnv, service: MusicProvider): Said? = said.remove(key(env, service))

    /** Null when something is at work on [service] already. */
    private fun start(env: ServerEnv, service: MusicProvider, look: Boolean, block: suspend (Run, Tasks.Task) -> Unit): Run? = synchronized(this) {
        if (running(env, service) != null) return null
        said.remove(key(env, service))
        val ready = kotlinx.coroutines.CompletableDeferred<Run>()
        val task = Tasks.start(tx("ai_songs_title"), page(service), { env.log("ai-songs", it) }, env.owner, env.marks) { t -> block(ready.await(), t); "" }
        Run(task, look).also { runs[key(env, service)] = it; ready.complete(it) }
    }

    fun look(env: ServerEnv, service: MusicProvider, playlist: String?, anew: Boolean): Run? = start(env, service, look = true) { run, t ->
        try {
            AiSongs.look(env, service, playlist, anew) { s -> run.step = s; t.progress = tx("ai_songs_reading", s.name, s.done, s.total) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { said[key(env, service)] = Said(false, e.message ?: e.javaClass.simpleName); throw e }
    }

    /** False when no look runs there. What was read stays. */
    fun stop(env: ServerEnv, service: MusicProvider): Boolean {
        val run = running(env, service)?.takeIf { it.look } ?: return false
        run.stopping = true
        run.task.job?.cancel()
        return true
    }

    /** [work] answers what is said on the page. */
    fun change(env: ServerEnv, service: MusicProvider, work: suspend ((Progress) -> Unit) -> Said): Run? = start(env, service, look = false) { _, t ->
        t.progress = tx("ai_songs_working")
        said[key(env, service)] = try { work { p -> t.progress = if (p.step == Progress.Step.HELD) tx("unplayable_step_held") else tx("ai_songs_working") } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Said(false, e.message ?: e.javaClass.simpleName) }
    }

    /** What [r] did, in words. */
    fun words(r: AiSongs.Outcome, blocked: Int): String = listOfNotNull(
        (if (r.to == null) tp("ai_songs_removed", r.done, r.done) else tp("ai_songs_moved", r.done, r.done, r.to!!.name)).takeIf { r.done > 0 || r.left == 0 },
        tp("ai_songs_blocked", blocked, blocked).takeIf { blocked > 0 },
        tx("ai_songs_left", r.left, r.why?.message.orEmpty()).trim().takeIf { r.left > 0 },
    ).joinToString(". ")
}

private fun Web.readable(): List<MusicProvider> = Providers.connectors().mapNotNull { Providers.byId(it.id) }.filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }
private fun Web.nameOf(id: String, name: String) = if (id == MusicProvider.LIKED_ID) tx("liked_songs") else name

/** Tools › Clean up › AI-made songs, as the app's page ([AiSongs]). */
internal fun Web.aiSongsPage(r: Web.Req) {
    val title = tx("ai_songs_title")
    val services = readable()
    val asked = (r.form["service"] ?: r.query["service"])?.let { id -> services.firstOrNull { it.id == id } }
    val service = asked ?: services.singleOrNull() ?: return send(r.ex, 200, page(title, notice(r) + aiSongsNote() + (
        if (services.isEmpty()) """<div class="card">${th("web_no_connected_service_can_do_this", """<a href="/connectors">""")}</div>"""
        else """<form method="get" action="/tools/aisongs" class="card"><label>${th("editor_provider")} <select name="service">${services.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }}</select></label><p><button>${th("diy_next")}</button></p></form>"""
        )))
    val back = AiSongsServer.page(service)
    if (r.method == "POST") return aiSongsAction(r, service, back)

    val body = StringBuilder(notice(r))
    AiSongsServer.said(env, service)?.let { body.append("""<div class="card ${if (it.ok) "ok" else "err"}" role="status">${h(it.text)}</div>""") }
    if (services.size > 1) body.append("""<p class="muted">${h(service.label(env))} · <a href="/tools/aisongs">${th("ai_setup_change")}</a></p>""")
    body.append(aiSongsNote())
    val run = AiSongsServer.running(env, service)
    val look = AiSongs.last(env, service)?.takeIf { it.at > 0 }
    if (run != null) {
        val s = run.step
        body.append("""<div class="card" role="status"><p>${h(if (run.stopping) tx("sync_stopping") else run.task.progress.takeIf { s != null || !run.look } ?: tx("loading"))}</p><progress${if (s != null && s.total > 0) """ max="${s.total}" value="${s.done}"""" else ""}></progress>""")
        if (run.look && !run.stopping) body.append("""<div class="actions">${Html.postButton("/tools/aisongs", tx("sync_stop"), "secondary", mapOf("service" to service.id, "action" to "stop"))}</div>""")
        body.append("""<p class="muted">${th("web_this_page_refreshes_by_itself_you")}</p></div>""")
        return send(r.ex, 200, page(title, body.toString(), refresh = 3))
    }
    val lists = runCatching { runBlocking { AiSongs.targets(env, service) } }.getOrElse { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>"""); emptyList() }
    if (lists.isNotEmpty()) {
        val half = look?.takeIf { it.ended == 0L }
        val on = half?.playlist ?: r.query["playlist"]
        body.append("""<form method="post" action="/tools/aisongs" class="card"><input type="hidden" name="service" value="${h(service.id)}"><label>${th("editor_playlist")} <select name="playlist"><option value="">${th("ai_songs_all")}</option>""")
        lists.forEach { body.append("""<option value="${h(it.id)}"${if (it.id == on) " selected" else ""}>${h(nameOf(it.id, it.name))}</option>""") }
        body.append("""</select></label><div class="actions" style="margin-top:12px"><button name="action" value="look">${if (half != null) th("connect_continue") else th("unplayable_scan")}</button>""")
        if (half != null) body.append(""" <button name="action" value="again" class="secondary">${th("ai_songs_start_again")}</button>""")
        body.append("</div></form>")
    }
    if (look != null) aiSongsResult(body, service, look, all = r.query["all"] == "1", back)
    else AiSongs.last(env, service)?.change?.let { body.append(aiSongsUndo(service, it)) }
    body.append(aiSongsReport())
    send(r.ex, 200, page(title, body.toString()))
}

private fun aiSongsNote() = """<p>${th("ai_songs_note")}</p><p class="muted">${th("ai_skip_note", AiArtists.current.size, h(AiArtists.current.updated))} <a href="${h(AiArtists.SOURCES_URL)}" target="_blank" rel="noopener">${th("ai_songs_list")}</a></p>"""

private fun aiSongsReport() = """<details class="card"><summary>${th("ai_songs_report")}</summary><form method="get" action="/tools/aisongs/report"><label>${th("ai_songs_report_name")} <input type="text" name="artist" required maxlength="200"></label><p class="muted">${th("ai_songs_report_note")}</p><p><button class="secondary">${th("ai_report_open")}</button></p></form></details>"""

private fun aiSongsUndo(service: MusicProvider, c: AiSongs.Change) = "<p>" + Html.postButton("/tools/aisongs", tp("ai_songs_undo", c.songs, c.songs), "secondary", mapOf("service" to service.id, "action" to "undo")) + "</p>"

private const val AI_SONGS_ROWS = 1000

private fun Web.aiSongsResult(body: StringBuilder, service: MusicProvider, look: AiSongs.Look, all: Boolean, back: String) {
    val notAi = env.store.data.settings.aiNotAi.toSet()
    val found = look.found(notAi); val counted = look.counted(notAi); val songs = look.songs
    val locale = Language.locale
    body.append("""<div class="card" id="ai-songs-share"><p class="muted">${h(service.label(env))} · ${h(look.playlist?.let { nameOf(it, look.playlistName) } ?: tx("ai_songs_all"))}</p>""")
    body.append(if (counted > 0) """<p style="font-size:1.75rem;line-height:1.25;font-weight:700;margin:4px 0">${th("ai_songs_share", h(AiSongs.percent(counted, songs, locale)))}</p>""" else "<p><b>${th("ai_songs_none")}</b></p>")
    body.append("<p>${thp("ai_songs_of", songs, counted, songs)}</p>")
    if (look.ended == 0L) body.append("""<p class="muted">${th("ai_songs_half", look.parts.size, look.lists)}${if (look.stopped.isEmpty()) "" else "<br>" + h(look.stopped)}</p>""")
    if (look.notRead.isNotEmpty()) body.append("""<p class="err">${th("finder_failed", h(look.notRead.joinToString(", ") { nameOf(it.id, it.name) }))}</p>""")
    body.append("</div>")
    look.change?.let { body.append(aiSongsUndo(service, it)) }
    if (found.isEmpty()) return
    if (!service.canRemoveTracks) body.append("""<p class="muted">${th("error_no_removals", h(service.displayName))}</p>""")

    body.append("""<form method="post" action="/tools/aisongs"><input type="hidden" name="service" value="${h(service.id)}">""")
    if (counted > 0) body.append("""<p class="muted"><a href="$back&amp;all=1">${th("transfer_select_all")}</a> · <a href="$back">${th("sched_none")}</a></p>""")
    var left = AI_SONGS_ROWS
    fun row(p: AiSongs.Part, s: AiSongs.Song, where: Boolean): String {
        if (left-- <= 0) return ""
        val why = when (s.why) {
            AiSongs.Why.ID -> th("ai_songs_why_id")
            AiSongs.Why.NAME -> th("ai_songs_why_name")
            AiSongs.Why.SAME_NAME -> th("ai_songs_same_title")
            AiSongs.Why.GUEST -> th("ai_songs_why_guest", h(s.listed))
        }
        return """<li><label class="check"><input type="checkbox" name="s" value="${h(p.id + "|" + s.track.id)}"${if (all && s.why.counted) " checked" else ""}> <b>${h(s.track.title)}</b><br>${h(listOfNotNull(s.track.artistLine.ifBlank { null }, nameOf(p.id, p.name).takeIf { where }).joinToString(" · "))}<br><span class="muted">$why</span></label></li>"""
    }
    for (p in found) {
        val mine = p.found.filter { it.why.counted }
        if (mine.isEmpty()) continue
        body.append("""<div class="card"><h3>${h(nameOf(p.id, p.name))}</h3><p class="muted">${th("ai_songs_share", h(AiSongs.percent(mine.size, p.ids.size, locale)))} · ${thp("ai_songs_of", p.ids.size, mine.size, p.ids.size)}</p><ul>""")
        mine.forEach { body.append(row(p, it, where = false)) }
        body.append("</ul></div>")
    }
    for ((why, name, note) in listOf(Triple(AiSongs.Why.SAME_NAME, "ai_songs_same_title", "ai_songs_same_note"), Triple(AiSongs.Why.GUEST, "ai_songs_guest_title", "ai_songs_guest_note"))) {
        val these = found.flatMap { p -> p.found.filter { it.why == why }.map { p to it } }
        if (these.isEmpty()) continue
        body.append("""<div class="card"><h3>${th(name)}</h3><p class="muted">${th(note)}</p><ul>""")
        these.forEach { (p, s) -> body.append(row(p, s, where = true)) }
        body.append("</ul></div>")
    }
    if (left < 0) body.append("""<p class="muted">…${th("web_and_more", -left)}</p>""")
    body.append("""<div class="actions">""")
    if (service.canRemoveTracks) body.append("""<button name="action" value="remove">${th("ai_review_remove")}</button> <button name="action" value="move" class="secondary">${th("ai_songs_move")}</button> """)
    body.append("""<button name="action" value="notai" class="secondary">${th("ai_songs_not_ai")}</button> <button name="action" value="block" class="secondary">${th("ai_songs_block")}</button></div></form>""")
}

/** GET /tools/aisongs/report: on to the list's own form, with the name in it. Nothing is sent by us. */
internal fun Web.aiSongsReportTo(r: Web.Req) {
    val artist = r.query["artist"]?.trim()?.take(200)?.ifEmpty { null } ?: return redirect(r.ex, "/tools/aisongs")
    redirect(r.ex, AiArtists.reportUrl(artist))
}

private fun Web.aiSongsAction(r: Web.Req, service: MusicProvider, back: String) {
    fun say(text: String, ok: Boolean = true) = redirect(r.ex, "$back&${if (ok) "ok" else "err"}=${q(text)}")
    fun busy() = say(tx("unplayable_step_held"), ok = false)
    /** Shown on the page at once where it is quick; otherwise the page says what is being done. */
    fun waited(run: AiSongsServer.Run?) {
        if (run == null) return busy()
        runBlocking { kotlinx.coroutines.withTimeoutOrNull(unplayableWaitMs) { run.task.job?.join() } }
        redirect(r.ex, back)
    }
    when (r.form["action"]) {
        "look", "again" -> if (AiSongsServer.look(env, service, r.form["playlist"]?.ifEmpty { null }, anew = r.form["action"] == "again") == null) busy() else redirect(r.ex, back)
        "stop" -> { AiSongsServer.stop(env, service); redirect(r.ex, back) }
        "undo" -> waited(AiSongsServer.change(env, service) { onProgress -> AiSongs.undo(env, service, onProgress).let { n -> AiSongsServer.Said(true, tp("ai_songs_undone", n, n)) } })
        "remove", "move", "notai", "block" -> {
            val ticked = r.rawForm.filter { it.first == "s" }.map { it.second }.toSet()
            val look = AiSongs.last(env, service) ?: return say(tx("ai_songs_look_again"), ok = false)
            val songs = look.parts.flatMap { p -> p.found.filter { p.id + "|" + it.track.id in ticked }.map { p to it } }
            if (songs.isEmpty()) return say(tx("web_tick_at_least_one_song"), ok = false)
            val artists = songs.map { AiSongs.artist(it.second) }.distinct()
            when (r.form["action"]) {
                "notai" -> { val names = songs.map { it.second.listed }.distinct(); AiSongs.notAi(env.store, names); say(tx("ai_not_ai_added", names.joinToString(", "))) }
                "block" -> { AiSongs.block(env.store, artists); say(tp("ai_songs_blocked", artists.size, artists.size)) }
                else -> {
                    val move = r.form["action"] == "move"
                    if (r.form["confirmed"] != "1") return send(r.ex, 200, page(tx("ai_songs_title"), aiSongsConfirm(service, songs, move, back)))
                    val to = if (!move) null else r.form["to"]?.ifEmpty { null }?.let { id ->
                        val list = runCatching { runBlocking { AiSongs.targets(env, service) } }.getOrDefault(emptyList()).firstOrNull { it.id == id } ?: return say(tx("ai_songs_no_playlist"), ok = false)
                        AiSongs.Target.Existing(list)
                    } ?: AiSongs.Target.New(r.form["name"].orEmpty().trim().ifEmpty { tx("ai_songs_title") })
                    val picks = songs.groupBy({ it.first.id }, { it.second.track.id }).mapValues { it.value.toSet() }
                    val block = r.form["block"] != null
                    waited(AiSongsServer.change(env, service) { onProgress ->
                        val o = AiSongs.takeOut(env, service, picks, to, onProgress)
                        val blocked = if (block && o.done > 0) AiSongs.block(env.store, artists).size else 0
                        AiSongsServer.Said(o.left == 0, AiSongsServer.words(o, blocked))
                    })
                }
            }
        }
        else -> redirect(r.ex, back)
    }
}

/** Before the ticked songs leave their playlists: which, from where, and where they go. */
private fun Web.aiSongsConfirm(service: MusicProvider, songs: List<Pair<AiSongs.Part, AiSongs.Song>>, move: Boolean, back: String): String = buildString {
    val n = songs.map { it.second.track.id }.distinct().size
    append("""<form method="post" action="/tools/aisongs" class="card"><h3>${thp(if (move) "ai_songs_move_title" else "ai_songs_remove_title", n, n)}</h3>""")
    append("""<input type="hidden" name="service" value="${h(service.id)}"><input type="hidden" name="action" value="${if (move) "move" else "remove"}"><input type="hidden" name="confirmed" value="1">""")
    songs.forEach { (p, s) -> append("""<input type="hidden" name="s" value="${h(p.id + "|" + s.track.id)}">""") }
    if (move) {
        val lists = runCatching { runBlocking { AiSongs.targets(env, service) } }.getOrDefault(emptyList())
        append("""<label>${th("editor_playlist")} <select name="to">""")
        if (service.canCreatePlaylists) append("""<option value="">${th("editor_new_playlist")}</option>""")
        lists.forEach { append("""<option value="${h(it.id)}">${h(nameOf(it.id, it.name))}</option>""") }
        append("</select></label>")
        if (service.canCreatePlaylists) append("""<label>${th("editor_new_playlist_name")} <input type="text" name="name" value="${th("ai_songs_title")}" maxlength="150"></label>""")
    }
    append("<p>${th("ai_songs_where", h(service.displayName), h(songs.map { nameOf(it.first.id, it.first.name) }.distinct().joinToString(", ")))}</p><ul>")
    songs.distinctBy { it.second.track.id }.take(50).forEach { append("<li>${h(it.second.track.artistLine)} – ${h(it.second.track.title)}</li>") }
    append("</ul>")
    if (n > 50) append("""<p class="muted">…${th("web_and_more", n - 50)}</p>""")
    append("""<p class="muted">${th("ai_songs_undo_note")}</p><label class="check"><input type="checkbox" name="block"> ${th("ai_songs_block_too")}</label>""")
    append("""<div class="actions"><button${if (move) "" else """ class="danger""""}>${th(if (move) "ai_songs_move" else "ai_review_remove")}</button> <a class="button secondary" href="${h(back)}">${th("cancel")}</a></div></form>""")
}

// ---------------------------------------------------------------- the API

private const val AI_SONGS_BODY = "Send JSON: {\"songs\": [{\"playlist\", \"id\"}] or \"all\": true, \"to\"?: a playlist, or \"newPlaylist\"?: a name}."

internal fun Web.aiSongsJson(service: MusicProvider): JsonObject = buildJsonObject {
    val run = AiSongsServer.running(env, service)
    val look = AiSongs.last(env, service)?.takeIf { it.at > 0 }
    val notAi = env.store.data.settings.aiNotAi.toSet()
    put("service", service.id)
    put("running", run != null)
    run?.let { put("task", it.task.id); it.step?.let { s -> put("reading", buildJsonObject { put("playlist", s.name); put("done", s.done); put("total", s.total) }) } }
    put("list", buildJsonObject { put("artists", AiArtists.current.size); put("updated", AiArtists.current.updated); put("url", AiArtists.SOURCES_URL) })
    put("result", if (look == null) JsonNull else buildJsonObject {
        val counted = look.counted(notAi); val songs = look.songs
        put("at", look.at); put("complete", look.ended > 0); put("playlist", look.playlist?.let { JsonPrimitive(it) } ?: JsonNull)
        put("playlistsRead", look.parts.size); put("playlistsTotal", look.lists)
        put("songs", songs); put("listed", counted)
        put("percentAtLeast", if (songs == 0) 0.0 else Math.floor(counted * 1_000_000.0 / songs) / 10_000.0)
        put("notRead", JsonArray(look.notRead.map { JsonPrimitive(it.name) }))
        if (look.stopped.isNotEmpty()) put("stopped", look.stopped)
        put("playlists", JsonArray(look.parts.map { p ->
            buildJsonObject {
                val found = p.found.filter { AiArtists.key(it.listed) !in notAi }
                put("id", p.id); put("name", p.name); put("songs", p.ids.size); put("listed", found.count { it.why.counted })
                put("found", JsonArray(found.map { s ->
                    buildJsonObject {
                        put("track", trackRef(s.track)); put("artist", s.listed); put("counted", s.why.counted)
                        put("why", when (s.why) { AiSongs.Why.ID -> "artist_id"; AiSongs.Why.NAME -> "artist_name"; AiSongs.Why.SAME_NAME -> "same_name"; AiSongs.Why.GUEST -> "featuring" })
                    }
                }))
            }
        }))
        look.change?.let { put("undo", buildJsonObject { put("at", it.at); put("songs", it.songs); if (it.toName.isNotEmpty()) put("movedTo", it.toName) }) }
    })
}

/** /services/{service}/ai-songs: the last look, a new one, its stop, and what is done to the songs found. */
internal fun Web.apiAiSongs(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest == listOf("ai-songs", "not-ai") && method == "POST") {
        val b = body(); val artist = b?.text("artist")?.trim()?.ifEmpty { null } ?: return true.also { error(400, "Send JSON: {\"artist\": \"name\", \"ai\"?: true to take it back}.") }
        if (b.flag("ai") == true) AiSongs.aiAfterAll(env.store, listOf(artist)) else AiSongs.notAi(env.store, listOf(artist))
        json(200, buildJsonObject { put("notAi", JsonArray(env.store.data.settings.aiNotAi.map { JsonPrimitive(it) })) })
        return true
    }
    if (rest.size !in 3..4 || rest[0] != "services" || rest[2] != "ai-songs") return false
    val what = rest.getOrNull(3)
    if (what == null && method !in setOf("GET", "POST") || what != null && (method != "POST" || what !in setOf("stop", "remove", "undo"))) return false
    val service = readable().firstOrNull { it.id == rest[1] } ?: return true.also { error(404, "No connected service with that id: see GET /api/v1/services.") }
    fun fail(e: Throwable) = error(502, e.message ?: e.javaClass.simpleName)
    fun lists(): List<Playlist> = runBlocking { AiSongs.targets(env, service) }
    fun find(name: String, all: List<Playlist>) = all.firstOrNull { it.id == name } ?: all.singleOrNull { it.name.equals(name, ignoreCase = true) }
    when (what) {
        null -> if (method == "GET") json(200, aiSongsJson(service)) else {
            val b = body()
            val playlist = b?.text("playlist")?.trim()?.ifEmpty { null }?.let { n ->
                val all = runCatching { lists() }.getOrElse { return true.also { _ -> fail(it) } }
                (find(n, all) ?: return true.also { error(404, "No playlist of yours with that id or name on ${service.id}.") }).id
            }
            val run = AiSongsServer.look(env, service, playlist, anew = b?.flag("again") == true) ?: return true.also { error(409, "Something is already running on that service: see GET /services/${service.id}/ai-songs.") }
            json(202, buildJsonObject { put("task", run.task.id) })
        }
        "stop" -> if (AiSongsServer.stop(env, service)) json(200, buildJsonObject { put("stopped", true) }) else error(409, "No look is running on that service.")
        "undo", "remove" -> {
            val b = if (what == "remove") body() ?: return true.also { error(400, AI_SONGS_BODY) } else null
            val look = AiSongs.last(env, service) ?: return true.also { error(409, "Nothing was looked at yet: POST /services/${service.id}/ai-songs first.") }
            var picks = emptyMap<String, Set<String>>(); var to: AiSongs.Target? = null
            if (b != null) {
                val notAi = env.store.data.settings.aiNotAi.toSet()
                picks = if (b.flag("all") == true) look.found(notAi).associate { p -> p.id to p.found.filter { it.why.counted }.map { it.track.id }.toSet() }
                    else (b["songs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { s -> (s.text("playlist") ?: return@mapNotNull null) to (s.text("id") ?: return@mapNotNull null) }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
                if (picks.values.sumOf { it.size } == 0) return true.also { error(400, AI_SONGS_BODY) }
                to = b.text("to")?.trim()?.ifEmpty { null }?.let { n ->
                    val all = runCatching { lists() }.getOrElse { return true.also { _ -> fail(it) } }
                    AiSongs.Target.Existing(find(n, all) ?: return true.also { error(404, "No playlist of yours with that id or name on ${service.id}.") })
                } ?: b.text("newPlaylist")?.trim()?.ifEmpty { null }?.let { AiSongs.Target.New(it) }
            }
            var out: JsonObject? = null
            var why: Throwable? = null
            val run = AiSongsServer.change(env, service) { onProgress ->
                try {
                    if (b == null) AiSongs.undo(env, service, onProgress).let { n -> out = buildJsonObject { put("back", n) }; AiSongsServer.Said(true, tp("ai_songs_undone", n, n)) }
                    else AiSongs.takeOut(env, service, picks, to, onProgress).let { o ->
                        out = buildJsonObject { put("removed", o.done); put("left", o.left); o.to?.let { put("to", buildJsonObject { put("id", it.id); put("name", it.name); put("added", o.added) }) }; o.why?.let { put("why", it.message ?: it.javaClass.simpleName) } }
                        AiSongsServer.Said(o.left == 0, AiSongsServer.words(o, 0))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { why = e; throw e }
            } ?: return true.also { error(409, "Something is already running on that service: see GET /services/${service.id}/ai-songs.") }
            runBlocking { run.task.job?.join() }
            out?.let { json(200, it) } ?: fail(why ?: IllegalStateException(run.task.error ?: "stopped"))
        }
    }
    return true
}

/** Their lines in the API's description. */
internal val AI_SONGS_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/services/{service}/ai-songs", "Tools", "AI-made songs: the last look at your playlists and liked songs there, for artists on a public community list of AI-made music (list: artists, updated, url). It recognises artists, never a song by its sound: percentAtLeast is a minimum, and the list can be wrong. result: songs, listed (each song once), and playlists with found: track, artist (the list's name), why (artist_id, artist_name; not counted: same_name, a one-word name often somebody else's, and featuring, not the main artist). running while one is at work; complete false: stopped, POST goes on."),
    ApiDocs.Call("POST", "/services/{service}/ai-songs", "Tools", "Look now (a background task: GET /tasks/{task}), at one playlist (its id or name) or at all of them; it only reads. One that was stopped goes on where it was, unless again is true.", body = "{\"playlist\"?, \"again\"?}"),
    ApiDocs.Call("POST", "/services/{service}/ai-songs/stop", "Tools", "Stop the look that runs; what was read stays."),
    ApiDocs.Call("POST", "/services/{service}/ai-songs/remove", "Tools", "Take songs the last look found out of their playlists: songs, or all (those counted). With to (a playlist of yours, its id or name) or newPlaylist (a name) they are moved: a song that does not get there stays where it was. Can be undone. To keep syncs from adding them again: POST /blocklist.", body = "{\"songs\": [{\"playlist\", \"id\"}] or \"all\": true, \"to\"? or \"newPlaylist\"?}"),
    ApiDocs.Call("POST", "/services/{service}/ai-songs/undo", "Tools", "Undo the last removal or move: the songs go back where they were. A playlist made for them stays, empty."),
    ApiDocs.Call("POST", "/ai-songs/not-ai", "Tools", "An artist of the list that is not AI: no longer shown nor skipped by syncs, on any service; ai true takes it back.", body = "{\"artist\", \"ai\"?: true}"),
)
