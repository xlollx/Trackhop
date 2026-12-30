package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ParallelRuns
import com.xlollx.songport.sync.SyncEngine
import java.util.UUID

/**
 * One playlist kept the same on three or more of the user's own services. It is a shared playlist
 * with no one else in it: a group on this device only ([Invite.LOCAL]), whose list is the hub, and
 * one member per playlist, each synced with the hub by the ordinary syncs a shared playlist uses.
 *
 *  - A main member is a two-way pair with removals (hub into playlist, playlist into hub): what is
 *    added or removed there reaches the hub, and from the hub every other member.
 *  - A member that follows is one sync, hub into playlist; its own changes go nowhere. It keeps
 *    what the user adds there, and loses only what the hub gave it once the hub drops it ("Keep my
 *    additions", the default), or is an exact copy (mirroring removals).
 *
 * Members never sync with each other, only with the hub, so a change has one way to each playlist
 * and nothing bounces (chained pairs A→B, B→C, C→A echo because they make a circle). The hub lists
 * tracks by name and ISRC, not by a service's id: a song one service does not have stays in the hub
 * and on the others, and waits in that member's review.
 */
object Nway {
    /** A playlist of the group: [down] brings the hub into it, [up] (main members only) sends its changes to the hub. */
    data class Member(val playlist: PlaylistRef, val down: SyncJob, val up: SyncJob?) {
        val main: Boolean get() = up != null
        /** A follower that keeps the user's own additions; false for an exact copy and for a main member. */
        val keepMine: Boolean get() = up == null && down.twoWayRemovals
    }

    /**
     * [job] brings an N-way hub into a follower that keeps its additions: marked by two-way removals
     * with no other half, which no other sync has. The engine then runs it as the half of a pair
     * whose way back never runs: nothing of the playlist reaches the hub.
     */
    fun keepsMine(env: Env, job: SyncJob): Boolean = job.twoWayRemovals && job.linkedJobId == null && isHub(env, job.source)

    fun isGroup(group: SharedGroup): Boolean = group.transport == Invite.LOCAL

    /** [ref] is the hub of an N-way group. */
    fun isHub(env: Env, ref: PlaylistRef): Boolean =
        ref.provider == SharedProvider.ID && ref.playlistId?.let { SharedGroups.group(env, it) }?.let { isGroup(it) } == true

    fun groups(env: Env): List<SharedGroup> = env.store.data.groups.filter { isGroup(it) }

    fun members(env: Env, group: SharedGroup): List<Member> = members(env.store.data.jobs, group.id)

    /** The members of the group [groupId] among [all] the syncs, in the list's order. */
    fun members(all: List<SyncJob>, groupId: String): List<Member> {
        val jobs = all.filter { SharedGroups.sharedSide(it) == groupId }
        return jobs.filter { it.source.provider == SharedProvider.ID }
            .map { down -> Member(down.target, down, jobs.firstOrNull { it.id == down.linkedJobId }) }
    }

    /**
     * The songs that left the listing of [m]'s playlist and may have been removed by nobody ([com.xlollx.songport.sync.HiddenSongs.waiting]), or that its service no longer has ([com.xlollx.songport.data.PairState.lost]):
     * they stay on the others, and the preview of its sync towards the group ([Member.up]) is where the user lets them go.
     */
    fun inDoubt(d: StoreData, m: Member, now: Long = System.currentTimeMillis()): Int {
        val state = m.up?.let { FileStore.pairState(d, it) } ?: return 0
        // One let go in the preview has left the common state, and its mark goes with the next run.
        return (state.hidden.waiting(now) + state.lost[FileStore.sideKey(m.playlist.provider, m.playlist.playlistId)].orEmpty().filterValues { it }.keys).takeIf { it.isNotEmpty() }?.let { ids -> state.links.entries.flatMapTo(HashSet()) { listOf(it.key, it.value) }.count { it in ids } } ?: 0
    }

    /** Why songs of [m] wait ([SyncReport.heldWhy]): as its last runs said it, or the last one that read the playlist while songs of it are [inDoubt]. */
    fun waitsWhy(d: StoreData, m: Member, now: Long = System.currentTimeMillis()): List<String> {
        val last = listOfNotNull(m.down, m.up).flatMap { j -> d.reports.firstOrNull { it.id == j.lastReportId }?.heldWhy.orEmpty() }.distinct()
        return if (last.isNotEmpty() || inDoubt(d, m, now) == 0) last else d.reports.firstOrNull { it.jobId == m.up?.id && it.heldWhy.isNotEmpty() }?.heldWhy.orEmpty()
    }

