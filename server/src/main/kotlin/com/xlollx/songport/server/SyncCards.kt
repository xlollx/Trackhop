package com.xlollx.songport.server

import com.xlollx.songport.model.Coverage
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.Freshness
import com.xlollx.songport.sync.SyncState

/**
 * The cards of the list of syncs as the app draws them (its JobCard and JobTile): large, medium or small, or tiles in a
 * grid, with the last runs on a large one. A phone sees these; a wide window keeps its own card for large and medium, and
 * takes the small ones and the tiles from here. The choices are the app's own settings (cardSize, minimalSyncs,
 * runHistoryStyle), so a backup and a set-up brought from the app keep them.
 */
internal enum class CardSize(val key: String, private val word: String) {
    LARGE("large", "card_size_large"), MEDIUM("medium", "card_size_medium"), SMALL("small", "card_size_small");

    val label: String get() = tx(word)

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: LARGE
    }
}

/** How a large card shows its last runs, by the app's keys. */
internal enum class RunHistoryStyle(val key: String, private val word: String) {
    BARS("bars", "history_bars"), CHART("chart", "history_chart"), DOTS("dots", "history_dots"), TEXT("text", "history_text");

    val label: String get() = tx(word)

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: BARS
    }
}

/** How the list looks now. */
internal class CardView(val size: CardSize, val tiles: Boolean, val history: RunHistoryStyle, /** The status is a badge on the logos, not a word beside the schedule (the app's cardStatusPlace). */ val badge: Boolean = false) {
    /** Where the list takes the wide window's place too: what it shows there is not its own card. */
    val everywhere: Boolean get() = tiles || size == CardSize.SMALL
}

internal fun cardView(env: ServerEnv): CardView = env.store.data.settings.let { CardView(CardSize.of(it.cardSize), it.minimalSyncs, RunHistoryStyle.of(it.runHistoryStyle), it.cardStatusPlace == BADGE) }
private const val BADGE = "badge"
private const val FOOTER = "footer"

/** What a card says of its sync: a few words, their colour ("ok", "warn", "err", "off" or ""), the mark, where a tap leads. */
internal class CardState(val text: String, val tone: String, val icon: String, val href: String? = null)

/** One card, whatever its size: what [cardFace] draws. The pieces called html are ready for the page, the others are texts. */
internal class CardFace(
    val href: String, val title: String, val marksHtml: String,
    /** The way of its songs in words, and on a small card. */
    val route: String, val routeShort: String,
    /** The services on its record: where the songs start, then where they go. */
    val from: String, val to: List<String>,
    val state: CardState, val stateHtml: String?, val change: Pair<Int, Int>?,
    /** What the destination holds of the source, and how far a run is. */
    val cover: Coverage?, val percent: Int?,
    val figuresHtml: String, val history: List<SyncReport>, val moreHtml: String,
    val schedule: String, val next: String?,
    val firstHtml: String, val runHtml: String, val running: Boolean, val menuHtml: String,
)

/** How long ago [epoch] was, as short as the app says it. */
internal fun ago(epoch: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = ((now - epoch) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 60 -> tx("web_stats_minutes_ago", minutes.toInt())
        minutes < 24 * 60 -> tx("web_stats_hours_ago", (minutes / 60).toInt())
        else -> (minutes / (24 * 60)).toInt().let { tp("web_stats_days_ago", it, it) }
    }
}

/** Songs not found, and apart from them those the service refused when added: the app's words (RefusedText.kt). */
private fun toFix(total: Int, refused: Int, service: String): String = listOfNotNull(
    (total - refused).takeIf { it > 0 || refused == 0 }?.let { tx("pill_not_found", it) }, refused.takeIf { it > 0 }?.let { tx("pill_refused", service, it) },
).joinToString(" · ")

/** In the iPhone app, where iOS stopped [job]'s run: every day's business there, a pause to go on from and not a failure. */
internal fun Web.pausedOnPhone(job: SyncJob): RunMarks.Mark? = if (Auth.appRedirect == null) null else env.marks.interrupted(RunMarks.SYNC, job.id)

/** The cards of the syncs iOS stopped, by their ids: counted apart, being neither failed nor done. */
internal fun Web.pausedCards(jobs: List<SyncJob>, standsFor: (SyncJob) -> List<SyncJob>): Set<String> {
    val paused = pausedIds()
    return if (paused.isEmpty()) emptySet() else jobs.filter { j -> standsFor(j).any { it.id in paused } }.mapTo(LinkedHashSet()) { it.id }
}
private fun Web.pausedIds(): Set<String> = if (Auth.appRedirect == null) emptySet() else env.marks.interrupted().filter { it.kind == RunMarks.SYNC }.mapTo(HashSet()) { it.id }

