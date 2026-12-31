package com.xlollx.songport.server

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.MultiMatches
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.MatchView
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SongPages

/**
 * "See matches" of one sync, under /syncs/<id>/matches (the app's page of the same name, [MatchView]):
 * its songs one by one, the source song, the song matched to it and how, from the caches and the last
 * run's report; no service is asked. What a row can do is in MatchRowWeb.kt. The rows are what is remembered between the two services,
 * until "Read the playlist" ([MatchReads]) lists every song of it, those no run reported included. A multi sync's
 * (/multi/<id>/matches leads here) shows one of its playlists at a time, every song of it listed at once ([MultiMatches]).
 */
private const val SHOWN = 500

/** The playlists read for this page, by sync: every song of the source, and the names on both sides. Asked for by a button, and kept in memory for the last few syncs. */
internal class MatchReads {
    /** [members]: the source's songs in its order; null while it is being read, or when it could not be ([error]). */
    class Read(val running: Boolean, val members: Set<String>? = null, val names: Map<String, Track> = emptyMap(), val error: String? = null)

    private val reads = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, Read>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Read>?) = size > 4
    })

    fun of(job: SyncJob): Read? = reads[key(job)]

    /** By its two playlists too: a sync given another one is read again. */
    private fun key(job: SyncJob) = listOf(job.id, job.source.provider, job.source.playlistId, job.target.provider, job.target.playlistId).joinToString("|")

    /** Reads both playlists of [job] in the background, once at a time. */
    fun start(web: Web, job: SyncJob) {
        val key = key(job)
        synchronized(reads) { if (reads[key]?.running == true) return; reads[key] = Read(running = true) }
        val texts = Texts.speaking.get()
        Thread({
            Texts.speaking.set(texts)
            reads[key] = try { runBlocking { read(web, job) } } catch (e: Throwable) { Read(running = false, error = e.message ?: e.javaClass.simpleName) }
        }, "matches-read").apply { isDaemon = true }.start()
    }

    private suspend fun read(web: Web, job: SyncJob): Read {
        val names = HashMap<String, Track>()
        var members: Set<String>? = null; var error: String? = null
        for ((ref, isSource) in listOf(job.source to true, job.target to false)) {
            val id = ref.playlistId ?: continue
            val p = Providers.byId(ref.provider)?.takeIf { web.usable(it) } ?: continue
            // The destination only gives its songs' names: without it the list is whole all the same.
            val tracks = try { p.tracks(web.env, id) } catch (e: Exception) { if (isSource) error = "${p.label(web.env)}: ${e.message ?: e.javaClass.simpleName}"; continue }
            tracks.forEach { names[SavedMatches.nameKey(FileStore.family(p.id), it.id)] = it }
            if (isSource) members = tracks.mapTo(LinkedHashSet()) { it.id }
        }
        return Read(running = false, members, names, error ?: tx("web_error").takeIf { members == null })
    }
}

/** The songs of [job] with their matches. [group]: the multi sync it brings songs of, with the playlists to choose among ([lists]). */
internal class MatchRows(val rows: List<MatchView.Row>, val read: MatchReads.Read?, val group: SharedGroup?, val lists: List<Nway.Member>)

internal fun Web.matchRows(job: SyncJob): MatchRows {
    val d = env.store.data
    val read = matchReads.of(job)
    val names = savedNames(d) + read?.names.orEmpty()
    val group = MultiMatches.groupOf(d, job) ?: return MatchRows(MatchView.rows(d, job, names, read?.members), read, null, emptyList())
    val songs = MultiMatches.songs(env, group).orEmpty()
    val member = Nway.members(env, group).firstOrNull { it.down.id == job.id }
    val known = member?.let { MultiMatches.known(env, it) } ?: MultiMatches.Known()
    return MatchRows(MatchView.rows(d, job, names + MultiMatches.names(songs), songs.map { it.id }.ifEmpty { null }, there = known.there, out = known.out), read, group, MultiMatches.members(env, group))
}

