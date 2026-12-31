package com.xlollx.songport.server

import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.ai.AiRoast
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Roast my playlist (the app's roast card, [AiRoast]): your own AI teases a playlist, gently,
 * spicy or savage; explicit words only when asked. Only the playlist's name and a summary of its
 * songs go to the AI.
 */
private fun Web.roastSources() = Providers.connectors().filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }

/** The roast of [playlistId] on [serviceId], in English; throws IllegalArgumentException for what the caller got wrong. */
internal fun Web.roast(serviceId: String, playlistId: String, level: AiRoast.Level, explicit: Boolean): Pair<String, String> {
    val c = AiClient.config(env)?.takeIf { it.complete } ?: throw IllegalArgumentException(tx("web_set_up_your_ai_first_tools"))
    val p = roastSources().firstOrNull { it.id == serviceId } ?: throw IllegalArgumentException(tx("web_pick_a_connected_service"))
    return runBlocking {
        val all = p.libraryEntries(env, false) + p.playlists(env)
        val pl = all.firstOrNull { it.id == playlistId } ?: all.filter { it.name.equals(playlistId, ignoreCase = true) }.singleOrNull() ?: throw IllegalArgumentException(tx("web_has_no_playlist", p.label(env), playlistId))
        val tracks = p.tracks(env, pl.id)
        if (tracks.isEmpty()) throw IllegalArgumentException(tx("web_is_empty_nothing_to_roast", pl.name))
        pl.name to try { AiRoast.roast(c, pl.name, tracks, Language.locale.getDisplayLanguage(java.util.Locale.ENGLISH), level, explicit) } catch (e: AiRoast.Refused) { throw IllegalStateException(tx("web_your_ai_would_not_write_a")) }
    }
}

internal fun Web.roastPage(r: Web.Req) {
    val title = tx("web_roast_my_playlist")
    val config = AiClient.config(env)
    val body = StringBuilder(notice(r))
    if (config?.complete != true) {
        body.append("""<div class="card">${th("web_set_up_your_ai_first_playlist", """<a href="/tools/ai">""")}</div>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val sources = roastSources()
    val p = sources.firstOrNull { it.id == (r.form["service"] ?: r.query["service"]) }
    if (r.method == "POST" && p != null && r.form["playlist"].orEmpty().isNotEmpty()) {
        val level = AiRoast.Level.entries.firstOrNull { it.name == r.form["level"] } ?: AiRoast.Level.DEFAULT
        val task = Tasks.start(title, "/tools/roast?service=${q(p.id)}", { env.log("roast", it) }, env.owner, env.marks) { t ->
            t.progress = tx("web_asking", config.vendor.label)
            val (name, text) = roast(p.id, r.form["playlist"].orEmpty(), level, r.form["explicit"] == "on")
            """<div class="card"><h3>${h(name)} <span class="badge">${h(AiRoast.badge(level.label, level))}</span></h3><p style="white-space:pre-line">${h(text)}</p><p class="muted">${th("web_written_by", h(config.vendor.label), h(config.model))}</p></div>"""
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val pick = ToolPick("/tools/roast", sources)
    if (ToolPick.answered(this, r, pick)) return
    val lists = if (p == null) emptyList() else runCatching { runBlocking { p.libraryEntries(env, false) + p.playlists(env) } }.getOrElse { return send(r.ex, 200, page(title, pickFailed(p, it.message, "/tools/roast?service=${q(p.id)}"))) }
    val playlist = r.query["playlist"]?.let { id -> lists.firstOrNull { it.id == id } }
    val level = AiRoast.Level.entries.firstOrNull { it.name == r.query["level"] } ?: AiRoast.Level.DEFAULT
    body.append(ToolLook.look("""<form method="post" action="/tools/roast" class="card wt-form">${toolField(pick, p, playlist)}
${ToolLook.choices("level", tx("web_how_hard"), AiRoast.Level.entries.map { l -> l.name to AiRoast.badge(said(l.label, "web_roast_${l.name.lowercase()}"), l) }, level.name)}
<label class="check"><input type="checkbox" name="explicit"${if (r.query["explicit"] == "on") " checked" else ""}> ${th("web_swear_words_allowed")}</label>
<p class="wt-do"><button${if (playlist == null) " disabled" else ""}>${th("discover_roast_run")}</button></p></form>""" + ToolLook.about(th("web_your_own_ai_teases_one_of_3"))))
    send(r.ex, 200, page(title, body.toString()))
}

/** POST /tools/roast */
internal fun Web.apiRoast(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("tools", "roast") || method != "POST") return false
    val b = body() ?: return true.also { error(400, "Send JSON: {\"service\", \"playlist\", \"level\"?, \"explicit\"?}.") }
    val level = b.text("level")?.let { l -> AiRoast.Level.entries.firstOrNull { it.name.equals(l, ignoreCase = true) } ?: return true.also { error(400, "\"level\" is gentle, spicy or savage.") } } ?: AiRoast.Level.DEFAULT
    val (name, text) = runCatching { roast(b.text("service").orEmpty(), b.text("playlist").orEmpty(), level, b.flag("explicit") == true) }
        .getOrElse { return true.also { _ -> error(if (it is IllegalArgumentException) 400 else 502, it.message ?: tx("web_error")) } }
    json(200, buildJsonObject { put("playlist", name); put("level", level.name.lowercase()); put("roast", text) })
    return true
}
