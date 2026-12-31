package com.xlollx.songport.sync

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.shared.SharedProvider

/**
 * The order likes are written in. Liked songs show the last one saved on top, so new likes go in from the
 * oldest to the newest by the day they were liked, those of several services woven together; a service that
 * takes the day of a like ([MusicProvider.likeDateStep]) gets it too, and puts the song among those already
 * there. A like already on the service is never taken off and saved again to move it: its day, and what the
 * service learnt from it, would be lost.
 */
internal object LikeOrder {
    /** No service had likes before; a day before it is a field left at zero, or a mistake. */
    private const val FIRST = 946_684_800_000L // 1 January 2000
    private const val CLOCKS_APART_MS = 10 * 60_000L

    /**
     * [toAdd], the songs to add to [targetId] on [dst], in the order to write them. [sources]: the source song of each,
     * by the id on [dst]; [sourceOrder]: the source's songs, by id, as it lists them. Only the songs of a liked list,
     * or going into one, change place; none is ever left out.
     */
    fun additions(
        env: Env, job: SyncJob, src: MusicProvider, dst: MusicProvider, targetId: String, toAdd: List<Track>,
        sources: Map<String, Track>, sourceOrder: List<String>, now: Long = System.currentTimeMillis(),
    ): List<Track> {
        val toLikes = targetId == MusicProvider.LIKED_ID
        val fromLikes = job.source.playlistId == MusicProvider.LIKED_ID
        val fromGroup = src.id == SharedProvider.ID
        val byRules = src.id == RulesProvider.SERVICE
        // The list of a multi sync goes from the oldest to the newest: likes enter it so.
        if (!toLikes && !(fromLikes && dst.id == SharedProvider.ID) && !byRules) return if (MusicProvider.isLibrary(targetId)) toAdd.asReversed() else toAdd
        val place = HashMap<String, Int>().apply { sourceOrder.forEachIndexed { i, id -> putIfAbsent(id, i) } }
        val listed = toAdd.sortedBy { t -> sources[t.id]?.let { place[it.id] } ?: Int.MAX_VALUE }
        // A playlist by rules has an order of its own, whichever songs were found first.
        if (byRules && !MusicProvider.isLibrary(targetId)) return listed
        // Every other list has its newest, or what it shows first, on top.
        val oldestFirst = if (fromGroup) listed else listed.asReversed()
        val days = src.likeDates(env, job.source.playlistId.orEmpty(), sources.values.toList()).filterValues { it in FIRST..now + CLOCKS_APART_MS }
        fun day(t: Track): Long = sources[t.id]?.let { days[it.id] }?.coerceAtMost(now) ?: 0
        val dated = oldestFirst.map { day(it) }
        if (dated.none { it > 0 }) return oldestFirst
        // A song with no day stays beside its neighbour of the same list: just before the next one liked after it.
        val near = LongArray(dated.size)
        for (i in dated.indices.reversed()) near[i] = if (dated[i] > 0) dated[i] else near.getOrElse(i + 1) { 0 }
        for (i in dated.indices) if (near[i] == 0L) near[i] = near.getOrElse(i - 1) { 0 }
        val order = dated.indices.sortedBy { near[it] }
        val step = if (toLikes) dst.likeDateStep(env) else 0
        if (step <= 0) return order.map { oldestFirst[it] }
        if (watchedElsewhere(env, job, targetId)) {
            env.log("engine", "${job.name}: another sync compares ${dst.displayName}'s Liked songs with its own days: the likes go in by date, without telling ${dst.displayName} the day")
            return order.map { oldestFirst[it].copy(addedAt = 0) }
        }
        // Two likes within one step would change places on the service: the older one a step before, back from the newest.
        val given = LongArray(dated.size)
        var after = Long.MAX_VALUE
        for (i in order.asReversed()) {
            if (dated[i] == 0L) continue
            val step0 = minOf(dated[i] / step, after - 1)
            given[i] = if (step0 == dated[i] / step) dated[i] else step0 * step
            after = step0
        }
        return order.map { oldestFirst[it].copy(addedAt = given[it]) }
    }

    /**
     * Another two-way sync on the same Liked songs tells a song liked again from one unliked elsewhere by its day
     * (SyncEngine, addedSince): a like of today with a day of the past would read there as one to take off.
     */
    private fun watchedElsewhere(env: Env, job: SyncJob, targetId: String): Boolean {
        val target = TargetLocks.key(job.target.copy(playlistId = targetId)) ?: return true
        return env.store.data.syncs.any { o ->
            o.id != job.id && o.id != job.linkedJobId && o.linkedJobId != job.id && o.linkedJobId != null &&
                (TargetLocks.key(o.target) == target || TargetLocks.key(o.source) == target)
        }
    }
}
