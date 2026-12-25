package com.xlollx.songport.auth

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import com.xlollx.songport.data.Store

/**
 * When the app lock asks again: once the app has been off the screen for [AWAY_MS]. Not at once, as a sign-in in the
 * browser, a file picker or a shared card leave the app for a moment and come back to a page half done. Pure Kotlin.
 */
internal class AwayTimer(private val awayMs: Long = AWAY_MS) {
    private var onScreen = 0
    private var leftAt: Long? = null

    /** An activity of the app shows; true when the app was away for long enough to ask again. */
    fun shown(now: Long): Boolean {
        val left = leftAt
        leftAt = null
        return onScreen++ == 0 && left != null && now - left >= awayMs
    }

    fun hidden(now: Long) {
        onScreen = maxOf(0, onScreen - 1)
        if (onScreen == 0) leftAt = now
    }

    companion object { const val AWAY_MS = 5 * 60_000L }
}

/** The lock over the whole app: asked again after a time away ([AwayTimer]), and its pages out of the list of recent apps. */
object AppLock {
    private val timer = AwayTimer()

    /** Unlocked since the app was last away long enough; false in a new process. */
    @Volatile var unlocked = false

    fun install(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        // Turning the phone counts the old activity out and the new one in: no time passes between them.
        override fun onActivityStarted(activity: Activity) { if (timer.shown(SystemClock.elapsedRealtime())) unlocked = false }
        override fun onActivityStopped(activity: Activity) = timer.hidden(SystemClock.elapsedRealtime())
        override fun onActivityResumed(activity: Activity) = hide(activity)
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    })

    /** From Android 13 a page can be kept out of the recent apps and still be captured; before, only with captures off too. */
    val stopsScreenshots: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

    /** [activity]'s page in the list of recent apps, or not: as the lock is now. */
    fun hide(activity: Activity) {
        // The first activity opens before the state is read from the disk: it asks again once it has it.
        val on = Store.ready?.data?.settings?.appLock ?: return
        if (!stopsScreenshots) activity.setRecentsScreenshotEnabled(!on)
        else if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
