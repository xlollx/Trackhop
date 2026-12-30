package com.xlollx.songport.data

import com.xlollx.songport.sync.Matcher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * What a run finds, a line for each song, written the moment the service answers.
 *
 * The store is one big file, rewritten whole, so it is told now and then: a process ended in between (a phone short of
 * memory, a computer turned off) forgot up to a hundred searches, each of them a second or more of waiting, and quota on
 * YouTube. A line costs next to nothing. The lines go into the store when the run's searching ends badly ([settle]), or at
 * the next start when nobody was left to do it ([restore]); a run that ends well has told the store itself ([done]).
 */
class SearchTrail(private val store: FileStore) {
    private val notes = LinkedHashMap<String, String>()
    private val file = File(store.dir, "$PREFIX${java.util.UUID.randomUUID()}.txt")

    /** [key] ([FileStore.cacheKey]) is [id] on the target. A match the store has already is not written again. */
    fun found(key: String, id: String) { if (store.data.matchCache[key] != id) note(key, id) }
    /** Searched for, and not there. */
    fun missed(key: String) = note(key, NOTHING)
    /** Taken back: another song of the source holds that match. */
    fun dropped(key: String) { if (synchronized(this) { key in notes }) note(key, UNKNOWN) }

    private fun note(key: String, what: String) = synchronized(this) {
        val first = notes.isEmpty()
        notes[key] = what
        // Never failing the run: without its trail a run is as safe as it was before there was one.
        runCatching {
            // Opened for each line: a run that is dropped half way leaves nothing open behind it.
            FileOutputStream(file, true).use { out ->
                out.write(((if (first) header() + "\n" else "") + Json.encodeToString(listOf(key, what)) + "\n").toByteArray()); out.flush()
            }
        }
        Unit
    }

    /** The run's searching was cut short (stopped by the person, an error): what it found goes into the store, on the disk at once. */
    fun settle() = synchronized(this) {
        if (notes.isNotEmpty()) { absorb(store, notes); done() }
    }

    /** The store has been told everything: written now, and the trail is not needed any more. */
    fun done() = synchronized(this) {
        if (notes.isNotEmpty()) { store.flush(); if (store.writeError == null) { file.delete(); notes.clear() } }
    }

    companion object {
        private const val PREFIX = "searched-"
        private const val NOTHING = "-"
        private const val UNKNOWN = "?"
        /** Read back only by a version that searches and judges in the same way. */
        private fun header() = "1 ${Matcher.REVISION} ${Matcher.SERVER_REVISION}"

        /** At the start of [store]: what runs of before had found and could not tell it, when their process was ended. How many songs. */
        internal fun restore(store: FileStore): Int {
            val left = store.dir.listFiles { f -> f.name.startsWith(PREFIX) }.orEmpty().toList()
            if (left.isEmpty()) return 0
            val notes = LinkedHashMap<String, String>()
            for (f in left) runCatching {
                // A last line without its end was being written: not whole, not read.
                val lines = f.readText().substringBeforeLast('\n', "").split('\n')
                if (lines.first() == header()) lines.drop(1).forEach { l -> runCatching { Json.decodeFromString<List<String>>(l) }.getOrNull()?.takeIf { it.size == 2 }?.let { notes[it[0]] = it[1] } }
            }
            absorb(store, notes)
            store.flush()
            if (store.writeError == null) left.forEach { it.delete() }
            return notes.size
        }

        /** Only what the store knows nothing of: a match chosen by the person meanwhile stays theirs. */
        private fun absorb(store: FileStore, notes: Map<String, String>) {
            val known = store.data.matchCache
            val (missed, found) = notes.filter { (k, v) -> v != UNKNOWN && k !in known }.entries.partition { it.value == NOTHING }
            store.putMatches(found.associate { it.key to it.value }, auto = true)
            store.putMisses(missed.map { it.key })
        }
    }
}
