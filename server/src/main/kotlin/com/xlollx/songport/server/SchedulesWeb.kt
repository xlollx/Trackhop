package com.xlollx.songport.server

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.BulkEdit
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.Timing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * Saved schedules (the app's Settings › Schedules, [Schedules]): a timing kept once, with a name,
 * used by any number of syncs, which follow it when it changes; and several syncs changed at once
 * from the home page's Select ([BulkEdit]): their schedule, their colour or label, what they do
 * with removals. The store keeps linked syncs in line by itself (Schedules.normalized).
 */

// ------------------------------------------------------------------ the schedules

/** A schedule as the API gives it. */
internal fun Web.scheduleJson(s: SavedSchedule, d: StoreData = env.store.data) = buildJsonObject {
    put("id", s.id); put("name", s.name); put("timing", Schedules.describe(s))
    put("every", s.everyMinutes); put("at", s.at?.let { JsonPrimitive(it) } ?: JsonNull)
    put("days", buildJsonArray { s.days.forEach { add(it) } })
    put("syncs", buildJsonArray { Schedules.usedBy(d, s.id).forEach { add(it.id) } })
    put("nextRun", Schedules.nextRun(s, System.currentTimeMillis())?.let { JsonPrimitive(it) } ?: JsonNull)
}

/** The schedule [ask] names: its id, or its name (case ignored). */
internal fun Web.findSchedule(ask: String, d: com.xlollx.songport.data.StoreData = env.store.data): SavedSchedule? = d.settings.savedSchedules.let { all ->
    all.firstOrNull { it.id == ask } ?: all.firstOrNull { it.name.equals(ask.trim(), ignoreCase = true) }
}

private val AT = Regex("""([01]?\d|2[0-3]):[0-5]\d""")

/** A timing from words: every (minutes), at (HH:MM), days (1 = Monday); a weekly one without a day runs today's. */
private fun timing(every: Int, at: String?, days: List<Int>): Triple<Int, String?, List<Int>> {
    if (every !in setOf(0, 60, 360, 1440, 10080) && every !in 60..10080) throw IllegalArgumentException("\"every\" is minutes: 60 to 10080 (60 hourly, 360 every 6 h, 1440 daily, 10080 weekly).")
    val a = at?.let { if (!AT.matches(it)) throw IllegalArgumentException("\"at\" is a time as HH:MM."); it.padStart(5, '0') }
    if (days.any { it !in 1..7 }) throw IllegalArgumentException("\"days\" are numbers from 1 (Monday) to 7 (Sunday).")
    val d = if (every >= 10080 && days.isEmpty()) listOf(java.time.LocalDate.now().dayOfWeek.value) else days
    return Triple(every, a, d)
}

/** Makes a schedule, or changes [old]; throws IllegalArgumentException for a timing that would be "manual only". */
internal fun Web.saveSchedule(old: SavedSchedule?, name: String?, every: Int?, at: String?, days: List<Int>?): SavedSchedule {
    val s = checkedSchedule(old, name, every, at, days)
    env.store.update { Schedules.save(it, s) }
    return env.store.data.settings.savedSchedules.first { it.id == s.id }
}

/** [saveSchedule] up to the saving. */
internal fun checkedSchedule(old: SavedSchedule?, name: String?, every: Int?, at: String?, days: List<Int>?): SavedSchedule {
    val base = old ?: SavedSchedule("")
    val (e, a, d) = timing(every ?: base.everyMinutes.takeIf { it > 0 } ?: 1440, at ?: base.at ?: "09:00", days ?: base.days)
    val n = (name ?: base.name).trim().take(Schedules.MAX_NAME)
    val made = Schedules.make(n, e, a, d) ?: throw IllegalArgumentException(tx("web_a_schedule_runs_by_itself_manual"))
    return if (old != null) made.copy(id = old.id) else made
}

internal fun Web.schedulesPage(r: Web.Req) {
    val back = "/settings/schedules"
    if (r.method == "POST") {
        val old = r.form["id"]?.let { id -> env.store.data.settings.savedSchedules.firstOrNull { it.id == id } }
        if (r.form["action"] == "delete") {
            if (old != null) env.store.update { Schedules.delete(it, old.id) }
            return redirect(r.ex, "$back?ok=${q(tx("web_deleted_its_syncs_keep_running_at"))}")
        }
        val days = r.rawForm.filter { it.first == "day" }.mapNotNull { it.second.toIntOrNull() }
        val saved = runCatching { saveSchedule(old, r.form["name"].orEmpty(), r.form["every"]?.toIntOrNull(), r.form["at"]?.takeIf { it.isNotBlank() }, days) }
            .getOrElse { return redirect(r.ex, "$back?err=${q(it.message ?: tx("web_error"))}") }
        val n = Schedules.usedBy(env.store.data, saved.id).size
        return redirect(r.ex, "$back?ok=${q(tx("web_saved_2", Schedules.title(saved)) + if (old != null && n > 0) " ${tp("web_its_syncs_follow_it", n, n)}" else "")}")
    }
    val d = env.store.data
    val body = StringBuilder(notice(r))
    body.append("""<p class="muted">${th("web_a_timing_kept_once_and_used")}</p>""")
    val editing = r.query["edit"]?.let { id -> d.settings.savedSchedules.firstOrNull { it.id == id } }
    for (s in d.settings.savedSchedules) {
        val used = Schedules.usedBy(d, s.id)
        body.append("""<div class="card"><div class="row"><span><b>${h(Schedules.title(s))}</b><br><span class="muted">${h(Schedules.describe(s))} · ${if (used.isEmpty()) th("web_no_sync_uses_it") else "${used.size} ${if (used.size == 1) "sync" else "syncs"}: ${h(used.joinToString(", ") { it.name })}"}</span></span>
<div class="actions"><a class="button secondary" href="$back?edit=${q(s.id)}#form">${th("edit")}</a> ${Html.postButton(back, tx("delete"), "danger", mapOf("action" to "delete", "id" to s.id), confirm = tx("web_delete_this_schedule_its_syncs_keep"))}</div></div></div>""")
    }
    if (d.settings.savedSchedules.isEmpty()) body.append("""<p class="muted">${th("web_no_saved_schedule_yet")}</p>""")
    val probe = editing?.let { Schedules.probe(it) }
    body.append("""<h2 id="form">${if (editing != null) th("web_edit_2", h(Schedules.title(editing))) else th("sched_new")}</h2><form method="post" action="$back" class="card">${editing?.let { """<input type="hidden" name="id" value="${h(it.id)}">""" } ?: ""}
<label for="sname">${th("editor_name")}</label><input type="text" id="sname" name="name" maxlength="${Schedules.MAX_NAME}" value="${h(editing?.name.orEmpty())}" placeholder="${th("web_mornings")}">
${timingFields(probe).replace("""<option value="0"""", """<option disabled value="0"""")}
<p><button>${if (editing != null) th("web_lidarr_save") else th("web_save_the_schedule")}</button>${if (editing != null) """ <a href="$back">${th("cancel")}</a>""" else ""}</p></form>""")
    send(r.ex, 200, page(tx("howto_schedules_title"), body.toString()))
}

/** On a sync's form: the saved schedule it follows, or its own timing ("by hand"). Nothing when no schedule is saved. */
internal fun Web.savedScheduleField(job: SyncJob?): String {
    val all = env.store.data.settings.savedSchedules
    if (all.isEmpty() || job?.radio != null) return ""
    val opts = all.joinToString("") { s -> """<option value="${h(s.id)}"${if (job?.scheduleId == s.id) " selected" else ""}>${h(Schedules.title(s))} (${h(Schedules.describe(s))})</option>""" }
    return """<label for="scheduleId">${th("web_saved_schedule")}</label><select id="scheduleId" name="scheduleId"><option value="">${th("web_none_the_timing_below")}</option>$opts</select><p class="muted">${th("web_with_one_picked_the_sync_follows", """<a href="/settings/schedules">""")}</p>"""
}

/** [job] linked to the saved schedule its form picked, or set free of it ("None"). Unchanged when the form had no such field. */
internal fun Web.withSavedSchedule(job: SyncJob, form: Map<String, String>): SyncJob {
    if (!form.containsKey("scheduleId") || job.radio != null) return job
    val s = form["scheduleId"]?.takeIf { it.isNotEmpty() }?.let { id -> env.store.data.settings.savedSchedules.firstOrNull { it.id == id } }
    return if (s != null) Schedules.link(job, s) else Schedules.detach(job)
}

// ------------------------------------------------------------------ several syncs at once

/** The bar's "Edit…": a page with what can be changed for the ticked syncs, each "leave as it is" at first. */
internal fun Web.bulkEditPage(r: Web.Req, ticked: List<SyncJob>) {
    val d = env.store.data
    val jobs = BulkEdit.selected(d, ticked.map { it.id }.toSet())
    if (jobs.isEmpty()) return redirect(r.ex, "/?select=1&err=${q(tx("web_these_syncs_are_changed_from_their"))}")
    val n = tp("status_syncs", jobs.size, jobs.size)
    val hidden = jobs.joinToString("") { """<input type="hidden" name="job" value="${h(it.id)}">""" }
    val common = BulkEdit.common(jobs) { timingSaid(it) }
    val schedules = d.settings.savedSchedules.joinToString("") { s -> """<option value="saved:${h(s.id)}">${h(Schedules.title(s))} (${h(Schedules.describe(s))})</option>""" }
    val steps = Timing.STEPS.joinToString("") { m -> """<option value="every:$m">${h(stepSaid(m))}</option>""" }
    val labels = d.settings.labels
    val colours = Html.JOB_COLORS.keys.joinToString("") { k -> """<option value="$k">${h(labels.firstOrNull { it.id == k }?.name?.takeIf { it.isNotEmpty() } ?: colourSaid(k))}</option>""" } +
        labels.filter { !Labels.isBase(it.id) }.joinToString("") { l -> """<option value="${h(l.id)}">${h(l.name)}</option>""" }
    val removable = jobs.count { BulkEdit.takesRemovals(it) }
    val rateable = jobs.count { BulkEdit.takesRatings(it) }
    val orderable = jobs.count { BulkEdit.takesOrder(it) }
    val renewable = jobs.count { BulkEdit.takesRenews(it) }
    val matchable = jobs.count { BulkEdit.takesMatching(it) }
    fun onOff(name: String, label: String, n: Int, note: String) = if (n == 0) "" else
        """<label for="$name">$label</label><select id="$name" name="$name"><option value="">${th("web_leave_as_they_are")}</option><option value="on">${th("bulk_on")}</option><option value="off">${th("bulk_off")}</option></select><p class="muted">${th("web_for_of_them", n, note)}</p>"""
    val orderPart = onOff("keeporder", tx("web_keep_the_sources_order"), orderable, tx("web_a_target_that_can_move_tracks"))
    val renewPart = onOff("renews", tx("web_the_source_renews_itself"), renewable, tx("web_those_that_copy_the_latest_version"))
    val matchPart = if (matchable == 0) "" else """<label for="strictness">${th("web_matching_how_strict")}</label><select id="strictness" name="strictness"><option value="">${th("web_leave_as_they_are")}</option><option value="loose">${th("policy_loose")}</option><option value="normal">${th("policy_normal")}</option><option value="strict">${th("policy_strict")}</option></select>
<label for="explicit">${th("web_matching_explicit_or_clean")}</label><select id="explicit" name="explicit"><option value="">${th("web_leave_as_they_are")}</option><option value="either">${th("policy_explicit_any")}</option><option value="explicit">${th("policy_explicit_yes")}</option><option value="clean">${th("policy_explicit_clean")}</option></select>
<label for="samealbum">${th("web_matching_same_album")}</label><select id="samealbum" name="samealbum"><option value="">${th("web_leave_as_they_are")}</option><option value="on">${th("bulk_on")}</option><option value="off">${th("bulk_off")}</option></select>
<label for="studioonly">${th("web_matching_studio_versions_only")}</label><select id="studioonly" name="studioonly"><option value="">${th("web_leave_as_they_are")}</option><option value="on">${th("bulk_on")}</option><option value="off">${th("bulk_off")}</option></select>
<label for="artistsdiffer">${th("web_matching_artist_names_can_differ")}</label><select id="artistsdiffer" name="artistsdiffer"><option value="">${th("web_leave_as_they_are")}</option><option value="on">${th("bulk_on")}</option><option value="off">${th("bulk_off")}</option></select><p class="muted">${th("web_for_of_them_every_sync_that", matchable)}</p>"""
    send(r.ex, 200, page(tx("web_edit_2", n), """<form method="post" action="/syncs/bulk" class="card">$hidden<input type="hidden" name="action" value="edit-apply">
<p class="muted">${h(jobs.joinToString(", ") { it.name })}</p>
<label for="when">${th("bulk_schedule")}</label><select id="when" name="when"><option value="">${th("web_leave_as_they_are")}${common?.let { " (${h(it)})" } ?: " ${th("web_they_differ")}"}</option>$schedules$steps</select>
<label for="at">${th("web_at_with_a_timing_picked_here")}</label><input type="time" id="at" name="at" value=""><p class="muted">${h(serverClock())}</p>
<label for="pick">${th("web_colour_or_label")}</label><select id="pick" name="pick"><option value="keep">${th("web_leave_as_they_are")}</option><option value="none">${th("sched_none")}</option>$colours</select>
${if (removable > 0) """<label for="changes">${th("web_when_the_source_changes")}</label><select id="changes" name="changes"><option value="">${th("web_leave_as_they_are")}</option><option value="add">${th("web_only_add_new_tracks")}</option><option value="mirror">${th("web_copy_the_latest_version_removals")}</option></select><p class="muted">${th("web_for_of_them_two_way_syncs", removable)}</p>""" else ""}
${if (rateable > 0) """<label for="ratings">${th("web_star_ratings")}</label><select id="ratings" name="ratings"><option value="">${th("web_leave_as_they_are")}</option><option value="off">${th("web_dont_copy_them")}</option><option value="own">${th("web_copy_the_stars_set_by_hand")}</option><option value="all">${th("web_copy_them_and_the_album_derived")}</option></select><p class="muted">${th("web_for_of_them_a_playlist_file", rateable)}</p>${starsKept(starsTargets(jobs.filter { BulkEdit.takesRatings(it) }), jobs.mapTo(HashSet()) { it.id })}""" else ""}
$orderPart
$renewPart
$matchPart
<div class="actions"><button>${th("web_apply_to", n)}</button> <a class="button secondary" href="/?select=1">${th("cancel")}</a></div></form>"""))
}

/** The edit page's form, applied. */
internal fun Web.bulkEditApply(r: Web.Req, ticked: List<SyncJob>) {
    val ids = ticked.map { it.id }.toSet()
    val change = runCatching { bulkChange(r.form["when"].orEmpty(), r.form["at"]?.takeIf { it.isNotBlank() }) }.getOrElse { return redirect(r.ex, "/?select=1&err=${q(it.message ?: tx("web_error"))}") }
    val pick = r.form["pick"].orEmpty().let { if (it == "keep" || it.isEmpty()) null else it }
    val f = r.form
    fun on(k: String) = f[k].orEmpty().ifEmpty { null }
    val options = BulkOptions(on("keeporder"), on("renews"), on("strictness"), on("explicit"), on("samealbum"), on("studioonly"), on("artistsdiffer"))
    val n = runCatching { applyBulk(ids, change, pick, r.form["changes"].orEmpty().ifEmpty { null }, r.form["ratings"].orEmpty().ifEmpty { null }, options) }
        .getOrElse { return redirect(r.ex, "/?select=1&err=${q(it.message ?: tx("web_error"))}") }
    saveStarsKept(r.form, r.form["ratings"] in setOf("own", "all"))
    redirect(r.ex, "/?ok=${q(tp("bulk_done", n, n))}")
}

/** "saved:<id>" or "every:<minutes>" (and a time), as the edit page and the API name them. */
private fun Web.bulkChange(whenValue: String, at: String?): BulkEdit.ScheduleChange? = when {
    whenValue.startsWith("saved:") -> {
        val s = env.store.data.settings.savedSchedules.firstOrNull { it.id == whenValue.removePrefix("saved:") } ?: throw IllegalArgumentException(tx("web_no_such_saved_schedule"))
        BulkEdit.ScheduleChange(scheduleId = s.id, at = at)
    }
    whenValue.startsWith("every:") -> BulkEdit.ScheduleChange(every = whenValue.removePrefix("every:").toIntOrNull()?.takeIf { it in Timing.STEPS } ?: throw IllegalArgumentException(tx("web_pick_how_often")), at = at)
    at != null -> BulkEdit.ScheduleChange(at = at)
    else -> null
}

/** Applies a schedule change, a colour or label ("none" takes it off), a removals and a ratings choice to [ids] in one change; how many syncs it reached. */
private fun Web.applyBulk(ids: Set<String>, change: BulkEdit.ScheduleChange?, pick: String?, changes: String?, ratings: String? = null, options: BulkOptions = BulkOptions()): Int {
    val matching = options.matching()
    val order = options.flag(options.keepOrder, "keepOrder")
    val renews = options.flag(options.renews, "renews")
    if (changes != null && changes !in setOf("add", "mirror")) throw IllegalArgumentException("\"changes\" is add or mirror.")
    val stars = ratings?.let { r -> BulkEdit.Ratings.values().firstOrNull { it.name.equals(r, ignoreCase = true) } ?: throw IllegalArgumentException("\"ratings\" is off, own or all.") }
    if (pick != null && pick != "none" && Labels.find(env.store.data.settings.labels, pick) == null && pick !in Html.JOB_COLORS) throw IllegalArgumentException("No label or colour called \"$pick\": see GET /api/v1/labels.")
    var reached = 0
    env.store.update { d0 ->
        var d = d0
        reached = BulkEdit.selected(d, ids).size
        if (change != null) d = BulkEdit.schedule(d, ids, change, java.time.LocalDate.now().dayOfWeek.value)
        if (pick != null) d = BulkEdit.color(d, ids, if (pick == "none") null else pick)
        if (changes != null) d = BulkEdit.removals(d, ids, changes == "mirror")
        if (stars != null) d = BulkEdit.ratings(d, ids, stars)
        if (order != null) d = BulkEdit.keepOrder(d, ids, order)
        if (renews != null) d = BulkEdit.renews(d, ids, renews)
        if (!matching.isEmpty) d = BulkEdit.matching(d, ids, matching)
        d
    }
    return reached
}

/**
 * The per-sync options of the bulk edit, as the page, the API and the CLI name them: "on"/"off" for the
 * switches, loose/normal/strict and either/explicit/clean (any) for the matching; null = leave as they are.
 */
internal data class BulkOptions(
    val keepOrder: String? = null, val renews: String? = null, val strictness: String? = null, val explicit: String? = null,
    val sameAlbum: String? = null, val studioOnly: String? = null, val artistsDiffer: String? = null,
) {
    fun flag(v: String?, name: String): Boolean? = when (v) {
        null -> null
        "on" -> true
        "off" -> false
        else -> throw IllegalArgumentException("\"$name\" is on or off.")
    }

    fun matching(): BulkEdit.MatchingChange = BulkEdit.MatchingChange(
        strictness = strictness?.let { mapOf("loose" to -1, "normal" to 0, "strict" to 1)[it] ?: throw IllegalArgumentException("\"strictness\" is loose, normal or strict.") },
        explicit = explicit?.let { mapOf("either" to 0, "any" to 0, "explicit" to 1, "clean" to -1)[it] ?: throw IllegalArgumentException("\"explicit\" is either, explicit or clean.") },
        sameAlbum = flag(sameAlbum, "sameAlbum"), studioOnly = flag(studioOnly, "studioOnly"), artistsMayDiffer = flag(artistsDiffer, "artistsDiffer"),
    )
}

/** POST /syncs/bulk: several syncs changed at once, as the page's Edit. */
internal fun Web.apiBulkEdit(b: JsonObject, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit) {
    val ids = (b["syncs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
        ?: return error(400, "\"syncs\" is the list of the syncs' ids.")
    val known = ids.filter { env.store.job(it) != null }.toSet()
    if (known.isEmpty()) return error(404, "None of those syncs is here.")
    val change = runCatching {
        val at = b.text("at")
        when {
            b.text("schedule") != null -> "saved:" + (findSchedule(b.text("schedule")!!)?.id ?: throw IllegalArgumentException("No saved schedule called \"${b.text("schedule")}\": see GET /api/v1/schedules."))
            b.number("every") != null -> "every:${b.number("every")}"
            else -> ""
        }.let { bulkChange(it, at) }
    }.getOrElse { return error(400, it.message ?: "Wrong request.") }
    val pick = if (b.containsKey("label")) b.text("label") ?: "none" else null
    fun on(k: String) = b.flag(k)?.let { if (it) "on" else "off" }
    val options = BulkOptions(on("keepOrder"), on("renews"), b.text("strictness"), b.text("explicit"), on("sameAlbum"), on("studioOnly"), on("artistsDiffer"))
    val n = runCatching { applyBulk(known, change, pick, b.text("changes"), b.text("ratings"), options) }.getOrElse { return error(400, it.message ?: "Wrong request.") }
    b.flag("enabled")?.let { on -> known.forEach { id -> env.store.job(id)?.let { enablePair(it, on) } } }
    json(200, buildJsonObject {
        put("changed", n)
        put("syncs", JsonArray(known.mapNotNull { env.store.job(it) }.map { Api.job(env, it, runner.isRunning(it.id)) }))
    })
}

/** The schedule calls; false for any other. */
internal fun Web.apiSchedules(method: String, rest: List<String>, body: () -> JsonObject?, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest == listOf("syncs", "bulk") && method == "POST") {
        val b = body() ?: return true.also { error(400, "Send JSON.") }
        apiBulkEdit(b, json, error)
        return true
    }
    if (rest.firstOrNull() != "schedules" || rest.size > 2) return false
    fun days(b: JsonObject) = (b["days"] as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: throw IllegalArgumentException("\"days\" are numbers from 1 (Monday) to 7 (Sunday).") }
    when {
        rest.size == 1 && method == "GET" -> json(200, JsonArray(env.store.data.settings.savedSchedules.map { scheduleJson(it) }))
        rest.size == 1 && method == "POST" -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"name\", \"every\", \"at\"?, \"days\"?}.") }
            val s = runCatching { saveSchedule(null, b.text("name").orEmpty(), b.number("every") ?: 1440, b.text("at"), days(b) ?: emptyList()) }
                .getOrElse { return true.also { _ -> error(400, it.message ?: "Wrong request.") } }
            json(201, scheduleJson(s))
        }
        rest.size == 2 -> {
            val s = findSchedule(rest[1]) ?: return true.also { error(404, "No saved schedule with that id or name.") }
            when (method) {
                "GET" -> json(200, scheduleJson(s))
                "PATCH", "PUT" -> {
                    val b = body() ?: return true.also { error(400, "Send JSON.") }
                    val saved = runCatching { saveSchedule(s, b.text("name") ?: if (b.containsKey("name")) "" else null, b.number("every"), b.text("at"), days(b)) }
                        .getOrElse { return true.also { _ -> error(400, it.message ?: "Wrong request.") } }
                    json(200, scheduleJson(saved))
                }
                "DELETE" -> {
                    env.store.update { Schedules.delete(it, s.id) }
                    json(200, buildJsonObject { put("deleted", s.id) })
                }
                else -> error(405, "GET, PATCH or DELETE.")
            }
        }
        else -> return false
    }
    return true
}
