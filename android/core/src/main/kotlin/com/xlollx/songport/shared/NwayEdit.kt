package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlaylistRole
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.Why
import com.xlollx.songport.providers.roleOf
import com.xlollx.songport.sync.Schedules
import com.xlollx.songport.sync.Timing
import java.util.UUID

/**
 * A multi sync as its editor shows it (2.1.1): one source and its targets, each target with one of
 * three ways to follow. It is [Nway]'s group read another way, so that every group made before has
 * its place here and nothing is lost:
 *
 *  - the source is the member the group's card stands on ([Nway.source]): a main member;
 *  - any other main member is a target that is [Mode.TWO_WAY];
 *  - a follower is a target that is [Mode.KEEP] (it keeps what the user adds there) or [Mode.EXACT].
 *
 * Saving is one change of the store ([applied], [create]): the whole draft, or nothing. Kotlin puro:
 * coperto dai test.
 */
object NwayEdit {
    /** How a target follows: an exact copy, a copy that keeps the user's own additions, or one whose changes reach the source and the others too. */
    enum class Mode { EXACT, KEEP, TWO_WAY }

    /**
     * A playlist of the sync. [playlistId] null: a new playlist, made on its service when the draft
     * is saved. [downId]: the group's sync that brings the list to it, when it is a member already.
     * [owned]: the user's own playlist, as its service lists it; null when it was not asked ([looked]).
     * [asked]: for an exact copy, whether the user was told that the songs only that playlist has go
     * (false: they wait, [SyncJob.unconfirmedExact]); null where it goes without saying, or nothing changes about it.
     */
    data class Item(
        val provider: String, val playlistId: String?, val name: String, val count: Int = -1, val mode: Mode = Mode.KEEP, val downId: String? = null,
        val owned: Boolean? = null, val asked: Boolean? = null,
    ) {
        fun same(o: Item) = provider == o.provider && playlistId != null && playlistId == o.playlistId
        val ref: PlaylistRef get() = PlaylistRef(provider, playlistId, name)
    }

    /**
     * [copyOnly]: with no two-way target, the source is only read, never written ([SharedGroup.copyOnly]).
     * So is every new group's, and one where who gives changes; set here for a group saved before 2.5.0,
     * whose source is still written. Left out for a group that has it, it stays.
     */
    data class Draft(val name: String, val source: Item?, val targets: List<Item>, val copyOnly: Boolean = false) {
        val items: List<Item> get() = listOfNotNull(source) + targets

        /** True when every target is two-way already (the shortcut "All main" has nothing left to do). */
        val allMain: Boolean get() = targets.isNotEmpty() && targets.all { it.mode == Mode.TWO_WAY }

        /** "All main" (full mesh): every target is two-way with the hub, where its playlist can be kept equal; the others follow as they did. */
        fun withAllMain(env: Env? = null): Draft = copy(targets = targets.map { if (Mode.TWO_WAY in modes(it, env)) it.copy(mode = Mode.TWO_WAY) else it })

        /**
         * "Make it the source": the target at [index] and the source trade places; the old source goes on
         * sending its changes (two-way) until the user says otherwise, where its playlist can be kept
         * equal: else it follows, keeping the user's additions. (To go on copying from one alone: [copyFrom].)
         */
        fun withSource(index: Int, env: Env? = null): Draft {
            val t = targets.getOrNull(index) ?: return this
            val old = source?.let { fitted(it, Mode.TWO_WAY, env) }
            return copy(source = t, targets = targets.toMutableList().also { if (old != null) it[index] = old else it.removeAt(index) })
        }

