package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Progress
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.LibraryTools
import java.util.concurrent.ConcurrentHashMap

/**
 * The app's Tools on the web page, on [LibraryTools] as the app's: Full backup (by hand, on a
 * schedule, copied to a folder), Duplicates (find and remove a playlist's doubles) and Unplayable
 * tracks (the entries a service no longer plays, replaced or removed, with an undo) and MusicBrainz
 * tags (the songs of a personal server without them, read-only). Long runs go through [Tasks]: /tools/task/<id> shows them.
 */
internal fun Web.toolPage(r: Web.Req, tool: String) {
    when (tool) {
        "backup" -> backupTool(r)
        "dedupe" -> dedupeTool(r)
        "unplayable" -> unplayableTool(r)
        "mbtags" -> mbTagsTool(r)
        else -> send(r.ex, 404, errorPage(404))
    }
}

internal fun Web.taskPage(r: Web.Req, id: String) {
    val t = Tasks.get(id, env.sees) ?: run {
        // Not in memory because Trackhop was restarted while it ran: said, with the way to start it again.
        env.marks.interrupted(RunMarks.TASK, id)?.let { return send(r.ex, 200, page(Tasks.shown(it.title), interruptedCard(it))) }
        return send(r.ex, 404, page(tx("web_finished"), """<div class="card">${th("web_this_run_is_no_longer_kept", """<a href="/tools">""")}</div>"""))
    }
    val body = StringBuilder(notice(r))
    when {
        !t.done -> body.append("""<div class="card"><p>${h(t.progress)}</p><progress></progress><p class="muted">${th("web_this_page_refreshes_by_itself_you")}</p></div>""")
        t.error != null -> body.append("""<div class="card err">${h(t.error)}</div>""")
        else -> body.append(t.page?.invoke() ?: t.resultHtml.orEmpty())
    }
    body.append("""<p><a href="${h(t.back)}">${th("nav_back")}</a></p>""")
    send(r.ex, 200, page(Tasks.shown(t.title), body.toString(), refresh = if (t.done) null else 3))
}

/**
 * What a restart of Trackhop cut short ([RunMarks]): a card each, with Retry (the sync is run again; a
 * tool's page is opened as it was asked, to start it again) and Dismiss. Nothing starts by itself.
 */
internal fun Web.interruptedCards(back: String = "/tools"): String = env.marks.interrupted().joinToString("") { interruptedCard(it, back) }

internal fun Web.interruptedCard(m: RunMarks.Mark, back: String = "/tools"): String {
    val sync = m.kind == RunMarks.SYNC
    val retry = if (sync) Html.postButton("/syncs/${q(m.id)}/run", tx("web_retry"))
        else """<a class="button" href="${h(m.back.ifEmpty { "/tools" })}">${th("web_retry")}</a>"""
    if (sync && Auth.appRedirect != null) return """<div class="card" role="status"><p><b>${th("ios_paused_since", h(Html.date(maxOf(m.seen, m.at))))}</b> · ${h(Tasks.shown(m.title))}</p>
<p class="muted">${PhoneSettings.stopped(m)}</p>
<div class="actions">${Html.postButton("/syncs/${q(m.id)}/run", tx("ios_go_on"))} ${Html.postButton("/tools/interrupted", tx("notice_dismiss"), "secondary", mapOf("kind" to m.kind, "id" to m.id, "back" to back))}</div></div>"""
    return """<div class="card err" role="alert"><p><b>${th("web_interrupted")}</b>: ${h(Tasks.shown(m.title))}${if (m.at > 0) """ <span class="muted">${th("web_started", h(Html.date(m.at)))}</span>""" else ""}</p>
<p class="muted">${if (sync) th("web_trackhop_was_stopped_or_restarted") + if (m.total <= 0) "" else " " + th("web_it_had_got_to_song", PhoneSettings.number(m.done), PhoneSettings.number(m.total)) else th("web_trackhop_was_stopped_or_restarted_2")}</p>
<div class="actions">$retry ${Html.postButton("/tools/interrupted", tx("notice_dismiss"), "secondary", mapOf("kind" to m.kind, "id" to m.id, "back" to back))}</div></div>"""
}

/** Dismiss on an interruption's card: the note goes, nothing is run. */
internal fun Web.interruptedDismiss(r: Web.Req) {
    if (r.method == "POST") env.marks.end(r.form["kind"].orEmpty(), r.form["id"].orEmpty())
    redirect(r.ex, r.form["back"]?.takeIf { MultiUser.safeNext(it) == it } ?: "/tools")
}

/**
 * The playlists a tool made on a service and could not fill to the end (Trackhop stopped, the service
 * out of reach): a card each, with Continue, which adds only the tracks that are missing, and Dismiss.
 */
