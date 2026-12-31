package com.xlollx.songport.server

import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.PartsOffers
import com.xlollx.songport.sync.SongPages
import com.xlollx.songport.model.Track
import com.xlollx.songport.server.AskAiWeb.askAi
import com.xlollx.songport.server.AskAiWeb.askAiButton
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.SongParts
import com.xlollx.songport.sync.SyncEngine
import kotlinx.serialization.json.Json

/**
 * After a run, what the app's review screens do: the tracks not found (take the suggestion, search
 * by hand and pick, or ignore), the uncertain matches (confirm, or search for the right one), and
 * the tracks a mirror sync removed (put them back). Under /syncs/<id>/review/<report id>. Ticked
 * rows are kept, removed or ignored together (issue #26).
 */
private val json = Json { ignoreUnknownKeys = true }

/** The reasons of a result or a match in the app's own words, one after the other; "" when there is none. */
internal fun reasons(notes: List<MatchExplain.Note>): String = notes.joinToString(" · ") { n -> MatchExplain.text(n).let { (name, words) -> Texts.t(name, *words.toTypedArray()) } }

/** Why [m], or a track only proposed, is to check ([MatchExplain.ofReview]). */
internal fun Web.reviewReasons(job: SyncJob, m: MatchReview): String =
    reasons(MatchExplain.ofReview(env.store.data, job, m, SyncEngine(env).matchPolicy(job)))

/** The exact copies between the services of [jobs]: where two songs told apart may take one off ([SyncEngine.copiesBetween]). */
private fun Web.exactCopies(jobs: List<SyncJob>): String = jobs.flatMap { SyncEngine(env).copiesBetween(it) }.distinctBy { it.id }.joinToString(", ") { it.name }

/** What to ask before [source] and [chosen] are told apart; null where no exact copy takes one off for it. */
internal fun Web.twoSongsWarning(jobs: List<SyncJob>, source: Track, chosen: Track): String? =
    exactCopies(jobs).takeIf { it.isNotEmpty() }?.let { Texts.t("review_two_songs_body", source.title, chosen.title, it) }

/** The same for the answers of the pages, the API and the command line: " …" or "". */
internal fun Web.exactCopiesLine(jobs: List<SyncJob>): String =
    exactCopies(jobs).takeIf { it.isNotEmpty() }?.let { " " + tx("web_exact_copies_keep_only", it) }.orEmpty()

/** A line under a song with [text]; nothing for none. */
private fun reasonLine(text: String): String = if (text.isEmpty()) "" else "<br><span class=\"muted\">${h(text)}</span>"

/** What opening [p] does, in words, as the app says it. */
internal fun openWords(p: SongPages.Page): String = tx(if (p.exact) "search_open_in" else "match_view_search_on", p.service)

/** A link to hear a song on its service (#266), after its name; "" where it has no page there. */
internal fun openLink(p: SongPages.Page?, before: String = " · "): String =
    if (p == null) "" else before + "<a href=\"${h(p.url)}\" target=\"_blank\" rel=\"noopener noreferrer\">${h(openWords(p))}</a>"

/** [name] (HTML) as the link to its song, in lists of many. */
internal fun openName(p: SongPages.Page?, name: String): String =
    if (p == null) name else "<a href=\"${h(p.url)}\" target=\"_blank\" rel=\"noopener noreferrer\" title=\"${h(openWords(p))}\">$name</a>"

internal fun Web.sourcePage(job: SyncJob, t: Track): SongPages.Page? = SongPages.ofSource(env, job, t)
internal fun Web.targetPage(job: SyncJob, t: Track): SongPages.Page? = SongPages.of(env, Providers.byId(job.target.provider), t)

private fun encode(t: Track) = json.encodeToString(Track.serializer(), t)