        /**
         * "Copy from this one": the target at [index] gives, and is only read; every other playlist
         * follows, the source it takes the place of too, keeping its own songs. One that can only be read
         * (someone else's as far as [Item.owned] says, see [known]; a service nobody writes to) has no
         * place among them: it leaves the draft, and stays as it is on its service.
         */
        fun copyFrom(index: Int, env: Env? = null): Draft {
            val t = targets.getOrNull(index) ?: return this
            fun follower(i: Item) = if (i.mode == Mode.TWO_WAY) i.copy(mode = Mode.KEEP) else i
            val old = source?.copy(mode = Mode.KEEP)?.takeIf { o -> o.owned != false && role(o, env)?.let { whyNot(it, Place.KEEP) } == null }
            return copy(source = t, copyOnly = true, targets = targets.toMutableList().also { if (old != null) it[index] = old else it.removeAt(index) }.map(::follower))
        }
    }

    /** What a draft still lacks before it can be saved, the first thing first; null when it is whole. Whether each playlist can have its place: [problem]. */
    enum class Missing { SOURCE, NEW_SOURCE, TARGET, TWICE }

    fun missing(d: Draft): Missing? = when {
        d.source == null -> Missing.SOURCE
        // A new, empty playlist has nothing to give the others.
        d.source.playlistId == null -> Missing.NEW_SOURCE
        d.targets.isEmpty() -> Missing.TARGET
        d.items.any { a -> d.items.count { it.same(a) } > 1 } -> Missing.TWICE
        else -> null
    }

    // ------------------------------------------------------------ what each playlist can do (2.5)
    //
    // One rule, [roleOf]: a playlist gives, receives, loses songs, is an exact copy or is kept equal
    // only where its service really does it for this account, and the reason it cannot is a value
    // ([Why]). It is asked of what is new in a draft, or changed: a group saved before stays as it
    // is, runs as it did, and is saved again under another name or timing whatever the rule says now.

    fun isLiked(playlistId: String?): Boolean = playlistId == MusicProvider.LIKED_ID

    /** What an item of a draft does there: [GIVES]: the source nobody writes back to; [EQUAL]: the source of a group with two-way targets, or one of these. */
    enum class Place { GIVES, EQUAL, KEEP, EXACT }

    /** An item that cannot have its [place], and why. */
    data class Problem(val item: Item, val place: Place, val why: Why) {
        /** "Spotify: this playlist isn't yours…", in the user's language. */
        fun text(env: Env): String {
            val service = Providers.byId(item.provider)?.label(env) ?: item.provider
            return "$service: " + why.text(env, service)
        }
    }

    /** A draft refused for what one of its playlists cannot do: the message is [Problem.text]. */
    class Refused(val problem: Problem, message: String) : IllegalArgumentException(message)

    /** What [item]'s playlist can do ([roleOf]); null when its service is not here (a connector taken out), which decides nothing. */
    fun role(item: Item, env: Env? = null): PlaylistRole? = role(item.provider, item.playlistId, env, item.owned)

    private fun role(provider: String, playlistId: String?, env: Env?, owned: Boolean?): PlaylistRole? =
        Providers.byId(provider)?.let { roleOf(it, playlistId, env, owned) }

    /** Why a playlist with this [role] cannot be at [place]; null when it can. */
    fun whyNot(role: PlaylistRole, place: Place): Why? = when (place) {
        Place.GIVES -> role.noGive
        Place.EQUAL -> role.noEqual
        Place.KEEP -> role.noReceive
        Place.EXACT -> role.noExact
    }

    /** Why a playlist with this [role] cannot follow [mode]; null when it can. */
    fun whyNot(role: PlaylistRole, mode: Mode): Why? = whyNot(role, placeOf(mode))

    private fun placeOf(mode: Mode) = when (mode) { Mode.TWO_WAY -> Place.EQUAL; Mode.KEEP -> Place.KEEP; Mode.EXACT -> Place.EXACT }

    /** The ways a target can follow, for the screens to offer: [env] and [owned] as [roleOf] takes them. */
    fun modes(provider: String, playlistId: String?, env: Env? = null, owned: Boolean? = null): List<Mode> {
        val role = role(provider, playlistId, env, owned) ?: return if (isLiked(playlistId)) listOf(Mode.KEEP) else Mode.entries
        return Mode.entries.filter { whyNot(role, placeOf(it)) == null }
    }

