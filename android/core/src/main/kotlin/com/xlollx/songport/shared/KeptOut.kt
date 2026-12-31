package com.xlollx.songport.shared

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.sync.SavedMatches

/**
 * The songs that an "Ignore" keeps out of a sync. Of a multi sync, those that an earlier choice keeps off one of its playlists ([com.xlollx.songport.model.SyncReport.keptOut]):
 * whether that choice still stands, and taking it back. It is always an "Ignore" of a review: made on the
 * group's own list, or before that for the same song of another playlist of the group ([HubChoices]).
 */
object KeptOut {
    /** The ignored entries that keep the song [id] of the group's list off [m]'s playlist, as (service, id there). */
    private fun choices(env: Env, m: Nway.Member, id: String, elsewhere: Map<String, List<Pair<String, String>>>): List<Pair<String, String>> {
        val dst = target(m)
        val own = SharedProvider.ID to id
        val here = id in m.down.ignoredSourceIds || env.store.isIgnored(own.first, id, dst)
        // A match on the group's own list wins over what was ignored on another playlist.
        val there = if (env.store.cachedMatch(own.first, id, dst) != null) emptyList() else elsewhere[id].orEmpty().filter { (service, x) -> env.store.isIgnored(service, x, dst) }
        return if (here) listOf(own) + there else there
    }

    private fun target(m: Nway.Member) = target(m.down)
    private fun target(job: SyncJob) = FileStore.matchTarget(job.target.provider, job.target.playlistId)

    /** The songs [m]'s own choices still keep out, among [ids] of the group's list. It reads the group's common states: not on the main thread. */
    fun still(env: Env, m: Nway.Member, ids: Collection<String>): Set<String> {
        val elsewhere = HubChoices.elsewhere(env.store.data, m)
        val now = env.store.job(m.down.id)?.let { m.copy(down = it) } ?: return emptySet()
        return ids.filterTo(HashSet()) { choices(env, now, it, elsewhere).isNotEmpty() }
    }

    /**
     * Takes back every choice that keeps the song [id] off [m]'s playlist, as "Forget" in Saved matches does: the next
     * sync looks for it again and adds it if it is there, and so do the other syncs between the same two services.
     * Nothing is written to any playlist here. False when nothing kept it out any more.
     */
    fun letIn(env: Env, m: Nway.Member, id: String): Boolean {
        val d = env.store.data
        val now = env.store.job(m.down.id)?.let { m.copy(down = it) } ?: return false
        return forget(env, now.down, choices(env, now, id, HubChoices.elsewhere(d, m)))
    }

    /** [still] for any sync: of a multi sync's own as above, of another one what it ignores itself, or any sync between its two services does. */
    fun still(env: Env, job: SyncJob, ids: Collection<String>): Set<String> {
        member(env, job)?.let { return still(env, it, ids) }
        val now = env.store.job(job.id) ?: job
        return ids.filterTo(HashSet()) { ignored(env, now, it) }
    }

    /** [letIn] for any sync. */
    fun letIn(env: Env, job: SyncJob, id: String): Boolean {
        member(env, job)?.let { return letIn(env, it, id) }
        val now = env.store.job(job.id) ?: return false
        return forget(env, now, if (ignored(env, now, id)) listOf(now.source.provider to id) else emptyList())
    }

    private fun member(env: Env, job: SyncJob): Nway.Member? =
        Nway.groups(env).firstNotNullOfOrNull { g -> Nway.members(env, g).firstOrNull { it.down.id == job.id } }

    private fun ignored(env: Env, job: SyncJob, id: String) = id in job.ignoredSourceIds || env.store.isIgnored(job.source.provider, id, target(job))

    private fun forget(env: Env, job: SyncJob, choices: List<Pair<String, String>>): Boolean {
        val d = env.store.data
        val out = choices.mapTo(HashSet()) { (service, x) -> FileStore.family(service) to x }
        if (out.isEmpty()) return false
        val dst = FileStore.family(target(job))
        val known = SavedMatches.entries(d).filter { it.target == dst && (it.source to it.sourceId) in out }
        // Ignored in this sync alone, with no entry of its own.
        val alone = (out - known.map { it.source to it.sourceId }.toSet()).map { (s, x) -> SavedMatches.Entry(s, x, dst, SavedMatches.Kind.IGNORED, null, 0, emptySet()) }
        SavedMatches.forget(env.store, known + alone)
        env.log("engine", "${job.name}: a song kept out by an earlier choice is let in again: the next sync looks for it")
        return true
    }
}
