package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Blocklist
import com.xlollx.songport.sync.MatchView
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SongParts
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking

/**
 * What a row of a sync's Matches can do, as the app's row menu (MatchViewScreen.kt): another song in place of the matched
 * one, the match forgotten, the song or its artist never added again, a look on the service's own site. Each button is a
 * form with the source song's id; the row is looked up here again, so nothing acts on what a page only said.
 */

/** The page's address with what it shows now ([filter], the search), and [more] after it. */
private fun Web.matchesAt(job: SyncJob, from: Map<String, String>, more: String = ""): String {
    val kept = listOf("filter", "q").mapNotNull { k -> from[k]?.takeIf { it.isNotBlank() }?.let { "$k=${q(it)}" } } + listOf(more).filter { it.isNotEmpty() }
    return "/syncs/${q(job.id)}/matches" + if (kept.isEmpty()) "" else kept.joinToString("&", "?")
}

private fun Web.changeAt(job: SyncJob, row: MatchView.Row, from: Map<String, String>): String =
    "/syncs/${q(job.id)}/matches/change?track=${q(row.source.id)}" + listOf("filter", "q").joinToString("") { k -> from[k]?.takeIf { it.isNotBlank() }?.let { "&${if (k == "q") "find" else k}=${q(it)}" }.orEmpty() }

/** On a phone the whole row opens the match, as in the app. */
internal fun Web.rowOpens(job: SyncJob, row: MatchView.Row, from: Map<String, String>): String =
    if (Providers.byId(job.target.provider)?.let { usable(it) } != true) "" else """<a class="ph over-row" href="${h(changeAt(job, row, from))}" aria-label="${th("match_view_change")} ${h(row.source.title.ifBlank { row.source.id })}"></a>"""

internal fun Web.matchRowMenu(job: SyncJob, row: MatchView.Row, from: Map<String, String>): String {
    val fields = mapOf("track" to row.source.id) + listOf("filter", "q").mapNotNull { k -> from[k]?.takeIf { it.isNotBlank() }?.let { k to it } }
    fun post(what: String, label: String, icon: String, more: Map<String, String> = emptyMap()) =
        """<form method="post" action="/syncs/${q(job.id)}/matches">${(fields + mapOf("action" to what) + more).entries.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }}<button>${PhoneLook.icon(icon)}<span>${h(label)}</span></button></form>"""
    val dst = Providers.byId(job.target.provider)?.takeIf { usable(it) }
    val site = dst?.webSearchUrl(env, listOf(row.source.artistLine, row.source.title).filter { it.isNotBlank() }.joinToString(" "))?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    val title = row.source.title.ifBlank { row.source.id }
    val items = listOfNotNull(
        menuLink(changeAt(job, row, from), tx("match_view_change"), "swap").takeIf { dst != null },
        post("forget", tx("match_view_forget"), "bin").takeIf { row.entry.keys.isNotEmpty() },
        post("block", tx("blacklist_track"), "block").takeIf { Blocklist.entryFor(row.source, artistOnly = false) != null && row.source.title.isNotBlank() },
        post("block", tx("blacklist_artist"), "block", mapOf("artist" to "1")).takeIf { Blocklist.entryFor(row.source, artistOnly = true) != null && row.source.title.isNotBlank() },
        site?.let { """<a href="${h(it)}" target="_blank" rel="noopener noreferrer">${PhoneLook.icon("search")}<span>${h(tx("match_view_search_on", label(job.target.provider)))}</span></a>""" },
    )
    if (items.isEmpty()) return ""
    return """<details class="mo"><summary aria-label="${th("more_actions")}: ${h(title)}">${PhoneLook.icon("more")}</summary><div class="menu"><b class="t">${h(title)}</b>${items.joinToString("")}</div></details>"""
}

/** POST /syncs/<id>/matches: what a row's menu, or the search it opens, asks for. */
internal fun Web.matchRowAction(r: Web.Req, job: SyncJob) {
    fun back(ok: String? = null, err: String? = null) = redirect(r.ex, matchesAt(job, r.form, if (ok != null) "ok=${q(ok)}" else "err=${q(err.orEmpty())}"))
    if (r.form["action"] == "read") { matchReads.start(this, job); return redirect(r.ex, matchesAt(job, r.form)) }
    val row = matchRow(job, r.form["track"]) ?: return back(err = tx("web_that_track_is_no_longer_in"))
    when (r.form["action"]) {
        "forget" -> {
            if (row.entry.keys.isEmpty()) return back(err = tx("web_no_longer_remembered"))
            SavedMatches.forget(env.store, row.entry)
            back(ok = tx("saved_matches_forgotten"))
        }
        "block" -> {
            val entry = Blocklist.entryFor(row.source, artistOnly = r.form["artist"] == "1") ?: return back(err = tx("web_error"))
            env.store.updateSettings { it.copy(blocklist = Blocklist.added(it.blocklist, listOf(entry))) }
            back(ok = tx("blacklist_added", entry.toString()))
        }
        "choose-parts" -> {
            val chosen = PartsWeb.chosen(r.rawForm)
            if (chosen.size !in 1..SongParts.MAX || !SongParts.offered(job)) return back(err = tx("error_parts_count", SongParts.MAX))
            SavedMatches.choose(env.store, row.entry, chosen.first().id, chosen = chosen.first(), source = row.source.takeIf { it.title.isNotBlank() }, tracks = chosen)
            MatchView.clearReview(env.store, job, row.source.id)
            back(ok = tx("saved_matches_changed"))
        }
        "choose" -> {
            val chosen = r.form["chosen"]?.let { runCatching { json.decodeFromString(Track.serializer(), it) }.getOrNull() }?.takeIf { it.id.isNotBlank() } ?: return back(err = tx("web_error"))
            SavedMatches.choose(env.store, row.entry, chosen.id, chosen = chosen, source = row.source.takeIf { it.title.isNotBlank() })
            MatchView.clearReview(env.store, job, row.source.id)
            back(ok = tx("saved_matches_changed"))
        }
        else -> send(r.ex, 404, errorPage(404))
    }
}

