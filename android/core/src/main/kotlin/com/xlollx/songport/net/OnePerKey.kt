package com.xlollx.songport.net

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One caller at a time for the same key: syncs side by side of one list ask a catalogue the same
 * songs at the same moment, and the second waits here for the answer the first remembers instead of
 * asking again. A fixed number of locks: two keys may share one, which only makes one wait.
 */
class OnePerKey {
    private val locks = Array(64) { Mutex() }
    suspend fun <T> on(key: String, block: suspend () -> T): T = locks[Math.floorMod(key.hashCode(), locks.size)].withLock { block() }
}
