package com.xlollx.songport.server

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.providers.roleOf
import com.xlollx.songport.providers.serviceRole
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.shared.KeptOut
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayChanges
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.NwayForm
import com.xlollx.songport.shared.NwayHistory
import com.xlollx.songport.shared.NwayKind
import com.xlollx.songport.shared.NwayPlaces
import com.xlollx.songport.shared.NwayRun
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.toConfirm
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.Signature
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.Timing

/**
 * Multi syncs on Desktop and Docker (the app's, shared/Nway): one playlist on several services,
 * copied from one or all kept equal ([NwayForm], in the app's own words). The same groups as the app's, made and
 * changed with the engine's own [NwayEdit] and run as one batch in [Nway.order] (Runner.startGroup):
 * the home page's card, the group's page under /multi/<id>, its forms, and the lists of what its last
 * run added and removed, song by song ([NwayChanges]). Plain forms, no JavaScript needed.
 */

/** What a playlist of a multi sync does, after its service, as the app says it ("keeps your additions"). */
internal fun Web.wayName(m: NwayEdit.Mode): String = env.text(when (m) {
    NwayEdit.Mode.EXACT -> "nway_way_exact"
    NwayEdit.Mode.KEEP -> "nway_way_keep"
    NwayEdit.Mode.TWO_WAY -> "nway_way_equal"
})

/** The arrow of a multi sync that goes one way, or of one whose playlists update each other: a picture of the words beside it. */
private fun arrow(kind: NwayKind) = if (kind == NwayKind.FROM_ONE) "→" else "⇄"

/** A multi sync in one plain line, as the app's card says it: "From Spotify to 2 playlists", "3 playlists always equal". */
internal fun Web.multiLine(members: List<Nway.Member>): String {
    val equal = members.count { it.main }
    val rest = members.size - equal
    return when (NwayKind.of(members)) {
        NwayKind.FROM_ONE -> env.plural("nway_line_from", rest, rest, members.firstOrNull()?.let { memberName(it) }.orEmpty())
        NwayKind.EQUAL -> env.plural("nway_line_equal", equal, equal)
        NwayKind.MIXED -> env.plural("nway_line_some_equal", equal, equal) + ", " + env.plural("nway_line_some_receive", rest, rest)
    }
}

/** A way as the API and the forms name it: exact, keep, two_way (two-way too). */
internal fun wayOf(text: String?): NwayEdit.Mode? = when (text?.trim()?.lowercase()?.replace('-', '_')) {
    "exact" -> NwayEdit.Mode.EXACT
    "keep" -> NwayEdit.Mode.KEEP
    "two_way", "twoway" -> NwayEdit.Mode.TWO_WAY
    else -> null
}

internal fun wayKey(m: NwayEdit.Mode) = m.name.lowercase()

/** What a multi sync's form or call asks for: its name, source, targets (a null playlist: a new one, named after the multi sync) and timing. */
internal data class MultiSpec(
    val name: String, val source: NwayEdit.Item, val targets: List<NwayEdit.Item>,
    val every: Int = 1440, val at: String? = null, val days: List<Int> = emptyList(), val enabled: Boolean = true,
    /** The id asked for (a phone's hand-over keeps its group's): one already here is answered as it is. */
    val id: String? = null,
    /** The songs a phone's hand-over knows as removed and still held by one of the playlists ([NwayEdit.create]). */
    val removed: List<com.xlollx.songport.model.Track> = emptyList(),
)

private val BUSY get() = tx("nway_edit_busy")

/** A multi sync of this user's by id, or null. */
internal fun Web.multiGroup(id: String): SharedGroup? = env.store.data.groups.firstOrNull { it.id == id && Nway.isGroup(it) }

/** The multi sync [job] is a part of, or null for a sync of its own. */
internal fun Web.multiOf(job: SyncJob): SharedGroup? = com.xlollx.songport.shared.SharedGroups.sharedSide(job)?.let { multiGroup(it) }

/** Asked to delete or split one sync of a multi sync by itself, which would leave the others running without it. */
internal class MultiSyncPart(message: String) : Exception(message)

/** Why [job] is not deleted or split by itself, and what to use, for the API and what goes through it (command line, MCP). */
internal fun multiPart(job: SyncJob, group: SharedGroup): String = "${tx("web_is_part_of_the_multi_sync_2", job.name, group.name, group.id)} " +
    "${tx("web_the_whole_multi_sync_delete_api", group.id)} " +
    tx("web_one_target_delete_or_patch_api", group.id)

/**
 * [pairing] of [changed], a sync that was [job], kept whole when it is one of a multi sync: its two-way
 * is not turned off by itself ([MultiSyncPart]), and a target that keeps its additions, marked by
 * removals with no other half ([Nway.keepsMine]), stays one unless the change is about just that.
 */
internal fun Web.pairing(job: SyncJob, changed: SyncJob, twoWay: Boolean?, removals: Boolean?): SyncJob {
    val group = multiOf(job) ?: return pairing(changed, twoWay, removals)
    if (twoWay == false && job.linkedJobId?.let { env.store.job(it) } != null) throw MultiSyncPart(multiPart(job, group))
    // Made two-way by itself: held to the rule as its multi sync's page is.
    if (twoWay == true && job.linkedJobId?.let { env.store.job(it) } == null) {
        val was = NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id))
        runBlocking { NwayEdit.checked(env, was.copy(targets = was.targets.map { if (it.downId == job.id) it.copy(mode = NwayEdit.Mode.TWO_WAY) else it }), was) }
    }
    val keeps = job.twoWayRemovals && job.linkedJobId == null && twoWay != true && removals != false &&
        changed.mirrorRemovals == job.mirrorRemovals && changed.archive == job.archive
    fun exact(j: SyncJob) = j.linkedJobId == null && j.mirrorRemovals && !j.twoWayRemovals && !j.archive
    // Made an exact copy by itself: the songs only that playlist has wait until the user says they may go.
    return (if (keeps) changed else pairing(changed, twoWay, removals)).let { if (exact(it) && !exact(job)) it.copy(unconfirmedExact = true) else it }
}

/** The multi syncs with no source left (its syncs deleted one by one, when that was not refused yet): in no list, they still run. */
internal fun Web.multiWithoutSource(): List<SharedGroup> = env.store.data.let { d -> d.groups.filter { Nway.isGroup(it) && Nway.anchor(d, it) == null } }

/** [group]'s playlists with its source first, as the app's page lists them. */
internal fun Web.multiMembers(group: SharedGroup): List<Nway.Member> {
    val all = Nway.members(env.store.data.jobs, group.id)
    return NwayRun.sourceFirst(all, Nway.source(group, all)?.down?.id)
}

/** A playlist of a multi sync by its service ("Spotify"), and "Liked songs" for that list. */
internal fun Web.memberName(provider: String, playlistId: String?): String =
    label(provider) + if (NwayEdit.isLiked(playlistId)) " · ${tx("liked_songs")}" else ""

internal fun Web.memberName(m: Nway.Member): String = memberName(m.playlist.provider, m.playlist.playlistId)

/** Where the multi sync's run stands now, or null when it does not run. */
internal fun Web.multiRun(group: SharedGroup, members: List<Nway.Member>): NwayRun.State? =
    NwayRun.of(members, SyncState.running.value, runner.groupBatch(group.id))

/**
 * A new multi sync from [spec], as the app's editor saves one: the new playlists made first (named
 * after the multi sync), then the group and all its syncs as one change ([NwayEdit.create]). A
 * multi sync with the asked id that is here already is answered as it is. Throws
 * IllegalArgumentException for what the caller must change.
 */
internal fun Web.createMulti(spec: MultiSpec): SharedGroup {
    spec.id?.let { id -> multiGroup(id)?.let { return it } }
    require(spec.id == null || Regex("[0-9a-f]{16}").matches(spec.id)) { tx("web_id_is_a_multi_syncs_id") }
    val name = spec.name.trim().ifEmpty { spec.source.name }.take(com.xlollx.songport.shared.Invite.MAX_NAME)
    var draft = NwayEdit.Draft(name, spec.source, spec.targets)
    when (NwayEdit.missing(draft)) {
        NwayEdit.Missing.SOURCE, NwayEdit.Missing.NEW_SOURCE -> throw IllegalArgumentException(tx("web_choose_the_source_playlist"))
        NwayEdit.Missing.TARGET -> throw IllegalArgumentException(tx("web_add_at_least_one_target"))
        NwayEdit.Missing.TWICE -> throw IllegalArgumentException(tx("nway_need_distinct"))
        null -> Unit
    }
    for (item in draft.items) {
        val p = Providers.byId(item.provider) ?: throw IllegalArgumentException(tx("web_no_service_with_the_id", item.provider))
        require(usable(p)) { tx("web_is_not_connected", p.label(env)) }
        require(item === draft.source || (p.canWrite && !p.linkOnly)) { tx("web_cannot_be_a_target", p.label(env)) }
        require(item.playlistId != null || p.canCreatePlaylists) { tx("web_cannot_create_playlists_pick_one_of", p.label(env)) }
    }
    // What each playlist can do there (the app's rule too): refused with the reason before anything is made.
    draft = runBlocking { NwayEdit.checked(env, draft) }
    // The new playlists first, each kept in the draft as soon as it exists, as the app does.
    for ((i, t) in draft.targets.withIndex()) if (t.playlistId == null) {
        val p = Providers.byId(t.provider)!!
        val description = Signature.forNew(env)
        val made = runBlocking { p.createPlaylist(env, name, description) }.also { Signature.noteCreated(env, p, it.id, description) }
        draft = draft.copy(targets = draft.targets.toMutableList().also { it[i] = t.made(made) })
    }
    val timed: (SyncJob) -> SyncJob = { j -> Timing.apply(j, spec.every, spec.at, spec.days).copy(enabled = spec.enabled) }
    val group = NwayEdit.create(env, draft, timed, id = spec.id, removed = spec.removed)
    env.log("web", "multi sync group=${group.id} created with ${draft.targets.size} targets")
    return group
}

/** [group] saved as [draft] says ([NwayEdit.applied]), as one change; refused while it runs. Throws for what the caller must change. */
internal fun Web.saveMulti(group: SharedGroup, draft: NwayEdit.Draft) {
    if (runner.isGroupRunning(group.id)) throw IllegalStateException(BUSY)
    when (NwayEdit.missing(draft)) {
        NwayEdit.Missing.TARGET -> throw IllegalArgumentException(tx("web_a_multi_sync_keeps_at_least"))
        NwayEdit.Missing.TWICE -> throw IllegalArgumentException(tx("web_this_playlist_is_already_in_the"))
        NwayEdit.Missing.SOURCE, NwayEdit.Missing.NEW_SOURCE -> throw IllegalArgumentException(tx("web_choose_the_source_playlist"))
        null -> Unit
    }
    val before = Nway.members(env.store.data.jobs, group.id)
    // Only what is new or changed is held to the rule: a group saved before keeps what it is.
    val ready = runBlocking { NwayEdit.checked(env, draft, NwayEdit.draftOf(group, before)) }
    val changes = NwayEdit.changes(group, before, ready)
    if (!env.store.commit { d -> NwayEdit.applied(d, group.id, ready) }) throw IllegalStateException(tx("web_the_change_could_not_be_saved"))
    Nway.log(env, group.id, NwayEdit.logLine(changes))
}

/**
 * A target added to [group]: [playlistId] null makes a new playlist named after the multi sync. [asked]
 * true: the user was told what an exact copy takes away, and agreed ([NwayEdit.Item.asked]).
 */
internal fun Web.addTarget(group: SharedGroup, provider: String, playlistId: String?, way: NwayEdit.Mode, asked: Boolean? = null) {
    val p = Providers.byId(provider) ?: throw IllegalArgumentException(tx("web_no_service_with_the_id", provider))
    require(usable(p) && p.canWrite && !p.linkOnly) { tx("web_cannot_be_a_target", p.label(env)) }
    val draft = NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id))
    if (playlistId != null && draft.items.any { it.provider == provider && it.playlistId == playlistId }) throw IllegalArgumentException(tx("web_this_playlist_is_already_in_the"))
    val name = if (playlistId == null) group.name else runBlocking { targetLists(p).firstOrNull { it.id == playlistId }?.name }
        ?: throw IllegalArgumentException(tx("web_has_no_playlist_of_yours_with", p.label(env), playlistId))
    val item = NwayEdit.Item(provider, playlistId, name, mode = way, owned = true, asked = asked)
    // Before a new playlist is made for it.
    runBlocking { NwayEdit.checked(env, draft.copy(targets = draft.targets + item), draft) }
    if (runner.isGroupRunning(group.id)) throw IllegalStateException(BUSY)
    val made = if (playlistId != null) item else {
        require(p.canCreatePlaylists) { tx("web_cannot_create_playlists_pick_one_of", p.label(env)) }
        val description = Signature.forNew(env)
        val pl = runBlocking { p.createPlaylist(env, group.name, description) }.also { Signature.noteCreated(env, p, it.id, description) }
        item.made(pl)
    }
    saveMulti(group, draft.copy(targets = draft.targets + made))
}

