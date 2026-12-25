package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.RadioSource
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.RadioTitles
import java.util.UUID

/** The radio's mark on a radio sync's card, as the AI's sparkles mark an AI playlist. */
internal val RADIO_ICON get() = """<svg class="kind" viewBox="0 0 24 24" width="18" height="18" aria-label="${th("radio_badge_desc")}" role="img"><path fill="currentColor" d="M3.24 6.15C2.51 6.43 2 7.17 2 8v12c0 1.1.89 2 2 2h16c1.11 0 2-.9 2-2V8c0-1.11-.89-2-2-2H8.3l8.26-3.34L15.88 1 3.24 6.15zM7 20c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3zm13-8h-2v-2h-2v2H4V8h16v4z"/></svg>"""

/** The AI's sparkles on a playlist written by the user's AI, as in the app. */
internal val AI_ICON get() = """<svg class="kind" viewBox="0 0 24 24" width="18" height="18" aria-label="${th("ai_badge_desc")}" role="img"><path fill="currentColor" d="M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z"/></svg>"""

private val DAY_NAMES get() = java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, Language.locale) }

private fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
private fun minutes(v: String?): Int? = v?.trim()?.let { Regex("""^(\d{1,2}):(\d{2})$""").find(it) }?.let { m ->
    val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
    if (h in 0..23 && mi in 0..59) h * 60 + mi else null
}

/** The days and hours fields, filled from [r] (a new sync: every day, 08:00 to 10:00). */
internal fun radioWindowFields(r: RadioSource?): String {
    val days = r?.days ?: (1..7).toList()
    val boxes = DAY_NAMES.mapIndexed { i, n -> """<label class="check inline"><input type="checkbox" name="day${i + 1}"${if (i + 1 in days) " checked" else ""}> $n</label>""" }.joinToString(" ")
    return """<label>${th("radio_days")}</label><div>$boxes</div>
<label>${th("transfer_from")}</label><input type="time" name="start" value="${hm(r?.startMinute ?: 8 * 60)}" required>
<label>${th("transfer_to")}</label><input type="time" name="end" value="${hm(r?.endMinute ?: 10 * 60)}" required>
<p class="muted">${th("web_the_same_time_twice_listens_all")}</p>"""
}

/** The window from a submitted form, or an error message. */
internal fun radioWindow(form: Map<String, String>, base: RadioSource): Pair<RadioSource?, String?> {
    val days = (1..7).filter { form["day$it"] == "on" }
    if (days.isEmpty()) return null to tx("radio_window_no_day")
    val start = minutes(form["start"]) ?: return null to tx("web_the_start_time_is_hh_mm")
    val end = minutes(form["end"]) ?: return null to tx("web_the_end_time_is_hh_mm")
    return base.copy(days = days, startMinute = start, endMinute = end) to null
}

/**
 * New radio sync, in three steps on one page: find the station (by name in the radio directory, or
 * its stream's address), pick the service to save the songs to, then the playlist and the hours.
 */