    /**
     * The sync of [m] with something for the person to say yes to, whose preview settles it; null for none. An exact copy
     * nobody agreed to, removals held back, songs [inDoubt], and any other reason its last run gave ([SyncReport.heldWhy]):
     * whatever the reason is, but songs that were in doubt and are settled since do not come back with the run's words.
     * A sync turned off asks for nothing.
     */
    fun waitsAt(d: StoreData, m: Member, now: Long = System.currentTimeMillis()): SyncJob? {
        fun last(j: SyncJob?) = j?.let { d.reports.firstOrNull { r -> r.id == it.lastReportId } }
        val down = m.down.takeIf { it.enabled }
        val up = m.up?.takeIf { it.enabled }
        if (down != null && (m.toConfirm || (last(down)?.heldBack ?: 0) > 0)) return down
        if (up != null && ((last(up)?.heldBack ?: 0) > 0 || inDoubt(d, m, now) > 0)) return up
        val settled = up?.let { FileStore.pairState(d, it) }?.hidden?.songs?.isNotEmpty() == true
        return listOfNotNull(up, down).firstOrNull { last(it)?.heldWhy?.isNotEmpty() == true }?.takeIf { !settled }
    }

    /**
     * How many songs the playlist of the exact copy [job] counts, where its service [listed] fewer and does not name the others: some may be
     * its own. No run can take that copy for confirmed ([SyncJob.unconfirmedExact]), so where the preview has no song to list, the user says it there.
     * Null where every song is listed, or the count is not known.
     */
    suspend fun countsMore(env: Env, job: SyncJob, listed: Int): Int? {
        val p = Providers.byId(job.target.provider) ?: return null
        val id = job.target.playlistId ?: return null
        val declared = runCatching { p.playlists(env).firstOrNull { it.id == id }?.trackCount }.getOrNull() ?: -1
        return maxOf(declared, listed + p.leftOut(id).coerceAtLeast(0)).takeIf { com.xlollx.songport.sync.HiddenSongs.unnamed(it - listed, p.stillCounted(id)) > 0 }
    }

    /**
     * The member the group's one card stands for, its source: the one of [SharedGroup.jobId] (the
     * sync that brings the group to it) while it is still a main member, else the first main one.
     */
    fun source(group: SharedGroup, members: List<Member>): Member? =
        members.firstOrNull { it.down.id == group.jobId && it.main } ?: members.firstOrNull { it.main }

    /**
     * The service [job]'s songs come from, as the person knows it: for a sync of a multi sync, whose
     * source is the group's hub, the service of the group's source; for any other sync its own
     * source. Null where it is not known (a hub with no group, or no source left).
     */
    fun sourceOf(d: StoreData, job: SyncJob): String? {
        if (job.source.provider != SharedProvider.ID) return job.source.provider
        val g = d.groups.firstOrNull { it.id == job.source.playlistId && isGroup(it) } ?: return null
        return source(g, members(d.jobs, g.id))?.playlist?.provider
    }

    /**
     * [job] would bring the list back to the playlist the others only copy from ([SharedGroup.copyOnly]):
     * it stands for the group in the lists, and writes nothing there.
     */
    fun onlyRead(env: Env, job: SyncJob): Boolean {
        if (job.source.provider != SharedProvider.ID) return false
        val g = SharedGroups.group(env, job.source.playlistId ?: return false)?.takeIf { it.copyOnly && isGroup(it) } ?: return false
        return members(env, g).filter { it.main }.singleOrNull()?.down?.id == job.id
    }

    /**
     * [after], a change of [before]: its one main member is only read from now on where the user changed
     * who gives, or asked for it ([asked]). The same main member as before stays what it was: a
     * group made before 2.5.0 goes on writing to its source, whatever else is changed in it.
     */
    fun marked(before: StoreData, after: StoreData, groupId: String, asked: Boolean = false): StoreData {
        val g = after.groups.firstOrNull { it.id == groupId && isGroup(it) } ?: return after
        fun mains(d: StoreData) = members(d.jobs, groupId).filter { it.main }.mapTo(HashSet()) { it.down.id }
        val now = mains(after)
        val changed = now != mains(before)
        val copy = if (now.size == 1) asked || g.copyOnly || changed else g.copyOnly && !changed
        return if (copy == g.copyOnly) after else after.copy(groups = after.groups.map { if (it.id == groupId) it.copy(copyOnly = copy) else it })
    }

