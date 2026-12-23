package com.xlollx.songport.sync

import com.xlollx.songport.platform.Env
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayStop

/** "Stop all", as it is today: the multi syncs whole, the plain syncs at work. The change follows its tests. */
object StopAll {
    fun stop(env: Env, now: Long = System.currentTimeMillis(), roundMs: Long = NwayStop.ROUND_MS): List<String> = SyncState.turn {
        val multi = Nway.groups(env).flatMap { NwayStop.stop(env, it.id, now, roundMs) }
        multi + SyncState.stopAll().neverStarted
    }
}