    fun modes(item: Item, env: Env? = null): List<Mode> = modes(item.provider, item.playlistId, env, item.owned)

    /** [playlistId] on [provider] can be the source: of a group kept equal ([equal]), or of one that only copies from it. */
    fun canBeSource(provider: String, playlistId: String?, env: Env? = null, owned: Boolean? = null, equal: Boolean = true): Boolean =
        role(provider, playlistId, env, owned)?.let { whyNot(it, if (equal) Place.EQUAL else Place.GIVES) == null } ?: !isLiked(playlistId)

    /** [item] following [mode] where its playlist can, else keeping its additions, which every playlist that is written can. */
    fun fitted(item: Item, mode: Mode = item.mode, env: Env? = null): Item = item.copy(mode = if (mode in modes(item, env)) mode else Mode.KEEP)

    /** Where each item of [d] is, by its place in [Draft.items]. */
    private fun places(d: Draft): List<Pair<Item, Place>> = d.items.map { i ->
        i to if (i !== d.source) placeOf(i.mode) else if (d.targets.any { it.mode == Mode.TWO_WAY }) Place.EQUAL else Place.GIVES
    }

    /** The items of [draft] the rule is asked about: all of a new group's, else those that are new in it or whose place is not the one they had in [was]. */
    private fun asked(draft: Draft, was: Draft?): List<Pair<Item, Place>> {
        if (was == null) return places(draft)
        val before = places(was)
        return places(draft).filter { (item, place) ->
            val old = before.firstOrNull { (o, _) -> o.downId != null && o.downId == item.downId } ?: before.firstOrNull { (o, _) -> item.downId == null && o.same(item) }
            // The source is written to as an equal one is (its group's own way back): from there to giving only is less, never more.
            old == null || (old.second != place && !(old.second == Place.EQUAL && place == Place.GIVES))
        }
    }

    /**
     * An exact copy onto a service that never removes stays an incomplete one, says so at each run and
     * harms nobody: not offered any more ([modes]), and still taken from a script that asks for it.
     */
    private fun harmless(place: Place, why: Why) = place == Place.EXACT && (why == Why.CANNOT_REMOVE || why == Why.REFUSED_FOR_ACCOUNT)

    /**
     * The first playlist of [draft] that cannot do what the draft asks of it, null when there is none.
     * [was]: the group as it is ([draftOf]), whose own arrangement is never refused; null for a new one.
     */
    fun problem(env: Env?, draft: Draft, was: Draft? = null): Problem? = asked(draft, was).firstNotNullOfOrNull { (item, place) ->
        role(item, env)?.let { whyNot(it, place) }?.takeIf { !harmless(place, it) }?.let { Problem(item, place, it) }
    }

    /** The playlists of a group saved before that the rule would not put where they are, for its page to say so: nothing about them changes by itself. */
    fun misfits(env: Env?, draft: Draft): List<Problem> = places(draft).mapNotNull { (item, place) ->
        role(item, env)?.let { whyNot(it, place) }?.let { Problem(item, place, it) }
    }

