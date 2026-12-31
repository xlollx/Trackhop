package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.RunCopies
import com.xlollx.songport.sync.SongSet
import com.xlollx.songport.sync.TimeMachine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The playlist time machine (the app's Tools › Playlist time machine, [TimeMachine]): how a playlist
 * was at earlier dates, what came and went, and the way back. The page, the API and the CLI
 * (trackhop timemachine).
 */
internal object TimeMachineServer {
    const val TITLE = "Playlist time machine"

    /** A playlist of the list, by its service and id; [provider] is null when the service is no longer here. */
    class Asked(val head: PlaylistHistory.Head, val provider: MusicProvider?)

    fun asked(env: ServerEnv, service: String, playlist: String): Asked? =
        (PlaylistHistory.head(env, service, playlist)
            // The versions are off, or had no room for it: the copies made before its syncs are there.
            ?: RunCopies.head(env, service, playlist)?.let { PlaylistHistory.Head(service, playlist, it.name, it.service, emptyList()) })
            ?.let { Asked(it, Providers.byId(service)) }

    fun moments(env: ServerEnv, a: Asked): List<TimeMachine.Moment> =
        a.provider?.let { TimeMachine.moments(env, it, a.head.playlistId, a.head.name) }.orEmpty()

    fun moment(env: ServerEnv, a: Asked, id: String): TimeMachine.Moment? =
        a.provider?.let { TimeMachine.moment(env, it, a.head.playlistId, a.head.name, id) }

    /** What going back to [moment] would do; throws with the service's words when it cannot be asked. */
    fun plan(env: ServerEnv, a: Asked, moment: TimeMachine.Moment): TimeMachine.Plan {
        val p = a.provider ?: throw IllegalStateException(tx("web_is_not_one_of_the_services", a.head.service))
        if (p.requiresAuth && !p.isConnected(env)) throw IllegalStateException(env.text("error_not_connected", p.label(env)))
        return runBlocking { TimeMachine.plan(env, p, a.head.playlistId, a.head.name, moment) }
    }

    /** Null when one is already running. [pause]: the syncs with a schedule that would undo it are turned off first. */
    fun start(env: ServerEnv, a: Asked, plan: TimeMachine.Plan, how: TimeMachine.How, pause: Boolean = false): Tasks.Task? {
        val p = a.provider ?: throw IllegalStateException(tx("web_no_such_service"))
        return Tasks.startOnce(TITLE, "/tools/timemachine", { env.log("history", it) }, env.owner, env.marks) { t ->
            val r = TimeMachine.restore(env, p, plan, how, pause) { x -> t.progress = "${x.done}/${x.total}" }
            """<div class="card ${if (r.failed.isEmpty()) "ok" else "err"}">${h(env.text("time_machine_done", r.name, r.added, r.removed))}""" +
                (if (r.paused.isEmpty()) "" else "<br>" + h(env.text("undo_paused", r.paused.joinToString(", ")))) +
                (if (r.failed.isEmpty()) "" else "<br>" + h(env.text("time_machine_failed", r.failed.joinToString(", ")))) + "</div>"
        }
    }

    fun from(env: ServerEnv, m: TimeMachine.Moment): String = env.text("time_machine_from_" + m.from.name.lowercase())
}

internal fun Web.timeMachinePage(r: Web.Req) {
    val home = "/tools/timemachine"
    if (r.method == "POST" && r.form["action"] == "keep") {
        r.form["days"]?.toIntOrNull()?.takeIf { it in PlaylistHistory.DAY_CHOICES }?.let { PlaylistHistory.setDays(env, it) }
        return redirect(r.ex, "$home?ok=${q(tx("web_lidarr_saved"))}")
    }
    val params = if (r.method == "POST") r.form else r.query
    // Opened from a run's card: as it was just before that run (RunUndoWeb.kt).
    params["run"]?.let { return undoRunPage(r, it) }
    val service = params["service"]
    if (service == null) return timeMachineList(r)
    val a = TimeMachineServer.asked(env, service, params["playlist"].orEmpty()) ?: return send(r.ex, 404, errorPage(404))
    val here = "$home?service=${q(service)}&playlist=${q(a.head.playlistId)}"
    if (r.method == "POST" && r.form["action"] == "forget") {
        PlaylistHistory.delete(env, service, a.head.playlistId)
        return redirect(r.ex, "$home?ok=${q(tx("web_deleted_2"))}")
    }
    val moments = TimeMachineServer.moments(env, a)
    fun room(head: PlaylistHistory.Head) = if (PlaylistHistory.cutShort(env, head)) """<div class="card">${h(env.text("time_machine_since", Html.date(head.versions.first().at)))}</div>""" else ""
    val moment = params["moment"]?.let { id -> moments.firstOrNull { it.id == id } ?: TimeMachineServer.moment(env, a, id) ?: return send(r.ex, 404, errorPage(404)) }
    if (moment == null) {
        val body = StringBuilder(notice(r))
        body.append("""<p class="muted">${h(a.provider?.label(env) ?: a.head.service)}</p>${room(a.head)}<div class="card"><ul>""")
        moments.forEach { m ->
            body.append("""<li><a href="${h("$here&moment=${q(m.id)}")}"><b>${h(Html.date(m.at))}</b></a> · ${h(env.text("time_machine_songs", m.count))}""")
            if (m.came + m.went > 0) body.append(" · ${h(env.text("time_machine_change", m.came, m.went))}")
            body.append("""<br><span class="muted">${h(TimeMachineServer.from(env, m))}</span></li>""")
        }
        body.append("</ul></div>")
        body.append("""<p>${Html.postButton(home, env.text("time_machine_forget"), "link", mapOf("action" to "forget", "service" to service, "playlist" to a.head.playlistId), confirm = env.text("time_machine_forget") + "?")}</p>""")
        body.append("""<p><a href="$home">${h(env.text("time_machine_title"))}</a></p>""")
        return send(r.ex, 200, page(a.head.name, body.toString()))
    }
    val back = "$here&moment=${q(moment.id)}"
    if (r.method == "POST") {
        val how = runCatching { TimeMachine.How.valueOf(r.form["how"].orEmpty()) }.getOrNull() ?: return redirect(r.ex, back)
        val plan = runCatching { TimeMachineServer.plan(env, a, moment) }.getOrElse { return redirect(r.ex, "$back&err=${q(it.message ?: tx("web_error"))}") }
        if (how !in plan.ways) return redirect(r.ex, "$back&err=${q(plan.problem ?: env.text("time_machine_cannot"))}")
        // The page said how many songs would go: no others go without being shown.
        if (how == TimeMachine.How.EXACT && r.form["seen"] != plan.shown) return redirect(r.ex, "$back&err=${q(env.text("time_machine_changed"))}")
        val task = TimeMachineServer.start(env, a, plan, how) ?: return redirect(r.ex, "$back&err=${q(tx("web_a_restore_is_already_running"))}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    // Against another version, or (as it opens) against the playlist as it is now: the one request made here.
    val other = params["with"]?.let { id -> moments.firstOrNull { it.id == id } }
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${h(a.head.name)} · ${h(env.text("time_machine_songs", moment.count))} · ${h(TimeMachineServer.from(env, moment))}</p>""")
    val opts = """<option value="">${h(env.text("time_machine_now"))}</option>""" + moments.filter { it !== moment }.joinToString("") { """<option value="${h(it.id)}"${if (it === other) " selected" else ""}>${h(Html.date(it.at))}</option>""" }
    body.append("""<form method="get" action="$home" class="card row"><input type="hidden" name="service" value="${h(service)}"><input type="hidden" name="playlist" value="${h(a.head.playlistId)}"><input type="hidden" name="moment" value="${h(moment.id)}"><label for="with">${h(env.text("time_machine_compare"))}</label> <select id="with" name="with">$opts</select> <button class="secondary">${h(env.text("preview"))}</button></form>""")
    val plan = if (other != null) null else runCatching { TimeMachineServer.plan(env, a, moment) }.getOrElse { e -> body.append("""<div class="card err">${h(e.message ?: tx("web_error"))}</div>"""); null }
    val d = when {
        other != null -> SongSet.difference(moment.tracks, other.tracks)
        plan != null && !plan.gone && plan.problem == null -> SongSet.Difference(plan.extra, plan.missing)
        else -> null
    }
    fun songs(title: String, list: List<Track>, open: Boolean) {
        if (list.isEmpty()) return
        body.append("""<details class="card"${if (open) " open" else ""}><summary>${h(title)}</summary><ul>""")
        list.take(500).forEach { body.append("<li>${h(it.artistLine)} – ${h(it.title)}</li>") }
        body.append("</ul>${if (list.size > 500) "<p class=\"muted\">+${list.size - 500}</p>" else ""}</details>")
    }
    if (d != null) {
        if (d.none) body.append("""<div class="card">${h(env.text("time_machine_same"))}</div>""")
        songs(env.text("time_machine_left", d.went.size), d.went, true)
        songs(env.text("time_machine_came", d.came.size), d.came, true)
    }
    if (plan != null) {
        if (plan.gone) body.append("""<div class="card">${h(env.text("time_machine_gone", a.provider?.label(env) ?: a.head.service))}</div>""")
        plan.problem?.let { body.append("""<div class="card err">${h(it)}</div>""") }
        if (plan.problem == null) plan.holes?.let { body.append("""<p class="warn">${h(it)}</p>""") }
        if (plan.others.isNotEmpty() && TimeMachine.How.EXACT in plan.ways) {
            body.append("""<div class="card">${h(env.text("time_machine_others", plan.others.joinToString(", ")))}</div>""")
        }
        if (plan.undoneBy.isNotEmpty() && (TimeMachine.How.MISSING in plan.ways || TimeMachine.How.EXACT in plan.ways)) {
            body.append("""<div class="card err">${h(env.text("time_machine_undone", plan.undoneBy.joinToString(", ")))}</div>""")
        }
        for (how in TimeMachine.How.entries.filter { it in plan.ways }) {
            val key = "time_machine_" + how.name.lowercase()
            val note = if (how == TimeMachine.How.EXACT) env.text(if (plan.kept) "time_machine_exact_note" else "time_machine_exact_note_off", plan.extra.size) else env.text(key + "_note")
            val fields = mapOf("service" to service, "playlist" to a.head.playlistId, "moment" to moment.id, "how" to how.name, "seen" to plan.shown)
            body.append("""<div class="card row"><span class="muted">${h(note)}</span>${Html.postButton(home, env.text(key), if (how == TimeMachine.How.EXACT) "secondary" else "", fields, confirm = "${env.text(key)}? $note")}</div>""")
        }
    }
    songs(env.text("time_machine_songs", moment.count), moment.tracks, false)
    body.append("""<p><a href="${h(here)}">${h(a.head.name)}</a></p>""")
    send(r.ex, 200, page(Html.date(moment.at), body.toString()))
}

private fun Web.timeMachineList(r: Web.Req) {
    val days = PlaylistHistory.days(env)
    val all = PlaylistHistory.all(env)
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${h(env.text("time_machine_about"))}</p>""")
    PlaylistHistory.full(env).takeIf { it.full }?.let {
        body.append("""<div class="card">${h(env.text("time_machine_full", "${it.bytes / (1024 * 1024)} MB", it.cut.size, it.refused.size))}</div>""")
    }
    if (all.isEmpty()) body.append("""<div class="card">${h(env.text("time_machine_empty"))}</div>""")
    else {
        body.append("""<div class="card"><ul>""")
        all.forEach { head ->
            body.append("""<li><a href="/tools/timemachine?service=${q(head.provider)}&amp;playlist=${q(head.playlistId)}"><b>${h(head.name)}</b></a> <span class="muted">· ${h(Providers.byId(head.provider)?.label(env) ?: head.service)}<br>${h(env.text("time_machine_versions", head.versions.size, Html.date(head.newest?.at ?: 0)))}</span></li>""")
        }
        body.append("</ul></div>")
    }
    val opts = (PlaylistHistory.DAY_CHOICES + days).distinct().sorted().joinToString("") { n -> """<option value="$n"${if (n == days) " selected" else ""}>${h(if (n == 0) env.text("time_machine_keep_off") else env.text("web_stats_days", n))}</option>""" }
    val used = "%.1f MB".format(java.util.Locale.ROOT, PlaylistHistory.bytes(env) / 1e6)
    body.append("""<form method="post" action="/tools/timemachine" class="card"><input type="hidden" name="action" value="keep"><label for="days">${h(env.text("time_machine_keep"))}</label><select id="days" name="days">$opts</select><p class="muted">${h(env.text("time_machine_keep_note", used))}</p><p><button class="secondary">${h(env.text("save"))}</button></p></form>""")
    send(r.ex, 200, page(env.text("time_machine_title"), body.toString()))
}

/**
 * GET/PATCH /timemachine, GET/DELETE /timemachine/{service}/{playlist}, GET .../{version},
 * POST .../{version}/restore. False for any other call.
 */
internal fun Web.apiTimeMachine(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit, granted: Set<String>? = null): Boolean {
    if (rest.firstOrNull() != "timemachine") return false
    fun all() = buildJsonObject {
        put("days", PlaylistHistory.days(env)); put("bytes", PlaylistHistory.bytes(env))
        // Not everything fits: whose older versions were dropped, and who is not followed at all.
        PlaylistHistory.full(env).let { room ->
            put("room", room.bytes); put("shortened", JsonArray(room.cut.map(::JsonPrimitive))); put("notFollowed", JsonArray(room.refused.map(::JsonPrimitive)))
        }
        put("playlists", JsonArray(PlaylistHistory.all(env).map { p ->
            buildJsonObject {
                put("service", p.provider); put("serviceName", p.service); put("playlist", p.playlistId); put("name", p.name)
                put("versions", p.versions.size); put("tracks", p.newest?.count ?: 0); put("changed", p.newest?.at ?: 0); put("since", p.versions.first().at)
            }
        }))
    }
    if (rest.size == 1) {
        when (method) {
            "GET" -> json(200, all())
            "PATCH", "PUT" -> {
                val n = body()?.number("days")?.takeIf { it in PlaylistHistory.DAY_CHOICES }
                    ?: return true.also { error(400, "Send JSON: {\"days\": ${PlaylistHistory.DAY_CHOICES.joinToString(" | ")}} (0: off, and the versions kept are deleted).") }
                PlaylistHistory.setDays(env, n)
                json(200, all())
            }
            else -> error(405, "GET or PATCH.")
        }
        return true
    }
    val a = TimeMachineServer.asked(env, rest[1], rest.getOrNull(2).orEmpty()) ?: return true.also { error(404, "No versions of that playlist: see GET /api/v1/timemachine.") }
    if (rest.size == 3 && method == "DELETE") {
        PlaylistHistory.delete(env, a.head.provider, a.head.playlistId)
        json(200, buildJsonObject { put("deleted", a.head.playlistId) })
        return true
    }
    val moments = TimeMachineServer.moments(env, a)
    fun line(m: TimeMachine.Moment) = buildJsonObject {
        put("id", m.id); put("at", m.at); put("from", m.from.name.lowercase()); put("tracks", m.count); put("came", m.came); put("left", m.went)
        if (m.account.isNotEmpty()) put("account", m.account)
        if (m.unread > 0) put("unread", m.unread)
        if (m.unsure) put("unsure", true)
    }
    if (rest.size == 3 && method == "GET") {
        json(200, buildJsonObject {
            put("service", a.head.provider); put("playlist", a.head.playlistId); put("name", a.head.name)
            put("versions", JsonArray(moments.map(::line)))
        })
        return true
    }
    val m = moments.firstOrNull { it.id == rest.getOrNull(3) } ?: TimeMachineServer.moment(env, a, rest.getOrNull(3).orEmpty()) ?: return true.also { error(404, "No version with that id: see GET /api/v1/timemachine/{service}/{playlist}.") }
    when {
        rest.size == 4 && method == "GET" -> {
            // with=<version>: the two compared, nothing asked. with=now: the service is read once, and says what each way back would do.
            val with = query["with"]
            val other = if (with == null || with == "now") null else moments.firstOrNull { it.id == with } ?: return true.also { error(404, "No version with the id $with.") }
            val plan = if (with != "now") null else runCatching { TimeMachineServer.plan(env, a, m) }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
            val d = other?.let { SongSet.difference(m.tracks, it.tracks) }
            json(200, buildJsonObject {
                line(m).forEach { (k, v) -> put(k, v) }
                put("songs", JsonArray(m.tracks.map { trackRef(it) }))
                if (d != null) { put("leftSince", JsonArray(d.went.map { trackRef(it) })); put("cameSince", JsonArray(d.came.map { trackRef(it) })) }
                if (plan != null) {
                    put("leftSince", JsonArray(plan.missing.map { trackRef(it) })); put("cameSince", JsonArray(plan.extra.map { trackRef(it) }))
                    put("ways", buildJsonArray { plan.ways.forEach { add(JsonPrimitive(it.name.lowercase())) } })
                    put("undoneBy", buildJsonArray { plan.undoneBy.forEach { add(JsonPrimitive(it)) } })
                    put("alsoUsedBy", buildJsonArray { plan.others.forEach { add(JsonPrimitive(it)) } })
                    put("nextRuns", nextRuns(a.head.provider, a.head.playlistId, plan.missing.isNotEmpty()))
                    put("gone", plan.gone); put("seen", plan.shown)
                    plan.problem?.let { put("problem", it) }
                    plan.holes?.let { put("incomplete", it) }
                }
            })
        }
        rest.size == 5 && rest[4] == "restore" && method == "POST" -> {
            val b = body()
            val how = runCatching { TimeMachine.How.valueOf(b?.text("how").orEmpty().uppercase()) }.getOrNull()
                ?: return true.also { error(400, "Send JSON: {\"how\": \"missing\" | \"copy\" | \"exact\"}.") }
            val pause = (b?.get("pause") as? JsonPrimitive)?.booleanOrNull == true
            // Turning syncs off is managing them, whichever call does it.
            if (pause && !Scopes.full(granted) && Scopes.SYNCS_MANAGE !in granted.orEmpty())
                return true.also { error(403, "Not allowed with this token or assistant: \"pause\" turns syncs off, which needs the \"${Scopes.SYNCS_MANAGE}\" permission too. Nothing was changed. Without \"pause\" the playlist can be put back all the same.") }
            val plan = runCatching { TimeMachineServer.plan(env, a, m) }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
            if (how !in plan.ways && plan.problem != null) return true.also { error(409, plan.problem.orEmpty()) }
            if (how == TimeMachine.How.EXACT && how !in plan.ways && plan.holes != null) return true.also { error(409, plan.holes.orEmpty()) }
            if (how !in plan.ways) return true.also { error(409, "Nothing to do that way now. Possible: ${plan.ways.joinToString(", ") { it.name.lowercase() }.ifEmpty { "none" }}.") }
            val seen = b?.text("seen")
            // It takes songs out: whoever asks has to have seen which. The answer has them, and what to send.
            if (how == TimeMachine.How.EXACT && seen.isNullOrEmpty()) return true.also {
                json(409, buildJsonObject {
                    put("error", "Nothing was changed. \"exact\" takes out the songs in cameSince and puts back those in leftSince: look at them, then send it again with \"seen\", as in \"send\" (trackhop timemachine restore … exact --seen ${plan.shown}).")
                    put("leftSince", JsonArray(plan.missing.map { trackRef(it) })); put("cameSince", JsonArray(plan.extra.map { trackRef(it) }))
                    put("nextRuns", nextRuns(a.head.provider, a.head.playlistId, plan.missing.isNotEmpty()))
                    put("send", buildJsonObject { put("how", "exact"); put("seen", plan.shown); if (pause) put("pause", true) })
                })
            }
            if (how == TimeMachine.How.EXACT && seen != plan.shown) return true.also { error(409, "The playlist changed since then: read it again with GET ...?with=now.") }
            val paused = if (pause) a.provider?.let { TimeMachine.toPause(env, it, plan, how) }.orEmpty().map { it.name }.distinct() else emptyList()
            val task = TimeMachineServer.start(env, a, plan, how, pause) ?: return true.also { error(409, "A restore is already running.") }
            json(202, buildJsonObject { put("task", task.id); put("undoneBy", buildJsonArray { plan.undoneBy.forEach { add(JsonPrimitive(it)) } }); put("paused", buildJsonArray { paused.forEach { add(JsonPrimitive(it)) } }) })
        }
        else -> error(405, "GET, or POST .../restore.")
    }
    return true
}
