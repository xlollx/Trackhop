package com.xlollx.songport.shared

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.Named
import com.xlollx.songport.sync.ReviewDecision

/**
 * What the user chose about a song is kept by the song's id on the service it came from. A member of
 * a multi sync gets its songs from the group's list, under the list's own ids: what was settled
 * while the same playlist had a sync of its own was never asked, and the songs were searched as new.
 * Here a choice made for the same song of another playlist of the group, towards the member's
 * service, counts for the list's song too, unless the member has one of its own.
 */
internal object HubChoices {
    /** A match kept under [from], the key of the song on another playlist of the group. */
    private class Known(val from: String, val track: String?, val decision: ReviewDecision?)

    /** What one playlist of the group knows of a song: a match, or (null) that it is to be left out. */
    private class Answer(val match: Known?, val service: String)

    /**
     * Before [job], from a multi sync's list, matches [tracks] to its service ([dstKey]): the matches
     * chosen or saved for the same songs of the group's other playlists are written under the list's
     * ids, where everything after looks for them. Answers the ids of the songs ignored there, each with the service of the playlist it was ignored from. Those are
     * not written: one the target has already stays, and taking the ignore back where it was made is enough.
     *
     * The order is the one of any sync: the member's own choice, a choice of the user elsewhere, the
     * member's saved match, one saved elsewhere, a search. A song the member already has a match for is never left out.
     */
    fun take(env: Env, job: SyncJob, tracks: List<Track>, dstKey: String): Map<String, String> {
        if (!Nway.isHub(env, job.source)) return emptyMap()
        val group = SharedGroups.group(env, job.source.playlistId.orEmpty()) ?: return emptyMap()
        val store = env.store
        val d = store.data
        val all = Nway.members(d.jobs, group.id)
        val source = Nway.source(group, all)
        // The playlist the others copy from first: the sync that the member had was most likely from there.
        val others = all.filter { it.down.id != job.id }.sortedBy { if (it === source) 0 else 1 }.map { it.playlist.provider to idsOn(d, it) }
        // A song there that is several of the list's: its tracks are not one of those songs' alone. Each of them finds its own.
        val halves = others.flatMapTo(HashSet()) { (service, ids) ->
            ids.values.flatten().groupingBy { it }.eachCount().filter { (id, n) -> n > 1 && (d.reviewDecisions[FileStore.cacheKey(service, id, dstKey)]?.tracks?.size ?: 0) > 1 }.keys.map { "$service:$it" }
        }
        val own = { t: Track -> FileStore.cacheKey(SharedProvider.ID, t.id, dstKey) }
        val left = LinkedHashMap<String, String>()
        val taken = LinkedHashMap<String, Known>()
        for (t in tracks) {
            val key = own(t)
            val mine = store.cachedMatch(SharedProvider.ID, t.id, dstKey)
            // Chosen here, or a match with no mark of the engine: the member's own word.
            if (store.hasDecision(SharedProvider.ID, t.id, dstKey) || (mine != null && store.autoRevision(key) == null)) continue
            val answers = others.mapNotNull { (service, ids) -> ids[t.id]?.filter { "$service:$it" !in halves }?.takeIf { it.isNotEmpty() }?.let { answer(store, service, it, dstKey, t.id) } }
            val best = answers.firstOrNull { it.match == null || it.match.decision != null } ?: answers.firstOrNull() ?: continue
            val match = best.match
            when {
                match == null -> if (mine == null) left[t.id] = best.service
                mine == null || (match.decision != null && match.track != null) ->
                    taken[key] = Known(match.from, match.track, match.decision?.let { c -> c.copy(source = Named.of(t) ?: c.source) })
            }
        }
        if (taken.isNotEmpty()) store.takeOver(taken.mapValues { (_, k) -> FileStore.TakenOver(k.track, d.autoMatches[k.from], k.decision) })
        if (taken.isNotEmpty() || left.isNotEmpty())
            env.log("engine", "${job.name}: settled before for the same songs on the group's other playlists: ${taken.size} matches taken, ${left.size} songs ignored")
        return left
    }

    /** What is known of a song that is [ids] on [service] (a playlist may hold it twice): a song matched under one of them is there, whatever was said of the other. */
    private fun answer(store: FileStore, service: String, ids: Collection<String>, dstKey: String, listed: String): Answer? {
        val (ignored, open) = ids.partition { store.isIgnored(service, it, dstKey) }
        val known = open.mapNotNull { id ->
            val key = FileStore.cacheKey(service, id, dstKey)
            val choice = store.data.reviewDecisions[key]?.takeIf { it.kind != DecisionKind.IGNORE }
            val track = store.cachedMatch(service, id, dstKey)?.takeUnless { store.areTwoSongs(SharedProvider.ID, listed, dstKey, it) }
            if (track == null && choice == null) null else Known(key, track, choice)
        }
        val match = known.filter { it.decision != null }.maxByOrNull { it.decision!!.at } ?: known.firstOrNull()
        return if (match != null) Answer(match, service) else if (ignored.isNotEmpty()) Answer(null, service) else null
    }

    /** By the list's id, the same song on the group's playlists other than [m]'s: (service, id there). */
    fun elsewhere(d: StoreData, m: Nway.Member): Map<String, List<Pair<String, String>>> {
        val out = HashMap<String, MutableList<Pair<String, String>>>()
        for (o in Nway.members(d.jobs, m.down.source.playlistId.orEmpty())) if (o.down.id != m.down.id)
            idsOn(d, o).forEach { (id, there) -> out.getOrPut(id) { ArrayList() } += there.map { o.playlist.provider to it } }
        return out
    }