/** [group] without its target [downId] (its playlist stays as it is). */
internal fun Web.removeTarget(group: SharedGroup, downId: String) {
    val draft = NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id))
    if (draft.targets.none { it.downId == downId }) throw NoSuchElementException(tx("web_no_such_target_in_this_multi"))
    saveMulti(group, draft.copy(targets = draft.targets.filter { it.downId != downId }))
}

/** [group]'s target [downId] following [way]; [asked] as [addTarget] has it. */
internal fun Web.setWay(group: SharedGroup, downId: String, way: NwayEdit.Mode, asked: Boolean? = null) {
    val draft = NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id))
    if (draft.targets.none { it.downId == downId }) throw NoSuchElementException(tx("web_no_such_target_in_this_multi"))
    saveMulti(group, draft.copy(targets = draft.targets.map { if (it.downId == downId) it.copy(mode = way, asked = asked) else it }))
}

/** [group]'s target [downId] as its source; the old source goes on as a two-way target, as in the app. */
internal fun Web.setSource(group: SharedGroup, downId: String) {
    val draft = NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id))
    val at = draft.targets.indexOfFirst { it.downId == downId }
    if (at < 0) throw NoSuchElementException(tx("web_no_such_target_in_this_multi"))
    saveMulti(group, draft.withSource(at, env))
}

/** [group]'s target [downId] as the one all the others only copy from: the old source follows too, or leaves the multi sync where nothing can be written to it. */
internal fun Web.setCopyFrom(group: SharedGroup, downId: String) {
    if (Nway.members(env.store.data.jobs, group.id).none { it.down.id == downId }) throw NoSuchElementException(tx("web_no_such_target_in_this_multi"))
    if (runner.isGroupRunning(group.id)) throw IllegalStateException(BUSY)
    runBlocking { NwayEdit.copyFrom(env, group, downId) }
}

/** A service's own playlists a multi sync can write to (Liked songs among them where it can be read and written). */
internal suspend fun Web.targetLists(p: MusicProvider): List<Playlist> = p.libraryEntries(env, true) + p.playlists(env).filter { it.ownedByMe }

/** The services added here (and a test's own, which only tests have). */
internal fun multiConnectors(): List<MusicProvider> = (Providers.testDoubles + Providers.connectors()).distinctBy { it.id }

/** The services with a list a multi sync can write to here ([serviceRole]). */
internal fun Web.writableServices(): List<MusicProvider> = multiConnectors().filter { usable(it) && serviceRole(env, it).receives }

/** The lists of [p] that can receive: what cannot be written to is not offered (the API says why instead). */
private suspend fun Web.offeredLists(p: MusicProvider): List<Playlist> = targetLists(p).filter { roleOf(env, p, it).receives }

/** The services "Copy from one" can start from, one of whose lists is all it needs. */
private fun Web.givingServices(): List<MusicProvider> = NwayPlaces.of(env, multiConnectors().filter { usable(it) }).filter { it.gives }.map { it.provider }

/** The lists of [p] the sync can start from, a friend's among them: they are only read. */
private suspend fun Web.givingLists(p: MusicProvider): List<Playlist> = (p.libraryEntries(env, false) + p.playlists(env)).filter { roleOf(env, p, it).gives }

/** The ways a form offers for [p] before its playlist is chosen: those at least one of its lists can go. */
private fun Web.waysOf(p: MusicProvider): List<NwayEdit.Mode> = serviceRole(env, p).let { role -> NwayEdit.Mode.entries.filter { NwayEdit.whyNot(role, it) == null } }

// ------------------------------------------------------------------ the home page's card

/** The card of a multi sync with no source left ([multiWithoutSource]): what it still does, and how to end it or mend it. */
internal fun Web.multiCardWithoutSource(group: SharedGroup): String {
    val members = multiMembers(group)
    val id = q(group.id)
    val run = multiRun(group, members)
    val open = if (members.size > 1) """ <a class="button secondary" href="/multi/$id">${th("settings_open")}</a>""" else ""
    return """<div class="card err" id="multi-${h(group.id)}"><p><b>${h(group.name)}</b> · ${th("web_multi_sync_with_no_playlist_to")}</p>
<p>${if (members.isEmpty()) th("web_its_syncs_are_gone") else th("web_the_playlist_it_started_from_was", members.joinToString(", ") { h(memberName(it)) })} ${if (members.size > 1) th("web_delete_it_or_open_it_and") else th("web_delete_it_every_playlist_stays_as")}</p>
<div class="actions">${if (run != null) """<span class="muted">${th("widget_running")}</span>""" else """<a class="button danger" href="/multi/$id/delete">${th("web_delete_multi_sync")}</a>"""}$open</div></div>"""
}

/**
 * What waits for the user at [m], in the app's words, and the page where it is seen and confirmed: an
 * exact copy whose own songs nobody has let go yet, removals its last run held back, or songs of it
 * that are in doubt, until they are settled ([Nway.inDoubt]). Null for none.
 */
private fun Web.waiting(group: SharedGroup, m: Nway.Member): Pair<String, String>? {
    if (m.toConfirm && m.down.enabled) return env.text("nway_to_confirm") to confirmAt(group, m)
    val held = Nway.waitsAt(env.store.data, m) ?: return null
    val counted = listOfNotNull(m.down, m.up).filter { it.enabled }.any { j -> (j.lastReportId?.let { env.store.report(it) }?.heldBack ?: 0) > 0 }
    return env.text(if (!counted && Nway.inDoubt(env.store.data, m) > 0) "nway_to_confirm" else "pill_held_back") to "/syncs/${q(held.id)}/removals"
}

/** On the card, a line for each of [members] that waits for the user ([waiting]), with the reason its last run gave. */
private fun Web.waitingLines(group: SharedGroup, members: List<Nway.Member>): String = members.mapNotNull { m -> waiting(group, m)?.let { m to it } }.joinToString("") { (m, w) ->
    val why = Nway.waitsWhy(env.store.data, m)
        .ifEmpty { if (m.toConfirm) listOf(env.text("nway_to_confirm_note")) else emptyList() }
    """<p class="warn"><a href="${w.second}"><b>${h(w.first)}</b> · ${h(memberName(m))}: ${h(m.playlist.playlistName)}</a>${why.joinToString("") { "<br>${h(it)}" }}</p>"""
}

/** The services of [members], those that send first, with the arrow each is read with; their names for a screen reader. */
private fun Web.route(members: List<Nway.Member>): String {
    val shown = members.sortedBy { !it.main }.let { if (it.size > ROUTE_MAX) it.take(ROUTE_MAX - 1) else it }
    val left = members.size - shown.size
    return """<span class="route">""" + shown.mapIndexed { i, m ->
        // An arrow stays on the line of the logo it leads to.
        "<span>" + (if (i > 0 && (m.main || shown[i - 1].main)) """<span class="arrow" aria-hidden="true">${if (m.main) "⇄" else "→"}</span>""" else "") + logo(m.playlist.provider, 30) + "</span>"
    }.joinToString("") + (if (left > 0) """<span class="badge">+$left</span>""" else "") + "</span>"
}

private const val ROUTE_MAX = 6

/** The run state in words: "Syncing Deezer, TIDAL · 2 of 4", "Paused · 2 of 4 services", or the last run's failure, or nothing. */
private fun Web.runLine(run: NwayRun.State?, groupId: String): String? {
    run ?: return null
    val now = run.atWork.joinToString(", ") { memberName(it.member) }.ifEmpty { null }
    return when {
        runner.isGroupPaused(groupId) -> if (run.place > 0) tx("web_paused_of_services", run.place, run.total) else tx("sync_paused")
        now != null && run.place > 0 -> th("web_syncing_of", h(now), run.place, run.total)
        now != null -> th("web_syncing", h(now))
        run.place > 0 -> tx("web_syncing_of_services", run.place, run.total)
        else -> tx("running")
    }
}

/** The reports of the last run of [members] ([NwayHistory.batches]). */
private fun Web.lastBatch(members: List<Nway.Member>): List<SyncReport> = NwayHistory.batches(env.store.data.reports, members).lastOrNull().orEmpty()

/** "+1 song added on 6 services", "−2 songs removed from 1 service": what [batch] did, each song counted once; null for nothing. */
private fun Web.spread(batch: List<SyncReport>, members: List<Nway.Member>, kind: NwayChanges.Kind): String? {
    val s = NwayHistory.spread(env.store.data, batch, members, kind)
    if (s.songs == 0) return null
    return if (kind == NwayChanges.Kind.ADDED) env.plural("songs_added_n", s.songs, "+${s.songs}") + " " + env.plural("on_services_n", s.services, s.services)
    else env.plural("songs_removed_n", s.songs, "−${s.songs}") + " " + env.plural("from_services_n", s.services, s.services)
}

/** How many songs the run added and removed, each counted once whatever the services. */
private fun Web.spreads(batch: List<SyncReport>, members: List<Nway.Member>): Pair<Int, Int> =
    listOf(NwayChanges.Kind.ADDED, NwayChanges.Kind.REMOVED).map { NwayHistory.spread(env.store.data, batch, members, it).songs }.let { it[0] to it[1] }

/** The menu of a multi sync's card, the app's: what it does reaches every one of its syncs. */
private fun Web.multiMenu(group: SharedGroup, anchor: SyncJob?, home: String): String {
    val page = "/multi/${q(group.id)}"
    return listOfNotNull(
        """<div class="only-small">${cardButton("$page/run", home, tx("run_now"), "play", "")}</div>""",
        menuLink(page, tx("nway_open_group"), "folder"),
        menuLink("$page#edit", tx("edit"), "edit"),
        Nway.jobsOf(env.store.data, group.id).any { it.enabled }.let { on -> cardButton("$page/toggle", home, tx(if (on) "sync_menu_disable" else "sync_menu_enable"), if (on) "pause" else "play", "") },
        anchor?.let { cardButton("$page/favorite", home, tx(if (it.favorite) "sync_menu_unfavorite" else "sync_menu_favorite"), "star", "") },
        anchor?.let { menuLink("$page#colour", tx("job_style"), "palette") },
        anchor?.takeIf { shownOrder(env.store.data).size >= 2 }?.let { menuLink("$page#pos", tx("sync_menu_move_to"), "numbers") },
        menuLink("$page/delete", tx("delete"), "bin").replaceFirst("<a ", """<a class="bad" """),
    ).joinToString("")
}

private fun Web.notFoundSpread(batch: List<SyncReport>, members: List<Nway.Member>): String? =
    NwayHistory.notFound(batch, members).takeIf { it.songs > 0 }?.let { env.plural("songs_not_found_n", it.songs, "${it.songs}") + " " + env.plural("on_services_n", it.services, it.services) }

/** One run in a sentence: what it added, removed and did not find, or that nothing changed. */
private fun Web.runWords(batch: List<SyncReport>, members: List<Nway.Member>): String =
    listOfNotNull(spread(batch, members, NwayChanges.Kind.ADDED), spread(batch, members, NwayChanges.Kind.REMOVED), notFoundSpread(batch, members)).joinToString(" · ").ifEmpty { env.text("nway_last_no_changes") }

/** What one run did on one service: "+1 song added · −2 songs removed"; null when it changed nothing there. */
private fun Web.partWords(p: NwayHistory.Part?): String? = if (p?.changed != true) null else listOfNotNull(
    if (p.added > 0) env.plural("songs_added_n", p.added, "+${p.added}") else null,
    if (p.removed > 0) env.plural("songs_removed_n", p.removed, "−${p.removed}") else null,
).joinToString(" · ")

/** The last run of [members] as one report ([NwayHistory]): the syncs into the group's own list not counted in added and removed. */
internal fun Web.lastMultiRun(members: List<Nway.Member>): SyncReport? = NwayHistory.runs(env.store.data.reports, members, 1).lastOrNull()

/**
 * A multi sync's one card on the home page, in place of its syncs': its services' logos, the
 * route, the last run's tiles (added and removed open the lists, song by song), its timing, last run
 * and state, Sync now and Open.
 */