    // ------------------------------------------------------------------ the card's sync
    //
    // In the Syncs list a group is one card like any other: the sync that brings the group to its
    // source (the "anchor") stands for it there, with its colour, style, label, tags, star and place
    // in the list. The group's other syncs are behind it.

    /** The sync that stands for [group] in the list: its source's, when the group has one. */
    fun anchor(d: StoreData, group: SharedGroup): SyncJob? = source(group, members(d.jobs, group.id))?.down

    /** Every group of the user's own playlists by the id of the sync that stands for it. */
    fun anchors(d: StoreData): Map<String, SharedGroup> =
        d.groups.filter { isGroup(it) }.mapNotNull { g -> anchor(d, g)?.let { it.id to g } }.toMap()

    /** The group [job] stands for in the list; null for any other sync. */
    fun anchored(d: StoreData, job: SyncJob): SharedGroup? {
        val gid = SharedGroups.sharedSide(job) ?: return null
        val g = d.groups.firstOrNull { it.id == gid && isGroup(it) } ?: return null
        return g.takeIf { anchor(d, it)?.id == job.id }
    }

    /** Every sync of a group of the user's own playlists (a multi sync): all behind the group's one card. */
    fun memberJobIds(d: StoreData): Set<String> {
        val ids = d.groups.filter { isGroup(it) }.mapTo(HashSet()) { it.id }
        if (ids.isEmpty()) return emptySet()
        return d.jobs.filter { SharedGroups.sharedSide(it) in ids }.mapTo(HashSet()) { it.id }
    }

    /**
     * The syncs a list shows as syncs: the classic ones and one per multi sync (its [anchor], which
     * stands for the group), without the syncs behind a card. [behindCards]: the syncs a platform puts
     * behind a card of its own besides ([memberJobIds] by default; the app adds its collections').
     */
    fun listedSyncs(d: StoreData, behindCards: Set<String> = memberJobIds(d)): List<SyncJob> {
        val hidden = if (behindCards.isEmpty()) behindCards else behindCards - anchors(d).keys
        return if (hidden.isEmpty()) d.syncs else d.syncs.filter { it.id !in hidden }
    }

    /** The syncs of [groupId], the one that stands for it included. */
    fun jobsOf(d: StoreData, groupId: String): List<SyncJob> = d.jobs.filter { SharedGroups.sharedSide(it) == groupId }

    /** What a card looks like and where it is: this is what follows the source when it changes. */
    private fun hasLook(j: SyncJob) = j.color != null || j.label != null || j.tags.isNotEmpty() || j.accentStyle != null || j.routeGlow != null || j.favorite

    private fun styled(j: SyncJob, like: SyncJob?) = j.copy(
        color = like?.color, label = like?.label, tags = like?.tags.orEmpty(), accentStyle = like?.accentStyle, routeGlow = like?.routeGlow, favorite = like?.favorite ?: false,
    )

    /**
     * [d] with the sync [toDownId] standing for the group in place of the one that did: it takes the
     * card's colour, style, label, tags, star and place in the list, and the group points to it.
     */
    fun reanchored(d: StoreData, groupId: String, toDownId: String): StoreData {
        val g = d.groups.firstOrNull { it.id == groupId } ?: return d
        val to = d.jobs.firstOrNull { it.id == toDownId && SharedGroups.sharedSide(it) == groupId } ?: return d
        val twin = to.linkedJobId ?: g.twinId
        val groups = d.groups.map { if (it.id == groupId) it.copy(jobId = to.id, twinId = twin) else it }
        val named = d.jobs.firstOrNull { it.id == g.jobId && SharedGroups.sharedSide(it) == groupId }
        // A group from 2.1.0 may still name a follower while its card stands on another sync: the look is
        // taken from the sync that has one, and a card already on [to] only gets the group pointing to it.
        val from = named?.takeIf { hasLook(it) }
            ?: d.jobs.firstOrNull { it.id != to.id && SharedGroups.sharedSide(it) == groupId && it.target.provider != SharedProvider.ID && hasLook(it) }
            ?: named
        if (from == null || from.id == to.id || (!hasLook(from) && hasLook(to))) return d.copy(groups = groups)
        val moved = d.jobs.filter { it.id != to.id }.flatMap { if (it.id == from.id) listOf(styled(to, from), styled(from, null)) else listOf(it) }
        return d.copy(groups = groups, jobs = moved)
    }

