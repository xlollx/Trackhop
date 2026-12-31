package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Compatibility
import com.xlollx.songport.sync.LibraryTools
import com.xlollx.songport.sync.PlaylistLinks
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Compatibility (the app's Cards › Compatibility, [Compatibility]): two playlists, yours and a
 * friend's (one of yours, or a public link), side by side: a score, the songs and artists in
 * common, and what each would likely enjoy from the other. The songs in common can become a playlist.
 */
internal object Compat {
    data class Side(val provider: MusicProvider, val playlistId: String, val name: String)
    data class Done(val a: Side, val b: Side, val result: Compatibility.Result) {
        /** This comparison, for its page's button: a later one does not answer it. */
        val id: String = java.util.UUID.randomUUID().toString()
    }
    val last = ConcurrentHashMap<String, Done>()

    fun readable(env: ServerEnv) = (Providers.connectors() + LocalFilesProvider).distinctBy { it.id }.filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly && it.category != com.xlollx.songport.providers.ServiceCatalog.Category.LISTENING }

    /** A side from a service and a playlist (its id or name), or from a playlist's public link. */
    suspend fun side(env: ServerEnv, service: String?, playlist: String?, link: String?): Side {
        if (!link.isNullOrBlank()) {
            val ref = PlaylistLinks.parse(link) ?: throw IllegalArgumentException(tx("web_not_a_link_to_a_playlist"))
            val p = Providers.byId(ref.providerId)?.takeIf { it.opensPublicLinks || !it.requiresAuth || it.isConnected(env) }
                ?: throw IllegalArgumentException(tx("web_is_not_connected_here_connect_it", Providers.byId(ref.providerId)?.label(env) ?: ref.providerId))
            val info = runCatching { p.playlistInfo(env, ref.playlistId) }.getOrNull()
            return Side(p, info?.id ?: ref.playlistId, info?.name ?: tx("web_their_playlist"))
        }
        val p = readable(env).firstOrNull { it.id == service } ?: throw IllegalArgumentException(tx("web_pick_a_connected_service"))
        val all = p.libraryEntries(env, false) + p.playlists(env)
        val pl = all.firstOrNull { it.id == playlist } ?: all.filter { it.name.equals(playlist.orEmpty(), ignoreCase = true) }.singleOrNull()
            ?: throw IllegalArgumentException(tx("web_has_no_playlist", p.label(env), playlist.orEmpty()))
        return Side(p, pl.id, pl.name)
    }

    suspend fun run(env: ServerEnv, a: Side, b: Side): Done = Done(a, b, Compatibility.compare(a.provider.tracks(env, a.playlistId), b.provider.tracks(env, b.playlistId)))
}

