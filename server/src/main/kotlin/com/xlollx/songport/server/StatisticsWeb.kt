package com.xlollx.songport.server

import com.xlollx.songport.model.Schedule
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Wanted
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/*
 * Tools › Statistics: the syncs over time, from the run history this server keeps ([RunHistory]):
 * runs that ended well or failed, tracks added and removed, the share not found, each sync, the
 * syncs that fail most and the last backup. The charts are drawn here as SVG, each with its
 * numbers in a table too (a script only moves the hover text); the API gives the same numbers:
 * GET /api/v1/statistics, and GET /api/v1/statistics/runs for the history itself.
 */

// ------------------------------------------------------------------ API

/** GET /api/v1/statistics and /statistics/runs (each person's own: their engine, their data folder). */
internal fun Web.apiStatistics(ex: com.sun.net.httpserver.HttpExchange, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest != listOf("statistics") && rest != listOf("statistics", "runs")) return false
    if (method != "GET") return true.also { error(405, "Use GET.") }
    val entries = RunHistory.of(env).entries()
    val sync = query["sync"]?.trim()?.takeIf { it.isNotEmpty() }
    if (sync != null && env.store.job(sync) == null && entries.none { it.sync == sync }) return true.also { error(404, "No sync with that id.") }
    if (rest.size == 1) {
        val days = query["days"]?.let { d ->
            d.trim().toIntOrNull()?.takeIf { it in 1..RunHistory.KEEP_DAYS } ?: return true.also { error(400, "\"days\" is how many days back, 1 to ${RunHistory.KEEP_DAYS}.") }
        } ?: RunStats.DEFAULT_DAYS
        json(200, statisticsJson(entries, days, sync, System.currentTimeMillis()))
        return true
    }
    val since = query["since"]?.takeIf { it.isNotBlank() }?.let { Wanted.parseSince(it) ?: return true.also { _ -> error(400, "\"since\" is a date (2026-11-01), a span back (24h, 7d, 2w) or epoch milliseconds.") } } ?: 0L
    val csv = when (query["format"]) { null, "", "json" -> false; "csv" -> true; else -> return true.also { error(400, "\"format\" is json or csv.") } }
    // The file is the whole history, unless asked for less.
    val limit = query["limit"]?.toIntOrNull()?.coerceIn(1, 1000) ?: if (csv) Int.MAX_VALUE else 100
    val offset = (query["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
    val all = entries.filter { (sync == null || it.sync == sync) && it.ended >= since }
    if (csv) return true.also { send(ex, 200, runsCsv(all.drop(offset).take(limit)), "text/csv") }
    json(200, buildJsonObject {
        put("total", all.size); put("offset", offset); put("limit", limit)
        put("runs", JsonArray(all.drop(offset).take(limit).map { it.json() }))
    })
    return true
}

/** The numbers of Tools › Statistics for [days] days up to [now], all syncs or [sync]'s. */
internal fun Web.statisticsJson(entries: List<RunHistory.Entry>, days: Int, sync: String?, now: Long, zone: ZoneId = ZoneId.systemDefault()): JsonObject {
    val s = RunStats.compute(entries, env.store.data.jobs.map { it.id to it.name }, now, zone, days, sync)
    val backup = backupState(now)
    return buildJsonObject {
        put("days", s.days); put("from", s.from.toString()); put("to", s.to.toString())
        put("step", if (s.weekly) "week" else "day")
        put("sync", sync?.let { JsonPrimitive(it) } ?: JsonNull)
        put("since", s.since)
        put("totals", buildJsonObject {
            put("runs", s.runs); put("ok", s.ok); put("failed", s.failed); put("skipped", s.skipped)
            put("successRate", rate(s.successRate))
            put("added", s.added); put("removed", s.removed)
            put("notFound", s.notFound); put("sourceTracks", s.sourceTracks); put("notFoundRate", rate(s.notFoundRate))
        })
        put("buckets", JsonArray(s.buckets.map { b ->
            buildJsonObject {
                put("from", b.from.toString()); put("to", b.to.toString())
                put("runs", b.runs); put("ok", b.ok); put("failed", b.failed); put("skipped", b.skipped)
                put("added", b.added); put("removed", b.removed)
                put("notFound", b.notFound); put("sourceTracks", b.sourceTracks); put("notFoundRate", rate(b.notFoundRate))
            }
        }))
        put("syncs", JsonArray(s.syncs.map { l ->
            buildJsonObject {
                put("id", l.id); put("name", l.name); put("exists", l.exists)
                put("runs", l.runs); put("ok", l.ok); put("failed", l.failed); put("skipped", l.skipped); put("failureRate", rate(l.failureRate))
                put("added", l.added); put("removed", l.removed)
                put("lastRun", l.lastRun); put("lastOk", l.lastOk); put("lastFailure", l.lastFailure)
                put("lastError", l.lastError?.let { JsonPrimitive(it) } ?: JsonNull)
                put("failingRuns", l.failingRuns)
                put("notFound", l.notFound); put("sourceTracks", l.sourceTracks); put("notFoundRate", rate(l.notFoundRate)); put("toReview", l.toReview)
                put("averageMs", l.averageMs?.let { JsonPrimitive(it) } ?: JsonNull)
            }
        }))
        put("failing", JsonArray(s.failing.map { JsonPrimitive(it.id) }))
        put("backup", buildJsonObject {
            put("lastRun", backup.last); put("schedule", backup.schedule.name.lowercase()); put("overdue", backup.overdue)
        })
        put("kept", buildJsonObject { put("days", RunHistory.KEEP_DAYS); put("maxRuns", RunHistory.MAX_ENTRIES); put("lines", entries.size) })
    }
}

/** A share as JSON: 4 decimals (0.0425), or null. */
private fun rate(v: Double?): JsonElement = v?.let { JsonPrimitive((it * 10_000).roundToLong() / 10_000.0) } ?: JsonNull

/** The last full backup ([Backups]): when, how often, and whether it is late (more than twice its interval). */
internal class BackupState(val last: Long, val schedule: Schedule, val overdue: Boolean)

internal fun Web.backupState(now: Long): BackupState {
    val last = Backups.lastRun(env)
    val schedule = env.store.data.settings.backupSchedule
    val overdue = schedule != Schedule.MANUAL && last > 0 && now - last > 2 * schedule.minutes * 60_000
    return BackupState(last, schedule, overdue)
}

// ------------------------------------------------------------------ page

/** GET /tools/statistics: the period (7, 30, 90 or 365 days) and the sync are links and a form, as on Missing on my server. */
internal fun Web.statisticsPage(r: Web.Req) {
    val title = env.text("web_stats_title")
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val entries = runCatching { RunHistory.of(env).entries() }.getOrElse { env.log("history", "${RunHistory.FILE} not read: ${it.message}"); emptyList() }
    val jobs = env.store.data.jobs
    val days = r.query["days"]?.toIntOrNull()?.takeIf { it in RunStats.PERIODS } ?: RunStats.DEFAULT_DAYS
    val sync = r.query["sync"]?.takeIf { id -> id.isNotEmpty() && (jobs.any { it.id == id } || entries.any { it.sync == id }) }
    if (r.query["export"] == "csv") return runsDownload(r, sync)
    val s = RunStats.compute(entries, jobs.map { it.id to it.name }, now, zone, days, sync)
    val body = StringBuilder(notice(r))

    body.append("""<div class="card"><p class="muted">${h(env.text("web_stats_intro"))}</p>""")
    fun link(d: Int) = "/tools/statistics?" + listOfNotNull("days=$d", sync?.let { "sync=${q(it)}" }).joinToString("&")
    body.append("""<div class="chips" role="group" aria-label="${h(env.text("web_stats_period"))}">""")
    for (d in RunStats.PERIODS) {
        val on = d == days
        body.append("""<a class="chip${if (on) " on" else ""}" href="${h(link(d))}"${if (on) " aria-current=\"true\"" else ""}>${h(env.text("web_stats_days", d))}</a>""")
    }
    body.append("</div>")
    if (jobs.isNotEmpty() || sync != null) {
        val gone = sync?.takeIf { id -> jobs.none { it.id == id } }?.let { id -> """<option value="${h(id)}" selected>${h(s.syncs.firstOrNull()?.name ?: id)}</option>""" }.orEmpty()
        val opts = """<option value="">${h(env.text("web_stats_all_syncs"))}</option>""" +
            jobs.joinToString("") { j -> """<option value="${h(j.id)}"${if (j.id == sync) " selected" else ""}>${h(j.name)}</option>""" } + gone
        body.append("""<form method="get" action="/tools/statistics" class="row"><input type="hidden" name="days" value="$days"><select name="sync" aria-label="${h(env.text("web_stats_sync"))}">$opts</select><button class="secondary">${h(env.text("web_stats_show"))}</button></form>""")
    }
    body.append("</div>")

    if (entries.isEmpty()) {
        body.append("""<div class="card">${h(env.text("web_stats_empty"))}</div>""")
        body.append(statsTiles(s, now, onlyBackup = true))
        body.append(keptNote(s))
        return send(r.ex, 200, page(title, body.toString()))
    }
    body.append(statsTiles(s, now))
    val step = env.text(if (s.weekly) "web_stats_per_week" else "web_stats_per_day")
    val first = if (s.weekly) s.from.format(DateTimeFormatter.ofPattern("d MMM yyyy", env.locale)) else dayLabel(s.from)
    val last = env.text("web_stats_today")

    body.append("""<div class="card"><h3>${h(env.text("web_stats_chart_runs"))}</h3><p class="muted">${h(step)}</p>""")
    body.append(legend(listOf("s-ok" to env.text("web_stats_legend_ok"), "s-fail" to "✕ " + env.text("web_stats_legend_failed"))))
    body.append(scroller(runsChart(s.buckets, { tipRuns(it, s.weekly) }, env.text("web_stats_aria_runs", s.runs, s.failed), first, last)))
    body.append("</div>")

    body.append("""<div class="card"><h3>${h(env.text("web_stats_chart_tracks"))}</h3><p class="muted">${h(step)}</p>""")
    body.append(legend(listOf("s-add" to "+ " + env.text("web_stats_legend_added"), "s-rem" to "− " + env.text("web_stats_legend_removed"))))
    body.append(scroller(tracksChart(s.buckets, { tipTracks(it, s.weekly) }, env.text("web_stats_aria_tracks", s.added, s.removed), first, last)))
    body.append("</div>")

    body.append("""<div class="card"><h3>${h(env.text("web_stats_chart_not_found"))}</h3><p class="muted">${h(env.text("web_stats_not_found_desc"))}</p>""")
    body.append(scroller(notFoundChart(s.buckets, { tipNotFound(it, s.weekly) }, env.text("web_stats_aria_not_found", pct(s.notFoundRate)), first, last)))
    body.append("</div>")

    body.append(numbersTable(s))
    body.append(failingCard(s, now))
    body.append(syncsTable(s, now))
    body.append("""<div class="card row"><span class="muted">${h(env.text("runs_csv_desc"))}</span><a class="button secondary" href="/tools/statistics?export=csv${sync?.let { "&amp;sync=${q(it)}" }.orEmpty()}">${h(env.text("runs_csv"))}</a></div>""")
    body.append(keptNote(s))
    body.append(VIZ_SCRIPT)
    send(r.ex, 200, page(title, body.toString()))
}

/** The tiles at the top: runs, how many ended well, tracks added, not found now, the last backup. */
private fun Web.statsTiles(s: RunStats.Result, now: Long, onlyBackup: Boolean = false): String {
    fun tile(label: String, big: String, small: String, cls: String = "") =
        """<div class="card stat$cls"><span class="muted">${h(label)}</span><b>${h(big)}</b><span class="muted">${h(small)}</span></div>"""
    val sb = StringBuilder("""<div class="stats viz-tiles">""")
    if (!onlyBackup) {
        sb.append(tile(env.text("web_stats_runs"), num(s.runs), env.text("web_stats_runs_sub", s.failed, s.skipped)))
        sb.append(tile(env.text("web_stats_success"), pct(s.successRate), env.text("web_stats_success_sub", s.ok, s.runs)))
        sb.append(tile(env.text("web_stats_added"), "+" + num(s.added), env.text("web_stats_added_sub", s.removed)))
        sb.append(tile(env.text("web_stats_not_found_now"), pct(s.notFoundRate),
            if (s.sourceTracks > 0) env.text("web_stats_not_found_sub", s.notFound, s.sourceTracks) else env.text("web_stats_not_found_none")))
    }
    val b = backupState(now)
    val schedule = env.text(when (b.schedule) {
        Schedule.MANUAL -> "web_stats_backup_manual"
        Schedule.HOURLY -> "web_stats_backup_hourly"
        Schedule.EVERY_6H -> "web_stats_backup_6h"
        Schedule.DAILY -> "web_stats_backup_daily"
        Schedule.WEEKLY -> "web_stats_backup_weekly"
    })
    val big = if (b.last > 0) ago(b.last, now) else env.text("web_stats_backup_never")
    val small = if (b.overdue) "⚠ " + env.text("web_stats_backup_overdue", schedule) else schedule
    sb.append("""<a class="card stat${if (b.overdue) " err" else ""}" href="/tools/backup" style="text-decoration:none;color:inherit"><span class="muted">${h(env.text("web_stats_backup"))}</span><b>${h(big)}</b><span class="muted">${h(small)}</span></a>""")
    return sb.append("</div>").toString()
}

/** "Fail most often": the syncs with the most failed runs in the period, why the last one failed, whether it still does. */
private fun Web.failingCard(s: RunStats.Result, now: Long): String {
    val sb = StringBuilder("""<div class="card"><h3>${h(env.text("web_stats_failing"))}</h3>""")
    val failing = s.failing
    if (failing.isEmpty()) return sb.append("""<p class="muted">✓ ${h(env.text("web_stats_failing_none"))}</p></div>""").toString()
    sb.append("<ul class=\"viz-failing\">")
    for (l in failing) {
        val name = if (l.exists) """<a href="/syncs/${q(l.id)}">${h(l.name)}</a>""" else "${h(l.name)} <span class=\"muted\">(${h(env.text("web_stats_deleted"))})</span>"
        sb.append("""<li><b>$name</b> <span class="viz-meter" aria-hidden="true"><i style="width:${f((l.failureRate ?: 0.0) * 100)}%"></i></span>""")
        sb.append(h(env.text("web_stats_failing_line", l.failed, l.runs, pct(l.failureRate))))
        val bits = listOfNotNull(
            if (l.failingRuns > 0) "✕ " + env.plural("web_stats_failing_now", l.failingRuns, l.failingRuns) else null,
            if (l.lastOk > 0) env.text("web_stats_last_ok", ago(l.lastOk, now)) else env.text("web_stats_never_ok"),
        )
        sb.append("""<br><span class="muted">${h(bits.joinToString(" · "))}</span>""")
        l.lastError?.let { sb.append("""<br><span class="muted">${h(env.text("web_stats_last_error", it))}</span>""") }
        sb.append("</li>")
    }
    return sb.append("</ul></div>").toString()
}

/** "Each sync": its runs and failures in the period, what it adds and removes, what it does not find now, how long it takes. */
private fun Web.syncsTable(s: RunStats.Result, now: Long): String {
    if (s.syncs.isEmpty()) return ""
    val sb = StringBuilder("""<div class="card"><h3>${h(env.text("web_stats_each_sync"))}</h3><div class="viz-scroll"><table class="viz-table"><thead><tr>""")
    listOf("web_stats_col_sync", "web_stats_col_runs", "web_stats_legend_failed", "web_stats_legend_added", "web_stats_legend_removed", "web_stats_col_not_found", "web_stats_col_time", "web_stats_col_last")
        .forEach { sb.append("<th scope=\"col\">${h(env.text(it))}</th>") }
    sb.append("</tr></thead><tbody>")
    for (l in s.syncs) {
        val name = if (l.exists) """<a href="/syncs/${q(l.id)}">${h(l.name)}</a>""" else "${h(l.name)} <span class=\"muted\">(${h(env.text("web_stats_deleted"))})</span>"
        val failed = if (l.failed > 0) """<span class="viz-meter" aria-hidden="true"><i style="width:${f((l.failureRate ?: 0.0) * 100)}%"></i></span>${num(l.failed)} <span class="muted">${h(pct(l.failureRate))}</span>""" else "0"
        val notFound = if (l.sourceTracks > 0) "${num(l.notFound)} <span class=\"muted\">${h(pct(l.notFoundRate))}</span>" else "–"
        sb.append("""<tr><th scope="row">$name</th><td>${num(l.runs)}</td><td>$failed</td><td>${num(l.added)}</td><td>${num(l.removed)}</td><td>$notFound</td>""")
        sb.append("""<td>${l.averageMs?.let { h(duration(it)) } ?: "–"}</td><td>${if (l.lastRun > 0) h(ago(l.lastRun, now)) else h(env.text("web_stats_never"))}</td></tr>""")
    }
    return sb.append("</tbody></table></div></div>").toString()
}

/** The three charts' numbers as a table (folded): the same as their hover texts, for whoever cannot see or point at them. */
private fun Web.numbersTable(s: RunStats.Result): String {
    val sb = StringBuilder("""<div class="card"><details><summary>${h(env.text("web_stats_as_table"))}</summary><div class="viz-scroll"><table class="viz-table"><thead><tr>""")
    listOf(if (s.weekly) "web_stats_col_week" else "web_stats_col_day", "web_stats_legend_ok", "web_stats_legend_failed", "web_stats_col_skipped", "web_stats_legend_added", "web_stats_legend_removed", "web_stats_col_not_found")
        .forEach { sb.append("<th scope=\"col\">${h(env.text(it))}</th>") }
    sb.append("</tr></thead><tbody>")
    for (b in s.buckets.asReversed()) {
        sb.append("""<tr><th scope="row">${h(bucketLabel(b, s.weekly))}</th><td>${num(b.ok)}</td><td>${num(b.failed)}</td><td>${num(b.skipped)}</td><td>${num(b.added)}</td><td>${num(b.removed)}</td>""")
        sb.append("""<td>${if (b.sourceTracks > 0) "${num(b.notFound)} / ${num(b.sourceTracks)} <span class=\"muted\">${h(pct(b.notFoundRate))}</span>" else "–"}</td></tr>""")
    }
    return sb.append("</tbody></table></div></details></div>").toString()
}

/** Where the history is kept and for how long, where it starts, and where else the numbers are. */
private fun Web.keptNote(s: RunStats.Result): String {
    val sb = StringBuilder("""<p class="muted">""")
    if (s.since > 0 && java.time.Instant.ofEpochMilli(s.since).atZone(ZoneId.systemDefault()).toLocalDate().isAfter(s.from)) {
        sb.append(h(env.text("web_stats_since", dayLabel(java.time.Instant.ofEpochMilli(s.since).atZone(ZoneId.systemDefault()).toLocalDate())))).append(" ")
    }
    sb.append(h(env.text("web_stats_kept", RunHistory.KEEP_DAYS, RunHistory.MAX_ENTRIES)))
    sb.append("""</p><p class="muted viz-api"><a href="/tools/stats">${h(env.text("web_stats_numbers_link"))}</a> · ${h(env.text("web_stats_api"))} <code>/api/v1/statistics</code>, <code>/api/v1/metrics</code></p>""")
    return sb.toString()
}

private fun Web.tipRuns(b: RunStats.Bucket, weekly: Boolean) = env.text("web_stats_tip_runs", bucketLabel(b, weekly), b.ok, b.skipped, b.failed)

private fun Web.tipTracks(b: RunStats.Bucket, weekly: Boolean) = env.text("web_stats_tip_tracks", bucketLabel(b, weekly), b.added, b.removed)

private fun Web.tipNotFound(b: RunStats.Bucket, weekly: Boolean) =
    if (b.sourceTracks > 0) env.text("web_stats_tip_not_found", bucketLabel(b, weekly), pct(b.notFoundRate), b.notFound, b.sourceTracks)
    else env.text("web_stats_tip_not_found_none", bucketLabel(b, weekly))

private fun Web.dayLabel(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE d MMM", env.locale))

private fun Web.bucketLabel(b: RunStats.Bucket, weekly: Boolean): String {
    if (!weekly) return dayLabel(b.from)
    val f = DateTimeFormatter.ofPattern("d MMM", env.locale)
    return "${b.from.format(f)} – ${b.to.format(f)}"
}

/** "4 min ago", "3 h ago", "5 days ago". */
private fun Web.ago(at: Long, now: Long): String {
    val min = ((now - at) / 60_000).coerceAtLeast(0)
    return when {
        min < 1 -> env.text("web_stats_just_now")
        min < 60 -> env.text("web_stats_minutes_ago", min.toInt())
        min < 48 * 60 -> env.text("web_stats_hours_ago", (min / 60).toInt())
        else -> (min / 1440).toInt().let { env.plural("web_stats_days_ago", it, it) }
    }
}

private fun Web.duration(ms: Long): String {
    val s = (ms + 500) / 1000
    return if (s < 60) env.text("web_stats_seconds", s.toInt()) else env.text("web_stats_minutes_seconds", (s / 60).toInt(), (s % 60).toInt())
}

private fun Web.num(n: Int): String = String.format(env.locale, "%,d", n)

/** A share as people read it: "0%", "4.2%", "96%", "99.9%" (never "100%" short of all). */
private fun Web.pct(v: Double?): String {
    if (v == null) return "–"
    val p = v * 100
    val text = when {
        p == 0.0 || p >= 100.0 -> String.format(env.locale, "%.0f", p)
        p < 10 -> String.format(env.locale, "%.1f", p)
        p >= 99 -> String.format(env.locale, "%.1f", floor(p * 10) / 10)
        else -> String.format(env.locale, "%.0f", p)
    }
    return "$text%"
}

private fun legend(keys: List<Pair<String, String>>): String =
    """<p class="viz-legend">""" + keys.joinToString("") { (cls, text) -> """<span class="viz-key"><i class="viz-sw $cls"></i>${h(text)}</span>""" } + "</p>"

// ------------------------------------------------------------------ charts

/** The charts' frame, in the SVG's units: [W] wide (about the page's width, so a unit is about a pixel), the values on the left. */
private const val W = 880.0
private const val LEFT = 44.0
private const val RIGHT = 4.0

private fun f(v: Double) = "%.1f".format(Locale.ROOT, v)

/** 1, 2, 5, 10, 20, 50…: the first at or above [v], 1 at least. */
internal fun niceCeil(v: Double): Double {
    if (v <= 1) return 1.0
    val p = 10.0.pow(floor(log10(v)))
    return listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.first { it >= v - 1e-9 }
}

/** The columns: one per bucket, a bar at most 24 wide in its middle, 2 at least between bars. */
private class Columns(n: Int) {
    val step = (W - LEFT - RIGHT) / n.coerceAtLeast(1)
    val bar = minOf(24.0, step - 2).coerceAtLeast(1.0)
    fun start(i: Int) = LEFT + i * step
    fun bar(i: Int) = start(i) + (step - bar) / 2
    fun mid(i: Int) = start(i) + step / 2
}

/** A bar from [base] up to [y]; its top rounded when it is the top of its stack. */
private fun barUp(x: Double, w: Double, y: Double, base: Double, round: Boolean): String {
    val r = if (round) minOf(4.0, w / 2, base - y) else 0.0
    if (r <= 0) return "M${f(x)} ${f(base)}V${f(y)}H${f(x + w)}V${f(base)}Z"
    return "M${f(x)} ${f(base)}V${f(y + r)}Q${f(x)} ${f(y)} ${f(x + r)} ${f(y)}H${f(x + w - r)}Q${f(x + w)} ${f(y)} ${f(x + w)} ${f(y + r)}V${f(base)}Z"
}

/** A bar from [top] down to [y], its bottom rounded. */
private fun barDown(x: Double, w: Double, top: Double, y: Double): String {
    val r = minOf(4.0, w / 2, y - top)
    return "M${f(x)} ${f(top)}V${f(y - r)}Q${f(x)} ${f(y)} ${f(x + r)} ${f(y)}H${f(x + w - r)}Q${f(x + w)} ${f(y)} ${f(x + w)} ${f(y - r)}V${f(top)}Z"
}

/** Lines across at [ys] (the first is the axis), each with its value on the left; a label too close to the one before is left out. */
private fun gridLines(ys: List<Pair<Double, String>>, axis: Double): String {
    val sb = StringBuilder()
    val shown = mutableListOf<Double>()
    for ((y, label) in ys) {
        sb.append("""<line class="${if (y == axis) "axis" else "grid"}" x1="${f(LEFT)}" y1="${f(y)}" x2="${f(W - RIGHT)}" y2="${f(y)}"/>""")
        if (shown.none { kotlin.math.abs(it - y) < 12 }) {
            shown += y
            sb.append("""<text class="tick" x="${f(LEFT - 6)}" y="${f(y + 4)}" text-anchor="end">${h(label)}</text>""")
        }
    }
    return sb.toString()
}

private fun xLabels(first: String, last: String, y: Double) =
    """<text class="tick" x="${f(LEFT)}" y="${f(y)}">${h(first)}</text><text class="tick" x="${f(W - RIGHT)}" y="${f(y)}" text-anchor="end">${h(last)}</text>"""

/** A chart in a box that scrolls sideways where the page is too narrow for it (it then starts at today: see [VIZ_SCRIPT]). */
private fun scroller(chart: String) = """<div class="viz-scroll">$chart</div>"""

private fun svg(height: Int, aria: String, content: String) =
    """<svg class="viz" viewBox="0 0 ${W.toInt()} $height" role="img" aria-label="${h(aria)}">$content</svg>"""

/** The column's hover target: the whole column, taller and wider than its bar, with the bucket's text. */
private fun column(i: Int, c: Columns, top: Double, bottom: Double, tip: String, marks: String) =
    """<g class="col"><title>${h(tip)}</title><rect class="hit" x="${f(c.start(i))}" y="${f(top)}" width="${f(c.step)}" height="${f(bottom - top)}"/>$marks</g>"""

/** Runs per bucket, stacked: the failed ones on the baseline, those that ended well above them, 2 apart. */
internal fun runsChart(buckets: List<RunStats.Bucket>, tip: (RunStats.Bucket) -> String, aria: String, first: String, last: String): String {
    val top = 10.0; val base = 150.0
    val max = niceCeil((buckets.maxOfOrNull { it.runs } ?: 0).toDouble())
    fun y(v: Int) = base - (base - top) * v / max
    val c = Columns(buckets.size)
    val sb = StringBuilder(gridLines(listOf(base to "0", y((max / 2).toInt()) to "%d".format(Locale.ROOT, (max / 2).toInt()), top to "%d".format(Locale.ROOT, max.toInt())).distinctBy { it.second }, base))
    buckets.forEachIndexed { i, b ->
        val marks = StringBuilder()
        val x = c.bar(i)
        val yFail = if (b.failed > 0) minOf(y(b.failed), base - 2) else base
        if (b.failed > 0) marks.append("""<path class="s-fail" d="${barUp(x, c.bar, yFail, base, round = b.ok == 0)}"/>""")
        if (b.ok > 0) {
            val bottom = if (b.failed > 0) yFail - 2 else base
            marks.append("""<path class="s-ok" d="${barUp(x, c.bar, minOf(y(b.ok + b.failed), bottom - 2), bottom, round = true)}"/>""")
        }
        sb.append(column(i, c, top, base, tip(b), marks.toString()))
    }
    sb.append(xLabels(first, last, base + 20))
    return svg(176, aria, sb.toString())
}

/** Tracks added (up) and removed (down) per bucket, on one scale either side of the zero line. */
internal fun tracksChart(buckets: List<RunStats.Bucket>, tip: (RunStats.Bucket) -> String, aria: String, first: String, last: String): String {
    val top = 10.0; val bottom = 150.0
    val up = buckets.maxOfOrNull { it.added } ?: 0
    val down = buckets.maxOfOrNull { it.removed } ?: 0
    val unit = if (up + down == 0) 0.0 else (bottom - top) / (up + down)
    val zero = if (up + down == 0) (top + bottom) / 2 else top + up * unit
    val c = Columns(buckets.size)
    val lines = listOfNotNull(zero to "0", (top to "+$up").takeIf { up > 0 }, (bottom to "−$down").takeIf { down > 0 })
    val sb = StringBuilder(gridLines(lines, zero))
    buckets.forEachIndexed { i, b ->
        val marks = StringBuilder()
        val x = c.bar(i)
        if (b.added > 0) marks.append("""<path class="s-add" d="${barUp(x, c.bar, minOf(zero - b.added * unit, zero - 3), zero - 1, round = true)}"/>""")
        if (b.removed > 0) marks.append("""<path class="s-rem" d="${barDown(x, c.bar, zero + 1, maxOf(zero + b.removed * unit, zero + 3))}"/>""")
        sb.append(column(i, c, top, bottom, tip(b), marks.toString()))
    }
    sb.append(xLabels(first, last, bottom + 20))
    return svg(176, aria, sb.toString())
}

/** The share not found at the end of each bucket, as a line (broken where no sync had read its source yet). */
internal fun notFoundChart(buckets: List<RunStats.Bucket>, tip: (RunStats.Bucket) -> String, aria: String, first: String, last: String): String {
    val top = 10.0; val base = 130.0
    val rates = buckets.map { it.notFoundRate }
    val max = niceCeil((rates.filterNotNull().maxOrNull() ?: 0.0) * 100)
    fun y(rate: Double) = base - (base - top) * (rate * 100) / max
    fun label(p: Double) = (if (p % 1.0 == 0.0) "%.0f" else "%.1f").format(Locale.ROOT, p) + "%"
    val c = Columns(buckets.size)
    val sb = StringBuilder(gridLines(listOf(base to "0%", (base + top) / 2 to label(max / 2), top to label(max)), base))
    val path = StringBuilder()
    var drawing = false
    rates.forEachIndexed { i, v ->
        if (v == null) { drawing = false; return@forEachIndexed }
        path.append(if (drawing) "L" else "M").append("${f(c.mid(i))} ${f(y(v))}")
        drawing = true
    }
    if (path.isNotEmpty()) sb.append("""<path class="s-line" d="$path"/>""")
    val lastPoint = rates.indexOfLast { it != null }
    buckets.forEachIndexed { i, b ->
        val dot = rates[i]?.let { """<circle class="pt${if (i == lastPoint) " last" else ""}" cx="${f(c.mid(i))}" cy="${f(y(it))}" r="4"/>""" }.orEmpty()
        sb.append(column(i, c, top, base, tip(b), dot))
    }
    sb.append(xLabels(first, last, base + 20))
    return svg(156, aria, sb.toString())
}

/**
 * The hover text of the charts' columns, shown at once beside the pointer (without scripts the
 * browser shows each column's title after a moment). The title goes, so it does not show twice.
 * On a touch screen a tap shows it until the next tap elsewhere or a scroll. A chart that scrolls
 * sideways (a narrow screen) starts at its right end, today.
 */
private const val VIZ_SCRIPT = """<div class="viz-tip" id="viz-tip" hidden></div><script>(function(){document.querySelectorAll('.viz-scroll>svg.viz').forEach(function(s){s.parentNode.scrollLeft=s.parentNode.scrollWidth});
var t=document.getElementById('viz-tip');if(!t)return;function hide(){t.hidden=true}
document.addEventListener('pointerdown',function(e){if(!(e.target.closest&&e.target.closest('svg.viz g.col')))hide()});document.addEventListener('scroll',hide,true);
function move(e){var x=e.clientX+14,y=e.clientY+14,w=t.offsetWidth,h=t.offsetHeight;if(x+w>innerWidth-8)x=e.clientX-w-14;if(y+h>innerHeight-8)y=e.clientY-h-14;t.style.left=Math.max(8,x)+'px';t.style.top=Math.max(8,y)+'px'}
document.querySelectorAll('svg.viz g.col').forEach(function(g){var s=g.querySelector('title');if(!s)return;var text=s.textContent;s.remove();
function show(e){t.textContent=text;t.hidden=false;move(e)}g.addEventListener('pointerenter',show);g.addEventListener('pointermove',show);g.addEventListener('pointerleave',function(e){if(e.pointerType!=='touch')hide()})})})();</script>"""
