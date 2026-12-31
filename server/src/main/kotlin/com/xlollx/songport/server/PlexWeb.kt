package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Plex (2.2): "Sounds like" and "Sonic adventure" from the server's sonic analysis (Plex Pass), and a
 * playlist copied to a user of the server. Tools › Sounds like (Plex), the API under /plex/{account},
 * and `trackhop plex` (CliConn.kt).
 */

internal fun Web.plexAccounts(): List<PlexProvider> = Providers.connectors().filterIsInstance<PlexProvider>().filter { it.isConnected(env) }

/** The tool's tile under Discover, when a Plex server is connected. */
internal fun Web.plexTool(): Tool? = if (plexAccounts().isEmpty()) null else
    Tool("/tools/plex", tx("discover_sonic_title"), tx("web_sonic_mixes_and_journeys_from_your"),
        tx("web_songs_that_sound_like_one_you"), "wave")

private fun line(t: Track) = "${h(t.artistLine)} — ${h(t.title)}"

/** GET /tools/plex: the form, then the songs; POST /tools/plex/save and /tools/plex/copy. */
internal fun Web.plexPage(r: Web.Req, rest: List<String>) {
    val accounts = plexAccounts()
    if (accounts.isEmpty()) return send(r.ex, 200, page(tx("discover_sonic_title"), """<div class="card muted">${th("web_connect_a_plex_server_first")}</div>"""))
    val asked = r.form["account"] ?: r.query["account"]
    // A link, save or copy that names its server: never another one in its place (the same ids are other
    // songs and playlists there, and the page's copy form would then send that other server).
    val plex = accounts.firstOrNull { it.id == asked }
        ?: if (asked != null) return redirect(r.ex, "/tools/plex?err=${q(tx("web_that_plex_server_is_no_longer"))}") else accounts.first()
    when (rest.firstOrNull()) {
        "save" -> {
            val ids = r.form["ids"].orEmpty().split(',').filter { it.isNotBlank() }
            val name = r.form["name"]?.trim().orEmpty().ifEmpty { tx("sonic_like") }
            val made = runCatching { runBlocking { plex.createPlaylist(env, name, tx("web_made_by_trackhop_from_plexs_sonic")).also { p -> plex.addTracks(env, p.id, ids.map { Track(id = it, title = "") }) } } }
            return made.fold(
                { redirect(r.ex, "/tools/plex?account=${q(plex.id)}&ok=${q(tx("web_saved_as_on_plex_songs", name, ids.size))}") },
                { redirect(r.ex, "/tools/plex?account=${q(plex.id)}&err=${q(it.message ?: it.javaClass.simpleName)}") },
            )
        }
        "copy" -> {
            val made = runCatching { runBlocking { plex.copyToUser(env, r.form["playlist"].orEmpty(), r.form["user"].orEmpty()) } }
            return made.fold(
                { redirect(r.ex, "/tools/plex?account=${q(plex.id)}&ok=${q(tx("web_copied", it.name))}") },
                { redirect(r.ex, "/tools/plex?account=${q(plex.id)}&err=${q(it.message ?: it.javaClass.simpleName)}") },
            )
        }
        null -> {}
        else -> return send(r.ex, 404, errorPage(404))
    }
    val adventure = r.query["mode"] == "adventure"
    val song = r.query["song"]?.trim().orEmpty()
    val to = r.query["to"]?.trim().orEmpty()
    val body = StringBuilder()
    r.query["ok"]?.let { body.append("""<div class="card ok">${h(it)}</div>""") }
    r.query["err"]?.let { body.append("""<div class="card err">${h(it)}</div>""") }
    val accountField = if (accounts.size > 1) """<label>${th("notify_field_ntfy_server")}</label><select name="account">${accounts.joinToString("") { """<option value="${h(it.id)}"${if (it.id == plex.id) " selected" else ""}>${h(it.label(env))}</option>""" }}</select>"""
        else """<input type="hidden" name="account" value="${h(plex.id)}">"""
    body.append(
        """<form method="get" action="/tools/plex" class="card">$accountField
<label>${th("web_song")}</label><input type="text" name="song" value="${h(song)}" placeholder="${th("web_teardrop")}" required>
<p><label><input type="radio" name="mode" value="like"${if (!adventure) " checked" else ""}> ${th("sonic_like")}</label>
<label><input type="radio" name="mode" value="adventure"${if (adventure) " checked" else ""}> ${th("web_sonic_adventure_to")}</label></p>
<input type="text" name="to" value="${h(to)}" placeholder="${th("web_roads_sonic_adventure_only")}">
<p><button>${th("sonic_find")}</button></p><p class="muted">${th("web_needs_a_plex_pass_server_that")}</p></form>""",
    )
    if (song.isNotEmpty()) {
        val result = runCatching {
            runBlocking {
                val from = r.query["fromId"]?.let { id -> Track(id = id, title = song) } ?: plex.findSongs(env, song).firstOrNull()
                    ?: throw IllegalStateException(tx("web_no_song_called_on", song, plex.label(env)))
                val list = if (adventure) {
                    val end = plex.findSongs(env, to.ifEmpty { throw IllegalStateException(tx("web_say_where_the_adventure_ends")) }).firstOrNull()
                        ?: throw IllegalStateException(tx("web_no_song_called_on", to, plex.label(env)))
                    plex.sonicAdventure(env, from.id, end.id)
                } else plex.soundsLike(env, from.id)
                from to list
            }
        }
        result.exceptionOrNull()?.let { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>""") }
        result.getOrNull()?.let { (from, list) ->
            body.append("""<div class="card"><h3>${if (adventure) "${th("transfer_from")} " + line(from) else "${th("sonic_like")} " + line(from)}</h3>""")
            if (list.isEmpty()) body.append("""<p class="muted">${th("web_plex_gave_nothing_the_server_may")}</p>""")
            else body.append("<ol>" + list.joinToString("") { "<li>${line(it)}</li>" } + "</ol>")
            if (list.isNotEmpty()) body.append(
                """<form method="post" action="/tools/plex/save"><input type="hidden" name="account" value="${h(plex.id)}"><input type="hidden" name="ids" value="${h(list.joinToString(",") { it.id })}">
<label>${th("editor_name")}</label><input type="text" name="name" value="${h(if (adventure) "${from.title} → $to" else tx("sonic_name_like", from.title))}"><p><button>${th("web_save_as_a_plex_playlist")}</button></p></form>""",
            )
            body.append("</div>")
        }
    }
    // Copy a playlist to a user of the server.
    val users = runCatching { runBlocking { plex.homeUsers(env) } }
    val playlists = runCatching { runBlocking { plex.playlists(env) } }.getOrDefault(emptyList())
    body.append("""<h2 id="copy">${th("web_copy_a_playlist_to_a_plex")}</h2>""")
    users.exceptionOrNull()?.let { body.append("""<div class="card muted">${h(it.message ?: it.javaClass.simpleName)}</div>""") }
    users.getOrNull()?.let { list ->
        if (list.isEmpty()) body.append("""<div class="card muted">${th("plex_copy_nobody")}</div>""")
        else body.append(
            """<form method="post" action="/tools/plex/copy" class="card"><input type="hidden" name="account" value="${h(plex.id)}">
<label>${th("editor_playlist")}</label><select name="playlist" data-find>${playlists.joinToString("") { """<option value="${h(it.id)}"${if (it.id == r.query["copy"]) " selected" else ""}>${h(it.name)}</option>""" }}</select>
<label>${th("transfer_to")}</label><select name="user">${list.joinToString("") { """<option value="${h(it.id)}">${h(it.name)}</option>""" }}</select>
<p><button>${th("setup_copy")}</button></p><p class="muted">${th("plex_copy_note")}</p></form>""",
        )
    }
    body.append("""<p class="muted">API: GET /api/v1/plex/{account}/sounds-like?track=…, /sonic-adventure?from=…&amp;to=…, /home-users; POST /plex/{account}/playlists/{id}/copy · CLI: trackhop plex</p>""")
    send(r.ex, 200, page(tx("discover_sonic_title"), body.toString()))
}

/** The API: /plex/{account}/search|sounds-like|sonic-adventure|home-users, POST /plex/{account}/playlists/{id}/copy. */
internal fun Web.apiPlex(ex: HttpExchange, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "plex" || rest.size < 3) return false
    // Signing in is for one not connected yet.
    if (rest[2] == "signin" && rest.size <= 4 && method == "POST") {
        val p = Providers.byId(rest[1]) as? PlexProvider ?: return true.also { error(404, "\"${rest[1]}\" is not a Plex account: plex, or plex@2 for a second one added on the page.") }
        return true.also { apiPlexSignIn(ex, p, rest.getOrNull(3), json, error) }
    }
    val plex = (Providers.byId(rest[1]) as? PlexProvider)?.takeIf { it.isConnected(env) }
        ?: return true.also { error(404, "No connected Plex account with that id: see GET /api/v1/services.") }
    fun tracks(list: List<Track>) = JsonArray(list.map { trackRef(it) })
    fun call(block: suspend () -> JsonElement) {
        runCatching { runBlocking { block() } }.fold({ json(200, it) }, { error(502, "${plex.label(env)}: ${it.message ?: it.javaClass.simpleName}") })
    }
    when {
        rest.size == 3 && rest[2] == "search" && method == "GET" -> {
            val q = query["q"]?.trim().orEmpty().ifEmpty { return true.also { error(400, "Say what to look for: ?q=Title.") } }
            call { tracks(plex.findSongs(env, q)) }
        }
        rest.size == 3 && rest[2] == "sounds-like" && method == "GET" -> {
            val id = query["track"].orEmpty().ifEmpty { return true.also { error(400, "Say which song: ?track=<its id on Plex> (GET …/search?q= finds it).") } }
            call { tracks(plex.soundsLike(env, id, query["limit"]?.toIntOrNull() ?: 25)) }
        }
        rest.size == 3 && rest[2] == "sonic-adventure" && method == "GET" -> {
            val from = query["from"].orEmpty(); val to = query["to"].orEmpty()
            if (from.isEmpty() || to.isEmpty()) return true.also { error(400, "Say both ends: ?from=<id>&to=<id>.") }
            call { tracks(plex.sonicAdventure(env, from, to)) }
        }
        rest.size == 3 && rest[2] == "home-users" && method == "GET" ->
            call { JsonArray(plex.homeUsers(env).map { u -> buildJsonObject { put("id", u.id); put("name", u.name) } }) }
        rest.size == 5 && rest[2] == "playlists" && rest[4] == "copy" && method == "POST" -> {
            val user = apiJson(ex)?.text("user") ?: return true.also { error(400, "Send JSON: {\"user\": \"<id from home-users>\"}.") }
            call {
                val p = plex.copyToUser(env, rest[3], user)
                buildJsonObject { put("id", p.id); put("name", p.name); put("tracks", p.trackCount) }
            }
        }
        else -> return false
    }
    return true
}
