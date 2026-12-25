package com.xlollx.songport.sync

import com.xlollx.songport.model.Progress
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Stato in memoria delle sync in corso (per la UI), con pausa e interruzione richieste dall'utente. */
object SyncState {
    private val _running = MutableStateFlow<Map<String, Progress?>>(emptyMap())
    val running: StateFlow<Map<String, Progress?>> get() = _running
    private val _paused = MutableStateFlow<Set<String>>(emptySet())
    val paused: StateFlow<Set<String>> get() = _paused
    private val _stopping = MutableStateFlow<Set<String>>(emptySet())
    /** Stop asked for, not yet reached: the engine stops at its next step, the card says so meanwhile. */
    val stopping: StateFlow<Set<String>> get() = _stopping
    private val _parked = MutableStateFlow<Set<String>>(emptySet())
    /**
     * Syncs whose engine is really waiting in [checkpoint]. Pause is cooperative: it is asked for at
     * once ([paused]) but the engine only parks at its next step, so a sync in [paused] and not here
     * is still finishing a step ("Pausing"); one in both is paused for real ("Paused").
     */
    val parked: StateFlow<Set<String>> get() = _parked

    /** Where a running sync stands, as every surface (cards, top pill, notification) shows it. */
    enum class Run { RUNNING, PAUSING, PAUSED, STOPPING }

    /** How many of the running syncs are paused for real; the rest (pausing ones too) are still at work. */
    data class Tally(val total: Int, val paused: Int) {
        val running: Int get() = total - paused
        val allPaused: Boolean get() = total > 0 && paused == total
        val somePaused: Boolean get() = paused in 1 until total
    }

    /** A stop comes first (it goes through a pause); "Paused" only once the engine has parked. */
    fun runOf(pauseAsked: Boolean, parked: Boolean, stopping: Boolean): Run = when {
        stopping -> Run.STOPPING
        pauseAsked && parked -> Run.PAUSED
        pauseAsked -> Run.PAUSING
        else -> Run.RUNNING
    }

    fun runOf(jobId: String, paused: Set<String>, parked: Set<String>, stopping: Set<String>): Run =
        runOf(jobId in paused, jobId in parked, jobId in stopping)

    /** Several syncs shown as one (a multi sync's services at work together): at work while one of them is, paused once all are. */
    fun runOf(jobIds: Collection<String>, paused: Set<String>, parked: Set<String>, stopping: Set<String>): Run {
        val runs = jobIds.map { runOf(it, paused, parked, stopping) }
        return when {
            runs.isEmpty() || Run.RUNNING in runs -> Run.RUNNING
            Run.STOPPING in runs -> Run.STOPPING
            Run.PAUSING in runs -> Run.PAUSING
            else -> Run.PAUSED
        }
    }

    fun run(jobId: String): Run = runOf(jobId, _paused.value, _parked.value, _stopping.value)

    fun tally(running: Collection<String>, paused: Set<String>, parked: Set<String>, stopping: Set<String>): Tally =
        Tally(running.size, running.count { runOf(it, paused, parked, stopping) == Run.PAUSED })

    /** What happened to one source track during the run, for the live view. */
    enum class Outcome { FOUND, CACHED, NOT_FOUND, ADDED, ADD_FAILED, REMOVED }
    /**
     * [track]: the source song itself, for its cover (1.18); [uncertain]: found, but to be confirmed in
     * the review; [differs]: what was found reads otherwise than the source (so the row says it).
     */
    class LiveItem(
        val source: String, val result: String?, val outcome: Outcome,
        val track: com.xlollx.songport.model.Track? = null, val uncertain: Boolean = false,
    ) {
        val differs: Boolean get() = result != null && !result.equals(source, ignoreCase = true)
    }

    private val _items = MutableStateFlow<Map<String, List<LiveItem>>>(emptyMap())
    /** Tracks processed so far per running job, newest first (capped). */
    val items: StateFlow<Map<String, List<LiveItem>>> get() = _items

    // Every change is an atomic update: syncs run on several threads at once, and a lost write
    // would bring a finished sync back as running for good.
    /**
     * Held while the marks of a run change together: its start, its end and what the person asks of it. The end of
     * one run and the start of the next can come at the same moment, a tap on the notification a moment after either.
     * A leaf: nothing else is taken or called under it.
     */
    private val marks = Any()

