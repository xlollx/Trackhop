package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.HopbackLeftOut
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What stands under a Hopback, as in the app ([HopbackMonth]): its month next to the one before, its songs sent to a
 * service as a playlist, and the way to the lifetime stats. The API's, the command line's and the assistants' too.
 */
internal object ServerHopbackMonth {
    /** The monthly notice of [month] ([com.xlollx.songport.sync.HopbackNotice]): on the Notifications page, and through the channels that take it. */
    fun tell(env: ServerEnv, month: java.time.YearMonth) {
        val notice = com.xlollx.songport.sync.HopbackNotice
        val m = notice.message(env, month, env.locale)
        val to = notice.channels(env)
        if (to.isEmpty()) Notify.remember(env, notice.KIND, m, notice.TARGET, emptyList())
        else Notify.sendAll(env, to, m.copy(text = m.text + "\n" + env.baseUrl.trimEnd('/') + "/tools/hopback"), notice.KIND, notice.TARGET)
    }

    /** "+120", "−45", "±0": the plays more or fewer than the month before. */
    fun signed(n: Int): String = HopbackMonth.sign(n) + "%,d".format(kotlin.math.abs(n))

    /** "Plays: 1,234. The month before: 1,100 (+134)." and who was played most then; none where the service does not tell. */
    fun lines(w: Wrapped.Saved): List<String> {
        val c = HopbackMonth.change(w) ?: return emptyList()
        return listOfNotNull(
            tx("hopback_vs_plays", "%,d".format(c.plays), "%,d".format(c.before), signed(c.more)),
            c.topBefore?.let { tx("hopback_vs_artist", it) },
        )
    }

    /** The playlist's name when none is given: "Hopback · Last month · 30 Dec 2026". */
    fun name(w: Wrapped.Saved): String =
        listOfNotNull(ServerWrapped.NAME, Listening.Period.of(w.period)?.let { ServerWrapped.periodLabel(it) }, day(w.madeAt)).joinToString(" · ")

    private fun day(ms: Long): String = day(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
    private fun day(d: java.time.LocalDate): String =
        d.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(Language.locale))

    /** "These figures: Last.fm · 30 Nov 2026 – 30 Dec 2026 · plays counted"; null for one of playlists, which names what it read. */
    fun covers(w: Wrapped.Saved): String? {
        val c = HopbackMonth.cover(w) ?: return null
        val from = c.from; val to = c.to
        val span = when {
            to == null -> if (c.how == HopbackMonth.How.LATEST) null else tx("hopback_covers_latest")
            from == null -> tx("hopback_covers_start", day(to))
            c.about -> tx("hopback_covers_about", day(from), day(to))
            else -> "${day(from)} – ${day(to)}"
        }
        val how = when (c.how) {
            HopbackMonth.How.COUNTED -> tx("hopback_covers_counted"); HopbackMonth.How.RANKED -> tx("hopback_covers_ranked"); HopbackMonth.How.LATEST -> tx("hopback_covers_recent")
        }
        return tx("hopback_covers", listOfNotNull(c.service, span, how).joinToString(" · "))
    }

    fun leftOutJson(env: ServerEnv): JsonArray = JsonArray(HopbackLeftOut.list(env).map { e ->
        buildJsonObject { put("id", e.id); put("artist", e.artist); put("title", e.title.ifEmpty { null }?.let { JsonPrimitive(it) } ?: JsonNull) }
    })

    fun changeJson(w: Wrapped.Saved): JsonElement = HopbackMonth.change(w)?.let { c ->
        buildJsonObject { put("plays", c.plays); put("playsBefore", c.before); put("difference", c.more); put("topArtistBefore", c.topBefore?.let { JsonPrimitive(it) } ?: JsonNull) }
    } ?: JsonNull

