package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * "I've got them" on Missing on my server ([Wanted]): the user's server is asked to read its files
 * again, waited for, and then the syncs that missed the ticked songs run and complete their
 * playlists. Asked for by hand only; the phone and Desktop/Docker each start the syncs their own way.
 */
object LibraryRescan {
    /** [servers]: the provider ids to ask; [syncs]: the syncs to run after, whose last run missed a ticked song there; [songs]: how many are ticked. */
    data class Plan(val servers: List<String>, val syncs: List<String>, val songs: Int)

    /** How it went with one server: it read its files ([READ]), still reads after [WAIT_MS] ([SLOW]), takes this from an administrator only ([ADMIN]), or did not answer ([FAILED], [why]). */
    data class Outcome(val server: String, val result: Result, val why: String = "") {
        /** In words, for the page and the screen: [label] is the server's name there. */
        fun text(env: Env, label: String): String = when (result) {
            Result.READ -> env.text("wanted_rescan_done", label)
            Result.SLOW -> env.text("wanted_rescan_slow", label)
            Result.ADMIN -> env.text("wanted_rescan_admin", label)
            Result.FAILED -> env.text("wanted_rescan_failed", label, why)
        }
    }

    enum class Result { READ, SLOW, ADMIN, FAILED }

    const val WAIT_MS = 30 * 60_000L
    private const val POLL_MS = 5_000L

    /** What the ticked songs of [data] ask for; null when none is ticked, or their servers have no such call ([MusicProvider.canStartScan]). */
    fun plan(data: StoreData, provider: (String) -> MusicProvider? = { Providers.byId(it) }): Plan? {
        val able = HashMap<String, Boolean>()
        fun asks(id: String) = able.getOrPut(id) { provider(id)?.canStartScan == true }
        val got = Wanted.list(data, filter = Wanted.Filter(withGot = true)).filter { it.got }
            .map { w -> w.syncs.filter { !it.syncId.startsWith(Wanted.ORIGIN_PREFIX) && asks(it.target) } }.filter { it.isNotEmpty() }
        if (got.isEmpty()) return null
        return Plan(got.flatten().map { it.target }.distinct(), got.flatten().map { it.syncId }.distinct(), got.size)
    }

    /**
     * Asks each of [servers] in turn and waits until it has read its files, at most [waitMs]. Never
     * throws for a server that refuses or does not answer: that is its [Outcome], and the syncs run
     * all the same (a server that watches its folders may have the songs already).
     */
    suspend fun run(env: Env, servers: List<String>, waitMs: Long = WAIT_MS, pollMs: Long = POLL_MS, onServer: (String) -> Unit = {}): List<Outcome> = servers.map { id ->
        onServer(id)
        val p = Providers.byId(id) ?: return@map Outcome(id, Result.FAILED, "unknown service")
        val out = try {
            if (!p.startScan(env)) Outcome(id, Result.ADMIN) else Outcome(id, if (finished(env, p, waitMs, pollMs)) Result.READ else Result.SLOW)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Outcome(id, Result.FAILED, e.message ?: e.javaClass.simpleName)
        }
        env.log("wanted", "${p.displayName}: library scan asked: ${out.result.name.lowercase()}")
        out
    }

    /** True once the scan is over. A server starts it a moment after it says yes: "not reading" counts once it was seen reading, or said twice more. */
    private suspend fun finished(env: Env, p: MusicProvider, waitMs: Long, pollMs: Long): Boolean {
        var seen = false
        var idle = 0
        var waited = 0L
        while (waited < waitMs) {
            delay(pollMs); waited += pollMs
            when (p.scanRunning(env)) {
                true -> { seen = true; idle = 0 }
                false -> if (seen || ++idle >= 3) return true
                // It cannot tell: a minute, and the next run finds what came later.
                null -> if (waited >= minOf(waitMs, 60_000L)) return false
            }
        }
        return false
    }

    /** The syncs of [plan] as they are now, their last not found to be searched afresh. */
    fun ready(env: Env, plan: Plan): List<SyncJob> =
        plan.syncs.mapNotNull { id -> env.store.data.jobs.firstOrNull { it.id == id } }.onEach { env.store.forgetLastMisses(it) }
}
