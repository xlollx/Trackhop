package com.xlollx.songport.ytmbridge

/**
 * Which sign-in a kept session is. What takes a while and then writes to it (the lookup of the
 * account's name, a renewal in a hidden page) remembers the turn it began in ([now]) and writes only
 * [during] it: a sign-out made meanwhile, or another sign-in, is never undone by what comes late.
 */
class SessionTurn {
    @Volatile var now = 0
        private set

    /** The session ends or begins: [change] writes it, and whatever began before writes no more. The new turn. */
    fun next(change: () -> Unit): Int = synchronized(this) { now++; change(); now }

    /** [write], if the session is still the one of turn [of]; false, and nothing written, when it is not. */
    fun during(of: Int, write: () -> Unit): Boolean = synchronized(this) { (of == now).also { if (it) write() } }
}
