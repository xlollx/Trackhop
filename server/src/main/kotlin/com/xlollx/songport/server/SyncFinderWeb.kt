package com.xlollx.songport.server

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedProvider
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.Freshness
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.SyncFilter
import com.xlollx.songport.sync.SyncSummary
import com.xlollx.songport.sync.SyncState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** From this many cards on, the chips of the statuses and of the services too: the app's number (SyncFinder.kt). */
private const val FIND_MIN_SYNCS = 5

/** The syncs a card stands for: a multi sync's card, all its services' syncs; any other, itself. */
internal fun standsFor(d: StoreData): (SyncJob) -> List<SyncJob> {
    val anchors = Nway.anchors(d)
    if (anchors.isEmpty()) return { listOf(it) }
    val byGroup = anchors.values.associate { g -> g.id to Nway.jobsOf(d, g.id) }
    return { j -> anchors[j.id]?.let { byGroup[it.id] } ?: listOf(j) }
}

private fun list(s: String?): Set<String> = s.orEmpty().split(',').filter { it.isNotBlank() }.toSet()

/** The home page's filter, from its address: ?q=words&fav=1&status=error,needs_fix&on=spotify&label=id,id&tag=key:value,key. */
internal fun homeFilter(query: Map<String, String>): SyncFilter {
    val tags = LinkedHashMap<String, Set<String>>()
    query["tag"].orEmpty().split(',').mapNotNull { Labels.parseTag(it) }.forEach { (k, v) -> tags[k] = tags[k].orEmpty() + listOfNotNull(v) }
    return SyncFilter(
        query = query["q"].orEmpty(), favorite = query["fav"] == "1",
        statuses = list(query["status"]).mapNotNull { s -> SyncFilter.Status.entries.firstOrNull { it.name.equals(s, ignoreCase = true) } }.toSet(),
        services = list(query["on"]),
        labels = list(query["label"]), tags = tags,
        // The crowded-schedule card's "Show them": those syncs only.
        ids = list(query["ids"]),
    )
}

/** [f] as the names and values of the page's address, those that say something; [words]: with what is typed in the search. */
private fun parts(f: SyncFilter, words: Boolean = true): List<Pair<String, String>> = listOf(
    "q" to if (words) f.query.trim() else "",
    "fav" to if (f.favorite) "1" else "",
    "status" to f.statuses.joinToString(",") { it.name.lowercase() },
    "on" to f.services.joinToString(","),
    "label" to f.labels.joinToString(","),
    "tag" to f.tags.flatMap { (k, vs) -> if (vs.isEmpty()) listOf(k) else vs.map { "$k:$it" } }.joinToString(","),
    "ids" to f.ids.joinToString(","),
).filter { it.second.isNotEmpty() }

internal fun homeLink(f: SyncFilter): String = parts(f).let { p ->
    if (p.isEmpty()) "/" else "/?" + p.joinToString("&") { (k, v) -> "$k=" + java.net.URLEncoder.encode(v, Charsets.UTF_8) }
}

/** The app's icon of a status, and its word. */
private fun face(s: SyncFilter.Status) = when (s) {
    SyncFilter.Status.UP_TO_DATE -> "done" to "filter_up_to_date"
    SyncFilter.Status.ERROR -> "warning" to "filter_errors"
    SyncFilter.Status.NEEDS_FIX -> "tools" to "filter_needs_fix"
    SyncFilter.Status.RUNNING -> "sync" to "filter_running"
    SyncFilter.Status.NEVER_RUN -> "schedule" to "filter_never_run"
    SyncFilter.Status.DISABLED -> "block" to "filter_disabled"
}

/**
 * The search field and the chips; nothing until there is something to find or filter by. [jobs]: a card each. The chips
 * in the app's order: all, the favourites, the statuses with how many each holds, the services, the labels, the tags.
 */