internal fun Web.compatPage(r: Web.Req) {
    val title = tx("web_compatibility")
    val services = Compat.readable(env)
    if (r.method == "POST") {
        if (r.form["action"] == "make") {
            val d = Compat.last[env.owner]?.takeIf { it.id == r.form["cmp"] } ?: return redirect(r.ex, "/tools/compat?err=${q(tx("web_that_comparison_is_no_longer_kept"))}")
            val p = d.a.provider.takeIf { it.canWrite && it.canCreatePlaylists } ?: LocalFilesProvider
            val task = Tasks.start(title, "/tools/compat", { env.log("compat", it) }, env.owner, env.marks) { t ->
                val made = LibraryTools.createWith(env, p, "${d.a.name} + ${d.b.name}", tx("web_songs_in_common"), d.result.common.map { it.a }) { x -> t.progress = tx("web_adding_2", x.done, x.total) }
                """<div class="card ok">${th("web_on_songs_in_common", h(made.playlist.name), h(p.label(env)), made.added)}</div>"""
            }
            return redirect(r.ex, "/tools/task/${q(task.id)}")
        }
        val task = Tasks.startOnce(title, "/tools/compat", { env.log("compat", it) }, env.owner, env.marks) { t ->
            t.progress = tx("web_reading_both_playlists")
            val a = Compat.side(env, r.form["a"], r.form["pa"], null)
            val b = Compat.side(env, r.form["b"], r.form["pb"], r.form["link"])
            val d = Compat.run(env, a, b)
            Compat.last[env.owner] = d
            compatHtml(d)
        } ?: return redirect(r.ex, "/tools/compat?err=${q(tx("web_a_comparison_is_already_running"))}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val body = StringBuilder(notice(r))
    val about = ToolLook.about(th("web_your_playlist_and_a_friends_side_3"))
    if (services.isEmpty()) {
        body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val a = services.firstOrNull { it.id == r.query["a"] }
    val b = services.firstOrNull { it.id == r.query["b"] } ?: a
    fun opts(sel: MusicProvider?) = services.joinToString("") { """<option value="${h(it.id)}"${if (it === sel) " selected" else ""}>${h(it.label(env))}</option>""" }
    if (a == null) {
        body.append(ToolLook.look("""<form method="get" action="/tools/compat" class="card wt-form"><label>${th("web_yours_on")}</label><select name="a">${opts(null)}</select><label>${th("web_theirs_on_or_a_link_on")}</label><select name="b">${opts(null)}</select><p class="wt-do"><button>${th("diy_next")}</button></p></form>$about"""))
        return send(r.ex, 200, page(title, body.toString()))
    }
    fun lists(p: MusicProvider) = runCatching { runBlocking { p.libraryEntries(env, false) + p.playlists(env) } }.getOrDefault(emptyList()).joinToString("") { """<option value="${h(it.id)}">${h(it.name)}</option>""" }
    body.append(ToolLook.look("""<form method="post" action="/tools/compat" class="card wt-form"><input type="hidden" name="a" value="${h(a.id)}"><input type="hidden" name="b" value="${h(b!!.id)}"><label>${th("web_yours_on_2", h(a.label(env)))}</label><select name="pa" data-find>${lists(a)}</select>
<label>${th("web_theirs_on", h(b.label(env)))}</label><select name="pb" data-find>${lists(b)}</select>
<label for="clink">${th("web_or_their_playlists_public_link")}</label><input type="url" id="clink" name="link" placeholder="https://open.spotify.com/playlist/…">
<p class="wt-do"><button>${th("card_compat_run")}</button> <a class="button secondary" href="/tools/compat">${th("web_other_services")}</a></p></form>$about"""))
    send(r.ex, 200, page(title, body.toString()))
}

private fun Web.compatHtml(d: Compat.Done): String = ToolLook.look(buildString {
    val res = d.result
    append("""<div class="card wt-t1"><div class="stats"><p class="stat"><b>${res.score}%</b><span class="muted">${th("web_compatible")}</span></p><p class="stat"><b>${res.common.size}</b><span class="muted">${th("web_songs_in_common_2", res.commonPercent)}</span></p><p class="stat"><b>${res.sharedArtists.size}</b><span class="muted">${th("web_artists_in_common")}</span></p></div>""")
    append("""<p class="muted">${th("web_on_and_on", h(d.a.name), h(d.a.provider.label(env)), res.sizeA, h(d.b.name), h(d.b.provider.label(env)), res.sizeB)}</p>""")
    if (res.sharedArtists.isNotEmpty()) append("""<p>${th("web_artists_in_common_2", h(res.sharedArtists.take(20).joinToString(", ")))}</p>""")
    if (res.common.isNotEmpty()) append("""<div class="wt-do">${Html.postButton("/tools/compat", tx("web_make_a_playlist_of_the_songs"), "secondary", mapOf("action" to "make", "cmp" to d.id))}</div>""")
    append("</div>")
    fun list(words: String, tracks: List<Track>) = append("""<div class="wt-h"><h2 class="wt-t">$words</h2></div>""" + ToolLook.rows(tracks.map { ToolLook.song(it.title, it.artistLine) }))
    if (res.forA.isNotEmpty()) list(th("web_for_you_from_theirs"), res.forA)
    if (res.forB.isNotEmpty()) list(th("web_for_them_from_yours"), res.forB)
    if (res.common.isNotEmpty()) append("""<details class="wt-how"><summary>${th("web_the_songs_in_common", res.common.size)}</summary>${ToolLook.rows(res.common.map { ToolLook.song(it.a.title, it.a.artistLine) })}</details>""")
})

/** POST /tools/compatibility */
internal fun Web.apiCompat(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("tools", "compatibility") || method != "POST") return false
    val b = body() ?: return true.also { error(400, "Send JSON: {\"a\": {\"service\", \"playlist\"}, \"b\": {\"service\", \"playlist\"} | {\"link\"}}.") }
    val sa = b["a"] as? JsonObject ?: return true.also { error(400, "\"a\" is {\"service\", \"playlist\"}.") }
    val sb = b["b"] as? JsonObject ?: return true.also { error(400, "\"b\" is {\"service\", \"playlist\"} or {\"link\"}.") }
    val d = runCatching {
        runBlocking { Compat.run(env, Compat.side(env, sa.text("service"), sa.text("playlist"), sa.text("link")), Compat.side(env, sb.text("service"), sb.text("playlist"), sb.text("link"))) }
    }.getOrElse { return true.also { _ -> error(if (it is IllegalArgumentException) 400 else 502, it.message ?: tx("web_error")) } }
    Compat.last[env.owner] = d
    val res = d.result
    json(200, buildJsonObject {
        put("score", res.score); put("songsA", res.sizeA); put("songsB", res.sizeB); put("commonPercent", res.commonPercent)
        put("common", JsonArray(res.common.map { trackRef(it.a) }))
        put("sharedArtists", JsonArray(res.sharedArtists.map { JsonPrimitive(it) }))
        put("forA", JsonArray(res.forA.map { trackRef(it) })); put("forB", JsonArray(res.forB.map { trackRef(it) }))
    })
    return true
}
