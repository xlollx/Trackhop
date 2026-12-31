package com.xlollx.songport.server

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SongMarks
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.MarksCopy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Stars and play counts from one home server to another (the app's MarksPage, [MarksCopy]): a preview,
 * and from it the writing. The page, the API (/tools/marks) and the CLI (trackhop marks).
 */
internal object MarksServer {
    const val PATH = "/tools/marks"
    private const val SHOWN = 500

    /** Each person's last preview, by its id: what is written is what was shown. */
    class Kept(val id: String, val plan: MarksCopy.Plan)
    private val last = ConcurrentHashMap<String, Kept>()
    fun kept(env: ServerEnv, id: String?): MarksCopy.Plan? = last[env.owner]?.takeIf { it.id == id }?.plan

    fun offered(env: Env) = MarksCopy.offered(env, Providers.connectors())
    fun rule(v: String?): MarksCopy.Rule? = MarksCopy.Rule.entries.firstOrNull { it.name.equals(v ?: "keep", ignoreCase = true) }

    suspend fun look(env: ServerEnv, src: MusicProvider, dst: MusicProvider, choice: MarksCopy.Choice, progress: (String) -> Unit = {}): Kept {
        val plan = MarksCopy.plan(env, src, dst, choice) { p, n -> progress(tx("marks_reading", p.label(env), n)) }
        return Kept(java.util.UUID.randomUUID().toString(), plan).also { last[env.owner] = it }
    }

    /** Writes a preview, once; null while another is being written. */
    fun start(env: ServerEnv, plan: MarksCopy.Plan): Tasks.Task? {
        val dst = Providers.byId(plan.to)?.takeIf { it.isConnected(env) } ?: throw IllegalStateException(tx("web_no_such_service"))
        return Tasks.startOnce(tx("marks_title"), PATH, { env.log("marks", it) }, env.owner, env.marks) { t ->
            last.remove(env.owner)
            val d = MarksCopy.write(env, dst, plan) { i, n -> t.progress = tx("marks_writing", i, n) }
            """<div class="card ${if (d.failed == 0) "ok" else "err"}"><b>${th("marks_done", h(dst.label(env)), d.written)}</b>""" +
                (if (d.moved > 0) """<p>${th("marks_done_moved", d.moved)}</p>""" else "") +
                (if (d.failed > 0) """<p>${h(tx("marks_done_failed", d.failed, d.why.orEmpty()))}</p>""" else "") + "</div>"
        }
    }

    private fun line(c: MarksCopy.Change) = tx(if (c.what == MarksCopy.What.STARS) "marks_line_stars" else "marks_line_plays", c.from, c.to)

    fun html(env: Env, k: Kept): String = buildString {
        val p = k.plan
        val name = Providers.byId(p.to)?.label(env).orEmpty()
        append("""<div class="card"><h3>${h(if (p.changes.isEmpty()) tx("marks_none", name) else tx("marks_would", name, p.changes.size))}</h3>""")
        if (p.same > 0) append("""<p class="muted">${th("marks_same", p.same)}</p>""")
        if (p.kept > 0) append("""<p class="muted">${h(tx("marks_kept", name, p.kept))}</p>""")
        if (p.changes.isNotEmpty()) {
            append("<ul>")
            p.changes.take(SHOWN).forEach { append("""<li>${h(it.target.toString())}<br><span class="muted">${h(line(it))}</span></li>""") }
            append("</ul>")
            if (p.changes.size > SHOWN) append("""<p class="muted">+${p.changes.size - SHOWN}</p>""")
            append("""<div class="actions">${Html.postButton(PATH, tx("marks_write", name), fields = mapOf("action" to "write", "preview" to k.id))}</div>""")
        }
        append("</div>")
        fun left(title: String, songs: List<String>) {
            if (songs.isEmpty()) return
            append("""<div class="card"><h3>${h(title)}</h3><ul>${songs.take(SHOWN).joinToString("") { """<li class="muted">${h(it)}</li>""" }}</ul>${if (songs.size > SHOWN) """<p class="muted">+${songs.size - SHOWN}</p>""" else ""}</div>""")
        }
        left(tx("marks_unsure", p.unsure.size), p.unsure.map { (a, b) -> tx("marks_maybe", a.toString(), b.toString()) })
        left(tx("marks_missing", name, p.missing.size), p.missing.map { it.toString() })
    }

    fun json(k: Kept): JsonObject = buildJsonObject {
        val p = k.plan
        put("preview", k.id); put("from", p.from); put("to", p.to); put("stars", p.choice.stars); put("plays", p.choice.plays); put("existing", p.choice.rule.name.lowercase())
        put("same", p.same); put("kept", p.kept)
        Providers.byId(p.to)?.takeIf { p.choice.stars && SongMarks.of(it)?.starsUnseen == true }?.let { put("note", Strings.english.text("marks_stars_unseen", it.displayName)) }
        put("changes", JsonArray(p.changes.map { c ->
            buildJsonObject { put("what", c.what.name.lowercase()); put("kind", if (c.album) "album" else "song"); put("item", trackRef(c.target)); put("now", c.from); put("then", c.to) }
        }))
        put("missing", JsonArray(p.missing.map { trackRef(it) }))
        put("unsure", JsonArray(p.unsure.map { (a, b) -> buildJsonObject { put("source", trackRef(a)); put("maybe", trackRef(b)) } }))
    }
}

/** GET and POST /tools/marks. */
internal fun Web.marksPage(r: Web.Req) {
    val title = tx("marks_title")
    val all = Providers.connectors()
    val sources = MarksCopy.sources(env, all)
    val targets = MarksCopy.targets(env, all)
    val f = if (r.method == "POST") r.form else r.query
    if (r.method == "POST" && f["action"] == "write") {
        val plan = MarksServer.kept(env, f["preview"]) ?: return redirect(r.ex, "${MarksServer.PATH}?err=${q(tx("web_that_comparison_is_no_longer_kept"))}")
        val task = runCatching { MarksServer.start(env, plan) }.getOrElse { return redirect(r.ex, "${MarksServer.PATH}?err=${q(it.message ?: tx("web_error"))}") }
            ?: return redirect(r.ex, "${MarksServer.PATH}?err=${q(tx("web_a_comparison_is_already_running"))}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val intro = notice(r) + """<p class="muted">${th("marks_intro")}</p>"""
    if (!MarksServer.offered(env)) return send(r.ex, 200, page(title, intro + """<div class="card">${th("marks_need_two")}<p><a class="button" href="/connectors">${th("tools_go_accounts")}</a></p></div>"""))
    // The same server chosen on both sides: the side touched last keeps it, the other takes the next one.
    val from = f["from"].takeUnless { it == f["to"] && f["turn"] == "to" }
    val asked = targets.firstOrNull { it.id == f["to"] && it.id != from }
    val src = sources.firstOrNull { s -> s.id == from && targets.any { it.id != s.id } } ?: asked?.let { d -> sources.firstOrNull { it.id != d.id } } ?: MarksCopy.first(sources, targets)!!
    val dst = asked?.takeIf { it.id != src.id } ?: targets.first { it.id != src.id }
    val can = SongMarks.of(dst)!!
    val rule = MarksServer.rule(f["existing"]) ?: MarksCopy.Rule.KEEP
    if (r.method == "POST") {
        val choice = MarksCopy.Choice(f["stars"] == "on" && can.setsStars, f["plays"] == "on" && can.setsPlays, rule)
        val back = "${MarksServer.PATH}?from=${q(src.id)}&to=${q(dst.id)}"
        val task = Tasks.startOnce(title, back, { env.log("marks", it) }, env.owner, env.marks) { t -> MarksServer.html(env, MarksServer.look(env, src, dst, choice) { t.progress = it }) }
            ?: return redirect(r.ex, "$back&err=${q(tx("web_a_comparison_is_already_running"))}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val rules = listOf(MarksCopy.Rule.KEEP to "marks_keep", MarksCopy.Rule.HIGHER to "marks_higher", MarksCopy.Rule.REPLACE to "marks_replace").joinToString("") { (v, text) ->
        """<label class="check"><input type="radio" name="existing" value="${v.name.lowercase()}"${if (v == rule) " checked" else ""}> ${th(text)}</label>"""
    }
    val plays = if (can.setsPlays) """<label class="check"><input type="checkbox" name="plays"> ${th("marks_plays")}</label>"""
        else """<label class="check"><input type="checkbox" name="plays" disabled> ${th("marks_plays")} <span class="muted">${h(tx("marks_no_plays", dst.label(env)))}</span></label>"""
    send(r.ex, 200, page(title, intro + """<form method="post" action="${MarksServer.PATH}" class="card"><input type="hidden" name="from" value="${h(src.id)}"><input type="hidden" name="to" value="${h(dst.id)}">
<h3>${th("transfer_from")}</h3>${serviceMarks(sources, src, "${MarksServer.PATH}?to=${q(dst.id)}", "from")}
<h3>${th("transfer_to")}</h3>${serviceMarks(targets, dst, "${MarksServer.PATH}?turn=to&from=${q(src.id)}", "to")}
<label class="check"><input type="checkbox" name="stars"${if (can.setsStars) " checked" else " disabled"}> ${th("marks_stars")}${if (can.setsStars && can.starsUnseen) """ <span class="muted">${h(tx("marks_stars_unseen", dst.label(env)))}</span>""" else ""}</label>$plays
<h3>${th("marks_own")}</h3>$rules<p><button>${th("marks_look")}</button></p></form>"""))
}

/** POST /tools/marks: the preview. POST /tools/marks/{preview}/write: writes it, a background task. */
internal fun Web.apiMarks(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.getOrNull(0) != "tools" || rest.getOrNull(1) != "marks" || method != "POST") return false
    if (rest.size == 4 && rest[3] == "write") {
        val plan = MarksServer.kept(env, rest[2]) ?: return true.also { error(404, "That preview is no longer kept: POST /tools/marks again.") }
        val task = runCatching { MarksServer.start(env, plan) }.getOrElse { return true.also { _ -> error(409, it.message ?: tx("web_error")) } }
            ?: return true.also { error(409, "One is already running.") }
        json(202, buildJsonObject { put("task", task.id); put("changes", plan.changes.size) })
        return true
    }
    if (rest.size != 2) return false
    val b = body() ?: return true.also { error(400, "Send JSON: {\"from\": \"<service>\", \"to\": \"<service>\"}.") }
    val all = Providers.connectors()
    val src = MarksCopy.sources(env, all).firstOrNull { it.id == b.text("from") }
    val dst = MarksCopy.targets(env, all).firstOrNull { it.id == b.text("to") }
    if (src == null || dst == null || src.id == dst.id) return true.also {
        fun ids(l: List<MusicProvider>) = l.joinToString(", ") { it.id }.ifEmpty { "none connected" }
        error(400, "\"from\" and \"to\" are two different home servers. From: ${ids(MarksCopy.sources(env, all))}. To: ${ids(MarksCopy.targets(env, all))}.")
    }
    val rule = MarksServer.rule(b.text("existing")) ?: return true.also { error(400, "\"existing\" is keep, higher or replace.") }
    val choice = MarksCopy.Choice(b.flag("stars") ?: true, b.flag("plays") ?: false, rule)
    if (!choice.stars && !choice.plays) return true.also { error(400, "Nothing to copy: \"stars\", \"plays\" or both.") }
    val k = runCatching { runBlocking { MarksServer.look(env, src, dst, choice) } }.getOrElse { return true.also { _ -> error(502, it.message ?: tx("web_error")) } }
    json(200, MarksServer.json(k))
    return true
}
