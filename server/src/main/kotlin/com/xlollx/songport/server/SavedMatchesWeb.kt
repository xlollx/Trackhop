package com.xlollx.songport.server

import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SongPages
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
    val shared = com.xlollx.songport.shared.SharedNames.resolver(env, tx("web_several_multi_syncs"))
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
    val title = tx("saved_matches_title")
    val data = env.store.data
    val entries = SavedMatches.entries(data)
    if (r.method == "POST" && r.form["bulk"] == "1") {
        // "Forget the ticked ones": each through the same Forget as its own button.
        val keys = r.rawForm.filter { it.first == "key" }.map { it.second }.toSet()
        val ticked = entries.filter { it.key in keys }
        if (ticked.isEmpty()) return redirect(r.ex, "/tools/matches?err=${q(tx("web_tick_at_least_one_match"))}")
        SavedMatches.forget(env.store, ticked)
        return redirect(r.ex, "/tools/matches?ok=${q(tp("web_matches_forgotten", ticked.size, ticked.size))}")
    }
    // A song that a sync put together by itself: one of its own again, its added tracks out of the playlists.
    r.form["undo-parts"]?.takeIf { r.method == "POST" }?.let { key ->
        val n = runCatching { kotlinx.coroutines.runBlocking { com.xlollx.songport.sync.SyncEngine(env).undoOffer(key) } }
            .getOrElse { return redirect(r.ex, "/tools/matches?err=${q(it.message ?: tx("web_error"))}") }
        return redirect(r.ex, "/tools/matches?ok=${q(tx("parts_own_undone", n))}")
    }
    if (r.method == "POST" && r.form["all"] == "1") {
        // Every saved match to one service, beyond the rows shown (#95: a library imported anew).
        val to = r.form["to"]?.takeIf { it.isNotBlank() } ?: return redirect(r.ex, "/tools/matches?err=${q(tx("web_choose_the_service_first_to"))}")
        val n = SavedMatches.forgetAllTo(env.store, to)
        env.log("matches", "every saved match to $to forgotten ($n)")
        return redirect(r.ex, "/tools/matches?to=${q(to)}&ok=${q(tp("web_saved_matches_forgotten_the_next", n, n))}")
    }
    if (r.method == "POST") {
        val e = entries.firstOrNull { it.key == r.form["key"] } ?: return redirect(r.ex, "/tools/matches?err=${q(tx("web_no_longer_remembered"))}")
        SavedMatches.forget(env.store, e)
        return redirect(r.ex, "/tools/matches?ok=${q(tx("saved_matches_forgotten"))}")
    }
    val names = savedNames(data)
    val query = r.query["q"].orEmpty()
    val kind = r.query["kind"]?.let { k -> SavedMatches.Kind.entries.firstOrNull { it.name.equals(k, ignoreCase = true) } }
    val to = r.query["to"]?.takeIf { it.isNotBlank() }
    val list = entries.filter { (to == null || it.targetService == to) && (kind == null || it.kind == kind) && SavedMatches.matches(it, names, query) }
    val namer = savedServiceNamer()
    fun service(family: String, key: String? = null) = namer(family, key)
    if (r.query["export"] == "csv") return streamSavedMatchesCsv(r.ex, kind, to, query)
    val providers = HashMap<String, com.xlollx.songport.providers.MusicProvider?>()
    // The name opens the song on its service (#266). An album's or an artist's id is no song's: the target's part after "#" says which.
    fun song(t: Track?, id: String, family: String, kind: String): String {
        val fam = family.substringBefore('#')
        val on = providers.getOrPut(fam) { Providers.connectors().firstOrNull { FileStore.family(it.id) == fam && it.isConnected(env) } ?: Providers.all().firstOrNull { FileStore.family(it.id) == fam } }
        val name = t?.let { "${h(it.title)}${if (it.artists.isNotEmpty()) " · " + h(it.artistLine) else ""}" } ?: """<span class="muted">${h(id)}</span>"""
        return openName(SongPages.of(env, on, (t ?: Track(id = id, title = "")).copy(id = id, kind = kind)), name)
    }
    val body = StringBuilder(notice(r))
    body.append(PhoneLook.matchTabs(com.xlollx.songport.sync.ToFix.count(env.store.data), saved = true))
    val kinds = listOf(null to tx("accounts_filter_all"), SavedMatches.Kind.CHOSEN to tx("saved_matches_chosen"), SavedMatches.Kind.NOT_FOUND to tx("web_stats_chart_not_found"), SavedMatches.Kind.IGNORED to tx("saved_matches_ignored"))
    val targets = entries.map { it.targetService }.distinct()
    body.append("""<form method="get" action="/tools/matches" class="card wt-form wt-filter"><input type="search" name="q" value="${h(query)}" placeholder="${th("saved_matches_search")}" aria-label="${th("saved_matches_search")}"> <select name="kind">""")
    kinds.forEach { (k, label) -> body.append("""<option value="${k?.name.orEmpty()}"${if (k == kind) " selected" else ""}>${h(label)} (${entries.count { k == null || it.kind == k }})</option>""") }
    body.append("""</select> <select name="to"><option value="">${th("saved_matches_to_all")}</option>""")
    targets.forEach { t -> body.append("""<option value="${h(t)}"${if (t == to) " selected" else ""}>${th("saved_matches_to", h(service(t)))}</option>""") }
    body.append("""</select><p class="wt-do"><button>${th("web_stats_show")}</button></p></form>""")
    if (list.isNotEmpty()) {
        val asked = listOfNotNull("export=csv", query.takeIf { it.isNotEmpty() }?.let { "q=${q(it)}" }, kind?.let { "kind=${it.name}" }, to?.let { "to=${q(it)}" }).joinToString("&")
        body.append("""<p class="wt-all"><a class="button secondary" href="${h("/tools/matches?$asked")}">${th("web_export_these_as_csv", list.size)}</a></p>""")
    }
    // One service chosen: all its matches can go at once, however many (the list shows SHOWN).
    if (to != null) {
        val n = SavedMatches.countTo(data, to)
        if (n > 0) body.append("""<div class="card wt-t1"><p class="muted">${th("web_after_a_library_is_scanned_anew")}</p><div class="wt-do">""" +
            Html.postButton("/tools/matches", tx("web_forget_every_saved_match_to_2", service(to), n), "secondary", fields = mapOf("all" to "1", "to" to to),
                confirm = tx("web_forget_the_saved_matches_to_the", n, service(to))) + "</div></div>")
    }
    if (query.isEmpty() && kind == null && to == null) body.append(OfferWeb.own(com.xlollx.songport.sync.PartsOffers.applied(data), { service(it.substringAfterLast('>')) }) { key ->
        Html.postButton("/tools/matches", tx("unplayable_undo"), "secondary", fields = mapOf("undo-parts" to key))
    })
    if (list.isEmpty()) body.append("""<div class="wt-none"><span class="ei">${PhoneLook.icon("link")}</span><p>${if (entries.isEmpty()) th("saved_matches_empty") else th("saved_matches_no_results")}</p></div>""")
    else {
        // Several at once: boxes that belong to the form below through form= (each row holds its own
        // Forget form); Select all / None are plain links, the list drawn again ticked or not.
        val all = r.query["all"] == "1"
        val kept = listOfNotNull(
            query.takeIf { it.isNotEmpty() }?.let { "q=${q(it)}" }, kind?.let { "kind=${it.name}" }, to?.let { "to=${q(it)}" },
        ).joinToString("&")
        val here = "/tools/matches" + if (kept.isEmpty()) "" else "?$kept"
        body.append("""<form id="forget-matches" method="post" action="/tools/matches" class="wt-ticked"><input type="hidden" name="bulk" value="1"><span class="muted"><a href="${h(here + (if (kept.isEmpty()) "?" else "&") + "all=1")}">${th("review_select_all")}</a> · <a href="${h(here)}">${th("sched_none")}</a></span><button class="secondary">${th("web_forget_the_ticked_ones")}</button></form><div class="card wt-l">""")
        list.take(SHOWN).forEach { e ->
            val target = when (e.kind) {
                SavedMatches.Kind.NOT_FOUND -> th("saved_matches_none_found")
                SavedMatches.Kind.IGNORED -> th("saved_matches_ignored_line")
                else -> song(SavedMatches.chosen(e, names), e.chosenId!!, e.target, e.target.substringAfter('#', ""))
            }
            val tag = when (e.kind) { SavedMatches.Kind.CHOSEN -> tx("saved_matches_chosen"); SavedMatches.Kind.AUTO -> tx("files_names_auto"); SavedMatches.Kind.NOT_FOUND -> tx("web_stats_chart_not_found"); SavedMatches.Kind.IGNORED -> tx("saved_matches_ignored") }
            // A row: the box, the song and under it the one chosen for it, how it was chosen, and the way to forget it.
            body.append("""<div class="wt-r wt-m"><input type="checkbox" name="key" value="${h(e.key)}" form="forget-matches" aria-label="${th("web_tick")}"${if (all) " checked" else ""}>""")
            body.append("""<div><small>${h(service(e.source, e.sourceId))} → ${h(service(e.target))} <span class="badge">${h(tag)}</span></small> <b>${song(names[SavedMatches.nameKey(e.source, e.sourceId)], e.sourceId, e.source, e.target.substringAfter('#', ""))}</b> <span>→ $target</span></div>""")
            body.append(Html.postButton("/tools/matches", tx("saved_matches_forget_short"), "link", fields = mapOf("key" to e.key)))
            body.append("</div>")
        }
        body.append("</div>")
        if (list.size > SHOWN) body.append("""<p class="muted wt-foot">…${th("web_and_more_search_to_find_them", list.size - SHOWN)}</p>""")
    }
    body.append(ToolLook.about(th("web_everything_trackhop_remembers_2", """<a href="/tofix">""")))
    send(r.ex, 200, page(title, ToolLook.look(body.toString())))
}

private const val SHOWN = 300
