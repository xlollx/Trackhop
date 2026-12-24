package com.xlollx.songport.ui

/**
 * The most recently used values that fit in [maxBytes] together, [bytes] telling how much each takes; the
 * newest one always stays, however big. A count alone says nothing of memory: sixty covers are 20 MB or 240.
 */
internal class ByteBudget<K : Any, V : Any>(private val maxBytes: Long, private val bytes: (V) -> Long) {
    private val kept = LinkedHashMap<K, V>(16, 0.75f, true)
    var used = 0L
        @Synchronized get
        private set

    val size: Int @Synchronized get() = kept.size

    @Synchronized operator fun get(key: K): V? = kept[key]

    @Synchronized operator fun set(key: K, value: V) {
        kept.remove(key)?.let { used -= bytes(it) }
        kept[key] = value
        used += bytes(value)
        val eldest = kept.entries.iterator()
        while (used > maxBytes && kept.size > 1) { used -= bytes(eldest.next().value); eldest.remove() }
    }

    @Synchronized fun clear() { kept.clear(); used = 0 }
}
