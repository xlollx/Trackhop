package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PublicProfiles
import com.xlollx.songport.sync.WatchedPlaylist
import com.xlollx.songport.sync.WatchedPlaylists
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The playlists a person keeps an eye on ([WatchedPlaylists]): their card on the page of the playlists'
 * news, the button on a playlist's page, /api/v1/watched and what `trackhop watch` uses.
 */
internal object WatchedServer {
    fun json(env: ServerEnv, w: WatchedPlaylist, l: WatchedPlaylists.Look?): JsonObject = buildJsonObject {
        put("service", w.provider); put("playlist", w.playlistId); put("name", w.name); put("since", w.since); put("lastLook", l?.at ?: 0)
        if (l != null && l.failing > 0) { put("failingSince", l.failing); put("why", l.why) }
    }

    /** Starts from a link, of any connected service, or from one of the lists [service] shows. */
    suspend fun add(web: Web, service: String?, playlist: String?, link: String?): WatchedPlaylist {
        val env = web.env
        if (!link.isNullOrBlank()) {
            val ref = PlaylistLinks.parse(link) ?: followed(link) ?: throw IllegalArgumentException(env.text("link_invalid"))
            val p = WatchedPlaylists.reader(env, ref.providerId, ref.playlistId) ?: throw IllegalArgumentException(env.text("link_not_connected", Providers.connectors().firstOrNull { it.serviceId == ref.providerId }?.displayName ?: ref.providerId))
            return WatchedPlaylists.add(env, p.id, ref.playlistId)
        }
        val p = service?.let { Providers.byId(it) }?.takeIf(web::usable) ?: throw IllegalArgumentException(tx("web_no_connected_service_with_that_id"))
        val all = p.libraryEntries(env, false) + p.playlists(env)
        val pl = all.firstOrNull { it.id == playlist } ?: all.filter { it.name.equals(playlist, ignoreCase = true) }.singleOrNull() ?: throw IllegalArgumentException(tx("web_has_no_playlist", p.label(env), playlist.orEmpty()))
        return WatchedPlaylists.add(env, p.id, pl.id, pl.name, pl.ownedByMe)
    }

    /** A short link (a share button's): where it lands. */
    private suspend fun followed(text: String): PlaylistLinks.Ref? {
        val url = Regex("""https?://[^\s<>"']+""").find(text)?.value ?: return null
        val landing = runCatching { com.xlollx.songport.net.Http.follow(url) }.getOrNull() ?: return null
        return PlaylistLinks.parse(landing.url) ?: PlaylistLinks.parseAll(landing.page).firstOrNull()
    }

    /** Looks at all of them now, in the background; null when it is already doing so. */
    fun look(env: ServerEnv): Tasks.Task? = Tasks.startOnce(env.text("watch_look"), PlaylistNews.PATH, { env.log("watch", it) }, env.owner, env.marks) { t ->
        val news = WatchedPlaylists.look(env, all = true) { i, of -> t.progress = env.text("finder_reading", i, of) }
        """<div class="card ok">${h(if (news == 0) env.text("watch_nothing") else env.text("notices_kind_watched") + ": $news")}</div><p><a href="${PlaylistNews.PATH}">${h(env.text("notices_title"))}</a></p>"""
    }
}

/** What came and went in a playlist the user keeps an eye on, on the page of the playlists' news; a new song goes to a playlist of theirs. */
internal fun Web.watchedRows(e: PlaylistNotices.Entry): String =
    PlaylistNews.songs(env, env.text("notices_came_list"), e.came, e.more('c')) { t -> """ · <a href="${h(addLinkTo(e.provider, t))}">${h(env.text("watch_add_song"))}</a>""" } +
        PlaylistNews.songs(env, env.text("notices_went_list"), e.went, e.more('w'))

/** A button of these cards. */
internal fun Web.watchedAction(r: Web.Req, @Suppress("UNUSED_PARAMETER") e: PlaylistNotices.Entry) = redirect(r.ex, PlaylistNews.PATH)

