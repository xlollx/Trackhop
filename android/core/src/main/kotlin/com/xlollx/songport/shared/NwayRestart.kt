package com.xlollx.songport.shared

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.PairState
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.PlaylistLimits
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.roleOf
import com.xlollx.songport.sync.Matcher

/**
 * A main member of a multi sync that starts anew: the state it had in common with the list
 * ([PairState]) is gone. Its way was changed and back, it left and came back, the multi sync was
 * brought in on another device, its service gave its songs new ids.
 *
 * Starting anew merges, and for a playlist that songs can be taken out of that is right: what it
 * holds is what the user left there. A service that never takes a song out keeps every song that was
 * removed elsewhere: merged, each of them would come back on every other playlist. So a song that
 * only such a member holds stays with it ([Hold], kept in [PairState.held]) when the list knows it
 * was removed, or when the list itself started empty here ([GroupState.rebuilt]) and knows of no
 * removal: until the user takes it out there, or it is in the list again. What is added there
 * afterwards goes to the others as ever.
 *
 * Only ever a reason not to send a song: nothing is removed for it.
 */
internal object NwayRestart {
    /** The songs of one member that are not passed on ([keeps]). */
    class Hold internal constructor(private val pair: PairState?, private val rebuilt: Long, gone: List<Track>, private val goneThere: Map<String, Long>) {
        private val index by lazy { Matcher.TrackIndex(gone) }

        /** [t], which the list lacks and no state knows, stays where it is instead of being sent to the others. */
        fun keeps(t: Track, policy: MatchPolicy): Boolean = when {
            pair != null -> t.id in pair.held
            // It was at work before the list was lost: whether this song was removed meanwhile, nobody here knows.
            rebuilt > 0 && t.addedAt <= rebuilt -> true
            goneThere[t.id]?.let { t.addedAt <= it } == true -> true
            // As loosely as a search takes one song for another: that is how the two came to be the same one.
            else -> index.either(t, threshold = Matcher.DEFAULT_THRESHOLD, policy = policy)?.let { t.addedAt <= it.addedAt } == true
        }
    }

    /** The service of [m] takes songs out of its playlist, as far as anybody knows ([mine] false: it is someone else's). */
    private fun removes(env: Env, m: Nway.Member, mine: Boolean?): Boolean {
        val p = Providers.byId(m.playlist.provider) ?: return false
        val id = m.playlist.playlistId
        return roleOf(p, id, env, mine).removes && !runCatching { p.limits(env, id) }.getOrDefault(PlaylistLimits.NONE).untried
    }

    /**
     * What [job], a half of a main member's pair with the list, does not pass on; null for every other
     * sync, for a service that removes, and for the playlist that has to give all it holds: the only
     * main one, or the source where none of them can remove. [pair]: the state it starts from, null when
     * it starts anew. What a state holds stays held whatever the service can do since: it was removed elsewhere all the same.
     */
    fun of(env: Env, job: SyncJob, pair: PairState?, mine: Boolean?): Hold? {
        if (pair != null && pair.held.isEmpty()) return null
        val group = SharedGroups.sharedSide(job)?.let { SharedGroups.group(env, it) }?.takeIf { Nway.isGroup(it) } ?: return null
        val all = Nway.members(env, group)
        val me = all.firstOrNull { it.main && (it.down.id == job.id || it.up?.id == job.id) } ?: return null
        val others = all.filter { it.main && it !== me }
        if (others.isEmpty()) return null
        if (pair != null) return Hold(pair, 0, emptyList(), emptyMap())
        if (removes(env, me, mine) || (others.none { removes(env, it, null) } && Nway.source(group, all) === me)) return null
        val list = SharedGroups.load(env, group.id)
        val ran = listOfNotNull(me.down, me.up).any { it.lastRunEpoch > 0 }
        val gone = removed(group, list)
        if (gone.isEmpty() && (!ran || list.rebuilt == 0L)) return null
        // The songs this device matched to the removed ones, found or picked by hand, whatever they are called there.
        val there = gone.mapNotNull { g -> env.store.cachedMatch(SharedProvider.ID, g.id, me.playlist.provider)?.let { it to g.addedAt } }.toMap()
        return Hold(null, if (ran) list.rebuilt else 0, gone, there)
    }

    /** What was removed from the list, each dated by its removal. */
    private fun removed(group: SharedGroup, list: GroupState): List<Track> = GroupLog(group.id, group.creator).tombstones(list.events).map { it.track(it.at) }

    /** [job] is a half of a main member's pair with a multi sync's list, and another playlist sends its changes there too. */
    fun amongOthers(env: Env, job: SyncJob): Boolean {
        val group = SharedGroups.sharedSide(job)?.let { SharedGroups.group(env, it) }?.takeIf { Nway.isGroup(it) } ?: return false
        val main = Nway.members(env, group).filter { it.main }
        return main.size > 1 && main.any { it.down.id == job.id || it.up?.id == job.id }
    }

