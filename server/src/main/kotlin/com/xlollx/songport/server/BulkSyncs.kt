package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.server.Html.h

/**
 * Several syncs at once, from the home page's Select: the ticked ones run one after another (as Sync
 * all runs them), are turned on or off, or deleted after a confirmation page. Plain links and forms,
 * no JavaScript: the boxes on the cards belong to the bar's form through their form= attribute, since
 * the cards hold forms of their own. Each sync goes through the same code as its own buttons, so a
 * two-way pair is turned on, off or deleted together; on a shared server [env] is this person's own
 * Trackhop, so only their syncs are found.
 */

private const val FORM = "bulk-syncs"

/** Starts [jobs] in this order; the runner's slots take them one after another. What Sync all does. */
internal fun Web.startSyncs(jobs: List<SyncJob>) { runner.startAll(jobs) }

private fun syncCount(n: Int) = tp("status_syncs", n, n)

/** [link] (the home page as filtered now, "/" or "/?…") with more of the address after it. */
private fun homeWith(link: String, more: String) = if (link == "/") "/?$more" else "$link&$more"

/** Above the cards: "N syncs · Select", or in select mode its links and the bar's buttons. */
internal fun Web.bulkSyncsBar(home: String, shown: Int, selecting: Boolean): String {
    if (!selecting) return """<p class="muted sel">${h(syncCount(shown))} · <a href="${h(homeWith(home, "select=1"))}">${th("files_select")}</a></p>"""
    return """<p class="muted"><a href="${h(homeWith(home, "select=1&all=1"))}">${th("review_select_all")}</a> · <a href="${h(homeWith(home, "select=1"))}">${th("sched_none")}</a> · <a href="${h(home)}">${th("tour_done")}</a></p>""" +
        """<form id="$FORM" method="post" action="/syncs/bulk" class="card"><div class="actions">""" +
        """<button name="action" value="run">${th("run_now")}</button> <button class="secondary" name="action" value="on">${th("bell_turn_on")}</button> """ +
        """<button class="secondary" name="action" value="off">${th("charts_spotify_off")}</button> <button class="secondary" name="action" value="edit">${th("web_edit")}</button> <button class="secondary" name="action" value="profile">${th("prof_apply")}</button> <button class="danger" name="action" value="delete">${th("web_delete")}</button></div></form>"""
}

/** A card's box in select mode, ticked with Select all. */
internal fun bulkSyncTick(job: SyncJob, on: Boolean): String =
    """<input type="checkbox" name="job" value="${h(job.id)}" form="$FORM" aria-label="${th("web_select", h(job.name))}"${if (on) " checked" else ""} style="margin-right:10px">"""

/** POST /syncs/bulk: what the bar's buttons (and the delete confirmation) ask for the ticked syncs. */
internal fun Web.bulkSyncs(r: Web.Req) {
    // Ids not in this person's store (another user's, or deleted since) are passed over.
    val ticked = r.rawForm.filter { it.first == "job" }.map { it.second }.distinct().mapNotNull { env.store.job(it) }
    if (ticked.isEmpty()) return redirect(r.ex, "/?select=1&err=${q(tx("web_tick_at_least_one_sync"))}")
    // A sync of a multi sync goes with its group: its card has no box to tick, but a form can name it.
    if (r.form["action"].orEmpty().startsWith("delete")) ticked.firstNotNullOfOrNull { j -> multiOf(j)?.let { j to it } }?.let { (j, g) ->
        return redirect(r.ex, "/multi/${q(g.id)}?err=${q(tx("web_is_part_of_the_multi_sync", j.name, g.name))}")
    }
    when (r.form["action"]) {
        "run" -> {
            // In the list's order, as Sync all; off ones too, as a sync's own Run now.
            val ids = ticked.map { it.id }.toSet()
            startSyncs(env.store.data.jobs.filter { it.id in ids })
            redirect(r.ex, "/?ok=${q(tx("web_running", syncCount(ticked.size)))}")
        }
        "on", "off" -> {
            val on = r.form["action"] == "on"
            // As each sync's own toggle: its two-way half with it; turned on, it is scheduled here.
            ticked.forEach { j -> env.store.job(j.id)?.let { enablePair(it, on) } }
            redirect(r.ex, "/?ok=${q(if (on) tx("web_turned_on", syncCount(ticked.size)) else tx("web_turned_off", syncCount(ticked.size)))}")
        }
        // Their schedule, colour or label, and removals, at once (SchedulesWeb.kt).
        "edit" -> bulkEditPage(r, ticked)
        "edit-apply" -> bulkEditApply(r, ticked)
        // A set of options kept under a name (ProfilesWeb.kt).
        "profile" -> profileApplyPage(r, ticked)
        "profile-apply" -> profileApply(r, ticked)
        "delete" -> confirmDelete(r, goners(ticked))
        "delete-confirmed" -> {
            var gone = 0
            ticked.forEach { j -> env.store.job(j.id)?.let { job -> gone += halves(job).size; deletePair(job) } }
            redirect(r.ex, "/?ok=${q(tx("web_deleted", syncCount(gone)))}")
        }
        else -> redirect(r.ex, "/?select=1")
    }
}

/** The ticked syncs and, for a two-way pair, its other half: what a delete takes away, each once. */
private fun Web.goners(ticked: List<SyncJob>): List<SyncJob> = ticked.flatMap { halves(it) }.distinctBy { it.id }

private fun Web.confirmDelete(r: Web.Req, jobs: List<SyncJob>) {
    val n = syncCount(jobs.size)
    val hidden = jobs.joinToString("") { """<input type="hidden" name="job" value="${h(it.id)}">""" }
    val names = jobs.joinToString("") { "<li>${h(it.name)}</li>" }
    send(
        r.ex, 200,
        page(
            tx("web_delete_2", n),
            """<div class="card"><h2>${th("web_delete_2", n)}</h2><ul>$names</ul><p class="muted">${th("web_the_playlists_on_the_services_stay")}</p>
<form method="post" action="/syncs/bulk">$hidden<input type="hidden" name="action" value="delete-confirmed"><div class="actions"><button class="danger">${th("web_delete_3", n)}</button> <a class="button secondary" href="/?select=1">${th("cancel")}</a></div></form></div>""",
        ),
    )
}