internal fun Web.radioNew(r: Web.Req) {
    val body = StringBuilder(notice(r))
    // From a radio connector (Services, one per station): its station, already chosen.
    val connector = r.query["connector"]?.let { Providers.byId(it) as? com.xlollx.songport.providers.RadioProvider }
    val fromConnector = connector?.station(env)
    val station = fromConnector?.station ?: r.query["station"].orEmpty()
    val stream = fromConnector?.stream ?: r.query["stream"].orEmpty()
    val homepage = fromConnector?.homepage ?: r.query["homepage"].orEmpty()
    body.append("""<div class="card"><p>${th("web_trackhop_listens_to_a_radio_in", RADIO_ICON)}</p></div>""")
    if (stream.isEmpty()) {
        // The stations already added (Services): one tap, no search.
        val mine = Providers.connectors().filterIsInstance<com.xlollx.songport.providers.RadioProvider>().filter { it.station(env) != null }
        if (mine.isNotEmpty()) body.append("""<div class="card"><h3>${th("web_your_stations")}</h3>${mine.joinToString(" ") { """<a class="button secondary" href="/syncs/radio?connector=${q(it.id)}">${h(it.label(env))}</a>""" }}<p class="muted">${th("web_or_find_another_one_below_it")}</p></div>""")
        val q = r.query["q"].orEmpty()
        body.append("""<form method="get" action="/syncs/radio" class="card"><label>${th("radio_search_label")}</label><input type="search" name="q" value="${h(q)}" placeholder="${th("radio_search_hint")}" required><p><button>${th("unmatched_search")}</button></p></form>""")
        if (q.isNotBlank()) {
            val found = runCatching { RadioBrowser.search(q) }
            found.exceptionOrNull()?.let { body.append("""<div class="card err">${h(it.message)}</div>""") }
            val list = found.getOrDefault(emptyList())
            if (found.isSuccess && list.isEmpty()) body.append("""<p class="muted">${th("radio_search_none")}</p>""")
            for (s in list) {
                val link = "/syncs/radio?station=${q(s.name)}&stream=${q(s.stream)}&homepage=${q(s.homepage)}"
                body.append("""<div class="card"><div class="row"><div><b>${h(s.name)}</b><br><span class="muted">${h(listOf(s.country, s.codec, if (s.bitrate > 0) "${s.bitrate} kbps" else "").filter { it.isNotBlank() }.joinToString(" · "))}</span></div><div class="actions"><a class="button" href="$link">${th("web_choose")}</a></div></div></div>""")
            }
        }
        body.append("""<form method="get" action="/syncs/radio" class="card"><label>${th("web_or_the_streams_address")}</label><input type="url" name="stream" placeholder="https://…/stream.mp3" required><label>${th("radio_station_name")}</label><input type="text" name="station" required><p><button class="secondary">${th("radio_use_stream")}</button></p></form>""")
        return send(r.ex, 200, page(tx("web_new_radio_sync_2"), body.toString()))
    }
    val connected = Providers.connectors().filter { (!it.requiresAuth || it.isConnected(env)) && it.canWrite }
    val dst = r.query["dst"]?.let { Providers.byId(it) }
    val keep = """<input type="hidden" name="station" value="${h(station)}"><input type="hidden" name="stream" value="${h(stream)}"><input type="hidden" name="homepage" value="${h(homepage)}">""" +
        (connector?.let { """<input type="hidden" name="connector" value="${h(it.id)}">""" } ?: "")
    body.append("""<div class="card"><p>$RADIO_ICON <b>${h(connector?.label(env)?.takeIf { it != station }?.let { "$it · $station" } ?: station)}</b><br><span class="muted">${h(stream)}</span></p><a href="/syncs/radio">${th("radio_another")}</a></div>""")
    if (dst == null) {
        val options = connected.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
        body.append("""<form method="get" action="/syncs/radio" class="card">$keep<label>${th("web_save_the_songs_to")}</label><select name="dst">$options</select><p><button>${th("diy_next")}</button></p></form>""")
        return send(r.ex, 200, page(tx("web_new_radio_sync_2"), body.toString()))
    }
    val lists = runCatching { runBlocking { dst.libraryEntries(env, true) + dst.playlists(env).filter { it.ownedByMe } } }
    lists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(dst.label(env))}: ${h(it.message)}</div>""") }
    fun opts(ps: List<Playlist>) = ps.joinToString("") { """<option value="${h(it.id)}">${h(it.name)}</option>""" }
    body.append(
        """<form method="post" action="/syncs/radio" class="card">$keep<input type="hidden" name="dst" value="${h(dst.id)}">
