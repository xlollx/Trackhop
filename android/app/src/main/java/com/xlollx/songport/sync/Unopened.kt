package com.xlollx.songport.sync

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.content.PackageManagerCompat
import androidx.core.content.UnusedAppRestrictionsConstants
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Schedule

/**
 * Android pauses an app nobody opens for a few months (from Android 12; the permissions alone before): its scheduled
 * work stops, and with it the syncs, in silence. Opening Trackhop once starts the count again, so the person is told
 * before that, once for each time they stay away, and only when a sync runs by itself.
 */
internal object Unopened {
    private const val DAY = 86_400_000L
    /** Android's own limit is not published ("a few months", three as seen): said a month before. */
    const val TELL_AFTER_DAYS = 60
    private const val NOTICE_ID = 4294

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("opened", Context.MODE_PRIVATE)

    /** The app is on the screen: written once a day at most. */
    fun opened(ctx: Context, now: Long = System.currentTimeMillis()) {
        val p = prefs(ctx)
        if (now - p.getLong("at", 0) in 0 until DAY && !p.getBoolean("told", false)) return
        p.edit().putLong("at", now).putBoolean("told", false).apply()
    }

    /** Whether to say it now: opened last at [at] (0: not known yet), already [told] since, a sync on a schedule or not. */
    fun due(at: Long, told: Boolean, scheduled: Boolean, now: Long): Boolean = scheduled && !told && at in 1..now && now - at >= TELL_AFTER_DAYS * DAY

    /** After a scheduled run: tells the person when they have not opened Trackhop for [TELL_AFTER_DAYS] and Android may pause it. */
    fun check(ctx: Context, now: Long = System.currentTimeMillis()) {
        val p = prefs(ctx)
        // Not known (an update from a version that did not write it): the count starts now.
        if (p.getLong("at", 0) <= 0) { opened(ctx, now); return }
        if (!due(p.getLong("at", 0), p.getBoolean("told", false), Store.get(ctx).data.jobs.any { it.enabled && it.schedule != Schedule.MANUAL }, now)) return
        whenPausable(ctx) {
            p.edit().putBoolean("told", true).apply()
            Diagnostics.log(ctx, "schedule", "not opened for $TELL_AFTER_DAYS days: told that Android may pause the app")
            Notifications.notice(ctx, NOTICE_ID, ctx.getString(R.string.unopened_title), ctx.getString(R.string.unopened_text))
        }
    }

    /** Runs [then] on the main thread when Android may pause this app for not being opened; not when the person turned that off, or the phone has no such thing. */
    fun whenPausable(ctx: Context, then: () -> Unit) {
        val status = runCatching { PackageManagerCompat.getUnusedAppRestrictionsStatus(ctx) }.getOrNull() ?: return
        status.addListener({ if (pausable(runCatching { status.get() }.getOrNull())) then() }, ContextCompat.getMainExecutor(ctx))
    }

    fun pausable(status: Int?): Boolean = status == UnusedAppRestrictionsConstants.API_30_BACKPORT ||
        status == UnusedAppRestrictionsConstants.API_30 || status == UnusedAppRestrictionsConstants.API_31
}