internal fun Web.finder(jobs: List<SyncJob>, standsFor: (SyncJob) -> List<SyncJob>, running: Set<String>, f: SyncFilter): String {
    val labels = env.store.data.settings.labels
    /** [mark]: what stands before the words, the phone's icons among them; [aria]: the words of a chip that shows none. */
    fun chip(text: String, on: Boolean, to: SyncFilter, mark: String = "", aria: String? = null) =
        """<a class="chip${if (on) " on" else ""}" href="${h(homeLink(to))}"${if (on) " aria-current=\"true\"" else ""}${aria?.let { """ aria-label="${h(it)}" title="${h(it)}"""" } ?: ""}>$mark${h(text)}</a>"""
    fun icon(name: String, on: Boolean) = """<span class="ph">${PhoneLook.icon(if (on) "check" else name)}</span>"""
    fun dot(color: String) = """<span class="chip-dot" style="background:${h(Html.JOB_COLORS[color]?.first ?: Html.customColor(color) ?: "#8a867f")}"></span>"""
    val many = jobs.size >= FIND_MIN_SYNCS || f.ids.isNotEmpty()
    val chips = StringBuilder()
    if (many) chips.append(chip("${tx("filter_all")} · ${jobs.size}", !f.isActive, SyncFilter(), if (f.isActive) "" else icon("check", true)))
    if (jobs.any { it.favorite }) chips.append(chip("★ ${tx("filter_favorites")}", f.favorite, f.toggleFavorite()))
    if (many || f.statuses.isNotEmpty()) {
        // A status no sync is in shows only while chosen.
        val counts = SyncFilter.counts(jobs, countedRuns(), running, standsFor)
        SyncFilter.Status.entries.forEach { s ->
            val n = counts[s] ?: 0
            val (icon, word) = face(s)
            if (n > 0 || s in f.statuses) chips.append(chip("${tx(word)} · $n", s in f.statuses, f.toggle(s), icon(icon, s in f.statuses)))
        }
        // Those iOS stopped, on the iPhone only: their cards by name, as no status of the app's says it.
        val paused = pausedCards(jobs, standsFor)
        if (paused.isNotEmpty()) (f.ids == paused).let { on -> chips.append(chip("${tx("sync_paused")} · ${paused.size}", on, f.copy(ids = if (on) emptySet() else paused), icon("pause", on))) }
    }
    if (many || f.services.isNotEmpty()) {
        // A multi sync's own list is not a service to filter by: only where a shared playlist's sync is a card.
        val own = jobs.filter { standsFor(it).size > 1 }.flatMap(standsFor).mapTo(HashSet()) { it.id }
        val services = SyncFilter.servicesInUse(jobs, standsFor).filter { id ->
            id != SharedProvider.ID || jobs.any { it.id !in own && (it.source.provider == id || it.target.provider == id) }
        }
        if (services.size > 1) services.forEach { id -> chips.append(chip(label(id), id in f.services, f.toggleService(id), logo(id, 18))) }
    }
    // A label with a name, worn by a sync: one chip each. A ready colour nobody named is a dot.
    Labels.inUse(jobs).mapNotNull { Labels.find(labels, it) }.forEach { l ->
        if (l.name.isNotBlank()) chips.append(chip(l.name, l.id in f.labels, f.toggleLabel(l.id), dot(l.color)))
        else if (many || l.id in f.labels) chips.append(chip("", l.id in f.labels, f.toggleLabel(l.id), dot(l.color), tx("filter_color", colourSaid(l.color))))
    }
    // A tag key alone is one chip; with values, one per value.
    Labels.keysInUse(jobs).forEach { k ->
        val on = f.tags.keys.firstOrNull { Labels.fold(it) == Labels.fold(k) }
        val values = Labels.valuesInUse(jobs, k)
        if (values.isEmpty()) chips.append(chip(k, on != null, f.toggleTag(on ?: k)))
        values.forEach { v ->
            val chosen = on?.let { f.tags[it] }.orEmpty().firstOrNull { Labels.fold(it) == Labels.fold(v) }
            chips.append(chip("$k: $v", chosen != null, f.toggleTag(on ?: k, chosen ?: v)))
        }
    }
    if (!many && chips.isEmpty() && !f.isActive) return ""
    val kept = parts(f, words = false).joinToString("") { (n, v) -> """<input type="hidden" name="$n" value="${h(v)}">""" }
    return """<form method="get" action="/" class="finder${if (f.query.isNotBlank()) " on" else ""}" id="find" role="search">$kept<input type="search" name="q" value="${h(f.query)}" placeholder="${th("web_find_a_sync_genre_metal_for")}" aria-label="${th("syncs_find_hint")}"> <button class="secondary">${th("sonic_find")}</button>${if (f.isActive) """ <a href="/">${th("transfer_select_none")}</a>""" else ""}</form>""" +
        (if (chips.isNotEmpty()) """<p class="chips slide">$chips</p>""" else "")
}

/**
 * On a phone, the line over the list, as the app's: how the syncs stand, the most pressing thing first, and when the
 * next one runs. Where there is something to show for it, a tap puts that filter on, and takes it off again.
 */
