package com.xlollx.songport.phone

import com.xlollx.songport.model.Progress
import com.xlollx.songport.server.PhoneSettings.say
import com.xlollx.songport.server.PhoneSettings.number
import com.xlollx.songport.server.ServerEnv
import com.xlollx.songport.sync.SyncState

/** The syncs the person started, as iOS shows them while the app is off the screen: [done] of [total] parts of a bar, and a few [words]. */
class Going(val title: String, val words: String, val done: Long, val total: Long)

/**
 * The progress iOS 26 asks for while a sync goes on off the screen (BGContinuedProcessingTask). It ends one that stands still
 * for about half a minute, and one whose bar is full: so [Going.done] grows at every look, also while a service makes the sync
 * wait, never goes back and is never the whole before the end. Several syncs at once or in a row are one bar, that gets longer.
 * Only what the person started: what a schedule started, or what they paused, is no reason to go on.
 */
internal class Onward(private val env: ServerEnv, private val now: () -> Long = java.lang.System::currentTimeMillis) {
    private class Part { var at = 0L; var searching = false; var songs = 0; var of = 0 }
    private val parts = LinkedHashMap<String, Part>()
    private var looked = 0L

    /** [held]: the syncs made to wait by the app itself, which are the person's all the same. */
    fun look(held: Boolean): Going? {
        val running = SyncState.running.value
        val paused = if (held) emptySet() else SyncState.paused.value
        val mine = running.filterKeys { it !in paused && !SyncState.startedBySchedule(it) }
        val batches = SyncState.batches.value.values.filter { b -> !b.stopped && !b.paused && b.order.any { it in mine || it in parts } }
        if (mine.isEmpty() && batches.all { it.left.isEmpty() }) { parts.clear(); return null }
        val since = (now() - looked).coerceIn(0, 10_000); looked = now()
        for ((id, p) in mine) {
            val part = parts.getOrPut(id) { Part() }
            val there = p?.let { reached(part, it) } ?: 0
            // Nothing new to count: a hair further all the same, less and less, so that it never gets there by itself.
            part.at = if (there > part.at) there else part.at + maxOf(1, (MOST - part.at) / 100_000_000 * since)
        }
        for ((id, part) in parts) if (id !in running) part.at = WHOLE
        val later = batches.flatMap { it.left }.toSet().count { it !in parts }
        val one = mine.keys.singleOrNull()?.takeIf { parts.size == 1 && later == 0 }
        return Going(
            title = one?.let { env.store.job(it)?.name } ?: say("ios_several", parts.size + later),
            words = words(mine), done = parts.values.sumOf { it.at }, total = WHOLE * (parts.size + later),
        )
    }

    private fun reached(part: Part, p: Progress): Long {
        fun between(from: Int, to: Int) = (from + (to - from) * (if (p.total > 0) p.done.coerceIn(0, p.total).toDouble() / p.total else 0.0)).let { (it * WHOLE / 100).toLong() }
        return when (p.step) {
            Progress.Step.FETCH_SOURCE -> between(0, 2)
            Progress.Step.CREATE_TARGET, Progress.Step.FETCH_TARGET -> between(2, 5)
            Progress.Step.MATCHING -> {
                // The songs' codes are looked up first, and counted as songs too: the search itself says which song it is at.
                if (p.label != null) part.searching = true
                if (part.searching) { part.songs = p.done; part.of = p.total; between(10, 85) } else between(5, 10)
            }
            Progress.Step.ADDING -> between(85, 97)
            Progress.Step.REMOVING, Progress.Step.BACKUP, Progress.Step.DEDUPE, Progress.Step.ORDERING -> between(97, 98)
            Progress.Step.WAITING, Progress.Step.NETWORK_RETRY, Progress.Step.HELD -> 0
        }
    }

    /** "1,240 of 5,000"; while every sync waits for its service, for how long still. */
    private fun words(mine: Map<String, Progress?>): String {
        val waits = mine.values.filterNotNull().filter { it.isWait }
        if (waits.isNotEmpty() && waits.size == mine.size) waits.minBy { it.total - it.done }.let { return say("ios_waits", (it.total - it.done).coerceAtLeast(0)) }
        val counted = parts.values.filter { it.of > 0 }
        return if (counted.isEmpty()) say("ios_reads") else say("ios_of", number(counted.sumOf { it.songs }), number(counted.sumOf { it.of }))
    }

    private companion object { const val WHOLE = 1_000_000_000_000L; const val MOST = WHOLE / 100 * 98 }
}