internal fun Web.matchViewPage(r: Web.Req, job: SyncJob) {
    val found = matchRows(job)
    val rows = found.rows; val read = found.read; val group = found.group
    val name = group?.name ?: job.name
    // A multi sync's songs are all here; reading its playlist gives their names on that service.
    val whole = if (group == null) read?.members != null else read?.members != null || Providers.byId(job.target.provider)?.let { usable(it) } != true || rows.none { it.state == MatchView.State.MATCHED && it.target?.title.isNullOrBlank() }
    val filter = r.query["filter"]?.let { f -> MatchView.Filter.entries.firstOrNull { it.name.equals(f, ignoreCase = true) } } ?: MatchView.Filter.ALL
    val query = r.query["q"].orEmpty()
    val list = MatchView.select(rows, filter, query)
    val src = group?.name ?: Providers.byId(job.source.provider)?.displayName ?: job.source.provider
    val dst = Providers.byId(job.target.provider)?.displayName ?: job.target.provider
    fun song(t: Track?, id: String, page: (Track) -> SongPages.Page?): String {
        if (t == null || t.title.isBlank()) return "<span class=\"muted\">${h(id)}</span>"
        val artists = if (t.artists.isEmpty()) "" else "<br><span class=\"muted by\">${h(t.artistLine)}</span>"
        return openName(page(t), h(t.title)) + artists
    }
    fun lengths(row: MatchView.Row): String =
        row.lengths?.let { (a, b) -> "<br><span class=\"muted len\">${h(Texts.t("match_view_lengths", Durations.format(a), Durations.format(b)))}</span>" }.orEmpty()
    val body = StringBuilder(notice(r))
    read?.error?.let { body.append("""<div class="card err">${h(it)}</div>""") }
    body.append("""<p class="wd"><a href="${if (group != null) "/multi/${q(group.id)}" else "/syncs/${q(job.id)}"}">← ${h(name)}</a></p>""")
    if (found.lists.size > 1) body.append("""<p class="chips slide mv-lists">${found.lists.joinToString("") { m ->
        // Two playlists of one service are told apart by their names.
        val twin = found.lists.count { it.playlist.provider == m.playlist.provider } > 1
        val on = m.down.id == job.id
        """<a class="chip${if (on) " on" else ""}" href="${h(matchesAt(m.down, r.query))}"${if (on) " aria-current=\"true\"" else ""}>${logo(m.playlist.provider, 20)} ${h(memberName(m) + m.playlist.playlistName.takeIf { twin && it.isNotBlank() }?.let { " · $it" }.orEmpty())}</a>"""
    }}</p>""")
    val reader = if (read?.running == true) """<span class="muted" role="status">${th("web_reading_both_playlists")}</span>""" else """<form method="post" action="/syncs/${q(job.id)}/matches"><input type="hidden" name="action" value="read">${listOf("filter", "q").joinToString("") { k -> r.query[k]?.takeIf { it.isNotBlank() }?.let { """<input type="hidden" name="$k" value="${h(it)}">""" }.orEmpty() }}<button class="secondary txt">${th("match_view_read")}</button></form>"""
    body.append("""<div class="card mv-top"><div class="wd"><p class="muted">${if (whole) "" else if (group != null) th("match_view_names", h(dst)) else th("web_every_song_remembered_between_and", h(src), h(dst), """<a href="/tofix">""", """<a href="/tools/matches">""")}</p></div>""")
    body.append("""<form method="get" action="/syncs/${q(job.id)}/matches" class="mv-find" role="search"><span class="ph">${PhoneLook.icon("search")}</span><input type="search" name="q" value="${h(query)}" placeholder="${th("saved_matches_search")}" aria-label="${th("saved_matches_search")}"> <select name="filter" class="wd">""")
    val filters = listOf(MatchView.Filter.ALL to tx("accounts_filter_all"), MatchView.Filter.NOT_FOUND to tx("web_stats_chart_not_found"), MatchView.Filter.TO_REVIEW to tx("nf_review"), MatchView.Filter.LOW to tx("match_view_low"))
    filters.forEach { (f, label) ->
        body.append("""<option value="${f.name.lowercase()}"${if (f == filter) " selected" else ""}>${h(label)} (${MatchView.count(rows, f)})</option>""")
    }
    // On a phone the keyboard's own key searches, as in the app.
    body.append("""</select> <button class="wd">${th("web_stats_show")}</button></form>${if (!whole) """<div class="wd">$reader</div>""" else ""}</div>""")
    // On a phone, the app's chips in place of the list to choose from.
    body.append("""<p class="chips ph mv-chips">${filters.joinToString("") { (f, label) -> """<a class="chip${if (f == filter) " on" else ""}" href="/syncs/${q(job.id)}/matches?filter=${f.name.lowercase()}${if (query.isBlank()) "" else "&amp;q=${q(query)}"}"${if (f == filter) " aria-current=\"true\"" else ""}>${h(label)}  ${MatchView.count(rows, f)}</a>""" }}</p>""")
    // Until the playlist is read, the rows are what is remembered between the two services.
    if (!whole) body.append("""<div class="ph mv-part"><small>${h(if (group != null) tx("match_view_names", dst) else tx("match_view_partial", src, dst))}</small>$reader</div>""")
    if (rows.isEmpty()) body.append("""<div class="card">${th("match_view_empty")}</div>""")
    else if (list.isEmpty()) body.append("""<div class="card">${th("saved_matches_no_results")}</div>""")
    else {
        body.append("""<div class="card mv"><table class="lines"><thead><tr><th>${h(src)}</th><th>${h(dst)}</th><th>${th("web_updater_how")}</th><th></th></tr></thead><tbody>""")
        list.take(SHOWN).forEach { row ->
            val target = when (row.state) {
                MatchView.State.NOT_FOUND -> th("saved_matches_none_found")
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
            body.append("<tr><td class=\"main\">${rowOpens(job, row, r.query)}${song(row.source.takeIf { it.title.isNotBlank() }, row.source.id) { sourcePage(job, it) }}</td><td class=\"main to\">$target</td><td>${if (how.isEmpty()) "" else "<span class=\"badge${if (row.state == MatchView.State.NOT_FOUND || row.state == MatchView.State.TO_REVIEW || row.low) " warn" else ""}\">${h(how)}</span>"}${lengths(row)}</td><td class=\"act\">${matchRowMenu(job, row, r.query)}</td></tr>")
        }
        body.append("</tbody></table>")
        if (list.size > SHOWN) body.append("""<p class="muted">…${th("web_and_more_search_to_find_them", list.size - SHOWN)}</p>""")
        body.append("</div>")
    }
    send(r.ex, 200, page(tx("web_matches", name), body.toString(), refresh = if (read?.running == true) 2 else null,
        heading = """<span class="wd">${th("web_matches", h(name))}</span><span class="ph two">${th("match_view_title")}<small>${h(if (group != null && found.lists.size < 2) "$name · $dst" else name)}</small></span>"""))
}
