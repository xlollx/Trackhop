package com.xlollx.songport.phone

import com.xlollx.songport.model.Progress
import com.xlollx.songport.server.ServerEnv
import com.xlollx.songport.sync.SyncState

/** The syncs at work, seen from the phone's own side: [secondsLeft] is -1 until the pace of the songs so far says it. */
class SyncWork(val title: String, val service: String, val done: Int, val total: Int, val secondsPerSong: Double, val secondsLeft: Int)

/** [work]: null when no sync counts songs now. [ended]: what the syncs that ended since the last look did, a line each; [failed] when one of them did not go well. */
class SyncLook(val work: SyncWork?, val ended: List<String>, val failed: Boolean)

/**
 * What an iPhone needs to know of the syncs, and the pages do not say: how long they still take, since the screen has to stay
 * on for that long, and what ended while nobody looked. The time is measured, not looked up: the pace of the last minute,
 * whatever the service, the line and the songs already known make of it.
 */
internal class SyncWatch(private val env: ServerEnv, private val now: () -> Long = java.lang.System::currentTimeMillis) {
    private class Sample(val at: Long, val done: Int)
    private class Counting(val step: Progress.Step, var done: Int, var total: Int) { val samples = ArrayDeque<Sample>() }
    private val counting = HashMap<String, Counting>()
    private var running = emptyMap<String, String?>()
    private var pausedByHand: Set<String>? = null

    fun look(): SyncLook {
        val at = SyncState.running.value
        for ((id, p) in at) {
            // A wait counts seconds, not songs: the last count of songs stays.
            if (p == null || p.isWait || p.total <= 0) continue
            val c = counting[id]?.takeIf { it.step == p.step } ?: Counting(p.step, p.done, p.total).also { counting[id] = it }
            c.done = p.done; c.total = p.total
            c.samples += Sample(now(), p.done)
            while (c.samples.size > 2 && now() - c.samples.first().at > WINDOW_MS) c.samples.removeFirst()
        }
        counting.keys.retainAll(at.keys)
        // Ended since the last look: each with the report it left, unless it left none (stopped before it began).
        val over = running.filterKeys { it !in at }.mapNotNull { (id, before) ->
            val job = env.store.job(id) ?: return@mapNotNull null
            job.lastReportId?.takeIf { it != before }?.let { r -> env.store.report(r) }
        }.filter { !it.stopped && it.error != env.text("sync_stopped") } // The person stopped it: no news to them.
        running = at.keys.associateWith { id -> if (id in running) running[id] else env.store.job(id)?.lastReportId }
        return SyncLook(work(), over.map { r ->
            r.jobName + ": " + (r.error ?: ("${songs(r.added)} added" + if (r.unmatched.isEmpty()) "" else ", ${number(r.unmatched.size)} not found"))
        }, over.any { it.error != null })
    }

    private fun work(): SyncWork? {
        if (counting.isEmpty()) return null
        val all = counting.map { (id, c) ->
            // The songs known from before go by at once, hundreds in an instant: the pace is that of the last ones, looking
            // back only as far as it takes to say something (a slow service: up to a minute).
            val last = c.samples.last()
            val first = c.samples.lastOrNull { last.at - it.at >= RECENT_MS && last.done - it.done >= 5 } ?: c.samples.first()
            val made = last.done - first.done
            val pace = if (made >= 3 && last.at - first.at >= 8_000) (last.at - first.at) / 1000.0 / made else -1.0
            Triple(id, c, pace)
        }
        // The one that ends last says how long.
        val (id, c, pace) = all.maxBy { (_, c, pace) -> if (pace < 0) 0.0 else pace * (c.total - c.done) }
        val job = env.store.job(id)
        return SyncWork(
            title = if (all.size > 1) "${all.size} syncs" else job?.name.orEmpty(),
            service = job?.target?.provider?.let { com.xlollx.songport.providers.Providers.byId(it) }?.displayName.orEmpty(),
            done = all.sumOf { it.second.done }, total = all.sumOf { it.second.total },
            secondsPerSong = pace, secondsLeft = if (pace < 0) -1 else (pace * (c.total - c.done)).toInt(),
        )
    }

    fun sleep() {
        if (pausedByHand != null) return
        pausedByHand = SyncState.paused.value
        SyncState.pauseAll()
    }

    fun goOn() {
        val before = pausedByHand ?: return
        pausedByHand = null
        // The pace before the sleep says nothing of the pace after it.
        counting.clear()
        SyncState.resumeAll()
        before.forEach { if (it in SyncState.running.value) SyncState.pause(it) }
    }

    private fun number(n: Int) = n.toString().reversed().chunked(3).joinToString(",").reversed()
    private fun songs(n: Int) = if (n == 1) "1 song" else "${number(n)} songs"
    private companion object { const val WINDOW_MS = 60_000L; const val RECENT_MS = 12_000L }
}