    /** [d] with the group pointing to its source ([source]): after a member left or changed its role. */
    fun settled(d: StoreData, groupId: String): StoreData {
        val g = d.groups.firstOrNull { it.id == groupId } ?: return d
        val src = source(g, members(d.jobs, groupId)) ?: return d
        return if (src.down.id == g.jobId && (src.up?.id ?: g.twinId) == g.twinId) d else reanchored(d, groupId, src.down.id)
    }

    // ------------------------------------------------------------------ changes, each one change of the store
    //
    // Each answers the whole data with the change made, for FileStore.update or commit: a member
    // comes, goes or changes its role with all its syncs or with none.

    /** When a member's syncs run: all the syncs of a group share it. */
    private fun timed(j: SyncJob, like: SyncJob?): SyncJob = if (like == null) j else j.copy(
        schedule = like.schedule, everyMinutes = like.everyMinutes, at = like.at, days = like.days, scheduleId = like.scheduleId,
        wifiOnly = like.wifiOnly, enabled = like.enabled, scheduledOn = like.scheduledOn,
    )

    /**
     * [d] with one more member of [group], [ref]: a main member's pair, or a follower's one sync
     * ([keepMine] or an exact copy). It runs when [like] does (a sync of the group), else by [schedule].
     * [onlyGives]: a main member the others copy from, none of them two-way: it needs no more than to be read.
     */
    fun withMember(
        d: StoreData, group: SharedGroup, ref: PlaylistRef, main: Boolean, keepMine: Boolean = true, like: SyncJob? = null, schedule: Schedule = Schedule.EVERY_6H,
        downId: String = UUID.randomUUID().toString(), upId: String = UUID.randomUUID().toString(), onlyGives: Boolean = false,
    ): StoreData {
        usable(ref)
        fits(ref, main, keepMine, onlyGives)
        require(members(d.jobs, group.id).none { it.down.id != downId && it.playlist.provider == ref.provider && it.playlist.playlistId == ref.playlistId }) { "Already in the group" }
        val (down, up) = SharedGroups.jobsFor(group.copy(jobId = downId, twinId = upId), ref)
        // Told apart in reports and notifications by the member's service, and Liked songs by its name.
        val name = "${group.name} · ${Providers.byId(ref.provider)?.displayName ?: ref.provider}" +
            if (NwayEdit.isLiked(ref.playlistId)) " · " + ref.playlistName.ifBlank { "Liked songs" } else ""
        val jobs = if (main) listOf(timed(down.copy(name = name, schedule = schedule), like), timed(up.copy(name = "$name ↔", schedule = schedule), like))
            else listOf(timed(follower(down.copy(name = name, schedule = schedule), keepMine), like))
        return HubChoices.handedOver(d.copy(jobs = d.jobs.filter { it.id != downId && it.id != upId } + jobs), group.id)
    }

    /** [d] without the member whose sync is [downId]; the group then stands on its source ([settled]). A group keeps a main member. */
    fun withoutMember(d: StoreData, groupId: String, downId: String): StoreData {
        val all = members(d.jobs, groupId)
        val m = all.firstOrNull { it.down.id == downId } ?: return d
        require(!m.main || all.count { it.main } > 1) { "A group needs a main member" }
        val g = d.groups.firstOrNull { it.id == groupId }
        // The card's style and place go to the next source before its sync goes.
        val next = if (g != null && g.jobId == downId) all.firstOrNull { it.main && it.down.id != downId }?.let { reanchored(d, groupId, it.down.id) } ?: d else d
        return settled(listOfNotNull(m.down.id, m.up?.id).fold(next) { acc, id -> FileStore.withoutJob(acc, id) }, groupId)
    }