internal fun Web.halfMadeCards(): String = LibraryTools.halfMade(env).joinToString("") { e ->
    val service = Providers.byId(e.provider)?.label(env) ?: e.provider
    val fields = mapOf("service" to e.provider, "playlist" to e.playlistId)
    """<div class="card" role="status"><p>${th("web_on_was_not_filled_to_the", h(e.name), h(service), e.tracks.size)}</p>
<div class="actions">${Html.postButton("/tools/halfmade", tx("connect_continue"), "", fields + ("action" to "continue"))} ${Html.postButton("/tools/halfmade", tx("notice_dismiss"), "secondary", fields + ("action" to "dismiss"))}</div></div>"""
}

internal fun Web.halfMadeAction(r: Web.Req) {
    if (r.method != "POST") return redirect(r.ex, "/tools")
    val entry = LibraryTools.halfMade(env).firstOrNull { it.provider == r.form["service"] && it.playlistId == r.form["playlist"] } ?: return redirect(r.ex, "/tools")
    if (r.form["action"] == "dismiss") {
        LibraryTools.forgetHalfMade(env, entry)
        return redirect(r.ex, "/tools")
    }
    val title = tx("web_continue", entry.name)
    // Checked and started in one step: a double click continues it once.
    val task = Tasks.startOnce(title, "/tools", { env.log("tools", it) }, env.owner, env.marks) { t ->
        val made = LibraryTools.continueHalfMade(env, entry) { p -> t.progress = tx("web_adding_2", p.done, p.total) }
        """<div class="card ok">${thp("web_is_complete_now_tracks_added", made.added, h(entry.name), made.added)}${if (made.failed.isNotEmpty()) " ${th("web_could_not_be_added", made.failed.size)}" else ""}</div>"""
    } ?: return redirect(r.ex, "/tools?err=${q(tx("web_that_playlist_is_already_being"))}")
    redirect(r.ex, "/tools/task/${task.id}")
}

private fun Web.readable(): List<MusicProvider> =
    Providers.connectors().filter { (!it.requiresAuth || it.isConnected(env)) && !it.linkOnly }

private fun Web.serviceForm(action: String, providers: List<MusicProvider>, note: String): String {
    if (providers.isEmpty()) return """<div class="card">${th("web_no_connected_service_can_do_this", """<a href="/connectors">""")}</div>"""
    val opts = providers.joinToString("") { """<option value="${h(it.id)}">${h(it.label(env))}</option>""" }
    return ToolLook.look("""<form method="get" action="$action" class="card wt-form"><label>${th("editor_provider")}</label><select name="service">$opts</select><p class="wt-do"><button>${th("diy_next")}</button></p></form>${ToolLook.about(h(note))}""")
}

// ------------------------------------------------------------------ full backup

