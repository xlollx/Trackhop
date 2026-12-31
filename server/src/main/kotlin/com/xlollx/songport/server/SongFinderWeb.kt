package com.xlollx.songport.server

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.FinderWords
import com.xlollx.songport.sync.SongFinder
import com.xlollx.songport.sync.TrackLinks
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Where is this song? (the app's Tools › Where is this song?, [SongFinder]): the page /tools/where, the
 * API's /where and what the command line (trackhop where) and the assistants use. A song is named by its
 * playlist and its id there, and taken from the copy Trackhop keeps: never from what a page or a script sends.
 */
internal object SongFinderServer {
    const val PATH = "/tools/where"

    fun json(env: ServerEnv, a: SongFinder.Answer): JsonObject = buildJsonObject {
        put("playlists", a.lists); put("oldest", a.oldest); put("old", a.old); put("more", a.more)
        put("notes", JsonArray(FinderWords.notes(env, a).map(::JsonPrimitive)))
        put("songs", JsonArray(a.songs.map { s ->
            buildJsonObject {
                put("artist", s.track.artistLine); put("title", s.track.title); put("in", s.lists)
                put("places", JsonArray(s.places.map { p -> buildJsonObject { list(this, p.list); put("position", p.position); put("track", trackRef(p.track)); if (p.other.isNotEmpty()) put("otherVersion", p.other) } }))
                put("missing", JsonArray(s.missing.map { k -> buildJsonObject { list(this, k) } }))
            }
        }))
    }

    private fun list(o: kotlinx.serialization.json.JsonObjectBuilder, k: SongFinder.Known) {
        o.put("service", k.provider); o.put("playlist", k.playlistId); o.put("name", k.name); o.put("readAt", k.readAt)
    }

    /** Reads the playlists again in the background, once at a time; null when it is already doing so. */
    fun refresh(env: ServerEnv, service: String?): Tasks.Task? =
        Tasks.startOnce(env.text("finder_reread"), PATH, { env.log("finder", it) }, env.owner, env.marks) { t ->
            t.progress = env.text("finder_reading", 0, 0)
            val r = SongFinder.refresh(env, service) { done, of -> t.progress = env.text("finder_reading", done, of) }
            """<div class="card ok">${h(FinderWords.refreshed(env, r))}</div><p><a href="$PATH">${h(env.text("finder_label"))}</a></p>"""
        }

    /** The song [id] as a playlist's copy has it, or why there is none. */
    fun song(env: ServerEnv, service: String?, playlist: String?, id: String?, position: Int): Track =
        SongFinder.entry(env, service.orEmpty(), playlist.orEmpty(), id.orEmpty(), position)
            ?: throw IllegalArgumentException(tx("web_that_song_is_not_in_what"))
}

/** GET/POST /tools/where. */
internal fun Web.songFinderPage(r: Web.Req) {
    val title = env.text("finder_label")
    if (r.method == "POST") return finderPost(r)
    val query = r.query["q"].orEmpty().trim()
    SongFinder.seed(env)
    val a = SongFinder.search(env, query)
    val body = StringBuilder(notice(r))
    fun t(k: String, vararg x: Any) = h(env.text(k, *x))
    body.append("""<form method="get" action="${SongFinderServer.PATH}" class="card"><label for="fq">${t("finder_hint")}</label><input type="text" id="fq" name="q" value="${h(query)}" autofocus><p><button>${t("library_search")}</button></p></form>""")
    when {
        a.lists == 0 -> body.append("""<div class="card">${t("finder_empty")}</div>""")
        query.isEmpty() -> body.append("""<p class="muted">${t("finder_about")}</p>""")
        a.songs.isEmpty() -> body.append("""<div class="card">${t("finder_none", a.lists)}</div>""")
    }
    a.songs.forEachIndexed { i, s ->
        body.append("""<details class="card"${if (i == 0) " open" else ""}><summary><b>${h(s.track.artistLine)} – ${h(s.track.title)}</b> <span class="muted">· ${h(env.plural("finder_in", a.lists, s.lists, a.lists))}</span></summary>""")
        fun row(k: SongFinder.Known, under: String, button: String) =
            """<div class="row" style="margin:12px 0"><div class="who">${logo(k.provider, 32)}<div><a href="/playlists/${q(k.provider)}/${q(k.playlistId)}"><b>${h(k.name)}</b></a><br><span class="muted">${h(under).replace("\n", "<br>")}</span></div></div>$button</div>"""
        s.places.forEach { p ->
            body.append(row(p.list, FinderWords.place(env, p), Html.postButton(SongFinderServer.PATH, env.text("remove"), "secondary", mapOf("do" to "remove", "q" to query, "service" to p.list.provider, "playlist" to p.list.playlistId, "track" to p.track.id, "position" to p.position.toString()))))
        }
        if (s.missing.isNotEmpty()) body.append("<h3>${t("finder_missing")}</h3>")
        val one = s.places.first { it.track == s.track }
        val from = mapOf("fromService" to one.list.provider, "fromPlaylist" to one.list.playlistId, "track" to one.track.id, "position" to one.position.toString())
        s.missing.forEach { k -> body.append(row(k, FinderWords.missing(env, k), Html.postButton(SongFinderServer.PATH, env.text("watch_add_song"), "secondary", mapOf("do" to "add", "q" to query, "service" to k.provider, "playlist" to k.playlistId) + from))) }
        body.append("""<p><a href="${addLinkTo(one.list.provider, one.track)}">${t("finder_another")}</a> · <a href="${h(CreditsServer.of(one.list.provider, one.list.playlistId, one.track.id, one.position))}">${t("credits_title")}</a></p></details>""")
    }
    FinderWords.notes(env, a).forEach { body.append("""<p class="muted">${h(it)}</p>""") }
    val cost = SongFinder.youtubeCost(env)
    body.append("""<p>${Html.postButton(SongFinderServer.PATH, env.text("finder_reread"), if (a.lists == 0) "" else "secondary", mapOf("do" to "read"))}</p>${if (cost > 0) """<p class="muted">${t("finder_youtube", cost)}</p>""" else ""}""")
    send(r.ex, 200, page(title, body.toString()))
}

/** The page that puts a song into a playlist of any service, on this one: by its link where it has one, else by its name. */
internal fun Web.addLinkTo(provider: String, t: Track): String {
    val link = TrackLinks.url(Providers.byId(provider)?.serviceId ?: provider, t.id)
    return "/tools/addlink?" + if (link != null) "link=${q(link)}" else "song=${q(listOf(t.artistLine, t.title).filter { it.isNotBlank() }.joinToString(" - "))}"
}

/** Taking a song out or adding it: the playlist is read as it is now and the question asked; with "yes" it is done. */
private fun Web.finderPost(r: Web.Req) {
    val back = SongFinderServer.PATH + "?q=${q(r.form["q"].orEmpty())}"
    if (r.form["do"] == "read") {
        val task = SongFinderServer.refresh(env, null) ?: return redirect(r.ex, "$back&err=${q(env.text("finder_reread") + "…")}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val service = r.form["service"].orEmpty(); val playlist = r.form["playlist"].orEmpty(); val position = r.form["position"]?.toIntOrNull() ?: 0
    val add = r.form["do"] == "add"
    val yes = r.form["yes"] == "1"
    val said = runCatching {
        if (add) {
            val song = SongFinderServer.song(env, r.form["fromService"], r.form["fromPlaylist"], r.form["track"], position)
            val a = runBlocking { SongFinder.adding(env, service, playlist, song, r.form["fromService"].orEmpty()) }
            FinderWords.refusal(env, a)?.let { throw ProviderException(it) }
            if (!yes) return ask(r, back, listOf(env.text("finder_add_ask", a.track.toString(), a.list.name)), env.text("watch_add_song"), "")
            // Only the song the question named: found another one meanwhile, it is asked again.
            if (a.track!!.id != r.form["found"]) return ask(r, back, listOf(env.text("finder_add_ask", a.track.toString(), a.list.name)), env.text("watch_add_song"), "", a.track!!.id)
            env.text(if (runBlocking { SongFinder.add(env, service, playlist, a.track!!) }) "share_track_added" else "finder_already", a.list.name)
        } else {
            val song = SongFinderServer.song(env, service, playlist, r.form["track"], position)
            if (yes) env.text(if (runBlocking { SongFinder.remove(env, service, playlist, song, position) }) "finder_removed" else "finder_not_there", r.form["name"].orEmpty())
            else {
                val m = runBlocking { SongFinder.removal(env, service, playlist, song, position) }
                FinderWords.refusal(env, m)?.let { throw ProviderException(it) }
                return ask(r, back, FinderWords.ask(env, m), env.text("remove"), "danger", position = m.position, name = m.list.name)
            }
        }
    }
    redirect(r.ex, back + said.fold({ "&ok=${q(it)}" }, { "&err=${q(it.message ?: tx("web_error"))}" }))
}

/** The question, with what follows from a yes; the form that asked it travels in it. */
private fun Web.ask(r: Web.Req, back: String, lines: List<String>, yes: String, look: String, found: String? = null, position: Int? = null, name: String? = null) {
    val fields = r.form.filterKeys { it in setOf("do", "q", "service", "playlist", "track", "position", "fromService", "fromPlaylist") } + mapOf("yes" to "1") +
        listOfNotNull(found?.let { "found" to it }, position?.let { "position" to it.toString() }, name?.let { "name" to it })
    send(r.ex, 200, page(env.text("finder_label"), """<div class="card"><p><b>${h(lines.first())}</b></p>${lines.drop(1).joinToString("") { "<p>${h(it)}</p>" }}<div class="actions">${Html.postButton(SongFinderServer.PATH, yes, look, fields)} <a class="button secondary" href="${h(back)}">${h(env.text("cancel"))}</a></div></div>"""))
}

/**
 * GET /where?q=, POST /where/refresh, POST /where/remove, POST /where/add. The last two say what would happen,
 * and do it only with "confirm": true. False for any other call.
 */
internal fun Web.apiWhere(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "where") return false
    if (rest.size == 1 && method == "GET") {
        val words = query["q"]?.trim().orEmpty().ifEmpty { return true.also { error(400, "Say what to look for: GET /api/v1/where?q=<title, artist>.") } }
        SongFinder.seed(env)
        json(200, SongFinderServer.json(env, SongFinder.search(env, words)))
        return true
    }
    if (rest.size != 2 || method != "POST") return true.also { error(404, "Unknown call.") }
    val b = body() ?: return true.also { error(400, "Send JSON: see GET /api/v1.") }
    fun fail(e: Throwable) = error(if (e is IllegalArgumentException) 400 else 409, e.message ?: tx("web_error"))
    when (rest[1]) {
        "refresh" -> {
            val service = b.text("service")
            if (service != null && SongFinder.services(env).none { it.id == service }) return true.also { error(404, "No connected service with that id.") }
            val t = SongFinderServer.refresh(env, service) ?: return true.also { error(409, "Already reading.") }
            json(202, buildJsonObject { put("task", t.id) })
        }
        "remove" -> runCatching {
            val service = b.text("service"); val playlist = b.text("playlist"); val position = b.number("position") ?: 0
            val song = SongFinderServer.song(env, service, playlist, b.text("track"), position)
            val m = runBlocking { SongFinder.removal(env, service!!, playlist!!, song, position) }
            FinderWords.refusal(env, m)?.let { throw ProviderException(it) }
            val done = b.flag("confirm") == true && runBlocking { SongFinder.remove(env, service!!, playlist!!, m.entry!!, m.position) }
            buildJsonObject {
                put("done", done); put("track", trackRef(m.entry!!)); put("position", m.position); put("copies", if (m.all) m.copies else 1)
                put("putBackBy", JsonArray(m.putBack.map(::JsonPrimitive))); put("reaches", JsonArray(m.reach.map(::JsonPrimitive)))
                put("says", if (done) env.text("finder_removed", m.list.name) else FinderWords.ask(env, m).joinToString(" "))
            }
        }.onSuccess { json(200, it) }.onFailure(::fail)
        "add" -> runCatching {
            val from = b["from"] as? JsonObject ?: throw IllegalArgumentException("\"from\" says where the song is: {\"service\", \"playlist\", \"track\"}, as GET /where gave it.")
            val song = SongFinderServer.song(env, from.text("service"), from.text("playlist"), from.text("track"), 0)
            val service = b.text("service") ?: throw IllegalArgumentException("\"service\" is needed."); val playlist = b.text("playlist") ?: throw IllegalArgumentException("\"playlist\" is needed.")
            val a = runBlocking { SongFinder.adding(env, service, playlist, song, from.text("service")!!) }
            FinderWords.refusal(env, a)?.let { throw ProviderException(it) }
            val done = b.flag("confirm") == true && runBlocking { SongFinder.add(env, service, playlist, a.track!!) }
            buildJsonObject { put("done", done); put("track", trackRef(a.track!!)); put("says", env.text(if (done) "share_track_added" else "finder_add_ask", *(if (done) arrayOf<Any>(a.list.name) else arrayOf<Any>(a.track.toString(), a.list.name)))) }
        }.onSuccess { json(200, it) }.onFailure(::fail)
        else -> error(404, "Unknown call.")
    }
    return true
}
