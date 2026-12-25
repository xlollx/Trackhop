package com.xlollx.songport.ios

import java.util.concurrent.atomic.AtomicLong

/**
 * A phone stops an app that is off the screen between one instruction and the next, for minutes or hours, and then lets it
 * go on as if nothing had been. A question to a service that was open meanwhile comes back as failed (its time is over, or
 * the other side hung up), and the service is not to blame: seen on a real iPhone 17, where a sync ended for it. A heart that
 * beats every second says it: a beat long overdue is a nap.
 */
object Naps {
    private const val BEAT = 1_000L
    private const val LONG = 5_000L
    private val last = AtomicLong(0)
    private val woke = AtomicLong(0)
    private var beating = false
    private fun now() = java.lang.System.currentTimeMillis()

    fun watch() {
        if (beating) return
        beating = true
        java.lang.Thread({
            while (true) {
                val at = now()
                if (last.get() != 0L && at - last.get() > LONG) woke.set(at)
                last.set(at)
                java.lang.Thread.sleep(BEAT)
            }
        }, "naps").start()
    }
    /** Whether the app slept at some time after [from]; also when it has woken this very moment, and the heart has not beaten yet. */
    fun since(from: Long): Boolean = woke.get() >= from || last.get() != 0L && last.get() >= from - LONG && now() - last.get() > LONG
}
