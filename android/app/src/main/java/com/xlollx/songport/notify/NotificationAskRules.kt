package com.xlollx.songport.notify

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.sync.ScheduleOffer
import com.xlollx.songport.sync.Timing

/**
 * When the question about notifications comes after a sync (NotificationAsk): a run went well, notifications are off,
 * and nobody was asked yet. Plain Kotlin, covered by tests.
 */
internal object NotificationAskRules {
    /** The screen stays calm this long first: the run's outcome is read before anything covers it. */
    const val SETTLE_MS = 1_500L

    /**
     * [allowed]: the phone lets the app post already (always so before Android 13); [refused]: Android's question was
     * answered with a No; [done]: asked before, or put off with "Not now". With notifications switched off in the
     * app's own settings there is nothing to ask for.
     */
    fun afterRun(data: StoreData, allowed: Boolean, refused: Boolean, done: Boolean): Boolean =
        !allowed && !refused && !done && data.settings.notifyOnSync && data.reports.any { ScheduleOffer.wentWell(it) }

    /** What an update finds: syncs already run or scheduled, whose first "Sync now" or schedule asked at the time. */
    fun askedByOlder(data: StoreData): Boolean = data.reports.isNotEmpty() || data.jobs.any { Timing.scheduled(it) }
}
