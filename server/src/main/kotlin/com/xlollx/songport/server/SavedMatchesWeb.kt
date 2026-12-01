package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SavedMatchesCsv

/**
 * Tools › Saved matches (1.18), under /tools/matches: the app's list of what Trackhop remembers across
 * all syncs ([SavedMatches]), read-only here but for Forget (one, or the ticked ones). The names are those the runs' reports
 * hold; a song they do not name shows its id. Changing a match is done in the app or in a run's review.
 */
/** The songs' names Saved matches shows: the runs' reports, the choices' own, and a multi-sync's songs (read from this device's copy, no network). */
internal fun Web.savedNames(data: com.xlollx.songport.data.StoreData): Map<String, Track> {
    val shared = FileStore.family(com.xlollx.songport.shared.SharedProvider.ID)
    val groups = data.groups.flatMap { g -> runCatching { com.xlollx.songport.shared.SharedGroups.localTracks(env, g) }.getOrDefault(emptyList()) }
        .associateBy { SavedMatches.nameKey(shared, it.id) }
    return groups + SavedMatches.names(data)
}

/** A service's name for a row: a multi-sync's group, else the connector's own name. */
internal fun Web.savedServiceNamer(): (String, String?) -> String {
    val shared = com.xlollx.songport.shared.SharedNames.resolver(env, "Several multi-syncs")
    val memo = HashMap<String, String>()
    return { family, key -> shared(family, key) ?: memo.getOrPut(family.substringBefore('#')) { family.substringBefore('#').let { fam -> Providers.all().firstOrNull { FileStore.family(it.id) == fam }?.displayName ?: fam } } }
}

/**
 * The list as a CSV download, written row by row to the response (no list of thousands in one string):
 * the rows the page shows for [kind] (all, chosen, automatic, not_found, ignored), [to] (a target service) and [q].
 */
internal fun Web.streamSavedMatchesCsv(ex: com.sun.net.httpserver.HttpExchange, kind: SavedMatches.Kind?, to: String?, q: String) {
    val data = env.store.data
    val names = savedNames(data)
    val rows = SavedMatchesCsv.select(SavedMatches.entries(data), names, kind, to?.let { FileStore.family(it).substringBefore('#') }, q)
    val file = listOfNotNull("saved-matches", kind?.let { SavedMatchesCsv.kindName(it).replace('_', '-') }, to?.let { "to-" + it.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }).joinToString("-") + ".csv"
    ex.responseHeaders.set("Content-Type", "text/csv; charset=utf-8")
    ex.responseHeaders.set("Content-Disposition", "attachment; filename=\"$file\"")
    ex.responseHeaders.set("Cache-Control", "no-store")
    ex.responseHeaders.set("X-Frame-Options", "DENY")
    ex.sendResponseHeaders(200, 0)
    ex.responseBody.writer(Charsets.UTF_8).buffered().use { SavedMatchesCsv.write(it, rows, names, savedServiceNamer()) }
}

