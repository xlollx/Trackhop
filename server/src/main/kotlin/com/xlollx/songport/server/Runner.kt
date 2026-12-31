package com.xlollx.songport.server

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayStop
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.ParallelRuns
import com.xlollx.songport.sync.StopAll
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.SyncLog
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.isTransientNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs syncs, by hand from the page or by their schedule. What WorkManager does in the app: a loop
 * that wakes every minute and starts the syncs whose interval has passed since their last run, a
 * few at a time.
 */
class Runner(private val env: ServerEnv, private val edition: Html.Edition = Html.Edition.SERVER) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(MAX_PARALLEL)
    /** A scheduled sync that found no network is tried again sooner than its next interval. */
    private val retryAt = ConcurrentHashMap<String, Long>()
    private val wantedFolderFor = java.util.concurrent.atomic.AtomicReference<String?>(null)

    /**
     * Since when the server has had no internet, as its last runs found ([com.xlollx.songport.model.SyncReport.offline]);
     * null once a run reached the services again. The pages say it under the header.
     */
    @Volatile var offlineSince: Long? = null
        private set

    /** When each sync running now began, and when its progress last moved: for [warnLongRuns]. */
    internal val runBegan = ConcurrentHashMap<String, Long>()
    internal val runMoved = ConcurrentHashMap<String, Long>()
    /** When each run's progress was last written beside its mark ([RunMarks.progress]). */
    private val runNoted = ConcurrentHashMap<String, Long>()
    private val warnedRuns = ConcurrentHashMap.newKeySet<String>()

    /** Radio syncs listen to their station while their window is open (see RadioListener). */
    val radio by lazy { RadioListener(env, this) }

    /** The user's own Telegram chats used for music, read while the server runs (see ChatListener). */
    internal val chats by lazy { ChatListener(env, this) }

    fun isRunning(jobId: String) = jobId in SyncState.running.value

    /** A run asked for while the one before it was only closing: it starts as that one is over. [stopped]: that one had been asked to stop already. */
    private class Again(val confirmRemovals: Boolean, val stopped: Boolean)
    private val again = ConcurrentHashMap<String, Again>()

    /** Called once a run has its report and before it is over, for the tests that ask for the next one right then. */
    internal var closing: ((SyncJob) -> Unit)? = null

    /**
     * True when the run of [jobId] under way has done all it had to and its result is there to be seen: what is left is
     * telling the channels, the webhook and the log. Whoever asks for a sync now has seen the result and means a new one.
     */
    private fun isClosing(jobId: String): Boolean =
        runBegan[jobId]?.let { began -> env.store.data.reports.any { it.jobId == jobId && !it.partial && it.startedEpoch >= began } } == true

    /**
     * Starts [job] now unless it is already running (checked and marked at once: posts come in parallel). Asked for by hand
     * while its last run is closing ([isClosing]), it starts as soon as that one is over. False when it was running already.
     */
    @Synchronized
    fun start(job: SyncJob, scheduled: Boolean = false, confirmRemovals: Boolean = false): Boolean {
        if (isRunning(job.id)) {
            if (scheduled || !isClosing(job.id)) return false
            return again.putIfAbsent(job.id, Again(confirmRemovals, job.id in SyncState.stopping.value)) == null
        }
        begin(job, scheduled, confirmRemovals)
        return true
    }

    /** The run of [jobId] is over: free to start again, or started again at once where that was asked for meanwhile ([again]), never seen as still in between. */
    @Synchronized
    private fun over(jobId: String) {
        runBegan.remove(jobId); runMoved.remove(jobId); runNoted.remove(jobId); warnedRuns.remove(jobId)
        val next = again.remove(jobId)?.takeIf { it.stopped || jobId !in SyncState.stopping.value }
        val job = next?.let { env.store.job(jobId) }
        if (job != null) begin(job, false, next.confirmRemovals) else SyncState.finish(jobId)
    }

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
    private fun begin(job: SyncJob, scheduled: Boolean, confirmRemovals: Boolean) {
        // A Stop or Pause posted after the previous run had ended must not reach this one: the start clears them.
        SyncState.start(job.id, scheduled)
        // A run by hand is written down while it lasts: cut short by a restart of the server, the next
        // start says so and offers Retry (RunMarks). A scheduled one comes back by its schedule; either
        // way a new run takes the place of an interruption said before.
        if (scheduled) env.marks.end(RunMarks.SYNC, job.id) else env.marks.begin(RunMarks.SYNC, job.id, job.name, "/syncs/${job.id}")
        // ATOMIC: a run stopped before a thread took it still goes through the finally (as Tasks.start).
        scope.launch(Texts.going(), CoroutineStart.ATOMIC) {
            var began = false
            try {
                // Stopped already: nothing of it runs.
                ensureActive()
                slots.withPermit { began = true; ParallelRuns.noted(job, env) { run(job, scheduled, confirmRemovals && !scheduled) } }
            } finally {
                // Cancelled while it waited for its turn (the person's engine stopped): not a restart's doing, and it runs no more.
                if (!began) { env.marks.end(RunMarks.SYNC, job.id); again.remove(job.id); SyncState.finish(job.id) }
            }
        }
    }

    /**
     * [confirmRemovals]: the caller (the API, the command line) says the removals a run would hold
     * back are meant. What the preview shows now is confirmed as the app's tick does, for this run
     * only; a scheduled run never comes here with it.
     */
    private suspend fun run(job: SyncJob, scheduled: Boolean, confirmRemovals: Boolean = false): com.xlollx.songport.model.SyncReport? {
        var ended: com.xlollx.songport.model.SyncReport? = null
        try {
            // Stopped while it waited for its place: it never starts. In the history as stopped, and nobody is told of a failure.
            if (job.id in SyncState.stopping.value) {
                StopAll.neverStarted(env, listOf(job.id))
                retryAt.remove(job.id)
                env.log("sync", "${job.name}: stopped before it started")
                return env.store.data.reports.firstOrNull { it.jobId == job.id }?.takeIf { it.stopped }
            }
            System.currentTimeMillis().let { runBegan[job.id] = it; runMoved[job.id] = it }
            env.log("sync", "start ${job.name} (${if (scheduled) "scheduled" else "manual"})")
            Api.notifyStarted(env, job, scheduled)
            if (confirmRemovals && job.radio == null) runCatching {
                val seen = SyncEngine(env).plan(job, createTarget = false, interactive = true)
                if (seen.removalsNeedConfirmation) {
                    env.store.confirmRemovals(job.id, seen.toRemove.map { it.id })
                    env.log("sync", "${job.name}: ${seen.toRemove.size} removals confirmed by the caller")
                }
            }
            val engine = SyncEngine(env)
            val report = com.xlollx.songport.providers.MusicProvider.madeWhere(job) { engine.run(job, unattended = scheduled) { p ->
                val now = System.currentTimeMillis()
                runMoved[job.id] = now
                SyncState.progress(job.id, p)
                if (now - (runNoted[job.id] ?: 0) >= NOTED_MS && noteProgress(job.id, p)) runNoted[job.id] = now
                if (p.isWait) SyncState.stopCheck(env, job.id) else SyncState.checkpoint(env, job.id)
            } }
            ended = report
            closing?.invoke(job)
            // Its numbers in the run history (Tools › Statistics): never failing the run.
            runCatching { RunHistory.of(env).record(report) }.onFailure { env.log("history", "${job.name}: run not kept in ${RunHistory.FILE}: ${it.message}") }
            env.log(
                "sync",
                "end ${job.name}: +${report.added} -${report.removed} nf=${report.unmatched.size} src=${report.sourceCount} dst=${report.targetCount}" +
                    (if (report.rejected.isNotEmpty()) " rejected=${report.rejected.size}" else "") +
                    (report.error?.let { " ERR $it" } ?: ""),
            )
            Api.countRun(env, job.id, report)
            Api.notify(env, job, report)
            Api.notifyWanted(env, job, engine.wantedAdded)
            runCatching { WebhookNews.afterRun(env, job, report) }.onFailure { env.log("api", "webhook: ${it.message}") }
            // The list saved to its folder, when one is set: after the sync's own end, never part of its outcome.
            WantedFolderServer.run(env)
            // Send to Lidarr, when the person turned it on: the songs that just became missing, in the background (LidarrWeb.kt).
            LidarrAuto.afterSync(env, engine.wantedAdded)
            // The channels the person set up (core's Notify): in the background, never failing the run.
            val told = env.may(Permissions.API) && Notify.afterRun(env, job, report)
            chats.afterRun(job, report)
            com.xlollx.songport.sync.LinkUpdates.afterRun(env, job, report)
            // A scheduled run that went ahead without the copy of its destination (it could not be made):
            // on the Notifications page even when no channel was told.
            report.copyWarning?.takeIf { !told }?.let { line ->
                runCatching { com.xlollx.songport.notify.NotifyHistory.of(env).add("notice", "⚠️ ${job.name}", line, com.xlollx.songport.notify.NotifTarget.forRun(env.store.data, job, report)) }
            }
            // No internet, or a service out of reach: tried again sooner than the next interval (a sync
            // run by hand too, when it has a schedule), never counted as the sync's own failure.
            if (!report.ok && job.id !in SyncState.stopping.value && (report.netError != null || (scheduled && isTransientNetwork(report.error)))) {
                retryAt[job.id] = System.currentTimeMillis() + RETRY_MS
                env.log("sync", "no network for ${job.name}: will retry")
            } else retryAt.remove(job.id)
            if (report.offline) { if (offlineSince == null) offlineSince = System.currentTimeMillis() }
            else if (report.netError == null) offlineSince = null
        } catch (e: Throwable) {
            // An Error too (out of memory, a stack overflow): the run ends, the server goes on.
            env.log("sync", "${job.name}: ${e.javaClass.simpleName}: ${e.message}")
            // No report, so the plan to go on after the day's limit has not moved: not again at the next minute.
            runCatching { env.store.update { DailyResume.postponed(it, job.id, System.currentTimeMillis() + RETRY_MS) } }
        } finally {
            // Ended, failed or stopped by the person: no longer something a restart could cut short.
            // Before the sync is free to start again, so the mark of a next run is never the one taken away.
            env.marks.end(RunMarks.SYNC, job.id)
            over(job.id)
            env.store.flush()
        }
        return ended
    }

    // ------------------------------------------------------------------ multi syncs

    /** The batch under way of the multi sync [groupId] (SyncState.Batch), or null when it does not run. */
    fun groupBatch(groupId: String): SyncState.Batch? = SyncState.batchOf(groupId)

    /** True while the multi sync [groupId] runs: as a batch, or one of its syncs alone. */
    fun isGroupRunning(groupId: String): Boolean =
        groupBatch(groupId) != null || Nway.jobsOf(env.store.data, groupId).any { isRunning(it.id) }

    /**
     * Runs the multi sync [group] as one batch, as the app's "Sync now" does (its worker's batch): its
     * syncs in the group's order ([Nway.order]: every main member's changes into the group's list
     * first, then the list into every playlist, these side by side: [ParallelRuns]), each read again before it runs. By
     * hand ([scheduled] false) a paused group runs whole; by its schedule only its syncs that are on.
     * Answers false when it already runs or has nothing to run.
     */
    @Synchronized
    fun startGroup(group: SharedGroup, scheduled: Boolean = false): Boolean {
        if (isGroupRunning(group.id)) return false
        val order = Nway.order(env, group, manual = !scheduled)
        if (order.isEmpty()) return false
        val batchId = "batch-" + java.util.UUID.randomUUID()
        SyncState.batchStart(batchId, group.id, order.map { it.id })
        env.log("sync", SyncLog.batchStart(group.id, group.name, order, scheduled))
        scope.launch(Texts.going()) {
            var stopped = true
            try {
                // One slot for the whole run, however many of its syncs are at work: the others join only while
                // few run in all (ParallelRuns), and never keep another sync or group waiting for its slot.
                slots.withPermit {
                    ParallelRuns.run(order, env = env) { j ->
                        // Read again: an earlier sync of this run may have written to it (its pair's other half); one deleted meanwhile is skipped.
                        val job = env.store.job(j.id)
                        // Checked and marked under the lock [start] holds: a sync started on its own meanwhile is not run twice at once.
                        val skipped = synchronized(this@Runner) {
                            when {
                                job == null -> "no longer in the list"
                                isRunning(job.id) -> "already running"
                                // It goes on by itself when the day's limit renews (DailyResume): the group's schedule does not hurry it.
                                scheduled && DailyResume.active(env.store.data, job.id)?.let { System.currentTimeMillis() < it.at } == true -> "waits for the day's limit to renew"
                                scheduled && com.xlollx.songport.plugins.PluginNeeds.waits(env, job) -> "waits for its plugin"
                                else -> { SyncState.finish(job.id); if (SyncState.startInBatch(batchId, job.id, scheduled)) null else SyncState.STOPPED }
                            }
                        }
                        if (skipped != null || job == null) {
                            SyncState.batchDone(batchId, j.id, SyncState.JobResult(skipped = skipped))
                            return@run
                        }
                        if (!scheduled) env.marks.begin(RunMarks.SYNC, job.id, job.name, "/multi/${group.id}")
                        val report = run(job, scheduled)
                        SyncState.batchDone(batchId, job.id, report?.let { SyncLog.result(it) } ?: SyncState.JobResult(ok = false, error = "not run"))
                    }
                    stopped = false
                }
            } finally {
                SyncState.batchEnd(batchId)?.let {
                    env.log("sync", SyncLog.batchEnd(it, group.name, stopped))
                    val totals = SyncLog.totals(it)
                    if (!stopped && !(it.stopped && totals.ran == 0)) runCatching { Api.notifyMulti(env, group, totals) }
                }
                runCatching { Nway.log(env, group.id, "${order.size} syncs run (${if (scheduled) "scheduled" else "manual"})") }
            }
        }
        return true
    }

    /** Stops the run of the multi sync [group] whole ([NwayStop]): what runs, and what waits for its turn. Answers false when it does not run. */
    @Synchronized
    fun stopGroup(group: SharedGroup): Boolean {
        if (!isGroupRunning(group.id)) return false
        NwayStop.stop(env, group.id, roundMs = TICK_MS)
        val jobs = Nway.jobsOf(env.store.data, group.id)
        // Without internet they were to be tried again soon: not after a stop.
        jobs.forEach { retryAt.remove(it.id) }
        // None at work (it waited behind other syncs): over now, not when its place comes.
        if (jobs.none { isRunning(it.id) }) groupBatch(group.id)?.takeIf { b -> b.outcomes.values.all { it.skipped != null } }?.let { SyncState.batchEnd(it.id) }
        env.store.flush()
        return true
    }

    /** False when there is nothing to say yet: no song is counted. */
    private fun noteProgress(jobId: String, p: com.xlollx.songport.model.Progress): Boolean {
        if (p.total <= 0 || p.isWait) return false
        env.marks.progress(RunMarks.SYNC, jobId, p.done, p.total)
        return true
    }

    /** How far every sync at work is, written now: the app goes off the screen, and may never be asked again. */
    fun noteProgress() = SyncState.running.value.forEach { (id, p) -> p?.let { noteProgress(id, it) } }

    /** The syncs at work, and those that wait for their place or for their turn in a multi sync. */
    fun underWay(): Set<String> = SyncState.running.value.keys + Nway.groups(env).mapNotNull { groupBatch(it.id) }.flatMap { it.left }

    /** "Stop all": each multi sync's run whole ([stopGroup]), and every other sync at work or waiting for its place ([run]). Answers how many syncs. */
    @Synchronized
    fun stopAll(): Int {
        val all = underWay()
        Nway.groups(env).forEach { stopGroup(it) }
        for (id in all) if (isRunning(id)) { SyncState.stop(id); retryAt.remove(id) }
        if (all.isNotEmpty()) env.log("sync", "stopped by the person: all, ${all.size}")
        return all.size
    }

    /**
     * Pauses the run of the multi sync [group] whole, as the app does: its syncs at work wait at their next step, and
     * the ones that come after start paused. Answers false when it does not run.
     */
    @Synchronized
    fun pauseGroup(group: SharedGroup): Boolean {
        if (!isGroupRunning(group.id)) return false
        SyncState.pauseGroup(group.id, Nway.jobsOf(env.store.data, group.id).map { it.id })
        env.log("sync", "paused by the person: ${group.name}, all its playlists")
        return true
    }

    /** Lets a run paused whole ([pauseGroup]), or playlist by playlist, go on. Answers false when it does not run. */
    @Synchronized
    fun resumeGroup(group: SharedGroup): Boolean {
        if (!isGroupRunning(group.id)) return false
        SyncState.resumeGroup(group.id, Nway.jobsOf(env.store.data, group.id).map { it.id })
        env.log("sync", "resumed by the person: ${group.name}, all its playlists")
        return true
    }

    /** True while the run of the multi sync [groupId] waits: paused whole, or each of its syncs at work paused by itself. */
    fun isGroupPaused(groupId: String): Boolean {
        if (groupBatch(groupId)?.paused == true) return true
        val atWork = Nway.jobsOf(env.store.data, groupId).filter { isRunning(it.id) }
        return atWork.isNotEmpty() && atWork.all { SyncState.isPaused(it.id) }
    }

    /** "Pause all": every sync at work or waiting for its place, and the turns of the multi syncs that run. Answers how many syncs. */
    @Synchronized
    fun pauseAll(): Int {
        val all = underWay()
        SyncState.pauseAll()
        if (all.isNotEmpty()) env.log("sync", "paused by the person: all, ${all.size}")
        return all.size
    }

    /** "Resume all": every sync paused, however it was. Answers how many go on. */
    @Synchronized
    fun resumeAll(): Int {
        val n = pausedNow()
        SyncState.resumeAll()
        if (n > 0) env.log("sync", "resumed by the person: all, $n")
        return n
    }

    /** How many of the syncs under way are paused, the ones that will start paused with their multi sync counted too. */
    fun pausedNow(): Int {
        val waiting = Nway.groups(env).mapNotNull { groupBatch(it.id) }.filter { it.paused }.flatMap { it.left }
        return (SyncState.running.value.keys.filter { SyncState.isPaused(it) } + waiting).toSet().size
    }

    /**
     * Starts [jobs] by hand ("Sync all", a tag): the classic syncs each on its own, and each multi sync
     * one of them belongs to as one batch of its own ([startGroup]), as the app's Sync all does.
     * Answers how many syncs and multi syncs were started.
     */
    fun startAll(jobs: List<SyncJob>): Int {
        val d = env.store.data
        val groups = Nway.groups(env).associateBy { it.id }
        var n = 0
        val seen = HashSet<String>()
        for (j in jobs) {
            val g = com.xlollx.songport.shared.SharedGroups.sharedSide(j)?.let { groups[it] }
            if (g == null) { start(j); n++ }
            else if (seen.add(g.id) && Nway.jobsOf(d, g.id).isNotEmpty()) { if (startGroup(g)) n++ }
        }
        return n
    }

    /** Starts [jobs] one after the other, as the app's runInSequence: the songs of a playlist reach its group before the group's come to it. */
    fun startInOrder(jobs: List<SyncJob>) {
        scope.launch(Texts.going()) {
            for (j in jobs) {
                start(env.store.job(j.id) ?: continue)
                while (isRunning(j.id)) delay(200)
            }
        }
    }

    /**
     * The multi syncs due by their schedule at [now]: a group whose syncs are on runs when one of them
     * is due ([isDue]), as one batch ([startGroup]), never its syncs each alone at their own time.
     */
    fun dueGroups(now: Long): List<SharedGroup> = Nway.groups(env).filter { g ->
        Nway.jobsOf(env.store.data, g.id).any { it.enabled && isDue(it, now) } && !isGroupRunning(g.id)
    }

    /** True when [job] is due by its schedule at [now]. */
    fun isDue(job: SyncJob, now: Long): Boolean {
        if (!com.xlollx.songport.sync.Timing.scheduled(job)) return false
        // Stopped by the limit of the day: its schedule waits with it, for one run at the renewal ([goesOn]).
        if (DailyResume.active(env.store.data, job.id) != null) return false
        // A restore brought it without its plugin: it waits, and runs by itself once that is here.
        if (com.xlollx.songport.plugins.PluginNeeds.waits(env, job)) return false
        retryAt[job.id]?.let { if (now >= it) return true }
        return com.xlollx.songport.sync.Timing.isDue(job, now)
    }

    /** True when [job], stopped by a service's limit of the day, goes on at [now]: nobody else is using that limit, nor its multi sync running. */
    private fun goesOn(job: SyncJob, now: Long): Boolean =
        !isRunning(job.id) && DailyResume.turn(env.store.data, job.id, now, SyncState.running.value.keys) == DailyResume.Turn.Run &&
            com.xlollx.songport.shared.SharedGroups.sharedSide(job)?.let { isGroupRunning(it) } != true

    /** Stops the scheduler, the radio listeners and the runs under way (a user removed from a shared server); [ended] waits for them. */
    fun stop() {
        radio.stop()
        chats.stop()
        scope.cancel()
    }

    /**
     * Waits for what [stop] cancelled to wind down: a run ends at its next step (a call to a service
     * under way is answered first), lets go of its sync and writes what it had. Whoever opens the same
     * data folder next (a shared server restarting a person's Trackhop) waits for this first.
     */
    suspend fun ended() {
        scope.coroutineContext[Job]?.join()
        radio.ended()
    }

    /** The keep-alive running now, if any: one at a time. */
    @Volatile private var pluginsLookAt = 0L
    @Volatile private var groupNewsAt = 0L
    @Volatile private var groupNews: kotlinx.coroutines.Job? = null
    @Volatile private var playlistNews: kotlinx.coroutines.Job? = null
    @Volatile private var watchedFolder: kotlinx.coroutines.Job? = null
    @Volatile private var keepAlive: kotlinx.coroutines.Job? = null
    @Volatile private var playHistoryAt = 0L
    @Volatile internal var playHistory: kotlinx.coroutines.Job? = null
    @Volatile private var updateCheck: kotlinx.coroutines.Job? = null
    @Volatile private var siteNotices: kotlinx.coroutines.Job? = null
    private val startedAt = System.currentTimeMillis()

    /** The scheduler: once a minute, the syncs that are due. */
    fun startScheduler() {
        if (env.may(Permissions.RADIO)) radio.start()
        loop(STARTUP_DELAY_MS, TICK_MS) { tick(it) }
    }

    /**
     * When the minute loop last finished a turn (or started waiting for its first); null while it
     * does not run (tests, a plain [Web]). `/health` says unhealthy when it is too old: the loop
     * is stuck, and Docker or a monitor can tell.
     */
    @Volatile var lastTick: Long? = null
        private set
    @Volatile private var tickEvery = TICK_MS
    @Volatile private var tickStartup = STARTUP_DELAY_MS

    /** False when the minute loop has not finished a turn for [STALE_TICKS] of its intervals (after the first). */
    fun schedulerHealthy(now: Long = System.currentTimeMillis()): Boolean =
        lastTick?.let { now - it <= tickStartup + STALE_TICKS * tickEvery } ?: true

    /**
     * [turn] every [every] ms, after [startup]. A turn that throws is written in the log and the next
     * one comes all the same: one error must not end the scheduled syncs until the server is restarted.
     * An Error too (out of memory, a stack overflow, a class that cannot load): written and survived.
     * With `-XX:+ExitOnOutOfMemoryError` (the Docker image) the JVM ends itself at the first out of
     * memory instead, before anything here sees it, and Docker starts it again.
     */
    internal fun loop(startup: Long, every: Long, turn: suspend (Long) -> Unit) = scope.launch {
        tickEvery = every
        tickStartup = startup
        lastTick = System.currentTimeMillis()
        var expected = System.currentTimeMillis() + startup
        delay(startup)
        while (isActive) {
            // Minutes late: the computer slept. Its Wi-Fi comes back a few seconds after it wakes, and the
            // syncs due now would fail and wait 15 minutes: they wait for the network instead, a minute at most.
            if (System.currentTimeMillis() - expected > LATE_MS) waitForNetwork()
            guarded("turn") { withContext(Texts.going(Language.unasked(env))) { turn(System.currentTimeMillis()) } }
            // After the first turn the startup delay no longer counts.
            tickStartup = 0
            lastTick = System.currentTimeMillis()
            expected = lastTick!! + every
            delay(every)
        }
    }

    /** True when a network interface other than loopback is up with an address (no traffic sent). */
    internal var hasNetwork: () -> Boolean = {
        runCatching {
            java.net.NetworkInterface.networkInterfaces().anyMatch { n ->
                n.isUp && !n.isLoopback && n.inetAddresses().anyMatch { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            }
        }.getOrDefault(true)
    }

    private suspend fun waitForNetwork() {
        repeat(30) {
            if (hasNetwork()) return
            delay(2_000)
        }
    }

    /** One turn of the minute at [now]. Each sync and each other entry by itself: one that throws does not keep the others from starting. */
    internal suspend fun tick(now: Long, beginGroup: (SharedGroup) -> Unit = { startGroup(it, scheduled = true) }, begin: (SyncJob) -> Unit = { start(it, scheduled = true) }) {
        // Timed syncs that never ran, saved by a version that did not note since when their time counts: from here on.
        guarded("first times") { env.store.armTimed() }
        // The syncs the day's limit stopped, once it has renewed: one after the other, scheduled or not (DailyResume).
        guarded("after the day's limit") {
            DailyResume.due(env.store.data, now).forEach { job -> guarded(job.name) { if (goesOn(job, now)) begin(job) } }
        }
        // The File playlists' watched folder (FolderWatch), in the background: a network folder that does not answer holds nothing.
        guarded("watched folder") {
            if (env.store.data.settings.watchedFolder.isNotBlank() && watchedFolder?.isActive != true) watchedFolder = scope.launch(Texts.going()) { guarded("watched folder") { WatchedFolderServer.look(env) } }
        }
        guarded("syncs") {
            // The syncs of a multi sync run with their group, below.
            val grouped = Nway.memberJobIds(env.store.data)
            env.store.data.jobs.forEach { job -> guarded(job.name) { if (job.id !in grouped && isDue(job, now) && !isRunning(job.id)) begin(job) } }
        }
        // Each multi sync due: as one batch (the app's group run).
        guarded("multi syncs") { dueGroups(now).forEach { g -> guarded(g.name) { beginGroup(g) } } }
        // New songs of the shared playlists, once an hour, in the background (GroupNews): the app's GroupNewsWorker.
        guarded("shared playlists") {
            if (now >= groupNewsAt && groupNews?.isActive != true && com.xlollx.songport.shared.GroupNews.wanted(env.store.data).isNotEmpty()) {
                groupNewsAt = now + com.xlollx.songport.shared.GroupNews.EVERY_MINUTES * 60_000
                groupNews = scope.launch(Texts.going()) { guarded("shared playlists") { com.xlollx.songport.shared.GroupNews.due(env).forEach { job -> if (!isRunning(job.id)) begin(job) } } }
            }
        }
        // The music chats: each bot's reader kept going, and the song diary looked at (Tools › Telegram chat).
        guarded("telegram chat") { chats.tick() }
        // "Also save to a folder": once at startup (the folder may have been changed or emptied while stopped), and when a
        // sync to a personal server was turned off, on again or deleted: its songs leave the files without waiting for a run.
        com.xlollx.songport.sync.Wanted.counted(env.store.data).let { now -> if (wantedFolderFor.getAndSet(now) != now) guarded("wanted folder") { WantedFolderServer.run(env) } }
        // The backup schedule (Tools › Full backup), as the app's BackupWorker.
        guarded("backup") {
            if (Backups.isDue(env, now)) Tasks.start(Backups.TITLE, "/tools/backup", { env.log("backup", it) }, env.owner) { t -> Backups.run(env) { t.progress = it } }
        }
        // The weekly look at the playlists (PlaylistCheck), as the app's UnplayableWorker.
        guarded("unplayable") {
            if (UnplayableWeekly.isDue(env, now)) UnplayableWeekly.start(env, all = false)
        }
        // The day's one message about the playlists (PlaylistNotices), as the app's PlaylistNoticesWorker.
        guarded("playlist news") {
            if (PlaylistNews.isDue(env, now) && playlistNews?.isActive != true) playlistNews = scope.launch(Texts.going()) { guarded("playlist news") { PlaylistNews.run(env, now).forEach { start(it) } } }
        }
        // Lyrics for the files added to the library this week (Tools › Lyrics, Docker only).
        guarded("lyrics") {
            if (env.may(Permissions.ADMIN) && Lyrics.isDue(env, edition, now)) Tasks.start(Lyrics.TITLE, "/tools/lyrics", { env.log("lyrics", it) }, env.owner) { t -> lyricsResult(Lyrics.run(env, Lyrics.Options()) { t.progress = it }) }
        }
        // The followed artists' look (Tools › Followed artists), once a day or a week.
        guarded("artist alerts") { if (Features.v2) env.alertsTick(now) }
        // Every signed-in session renewed twice a day (the app's keep-alive), in the background.
        guarded("keep-alive") {
            if (now - startedAt >= KEEP_ALIVE_AFTER_START_MS && SessionsKeepAlive.isDue(env, now) && keepAlive?.isActive != true)
                keepAlive = scope.launch(Texts.going()) { guarded("keep-alive run") { SessionsKeepAlive.run(env) } }
        }
        // The plugin list, asked once a day while a plugin is installed: one taken out of it stops by itself.
        guarded("plugins") {
            if (PluginsSwitch.shown && now >= pluginsLookAt && env.may(Permissions.ADMIN)) {
                pluginsLookAt = now + PLUGINS_LOOK_MS
                if (ServerPlugins.store(env).all().isNotEmpty()) scope.launch(Texts.going()) { guarded("plugin list") { ServerPlugins.refresh(env, edition); ServerCommunity.of(env).refreshStatus() } }
            }
        }
        // A dated copy of the personal servers' play counts, once a month (the app's PlayHistoryWorker), in the background.
        // Looked at every hour, so that a server signed in to today has its first copy today; each is asked once a day.
        guarded("play counts") {
            if (now >= playHistoryAt && playHistory?.isActive != true) {
                playHistoryAt = now + PLAY_HISTORY_LOOK_MS
                val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                playHistory = scope.launch(Texts.going()) { guarded("play counts") { com.xlollx.songport.sync.PlayHistory.look(env, today) } }
            }
        }
        // "Last month's Hopback can be made", once a month where it was turned on; in the background, as it may go to a chat.
        guarded("hopback notice") {
            val at = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), java.time.ZoneId.systemDefault())
            com.xlollx.songport.sync.HopbackNotice.due(env, at)?.let { month ->
                com.xlollx.songport.sync.HopbackNotice.markTold(env, at)
                scope.launch(Texts.going()) { guarded("hopback notice") { ServerHopbackMonth.tell(env, month) } }
            }
        }
        guarded("long runs") { warnLongRuns(now) }
        // "A new version is out" (Settings › Updates): twice a day at most, where this engine may check. In the
        // background: GitHub out of reach never holds the scheduled syncs.
        if (updateCheck?.isActive != true) updateCheck = scope.launch(Texts.going()) { guarded("updates") { Updates.checkIfDue(now) { env.log("updates", it) } } }
        // The notices from us, once a day at most (SiteNoticesWeb.kt).
        if (siteNotices?.isActive != true) siteNotices = scope.launch(Texts.going()) { guarded("notices") { ServerNotices.tick(env, now) } }
    }

    /**
     * A run that has gone on for [LONG_RUN_MS] and not moved for [STILL_MS] (a service that never quite
     * answers): it holds one of the [MAX_PARALLEL] places, and the scheduled syncs behind it wait. Said
     * once per run, in the log and on the Notifications page with its sync's page (Stop); never stopped by itself.
     */
    internal fun warnLongRuns(now: Long) {
        for ((id, began) in runBegan) {
            val moved = runMoved[id] ?: began
            if (now - began < LONG_RUN_MS || now - moved < STILL_MS || !warnedRuns.add(id)) continue
            val name = env.store.data.jobs.firstOrNull { it.id == id }?.name ?: id
            val text = tx("web_running_for_hours_nothing_new_for", (now - began) / 3_600_000, (now - moved) / 60_000)
            env.log("sync", "$name: $text")
            runCatching { com.xlollx.songport.notify.NotifyHistory.of(env).addOnce("notice", "⚠️ $name", text, com.xlollx.songport.notify.NotifTarget.Sync(id)) }
        }
    }

    /**
     * [block], its error written in the log instead of thrown (a stop of the scheduler still stops it).
     * Any Throwable: an Error used to end the loop without a word until a restart.
     */
    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            runCatching { env.log("scheduler", "$what: ${e.javaClass.simpleName}: ${e.message}") }
        }
    }

    companion object {
        private const val MAX_PARALLEL = 2
        /** How often the scheduler looks whether the plugin list is a day old. */
        private const val PLUGINS_LOOK_MS = 3_600_000L
        private const val PLAY_HISTORY_LOOK_MS = 3_600_000L
        internal const val LONG_RUN_MS = 6 * 3_600_000L
        internal const val STILL_MS = 30 * 60_000L
        private const val TICK_MS = 60_000L
        /** How often at most a run writes how far it is: what a stop of the process can make it say wrong. */
        private const val NOTED_MS = 5_000L
        private const val STARTUP_DELAY_MS = 15_000L
        /** A turn this late (the computer slept) first waits for the network. */
        private const val LATE_MS = 3 * 60_000L
        /** Turns of the minute loop missed before `/health` says unhealthy. */
        private const val STALE_TICKS = 5
        private const val RETRY_MS = 15 * 60_000L
        /** The first keep-alive waits for the start to settle (the syncs due at start go first). */
        private const val KEEP_ALIVE_AFTER_START_MS = 10 * 60_000L

        /** When [job] runs next: after the day's limit that stopped it, else by its schedule; null for a manual one. */
        fun nextRun(d: com.xlollx.songport.data.StoreData, job: SyncJob): Long? =
            DailyResume.nextRun(d, job, System.currentTimeMillis())?.let { maxOf(System.currentTimeMillis(), it) }
    }
}