/** On the news page: the playlists kept an eye on, how the last look at each went, one more to add, and the way to stop. */
internal fun Web.watchCard(r: Web.Req): String {
    fun t(k: String, vararg x: Any) = h(env.text(k, *x))
    val all = WatchedPlaylists.list(env)
    val looks = WatchedPlaylists.looks(env).associateBy { it.ref }
    val body = StringBuilder("""<h2 id="watched">${t("watch_one")}</h2><p class="muted">${if (all.isEmpty()) t("watch_desc") else t("watch_count", all.size, WatchedPlaylists.MAX)}</p>""")
    for (w in all) {
        val l = looks[w.ref]
        val how = when { l == null -> ""; l.failing > 0 -> " · " + t("watch_failing", Html.date(l.failing), l.why); l.at > 0 -> " · " + t("watch_last", Html.date(l.at)); else -> "" }
        body.append("""<div class="card row"><div class="who">${logo(w.provider, 32)}<div><b>${h(w.name)}</b><br><span class="muted">${h(Providers.byId(w.provider)?.label(env) ?: w.provider)}$how</span></div></div>${Html.postButton(PlaylistNews.PATH, env.text("watch_stop"), "secondary", mapOf("action" to "unwatch", "service" to w.provider, "playlist" to w.playlistId))}</div>""")
    }
    if (all.isNotEmpty()) body.append("<p>${Html.postButton(PlaylistNews.PATH, env.text("watch_look"), "secondary", mapOf("action" to "look"))}</p>")
    if (all.size >= WatchedPlaylists.MAX) return body.append("""<p class="muted">${t("watch_full", WatchedPlaylists.MAX)}</p>""").toString()
    // A link, or a service and then one of its lists: two steps, without a script.
    val services = Providers.connectors().filter { it.requiresAuth && usable(it) && !it.linkOnly && !com.xlollx.songport.sync.RadioConnectors.isRadio(it.id) && it.id != com.xlollx.songport.sync.RadioConnectors.SHAZAM }
    val p = services.firstOrNull { it.id == r.query["watch"] }
    body.append("""<details class="card"${if (p != null || all.isEmpty()) " open" else ""}><summary><b>${t("watch_add")}</b></summary><p class="muted">${t("watch_add_desc")}</p>""")
    body.append("""<form method="post" action="${PlaylistNews.PATH}"><input type="hidden" name="action" value="watch"><label for="wl">${t("watch_link")}</label><input type="url" id="wl" name="link" placeholder="https://open.spotify.com/playlist/…" required><p><button>${t("watch_title")}</button></p></form>""")
    if (services.isNotEmpty()) body.append("""<form method="get" action="${PlaylistNews.PATH}#watched"><label for="ws">${t("connector_pick_title")}</label><select id="ws" name="watch">${services.joinToString("") { """<option value="${h(it.id)}"${if (it === p) " selected" else ""}>${h(it.label(env))}</option>""" }}</select> <button class="secondary">${th("diy_next")}</button></form>""")
    if (p != null) {
        WatchedPlaylists.limit(env, p.id)?.let { body.append("""<p class="warn">${h(it)}</p>""") }
        val lists = runCatching { runBlocking { p.playlists(env) } }.getOrElse { body.append("""<p class="err">${h(it.message)}</p>"""); emptyList() }
        body.append("""<div data-find-rows>""")
        lists.sortedBy { it.ownedByMe }.forEach { pl -> body.append("""<div class="row" style="margin:12px 0"><b>${h(pl.name)}</b>${watchButton(p, pl, PlaylistNews.PATH)}</div>""") }
        body.append("</div>")
    }
    return body.append("</details>").toString()
}