    /**
     * [d] with the member whose sync is [downId] a main member or a follower ([keepMine] or an exact
     * copy). The sync that brings the hub in stays the same one (its review, its history).
     * [onlyGives] as [withMember] has it.
     */
    fun withRole(d: StoreData, groupId: String, downId: String, main: Boolean, keepMine: Boolean = true, upId: String = UUID.randomUUID().toString(), onlyGives: Boolean = false): StoreData {
        val g = d.groups.firstOrNull { it.id == groupId } ?: return d
        val all = members(d.jobs, groupId)
        val m = all.firstOrNull { it.down.id == downId } ?: return d
        if (main != m.main || (!main && keepMine != m.keepMine)) fits(m.playlist, main, keepMine, onlyGives)
        val down = m.down
        // What a follower remembered of the group, under its own id alone, is not the new role's state.
        fun forgotten(x: StoreData) = x.copy(pairStates = x.pairStates - FileStore.pairKey(down.id, down.linkedJobId ?: down.id))
        return when {
            main && !m.main -> {
                val up = SharedGroups.jobsFor(g.copy(jobId = down.id, twinId = upId), down.target).second
                val n = forgotten(d)
                // Its other half right after it, behind the same card.
                n.copy(jobs = n.jobs.flatMap {
                    if (it.id == down.id) listOf(down.copy(linkedJobId = upId, twoWayRemovals = true, mirrorRemovals = false), timed(up.copy(name = "${down.name} ↔"), down)) else listOf(it)
                })
            }
            !main && m.main -> {
                require(all.count { it.main } > 1) { "A group needs a main member" }
                val n = m.up?.let { FileStore.withoutJob(d, it.id) } ?: d
                settled(n.copy(jobs = n.jobs.map { if (it.id == down.id) follower(down, keepMine) else it }), groupId)
            }
            // Kept again later, it starts from what the playlist and the group hold then.
            !main && m.keepMine != keepMine -> forgotten(d).let { n -> n.copy(jobs = n.jobs.map { if (it.id == down.id) follower(down, keepMine) else it }) }
            else -> d
        }
    }

    /**
     * [d] with the member whose sync is [downId] as the group's source: a main member if it was not,
     * and the one the card stands on. The source it takes the place of stays a main member (what
     * changes there still reaches the others) until the user says otherwise.
     */
    fun withSource(d: StoreData, groupId: String, downId: String, onlyGives: Boolean = false): StoreData =
        reanchored(withRole(d, groupId, downId, main = true, onlyGives = onlyGives), groupId, downId)

    /**
     * A new group of [members] (a playlist, and whether it is a main member), each an existing
     * playlist; at least one is main. Nothing is written to any service until the first run: then
     * the main members' tracks are merged into the hub, and every member gets the hub's. Followers
     * keep their additions; [setKeepMine] makes one an exact copy.
     */
    fun create(env: Env, name: String, members: List<Pair<PlaylistRef, Boolean>>, schedule: Schedule = Schedule.EVERY_6H): SharedGroup {
        // Offered from Trackhop 1.18; a group that exists keeps running without it.
        check(Features.v2) { "Not available in this version" }
        val first = requireNotNull(members.firstOrNull { it.second }) { "A group needs a main member" }
        members.forEach { usable(it.first) }
        require(members.map { it.first.provider to it.first.playlistId }.toSet().size == members.size) { "The same playlist twice" }
        val group = SharedGroups.create(env, name, "", "", "", "", first.first, Invite.LOCAL)
        // The first main member's pair and all the others, as one change.
        env.store.update { d ->
            val start = withMember(d, group, first.first, true, schedule = schedule, downId = group.jobId, upId = group.twinId, onlyGives = members.count { it.second } == 1)
            marked(d, members.filter { it !== first }.fold(start) { acc, (ref, main) -> withMember(acc, group, ref, main, schedule = schedule) }, group.id, asked = members.count { it.second } == 1)
        }
        log(env, group.id, "created, ${members.size} members: " + members.joinToString(", ") { (ref, main) -> "${who(ref)} ${role(main, true)}" })
        return SharedGroups.group(env, group.id) ?: group
    }

    /**
     * Adds [ref] to [group]. A main member's own tracks join the group on the next run; a follower gets the group's, and keeps its own unless [keepMine] is off.
     * It runs as the group does ([anchor]): its timing, days and time, saved schedule, Wi-Fi only, and paused when the group is; [schedule] only for a group with no sync.
     */
    fun add(env: Env, group: SharedGroup, ref: PlaylistRef, main: Boolean, schedule: Schedule = Schedule.EVERY_6H, keepMine: Boolean = true) {
        check(Features.v2) { "Not available in this version" }
        usable(ref)
        require(members(env, group).none { it.playlist.provider == ref.provider && it.playlist.playlistId == ref.playlistId }) { "Already in the group" }
        env.store.update { d -> marked(d, withMember(d, group, ref, main, keepMine, like = anchor(d, group) ?: jobsOf(d, group.id).firstOrNull(), schedule = schedule), group.id) }
        log(env, group.id, "member added: ${who(ref)} ${role(main, keepMine)}")
    }