<label>${th("web_playlist_on", h(dst.label(env)))}</label><select name="dstPlaylist" data-find>${if (dst.canCreatePlaylists) """<option value="">${th("web_a_new_playlist_radio", station)}</option>""" else ""}${opts(lists.getOrDefault(emptyList()))}</select>
${synologyField(dst)}
${radioWindowFields(null)}
<p class="pin"><button>${th("web_start_listening")}</button> <a class="button secondary" href="/syncs/radio">${th("nav_back")}</a></p></form>""",
    )
    send(r.ex, 200, page(tx("web_new_radio_sync_2"), body.toString()))
}

internal fun Web.radioCreate(r: Web.Req) {
    val station = r.form["station"].orEmpty().trim()
    val stream = r.form["stream"].orEmpty().trim()
    val dst = Providers.byId(r.form["dst"].orEmpty())
    // From a radio connector: that one; otherwise the store puts the sync on its station's connector (made when new).
    val connector = r.form["connector"]?.takeIf { com.xlollx.songport.sync.RadioConnectors.isRadio(it) && env.store.data.settings.radioStations[it]?.stream?.let { s -> com.xlollx.songport.sync.RadioConnectors.sameStream(s, stream) } == true }
    val back = "/syncs/radio?station=${q(station)}&stream=${q(stream)}&homepage=${q(r.form["homepage"].orEmpty())}" + (dst?.let { "&dst=${q(it.id)}" } ?: "") + (connector?.let { "&connector=${q(it)}" } ?: "")
    if (station.isEmpty() || !(stream.startsWith("http://") || stream.startsWith("https://"))) return redirect(r.ex, "/syncs/radio?err=${q(tx("web_pick_a_station"))}")
    if (dst == null || !dst.canWrite) return redirect(r.ex, "$back&err=${q(tx("web_pick_where_to_save_the_songs"))}")
    internalAddressProblem(stream)?.let { return redirect(r.ex, "$back&err=${q(it)}") }
    val (radio, problem) = radioWindow(r.form, RadioSource(station, stream, r.form["homepage"]?.trim()?.takeIf { it.isNotEmpty() }))
    if (radio == null) return redirect(r.ex, "$back&err=${q(problem!!)}")
    if (writesToSynology(dst) && r.form["synologyAck"] != "on") return redirect(r.ex, "$back&err=${q(env.text("synology_write_warning_body") + " " + env.text("synology_write_understand") + "?")}")
    val dstId = r.form["dstPlaylist"].orEmpty().ifBlank { null }
    val dstName = dstId?.let { id ->
        runCatching { runBlocking { (dst.libraryEntries(env, true) + dst.playlists(env).filter { it.ownedByMe }).firstOrNull { it.id == id }?.name } }.getOrNull()
            ?: return redirect(r.ex, "$back&err=${q(tx("web_pick_a_playlist"))}")
    } ?: tx("radio_sync_name", station)
    if (dstId == null && !dst.canCreatePlaylists) return redirect(r.ex, "$back&err=${q(tx("web_pick_a_playlist"))}")
    // The songs heard are kept in a File playlist of their own: the sync's source.
    val log = runBlocking { LocalFilesProvider.createPlaylist(env, "Radio - $station", "") }
    val job = SyncJob(
        id = UUID.randomUUID().toString(),
        name = tx("radio_sync_name", station),
        source = PlaylistRef(LocalFilesProvider.id, log.id, log.name),
        target = PlaylistRef(dst.id, dstId, dstName),
        schedule = Schedule.MANUAL,
        radio = radio,
        via = connector,
    )
    env.store.upsertJob(job)
    runner.radio.tick(java.time.LocalDateTime.now())
    env.log("radio", "new radio sync: $station → ${dst.label(env)}: $dstName (${RadioTitles.describe(radio)})")
    redirect(r.ex, "/syncs/${q(job.id)}?ok=${q(tx("web_created_trackhop_listens_and_adds", RadioTitles.describe(radio), dstName))}")
}

/** On a radio sync's page: what it hears now, and its days and hours. */
internal fun Web.radioPanel(job: SyncJob): String {
    val radio = job.radio ?: return ""
    val st = runner.radio.status[job.id]
    val now = when {
        st == null -> """<p class="muted">${th("web_not_listening_now_next_in_its", h(RadioTitles.describe(radio)))}</p>"""
        st.error != null -> """<p class="err">${h(radio.station)}: ${h(st.error)}</p>"""
        else -> """<p class="ok">${th("web_on_air")} ${h(st.lastTitle ?: tx("web_waiting_for_the_first_title"))}</p><p class="muted">${th("web_new_songs_since_they_reach_the", st.songs, Html.date(st.since), RadioListener.RUN_EVERY_MS / 60_000)}</p>"""
    }
    return """<div class="card">$RADIO_ICON <b>${h(radio.station)}</b>${radioSiteLink(radio.homepage)}
