package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.CreditWords
import com.xlollx.songport.sync.MusicBrainz
import com.xlollx.songport.sync.SongCredits
import com.xlollx.songport.sync.SongFinder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Who made this song? (the app's Discover › Who made this song?, [SongCredits]): the page /tools/credits, the API's
 * /credits and what the command line (trackhop credits) and the assistants use. A song of the user's is named by its
 * playlist and its id there, and taken from the copy Trackhop keeps; any other by its MusicBrainz id.
 */
internal object CreditsServer {
    const val PATH = "/tools/credits"

    /** The page of a song of the user's, as a playlist's copy has it. */
    fun of(service: String, playlist: String, track: String, position: Int): String =
        "$PATH?service=${enc(service)}&playlist=${enc(playlist)}&track=${enc(track)}&position=$position"

    /** On a song's row: a small mark that opens its page. */
    fun mark(service: String, playlist: String, t: Track): String =
        """ <a class="cr-m" href="${h(of(service, playlist, t.id, 0))}" title="${th("credits_title")}" aria-label="${h(tx("credits_title") + " " + t.title)}">${ToolIcons.svg("groups")}</a>"""
    const val MARK_STYLE = """<style>.cr-m{display:inline-flex;align-items:center;justify-content:center;min-width:44px;min-height:32px;vertical-align:middle;color:var(--ink-3)}.cr-m svg{width:20px;height:20px}.cr-m:hover{color:var(--link)}</style>"""

    /** That song: from the copy kept of the playlist, or from the playlist itself when none is (a page of it has just been read). */
    fun song(env: ServerEnv, service: String?, playlist: String?, track: String, position: Int): Track =
        SongFinder.entry(env, service.orEmpty(), playlist.orEmpty(), track, position)
            ?: Providers.byId(service.orEmpty())?.let { p -> runBlocking { p.tracks(env, playlist.orEmpty()) }.firstOrNull { it.id == track } }
            ?: throw IllegalArgumentException(tx("web_that_song_is_not_in_what"))

    fun enc(s: String): String = java.net.URLEncoder.encode(s, Charsets.UTF_8)

    fun recording(r: SongCredits.Recording): JsonObject = buildJsonObject {
        put("id", r.id); put("title", r.title); put("artist", r.artist); put("album", r.album); put("durationMs", r.durationMs); put("note", r.note); put("url", SongCredits.link(r))
    }

    fun json(env: ServerEnv, a: SongCredits.Answer, asked: Track?): JsonObject = buildJsonObject {
        a.song?.let { put("song", recording(it)); put("by", a.by.name.lowercase()) }
        put("sure", a.sure)
        put("says", JsonArray(listOfNotNull(a.song?.let { CreditWords.how(env, a) }, CreditWords.nobody(env, a)).map(::JsonPrimitive)))
        put("people", JsonArray(a.credits.groupBy { it.id }.map { (id, l) ->
            buildJsonObject {
                put("id", id); put("name", l[0].name)
                put("roles", JsonArray(l.map { c -> buildJsonObject { put("role", c.role.name.lowercase()); if (c.extra.isNotEmpty()) put("extra", c.extra) } }))
            }
        }))
        put("others", JsonArray(a.others.map(::recording)))
        if (a.song == null && asked != null && asked.title.isNotBlank()) put("addUrl", MusicBrainz.addLink(asked))
    }

    fun json(env: ServerEnv, p: SongCredits.Person, f: SongCredits.Found): JsonObject = buildJsonObject {
        put("id", p.id); put("name", p.name); put("note", p.note); put("url", SongCredits.link(p)); put("playlists", f.lists)
        put("songs", JsonArray(f.songs.map { m ->
            buildJsonObject { put("artist", m.track.artistLine); put("title", m.track.title); put("roles", JsonArray(m.roles.sorted().map { JsonPrimitive(it.name.lowercase()) })); put("sure", m.sure); put("in", m.lists) }
        }))
        put("toCheck", f.toCheck.size)
        put("says", JsonArray(listOfNotNull(CreditWords.looked(env, f), CreditWords.left(env, f)).map(::JsonPrimitive)))
    }

    /** Asks for the credits of the next songs that may be theirs, in the background; null when it is already doing so. */
    fun check(env: ServerEnv, p: SongCredits.Person, back: String): Tasks.Task? =
        Tasks.startOnce(env.text("credits_title"), "$PATH/${p.id}", { env.log("credits", it) }, env.owner, env.marks) { t ->
            val c = SongCredits.check(env, SongCredits.mine(env, p)) { done, of -> t.progress = env.text("credits_checking", done, of) }
            val f = SongCredits.mine(env, p)
            """<div class="card${if (c.why == null) " ok" else ""}">${h(c.why ?: env.text("credits_checking", c.looked, c.looked))}</div><p><a href="${h(back)}">${h(p.name)}</a> <span class="muted">· ${f.songs.size}</span></p>"""
        }

    fun person(env: ServerEnv, id: String, again: Boolean = false): SongCredits.Person? = runBlocking { SongCredits.person(env, id, again) }
}

private const val CREDITS_STYLE = """<style>.wt a.wt-s{display:flex;align-items:center;gap:12px;color:var(--ink);text-decoration:none}.wt a.wt-s>span{flex:1;min-width:0}.wt a.wt-s::after{content:"";flex:none;width:9px;height:9px;margin:0 4px;border:solid var(--ink-3);border-width:2px 2px 0 0;transform:rotate(45deg)}
[dir=rtl] .wt a.wt-s::after{transform:rotate(-135deg)}.wt a.wt-s:focus-visible{outline:3px solid var(--link);outline-offset:-3px}.wt-do{display:flex;flex-wrap:wrap;gap:10px;margin:14px 0 0}.wt-do form{margin:0}.wt-s.wt-e{flex-wrap:wrap}.wt-s.wt-e>span{flex:1 1 9rem}.wt-by{margin:0 4px 14px;overflow-wrap:anywhere}.wt-by h2{margin:0}.wt-by p{margin:4px 0 0}</style>"""

/** GET/POST /tools/credits: the search, a song's page, a person's page. */
internal fun Web.creditsPage(r: Web.Req) {
    fun t(k: String, vararg x: Any) = h(env.text(k, *x))
    val form = if (r.method == "POST") r.form else r.query
    val title = env.text("credits_title")
    val here = CreditsServer.PATH
    val person = form["person"]
    val id = form["id"]?.takeIf { form["track"] == null }
    val track = form["track"]
    val words = form["q"].orEmpty().trim()
    fun row(href: String, name: String, line: String) = """<a class="wt-s" href="${h(href)}"><span><b>${h(name)}</b>${if (line.isBlank()) "" else "<small>${h(line)}</small>"}</span></a>"""
    fun at(x: SongCredits.Recording) = "$here?id=${q(x.id)}"
    fun out(link: String, text: String, look: String = "secondary") = """<a class="button $look" href="${h(link)}" target="_blank" rel="noopener">$text</a>"""
    fun show(body: String, back: String? = null) = send(r.ex, 200, page(title, ToolLook.look(CREDITS_STYLE + notice(r) + body), back = back))
    // MusicBrainz did not answer: said on the page, with the way to ask again.
    fun <T> asked(what: () -> T): T? = runCatching(what).getOrElse { e ->
        val again = if (r.method == "GET") r.ex.requestURI.rawQuery.orEmpty() else form.filterKeys { it != "do" && it != "again" && it != "pick" }.entries.joinToString("&") { (k, v) -> "$k=${q(v)}" }
        show("""<div class="card err"><p>${h(e.message ?: tx("web_error"))}</p><p><a class="button" href="${h("$here?$again")}">${t("net_try_again")}</a></p></div>""", back = here)
        null
    }

    if (person != null) {
        val from = form["from"].orEmpty()
        val self = "$here?person=${q(person)}" + if (from.isEmpty()) "" else "&from=${q(from)}"
        val back = here + if (from.isEmpty()) "" else "?$from"
        val answer = asked { listOf(CreditsServer.person(env, person)) } ?: return
        val p = answer[0] ?: return show("""<div class="card">${t("credits_search_none")}</div>""", back)
        if (r.method == "POST") {
            val task = CreditsServer.check(env, p, self) ?: return redirect(r.ex, "$self&err=${q(env.text("loading"))}")
            return redirect(r.ex, "/tools/task/${q(task.id)}")
        }
        val f = SongCredits.mine(env, p)
        val body = StringBuilder("""<div class="wt-by"><h2>${h(p.name)}</h2>${if (p.note.isBlank()) "" else """<p class="muted">${h(p.note)}</p>"""}</div>""")
        body.append("""<h3 class="wt-t">${t("credits_yours")}</h3>""")
        if (f.songs.isEmpty()) body.append("""<div class="card">${t("credits_yours_none", p.name)}</div>""")
        else body.append(ToolLook.rows(f.songs.map { m -> ToolLook.song(m.track.title, CreditWords.mine(env, m, f.lists)) }))
        CreditWords.left(env, f)?.let { body.append("""<div class="card wt-gap"><p>${h(it)}</p><div class="wt-do">${Html.postButton(here, CreditWords.check(env, f), "", mapOf("do" to "check", "person" to p.id, "from" to from))}</div></div>""") }
        body.append("""<div class="wt-do">${out(SongCredits.link(p), t("credits_open"))}</div>""")
        body.append(ToolLook.about(h(CreditWords.looked(env, f)), """<a href="${SongFinderServer.PATH}">${t("finder_reread")}</a>"""))
        return show(body.toString(), back)
    }

    if (track != null || id != null) {
        val song = if (track == null) null else runCatching { CreditsServer.song(env, form["service"], form["playlist"], track, form["position"]?.toIntOrNull() ?: 0) }.getOrElse { return redirect(r.ex, "$here?err=${q(it.message ?: tx("web_error"))}") }
        val self = if (track == null) "id=${q(id!!)}" else CreditsServer.of(form["service"].orEmpty(), form["playlist"].orEmpty(), track, form["position"]?.toIntOrNull() ?: 0).substringAfter('?')
        val a = asked {
            runBlocking {
                when {
                    r.method != "POST" || form["do"] == "again" -> if (song != null) SongCredits.of(env, song, form["service"], again = r.method == "POST") else SongCredits.byId(env, id!!, again = r.method == "POST")
                    song != null -> SongCredits.pick(env, song, form["pick"].orEmpty(), form["service"])
                    else -> SongCredits.byId(env, id!!)
                }
            }
        } ?: return
        if (r.method == "POST") return redirect(r.ex, "$here?$self")
        val shown = a.song
        val body = StringBuilder("""<div class="wt-by"><h2>${h(song?.title ?: shown?.title ?: title)}</h2><p class="muted">${h(if (shown != null && a.sure) CreditWords.line(shown) else song?.let { listOf(it.artistLine, it.album).filter { x -> x.isNotBlank() }.joinToString(" · ") }.orEmpty())}</p></div>""")
        if (a.credits.isNotEmpty()) body.append(ToolLook.rows(CreditWords.rows(env, a).map { row("$here?person=${q(it.id)}&from=${q(self)}", it.name, it.did) }))
        val why = CreditWords.nobody(env, a)
        if (why != null) body.append("""<div class="card"><p>${h(why)}</p><div class="wt-do">${if (shown != null) out(SongCredits.link(shown), t("credits_add_names"), "") else if (song != null) out(MusicBrainz.addLink(song), t("mb_add"), "") else ""}</div></div>""")
        if (shown != null) body.append("""<div class="card wt-gap"><p>${h(CreditWords.how(env, a))}</p>${if (a.sure) "" else """<p><b>${h(shown.title)}</b><br><span class="muted">${h(CreditWords.line(shown))}</span></p>"""}</div>""")
        if (a.others.isNotEmpty()) body.append("""<h3 class="wt-t">${t("credits_others")}</h3>""").append(ToolLook.rows(a.others.map { o ->
            if (song == null) row(at(o), o.title, CreditWords.line(o))
            else ToolLook.song(o.title, CreditWords.line(o), Html.postButton(here, env.text("credits_this"), "secondary", mapOf("do" to "pick", "pick" to o.id, "service" to form["service"].orEmpty(), "playlist" to form["playlist"].orEmpty(), "track" to track!!, "position" to form["position"].orEmpty())))
        }))
        val same = if (song == null) mapOf("id" to id!!) else mapOf("service" to form["service"].orEmpty(), "playlist" to form["playlist"].orEmpty(), "track" to track!!, "position" to form["position"].orEmpty())
        body.append("""<div class="wt-do">${if (shown != null && why == null) out(SongCredits.link(shown), t("credits_open")) else ""}${Html.postButton(here, env.text("twins_look_again"), "secondary", mapOf("do" to "again") + same)}</div>""")
        return show(body.toString(), here)
    }

    SongFinder.seed(env)
    val mine = SongFinder.search(env, words)
    val body = StringBuilder("""<form method="get" action="$here" class="card"><label for="cq">${t("finder_hint")}</label><input type="text" id="cq" name="q" value="${h(words)}" autofocus><p><button>${t("library_search")}</button></p></form>""")
    if (words.isNotEmpty()) {
        if (mine.songs.isNotEmpty()) body.append("""<h3 class="wt-t">${t("credits_yours")}</h3>""").append(ToolLook.rows(mine.songs.map { s ->
            val p = s.places.first { it.track == s.track }
            row(CreditsServer.of(p.list.provider, p.list.playlistId, p.track.id, p.position), s.track.title, listOf(s.track.artistLine, env.plural("finder_in", mine.lists, s.lists, mine.lists)).filter { it.isNotBlank() }.joinToString(" · "))
        })) else if (mine.lists > 0) body.append("""<div class="card">${t("finder_none", mine.lists)}</div>""")
        if (r.query["mb"] == "1") {
            val found = asked { runBlocking { SongCredits.search(env, words) } } ?: return
            body.append("""<h3 class="wt-t">MusicBrainz</h3>""").append(if (found.isEmpty()) """<div class="card">${t("credits_search_none")}</div>""" else ToolLook.rows(found.map { row(at(it), it.title, CreditWords.line(it)) }))
        } else body.append("""<div class="wt-do"><a class="button secondary" href="$here?q=${q(words)}&amp;mb=1">${t("credits_search")}</a></div>""")
    }
    show(body.toString() + ToolLook.about(t("credits_intro")))
}

/** GET /credits, GET /credits/people/{id}, POST /credits/people/{id}/check. False for any other call. */
internal fun Web.apiCredits(method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "credits") return false
    val again = query["again"] == "true"
    fun fail(e: Throwable) = error(if (e is IllegalArgumentException) 400 else 502, e.message ?: tx("web_error"))
    when {
        rest.size == 1 && method == "GET" -> runCatching {
            val words = query["q"]?.trim().orEmpty(); val code = query["isrc"]?.trim().orEmpty(); val id = query["id"]?.trim().orEmpty()
            val at = if (query["track"] == null) null else CreditsServer.song(env, query["service"], query["playlist"], query["track"]!!, query["position"]?.toIntOrNull() ?: 0) to query["service"]
            runBlocking {
                when {
                    at != null -> SongCredits.of(env, at.first, at.second, again) to at.first
                    id.isNotEmpty() -> SongCredits.byId(env, id, again) to null
                    code.isNotEmpty() -> Track("", "", isrc = code).let { SongCredits.of(env, it, again = again) to it }
                    words.isNotEmpty() -> {
                        SongFinder.seed(env)
                        val s = SongFinder.search(env, words).songs.firstOrNull()
                        if (s != null) SongCredits.of(env, s.track, s.places.first { it.track == s.track }.list.provider, again) to s.track
                        else SongCredits.Answer(null, SongCredits.By.NAME, false, others = SongCredits.search(env, words)) to null
                    }
                    else -> throw IllegalArgumentException("Say which song: ?q=<title, artist>, ?isrc=, ?id=<MusicBrainz recording>, or ?service=&playlist=&track= as GET /where names it.")
                }
            }
        }.onSuccess { (a, t) -> json(200, CreditsServer.json(env, a, t)) }.onFailure(::fail)
        rest.size in 3..4 && rest[1] == "people" -> runCatching { listOf(CreditsServer.person(env, rest[2], again && method == "GET")) }.onFailure(::fail).onSuccess { (p) ->
            when {
                p == null -> error(404, "MusicBrainz has nobody with that id.")
                rest.size == 3 && method == "GET" -> json(200, CreditsServer.json(env, p, SongCredits.mine(env, p)))
                rest.size == 4 && rest[3] == "check" && method == "POST" -> CreditsServer.check(env, p, "${CreditsServer.PATH}?person=${CreditsServer.enc(p.id)}")
                    ?.let { t -> json(202, buildJsonObject { put("task", t.id) }) } ?: error(409, "Already checking.")
                else -> error(404, "Unknown call.")
            }
        }
        else -> error(404, "Unknown call.")
    }
    return true
}