internal fun Web.multiCard(group: SharedGroup, view: CardView, home: String): String {
    val members = multiMembers(group)
    val anchor = members.firstOrNull()?.down
    val run = multiRun(group, members)
    val last = lastMultiRun(members)
    val id = q(group.id)
    // Its songs, each counted once ("1 song added on 6 services"), as the app's card says them.
    val batch = lastBatch(members)
    val tiles = if (last == null) "" else """<div class="actions">""" +
        """<a class="badge" href="/multi/$id/added" title="${th("web_songs_added_on_all_its_playlists")}">${h(spread(batch, members, NwayChanges.Kind.ADDED) ?: tx("web_0_added"))}</a> """ +
        """<a class="badge" href="/multi/$id/removed" title="${th("web_songs_removed_from_its_playlists")}">${h(spread(batch, members, NwayChanges.Kind.REMOVED) ?: tx("web_0_removed"))}</a> """ +
        """<span class="badge">${h(notFoundSpread(batch, members) ?: tx("web_0_not_found"))}</span> """ +
        """<span class="badge">${th("web_songs", last.sourceCount)}</span></div>"""
    val status = runLine(run, group.id)?.let { """<span>$it</span>""" + (run?.fraction?.let { f -> """<progress max="100" value="${(f * 100).toInt()}"></progress>""" } ?: "") }
        ?: when {
            last == null -> """<span class="muted">${th("last_run_never")}</span>"""
            last.error != null && last.netError != null -> """<span class="net">☁︎ ${h(last.error)}</span>"""
            last.error != null -> """<span class="err">${h(last.error)}</span>"""
            else -> """<span class="ok">${h(env.text("pill_ok"))}</span>"""
        }
    val timing = anchor?.let { timingSaid(it) }.orEmpty()
    val paused = members.isNotEmpty() && members.flatMap { listOfNotNull(it.down, it.up) }.none { it.enabled }
    val next = anchor?.let { Runner.nextRun(env.store.data, it) }?.let { " · ${th("web_next", h(Html.date(it)))}" } ?: ""
    val lastRun = members.flatMap { listOfNotNull(it.down, it.up) }.maxOfOrNull { it.lastRunEpoch } ?: 0
    val button = if (run != null) """<span class="muted">${if (runner.isGroupPaused(group.id)) th("sync_paused") else th("widget_running")}</span>""" else Html.postButton("/multi/$id/run", tx("shared_sync_now"))
    val star = if (anchor?.favorite == true) """<span title="${th("favorite_badge_desc")}" aria-label="${th("favorite_badge_desc")}">★</span> """ else ""
    val jobs = members.flatMap { listOfNotNull(it.down, it.up) }
    val runs = NwayHistory.runs(env.store.data.reports, members)
    val continues = if (run == null) continuesLine(jobs, "/multi/$id/continue") else ""
    val waits = if (run == null) waitingLines(group, members) else ""
    val face = CardFace(
        href = "/multi/$id", title = group.name, marksHtml = star, route = multiLine(members), routeShort = multiLine(members),
        from = members.firstOrNull()?.playlist?.provider.orEmpty(), to = members.drop(1).map { it.playlist.provider },
        state = groupState(jobs, "/multi/$id"), stateHtml = if (run != null) status else null,
        change = if (run != null) null else spreads(batch, members).takeIf { it.first > 0 || it.second > 0 },
        cover = null, percent = run?.fraction?.let { (it * 100).toInt() },
        figuresHtml = if (last == null || !last.ok || run != null) "" else figures(listOf(
            Figure("", spread(batch, members, NwayChanges.Kind.ADDED) ?: "0 ${tx("stat_added")}", "", "/multi/$id/added"), Figure("", spread(batch, members, NwayChanges.Kind.REMOVED) ?: "0 ${tx("stat_removed")}", "", "/multi/$id/removed"),
            Figure("", notFoundSpread(batch, members) ?: "0 ${tx("stat_not_found")}", ""), Figure("${last.sourceCount}", tx("stat_tracks"), ""),
        )),
        history = runs, moreHtml = (if (last?.error != null && run == null) """<p class="${if (last.netError != null) "net" else "err"}">${h(last.error)}</p>""" else "") + continues + waits,
        schedule = timing + " · " + if (lastRun > 0) Html.date(lastRun) else tx("last_run_never"),
        next = anchor?.takeIf { !paused }?.let { Runner.nextRun(env.store.data, it) }?.takeIf { it > System.currentTimeMillis() }?.let { tx("tile_next_run", shortWhen(it)) },
        firstHtml = menuLink("/multi/$id", tx("nway_open_group"), "folder").replaceFirst("<a ", """<a class="button secondary pv" """),
        runHtml = if (run != null) "" else cardButton("/multi/$id/run", home, tx("shared_sync_now"), if (view.tiles || view.size == CardSize.MEDIUM) "play" else "sync", "rn"),
        running = run != null, menuHtml = if (run != null) "" else multiMenu(group, anchor, home),
    )
    val inside = cardFace(face, view, route(members))
    if (view.everywhere) return syncCard("multi-${group.id}", anchor?.color, view, "", "", inside)
    val history = if (view.size == CardSize.LARGE && run == null && last?.ok == true) runHistory(runs, view.history) else ""
    return syncCard("multi-${group.id}", anchor?.color, view, "", """<div class="row"><div class="who"><div><a href="/multi/$id">$star<b>${h(group.name)}</b> <span class="muted">· ${th("web_multi_sync")}</span></a><br>
<span class="muted">${h(multiLine(members))}</span></div></div></div>
${route(members)}
$tiles<div><span class="badge">${h(timing)}</span>${if (paused) " <span class=\"badge\">${th("web_paused")}</span>" else ""}
<span class="muted">${th("web_last_run", h(Html.date(lastRun)), next)}</span>$continues
$waits<div class="row"><div>$status</div><div class="actions">$button <a class="button secondary" href="/multi/$id">${th("settings_open")}</a></div></div>$history</div>""", inside)
}

// ------------------------------------------------------------------ pages

internal fun Web.multiPages(r: Web.Req, rest: List<String>) {
    if (rest.isEmpty()) {
        if (r.method == "POST") return multiCreate(r)
        return redirect(r.ex, "/")
    }
    if (rest == listOf("new")) return multiNew(r)
    val group = multiGroup(rest[0]) ?: return send(r.ex, 404, page(tx("web_unknown_multi_sync"), "<p><a href=\"/\">${th("nav_back")}</a></p>"))
    val back = "/multi/${q(group.id)}"
    fun fail(e: Throwable, to: String = back) = redirect(r.ex, "$to${if ('?' in to) "&" else "?"}err=${q(e.message ?: e.javaClass.simpleName)}")
    val member = r.form["member"] ?: r.query["member"]
    when (rest.getOrNull(1)) {
        null -> multiPage(r, group)
        "added", "removed" -> multiChanges(r, group, rest[1] == "added")
        // What the last sync did on one of its playlists, and the runs before it; one run of the whole.
        "last" -> multiMembers(group).firstOrNull { it.down.id == member }?.let { memberLastPage(r, group, it) } ?: redirect(r.ex, "$back?err=${q(NOT_THERE)}")
        // A song an earlier choice kept off one of its playlists, let in again: the next sync looks for it.
        "let-in" -> {
            val m = multiMembers(group).firstOrNull { it.down.id == member } ?: return redirect(r.ex, "$back?err=${q(NOT_THERE)}")
            val page = "$back/last?member=${q(m.down.id)}"
            if (r.method != "POST") return redirect(r.ex, page)
            val done = KeptOut.letIn(env, m, r.form["song"].orEmpty())
            redirect(r.ex, page + (if (done) "&ok=${q(env.text("kept_out_done"))}" else "") + "#kept-out")
        }
        "runs" -> NwayHistory.batches(env.store.data.reports, multiMembers(group)).firstOrNull { b -> b.any { it.id == rest.getOrNull(2) } }?.let { multiRunPage(r, group, it) }
            ?: send(r.ex, 404, page(tx("web_unknown_run"), """<p>${th("web_this_run_is_no_longer_in")}</p><p><a href="$back">${th("nav_back")}</a></p>"""))
        "add" -> if (r.method == "POST") {
            val way = wayOf(r.form["way"]) ?: NwayEdit.Mode.KEEP
            val service = r.form["service"].orEmpty()
            if (way == NwayEdit.Mode.EXACT && asksExact(r, "$back/add", "$back/add?service=${q(service)}", group.name, env.text("nway_add"), listOf(service to r.form["playlist"]))) return
            runCatching { requireSynologyAck(r, listOf(service)); addTarget(group, service, r.form["playlist"]?.ifBlank { null }, way, asked = agreed(r)) }
                .fold({ redirect(r.ex, "$back?ok=${q(tx("web_added_it_gets_the_songs_at"))}") }, { fail(it, "$back/add?service=${q(service)}") })
        } else multiAddPage(r, group)
        "change" -> {
            val at = formOf(group).let { f -> f.items.firstOrNull { it.downId == member } } ?: return redirect(r.ex, "$back?err=${q(NOT_THERE)}")
            if (r.method != "POST") return multiAddPage(r, group, at)
            val service = r.form["service"].orEmpty()
            if (at.mode == NwayEdit.Mode.EXACT && asksExact(r, "$back/change", "$back/change?member=${q(member.orEmpty())}&service=${q(service)}", group.name, env.text("save"), listOf(service to r.form["playlist"]))) return
            runCatching { requireSynologyAck(r, listOf(service)); replaceMember(group, at, service, r.form["playlist"]?.ifBlank { null }, agreed(r)) }
                .fold({ redirect(r.ex, "$back?ok=${q(tx("web_saved_it_gets_the_songs_at"))}") }, { fail(it, "$back/change?member=${q(member.orEmpty())}&service=${q(service)}") })
        }
        // The choice at the top: what the other one brings is said first, and nothing changes before "Save".
        "choice" -> {
            val equal = (r.form["to"] ?: r.query["to"]) == "equal"
            val form = formOf(group).withEqual(equal, env)
            if (r.method != "POST") return multiChangesPage(r, group, form, "$back/choice", mapOf("to" to if (equal) "equal" else "one"))
            runCatching { saveForm(group, form, agreed(r)) }.fold({ redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}") }, { fail(it) })
        }
        // The playlist "Copy from one" starts from: one of the sync's own, trading places with the old one.
        "start" -> {
            val now = runBlocking { formOf(group).lookedStart(env) }
            if (now.equal) return redirect(r.ex, back)
            val item = now.items.firstOrNull { it.downId == member } ?: return startPage(r, group, now)
            val form = now.startingFrom(item, env)
            if (r.method != "POST") return multiChangesPage(r, group, form, "$back/start", mapOf("member" to member.orEmpty()))
            runCatching { saveForm(group, form, agreed(r)) }.fold({ redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}") }, { fail(it) })
        }
        "remove" -> {
            // Any but the last that gives: with none the others would never change. Among equals none comes before the others.
            val all = multiMembers(group)
            val m = all.firstOrNull { it.down.id == member }?.takeIf { !it.main || all.count { x -> x.main } > 1 } ?: return redirect(r.ex, "$back?err=${q(NOT_THERE)}")
            if (r.method != "POST") return send(r.ex, 200, page(tx("web_remove_a_playlist"), """<div class="card"><h3>${th("web_remove_from", h(memberName(m)), h(group.name))}</h3>
<p>${th("web_on_leaves_this_sync_the_playlist", h(m.playlist.playlistName), h(memberName(m)))}</p>
<p>${Html.postButton("$back/remove", env.text("nway_remove_target"), "danger", mapOf("member" to m.down.id))} <a class="button secondary" href="$back">${th("cancel")}</a></p></div>"""))
            runCatching { saveForm(group, formOf(group).let { f -> f.without(f.items.indexOfFirst { it.downId == m.down.id }).settled() }, yes = false) }.fold({ redirect(r.ex, "$back?ok=${q(tx("web_removed_its_playlist_stays_as_it", memberName(m)))}") }, { fail(it) })
        }
        "allmain" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            val all = NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id)).withAllMain(env)
            // Those that cannot be kept equal go on as they did, and are named with the reason.
            val not = all.targets.filter { it.mode != NwayEdit.Mode.TWO_WAY }.mapNotNull { t -> NwayEdit.role(t, env)?.noEqual?.let { NwayEdit.Problem(t, NwayEdit.Place.EQUAL, it).text(env) } }
            runCatching { saveMulti(group, all) }
                .fold({ redirect(r.ex, "$back?ok=${q((listOf("${tx("web_saved_3")} " + env.text("nway_update_each_other") + ".") + not).joinToString(" "))}") }, { fail(it) })
        }
        "way" -> {
            val way = wayOf(r.form["way"] ?: r.query["way"]) ?: return redirect(r.ex, "$back?err=${q(tx("web_pick_an_answer"))}")
            if (r.method != "POST") {
                // From the page's question: what the answer changes, and what it brings, before it is saved.
                val now = formOf(group)
                val at = now.items.indexOfFirst { it.downId == member }
                if (at < 0) return redirect(r.ex, "$back?err=${q(NOT_THERE)}")
                val fields = listOf("member" to member.orEmpty(), "way" to wayKey(way))
                // An exact copy a script asked for: the same answer given here leads to the yes its songs wait for.
                val m = multiMembers(group).firstOrNull { it.down.id == member }
                if (way == NwayEdit.Mode.EXACT && m?.toConfirm == true)
                    return if (hasRun(group)) redirect(r.ex, confirmAt(group, m)) else exactPage(r, "$back/way", back, group.name, env.text("save"), listOf(now.items[at]), fields)
                return multiChangesPage(r, group, now.withMode(at, way).settled(), "$back/way", fields.toMap())
            }
            runCatching {
                // Through the form: the first of the equals is the engine's source, and hands its place on.
                val f = formOf(group)
                val at = f.items.indexOfFirst { it.downId == member }.also { if (it < 0) throw NoSuchElementException(NOT_THERE) }
                val yes = agreed(r)
                saveForm(group, f.withMode(at, way).settled().let { if (yes) it.agreed(member) else it }, yes)
            }.fold({ redirect(r.ex, "$back?ok=${q(tx("web_saved_2", wayName(way)))}") }, { fail(it) })
        }
        "source" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            runCatching { setSource(group, member.orEmpty()) }.fold({ redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}") }, { fail(it) })
        }
        "schedule" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            if (runner.isGroupRunning(group.id)) return redirect(r.ex, "$back?err=${q(BUSY)}")
            val anchor = multiMembers(group).firstOrNull()?.down ?: return redirect(r.ex, back)
            val timed = withTiming(anchor, r)
            val on = r.form["paused"] == null
            val name = r.form["name"]?.trim().orEmpty()
            val saved = env.store.commit { d ->
                val n = NwayEdit.scheduled(if (name.isNotEmpty()) NwayEdit.renamed(d, group.id, name) else d, group.id, null, Schedules.specOf(timed))
                n.copy(jobs = n.jobs.map { if (com.xlollx.songport.shared.SharedGroups.sharedSide(it) == group.id) it.copy(enabled = on, scheduledOn = if (on) null else it.scheduledOn) else it })
            }
            // Not written (a full disk): the store kept what was there, and the page says so.
            if (!saved) return redirect(r.ex, "$back?err=${q(tx("web_the_change_could_not_be_saved"))}")
            redirect(r.ex, "$back?ok=${q(tx("web_lidarr_saved"))}")
        }
        "run" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            if (!runner.startGroup(group)) return redirect(r.ex, "$back?err=${q(tx("web_it_is_running_already"))}")
            redirect(r.ex, homeBack(r.form, "multi-${group.id}") ?: back)
        }
        // How its card looks (SyncStyleWeb.kt): the star from the card's menu, or the whole form.
        "favorite", "style" -> {
            if (r.method != "POST") return redirect(r.ex, "$back#colour")
            val done = saveMultiStyle(r, group, starOnly = rest[1] == "favorite")
            redirect(r.ex, homeBack(r.form, "multi-${group.id}") ?: if (done) "$back?ok=${q(tx("web_lidarr_saved"))}" else back)
        }
        "toggle" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            if (runner.isGroupRunning(group.id)) return redirect(r.ex, "$back?err=${q(BUSY)}")
            if (!toggleMulti(group)) return redirect(r.ex, "$back?err=${q(tx("web_the_change_could_not_be_saved"))}")
            redirect(r.ex, homeBack(r.form, "multi-${group.id}") ?: back)
        }
        "stop" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            runner.stopGroup(group)
            redirect(r.ex, back)
        }
        "pause", "resume" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            if (rest[1] == "pause") runner.pauseGroup(group) else runner.resumeGroup(group)
            redirect(r.ex, back)
        }
        "continue" -> {
            if (r.method != "POST") return redirect(r.ex, back)
            setContinues(Nway.jobsOf(env.store.data, group.id), r.form["on"] == "true")
            redirect(r.ex, back)
        }
        "delete" -> {
            if (r.method != "POST") return send(r.ex, 200, page(tx("web_delete_a_multi_sync"), """<div class="card"><h3>${th("web_delete_2", h(group.name))}</h3>
<p>${th("web_the_multi_sync_and_its_syncs")}</p>
<p>${Html.postButton("$back/delete", tx("delete"), "danger")} <a class="button secondary" href="$back">${th("cancel")}</a></p></div>"""))
            if (runner.isGroupRunning(group.id)) return redirect(r.ex, "$back?err=${q(BUSY)}")
            runCatching { Nway.delete(env, group) }.fold({ redirect(r.ex, "/?ok=${q(tx("web_deleted_its_playlists_stay_as_they", group.name))}") }, { fail(it) })
        }
        else -> send(r.ex, 404, errorPage(404))
    }
}