internal fun Web.review(r: Web.Req, job: SyncJob, rest: List<String>) {
    val report = rest.getOrNull(0)?.let { id -> env.store.data.reports.firstOrNull { it.id == id && it.jobId == job.id } }
        ?: return send(r.ex, 404, page(tx("web_unknown_run"), """<p><a href="/syncs/${q(job.id)}">${th("nav_back")}</a></p>"""))
    val base = "/syncs/${q(job.id)}/review/${q(report.id)}"
    val action = rest.getOrNull(1)
    if (r.method != "POST") {
        return when (action) {
            null -> reviewPage(r, job, report)
            "search" -> searchPage(r, job, report, base)
            "why" -> whyPage(r, job, report, base)
            else -> send(r.ex, 404, errorPage(404))
        }
    }
    // It answers with the same page of results, and changes nothing.
    if (action == "ask-ai") return searchPage(r, job, report, base, r.form)
    val engine = SyncEngine(env)
    val srcId = r.form["track"].orEmpty()
    // The chosen track comes from this server's own search page; only its source track is looked up here.
    fun chosen(): Track? = r.form["chosen"]?.let { runCatching { json.decodeFromString(Track.serializer(), it) }.getOrNull() }
    val unmatched = report.unmatchedTracks.firstOrNull { it.id == srcId }
    val uncertain = report.reviewTracks.firstOrNull { it.source.id == srcId }
    // The ticked rows of a section ("pick" repeated: a map would keep only the last).
    val ticked = r.rawForm.filter { it.first == "pick" }.map { it.second }.toSet()
    val tickedReviews = report.reviewTracks.filter { it.source.id in ticked }
    val tickedTracks = report.unmatchedTracks.filter { it.id in ticked }
    fun tracks(n: Int) = tp("web_n_tracks", n, n)
    val result = runCatching {
        when (action) {
            // Several tracks that together are the song, ticked in the search.
            "resolve-parts", "replace-parts" -> {
                val c = PartsWeb.chosen(r.rawForm).ifEmpty { error("No track chosen.") }
                val names = c.joinToString(" + ") { it.title }
                if (action == "resolve-parts") {
                    runBlocking { engine.resolveManually(job, report.id, unmatched ?: error("That track is no longer in the list."), c) }
                    tx("web_added_2", c.first().artistLine, names)
                } else {
                    runBlocking { engine.replaceMatch(job, report.id, uncertain ?: error("That match is no longer in the list."), c) }
                    tx("web_replaced_with", c.first().artistLine, names)
                }
            }
            "resolve" -> {
                val c = chosen() ?: error("No track chosen.")
                runBlocking { engine.resolveManually(job, report.id, unmatched ?: error("That track is no longer in the list."), c) }
                tx("web_added_2", c.artistLine, c.title)
            }
            // One song that is several tracks there, or the other way round, as the search recognised it.
            "together" -> {
                val o = PartsOffers.of(env.store.data, job, report).firstOrNull { it.key == r.form["offer"] }
                if (o == null || !runBlocking { engine.takeOffer(o.key, report.id) }) error(tx("parts_offer_gone"))
                tx("web_added_2", o.one.artistLine, (if (o.merge) listOf(o.one) else o.parts).joinToString(" + ") { it.title })
            }
            "not-together" -> { engine.refuseOffer(r.form["offer"].orEmpty()); tx("web_saved_2", tx("parts_offer_no")) }
            "ignore" -> {
                engine.ignore(job, report.id, unmatched ?: error("That track is no longer in the list."))
                tx("web_ignored_it_will_not_be_searched")
            }
            "ignore-many" -> {
                if (tickedTracks.isEmpty()) error("Tick the tracks first.")
                engine.ignore(job, report.id, tickedTracks)
                tx("web_ignored_not_searched_for_again_on", tracks(tickedTracks.size))
            }
            "keep-many" -> {
                if (tickedReviews.isEmpty()) error("Tick the matches first.")
                engine.confirmMatches(report.id, tickedReviews)
                tx("web_kept", tracks(tickedReviews.size))
            }
            // The two may be another version of each other, and the person says that they are two songs.
            "two" -> {
                engine.twoSongs(job, listOf(uncertain ?: error("That match is no longer in the list.")))
                tx("web_two_songs_from_now_on") + exactCopiesLine(listOf(job))
            }
            "discard", "discard-many" -> {
                val list = if (action == "discard") listOf(uncertain ?: error("That match is no longer in the list.")) else tickedReviews
                if (list.isEmpty()) error("Tick the matches first.")
                val n = runBlocking { engine.discardMatches(job, report.id, list) }
                if (Providers.byId(job.target.provider)?.canRemoveTracks == false) tx("web_no_longer_synced_does_not_let", tracks(list.size), label(job.target.provider))
                else tx("web_removed_from_this_sync_no_longer", tracks(n), label(job.target.provider))
            }
            "confirm" -> {
                engine.confirmMatch(report.id, uncertain ?: error("That match is no longer in the list."))
                tx("web_kept_2")
            }
            "replace" -> {
                val c = chosen() ?: error("No track chosen.")
                runBlocking { engine.replaceMatch(job, report.id, uncertain ?: error("That match is no longer in the list."), c) }
                tx("web_replaced_with", c.artistLine, c.title)
            }
            "restore" -> {
                runBlocking { engine.restoreRemoved(job, report) }
                tx("web_put_back_tracks", report.removedTracks.size)
            }
            else -> error("Unknown action.")
        }
    }
    env.store.flush()
    result.fold(
        onSuccess = { redirect(r.ex, "$base?ok=${q(it)}") },
        onFailure = { redirect(r.ex, "$base?err=${q(it.message ?: it.javaClass.simpleName)}") },
    )
}

