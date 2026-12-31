package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.WholeSong
import com.xlollx.songport.platform.Env
import com.xlollx.songport.shared.HubChoices

/**
 * The songs that are several tracks ([SongParts]), for one run of a sync from [srcId] to [dstKey]: those of the source
 * that are several on the target ([split]), and those of the target that are several in the source ([wholes]). The first
 * track found on the target stands for the song everywhere in the engine, as a match always did; here is what becomes of
 * the others. With no such song every answer is empty and the run is what it was.
 */
internal class PartsPlan(
    private val store: FileStore, private val srcId: String, private val dstKey: String, private val srcTracks: List<Track>, private val sourceIds: Set<String>,
    /** Every song that is several tracks between the two, whichever playlist it is of. */
    known: Map<String, List<SongPart>>,
    private var wholes: List<Whole>,
    /** The source's ids of before, of the tracks of [wholes] that its server numbered anew. */
    val gone: Set<String>,
) {
    /** A song [id] of the target that is [parts] in the source. [key]: where that was chosen, for a song that may get another id. */
    class Whole(val id: String, val parts: List<String>, val name: Named?, val key: String? = null)

    private val split = LinkedHashMap<String, List<SongPart>>()
    /** Songs back in the source under another id, with the choice made for the one they had. */
    val carried = LinkedHashMap<String, ReviewDecision>()
    /** Ids that a track had before its server numbered it anew, each with the one it has now (blank: none). */
    val replaced = HashMap<String, String>()
    /** Links between a song and its further tracks: there already, and added by this run. */
    val present = ArrayList<Pair<String, String>>()
    val adding = ArrayList<Pair<String, String>>()
    /** Tracks the person took off the target, whose song stays. */
    val takenOff = LinkedHashMap<String, Pair<SongPart, Track>>()
    private val byPart = HashMap<String, Whole>()
    /** By the target's track, the song it belongs to: of every song known, also one the source no longer has. */
    private val songOf = HashMap<String, String>()

    init {
        for (s in srcTracks) known[s.id]?.let { split[s.id] = it }
        // A song released again under a new id: the choice was made for the very same names, and holds where its tracks add up to this one too.
        val left = known.keys.filter { it !in sourceIds }
        if (left.isNotEmpty()) {
            val choices = left.mapNotNull { id -> store.data.reviewDecisions[key(id)]?.let { c -> c.source?.let { Wanted.titleKey(it.track(id)) to c } } }.groupBy({ it.first }, { it.second })
            for (s in srcTracks) if (s.id !in split && s.kind.isEmpty() && s.title.isNotBlank() && !store.hasDecision(srcId, s.id, dstKey) && store.cachedMatch(srcId, s.id, dstKey) == null) {
                val c = choices[Wanted.titleKey(Track(s.id, s.title, listOf(s.artistLine)))]?.firstOrNull { SongParts.fit(s, it.tracks) } ?: continue
                split[s.id] = c.tracks
                carried[key(s.id)] = c.copy(source = Named.of(s))
            }
        }
        for (w in wholes) w.parts.forEach { byPart.putIfAbsent(it, w) }
        for ((w, parts) in known) parts.forEach { if (it.id.isNotBlank()) songOf.putIfAbsent(it.id, w) }
    }

    private fun key(id: String) = FileStore.cacheKey(srcId, id, dstKey)

    /**
     * The person's choice in the place of a match the engine found by itself ([SongParts.healed]), for the songs of this run. Not where the target
     * ([there], by id) holds the whole song as one track and that is the match: it is right, and the run would write it back each time.
     */
    fun heal(there: Map<String, Track>, policy: com.xlollx.songport.model.MatchPolicy) {
        val keys = srcTracks.filter { s -> s.id in split && there[store.cachedMatch(srcId, s.id, dstKey)].let { it == null || Matcher.score(s, it, policy) < Matcher.EXISTING_THRESHOLD } }.mapTo(HashSet()) { key(it.id) }
        if (keys.isNotEmpty() && SongParts.healed(store.data, keys) !== store.data) store.update { SongParts.healed(it, keys) }
    }

    val none: Boolean get() = split.isEmpty() && wholes.isEmpty()
    fun has(sid: String) = sid in split
    /** [told] ([com.xlollx.songport.data.PairState.partsTold]) after this run: what it found of its own songs, and of the others the tracks still not in the source. */
    fun toldAfter(told: Set<String>, whole: Boolean): Set<String> = if (none && told.isEmpty()) told else {
        // Off in a listing that was not whole ([Run.whole]): not put back, and still to be said.
        val said = told.mapTo(HashSet()) { replaced[it] ?: it }
        takenOff.keys.map { if (whole || it in said) it else UNSAID + it } +
            told.map { replaced[it] ?: it }.filter { id -> id.isNotBlank() && id.removePrefix(UNSAID) !in sourceIds && split.values.none { l -> l.any { it.id == id.removePrefix(UNSAID) } } }
    }.toSet()
    fun carriedNow(newCache: Map<String, String>): Map<String, ReviewDecision> = carried.filter { (k, _) -> k in newCache }.mapValues { (k, c) ->
        val tracks = split.entries.first { key(it.key) == k }.value
        c.copy(track = tracks.first().id, tracks = tracks)
    }

    /** The run itself found that [s] is [tracks]: from here on as if chosen before, and kept as such with the run's matches. */
    fun byItself(s: Track, tracks: List<SongPart>, now: Long) {
        split[s.id] = tracks
        tracks.forEach { songOf.putIfAbsent(it.id, s.id) }
        carried[key(s.id)] = ReviewDecision(DecisionKind.MATCH, tracks.first().id, now, Named.of(s), Named.of(tracks.first().track()), tracks)
    }

    /** Every track of the target that a song of several here is, or that several songs here are. */
    fun taken(): Set<String> = split.values.flatMapTo(HashSet()) { l -> l.map { it.id } } + wholes.map { it.id }

    /** The first of [sid]'s tracks that is [listed] on the target; null for none, or for a song that is one track. */
    fun first(sid: String, listed: (String) -> Boolean): String? = split[sid]?.firstOrNull { it.id.isNotBlank() && listed(it.id) }?.id

    /** The target's song that the source's track [sid] is a part of, where the target lists it. */
    fun whole(sid: String, listed: (String) -> Boolean): String? = byPart[sid]?.id?.takeIf(listed)

    /** A track that belongs to a song of several may be another song's match too: it is there once for both. */
    fun shares(trackId: String): Boolean = split.isNotEmpty() && split.values.any { l -> l.any { it.id == trackId } } || wholes.any { it.id == trackId }

    /** How many songs [tracks] are, those of one song counted once. */
    fun songs(tracks: List<Track>): Int = if (songOf.isEmpty()) tracks.size else tracks.distinctBy { songOf[it.id] ?: it.id }.size

    /** How many songs [links] are between, those of one song counted once. */
    fun common(links: List<Pair<String, String>>): Int = if (none) links.size else minOf(links.distinctBy { it.first }.size, links.distinctBy { it.second }.size)

    /**
     * Before anything is compared: the tracks that a personal server no longer has ([lost]: of these ids, the ones gone; null
     * where it cannot tell) are looked for under their own names in the playlist, then in its library ([find]). One it has no more
     * loses its id, and its song waits for the person. What is found is kept at once. A track that is only not in this playlist
     * stays the one chosen, whatever else there has its name; where nobody can tell, the very same recording is taken for it.
     */
    suspend fun renew(dstTracks: List<Track>, listed: (String) -> Boolean, lost: (suspend (List<String>) -> Set<String>?)?, find: suspend (SongPart) -> Track?) {
        if (none) return
        val byName by lazy { dstTracks.filter { it.title.isNotBlank() && it.kind.isEmpty() }.groupBy { Wanted.titleKey(it) } }
        val byId = dstTracks.associateBy { it.id }
        val away = (split.values.flatten().map { it.id } + wholes.filter { it.key != null }.map { it.id }).filter { it.isNotBlank() && !listed(it) }.distinct()
        val told = if (away.isEmpty()) emptySet() else lost?.invoke(away)
        val gone = told.orEmpty()
        val renewed = LinkedHashMap<String, List<SongPart>>()
        for ((sid, parts) in split) {
            val now = parts.toMutableList()
            for ((i, p) in parts.withIndex()) {
                if (p.id.isNotBlank() && listed(p.id)) {
                    // Chosen on another device, or listed with more to say of it: its names, to find it by later.
                    if (p.title.isBlank()) byId[p.id]?.takeIf { it.title.isNotBlank() }?.let { now[i] = SongPart.of(it) }
                    continue
                }
                if (p.title.isBlank()) { if (p.id in gone) now[i] = p.copy(id = ""); continue }
                val taken = now.mapTo(HashSet()) { it.id }
                val there = named(byName, p, p.id in gone, told == null, taken)
                val found = there ?: if (p.id.isBlank() || p.id in gone) find(p)?.takeIf { it.id !in taken } else null
                if (found != null) { if (p.id.isNotBlank()) replaced[p.id] = found.id; now[i] = SongPart.of(found) }
                else if (p.id in gone) { replaced[p.id] = ""; now[i] = p.copy(id = "") }
            }
            if (now != parts) renewed[sid] = now
        }
        split += renewed
        for ((sid, l) in renewed) l.forEach { if (it.id.isNotBlank()) songOf.putIfAbsent(it.id, sid) }
        store.renewParts(renewed.mapKeys { key(it.key) }.filterKeys { it !in carried })
        // The one song of the target that several here are, under the id it has now: the choice goes with it. Gone for good, they are songs of their own.
        wholes = wholes.mapNotNull { w ->
            val name = w.name?.takeIf { w.key != null && !listed(w.id) && it.title.isNotBlank() } ?: return@mapNotNull w
            val one = name.track(w.id)
            val choice = store.data.reviewDecisions[w.key!!]
            val listedNow = byName[Wanted.titleKey(one)]?.filter { w.id in gone || told == null && choice != null && SongParts.fit(it, choice.tracks) }
            val now = listedNow?.minByOrNull { t -> kotlin.math.abs(t.durationMs - choice?.tracks.orEmpty().sumOf { it.ms }) } ?: if (w.id in gone) find(SongPart.of(one)) else return@mapNotNull w
            replaced[w.id] = now?.id.orEmpty()
            if (now == null || choice == null) return@mapNotNull null
            val key = w.key.substringBefore(':') + ":" + now.id + ">" + w.key.substringAfterLast('>')
            store.recordDecisions(mapOf(key to choice.copy(source = Named.of(now) ?: choice.source)))
            store.putMatches(mapOf(key to choice.tracks.first().id))
            Whole(now.id, w.parts, name, key)
        }
        byPart.clear()
        for (w in wholes) w.parts.forEach { byPart.putIfAbsent(it, w) }
    }

    /** What the end of the search is given of the run: its own lists, filled here. */
    class Run(
        val presentLinks: MutableMap<String, String>, val addingLinks: MutableMap<String, String>, val matched: MutableSet<String>, val newCache: MutableMap<String, String>,
        val toAdd: LinkedHashMap<String, Track>, val listed: (String) -> Boolean,
        /** Was on both sides after the last run: a track of the pair that is not there now was taken off by the person. */
        val linked: (Track, String) -> Boolean,
        /** The tracks an earlier run said so of ([com.xlollx.songport.data.PairState.partsTold]). */
        val told: Set<String>,
        /** To be added, or known to be there without being listed: [toAdd] has it, or not. */
        val put: (Track) -> Unit, val blocks: (Track) -> Boolean,
        /** Everything the target counts was listed: a track not among it is not there. */
        val whole: Boolean = true,
        /** Taken out of the target by the person as it did not play ([PlaysAgain.takenOut]): back by their yes alone. */
        val out: ((Track) -> Boolean)? = null,
        /** The source's songs not added for such a track, with its id. */
        val leftOut: MutableMap<String, String> = HashMap(),
    )

    /** The songs that this run did not add: refused by the blocklist, or with a track that its server has no more. */
    class Left(val blocked: List<Track>, val gone: List<Pair<Track, List<SongPart>>>)

    /** Takes the songs that are several tracks, or a part of one, off [toSearch]: nothing is to be searched for them ([place]). */
    fun takeOff(toSearch: MutableList<Track>): List<Track> {
        if (none) return emptyList()
        val waiting = toSearch.mapTo(HashSet()) { it.id }
        // A song of the target that is all here and not there: added once. With a part missing each is a song of its own.
        val complete = wholes.filter { w -> w.name != null && w.parts.all { it in waiting && store.cachedMatch(srcId, it, dstKey) == null } }.flatMapTo(HashSet()) { it.parts }
        val mine = toSearch.filter { it.id in split || it.id in complete }
        toSearch.removeAll { it.id in split || it.id in complete }
        return mine
    }

    /**
     * After the search: the further tracks of the songs that are there, and all the tracks of those that are not ([waiting],
     * from [takeOff]), added in the song's place and in their order.
     */
    fun place(run: Run, waiting: List<Track>, rehydrate: (Track) -> Track): Left {
        val blocked = ArrayList<Track>()
        val gone = ArrayList<Pair<Track, List<SongPart>>>()
        if (none) return Left(blocked, gone)
        val toCome = waiting.mapTo(HashSet()) { it.id }
        val rows = srcTracks.distinctBy { it.id }
        val before = run.toAdd.size
        val off = run.told.mapTo(HashSet()) { t -> t.removePrefix(UNSAID).let { replaced[it] ?: it } }
        for (s in rows) {
            val parts = split[s.id] ?: continue
            val main = run.presentLinks[s.id]
            // Another song of the target is this one now: the song itself, in one track.
            if (main != null && parts.none { it.id == main } || main == null && s.id !in toCome) continue
            val missing = parts.filter { it.id.isBlank() }
            if (missing.isNotEmpty()) gone += s to parts
            if (main == null && missing.isNotEmpty()) continue
            val tracks = parts.filter { it.id.isNotBlank() }.map { it to rehydrate(it.track()) }
            if (main == null && tracks.any { (_, t) -> run.blocks(t) }) { blocked += s; continue }
            // Without that track it would be half a song.
            if (main == null) tracks.firstOrNull { (_, t) -> !run.listed(t.id) && run.out?.invoke(t) == true }?.let { (p, _) -> run.leftOut[s.id] = p.id }
            if (s.id in run.leftOut) continue
            for ((p, t) in tracks) {
                if (run.listed(p.id)) { run.matched += p.id; there(run, s, p.id); continue }
                if (main != null && missing.isNotEmpty()) continue
                if (main != null && (run.linked(s, p.id) || p.id in off)) { takenOff[p.id] = p to s; continue }
                if (run.out?.invoke(t) == true) { run.leftOut[s.id] = p.id; continue }
                run.put(t)
                run.matched += p.id
                if (p.id !in run.toAdd) there(run, s, p.id) else if (s.id in run.presentLinks || s.id in run.addingLinks) adding += s.id to p.id else run.addingLinks[s.id] = p.id
            }
            parts.first().id.takeIf { it.isNotBlank() }?.let { run.newCache[key(s.id)] = it }
        }
        for (w in wholes) {
            if (run.listed(w.id)) { if (w.parts.any { it in sourceIds }) run.matched += w.id; continue }
            if (w.name == null || w.parts.any { it !in toCome }) continue
            val t = rehydrate(w.name.track(w.id))
            if (run.blocks(t)) { blocked += rows.filter { it.id in w.parts }; continue }
            if (run.out?.invoke(t) == true) { w.parts.forEach { run.leftOut[it] = w.id }; continue }
            run.put(t)
            run.matched += w.id
            for (p in w.parts) if (w.id in run.toAdd) run.addingLinks[p] = w.id else run.presentLinks[p] = w.id
        }
        if (run.toAdd.size > before) inOrder(run, rows)
        return Left(blocked, gone)
    }

    private fun there(run: Run, s: Track, id: String) {
        val main = run.presentLinks[s.id]
        if (main == null) { run.addingLinks.remove(s.id)?.let { adding += s.id to it }; run.presentLinks[s.id] = id } else if (main != id) present += s.id to id
    }

    /** What is added follows the source's order, each song's tracks one after the other. */
    private fun inOrder(run: Run, rows: List<Track>) {
        val more = adding.groupBy({ it.first }, { it.second })
        val all = LinkedHashMap(run.toAdd)
        run.toAdd.clear()
        for (s in rows) {
            val order = split[s.id]?.map { it.id }
            val mine = listOfNotNull(run.addingLinks[s.id]) + more[s.id].orEmpty()
            for (id in if (order == null) mine else mine.sortedBy { order.indexOf(it) }) all.remove(id)?.let { run.toAdd[id] = it }
        }
        run.toAdd += all
    }

    /** The songs this run adds more than one track of, each with those tracks. */
    fun added(run: Run): List<WholeSong> = srcTracks.distinctBy { it.id }.mapNotNull { s ->
        val order = split[s.id]?.map { it.id } ?: return@mapNotNull null
        val ids = (listOfNotNull(run.addingLinks[s.id]) + adding.filter { it.first == s.id }.map { it.second }).filter { it in run.toAdd }
        if (ids.isEmpty()) null else WholeSong(s, ids.sortedBy { order.indexOf(it) })
    }

    /** The songs that are several tracks on the target now, and how many tracks those are. */
    fun counted(run: Run): Pair<Int, Int> {
        val mine = split.keys.filter { it in run.presentLinks || it in run.addingLinks }
        return mine.size to mine.size + (present + adding).count { it.first in split }
    }

    companion object {
        /** Before an id of [com.xlollx.songport.data.PairState.partsTold]: a track seen off in a short listing only, that the person was not told of yet. */
        const val UNSAID = "?"

        /** The one among [listed] (by title and artist) that [p] is now: the nearest in length for a track [gone] or without an id, the very same recording where the service cannot tell ([unsure]). None of [taken], the song's other tracks. */
        private fun named(listed: Map<String, List<Track>>, p: SongPart, gone: Boolean, unsure: Boolean, taken: Set<String>): Track? {
            val same = listed[Wanted.titleKey(p.track())]?.filter { it.id !in taken } ?: return null
            return if (p.id.isBlank() || gone) same.minByOrNull { kotlin.math.abs(it.durationMs - p.ms) } else if (unsure) same.firstOrNull { SongParts.same(p, it) } else null
        }

        /** For the run of [job] from [srcId] to [dstKey] ([FileStore.matchTarget] of the target's [dstId]). */
        suspend fun of(
            env: Env, job: SyncJob, srcId: String, dstId: String, dstKey: String, srcTracks: List<Track>, sourceIds: Set<String>,
            /** Of the source's ids, those it has no more, as [renew]'s for the target. */
            lost: (suspend (List<String>) -> Set<String>?)? = null,
        ): PartsPlan {
            HubChoices.takeParts(env, job)
            val store = env.store
            val d = store.data
            val srcTarget = FileStore.matchTarget(srcId, job.source.playlistId)
            // The tracks here of a song there, under the ids they have now: their own names say which they are.
            val byName by lazy { srcTracks.filter { it.title.isNotBlank() && it.kind.isEmpty() }.groupBy { Wanted.titleKey(it) } }
            val old = HashSet<String>()
            val renewed = HashMap<String, List<SongPart>>()
            val several = SongParts.between(d, dstId, srcTarget)
            // Asked only of those that something here has the name of: every playlist's are known.
            val away = several.values.flatten().filter { p -> p.id.isNotBlank() && p.id !in sourceIds && p.title.isNotBlank() && Wanted.titleKey(p.track()) in byName }.map { it.id }.distinct()
            val told = if (away.isEmpty()) emptySet() else lost?.invoke(away)
            val back = several.map { (w, l) ->
                val key = FileStore.cacheKey(dstId, w, srcTarget)
                val now = l.map { p ->
                    if (p.id in sourceIds || p.title.isBlank()) return@map p
                    val t = named(byName, p, p.id in told.orEmpty(), told == null, l.mapTo(HashSet()) { it.id }) ?: return@map p
                    if (p.id.isNotBlank()) old += p.id
                    SongPart.of(t)
                }
                if (now != l && now.distinctBy { it.id }.size == now.size) renewed[key] = now
                Whole(w, (renewed[key] ?: l).map { it.id }, d.reviewDecisions[key]?.source, key)
            }.filter { w -> w.parts.none { it.isBlank() } }
            store.renewParts(renewed)
            val ids = back.mapTo(HashSet()) { it.id }
            val wholes = back + HubChoices.wholes(env, job).filter { it.id !in ids }
            return PartsPlan(store, srcId, dstKey, srcTracks, sourceIds, SongParts.between(store.data, srcId, dstKey), wholes.filter { w -> w.parts.any { it in sourceIds } }, old)
        }
    }
}