/** The runs the statuses are counted from: a paused sync's last one is written as an error, and says nothing here. */
internal fun Web.countedRuns(): List<SyncReport> {
    val d = env.store.data
    val paused = pausedIds().ifEmpty { return d.reports }
    val last = d.jobs.filter { it.id in paused }.mapNotNullTo(HashSet()) { it.lastReportId }
    return d.reports.filter { it.id !in last }
}

/** "Paused since …", why, and how far it got. */
internal fun pausedSaid(m: RunMarks.Mark): String = """<b>${th("ios_paused_since", h(Html.date(maxOf(m.seen, m.at))))}</b> · ${PhoneSettings.stopped(m)}"""

/** What [job]'s last run ended with, the most important first: the app's order (its cardStatus). */
private fun Web.stateOf(job: SyncJob, r: SyncReport?): CardState {
    val page = "/syncs/${q(job.id)}"
    val goesOn = DailyResume.active(env.store.data, job.id) != null
    return when {
        SyncState.running.value.containsKey(job.id) -> when (SyncState.run(job.id)) {
            SyncState.Run.PAUSED -> CardState(tx("sync_paused"), "off", "pause")
            SyncState.Run.PAUSING -> CardState(tx("pill_pausing"), "", "pause")
            else -> CardState(tx("pill_running"), "", "sync")
        }
        pausedOnPhone(job) != null -> CardState(tx("ios_tell_paused"), "off", "pause")
        !job.enabled -> CardState(tx("disabled"), "off", "block")
        r == null -> CardState(tx("pill_never"), "off", "schedule")
        !r.ok && r.offline -> CardState(tx("pill_stopped_offline"), "off", "offline")
        goesOn && r.heldBack == 0 && (r.dailyStop != null || r.ok && r.unfinished) -> CardState(tx("resume_pill"), "", "schedule")
        !r.ok -> CardState(tx("pill_error"), "err", "warning", page)
        r.heldBack > 0 -> CardState(tx("pill_held_back"), "warn", "warning", "$page/removals")
        r.searchInterrupted -> CardState(tx("pill_incomplete"), "warn", "warning", page)
        r.notAdded.isNotEmpty() -> CardState(tx("pill_not_added", r.notAdded.size), "warn", "warning", page)
        r.unmatchedTracks.isNotEmpty() -> CardState(toFix(r.unmatchedTracks.size, r.refusedTracks.size, label(job.target.provider)), "warn", "warning", "$page/review/${q(r.id)}")
        r.reviewTracks.isNotEmpty() -> CardState(tp("widget_to_check", r.reviewTracks.size, r.reviewTracks.size), "warn", "warning", "$page/review/${q(r.id)}")
        r.addsWaiting > 0 -> CardState(tx("adds_waiting", r.addsWaiting), "off", "schedule", page)
        job.radio == null && r.sourceEmpty -> CardState(tx("pill_source_empty"), "warn", "info")
        else -> when (FreshnessServer.stateOf(env, job)) {
            Freshness.State.CURRENT -> CardState(tx("pill_ok"), "ok", "done")
            Freshness.State.CHANGED -> CardState(tx("pill_changed"), "", "sync")
            else -> CardState(if (System.currentTimeMillis() - job.lastRunEpoch < 60_000) tx("pill_just_ran") else tx("pill_last_run", ago(job.lastRunEpoch)), "", "schedule")
        }
    }
}

/** The state of a multi sync: the most serious one of its syncs, and up to date when none has anything to say. */
internal fun Web.groupState(jobs: List<SyncJob>, page: String): CardState {
    val states = jobs.map { stateOf(it, it.lastReportId?.let { id -> env.store.report(id) }) }
    if (states.none { it.tone == "err" || it.tone == "warn" } && jobs.any { it.enabled && pausedOnPhone(it) != null }) return CardState(tx("ios_tell_paused"), "off", "pause", page)
    return when {
        jobs.none { it.enabled } -> CardState(tx("disabled"), "off", "block")
        jobs.none { it.enabled && it.lastReportId != null } -> CardState(tx("pill_never"), "off", "schedule")
        else -> (states.firstOrNull { it.tone == "err" } ?: states.firstOrNull { it.tone == "warn" })?.let { CardState(it.text, it.tone, it.icon, page) } ?: CardState(tx("pill_ok"), "ok", "done")
    }
}

/** A form that comes back to the list as it is now: [home], the list's address with its filters. */
internal fun cardButton(action: String, home: String, label: String, icon: String, style: String, fields: Map<String, String> = emptyMap(), confirm: String? = null): String =
    """<form method="post" action="${h(action)}"${confirm?.let { """ onsubmit="return confirm('${h(Html.js(it))}')"""" } ?: ""}>""" +
        (fields + ("home" to home)).entries.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" } +
        """<button class="$style">${PhoneLook.icon(icon)}<span>${h(label)}</span></button></form>"""

