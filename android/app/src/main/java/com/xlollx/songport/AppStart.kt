package com.xlollx.songport

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What a start of the process does with the saved state (reading it, finishing what was cut short,
 * setting every sync's work again), in the background and in order. It all ran in Application.onCreate:
 * with thousands of matches and dozens of syncs the first screen, and every alarm and broadcast that
 * wakes the app, waited for it. Whoever needs the state sooner still gets it from Store.get, which
 * waits for the reading under way and never reads twice.
 */
class AppStart(private val on: CoroutineDispatcher = Dispatchers.IO) {
    private val done = CompletableDeferred<Unit>()

    /** Runs [steps] one after the other, off the calling thread; one that fails is handed to [failed] and the others still run. */
    fun begin(steps: List<Pair<String, () -> Unit>>, failed: (String, Throwable) -> Unit = { _, _ -> }) {
        CoroutineScope(SupervisorJob() + on).launch {
            try {
                for ((name, step) in steps) try { step() } catch (e: Throwable) { runCatching { failed(name, e) } }
            } finally { done.complete(Unit) }
        }
    }

    /** For a worker: a sync begins after the start is over, as it always did (a collection being left must be gone by then). Never forever. */
    suspend fun await(atMostMs: Long = 60_000L) { withTimeoutOrNull(atMostMs) { done.await() } }

    companion object {
        /** This process' start. */
        val current = AppStart()
    }
}