    /**
     * [draft] with whose each playlist is ([Item.owned]) where the rule needs it and nobody asked yet:
     * one listing for each service concerned. One that does not answer leaves it unknown, which
     * refuses nothing.
     */
    suspend fun looked(env: Env, draft: Draft, was: Draft? = null): Draft {
        val lists = HashMap<String, List<Playlist>?>()
        suspend fun listed(p: MusicProvider): List<Playlist>? = lists.getOrPut(p.id) {
            try { p.playlists(env).takeIf { it.isNotEmpty() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                env.log(p.id, "whose playlist it is could not be asked: ${e.message?.take(120)}")
                null
            }
        }
        val answers = java.util.IdentityHashMap<Item, Item>()
        for ((item, place) in asked(draft, was)) {
            if (item.owned != null || item.playlistId == null || MusicProvider.isLibrary(item.playlistId) || place == Place.GIVES) continue
            val p = Providers.byId(item.provider) ?: continue
            // Files on this device are nobody else's, and a service the rule refuses anyway is not asked.
            if (!p.requiresAuth || role(item, env)?.let { whyNot(it, place) } != null) continue
            listed(p)?.let { l -> answers[item] = item.copy(owned = l.firstOrNull { it.id == item.playlistId }?.ownedByMe ?: false) }
        }
        return if (answers.isEmpty()) draft else draft.copy(source = draft.source?.let { answers[it] ?: it }, targets = draft.targets.map { answers[it] ?: it })
    }

    /** [item] with whose its playlist is ([Item.owned]), asked of its service now, whatever its place; unknown when that does not answer. */
    suspend fun known(env: Env, item: Item): Item = looked(env, Draft("", item.copy(mode = Mode.TWO_WAY), listOf(Item("", null, "", mode = Mode.TWO_WAY)))).source!!.copy(mode = item.mode)

    /** Nothing can be written to the playlist [group] copies from, or nobody can say whose it is: only a server that just reads it may take the group over. */
    suspend fun mustOnlyBeRead(env: Env, group: SharedGroup): Boolean {
        val gives = draftOf(group, Nway.members(env, group)).source?.takeIf { group.copyOnly } ?: return false
        val item = known(env, gives)
        val unsure = item.owned == null && !MusicProvider.isLibrary(item.playlistId) && Providers.byId(item.provider)?.requiresAuth != false
        return unsure || role(item, env)?.receives != true
    }

    /** [draft] ready to be saved over [was] (null: a new group): whose its playlists are asked where it matters, and [Refused] when one cannot do what the draft asks. */
    suspend fun checked(env: Env, draft: Draft, was: Draft? = null): Draft = looked(env, draft, was).also { d ->
        problem(env, d, was)?.let { throw Refused(it, it.text(env)) }
        // The one that was only read would be written from now on: it may be someone else's, so that is known first, or it stays as it is.
        val gave = was?.source?.takeIf { was.copyOnly } ?: return@also
        places(d).firstOrNull { (i, place) -> i.same(gave) && place != Place.GIVES && i.owned == null && !MusicProvider.isLibrary(i.playlistId) && Providers.byId(i.provider)?.requiresAuth == true }
            ?.let { (i, place) -> Problem(i, place, Why.COULD_NOT_CHECK) }?.let { throw Refused(it, it.text(env)) }
    }

    fun modeOf(m: Nway.Member): Mode = if (m.main) Mode.TWO_WAY else if (m.keepMine) Mode.KEEP else Mode.EXACT

    private fun itemOf(m: Nway.Member) = Item(m.playlist.provider, m.playlist.playlistId, m.playlist.playlistName, mode = modeOf(m), downId = m.down.id)

    /** [group] as the editor shows it: its source, then its other members as targets, in their order. */
    fun draftOf(group: SharedGroup, members: List<Nway.Member>): Draft {
        val source = Nway.source(group, members)
        return Draft(group.name, source?.let { itemOf(it) }, members.filter { it !== source }.map { itemOf(it) }, copyOnly = group.copyOnly && members.count { it.main } == 1)
    }

    /** One line of what saving a draft changes. */
    data class Change(val item: Item, val kind: Kind, val was: Mode? = null) {
        enum class Kind { ADDED, REMOVED, SOURCE, MODE }
    }

    /** What saving [draft] changes in [group], playlist by playlist; empty when nothing does. */
    fun changes(group: SharedGroup, members: List<Nway.Member>, draft: Draft): List<Change> {
        val now = draftOf(group, members)
        val before = now.items.associateBy { it.downId }
        val kept = draft.items.mapNotNullTo(HashSet()) { it.downId }
        return buildList {
            draft.source?.let { s ->
                if (s.downId == null || s.downId !in before) add(Change(s, Change.Kind.ADDED))
                if (s.downId != now.source?.downId) add(Change(s, Change.Kind.SOURCE))
            }
            for (t in draft.targets) {
                val old = before[t.downId]
                when {
                    t.downId == null || old == null -> add(Change(t, Change.Kind.ADDED))
                    // The source that becomes a target is two-way as it was: only another way is a change.
                    old.downId == now.source?.downId -> if (t.mode != Mode.TWO_WAY) add(Change(t, Change.Kind.MODE, Mode.TWO_WAY))
                    old.mode != t.mode -> add(Change(t, Change.Kind.MODE, old.mode))
                }
            }
            now.items.filter { it.downId !in kept }.forEach { add(Change(it, Change.Kind.REMOVED)) }
        }
    }

    private fun display(provider: String) = Providers.byId(provider)?.displayName ?: provider

    /** [d] with the group called [name]: the group, its syncs' own names and the name its list goes by in them. */
    fun renamed(d: StoreData, groupId: String, name: String): StoreData {
        val g = d.groups.firstOrNull { it.id == groupId } ?: return d
        val to = name.trim().take(Invite.MAX_NAME)
        if (to.isEmpty() || to == g.name) return d
        fun ref(r: PlaylistRef) = if (r.provider == SharedProvider.ID && r.playlistId == groupId) r.copy(playlistName = to) else r
        return d.copy(
            groups = d.groups.map { if (it.id == groupId) it.copy(name = to) else it },
            jobs = d.jobs.map { j ->
                if (SharedGroups.sharedSide(j) != groupId) j
                // A name the group gave ("Mix · Spotify") follows it; one the user gave stays.
                else j.copy(name = if (j.name.startsWith(g.name)) to + j.name.removePrefix(g.name) else j.name, source = ref(j.source), target = ref(j.target))
            },
        )
    }

    /**
     * [d] with the group as [draft] says: the name, new members added, the source moved, each
     * target's way set, the members no longer in it taken out. [timed] gives every sync of the group
     * its timing, [styled] gives the card (the source's sync) its look. Every playlist of the draft
     * exists by now ([Item.playlistId]). What the draft leaves as it is stays the very same: a draft
     * read from a group and saved untouched answers [d] itself.
     */
    fun applied(d: StoreData, groupId: String, draft: Draft, timed: (SyncJob) -> SyncJob = { it }, styled: (SyncJob) -> SyncJob = { it }): StoreData {
        require(missing(draft) == null) { "Not ready to save: ${missing(draft)}" }
        require(draft.items.all { !it.playlistId.isNullOrBlank() }) { "A playlist of the draft was not made" }
        var n = renamed(d, groupId, draft.name)
        val group = n.groups.firstOrNull { it.id == groupId && Nway.isGroup(it) } ?: return d
        problem(null, draft, draftOf(group, Nway.members(d.jobs, groupId)))?.let { throw Refused(it, "${Nway.who(it.item.provider, it.item.playlistId)} cannot be ${it.place.name.lowercase()}: ${it.why}") }
        val existing = Nway.members(n.jobs, groupId).mapTo(HashSet()) { it.down.id }
        val like = Nway.anchor(n, group) ?: Nway.jobsOf(n, groupId).firstOrNull()
        // The syncs of the draft's playlists: a member's own, or a new one's.
        // A playlist taken out and put back (or "changed" to itself) has no sync id in the draft: it keeps its member's.
        val before = Nway.members(n.jobs, groupId)
        val claimed = draft.items.mapNotNullTo(HashSet()) { it.downId?.takeIf { id -> id in existing } }
        val ids = draft.items.associateWith { item ->
            item.downId?.takeIf { id -> id in existing }
                ?: before.firstOrNull { m -> m.down.id !in claimed && m.playlist.provider == item.provider && m.playlist.playlistId == item.playlistId }?.down?.id?.also { claimed += it }
                ?: UUID.randomUUID().toString()
        }
        val source = draft.source!!
        val onlyGives = draft.targets.none { it.mode == Mode.TWO_WAY }
        for (item in draft.items) if (ids.getValue(item) !in existing) {
            n = Nway.withMember(n, group, item.ref, main = item === source || item.mode == Mode.TWO_WAY, keepMine = item.mode != Mode.EXACT, like = like, downId = ids.getValue(item), onlyGives = onlyGives && item === source)
        }
        // The source first: a main member from then on, so that the one it takes the place of can change its way or go.
        val sourceId = ids.getValue(source)
        if (Nway.anchor(n, group)?.id != sourceId) n = Nway.withSource(n, groupId, sourceId, onlyGives)
        for (t in draft.targets) n = Nway.withRole(n, groupId, ids.getValue(t), main = t.mode == Mode.TWO_WAY, keepMine = t.mode != Mode.EXACT)
        val exact = before.filter { !it.main && !it.keepMine }.mapTo(HashSet()) { it.down.id }
        for (t in draft.targets) n = unconfirmed(n, ids.getValue(t)) { was ->
            t.mode == Mode.EXACT && when (t.asked) { true -> false; false -> was || ids.getValue(t) !in exact; null -> was }
        }
        val kept = ids.values.toSet()
        for (m in Nway.members(n.jobs, groupId)) if (m.down.id !in kept) n = Nway.withoutMember(n, groupId, m.down.id)
        n = n.copy(jobs = n.jobs.map { j -> if (SharedGroups.sharedSide(j) == groupId) timed(j).let { if (it.id == sourceId) styled(it) else it } else j })
        n = Nway.marked(d, n, groupId, asked = draft.copyOnly)
        return if (n == d) d else n
    }

    private fun unconfirmed(d: StoreData, jobId: String, to: (Boolean) -> Boolean): StoreData {
        val j = d.jobs.firstOrNull { it.id == jobId } ?: return d
        val now = to(j.unconfirmedExact)
        return if (now == j.unconfirmedExact) d else d.copy(jobs = d.jobs.map { if (it.id == jobId) it.copy(unconfirmedExact = now) else it })
    }

    /**
     * [d] with every sync of the group [groupId] on one timing, as one change (the group's page,
     * "Automatic schedule"): linked to the saved schedule [scheduleId] while it exists, else [timing]
     * as each sync's own, days and time of day included. On or off (Pause), Wi-Fi only and the rest stay.
     */
    fun scheduled(d: StoreData, groupId: String, scheduleId: String?, timing: Schedules.Spec): StoreData {
        val linked = Schedules.find(d, scheduleId)
        val jobs = d.jobs.map { j ->
            when {
                SharedGroups.sharedSide(j) != groupId -> j
                linked != null -> Schedules.link(j, linked)
                else -> Timing.apply(j, timing.everyMinutes, timing.at, timing.days).copy(scheduleId = null)
            }
        }
        return if (jobs == d.jobs) d else d.copy(jobs = jobs)
    }

    /**
     * A new group from [draft], as one change of the store: the group and every sync of it, or
     * nothing. Nothing is written to any service until its first run. [id]: the group's id when the
     * caller has one (a multi sync handed over from a phone to the server keeps its own). [removed]:
     * songs known as removed where the group was until now; one that is still on a playlist whose
     * service never removes stays there, instead of going back to all the others ([NwayRestart]).
     */
    fun create(env: Env, draft: Draft, timed: (SyncJob) -> SyncJob = { it }, styled: (SyncJob) -> SyncJob = { it }, id: String? = null, removed: List<Track> = emptyList()): SharedGroup =
        // A caller's id: the check that no group has it, the key and state written, the commit and the
        // cleanup are one step, so two requests with one id (a handover asked again) never both pass it.
        if (id == null) createNow(env, draft, timed, styled, null, removed) else synchronized(CREATE_WITH_ID) { createNow(env, draft, timed, styled, id, removed) }

    private val CREATE_WITH_ID = Any()

    private fun createNow(env: Env, draft: Draft, timed: (SyncJob) -> SyncJob, styled: (SyncJob) -> SyncJob, id: String?, removed: List<Track>): SharedGroup {
        // Offered from Trackhop 1.18; a group that exists keeps running without it.
        check(Features.v2) { "Not available in this version" }
        require(missing(draft) == null) { "Not ready to save: ${missing(draft)}" }
        require(draft.items.all { !it.playlistId.isNullOrBlank() }) { "A playlist of the draft was not made" }
        problem(env, draft)?.let { throw Refused(it, it.text(env)) }
        val source = draft.source!!
        // An id the caller gives is a new group's: one already here keeps its key and its state.
        require(id == null || env.store.data.groups.none { it.id == id }) { "A multi sync with that id already exists" }
        // The group's key and its empty list first; it is in the store only with all its syncs.
        val group = if (id == null) SharedGroups.create(env, draft.name, "", "", "", "", null, Invite.LOCAL)
            else SharedGroups.create(env, draft.name, "", "", "", "", null, Invite.LOCAL, id = id)
        val saved = runCatching {
            // Before any of its syncs can run.
            SharedGroups.remove(env, group, removed)
            env.store.commit { d ->
                var n = d.copy(groups = d.groups.filter { it.id != group.id } + group)
                n = Nway.withMember(n, group, source.ref, main = true, downId = group.jobId, upId = group.twinId, onlyGives = draft.targets.none { it.mode == Mode.TWO_WAY })
                for (t in draft.targets) {
                    val down = UUID.randomUUID().toString()
                    n = Nway.withMember(n, group, t.ref, main = t.mode == Mode.TWO_WAY, keepMine = t.mode != Mode.EXACT, downId = down)
                    n = unconfirmed(n, down) { t.mode == Mode.EXACT && t.asked == false }
                }
                Nway.marked(d, n.copy(jobs = n.jobs.map { j -> if (SharedGroups.sharedSide(j) == group.id) timed(j).let { if (it.id == group.jobId) styled(it) else it } else j }), group.id)
            }
        }
        if (saved.getOrDefault(false) != true) {
            // Not saved: no key and no list left behind for a group that does not exist.
            runCatching { SharedGroups.forgetDeleted(env, group) }
            throw saved.exceptionOrNull() ?: IllegalStateException(env.text("bulk_not_saved"))
        }
        Nway.log(env, group.id, "created, ${draft.items.size} members: ${Nway.who(source.provider, source.playlistId)} source, " +
            draft.targets.joinToString(", ") { "${Nway.who(it.provider, it.playlistId)} ${it.mode.name.lowercase()}" })
        return SharedGroups.group(env, group.id) ?: group
    }

    /**
     * One change of [group] on its page (a way, the source), saved as the editor saves: held to the
     * rule ([Refused] when a playlist cannot do it), one change of the store, one line in the log.
     */
    suspend fun change(env: Env, group: SharedGroup, to: suspend (Draft) -> Draft) {
        val members = Nway.members(env, group)
        val was = draftOf(group, members)
        val ready = checked(env, to(was), was)
        if (ready == was) return
        val changes = changes(group, members, ready)
        if (!env.store.commit { applied(it, group.id, ready) }) throw IllegalStateException(env.text("bulk_not_saved"))
        Nway.log(env, group.id, logLine(changes))
    }

    /** [group]'s target [downId] is the one the others copy from, from now on ([Draft.copyFrom]), as one change ([change]). */
    suspend fun copyFrom(env: Env, group: SharedGroup, downId: String) = change(env, group) { d ->
        d.copy(source = d.source?.let { known(env, it) }).copyFrom(d.targets.indexOfFirst { it.downId == downId }, env)
    }

    /** One line of the log for a draft saved over [group]: what changed, by service and role. */
    fun logLine(changes: List<Change>): String = if (changes.isEmpty()) "saved, members as they were" else "saved: " + changes.joinToString(", ") { c ->
        val who = Nway.who(c.item.provider, c.item.playlistId)
        when (c.kind) {
            Change.Kind.ADDED -> "$who added ${c.item.mode.name.lowercase()}"
            Change.Kind.REMOVED -> "$who removed"
            Change.Kind.SOURCE -> "$who is the source"
            Change.Kind.MODE -> "$who ${c.was?.name?.lowercase()} -> ${c.item.mode.name.lowercase()}"
        }
    }
}
