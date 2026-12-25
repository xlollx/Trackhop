package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.UsageStats
import java.time.ZoneId

/** "Trackhop in numbers", as the app's Stats screen: what the syncs did, on [UsageStats] as the app's. */
internal fun Web.statsPage(r: Web.Req) {
    val s = UsageStats.compute(env.store.data, System.currentTimeMillis(), ZoneId.systemDefault())
    val body = StringBuilder()
    if (s.isEmpty) {
        body.append("""<div class="card">${th("web_no_sync_has_run_yet_the", """<a href="/syncs/new">""")}</div>""")
        return send(r.ex, 200, page(tx("stats_hero_link"), body.toString()))
    }
    fun tile(big: String, small: String) = """<div class="card stat"><b>${h(big)}</b><span class="muted">${h(small)}</span></div>"""
    val hours = s.secondsSaved / 3600
    val minutes = s.secondsSaved / 60 % 60
    body.append("""<div class="hero"><h2>${th("web_tracks_moved", s.added)}</h2><p class="muted">${th("web_in_runs_since", s.runs, Html.date(s.sinceEpoch).substringBefore(' '))}${if (s.historyCapped) " ${th("web_older_runs_are_no_longer_counted")}" else ""}</p></div><div class="stats">""")
    body.append(tile("${s.addedThisMonth}", tx("web_added_this_month")))
    body.append(tile(if (hours > 0) tx("web_h_min", hours, minutes) else tx("stats_minutes_short", minutes), tx("web_saved_at_s_a_track_by", UsageStats.SECONDS_PER_TRACK)))
    body.append(tile("${s.syncs}", if (s.syncs == 1) "sync" else "syncs"))
    s.matchPercent?.let { body.append(tile("$it%", tx("web_of_the_tracks_found_of_latest", s.matchFound, s.matchSearched))) }
    body.append("</div>")
    s.route?.let { rt ->
        body.append("""<div class="card"><div class="who"><span class="pair">${logo(rt.sourceProvider, 36)}${logo(rt.targetProvider, 36)}</span><div><b>${th("web_busiest_route")}</b><br><span class="muted">${th("web_runs_tracks", h(label(rt.sourceProvider)), h(label(rt.targetProvider)), rt.runs, rt.added)}</span></div></div></div>""")
    }
    s.longest?.let { l ->
        body.append("""<div class="card"><div class="who"><span class="pair">${logo(l.sourceProvider, 36)}${logo(l.targetProvider, 36)}</span><div><b>${th("web_biggest_playlist")}</b><br><span class="muted">${th("web_tracks_2", """<a href="/syncs/${q(l.jobId)}">""", h(l.name), l.tracks)}</span></div></div></div>""")
    }
    if (s.topArtists.isNotEmpty()) {
        body.append("""<div class="card"><b>${th("stats_top_artists")}</b><ol>""")
        s.topArtists.forEach { body.append("<li>${h(it.name)} <span class=\"muted\">${th("web_tracks", it.tracks)}</span></li>") }
        body.append("</ol></div>")
    }
    body.append("""<p class="muted"><a href="/tools/statistics">${h(env.text("web_stats_title"))} ›</a> ${h(env.text("web_stats_tool_line"))}</p>""")
    send(r.ex, 200, page(tx("stats_hero_link"), body.toString()))
}