internal fun menuLink(href: String, label: String, icon: String): String = """<a href="${h(href)}">${PhoneLook.icon(icon)}<span>${h(label)}</span></a>"""

/** Where a card's button leads back to: the list, with the filters it had, at that card; null for a button elsewhere. */
internal fun homeBack(form: Map<String, String>, card: String): String? =
    form["home"]?.takeIf { it == "/" || it.startsWith("/?") && it.none { c -> c.isISOControl() } }?.let { "$it#$card" }

/** [job]'s face; [home]: the list's address, for the buttons to come back to. */
internal fun Web.jobFace(job: SyncJob, home: String, progressHtml: String?, routeText: String, marksHtml: String, moreHtml: String): CardFace {
    val r = job.lastReportId?.let { env.store.report(it) }
    val running = progressHtml != null
    val page = "/syncs/${q(job.id)}"
    val figures = if (r == null || !r.ok || running) "" else figures(
        listOf(
            Figure(if (r.added > 0) "+${r.added}" else "0", tx("stat_added"), if (r.added > 0) "plus" else ""), Figure(if (r.removed > 0) "−${r.removed}" else "0", tx("stat_removed"), if (r.removed > 0) "minus" else ""),
            Figure("${r.unmatched.size}", tx("stat_not_found"), if (r.unmatched.isNotEmpty()) "bad" else "", if (r.hasReview()) "$page/review/${q(r.id)}" else null), Figure("${r.inTarget}", tx("stat_in_playlist"), ""),
        ),
    )
    val fix = r?.let { it.unmatchedTracks.size + it.reviewTracks.size } ?: 0
    val more = StringBuilder()
    val paused = if (running) null else pausedOnPhone(job)
    if (paused != null) more.append("""<p>${pausedSaid(paused)}</p>""")
    else if (r?.error != null && !running) more.append("""<p class="${if (r.netError != null) "net" else if (job.enabled) "err" else "muted"}">${h(r.error)}</p>""")
    more.append(moreHtml)
    // Off, it asks for nothing: where its songs to fix were asked for, the way to turn it on.
    if (!job.enabled && !running && home.isNotEmpty()) more.append(cardButton("$page/toggle", home, tx("bell_turn_on"), "play", "secondary fix"))
    else if (job.enabled && fix > 0 && r != null) more.append("""<a class="button secondary fix" href="$page/review/${q(r.id)}">${PhoneLook.icon("tools")}<span>${h(
        (r.unmatchedTracks.size - r.refusedTracks.size).let { n -> if (n > 0 && r.reviewTracks.isNotEmpty() && r.refusedTracks.isEmpty()) tx("review_summary", n, r.reviewTracks.size) else tx("review_now", fix) },
    )}</span></a>""")
    val timing = job.scheduledOn?.takeIf { !job.enabled }?.let { tx("job_scheduled_on", it) } ?: if (job.radio != null) timingSaid(job.radio!!) else timingSaid(job)
    val state = stateOf(job, r)
    val src = label(job.source.provider); val dst = label(job.target.provider)
    val next = Runner.nextRun(env.store.data, job)?.takeIf { job.enabled && it > System.currentTimeMillis() && job.radio == null }
    return CardFace(
        href = page, title = job.name.ifBlank { job.source.playlistName }, marksHtml = marksHtml, route = routeText,
        routeShort = if (job.radio != null) routeText else "$src → $dst" + if (job.linkedJobId != null) " · " + tx("editor_bidirectional") else "",
        from = job.via ?: job.source.provider, to = listOf(job.target.provider),
        state = state, stateHtml = progressHtml, change = if (running || r == null || r.partial) null else (r.added to r.removed).takeIf { it.first > 0 || it.second > 0 },
        cover = r?.coverage, percent = SyncState.running.value[job.id]?.percent,
        figuresHtml = figures, history = env.store.data.reports.filter { it.jobId == job.id && !it.partial }.sortedBy { it.startedEpoch }.takeLast(10), moreHtml = more.toString(),
        schedule = timing + (if (job.archive) " · " + tx("job_archive_badge") else if (job.mirrorRemovals && job.linkedJobId == null) " · " + tx("editor_mirror") else "") +
            " · " + if (job.lastRunEpoch > 0) Html.date(job.lastRunEpoch) else tx("last_run_never"),
        next = next?.let { tx("tile_next_run", shortWhen(it)) },
        firstHtml = if (running || home.isEmpty()) "" else cardButton("$page/preview", home, tx("preview"), "eye", "secondary pv"),
        runHtml = if (running) cardButton("$page/stop", home, tx("sync_stop"), "stop", "secondary rn") else cardButton("$page/run", home, tx(if (paused != null) "ios_go_on" else "run_now"), "play", "rn"),
        running = running,
        menuHtml = if (running || home.isEmpty()) "" else jobMenu(job, home),
    )
}