private val NOT_THERE get() = tx("web_no_such_playlist_in_this_multi")

/** [group] as the editor holds it. */
private fun Web.formOf(group: SharedGroup): NwayForm = NwayForm.of(NwayEdit.draftOf(group, multiMembers(group)))

/** What keeps [form] from being saved, in the app's words; null when it can be. */
private fun Web.missingIn(form: NwayForm, name: String): String? = when {
    form.needsEquals -> "nway_need_equals"
    else -> when (NwayEdit.missing(form.draft(name))) {
        NwayEdit.Missing.SOURCE -> "nway_need_start"
        NwayEdit.Missing.NEW_SOURCE -> "nway_need_existing"
        NwayEdit.Missing.TARGET -> "nway_need_receiver"
        NwayEdit.Missing.TWICE -> "nway_need_distinct"
        null -> null
    }
}?.let { env.text(it) }

/** [group] saved as [form] says. [yes]: the user was asked about the songs that only its new exact copies have, and lets them go ([agreed]). */
private fun Web.saveForm(group: SharedGroup, form: NwayForm, yes: Boolean) {
    missingIn(form, group.name)?.let { throw IllegalArgumentException(it) }
    saveMulti(group, form.answered(yes, form.changes(group, multiMembers(group), group.name)).draft(group.name))
}

/** Another playlist in the place of [old], which does what [old] did: [playlistId] null makes a new one. */
private fun Web.replaceMember(group: SharedGroup, old: NwayEdit.Item, provider: String, playlistId: String?, yes: Boolean) {
    val now = formOf(group)
    val at = now.items.indexOfFirst { it.downId == old.downId }
    // Where the sync starts only has to give its songs: a chart or a friend's playlist will do.
    val starts = now.start?.downId == old.downId
    val p = Providers.byId(provider)?.takeIf { it in if (starts) givingServices() else writableServices() } ?: throw IllegalArgumentException(NOT_THERE)
    val item = if (playlistId == null) NwayEdit.Item(provider, null, "", owned = true) else if (starts) startItem(p, playlistId) else targetItem(p, playlistId)
    // Checked before a new playlist is made for it.
    val next = now.replaced(at, item, env)
    missingIn(next, group.name)?.let { throw IllegalArgumentException(it) }
    runBlocking { NwayEdit.checked(env, next.draft(group.name), NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id))) }
    if (runner.isGroupRunning(group.id)) throw IllegalStateException(BUSY)
    saveForm(group, if (playlistId != null) next else now.replaced(at, newPlaylist(p, group.name), env), yes)
}

/** The user's playlist [playlistId] of [p] as an item of a form. */
private fun Web.targetItem(p: MusicProvider, playlistId: String): NwayEdit.Item =
    runBlocking { targetLists(p).firstOrNull { it.id == playlistId } }?.let { NwayEdit.Item(p.id, it.id, it.name, it.trackCount, owned = true) }
        ?: throw IllegalArgumentException(tx("web_has_no_playlist_of_yours_with", p.label(env), playlistId))

/** The playlist [playlistId] of [p] the sync starts from, whoever's it is. */
private fun Web.startItem(p: MusicProvider, playlistId: String): NwayEdit.Item =
    runBlocking { givingLists(p).firstOrNull { it.id == playlistId } }?.let { NwayEdit.Item(p.id, it.id, it.name, it.trackCount, mode = NwayEdit.Mode.TWO_WAY, owned = it.ownedByMe) }
        ?: throw IllegalArgumentException(env.text("nway_need_start"))

/** A new playlist called [name] on [p], made now: with no songs of its own, there is nothing to ask about. */
private fun Web.newPlaylist(p: MusicProvider, name: String): NwayEdit.Item {
    require(p.canCreatePlaylists) { tx("web_cannot_create_playlists_pick_one_of", p.label(env)) }
    val description = Signature.forNew(env)
    val made = runBlocking { p.createPlaylist(env, name, description) }.also { Signature.noteCreated(env, p, it.id, description) }
    return NwayEdit.Item(p.id, null, name).made(made)
}

/** What saving [form] changes in [group], and what that brings, with "Save" to do it ([action] with [fields]). */
private fun Web.multiChangesPage(r: Web.Req, group: SharedGroup, form: NwayForm, action: String, fields: Map<String, String>) {
    val back = "/multi/${q(group.id)}"
    missingIn(form, group.name)?.let { return redirect(r.ex, "$back?err=${q(it)}") }
    // What a playlist cannot do is said now, not after "Save".
    runCatching { runBlocking { NwayEdit.checked(env, form.draft(group.name), NwayEdit.draftOf(group, Nway.members(env.store.data.jobs, group.id))) } }.exceptionOrNull()?.let { return redirect(r.ex, "$back?err=${q(it.message.orEmpty())}") }
    val changes = form.changes(group, multiMembers(group), group.name)
    if (changes.isEmpty()) return redirect(r.ex, back)
    val said = NwayForm.consequences(changes)
    val body = StringBuilder("""<div class="card"><h3>${h(env.text("nway_changes_title"))}</h3><ul class="nway-changes">""")
    for (c in changes) {
        val what = when (c.kind) {
            NwayEdit.Change.Kind.ADDED -> env.text("nway_change_added") + " · " + wayName(c.item.mode)
            NwayEdit.Change.Kind.REMOVED -> env.text("nway_change_removed")
            NwayEdit.Change.Kind.SOURCE -> env.text("nway_change_start")
            NwayEdit.Change.Kind.MODE -> (c.was?.let { wayName(it) + " → " } ?: "") + wayName(c.item.mode)
        }
        val removes = NwayForm.takesSongs(c)
        body.append("""<li><b>${h(memberName(c.item.provider, c.item.playlistId))}</b>: ${h(c.item.name)}<br><span class="muted">${h(what)}</span>${if (removes) """<br><span class="err">${h(env.text("nway_warn_removes"))}</span>""" else ""}</li>""")
    }
    body.append("</ul>")
    if (NwayForm.Consequence.MERGES in said) body.append("""<p class="warn">${h(env.text("nway_warn_merges"))}</p>""")
    if (NwayForm.Consequence.STOPS in said) body.append("""<p class="warn">${h(env.text("nway_warn_stops"))}</p>""")
    // The page has just named what an exact copy loses: its button is the yes.
    val removes = NwayForm.Consequence.REMOVES in said
    body.append("""<p>${Html.postButton(action, env.text("save"), if (removes) "danger" else "", if (removes) fields + (EXACT_OK to "yes") else fields)} <a class="button secondary" href="$back">${h(env.text("cancel"))}</a></p></div>""")
    send(r.ex, 200, page(group.name, body.toString()))
}

/** The field that says the user has seen what an exact copy takes away, and said yes: only the pages that ask put it in their form. */
internal const val EXACT_OK = "exactOk"

/** The user said yes to what an exact copy takes away. A form that comes without it was not asked: its new exact copies wait ([NwayEdit.Item.asked]). */
private fun agreed(r: Web.Req): Boolean = r.form[EXACT_OK] == "yes"

/** A run of [group] has read its playlists: from then on a preview knows which songs only one of them has. */
private fun Web.hasRun(group: SharedGroup): Boolean = Nway.jobsOf(env.store.data, group.id).any { it.lastRunEpoch > 0 }

/** Where the songs that only [m] has are seen and let go: the list of its removals, or the page that asks while no run has read them. */
private fun Web.confirmAt(group: SharedGroup, m: Nway.Member): String =
    if (hasRun(group)) "/syncs/${q(m.down.id)}/removals" else "/multi/${q(group.id)}/way?member=${q(m.down.id)}&way=exact"