    /** [scheduled]: by its schedule (or going on after the day's limit), not asked for by hand now. */
    fun start(jobId: String, scheduled: Boolean = false) = synchronized(marks) {
        // A Pause or a Stop that came after the last run had ended was for that one: this one would wait for ever, or end at once.
        clear(jobId)
        bySchedule.update { if (scheduled) it + jobId else it - jobId }
        _running.update { it + (jobId to null) }; _items.update { it + (jobId to emptyList()) }
    }
    private val bySchedule = MutableStateFlow<Set<String>>(emptySet())
    /** True while [jobId] runs and its schedule started it. */
    fun startedBySchedule(jobId: String) = jobId in bySchedule.value && jobId in _running.value
    /** Where [jobId] stands. Only while it runs: a step that comes after its end (a run given up on, that answers late) would show it as running for good. */
    fun progress(jobId: String, p: Progress) { _running.update { if (jobId in it) it + (jobId to p) else it } }
    /** As [progress]: nothing is kept of a sync that is not running. */
    fun item(jobId: String, item: LiveItem) {
        _items.update { all -> if (jobId in all) all + (jobId to (listOf(item) + all[jobId].orEmpty()).take(MAX_ITEMS)) else all }
    }
    /** The run is over; asked again, or of a sync that never ran, it changes nothing. */
    fun finish(jobId: String) = synchronized(marks) {
        _running.update { it - jobId }
        bySchedule.update { it - jobId }
        _items.update { it - jobId }
        clear(jobId)
    }
    private fun clear(jobId: String) {
        _paused.update { it - jobId }
        _stopping.update { it - jobId }
        _parked.update { it - jobId }
    }

    private const val MAX_ITEMS = 1000

    /** How one sync of a [Batch] ended; [skipped] says why it never ran (and then the rest is empty). */
    data class JobResult(
        val ok: Boolean = true, val offline: Boolean = false, val error: String? = null,
        val added: Int = 0, val removed: Int = 0, val notFound: Int = 0, val held: Int = 0, val skipped: String? = null,
    ) {
        /** Failed for real: no internet is not a failure (it runs again by itself), nor is a sync that was skipped. */
        val failed: Boolean get() = !ok && !offline && skipped == null
    }

    /**
     * Several syncs run by one worker (a multi sync's "Sync now"), as many at once as [ParallelRuns] lets: [order] is the
     * syncs' ids as they are asked, [finished] those over, in the order they ended, each with its [outcomes].
     * [group]: the multi sync they all belong to, when they do. In memory only, as the rest of this
     * object: a worker stopped by the system ends its record, and its next start makes a new one.
     */
    data class Batch(
        val id: String, val group: String?, val order: List<String>,
        val finished: List<String> = emptyList(), val outcomes: Map<String, JobResult> = emptyMap(),
        /** The person stopped it whole ([stopGroup], [stopAll]): none of its syncs starts any more. */
        val stopped: Boolean = false,
        /** The person paused it whole ([pauseGroup], [pauseAll]): the next of its syncs starts paused. */
        val paused: Boolean = false,
    ) {
        /** The syncs still to run or running, in order. */
        val left: List<String> get() = order.filter { it !in finished }
        /** Where [jobId] stands among the batch's syncs, from 1; 0 when it is not one of them. */
        fun place(jobId: String): Int = order.indexOf(jobId) + 1
    }

    private val _batches = MutableStateFlow<Map<String, Batch>>(emptyMap())
    /** The batches under way, by id. */
    val batches: StateFlow<Map<String, Batch>> get() = _batches

    /** Started again by the system while its paused sync still waits ([checkpoint]), a batch is still paused: the others wait with it. */
    fun batchStart(id: String, group: String?, order: List<String>) { _batches.update { it + (id to Batch(id, group, order, paused = it[id]?.paused == true)) } }
    /** [jobId] of batch [id] is over (or was skipped). A sync that is not of the batch, or a batch that is over, changes nothing. */
    fun batchDone(id: String, jobId: String, result: JobResult) {
        _batches.update { all ->
            val b = all[id]?.takeIf { jobId in it.order } ?: return@update all
            all + (id to b.copy(finished = b.finished.filter { it != jobId } + jobId, outcomes = b.outcomes + (jobId to result)))
        }
    }
    /** The batch is over, or its worker was stopped: answers it as it stood. */
    fun batchEnd(id: String): Batch? { val b = _batches.value[id]; _batches.update { it - id }; return b }
    /** Held by who starts a sync of a multi sync and by who stops the whole: a sync is either stopped or never started, none slips between. */
    private val turn = Any()
    fun <T> turn(block: () -> T): T = synchronized(turn) { block() }

    /** The turn of [jobId] in batch [id]: started (paused, when the batch is), or false when the batch was stopped (or is over). */
    fun startInBatch(id: String, jobId: String, scheduled: Boolean = false): Boolean = turn {
        val b = _batches.value[id]?.takeIf { !it.stopped } ?: return@turn false
        start(jobId, scheduled)
        if (b.paused) mark(jobId)
        true
    }

    /** What [stopGroup] and [stopAll] found: the syncs that were running, and those of the batches that will now never start. */
    data class GroupStop(val running: List<String>, val neverStarted: List<String>, val order: List<String>)