    fun songsJson(env: ServerEnv, w: Wrapped.Saved): JsonObject = buildJsonObject {
        put("hopback", w.id); put("name", name(w))
        put("songs", JsonArray(HopbackMonth.songs(env, w.id).map { t ->
            buildJsonObject {
                put("title", t.title); put("artists", JsonArray(t.artists.map { JsonPrimitive(it) })); put("album", t.album)
                put("isrc", t.isrc?.let { JsonPrimitive(it) } ?: JsonNull)
            }
        }))
    }
}

/** [w]'s songs as a File playlist, sent once to the service [to]; only the File playlist when [to] is empty or "csv". Its name, and the transfer. */
internal fun Web.hopbackPlaylist(w: Wrapped.Saved, to: String, name: String = ""): Pair<String, SyncJob?> {
    val songs = HopbackMonth.songs(env, w.id)
    if (songs.isEmpty()) throw IllegalArgumentException(if (HopbackMonth.tooOld(env, w)) tx("hopback_songs_old") else tx("web_error"))
    val here = to.isBlank() || to == LocalFilesProvider.id
    if (!here && !canTransferTo(to)) throw IllegalArgumentException(tx("web_pick_a_connected_service_that_can_2"))
    val title = name.trim().ifEmpty { ServerHopbackMonth.name(w) }
    val file = LocalFilesProvider.importTracks(env, title, songs)
    env.log("hopback", "${songs.size} songs of ${w.id} saved as a File playlist")
    return file to if (here) null else transferOnce(file, title, to)
}

/** The switch of the monthly notice, off until it is turned on. On an iPhone nothing runs while Trackhop is closed: it says when it comes there. */
internal fun Web.hopbackNoticeCard(): String {
    val on = com.xlollx.songport.sync.HopbackNotice.on(env)
    val where = tx(if (Auth.appRedirect != null) "web_hopback_notice_iphone" else "web_hopback_notice_where")
    return """<div class="card set-c" id="hb-notice"><form method="post" action="/tools/hopback/notice"><label class="check sw set-r">${PhoneLook.icon("bell")}<span class="set-t"><b>${th("hopback_notice_title")}</b><small>${th("hopback_notice_note")} ${h(where)}</small></span>""" +
        """<input type="checkbox" name="notice"${if (on) " checked" else ""} onchange="this.form.submit()"></label><noscript><p><button>${th("web_lidarr_save")}</button></p></noscript></form></div>"""
}

/** Under the story of [w], in the order of the app: the month before, its songs as a playlist, what is left out, the lifetime stats. */
internal fun Web.hopbackMore(w: Wrapped.Saved): String = buildString {
    val at = "/tools/hopback/${q(w.id)}/"
    ServerHopbackMonth.covers(w)?.let { append("""<p class="muted" id="hb-covers">${h(it)}</p>""") }
    append(hopbackRows(w))
    val lines = ServerHopbackMonth.lines(w)
    if (lines.isNotEmpty()) append("""<div class="card" id="hb-before"><h3>${th("hopback_vs_title")}</h3>${lines.joinToString("") { "<p>${h(it)}</p>" }}</div>""")
    val songs = HopbackMonth.songs(env, w.id)
    if (songs.isNotEmpty()) {
        val services = transferTargets().map { it.id to it.label(env) } + (LocalFilesProvider.id to label(LocalFilesProvider.id))
        // One only: nothing to pick, as in the app.
        val tiles = services.joinToString("") { (id, name) -> """<label class="tile-s"><input class="sr" type="radio" name="to" value="${h(id)}" required${if (services.size == 1) " checked" else ""}>${logo(id, 48)}<i class="tk" aria-hidden="true">${PhoneLook.icon("check")}</i><span>${h(name)}</span></label>""" }
        append("""<div class="card" id="hb-songs"><h3>${th("hopback_songs_title")}</h3><p class="muted">${thp("hopback_songs_desc", songs.size, songs.size)}</p>""")
        append("""<form method="post" action="${at}playlist"><div class="strip" role="radiogroup" aria-label="${th("web_make_it_a_playlist_on")}">$tiles</div><button class="hb-go">${th("setlists_make_go")}</button></form></div>$TILES_CSS""")
    } else if (HopbackMonth.tooOld(env, w)) append("""<p class="muted">${th("hopback_songs_old")}</p>""")
    append(leftOutList(w.id))
    append(discoverLink("/tools/lifetime", tx("discover_lifetime_title"), "bars", tx("hopback_to_lifetime")))
}