/** The app's card menu, in its order: what a sync on this server can do. */
private fun Web.jobMenu(job: SyncJob, home: String): String {
    val page = "/syncs/${q(job.id)}"
    fun post(what: String, label: String, icon: String, style: String = "", confirm: String? = null) = cardButton("$page/$what", home, label, icon, style, confirm = confirm)
    return listOfNotNull(
        menuLink(home + (if (home == "/") "?" else "&") + "select=1&pick=" + q(job.id), tx("files_select"), "done"),
        """<div class="only-small">${post("run", tx("run_now"), "play")}</div>""",
        post("preview", tx("preview"), "eye"),
        menuLink("$page/edit", tx("edit"), "edit"),
        menuLink("$page/matches", tx("match_view_menu"), "swap").takeIf { job.radio == null },
        if (job.enabled) post("toggle", tx("sync_menu_disable"), "pause") else post("toggle", tx("sync_menu_enable"), "play"),
        post("favorite", tx(if (job.favorite) "sync_menu_unfavorite" else "sync_menu_favorite"), "star"),
        menuLink("$page/style", tx("job_style"), "palette"),
        menuLink("$page#pos", tx("sync_menu_move_to"), "numbers").takeIf { shownOrder(env.store.data).size >= 2 },
        post("delete", tx("delete"), "bin", "bad", tx("delete_confirm_title") + " " + tx("delete_confirm_text")),
    ).joinToString("")
}

internal class Figure(val value: String, val label: String, val tone: String, val href: String? = null)

/** The last run's figures as one quiet line of words, the app's RunFigures. */
internal fun figures(list: List<Figure>): String = list.joinToString("", """<p class="fg">""", "</p>") { f ->
    val words = """<b class="${f.tone}">${h(f.value)}</b> ${h(f.label)}"""
    if (f.href == null) "<span>$words</span>" else """<a href="${h(f.href)}">$words</a>"""
}

/** The last runs under a card's figures, oldest first, in the way chosen in Settings; nothing before the second. */
internal fun runHistory(runs: List<SyncReport>, style: RunHistoryStyle): String {
    if (runs.size < 2) return ""
    val failed = runs.count { !it.ok }
    val label = tp("stat_history", runs.size, runs.size, failed)
    fun moved(r: SyncReport) = r.added + r.removed
    return when (style) {
        RunHistoryStyle.BARS -> """<div class="hs"><small>${h(label)}</small><span class="bars" aria-hidden="true">${(0 until 10).joinToString("") { i -> runs.getOrNull(i).let { r -> if (r == null) "<i></i>" else if (r.ok) """<i class="on"></i>""" else """<i class="no"></i>""" } }}</span></div>"""
        RunHistoryStyle.CHART -> {
            val most = runs.maxOf(::moved).coerceAtLeast(1)
            val add = runs.filter { it.ok }.sumOf { it.added }; val gone = runs.filter { it.ok }.sumOf { it.removed }
            val sums = listOfNotNull("+$add".takeIf { add > 0 }, "−$gone".takeIf { gone > 0 }).joinToString(" ")
            """<div class="hs line"><span class="chart" aria-hidden="true">${runs.joinToString("") { r -> """<i class="${if (!r.ok) "no" else if (moved(r) == 0) "same" else "on"}" style="height:${if (!r.ok) 22 else if (moved(r) == 0) 3 else 6 + 16 * moved(r) / most}px"></i>""" }}</span><small>${h(if (sums.isEmpty()) label else "$sums · $label")}</small></div>"""
        }
        RunHistoryStyle.DOTS -> """<div class="hs line"><span class="dots" aria-hidden="true">${runs.joinToString("") { r -> if (!r.ok) """<i class="no">!</i>""" else if (moved(r) > 0) """<i class="on">+</i>""" else "<i>–</i>" }}</span><small>${h(label)}</small></div>"""
        RunHistoryStyle.TEXT -> {
            val changed = runs.count { it.ok && moved(it) > 0 }
            """<div class="hs"><small>${h(tx("run_history_text", changed, runs.size - changed - failed, failed))}</small></div>"""
        }
    }
}

