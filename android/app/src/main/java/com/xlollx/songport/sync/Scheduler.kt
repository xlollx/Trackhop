package com.xlollx.songport.sync

import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.*
import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.widget.SyncWidget
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Progress
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import java.util.concurrent.TimeUnit

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB) ?: return Result.failure()
        com.xlollx.songport.AppStart.current.await()
        // Trackhop's own update is being installed and will end this process: the sync runs after it.
        if (com.xlollx.songport.update.UpdateState.installing) {
            Diagnostics.log(applicationContext, "sync", "waiting: Trackhop's update is being installed")
            return Result.retry()
        }
        // This very work, started again by Android: what is still at work under it is its own earlier start, paused ([atWork]).
        // One the person stopped after Android had stopped this work ([passed]): this start is not a new run of it.
        val passes = SyncState.turn { atWork.forEach { (job, work) -> if (work == id) owed += job }; passed.remove(id).orEmpty() }
        val scheduled = inputData.getBoolean(KEY_SCHEDULED, false)
        // The continuation of a sync the day's limit stopped (DailyResume): only that, never a run besides it.
        val resume = inputData.getBoolean(KEY_RESUME, false)
        val quiet = inputData.getBoolean(KEY_QUIET, false)
        val ctx = applicationContext
        val store = Store.get(ctx)
        val batch = inputData.getStringArray(KEY_JOBS)
        // A sync asked for that does not run says why in the log: nothing is skipped in silence.
        fun skip(what: String, why: String) = Diagnostics.log(ctx, "sync", "skip $what: $why")
        val asked = when {
            batch != null -> batch.mapNotNull { id -> store.job(id).also { if (it == null) skip("job=${id.take(8)}", "no longer in the list") } }
            // Sync all: the classic syncs; each multi sync runs as one batch of its own (Scheduler.runNow).
            jobId == ALL -> SyncAll.classic(store.data)
            else -> listOfNotNull(store.job(jobId).also {
                if (it == null) {
                    skip("job=${jobId.take(8)}", "no longer in the list")
                    // Its schedule outlived it, and would wake the phone for nothing at every turn (report of 22/12).
                    if (scheduled) Scheduler.cancelQueued(ctx, jobId)
                }
            })
        }
        val jobs = asked.filter {
            // Handed over to the user's server: it runs there, never here too (ServerLink).
            (it.id !in store.data.handedOver).also { here -> if (!here) skip(it.name, "handed over to the server") }
        }.filter {
            // A scheduled wake of a sync at a time of day: nothing to do until its time (every 15 minutes: not worth a line each).
            !scheduled || resume || batch != null || jobId == ALL || hasWork(store, it.id, System.currentTimeMillis())
        }
        // Several syncs in this one worker (a multi sync's "Sync now", a batch transfer, Sync all): which, in which
        // order, and how each ended, for the cards and the log (SyncState.Batch). "Stop all" and "Pause all" reach
        // the ones that wait their turn through it.
        val batchId = if (batch != null) jobId else if (jobId == ALL && jobs.size > 1) "all-$id" else null
        val batchGroup = if (batch != null) SyncLog.groupOf(jobs) else null
        val batchName = batchGroup?.let { g -> store.data.groups.firstOrNull { it.id == g }?.name }
        if (batchId != null) {
            SyncState.turn { records[batchId] = this; SyncState.batchStart(batchId, batchGroup, jobs.map { it.id }) }
            Diagnostics.log(ctx, "sync", SyncLog.batchStart(batchGroup, batchName, jobs, scheduled))
        }
        var batchStopped = true
        // A playlist of a collection (shared/Collections): the collection's list is read for news when due.
        if (scheduled) com.xlollx.songport.ui.CollectionUi.check(ctx, jobs)
        // The files of the watched folder (#267), so that a sync from a File playlist starts from what they hold now.
        if (scheduled && jobs.isNotEmpty()) WatchedFolderRun.look(ctx)
        // Le sync manuali possono durare piu' dei 10 minuti concessi a un lavoro in background
        // (migliaia di brani verso YouTube): in primo piano, con una notifica di avanzamento.
        // Every worker shares one notification (see SyncNotice): its content is all the syncs running.
        val foreground = !scheduled && runCatching { setForeground(SyncNotice.foregroundInfo(ctx)) }.isSuccess
        if (foreground) SyncNotice.enter(ctx)
        try {
            // Several at once, never two on the same account (see ParallelRuns). A multi sync's targets too,
            // but on a phone Android itself calls short of memory: there one after the other, as before 2.5.0.
            val alone = batchGroup != null && ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
            com.xlollx.songport.sync.ParallelRuns.run(jobs, if (alone) 1 else com.xlollx.songport.sync.ParallelRuns.MAX, ctx.env) { job ->
                // Looked at and taken in one step: two continuations woken together never use the same limit at once.
                val held = synchronized(Scheduler) { SyncState.turn {
                    val turn = if (scheduled) DailyResume.turn(store.data, job.id, System.currentTimeMillis(), SyncState.running.value.keys) else DailyResume.Turn.None
                    when {
                        job.id in SyncState.running.value -> "already running"
                        job.id in passes -> SyncState.STOPPED
                        // Waiting for the limit to renew, its schedule waits with it: one run then, not two.
                        turn is DailyResume.Turn.Wait -> { Scheduler.applyResume(ctx, job, turn.at); "waits for the day's limit to renew" }
                        resume && turn == DailyResume.Turn.None -> "nothing left to go on with"
                        // A restore brought it without its plugin: it waits, and runs by itself once that is here.
                        scheduled && com.xlollx.songport.plugins.PluginNeeds.waits(ctx.env, job) -> "waits for its plugin"
                        // Stopped before its turn (StopAll), or its multi sync whole (NwayStop): here, or as another of its syncs ran by the same schedule.
                        batchId != null -> if (SyncState.startInBatch(batchId, job.id, scheduled)) null else SyncState.STOPPED
                        scheduled && com.xlollx.songport.shared.NwayStop.holds(store.data, job, System.currentTimeMillis()) -> SyncState.STOPPED
                        else -> {
                            // Its multi sync is paused: another of its syncs waits, or did when the person paused the whole.
                            val paused = scheduled && com.xlollx.songport.shared.NwayPause.holds(store.data, job, System.currentTimeMillis())
                            SyncState.start(job.id, scheduled)
                            if (paused) SyncState.pause(job.id)
                            null
                        }
                    }
                } }
                if (held != null) {
                    skip(job.name, held)
                    batchId?.let { SyncState.batchDone(it, job.id, SyncState.JobResult(skipped = held)) }
                    return@run
                }
                atWork[job.id] = id
                closing -= job.id
                var cut = false
                com.xlollx.songport.widget.Widgets.refresh(ctx)
                val engine = SyncEngine(ctx)
                Diagnostics.log(ctx, "sync", "start ${job.name} (${if (scheduled) "scheduled" else "manual"})")
                try {
                    val report = try {
                        // On IO, not on the worker's Default dispatcher: a paused sync waits by blocking
                        // its thread (SyncState.checkpoint), and a few paused syncs would take every
                        // Default thread, so the others could never reach their own pause, and the
                        // notification, which follows them on Default, would stop updating.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.xlollx.songport.providers.MusicProvider.madeWhere(job) { engine.run(job, unattended = scheduled) { p ->
                            // The shared notification follows SyncState: this update reaches it too.
                            SyncState.progress(job.id, p)
                            // Pausa o stop chiesti dall'utente: qui, fra un passo e l'altro. L'attesa imposta
                            // dal servizio e' tempo che deve passare comunque: in pausa il conto alla rovescia
                            // continua, e' l'abbinamento che si ferma appena l'attesa finisce.
                            if (p.isWait) SyncState.stopCheck(ctx, job.id) else SyncState.checkpoint(ctx, job.id)
                        } } }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        // Fermato dal sistema, non dall'utente: WorkManager riprende il lavoro da solo e la
                        // cache degli abbinamenti evita di rifare le ricerche. Lo si annota, non e' un errore.
                        val reason = if (Build.VERSION.SDK_INT >= 31) " (stop reason $stopReason)" else ""
                        // In a batch: how many of its syncs had not finished (this one among them).
                        val left = batchId?.let { id -> SyncState.batches.value[id]?.let { " (${it.left.size} of ${it.order.size} members left)" } }.orEmpty()
                        Diagnostics.log(ctx, "sync", "paused by the system$reason ${job.name}$left: will resume")
                        cut = true
                        throw e
                    }
                    if (batch == null && jobId == job.id) closing += job.id
                    Diagnostics.log(ctx, "sync", "end ${job.name}: ${SyncLog.end(report)}")
                    batchId?.let { SyncState.batchDone(it, job.id, SyncLog.result(report)) }
                    // Una sync programmata morta per mancanza di rete non ha "fallito": WorkManager la
                    // riprova col suo backoff, quindi niente notifica d'errore per una giornata persa.
                    val stopAsked = job.id in SyncState.stopping.value
                    val networkGone = scheduled && !stopAsked && !report.ok && (report.netError != null || isTransientNetwork(report.error))
                    // A sync that goes on by itself after the day's limit has its own next try (DailyResume).
                    val goesOn = DailyResume.active(store.data, job.id) != null
                    Scheduler.applyResumes(ctx)
                    if (networkGone && !goesOn) {
                        // Once: a one-time work that starts when the network is back (see OfflineQueue.resumeOnce).
                        // If that already happened for this sync, the next scheduled run is the retry.
                        val queued = OfflineQueue.resumeOnce(ctx, job.id)
                        Diagnostics.log(ctx, "sync", "no network for ${job.name}: " + if (queued) "will resume when the connection is back" else "already resumed once, the next scheduled run tries again")
                    }
                    // Started by hand and stopped because the internet went away: it waits for the
                    // connection and starts again by itself, rather than ending as a failure to retry.
                    val requeued = !scheduled && !stopAsked && report.offline && OfflineQueue.requeueAfterLoss(ctx, job.id)
                    if (!report.offline && report.netError == null) OfflineQueue.settled(ctx, job.id)
                    // The server of this sync has just answered: its copy of the play counts, when due, in a work of its own.
                    if (report.ok) runCatching { Scheduler.playHistoryNow(ctx, listOfNotNull(job.source.provider, job.target.provider, job.via)) }
                    SupportPrompt.offer(store, report)
                    // "Keep it up to date on its own?" on the Syncs list: after the first run that went well, of one sync started by the user.
                    ScheduleOffer.offer(store, report, byHand = !scheduled && batch == null && jobId != ALL)
                    // "Missing on my server" also saved to its folder, when one is chosen: never part of the sync's outcome.
                    if (Wanted.isServer(job.target.provider)) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { WantedFolderExport.run(ctx) }
                    // The same list to the Trackhop server, when "Send to my Trackhop server" is on: a failure is one log line.
                    if (Wanted.isServer(job.target.provider)) try { WantedToServer.afterSync(ctx.env, store.data) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Diagnostics.log(ctx, "server", "missing list not sent: ${e.message}") }
                    // The app's log to the Trackhop server after a failed sync, when "Send the log to my server" is on: a failure is one log line, never part of the sync.
                    if (!report.ok) try {
                        LogsToServer.afterFailedSync(ctx.env, store.data, Build.MODEL.orEmpty(), { Diagnostics.report(ctx, logLines = LogsToServer.LINES, sinceMs = System.currentTimeMillis() - LogsToServer.SPAN_MS) })
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Diagnostics.log(ctx, "server", "log not sent: ${e.message}") }
                    // The run grew the Missing on my server list: one notice, like the server's wanted.added webhook.
                    if (!quiet && WantedNotice.enabled(store.data.settings, scheduled)) WantedNotice.of(job, engine.wantedAdded)?.let { Notifications.wantedAdded(ctx, it) }
                    com.xlollx.songport.automation.Automation.announce(ctx, report)
                    val notable = report.added > 0 || report.removed > 0 || !report.ok
                    // A scheduled run that went ahead without the copy of its destination (it could not be made) always says so.
                    val noCopy = report.copyWarning != null
                    // A one-off transfer (a setlist to a playlist) always says how it went: its review opens from there.
                    if (!networkGone && !requeued && !quiet && (store.data.settings.notifyOnSync || noCopy) && (scheduled || !report.ok || job.oneOff) && (notable || job.oneOff || noCopy)) {
                        Notifications.syncResult(ctx, report)
                    }
                    // The channels set up in Settings › Notification channels (Telegram, ntfy…): sent here, before the
                    // worker ends, so a process closed right after still delivered them. A failure only goes to the log.
                    if (!networkGone && !requeued) for ((c, m) in com.xlollx.songport.notify.Notify.deliveries(ctx.env, job, report)) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.xlollx.songport.notify.Notify.send(c, m) }
                            ?.let { Diagnostics.log(ctx, "notify", "${c.name} (${c.kind.label}): $it") }
                    }
                    if (!networkGone && !requeued) MusicChatWorker.afterRun(ctx, job, report)
                    if (!networkGone && !requeued) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LinkUpdates.afterRun(ctx.env, job, report) }
                } finally {
                    val again = SyncState.turn {
                        val stopped = job.id in SyncState.stopping.value
                        atWork.remove(job.id)
                        SyncState.finish(job.id)
                        val startedAgain = owed.remove(job.id)
                        // Android stopped this work and starts it once more: stopped by the person meanwhile, that start is not a new run.
                        if (stopped && isStopped && !startedAgain) passed.merge(this@SyncWorker.id, setOf(job.id)) { a, b -> a + b }
                        startedAgain && cut && !stopped
                    }
                    if (again) {
                        Diagnostics.log(ctx, "sync", "${job.name}: resumed after its work was stopped, starting again")
                        Scheduler.runInSequence(ctx, listOf(job.id), key = "again-${job.id}", scheduled = scheduled)
                    }
                }
            }
            batchStopped = false
        } finally {
            // Also when the worker is stopped: the record ends with it (its next start makes a new one), unless that start came first ([atWork]).
            batchId?.let { id -> SyncState.turn {
                val over = if (records.remove(id, this)) SyncState.batchEnd(id) else null
                // The same for the ones of a run stopped whole that waited their turn.
                over?.takeIf { it.stopped && isStopped }?.let { b -> passed[this.id] = b.order.toSet() }
                over
            }?.let {
                Diagnostics.log(ctx, "sync", SyncLog.batchEnd(it, batchName, batchStopped))
                // A multi sync's run that went to its end: the totals to automation apps (never when the worker was stopped).
                if (!batchStopped && batchGroup != null && batchName != null && !(it.stopped && SyncLog.totals(it).ran == 0))
                    com.xlollx.songport.automation.Automation.announceGroup(ctx, com.xlollx.songport.automation.Automation.groupResult(batchGroup, batchName, it))
            } }
            if (foreground) SyncNotice.leave(ctx)
            // Also when the system stops the worker: the matches found so far are on the disk before the process can go.
            store.flush()
            val unsaved = store.writeError
            if (unsaved == null) Notifications.cancelUnsaved(ctx) else {
                Diagnostics.log(ctx, "store", "the state could not be saved: $unsaved")
                Notifications.unsaved(ctx)
            }
            com.xlollx.songport.AppMemory.releaseSoon()
        }
        com.xlollx.songport.widget.Widgets.refresh(ctx)
        runCatching { Unopened.check(ctx) }
        beforeEnd?.invoke(jobId)
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = SyncNotice.foregroundInfo(applicationContext)

    companion object {
        const val KEY_JOB = "job"
        const val KEY_SCHEDULED = "scheduled"
        const val KEY_RESUME = "resume"
        const val ALL = "*"
        /** Several syncs in a single worker (a batch transfer): together where they use different accounts (ParallelRuns). */
        const val KEY_JOBS = "jobs"
        /**
         * The work each sync at work belongs to. A paused sync holds its thread, which nothing but Resume or Stop lets go:
         * when Android stops the work (ten minutes for a scheduled one), the sync still waits there, and WorkManager's next
         * start of the same work finds it "already running" and passes on. That run is [owed]: resumed, the old one can only
         * end with its work, and the sync is asked for again. In memory, as the pause: a process that ends takes both away,
         * and WorkManager starts the work as usual.
         */
        private val atWork = java.util.concurrent.ConcurrentHashMap<String, java.util.UUID>()
        private val owed: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        /** The syncs the person stopped after Android had stopped their work, by that work: its next start passes over them. */
        private val passed = java.util.concurrent.ConcurrentHashMap<java.util.UUID, Set<String>>()
        /**
         * The syncs whose run by itself has its report while its work may still be closing (the notices, the widgets, the
         * state on the disk): to WorkManager that work still runs, and one asked for now under the same name would be dropped,
         * though the person sees the last one over. Until the next run of the sync starts.
         */
        private val closing: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        /** Takes the turn after a run of [jobId] that is closing: true for the first who asks, and the next one waits in line already. */
        internal fun turnAfter(jobId: String): Boolean = closing.remove(jobId)
        /** Called with the work's sync just before the work ends, for the tests that ask for a run right then. */
        @androidx.annotation.VisibleForTesting internal var beforeEnd: ((String) -> Unit)? = null
        /** The start of the work each batch's record belongs to, by the batch's id: the last one. */
        private val records = java.util.concurrent.ConcurrentHashMap<String, SyncWorker>()

        /** No notice of the result: a radio sync's runs while it listens (one every 10 minutes), not the one when its window closes. */
        const val KEY_QUIET = "quiet"

        /**
         * A scheduled wake of the sync [id] at [now] has something to do: always by interval; at a time
         * of day only once that time has come, the first one too ([com.xlollx.songport.data.FileStore.armTimed]).
         */
        internal fun hasWork(store: com.xlollx.songport.data.FileStore, id: String, now: Long): Boolean {
            store.armTimed()
            val job = store.job(id) ?: return false
            return !com.xlollx.songport.sync.Timing.timed(job) ||
                // One that waits for the day's limit goes on at the renewal: its own time waits too (DailyResume).
                com.xlollx.songport.sync.Timing.isDue(job, now) && (DailyResume.active(store.data, id)?.let { now >= it.at } ?: true)
        }
    }
}

