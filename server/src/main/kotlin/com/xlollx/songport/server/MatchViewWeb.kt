package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.MatchView
import com.xlollx.songport.sync.SavedMatches

/**
 * "See matches" of one sync, under /syncs/<id>/matches (the app's page of the same name, [MatchView]):
 * its songs one by one, the source song, the song matched to it and how, from the caches and the last
 * run's report; no service is asked. Read-only: changing a match is done in To fix, Saved matches or
 * the run's review. The rows are what is remembered between the two services (the playlist is not read here).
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
    fun song(t: Track?, id: String): String {
        if (t == null || t.title.isBlank()) return "<span class=\"muted\">${h(id)}</span>"
        val artists = if (t.artists.isEmpty()) "" else "<br><span class=\"muted\">${h(t.artistLine)}</span>"
        return h(t.title) + artists
    }
    fun lengths(row: MatchView.Row): String =
        row.lengths?.let { (a, b) -> "<br><span class=\"muted\">${h(Texts.t("match_view_lengths", Durations.format(a), Durations.format(b)))}</span>" }.orEmpty()
    val body = StringBuilder()
    body.append("""<p><a href="/syncs/${q(job.id)}">← ${h(job.name)}</a></p>""")
    body.append("""<div class="card"><p class="muted">Every song remembered between $src and $dst, with the song matched to it and how: the same ISRC, the same file, the same words, or how close they read. Songs to look at come first. Nothing is asked of either service here. To change a match use <a href="/tofix">To fix</a>, <a href="/tools/matches">Saved matches</a> or the run's review.</p>""")
    body.append("""<form method="get" action="/syncs/${q(job.id)}/matches"><input type="search" name="q" value="${h(query)}" placeholder="Search a song or an artist"> <select name="filter">""")
    listOf(MatchView.Filter.ALL to "All", MatchView.Filter.NOT_FOUND to "Not found", MatchView.Filter.TO_REVIEW to "To review", MatchView.Filter.LOW to "Low confidence").forEach { (f, label) ->
        body.append("""<option value="${f.name.lowercase()}"${if (f == filter) " selected" else ""}>${h(label)} (${MatchView.count(rows, f)})</option>""")
    }
    body.append("""</select> <button>Show</button></form></div>""")
    if (rows.isEmpty()) body.append("""<div class="card">Nothing is known about this sync's songs yet: run it once.</div>""")
    else if (list.isEmpty()) body.append("""<div class="card">Nothing matches these filters.</div>""")
    else {
        body.append("""<div class="card"><table class="lines"><thead><tr><th>$src</th><th>$dst</th><th>How</th></tr></thead><tbody>""")
        list.take(SHOWN).forEach { row ->
            val target = when (row.state) {
                MatchView.State.NOT_FOUND -> "not found"
                MatchView.State.IGNORED -> "ignored"
                MatchView.State.NOT_SEARCHED -> "not searched yet"
                else -> song(row.target, row.target?.id.orEmpty())
            }
            val how = when {
                row.state == MatchView.State.NOT_FOUND -> "Not found"
                row.state == MatchView.State.TO_REVIEW -> "To review" + (row.percent?.let { " $it%" } ?: "")
                row.how == MatchView.How.MANUAL -> "By you"
                row.how == MatchView.How.ISRC -> "ISRC"
                row.how == MatchView.How.PATH -> "File path"
                row.how == MatchView.How.EXACT -> "Exact"
                row.how == MatchView.How.FUZZY -> "${row.percent ?: 0}%"
                else -> ""
            }
            body.append("<tr><td class=\"main\">${song(row.source.takeIf { it.title.isNotBlank() }, row.source.id)}</td><td class=\"main to\">$target</td><td><span class=\"badge\">${h(how)}</span>${lengths(row)}</td></tr>")
        }
        body.append("</tbody></table>")
        if (list.size > SHOWN) body.append("""<p class="muted">…and ${list.size - SHOWN} more: search to find them.</p>""")
        body.append("</div>")
    }
    send(r.ex, 200, page("Matches · ${job.name}", body.toString()))
}