private fun Web.reviewPage(r: Web.Req, job: SyncJob, report: SyncReport) {
    // The target's entries read ahead while the page is open: removing a wrong match then needs no
    // read of its own. One read per playlist at a time; nothing when the entries are already known.
    val chosen = report.reviewTracks.map { it.chosen }
    if (chosen.isNotEmpty() && (report.targetId == null || report.targetId == job.target.playlistId)) {
        kotlin.concurrent.thread(isDaemon = true, name = "review-read-ahead") { runBlocking { SyncEngine(env).prefetchEntries(job, chosen) } }
    }
    val base = "/syncs/${q(job.id)}/review/${q(report.id)}"
    val canWrite = job.target.playlistId != null
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${h(label(job.source.provider))}: ${h(job.source.playlistName)} → ${h(label(job.target.provider))}: ${h(job.target.playlistName)} · ${th("web_run_of", h(Html.date(report.startedEpoch)))} · <a href="/syncs/${q(job.id)}">${th("web_back_to_the_sync")}</a></p>""")
    if (report.unmatchedTracks.isEmpty() && report.reviewTracks.isEmpty() && report.removedTracks.isEmpty()) {
        body.append("""<div class="card">${th("web_nothing_left_to_review_in_this")}</div>""")
    }
    for (o in PartsOffers.of(env.store.data, job, report))
        body.append(OfferWeb.card(o, label(job.target.provider), canWrite) { action, text, style -> Html.postButton("$base/$action", text, style, mapOf("offer" to o.key)) })
    if (report.unmatchedTracks.isNotEmpty()) {
        // Found, and refused by the target's service when added (#95): listed here to fix the same way, said apart.
        val rejected = report.unmatchedTracks.count { it.id in report.rejected }
        val heading = if (rejected == 0) th("web_not_found_2", report.unmatchedTracks.size)
            else th("web_not_found_rejected_by", report.unmatchedTracks.size - rejected, h(label(job.target.provider)), rejected)
        body.append("""<h2>$heading</h2><p class="muted">${th("web_pick_the_right_one_once_trackhop")}</p>""")
        retryNotFoundButton(job, report, runner.isRunning(job.id)).takeIf { it.isNotEmpty() }?.let { body.append("""<div class="actions">$it<span class="muted">${th("web_after_your_server_scanned_its")}</span></div>""") }
        if (com.xlollx.songport.sync.MusicBrainz.neededBy(job.target.provider)) body.append("""<p class="muted">${h(env.text("mb_add_hint", label(job.target.provider)))}</p>""")
        if (report.unmatchedTracks.size > 1) {
            body.append(bulkBar("bulk-u", "$base/ignore-many", listOf("""<button class="secondary">${th("web_ignore_the_ticked")}</button>""")))
        }
        for (t in report.unmatchedTracks) {
            val sug = report.suggestions[t.id]
            body.append("""<div class="card"><div class="row">${tick("bulk-u", t.id, report.unmatchedTracks.size)}<div style="flex:1"><b>${h(t.title)}</b><br><span class="muted">${h(t.artistLine)}${if (t.album.isNotBlank()) " · " + h(t.album) else ""}</span>${openLink(sourcePage(job, t))}""")
            if (t.id in report.absent) body.append("""<br><span class="muted">${th("web_had_no_result_at_all", h(label(job.target.provider)))}</span>""")
            // Listed by the service, not offered in the account's country on any edition of its album.
            if (t.id in report.unavailable) body.append("""<br><span class="muted">${th("web_not_available_in_your_country_on", h(label(job.target.provider)))}</span>""")
            report.rejected[t.id]?.let { body.append("""<br><span class="muted">${th("web_tofix_rejected", h(label(job.target.provider)), h(it))}</span>""") }
            if (sug != null) body.append("""<br>${th("web_closest", h(sug.artistLine), h(sug.title))}${openLink(targetPage(job, sug))}${reasonLine(reviewReasons(job, MatchReview(t, sug, 0.0)))}""")
            body.append("</div><div class=\"actions\">")
            if (canWrite && sug != null) body.append(Html.postButton("$base/resolve", tx("web_use_it"), fields = mapOf("track" to t.id, "chosen" to encode(sug))))
            if (canWrite) body.append(""" <a class="button secondary" href="$base/search?track=${q(t.id)}&mode=resolve">${th("files_search")}</a> """)
            if (t.id !in report.rejected && com.xlollx.songport.sync.MusicBrainz.neededBy(job.target.provider))
                body.append(""" <a class="button secondary" href="${h(com.xlollx.songport.sync.MusicBrainz.addLink(t))}" target="_blank" rel="noopener">${h(env.text("mb_add"))}</a> """)
            body.append(""" <a class="button secondary" href="$base/why?track=${q(t.id)}">${h(env.text("why_not_matched_q"))}</a> """)
            body.append(Html.postButton("$base/ignore", tx("unmatched_ignore"), "secondary", fields = mapOf("track" to t.id)))
            body.append("</div></div></div>")
        }
    }
    if (report.reviewTracks.isNotEmpty()) {
        body.append("""<h2>${th("web_to_check_3", report.reviewTracks.size)}</h2><p class="muted">${th("web_matches_trackhop_was_not_sure_of")}</p>""")
        val dstName = label(job.target.provider)
        val removes = Providers.byId(job.target.provider)?.canRemoveTracks != false
        val ask = if (removes) tx("web_take_the_ticked_matches_out_of", dstName)
            else tx("web_does_not_let_trackhop_remove_tracks", dstName)
        if (report.reviewTracks.size > 1) {
            body.append(
                bulkBar(
                    "bulk-r", "$base/keep-many",
                    listOf(
                        """<button>${th("web_keep_the_ticked")}</button>""",
                        if (canWrite) """<button class="secondary" formaction="$base/discard-many" onclick="return confirm('${h(Html.js(ask))}')">${th("web_remove_the_ticked")}</button>""" else "",
                    ),
                ),
            )
        }
        val whys = report.reviewTracks.associateWith { MatchExplain.ofReview(env.store.data, job, it, SyncEngine(env).matchPolicy(job)) }
        val gathered = MatchExplain.gathered(whys)
        if (gathered.isNotEmpty()) {
            val picks = gathered.joinToString("") { """<input type="hidden" name="pick" value="${h(it.source.id)}">""" }
            body.append("""<div class="card"><b>${h(Texts.t("review_maybe_title", gathered.size))}</b><p class="muted">${h(Texts.t("review_maybe_body"))}</p><form method="post" action="$base/keep-many">$picks<button>${h(Texts.t("review_keep_all"))}</button></form></div>
<details><summary>${h(Texts.t("review_look_each"))}</summary>""")
        }
        for (m in report.reviewTracks.sortedBy { it !in gathered }) {
            if (gathered.isNotEmpty() && m == report.reviewTracks.firstOrNull { it !in gathered }) body.append("</details>")
            body.append(
                """<div class="card"><div class="row">${tick("bulk-r", m.source.id, report.reviewTracks.size)}<div style="flex:1">${h(m.source.artistLine)} — <b>${h(m.source.title)}</b>${openLink(sourcePage(job, m.source))}<br>
<span class="muted">${th("web_became")}</span> ${h(m.chosen.artistLine)} — ${h(if (m.parts.isEmpty()) m.chosen.title else m.parts.joinToString(" + ") { it.title })} <span class="badge">${(m.score * 100).toInt()}%</span>${openLink(targetPage(job, m.chosen))}${reasonLine(reasons(whys.getValue(m)))}</div><div class="actions">""",
            )
            body.append(Html.postButton("$base/confirm", tx("web_right"), fields = mapOf("track" to m.source.id)))
            if (MatchExplain.maybeTwo(whys.getValue(m))) body.append(" " + Html.postButton("$base/two", tx("review_two_songs"), "secondary", fields = mapOf("track" to m.source.id),
                confirm = twoSongsWarning(listOf(job), m.source, m.chosen)))
            if (canWrite) body.append(""" <a class="button secondary" href="$base/search?track=${q(m.source.id)}&mode=replace">${th("review_change")}</a> """)
            if (canWrite) body.append(Html.postButton("$base/discard", tx("web_updater_remove"), "secondary", fields = mapOf("track" to m.source.id), confirm = if (removes) tx("web_take_this_match_out_of_this", dstName) else ask))
            body.append("</div></div></div>")
        }
        if (gathered.size == report.reviewTracks.size) body.append("</details>")
    }
    if (report.removedTracks.isNotEmpty()) {
        body.append("""<h2>${th("web_removed_3", report.removedTracks.size)}</h2><div class="card"><p class="muted">${th("web_mirror_removals_took_these_out_of")}</p><ul>""")
        report.removedTracks.take(100).forEach { body.append("<li>${h(it.artistLine)} — ${h(it.title)}</li>") }
        if (report.removedTracks.size > 100) body.append("<li class=\"muted\">…</li>")
        body.append("</ul>")
        val whyNot = SyncEngine(env).cannotRestore(job)
        if (whyNot != null) body.append("""<p class="muted">${h(whyNot)}</p>""")
        else if (canWrite) body.append(Html.postButton("$base/restore", tx("web_put_them_back"), "secondary", confirm = tx("web_add_these_tracks_back_to_the", report.removedTracks.size)))
        body.append("</div>")
    }
    send(r.ex, 200, page(tx("web_review_2", job.name), body.toString()))
}

/**
 * "Why wasn't it matched?" (2.2): the closest candidates the target's search gives for a track not
 * found, each with its score against the sync's threshold and the parts that make it up.
 */
private fun Web.whyPage(r: Web.Req, job: SyncJob, report: SyncReport, base: String) {
    val srcId = r.query["track"].orEmpty()
    val source = report.unmatchedTracks.firstOrNull { it.id == srcId }
        ?: return redirect(r.ex, "$base?err=${q(tx("web_that_track_is_no_longer_in"))}")
    val canWrite = Providers.byId(job.target.provider)?.canWrite == true
    val body = StringBuilder()
    body.append("""<p><b>${h(source.title)}</b> — ${h(source.artistLine)}${duration(source.durationMs)}${openLink(sourcePage(job, source))} · <a href="$base">${th("web_back_to_the_review")}</a></p>""")
    val result = runCatching { runBlocking { whyRows(job, source) } }
    result.exceptionOrNull()?.let { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>""") }
    result.getOrNull()?.let { rows ->
        if (rows.isEmpty()) body.append("""<div class="card muted">${h(env.text("why_none"))}</div>""")
        else {
            body.append("""<div class="card" style="overflow-x:auto"><table><tr><th>${th("web_candidate")}</th><th>${th("web_score")}</th><th>${th("diy_col_title")}</th><th>${th("diy_col_artist")}</th><th>${th("lb_length")}</th><th>${th("why_axis_version")}</th><th>${th("diy_col_album")}</th><th></th></tr>""")
            for (e in rows) {
                val t = e.track
                body.append("""<tr><td>${h(t.title)} — ${h(t.artistLine)}${duration(t.durationMs)}${openLink(targetPage(job, t))}<br><span class="muted">${h(reasons(e.notes))}</span></td>""")
                body.append("""<td><b>${pct(e.score)}%</b></td><td>${pct(e.title)}%</td><td>${e.artist?.let { "${pct(it)}%" } ?: "–"}</td>""")
                body.append("""<td>×${"%.2f".format(e.length)}</td><td>×${"%.2f".format(e.version)}</td><td>×${"%.2f".format(e.album)}</td><td>""")
                if (canWrite) body.append(Html.postButton("$base/resolve", tx("review_use_this"), "secondary", fields = mapOf("track" to srcId, "chosen" to encode(t))))
                body.append("</td></tr>")
            }
            body.append("</table></div>")
        }
    }
    body.append("""<p class="muted">${th("web_a_match_needs", pct(job.policy.acceptThreshold))} API: GET /api/v1/syncs/{sync}/why?track=… · CLI: trackhop why &lt;sync&gt; "Artist - Title"</p>""")
    send(r.ex, 200, page(env.text("why_not_matched"), body.toString()))
}

