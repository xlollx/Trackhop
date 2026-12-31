package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistOrder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/*
 * "Put in order": a playlist itself, on its service ([PlaylistOrder]; the app's OrderPlaylist): the page
 * /playlists/<service>/<playlist>/order, the API under /services/<service>/playlists/<playlist>/order, and what the
 * CLI (trackhop order) and MCP ask of it.
 */

internal object OrderServer {
    const val TITLE = "Put a playlist in order"

    fun by(name: String?): PlaylistOrder.By? = PlaylistOrder.By.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** A number a script or a page can hand back as it is. */
    fun newSeed(): Long = kotlin.random.Random.nextInt(1, Int.MAX_VALUE).toLong()

    fun look(env: ServerEnv, p: MusicProvider, playlist: Playlist): PlaylistOrder.Look = runBlocking { PlaylistOrder.look(env, p, playlist) }

    /** Null when one is already running. */
    fun start(env: ServerEnv, look: PlaylistOrder.Look, back: String, plan: PlaylistOrder.Plan?, pause: Boolean): Tasks.Task? =
        Tasks.startOnce(TITLE, back, { env.log("history", it) }, env.owner, env.marks) {
            val r = if (plan == null) PlaylistOrder.undo(env, look, pause) else PlaylistOrder.run(env, plan, pause)
            """<div class="card ${if (r.done) "ok" else "err"}">${PlaylistOrder.words(env, r, undone = plan == null).joinToString("<br>") { h(it) }}</div>"""
        }
}

/** On a playlist's page: the way in. */
internal fun Web.orderCard(service: MusicProvider, playlist: Playlist, back: String): String =
    if (MusicProvider.isLibrary(playlist.id) || service.isLikes(playlist.id) || !service.canWrite) ""
    else """<div class="card row"><div><b>${h(env.text("order_title"))}</b><br><span class="muted">${h(env.text("order_about", service.label(env)))}</span></div><a class="button secondary" href="${h(back)}/order">${h(env.text("order_title"))}…</a></div>"""