$now<p><a href="/playlists/csv/${q(job.source.playlistId.orEmpty())}">${th("web_the_songs_heard_so_far")}</a></p></div>
<form method="post" action="/syncs/${q(job.id)}/radio" class="card"><h3>${th("web_days_and_hours")}</h3>${radioWindowFields(radio)}<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>"""
}

/**
 * Services › Add › Radio (2.2): find the station (by name, or its stream), then its name and colour;
 * it becomes a service of its own, one per station, as the app's Accounts makes it.
 */
internal fun Web.radioConnectorAdd(r: Web.Req) {
    if (!env.may(Permissions.RADIO)) return send(r.ex, 403, page(tx("radio_add_title"), NOT_ALLOWED))
    if (r.method == "POST") {
        val station = r.form["station"].orEmpty().trim()
        val stream = r.form["stream"].orEmpty().trim()
        if (station.isEmpty() || !(stream.startsWith("http://", true) || stream.startsWith("https://", true))) return redirect(r.ex, "/connectors/station?err=${q(tx("web_pick_a_station"))}")
        internalAddressProblem(stream)?.let { return redirect(r.ex, "/connectors/station?err=${q(it)}") }
        val color = r.form["color"]?.trim()?.lowercase()?.takeIf { com.xlollx.songport.data.AccountColors.hex(it) != null }
        var id = ""
        env.store.updateSettings { s ->
            com.xlollx.songport.sync.RadioConnectors.add(s, com.xlollx.songport.model.RadioStation(station, stream, r.form["homepage"]?.trim()?.takeIf { it.isNotEmpty() }, r.form["country"].orEmpty()), r.form["name"], color)
                .let { (next, made) -> id = made; next.copy(connectorsInit = true) }
        }
        env.log("services", "added radio $station")
        return redirect(r.ex, "/connectors/${q(id)}?ok=${q(tx("web_added_make_a_sync_from_it", Providers.byId(id)?.label(env) ?: station))}")
    }
    val body = StringBuilder(notice(r))
    val station = r.query["station"].orEmpty()
    val stream = r.query["stream"].orEmpty()
    body.append("""<div class="card"><p>${th("web_a_radio_is_one_station_add", RADIO_ICON)}</p></div>""")
    if (stream.isEmpty()) {
        val qy = r.query["q"].orEmpty()
        body.append("""<form method="get" action="/connectors/station" class="card"><label>${th("radio_search_label")}</label><input type="search" name="q" value="${h(qy)}" placeholder="${th("web_virgin_radio_radio_105_kexp")}" required><p><button>${th("unmatched_search")}</button></p></form>""")
        if (qy.isNotBlank()) {
            val found = runCatching { RadioBrowser.search(qy) }
            found.exceptionOrNull()?.let { body.append("""<div class="card err">${h(it.message)}</div>""") }
            val list = found.getOrDefault(emptyList())
            if (found.isSuccess && list.isEmpty()) body.append("""<p class="muted">${th("radio_search_none")}</p>""")
            for (s in list) {
                val link = "/connectors/station?station=${q(s.name)}&stream=${q(s.stream)}&homepage=${q(s.homepage)}&country=${q(s.country)}"
                body.append("""<div class="card"><div class="row"><div><b>${h(s.name)}</b><br><span class="muted">${h(listOf(s.country, s.codec, if (s.bitrate > 0) "${s.bitrate} kbps" else "").filter { it.isNotBlank() }.joinToString(" · "))}</span></div><div class="actions"><a class="button" href="$link">${th("web_choose")}</a></div></div></div>""")
            }
        }
        body.append("""<form method="get" action="/connectors/station" class="card"><label>${th("web_or_the_streams_address")}</label><input type="url" name="stream" placeholder="https://…/stream.mp3" required><label>${th("radio_station_name")}</label><input type="text" name="station" required><p><button class="secondary">${th("radio_use_stream")}</button></p></form>""")
        return send(r.ex, 200, page(tx("radio_add_title"), body.toString()))
    }
    val colors = com.xlollx.songport.data.AccountColors.ALL.joinToString("") { (k, hex) ->
        """<label title="${h(k)}"><input type="radio" name="color" value="${h(k)}" aria-label="${h(k)}"><span class="dot" style="background:$hex"></span></label>"""
    }
    body.append(
        """<form method="post" action="/connectors/station" class="card"><p>$RADIO_ICON <b>${h(station)}</b><br><span class="muted">${h(stream)}</span></p>