/** The sync's record: where its songs start on the label, where they go on the corner, round it what the destination holds. */
private fun Web.disc(f: CardFace, badge: String): String {
    val share = (f.percent?.div(100.0) ?: f.cover?.fraction?.toDouble())?.coerceIn(0.0, 1.0)
    // 48 ticks round the edge: at rest the share is a meter, not a run's progress.
    val ticks = Math.round((share ?: 1.0) * 48).toInt()
    val dash = if (f.running) "${ticks * 2} 96" else "1.2 0.8 ".repeat(ticks).trim() + " 0 ${(96 - ticks * 2).coerceAtLeast(1)}"
    val ring = """<svg class="ring" viewBox="0 0 36 36" aria-hidden="true"><circle cx="18" cy="18" r="16.6"/>${if (ticks == 0) "" else """<circle class="v" cx="18" cy="18" r="16.6" pathLength="96" stroke-dasharray="$dash" transform="rotate(-90 18 18)"/>"""}</svg>"""
    return """<span class="rec">$ring${logo(f.from, 22)}<span class="to">${f.to.take(3).joinToString("") { logo(it, 18) }}</span>$badge</span>"""
}

/** A card of the list: a wide window's own inside ([wideHtml]), or none where [face] is everybody's, and [face]. */
internal fun syncCard(id: String, color: String?, view: CardView, tick: String, wideHtml: String, face: String): String =
    """<div class="card sy ${if (view.tiles) "tl" else view.size.key}${if (view.everywhere) " all" else ""}${if (tick.isEmpty()) "" else " picking"}" id="${h(id)}"${Html.jobStyle(color)}>$tick${if (wideHtml.isEmpty()) "" else """<div class="wd">$wideHtml</div>"""}$face</div>"""

/** The card's inside for a phone, and for the small cards and the tiles everywhere. The sizes are the style sheet's work ([CSS]). */
internal fun Web.cardFace(f: CardFace, view: CardView, routeHtml: String = ""): String {
    val inPlaylist = f.cover?.let { "${it.inTarget} ${tx("stat_in_playlist")}" }
    fun words(s: CardState) = if (s.href == null) """<span class="st ${s.tone}">${h(s.text)}</span>""" else """<a class="st ${s.tone}" href="${h(s.href)}">${h(s.text)}</a>"""
    val change = f.change?.let { (a, r) -> """<span class="ch"> · ${if (a > 0) """<b class="plus">+$a</b>""" else ""}${if (a > 0 && r > 0) " " else ""}${if (r > 0) """<b class="minus">−$r</b>""" else ""}</span>""" }.orEmpty()
    val onLogos = view.badge && f.stateHtml == null
    val state = f.stateHtml?.let { """<span class="st run">$it</span>""" } ?: ((if (onLogos) "" else words(f.state)) + change)
    val badge = if (!onLogos) "" else """class="sb ${f.state.tone}" title="${h(f.state.text)}">${PhoneLook.icon(f.state.icon)}<span class="sr">${h(f.state.text)}</span>""".let { if (f.state.href == null) "<span $it</span>" else """<a href="${h(f.state.href)}" $it</a>""" }
    val menu = if (f.menuHtml.isEmpty()) "" else """<details class="mo"><summary aria-label="${th("more_actions")}: ${h(f.title)}">${PhoneLook.icon("more")}</summary><div class="menu"><b class="t">${h(f.title)}</b>${f.menuHtml}</div></details>"""
    val name = """<a class="nm" href="${f.href}">${f.marksHtml}<b>${h(f.title)}</b></a>"""
    if (view.tiles) return """<div class="cf">${disc(f, badge)}${f.runHtml}<div class="cn">$name</div><div class="ci">$state</div><small class="cs">${h(f.next.orEmpty())}</small></div>"""
    return """<div class="cf">${disc(f, badge)}<div class="cn">$name<small class="rt">${h(f.route)}</small><small class="rs">${h(f.routeShort)}</small><span class="si">$state</span></div>""" +
        (f.cover?.let { """<small class="cv">${h(if (it.holdsMore) inPlaylist!! else tx("coverage_short", it.percent))}</small>""" } ?: "") +
        (if (onLogos) "" else """<span class="mk ${f.state.tone}" title="${h(f.state.text)}">${PhoneLook.icon(f.state.icon)}</span>""") +
        (if (routeHtml.isEmpty()) "" else """<div class="ro">$routeHtml</div>""") + """<div class="ci"><span>$state</span>${f.cover?.let { """<small>${h(if (it.holdsMore) "$inPlaylist · ${tx("editor_source")} ${it.source}" else tx("coverage_matched", it.percent, it.held, it.source))}</small>""" } ?: ""}</div>""" +
        f.figuresHtml + (if (f.running || f.figuresHtml.isEmpty()) "" else runHistory(f.history, view.history)) +
        (if (f.moreHtml.isEmpty()) "" else """<div class="ex">${f.moreHtml}</div>""") +
        """<small class="cs">${PhoneLook.icon("schedule")}<span>${h(f.schedule)}</span></small><div class="cb">${f.firstHtml}${f.runHtml}$menu</div></div>"""
}