/**
 * An exact copy of a playlist that exists loses the songs only it has: said on a page of its own
 * before [action] does it, as the app asks (NwayExactConfirm). True when it was asked now. [lists]:
 * the exact copies wanted, service and playlist; a new one has nothing to lose. The form comes back
 * as it was, with [EXACT_OK].
 */
private fun Web.asksExact(r: Web.Req, action: String, cancel: String, title: String, button: String, lists: List<Pair<String, String?>>): Boolean {
    if (agreed(r)) return false
    // A playlist or a service that does not answer is for the save to refuse, with its own reason.
    val full = lists.mapNotNull { (sid, id) ->
        val p = Providers.byId(sid)?.takeIf { it in writableServices() }
        if (p == null || id.isNullOrBlank()) null else runCatching { targetItem(p, id) }.getOrNull()
    }
    if (full.isEmpty()) return false
    exactPage(r, action, cancel, title, button, full, r.rawForm.filter { it.first != EXACT_OK })
    return true
}

/** What becoming an exact copy takes out of [items], with [button] to do it: [action] with [fields] and [EXACT_OK]. */
private fun Web.exactPage(r: Web.Req, action: String, cancel: String, title: String, button: String, items: List<NwayEdit.Item>, fields: List<Pair<String, String>>) {
    val hidden = fields.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" }
    send(r.ex, 200, page(title, """<form method="post" action="$action" class="card">$hidden<input type="hidden" name="$EXACT_OK" value="yes"><h3>${h(env.text("nway_way_exact").replaceFirstChar { it.titlecase() })}</h3><ul class="nway-changes">""" +
        items.joinToString("") { i -> """<li><b>${h(memberName(i.provider, i.playlistId))}</b>: ${h(i.name)}${if (i.count > 0) """ <span class="muted">(${i.count})</span>""" else ""}<br><span class="err">${h(env.text("nway_warn_removes"))}</span></li>""" } +
        """</ul><p><button class="danger">${h(button)}</button> <a class="button secondary" href="$cancel">${h(env.text("cancel"))}</a></p></form>"""))
}

/** Where "Copy from one" starts: another of the sync's own playlists takes the place of the one it starts from now. */
private fun Web.startPage(r: Web.Req, group: SharedGroup, form: NwayForm) {
    val back = "/multi/${q(group.id)}"
    val body = StringBuilder("""<div class="card"><h3>${h(env.text("nway_in_sync"))}</h3>""")
    for (i in form.receiving.filter { NwayEdit.canBeSource(it.provider, it.playlistId, env, equal = false) }) body.append("""<a class="nway-pick" href="$back/start?member=${q(i.downId.orEmpty())}">${logo(i.provider, 32)}<span><b>${h(i.name)}</b><br><span class="muted">${h(memberName(i.provider, i.playlistId))}</span></span></a>""")
    form.start?.takeIf { NwayEdit.Mode.KEEP in NwayEdit.modes(it, env) }?.let { body.append("""<p class="muted">${h(env.text("nway_start_swap", label(it.provider)))}</p>""") }
    body.append("""<p><a class="button" href="$back/change?member=${q(form.start?.downId.orEmpty())}">${h(env.text("nway_other_playlist"))}</a> <a class="button secondary" href="$back">${h(env.text("cancel"))}</a></p></div>""")
    send(r.ex, 200, page(env.text("nway_choose_start"), body.toString()))
}

/** The one question about a playlist and its three answers, those it cannot take off with the reason ([PlaylistRole]); [chosen] ticked. [playlistId] null: none is chosen yet, and the best of the service's lists says it. */
private fun Web.answers(provider: String, playlistId: String?, chosen: NwayEdit.Mode, name: String = "way"): String {
    val role = Providers.byId(provider)?.let { if (playlistId == null) serviceRole(env, it) else roleOf(it, playlistId, env) }
    val liked = NwayEdit.isLiked(playlistId)
    return """<fieldset class="answers"><legend>${h(env.text("nway_question"))}</legend>""" + listOf(NwayEdit.Mode.TWO_WAY to "nway_answer_all", NwayEdit.Mode.KEEP to "nway_answer_here", NwayEdit.Mode.EXACT to "nway_answer_back").joinToString("") { (m, text) ->
        val why = role?.let { NwayEdit.whyNot(it, m) }
        val can = why == null
        val desc = when {
            can && liked && m == NwayEdit.Mode.KEEP -> env.text("nway_liked_keep_desc")
            can -> env.text(text + "_desc")
            else -> why?.text(env, label(provider)).orEmpty()
        }
        """<label class="answer"><input type="radio" name="${h(name)}" value="${wayKey(m)}"${if (m == chosen) " checked" else ""}${if (can || m == chosen) "" else " disabled"}><span><b>${h(env.text(text))}</b><br><span class="muted">${h(desc)}</span></span></label>"""
    } + "</fieldset>"
}

/** "Copy from one" and "Keep them equal", [equal] on, and the sentence that says what happens; the other one leads to [other]. */
private fun Web.choice(equal: Boolean, other: String?): String {
    fun one(text: String, mark: String, on: Boolean) = """<span aria-hidden="true">$mark</span> ${h(env.text(text))}""".let {
        if (on) """<b class="on" aria-current="true">$it</b>""" else if (other == null) """<span class="off">$it</span>""" else """<a href="$other">$it</a>"""
    }
    return """<nav class="nway-choice" aria-label="${th("new_sync_multi")}">${one("nway_copy_one", "→", !equal)}${one("nway_keep_equal", "⇄", equal)}</nav>
<p class="muted">${h(env.text(if (equal) "nway_keep_equal_desc" else "nway_copy_one_desc"))}</p>"""
}

/**
 * "Classic sync | Multi sync" at the top of a new sync (2.6.0), and with Multi chosen the choice of two
 * under it. [from]: this page, as [NewSyncForm.from] reads it. In a form ([link] null) they are its
 * buttons, so what was typed goes along; on a page with no form, links with [link]'s fields.
 */
internal fun Web.newSyncKinds(from: String, link: NewSyncForm? = null): String {
    fun one(text: String, mark: String, on: Boolean, to: String, says: String) = ("""${if (mark.isEmpty()) "" else """<span aria-hidden="true">$mark</span> """}${h(env.text(text))}""").let {
        if (on) """<b class="on" aria-current="true">$it</b>"""
        else if (link != null) """<a href="${h("$to?" + listOf(link.query(), "${NewSyncForm.FROM}=${q(says)}").filter { q -> q.isNotEmpty() }.joinToString("&"))}">$it</a>"""
        else """<button formaction="$to" formmethod="get" formnovalidate name="${NewSyncForm.FROM}" value="${h(says)}">$it</button>"""
    }
    val multi = !from.startsWith("classic")
    val kinds = """<nav class="nway-choice kind" aria-label="${h(env.text("new_sync"))}">${one("new_sync_classic", "", !multi, "/syncs/new", from)}${one("new_sync_multi", "", multi, "/multi/new", from)}</nav>"""
    if (!multi) return kinds
    val equal = from == "equal"
    return kinds + """<nav class="nway-choice" aria-label="${h(env.text("new_sync_multi"))}">${one("nway_copy_one", "→", !equal, "/multi/new", "equal-one")}${one("nway_keep_equal", "⇄", equal, "/multi/new", "one-equal")}</nav>
<p class="muted">${h(env.text(if (equal) "nway_keep_equal_desc" else "nway_copy_one_desc"))}</p>"""
}

/** The group's page: what it does, its playlists by what happens to them, what runs now, and its forms. */
private fun Web.multiPage(r: Web.Req, group: SharedGroup) {
    val members = multiMembers(group)
    val run = multiRun(group, members)
    val id = q(group.id)
    val back = "/multi/$id"
    val d = env.store.data
    fun report(j: SyncJob?) = j?.lastReportId?.let { rid -> d.reports.firstOrNull { it.id == rid } }
    val body = StringBuilder(notice(r))
    // Without one that gives, every playlist left only receives, and only choosing where it starts (or deleting it all) helps.
    val src = members.firstOrNull()?.takeIf { it.main }
    val batches = NwayHistory.batches(d.reports, members)
    body.append(if (src != null) multiHead(group, members, run, batches) else multiCardWithoutSource(group))
    val busy = run != null
    if (busy) {
        val waits = runner.isGroupPaused(group.id)
        body.append("""<div class="card actions">${if (waits) Html.postButton("$back/resume", tx("sync_resume"), "secondary") else Html.postButton("$back/pause", tx("sync_pause"), "secondary")} ${Html.postButton("$back/stop", tx("sync_stop"), "secondary")}${if (waits) """ <span class="muted">${th("web_paused_what_is_written_stays_and")}</span>""" else ""}</div>""")
    }
    val (up, down) = members.partition { it.main }
    val kind = NwayKind.of(members)
    val equal = kind != NwayKind.FROM_ONE
    if (src != null) body.append(needs(group, members, run, batches))
    if (src != null && !busy) body.append(choice(equal, "$back/choice?to=${if (equal) "one" else "equal"}"))
    // A group saved before the rule keeps what it is; what a playlist of it cannot do is said, with the reason.
    val misfits = NwayEdit.misfits(env, NwayEdit.draftOf(group, members)).associateBy { it.item.downId }
    fun row(m: Nway.Member): String {
        val way = NwayEdit.modeOf(m)
        val start = m.main && !equal
        val count = if (start) null else NwayChanges.targetSize(report(m.down))
        val part = NwayHistory.parts(batches, m, 1).firstOrNull()
        // The playlist's name where it is another than the multi sync's; then one mark and how it stands, leading to what the last run did there.
        val name = m.playlist.playlistName.takeIf { it.isNotBlank() && !it.trim().equals(group.name.trim(), ignoreCase = true) }
        val (mark, words) = standing(group, m, part)
        val songs = count?.let { " · " + env.plural("setlists_songs", it, it) }.orEmpty()
        val state = if (busy) "" else """<br><span class="nway-state"><span class="nway-mark $mark" aria-hidden="true">${MARKS[mark]}</span> ${if (part != null) """<a href="$back/last?member=${q(m.down.id)}" title="${h(env.text("nway_last_title"))}">${h(words)}</a>""" else h(words)}${h(songs)}</span>"""
        val b = StringBuilder("""<div class="nway-row" id="target-${h(m.down.id)}"><div class="who">${logo(m.playlist.provider, 32)}<div><b>${h(memberName(m))}</b>${if (m.main) "" else """ <span class="muted">· ${h(wayName(way))}</span>"""}${name?.let { """<br><span class="muted">${h(it)}</span>""" } ?: ""}$state${phaseLine(run, m)}</div></div>${misfits[m.down.id]?.let { """<p class="warn">${h(it.text(env))}</p>""" } ?: ""}""")
        if (busy) return b.append("</div>").toString()
        if (src == null) {
            if (members.size > 1 && NwayEdit.canBeSource(m.playlist.provider, m.playlist.playlistId, env, equal = false)) b.append(Html.postButton("$back/source", env.text("nway_starts_here"), "secondary", mapOf("member" to m.down.id)))
        } else if (start) b.append("""<a class="button secondary" href="$back/start">${h(env.text("nway_choose_start"))}</a>""")
        else b.append("""<details class="nway-more"><summary aria-label="${h(env.text("more_actions") + ": " + memberName(m))}">${h(env.text("more_actions"))}</summary><form method="get" action="$back/way"><input type="hidden" name="member" value="${h(m.down.id)}">${answers(m.playlist.provider, m.playlist.playlistId, way)}<p><button class="secondary">${h(env.text("save"))}</button></p></form>
<p class="actions"><a class="button secondary" href="$back/change?member=${q(m.down.id)}">${h(env.text("nway_change_playlist"))}</a> <a class="button danger" href="$back/remove?member=${q(m.down.id)}">${h(env.text("nway_remove_target"))}</a></p></details>""")
        return b.append("</div>").toString()
    }
    fun block(title: String, list: List<Nway.Member>, more: String = "", edge: Boolean = false, count: Boolean = false) = """<section class="card nway-block out${if (edge) " edge" else ""}"><h3>${h(env.text(title))}${if (count) """ <span class="badge">${list.size}</span>""" else ""}$more</h3>${list.joinToString("") { row(it) }}"""
    val add = if (busy || src == null) "" else """<p class="actions"><a class="button" href="$back/add">+ ${h(env.text("nway_add"))}</a></p>"""
    // The songs of the sync as the last run read them, as the app's page says them.
    val size = lastMultiRun(members)?.sourceCount?.takeIf { it > 0 }?.let { """ <span class="muted">· ${th("web_songs", it)}</span>""" } ?: ""
    val between = """<div class="nway-down" aria-hidden="true">↓</div>"""
    if (!equal) {
        if (up.isNotEmpty()) body.append(block("nway_starts_here", up, size) + "</section>" + between)
        body.append(block("nway_receive", down) + add + "</section>")
    } else {
        body.append(block("nway_update_each_other", up, size, edge = true, count = true) + add + "</section>")
        if (down.isNotEmpty()) body.append(between + block("nway_only_receive", down, count = true) + "</section>")
    }
    // Its last runs, each opening its songs.
    val shown = batches.takeLast(NwayHistory.PARTS).reversed()
    if (shown.isNotEmpty()) body.append("""<h2>${h(env.text("nway_last_runs"))}</h2><div class="nway-runs">""" + shown.joinToString("") { b ->
        val sum = NwayHistory.sum(b)
        val words = when { sum.stopped || sum.error == env.text("sync_stopped") -> env.text("sync_stopped"); sum.error != null -> env.text(if (sum.offline) "pill_stopped_offline" else "pill_error"); else -> runWords(b, members) }
        """<a href="$back/runs/${q(b.first().id)}"><b class="${if (sum.ok) "" else if (sum.offline) "net" else "err"}">${h(words)}</b><span class="muted">${h(Html.date(sum.startedEpoch))}</span></a>"""
    } + "</div>")
    val anchor = src?.down
    if (anchor != null && !busy) {
        val paused = members.flatMap { listOfNotNull(it.down, it.up) }.none { it.enabled }
        body.append("""<h2 id="edit">${th("bulk_schedule")}</h2><form method="post" action="$back/schedule" class="card"><label>${th("editor_name")}</label><input type="text" name="name" value="${h(group.name)}" maxlength="${com.xlollx.songport.shared.Invite.MAX_NAME}">
${timingFields(anchor)}
<label class="check"><input type="checkbox" name="paused"${if (paused) " checked" else ""}> ${th("web_pause_the_multi_sync_does_not")}</label>
<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""")
        body.append(multiStyleCard(group, anchor))
        body.append("""<p class="actions"><a class="button danger" href="$back/delete">${th("web_delete_multi_sync")}</a></p>""")
    }
    send(r.ex, 200, page(group.name, body.toString(), refresh = if (busy) 5 else null))
}

