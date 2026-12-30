package com.xlollx.songport

import android.app.ActivityManager
import android.os.Handler
import android.os.Looper
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.ui.Cards
import com.xlollx.songport.ui.LibraryReader

/**
 * What the app gives back once nobody looks at it and no sync runs: covers that can be read again, songs
 * read for Discover too long ago to be used, the web players' hidden pages that no call needs. The bigger
 * a process is in the background, the sooner Android ends it, and a page's own "close me in three
 * minutes" never comes to a process Android has frozen: so this is done a few seconds after, before that.
 */
object AppMemory {
    private const val AFTER_MS = 5_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val tidy = Runnable { if (idle(onScreen(), SyncState.running.value.isNotEmpty())) release() }

    /** Without the wait, for work in the background between two of its steps. */
    fun releaseNow() { main.post(tidy) }

    /** The app left the screen, or a run in the background ended. */
    fun releaseSoon() {
        main.removeCallbacks(tidy)
        main.postDelayed(tidy, AFTER_MS)
    }

    /** Never while the app is on screen (or listens to a radio, in the foreground too), never under a sync. */
    internal fun idle(onScreen: Boolean, syncing: Boolean) = !onScreen && !syncing

    private fun onScreen(): Boolean = runCatching {
        ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }.importance <=
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }.getOrDefault(true)

    private fun release() {
        Cards.forgetCovers()
        com.xlollx.songport.ui.forgetPickedCovers()
        com.xlollx.songport.ui.ToolCovers.clear()
        LibraryReader.dropOld()
        com.xlollx.songport.providers.BuiltIn.releaseIdle()
    }
}