/** Copia periodica dei backup nella cartella scelta dall'utente (vedi [BackupExport]). */
private const val BACKUP_NOTICE_ID = 4242

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val r = BackupExport.run(ctx)
        if (r.folderMissing) {
            Notifications.notice(ctx, BACKUP_NOTICE_ID, ctx.getString(R.string.backup_folder_title), ctx.getString(R.string.backup_folder_missing))
            return Result.success()
        }
        // Network gone on every service: not an outcome, WorkManager tries again with its backoff.
        return if (r.services == 0 && r.failed.isNotEmpty() && r.failed.all { isTransientNetwork(it) }) Result.retry() else Result.success()
    }
}

/**
 * The weekly look at the user's playlists ([PlaylistCheck]), or one asked for now ([ASKED]): what it finds
 * goes in the list of the playlists' news, whose one notice tells it. With it, the songs that did not play and
 * that the person kept or took out are looked for again ([PlaysAgain]), also where the look itself is off. Cut short by Android, it goes on
 * from the playlist it had come to.
 */
class UnplayableWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val asked = inputData.getLong(ASKED, 0)
        // Without the general look, only the songs the person made a choice about are looked for.
        val r = if (asked == 0L && !PlaylistCheck.on(ctx.env)) null else try {
            PlaylistCheck.run(ctx.env, all = asked > 0, now = if (asked > 0) asked else System.currentTimeMillis()) { p, name -> progress.value = if (name.isEmpty()) p.label(ctx.env) else name }
        } finally {
            progress.value = null
        }
        val again = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PlaysAgain.look(ctx.env) }
        return if (r != null && r.nothingRead && r.failed.all { isTransientNetwork(it) } || again.nothingRead && again.failed.all { com.xlollx.songport.net.NetError.isNetwork(it) }) Result.retry() else Result.success()
    }

    companion object {
        internal const val ASKED = "asked"
        /** The playlist being looked at, for a page that is open; null: no look is going on. */
        val progress = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    }
}