<input type="hidden" name="station" value="${h(station)}"><input type="hidden" name="stream" value="${h(stream)}"><input type="hidden" name="homepage" value="${h(r.query["homepage"].orEmpty())}"><input type="hidden" name="country" value="${h(r.query["country"].orEmpty())}">
<label>${th("editor_name")}</label><input type="text" name="name" value="${h(station)}">
<label>${th("job_color")}</label><div class="swatches"><label title="${th("sched_none")}"><input type="radio" name="color" value="" checked aria-label="${th("sched_none")}"><span class="dot none"></span></label>$colors</div>
<p class="pin"><button>${th("radio_add")}</button> <a class="button secondary" href="/connectors/station">${th("radio_another")}</a></p></form>""",
    )
    send(r.ex, 200, page(tx("radio_add_title"), body.toString()))
}

/** A radio connector's page: its station, the syncs that listen to it, and a new one. */
internal fun Web.radioConnectorCard(p: com.xlollx.songport.providers.RadioProvider): String {
    val st = p.station(env) ?: return """<div class="card muted">${th("web_this_radio_has_no_station_remove")}</div>"""
    val syncs = com.xlollx.songport.sync.RadioConnectors.syncsOf(env.store.data.jobs, p.id)
    val list = syncs.joinToString("") { """<li><a href="/syncs/${q(it.id)}">${h(it.name)}</a> <span class="muted">${h(it.radio?.let { r -> RadioTitles.describe(r) }.orEmpty())}</span></li>""" }
    return """<div class="card">$RADIO_ICON <b>${h(st.station)}</b>${st.country.takeIf { it.isNotBlank() }?.let { " · " + h(it) } ?: ""}${radioSiteLink(st.homepage)}<br><span class="muted">${h(st.stream)}</span>
${if (syncs.isEmpty()) """<p class="muted">${th("web_no_sync_listens_to_it_yet")}</p>""" else "<ul>$list</ul>"}
${if (env.may(Permissions.RADIO)) """<p><a class="button" href="/syncs/radio?connector=${q(p.id)}">${th("web_new_sync_from_this_station", RADIO_ICON)}</a></p>""" else ""}</div>"""
}

/**
 * A station's "site" link: only for an http(s) address. The directory's homepage is the station's
 * own text, so a `javascript:` one (or any other scheme) gets no link, also for stations saved before.
 */
internal fun radioSiteLink(homepage: String?): String =
    homepage?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        ?.let { """ · <a href="${h(it)}" target="_blank" rel="noopener">${th("web_site")}</a>""" }.orEmpty()
