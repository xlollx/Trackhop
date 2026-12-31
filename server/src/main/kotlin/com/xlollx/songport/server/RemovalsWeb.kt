package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.SyncEngine

/**
 * Removals a run held back, under /syncs/<id>/removals: what the app's preview does with its tick.
 * A run that would take away a quarter or more of the destination (or of what a two-way pair had
 * in common) keeps those tracks, since a playlist the service listed only in part looks the same.
 * Here the person sees them and confirms: the next run started by hand removes exactly these, once,
 * within twelve hours. A scheduled run never does.
 */
internal fun Web.heldRemovals(r: Web.Req, job: SyncJob) {
    val back = "/syncs/${q(job.id)}"
    val title = tx("web_removals_held_back_2")
    if (r.method == "POST" && r.form["follows"] == "on") {
        // One tap: this playlist renews itself, so its big removals need no confirmation any more.
        if (job.mirrorRemovals && !job.archive) env.store.upsertJob(job.copy(followsChanges = true))
        return redirect(r.ex, "$back?ok=${q(tx("preview_follows_done"))}")
    }
    if (r.method == "POST") {
        val ids = r.rawForm.filter { it.first == "id" }.map { it.second }
        if (r.form["confirm"] != "on" || ids.isEmpty()) return redirect(r.ex, "$back/removals?err=${q(tx("web_tick_the_box_to_confirm_the"))}")
        if (runner.isRunning(job.id)) return redirect(r.ex, "$back?err=${q(tx("web_is_running_confirm_when_it_has", job.name))}")
        env.store.confirmRemovals(job.id, ids)
        runner.start(job)
        return redirect(r.ex, "$back?ok=${q(tx("web_confirmed_this_run_removes_them"))}")
    }
    if (job.radio != null) return redirect(r.ex, back)
    val plan = runCatching { runBlocking { SyncEngine(env).plan(job, createTarget = false, interactive = true) } }
        .getOrElse { return send(r.ex, 200, page(title, """<div class="card err">${h(it.message ?: it.javaClass.simpleName)}</div><p><a href="$back">${th("nav_back")}</a></p>""")) }
    val body = StringBuilder(notice(r))
    val unlikes = job.target.playlistId == MusicProvider.LIKED_ID
    if (!plan.removalsNeedConfirmation || plan.toRemove.isEmpty()) {
        body.append("""<div class="card ok">${th("web_nothing_is_held_back_now", h(job.name))}${if (plan.toRemove.isNotEmpty()) " ${th("web_a_run_would_remove_without_asking", plan.toRemove.size)}" else ""}.</div>""")
        plan.notes.forEach { body.append("""<p class="muted">${h(it)}</p>""") }
        // "To confirm" led here, and what is its own is only out of this list for another reason: to review, or counted and not listed.
        // No run can confirm the second ([Nway.countsMore]), so the yes is given here, after what the multi sync's page says.
        if (job.unconfirmedExact && job.linkedJobId == null) {
            val counts = runBlocking { Nway.countsMore(env, job, plan.targetCount) }
            val gid = SharedGroups.sharedSide(job)
            if (counts == null || gid == null) body.append("""<p>${h(env.text("nway_confirm_nothing"))}</p>""")
            else {
                val service = Providers.byId(job.target.provider)?.displayName ?: job.target.provider
                body.append("""<div class="card"><p>${h(env.text("nway_confirm_counts_more", service, counts, plan.targetCount))}</p><p>${h(env.text("nway_warn_removes"))}</p>""" +
                    Html.postButton("/multi/${q(gid)}/way", env.text("spread_confirm"), "danger", mapOf("member" to job.id, "way" to "exact", EXACT_OK to "yes")) + "</div>")
            }
        }
        body.append("""<p><a class="button secondary" href="$back">${th("nav_back")}</a></p>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val n = plan.toRemove.size
    // A source that renews itself (daylist, Blend, Discover Weekly): one tap, and these removals need no tick any more.
    if (job.mirrorRemovals && !job.archive && !job.followsChanges && job.linkedJobId == null && sourceRenews(job)) {
        body.append("""<div class="card"><p>${th("web_this_playlist_changes_by_itself_a")}</p>""" +
            Html.postButton("$back/removals", tx("preview_follows_offer"), "secondary", fields = mapOf("follows" to "on")) + "</div>")
    }
    body.append(
        """<div class="card"><p>${if (unlikes) th("web_a_run_of_would_unlike_of", h(job.name), n, plan.targetCount) else th("web_a_run_of_would_remove_of", h(job.name), n, plan.targetCount)} ${if (job.unconfirmedExact && job.linkedJobId == null) th("web_this_playlist_is_now_an_exact") else th("web_check_that_the_source_really_lists", plan.sourceCount)} ${th("web_until_you_confirm_runs_add_tracks")}</p>
<form method="post" action="$back/removals">""",
    )
    plan.toRemove.forEach { body.append("""<input type="hidden" name="id" value="${h(it.id)}">""") }
    body.append(
        """<label class="check"><input type="checkbox" name="confirm" required> ${if (unlikes) th("web_unlike_these_songs", n) else th("web_remove_these_tracks_from_the", n)}</label>
<p><button class="danger">${th("web_confirm_and_run_now")}</button> <a class="button secondary" href="$back">${th("nav_back")}</a></p>
<p class="muted">${th("web_valid_for_one_run_started_by")}</p></form><ul>""",
    )
    plan.toRemove.forEach { t -> body.append("<li>${h(t.artistLine)} — ${h(t.title)}</li>") }
    body.append("</ul></div>")
    send(r.ex, 200, page(title, body.toString()))
}