/**
 * The daily look for a newer Trackhop (the GitHub build only: stores and updaters tell about their
 * own): a notification once per new version, so it is seen without opening the app. Tap downloads it.
 */
class UpdateCheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        com.xlollx.songport.update.AppUpdates.check(ctx)
        val found = com.xlollx.songport.update.UpdateState.available.value ?: return Result.success()
        val name = found.versionName ?: return Result.success()
        val prefs = ctx.getSharedPreferences("app_update_notice", Context.MODE_PRIVATE)
        if (prefs.getString("notified", null) == name) return Result.success()
        if (Notifications.appUpdate(ctx, name, found.url)) prefs.edit().putString("notified", name).apply()
        return Result.success()
    }
}

/**
 * The look for news of the artists followed (Discover › Followed artists, [ArtistAlerts]): the
 * sources and caches of the Discover pages, one artist after another. The artists a run had no time
 * for are looked up by a second run a little later; the news is said once, when all are done.
 */
class ArtistAlertsWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val s = Store.get(ctx).data.settings
        val plan = ArtistAlerts.plan(s) ?: return Result.success()
        val env = ctx.env
        val country = Concerts.savedCountry(env) ?: com.xlollx.songport.ui.defaultConcertCountry(ctx)
        val out = ArtistAlerts.check(env, s.followedArtists, plan.periodDays, ArtistAlerts.live(country, Concerts.savedRange(env)))
        if (out.remaining > 0) Scheduler.continueArtistAlerts(ctx, plan)
        // 1.18: "New dates" turned off in Settings › Notifications › Concerts keeps the artists' new concerts out of the news.
        val news = if (com.xlollx.songport.Features.v2 && !s.concertAlerts.newDates) out.notify.filter { it.kind != ArtistAlerts.Kind.CONCERT } else out.notify
        if (news.isNotEmpty()) Notifications.artistAlerts(ctx, news)
        // 1.18: the tickets' sales and the dates moved or called off, once every artist has been looked up (their dates are kept by then).
        if (com.xlollx.songport.Features.v2 && out.remaining == 0) try {
            val alerts = com.xlollx.songport.sync.ConcertAlerts.check(env, s, country, Concerts.savedRange(env))
            alerts.forEach { Notifications.concertAlert(ctx, it) }
            if (s.concertAlerts.channels) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.xlollx.songport.sync.ConcertAlerts.toChannels(env, alerts) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            env.log("alerts", "concert alerts: ${e.message ?: e.javaClass.simpleName}")
        }
        // 1.18: the Discogs wantlist's alerts, once a day in this same run. Never fails the run.
        if (com.xlollx.songport.Features.v2) try {
            val currency = com.xlollx.songport.sync.Records.currencyFor(ctx.resources.configuration.locales[0])
            com.xlollx.songport.sync.Discogs.checkWants(env, s.discogsWantAlerts, currency).forEach { Notifications.discogsWant(ctx, it) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            env.log("discogs", "wantlist alerts: ${e.message ?: e.javaClass.simpleName}")
        }
        return Result.success()
    }
}

