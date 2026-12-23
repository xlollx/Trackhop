package com.xlollx.songport.ui

/**
 * What was read from the services a moment ago (whole lists of songs), so that a second look does not read
 * it again: for [keepMs], for the account it was read from only, and gone from memory once that time is
 * over ([dropOld], and with every new entry) or its connector is signed out ([forget]).
 */
internal class KeptReads<T : Any>(private val keepMs: Long, private val now: () -> Long = System::currentTimeMillis) {
    private data class Key(val connector: String, val account: String?, val list: String)
    private class Kept<T>(val at: Long, val value: T)

    private val kept = HashMap<Key, Kept<T>>()
    /** Bumped by [forget]: what was being read by then is not kept, it may be the account just left. */
    private var signOuts = 0

    val size: Int @Synchronized get() = kept.size

    /** What is kept of [list] on [connector] signed in as [account], else what [read] gives, kept from now. */
    suspend fun get(connector: String, account: String?, list: String, read: suspend () -> T): T {
        val key = Key(connector, account, list)
        val before = synchronized(this) { kept[key]?.takeIf(::fresh)?.let { return it.value }; signOuts }
        val got = read()
        synchronized(this) {
            dropOld()
            if (signOuts == before) kept[key] = Kept(now(), got)
        }
        return got
    }

    @Synchronized fun forget(connector: String) { signOuts++; kept.keys.removeAll { it.connector == connector } }

    @Synchronized fun dropOld() { kept.values.removeAll { !fresh(it) } }

    private fun fresh(k: Kept<T>) = now() - k.at < keepMs
}