internal fun Web.savedMatchesPage(r: Web.Req) {
    val title = "Saved matches"
    val data = env.store.data
    val entries = SavedMatches.entries(data)
    if (r.method == "POST" && r.form["bulk"] == "1") {
        // "Forget the ticked ones": each through the same Forget as its own button.
        val keys = r.rawForm.filter { it.first == "key" }.map { it.second }.toSet()
        val ticked = entries.filter { it.key in keys }
        if (ticked.isEmpty()) return redirect(r.ex, "/tools/matches?err=${q("Tick at least one match.")}")
        SavedMatches.forget(env.store, ticked)
        return redirect(r.ex, "/tools/matches?ok=${q("${ticked.size} ${if (ticked.size == 1) "match" else "matches"} forgotten")}")
    }
    if (r.method == "POST" && r.form["all"] == "1") {
        // Every saved match to one service, beyond the rows shown (#95: a library imported anew).
        val to = r.form["to"]?.takeIf { it.isNotBlank() } ?: return redirect(r.ex, "/tools/matches?err=${q("Choose the service first (To:).")}")
        val n = SavedMatches.forgetAllTo(env.store, to)
        env.log("matches", "every saved match to $to forgotten ($n)")
        return redirect(r.ex, "/tools/matches?to=${q(to)}&ok=${q("$n saved ${if (n == 1) "match" else "matches"} forgotten: the next syncs search them again.")}")
    }
    if (r.method == "POST") {
        val e = entries.firstOrNull { it.key == r.form["key"] } ?: return redirect(r.ex, "/tools/matches?err=${q("No longer remembered.")}")
        SavedMatches.forget(env.store, e)
        return redirect(r.ex, "/tools/matches?ok=${q("Forgotten: the next sync searches it again.")}")
    }
    val names = savedNames(data)
    val query = r.query["q"].orEmpty()
    val kind = r.query["kind"]?.let { k -> SavedMatches.Kind.entries.firstOrNull { it.name.equals(k, ignoreCase = true) } }
    val to = r.query["to"]?.takeIf { it.isNotBlank() }
    val list = entries.filter { (to == null || it.targetService == to) && (kind == null || it.kind == kind) && SavedMatches.matches(it, names, query) }
    val namer = savedServiceNamer()
    fun service(family: String, key: String? = null) = namer(family, key)
    if (r.query["export"] == "csv") return streamSavedMatchesCsv(r.ex, kind, to, query)
    fun song(t: Track?, id: String) = t?.let { "${h(it.title)}${if (it.artists.isNotEmpty()) " · " + h(it.artistLine) else ""}" } ?: """<span class="muted">${h(id)}</span>"""
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p class="muted">Everything Trackhop remembers across your syncs: a song and the one chosen for it on the other service, a song not found, a song ignored. Forget one and the next sync searches it again; to choose another song, use <a href="/tofix">To fix</a> or a run's review.</p>""")
    val kinds = listOf(null to "All", SavedMatches.Kind.CHOSEN to "Chosen by you", SavedMatches.Kind.NOT_FOUND to "Not found", SavedMatches.Kind.IGNORED to "Ignored")
    val targets = entries.map { it.targetService }.distinct()
    body.append("""<form method="get" action="/tools/matches"><input type="search" name="q" value="${h(query)}" placeholder="Search a song or an artist"> <select name="kind">""")
    kinds.forEach { (k, label) -> body.append("""<option value="${k?.name.orEmpty()}"${if (k == kind) " selected" else ""}>${h(label)} (${entries.count { k == null || it.kind == k }})</option>""") }
    body.append("""</select> <select name="to"><option value="">To: all services</option>""")
    targets.forEach { t -> body.append("""<option value="${h(t)}"${if (t == to) " selected" else ""}>To: ${h(service(t))}</option>""") }
    body.append("""</select> <button>Show</button></form>""")
    if (list.isNotEmpty()) {
        val asked = listOfNotNull("export=csv", query.takeIf { it.isNotEmpty() }?.let { "q=${q(it)}" }, kind?.let { "kind=${it.name}" }, to?.let { "to=${q(it)}" }).joinToString("&")
        body.append("""<p><a class="button secondary" href="${h("/tools/matches?$asked")}">Export these ${list.size} as CSV</a></p>""")
    }
    // One service chosen: all its matches can go at once, however many (the list shows SHOWN).
    if (to != null) {
        val n = SavedMatches.countTo(data, to)
        if (n > 0) body.append("""<p class="muted">After a library is scanned anew or imported again, the saved matches to it point to songs it no longer has.</p><p>""" +
            Html.postButton("/tools/matches", "Forget every saved match to ${service(to)} ($n)", "secondary", fields = mapOf("all" to "1", "to" to to),
                confirm = "Forget the $n saved matches to ${service(to)}? The next syncs search those songs again. Songs ignored there stay ignored.") + "</p>")
    }
    body.append("</div>")
    if (list.isEmpty()) body.append("""<div class="card">${if (entries.isEmpty()) "Nothing remembered yet: the list fills up as your syncs run." else "Nothing matches these filters."}</div>""")
    else {
        // Several at once: boxes that belong to the form below through form= (each row holds its own
        // Forget form); Select all / None are plain links, the list drawn again ticked or not.
        val all = r.query["all"] == "1"
        val kept = listOfNotNull(
            query.takeIf { it.isNotEmpty() }?.let { "q=${q(it)}" }, kind?.let { "kind=${it.name}" }, to?.let { "to=${q(it)}" },
        ).joinToString("&")
        val here = "/tools/matches" + if (kept.isEmpty()) "" else "?$kept"
        body.append("""<div class="card"><p class="muted"><a href="${h(here + (if (kept.isEmpty()) "?" else "&") + "all=1")}">Select all</a> · <a href="${h(here)}">None</a></p>""")
        body.append("""<form id="forget-matches" method="post" action="/tools/matches"><input type="hidden" name="bulk" value="1"><button class="secondary">Forget the ticked ones</button></form><ul>""")
        list.take(SHOWN).forEach { e ->
            val target = when (e.kind) {
                SavedMatches.Kind.NOT_FOUND -> "no song found"
                SavedMatches.Kind.IGNORED -> "ignored"
                else -> song(names[SavedMatches.nameKey(e.target, e.chosenId!!)], e.chosenId!!)
            }
            val tag = when (e.kind) { SavedMatches.Kind.CHOSEN -> "Chosen by you"; SavedMatches.Kind.AUTO -> "Automatic"; SavedMatches.Kind.NOT_FOUND -> "Not found"; SavedMatches.Kind.IGNORED -> "Ignored" }
            body.append("""<li><input type="checkbox" name="key" value="${h(e.key)}" form="forget-matches" aria-label="Tick"${if (all) " checked" else ""} style="margin-right:8px">""")
            body.append("${h(service(e.source, e.sourceId))}: ${song(names[SavedMatches.nameKey(e.source, e.sourceId)], e.sourceId)} → ${h(service(e.target))}: $target <span class=\"badge\">$tag</span> ")
            body.append(Html.postButton("/tools/matches", "Forget", "secondary", fields = mapOf("key" to e.key)))
            body.append("</li>")
        }
        body.append("</ul>")
        if (list.size > SHOWN) body.append("""<p class="muted">…and ${list.size - SHOWN} more: search to find them.</p>""")
        body.append("</div>")
    }
    send(r.ex, 200, page(title, body.toString()))
}

private const val SHOWN = 300