/** "Keep an eye on it" for one playlist, or why not, or the way to stop. [back]: where the answer is shown. */
internal fun Web.watchButton(p: MusicProvider, pl: Playlist, back: String): String {
    val fields = mapOf("service" to p.id, "playlist" to pl.id, "back" to back)
    if (WatchedPlaylists.has(env, p.id, pl.id)) return Html.postButton(PlaylistNews.PATH, env.text("watch_stop"), "secondary", fields + ("action" to "unwatch"))
    WatchedPlaylists.problem(env, p.id, pl.id, pl.name, pl.ownedByMe)?.let { return """<span class="muted">${h(it)}</span>""" }
    return Html.postButton(PlaylistNews.PATH, env.text("watch_title"), "secondary", fields + ("action" to "watch"))
}

/** The profile a pasted [link] belongs to; a playlist's link is one before it is anything else. */
private fun profileOf(link: String?): PublicProfiles.Ref? = if (link.isNullOrBlank() || PlaylistLinks.parse(link) != null) null else runBlocking { PublicProfiles.find(link) }

/** The buttons above, all sent to the news page; false for one of a news card. */
internal fun Web.watchPost(r: Web.Req): Boolean {
    // Only the playlist's own page or the news page: never an address from outside.
    val back = r.form["back"]?.takeIf { it.startsWith("/playlists/") } ?: PlaylistNews.PATH
    fun answer(r2: Result<String>) = redirect(r.ex, "$back?" + r2.fold({ "ok=${q(it)}" }, { "err=${q(it.message ?: tx("web_error"))}" }))
    when (r.form["action"]) {
        // A profile's link, in the same field: the page with its playlists.
        "watch" -> profileOf(r.form["link"])?.let { ref ->
            runCatching { PublicProfiles.readerOf(env, ref).id }.fold({ redirect(r.ex, "/playlists/${q(it)}?profile=${q(ref.id)}") }, { answer(Result.failure(it)) })
        } ?: answer(runCatching { env.text("watch_on", runBlocking { WatchedServer.add(this@watchPost, r.form["service"], r.form["playlist"], r.form["link"]) }.name) })
        "unwatch" -> {
            val w = WatchedPlaylists.list(env).firstOrNull { it.provider == r.form["service"] && it.playlistId == r.form["playlist"] }
            if (w != null) WatchedPlaylists.remove(env, w.provider, w.playlistId)
            answer(Result.success(env.text("watch_off", w?.name.orEmpty())))
        }
        "look" -> { val t = WatchedServer.look(env); redirect(r.ex, if (t == null) PlaylistNews.PATH else "/tools/task/${q(t.id)}") }
        else -> return false
    }
    return true
}

/** GET/POST /watched, POST /watched/look, DELETE /watched/{service}/{playlist}. False for any other call. */
internal fun Web.apiWatched(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "watched") return false
    when {
        rest.size == 1 && method == "GET" -> {
            val looks = WatchedPlaylists.looks(env).associateBy { it.ref }
            json(200, buildJsonObject { put("most", WatchedPlaylists.MAX); put("playlists", JsonArray(WatchedPlaylists.list(env).map { WatchedServer.json(env, it, looks[it.ref]) })) })
        }
        rest.size == 1 && method == "POST" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"service\", \"playlist\"} or {\"link\"}.") }
            runCatching { runBlocking { WatchedServer.add(this@apiWatched, b.text("service"), b.text("playlist"), b.text("link")) } }
                .onSuccess { json(201, WatchedServer.json(env, it, WatchedPlaylists.look(env, it))) }
                .onFailure { error(if (it is IllegalArgumentException) 400 else if (it is ProviderException) 409 else 502, it.message ?: tx("web_error")) }
        }
        rest == listOf("watched", "look") && method == "POST" -> { val t = WatchedServer.look(env) ?: return true.also { error(409, "Already looking.") }; json(202, buildJsonObject { put("task", t.id) }) }
        rest.size == 3 && method == "DELETE" -> if (WatchedPlaylists.remove(env, rest[1], rest[2])) json(200, buildJsonObject { put("deleted", rest[2]) }) else error(404, "Not one of the playlists kept an eye on: see GET /api/v1/watched.")
        else -> error(404, "Unknown call.")
    }
    return true
}