private fun Web.matchRow(job: SyncJob, track: String?): MatchView.Row? =
    track?.let { id -> matchReads.of(job).let { read -> env.store.data.let { d -> MatchView.rows(d, job, savedNames(d) + read?.names.orEmpty(), read?.members) } }.firstOrNull { it.source.id == id } }

/** "Change match…": the song looked for on the destination, each result with a button that makes it the match. */
internal fun Web.changeMatchPage(r: Web.Req, job: SyncJob) {
    // The list's own search goes along under another name: here "q" is what is looked for.
    val from = mapOf("filter" to r.query["filter"].orEmpty(), "q" to r.query["find"].orEmpty())
    val row = matchRow(job, r.query["track"]) ?: return redirect(r.ex, matchesAt(job, from, "err=${q(tx("web_that_track_is_no_longer_in"))}"))
    val s = row.source
    val query = r.query["q"]?.takeIf { it.isNotBlank() } ?: listOf(s.artistLine, s.title).filter { it.isNotBlank() }.joinToString(" - ")
    val kept = from.filterValues { it.isNotBlank() }
    val body = StringBuilder(notice(r))
    val now = row.target?.takeIf { it.title.isNotBlank() }?.let { "${it.title} · ${it.artistLine}" } ?: if (row.state == MatchView.State.IGNORED) tx("saved_matches_ignored_line") else tx("saved_matches_none_found")
    body.append("""<div class="card"><p><b>${h(s.title.ifBlank { s.id })}</b>${if (s.artistLine.isBlank()) "" else " · " + h(s.artistLine)}${openLink(sourcePage(job, s))}<br><span class="muted">→ ${h(now)}</span></p>
<form method="get" action="/syncs/${q(job.id)}/matches/change"><input type="hidden" name="track" value="${h(s.id)}">${kept.entries.joinToString("") { (k, v) -> """<input type="hidden" name="${if (k == "q") "find" else k}" value="${h(v)}">""" }}
<label for="q">${th("web_search_artist_title_the_title_alone")}</label><input type="text" id="q" name="q" value="${h(query)}"><p><button>${th("files_search")}</button> <a class="button secondary" href="${h(matchesAt(job, from))}">${th("cancel")}</a></p></form></div>""")
    if (query.isNotBlank()) {
        val asked = s.takeIf { it.title.isNotBlank() } ?: s.copy(title = query)
        runCatching { runBlocking { SyncEngine(env).searchOnTarget(job, query, asked) } }
            .onFailure { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>""") }
            .onSuccess { found ->
                if (found.hits.isEmpty()) body.append("""<div class="card muted">${th("web_no_results_try_the_title_alone")}</div>""")
                val several = SongParts.offered(job)
                if (several && found.hits.isNotEmpty()) body.append(PartsWeb.bar("/syncs/${q(job.id)}/matches", kept + mapOf("action" to "choose-parts", "track" to s.id), "${job.id}:${s.id}", s.durationMs))
                found.hits.take(25).forEach { hit ->
                    val t = hit.track
                    val why = reasons(hit.why?.label.orEmpty())
                    body.append("""<div class="card"><div class="row">${if (several) PartsWeb.tick(t) else ""}<div${if (several) " style=\"flex:1\"" else ""}><b>${h(t.title)}</b><br><span class="muted">${h(listOf(t.artistLine, t.album, com.xlollx.songport.sync.Durations.format(t.durationMs)).filter { it.isNotBlank() }.joinToString(" · "))}</span> <span class="badge">${(hit.score * 100).toInt()}%</span>${openLink(targetPage(job, t))}${if (why.isEmpty()) "" else """<br><span class="muted">${h(why)}</span>"""}</div><div class="actions">""" +
                        Html.postButton("/syncs/${q(job.id)}/matches", tx("review_use_this"), if (hit.why?.likely == false) "secondary" else "", kept + mapOf("action" to "choose", "track" to s.id, "chosen" to json.encodeToString(Track.serializer(), t))) + "</div></div></div>")
                }
                if (several) body.append(PartsWeb.SCRIPT)
            }
    }
    send(r.ex, 200, page(tx("match_view_change").removeSuffix("…"), body.toString()))
}