/** The list's own menu on a phone, as the app's: select several, and cards or tiles. */
internal fun Web.listMenu(home: String): String {
    val tiles = cardView(env).tiles
    return menuLink(home + (if (home == "/") "?" else "&") + "select=1", tx("bulk_select_syncs"), "done") +
        cardButton("/settings", home, tx(if (tiles) "syncs_view_cards" else "syncs_view_tiles"), if (tiles) "rows" else "grid", "", mapOf("action" to "view", "tiles" to if (tiles) "off" else "on"))
}

/** Settings › Card style: the app's card of choices. */
internal fun Web.cardStyleCard(): String {
    val v = cardView(env)
    fun <T> radios(name: String, list: List<Pair<T, String>>, now: T, key: (T) -> String) = list.joinToString("") { (k, l) -> """<label class="check"><input type="radio" name="$name" value="${key(k)}"${if (k == now) " checked" else ""}> ${h(l)}</label>""" }
    return """<form method="post" action="/settings" class="card" id="cards"><input type="hidden" name="action" value="cards"><h3>${th("settings_card_style")}</h3>
<label>${th("settings_status_place")}</label>${radios("place", listOf(FOOTER to tx("status_place_footer"), BADGE to tx("status_place_badge")), if (v.badge) BADGE else FOOTER) { it }}<p class="muted">${th("status_place_note")}</p>
<label>${th("settings_card_size")}</label>${radios("size", CardSize.entries.map { it to it.label }, v.size) { it.key }}<p class="muted">${th("card_size_landscape")}</p>
<label class="check"><input type="checkbox" name="tiles"${if (v.tiles) " checked" else ""}> ${th("settings_minimal_view")} <span class="muted">(${th("settings_minimal_view_summary")})</span></label>
<label>${th("settings_run_history")}</label>${radios("history", RunHistoryStyle.entries.map { it to it.label }, v.history) { it.key }}<p class="muted">${th("run_history_note")}</p>
<p><button>${th("web_lidarr_save")}</button></p></form>"""
}

/** POST /settings, action "cards" (the whole card) or "view" (the list's own switch between cards and tiles). */
internal fun Web.saveCardStyle(r: Web.Req) {
    if (r.form["action"] == "view") {
        env.store.updateSettings { it.copy(minimalSyncs = r.form["tiles"] == "on") }
        return redirect(r.ex, homeBack(r.form, "syncs") ?: "/")
    }
    env.store.updateSettings {
        it.copy(cardSize = CardSize.of(r.form["size"] ?: it.cardSize).key, minimalSyncs = r.form["tiles"] == "on", cardStatusPlace = r.form["place"]?.takeIf { p -> p == BADGE || p == FOOTER } ?: it.cardStatusPlace, runHistoryStyle = RunHistoryStyle.of(r.form["history"] ?: it.runHistoryStyle).key)
    }
    redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#cards")
}