    /**
     * Before [job], between the list and a member's playlist, either way: a song of that playlist that is several tracks on another
     * member's service ([com.xlollx.songport.sync.SongParts]) is those same tracks of the list, where the list has them all. Written under the list's
     * ids, where both ways look; not for a song the list has as one already.
     */
    fun takeParts(env: Env, job: SyncJob) {
        val up = Nway.isHub(env, job.target)
        if (!up && !Nway.isHub(env, job.source)) return
        val mine = if (up) job.source else job.target
        val d = env.store.data
        if (d.reviewDecisions.values.none { it.tracks.size > 1 }) return
        val out = HashMap<String, ReviewDecision>()
        for (o in Nway.members(d.jobs, (if (up) job.target else job.source).playlistId.orEmpty())) {
            if (o.down.id == job.id || o.up?.id == job.id) continue
            val several = com.xlollx.songport.sync.SongParts.between(d, mine.provider, FileStore.matchTarget(o.playlist.provider, o.playlist.playlistId))
            if (several.isEmpty()) continue
            val listed = HashMap<String, String>()
            idsOn(d, o).forEach { (id, there) -> there.forEach { listed.putIfAbsent(it, id) } }
            for ((song, parts) in several) {
                val key = FileStore.cacheKey(mine.provider, song, SharedProvider.ID)
                if (key in out || env.store.cachedMatch(mine.provider, song, SharedProvider.ID) != null || env.store.hasDecision(mine.provider, song, SharedProvider.ID)) continue
                val tracks = parts.map { p -> listed[p.id]?.let { p.copy(id = it) } ?: return@map null }
                if (null in tracks || tracks.distinctBy { it!!.id }.size < tracks.size) continue
                val choice = d.reviewDecisions[FileStore.cacheKey(mine.provider, song, FileStore.matchTarget(o.playlist.provider, o.playlist.playlistId))] ?: continue
                out[key] = choice.copy(track = tracks.first()!!.id, tracks = tracks.filterNotNull())
            }
        }
        if (out.isEmpty()) return
        env.store.recordDecisions(out)
        env.store.putMatches(out.mapValues { it.value.track!! })
    }

    /**
     * For [job], from a member's playlist to the list: the list's songs that are several tracks on that member's service
     * ([com.xlollx.songport.sync.SongParts]), as it was chosen in a sync from another playlist of the group. Without them the
     * tracks would reach the list as songs of their own, beside the one they are.
     */
    fun wholes(env: Env, job: SyncJob): List<com.xlollx.songport.sync.PartsPlan.Whole> {
        if (!Nway.isHub(env, job.target)) return emptyList()
        val d = env.store.data
        val here = FileStore.matchTarget(job.source.provider, job.source.playlistId)
        return Nway.members(d.jobs, job.target.playlistId.orEmpty()).filter { it.up?.id != job.id }.flatMap { o ->
            val several = com.xlollx.songport.sync.SongParts.between(d, o.playlist.provider, here).filterValues { l -> l.none { it.id.isBlank() } }
            // Of a song there that the list has as several, each of those is one track here, not all of them.
            val listedAs = if (several.isEmpty()) emptyMap() else idsOn(d, o)
            val halves = listedAs.values.flatten().groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            listedAs.flatMap { (listed, ids) ->
                ids.filter { it !in halves }.mapNotNull { id -> several[id]?.let { l -> com.xlollx.songport.sync.PartsPlan.Whole(listed, l.map { it.id }, d.reviewDecisions[FileStore.cacheKey(o.playlist.provider, id, here)]?.source) } }
            }
        }
    }

    /**
     * The list's ids -> the ids of the same songs on [m]'s playlist: from their common state, or, for a
     * main member that has none yet (a run that stopped half way), from the matches that brought its songs to the list.
     */
    private fun idsOn(d: StoreData, m: Nway.Member): Map<String, List<String>> {
        val hub = FileStore.sideKey(SharedProvider.ID, m.down.source.playlistId)
        val state = FileStore.pairState(d, m.down)
        if (state != null) return state.pairs.groupBy({ if (state.a == hub) it.first else it.second }, { if (state.a == hub) it.second else it.first })
        if (!m.main) return emptyMap()
        val prefix = FileStore.family(m.playlist.provider) + ":"
        val suffix = ">" + SharedProvider.ID
        return d.matchCache.entries.filter { (k, _) -> k.startsWith(prefix) && k.endsWith(suffix) && k.length > prefix.length + suffix.length }
            .groupBy({ it.value }, { it.key.substring(prefix.length, it.key.length - suffix.length) })
    }

    /**
     * [d] with what the ordinary syncs between two playlists of the group [groupId] keep on themselves
     * alone, the songs ignored in them, kept for their two services too, where [take] finds it: the
     * multi sync does their work from now on, and such a sync is usually deleted. Not a song that has a
     * match between the two services: another sync uses it.
     */
    fun handedOver(d: StoreData, groupId: String): StoreData {
        fun side(p: String, id: String?) = FileStore.family(p) to id
        val members = Nway.members(d.jobs, groupId).mapTo(HashSet()) { side(it.playlist.provider, it.playlist.playlistId) }
        val keys = d.jobs.filter { j ->
            j.ignoredSourceIds.isNotEmpty() && side(j.source.provider, j.source.playlistId) in members && side(j.target.provider, j.target.playlistId) in members
        }.flatMap { j ->
            val to = FileStore.matchTarget(j.target.provider, j.target.playlistId)
            j.ignoredSourceIds.filter { "${j.source.provider}:$it>$to" !in d.matchCache }.map { FileStore.cacheKey(j.source.provider, it, to) }
        }.filter { it !in d.ignoredTracks && it !in d.matchCache && d.reviewDecisions[it]?.let { c -> c.kind != DecisionKind.IGNORE } != true }
        return if (keys.isEmpty()) d else d.copy(ignoredTracks = d.ignoredTracks + keys)
    }
}
