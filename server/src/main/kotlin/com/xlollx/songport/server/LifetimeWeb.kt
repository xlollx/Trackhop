package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.ai.ArtistMixSource
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.HopbackLeftOut
import com.xlollx.songport.sync.ListeningExport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Lifetime stats (the app's LifetimePage, [ListeningExport]): the listening history you asked your
 * service for (Spotify's extended streaming history, YouTube's Takeout, Deezer's export), added up:
 * hours, songs, artists, the years, the hours of the day. Only the sums are kept; the listens
 * themselves stay in memory until Trackhop restarts, to be sent to ListenBrainz if you ask.
 */
internal object Lifetime {
    /** The last export's listens, per person, for "Send to ListenBrainz": never written to disk. */
    val plays = ConcurrentHashMap<String, List<ListeningExport.Play>>()

    fun read(env: ServerEnv, file: java.io.File): ListeningExport.Stats {
        val builder = ListeningExport.Builder()
        val all = ArrayList<ListeningExport.Play>()
        file.inputStream().use { ListeningExport.read(it) { p -> builder.add(p); all += p } }
        plays[env.owner] = all
        return builder.build().also { ListeningExport.keep(env, it) }
    }

    /** The stats as a picture to share (the app's story card, drawn as Hopback's here); null where it cannot be drawn. */
    fun png(s: ListeningExport.Stats): ByteArray? = ServerWrapped.inItsLetters {
        try {
            ServerWrapped.draw(ServerWrapped.Sheet(
                seed = s.topArtists.firstOrNull()?.name ?: "lifetime", mark = null, eyebrow = tx("lifetime_card_eyebrow"),
                headline = if (s.timed) "${"%,d".format(s.hours)} ${tx("lifetime_hours")}" else "${"%,d".format(s.plays)} ${tx("lifetime_plays")}",
                sub = if (s.from > 0) tx("lifetime_since", year(s.from)) else null,
                artistsTitle = tx("lifetime_top_artists"), artists = s.topArtists.map { it.name to amount(s, it.ms, it.plays) },
                songs = s.topTracks.map { Triple(it.title, it.artist, amount(s, it.ms, it.plays)) },
                facts = "${"%,d".format(s.artists)} ${tx("diary_stat_artists")}  ·  ${"%,d".format(s.tracks)} ${tx("lifetime_songs")}", foot = s.sources.joinToString(", "), site = "trackhop.org",
            ))
        } catch (e: Throwable) {
            if (e is VirtualMachineError) throw e
            null
        }
    }

    fun year(ms: Long): Int = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).year

    /** 21500 as "21.5k", as the app: a tile has little room. */
    fun compact(n: Long): String = if (n < 10_000) "%,d".format(n) else "%.1fk".format(n / 1000.0)

    fun amount(s: ListeningExport.Stats, ms: Long, n: Int) = if (s.timed) "${"%,d".format(ms / 3_600_000)} h" else "×${"%,d".format(n)}"
}

/** POST /tools/lifetime from the page: the export goes to disk as it arrives (it can be big), is read, and is deleted. */
internal fun Web.lifetimeUpload(ex: HttpExchange, type: String) {
    val dir = LibraryUploads.dir(env)
    val parts = try { MultipartToDisk.read(type, ex.requestBody, dir, LibraryUploads.budget(dir)) } catch (e: Exception) {
        return redirect(ex, "/tools/lifetime?err=${q(if (e is MultipartToDisk.TooLarge) tx("web_this_file_is_too_big_for") else tx("web_the_upload_stopped_before_the_end_3"))}")
    }
    val to = try {
        val f = parts.files["file"]
        if (f == null) "/tools/lifetime?err=${q(tx("web_choose_your_exports_file"))}"
        else runCatching { Lifetime.read(env, f.file) }.fold(
            { s -> "/tools/lifetime?ok=${q(tx("web_read_listens", "%,d".format(s.plays)))}" },
            { "/tools/lifetime?err=${q(if (it is ListeningExport.NotAnExport) tx("web_no_listening_history_in_this_file") else it.message ?: tx("web_error"))}" },
        )
    } finally {
        parts.files.values.forEach { it.file.delete() }
    }
    redirect(ex, to)
}

internal fun Web.lifetimePage(r: Web.Req, rest: List<String> = emptyList()) {
    val back = "/tools/lifetime"
    if (rest.isNotEmpty()) {
        val png = if (rest == listOf("card.png")) ListeningExport.kept(env)?.let { Lifetime.png(HopbackLeftOut.stats(it, HopbackLeftOut.rule(env))) } else null
        return if (png != null) sendBytes(r.ex, 200, png, "image/png") else send(r.ex, 404, errorPage(404))
    }
    if (r.method == "POST") {
        when (r.form["action"]) {
            "forget" -> { ListeningExport.keep(env, null); Lifetime.plays.remove(env.owner); return redirect(r.ex, "$back?ok=${q(tx("web_forgotten"))}") }
            "playlist" -> {
                val s = ListeningExport.kept(env) ?: return redirect(r.ex, back)
                val id = LocalFilesProvider.importTracks(env, tx("lifetime_playlist_name"), ListeningExport.topTracks(HopbackLeftOut.stats(s, HopbackLeftOut.rule(env))))
                // The source of a new sync, as in the app: the form asks where it goes.
                return redirect(r.ex, "/syncs/new?src=${LocalFilesProvider.id}&srcPlaylist=${q(id)}")
            }
            // How little the top artists are listened to: the app asks by itself after reading the file, here only when asked to.
            "niche" -> {
                if (ListeningExport.kept(env) == null) return redirect(r.ex, back)
                val task = Tasks.startOnce(tx("web_lifetime_niche_ask"), back, { env.log("lifetime", it) }, env.owner, env.marks) { t ->
                    val s = ListeningExport.kept(env)
                    val score = s?.let { ListeningExport.obscurity(env, it) { done, total -> t.progress = "$done / $total" } }
                    if (s != null && score != null && ListeningExport.kept(env) == s) ListeningExport.keep(env, s.copy(obscurity = score))
                    if (score == null) """<div class="card">${th("unmatched_no_results")}</div>""" else """<div class="card ok">${th("lifetime_niche")}: $score</div>"""
                } ?: return redirect(r.ex, "$back?err=${q(tx("web_already_sending"))}")
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
            "listenbrainz" -> {
                val token = ArtistMixSource.listenBrainzToken(env) ?: return redirect(r.ex, "$back?err=${q(tx("web_connect_listenbrainz_with_your_user"))}")
                val plays = Lifetime.plays[env.owner] ?: return redirect(r.ex, "$back?err=${q(tx("web_upload_the_export_again_its_listens"))}")
                val task = Tasks.startOnce(tx("web_sending_to_listenbrainz"), back, { env.log("lifetime", it) }, env.owner, env.marks) { t ->
                    val n = ListeningExport.submit(token, plays) { done, total -> t.progress = tx("web_sent_of", "%,d".format(done), "%,d".format(total)) }
                    """<div class="card ok">${th("web_listens_sent_to_listenbrainz", "%,d".format(n))}</div>"""
                } ?: return redirect(r.ex, "$back?err=${q(tx("web_already_sending"))}")
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
        }
        return redirect(r.ex, back)
    }
    val body = StringBuilder(LIFETIME_CSS).append(notice(r))
        .append("""<div class="lt-intro"><span aria-hidden="true">${PhoneLook.icon("bars")}</span><p class="muted">${th("web_your_whole_listening_history_added")}</p></div>""")
    val s = ListeningExport.kept(env)?.let { HopbackLeftOut.stats(it, HopbackLeftOut.rule(env)) }
    if (s == null) {
        body.append("""<div class="lt-note">${PhoneLook.icon("info")}<span>${th("lifetime_steps").replace("\n", "<br>")}</span></div><ul class="lt-how">""")
        listOf("lifetime_how_spotify" to ListeningExport.HOW_SPOTIFY, "lifetime_how_youtube" to ListeningExport.HOW_YOUTUBE, "lifetime_how_deezer" to ListeningExport.HOW_DEEZER, "lifetime_how_apple" to ListeningExport.HOW_APPLE)
            .forEach { (name, url) -> body.append("""<li><a href="$url" target="_blank" rel="noopener noreferrer"><span>${th(name)}</span><b>${th("lifetime_request")}</b></a></li>""") }
        body.append("</ul>").append(lifetimeOpen(tx("lifetime_open"), "")).append("""<p class="muted">${th("web_lifetime_private")}</p>""")
    } else body.append(lifetimeFigures(s, back))
    // The other way, from a Hopback's page to here: hopbackMore.
    if (Features.v2) body.append(discoverLink("/tools/hopback", ServerWrapped.NAME, "play", tx("lifetime_to_hopback")))
    send(r.ex, 200, page(tx("discover_lifetime_title"), body.toString()))
}

/** The page of the figures [s], in the app's order: since when, the tiles, the hours of the day, the artists, the songs, the years, what to do with them. */
private fun Web.lifetimeFigures(s: ListeningExport.Stats, back: String): String = buildString {
    append("""<h2 class="lt-since">${h(listOfNotNull(if (s.from > 0) tx("lifetime_since", Lifetime.year(s.from)) else null, s.sources.joinToString(", ")).joinToString(" · "))}</h2><div class="lt-tiles">""")
    fun tile(value: String, label: String) = append("""<p><b>${h(value)}</b><span>${th(label)}</span></p>""")
    if (s.timed) tile("%,d".format(s.hours), "lifetime_hours") else tile(Lifetime.compact(s.plays.toLong()), "lifetime_plays")
    tile("%,d".format(s.artists), "diary_stat_artists")
    tile(Lifetime.compact(s.tracks.toLong()), "lifetime_songs")
    s.obscurity?.let { tile("$it", "lifetime_niche") }
    append("</div>")
    if (HopbackLeftOut.list(env).isNotEmpty()) append("""<p class="muted" id="lt-whole">${th("lifetime_left_out_note")}</p>""")
    append(if (s.obscurity != null) """<p class="muted">${th("lifetime_niche_note")}</p>"""
        else """<div class="lt-niche">${Html.postButton(back, tx("web_lifetime_niche_ask"), "secondary", mapOf("action" to "niche"))}<span class="muted">${th("web_lifetime_niche_from")}</span></div>""")
    val most = (s.clock.maxOrNull() ?: 0).coerceAtLeast(1)
    append("""<div class="card"><h3>${th("lifetime_clock")}</h3><div class="lt-clock" aria-hidden="true">${s.clock.joinToString("") { """<i style="height:${(it * 100 / most).coerceIn(3, 100)}%"></i>""" }}</div>""")
    append("""<div class="lt-hours muted" aria-hidden="true"><span>0</span><span>6</span><span>12</span><span>18</span><span>24</span></div></div>""")
    if (s.topArtists.isNotEmpty()) {
        val top = s.topArtists.take(8)
        val max = top.maxOf { s.weight(it) }.coerceAtLeast(1)
        append("""<div class="card" id="lt-artists"><h3>${th("lifetime_top_artists")}</h3><ul class="lt-bars">""")
        top.forEach { a -> append("""<li><b>${h(a.name)}</b><span class="lt-bar" aria-hidden="true"><i style="width:${(s.weight(a) * 100 / max).coerceIn(2, 100)}%"></i></span><span class="muted">${Lifetime.amount(s, a.ms, a.plays)}</span>${leaveOutMenu(a.name, "", "lifetime")}</li>""") }
        append("</ul></div>")
    }
    if (s.topTracks.isNotEmpty()) {
        append("""<div class="card" id="lt-songs"><h3>${th("discover_wrapped_top_tracks")}</h3><ol class="hb-rows">""")
        s.topTracks.take(10).forEach { t -> append("""<li><span><b>${h(t.title)}</b><br><span class="muted">${h(t.artist)} · ${Lifetime.amount(s, t.ms, t.plays)}</span></span>${leaveOutMenu(t.artist, t.title, "lifetime")}</li>""") }
        append("</ol></div>").append(ROWS_CSS)
    }
    if (s.years.isNotEmpty()) {
        append("""<details class="lt-more" id="lt-years"><summary>${th("diary_card_by_year")}</summary><ul>""")
        s.years.asReversed().forEach { y -> append("""<li><b>${y.year}</b><span class="muted">${h(listOf(Lifetime.amount(s, y.ms, y.plays), y.artist).filter { it.isNotBlank() }.joinToString(" · "))}</span></li>""") }
        append("""</ul></details><details class="lt-more"><summary>${th("lifetime_year_songs")}</summary><ul>""")
        s.years.asReversed().forEach { y -> y.song?.let { append("""<li><b>${y.year}</b><span class="muted">${h("${it.title} · ${it.artist}")}</span>${leaveOutMenu(it.artist, it.title, "lifetime")}</li>""") } }
        append("</ul></details>")
    }
    append("""<div class="lt-two"><a class="button secondary" id="lt-card" href="$back/card.png" download="trackhop-lifetime.png">${th("lifetime_card")}</a>${Html.postButton(back, tx("lifetime_playlist"), "", mapOf("action" to "playlist"))}</div>""")
    if (Features.v2) append(leftOutList("lifetime"))
    val plays = Lifetime.plays[env.owner]
    append("""<div class="card" id="lt-lb"><h3>${th("lifetime_lb_title")}</h3><p class="muted">${th("lifetime_lb_desc")}</p>""")
    append(when {
        ArtistMixSource.listenBrainzToken(env) == null -> "<p>${th("web_connect_listenbrainz_with_your_user")}</p>"
        plays == null -> "<p>${th("lifetime_lb_reopen")}</p>"
        else -> Html.postButton(back, tx("lifetime_lb_title"), "secondary", mapOf("action" to "listenbrainz"),
            confirm = tx("lifetime_lb_confirm", plays.count { it.at > 0 && (it.ms == 0L || it.ms >= ListeningExport.MIN_MS) }))
    })
    append("""</div><div class="lt-end">${lifetimeOpen(tx("lifetime_another"), " secondary")}${Html.postButton(back, tx("lifetime_forget"), "secondary", mapOf("action" to "forget"))}</div>""")
}

/** The button that chooses the export's file and sends it, as the app's opens it; without scripts, the field and its button. */
private fun Web.lifetimeOpen(label: String, style: String): String =
    """<form method="post" action="/tools/lifetime" enctype="multipart/form-data" class="lt-open"><input type="file" name="file" id="lt-file" required aria-label="${th("web_your_export_zip_json_xlsx_or")}">""" +
        """<button class="lt-go$style" data-wait="${th("web_lifetime_reading")}">${h(label)}</button></form><script>(function(){const f=document.querySelector('.lt-open'),i=f.file,b=f.querySelector('button');i.className='sr';i.tabIndex=-1;b.type='button';""" +
        """b.onclick=()=>i.click();i.onchange=()=>{if(i.files.length){b.disabled=true;b.textContent=b.dataset.wait;f.submit()}};addEventListener('pageshow',e=>{if(e.persisted)location.reload()})})()</script>"""

/** The way from one Discover tool to another, as the app's ToolLink: its picture and name, and what is there. */
internal fun Web.discoverLink(href: String, name: String, icon: String, text: String): String =
    """<div class="card lt-link"><a class="irow" href="$href"><span class="mk-s">${PhoneLook.icon(icon)}</span><span><b>${h(name)}</b><small>${h(text)}</small></span><i class="open" aria-hidden="true"></i></a></div>"""

private const val LIFETIME_CSS = "<style>.lt-intro{display:flex;align-items:center;gap:12px;margin:0 0 14px}.lt-intro span{flex:none;display:flex;align-items:center;justify-content:center;width:40px;height:40px;border-radius:12px;color:#fff;background:linear-gradient(135deg,#0d47a1,#1565c0 55%,#6a1b9a)}.lt-intro .mi{width:22px;height:22px}.lt-intro p{margin:0}.lt-note{display:flex;gap:10px;align-items:center;margin:0 0 12px;padding:10px 12px;border-radius:14px;background:var(--surface-2);font-size:14px;line-height:1.45}.lt-note .mi{flex:none;width:18px;height:18px}" +
    ".lt-how{list-style:none;margin:0 0 14px;padding:0}.lt-how a{display:flex;align-items:center;gap:10px;min-height:48px;padding:4px 0;color:var(--ink);text-decoration:none}.lt-how span{flex:1;min-width:0;overflow-wrap:anywhere}.lt-how b{color:var(--link);font-weight:600;font-size:14px;text-align:end}" +
    ".lt-open{position:relative;margin:0 0 12px}.lt-open .sr.sr{width:1px;min-width:0;height:1px;min-height:0;padding:0}.lt-open .lt-go:not(.secondary){width:100%;min-height:52px;background:#1565c0;color:#fff}.lt-since.lt-since.lt-since{margin:0 0 12px;font-size:17px;color:var(--ink)}" +
    ".lt-tiles{display:grid;grid-auto-flow:column;grid-auto-columns:minmax(0,1fr);gap:8px;margin:0 0 12px}.lt-tiles p{margin:0;padding:12px 6px;border-radius:18px;background:var(--surface);text-align:center;min-width:0}.lt-tiles b{display:block;font-size:24px;line-height:1.3;overflow-wrap:anywhere}.lt-tiles span{font-size:12px;color:var(--ink-3)}" +
    ".lt-clock{display:flex;align-items:flex-end;gap:2px;height:72px;margin:10px 0 4px}.lt-clock i{flex:1;border-radius:3px;background:#1565c0}.lt-hours{display:flex;justify-content:space-between;font-size:11px}" +
    ".lt-bars{list-style:none;margin:0;padding:0}.lt-bars li{display:flex;align-items:center;gap:8px;min-height:44px}.lt-bars b{flex:0 0 38%;max-width:220px;font-weight:400;overflow-wrap:anywhere}.lt-bar{flex:1;height:10px;border-radius:5px;background:var(--surface-2);overflow:hidden}.lt-bar i{display:block;height:100%;border-radius:5px;background:#1565c0}" +
    ".lt-more>summary{display:flex;align-items:center;min-height:48px;font-weight:600;cursor:pointer;list-style:none}.lt-more>summary::-webkit-details-marker{display:none}.lt-more>summary::after{content:\"\";flex:none;width:8px;height:8px;margin:-4px 8px 0 auto;border:solid var(--ink-3);border-width:0 2px 2px 0;transform:rotate(45deg)}.lt-more[open]>summary::after{margin-top:4px;transform:rotate(225deg)}.lt-more>ul{list-style:none;margin:0;padding:0}.lt-more li{display:flex;align-items:center;gap:8px;min-height:36px}.lt-more li>span{flex:1;min-width:0;overflow-wrap:anywhere}" +
    ".lt-two{display:grid;grid-template-columns:1fr 1fr;gap:8px;margin:10px 0 14px}.lt-two form,.lt-two .button,.lt-two button{width:100%;margin:0;box-sizing:border-box;text-align:center}.lt-end{display:flex;flex-wrap:wrap;gap:8px;margin:0 0 12px}.lt-end form{margin:0}.lt-niche{margin:0 0 12px}.lt-niche form{margin:0 0 4px}.lt-niche .muted{font-size:13px}</style>"

/** GET /tools/lifetime (the sums kept), PUT /tools/lifetime (an export as the body), DELETE (forget). */
internal fun Web.apiLifetime(ex: HttpExchange, method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("tools", "lifetime")) return false
    when (method) {
        "GET" -> json(200, ListeningExport.kept(env)?.let { Json.encodeToJsonElement(ListeningExport.Stats.serializer(), it) } ?: JsonNull)
        "PUT", "POST" -> {
            val dir = LibraryUploads.dir(env).apply { mkdirs() }
            // Within the space uploads may take, as the form's upload is.
            val budget = LibraryUploads.budget(dir)
            val tmp = java.io.File.createTempFile("export", ".bin", dir)
            try {
                val copied = ex.requestBody.use { inp -> tmp.outputStream().use { copyAtMost(inp, it, budget) } }
                if (copied > budget) return true.also { error(413, "This file is too big for the space left here.") }
                val s = runCatching { Lifetime.read(env, tmp) }.getOrElse { return true.also { _ -> error(400, if (it is ListeningExport.NotAnExport) "No listening history in this file." else it.message ?: tx("web_error")) } }
                json(200, Json.encodeToJsonElement(ListeningExport.Stats.serializer(), s))
            } finally { tmp.delete() }
        }
        "DELETE" -> { ListeningExport.keep(env, null); Lifetime.plays.remove(env.owner); json(200, buildJsonObject { put("forgotten", true) }) }
        else -> error(405, "GET, PUT or DELETE.")
    }
    return true
}
