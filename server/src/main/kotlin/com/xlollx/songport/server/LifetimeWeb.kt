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
 * All-time stats (the app's LifetimePage, [ListeningExport]): the listening history you asked your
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
                val id = LocalFilesProvider.importTracks(env, tx("web_all_time_top_songs"), ListeningExport.topTracks(HopbackLeftOut.stats(s, HopbackLeftOut.rule(env))))
                return redirect(r.ex, "/connectors/csv?ok=${q(tx("web_saved_as_the_file_playlist", id))}")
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
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${th("web_ask_your_service_for_your_data")}</p>""")
    body.append("""<form method="post" action="$back" enctype="multipart/form-data" class="card"><label>${th("web_your_export_zip_json_xlsx_or")}</label><input type="file" name="file" required><p><button>${th("web_read_it")}</button></p></form>""")
    val s = ListeningExport.kept(env)?.let { HopbackLeftOut.stats(it, HopbackLeftOut.rule(env)) }
    if (s != null) {
        val from = if (s.from > 0) Lifetime.year(s.from).toString() else "?"
        body.append("""<div class="card"><h3>${th("web_since", h(s.sources.joinToString(", ")), from)}</h3><div class="stats">""")
        body.append(if (s.timed) """<p class="stat"><b>${"%,d".format(s.hours)} h</b><span class="muted">${th("web_played")}</span></p>""" else """<p class="stat"><b>${"%,d".format(s.plays)}</b><span class="muted">${th("lifetime_plays")}</span></p>""")
        body.append("""<p class="stat"><b>${"%,d".format(s.tracks)}</b><span class="muted">${th("lifetime_songs")}</span></p><p class="stat"><b>${"%,d".format(s.artists)}</b><span class="muted">${th("diary_stat_artists")}</span></p></div>""")
        if (HopbackLeftOut.list(env).isNotEmpty()) body.append("""<p class="muted" id="lt-whole">${th("lifetime_left_out_note")}</p>""")
        body.append("""<h3>${th("discover_wrapped_top_artists")}</h3><ol class="hb-rows">${s.topArtists.take(10).withIndex().joinToString("") { (i, a) -> "<li><span>${i + 1}. ${h(a.name)} <span class=\"muted\">· ${Lifetime.amount(s, a.ms, a.plays)}</span></span>${leaveOutMenu(a.name, "", "lifetime")}</li>" }}</ol>""")
        body.append("""<h3>${th("discover_wrapped_top_tracks")}</h3><ol class="hb-rows">${s.topTracks.take(10).withIndex().joinToString("") { (i, t) -> "<li><span>${i + 1}. ${h(t.artist)} – ${h(t.title)} <span class=\"muted\">· ${Lifetime.amount(s, t.ms, t.plays)}</span></span>${leaveOutMenu(t.artist, t.title, "lifetime")}</li>" }}</ol>$ROWS_CSS""")
        if (s.years.isNotEmpty()) body.append("""<h3>${th("diary_card_by_year")}</h3><ul>${s.years.joinToString("") { y -> "<li><b>${y.year}</b> ${Lifetime.amount(s, y.ms, y.plays)}${if (y.artist.isNotBlank()) " · ${h(y.artist)}" else ""}${y.song?.let { " · ${h(it.title)}" } ?: ""}</li>" }}</ul>""")
        body.append("""<div class="actions"><a class="button" id="lt-card" href="$back/card.png" download="trackhop-lifetime.png">${th("lifetime_card")}</a> ${Html.postButton(back, tx("web_save_the_top_songs_as_a"), "secondary", mapOf("action" to "playlist"))}""")
        if (ArtistMixSource.listenBrainzToken(env) != null && Lifetime.plays[env.owner] != null) body.append(" " + Html.postButton(back, tx("web_send_the_listens_to_listenbrainz"), "secondary", mapOf("action" to "listenbrainz"), confirm = tx("web_send_every_listen_of_the_export")))
        body.append(" " + Html.postButton(back, tx("saved_matches_forget_short"), "danger", mapOf("action" to "forget")) + "</div></div>")
    }
    if (Features.v2 && s != null) body.append(leaveChristmasOut(s.topTracks.map { it.title } + s.years.mapNotNull { it.song?.title }, "lifetime"))
    if (Features.v2) body.append(leftOutList("lifetime"))
    // The other way, from a Hopback's page to here: hopbackMore.
    if (Features.v2) body.append("""<div class="card"><h3><a href="/tools/hopback">${h(ServerWrapped.NAME)}</a></h3><p class="muted">${th("lifetime_to_hopback")}</p></div>""")
    send(r.ex, 200, page(tx("web_all_time_stats"), body.toString()))
}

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
