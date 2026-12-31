package com.xlollx.songport.server

import com.xlollx.songport.data.PrivateData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.AfterPutBack
import com.xlollx.songport.sync.RunMoment
import com.xlollx.songport.sync.RunsCsv
import com.xlollx.songport.sync.TimeMachine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * "Put it back as it was before this sync" on a run's card (the app's UndoRun): the time machine opened at the
 * moment just before that run ([RunMoment]). And the run history as a CSV file ([RunsCsv]).
 */

private fun Web.beforeOf(report: SyncReport, job: SyncJob?): RunMoment.Before? = job?.let { runCatching { RunMoment.before(env, report, it) }.getOrNull() }

/** The button of [report]'s card, or the line that says why there is none; empty where the run changed nothing. */
internal fun Web.undoRunLink(report: SyncReport, job: SyncJob?): String {
    val before = beforeOf(report, job) ?: return ""
    if (before.id == null) return """<p class="muted">${h(RunMoment.words(env, before, Html::date).joinToString(" "))}</p>"""
    return """<div class="actions" style="margin:6px 0"><a class="button secondary" href="/tools/timemachine?run=${q(report.id)}">${h(env.text("undo_run_title"))}…</a></div>"""
}

/** GET /tools/timemachine?run=<run>: what would come back and what would go, before anything is written; the POST does it. */
internal fun Web.undoRunPage(r: Web.Req, runId: String) {
    val report = env.store.data.reports.firstOrNull { it.id == runId }
    val job = report?.let { env.store.job(it.jobId) }
    val before = report?.let { beforeOf(it, job) }
    val ref = if (report != null && job != null) RunMoment.playlist(report, job) else null
    val a = ref?.let { TimeMachineServer.asked(env, it.provider, it.playlistId.orEmpty()) }
    val moment = before?.id?.let { id -> a?.let { TimeMachineServer.moment(env, it, id) } }
    if (report == null || job == null || before == null || a == null || moment == null) return send(r.ex, 404, errorPage(404))
    val here = "/tools/timemachine?run=${q(runId)}"
    if (r.method == "POST") {
        val how = runCatching { TimeMachine.How.valueOf(r.form["how"].orEmpty()) }.getOrNull() ?: return redirect(r.ex, here)
        val plan = runCatching { TimeMachineServer.plan(env, a, moment) }.getOrElse { return redirect(r.ex, "$here&err=${q(it.message ?: tx("web_error"))}") }
        if (how !in plan.ways) return redirect(r.ex, "$here&err=${q(plan.problem ?: env.text("time_machine_cannot"))}")
        if (how == TimeMachine.How.EXACT && r.form["seen"] != plan.shown) return redirect(r.ex, "$here&err=${q(env.text("time_machine_changed"))}")
        val task = TimeMachineServer.start(env, a, plan, how, pause = r.form["pause"] == "on") ?: return redirect(r.ex, "$here&err=${q(tx("web_a_restore_is_already_running"))}")
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val service = a.provider?.label(env) ?: a.head.service
    val body = StringBuilder(notice(r))
    body.append("""<div class="who">${logo(a.head.provider, 32)}<div><b>${h(a.head.name)}</b><br><span class="muted">${h(service)} · ${h(report.jobName)} · ${h(Html.date(report.startedEpoch))}</span></div></div>""")
    RunMoment.words(env, before, Html::date).forEach { body.append(if (before.own) """<p class="muted">${h(it)}</p>""" else """<p class="warn">${h(it)}</p>""") }
    val plan = runCatching { TimeMachineServer.plan(env, a, moment) }.getOrElse { e ->
        body.append("""<div class="card err">${h(e.message ?: tx("web_error"))}</div>""")
        return send(r.ex, 200, page(env.text("undo_run_title"), body.toString()))
    }
    if (plan.gone) body.append("""<div class="card">${h(env.text("time_machine_gone", service))}</div>""")
    plan.problem?.let { body.append("""<div class="card err">${h(it)}</div>""") }
    if (plan.problem == null) plan.holes?.let { body.append("""<p class="warn">${h(it)}</p>""") }
    val open = plan.problem == null && !plan.gone
    val same = open && plan.missing.isEmpty() && plan.extra.isEmpty()
    val syncs = AfterPutBack.syncs(env, a.head.provider, a.head.playlistId, adds = plan.missing.isNotEmpty())
    val byItself = syncs.any { it.byItself }
    fun form(how: TimeMachine.How, title: String, words: String, main: Boolean): String {
        val writesHere = how != TimeMachine.How.COPY
        val next = if (writesHere) syncs.joinToString("") { """<p class="warn">${h(AfterPutBack.words(env, it))}</p>""" } + """<p class="muted">${h(env.text("undo_other_devices"))}</p>""" else ""
        val pause = if (writesHere && byItself) """<label><input type="checkbox" name="pause" checked> ${h(env.text("undo_pause"))}</label><p class="muted">${h(env.text("undo_pause_desc"))}</p>""" else ""
        val counts = if (how == TimeMachine.How.EXACT) "\n" + env.text("undo_added", plan.missing.size) + "\n" + env.text("undo_removed", plan.extra.size) else ""
        val elsewhere = if (writesHere) "\n" + env.text("undo_other_devices") else ""
        return """<form method="post" action="/tools/timemachine" class="card" onsubmit="return confirm('${h(Html.js("$title?$counts$elsewhere"))}')"><input type="hidden" name="run" value="${h(runId)}"><input type="hidden" name="how" value="${how.name}"><input type="hidden" name="seen" value="${h(plan.shown)}">
<p>${h(words)}</p>${if (main) next else ""}$pause<p><button${if (main) "" else " class=\"secondary\""}>${h(title)}</button></p></form>"""
    }
    if (TimeMachine.How.EXACT in plan.ways) {
        val off = if (plan.kept) "" else " " + env.text("time_machine_exact_note_off", plan.extra.size)
        body.append(form(TimeMachine.How.EXACT, env.text("undo_run"), env.text("undo_since") + off, main = true))
    } else if (same) body.append("""<div class="card">${h(env.text("time_machine_same"))}</div>""")
    else if (open && plan.holes == null) body.append("""<div class="card">${h(env.text("time_machine_cannot"))}</div>""")
    // As the app's lists: a heading, in its colour, and each song on two lines.
    fun songs(title: String, list: List<Track>, colour: String? = null) {
        if (list.isEmpty()) return
        body.append("""<h2${colour?.let { " style=\"color:var(--$it)\"" }.orEmpty()}>${h(title)}</h2><div class="card"><ul>""")
        list.take(500).forEach { body.append("""<li>${h(it.title)}<br><span class="muted">${h(it.artistLine)}</span></li>""") }
        body.append("</ul>${if (list.size > 500) "<p class=\"muted\">+${list.size - 500}</p>" else ""}</div>")
    }
    if (open) {
        songs(env.text("undo_added", plan.missing.size), plan.missing)
        if (TimeMachine.How.EXACT in plan.ways) songs(env.text("undo_removed", plan.extra.size), plan.extra, "err") else songs(env.text("time_machine_came", plan.extra.size), plan.extra, "ok")
    }
    val others = listOf(TimeMachine.How.MISSING, TimeMachine.How.COPY).filter { it in plan.ways && !(same && it == TimeMachine.How.COPY) }
    if (others.isNotEmpty()) body.append("<h2>${h(env.text("undo_other_ways"))}</h2>")
    others.forEach { how ->
        val key = "time_machine_" + how.name.lowercase()
        body.append(form(how, env.text(key), env.text(key + "_note"), main = TimeMachine.How.EXACT !in plan.ways))
    }
    send(r.ex, 200, page(env.text("undo_run_title"), body.toString()))
}

/** What GET /runs/{id} says of the playlist before the run: the version to restore, or null when there is none. */
internal fun Web.beforeJson(report: SyncReport): JsonElement {
    val job = env.store.job(report.jobId) ?: return JsonNull
    val b = beforeOf(report, job) ?: return JsonNull
    val ref = RunMoment.playlist(report, job)
    return buildJsonObject {
        put("service", ref.provider); put("playlist", ref.playlistId.orEmpty())
        put("version", b.id?.let { JsonPrimitive(it) } ?: JsonNull)
        if (b.id != null) { put("at", b.at); put("tracks", b.count) }
        put("exact", b.exact); put("own", b.own); put("unread", b.unread); if (b.unsure) put("unsure", true)
    }
}

/** The syncs of a playlist and what each would do after it was put back. */
internal fun Web.nextRuns(provider: String, playlistId: String, adds: Boolean = true) = JsonArray(AfterPutBack.syncs(env, provider, playlistId, adds).map { s ->
    buildJsonObject {
        put("sync", s.name)
        put("effect", when (s.effect) { AfterPutBack.Effect.AGAIN -> "again"; AfterPutBack.Effect.BOTH -> "both"; AfterPutBack.Effect.CARRIED -> "carried"; AfterPutBack.Effect.GIVEN -> "given" })
        put("scheduled", s.byItself)
    }
})

/** On the Syncs page: the syncs still off since a playlist was put back, until they are on again or the person says to leave them ([AfterPutBack.left]). */
internal fun Web.pausedForUndoCards(): String = AfterPutBack.left(env.store.data).joinToString("") { (p, n) ->
    fun button(what: String, text: String, style: String) = Html.postButton("/syncs/paused-for-undo", env.text(text), style, mapOf("do" to what, "at" to p.at.toString()))
    """<div class="card"><p>${h(AfterPutBack.words(env, p, n))}</p><div class="actions">${button("on", "undo_left_on", "")} ${button("off", "undo_left_off", "secondary")}</div></div>"""
}

/** POST /syncs/paused-for-undo: do=on turns them on again, do=off leaves them so; at: which of the cards. */
internal fun Web.pausedForUndoAnswer(r: Web.Req) {
    val what = r.form["do"]
    if (what == "on" || what == "off") AfterPutBack.answer(env, what == "on", r.form["at"]?.toLongOrNull())
    redirect(r.ex, "/")
}

internal const val RUNS_CSV = "trackhop-runs.csv"

/** [entries] of the run history as the CSV file, the keys, addresses and account names taken out of the errors. */
internal fun Web.runsCsv(entries: List<RunHistory.Entry>): String {
    val private = PrivateData.of(env)
    val rows = entries.map { e ->
        RunsCsv.Row(
            e.started, e.ended, e.name, e.sync, if (!e.ok) RunsCsv.Outcome.FAILED else if (e.skipped) RunsCsv.Outcome.SKIPPED else RunsCsv.Outcome.OK,
            e.added, e.removed, e.notFound, e.toReview, e.sourceTracks.takeIf { it > 0 }, e.runs, e.error, e.playlists,
        )
    }
    return StringBuilder().also { RunsCsv.write(it, rows, env.store.data.jobs, private::clean) }.toString()
}

/** GET /tools/statistics?export=csv: every run kept, or [sync]'s. */
internal fun Web.runsDownload(r: Web.Req, sync: String?) =
    attachment(r, RUNS_CSV, runsCsv(RunHistory.of(env).entries().filter { sync == null || it.sync == sync }), "text/csv")
