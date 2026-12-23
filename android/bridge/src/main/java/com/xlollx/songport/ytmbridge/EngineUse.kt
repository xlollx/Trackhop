package com.xlollx.songport.ytmbridge

/** The calls a hidden page is serving: it is closed only between them, and never under one that has just begun. */
internal class EngineUse(private val now: () -> Long = System::currentTimeMillis) {
    private var calls = 0
    private var endedAt = 0L

    /** Before the page is looked for: from here on it is not closed. */
    @Synchronized fun enter() { calls++ }

    /** True when that was the last call under way. */
    @Synchronized fun leave(): Boolean { endedAt = now(); return --calls == 0 }

    /** Runs [close] when no call is under way; whether it did. [close] only drops the page: nothing in it waits. */
    @Synchronized fun ifIdle(close: () -> Unit): Boolean = (calls == 0).also { if (it) close() }

    /** No call under way nor just ended: one after the other, calls are the same piece of work. */
    @Synchronized fun quiet(): Boolean = calls == 0 && now() - endedAt >= QUIET_MS

    companion object { const val QUIET_MS = 4_000L }
}