    /** Stops a multi sync's run whole: those of its syncs ([jobIds]) that run, and the turns of the ones that wait. Asked again it finds nothing more. */
    fun stopGroup(group: String, jobIds: Collection<String>): GroupStop = turn {
        stopWhole(jobIds.filter { it in _running.value }) { it.group == group }
    }

    /** "Stop all": every sync at work, and the turns that come after in what one worker runs, plain syncs as well. Asked again it finds nothing more. */
    fun stopAll(): GroupStop = turn { stopWhole(_running.value.keys.toList()) { true } }

    /** Under [turn]: stops [running], and the batches that are [mine], whose syncs that wait are over as skipped. */
    private fun stopWhole(running: List<String>, mine: (Batch) -> Boolean): GroupStop {
        fun waiting(b: Batch) = if (b.stopped) emptyList() else b.left.filter { it !in running }
        val before = _batches.value.values.filter(mine)
        _batches.update { all ->
            all.mapValues { (_, b) ->
                if (b.stopped || !mine(b)) b else waiting(b).let { left ->
                    b.copy(stopped = true, finished = b.finished + left, outcomes = b.outcomes + left.associateWith { JobResult(skipped = STOPPED) })
                }
            }
        }
        running.forEach { stop(it) }
        // One sync can wait in two batches (Sync all while a transfer runs): it is one.
        return GroupStop(running, before.flatMap(::waiting).distinct(), before.flatMap { it.order })
    }

    /** [JobResult.skipped] of a sync stopped before its turn: with its multi sync, with all of them, or while it waited for its place. */
    const val STOPPED = "stopped before its turn"

    /** The batch under way that runs [group]'s syncs. */
    fun batchOf(group: String, batches: Map<String, Batch> = _batches.value): Batch? = batches.values.firstOrNull { it.group == group }

    fun pause(jobId: String) = mark(jobId)
    private fun mark(jobId: String) = synchronized(marks) { _paused.update { it + jobId } }
    /** One of a paused multi sync's syncs resumed: the ones after it start as usual again. */
    fun resume(jobId: String) = turn {
        pauseBatches(false) { jobId in it.order }
        synchronized(marks) { _paused.update { it - jobId } }
    }
    // A paused sync stays shown as paused until it actually stops: checkpoint() lets a stop through a pause.
    fun stop(jobId: String) = synchronized(marks) { _stopping.update { it + jobId } }

    /**
     * Pauses a multi sync's run whole: those of its syncs ([jobIds]) at work, and the turns that come after. The
     * one at work may be past its last step, where a pause is looked at: it ends, and the next one waits in its place.
     */
    fun pauseGroup(group: String, jobIds: Collection<String>) = turn {
        pauseBatches(true) { it.group == group }
        jobIds.filter { it in _running.value }.forEach { mark(it) }
    }

    /** Lets a multi sync's run paused by [pauseGroup], or sync by sync, go on. */
    fun resumeGroup(group: String, jobIds: Collection<String>) = turn {
        pauseBatches(false) { it.group == group }
        jobIds.forEach { resume(it) }
    }

    /** "Pause all" and "Resume all": every sync at work, and the turns that come after in what one worker runs. */
    fun pauseAll() = turn { pauseBatches(true) { true }; _running.value.keys.forEach { mark(it) } }
    fun resumeAll() = turn { pauseBatches(false) { true }; _paused.value.forEach { resume(it) } }

    private fun pauseBatches(on: Boolean, which: (Batch) -> Boolean) =
        _batches.update { all -> all.mapValues { (_, b) -> if (which(b) && b.paused != on) b.copy(paused = on) else b } }
    fun isPaused(jobId: String) = jobId in _paused.value

    /**
     * Chiamato dal motore a ogni passo: attende finche' la sync e' in pausa e interrompe se l'utente
     * l'ha fermata. Bloccante di proposito: il motore gira su Dispatchers.IO (app e server), dove
     * un thread fermo non toglie posto alle altre sync ne' alla UI.
     */
    fun checkpoint(env: Env, jobId: String) {
        if (jobId in _paused.value && jobId !in _stopping.value) {
            // The step is done and the engine waits here: from now on the sync is paused for real.
            _parked.update { it + jobId }
            try {
                while (jobId in _paused.value && jobId !in _stopping.value) Thread.sleep(250)
            } finally {
                _parked.update { it - jobId }
            }
        }
        stopCheck(env, jobId)
    }

    /** Solo l'interruzione, senza attendere la pausa: per i passi che devono scorrere comunque. */
    fun stopCheck(env: Env, jobId: String) {
        if (jobId in _stopping.value) throw SyncStoppedException(env.text("sync_stopped"))
    }
}

class SyncStoppedException(message: String) : Exception(message)