private fun Web.backupTool(r: Web.Req) {
    val settings = env.store.data.settings
    if (r.method == "POST") {
        when (r.form["action"]) {
            "settings" -> {
                val schedule = Schedule.entries.firstOrNull { it.name == r.form["schedule"] && it in BACKUP_SCHEDULES } ?: Schedule.MANUAL
                val folder = r.form["folder"].orEmpty().trim()
                if (folder.isNotEmpty()) backupFolderProblem(folder)?.let { return redirect(r.ex, "/tools/backup?err=${q(it)}") }
                env.store.updateSettings { it.copy(backupSchedule = schedule, backupFolder = folder, backupKeepDays = r.form["keep"]?.toIntOrNull()?.takeIf { d -> d in 0..BACKUP_KEEP_MOST } ?: it.backupKeepDays) }
                return redirect(r.ex, "/tools/backup?ok=${q(tx("web_lidarr_saved"))}")
            }
            else -> {
                if (Tasks.running(Backups.TITLE)) return redirect(r.ex, "/tools/backup?err=${q(tx("web_a_backup_is_already_running"))}")
                val chosen = r.form["service"]?.let { id -> Backups.services(env).filter { it.id == id } } ?: Backups.services(env)
                val task = Tasks.start(Backups.TITLE, "/tools/backup", { env.log("backup", it) }, env.owner, env.marks) { t -> Backups.run(env, chosen) { t.progress = it } }
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
        }
    }
    val body = StringBuilder(notice(r))
    body.append(configCards())
    val services = Backups.services(env)
    body.append("""<h2>${th("backup_playlists_section")}</h2><div class="card wt-form">""")
    val last = Backups.lastRun(env)
    body.append("""<p class="muted">${th("backup_last_run", h(Html.date(last)))}</p>""")
    if (services.isEmpty()) body.append("""<p>${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</p>""")
    else {
        body.append("""<div class="wt-do">${Html.postButton("/tools/backup", tx("web_back_up_all_playlists_now_services", services.size))}""")
        services.forEach { body.append(Html.postButton("/tools/backup", it.label(env), "secondary", fields = mapOf("service" to it.id))) }
        body.append("</div>")
    }
    body.append("""<p class="muted">${th("web_saves_every_playlist_and_the", LocalFilesProvider.KEEP_VERSIONS)}</p></div>""")
    val copies = com.xlollx.songport.sync.DestinationCopies.list(env)
    body.append("""<h2>${h(env.text("dest_copies_section"))}</h2>${ToolLook.chosen("/tools/copies", env.text("dest_copies_section"), copies.size.toString(), "folder")}<p class="muted wt-all">${h(env.text("dest_copies_desc", com.xlollx.songport.sync.DestinationCopies.BIG_CHANGES))}</p>""")
    val schedules = BACKUP_SCHEDULES.joinToString("") { s -> """<option value="${s.name}"${if (s == settings.backupSchedule) " selected" else ""}>${h(scheduleLabel(s))}</option>""" }
    body.append(
        """<h2 id="automatic">${th("backup_auto_section")}</h2><form method="post" action="/tools/backup" class="card wt-form"><input type="hidden" name="action" value="settings">
<label>${th("web_back_up_every_connected_service")}</label><select name="schedule">$schedules</select>
${if (env.may(Permissions.FOLDERS)) """<label>${th("web_also_copy_the_backups_and_the")}</label><input type="text" name="folder" value="${h(settings.backupFolder)}" placeholder="/backups">""" else """<input type="hidden" name="folder" value=""><p class="muted">${th("web_copies_to_a_folder_of_the")}</p>"""}
${if (env.may(Permissions.FOLDERS)) """<p class="muted">${if (env.dataDir.path.startsWith("/data")) "${th("web_a_folder_this_container_can_write")}" else "${th("web_a_folder_this_computer_can_write")}"}${account?.takeIf { sharedRoot != null }?.let { " ${th("web_the_server_is_shared_use_a", h(it.name))}" } ?: ""} ${th("web_only_files_the_folder_does_not")}</p>""" else ""}
${if (env.may(Permissions.FOLDERS)) """<label for="backup-keep">${h(env.text("backup_keep_title"))}</label><select id="backup-keep" name="keep">${(BACKUP_KEEP + settings.backupKeepDays).distinct().sorted().joinToString("") { d -> """<option value="$d"${if (d == settings.backupKeepDays) " selected" else ""}>${h(if (d == 0) env.text("backup_keep_ever") else env.plural("backup_keep_days", d, d))}</option>""" }}</select><p class="muted">${h(env.text("backup_keep_desc"))}</p>""" else ""}
<p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p><p class="muted">${th("web_on_the_schedule_every_connected")}</p></form>""",
    )
    send(r.ex, 200, page(tx("backup_title"), ToolLook.look(body.toString())))
}

/** The days the page offers for the copies in the folder; 0 keeps them all. The API takes any number up to [BACKUP_KEEP_MOST]. */
private val BACKUP_KEEP = listOf(0, 30, 90, 180, 365)
internal const val BACKUP_KEEP_MOST = 3650

private val BACKUP_SCHEDULES = listOf(Schedule.MANUAL, Schedule.DAILY, Schedule.WEEKLY)

private fun scheduleLabel(s: Schedule) = when (s) {
    Schedule.MANUAL -> tx("web_only_when_i_ask")
    Schedule.DAILY -> tx("web_stats_backup_daily")
    Schedule.WEEKLY -> tx("web_stats_backup_weekly")
    else -> s.name.lowercase()
}

// ------------------------------------------------------------------ duplicates

private fun Web.dedupeTool(r: Web.Req) {
    val params = if (r.method == "POST") r.form else r.query
    val service = params["service"]?.let { id -> readable().firstOrNull { it.id == id } }
        ?: return send(r.ex, 200, page(tx("tools_dedupe_title"), notice(r) + serviceForm("/tools/dedupe", readable().filter { it.canWrite }, tx("web_finds_the_tracks_a_playlist_has"))))
    val lists = runCatching { runBlocking { service.libraryEntries(env, true) + service.playlists(env).filter { it.ownedByMe } } }
        .getOrElse { return send(r.ex, 200, page(tx("tools_dedupe_title"), """<div class="card err">${h(it.message)}</div>""")) }
    val playlist = params["playlist"]?.let { id -> lists.firstOrNull { it.id == id } }
    if (playlist == null) {
        val opts = lists.joinToString("") { p -> """<option value="${h(p.id)}">${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
        return send(r.ex, 200, page(tx("tools_dedupe_title"), notice(r) + ToolLook.look("""<form method="get" action="/tools/dedupe" class="card wt-form"><input type="hidden" name="service" value="${h(service.id)}">
<label>${th("web_playlist_on", h(service.label(env)))}</label><select name="playlist" data-find>$opts</select><p class="wt-do"><button>${th("web_look_for_duplicates")}</button> <a class="button secondary" href="/tools/dedupe">${th("nav_back")}</a></p></form>${ToolLook.about(th("web_finds_the_tracks_a_playlist_has"))}""")))
    }
    val back = "/tools/dedupe?service=${q(service.id)}&playlist=${q(playlist.id)}"
    if (r.method == "POST") {
        val task = Tasks.start(tx("tools_dedupe_title"), back, { env.log("dedupe", it) }, env.owner, env.marks) { t ->
            val n = LibraryTools.removeDuplicates(env, service, playlist.id) { p -> t.progress = "${p.done}/${p.total}" }
            env.log("dedupe", "${service.label(env)} / ${playlist.name}: $n removed")
            """<div class="card ok">${th("web_removed_extra_copies_from", n, h(playlist.name))}</div>"""
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val groups = runCatching { runBlocking { LibraryTools.findDuplicates(env, service, playlist.id) } }
        .getOrElse { return send(r.ex, 200, page(tx("tools_dedupe_title"), """<div class="card err">${h(it.message)}</div>""")) }
    val body = StringBuilder(ToolLook.chosen("/tools/dedupe?service=${q(service.id)}", playlist.name, "${service.label(env)} · ${tx("nway_other_playlist")}"))
    if (groups.isEmpty()) body.append(ToolLook.allGood(tx("web_no_duplicates_in", playlist.name)))
    else {
        val extras = groups.sumOf { it.size - 1 }
        val remove = if (!service.canRemoveTracks) "" else Html.postButton("/tools/dedupe", tx("web_remove_extra_copies", extras), "danger", fields = mapOf("service" to service.id, "playlist" to playlist.id), confirm = tx("web_remove_extra_copies_from", extras, playlist.name))
        body.append(ToolLook.top(extras, tx("web_tracks_are_there_more_than_once", groups.size, extras), remove))
        if (!service.canRemoveTracks) body.append("""<div class="card">${th("web_does_not_let_apps_remove_tracks", h(service.label(env)))}</div>""")
        body.append(ToolLook.rows(groups.take(200).map { g -> ToolLook.song(g.first().title, g.first().artistLine, """<span class="badge">×${g.size}</span>""") }, groups.size - 200))
    }
    body.append(ToolLook.about(th("web_finds_the_tracks_a_playlist_has")))
    send(r.ex, 200, page(tx("tools_dedupe_title"), notice(r) + ToolLook.look(body.toString())))
}

// ------------------------------------------------------------------ unplayable tracks

/**
 * A scan's findings and the proposals for them, kept for the apply form (by the task's id). An entry is applied once:
 * its form sent again (twice in a row, or from the page still open) finds it gone.
 */
private class UnplayableFindings(val service: String, val owner: String, @Volatile var playlists: List<Pair<Playlist, List<Pair<UnplayableEntry, Track?>>>>, val fine: List<LibraryTools.Unplayables>) {
    /** The versions sure enough to be chosen beforehand, by [sureKey]. */
    val sure: MutableSet<String> = ConcurrentHashMap.newKeySet()
    fun of(playlistId: String) = playlists.firstOrNull { it.first.id == playlistId }

    /** Takes [asked] out of what is left of [playlistId]; false, with nothing taken, when one of them went already. */
    @Synchronized fun take(playlistId: String, asked: List<UnplayableEntry>): Boolean {
        if (!of(playlistId)?.second.orEmpty().map { it.first }.containsAll(asked)) return false
        change(playlistId) { now -> now.filter { it.first !in asked } }
        return true
    }

    /** Back in: what could not be done. */
    @Synchronized fun putBack(playlistId: String, rest: List<Pair<UnplayableEntry, Track?>>) = change(playlistId) { now -> (now + rest).sortedBy { it.first.index } }

    /** [playlistId] is no longer as it was read: its entries and their places are not to be gone by. */
    @Synchronized fun forget(playlistId: String) { playlists = playlists.filter { it.first.id != playlistId } }

    private fun change(playlistId: String, how: (List<Pair<UnplayableEntry, Track?>>) -> List<Pair<UnplayableEntry, Track?>>) {
        playlists = playlists.map { (p, e) -> p to if (p.id == playlistId) how(e) else e }
    }
}

private val findings = ConcurrentHashMap<String, UnplayableFindings>()
private fun sureKey(playlistId: String, e: UnplayableEntry) = "$playlistId|${e.key}"

/** [playlistId] was written to: what the other scans found there ([but]: the one it was done from) is of before. */
private fun Web.unplayableChanged(service: MusicProvider, playlistId: String, but: UnplayableFindings? = null) =
    findings.values.forEach { if (it !== but && it.service == service.id && it.owner == env.owner) it.forget(playlistId) }

/** What a fix or an undo is doing now, in words. */
private fun Web.workSaid(p: Progress, undoing: Boolean): String {
    val undo = tx("unplayable_undoing")
    return when (p.step) {
        Progress.Step.HELD -> tx("unplayable_step_held")
        Progress.Step.ORDERING -> tx("unplayable_step_move")
        Progress.Step.FETCH_TARGET -> if (undoing) undo + " " + tx("unplayable_step_read") else tx("unplayable_step_read")
        Progress.Step.REMOVING -> if (undoing) undo else tx("progress_removing", p.total)
        else -> if (undoing) undo else tx("unplayable_applying", p.done, p.total)
    }
}

/** How long the page waits for a fix or an undo before it shows what it is doing. */
internal var unplayableWaitMs = 4_000L

/**
 * [work] answers the words for the top of the tool's page, or a page of its own. On a long playlist it takes minutes, more than
 * a proxy waits: then its own page says what it is doing, and it goes on whoever looks.
 */
private fun Web.unplayableWork(r: Web.Req, back: String, first: Progress, undoing: Boolean, work: suspend ((Progress) -> Unit) -> UnplayableSaid) {
    var said: UnplayableSaid? = null
    val task = Tasks.start(tx("tools_unplayable_title"), back, { env.log("unplayable", it) }, env.owner, env.marks) { t ->
        t.progress = workSaid(first, undoing)
        work { t.progress = workSaid(it, undoing) }.also { said = it }.html
    }
    runBlocking { kotlinx.coroutines.withTimeoutOrNull(unplayableWaitMs) { task.job?.join() } }
    if (!task.done) return redirect(r.ex, "/tools/task/${q(task.id)}")
    val s = said ?: return redirect(r.ex, "$back&err=${q(task.error ?: tx("web_error"))}")
    if (s.ok != null) return redirect(r.ex, "$back&ok=${q(s.ok)}")
    if (s.err != null) return redirect(r.ex, "$back&err=${q(s.err)}")
    send(r.ex, 200, page(tx("tools_unplayable_title"), s.html + """<p><a class="button secondary" href="${h(back)}">${th("nav_back")}</a></p>"""))
}

/** What came of it: a line, good ([ok]) or not ([err]), or more than a line. */
private class UnplayableSaid(val ok: String? = null, val err: String? = null, page: String? = null) {
    val html = page ?: """<div class="card ${if (ok != null) "ok" else "err"}">${h(ok ?: err)}</div>"""
}

private fun Web.unplayableTool(r: Web.Req) {
    val candidates = readable().filter { it.detectsUnplayable }
    // The weekly look (UnplayableWeekly.kt): turned on or off, or run now, from the card on the first page.
    if (r.method == "POST" && r.form["action"] == "weekly") {
        return playlistCheckAction(r, "/tools/unplayable")
    }
    val params = if (r.method == "POST") r.form else r.query
    val service = params["service"]?.let { id -> candidates.firstOrNull { it.id == id } }
        ?: return send(
            r.ex, 200,
            page(tx("tools_unplayable_title"), notice(r) + serviceForm("/tools/unplayable", candidates, tx("web_the_tracks_a_service_still_lists")) + (if (candidates.isEmpty()) "" else playlistCheckCard("/tools/unplayable"))),
        )
    val back = "/tools/unplayable?service=${q(service.id)}"
    if (r.method == "POST") {
        when (r.form["action"]) {
            "scan" -> return unplayableScan(r, service, back, r.form["playlist"])
            "again" -> {
                // The ones left as they are, asked about again: with a new look, for their versions.
                val f = findings[r.form["scan"].orEmpty()]?.takeIf { it.service == service.id && it.owner == env.owner } ?: return redirect(r.ex, "$back&err=${q(tx("web_that_scan_is_no_longer_kept"))}")
                LibraryTools.askAgain(env, service, f.fine)
                return unplayableScan(r, service, back, f.fine.singleOrNull()?.playlist?.id)
            }
            "apply" -> {
                val f = findings[r.form["scan"].orEmpty()]?.takeIf { it.service == service.id && it.owner == env.owner } ?: return redirect(r.ex, "$back&err=${q(tx("web_that_scan_is_no_longer_kept"))}")
                val (playlist, entries) = f.of(r.form["playlist"].orEmpty()) ?: return redirect(r.ex, "$back&err=${q(tx("web_that_scan_is_no_longer_kept"))}")
                // Fine as they are: nothing changes on the service, so nothing to confirm.
                val fine = entries.map { it.first }.filter { r.form["e_${it.key}"] == "fine" }
                if (fine.isNotEmpty()) {
                    fine.forEach { e -> LibraryTools.leaveUnplayable(env, service, playlist.id, e, playlist.name, entries.first { it.first === e }.second) }
                    f.take(playlist.id, fine)
                }
                val replace = entries.filter { (e, p) -> p != null && r.form["e_${e.key}"] == "replace" }.map { (e, p) -> e to p!! }
                val remove = entries.filter { (e, _) -> r.form["e_${e.key}"] == "remove" }.map { it.first }
                // Of a form sent again, only what is not done yet; with nothing left of it, said so.
                if (fine.isNotEmpty() && replace.isEmpty() && remove.isEmpty()) return redirect(r.ex, "$back&ok=${q(playlist.name + ": " + tx("unplayable_fine", fine.size))}")
                val already = "$back&err=${q(tx("web_these_entries_are_done_already_or", playlist.name))}"
                val chosen = r.form.count { (k, v) -> k.startsWith("e_") && (v == "replace" || v == "remove") }
                if (chosen > 0 && replace.isEmpty() && remove.isEmpty()) return redirect(r.ex, already)
                if (replace.isEmpty() && remove.isEmpty()) return redirect(r.ex, "$back&err=${q(tx("web_nothing_chosen_in_every_entry_stays", playlist.name))}")
                // How many are replaced and how many go, first: nothing changes before that yes (the app's dialog).
                if (r.form["confirmed"] != "1") return send(r.ex, 200, page(tx("tools_unplayable_title"), unplayableConfirm(service, r.form["scan"].orEmpty(), playlist, replace, remove, back)))
                val asked = replace.map { it.first } + remove
                if (!f.take(playlist.id, asked)) return redirect(r.ex, already)
                return unplayableWork(r, back, Progress(Progress.Step.ADDING, 0, asked.size), undoing = false) { onProgress ->
                    val res = try { LibraryTools.applyUnplayable(env, service, playlist, replace, remove, offered = entries.mapNotNull { (e, p) -> p?.let { e.track.id to it.id } }.toMap(), onProgress = onProgress) } catch (e: Exception) {
                        f.putBack(playlist.id, entries.filter { (e, _) -> e in asked })
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        return@unplayableWork UnplayableSaid(err = e.message ?: tx("web_error"))
                    }
                    unplayableChanged(service, playlist.id, but = f)
                    val done = tx("web_replaced_removed", playlist.name, res.replaced, res.removed, LibraryTools.atEndNote(env, service, res.atEnd)).trim()
                    if (res.toDo == 0 && res.unplayable.isEmpty()) return@unplayableWork UnplayableSaid(ok = done)
                    // The service stopped part way, or refused some: said, with what is left to choose again. A version it
                    // refused is proposed no more, nor one that is in already while the old entry stays. One that went in and
                    // does not play either is asked about like the others.
                    val rest = entries.filter { (e, _) -> e in res.left } + (res.refused + res.stays).map { it to null } +
                        res.unplayable.map { it to runCatching { LibraryTools.proposeReplacement(env, service, it) }.getOrNull()?.track }
                    f.putBack(playlist.id, rest)
                    val left = if (res.toDo > 0) " " + env.text("unplayable_to_do", res.toDo, res.why?.message.orEmpty()).trim() else ""
                    val still = if (res.unplayable.isNotEmpty()) " " + tx("unplayable_still", service.label(env), res.unplayable.size) else ""
                    val sb = StringBuilder("""<div class="card err">${h(done + left + still)}</div>""")
                    if (res.stays.isNotEmpty()) sb.append("""<p>${th("web_the_new_version_is_in_and", h(res.stays.joinToString(", ") { it.track.toString() }))}</p>""")
                    UnplayableSaid(page = sb.append(unplayableForm(service, r.form["scan"].orEmpty(), playlist, rest, f.sure)).toString())
                }
            }
            "undo" -> {
                val fix = LibraryTools.lastUnplayableFix(env, service, r.form["playlist"].orEmpty()) ?: return redirect(r.ex, "$back&err=${q(tx("web_nothing_to_undo"))}")
                return unplayableWork(r, back, Progress(Progress.Step.FETCH_TARGET), undoing = true) { onProgress ->
                    val n = LibraryTools.undoUnplayable(env, service, fix, onProgress)
                    unplayableChanged(service, fix.playlistId)
                    if (n.back == 0) UnplayableSaid(err = tx("web_nothing_to_undo"))
                    else UnplayableSaid(ok = tp("web_entries_back", n.back, fix.playlistName, n.back) + (if (n.atEnd) " " + env.text("unplayable_undone_at_end") else ""))
                }
            }
        }
    }
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p>${th("web_looks_through_your_playlists_and", h(service.label(env)))}</p>""")
    // At work on it already: what it is doing, in the place of what would only wait for it.
    Tasks.all(env.owner).firstOrNull { !it.done && it.back == back }?.let { t ->
        body.append("""<p>${h(t.progress)}</p><progress></progress><p><a class="button" href="/tools/task/${q(t.id)}">${th("web_open")}</a></p></div>""")
        return send(r.ex, 200, page(tx("tools_unplayable_title"), body.toString(), refresh = 3))
    }
    body.append(Html.postButton("/tools/unplayable", tx("web_scan", service.label(env)), fields = mapOf("service" to service.id, "action" to "scan")))
    body.append("</div>")
    // The last fixes made, to undo.
    val lists = runCatching { runBlocking { LibraryTools.unplayableTargets(env, service) } }.getOrDefault(emptyList())
    val fixes = lists.mapNotNull { pl -> LibraryTools.lastUnplayableFix(env, service, pl.id)?.takeIf { it.swaps.isNotEmpty() } }
    if (fixes.isNotEmpty()) {
        body.append("<h2>${th("web_last_fixes")}</h2>")
        fixes.forEach { fix ->
            body.append("""<div class="card row"><div><b>${h(fix.playlistName)}</b><br><span class="muted">${h(Html.date(fix.at))} · ${thp("web_entries", fix.swaps.size, fix.swaps.size)}</span></div>""" +
                Html.postButton("/tools/unplayable", tx("unplayable_undo"), "secondary", fields = mapOf("service" to service.id, "action" to "undo", "playlist" to fix.playlistId), confirm = tp("web_put_the_entries_back_as_they", fix.swaps.size, fix.swaps.size)) + "</div>")
        }
    }
    send(r.ex, 200, page(tx("tools_unplayable_title"), body.toString()))
}

/** Starts a look at the playlists of [service], or at [only]; its page shows what it finds. */
private fun Web.unplayableScan(r: Web.Req, service: MusicProvider, back: String, only: String?) {
    val task = Tasks.start(tx("tools_unplayable_title"), back, { env.log("unplayable", it) }, env.owner, env.marks) { t ->
        // One playlist only, from the news about it.
        val targets = LibraryTools.unplayableTargets(env, service).filter { only.isNullOrEmpty() || it.id == only }
        val scan = LibraryTools.scanUnplayable(env, service, targets) { t.progress = tx("scan_reading", it) }
        val sure = HashSet<String>()
        val withProposals = scan.found.map { u ->
            t.progress = tx("web_looking_for_replacements_in", u.playlist.name)
            u.playlist to u.entries.map { e ->
                val p = LibraryTools.proposeReplacement(env, service, e)
                if (p?.sure == true) sure += sureKey(u.playlist.id, e)
                // Another version (the service's own instead, or one less alike than a sync would take) is offered only where the service plays it itself.
                e to p?.takeIf { e.relinked != null || it.score >= MatchPolicy().reviewThreshold }?.track
            }
        }
        findings[t.id] = UnplayableFindings(service.id, env.owner, withProposals, scan.fine).also { it.sure += sure }
        unplayableResult(service, t.id, scan, withProposals, sure)
    }
    redirect(r.ex, "/tools/task/${q(task.id)}")
}

/** What is about to change in [playlist], counted and named, with the choices kept for the button that applies them. */
private fun Web.unplayableConfirm(service: MusicProvider, scanId: String, playlist: Playlist, replace: List<Pair<UnplayableEntry, Track>>, remove: List<UnplayableEntry>, back: String): String {
    val fields = mapOf("service" to service.id, "action" to "apply", "scan" to scanId, "playlist" to playlist.id, "confirmed" to "1") +
        replace.associate { "e_${it.first.key}" to "replace" } + remove.associate { "e_${it.key}" to "remove" }
    val sb = StringBuilder("""<div class="card"><h3>${h(playlist.name)}</h3><p><b>${h(env.text("unplayable_confirm_title"))}</b></p><p>${h(LibraryTools.askUnplayable(env, replace.size, remove.size))}</p>""")
    if (!service.canRemoveTracks) sb.append("""<p class="muted">${h(env.text("unplayable_no_removal", service.label(env)))}</p>""")
    if (replace.isNotEmpty()) sb.append("<p>${th("web_replaced")}</p><ul>${replace.joinToString("") { (e, t) -> "<li>${h(e.track.toString())} → ${h(t.toString())}</li>" }}</ul>")
    if (remove.isNotEmpty()) sb.append("<p>${th("web_removed_4")}</p><ul>${remove.joinToString("") { "<li>${h(it.track.toString())}</li>" }}</ul>")
    return sb.append("""<div class="actions">${Html.postButton("/tools/unplayable", tx("style_apply"), fields = fields)} <a class="button secondary" href="${h(back)}">${th("cancel")}</a></div></div>""").toString()
}

private fun Web.unplayableResult(
    service: MusicProvider, scanId: String, scan: LibraryTools.UnplayableScan,
    found: List<Pair<Playlist, List<Pair<UnplayableEntry, Track?>>>>, sure: Set<String>,
): String {
    val sb = StringBuilder()
    val count = found.sumOf { it.second.size }
    val failed = scan.failed.map { "${it.name} (${it.reason})" }
    sb.append("""<p class="muted">${thp("web_unplayable_read", scan.playlists, h(service.label(env)), scan.playlists)} · ${h(env.plural("unplayable_tracks_count", count, count))}</p>""")
    if (failed.isNotEmpty()) sb.append("""<div class="card err">${th("finder_failed", h(failed.joinToString(", ")))}</div>""")
    if (count == 0) sb.append("""<div class="card ok">${th("web_everything_plays")}</div>""")
    for ((pl, entries) in found) sb.append(unplayableForm(service, scanId, pl, entries, sure))
    if (scan.fine.isNotEmpty()) sb.append("""<p class="muted">${th("unplayable_fine", scan.fine.sumOf { it.entries.size })}</p>""" +
        Html.postButton("/tools/unplayable", tx("unplayable_fine_again"), "secondary", mapOf("service" to service.id, "action" to "again", "scan" to scanId)))
    return sb.toString()
}

/** The choice for each of [entries], and the button that applies them (counted and confirmed first). */
private fun Web.unplayableForm(service: MusicProvider, scanId: String, pl: Playlist, entries: List<Pair<UnplayableEntry, Track?>>, chosen: Set<String>): String {
    val sb = StringBuilder("""<form method="post" action="/tools/unplayable" class="card"><input type="hidden" name="service" value="${h(service.id)}"><input type="hidden" name="action" value="apply">
<input type="hidden" name="scan" value="${h(scanId)}"><input type="hidden" name="playlist" value="${h(pl.id)}"><h3>${h(pl.name)}</h3>""")
    for ((e, proposal) in entries) {
        // Without a sure replacement it is left as it is: a song goes only when the person says so.
        val name = "e_${e.key}"
        val sure = proposal != null && sureKey(pl.id, e) in chosen
        sb.append("""<div class="card" style="background:var(--surface-2)"><b>${h(e.track.title)}</b> <span class="muted">${h(e.track.artistLine)}${if (e.reason.isNotBlank()) " · " + h(e.reason) else ""}</span><br>""")
        if (LibraryTools.putInByTrackhop(env, service, e)) sb.append("<p>${th("unplayable_put_in", h(service.label(env)))}</p>")
        if (proposal != null) sb.append("""<label class="check"><input type="radio" name="$name" value="replace"${if (sure) " checked" else ""}> ${th("web_replace_with", h(proposal.artistLine), h(proposal.title))}</label>""")
        if (service.canRemoveTracks) sb.append("""<label class="check"><input type="radio" name="$name" value="remove"> ${th("unplayable_remove_only")}</label>""")
        sb.append("""<label class="check"><input type="radio" name="$name" value="keep"${if (sure) "" else " checked"}> ${th("unplayable_skip")}</label>
<label class="check"><input type="radio" name="$name" value="fine"> ${th("unplayable_keep")}</label></div>""")
    }
    return sb.append("""<p><button>${th("web_apply_to", h(pl.name))}</button></p></form>""").toString()
}

// ------------------------------------------------------------------ MusicBrainz tags

/** The songs of a personal server whose files carry no MusicBrainz tag: a count and a list. Nothing is written. */
private fun Web.mbTagsTool(r: Web.Req) {
    val title = tx("tools_mbtags_title")
    val note = tx("tools_mbtags_desc")
    val candidates = readable().filter { it.matchesByMbid }
    val params = if (r.method == "POST") r.form else r.query
    val service = params["service"]?.let { id -> candidates.firstOrNull { it.id == id } }
        ?: return send(r.ex, 200, page(title, notice(r) + serviceForm("/tools/mbtags", candidates, note)))
    if (r.method == "POST") {
        val task = Tasks.start(title, "/tools/mbtags?service=${q(service.id)}", { env.log("mbtags", it) }, marks = env.marks) { t ->
            val tags = LibraryTools.untaggedSongs(env, service) { t.progress = tx("web_songs_read", it) }
            env.log("mbtags", "${service.label(env)}: ${tags.untagged.size} of ${tags.total} songs without MusicBrainz tags")
            mbTagsResult(service, tags)
        }
        return redirect(r.ex, "/tools/task/${q(task.id)}")
    }
    val check = """<div class="card wt-form"><div class="wt-do">${Html.postButton("/tools/mbtags", tx("web_check", service.label(env)), fields = mapOf("service" to service.id))}</div></div>"""
    send(r.ex, 200, page(title, notice(r) + ToolLook.look(check + ToolLook.about(h(note), PICARD_LINK))))
}

private const val MBTAGS_SHOWN = 500
private val PICARD_LINK get() = """${th("web_tags_are_written_by_a_tagger", """<a href="${LibraryTools.PICARD_GUIDE}" target="_blank" rel="noopener">""")}"""

private fun Web.mbTagsResult(service: MusicProvider, tags: LibraryTools.MbidTags): String {
    val name = h(service.label(env))
    if (tags.total == 0) return """<div class="card err">${th("web_did_not_list_its_songs", name)}</div>"""
    if (tags.untagged.isEmpty()) return ToolLook.look(ToolLook.allGood(tx("web_all_songs_on_have_musicbrainz_tags", tags.total, service.label(env))))
    return ToolLook.look(
        ToolLook.top(tags.untagged.size, "", html = th("web_of_songs_on_have_no_musicbrainz", tags.untagged.size, tags.total, name)) +
            """<div class="card">$PICARD_LINK</div>""" +
            ToolLook.rows(tags.untagged.take(MBTAGS_SHOWN).map { t -> ToolLook.song(t.title, listOf(t.artistLine, t.album).filter { it.isNotBlank() }.joinToString(" · ")) }, tags.untagged.size - MBTAGS_SHOWN),
    )
}