/** The closest candidates for [source] on [job]'s target, explained (the pages, the API and the CLI). */
internal suspend fun Web.whyRows(job: SyncJob, source: Track): List<MatchExplain.Explained> {
    val query = listOf(source.artistLine, source.title).filter { it.isNotBlank() }.joinToString(" - ")
    val engine = SyncEngine(env)
    val found = engine.searchOnTarget(job, query, source)
    // Scored as the sync's runs score on this target (a personal server's file names), never otherwise.
    return MatchExplain.explained(found, source, engine.matchPolicy(job))
}

private fun pct(v: Double) = Math.round(v.coerceIn(0.0, 1.0) * 100)

/** [asked]: what the form sent when the AI is asked about the results; null: the search alone. */
private fun Web.searchPage(r: Web.Req, job: SyncJob, report: SyncReport, base: String, asked: Map<String, String>? = null) {
    val given = asked ?: r.query
    val srcId = given["track"].orEmpty()
    val replace = given["mode"] == "replace"
    val source: Track = (if (replace) report.reviewTracks.firstOrNull { it.source.id == srcId }?.source else report.unmatchedTracks.firstOrNull { it.id == srcId })
        ?: return redirect(r.ex, "$base?err=${q(tx("web_that_track_is_no_longer_in"))}")
    val query = given["q"]?.takeIf { it.isNotBlank() } ?: listOf(source.artistLine, source.title).filter { it.isNotBlank() }.joinToString(" - ")
    val body = StringBuilder()
    body.append("""<p class="muted">${th("web_looking_for", h(source.title))}${openLink(sourcePage(job, source))} · ${th("web_on_back_to_the_review", h(source.artistLine), if (source.album.isNotBlank()) " · " + h(source.album) else "", h(label(job.target.provider)), """<a href="$base">""")}</p>""")
    body.append(
        """<form method="get" action="$base/search" class="card"><input type="hidden" name="track" value="${h(srcId)}"><input type="hidden" name="mode" value="${if (replace) "replace" else "resolve"}">
<label>${th("web_search_artist_title_the_title_alone")}</label><input type="text" name="q" value="${h(query)}"><p><button>${th("files_search")}</button>${askAiButton("$base/ask-ai")}</p></form>""",
    )
    // From the review's list: an album's link pasted adds every song to fix that the album holds.
    val result = runCatching { runBlocking { SyncEngine(env).searchOnTarget(job, query, source, report.id.takeIf { !replace }) } }
    result.exceptionOrNull()?.let { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>""") }
    result.getOrNull()?.let { first ->
        val ai = if (asked == null) null else runCatching { runBlocking { askAi(first, source, label(job.target.provider)) { q -> SyncEngine(env).searchOnTarget(job, q, source) } } }
            .onFailure { body.append("""<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div>""") }.getOrNull()
        val found = ai?.found ?: first
        ai?.let { body.append(AskAiWeb.note(it)) }
        if (found.added.isNotEmpty()) body.append("""<div class="card">${h(env.text("search_album_added", label(job.target.provider), found.added.joinToString(", ")))}</div>""")
        // The album took this very song too: it is no longer in the list, nothing to pick for it.
        if (!replace && found.added.isNotEmpty() && env.store.report(report.id)?.unmatchedTracks?.none { it.id == srcId } != false) {
            body.append("""<p><a class="button" href="$base">${th("web_back_to_the_review")}</a></p>""")
            return@let
        }
        if (found.hits.isEmpty()) body.append("""<div class="card muted">${th("web_no_results_try_the_title_alone")}</div>""")
        if (found.albumFound == false) body.append("""<p class="muted">${th("web_the_album_is_not_on", h(found.album), h(label(job.target.provider)))}</p>""")
        val several = SongParts.offered(job)
        if (several && found.hits.isNotEmpty()) body.append(PartsWeb.bar("$base/${if (replace) "replace" else "resolve"}-parts", mapOf("track" to srcId), "${job.id}:$srcId", source.durationMs))
        for (hit in if (ai == null) found.hits.take(25) else found.hits) {
            val picked = hit.track.id == ai?.pick
            val where = when (hit.kind) {
                TargetSearch.Kind.ALBUM -> th("web_from_the_album")
                TargetSearch.Kind.VIDEO -> th("search_tag_video")
                TargetSearch.Kind.SONG -> null
            }
            body.append(
                """<div class="card"><div class="row">${if (several) PartsWeb.tick(hit.track) else ""}<div${if (several) " style=\"flex:1\"" else ""}><b>${h(hit.track.title)}</b><br><span class="muted">${h(hit.track.artistLine)}${if (hit.track.album.isNotBlank()) " · " + h(hit.track.album) else ""}${duration(hit.track.durationMs)}</span>${openLink(targetPage(job, hit.track))}
${if (picked) """<span class="badge">${th("search_tag_ai")}</span> """ else ""}${where?.let { """<span class="badge">$it</span> """ } ?: ""}<span class="badge">${(hit.score * 100).toInt()}%</span>${reasonLine(reasons(hit.why?.label.orEmpty()))}</div><div class="actions">""" +
                    Html.postButton("$base/${if (replace) "replace" else "resolve"}", tx("collection_pick"), if (hit.why?.likely == false && !picked) "secondary" else "", fields = mapOf("track" to srcId, "chosen" to encode(hit.track))) +
                    "</div></div></div>",
            )
        }
        if (several) body.append(PartsWeb.SCRIPT)
    }
    send(r.ex, 200, page(tx("web_find_the_right_track"), body.toString()))
}

/** The form a section's ticked rows go with, its "tick all" box and its buttons. */
private fun bulkBar(form: String, action: String, buttons: List<String>): String =
    """<form id="$form" method="post" action="${h(action)}"></form><div class="card row"><label class="check" style="margin:0"><input type="checkbox" """ +
        """onchange="for(const c of document.querySelectorAll('input[name=pick][form=$form]'))c.checked=this.checked"> ${th("web_tick_all")}</label>""" +
        """<div class="actions">${buttons.filter { it.isNotEmpty() }.joinToString(" ") { it.replace("<button", "<button form=\"$form\"") }}</div></div>"""

/** A row's box for its section's form; none in a section of one. */
private fun tick(form: String, id: String, rows: Int): String =
    if (rows < 2) "" else """<input type="checkbox" name="pick" value="${h(id)}" form="$form" aria-label="${th("web_tick")}" style="margin-right:10px">"""

private fun duration(ms: Long): String = if (ms <= 0) "" else " · %d:%02d".format(ms / 60000, ms / 1000 % 60)

/** Whether a run left anything to review. */
internal fun SyncReport.hasReview(): Boolean = unmatchedTracks.isNotEmpty() || reviewTracks.isNotEmpty() || removedTracks.isNotEmpty()