/** The daily look at the list of web plugins, while one is installed: one taken out of it stops without the app being opened. */
class PluginListWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!com.xlollx.songport.plugins.PluginsSwitch.shown) return Result.success()
        val s = com.xlollx.songport.plugins.AppPlugins.refreshList(applicationContext)
        return if (s.problem == com.xlollx.songport.plugins.RegistryProblem.OFFLINE && runAttemptCount < 3) Result.retry() else Result.success()
    }
}

/** The daily look whether the month's Hopback is to be told of ([HopbackNotice]): there only while its switch is on, and it asks nobody anything. */
class HopbackNoticeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val now = java.time.LocalDateTime.now()
        val month = HopbackNotice.due(ctx.env, now) ?: return Result.success()
        // Marked first: told once at most, even if Android stops the work halfway.
        HopbackNotice.markTold(ctx.env, now)
        val m = HopbackNotice.message(ctx.env, month, ctx.resources.configuration.locales[0])
        com.xlollx.songport.Notifications.hopback(ctx, m)
        com.xlollx.songport.notify.Notify.sendAll(ctx.env, HopbackNotice.channels(ctx.env), m, HopbackNotice.KIND, HopbackNotice.TARGET)
        return Result.success()
    }
}

/** The daily look for a dated copy of the personal servers' play counts ([PlayHistory]): nothing to do on most days. A server out of reach is asked again some hours later, three times a day at most: the phone may be away from home at the hour of the look. */
class PlayHistoryWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val env = applicationContext.env
        // Asked for by a sync that has just talked to these servers, or by Hopback (all of them): once, now.
        inputData.getStringArray(KEY_SERVERS)?.let { ids ->
            PlayHistory.look(env, seen = true, only = ids.toList().ifEmpty { null })
            return Result.success()
        }
        PlayHistory.look(env)
        return if (runAttemptCount < PlayHistory.TRIES - 1 && PlayHistory.toTry(env).isNotEmpty()) Result.retry() else Result.success()
    }

    companion object {
        /** The connectors to look at, in a look asked for; none in the array: all. */
        const val KEY_SERVERS = "servers"
    }
}

