package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.update.ReviewPolicy

/**
 * "Keep it up to date on its own?", asked once per sync: after the first run by hand that went well
 * of a sync that has no schedule, a card at the top of the Syncs list offers Every day, Every week or
 * No thanks. Any answer closes it for good for that sync; nothing else closes it but the sync's next
 * run (the moment has passed), its deletion, or a schedule set some other way.
 *
 * Armed from the worker as [SupportPrompt] is, kept in the store (so a card the app was closed
 * before showing is there when it is next opened) and shown from [open]. Kotlin only: covered by tests.
 *
 * Never asked: after a run that failed, stopped or found nothing; of a one-off transfer, a radio, the
 * stars of a library, a playlist the AI wrote, a two-way pair, a shared playlist or a multi sync, or a
 * sync handed to the user's server (each has its own way of running); of a file here, which only
 * changes when it is imported again; of a sync that is switched off or already has a schedule.
 *
 * Never on the occasion of the Google Play build's review prompt ([ReviewPolicy]): this is only made
 * while fewer runs than the review waits for are on record, counted as the review counts them. That
 * also keeps it to people new to the app: whoever has run syncs for a while is not asked.
 */
object ScheduleOffer {
    /** "Every day" and "Every week", in minutes, as the Schedule sheet's steps ([BulkEdit.FREQUENCIES]). */
    const val DAILY = 1440
    const val WEEKLY = 10080

    /** A sync of the kind that is kept up to date by a schedule, switched on and with none yet. */
    fun eligible(d: StoreData, job: SyncJob): Boolean =
        job.enabled && !Timing.scheduled(job) &&
            // Not a sync the user keeps: a one-off transfer, a library's stars, a playlist the AI wrote.
            !job.oneOff && !job.starsOnly && job.aiPrompt == null &&
            // Not one with its own way of running: a radio's window, a two-way pair, a shared playlist, the user's server.
            job.radio == null && !job.twin && job.linkedJobId == null && SharedGroups.sharedSide(job) == null && job.id !in d.handedOver &&
            // A file kept here only changes when the user imports it again: nothing to keep up to date.
            job.source.provider != LocalFilesProvider.serviceId

    /**
     * A run that did what it was asked, whole: no error, nothing held back or left for later. Songs not found are normal.
     * Or as much of it as the day's limit allowed ([DailyResume]): the rest goes on by itself.
     */
    fun wentWell(r: SyncReport): Boolean =
        r.ok && !r.partial && !r.skipped && !r.sourceEmpty && r.netError == null && r.targetShrunkFrom == 0 &&
            !r.copyFailed && r.copyWarning == null && r.heldBack == 0 && (!r.unfinished || r.dailyStop != null && r.added > 0)

    /** Runs that count towards the review prompt's: a copy that takes days is one, however many it takes. */
    private fun counted(d: StoreData) = d.reports.filter { !it.partial && !it.unfinished }

    /**
     * [d] after the run [report] ended: the offer open when it is due, one that can no longer be shown closed.
     * [byHand]: the one sync was started by the user (its card, the preview, a widget or an automation), not by
     * its schedule, "Sync all" or a batch. Answers [d] itself when nothing changes.
     */
    fun after(d: StoreData, report: SyncReport, byHand: Boolean): StoreData {
        // Not answered yet when the copy goes on the next day: the card stays, now after this run.
        val open = d.scheduleOffer?.let { r -> d.reports.firstOrNull { it.id == r } }
        if (open?.dailyStop != null && open.jobId == report.jobId && open.id != report.id && wentWell(report))
            return d.copy(scheduleOffer = report.id).let { if (open(it) != null) it else close(it) }
        val kept = if (d.scheduleOffer != null && open(d) == null) close(d) else d
        val job = kept.jobs.firstOrNull { it.id == report.jobId } ?: return kept
        if (!due(kept, job, report, byHand)) return kept
        // A card still open, never answered: this one takes its place, and that sync has had its turn.
        return close(kept).copy(scheduleOffer = report.id)
    }

    private fun due(d: StoreData, job: SyncJob, report: SyncReport, byHand: Boolean): Boolean =
        byHand && wentWell(report) && eligible(d, job) && job.id !in d.scheduleOffered &&
            // Fewer runs on record than the review prompt waits for, this one counted in.
            counted(d).count { it.id != report.id } + 1 < ReviewPolicy.GOOD_RUNS &&
            // The first run of this sync that went well (a failure, then a good run, is that run).
            d.reports.none { it.id != report.id && it.jobId == job.id && wentWell(it) }

    /** Called when a run ends, as [SupportPrompt.offer]: opens the offer when it is due. */
    fun offer(store: FileStore, report: SyncReport, byHand: Boolean) {
        if (after(store.data, report, byHand) !== store.data) store.update { after(it, report, byHand) }
    }

    /** The sync the card at the top of the Syncs list is for, or null: none is open, or it can no longer be shown. */
    fun open(d: StoreData): SyncJob? {
        val report = d.scheduleOffer?.let { r -> d.reports.firstOrNull { it.id == r } } ?: return null
        val job = d.jobs.firstOrNull { it.id == report.jobId } ?: return null
        return job.takeIf {
            // Right after that run still: the sync's next run, of any kind, ends it.
            it.lastReportId == report.id && it.id !in d.scheduleOffered && eligible(d, it) &&
                counted(d).size < ReviewPolicy.GOOD_RUNS
        }
    }

    /** The user answered for [jobId] (any answer): it is not asked again. */
    fun answered(d: StoreData, jobId: String): StoreData =
        if (offeredJob(d) == jobId) close(d) else d.copy(scheduleOffered = d.scheduleOffered + jobId)

    /**
     * "Every day" ([DAILY]) or "Every week" ([WEEKLY], on [weekday], 1 = Monday): the sync scheduled, as the Schedule
     * sheet of the Syncs list does it (09:00 unless it has a time), and the offer closed, in one change.
     */
    fun accepted(d: StoreData, jobId: String, everyMinutes: Int, weekday: Int): StoreData =
        answered(BulkEdit.schedule(d, setOf(jobId), BulkEdit.ScheduleChange(every = everyMinutes), weekday), jobId)

    private fun offeredJob(d: StoreData): String? = d.scheduleOffer?.let { r -> d.reports.firstOrNull { it.id == r }?.jobId }

    private fun close(d: StoreData): StoreData {
        val job = offeredJob(d)
        return d.copy(scheduleOffer = null, scheduleOffered = if (job == null) d.scheduleOffered else d.scheduleOffered + job)
    }
}