private val MARKS = mapOf("ok" to "✓", "new" to "+", "wait" to "!", "bad" to "✕", "none" to "–")

/** How [m] stands at rest: its mark's class, and the words after it, what its last run changed among them ([part]). */
private fun Web.standing(group: SharedGroup, m: Nway.Member, part: NwayHistory.Part?): Pair<String, String> {
    val changes = partWords(part)
    if (listOfNotNull(m.down, m.up).none { it.enabled }) return "none" to listOfNotNull(env.text("sync_paused"), changes).joinToString(" · ")
    val failed = part?.failed
    val held = waiting(group, m)?.first
    val (mark, state) = when {
        failed != null -> if (failed.offline) "none" to env.text("pill_stopped_offline") else "bad" to env.text("pill_error")
        held != null -> "wait" to held
        part == null -> "none" to env.text("last_run_never")
        part.waiting.isNotEmpty() -> "wait" to env.text("pill_not_added", part.waiting.size)
        part.notFound.isNotEmpty() || part.refused.isNotEmpty() -> "wait" to missingWords(part.notFound.size, part.refused.size)
        // "Up to date" is what its mark says already, where there are changes to say.
        changes != null -> return "new" to changes
        else -> "ok" to env.text("pill_ok")
    }
    return mark to listOfNotNull(state, changes).joinToString(" · ")
}

private fun Web.missingWords(notFound: Int, refused: Int): String = listOfNotNull(
    if (notFound > 0) env.plural("songs_not_found_n", notFound, "$notFound") else null,
    if (refused > 0) env.text("pill_refused_count", refused) else null,
).joinToString(" · ")

/** The top of a multi sync's page: what it is, its last run in songs, when it runs next, and Sync now. */
private fun Web.multiHead(group: SharedGroup, members: List<Nway.Member>, run: NwayRun.State?, batches: List<List<SyncReport>>): String {
    val id = q(group.id)
    val anchor = members.firstOrNull()?.down
    val jobs = members.flatMap { listOfNotNull(it.down, it.up) }
    val batch = batches.lastOrNull()
    val status = runLine(run, group.id)?.let { """<span>$it</span>""" + (run?.fraction?.let { f -> """ <progress max="100" value="${(f * 100).toInt()}"></progress>""" } ?: "") }
        ?: if (batch == null) """<span class="muted">${h(env.text("last_run_never"))}</span>""" else {
            val last = NwayHistory.sum(batch)
            val words = when {
                last.error == null -> h(runWords(batch, members)) + if (last.stopped) " · " + h(env.text("sync_stopped")) else ""
                else -> """<span class="${if (last.netError != null) "net" else "err"}">${h(last.error)}</span>""" + if (last.added + last.removed > 0) " · " + h(runWords(batch, members)) else ""
            }
            """<a href="/multi/$id/runs/${q(batch.first().id)}"><b>${h(Html.date(last.startedEpoch))}</b> · $words</a>"""
        }
    val paused = jobs.isNotEmpty() && jobs.none { it.enabled }
    val next = anchor?.let { Runner.nextRun(env.store.data, it) }?.let { " · ${th("web_next", h(Html.date(it)))}" } ?: ""
    val button = if (run != null) """<span class="muted">${if (runner.isGroupPaused(group.id)) th("sync_paused") else th("widget_running")}</span>""" else Html.postButton("/multi/$id/run", tx("shared_sync_now"))
    return """<div class="card" id="multi-${h(group.id)}"${Html.jobStyle(anchor?.color)}><h2 class="nway-what"><span aria-hidden="true">${if (NwayKind.of(members) == NwayKind.FROM_ONE) "→" else "⇄"}</span> ${h(multiLine(members))}</h2>
<p>$status</p><p class="muted">${h(anchor?.let { timingSaid(it) }.orEmpty())}${if (paused) " <span class=\"badge\">${th("web_paused")}</span>" else ""}$next</p>${if (run == null) continuesLine(jobs, "/multi/$id/continue") else ""}
<div class="actions">$button</div></div>"""
}

/** What waits for the person, above the playlists: a line and a button for each, and nothing when nothing does. */
private fun Web.needs(group: SharedGroup, members: List<Nway.Member>, run: NwayRun.State?, batches: List<List<SyncReport>>): String {
    val d = env.store.data
    fun report(j: SyncJob?) = j?.lastReportId?.let { rid -> d.reports.firstOrNull { it.id == rid } }
    fun line(m: Nway.Member, words: String, tone: String, notes: List<String>, to: String, button: String) =
        """<div class="nway-need"><div class="who">${logo(m.playlist.provider, 28)}<div><b>${h(memberName(m))}</b> · <span class="$tone">${h(words)}</span>${notes.joinToString("") { """<br><span class="muted">${h(it)}</span>""" }}</div></div><a class="button secondary" href="$to">${h(button)}</a></div>"""
    val lines = members.flatMap { m ->
        val failed = if (run != null) run.services.firstOrNull { it.member.down.id == m.down.id && it.phase == NwayRun.Phase.FAILED }?.result?.error
            // A sync turned off asks for nothing.
            else listOfNotNull(m.down, m.up).filter { it.enabled }.mapNotNull(::report).firstOrNull { !it.ok && !it.offline }?.error
        val out = Providers.byId(m.playlist.provider)?.let { !usable(it) } == true
        listOfNotNull(
            failed?.let { line(m, it, "err", emptyList(), if (out) "/connectors" else "/log", env.text(if (out) "sign_in_again" else "settings_log")) },
            if (run != null) null else waiting(group, m)?.let { (words, to) ->
                line(m, words, "wait", Nway.waitsWhy(d, m).ifEmpty { if (m.toConfirm) listOf(env.text("nway_to_confirm_note")) else emptyList() }, to, env.text("preview"))
            },
            if (run != null) null else report(m.down.takeIf { it.enabled })?.takeIf { it.unmatchedTracks.isNotEmpty() || it.reviewTracks.isNotEmpty() }?.let { rep ->
                val words = listOf(missingWords(rep.notFoundTracks.size, rep.refusedTracks.size), if (rep.reviewTracks.isEmpty()) "" else env.plural("widget_to_check", rep.reviewTracks.size, rep.reviewTracks.size)).filter { it.isNotEmpty() }.joinToString(" · ")
                line(m, words, "wait", emptyList(), "/syncs/${q(m.down.id)}/review/${q(rep.id)}", env.text("review_open"))
            },
            if (run != null) null else NwayHistory.keptOutNow(NwayHistory.parts(batches, m, 2)).takeIf { it > 0 }?.let { n ->
                line(m, env.plural("songs_kept_out_n", n, "$n"), "wait", emptyList(), "/multi/${q(group.id)}/last?member=${q(m.down.id)}#kept-out", env.text("show_details"))
            },
        )
    }
    return if (lines.isEmpty()) "" else """<section class="card nway-block out nway-needs"><h3>${h(env.text("nway_needs_you"))}</h3>${lines.joinToString("")}</section>"""
}

/** [rows] (HTML) as a list: the first twenty, and the rest behind "Show all". */
private fun Web.longList(rows: List<String>): String {
    fun ul(l: List<String>) = "<ul>" + l.joinToString("") { "<li>$it</li>" } + "</ul>"
    return if (rows.size <= LIST_FIRST) ul(rows) else ul(rows.take(LIST_FIRST)) + "<details><summary>${h(env.text("chooser_show_all", rows.size))}</summary>${ul(rows.drop(LIST_FIRST))}</details>"
}

private const val LIST_FIRST = 20

/** What one run did on one playlist, as lists of songs: added, removed, not found, refused, to add next time, and removals on hold with why. */
private fun Web.partLists(p: NwayHistory.Part, back: (Pair<SharedGroup, Nway.Member>)? = null): String {
    val sb = StringBuilder()
    fun list(title: String, tone: String, songs: List<String>, total: Int, notes: List<String> = emptyList()) {
        sb.append("""<h3 class="$tone">${h(title)}</h3>""")
        if (songs.isNotEmpty()) sb.append(longList(songs.map { h(it) }))
        if (total > songs.size) sb.append("""<p class="muted">${h(if (songs.isEmpty()) env.text("stat_list_unavailable") else env.text("stat_list_more", total - songs.size))}</p>""")
        notes.forEach { sb.append("""<p class="muted">${h(it)}</p>""") }
    }
    p.failed?.let { sb.append("""<p class="${if (it.netError != null) "net" else "err"}">${h(it.error)}</p>""") }
    if (p.quiet) sb.append("<p>${h(env.text("nway_last_nothing"))}</p>")
    if (p.added > 0) list(env.plural("songs_added_n", p.added, "+${p.added}"), "ok", p.addedTracks.map { "$it" }, p.added)
    if (p.removed > 0) list(env.plural("songs_removed_n", p.removed, "−${p.removed}"), "wait", p.removedTracks.map { "$it" }, p.removed)
    if (p.notFound.isNotEmpty()) list(env.plural("songs_not_found_n", p.notFound.size, "${p.notFound.size}"), "", p.notFound, p.notFound.size)
    if (p.refused.isNotEmpty()) list(env.text("pill_refused_count", p.refused.size), "", p.refused.map { (t, why) -> if (why.isBlank()) "$t" else "$t: $why" }, p.refused.size)
    if (p.waiting.isNotEmpty()) list(env.text("pill_not_added", p.waiting.size), "", p.waiting, p.waiting.size)
    if (p.held > 0 || p.heldWhy.isNotEmpty()) list(env.text("pill_held_back") + if (p.held > 0) ": ${p.held}" else "", "", emptyList(), 0, p.heldWhy)
    if (p.keptOut > 0) {
        // Each with the choice that keeps it out and, for the last run, the way back while that choice stands.
        val still = back?.let { (_, m) -> KeptOut.still(env, m, p.keptOutSongs.map { it.track.id }) }
        sb.append("""<h3${if (back != null) " id=\"kept-out\"" else ""}>${h(env.plural("songs_kept_out_n", p.keptOut, "${p.keptOut}"))}</h3>""")
        if (back != null && p.keptOutSongs.isNotEmpty()) sb.append("""<p class="muted">${h(env.text("kept_out_note", memberName(back.second)))}</p>""")
        if (p.keptOutSongs.isNotEmpty()) sb.append(longList(p.keptOutSongs.map { k ->
            val out = still?.let { k.track.id in it }
            val why = if (out == false) env.text("kept_out_done") else k.service?.let { env.text("kept_out_from", memberName(it, null)) } ?: env.text("saved_matches_tag_ignored")
            """${h("${k.track}")}<br><span class="${if (out == false) "ok" else "muted"}">${h(why)}</span>""" +
                if (out == true) " " + Html.postButton("/multi/${q(back!!.first.id)}/let-in", env.text("kept_out_let_in"), "secondary", mapOf("member" to back.second.down.id, "song" to k.track.id)) else ""
        }))
        if (p.keptOut > p.keptOutSongs.size) sb.append("""<p class="muted">${h(if (p.keptOutSongs.isEmpty()) env.text("stat_list_unavailable") else env.text("stat_list_more", p.keptOut - p.keptOutSongs.size))}</p>""")
    }
    if (p.notes.isNotEmpty()) list(env.text("log_notes_title"), "", emptyList(), 0, p.notes)
    return sb.toString()
}