    /** Takes [member] out of [group]; its playlist stays as it is. Answers the ids of the syncs removed, for the platform to cancel their schedules. */
    fun remove(env: Env, group: SharedGroup, member: Member): List<String> {
        require(!member.main || members(env, group).count { it.main } > 1) { "A group needs a main member" }
        env.store.update { d -> marked(d, withoutMember(d, group.id, member.down.id), group.id) }
        log(env, group.id, "member removed: ${who(member.playlist)} ${role(member)}")
        return listOfNotNull(member.down.id, member.up?.id)
    }

    /** [d] with the exact copy that the sync [downId] makes agreed to: the songs only its playlist has may go. */
    fun agreed(d: StoreData, downId: String): StoreData =
        if (d.jobs.none { it.id == downId && it.unconfirmedExact }) d else d.copy(jobs = d.jobs.map { if (it.id == downId) it.copy(unconfirmedExact = false) else it })

    /** Makes [member] a main member or a follower ([keepMine] or an exact copy). The sync that brings the hub in stays the same one (its review, its history). */
    fun setMain(env: Env, group: SharedGroup, member: Member, main: Boolean, keepMine: Boolean = true) {
        if (member.main == main) return
        env.store.job(member.down.id) ?: return
        if (!main) require(members(env, group).count { it.main } > 1) { "A group needs a main member" }
        env.store.update { d -> marked(d, withRole(d, group.id, member.down.id, main, keepMine), group.id) }
        log(env, group.id, "role changed: ${who(member.playlist)} ${role(member)} -> ${role(main, keepMine)}")
    }

    /**
     * A follower's choice: keep the user's own additions there ([keep]) or an exact copy of the group.
     * [asked]: the user was told that the songs only that playlist has go; if not, they wait ([SyncJob.unconfirmedExact]).
     */
    fun setKeepMine(env: Env, member: Member, keep: Boolean, asked: Boolean = false) {
        if (member.main || member.keepMine == keep) return
        val down = env.store.job(member.down.id) ?: return
        val gid = SharedGroups.sharedSide(down) ?: return
        env.store.update { d -> withRole(d, gid, down.id, main = false, keepMine = keep).let { if (asked) agreed(it, down.id) else it } }
        log(env, gid, "role changed: ${who(member.playlist)} ${role(member)} -> ${role(false, keep)}")
    }

    /** Makes [member] the group's source ([withSource]). */
    fun setSource(env: Env, group: SharedGroup, member: Member) {
        env.store.update { d -> marked(d, withSource(d, group.id, member.down.id), group.id) }
        log(env, group.id, "source changed: ${who(member.playlist)}, was ${role(member)}")
    }

    /** A member's role as the log says it: main, or a follower that keeps its additions or is an exact copy. */
    fun role(main: Boolean, keepMine: Boolean): String = if (main) "main" else if (keepMine) "follows-keep" else "follows-exact"
    fun role(member: Member): String = role(member.main, member.keepMine)

    /** A member as the log names it: its service, and "liked songs" for that list (never a playlist's own name). */
    fun who(provider: String, playlistId: String?): String = if (NwayEdit.isLiked(playlistId)) "$provider liked songs" else provider
    fun who(ref: PlaylistRef): String = who(ref.provider, ref.playlistId)

    /** One line of the diagnostic log about a group: by its id and its services, never by a playlist's name. */
    fun log(env: Env, groupId: String, message: String) = env.log("shared", "multi sync group=$groupId: $message")

    /** Brings in the local groups of a configuration file ([com.xlollx.songport.data.ConfigBackup]); one this device still holds the key of stays as it is. */
    fun restore(env: Env, groups: List<SharedGroup>) {
        // A file can say anything: the id names the group's file on this device.
        for (g in groups.filter { isGroup(it) && GROUP_ID.matches(it.id) }) {
            if (SharedGroups.group(env, g.id) == null || env.tokens.get(SharedGroups.tokenKey(g.id)) == null) SharedGroups.restoreLocal(env, g)
        }
    }

    /** The songs [group]'s list knows were removed and a main member of it still holds: said to whoever makes the group anew elsewhere ([com.xlollx.songport.sync.HandOver.groupBody]). */
    fun leftBehind(env: Env, group: SharedGroup): List<com.xlollx.songport.model.Track> = NwayRestart.leftBehind(env, group)