/** The cards' own style sheet: "§§" is the <html> of any style, as in [LookCss]. */
internal object SyncCardsCss {
    /** One card. On a wide window it shows only where the list is small cards or tiles ("all"). */
    private const val FACE = """
.cf{display:none}.all>.cf{display:grid}
.cf{--d:52px;align-items:center;gap:0 12px}
.cf small{font-size:13px;color:var(--ink-3)}
.cf .mi{width:20px;height:20px;flex:none}
.cf form{margin:0}
.rec{grid-area:d;position:relative;flex:none;width:var(--d);height:var(--d);margin:0 4px 4px 0;border-radius:50%;display:flex;align-items:center;justify-content:center;background:radial-gradient(circle,transparent 0 41%,var(--line) 41.5% 42.5%,transparent 43% 46%,var(--line) 46.5% 47.5%,transparent 48% 51%,var(--line) 51.5% 52.5%,transparent 53% 56%,var(--line) 56.5% 57.5%,transparent 58%)}
.rec>.logo{--s:calc(var(--d)*.42)!important}
.sb{position:absolute;z-index:1;top:-5px;right:-5px;display:flex;align-items:center;justify-content:center;width:20px;height:20px;border-radius:50%;background:var(--ink-2);color:var(--surface);box-shadow:0 0 0 2px var(--surface)}.cf .sb .mi{width:12px;height:12px}.sb.warn{background:var(--link)}.sb.err{background:var(--err);color:var(--err-ink,#fff)}.sb.off{background:var(--ink-3)}
.rec>.to{position:absolute;right:-4px;bottom:-4px;display:flex}.rec>.to .logo{--s:calc(var(--d)*.34)!important;box-shadow:0 0 0 2px var(--surface)}.rec>.to .logo+.logo{margin-left:calc(var(--d)*-.14)}
.ring{position:absolute;top:0;left:0;width:100%;height:100%}.ring circle{fill:none;stroke:var(--line);stroke-width:2}.ring .v{stroke:var(--a,var(--ink))}
.cn{grid-area:n;min-width:0;display:flex;flex-direction:column}
.cn .nm{color:var(--ink);text-decoration:none;font-weight:600;font-size:16px;line-height:1.35;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.cn small{overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.cn .rs,.cn .si,.cv{display:none}.cv{grid-area:v;white-space:nowrap}
.mk{grid-area:s;justify-self:end;display:flex;color:var(--i,var(--ink))}
.st{color:var(--i,var(--ink));font-weight:600;font-size:14px;text-decoration:none}.st.off,.mk.off{color:var(--ink-3)}.st.warn,.mk.warn{color:var(--link)}.st.err,.mk.err{color:var(--err)}
.st.run{font-weight:500}.st.run progress{width:100%}
.ch{font-size:14px;color:var(--ink-3)}.cf .plus{color:var(--i,var(--ink))}.cf .minus{color:var(--link)}.cf .bad{color:var(--err)}
.ci{grid-area:i;display:flex;flex-wrap:wrap;align-items:baseline;justify-content:space-between;gap:4px 12px;margin-top:8px;min-width:0}.ci>span:first-child{min-width:0}
.ro{grid-area:o;margin-top:10px}.ro:empty{display:none}
.fg{grid-area:f;display:flex;flex-wrap:wrap;gap:2px 12px;margin:10px 0 0;font-size:13px;color:var(--ink-3)}.fg a{color:inherit;text-decoration:none}.fg b{font-size:15px;color:var(--ink-2);font-variant-numeric:tabular-nums}
.hs{display:flex;flex-direction:column;gap:6px;margin-top:12px}.cf>.hs{grid-area:h}.hs.line{flex-direction:row;align-items:center;gap:8px}.hs small{font-size:13px;color:var(--ink-3)}
.hs i{display:block;font-style:normal;background:var(--surface-2)}.hs .on{background:var(--a,var(--ink-2))}.hs .no{background:var(--err);color:var(--err-ink,#fff)}
.bars{display:flex;gap:4px;max-width:420px}.bars i{flex:1;height:14px;border-radius:4px}
.chart{display:flex;align-items:flex-end;gap:4px;height:22px}.chart i{width:12px;border-radius:3px}.chart .same{background:var(--a,var(--ink-2));opacity:.4}
.dots{display:flex;gap:4px}.dots i{width:18px;height:18px;border-radius:50%;box-shadow:inset 0 0 0 1.5px var(--ink-3);background:none;font-size:11px;font-weight:700;line-height:18px;text-align:center}.dots .on{background:var(--a,var(--ink-2));color:var(--surface);box-shadow:none}.dots .no{background:var(--err);box-shadow:none}
.ex{grid-area:x;margin-top:10px;font-size:14px}.ex>p{margin:0 0 6px}.ex .fix .mi{width:18px;height:18px}.ex .fix{display:flex;align-items:center;justify-content:center;gap:8px;width:100%;box-sizing:border-box}
.cs{grid-area:c;display:flex;align-items:center;gap:6px;min-width:0;margin-top:12px}.cs .mi{width:16px;height:16px}.cs>span{overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.cb{grid-area:b;display:flex;align-items:center;justify-content:flex-end;gap:8px;margin-top:12px}
.cb button,.cb .pv,.cf>form button{display:flex;align-items:center;justify-content:center;gap:6px}.cb .mi{width:18px;height:18px}
.mo{position:relative;margin:0}.mo>summary{list-style:none;display:flex;align-items:center;justify-content:center;width:40px;height:44px;cursor:pointer;color:var(--ink-2)}.mo>summary::-webkit-details-marker{display:none}.mo>summary .mi{width:24px;height:24px}
.mo[open]>summary::before{content:"";position:fixed;z-index:59;top:0;right:0;bottom:0;left:0;cursor:default}
.menu{text-align:start;position:absolute;z-index:60;right:0;top:100%;min-width:230px;padding:8px 0;border-radius:var(--card-r);background:var(--surface);box-shadow:var(--pop-sh)}.menu>.t{display:none}
.menu a,.menu button{display:flex!important;align-items:center;justify-content:flex-start!important;gap:14px;width:100%;min-height:44px;box-sizing:border-box;margin:0;padding:8px 18px;border:0;border-radius:0;background:none!important;box-shadow:none!important;color:var(--ink)!important;font:inherit;font-size:15px;font-weight:500;text-align:start;text-decoration:none;cursor:pointer}.menu a:hover,.menu button:hover{background:var(--surface-2)!important}
.menu .mi{width:20px!important;height:20px!important;color:var(--ink-2)}.menu .bad{color:var(--err)!important}.menu .bad .mi{color:inherit}.only-small{display:none}
.large .ci .ch{display:none}.large>.cf{grid-template:"d n s" "o o o" "i i i" "f f f" "h h h" "x x x" "c c c" "b b b"/auto minmax(0,1fr) auto}
.medium>.cf{grid-template:"d n s s" "o o o o" "i i i i" "x x x x" "c c b b"/auto minmax(0,1fr) auto auto}.medium .cf>.fg,.medium .cf>.hs,.medium .pv{display:none}.medium .cs{margin-top:8px}.medium .cb{margin-top:8px;gap:4px}
.medium .cf .rn,.tl .cf .rn{width:44px;height:44px;padding:0;border-radius:50%;background:var(--surface-2);color:var(--i,var(--ink));box-shadow:none}.medium .rn span,.tl .rn span{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0)}

SMALL_HERE
.tiles{display:grid;grid-template-columns:repeat(auto-fill,minmax(210px,1fr));gap:12px;margin-bottom:12px}.tiles>.card.wide{grid-column:1/-1}
.tl>.cf{--d:36px;grid-template:"d r" "n n" "i i" "c c"/minmax(0,1fr) auto}.tl .cf>form{grid-area:r}.tl .cn{margin-top:8px}.tl .cn .nm{white-space:normal;font-size:15px;height:2.7em;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2}
.tl .ci{display:block;margin-top:8px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}.tl .st,.tl .ch{font-size:13px}.tl .cs{margin-top:4px;min-height:20px}.tl .run{display:block;white-space:normal}
.card.picking{display:grid;grid-template-columns:auto minmax(0,1fr)}.picking>input{align-self:start;margin-top:14px}.picking>.wd,.picking>.cf{grid-column:2}
.act{width:40px;text-align:end}.act .mo>summary{margin-inline-start:auto}.badge.warn{color:var(--link)}
"""