/** "What the last sync did here": [m]'s playlist after the last run, then the runs before it, each opening the same way (the app's sheet). */
private fun Web.memberLastPage(r: Web.Req, group: SharedGroup, m: Nway.Member) {
    val parts = NwayHistory.parts(NwayHistory.batches(env.store.data.reports, multiMembers(group)), m)
    val body = StringBuilder(notice(r) + """<p><a href="/multi/${q(group.id)}">‹ ${h(group.name)}</a></p><div class="who nway-of">${logo(m.playlist.provider, 32)}<div><b>${h(memberName(m))}</b><br><span class="muted">${h(m.playlist.playlistName)}</span></div></div>""")
    val last = parts.firstOrNull()
    if (last == null) body.append("<p>${h(env.text("last_run_never"))}</p>")
    else body.append("""<div class="card"><p class="muted">${h(Html.date(last.at))}</p>${partLists(last, group to m)}${last.down?.takeIf { it.hasReview() }?.let { """<p><a href="/syncs/${q(m.down.id)}/review/${q(it.id)}">${h(env.text("review_open"))}</a></p>""" } ?: ""}</div>""")
    if (parts.size > 1) body.append("<h2>${h(env.text("nway_last_before"))}</h2>")
    for (p in parts.drop(1)) {
        val words = p.failed?.let { env.text(if (it.offline) "pill_stopped_offline" else "pill_error") } ?: partWords(p) ?: env.text("nway_last_no_changes")
        body.append("""<details class="card"><summary><b>${h(Html.date(p.at))}</b> · ${h(words)}</summary>${partLists(p)}</details>""")
    }
    send(r.ex, 200, page(env.text("nway_last_title"), body.toString()))
}

/** One run of the whole multi sync: its songs, each once with the playlists it changed on, those not found, and what failed where. */
private fun Web.multiRunPage(r: Web.Req, group: SharedGroup, batch: List<SyncReport>) {
    val members = multiMembers(group)
    val sum = NwayHistory.sum(batch)
    val body = StringBuilder("""<p><a href="/multi/${q(group.id)}">‹ ${h(group.name)}</a></p><p class="muted">${sum.durationMs / 1000} s · ${h(env.plural("setlists_songs", sum.sourceCount, sum.sourceCount))}${if (sum.stopped) " · " + h(env.text("sync_stopped")) else ""}</p>""")
    val parts = members.mapNotNull { m -> NwayHistory.parts(listOf(batch), m).firstOrNull()?.let { m to it } }
    for ((m, p) in parts) p.failed?.let { body.append("""<p class="${if (it.netError != null) "net" else "err"}"><b>${h(memberName(m))}</b>: ${h(it.error)}</p>""") }
    if (sum.error == null && sum.added + sum.removed == 0 && sum.unmatched.isEmpty()) body.append("<p>${h(env.text("nway_last_no_changes"))}</p>")
    for (kind in NwayChanges.Kind.entries) spread(batch, members, kind)?.let { body.append("<h2>${h(it)}</h2>").append(songCards(batch, members, kind).ifEmpty { """<p class="muted">${h(env.text("stat_list_unavailable"))}</p>""" }) }
    notFoundSpread(batch, members)?.let { words ->
        val where = parts.flatMap { (m, p) -> p.notFound.map { it to memberName(m) } }.groupBy({ it.first }, { it.second })
        body.append("<h2>${h(words)}</h2>")
        where.forEach { (song, on) -> body.append("""<div class="card song"><b>${h(song)}</b><br><span class="muted">${h(on.joinToString(", "))}</span></div>""") }
    }
    send(r.ex, 200, page("${group.name}: ${Html.date(sum.startedEpoch)}", body.toString()))
}

/** While it runs, where [m] stands: Waiting, Syncing, Done +a −r, Failed (the app's NwayRun phases). */
private fun Web.phaseLine(run: NwayRun.State?, m: Nway.Member): String {
    val s = run?.services?.firstOrNull { it.member.down.id == m.down.id } ?: return ""
    val text = when (s.phase) {
        NwayRun.Phase.WAITING -> """<span class="muted">${th("discover_wrapped_waiting")}</span>"""
        NwayRun.Phase.NOW -> """<span>${th("pill_running")}${s.job?.id?.let { SyncState.running.value[it] }?.let { p -> " · " + if (p.step == com.xlollx.songport.model.Progress.Step.NETWORK_RETRY) h(env.text("progress_network_retry", p.label.orEmpty(), (p.total - p.done).coerceAtLeast(0), p.attempt, p.attempts)) else h(progressSaid(p) ?: (p.step.name.lowercase().replace('_', ' ') + if (p.total > 0) " ${p.done}/${p.total}" else "")) }.orEmpty()}</span>"""
        NwayRun.Phase.DONE -> """<span class="ok">${th("lastfm_web_signin_check")}${s.result?.takeIf { it.added > 0 || it.removed > 0 }?.let { " +${it.added} −${it.removed}" }.orEmpty()}</span>"""
        NwayRun.Phase.FAILED -> """<span class="err">${th("web_lidarr_sec_failed")}${s.result?.error?.let { " · " + h(it) }.orEmpty()}</span>"""
        NwayRun.Phase.IDLE -> return ""
    }
    return """<br><span class="phase" data-phase="${s.phase.name.lowercase()}">$text</span>"""
}

/** The services of "Add a playlist" in the app's groups ([NwayPlaces]), those that can be there leading to [to] and the id, the others with the reason. */
private fun Web.servicesByPlace(equal: Boolean, to: String): String {
    val spots = NwayPlaces.of(env, multiConnectors().filter { usable(it) })
    fun group(title: String, list: List<NwayPlaces.Spot>, can: Boolean, more: String = "") = if (list.isEmpty() && more.isEmpty()) "" else """<section class="card nway-block"><h3>${h(env.text(title))}</h3>""" + list.joinToString("") { s ->
        val inside = """${logo(s.provider.id, 32)}<span><b>${h(s.provider.label(env))}</b>${s.why?.let { """<br><span class="muted">${h(it.text(env, s.provider.label(env)))}</span>""" } ?: ""}</span>"""
        if (can) """<a class="nway-pick" href="$to${q(s.provider.id)}">$inside</a>""" else """<div class="nway-pick off">$inside</div>"""
    } + more + "</section>"
    val by = spots.groupBy { it.place }
    val can = by[NwayPlaces.Place.EQUAL].orEmpty()
    val receive = by[NwayPlaces.Place.RECEIVES].orEmpty()
    val (own, others) = by[NwayPlaces.Place.NOT_HERE].orEmpty().partition { it.provider.requiresAuth }
    val radio = if (others.isEmpty()) "" else """<div class="nway-pick off"><span><b>${h(env.text("nway_charts_radio"))}</b><br><span class="muted">${h(env.text(if (equal) "nway_why_read_only" else "nway_why_read_only_start"))}</span></span></div>"""
    val friends = """<div class="nway-pick off"><span><b>${h(env.text("nway_friends_playlist"))}</b><br><span class="muted">${h(Why.NOT_YOURS.text(env, ""))}</span></span></div>"""
    return (if (equal) group("nway_can_equal", can, true) + group("nway_only_receive", receive, true) else group("nway_can_receive", can + receive, true)) + group("nway_cant_here", own, false, radio + friends)
}

/** The services "Copy from one" can start from, each leading to [to] and its id. */
private fun Web.startServices(list: List<MusicProvider>, to: String): String =
    """<section class="card nway-block"><h3>${h(env.text("nway_starts_here"))}</h3>${list.joinToString("") { """<a class="nway-pick" href="$to${q(it.id)}">${logo(it.id, 32)}<span><b>${h(it.label(env))}</b></span></a>""" }}</section>"""