object Scheduler {
    /**
     * Reading the store and setting the work it asks for are one step under this lock: [applyAll] runs
     * in the background while the app opens, and a sync deleted or a switch turned off meanwhile must
     * not get its work back from what was read a moment before.
     */
    private val lock = Any()

    /** The unique periodic work of a sync (the UI tests read its state). */
    internal fun name(jobId: String) = "sync-$jobId"
    private const val BACKUP_WORK = "backup-export"
    private const val UNPLAYABLE_WORK = "unplayable-check"
    private const val UPDATE_WORK = "app-update-check"
    private const val PLUGIN_LIST_WORK = "plugin-list"
    private const val PLAY_HISTORY_WORK = "play-history"
    private const val HOPBACK_NOTICE_WORK = "hopback-notice"
    private const val ALERTS_WORK = "artist-alerts"
    private const val ALERTS_MORE_WORK = "artist-alerts-more"
    private const val KEEP_ALIVE_WORK = "session-keep-alive"

    /** What the keep-alive waits for: the network, a battery not low. */
    internal fun keepAliveConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    /** The twice-daily renewal of a web session ([SessionKeepAlive]) while a connector that needs it is there. */
    fun applyKeepAlive(ctx: Context): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        if (!SessionKeepAlive.wanted(Store.get(ctx).data.settings.connectors)) {
            wm.cancelUniqueWork(KEEP_ALIVE_WORK)
            return@synchronized
        }
        val req = PeriodicWorkRequestBuilder<KeepAliveWorker>(SessionKeepAlive.EVERY_HOURS, TimeUnit.HOURS)
            .setConstraints(keepAliveConstraints())
            .build()
        wm.enqueueUniquePeriodicWork(KEEP_ALIVE_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** What the background look of the artists followed waits for: the network (Wi-Fi when asked), a battery not low. */
    internal fun alertConstraints(plan: ArtistAlerts.Plan): Constraints = Constraints.Builder()
        .setRequiredNetworkType(if (plan.unmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(plan.batteryNotLow)
        .build()

    /** The daily (or weekly) look for news of the artists followed, in line with the settings and the list. */
    fun applyArtistAlerts(ctx: Context, ask: Boolean = true): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        val plan = ArtistAlerts.plan(Store.get(ctx).data.settings)
        if (plan == null) {
            wm.cancelUniqueWork(ALERTS_WORK); wm.cancelUniqueWork(ALERTS_MORE_WORK)
            return@synchronized
        }
        if (ask) com.xlollx.songport.NotificationAsk.onUse()
        val req = PeriodicWorkRequestBuilder<ArtistAlertsWorker>(plan.periodDays, TimeUnit.DAYS)
            .setConstraints(alertConstraints(plan))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        // The same plan keeps its run time: following one more artist does not push the next look a day away.
        val key = "${plan.periodDays}|${plan.unmetered}"
        val prefs = ctx.getSharedPreferences("artist_alerts", Context.MODE_PRIVATE)
        val same = prefs.getString("plan", null) == key
        wm.enqueueUniquePeriodicWork(ALERTS_WORK, if (same) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE, req)
        prefs.edit().putString("plan", key).apply()
    }

    /** The artists the last look had no time for, a little later (after the run asking it, which may be this very work). */
    internal fun continueArtistAlerts(ctx: Context, plan: ArtistAlerts.Plan) {
        val req = OneTimeWorkRequestBuilder<ArtistAlertsWorker>()
            .setConstraints(alertConstraints(plan))
            .setInitialDelay(20, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(ALERTS_MORE_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** The daily update notification on or off with Settings › About's switch (only builds that check GitHub themselves). */
    fun applyUpdateCheck(ctx: Context): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        val u = com.xlollx.songport.update.AppUpdates
        if (!u.configurable || !u.enabled(ctx) || u.handledElsewhere(ctx)) {
            wm.cancelUniqueWork(UPDATE_WORK)
            return@synchronized
        }
        val req = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(UPDATE_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** The plugin list asked as soon as there is a connection: a backup brought plugins in that wait for it. */
    fun pluginListNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<PluginListWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("$PLUGIN_LIST_WORK-now", ExistingWorkPolicy.REPLACE, req)
        applyPluginList(ctx)
    }

    /** Null while plugins are switched off: then there is no work to start nor to stop. */
    internal fun pluginListWanted(ctx: Context): Boolean? =
        if (!com.xlollx.songport.plugins.PluginsSwitch.shown) null else com.xlollx.songport.plugins.AppPlugins.store(ctx).all().isNotEmpty()

    /** The daily look at the plugin list ([PluginListWorker]) while a web plugin is installed; nothing at all while plugins are switched off. */
    fun applyPluginList(ctx: Context): Unit = synchronized(lock) {
        val wanted = pluginListWanted(ctx) ?: return@synchronized
        val wm = WorkManager.getInstance(ctx)
        if (!wanted) {
            wm.cancelUniqueWork(PLUGIN_LIST_WORK)
            return@synchronized
        }
        val req = PeriodicWorkRequestBuilder<PluginListWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(PLUGIN_LIST_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** The daily look of the monthly notice of Hopback ([HopbackNoticeWorker]) while its switch is on, in the late morning; else nothing. */
    fun applyHopbackNotice(ctx: Context, ask: Boolean = false): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        if (!HopbackNotice.on(ctx.env)) {
            wm.cancelUniqueWork(HOPBACK_NOTICE_WORK)
            return@synchronized
        }
        if (ask) com.xlollx.songport.NotificationAsk.onUse()
        val now = java.time.LocalDateTime.now()
        val at = now.toLocalDate().atTime(HopbackNotice.FROM_HOUR + 1, 0).let { if (it.isAfter(now)) it else it.plusDays(1) }
        val req = PeriodicWorkRequestBuilder<HopbackNoticeWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(java.time.Duration.between(now, at).toMinutes(), TimeUnit.MINUTES).build()
        wm.enqueueUniquePeriodicWork(HOPBACK_NOTICE_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** The daily look for a copy of the servers' play counts ([PlayHistoryWorker]) while its switch is on and such a server is connected. */
    fun applyPlayHistory(ctx: Context): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        if (!PlayHistory.wanted(ctx.env)) {
            wm.cancelUniqueWork(PLAY_HISTORY_WORK)
            return@synchronized
        }
        // The network and a battery not low, as the keep-alive.
        val req = PeriodicWorkRequestBuilder<PlayHistoryWorker>(1, TimeUnit.DAYS).setConstraints(keepAliveConstraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 3, TimeUnit.HOURS).build()
        wm.enqueueUniquePeriodicWork(PLAY_HISTORY_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /**
     * A copy taken now, where one is due, while the phone can evidently reach the server: a sync has just read or written
     * [servers] (connector ids), or Hopback was opened (null: every server). Nothing is started when none is due.
     */
    fun playHistoryNow(ctx: Context, servers: Collection<String>? = null) {
        if (PlayHistory.toTry(ctx.env, seen = true, only = servers).isEmpty()) return
        val req = OneTimeWorkRequestBuilder<PlayHistoryWorker>().setConstraints(keepAliveConstraints())
            .setInputData(workDataOf(PlayHistoryWorker.KEY_SERVERS to servers.orEmpty().toTypedArray())).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("$PLAY_HISTORY_WORK-now", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** Allinea il controllo settimanale dei brani non riproducibili alle impostazioni; c'è anche solo per i brani da cercare ancora ([PlaysAgain]). */
    fun applyUnplayable(ctx: Context, ask: Boolean = true): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        if (!Store.get(ctx).data.settings.unplayableCheck && !PlaysAgain.needed(ctx.env)) {
            wm.cancelUniqueWork(UNPLAYABLE_WORK)
            return@synchronized
        }
        if (ask) com.xlollx.songport.NotificationAsk.onUse()
        val req = PeriodicWorkRequestBuilder<UnplayableWorker>(7, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(UNPLAYABLE_WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** The same look, asked for now: every playlist, also those read lately. */
    fun checkPlaylistsNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<UnplayableWorker>()
            .setInputData(androidx.work.workDataOf(UnplayableWorker.ASKED to System.currentTimeMillis()))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("$UNPLAYABLE_WORK-now", ExistingWorkPolicy.KEEP, req)
    }

    /** Allinea il lavoro periodico di copia dei backup alle impostazioni. */
    fun applyBackup(ctx: Context): Unit = synchronized(lock) {
        val s = Store.get(ctx).data.settings
        val wm = WorkManager.getInstance(ctx)
        // On a schedule the playlists are backed up on the phone; the folder, when chosen, gets copies.
        if (s.backupSchedule == Schedule.MANUAL) {
            wm.cancelUniqueWork(BACKUP_WORK)
            return@synchronized
        }
        val req = PeriodicWorkRequestBuilder<BackupWorker>(s.backupSchedule.minutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(BACKUP_WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Allinea il lavoro periodico di WorkManager alla configurazione della sync. */
    fun apply(ctx: Context, job: SyncJob) {
        // A radio sync listens in its window: the listening and its alarm follow the change.
        // Called from the app on screen (editor, card menu, restore), so listening may start now.
        if (job.radio != null || RadioService.running.value) RadioPlan.refresh(ctx, start = true)
        applyWork(ctx, job)
        renewResume(ctx, job)
        if (com.xlollx.songport.shared.SharedGroups.sharedSide(job) != null) GroupNewsWorker.apply(ctx)
    }

    /** What a sync's own runs wait for: the network, Wi-Fi when it asks for it. */
    private fun constraints(job: SyncJob): Constraints = Constraints.Builder()
        .setRequiredNetworkType(if (job.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()

    internal fun resumeTag(jobId: String) = "resume-$jobId"

    /**
     * The one run by which [job] goes on at [at] after the day's limit ([DailyResume]), under the conditions of its
     * other runs. One work per moment: asked again it is the same one, and one whose moment has changed finds nothing to do.
     */
    internal fun applyResume(ctx: Context, job: SyncJob, at: Long) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints(job))
            .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(SyncWorker.KEY_JOB to job.id, SyncWorker.KEY_SCHEDULED to true, SyncWorker.KEY_RESUME to true))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag("sync").addTag(resumeTag(job.id))
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("${resumeTag(job.id)}-$at", ExistingWorkPolicy.KEEP, req)
    }

    /** Every sync that waits for the day's limit, as the store has it: after a run (which may move the others), at the start, after a change. */
    internal fun applyResumes(ctx: Context) {
        val d = Store.get(ctx).data
        for (job in d.jobs) DailyResume.active(d, job.id)?.let { applyResume(ctx, job, it.at) }
    }

    /** The person's choice for a sync the day's limit stopped: to go on by itself or not. */
    fun setResume(ctx: Context, jobIds: List<String>, on: Boolean) {
        Store.get(ctx).update { d -> jobIds.fold(d) { acc, id -> DailyResume.set(acc, id, on) } }
        if (on) applyResumes(ctx) else jobIds.forEach { dropResume(ctx, it) }
    }

    /**
     * Takes away the run that waits to go on with [jobId] after the day's limit. Never one at work: cancelled, it would end
     * half done and without a word, and it sets what comes after it by itself ([applyResumes]). Answers false for that one.
     * Asked under the worker's own lock, so that one taking its turn now is seen at work.
     */
    private fun dropResume(ctx: Context, jobId: String): Boolean = synchronized(this) {
        if (jobId in SyncState.running.value) return@synchronized false
        WorkManager.getInstance(ctx).cancelAllWorkByTag(resumeTag(jobId))
        true
    }

    /** After an edit of [job]: its continuation, if it has one, under the conditions it has now. */
    private fun renewResume(ctx: Context, job: SyncJob) {
        if (dropResume(ctx, job.id)) DailyResume.active(Store.get(ctx).data, job.id)?.let { applyResume(ctx, job, it.at) }
    }

    private fun applyWork(ctx: Context, job: SyncJob, ask: Boolean = true): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        if (!com.xlollx.songport.sync.Timing.scheduled(job)) {
            wm.cancelUniqueWork(name(job.id))
            return@synchronized
        }
        if (ask) com.xlollx.songport.NotificationAsk.onUse()
        // A sync at a time of day wakes every 15 minutes and runs only when its time has come (SyncWorker);
        // one by interval wakes at the interval itself.
        val period = if (com.xlollx.songport.sync.Timing.timed(job)) 15L else com.xlollx.songport.sync.Timing.interval(job).toLong()
        val req = PeriodicWorkRequestBuilder<SyncWorker>(period, TimeUnit.MINUTES)
            .setConstraints(constraints(job))
            .setInputData(workDataOf(SyncWorker.KEY_JOB to job.id, SyncWorker.KEY_SCHEDULED to true))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag("sync")
            .build()
        wm.enqueueUniquePeriodicWork(name(job.id), ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /**
     * After a change to many syncs saved as one (a saved schedule edited, several syncs changed or
     * deleted together: FileStore.commit): the work of every sync the change reached is brought in
     * line, and that of the deleted ones cancelled. Answers how many could not be: the store is the
     * truth, and [applyAll] at the next start of the app brings them in line (so a crash between the
     * save and this leaves nothing behind either).
     */
    fun applyChanges(ctx: Context, before: com.xlollx.songport.data.StoreData, after: com.xlollx.songport.data.StoreData): Int {
        var failed = 0
        val now = after.jobs.associateBy { it.id }
        val gone = before.jobs.filter { it.id !in now }
        for (j in gone) runCatching { cancelQueued(ctx, j.id) }.onFailure { failed++ }
        val changed = com.xlollx.songport.sync.BulkEdit.rescheduled(before, after).mapNotNull { now[it] }
        for (j in changed) runCatching { applyWork(ctx, j); renewResume(ctx, j) }.onFailure {
            failed++
            Diagnostics.log(ctx, "schedule", "could not set the work of ${j.name}: ${it.message ?: it.javaClass.simpleName}")
        }
        // A radio sync among them: its listening and its alarm follow (as apply and cancel do).
        if ((gone + changed).any { it.radio != null } || RadioService.running.value) runCatching { RadioPlan.refresh(ctx, start = changed.any { it.radio != null }) }
        return failed
    }

    /** All the queued work of a sync that is gone: its schedule, a run waiting for the network, a manual run still queued. */
    internal fun cancelQueued(ctx: Context, jobId: String): Unit = synchronized(lock) {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelUniqueWork(name(jobId))
        wm.cancelUniqueWork("run-$jobId")
        wm.cancelUniqueWork("radio-$jobId")
        wm.cancelAllWorkByTag(resumeTag(jobId))
        OfflineQueue.cancel(ctx, jobId)
    }

    /** Stop on a multi sync: its run whole ([com.xlollx.songport.shared.NwayStop]), with what waited for the connection or for the day's limit. */
    fun stopGroup(ctx: Context, groupId: String) {
        com.xlollx.songport.shared.NwayStop.stop(ctx.env, groupId)
        val d = Store.get(ctx).data
        for (job in com.xlollx.songport.shared.Nway.jobsOf(d, groupId)) {
            if (job.id in OfflineQueue.waiting.value) OfflineQueue.cancel(ctx, job.id)
            // Never the work at it now: it ends by itself, as a stopped sync does.
            if (DailyResume.active(d, job.id) == null) dropResume(ctx, job.id)
        }
    }

    /**
     * "Stop all": every sync at work and every one that waits its turn ([StopAll]), the multi syncs whole, and
     * the ones that would start by themselves once the connection is back.
     */
    fun stopAll(ctx: Context) {
        val before = Store.get(ctx).data.dailyResume.filterValues { !it.off }.keys
        StopAll.stop(ctx.env)
        OfflineQueue.init(ctx)
        OfflineQueue.waiting.value.forEach { OfflineQueue.cancel(ctx, it) }
        val d = Store.get(ctx).data
        // Never the work at it now: it ends by itself, as a stopped sync does.
        for (id in before) if (d.dailyResume[id]?.off == true) dropResume(ctx, id)
    }

    fun cancel(ctx: Context, jobId: String) {
        cancelQueued(ctx, jobId)
        // A deleted radio sync stops listening (and its alarm goes) at once.
        RadioPlan.refresh(ctx, start = false)
    }

    /** [atStart]: at the start of the process, where nobody used anything yet, so the notification permission is not asked for. */
    fun applyAll(ctx: Context, atStart: Boolean = false) {
        val store = Store.get(ctx)
        store.armTimed()
        // Work of syncs deleted meanwhile (an old install, a crash between the save and the cancel): it would only log "no longer in the list".
        runCatching {
            OfflineQueue.init(ctx)
            val ids = store.data.jobs.map { it.id }.toSet()
            OfflineQueue.waiting.value.filter { it != SyncWorker.ALL && it !in ids }.forEach {
                cancelQueued(ctx, it)
                Diagnostics.log(ctx, "sync", "cancelled queued work of ${it.take(8)}: no longer in the list")
            }
        }
        // Each sync as it is stored when its turn comes: it may have been changed or deleted since the first.
        store.data.jobs.map { it.id }.forEach { id -> synchronized(lock) { store.job(id)?.let { applyWork(ctx, it, ask = !atStart) } } }
        applyResumes(ctx)
        applyBackup(ctx)
        applyUnplayable(ctx, ask = !atStart)
        applyUpdateCheck(ctx)
        applyPluginList(ctx)
        applyPlayHistory(ctx)
        applyHopbackNotice(ctx)
        applyArtistAlerts(ctx, ask = !atStart)
        applyKeepAlive(ctx)
        GroupNewsWorker.apply(ctx)
        MusicChatWorker.apply(ctx)
        // Reads the notices' file: beside the start, never in it.
        Thread { runCatching { PlaylistNoticesWorker.apply(ctx) } }.apply { isDaemon = true }.start()
        // At every start of the process, in the background too: the radio's alarm armed, no listening started from here.
        RadioPlan.refresh(ctx, start = false)
    }

    /**
     * A radio sync's run while it listens: the songs heard so far reach the target. As a scheduled
     * run, on Wi-Fi when the sync asks for it, without a notice of its result but for the last one.
     * [final]: the one when the window closes, queued after a run still going rather than dropped.
     */
    fun runRadio(ctx: Context, jobId: String, final: Boolean) {
        val job = Store.get(ctx).job(jobId)?.takeIf { it.enabled } ?: return
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (job.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setInputData(workDataOf(SyncWorker.KEY_JOB to jobId, SyncWorker.KEY_SCHEDULED to true, SyncWorker.KEY_QUIET to !final))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag("sync")
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("radio-$jobId", if (final) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, req)
    }

    /**
     * Esecuzione manuale immediata (di una sync o di tutte con SyncWorker.ALL). Senza vincolo di
     * rete: WorkManager ferma il lavoro ogni volta che il vincolo viene meno anche per un istante
     * (passaggio Wi-Fi/dati), e una sync lunga finiva "cancellata" a ogni cambio di rete. Se la
     * rete manca davvero, sono le chiamate ai servizi a fallire, con i loro tentativi.
     */
    /**
     * Answers whether it started: false when the phone has no internet, and the run waits for it
     * ([OfflineQueue]) instead, however many times it is asked while offline. [force] (the queue's own
     * worker, once the connection is back) starts it.
     */
    fun runNow(ctx: Context, jobId: String, force: Boolean = false): Boolean {
        // A sync handed over to the user's server: the server is asked to run it.
        if (ServerLink.handedOver(ctx, jobId) != null) { ServerLink.runHandedOver(ctx, jobId); return true }
        if (!force) {
            OfflineQueue.init(ctx)
            val offline = com.xlollx.songport.net.Connectivity.isOffline
            // Asked again while it waits: still offline, it keeps waiting (a second tap is not a way round);
            // back online, it starts now.
            if (jobId in OfflineQueue.waiting.value) { if (offline) return false else OfflineQueue.cancel(ctx, jobId) }
            else if (offline) {
                val store = Store.get(ctx)
                if (jobId != SyncWorker.ALL) {
                    // Files and servers at home need no internet: those run as before.
                    if (OfflineQueue.needsInternet(store.job(jobId))) { OfflineQueue.add(ctx, jobId); return false }
                } else {
                    // Sync all: the syncs that need the internet wait for it, the others run now.
                    val (waits, now) = store.data.syncs.filter { it.enabled && it.id !in store.data.handedOver }.partition { OfflineQueue.needsInternet(it) }
                    if (waits.isNotEmpty()) {
                        waits.forEach { OfflineQueue.add(ctx, it.id) }
                        if (now.isNotEmpty()) runInSequence(ctx, now.map { it.id })
                        return false
                    }
                }
            }
        }
        // Sync all: each multi sync in its group's order, one batch per group, as its own Sync now runs it.
        if (jobId == SyncWorker.ALL) SyncAll.groups(Store.get(ctx).data).forEach { (groupId, ids) -> runInSequence(ctx, ids, key = "all-$groupId") }
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf(SyncWorker.KEY_JOB to jobId, SyncWorker.KEY_SCHEDULED to false))
            .addTag("sync")
            .build()
        // Asked again while it runs or waits: that one is enough. Right after it ended: a new run, once the last one's work has closed.
        val policy = if (SyncWorker.turnAfter(jobId)) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(ctx).enqueueUniqueWork("run-$jobId", policy, req)
        return true
    }

    /** Syncs just made and kept in the store ([FolderSyncs]): their schedule, and their first run, one after the other. [scheduled]: as [runInSequence]. */
    fun startMade(ctx: Context, made: List<SyncJob>, scheduled: Boolean = false) {
        made.forEach { apply(ctx, it) }
        runInSequence(ctx, made.map { it.id }, scheduled = scheduled)
    }

    /**
     * Several syncs in one worker: a batch transfer of many playlists would otherwise start them all
     * at once and hit the services' rate limits together. Those on the same account run in turn.
     */
    /** [key]: the batch's own name, so that asking again while it waits or runs starts no second one. [scheduled]: with a scheduled run's care, as nobody looks at it. */
    fun runInSequence(ctx: Context, jobIds: List<String>, key: String? = null, scheduled: Boolean = false) {
        if (jobIds.isEmpty()) return
        val batchId = "batch-" + java.util.UUID.randomUUID()
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf(SyncWorker.KEY_JOB to batchId, SyncWorker.KEY_JOBS to jobIds.toTypedArray(), SyncWorker.KEY_SCHEDULED to scheduled))
            .addTag("sync")
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("run-${key ?: batchId}", ExistingWorkPolicy.KEEP, req)
    }

    /**
     * Several syncs asked for at once (automation by tag or label): one worker for them all, since
     * "one per account" only holds inside one worker. Offline, waiting for the connection or handed
     * over to the server, each goes the way [runNow] takes it.
     */
    fun runTogether(ctx: Context, jobIds: List<String>) {
        OfflineQueue.init(ctx)
        val offline = com.xlollx.songport.net.Connectivity.isOffline
        val (batch, alone) = jobIds.partition { !offline && it !in OfflineQueue.waiting.value && ServerLink.handedOver(ctx, it) == null }
        alone.forEach { runNow(ctx, it) }
        if (batch.size > 1) runInSequence(ctx, batch) else batch.forEach { runNow(ctx, it) }
    }
}

/**
 * "Sync all": the classic syncs together in one worker, as always, and each multi sync as one batch
 * of its own, its syncs in the group's order ([Nway.order], [ParallelRuns]), as its Sync now
 * runs it. Kotlin puro: coperto dai test.
 */
internal object SyncAll {
    /** Each multi sync's syncs that are on, in the group's order, by the group's id; a group with none left out. */
    fun groups(d: com.xlollx.songport.data.StoreData): List<Pair<String, List<String>>> =
        d.groups.filter { com.xlollx.songport.shared.Nway.isGroup(it) }.mapNotNull { g ->
            val all = com.xlollx.songport.shared.Nway.members(d.jobs, g.id)
            (all.mapNotNull { it.up } + all.map { it.down }).filter { it.enabled }.map { it.id }.takeIf { it.isNotEmpty() }?.let { g.id to it }
        }

    /** The syncs that are on but those of a multi sync: what the Sync all worker runs itself. */
    fun classic(d: com.xlollx.songport.data.StoreData): List<SyncJob> {
        val grouped = d.groups.filter { com.xlollx.songport.shared.Nway.isGroup(it) }.mapTo(HashSet()) { it.id }
        return d.syncs.filter { it.enabled && com.xlollx.songport.shared.SharedGroups.sharedSide(it) !in grouped }
    }
}