    /** [group] was run elsewhere for a while (handed over to the user's server) and is run here again. */
    fun backHere(env: Env, group: SharedGroup) {
        runCatching { NwayRestart.backHere(env, group) }
            .onSuccess { log(env, group.id, "back on this device") }
            // It comes back all the same: the group must not stay stopped here with no server that runs it.
            .onFailure { log(env, group.id, "back on this device; its states could not be put aside: ${it.message}") }
    }

    private val GROUP_ID = Regex("[0-9a-f]{16}")

    // An exact copy from now on, and whoever makes it one says so where the user agreed to what that removes ([NwayEdit.Item.asked]).
    private fun follower(down: SyncJob, keepMine: Boolean) = down.copy(linkedJobId = null, twoWayRemovals = keepMine, mirrorRemovals = !keepMine, unconfirmedExact = !keepMine)

    /** Ends the group: its syncs and its list go, every playlist stays as it is. Answers the ids of the syncs removed. */
    fun delete(env: Env, group: SharedGroup): List<String> = SharedGroups.leave(env, group)

    /**
     * The group's syncs in the order one run takes them: every main member's changes into the hub
     * first, then the hub into every member, so one pass carries a change everywhere. Each is an
     * ordinary sync and may also run alone, on its own schedule: the group then settles a run later.
     * The ones from the hub, each to another service, run side by side ([ParallelRuns]).
     * Paused syncs are left out, but for a run asked for by hand ([manual]): "Sync now" runs a paused
     * group whole, as it runs a paused classic sync; only its schedule waits.
     */
    fun order(env: Env, group: SharedGroup, manual: Boolean = false): List<SyncJob> =
        members(env, group).let { all -> all.mapNotNull { it.up } + all.map { it.down } }.filter { manual || it.enabled }

    /** "Sync now" on the group, as the app and the server run it ([ParallelRuns]): one report per sync run, in [order]. For the tests. */
    suspend fun run(
        env: Env, engine: SyncEngine, group: SharedGroup, unattended: Boolean = false, onProgress: (SyncJob, Progress) -> Unit = { _, _ -> },
    ): List<SyncReport> {
        val order = order(env, group, manual = !unattended)
        val done = java.util.concurrent.ConcurrentHashMap<String, SyncReport>()
        ParallelRuns.run(order) { j ->
            // Read again: an earlier sync of this run may have written to it (its pair's other half).
            val job = env.store.job(j.id) ?: j
            done[j.id] = engine.another().run(job, unattended) { onProgress(job, it) }
        }
        return order.mapNotNull { done[it.id] }.also { reports ->
            log(env, group.id, "${reports.size} syncs run: +${reports.sumOf { it.added }} -${reports.sumOf { it.removed }}, " +
                "${reports.sumOf { it.unmatched.size }} not found, ${reports.sumOf { it.heldBack }} removals held back, ${reports.count { !it.ok }} failed")
        }
    }

    private fun usable(ref: PlaylistRef) {
        require(!ref.playlistId.isNullOrBlank()) { "A member is an existing playlist" }
        require(ref.provider != SharedProvider.ID) { "A group cannot be a member" }
        // Of a service's library lists, Liked songs alone holds songs that a group can share.
        require(!MusicProvider.isLibrary(ref.playlistId) || NwayEdit.isLiked(ref.playlistId)) { "Not a list of songs" }
    }

    /**
     * [ref] can be a main member, or follow keeping its additions or as an exact copy, by what its
     * service does at all ([NwayEdit.whyNot]): the last guard, for whoever did not ask before
     * ([NwayEdit.checked], which also knows the account and whose playlist it is).
     */
    private fun fits(ref: PlaylistRef, main: Boolean, keepMine: Boolean, onlyGives: Boolean) {
        val item = NwayEdit.Item(ref.provider, ref.playlistId, "", mode = if (main) NwayEdit.Mode.TWO_WAY else if (keepMine) NwayEdit.Mode.KEEP else NwayEdit.Mode.EXACT)
        val draft = if (main && onlyGives) NwayEdit.Draft("", item, emptyList()) else NwayEdit.Draft("", null, listOf(item))
        NwayEdit.problem(null, draft)?.let { throw NwayEdit.Refused(it, "${who(ref)} cannot be ${it.place.name.lowercase()} here: ${it.why}") }
    }
}