/** The services as round tiles, as the app's ServicePicker: the one picked has its ring and its tick. */
private const val TILES_CSS = "<style>.strip .tile-s{position:relative;cursor:pointer}.tile-s input:checked~.logo{outline:3px solid var(--accent);outline-offset:2px}.tile-s input:checked~span{font-weight:700}.tile-s input:focus-visible~.logo{outline:3px solid var(--link);outline-offset:2px}.tile-s .tk{display:none;position:absolute;top:0;right:8px;width:20px;height:20px;border-radius:50%;background:var(--ink);color:var(--bg)}.tile-s input:checked~.tk{display:flex;align-items:center;justify-content:center}.tk .mi{width:14px;height:14px}.hb-go.hb-go.hb-go.hb-go{width:100%;min-height:52px;background:#6b4bd8;color:#fff}</style>"

internal const val ROWS_CSS = "<style>.hb-rows{list-style:none;margin:0;padding:0}.hb-rows li{display:flex;align-items:center;gap:10px;padding:6px 0;min-height:44px}.hb-rows li>span:first-child{flex:1;min-width:0;overflow-wrap:anywhere}</style>"

/** A row's menu: the song, or its artist, left out of the figures; [from] is where the page goes back to (a Hopback's id, or "lifetime"). */
internal fun Web.leaveOutMenu(artist: String, title: String, from: String): String {
    fun post(label: String, song: String) = """<form method="post" action="/tools/hopback/left-out"><input type="hidden" name="from" value="${h(from)}"><input type="hidden" name="artist" value="${h(artist)}">""" +
        """<input type="hidden" name="title" value="${h(song)}"><button>${PhoneLook.icon("block")}<span>${h(label)}</span></button></form>"""
    val name = title.ifEmpty { artist }
    val items = (if (title.isEmpty()) "" else post(tx("hopback_leave_song"), title)) + post(tx("hopback_leave_artist"), "")
    return """<details class="mo"><summary aria-label="${th("more_actions")}: ${h(name)}">${PhoneLook.icon("more")}</summary><div class="menu"><b class="t">${h(name)}</b>$items</div></details>"""
}

/** What is left out, each with "Put back"; nothing when nothing is. */
internal fun Web.leftOutList(from: String): String {
    val list = HopbackLeftOut.list(env).ifEmpty { return "" }
    return """<div class="card" id="hb-left"><h3>${th("hopback_left_title")}</h3><p class="muted">${th("hopback_left_desc")}</p><ul class="hb-rows">""" + list.joinToString("") { e ->
        val name = if (e.title.isEmpty()) """<b>${h(e.artist)}</b> <span class="muted">· ${th("hopback_left_whole")}</span>""" else """<b>${h(e.title)}</b> <span class="muted">${h(e.artist)}</span>"""
        "<li><span>$name</span>" + Html.postButton("/tools/hopback/left-out", tx("hopback_left_back"), "secondary", mapOf("from" to from, "back" to e.id)) + "</li>"
    } + "</ul></div>$ROWS_CSS"
}