    private const val SMALL_RULES = """
§S>.cf{--d:40px;gap:0 8px;grid-template:"d n v s b"/auto minmax(0,1fr) auto auto auto}§S .cf .cv{font-size:11px}§S .mo{margin-inline-end:-8px}§S .mo>summary{width:36px}§S>.cf>.ro,§S>.cf>.ci,§S>.cf>.fg,§S>.cf>.hs,§S>.cf>.ex,§S>.cf>.cs,§S .cb>form,§S .cb>.pv{display:none}
§S .rt{display:none}§S .rs{display:block}§S .si{display:block;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}§S .si .st,§S .si .ch{font-size:13px}§S .cv{display:block}§S .cb{margin:0}§S .only-small{display:block}§S .cn .nm{font-size:15px}§S .run progress{display:none}
"""

    private fun small(who: String) = SMALL_RULES.replace("§S", who).trim()

    val css: String get() = "\n/* the syncs' cards */" + FACE.replace("SMALL_HERE", small(".small")) +
        // The decoration a wide card wears at its end (a record, a lamp) is this card's own disc.
        "html[data-style] .card.all[id]::after{display:none}html[data-style] .card.all[id]{padding:14px 16px}html[data-style=satin] .card.all[id][style*=\"--ja\"]{padding-left:28px}html[data-style=walnut] .card.all[id]{padding-left:24px;padding-right:24px}\n"

    /** On a phone every card is this one; on its side, with little height, a large or a medium one is drawn small. */
    const val PHONE = """
§§ .sy>.wd{display:none}§§ .sy>.cf{display:grid}§§ .tiles{grid-template-columns:repeat(auto-fill,minmax(160px,1fr))}
§§ .sy .mk .mi{width:20px;height:20px}§§ .sy .sb .mi{width:12px;height:12px}§§ .sy .cs .mi{width:16px;height:16px}§§ .sy .cb .mi,§§ .sy .ex .mi,§§ .sy .rn .mi{width:18px;height:18px}§§ .lines td.act{margin-inline-start:auto;margin-block:-10px}§§ .lm{display:block;order:6;margin:0 -12px 0 0}§§ .mo .menu{position:fixed;top:auto;right:0;bottom:0;left:0;max-width:640px;max-height:85vh;margin:0 auto;overflow:auto;border-radius:28px 28px 0 0;padding:36px 0 calc(16px + env(safe-area-inset-bottom))}§§ .menu>.t{display:block;padding:0 18px 8px;font-size:18px}
§§ .mo .menu::before{content:"";position:absolute;top:16px;left:50%;width:32px;height:4px;margin-left:-16px;border-radius:2px;background:var(--ink-3)}§§ .mo[open]>summary::before{background:rgba(0,0,0,.5)}
"""
    val side: String get() = small("§§ .sy:not(.tl)")
}