    /**
     * The main members of the group [groupId] whose songs its list may lack: none of their runs has read
     * them whole yet. A new group, one just handed over or brought in, a main member just added or that
     * started anew. Until they have, a song missing from the list is no song removed, and an exact copy
     * keeps it ([knownRemoved] tells the ones the list knows were). One that counts more songs than it
     * lists has answered when what it listed twice, hours apart, is there ([com.xlollx.songport.sync.ListingGap.gave]),
     * whether it has a state in common with the list by then or never gets one.
     */
    fun unanswered(env: Env, groupId: String): List<Nway.Member> {
        val group = SharedGroups.group(env, groupId)?.takeIf { Nway.isGroup(it) } ?: return emptyList()
        return Nway.members(env, group).filter { m ->
            val gap = m.up?.let { env.store.listingGap(it.id) }
            m.main && gap?.given != true && (env.store.pairState(m.down) == null || (gap?.gaveAt ?: 0) > 0)
        }
    }

    /**
     * Those of [tracks], on the playlist [on] of a member of [groupId], that the list knows were removed
     * from it: by the song's own key, or by the match that put it there. Never by a likeness: a longer version
     * under the same name, or a match that Trackhop was not sure of, may be one of the playlist's own songs,
     * and the review asks about it.
     */
    fun knownRemoved(env: Env, groupId: String, on: PlaylistRef, tracks: List<Track>, policy: MatchPolicy): List<Track> {
        val group = SharedGroups.group(env, groupId) ?: return emptyList()
        val gone = removed(group, SharedGroups.load(env, groupId)).associateBy { it.id }
        val kind = FileStore.matchTarget(on.provider, on.playlistId)
        val put = gone.values.groupBy { env.store.cachedMatch(SharedProvider.ID, it.id, kind) }
        // By the names alone too: a rule that forgives is no reason to take a song off.
        fun same(g: Track, t: Track) = minOf(Matcher.score(g, t, policy), Matcher.before(g, t, policy)) >= policy.reviewThreshold
        fun byHand(g: Track) = env.store.autoRevision(FileStore.cacheKey(SharedProvider.ID, g.id, kind)) == null
        return tracks.filter { t -> gone[SharedEvent.keyOf(t)]?.let { same(it, t) } == true || put[t.id].orEmpty().any { byHand(it) || same(it, t) } }
    }

    /**
     * The songs held back on the members of the group [groupId] because its list was lost: it lacks
     * them, but nobody is known to have removed them, so an exact copy that has them keeps them.
     */
    fun held(env: Env, groupId: String, policy: MatchPolicy): List<Track> {
        val group = SharedGroups.group(env, groupId)?.takeIf { Nway.isGroup(it) } ?: return emptyList()
        val list = SharedGroups.load(env, groupId)
        if (list.rebuilt == 0L) return emptyList()
        val held = Nway.members(env, group).filter { it.main }.flatMap { m -> env.store.pairState(m.down)?.held.orEmpty().map { (id, named) -> named.track(id) } }
        if (held.isEmpty()) return held
        val gone = Matcher.TrackIndex(removed(group, list))
        return held.filter { gone.best(it, policy = policy) == null || gone.before(it, policy = policy) == null }
    }

    /** The states the members of the group [groupId] had in common with a list that is gone: each starts anew, and nothing it holds is taken for a song removed. */
    fun forgetStates(env: Env, groupId: String) {
        val ids = Nway.jobsOf(env.store.data, groupId).mapTo(HashSet()) { it.id }
        fun ofIt(key: String) = key.split('|').any { it in ids }
        if (env.store.data.let { d -> d.pairStates.keys.any(::ofIt) || d.listingGaps.any { (id, g) -> id in ids && g != g.anew() } }) env.store.update { d ->
            d.copy(pairStates = d.pairStates.filterKeys { !ofIt(it) }, listingGaps = d.listingGaps.mapValues { (id, g) -> if (id in ids) g.anew() else g })
        }
    }

    /**
     * The songs known on this device as removed from the group [group] that one of its main members still
     * holds: for whoever makes the group anew elsewhere, where neither the list nor the states go (the
     * user's server, [com.xlollx.songport.sync.HandOver.groupBody]).
     */
    fun leftBehind(env: Env, group: SharedGroup): List<Track> {
        val log = GroupLog(group.id, group.creator)
        val events = SharedGroups.load(env, group.id).events
        val gone = log.tombstones(events).associateBy { it.key }
        return Nway.members(env, group).filter { it.main }.flatMap { m ->
            val st = env.store.pairState(m.down) ?: return@flatMap emptyList()
            st.links.flatMap { (a, b) -> listOfNotNull(gone[a], gone[b]) }.map { it.track() } + st.held.map { (id, named) -> named.track(id) }
        }.distinctBy { SharedEvent.keyOf(it) }
    }

    /**
     * The group [group] was at work elsewhere for a while (on the user's server) and is again here: what
     * was removed meanwhile is not known here. A member whose service never removes starts anew, and what only it holds stays with it.
     */
    fun backHere(env: Env, group: SharedGroup) {
        val kept = Nway.members(env, group).filter { it.main && !removes(env, it, null) }
        if (kept.isEmpty()) return
        val keys = kept.mapTo(HashSet()) { FileStore.pairKey(it.down.id, it.down.linkedJobId ?: it.down.id) }
        SharedGroups.lost(env, group.id)
        val ups = kept.mapNotNullTo(HashSet()) { it.up?.id }
        env.store.update { d -> d.copy(pairStates = d.pairStates - keys, listingGaps = d.listingGaps.mapValues { (id, g) -> if (id in ups) g.anew() else g }) }
    }
}