/** The top artists and songs of [w] as rows with their menu. */
private fun Web.hopbackRows(w: Wrapped.Saved): String = buildString {
    fun rows(title: String, rows: List<Triple<String, String, String>>) {
        if (rows.isEmpty()) return
        append("""<h3>${h(title)}</h3><ol class="hb-rows">""")
        rows.forEachIndexed { i, (artist, song, count) ->
            val name = if (song.isEmpty()) "<b>${h(artist)}</b>" else """<b>${h(song)}</b> <span class="muted">${h(artist)}</span>"""
            append("""<li><span>${i + 1}. $name${if (count.isEmpty()) "" else """ <span class="muted">· ${h(count)}</span>"""}</span>${leaveOutMenu(artist, song, w.id)}</li>""")
        }
        append("</ol>")
    }
    if (w.topArtists.isNotEmpty() || w.topTracks.isNotEmpty()) {
        append("""<div class="card" id="hb-rows">""")
        rows(ServerWrapped.artistsTitle(w), w.topArtists.filter { it.name.isNotBlank() }.map { Triple(it.name, "", ServerWrapped.artistCount(w, it).orEmpty()) })
        rows(tx("discover_wrapped_top_tracks"), w.topTracks.map { Triple(it.artist, it.title, if (it.plays > 0) ServerWrapped.plays(it.plays) else "") })
        append("</div>").append(ROWS_CSS)
    }
}

/** POST /tools/hopback/left-out from a page: a song or an artist left out, or the one named "back" put back. */
internal fun Web.leftOutAction(r: Web.Req) {
    val from = r.form["from"].orEmpty()
    val to = if (from == "lifetime") "/tools/lifetime" else ServerWrapped.find(env, from)?.let { "/tools/hopback/${q(it.id)}" } ?: "/tools/hopback"
    r.form["back"]?.takeIf { it.isNotBlank() }?.let { HopbackLeftOut.putBack(env, it); return redirect(r.ex, to) }
    val e = HopbackLeftOut.Entry(r.form["artist"].orEmpty().trim(), r.form["title"].orEmpty().trim())
    if (e.artist.isEmpty()) return redirect(r.ex, "$to?err=${q(tx("web_error"))}")
    HopbackLeftOut.leaveOut(env, e)
    redirect(r.ex, "$to?ok=${q(tx("hopback_left_done", e.title.ifEmpty { e.artist }))}")
}

/** GET and POST /hopback/left-out, DELETE /hopback/left-out/{entry}; false for the other calls. */
internal fun Web.apiLeftOut(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    fun answer() = json(200, buildJsonObject { put("leftOut", ServerHopbackMonth.leftOutJson(env)) })
    when {
        rest.isEmpty() && method == "GET" -> answer()
        rest.isEmpty() && method == "POST" -> {
            val b = body() ?: JsonObject(emptyMap())
            val e = HopbackLeftOut.Entry(b.text("artist").orEmpty().trim(), b.text("title").orEmpty().trim())
            if (e.artist.isEmpty()) return true.also { error(400, "\"artist\" is needed; with \"title\", only that song is left out.") }
            HopbackLeftOut.leaveOut(env, e); answer()
        }
        rest.size == 1 && method == "DELETE" -> if (HopbackLeftOut.putBack(env, rest[0])) answer() else error(404, "Nothing left out has that id: see GET /api/v1/hopback/left-out.")
        else -> return false
    }
    return true
}

/** GET /hopback/{hopback}/songs and POST /hopback/{hopback}/playlist; false for the other calls. */
internal fun Web.apiHopbackSongs(method: String, w: Wrapped.Saved, what: String, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    when {
        what == "songs" && method == "GET" -> json(200, ServerHopbackMonth.songsJson(env, w))
        what == "playlist" && method == "POST" -> {
            if (HopbackMonth.songs(env, w.id).isEmpty())
                return true.also { error(409, "This Hopback's songs were not kept: it was made from playlists, from artists alone, or before Trackhop kept them. Make a new one from a listening service.") }
            val b = body() ?: JsonObject(emptyMap())
            val (file, job) = try { hopbackPlaylist(w, b.text("to").orEmpty(), b.text("name").orEmpty()) }
                catch (e: IllegalArgumentException) { return true.also { error(400, e.message ?: "Wrong request.") } }
            json(if (job == null) 200 else 202, buildJsonObject { put("file", file); put("transfer", job?.let { transferJson(it) } ?: JsonNull) })
        }
        else -> return false
    }
    return true
}
