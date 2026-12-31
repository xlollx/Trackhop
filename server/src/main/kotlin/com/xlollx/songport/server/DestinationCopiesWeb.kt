package com.xlollx.songport.server

import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.DestinationCopies
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * Copies before big syncs (the app's Tools › Backup section, [DestinationCopies]): the destination's
 * playlists and library saved before a sync that changes much of it. Listed, compared with the
 * service as it is now, and restored (only additions: missing songs back, playlists made again as
 * private copies; nothing removed), or deleted. The page, the API and the CLI (trackhop copies).
 */
internal object DestinationCopiesServer {
    const val TITLE = "Restore a copy"

    fun summaryJson(s: DestinationCopies.Summary): JsonObject = buildJsonObject {
        put("id", s.id); put("service", s.provider); put("serviceName", s.service); put("takenAt", s.takenAt)
        put("reason", s.reason); put("lists", s.lists); put("tracks", s.tracks)
        put("unread", buildJsonArray { s.unread.forEach { add(JsonPrimitive(it)) } })
    }

    fun itemJson(i: DestinationCopies.Item): JsonObject = buildJsonObject {
        put("id", i.id); put("name", i.name); put("action", i.action.name.lowercase()); put("tracks", i.count)
        if (i.action == DestinationCopies.Action.COPY) put("newName", i.newName)
    }

    /** The copy and what restoring it would do now; null when there is no such copy. */
    fun preview(env: ServerEnv, id: String): Pair<DestinationCopies.Copy, List<DestinationCopies.Item>>? {
        val copy = DestinationCopies.load(env, id) ?: return null
        val provider = Providers.byId(copy.summary.provider) ?: throw IllegalStateException(tx("web_is_not_one_of_the_services", copy.summary.service))
        if (!provider.isConnected(env)) throw IllegalStateException(tx("web_is_not_connected_connect_it_again", copy.summary.service))
        return copy to runBlocking { DestinationCopies.preview(env, provider, copy) }
    }

    /** Restores [chosen] (all that has something to put back when null) as a background task. */
    fun start(env: ServerEnv, copy: DestinationCopies.Copy, items: List<DestinationCopies.Item>, chosen: Set<String>?): Tasks.Task {
        val provider = Providers.byId(copy.summary.provider) ?: throw IllegalStateException(tx("web_no_such_service"))
        val ids = chosen ?: items.filter { it.action != DestinationCopies.Action.SAME }.map { it.id }.toSet()
        return Tasks.start(TITLE, "/tools/copies", { env.log("copies", it) }, env.owner, env.marks) { t ->
            val r = DestinationCopies.restore(env, provider, copy, items, ids) { p -> t.progress = "${p.label ?: ""} ${p.done}/${p.total}".trim() }
            """<div class="card ${if (r.failed.isEmpty()) "ok" else "err"}">${h(env.text("dest_restore_done", r.lists, r.tracks))}""" +
                (if (r.failed.isNotEmpty()) """<br>${h(env.text("dest_restore_some_failed", r.failed.joinToString(", ")))}""" else "") + "</div>"
        }
    }

    fun line(env: ServerEnv, i: DestinationCopies.Item): String = when (i.action) {
        DestinationCopies.Action.ADD_MISSING -> env.text("dest_restore_add", i.name, i.count)
        DestinationCopies.Action.RECREATE -> env.text("dest_restore_recreate", i.name, i.count)
        DestinationCopies.Action.COPY -> env.text("dest_restore_copy", i.name, i.newName, i.count)
        DestinationCopies.Action.SAME -> i.name
    }
}

internal fun Web.destinationCopiesPage(r: Web.Req, rest: List<String>) {
    val id = rest.firstOrNull()
    if (id == null) {
        if (r.method == "POST") {
            val n = r.form["keep"]?.toIntOrNull()?.takeIf { it in DestinationCopies.KEEP_CHOICES } ?: return redirect(r.ex, "/tools/copies")
            DestinationCopies.setKeep(env, n)
            return redirect(r.ex, "/tools/copies?ok=${q(tx("web_lidarr_saved"))}")
        }
        val keep = DestinationCopies.keep(env)
        val copies = DestinationCopies.list(env)
        val body = StringBuilder(notice(r))
        val opts = DestinationCopies.KEEP_CHOICES.joinToString("") { n -> """<option value="$n"${if (n == keep) " selected" else ""}>${if (n == 0) h(env.text("dest_copies_off")) else n}</option>""" }
        body.append("""<form method="post" action="/tools/copies" class="card wt-form"><label for="keep">${h(env.text("dest_copies_keep"))}</label><select id="keep" name="keep">$opts</select><p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
        if (keep > 0) body.append("""<p class="muted wt-foot">${h(env.text("dest_copies_runs", keep))}</p>""")
        if (copies.isEmpty()) body.append("""<div class="wt-none"><span class="ei">${PhoneLook.icon("folder")}</span><p>${h(env.text("dest_copies_none"))}</p></div>""")
        copies.forEach { c ->
            body.append("""<div class="card wt-t1"><h2 class="wt-t">${h(c.service)}</h2><small>${h(Html.date(c.takenAt))}</small><p>${h(env.text("dest_copy_row_desc", c.reason, c.lists, c.tracks))}</p><div class="wt-do">""")
            body.append("""${Html.postButton("/tools/copies/${q(c.id)}", env.text("dest_restore_delete"), "secondary", fields = mapOf("action" to "delete"), confirm = env.text("dest_restore_delete") + "?")}<a class="button" href="/tools/copies/${q(c.id)}">${h(env.text("dest_restore_action"))}…</a></div></div>""")
        }
        body.append(ToolLook.about(h(env.text("dest_copies_desc", DestinationCopies.BIG_CHANGES))))
        return send(r.ex, 200, page(env.text("dest_copies_section"), ToolLook.look(body.toString())))
    }
    if (r.method == "POST") {
        if (r.form["action"] == "delete") {
            DestinationCopies.delete(env, id)
            return redirect(r.ex, "/tools/copies?ok=${q(tx("web_deleted_2"))}")
        }
        if (Tasks.running(DestinationCopiesServer.TITLE)) return redirect(r.ex, "/tools/copies/${q(id)}?err=${q(tx("web_a_restore_is_already_running"))}")
        val (copy, items) = runCatching { DestinationCopiesServer.preview(env, id) }.getOrElse { return redirect(r.ex, "/tools/copies?err=${q(it.message ?: tx("web_error"))}") }
            ?: return redirect(r.ex, "/tools/copies?err=${q(tx("web_no_such_copy"))}")
        val chosen = r.rawForm.filter { it.first == "list" }.map { it.second }.toSet()
        if (chosen.isEmpty()) return redirect(r.ex, "/tools/copies/${q(id)}?err=${q(tx("web_tick_at_least_one_list"))}")
        val task = DestinationCopiesServer.start(env, copy, items, chosen)
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val (copy, items) = runCatching { DestinationCopiesServer.preview(env, id) }.getOrElse { return redirect(r.ex, "/tools/copies?err=${q(it.message ?: tx("web_error"))}") }
        ?: return send(r.ex, 404, errorPage(404))
    val s = copy.summary
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${h(env.text("dest_restore_intro", Html.date(s.takenAt)))}</p>""")
    val todo = items.filter { it.action != DestinationCopies.Action.SAME }
    if (todo.isEmpty()) body.append("""<div class="card">${h(env.text("dest_restore_nothing"))}</div>""")
    else {
        body.append("""<form method="post" action="/tools/copies/${q(s.id)}" class="card wt-form">""")
        todo.forEach { i -> body.append("""<label class="check"><input type="checkbox" name="list" value="${h(i.id)}" checked> ${h(DestinationCopiesServer.line(env, i))}</label>""") }
        val same = items.size - todo.size
        if (same > 0) body.append("""<p class="muted">${h(env.text("dest_restore_same", same))}</p>""")
        body.append("""<p class="wt-do"><button>${h(env.text("dest_restore_action"))}</button></p></form>""")
    }
    body.append("""<p><a href="/tools/copies">${h(env.text("dest_copies_section"))}</a></p>""")
    send(r.ex, 200, page(env.text("dest_restore_title", s.service), ToolLook.look(body.toString())))
}

/** GET/PATCH /copies, GET/DELETE /copies/{copy}, POST /copies/{copy}/restore. False for any other call. */
internal fun Web.apiCopies(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "copies" || rest.size > 3) return false
    fun listJson() = buildJsonObject {
        put("keep", DestinationCopies.keep(env))
        put("bigChanges", DestinationCopies.BIG_CHANGES)
        put("copies", JsonArray(DestinationCopies.list(env).map { DestinationCopiesServer.summaryJson(it) }))
    }
    when {
        rest.size == 1 && method == "GET" -> json(200, listJson())
        rest.size == 1 && (method == "PATCH" || method == "PUT") -> {
            val n = (body()?.get("keep") as? JsonPrimitive)?.intOrNull?.takeIf { it in DestinationCopies.KEEP_CHOICES }
                ?: return true.also { error(400, "Send JSON: {\"keep\": ${DestinationCopies.KEEP_CHOICES.joinToString(" | ")}}.") }
            DestinationCopies.setKeep(env, n)
            json(200, listJson())
        }
        rest.size == 2 && method == "GET" -> {
            val (copy, items) = runCatching { DestinationCopiesServer.preview(env, rest[1]) }.getOrElse { return true.also { _ -> error(409, it.message ?: tx("web_error")) } }
                ?: return true.also { error(404, "No copy with that id.") }
            json(200, buildJsonObject {
                put("copy", DestinationCopiesServer.summaryJson(copy.summary))
                put("lists", JsonArray(items.map { DestinationCopiesServer.itemJson(it) }))
            })
        }
        rest.size == 2 && method == "DELETE" -> {
            if (!DestinationCopies.delete(env, rest[1])) return true.also { error(404, "No copy with that id.") }
            json(200, buildJsonObject { put("deleted", rest[1]) })
        }
        rest.size == 3 && rest[2] == "restore" && method == "POST" -> {
            if (Tasks.running(DestinationCopiesServer.TITLE)) return true.also { error(409, "A restore is already running.") }
            val (copy, items) = runCatching { DestinationCopiesServer.preview(env, rest[1]) }.getOrElse { return true.also { _ -> error(409, it.message ?: tx("web_error")) } }
                ?: return true.also { error(404, "No copy with that id.") }
            val chosen = (body()?.get("lists") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
            val task = DestinationCopiesServer.start(env, copy, items, chosen)
            json(202, buildJsonObject { put("task", task.id) })
        }
        else -> error(405, "GET, PATCH, DELETE or POST .../restore.")
    }
    return true
}