/** GET: what can be done and, with an order chosen, the first songs of it; the POST does it. */
internal fun Web.orderPage(r: Web.Req, service: MusicProvider, playlist: Playlist, back: String) {
    val here = "$back/order"
    val params = if (r.method == "POST") r.form else r.query
    val by = OrderServer.by(params["by"])
    val backwards = params["back"] in setOf("1", "on")
    val look = runCatching { OrderServer.look(env, service, playlist) }
    // One that stopped goes on with its own number.
    val seed = params["seed"]?.toLongOrNull() ?: look.getOrNull()?.seed ?: OrderServer.newSeed()
    fun link(b: PlaylistOrder.By?, round: Boolean = backwards, s: Long? = null) =
        here + if (b == null) "" else "?by=${b.name.lowercase()}" + (if (round && b != PlaylistOrder.By.SHUFFLE) "&back=1" else "") + (if (b == PlaylistOrder.By.SHUFFLE && s != null) "&seed=$s" else "")
    fun err(why: String?): Unit = link(by, s = seed).let { redirect(r.ex, it + (if ('?' in it) "&" else "?") + "err=${q(why ?: tx("web_error"))}") }
    if (r.method == "POST") {
        val l = look.getOrElse { return err(it.message) }
        val undo = r.form["action"] == "undo"
        val plan = if (undo) null else l.plan(env, by ?: return redirect(r.ex, here), backwards, seed)
        (if (undo) l.problem else plan!!.problem)?.let { return err(it) }
        if (undo && l.undo == null) return err(env.text("order_undo_none"))
        // The page showed what would come out of the songs as they were: with others it is shown again.
        if (plan != null && r.form["seen"] != plan.shown) return err(env.text("order_changed"))
        val task = OrderServer.start(env, l, if (undo) here else link(by, s = seed), plan, pause = r.form["pause"] == "on") ?: return err(env.text("order_running"))
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val name = service.label(env)
    val body = StringBuilder(notice(r))
    val l = look.getOrNull()
    val songs = l?.now?.size?.takeIf { it > 0 } ?: playlist.trackCount
    body.append("""<div class="who">${logo(service.id, 32)}<div><b>${h(playlist.name)}</b><br><span class="muted">${h(name)}${if (songs >= 0) " · " + th("web_tracks", songs) else ""}</span></div></div>""")
    body.append("""<p class="muted">${h(env.text("order_about", name))}</p>""")
    if (l == null) {
        body.append("""<div class="card err">${h(look.exceptionOrNull()?.message ?: tx("web_error"))}</div>""")
        return send(r.ex, 200, page(env.text("order_title"), body.toString(), back = back))
    }
    l.problem?.let { body.append("""<p class="warn">${h(it)}</p><p class="muted">${h(env.text("order_instead", env.text("tools_make_title")))}</p>""") }
    val concerned = l.syncs.filter { it.effect != PlaylistOrder.Effect.ADDS }
    val warnings = concerned.joinToString("") { """<p class="warn">${h(PlaylistOrder.words(env, it))}</p>""" }
    val pause = if (concerned.any { it.toPause }) """<label class="check"><input type="checkbox" name="pause" checked> <span>${h(env.text("undo_pause"))}<br><span class="muted">${h(env.text("undo_pause_desc"))}</span></span></label>""" else ""
    l.undo?.let { u ->
        val title = env.text("order_undo", Html.date(u.at))
        body.append("""<form method="post" action="${h(here)}" class="card" onsubmit="return confirm('${h(Html.js("$title?"))}')"><input type="hidden" name="action" value="undo"><p><b>${h(title)}</b><br><span class="muted">${h(env.text("order_undo_desc"))}</span></p>$warnings$pause<p><button class="secondary">${h(env.text("dest_restore_action"))}</button></p></form>""")
    }
    body.append("""<div class="chips">""")
    PlaylistOrder.By.entries.forEach { o ->
        val label = h(PlaylistOrder.label(env, o))
        body.append(
            if (l.problem != null || o in l.off) """<span class="chip" aria-disabled="true" style="opacity:.5">$label</span>"""
            else """<a class="chip${if (o == by) " on" else ""}" href="${h(link(o, s = seed))}"${if (o == by) " aria-current=\"true\"" else ""}>$label</a>""",
        )
    }
    body.append("</div>")
    l.off.values.distinct().forEach { body.append("""<p class="muted">${h(it)}</p>""") }
    val plan = by?.takeIf { l.problem == null }?.let { l.plan(env, it, backwards, seed) }
    if (plan != null) {
        if (plan.by == PlaylistOrder.By.SHUFFLE) body.append("""<p><a class="button secondary" href="${h(link(by, s = OrderServer.newSeed()))}">${h(env.text("order_again"))}</a></p>""")
        else body.append(
            """<form method="get" action="${h(here)}" class="card"><input type="hidden" name="by" value="${plan.by.name.lowercase()}"><label class="check"><input type="checkbox" name="back"${if (backwards) " checked" else ""} onchange="this.form.submit()"> <span>${h(env.text("order_backwards"))}<br><span class="muted">${h(env.text("order_backwards_desc"))}</span></span></label><noscript><button class="secondary">OK</button></noscript></form>""",
        )
        plan.problem?.let { body.append("""<p class="warn">${h(it)}</p>""") }
        if (plan.problem == null && plan.moves == 0) body.append("""<div class="card ok">${h(env.text("order_same"))}</div>""")
        body.append("""<h2>${h(env.text("order_first"))}</h2><div class="card"><ol>""")
        plan.wanted.take(PlaylistOrder.PREVIEW).forEach { body.append("""<li>${h(it.title)}<br><span class="muted">${h(PlaylistOrder.detail(it, plan.by, Html::date))}</span></li>""") }
        body.append("</ol></div>")
        val notes = listOfNotNull(
            if (plan.moves > 0) env.text("order_moves", plan.moves, l.now.size) else null,
            if (plan.unknown > 0) env.text("order_unknown", plan.unknown) else null,
            if (service.movesCostQuota) env.text("order_moves_left", name, PlaylistOrder.movesLeft(env, service)) else null,
        )
        if (notes.isNotEmpty()) body.append("""<p class="muted">${notes.joinToString("<br>") { h(it) }}</p>""")
        l.syncs.filter { it.effect == PlaylistOrder.Effect.ADDS }.forEach { body.append("""<p class="muted">${h(PlaylistOrder.words(env, it))}</p>""") }
        if (plan.ready) {
            val fields = mapOf("by" to plan.by.name.lowercase(), "back" to if (plan.backwards) "1" else "", "seed" to seed.toString(), "seen" to plan.shown)
            val confirm = env.text("order_title") + "? " + env.text("order_confirm", name)
            body.append("""<form method="post" action="${h(here)}" class="card" onsubmit="return confirm('${h(Html.js(confirm))}')">${fields.entries.joinToString("") { (k, v) -> """<input type="hidden" name="$k" value="${h(v)}">""" }}<p>${h(env.text("order_confirm", name))}</p>$warnings$pause<p><button>${h(env.text("order_title"))}</button></p></form>""")
        } else body.append(warnings)
    }
    body.append("""<p><a href="${h(back)}">${h(playlist.name)}</a></p>""")
    send(r.ex, 200, page(env.text("order_title"), body.toString(), back = back))
}

/** GET and POST /services/{service}/playlists/{playlist}/order, POST .../order/undo. False for any other call. */
internal fun Web.apiOrder(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.size !in 5..6 || rest[0] != "services" || rest[2] != "playlists" || rest[4] != "order" || (rest.size == 6 && rest[5] != "undo")) return false
    val undo = rest.size == 6
    if (method != "POST" && (undo || method != "GET")) return true.also { error(405, if (undo) "POST." else "GET or POST.") }
    val p = connected(rest[1], error) ?: return true
    val playlist = runCatching { runBlocking { (p.libraryEntries(env, true) + p.playlists(env)).firstOrNull { it.id == rest[3] } } }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
        ?: return true.also { error(404, "No playlist with that id: see GET /api/v1/services/${rest[1]}/playlists.") }
    val look = runCatching { OrderServer.look(env, p, playlist) }.getOrElse { return true.also { _ -> error(502, "${p.label(env)}: ${it.message ?: it.javaClass.simpleName}") } }
    val b = if (method == "POST") body() ?: JsonObject(emptyMap()) else JsonObject(emptyMap())
    fun flag(k: String) = (b[k] as? JsonPrimitive)?.booleanOrNull == true
    fun begin(plan: PlaylistOrder.Plan?) {
        val back = "/playlists/${q(p.id)}/${q(playlist.id)}/order" + if (plan == null) "" else "?by=${plan.by.name.lowercase()}" + (if (plan.backwards) "&back=1" else "") + (if (plan.by == PlaylistOrder.By.SHUFFLE) "&seed=${plan.seed}" else "")
        val task = OrderServer.start(env, look, back, plan, flag("pause")) ?: return error(409, "A playlist is being put in order already.")
        json(202, buildJsonObject { put("task", task.id); if (plan != null) { put("moves", plan.moves); if (plan.by == PlaylistOrder.By.SHUFFLE) put("seed", plan.seed) } })
    }
    if (undo) {
        look.problem?.let { return true.also { _ -> error(409, it) } }
        if (look.undo == null) return true.also { error(409, "There is no earlier order to go back to.") }
        begin(null)
        return true
    }
    val asked = if (method == "POST") b.text("by") else query["by"]
    val by = OrderServer.by(asked)
    if (by == null && (method == "POST" || asked != null)) return true.also { error(400, "\"by\" is one of ${PlaylistOrder.By.entries.joinToString(", ") { it.name.lowercase() }}.") }
    val seed = (if (method == "POST") (b["seed"] as? JsonPrimitive)?.longOrNull else query["seed"]?.toLongOrNull()) ?: look.seed ?: OrderServer.newSeed()
    val plan = by?.let { look.plan(env, it, if (method == "POST") flag("backwards") else query["backwards"] == "true", seed) }
    if (method == "POST") {
        plan!!.problem?.let { return true.also { _ -> error(409, it) } }
        if (b.text("seen")?.let { it != plan.shown } == true) return true.also { error(409, "The playlist changed since then: read it again with GET ...?by=.") }
        begin(plan)
        return true
    }
    json(200, buildJsonObject {
        put("service", p.id); put("playlist", playlist.id); put("name", playlist.name); put("tracks", look.now.size)
        look.problem?.let { put("problem", it) }
        put("orders", JsonArray(PlaylistOrder.By.entries.map { o -> buildJsonObject { put("by", o.name.lowercase()); put("possible", look.problem == null && o !in look.off); look.off[o]?.let { put("why", it) } } }))
        if (p.movesCostQuota) put("movesLeftToday", PlaylistOrder.movesLeft(env, p))
        put("syncs", JsonArray(look.syncs.map { c -> buildJsonObject { put("sync", c.sync.name); put("effect", c.effect.name.lowercase()); put("scheduled", c.sync.byItself) } }))
        look.undo?.let { put("undo", buildJsonObject { put("at", it.at) }) }
        if (plan != null) {
            put("by", plan.by.name.lowercase()); put("backwards", plan.backwards)
            if (plan.by == PlaylistOrder.By.SHUFFLE) put("seed", seed)
            plan.problem?.let { put("problem", it) }
            put("moves", plan.moves); put("unknown", plan.unknown); put("seen", plan.shown)
            put("first", JsonArray(plan.wanted.take(PlaylistOrder.PREVIEW).map { trackRef(it) }))
        }
    })
    return true
}
