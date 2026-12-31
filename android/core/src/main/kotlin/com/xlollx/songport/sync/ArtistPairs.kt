package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Settings
import kotlinx.serialization.Serializable

/**
 * "This artist is the same as that one": pairs of names the user says are one artist (Settings › Artists with two
 * names), for what neither the names nor MusicBrainz tell ([ArtistAliases]): a new stage name, a side project the user
 * takes as one. The matching reads them as another name of the artist, no more: title, length, version and album are
 * compared as ever, and a pair says nothing of any other artist. Each user of a server has their own.
 */
object ArtistPairs {
    const val MAX = 500
    const val MAX_NAME = 200

    @Serializable
    data class Entry(val one: String, val other: String, val at: Long = 0) {
        override fun toString(): String = "$one = $other"
    }

    /** The pair, whichever name was written first. */
    fun key(e: Entry): String = listOf(ArtistAliases.key(e.one), ArtistAliases.key(e.other)).sorted().joinToString("|")

    enum class Added { DONE, KNOWN, ALIKE, EMPTY, FULL }

    /**
     * Adds that [one] and [other] are one artist. The songs by them that the last runs did not find are searched again
     * on the next one, instead of waiting a month.
     */
    fun add(store: FileStore, one: String, other: String, now: Long = System.currentTimeMillis()): Added {
        val e = Entry(one.trim().take(MAX_NAME), other.trim().take(MAX_NAME), now)
        val a = ArtistAliases.key(e.one); val b = ArtistAliases.key(e.other)
        if (a.isEmpty() || b.isEmpty()) return Added.EMPTY
        // Nothing to say where the names are compared as one already.
        if (a == b || Matcher.sameName(a, b)) return Added.ALIKE
        val list = store.data.settings.artistPairs
        if (list.any { key(it) == key(e) }) return Added.KNOWN
        if (list.size >= MAX) return Added.FULL
        store.updateSettings { s -> if (s.artistPairs.any { key(it) == key(e) }) s else s.copy(artistPairs = s.artistPairs + e) }
        searchAgain(store, names(store.data.settings.artistPairs)[a].orEmpty() + a)
        return Added.DONE
    }

    /** Takes [e] off; what was matched by it stays as it is. False when it is not there. */
    fun remove(store: FileStore, e: Entry): Boolean {
        if (store.data.settings.artistPairs.none { key(it) == key(e) }) return false
        store.updateSettings { s -> s.copy(artistPairs = s.artistPairs.filter { key(it) != key(e) }) }
        return true
    }

    /** The entry [ask] names: its number on the list (from 1), or "One = Other". */
    fun find(list: List<Entry>, ask: String): Entry? =
        ask.trim().toIntOrNull()?.let { list.getOrNull(it - 1) } ?: ask.split('=').takeIf { it.size == 2 }?.let { (a, b) -> key(Entry(a.trim(), b.trim())).let { k -> list.firstOrNull { key(it) == k } } }

    private fun searchAgain(store: FileStore, names: Set<String>) {
        val d = store.data
        for (job in d.jobs) {
            val ids = d.reports.filter { it.jobId == job.id }.flatMap { it.unmatchedTracks }
                .filter { t -> t.artists.any { ArtistAliases.key(it) in names } }.mapTo(HashSet()) { it.id }
            if (ids.isNotEmpty()) store.forgetMisses(job, ids)
        }
    }

    /** Each name (normalised) to all the names of its artist: A = B and B = C make one of three. */
    internal fun names(list: List<Entry>): Map<String, Set<String>> {
        val out = HashMap<String, Set<String>>()
        for (e in list) {
            val a = ArtistAliases.key(e.one); val b = ArtistAliases.key(e.other)
            if (a.isEmpty() || b.isEmpty()) continue
            val all = out[a].orEmpty() + out[b].orEmpty() + a + b
            for (n in all) out[n] = all
        }
        return out
    }

    private fun known(list: List<Entry>): ArtistAliases.ByHand? {
        val same = names(list).ifEmpty { return null }
        val written = list.flatMap { listOf(it.one, it.other) }.distinct()
        return ArtistAliases.ByHand(same, same.mapValues { (n, all) -> written.filter { w -> ArtistAliases.key(w).let { it != n && it in all } } })
    }

    /** [block] with the user's pairs ([settings]) told to the matching; as it is, with none. */
    suspend fun <T> during(settings: Settings, block: suspend () -> T): T {
        val known = known(settings.artistPairs) ?: return block()
        return kotlinx.coroutines.withContext(ArtistAliases.context(known)) { block() }
    }

    /** [during], for what is worked out at once. */
    fun <T> with(settings: Settings, block: () -> T): T = ArtistAliases.with(known(settings.artistPairs), block)

    /** What of the pairs changes a run's outcome. */
    fun signature(settings: Settings): Int = settings.artistPairs.map(::key).toSortedSet().joinToString("\n").hashCode()
}
