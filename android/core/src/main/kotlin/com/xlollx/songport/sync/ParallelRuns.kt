package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * "Sync all": several syncs at once, never two on the same account. Two syncs that share a
 * service account (two from the same Spotify, say) run one after the other, as every sync did
 * before 1.5.0: services slow down or refuse an account that asks too much at once, and two syncs
 * writing to one account could step on each other. Syncs on different accounts run side by side,
 * up to [MAX] together.
 *
 * The syncs of one multi sync all meet at its list (the hub, shared/Nway), which works as a lock for
 * one writer or many readers: a sync into the hub ("up") runs alone, after every sync of the hub
 * asked before it, and no later one starts before it has ended; the syncs from the hub ("down") only
 * read it and run together, each to another service. A sync of a hub that joins another one at work
 * is a help, never more load than there was: it starts only while no other sync of this process uses
 * its service, whatever started that one, and while fewer than [MAX] run in all.
 * Kotlin puro: coperto dai test.
 */
object ParallelRuns {
    const val MAX = 3

    /** What a sync holds while it runs: each account it reads or writes; for files, the file itself. A multi sync's own list is no account ([Hold.hub]). */
    fun keys(job: SyncJob, env: Env? = null): Set<String> = sides(job, env) { it }

    /** A playlist by rules ([RulesProvider]) reads the accounts of the lists behind it ([env] knows them). */
    private fun sides(job: SyncJob, env: Env?, of: (String) -> String): Set<String> = (
        (if (job.source.provider == RulesProvider.SERVICE && env != null) RulesProvider.readsFrom(env, job.source.playlistId.orEmpty()) else listOf(job.source)) + job.target
    ).filter { it.provider != SharedProvider.ID }.map { ref ->
        if (ref.provider == LocalFilesProvider.id) "${ref.provider}:${ref.playlistId ?: ref.playlistName}" else of(ref.provider)
    }.toSet()

    /** A sync that runs, or waits to, for the [run] that is its [owner]. */
    private class Hold(val job: SyncJob, val owner: Any, env: Env?) {
        val accounts = keys(job, env)
        /** Its services whichever the account or the route (Spotify's API and its web player): the pace a service bears is often one for all. */
        val services = sides(job, env) { FileStore.family(it) }
        /** The multi sync's (or shared playlist's) list it reads or writes. */
        val hub = SharedGroups.sharedSide(job)
        val writesHub = job.target.provider == SharedProvider.ID

        /** This one and [o], of the same [run], can be at work together. */
        fun besides(o: Hold): Boolean = when {
            hub == null || o.hub == null -> accounts.none { it in o.accounts }
            else -> hub == o.hub && !writesHub && !o.writesHub && services.none { it in o.services }
        }
    }

    /** Every sync at work in this process, whatever started it. */
    private val held = MutableStateFlow<List<Hold>>(emptyList())

    private fun release(h: Hold) = held.update { all -> all.filter { it !== h } }

    /** The first of [pending] that can start now, taken out of it and noted as at work; null when all must wait. */
    private fun claim(pending: MutableList<Hold>, owner: Any, max: Int): Hold? = synchronized(this) {
        val all = held.value
        val mine = all.filter { it.owner === owner }
        if (mine.size >= max) return null
        val hubMates = mine.filter { it.hub != null }
        val next = pending.withIndex().firstOrNull { (i, h) ->
            mine.all { h.besides(it) } &&
                // In their hub's order: a reader never passes a writer asked before it, nor a writer anyone.
                (h.hub == null || pending.subList(0, i).none { it.hub == h.hub && (it.writesHub || h.writesHub) }) &&
                // Beside another sync of its hub: only where nothing else is at work.
                (h.hub == null || hubMates.isEmpty() || (
                    all.size < MAX && all.none { o -> o.owner !== owner && h.services.any { it in o.services } } &&
                        // A pause asked for on all that run is a pause of the whole: nothing new starts under it.
                        !hubMates.all { SyncState.isPaused(it.job.id) }))
        }?.value ?: return null
        pending.remove(next)
        held.update { it + next }
        next
    }

    /** Runs [block] for every job in [jobs], in their order, as many at once as the accounts allow. */
    suspend fun run(jobs: List<SyncJob>, max: Int = MAX, env: Env? = null, block: suspend (SyncJob) -> Unit) = coroutineScope {
        val owner = Any()
        val pending = jobs.mapTo(ArrayList()) { Hold(it, owner, env) }
        while (true) {
            // Read before choosing: a change in between is seen below at once.
            val seen = held.value
            val paused = SyncState.paused.value
            while (true) {
                val next = claim(pending, owner, max) ?: break
                // On completion, not in a finally: also when it is cancelled before its first step.
                launch { block(next.job) }.invokeOnCompletion { release(next) }
            }
            if (pending.isEmpty()) break
            combine(held, SyncState.paused) { h, p -> h !== seen || p !== paused }.first { it }
        }
    }

    /** Runs [block], a run of [job] started outside [run], noted as at work: what may join a multi sync's run looks at it too. It waits for nothing. */
    suspend fun <T> noted(job: SyncJob, env: Env? = null, block: suspend () -> T): T {
        val h = Hold(job, Any(), env)
        held.update { it + h }
        try { return block() } finally { release(h) }
    }
}