internal fun Web.statusLine(jobs: List<SyncJob>, standsFor: (SyncJob) -> List<SyncJob>, running: Set<String>, f: SyncFilter, lastRun: Long): String {
    val d = env.store.data
    val tally = SyncState.tally(running, SyncState.paused.value, SyncState.parked.value, SyncState.stopping.value)
    val changed = jobs.any { it.enabled && FreshnessServer.stateOf(env, it) == Freshness.State.CHANGED }
    val s = SyncSummary.of(jobs, countedRuns(), tally, running, changed, standsFor)
    val busy = s.kind == SyncSummary.Kind.RUNNING || s.kind == SyncSummary.Kind.RUNNING_PAUSED || s.kind == SyncSummary.Kind.PAUSED
    val paused = if (busy) emptySet() else pausedCards(jobs, standsFor)
    val pausedOnly = paused.isNotEmpty() && s.kind != SyncSummary.Kind.ATTENTION
    val icon = if (pausedOnly) "pause" else when (s.kind) {
        SyncSummary.Kind.RUNNING, SyncSummary.Kind.RUNNING_PAUSED, SyncSummary.Kind.PAUSED -> "sync"
        SyncSummary.Kind.ATTENTION -> "warning"
        SyncSummary.Kind.ALL_OK -> "done"
        SyncSummary.Kind.IDLE -> "schedule"
    }
    val main = if (pausedOnly) tp("status_paused", paused.size, paused.size) else when (s.kind) {
        SyncSummary.Kind.RUNNING -> tp("status_running", s.first, s.first)
        SyncSummary.Kind.RUNNING_PAUSED -> tp("status_running", s.first, s.first) + " · " + tp("status_paused", s.second, s.second)
        SyncSummary.Kind.PAUSED -> tp("status_paused", s.first, s.first)
        SyncSummary.Kind.ATTENTION -> listOfNotNull(
            s.first.takeIf { it > 0 }?.let { tp("status_failed", it, it) }, s.second.takeIf { it > 0 }?.let { tp("status_to_fix", it, it) },
            paused.size.takeIf { it > 0 }?.let { tp("status_paused", it, it) },
        ).joinToString(" · ")
        SyncSummary.Kind.ALL_OK, SyncSummary.Kind.IDLE -> tp("status_syncs", jobs.size, jobs.size)
    }
    val settled = !pausedOnly && (s.kind == SyncSummary.Kind.ALL_OK || s.kind == SyncSummary.Kind.IDLE)
    val now = System.currentTimeMillis()
    val next = if (!settled) null else d.syncs.filter { it.enabled && it.id !in running }.mapNotNull { DailyResume.nextRun(d, it, now) }.filter { it > now }.minOrNull()
    val then = when { !settled -> null; next != null -> tx("status_next_run", shortWhen(next)); lastRun > 0 -> tx("status_last", shortWhen(lastRun)); else -> null }
    // What the line names is what it shows: with paused ones among them, the cards one by one.
    val show = if (paused.isEmpty()) SyncFilter(statuses = s.filter)
        else SyncFilter(ids = paused + (if (s.filter.isEmpty()) emptyList() else SyncFilter(statuses = s.filter).select(jobs, countedRuns(), running, standsFor = standsFor)).map { it.id })
    val shown = show.isActive && f == show
    val words = """${PhoneLook.icon(icon)}<span><b>${h(main)}</b>${then?.let { " · " + h(it) } ?: ""}</span>"""
    val face = "stand" + if (s.kind == SyncSummary.Kind.ATTENTION && s.first > 0) " bad" else if (s.kind == SyncSummary.Kind.ATTENTION) " fix" else if (s.kind == SyncSummary.Kind.ALL_OK && !pausedOnly) " good" else ""
    return if (!show.isActive) """<p class="ph $face">$words</p>"""
        else """<a class="ph $face" href="${h(if (shown) "/" else homeLink(show))}" title="${th(if (shown) "filter_clear" else "crowd_show")}"${if (shown) " aria-current=\"true\"" else ""}>$words<i aria-hidden="true">›</i></a>"""
}

/** A moment as short as it can be said: today its time alone, any other day its date. */
internal fun shortWhen(epoch: Long): String {
    val at = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())
    val style = if (at.toLocalDate() == LocalDate.now()) DateTimeFormatter.ofPattern("HH:mm") else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    return at.format(style.withLocale(Language.locale))
}