/** "+ Add a playlist": the service first, then its playlist (or a new one named after the multi sync) and what it does. [instead]: in the place of that one, doing the same. */
private fun Web.multiAddPage(r: Web.Req, group: SharedGroup, instead: NwayEdit.Item? = null) {
    val back = "/multi/${q(group.id)}"
    val here = if (instead == null) "$back/add?service=" else "$back/change?member=${q(instead.downId.orEmpty())}&service="
    val title = env.text(if (instead == null) "nway_add" else "nway_change_playlist")
    val equal = formOf(group).equal
    val body = StringBuilder(notice(r))
    // The one "Copy from one" starts from: any that gives its songs, and never a new one, which has none.
    val starts = instead != null && !equal && instead.mode == NwayEdit.Mode.TWO_WAY
    val giving = if (starts) givingServices() else emptyList()
    val service = r.query["service"]?.let { Providers.byId(it) }?.takeIf { it in if (starts) giving else writableServices() }
    if (service == null) {
        body.append(if (starts) startServices(giving, here) else servicesByPlace(equal, here)).append("""<p><a class="button secondary" href="$back">${h(env.text("cancel"))}</a></p>""")
        return send(r.ex, 200, page(title, body.toString()))
    }
    val lists = runCatching { runBlocking { if (starts) givingLists(service) else offeredLists(service) } }
    lists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(service.label(env))}: ${h(it.message)}</div>""") }
    val taken = Nway.members(env.store.data.jobs, group.id).filter { it.playlist.provider == service.id }.mapNotNull { it.playlist.playlistId }.toSet()
    val fresh = service.canCreatePlaylists && !starts
    fun options(of: List<Playlist>) = of.joinToString("") { p -> """<option value="${h(p.id)}">${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>""" }
    val free = lists.getOrDefault(emptyList()).filter { it.id !in taken }
    // On a service that can be equal, the lists that can't (Liked songs it doesn't count) stand apart, each with why.
    val apart = if (starts || !equal || NwayEdit.Mode.TWO_WAY !in waysOf(service)) emptyMap() else free.mapNotNull { p -> roleOf(env, service, p).noEqual?.let { p to it.text(env, service.label(env)) } }.toMap()
    val opts = options(free.filter { it !in apart }) + if (apart.isEmpty()) "" else """<optgroup label="${h(env.text("nway_only_receive"))}">${options(apart.keys.toList())}</optgroup>"""
    val reasons = apart.entries.groupBy({ it.value }, { it.key.name }).entries.joinToString("") { (why, names) -> """<p class="muted"><b>${h(names.joinToString(", "))}</b>: ${h(why)}</p>""" }
    val hidden = if (instead == null) "" else """<input type="hidden" name="member" value="${h(instead.downId)}">"""
    body.append("""<form method="post" action="$back/${if (instead == null) "add" else "change"}" class="card"><input type="hidden" name="service" value="${h(service.id)}">$hidden
<div class="who">${logo(service.id, 32)}<b>${h(service.label(env))}</b></div>
<label for="nway-playlist">${th("editor_playlist")}</label><select id="nway-playlist" name="playlist" data-find>${if (fresh) """<option value="">${h(env.text("nway_new_playlist_named", group.name))}</option>""" else ""}$opts</select>$reasons
${if (instead == null) answers(service.id, null, if (equal && NwayEdit.Mode.TWO_WAY in waysOf(service)) NwayEdit.Mode.TWO_WAY else NwayEdit.Mode.KEEP) else ""}
${if (instead == null && equal) """<p class="muted">${h(env.text("nway_first_note", env.text("nway_first_time")))}</p>""" else ""}
${if (starts) "" else synologyField(service)}
<p class="pin"><button>${h(env.text(if (instead == null) "nway_add" else "save"))}</button> <a class="button secondary" href="$back">${h(env.text("cancel"))}</a></p></form>""")
    send(r.ex, 200, page(title, body.toString()))
}

/**
 * What the last run added or removed on the playlists, one row per song ([NwayChanges.group]):
 * "removed from 2: Deezer, TIDAL" or "removed from all 3", and per service the name it used.
 */
private fun Web.multiChanges(r: Web.Req, group: SharedGroup, added: Boolean) {
    val members = multiMembers(group)
    val d = env.store.data
    val batch = NwayHistory.batches(d.reports, members).lastOrNull().orEmpty()
    val kind = if (added) NwayChanges.Kind.ADDED else NwayChanges.Kind.REMOVED
    val songs = NwayChanges.group(NwayChanges.changes(d, batch, members, kind), members.map { it.down.id })
    val title = if (added) tx("web_name_added", group.name) else tx("web_name_removed", group.name)
    val body = StringBuilder("""<p><a href="/multi/${q(group.id)}">‹ ${h(group.name)}</a></p>""")
    if (songs.isEmpty()) body.append("""<p class="muted">${if (added) th("web_nothing_added_at_the_last_run") else th("web_nothing_removed_at_the_last_run")}</p>""")
    else body.append("""<p class="muted">${songs.sumOf { it.changes.size }.let { all -> if (added) thp("web_songs_additions_at_the_last_run", songs.size, songs.size, all, h(Html.date(batch.first().startedEpoch))) else thp("web_songs_removals_at_the_last_run", songs.size, songs.size, all, h(Html.date(batch.first().startedEpoch))) }}</p>""")
    body.append(songCards(batch, members, kind))
    send(r.ex, 200, page(title, body.toString()))
}

/** The songs [batch] added or removed ([kind]), a card each: the playlists it changed on, and what each service calls it. */
private fun Web.songCards(batch: List<SyncReport>, members: List<Nway.Member>, kind: NwayChanges.Kind): String {
    val added = kind == NwayChanges.Kind.ADDED
    val songs = NwayChanges.group(NwayChanges.changes(env.store.data, batch, members, kind), members.map { it.down.id })
    val byId = members.associateBy { it.down.id }
    val targets = members.drop(1).map { it.down.id }
    val body = StringBuilder()
    for (song in songs) {
        val n = song.members.size
        val summary = if (NwayChanges.everyTarget(song, targets)) (if (added) tx("web_added_to_all", n) else tx("web_removed_from_all", n))
            else (if (added) "${tx("web_added_to", n)} " else "${tx("web_removed_from", n)} ") + song.members.joinToString(", ") { id -> byId[id]?.let { memberName(it) } ?: id }
        body.append("""<div class="card song"><b>${h(song.name.artistLine)} — ${h(song.name.title)}</b><br><span class="muted">${h(summary)}</span>""")
        body.append("<details><summary>${th("web_on_each_service")}</summary><ul>")
        for (c in song.changes) {
            val m = c.member?.let { byId[it] } ?: continue
            body.append("<li>${h(memberName(m))}: ${h(c.track.artistLine)} — ${h(c.track.title)}</li>")
        }
        body.append("</ul></details></div>")
    }
    return body.toString()
}

// ------------------------------------------------------------------ making one

/**
 * "Multi sync" of the New sync form, with the app's choice at the top. "Copy from one": the service
 * it starts from first, then its playlist and those that receive. "Keep them equal": the playlists at once.
 */
private fun Web.multiNew(r: Web.Req) {
    val body = StringBuilder(notice(r))
    val writable = writableServices()
    val sent = NewSyncForm(parsePairs(r.ex.requestURI.rawQuery.orEmpty()))
    val equal = sent.multi == NewSyncForm.Kind.EQUAL
    val typed = sent.arrived(sent.multi, writable.map { it.id }.toSet())
    val all = givingServices()
    val title = env.text("nway_editor_new")
    if (all.isEmpty()) return send(r.ex, 200, page(title, body.append("""<div class="card">${th("web_connect_a_service_first_services", """<a href="/connectors">""")}</div>""").toString()))
    val src = if (equal || !typed.chosen("src")) null else Providers.byId(typed["src"])?.takeIf { it in all }
    if (!equal && src == null) {
        body.append(newSyncKinds("one", link = typed))
        // What else was typed waits for the start to be chosen; the destination that was only shown stays that.
        val rest = listOf(typed.query("src", "srcPlaylist", NewSyncForm.OPEN), if (typed["dst"].isNotEmpty() && !typed.chosen("dst")) "${NewSyncForm.OPEN}=dst" else "").filter { it.isNotEmpty() }
        body.append(startServices(all, h("/multi/new?" + rest.joinToString("") { "$it&" } + "src=")))
        return send(r.ex, 200, page(title, body.toString()))
    }
    val sb = StringBuilder("""<form method="post" action="/multi">${NewSyncForm.ENTER}${newSyncKinds(if (equal) "equal" else "one")}""")
    val own = setOf("target", "kind", "synologyAck", "name", "every", "at", "day") + if (equal) emptySet() else setOf("src", "srcPlaylist")
    sb.append(typed.hidden { it in own || NewSyncForm.isService(it) })
    if (src != null) {
        val srcLists = runCatching { runBlocking { givingLists(src) } }
        srcLists.exceptionOrNull()?.let { body.append("""<div class="card err">${h(src.label(env))}: ${h(it.message)}</div>""") }
        sb.append("""<input type="hidden" name="src" value="${h(src.id)}"><section class="card nway-block"><h3>${h(env.text("nway_starts_here"))}</h3><div class="who">${logo(src.id, 32)}<b>${h(src.label(env))}</b></div>
<label for="nway-start">${h(env.text("nway_choose_start"))}</label><select id="nway-start" name="srcPlaylist" data-find required>${srcLists.getOrDefault(emptyList()).joinToString("") { p ->
            """<option value="${h(p.id)}"${if (p.id == typed["srcPlaylist"]) " selected" else ""}>${h(p.name)}${if (p.trackCount >= 0) " (${p.trackCount})" else ""}</option>"""
        }}</select></section><div class="nway-down" aria-hidden="true">↓</div>""")
    } else sb.append("""<input type="hidden" name="kind" value="equal">""")
    // Each service with its playlist and its question, folded until it is ticked where the browser can. The ticked ones first, in their order.
    val ticked = typed.targets
    fun services(list: List<MusicProvider>, start: NwayEdit.Mode) = list.sortedBy { p -> ticked.indexOf(p.id).let { if (it < 0) ticked.size else it } }.joinToString("") { p ->
        val read = runCatching { runBlocking { offeredLists(p) } }
        val lists = read.getOrNull() ?: return@joinToString """<p class="err">${h(p.label(env))}: ${h(read.exceptionOrNull()?.message)}</p>"""
        val k = h(p.id)
        """<div class="nway-row nway-tick"><label class="check"><input type="checkbox" name="target" value="$k"${if (p.id in ticked) " checked" else ""}> ${logo(p.id, 28)} <b>${h(p.label(env))}</b></label><div class="nway-more">
<label>${th("editor_playlist")}</label><select name="pl.$k" data-find aria-label="${th("web_playlist", h(p.label(env)))}">${if (p.canCreatePlaylists) """<option value="">${h(env.text("nway_new_playlist"))}</option>""" else ""}${lists.joinToString("") { pl -> """<option value="${h(pl.id)}"${if (pl.id == typed["pl.${p.id}"]) " selected" else ""}>${h(pl.name)}</option>""" }}</select>
${answers(p.id, null, wayOf(typed["way.${p.id}"]) ?: start, "way.$k")}${synologyField(p, optional = true)}</div></div>"""
    }
    val spots = NwayPlaces.of(env, writable)
    if (equal) {
        val (can, receive) = spots.partition { it.place == NwayPlaces.Place.EQUAL }
        sb.append("""<section class="card nway-block edge"><h3>${h(env.text("nway_update_each_other"))}</h3>${services(can.map { it.provider }, NwayEdit.Mode.TWO_WAY)}</section>""")
        if (receive.isNotEmpty()) sb.append("""<div class="nway-down" aria-hidden="true">↓</div><section class="card nway-block"><h3>${h(env.text("nway_only_receive"))}</h3>${services(receive.map { it.provider }, NwayEdit.Mode.KEEP)}</section>""")
        sb.append("""<p class="card">${h(env.text("nway_first_note", env.text("nway_first_time")))}</p>""")
    } else sb.append("""<section class="card nway-block"><h3>${h(env.text("nway_receive"))}</h3>${services(spots.map { it.provider }, NwayEdit.Mode.KEEP)}</section>""")
    sb.append("""<section class="card nway-block"><h3>${h(env.text("editor_step_options"))}</h3><label for="nway-name">${h(env.text("editor_name"))}</label><input type="text" id="nway-name" name="name" maxlength="${com.xlollx.songport.shared.Invite.MAX_NAME}" value="${h(typed["name"])}">
${timingFields(typedTiming(typed))}</section>
<p class="pin"><button>${h(env.text("nway_create_sync"))}</button> <a class="button secondary" href="${if (equal) "/" else "/multi/new"}">${h(env.text("cancel"))}</a></p></form>""")
    body.append(sb)
    send(r.ex, 200, page(title, body.toString()))
}

/** The timing typed in [form], for the fields that show it; null when none was. */
internal fun typedTiming(form: NewSyncForm): SyncJob? {
    val every = form["every"].toIntOrNull() ?: return null
    val nowhere = com.xlollx.songport.model.PlaylistRef("", null, "")
    return Timing.apply(SyncJob("", "", nowhere, nowhere), every, form["at"], form.fields.filter { it.first == "day" }.mapNotNull { it.second.toIntOrNull() })
}

/** The form of [multiNew] as a [MultiSpec]: playlists checked against what the services list. */
internal fun Web.multiSpecOf(r: Web.Req): MultiSpec {
    val equal = r.form["kind"] == "equal"
    val start = if (equal) null else {
        val src = Providers.byId(r.form["src"].orEmpty())?.takeIf { usable(it) } ?: throw IllegalArgumentException(env.text("nway_need_start"))
        startItem(src, r.form["srcPlaylist"].orEmpty())
    }
    val others = r.rawForm.filter { it.first == "target" }.map { it.second }.distinct().map { sid ->
        val p = Providers.byId(sid)?.takeIf { it in writableServices() } ?: throw IllegalArgumentException(tx("web_cant_be_written_to", sid))
        val mode = wayOf(r.form["way.$sid"]) ?: if (equal) NwayEdit.Mode.TWO_WAY else NwayEdit.Mode.KEEP
        (r.form["pl.$sid"]?.ifBlank { null }?.let { targetItem(p, it).copy(asked = agreed(r).takeIf { mode == NwayEdit.Mode.EXACT }) } ?: NwayEdit.Item(p.id, null, "", owned = true)).copy(mode = mode)
    }
    // Among equals the engine starts from the first that has songs already; which one it is makes no difference to them.
    val form = NwayForm(listOfNotNull(start) + others, equal)
    missingIn(form, "")?.let { throw IllegalArgumentException(it) }
    val draft = form.draft("")
    val timed = withTiming(SyncJob("", "", com.xlollx.songport.model.PlaylistRef("", null, ""), com.xlollx.songport.model.PlaylistRef("", null, "")), r)
    return MultiSpec(r.form["name"].orEmpty().ifBlank { draft.source!!.name }, draft.source!!, draft.targets,
        Timing.interval(timed), timed.at, timed.days)
}

/** Synology in a multi sync is written to: the form's "I understand" is needed for it. */
private fun Web.requireSynologyAck(r: Web.Req, services: List<String>) {
    if (services.any { writesToSynology(Providers.byId(it)) } && r.form["synologyAck"] != "on")
        throw IllegalArgumentException(env.text("synology_write_warning_body") + " " + env.text("synology_write_understand") + "?")
}

private fun Web.multiCreate(r: Web.Req) {
    // Refused, or not agreed to: the form again, as it was sent.
    val back = "/multi/new?" + NewSyncForm(r.rawForm).query(EXACT_OK)
    val exact = r.rawForm.filter { it.first == "target" && wayOf(r.form["way.${it.second}"]) == NwayEdit.Mode.EXACT }.map { it.second to r.form["pl.${it.second}"] }.distinct()
    if (exact.isNotEmpty() && asksExact(r, "/multi", h(back), env.text("nway_editor_new"), env.text("nway_create_sync"), exact)) return
    val group = runCatching { createMulti(multiSpecOf(r).also { requireSynologyAck(r, it.targets.map { t -> t.provider }) }) }.getOrElse { return redirect(r.ex, "$back&err=${q(it.message ?: it.javaClass.simpleName)}") }
    // The first sync, as the app's "Create and sync".
    runner.startGroup(group)
    redirect(r.ex, "/multi/${q(group.id)}?ok=${q(tx("web_multi_sync_created_the_first_sync"))}")
}
