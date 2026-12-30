package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.MatchView
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SongPages

/**
 * "See matches" of one sync, under /syncs/<id>/matches (the app's page of the same name, [MatchView]):
 * its songs one by one, the source song, the song matched to it and how, from the caches and the last
 * run's report; no service is asked. What a row can do is in MatchRowWeb.kt. The rows are what is remembered between the two services (the playlist is not read here).
 */
private const val SHOWN = 500

internal fun Web.matchViewPage(r: Web.Req, job: SyncJob) {
    val data = env.store.data
    val names = savedNames(data)
    val rows = MatchView.rows(data, job, names)
    val filter = r.query["filter"]?.let { f -> MatchView.Filter.entries.firstOrNull { it.name.equals(f, ignoreCase = true) } } ?: MatchView.Filter.ALL
    val query = r.query["q"].orEmpty()
    val list = MatchView.select(rows, filter, query)
    val src = Providers.byId(job.source.provider)?.displayName ?: job.source.provider
    val dst = Providers.byId(job.target.provider)?.displayName ?: job.target.provider
    fun song(t: Track?, id: String, page: (Track) -> SongPages.Page?): String {
        if (t == null || t.title.isBlank()) return "<span class=\"muted\">${h(id)}</span>"
        val artists = if (t.artists.isEmpty()) "" else "<br><span class=\"muted\">${h(t.artistLine)}</span>"
        return openName(page(t), h(t.title)) + artists
    }
    fun lengths(row: MatchView.Row): String =
        row.lengths?.let { (a, b) -> "<br><span class=\"muted\">${h(Texts.t("match_view_lengths", Durations.format(a), Durations.format(b)))}</span>" }.orEmpty()
    val body = StringBuilder(notice(r))
    body.append("""<p><a href="/syncs/${q(job.id)}">← ${h(job.name)}</a></p>""")
    body.append("""<div class="card"><p class="muted">${th("web_every_song_remembered_between_and", src, dst, """<a href="/tofix">""", """<a href="/tools/matches">""")}</p>""")
    body.append("""<form method="get" action="/syncs/${q(job.id)}/matches"><input type="search" name="q" value="${h(query)}" placeholder="${th("saved_matches_search")}"> <select name="filter" class="wd">""")
    val filters = listOf(MatchView.Filter.ALL to tx("accounts_filter_all"), MatchView.Filter.NOT_FOUND to tx("web_stats_chart_not_found"), MatchView.Filter.TO_REVIEW to tx("nf_review"), MatchView.Filter.LOW to tx("match_view_low"))
    filters.forEach { (f, label) ->
        body.append("""<option value="${f.name.lowercase()}"${if (f == filter) " selected" else ""}>${h(label)} (${MatchView.count(rows, f)})</option>""")
    }
    body.append("""</select> <button>${th("web_stats_show")}</button></form></div>""")
    // On a phone, the app's chips in place of the list to choose from.
    body.append("""<p class="chips ph">${filters.joinToString("") { (f, label) -> """<a class="chip${if (f == filter) " on" else ""}" href="/syncs/${q(job.id)}/matches?filter=${f.name.lowercase()}${if (query.isBlank()) "" else "&amp;q=${q(query)}"}"${if (f == filter) " aria-current=\"true\"" else ""}>${h(label)}  ${MatchView.count(rows, f)}</a>""" }}</p>""")
    if (rows.isEmpty()) body.append("""<div class="card">${th("match_view_empty")}</div>""")
    else if (list.isEmpty()) body.append("""<div class="card">${th("saved_matches_no_results")}</div>""")
    else {
        body.append("""<div class="card"><table class="lines"><thead><tr><th>$src</th><th>$dst</th><th>${th("web_updater_how")}</th><th></th></tr></thead><tbody>""")
        list.take(SHOWN).forEach { row ->
            val target = when (row.state) {
                MatchView.State.NOT_FOUND -> th("stat_not_found")
                MatchView.State.IGNORED -> th("saved_matches_ignored_line")
                MatchView.State.NOT_SEARCHED -> th("match_view_not_searched")
                else -> song(row.target, row.target?.id.orEmpty()) { targetPage(job, it) }
            }
            val how = when {
                row.state == MatchView.State.NOT_FOUND -> tx("web_stats_chart_not_found")
                row.state == MatchView.State.TO_REVIEW -> tx("nf_review") + (row.percent?.let { " $it%" } ?: "")
                row.how == MatchView.How.MANUAL -> tx("match_view_how_manual")
                row.how == MatchView.How.ISRC -> "ISRC"
                row.how == MatchView.How.PATH -> tx("match_view_how_path")
                row.how == MatchView.How.EXACT -> tx("match_view_how_exact")
                row.how == MatchView.How.FUZZY -> "${row.percent ?: 0}%"
                else -> ""
            }
            body.append("<tr><td class=\"main\">${song(row.source.takeIf { it.title.isNotBlank() }, row.source.id) { sourcePage(job, it) }}</td><td class=\"main to\">$target</td><td>${if (how.isEmpty()) "" else "<span class=\"badge${if (row.state == MatchView.State.NOT_FOUND || row.low) " warn" else ""}\">${h(how)}</span>"}${lengths(row)}</td><td class=\"act\">${matchRowMenu(job, row, r.query)}</td></tr>")
        }
        body.append("</tbody></table>")
        if (list.size > SHOWN) body.append("""<p class="muted">…${th("web_and_more_search_to_find_them", list.size - SHOWN)}</p>""")
        body.append("</div>")
    }
    send(r.ex, 200, page(tx("web_matches", job.name), body.toString()))
}
